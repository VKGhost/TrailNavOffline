package com.trailnav.offline.car

import android.app.Presentation
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.widget.FrameLayout
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.maps.MapStyleBuilder
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.NavigationViewMode
import com.trailnav.offline.data.model.RoutePreviewState
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.nav.NavigationGuidance
import com.trailnav.offline.data.repository.TrackRenderData
import com.trailnav.offline.data.repository.TrailRepository
import com.trailnav.offline.ui.components.MapOverlayRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.math.abs

/**
 * Renders the live offline MapLibre map onto the Android Auto head unit surface via
 * SurfaceCallback -> VirtualDisplay -> Presentation -> MapView(textureMode = true).
 *
 * Automatically enters 3D tilted course-up Driving Navigation Mode whenever navigation
 * is started (from either Android Auto or the phone), and supports Overview route framing.
 * Hardened against wireless Android Auto disconnects and mid-handshake surface teardown.
 */
class CarMapSurfaceRenderer(
    private val carContext: CarContext,
    private val repository: TrailRepository
) : SurfaceCallback, DefaultLifecycleObserver {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var isDestroyed: Boolean = false
    private var onSurfaceUiReady: (() -> Unit)? = null

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: CarMapPresentation? = null
    private var mapView: MapView? = null
    private var telemetryOverlay: CarTelemetryOverlayView? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var mapLibreMap: MapLibreMap? = null
    private var loadedStyle: Style? = null
    private var appliedStyleJson: String? = null
    private var followGps: Boolean = true
    private var observersJob: Job? = null

    private var lastVisibleArea: Rect? = null
    private var lastStableArea: Rect? = null
    private var lastNotifiedVisibleSize: Pair<Int, Int>? = null
    private var latestTracks: List<TrackRenderData> = emptyList()
    private var latestWaypoints: List<WaypointEntity> = emptyList()
    private var latestConnectWaypoints: Boolean = false
    private var lastObservedDestination: ActiveDestination? = null
    private var lastObservedNavMode: NavigationViewMode = NavigationViewMode.OVERVIEW
    private var lastFramedPreviewKey: String? = null

    fun setOnSurfaceUiReadyListener(listener: (() -> Unit)?) {
        onSurfaceUiReady = listener
    }

    fun attachToHost() {
        runCatching {
            MapLibre.getInstance(carContext.applicationContext)
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        }.onFailure {
            Log.w(TAG, "Failed to attach surface callback to host: ${it.message}")
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        mainHandler.post {
            if (!isDestroyed) {
                runCatching { mapView?.onStart() }
            }
        }
    }

    override fun onResume(owner: LifecycleOwner) {
        mainHandler.post {
            if (!isDestroyed) {
                runCatching {
                    mapView?.onStart()
                    mapView?.onResume()
                }
            }
        }
    }

    override fun onPause(owner: LifecycleOwner) {
        mainHandler.post {
            runCatching { mapView?.onPause() }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        isDestroyed = true
        onSurfaceUiReady = null
        mainHandler.removeCallbacksAndMessages(null)
        runCatching {
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(null)
        }
        releaseSurface()
        scope.cancel()
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        mainHandler.post {
            if (isDestroyed) return@post
            val surface = surfaceContainer.surface ?: return@post
            if (!surface.isValid) {
                Log.w(TAG, "Ignoring invalid Android Auto surface during disconnect/reconnect")
                return@post
            }
            val width = surfaceContainer.width.coerceAtLeast(1)
            val height = surfaceContainer.height.coerceAtLeast(1)
            val dpi = surfaceContainer.dpi.coerceAtLeast(120)

            releaseSurface()
            surfaceWidth = width
            surfaceHeight = height

            val created = runCatching {
                val displayManager = carContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
                val vd = displayManager.createVirtualDisplay(
                    "TrailNavCarDisplay",
                    width,
                    height,
                    dpi,
                    surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                )
                virtualDisplay = vd

                val pres = CarMapPresentation(carContext, vd.display) { createdMapView, createdHud ->
                    if (isDestroyed) return@CarMapPresentation
                    mapView = createdMapView
                    telemetryOverlay = createdHud
                    createdHud.update(repository.telemetry.value, repository.settings.value)
                    createdHud.applySafeAreas(lastVisibleArea, lastStableArea, surfaceWidth, surfaceHeight)
                    createdMapView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                        if (v.width > 0 && v.height > 0) {
                            surfaceWidth = v.width
                            surfaceHeight = v.height
                            telemetryOverlay?.applySafeAreas(lastVisibleArea, lastStableArea, v.width, v.height)
                        }
                    }
                    runCatching {
                        createdMapView.onCreate(null)
                        createdMapView.onStart()
                        createdMapView.onResume()
                        createdMapView.getMapAsync { map ->
                            if (!isDestroyed) {
                                configureCarMap(map)
                            }
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "MapView initialization failed on car surface: ${err.message}")
                    }
                }
                presentation = pres
                pres.show()
                true
            }.onFailure { err ->
                Log.w(TAG, "Failed to bind Android Auto MapLibre surface: ${err.message}")
                releaseSurface()
            }.getOrDefault(false)

            if (created) {
                Log.i(TAG, "Android Auto MapLibre surface ready (${width}x${height} @ ${dpi}dpi)")
                onSurfaceUiReady?.invoke()
            }
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        mainHandler.post { releaseSurface() }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        mainHandler.post {
            if (isDestroyed) return@post
            lastVisibleArea = Rect(visibleArea)
            applySafeAreaUpdate()

            // When Coolwalk transitions from dashboard tile -> full-screen (or initializes visible area),
            // nudge the Car Screen once so ActionStrip & MapActionStrip buttons bind immediately.
            val newSize = visibleArea.width() to visibleArea.height()
            val prevSize = lastNotifiedVisibleSize
            val changedMeaningfully = prevSize == null ||
                abs(newSize.first - prevSize.first) >= 48 ||
                abs(newSize.second - prevSize.second) >= 48
            if (changedMeaningfully && newSize.first > 0 && newSize.second > 0) {
                lastNotifiedVisibleSize = newSize
                onSurfaceUiReady?.invoke()
            }
        }
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        mainHandler.post {
            if (isDestroyed) return@post
            lastStableArea = Rect(stableArea)
            applySafeAreaUpdate()
        }
    }

    private fun applySafeAreaUpdate() {
        val view = mapView
        val rootW = view?.width?.takeIf { it > 0 } ?: surfaceWidth
        val rootH = view?.height?.takeIf { it > 0 } ?: surfaceHeight
        telemetryOverlay?.applySafeAreas(lastVisibleArea, lastStableArea, rootW, rootH)
        val map = mapLibreMap ?: return
        val dest = repository.activeDestination.value
        val mode = repository.navigationMode.value
        val preview = repository.routePreview.value
        if (preview != null && !preview.isLoading && preview.candidates.isNotEmpty()) {
            animatePreviewRoutesCamera(map, repository.telemetry.value, preview)
        } else if (dest != null && mode == NavigationViewMode.DRIVING && followGps) {
            animateDrivingCamera(
                map = map,
                telemetry = repository.telemetry.value,
                dest = dest,
                route = repository.activeRoute.value,
                liveNav = repository.liveNavigation.value,
                durationMs = 260
            )
        } else {
            applyBaseVisiblePadding(map)
        }
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        mainHandler.post {
            followGps = false
            mapLibreMap?.scrollBy(-distanceX, -distanceY, 0)
        }
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        mainHandler.post {
            val map = mapLibreMap ?: return@post
            val currentZoom = map.cameraPosition.zoom
            val delta = kotlin.math.ln(scaleFactor.toDouble()) / kotlin.math.ln(2.0)
            val nextZoom = (currentZoom + delta).coerceIn(2.0, 20.0)
            map.moveCamera(CameraUpdateFactory.zoomTo(nextZoom))
        }
    }

    fun zoomIn() {
        mainHandler.post {
            mapLibreMap?.animateCamera(CameraUpdateFactory.zoomIn(), 250)
        }
    }

    fun zoomOut() {
        mainHandler.post {
            mapLibreMap?.animateCamera(CameraUpdateFactory.zoomOut(), 250)
        }
    }

    /**
     * Switches the Android Auto map immediately into active 3D driving navigation follow mode.
     */
    fun enterNavigationMode() {
        mainHandler.post {
            followGps = true
            val map = mapLibreMap ?: return@post
            val dest = repository.activeDestination.value
            if (dest != null) {
                animateDrivingCamera(
                    map = map,
                    telemetry = repository.telemetry.value,
                    dest = dest,
                    route = repository.activeRoute.value,
                    liveNav = repository.liveNavigation.value,
                    durationMs = 450
                )
            }
        }
    }

    fun recenterOnGps() {
        mainHandler.post {
            followGps = true
            val map = mapLibreMap ?: return@post
            val t = repository.telemetry.value
            val dest = repository.activeDestination.value
            if (dest != null && repository.navigationMode.value == NavigationViewMode.DRIVING) {
                animateDrivingCamera(
                    map = map,
                    telemetry = t,
                    dest = dest,
                    route = repository.activeRoute.value,
                    liveNav = repository.liveNavigation.value,
                    durationMs = 350
                )
            } else {
                val pad = computeBasePadding()
                runCatching {
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(t.latitude.coerceIn(-85.0, 85.0), t.longitude.coerceIn(-180.0, 180.0)))
                                .zoom(14.5)
                                .tilt(0.0)
                                .bearing(0.0)
                                .padding(pad[0], pad[1], pad[2], pad[3])
                                .build()
                        ),
                        400
                    )
                }
            }
        }
    }

    fun focusLocation(latitude: Double, longitude: Double, zoom: Double = 14.5) {
        mainHandler.post {
            followGps = false
            val pad = computeBasePadding()
            runCatching {
                mapLibreMap?.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(latitude.coerceIn(-85.0, 85.0), longitude.coerceIn(-180.0, 180.0)))
                            .zoom(zoom)
                            .tilt(0.0)
                            .bearing(0.0)
                            .padding(pad[0], pad[1], pad[2], pad[3])
                            .build()
                    ),
                    450
                )
            }
        }
    }

    private fun configureCarMap(map: MapLibreMap) {
        mapLibreMap = map
        map.uiSettings.apply {
            isLogoEnabled = false
            isAttributionEnabled = false
            isCompassEnabled = true
        }
        val t = repository.telemetry.value
        val dest = repository.activeDestination.value
        val mode = repository.navigationMode.value
        lastObservedDestination = dest
        lastObservedNavMode = mode

        if (dest != null && mode == NavigationViewMode.DRIVING) {
            followGps = true
            animateDrivingCamera(
                map = map,
                telemetry = t,
                dest = dest,
                route = repository.activeRoute.value,
                liveNav = repository.liveNavigation.value,
                durationMs = 0
            )
        } else {
            val pad = computeBasePadding()
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(t.latitude.coerceIn(-85.0, 85.0), t.longitude.coerceIn(-180.0, 180.0)))
                .zoom(13.0)
                .padding(pad[0], pad[1], pad[2], pad[3])
                .build()
        }

        startObservingRepository(map)
    }

    private fun startObservingRepository(map: MapLibreMap) {
        observersJob?.cancel()
        observersJob = scope.launch {
            launch {
                combine(repository.telemetry, repository.settings) { telemetry, settings ->
                    telemetry to settings
                }.collect { (telemetry, settings) ->
                    telemetryOverlay?.update(telemetry, settings)
                }
            }
            launch {
                combine(
                    repository.settings,
                    repository.activeMapPacks,
                    repository.styleRevision
                ) { settings, packs, rev ->
                    MapStyleBuilder.buildStyleJson(settings.mapStylePreset, packs, repository.mbTilesServer, rev)
                }.collect { json ->
                    if (json != appliedStyleJson) {
                        appliedStyleJson = json
                        loadedStyle = null
                        map.setStyle(Style.Builder().fromJson(json)) { style ->
                            if (isDestroyed) return@setStyle
                            MapOverlayRenderer.ensureOverlayLayers(style)
                            MapOverlayRenderer.updateTracks(style, latestTracks)
                            MapOverlayRenderer.updateWaypoints(style, latestWaypoints, latestConnectWaypoints)
                            val dest = repository.activeDestination.value
                            val route = repository.activeRoute.value
                            val preview = repository.routePreview.value
                            val altRoutes = preview?.candidates
                                ?.filterIndexed { idx, _ -> idx != preview.selectedIndex }
                                .orEmpty()
                            val telemetry = repository.telemetry.value
                            val liveNav = repository.liveNavigation.value
                                ?: NavigationGuidance.computeLiveState(telemetry, dest, route)
                            val arrowHeading = if (telemetry.speedMps > 1.2f) {
                                telemetry.bearingDegrees
                            } else {
                                liveNav?.targetBearingDegrees
                            }
                            MapOverlayRenderer.updateDestination(style, dest, route, telemetry, altRoutes)
                            MapOverlayRenderer.updateGpsPuck(style, telemetry, arrowHeading)
                            loadedStyle = style
                        }
                    }
                }
            }
            launch {
                repository.renderableTracks.collect { tracks ->
                    latestTracks = tracks
                    loadedStyle?.takeIf { it.isFullyLoaded }?.let { MapOverlayRenderer.updateTracks(it, tracks) }
                }
            }
            launch {
                combine(repository.waypoints, repository.settings) { waypoints, settings ->
                    waypoints to settings.connectWaypointsAsRoute
                }.collect { (waypoints, connectRoute) ->
                    latestWaypoints = waypoints
                    latestConnectWaypoints = connectRoute
                    loadedStyle?.takeIf { it.isFullyLoaded }?.let {
                        MapOverlayRenderer.updateWaypoints(it, waypoints, connectRoute)
                    }
                }
            }
            launch {
                combine(
                    repository.activeDestination,
                    repository.activeRoute,
                    repository.liveNavigation,
                    repository.routePreview,
                    repository.navigationMode,
                    repository.telemetry
                ) { values ->
                    CarNavRenderState(
                        destination = values[0] as ActiveDestination?,
                        route = values[1] as ComputedRoute?,
                        liveNav = values[2] as LiveNavigationState?,
                        routePreview = values[3] as RoutePreviewState?,
                        navMode = values[4] as NavigationViewMode,
                        telemetry = values[5] as TelemetryState
                    )
                }.collect { state ->
                    val dest = state.destination
                    val route = state.route
                    val preview = state.routePreview
                    val navMode = state.navMode
                    val telemetry = state.telemetry
                    val liveNav = state.liveNav ?: NavigationGuidance.computeLiveState(telemetry, dest, route)
                    val arrowHeading = if (telemetry.speedMps > 1.2f) {
                        telemetry.bearingDegrees
                    } else {
                        liveNav?.targetBearingDegrees
                    }
                    val altRoutes = preview?.candidates
                        ?.filterIndexed { idx, _ -> idx != preview.selectedIndex }
                        .orEmpty()

                    loadedStyle?.takeIf { it.isFullyLoaded }?.let {
                        MapOverlayRenderer.updateDestination(it, dest, route, telemetry, altRoutes)
                        MapOverlayRenderer.updateGpsPuck(it, telemetry, arrowHeading)
                    }

                    // While choosing among the 3 preview routes, frame all candidate routes cleanly
                    if (preview != null) {
                        if (!preview.isLoading && preview.candidates.isNotEmpty()) {
                            val key = "${preview.destination.name}:${preview.candidates.size}:${preview.candidates.firstOrNull()?.distanceMeters?.toInt()}"
                            if (key != lastFramedPreviewKey) {
                                lastFramedPreviewKey = key
                                followGps = false
                                animatePreviewRoutesCamera(map, telemetry, preview)
                            }
                        }
                        lastObservedDestination = dest
                        lastObservedNavMode = navMode
                        return@collect
                    } else {
                        lastFramedPreviewKey = null
                    }

                    val destChanged = dest != lastObservedDestination
                    val modeChanged = navMode != lastObservedNavMode
                    val wasNavigating = lastObservedDestination != null
                    lastObservedDestination = dest
                    lastObservedNavMode = navMode

                    // Whenever a new destination is started (from Phone OR Auto), force Auto into active driving follow
                    if (destChanged && dest != null && navMode == NavigationViewMode.DRIVING) {
                        followGps = true
                        animateDrivingCamera(map, telemetry, dest, route, liveNav, durationMs = 450)
                        return@collect
                    }

                    // Transition to Overview Mode while navigating: flatten tilt & frame route
                    if (modeChanged && navMode == NavigationViewMode.OVERVIEW && dest != null) {
                        followGps = false
                        animateOverviewCamera(map, telemetry, dest, route)
                        return@collect
                    }

                    // Transition back to Driving Mode from Overview
                    if (modeChanged && navMode == NavigationViewMode.DRIVING && dest != null) {
                        followGps = true
                        animateDrivingCamera(map, telemetry, dest, route, liveNav, durationMs = 450)
                        return@collect
                    }

                    // Navigation ended: flatten camera cleanly back to 2D North-up
                    if (destChanged && dest == null && wasNavigating) {
                        followGps = true
                        val pad = computeBasePadding()
                        runCatching {
                            map.animateCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder()
                                        .target(
                                            LatLng(
                                                telemetry.latitude.coerceIn(-85.0, 85.0),
                                                telemetry.longitude.coerceIn(-180.0, 180.0)
                                            )
                                        )
                                        .zoom(14.0)
                                        .tilt(0.0)
                                        .bearing(0.0)
                                        .padding(pad[0], pad[1], pad[2], pad[3])
                                        .build()
                                ),
                                450
                            )
                        }
                        return@collect
                    }

                    if (!followGps || !telemetry.latitude.isFinite() || !telemetry.longitude.isFinite()) {
                        return@collect
                    }

                    if (dest != null && navMode == NavigationViewMode.DRIVING) {
                        animateDrivingCamera(map, telemetry, dest, route, liveNav, durationMs = 300)
                    } else if (telemetry.hasFix) {
                        runCatching {
                            map.animateCamera(
                                CameraUpdateFactory.newLatLng(
                                    LatLng(
                                        telemetry.latitude.coerceIn(-85.0, 85.0),
                                        telemetry.longitude.coerceIn(-180.0, 180.0)
                                    )
                                ),
                                280
                            )
                        }
                    }
                }
            }
        }
    }

    private fun animateDrivingCamera(
        map: MapLibreMap,
        telemetry: TelemetryState,
        dest: ActiveDestination,
        route: ComputedRoute?,
        liveNav: LiveNavigationState?,
        durationMs: Int
    ) {
        if (!telemetry.latitude.isFinite() || !telemetry.longitude.isFinite()) return
        val effectiveNav = liveNav ?: NavigationGuidance.computeLiveState(telemetry, dest, route)
        val arrowHeading = if (telemetry.speedMps > 1.2f) {
            telemetry.bearingDegrees
        } else {
            effectiveNav?.targetBearingDegrees
        }
        val courseBearing = (arrowHeading ?: telemetry.bearingDegrees).toDouble()
        val speedKmh = telemetry.speedMps * 3.6f
        val drivingZoom = when {
            speedKmh > 85f -> 14.6
            speedKmh > 45f -> 15.4
            else -> 16.0
        }
        val pad = computeDrivingPadding()
        val position = CameraPosition.Builder()
            .target(LatLng(telemetry.latitude.coerceIn(-85.0, 85.0), telemetry.longitude.coerceIn(-180.0, 180.0)))
            .zoom(drivingZoom)
            .tilt(50.0)
            .bearing(courseBearing)
            .padding(pad[0], pad[1], pad[2], pad[3])
            .build()

        runCatching {
            if (durationMs <= 0) {
                map.cameraPosition = position
            } else {
                map.animateCamera(CameraUpdateFactory.newCameraPosition(position), durationMs)
            }
        }
    }

    private fun animateOverviewCamera(
        map: MapLibreMap,
        telemetry: TelemetryState,
        dest: ActiveDestination,
        route: ComputedRoute?
    ) {
        val points = mutableListOf<LatLng>()
        if (telemetry.latitude.isFinite() && telemetry.longitude.isFinite()) {
            points.add(LatLng(telemetry.latitude.coerceIn(-85.0, 85.0), telemetry.longitude.coerceIn(-180.0, 180.0)))
        }
        route?.points?.take(200)?.forEach { (lat, lon) ->
            if (lat.isFinite() && lon.isFinite()) {
                points.add(LatLng(lat.coerceIn(-85.0, 85.0), lon.coerceIn(-180.0, 180.0)))
            }
        }
        if (dest.latitude.isFinite() && dest.longitude.isFinite()) {
            points.add(LatLng(dest.latitude.coerceIn(-85.0, 85.0), dest.longitude.coerceIn(-180.0, 180.0)))
        }

        val pad = computeBasePadding()
        runCatching {
            if (points.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(points).build()
                val intPad = intArrayOf(
                    (pad[0] + 60).toInt(),
                    (pad[1] + 60).toInt(),
                    (pad[2] + 60).toInt(),
                    (pad[3] + 60).toInt()
                )
                val boundsCam = map.getCameraForLatLngBounds(bounds, intPad)
                val targetPos = if (boundsCam != null) {
                    CameraPosition.Builder(boundsCam)
                        .tilt(0.0)
                        .bearing(0.0)
                        .padding(pad[0], pad[1], pad[2], pad[3])
                        .build()
                } else {
                    CameraPosition.Builder(map.cameraPosition)
                        .tilt(0.0)
                        .bearing(0.0)
                        .padding(pad[0], pad[1], pad[2], pad[3])
                        .build()
                }
                map.animateCamera(CameraUpdateFactory.newCameraPosition(targetPos), 550)
            }
        }
    }

    private fun animatePreviewRoutesCamera(
        map: MapLibreMap,
        telemetry: TelemetryState,
        preview: RoutePreviewState
    ) {
        val points = mutableListOf<LatLng>()
        if (telemetry.latitude.isFinite() && telemetry.longitude.isFinite()) {
            points.add(LatLng(telemetry.latitude.coerceIn(-85.0, 85.0), telemetry.longitude.coerceIn(-180.0, 180.0)))
        }
        preview.candidates.forEach { candidate ->
            val step = (candidate.points.size / 60).coerceAtLeast(1)
            candidate.points.forEachIndexed { idx, (lat, lon) ->
                if (idx % step == 0 && lat.isFinite() && lon.isFinite()) {
                    points.add(LatLng(lat.coerceIn(-85.0, 85.0), lon.coerceIn(-180.0, 180.0)))
                }
            }
        }
        val dest = preview.destination
        if (dest.latitude.isFinite() && dest.longitude.isFinite()) {
            points.add(LatLng(dest.latitude.coerceIn(-85.0, 85.0), dest.longitude.coerceIn(-180.0, 180.0)))
        }
        val pad = computeBasePadding()
        runCatching {
            if (points.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(points).build()
                val intPad = intArrayOf(
                    (pad[0] + 60).toInt(),
                    (pad[1] + 60).toInt(),
                    (pad[2] + 60).toInt(),
                    (pad[3] + 60).toInt()
                )
                val boundsCam = map.getCameraForLatLngBounds(bounds, intPad)
                if (boundsCam != null) {
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(boundsCam)
                                .tilt(0.0)
                                .bearing(0.0)
                                .padding(pad[0], pad[1], pad[2], pad[3])
                                .build()
                        ),
                        500
                    )
                }
            }
        }
    }

    private fun computeBasePadding(): DoubleArray {
        val view = mapView
        val rootW = view?.width?.takeIf { it > 0 } ?: surfaceWidth
        val rootH = view?.height?.takeIf { it > 0 } ?: surfaceHeight
        val hudReservePx = (telemetryOverlay?.height?.takeIf { it > 0 } ?: 100) + 20
        if (rootW <= 0 || rootH <= 0) {
            return doubleArrayOf(0.0, 0.0, 0.0, hudReservePx.toDouble())
        }
        val safe = CarTelemetryOverlayView.resolveSafeRect(lastVisibleArea, lastStableArea, rootW, rootH)
        val left = safe.left.coerceAtLeast(0).toDouble()
        val top = safe.top.coerceAtLeast(0).toDouble()
        val right = (rootW - safe.right).coerceAtLeast(0).toDouble()
        val bottom = (rootH - safe.bottom).coerceAtLeast(0).toDouble() + hudReservePx
        return doubleArrayOf(left, top, right, bottom)
    }

    private fun computeDrivingPadding(): DoubleArray {
        val base = computeBasePadding()
        val view = mapView
        val visibleHeight = lastVisibleArea?.height()?.takeIf { it > 0 } ?: view?.height ?: 0
        // Shift GPS chevron into lower third of the unobstructed car map area for forward look-ahead
        val extraTop = (visibleHeight * 0.28).coerceAtLeast(0.0)
        return doubleArrayOf(base[0], base[1] + extraTop, base[2], base[3])
    }

    private fun applyBaseVisiblePadding(map: MapLibreMap) {
        val pad = computeBasePadding()
        runCatching {
            map.setPadding(pad[0].toInt(), pad[1].toInt(), pad[2].toInt(), pad[3].toInt())
        }
    }

    private fun releaseSurface() {
        observersJob?.cancel()
        observersJob = null
        loadedStyle = null
        appliedStyleJson = null
        mapLibreMap = null
        runCatching {
            mapView?.onPause()
            mapView?.onStop()
            mapView?.onDestroy()
        }
        mapView = null
        telemetryOverlay = null
        runCatching { presentation?.dismiss() }
        presentation = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
    }

    private data class CarNavRenderState(
        val destination: ActiveDestination?,
        val route: ComputedRoute?,
        val liveNav: LiveNavigationState?,
        val routePreview: RoutePreviewState?,
        val navMode: NavigationViewMode,
        val telemetry: TelemetryState
    )

    private class CarMapPresentation(
        context: Context,
        display: Display,
        private val onViewsCreated: (MapView, CarTelemetryOverlayView) -> Unit
    ) : Presentation(context, display) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val root = FrameLayout(context)
            val options = MapLibreMapOptions.createFromAttributes(context).apply {
                textureMode(true)
            }
            val mv = MapView(context, options)
            root.addView(
                mv,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            val hud = CarTelemetryOverlayView(context)
            root.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
            setContentView(root)
            onViewsCreated(mv, hud)
        }
    }

    companion object {
        private const val TAG = "CarMapSurfaceRenderer"
    }
}
