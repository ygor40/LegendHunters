package com.ifpr.androidapptemplatear.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import com.ifpr.androidapptemplatear.R
import io.github.sceneview.SceneView
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.ar.node.AnchorNode
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.node.ModelNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.sin
import kotlin.random.Random

class CameraFragment : Fragment() {

    private enum class Mode {
        CHECKING,
        AR,
        CAMERA,
        STATIC
    }

    // Modelo de dados dos Pontos Turísticos da região
    private data class TouristSpot(
        val id: Int,
        val name: String,
        val address: String,
        val latitude: Double,
        val longitude: Double,
        val modelFile: String,
        val monsterTitle: String,
        val monsterHp: Int,
        val discoveryPoints: Int
    )

    companion object {
        private const val AVAILABILITY_TIMEOUT_MS = 4000L
        private const val AR_TIMEOUT_MS = 15000L
        private const val CAMERA_TIMEOUT_MS = 8000L
        private const val INITIAL_LIVES = 3
        private const val MAX_MISSES = 8
        private const val DISCOVERY_RADIUS_METERS = 150f
    }

    // 6 Pontos Turísticos cadastrados (3 alterados + 3 novos)
    private val touristSpots = listOf(
        TouristSpot(
            id = 1,
            name = "Parque Estadual de Vila Velha",
            address = "Rod. BR-376, Km 515 - Vila Velha, Ponta Grossa - PR",
            latitude = -25.2472,
            longitude = -50.0086,
            modelFile = "werewolf.glb",
            monsterTitle = "🐺 GUARDIÃO DE VILA VELHA (LOBISOMEM)",
            monsterHp = 50,
            discoveryPoints = 150
        ),
        TouristSpot(
            id = 2,
            name = "Buraco do Padre",
            address = "Estrada do Talácio, s/n - Itaiacoca, Ponta Grossa - PR",
            latitude = -25.1714,
            longitude = -49.9742,
            modelFile = "werewolf2.glb",
            monsterTitle = "👹 FERA DA FURNA (LOBISOMEM ALFA)",
            monsterHp = 70,
            discoveryPoints = 200
        ),
        TouristSpot(
            id = 3,
            name = "Cachoeira da Mariquinha",
            address = "Estrada da Mariquinha - Itaiacoca, Ponta Grossa - PR",
            latitude = -25.2036,
            longitude = -49.9461,
            modelFile = "minotauro.glb",
            monsterTitle = "🐂 COLOSSO DA CACHOEIRA (MINOTAURO)",
            monsterHp = 90,
            discoveryPoints = 250
        ),
        TouristSpot(
            id = 4,
            name = "Parque Ambiental Manoel Ribas",
            address = "Av. Vicente Machado, s/n - Centro, Ponta Grossa - PR",
            latitude = -25.0956,
            longitude = -50.1619,
            modelFile = "werewolf.glb",
            monsterTitle = "🐺 CAÇADOR DO PARQUE AMBIENTAL",
            monsterHp = 60,
            discoveryPoints = 150
        ),
        TouristSpot(
            id = 5,
            name = "Catedral Sant'Ana",
            address = "Praça Marechal Floriano Peixoto - Centro, Ponta Grossa - PR",
            latitude = -25.0945,
            longitude = -50.1633,
            modelFile = "werewolf2.glb",
            monsterTitle = "👹 SOMBRA DA CATEDRAL",
            monsterHp = 80,
            discoveryPoints = 200
        ),
        TouristSpot(
            id = 6,
            name = "Cânion Guartelá",
            address = "Rod. PR-340, Km 42 - Tibagi / Campos Gerais - PR",
            latitude = -24.5658,
            longitude = -50.2589,
            modelFile = "minotauro.glb",
            monsterTitle = "🐂 TITÃ DO CÂNION GUARTELÁ (CHEFE FINAL)",
            monsterHp = 120,
            discoveryPoints = 300
        )
    )

    private var mode = Mode.CHECKING

    private var container: FrameLayout? = null
    private var placeButton: ExtendedFloatingActionButton? = null
    private var statusText: TextView? = null
    private var overlay: FrameLayout? = null

    private var sceneView: SceneView? = null
    private var arView: ARSceneView? = null

    private var enemyNode: ModelNode? = null
    private var weaponNode: ModelNode? = null
    private var anchorNode: AnchorNode? = null
    private var placementHit: HitResult? = null

    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraPreview: Preview? = null

    private var loadJob: Job? = null
    private var weaponLoadJob: Job? = null
    private var weaponSwayJob: Job? = null
    private var availabilityJob: Job? = null
    private var arWatchdogJob: Job? = null
    private var cameraWatchdogJob: Job? = null

    private var generation = 0
    private var modelGeneration = 0
    private var pendingAr = false

    private var arTracking = false
    private var cameraStreaming = false

    // ==================== LOCALIZAÇÃO & PONTOS TURÍSTICOS ====================
    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null
    private var currentSpotIndex = 0
    private var currentAddressText = touristSpots[0].address
    private val discoveredSpotIds = mutableSetOf<Int>()

    // ==================== ESTADO DO JOGO FPS ====================
    private var bgMediaPlayer: MediaPlayer? = null
    private var score = 0
    private var lives = INITIAL_LIVES
    private var misses = 0
    private var ammo = 30
    private val maxAmmo = 30
    private var enemyHp = 50
    private var enemyMaxHp = 50

    private var isGameOver = false
    private var isReloading = false
    private var kills = 0
    private var combo = 0
    private var maxCombo = 0
    private var shotsFired = 0
    private var shotsHit = 0

    private val weaponFileName = "cod_arma.glb"
    private var currentEnemyFile = touristSpots[0].modelFile

    private var gameTimer: CountDownTimer? = null
    private var timeLeftSeconds = 95
    private val enemyAttackHandler = Handler(Looper.getMainLooper())
    private var enemyAttackRunnable: Runnable? = null

    // ==================== COMPONENTES DA INTERFACE ====================
    private var livesLabel: TextView? = null
    private var waveLabel: TextView? = null
    private var scoreLabel: TextView? = null
    private var timerLabel: TextView? = null
    private var addressLabel: TextView? = null
    private var spotBadgeLabel: TextView? = null
    private var ammoLabel: TextView? = null
    private var comboLabel: TextView? = null

