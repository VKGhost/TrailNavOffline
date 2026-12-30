package com.trailnav.offline.car

import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.R
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppLocaleHelper
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.NavigationViewMode
import com.trailnav.offline.data.model.RoutePreviewState
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.model.UnitSystem
import com.trailnav.offline.data.nav.NavigationGuidance
import com.trailnav.offline.data.repository.TrailRepository
import com.trailnav.offline.service.LocationTrackingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Primary Android Auto screen rendering the live offline MapLibre surface under a
 * NavigationTemplate with:
 * - Full Android Auto Navigation Mode (RoutingInfo turn-by-turn banner, TravelEstimate ETA bar,
 *   and NavigationManager trip updates whenever navigating—started on Auto OR on phone)
 * - Address / Place / Coordinate Search (CarSearchScreen) & Saved Waypoints (TrailListScreen)
 * - Persistent ActionStrip & MapActionStrip controls visible immediately on initial open
 * - Lifecycle-safe reconnect recovery (never touches ScreenManager before ON_START, never displays
 *   phone/tablet crash popups on Android Auto)
 */
class TrailNavCarScreen(
    carContext: CarContext,
    private val repository: TrailRepository,
    private val surfaceRenderer: CarMapSurfaceRenderer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateCollectorJob: Job? = null
    private val navigationManager: NavigationManager =
        carContext.getCarService(NavigationManager::class.java)

    private var isStarted = false
    private var isNavManagerStarted = false
    private var isNavCallbackRegistered = false
    private var lastObservedDestination: ActiveDestination? = null
    private var lastPreviewActive = false
    private var lastRenderFingerprint: String = ""
    private var lastUpdateMillis: Long = 0L

    private val navCallback = object : NavigationManagerCallback {
        override fun onStopNavigation() {
            isNavManagerStarted = false
            repository.clearActiveDestination()
            if (isStarted) {
                invalidate()
            }
        }

        override fun onAutoDriveEnabled() {
            Log.i(TAG, "Android Auto auto-drive enabled")
        }
    }

    init {
        // IMPORTANT: Do NOT collect flows, access ScreenManager.top, or call invalidate() here.
        // ScreenManager has not pushed this screen yet during Session.onCreateScreen().
        lifecycle.addObserver(this)
        surfaceRenderer.setOnSurfaceUiReadyListener {
            requestSafeTemplateRefresh()
        }
    }

    override fun onCreate(owner: LifecycleOwner) {
        registerNavCallbackIfNeeded()
    }

    override fun onStart(owner: LifecycleOwner) {
        isStarted = true
        registerNavCallbackIfNeeded()
        // Reset fingerprint so initial open, app-switch return, and reconnect always push fresh UI
        lastRenderFingerprint = ""
        startStateObservation()
        invalidate()
    }

    override fun onResume(owner: LifecycleOwner) {
        // Force a fresh template bind once in foreground so ActionStrip & MapActionStrip render immediately
        requestSafeTemplateRefresh()
    }

    override fun onStop(owner: LifecycleOwner) {
        isStarted = false
        stateCollectorJob?.cancel()
        stateCollectorJob = null
    }

    override fun onDestroy(owner: LifecycleOwner) {
        isStarted = false
        surfaceRenderer.setOnSurfaceUiReadyListener(null)
        stateCollectorJob?.cancel()
        stateCollectorJob = null
        scope.cancel()
        if (isNavManagerStarted) {
            runCatching { navigationManager.navigationEnded() }
            isNavManagerStarted = false
        }
        if (isNavCallbackRegistered) {
            runCatching { navigationManager.clearNavigationManagerCallback() }
            isNavCallbackRegistered = false
        }
    }

    private fun registerNavCallbackIfNeeded() {
        if (isNavCallbackRegistered) return
        runCatching {
            navigationManager.setNavigationManagerCallback(navCallback)
            isNavCallbackRegistered = true
        }.onFailure {
            Log.w(TAG, "Failed to register NavigationManagerCallback: ${it.message}")
        }
    }

    private fun safeTopScreen(): Screen? = runCatching {
        if (screenManager.stackSize > 0) screenManager.top else null
    }.getOrNull()

    private fun requestSafeTemplateRefresh() {
        if (!isStarted || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (safeTopScreen() === this) {
            runCatching { invalidate() }
        }
    }

    private fun startStateObservation() {
        stateCollectorJob?.cancel()
        stateCollectorJob = scope.launch {
            combine(
                repository.activeDestination,
                repository.activeRoute,
                repository.liveNavigation,
                repository.routePreview,
                repository.isComputingRoute,
                repository.navigationMode,
                repository.telemetry,
                repository.settings
            ) { values ->
                val dest = values[0] as ActiveDestination?
                val route = values[1] as ComputedRoute?
                val liveNav = values[2] as LiveNavigationState?
                val preview = values[3] as RoutePreviewState?
                val computing = values[4] as Boolean
                val navMode = values[5] as NavigationViewMode
                val telemetry = values[6] as TelemetryState
                val settings = values[7] as AppSettings
                CarScreenSnapshot(
                    destination = dest,
                    route = route,
                    liveNav = liveNav,
                    routePreview = preview,
                    isComputingRoute = computing,
                    navMode = navMode,
                    telemetry = telemetry,
                    units = settings.unitSystem,
                    voiceEnabled = settings.voiceNavigationEnabled,
                    languageCode = settings.appLanguageCode
                )
            }.collect { snapshot ->
                handleStateUpdate(snapshot)
            }
        }
    }

    private fun handleStateUpdate(snapshot: CarScreenSnapshot) {
        if (!isStarted || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return

        val dest = snapshot.destination
        val previewActive = snapshot.routePreview != null
        val destChanged = dest != lastObservedDestination
        val previewEntered = previewActive && !lastPreviewActive
        val previewExitedToNav = !previewActive && lastPreviewActive && dest != null
        lastObservedDestination = dest
        lastPreviewActive = previewActive

        val topScreen = safeTopScreen()

        // When route preview starts (from Phone OR Android Auto), push native RoutePreviewNavigationTemplate
        if (previewEntered) {
            runCatching {
                if (topScreen !is CarRoutePreviewScreen) {
                    if (topScreen != null && topScreen !== this) {
                        screenManager.popToRoot()
                    }
                    screenManager.push(CarRoutePreviewScreen(carContext, repository, surfaceRenderer))
                }
            }
        } else if (previewExitedToNav || (destChanged && dest != null && !previewActive)) {
            // Route confirmed or AA reconnected during active navigation -> bring NavigationTemplate to top in 3D Driving Mode
            surfaceRenderer.enterNavigationMode()
            if (topScreen != null && topScreen !== this) {
                runCatching { screenManager.popToRoot() }
            }
        }

        val liveNav = snapshot.liveNav
            ?: NavigationGuidance.computeLiveState(snapshot.telemetry, dest, snapshot.route)
        val now = System.currentTimeMillis()
        val distBucket = liveNav?.distanceToNextTurnMeters?.let { d ->
            if (d < 200.0) d.toInt() / 5 else d.toInt() / 10
        }
        val fingerprint = buildString {
            append(dest?.name)
            append('|')
            append(dest?.latitude)
            append(',')
            append(dest?.longitude)
            append('|')
            append(previewActive)
            append('|')
            append(snapshot.isComputingRoute)
            append('|')
            append(snapshot.route?.routeId)
            append('|')
            append(snapshot.route?.isDirectFallback)
            append('|')
            append(snapshot.navMode)
            append('|')
            append(snapshot.telemetry.isRecording)
            append('|')
            append(snapshot.units)
            append('|')
            append(snapshot.voiceEnabled)
            append('|')
            append(snapshot.languageCode)
            append('|')
            append(liveNav?.upcomingManeuverIndex)
            append('|')
            append(liveNav?.nextInstruction)
            append('|')
            append(liveNav?.nextManeuverType)
            append('|')
            append(liveNav?.followingInstruction)
            append('|')
            append(distBucket)
            append('|')
            append(liveNav?.remainingDistanceMeters?.toInt()?.div(50))
        }

        val shouldPushUpdate = destChanged ||
            previewEntered ||
            previewExitedToNav ||
            fingerprint != lastRenderFingerprint ||
            (dest != null && !previewActive && now - lastUpdateMillis >= 1_000L)

        if (!shouldPushUpdate) return
        lastRenderFingerprint = fingerprint
        lastUpdateMillis = now

        syncNavigationManager(snapshot, liveNav)
        invalidate()
    }

    private fun syncNavigationManager(
        snapshot: CarScreenSnapshot,
        liveNav: LiveNavigationState?
    ) {
        val dest = snapshot.destination
        val activeNav = dest != null && snapshot.routePreview == null
        if (activeNav) {
            if (!isNavManagerStarted) {
                runCatching {
                    navigationManager.navigationStarted()
                    isNavManagerStarted = true
                }.onFailure {
                    Log.w(TAG, "navigationStarted failed: ${it.message}")
                }
            }
            if (isNavManagerStarted) {
                runCatching {
                    val trip = CarNavigationMapper.buildTrip(
                        carContext = carContext,
                        destination = dest!!,
                        route = snapshot.route,
                        liveNav = liveNav,
                        isComputingRoute = snapshot.isComputingRoute,
                        units = snapshot.units
                    )
                    navigationManager.updateTrip(trip)
                }.onFailure {
                    Log.w(TAG, "updateTrip failed: ${it.message}")
                }
            }
        } else if (isNavManagerStarted) {
            runCatching {
                navigationManager.navigationEnded()
            }.onFailure {
                Log.w(TAG, "navigationEnded failed: ${it.message}")
            }
            isNavManagerStarted = false
        }
    }

    private fun Action.Builder.applyPersistentIfSupported(): Action.Builder {
        if (carContext.carAppApiLevel >= 5) {
            setFlags(Action.FLAG_IS_PERSISTENT)
        }
        return this
    }

    override fun onGetTemplate(): Template {
        val telemetry = repository.telemetry.value
        val isRecording = telemetry.isRecording
        val dest = repository.activeDestination.value
        val route = repository.activeRoute.value
        val isComputingRoute = repository.isComputingRoute.value
        val settings = repository.settings.value
        val units = settings.unitSystem
        val resCtx = AppLocaleHelper.localizedContext(carContext, settings.appLanguageCode)
        val liveNav = repository.liveNavigation.value
            ?: NavigationGuidance.computeLiveState(telemetry, dest, route)
        val isNavigating = dest != null && repository.routePreview.value == null

        val searchAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_search))
                    .build()
            )
            .apply {
                if (!isNavigating) {
                    setTitle(resCtx.getString(R.string.car_search))
                }
            }
            .applyPersistentIfSupported()
            .setOnClickListener {
                runCatching {
                    screenManager.push(CarSearchScreen(carContext, repository, surfaceRenderer))
                }
            }
            .build()

        val trailsListAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_waypoint))
                    .build()
            )
            .applyPersistentIfSupported()
            .setOnClickListener {
                runCatching {
                    screenManager.push(TrailListScreen(carContext, repository, surfaceRenderer))
                }
            }
            .build()

        // Use icon tinting (not Action.setBackgroundColor) to satisfy ACTIONS_CONSTRAINTS_NAVIGATION
        // where custom background colors are restricted to FLAG_PRIMARY actions only.
        val recordIcon = if (isRecording) {
            CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_stop))
                .setTint(CarColor.RED)
                .build()
        } else {
            CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_record))
                .build()
        }
        val recordAction = Action.Builder()
            .setIcon(recordIcon)
            .applyPersistentIfSupported()
            .setOnClickListener {
                val starting = !repository.telemetry.value.isRecording
                LocationTrackingService.toggleRecording(carContext)
                val toastCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
                CarToast.makeText(
                    carContext,
                    toastCtx.getString(if (starting) R.string.car_recording_gpx else R.string.car_stopped_gpx),
                    CarToast.LENGTH_SHORT
                ).show()
            }
            .build()

        val voiceEnabled = settings.voiceNavigationEnabled
        val voiceIcon = CarIcon.Builder(
            IconCompat.createWithResource(
                carContext,
                if (voiceEnabled) R.drawable.ic_car_voice_on else R.drawable.ic_car_voice_off
            )
        ).apply {
            if (!voiceEnabled) {
                setTint(CarColor.YELLOW)
            }
        }.build()
        val voiceToggleAction = Action.Builder()
            .setIcon(voiceIcon)
            .applyPersistentIfSupported()
            .setOnClickListener {
                repository.toggleVoiceNavigation()
                val nowOn = repository.settings.value.voiceNavigationEnabled
                val toastCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
                CarToast.makeText(
                    carContext,
                    toastCtx.getString(if (nowOn) R.string.car_voice_on else R.string.car_voice_muted),
                    CarToast.LENGTH_SHORT
                ).show()
                invalidate()
            }
            .build()

        val stopNavAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_close))
                    .build()
            )
            .setTitle(resCtx.getString(R.string.car_exit_nav))
            .applyPersistentIfSupported()
            .setOnClickListener {
                repository.clearActiveDestination()
                val toastCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
                CarToast.makeText(carContext, toastCtx.getString(R.string.car_nav_ended), CarToast.LENGTH_SHORT).show()
            }
            .build()

        val zoomInAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_zoom_in))
                    .build()
            )
            .setOnClickListener { surfaceRenderer.zoomIn() }
            .build()

        val zoomOutAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_zoom_out))
                    .build()
            )
            .setOnClickListener { surfaceRenderer.zoomOut() }
            .build()

        val recenterAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_recenter))
                    .build()
            )
            .setOnClickListener { surfaceRenderer.recenterOnGps() }
            .build()

        val overviewToggleAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_overview))
                    .build()
            )
            .setOnClickListener {
                repository.toggleNavigationMode()
                if (repository.navigationMode.value == NavigationViewMode.DRIVING) {
                    surfaceRenderer.enterNavigationMode()
                }
            }
            .build()

        val builder = NavigationTemplate.Builder()

        // Active Navigation Mode UI: Turn-by-turn RoutingInfo card + DestinationTravelEstimate ETA bar
        if (dest != null) {
            builder.setNavigationInfo(
                CarNavigationMapper.buildRoutingInfo(
                    carContext = carContext,
                    destination = dest,
                    route = route,
                    liveNav = liveNav,
                    isComputingRoute = isComputingRoute,
                    units = units
                )
            )
            builder.setDestinationTravelEstimate(
                CarNavigationMapper.buildDestinationTravelEstimate(
                    destination = dest,
                    liveNav = liveNav,
                    units = units
                )
            )
            builder.setBackgroundColor(
                if (liveNav?.isRoadRoute == false) {
                    CarNavigationMapper.OFFROAD_BANNER_COLOR
                } else {
                    CarNavigationMapper.ROAD_BANNER_COLOR
                }
            )
        }

        if (carContext.carAppApiLevel >= 4) {
            val primaryStrip = ActionStrip.Builder()
            if (isNavigating) {
                primaryStrip
                    .addAction(stopNavAction)
                    .addAction(voiceToggleAction)
                    .addAction(searchAction)
                    .addAction(recordAction)
            } else {
                primaryStrip
                    .addAction(searchAction)
                    .addAction(trailsListAction)
                    .addAction(voiceToggleAction)
                    .addAction(recordAction)
            }
            builder.setActionStrip(primaryStrip.build())

            // Map action strip (icon-only actions per ACTIONS_CONSTRAINTS_MAP)
            val mapStrip = ActionStrip.Builder()
                .addAction(zoomInAction)
                .addAction(zoomOutAction)
                .addAction(recenterAction)
            if (isNavigating) {
                mapStrip.addAction(overviewToggleAction)
            }
            builder.setMapActionStrip(mapStrip.build())
        } else {
            val strip = ActionStrip.Builder()
            if (isNavigating) {
                strip
                    .addAction(stopNavAction)
                    .addAction(searchAction)
                    .addAction(recenterAction)
                    .addAction(recordAction)
            } else {
                strip
                    .addAction(searchAction)
                    .addAction(trailsListAction)
                    .addAction(recenterAction)
                    .addAction(recordAction)
            }
            builder.setActionStrip(strip.build())
        }

        return builder.build()
    }

    private data class CarScreenSnapshot(
        val destination: ActiveDestination?,
        val route: ComputedRoute?,
        val liveNav: LiveNavigationState?,
        val routePreview: RoutePreviewState?,
        val isComputingRoute: Boolean,
        val navMode: NavigationViewMode,
        val telemetry: TelemetryState,
        val units: UnitSystem,
        val voiceEnabled: Boolean,
        val languageCode: String
    )

    companion object {
        private const val TAG = "TrailNavCarScreen"
    }
}