    private var bossCard: LinearLayout? = null
    private var bossNameLabel: TextView? = null
    private var bossHealthBar: ProgressBar? = null

    private var crosshairOuter: View? = null
    private var muzzleFlashView: View? = null
    private var damageFlashView: View? = null
    private var floatingFeedbackText: TextView? = null

    private var gameOverOverlay: LinearLayout? = null
    private var gameOverTitleText: TextView? = null
    private var gameOverReasonBadge: TextView? = null
    private var gameOverStatsText: TextView? = null

    private lateinit var sharedViewModel: SharedModelViewModel

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            if (container != null) {
                val cameraGranted = permissions[Manifest.permission.CAMERA] == true ||
                        ContextCompat.checkSelfPermission(
                            requireContext(),
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED

                val locationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true

                if (locationGranted) {
                    startLocationTracking()
                }

                when {
                    !cameraGranted -> startPreview(useCamera = false)
                    pendingAr -> startAr()
                    else -> startPreview(useCamera = true)
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(
            R.layout.fragment_camera,
            parent,
            false
        )
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        container = view.findViewById(R.id.sceneContainer)
        placeButton = view.findViewById(R.id.place)

        createControls()

        sharedViewModel =
            ViewModelProvider(requireActivity())[
                SharedModelViewModel::class.java
            ]

        val selectedModel = sharedViewModel.selectedModel.value
        if (!selectedModel.isNullOrBlank() && !selectedModel.contains("arma", ignoreCase = true)) {
            currentEnemyFile = selectedModel
        } else {
            sharedViewModel.selectModel(currentEnemyFile)
        }

        sharedViewModel.selectedModel.observe(viewLifecycleOwner) { path ->
            if (!path.isNullOrBlank() && !isGameOver) {
                if (path.contains("arma", ignoreCase = true)) {
                    loadFirstPersonWeapon()
                } else if (path != currentEnemyFile) {
                    currentEnemyFile = path
                    loadEnemyModel()
                    updateHUD()
                }
            }
        }

        placeButton?.setOnClickListener {
            if (isGameOver) return@setOnClickListener
            when (mode) {
                Mode.AR -> placeModel()
                Mode.CAMERA, Mode.STATIC -> startPreview(useCamera = mode == Mode.CAMERA)
                Mode.CHECKING -> Unit
            }
        }

        enterTouristSpot(0, isInitial = true)
        checkAvailability()
        startGameLoops()
    }

    override fun onResume() {
        super.onResume()
        startBackgroundAudio()
        startLocationTracking()
        if (!isGameOver && gameTimer == null) {
            startGameLoops()
        }
    }

    override fun onPause() {
        super.onPause()
        bgMediaPlayer?.pause()
        stopLocationTracking()
        stopGameLoops()
    }

    // ==================== GPS, ENDEREÇO ATUAL & DESCOBERTA DE PONTOS ====================

    @SuppressLint("MissingPermission")
    private fun startLocationTracking() {
        val ctx = context ?: return
        val hasFine = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return

        try {
            val manager = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locationManager = manager

            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    handleUserLocationUpdate(location)
                }

                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            locationListener = listener

            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4000L, 5f, listener)
            }
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 5f, listener)
            }

            val lastLocation = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (lastLocation != null) {
                handleUserLocationUpdate(lastLocation)
            }
        } catch (_: Exception) {
        }
    }

    private fun stopLocationTracking() {
        try {
            locationListener?.let { listener ->
                locationManager?.removeUpdates(listener)
            }
        } catch (_: Exception) {
        }
        locationListener = null
    }

    private fun handleUserLocationUpdate(location: Location) {
        if (isGameOver) return

        // Atualiza endereço real via Geocoder em segundo plano
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val resolvedAddress = reverseGeocodeAddress(location.latitude, location.longitude)
            if (!resolvedAddress.isNullOrBlank()) {
                withContext(Dispatchers.Main) {
                    if (!isGameOver) {
                        currentAddressText = resolvedAddress
                        updateHUD()
                    }
                }
            }
        }

        // Verifica proximidade com algum dos 6 pontos turísticos
        val spotLocation = Location("spot")
        touristSpots.forEachIndexed { index, spot ->
            spotLocation.latitude = spot.latitude
            spotLocation.longitude = spot.longitude
            val distance = location.distanceTo(spotLocation)

            if (distance <= DISCOVERY_RADIUS_METERS && !discoveredSpotIds.contains(spot.id)) {
                enterTouristSpot(index, isInitial = false)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeAddress(lat: Double, lon: Double): String? {
        val ctx = context ?: return null
        return try {
            val geocoder = Geocoder(ctx, Locale("pt", "BR"))
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            val addr = addresses?.firstOrNull() ?: return null
            val street = addr.thoroughfare ?: addr.featureName ?: ""
            val neighborhood = addr.subLocality ?: ""
            val city = addr.subAdminArea ?: addr.locality ?: "Ponta Grossa"
            val state = addr.adminArea ?: "PR"

            listOf(street, neighborhood, "$city - $state")
                .filter { it.isNotBlank() }
                .joinToString(", ")
                .ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Ativa um ponto turístico, atualiza o endereço atual na tela,
     * carrega o novo modelo 3D e soma pontos quando um novo modelo é encontrado!
     */
    private fun enterTouristSpot(index: Int, isInitial: Boolean) {
        val safeIndex = index % touristSpots.size
        currentSpotIndex = safeIndex
        val spot = touristSpots[safeIndex]

        currentAddressText = spot.address
        currentEnemyFile = spot.modelFile
        enemyMaxHp = spot.monsterHp
        enemyHp = spot.monsterHp

        val isNewDiscovery = discoveredSpotIds.add(spot.id)
        if (isNewDiscovery) {
            score += spot.discoveryPoints
            if (!isInitial) {
                showFloatingFeedback(
                    "🗺️ NOVO MODELO ENCONTRADO!\n+${spot.discoveryPoints} PTS (${spot.name})",
                    "#69F0AE"
                )
            }
        } else if (!isInitial) {
            showFloatingFeedback("📍 ${spot.name}", "#40C4FF")
        }

        if (sceneView != null) {
            loadEnemyModel()
        }
        updateHUD()
    }

    private fun exploreNextTouristSpot() {
        if (isGameOver) return
        val nextIndex = (currentSpotIndex + 1) % touristSpots.size
        enterTouristSpot(nextIndex, isInitial = false)
    }

    // ==================== DESIGN DE UI MOBILE ====================

    private fun createRoundedDrawable(
        fillColor: Int,
        cornerRadiusDp: Int,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Int = 0
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadius = dp(cornerRadiusDp).toFloat()
            if (strokeWidthDp > 0) {
                setStroke(dp(strokeWidthDp), strokeColor)
            }
        }
    }

    private fun createControls() {
        val parent = container?.parent as? ViewGroup ?: return
        val layer = FrameLayout(requireContext())

        // 0. Flash vermelho de dano nas bordas
        damageFlashView = View(requireContext()).apply {
            background = createRoundedDrawable(
                fillColor = Color.argb(115, 255, 23, 68),
                cornerRadiusDp = 0,
                strokeColor = Color.argb(230, 255, 23, 68),
                strokeWidthDp = 12
            )
            alpha = 0f
            visibility = View.GONE
        }
        layer.addView(damageFlashView, fullSize())

        // 1. Clarão dourado de disparo na ponta da AK-47
        muzzleFlashView = View(requireContext()).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                intArrayOf(
                    Color.argb(235, 255, 238, 88),
                    Color.argb(160, 255, 111, 0),
                    Color.TRANSPARENT
                )
            ).apply {
                shape = GradientDrawable.OVAL
            }
            visibility = View.GONE
        }
        layer.addView(
            muzzleFlashView,
            FrameLayout.LayoutParams(dp(115), dp(115), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(42)
                bottomMargin = dp(168)
            }
        )

        // 2. Mira Central Tática (Crosshair)
        val crosshairContainer = FrameLayout(requireContext())
        crosshairOuter = View(requireContext()).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.argb(215, 105, 240, 174))
            }
        }
        val centerDot = View(requireContext()).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF5252"))
            }
        }
        crosshairContainer.addView(crosshairOuter, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER))
        crosshairContainer.addView(centerDot, FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER))

        layer.addView(
            crosshairContainer,
            FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER)
        )

        // Feedback flutuante de pontos / descoberta / dano
        floatingFeedbackText = TextView(requireContext()).apply {
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFEA00"))
            setShadowLayer(6f, 2f, 2f, Color.BLACK)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        layer.addView(
            floatingFeedbackText,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                bottomMargin = dp(72)
            }
        )

        // 3. HUD Superior (Pontuação, Vidas, Ponto Turístico e Endereço Atual)
        val topContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
        }

        val mainHudCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = createRoundedDrawable(
                fillColor = Color.argb(230, 15, 19, 27),
                cornerRadiusDp = 16,
                strokeColor = Color.argb(145, 105, 240, 174),
                strokeWidthDp = 1
            )
            setPadding(dp(12), dp(8), dp(12), dp(8))
            elevation = dp(6).toFloat()
        }

        val statsRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        livesLabel = TextView(requireContext()).apply {
            text = "❤️❤️❤️"
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        waveLabel = TextView(requireContext()).apply {
            text = "🗺️ 1/${touristSpots.size}"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#40C4FF"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        scoreLabel = TextView(requireContext()).apply {
            text = "🏆 150 PTS"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFD740"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f)
        }

        timerLabel = TextView(requireContext()).apply {
            text = "⏱️ 95s"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f)
        }

        statsRow.addView(livesLabel)
        statsRow.addView(waveLabel)
        statsRow.addView(scoreLabel)
        statsRow.addView(timerLabel)

        // Nome do Ponto Turístico Atual
        spotBadgeLabel = TextView(requireContext()).apply {
            text = "🏛️ Ponto Turístico: ${touristSpots[0].name}"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#69F0AE"))
            setPadding(0, dp(4), 0, dp(1))
        }

        // Endereço Atual na Tela (Requisito obrigatório)
        addressLabel = TextView(requireContext()).apply {
            text = "📍 Endereço: ${touristSpots[0].address}"
            textSize = 11f
            setTextColor(Color.parseColor("#ECEFF1"))
            maxLines = 2
        }

        mainHudCard.addView(statsRow)
        mainHudCard.addView(spotBadgeLabel)
        mainHudCard.addView(addressLabel)
        topContainer.addView(mainHudCard)

        // Card de Vida do Guardião / Monstro do Ponto Turístico
        bossCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = createRoundedDrawable(
                fillColor = Color.argb(215, 46, 14, 20),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#FF5252"),
                strokeWidthDp = 1
            )
            setPadding(dp(12), dp(5), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(5)
            }
        }

        bossNameLabel = TextView(requireContext()).apply {
            text = "${touristSpots[0].monsterTitle} — HP: 50/50"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FF8A80"))
            gravity = Gravity.CENTER
        }

        bossHealthBar = ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply {
            max = enemyMaxHp
            progress = enemyHp
            progressTintList = ColorStateList.valueOf(Color.parseColor("#FF1744"))
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(80, 255, 255, 255))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(5)
            ).apply {
                topMargin = dp(3)
            }
        }

        bossCard?.addView(bossNameLabel)
        bossCard?.addView(bossHealthBar)
        topContainer.addView(bossCard)

        layer.addView(
            topContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // 4. Painel de Ações FPS + Explorador de Pontos Turísticos (Inferior Esquerdo)
        val bottomActionContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }

        val ammoBadgeRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }

        ammoLabel = TextView(requireContext()).apply {
            text = "🔫 AK-47: 30/30"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = createRoundedDrawable(
                fillColor = Color.argb(220, 22, 28, 38),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#FFD740"),
                strokeWidthDp = 1
            )
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

        comboLabel = TextView(requireContext()).apply {
            text = "🔥 2x"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFAB00"))
            background = createRoundedDrawable(
                fillColor = Color.argb(220, 45, 25, 10),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#FFAB00"),
                strokeWidthDp = 1
            )
            setPadding(dp(9), dp(5), dp(9), dp(5))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(6)
            }
        }

        ammoBadgeRow.addView(ammoLabel)
        ammoBadgeRow.addView(comboLabel)
        bottomActionContainer.addView(ammoBadgeRow)

        val btnShoot = Button(requireContext()).apply {
            text = "💥 ATIRAR (AK-47)"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = createRoundedDrawable(
                fillColor = Color.parseColor("#D50000"),
                cornerRadiusDp = 14,
                strokeColor = Color.parseColor("#FFCDD2"),
                strokeWidthDp = 1
            )
            setPadding(dp(18), dp(10), dp(18), dp(10))
            elevation = dp(6).toFloat()
            setOnClickListener { fireWeapon() }
        }

        val btnExplore = Button(requireContext()).apply {
            text = "🧭 PRÓXIMO PONTO TURÍSTICO"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            background = createRoundedDrawable(
                fillColor = Color.parseColor("#69F0AE"),
                cornerRadiusDp = 12,
                strokeColor = Color.WHITE,
                strokeWidthDp = 1
            )
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { exploreNextTouristSpot() }
        }

        val btnReload = Button(requireContext()).apply {
            text = "🔄 RECARREGAR"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = createRoundedDrawable(
                fillColor = Color.parseColor("#1565C0"),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#90CAF9"),
                strokeWidthDp = 1
            )
            setPadding(dp(14), dp(7), dp(14), dp(7))
            setOnClickListener { reloadWeapon() }
        }

        val btnMargin = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(6)
        }

        bottomActionContainer.addView(btnShoot, btnMargin)
        bottomActionContainer.addView(btnExplore, btnMargin)
        bottomActionContainer.addView(btnReload, btnMargin)

        layer.addView(
            bottomActionContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                leftMargin = dp(12)
                bottomMargin = dp(134)
            }
        )

        // 5. Barra de Status Inferior
        val statusPill = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = createRoundedDrawable(
                fillColor = Color.argb(185, 20, 25, 30),
                cornerRadiusDp = 10
            )
        }

        statusText = TextView(requireContext()).apply {
            text = "Preparando caçada nos pontos turísticos…"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }

        statusPill.addView(statusText)

        layer.addView(
            statusPill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply {
                leftMargin = dp(12)
                rightMargin = dp(12)
                bottomMargin = dp(84)
            }
        )

        // 6. TELA DE GAME OVER / VITÓRIA
        gameOverOverlay = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(242, 10, 12, 18))
            setPadding(dp(22), dp(22), dp(22), dp(22))
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }

        val endCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createRoundedDrawable(
                fillColor = Color.parseColor("#1A202C"),
                cornerRadiusDp = 22,
                strokeColor = Color.parseColor("#FF5252"),
                strokeWidthDp = 2
            )
            setPadding(dp(22), dp(26), dp(22), dp(26))
            elevation = dp(12).toFloat()
        }

        gameOverTitleText = TextView(requireContext()).apply {
            text = "💀 GAME OVER"
            setTextColor(Color.parseColor("#FF5252"))
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        gameOverReasonBadge = TextView(requireContext()).apply {
            text = "MOTIVO DA DERROTA: Você perdeu todas as 3 vidas!"
            setTextColor(Color.parseColor("#FFCDD2"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = createRoundedDrawable(
                fillColor = Color.argb(180, 183, 28, 28),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#FF8A80"),
                strokeWidthDp = 1
            )
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(16)
            }
        }

        gameOverStatsText = TextView(requireContext()).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = createRoundedDrawable(
                fillColor = Color.parseColor("#11151D"),
                cornerRadiusDp = 14
            )
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }

        val btnRestart = Button(requireContext()).apply {
            text = "🔁 JOGAR NOVAMENTE"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            textSize = 16f
            background = createRoundedDrawable(
                fillColor = Color.parseColor("#FFAB00"),
                cornerRadiusDp = 16
            )
            setPadding(dp(30), dp(14), dp(30), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(22)
            }
            setOnClickListener { restartGame() }
        }

        endCard.addView(gameOverTitleText)
        endCard.addView(gameOverReasonBadge)
        endCard.addView(gameOverStatsText)
        endCard.addView(btnRestart)

        gameOverOverlay?.addView(
            endCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        layer.addView(gameOverOverlay, fullSize())

        parent.addView(layer, fullSize())
        overlay = layer

        parent.findViewById<View>(R.id.titleImage)?.bringToFront()
        placeButton?.bringToFront()

        updateHUD()
    }

    private fun updateHUD() {
        val currentSpot = touristSpots[currentSpotIndex]

        val heartsText = buildString {
            repeat(lives) { append("❤️") }
            repeat((INITIAL_LIVES - lives).coerceAtLeast(0)) { append("🖤") }
        }
        livesLabel?.text = heartsText

        waveLabel?.text = "🗺️ ${discoveredSpotIds.size}/${touristSpots.size} LOCAIS"
        scoreLabel?.text = "🏆 $score PTS"
        timerLabel?.text = "⏱️ ${timeLeftSeconds}s"
        timerLabel?.setTextColor(
            if (timeLeftSeconds <= 15) Color.parseColor("#FF5252") else Color.WHITE
        )

        spotBadgeLabel?.text = "🏛️ Local: ${currentSpot.name} (+${currentSpot.discoveryPoints} pts)"
        addressLabel?.text = "📍 Endereço: $currentAddressText"

        ammoLabel?.text = when {
            isReloading -> "⏳ RECARREGANDO..."
            ammo > 0 -> "🔫 AK-47: $ammo/$maxAmmo"
            else -> "⚠️ SEM BALAS!"
        }
        ammoLabel?.setTextColor(if (ammo <= 5) Color.parseColor("#FF5252") else Color.WHITE)

        if (combo > 1) {
            comboLabel?.visibility = View.VISIBLE
            comboLabel?.text = "🔥 ${combo}x"
        } else {
            comboLabel?.visibility = View.GONE
        }

        bossNameLabel?.text = "${currentSpot.monsterTitle} — HP: $enemyHp / $enemyMaxHp"
        bossHealthBar?.max = enemyMaxHp
        bossHealthBar?.progress = enemyHp
    }

    private fun showFloatingFeedback(message: String, colorHex: String) {
        if (isGameOver) return
        val label = floatingFeedbackText ?: return
        label.text = message
        label.setTextColor(Color.parseColor(colorHex))
        label.alpha = 1f
        label.translationY = 0f
        label.visibility = View.VISIBLE

        label.animate()
            .translationY(-dp(48).toFloat())
            .alpha(0f)
            .setDuration(750L)
            .withEndAction {
                label.visibility = View.GONE
            }
            .start()
    }

    private fun triggerDamageFlash() {
        val flash = damageFlashView ?: return
        flash.visibility = View.VISIBLE
        flash.alpha = 0.90f
        flash.animate()
            .alpha(0f)
            .setDuration(400L)
            .withEndAction {
                flash.visibility = View.GONE
            }
            .start()
    }

    private fun triggerMuzzleFlashAndRecoil() {
        muzzleFlashView?.let { flash ->
            flash.visibility = View.VISIBLE
            flash.alpha = 0.95f
            flash.scaleX = 0.8f
            flash.scaleY = 0.8f
            flash.animate()
                .alpha(0f)
                .scaleX(1.35f)
                .scaleY(1.35f)
                .setDuration(90L)
                .withEndAction {
                    flash.visibility = View.GONE
                }
                .start()
        }

        crosshairOuter?.let { ring ->
            ring.scaleX = 1.35f
            ring.scaleY = 1.35f
            ring.animate()
                .scaleX(1.0f)
                .scaleY(1.0f)
                .setDuration(120L)
                .start()
        }

        weaponNode?.let { ak ->
            val restPos = Position(0.24f, -0.24f, -0.55f)
            val restRot = Rotation(0f, 175f, 0f)

            ak.position = Position(0.24f, -0.20f, -0.45f)
            ak.rotation = Rotation(-9f, 175f, 0f)

            viewLifecycleOwner.lifecycleScope.launch {
                delay(80L)
                if (weaponNode === ak && !isGameOver) {
                    ak.position = restPos
                    ak.rotation = restRot
                }
            }
        }

        enemyNode?.let { monster ->
            val origPos = monster.position
            monster.position = Position(
                origPos.x + 0.08f,
                origPos.y,
                origPos.z - 0.12f
            )
            viewLifecycleOwner.lifecycleScope.launch {
                delay(85L)
                if (enemyNode === monster && !isGameOver) {
                    monster.position = origPos
                }
            }
        }
    }

    // ==================== COMBATE FPS & PROGRESSÃO DOS PONTOS TURÍSTICOS ====================

    private fun fireWeapon() {
        if (isGameOver || isReloading) return

        if (ammo <= 0) {
            showFloatingFeedback("⚠️ PENTE VAZIO! RECARREGANDO...", "#FFAB00")
            reloadWeapon()
            return
        }

        ammo--
        shotsFired++
        playGunSound()
        triggerMuzzleFlashAndRecoil()

        val targetReady = enemyNode != null && (mode != Mode.AR || anchorNode != null)

        if (targetReady) {
            shotsHit++
            combo++
            if (combo > maxCombo) maxCombo = combo

            val isCritical = Random.nextInt(100) < 25
            val damage = if (isCritical) 25 else 12
            enemyHp = (enemyHp - damage).coerceAtLeast(0)
            score += damage * combo

            if (enemyHp <= 0) {
                kills++
                score += 200
                timeLeftSeconds += 15

                if (discoveredSpotIds.size < touristSpots.size) {
                    val nextUnvisited = touristSpots.indexOfFirst { !discoveredSpotIds.contains(it.id) }
                    val nextIdx = if (nextUnvisited >= 0) nextUnvisited else (currentSpotIndex + 1) % touristSpots.size
                    enterTouristSpot(nextIdx, isInitial = false)
                } else {
                    updateHUD()
                    triggerEndGame(
                        victory = true,
                        reason = "OBJETIVO CONCLUÍDO: Você explorou todos os ${touristSpots.size} pontos turísticos e derrotou todos os guardiões!"
                    )
                    return
                }
            } else {
                if (isCritical) {
                    showFloatingFeedback("⚡ TIRO CRÍTICO -$damage!", "#FFEA00")
                } else {
                    showFloatingFeedback("💥 -$damage HP", "#FF5252")
                }
            }
        } else {
            combo = 0
            misses++
            updateHUD()

            if (misses >= MAX_MISSES) {
                triggerEndGame(
                    victory = false,
                    reason = "MOTIVO DA DERROTA: Você atingiu o limite máximo de $MAX_MISSES erros de disparo!"
                )
                return
            } else {
                showFloatingFeedback("❌ TIRO PERDIDO! ($misses/$MAX_MISSES erros)", "#FF8A80")
            }
        }

        updateHUD()
    }

    private fun reloadWeapon() {
        if (isGameOver || isReloading || ammo == maxAmmo) return
        isReloading = true
        updateHUD()
        showFloatingFeedback("🔄 RECARREGANDO AK-47...", "#40C4FF")

        weaponNode?.let { ak ->
            ak.rotation = Rotation(25f, 160f, -20f)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            delay(850L)
            if (isGameOver) return@launch
            ammo = maxAmmo
            isReloading = false
            weaponNode?.let { ak ->
                ak.position = Position(0.24f, -0.24f, -0.55f)
                ak.rotation = Rotation(0f, 175f, 0f)
            }
            updateHUD()
            showFloatingFeedback("✅ AK-47 PRONTA (30/30)!", "#69F0AE")
        }
    }

    private fun startGameLoops() {
        stopGameLoops()

        gameTimer = object : CountDownTimer((timeLeftSeconds * 1000).toLong(), 1000) {
            override fun onTick(millisUntilFinished: Long) {
                if (isGameOver) {
                    cancel()
                    return
                }
                timeLeftSeconds = (millisUntilFinished / 1000).toInt()
                updateHUD()
            }

            override fun onFinish() {
                if (isGameOver) return
                timeLeftSeconds = 0
                updateHUD()
                triggerEndGame(
                    victory = false,
                    reason = "MOTIVO DA DERROTA: O tempo acabou antes de você concluir a exploração!"
                )
            }
        }.start()

        val runnable = object : Runnable {
            override fun run() {
                if (isGameOver) return

                val targetActive = enemyNode != null && (mode != Mode.AR || anchorNode != null)
                if (targetActive) {
                    lives = (lives - 1).coerceAtLeast(0)
                    combo = 0
                    triggerDamageFlash()
                    updateHUD()

                    if (lives <= 0) {
                        triggerEndGame(
                            victory = false,
                            reason = "MOTIVO DA DERROTA: Você perdeu todas as 3 vidas nos ataques dos guardiões!"
                        )
                        return
                    } else {
                        showFloatingFeedback("💔 VOCÊ SOFREU UM ATAQUE! Restam $lives vida(s)!", "#FF1744")
                    }
                }
                enemyAttackHandler.postDelayed(this, 6500)
            }
        }
        enemyAttackRunnable = runnable
        enemyAttackHandler.postDelayed(runnable, 6500)
    }

    private fun stopGameLoops() {
        gameTimer?.cancel()
        gameTimer = null
        enemyAttackRunnable?.let {
            enemyAttackHandler.removeCallbacks(it)
        }
        enemyAttackRunnable = null
        weaponSwayJob?.cancel()
        weaponSwayJob = null
    }

    private fun triggerEndGame(victory: Boolean, reason: String) {
        if (isGameOver) return
        isGameOver = true

        stopGameLoops()
        enemyNode?.isEditable = false
        placeButton?.isEnabled = false

        val accuracy = if (shotsFired > 0) (shotsHit * 100) / shotsFired else 0

        if (victory) {
            gameOverTitleText?.text = "🏆 VITÓRIA!"
            gameOverTitleText?.setTextColor(Color.parseColor("#69F0AE"))
            gameOverReasonBadge?.setTextColor(Color.parseColor("#C8E6C9"))
            gameOverReasonBadge?.background = createRoundedDrawable(
                fillColor = Color.argb(180, 27, 94, 32),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#69F0AE"),
                strokeWidthDp = 1
            )
        } else {
            gameOverTitleText?.text = "💀 GAME OVER"
            gameOverTitleText?.setTextColor(Color.parseColor("#FF5252"))
            gameOverReasonBadge?.setTextColor(Color.parseColor("#FFCDD2"))
            gameOverReasonBadge?.background = createRoundedDrawable(
                fillColor = Color.argb(190, 183, 28, 28),
                cornerRadiusDp = 12,
                strokeColor = Color.parseColor("#FF8A80"),
                strokeWidthDp = 1
            )
        }

        gameOverReasonBadge?.text = reason

        gameOverStatsText?.text = """
            🏆 Pontuação Total: $score pts
            🗺️ Pontos Turísticos Descobertos: ${discoveredSpotIds.size} / ${touristSpots.size}
            ❤️ Vidas Restantes: $lives / $INITIAL_LIVES
            🐺 Guardiões Abatidos: $kills
            🎯 Precisão de Tiro: $accuracy%
        """.trimIndent()

        gameOverOverlay?.visibility = View.VISIBLE
        gameOverOverlay?.bringToFront()
    }

    private fun restartGame() {
        score = 0
        lives = INITIAL_LIVES
        misses = 0
        ammo = maxAmmo
        isReloading = false
        kills = 0
        combo = 0
        maxCombo = 0
        shotsFired = 0
        shotsHit = 0
        timeLeftSeconds = 95
        isGameOver = false
        discoveredSpotIds.clear()

        gameOverOverlay?.visibility = View.GONE
        placeButton?.isEnabled = true

        enterTouristSpot(0, isInitial = true)
        loadFirstPersonWeapon()
        updateHUD()
        startGameLoops()
    }

    // ==================== ÁUDIO DINÂMICO ====================

    private fun startBackgroundAudio() {
        val ctx = context ?: return
        val bgResId = resources.getIdentifier("sound1", "raw", ctx.packageName)
        if (bgResId != 0) {
            if (bgMediaPlayer == null) {
                try {
                    bgMediaPlayer = MediaPlayer.create(ctx, bgResId)?.apply {
                        isLooping = true
                        setVolume(0.45f, 0.45f)
                        start()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            } else if (bgMediaPlayer?.isPlaying == false) {
                bgMediaPlayer?.start()
            }
        }
    }

    private fun playGunSound() {
        val ctx = context ?: return
        val gunResId = resources.getIdentifier("gun1", "raw", ctx.packageName)
        if (gunResId != 0) {
            try {
                val gunPlayer = MediaPlayer.create(ctx, gunResId)
                gunPlayer?.setOnCompletionListener { mp ->
                    mp.release()
                }
                gunPlayer?.start()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // ==================== CENA 3D (AK-47 EM 1ª PESSOA + INIMIGOS) ====================

    private fun isEmulator(): Boolean {
        return Build.FINGERPRINT.startsWith("generic") ||
                Build.FINGERPRINT.startsWith("unknown") ||
                Build.MODEL.contains("google_sdk", ignoreCase = true) ||
                Build.MODEL.contains("Emulator", ignoreCase = true) ||
                Build.MODEL.contains("Android SDK built for", ignoreCase = true) ||
                Build.PRODUCT.contains("sdk", ignoreCase = true) ||
                Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
                Build.HARDWARE.contains("ranchu", ignoreCase = true)
    }

    private fun checkAvailability() {
        availabilityJob?.cancel()

        if (isEmulator()) {
            requestMode(useAr = false)
            return
        }

        val expected = generation
        var resolved = false

        availabilityJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(AVAILABILITY_TIMEOUT_MS)
            if (!resolved && container != null && expected == generation) {
                resolved = true
                requestMode(useAr = false)
            }
        }

        try {
            ArCoreApk.getInstance()
                .checkAvailabilityAsync(requireContext()) { availability ->
                    activity?.runOnUiThread {
                        if (!resolved && container != null && expected == generation) {
                            resolved = true
                            availabilityJob?.cancel()
                            availabilityJob = null
                            val installed = availability == ArCoreApk.Availability.SUPPORTED_INSTALLED
                            requestMode(useAr = installed)
                        }
                    }
                }
        } catch (_: Exception) {
            if (!resolved && container != null && expected == generation) {
                resolved = true
                availabilityJob?.cancel()
                availabilityJob = null
                requestMode(useAr = false)
            }
        }
    }

    private fun requestMode(useAr: Boolean) {
        pendingAr = useAr

        val cameraPermitted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        val locationPermitted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (locationPermitted) {
            startLocationTracking()
        }

        when {
            !cameraPermitted || !locationPermitted -> {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.CAMERA,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
            useAr -> startAr()
            else -> startPreview(useCamera = true)
        }
    }

    private fun startAr() {
        val host = container ?: return

        clearScene()
        mode = Mode.AR

        val expected = generation
        statusText?.text = "Aponte a câmera para o chão para invocar o guardião."

        placeButton?.apply {
            text = "Posicionar"
            isEnabled = false
        }

        try {
            val ar = ARSceneView(requireContext())
            arView = ar
            sceneView = ar

            ar.configureSession { _, config ->
                config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                config.lightEstimationMode = Config.LightEstimationMode.DISABLED
            }

            ar.onSessionFailed = {
                host.post {
                    if (container != null && expected == generation && mode == Mode.AR) {
                        startPreview(useCamera = true)
                    }
                }
            }

            ar.onSessionUpdated = { _, frame ->
                if (expected == generation && mode == Mode.AR && !isGameOver) {
                    arTracking = frame.camera.trackingState == TrackingState.TRACKING

                    if (anchorNode == null) {
                        placementHit =
                            if (arTracking && ar.width > 0 && ar.height > 0) {
                                frame.hitTest(ar.width / 2f, ar.height / 2f)
                                    .firstOrNull { hit ->
                                        val plane = hit.trackable as? Plane
                                        plane != null &&
                                                plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                                                plane.isPoseInPolygon(hit.hitPose)
                                    }
                            } else {
                                null
                            }

                        val ready = placementHit != null && enemyNode != null
                        placeButton?.isEnabled = ready
                        statusText?.text =
                            if (ready) "Superfície detectada! Toque em Posicionar."
                            else "Movimente o aparelho para detectar o chão."
                    }
                }
            }

            ar.lifecycle = viewLifecycleOwner.lifecycle
            host.addView(ar, fullSize())

            startArWatchdog(expected)
            loadFirstPersonWeapon()
            loadEnemyModel()

        } catch (_: Exception) {
            startPreview(useCamera = true)
        }
    }

    private fun startArWatchdog(expected: Int) {
        arWatchdogJob?.cancel()

        arWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            var withoutTrackingMs = 0L
            var lastTime = SystemClock.elapsedRealtime()

            while (isActive) {
                delay(500L)
                if (container == null || expected != generation || mode != Mode.AR) return@launch

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastTime
                lastTime = now

                val resumed = viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (!resumed || arTracking) withoutTrackingMs = 0L else withoutTrackingMs += elapsed

                if (withoutTrackingMs >= AR_TIMEOUT_MS) {
                    startPreview(useCamera = true)
                    return@launch
                }
            }
        }
    }

    private fun startPreview(useCamera: Boolean) {
        val host = container ?: return

        clearScene()
        mode = if (useCamera) Mode.CAMERA else Mode.STATIC

        placeButton?.apply {
            text = "Centralizar"
            isEnabled = false
        }

        statusText?.text = if (useCamera) {
            "Explore os pontos turísticos e derrote os guardiões com a AK-47!"
        } else {
            "Modo Arena Turística FPS"
        }

        host.setBackgroundColor(Color.rgb(24, 30, 40))

        val cameraView = if (useCamera) {
            PreviewView(requireContext()).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
                host.addView(this, fullSize())
            }
        } else {
            null
        }

        try {
            val scene = SceneView(
                context = requireContext(),
                isOpaque = !useCamera
            )

            scene.lifecycle = viewLifecycleOwner.lifecycle
            scene.cameraNode.position = Position(0f, 0f, 3f)
            scene.cameraNode.lookAt(Position(0f, 0f, 0f))

            sceneView = scene
            host.addView(scene, fullSize())

            loadFirstPersonWeapon()
            loadEnemyModel()

            if (cameraView != null) {
                openCamera(cameraView)
            }
        } catch (_: Exception) {
            statusText?.text = "Não foi possível iniciar a cena 3D."
        }
    }

    private fun openCamera(previewView: PreviewView) {
        val context = context ?: return
        val expected = generation
        val owner = viewLifecycleOwner

        startCameraWatchdog(expected)

        try {
            val future = ProcessCameraProvider.getInstance(context)

            future.addListener({
                if (container == null || expected != generation || mode != Mode.CAMERA) return@addListener

                try {
                    val provider = future.get()
                    val selector = when {
                        provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> {
                            startPreview(useCamera = false)
                            return@addListener
                        }
                    }

                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)

                    cameraProvider = provider
                    cameraPreview = preview

                    previewView.previewStreamState.observe(owner) { state ->
                        if (expected == generation && mode == Mode.CAMERA) {
                            cameraStreaming = state == PreviewView.StreamState.STREAMING
                        }
                    }

                    provider.bindToLifecycle(owner, selector, preview)
                } catch (_: Exception) {
                    if (expected == generation && container != null) startPreview(useCamera = false)
                }
            }, ContextCompat.getMainExecutor(context))
        } catch (_: Exception) {
            if (expected == generation && container != null) startPreview(useCamera = false)
        }
    }

    private fun startCameraWatchdog(expected: Int) {
        cameraWatchdogJob?.cancel()

        cameraWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            var withoutCameraMs = 0L
            var lastTime = SystemClock.elapsedRealtime()

            while (isActive) {
                delay(500L)
                if (container == null || expected != generation || mode != Mode.CAMERA) return@launch

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastTime
                lastTime = now

                val resumed = viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (!resumed || cameraStreaming) withoutCameraMs = 0L else withoutCameraMs += elapsed

                if (withoutCameraMs >= CAMERA_TIMEOUT_MS) {
                    startPreview(useCamera = false)
                    return@launch
                }
            }
        }
    }

    private fun loadFirstPersonWeapon() {
        val scene = sceneView ?: return
        val location = modelLocation(weaponFileName) ?: return

        weaponLoadJob?.cancel()
        weaponSwayJob?.cancel()
        removeWeapon()

        val expected = generation

        weaponLoadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val instance = scene.modelLoader.loadModelInstance(location)
                if (expected != generation || sceneView !== scene || instance == null) return@launch

                val akNode = ModelNode(
                    modelInstance = instance,
                    scaleToUnits = 0.42f,
                    centerOrigin = Position(0f, 0f, 0f)
                ).apply {
                    position = Position(0.24f, -0.24f, -0.55f)
                    rotation = Rotation(0f, 175f, 0f)
                    isEditable = false
                }

                weaponNode = akNode
                scene.cameraNode.addChildNode(akNode)

                weaponSwayJob = viewLifecycleOwner.lifecycleScope.launch {
                    var tick = 0f
                    while (isActive && weaponNode === akNode) {
                        delay(40L)
                        if (!isGameOver && !isReloading) {
                            tick += 0.12f
                            val offsetY = sin(tick) * 0.008f
                            val offsetX = sin(tick * 0.5f) * 0.006f
                            akNode.position = Position(0.24f + offsetX, -0.24f + offsetY, -0.55f)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun loadEnemyModel() {
        val scene = sceneView ?: return
        val location = modelLocation(currentEnemyFile)

        if (location == null) {
            statusText?.text = "Modelo não encontrado: $currentEnemyFile"
            placeButton?.isEnabled = false
            return
        }

        loadJob?.cancel()
        removeEnemyModel()

        val expected = generation
        val expectedModel = ++modelGeneration
        val isAr = mode == Mode.AR
        val fileName = currentEnemyFile

        placeButton?.isEnabled = false

        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val instance = scene.modelLoader.loadModelInstance(location)

                if (expected != generation || expectedModel != modelGeneration || sceneView !== scene) {
                    return@launch
                }

                if (instance == null) {
                    statusText?.text = "Não foi possível abrir o modelo."
                    return@launch
                }

                val scaleSize = when {
                    isAr -> 0.55f
                    fileName.contains("minotauro", ignoreCase = true) -> 1.80f
                    else -> 1.45f
                }

                val node = ModelNode(
                    modelInstance = instance,
                    scaleToUnits = scaleSize,
                    centerOrigin = Position(0f, 0f, 0f)
                )

                node.isEditable = !isGameOver
                node.onSingleTapConfirmed = {
                    if (!isGameOver) {
                        fireWeapon()
                    }
                    true
                }

                enemyNode = node

                if (!isAr) {
                    scene.addChildNode(node)
                    placeButton?.isEnabled = !isGameOver
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (expected == generation && expectedModel == modelGeneration) {
                    statusText?.text = "Erro ao carregar: $fileName"
                }
            }
        }
    }

    private fun placeModel() {
        if (isGameOver) return
        val ar = arView ?: return

        if (anchorNode != null) {
            loadEnemyModel()
            return
        }

        val hit = placementHit ?: return
        val model = enemyNode ?: return

        try {
            val anchor = AnchorNode(
                engine = ar.engine,
                anchor = hit.createAnchor()
            )

            anchor.addChildNode(model)
            ar.addChildNode(anchor)

            anchorNode = anchor
            placementHit = null

            placeButton?.apply {
                text = "Reposicionar"
                isEnabled = true
            }

            statusText?.text = "Guardião invocado! Atire para derrotá-lo!"
        } catch (_: Exception) {
            statusText?.text = "Não foi possível posicionar. Tente outra superfície."
        }
    }

    private fun modelLocation(fileName: String): String? {
        val context = context ?: return null

        try {
            context.assets.open(fileName).use { }
            return fileName
        } catch (_: Exception) {
        }

        val file = File(context.filesDir, fileName)
        return if (file.isFile) Uri.fromFile(file).toString() else null
    }

    private fun removeWeapon() {
        val scene = sceneView
        weaponNode?.let { ak ->
            runCatching {
                scene?.cameraNode?.removeChildNode(ak)
                ak.destroy()
            }
        }
        weaponNode = null
    }

    private fun removeEnemyModel() {
        val scene = sceneView

        enemyNode?.let { model ->
            runCatching {
                anchorNode?.removeChildNode(model)
                scene?.removeChildNode(model)
                model.destroy()
            }
        }
        enemyNode = null

        anchorNode?.let { anchor ->
            runCatching {
                scene?.removeChildNode(anchor)
                anchor.anchor.detach()
                anchor.destroy()
            }
        }
        anchorNode = null
        placementHit = null

        if (mode == Mode.AR) {
            placeButton?.text = "Posicionar"
        }
    }

    private fun clearScene() {
        generation++
        modelGeneration++

        arWatchdogJob?.cancel()
        arWatchdogJob = null

        cameraWatchdogJob?.cancel()
        cameraWatchdogJob = null

        loadJob?.cancel()
        loadJob = null

        weaponLoadJob?.cancel()
        weaponLoadJob = null

        weaponSwayJob?.cancel()
        weaponSwayJob = null

        cameraPreview?.let { preview ->
            runCatching { cameraProvider?.unbind(preview) }
        }
        cameraPreview = null
        cameraProvider = null

        arTracking = false
        cameraStreaming = false

        removeWeapon()
        removeEnemyModel()

        sceneView?.let { scene ->
            runCatching {
                scene.lifecycle = null
                scene.destroy()
            }
        }
        sceneView = null
        arView = null

        container?.removeAllViews()
    }

    private fun fullSize() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    override fun onDestroyView() {
        availabilityJob?.cancel()
        availabilityJob = null

        stopLocationTracking()
        stopGameLoops()

        bgMediaPlayer?.stop()
        bgMediaPlayer?.release()
        bgMediaPlayer = null

        clearScene()

        overlay?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        overlay = null
        statusText = null
        placeButton = null
        container = null
        livesLabel = null
        waveLabel = null
        scoreLabel = null
        timerLabel = null
        addressLabel = null
        spotBadgeLabel = null
        ammoLabel = null
        comboLabel = null
        bossCard = null
        bossNameLabel = null
        bossHealthBar = null
        crosshairOuter = null
        muzzleFlashView = null
        damageFlashView = null
        floatingFeedbackText = null
        gameOverOverlay = null

        pendingAr = false
        mode = Mode.CHECKING

        super.onDestroyView()
    }
}