package com.trailnav.offline.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.NavigationViewMode
import com.trailnav.offline.data.model.RoutePreviewState
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.repository.MapCameraCommand
import com.trailnav.offline.data.repository.TrackRenderData
import kotlinx.coroutines.flow.SharedFlow
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

@Composable
fun MapLibreView(
    styleJson: String,
    telemetry: TelemetryState,
    tracks: List<TrackRenderData>,
    waypoints: List<WaypointEntity>,
    connectWaypointsAsRoute: Boolean,
    activeDestination: ActiveDestination?,
    activeRoute: ComputedRoute?,
    routePreview: RoutePreviewState? = null,
    liveNavigation: LiveNavigationState?,
    navigationMode: NavigationViewMode,
    followGps: Boolean,
    cameraCommands: SharedFlow<MapCameraCommand>,
    onUserPanMap: () -> Unit,
    onMapCenterChanged: (Double, Double) -> Unit,
    onMapLongClick: (Double, Double) -> Unit,
    onMapReady: (MapLibreMap) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    var appliedStyleJson by remember { mutableStateOf<String?>(null) }
    var previousNavMode by remember { mutableStateOf(navigationMode) }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Apply style whenever preset or active offline map pack changes
    LaunchedEffect(mapLibreMap, styleJson) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (appliedStyleJson == styleJson) return@LaunchedEffect
        appliedStyleJson = styleJson
        loadedStyle = null
        map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
            MapOverlayRenderer.ensureOverlayLayers(style)
            MapOverlayRenderer.updateTracks(style, tracks)
            MapOverlayRenderer.updateWaypoints(style, waypoints, connectWaypointsAsRoute)
            val altRoutes = routePreview?.candidates?.filterIndexed { idx, _ -> idx != routePreview.selectedIndex }.orEmpty()
            MapOverlayRenderer.updateDestination(style, activeDestination, activeRoute, telemetry, altRoutes)
            val arrowHeading = if (telemetry.speedMps > 1.2f) telemetry.bearingDegrees else liveNavigation?.targetBearingDegrees
            MapOverlayRenderer.updateGpsPuck(style, telemetry, arrowHeading)
            loadedStyle = style
        }
    }

    // Update live overlays cleanly without reloading the base style
    LaunchedEffect(loadedStyle, tracks) {
        loadedStyle?.takeIf { it.isFullyLoaded }?.let { MapOverlayRenderer.updateTracks(it, tracks) }
    }
    LaunchedEffect(loadedStyle, waypoints, connectWaypointsAsRoute) {
        loadedStyle?.takeIf { it.isFullyLoaded }?.let { MapOverlayRenderer.updateWaypoints(it, waypoints, connectWaypointsAsRoute) }
    }

    // Handle Driving Mode vs Overview Mode transitions (3D tilted course-up vs 2D North-up trip overview)
    LaunchedEffect(mapLibreMap, navigationMode, activeDestination, activeRoute) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (navigationMode == NavigationViewMode.OVERVIEW && previousNavMode == NavigationViewMode.DRIVING) {
            // Returning to Overview Mode: flatten tilt, North-up, and fit full route/destination
            runCatching {
                val pointsToFrame = mutableListOf<LatLng>()
                if (telemetry.latitude.isFinite() && telemetry.longitude.isFinite()) {
                    pointsToFrame.add(LatLng(telemetry.latitude.coerceIn(-85.0, 85.0), telemetry.longitude.coerceIn(-180.0, 180.0)))
                }
                activeRoute?.points?.take(200)?.forEach { (lat, lon) ->
                    if (lat.isFinite() && lon.isFinite()) {
                        pointsToFrame.add(LatLng(lat.coerceIn(-85.0, 85.0), lon.coerceIn(-180.0, 180.0)))
                    }
                }
                activeDestination?.let { d ->
                    if (d.latitude.isFinite() && d.longitude.isFinite()) {
                        pointsToFrame.add(LatLng(d.latitude.coerceIn(-85.0, 85.0), d.longitude.coerceIn(-180.0, 180.0)))
                    }
                }
                if (pointsToFrame.size >= 2) {
                    val bounds = LatLngBounds.Builder().includes(pointsToFrame).build()
                    val boundsCam = map.getCameraForLatLngBounds(bounds, intArrayOf(120, 320, 120, 260))
                    val targetPos = if (boundsCam != null) {
                        CameraPosition.Builder(boundsCam)
                            .tilt(0.0)
                            .bearing(0.0)
                            .padding(0.0, 0.0, 0.0, 0.0)
                            .build()
                    } else {
                        CameraPosition.Builder(map.cameraPosition)
                            .tilt(0.0)
                            .bearing(0.0)
                            .padding(0.0, 0.0, 0.0, 0.0)
                            .build()
                    }
                    map.animateCamera(CameraUpdateFactory.newCameraPosition(targetPos), 650)
                } else {
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(map.cameraPosition)
                                .tilt(0.0)
                                .bearing(0.0)
                                .padding(0.0, 0.0, 0.0, 0.0)
                                .build()
                        ),
                        500
                    )
                }
            }
        }
        previousNavMode = navigationMode
    }

    // Frame all candidate routes cleanly in Overview when route preview candidates arrive
    LaunchedEffect(mapLibreMap, routePreview?.destination, routePreview?.candidates) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val preview = routePreview ?: return@LaunchedEffect
        if (preview.isLoading || preview.candidates.isEmpty()) return@LaunchedEffect
        runCatching {
            val pointsToFrame = mutableListOf<LatLng>()
            if (telemetry.latitude.isFinite() && telemetry.longitude.isFinite()) {
                pointsToFrame.add(LatLng(telemetry.latitude.coerceIn(-85.0, 85.0), telemetry.longitude.coerceIn(-180.0, 180.0)))
            }
            preview.candidates.forEach { candidate ->
                val step = (candidate.points.size / 60).coerceAtLeast(1)
                candidate.points.forEachIndexed { idx, (lat, lon) ->
                    if (idx % step == 0 && lat.isFinite() && lon.isFinite()) {
                        pointsToFrame.add(LatLng(lat.coerceIn(-85.0, 85.0), lon.coerceIn(-180.0, 180.0)))
                    }
                }
            }
            val d = preview.destination
            if (d.latitude.isFinite() && d.longitude.isFinite()) {
                pointsToFrame.add(LatLng(d.latitude.coerceIn(-85.0, 85.0), d.longitude.coerceIn(-180.0, 180.0)))
            }
            if (pointsToFrame.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(pointsToFrame).build()
                val boundsCam = map.getCameraForLatLngBounds(bounds, intArrayOf(100, 260, 100, 560))
                if (boundsCam != null) {
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(boundsCam)
                                .tilt(0.0)
                                .bearing(0.0)
                                .padding(0.0, 0.0, 0.0, 0.0)
                                .build()
                        ),
                        600
                    )
                }
            }
        }
    }

    // Live GPS puck, destination/route overlay, and Driving/Overview camera follow
    LaunchedEffect(loadedStyle, activeDestination, activeRoute, routePreview, liveNavigation, telemetry, navigationMode, followGps) {
        val style = loadedStyle?.takeIf { it.isFullyLoaded }
        val arrowHeading = if (telemetry.speedMps > 1.2f) telemetry.bearingDegrees else liveNavigation?.targetBearingDegrees
        val altRoutes = routePreview?.candidates?.filterIndexed { idx, _ -> idx != routePreview.selectedIndex }.orEmpty()
        if (style != null) {
            MapOverlayRenderer.updateDestination(style, activeDestination, activeRoute, telemetry, altRoutes)
            MapOverlayRenderer.updateGpsPuck(style, telemetry, arrowHeading)
        }

        val map = mapLibreMap ?: return@LaunchedEffect
        if (routePreview != null) return@LaunchedEffect
        if (!followGps || !telemetry.latitude.isFinite() || !telemetry.longitude.isFinite()) return@LaunchedEffect

        val targetLatLng = LatLng(
            telemetry.latitude.coerceIn(-85.0, 85.0),
            telemetry.longitude.coerceIn(-180.0, 180.0)
        )

        if (navigationMode == NavigationViewMode.DRIVING) {
            val speedKmh = telemetry.speedMps * 3.6f
            val drivingZoom = when {
                speedKmh > 85f -> 14.6
                speedKmh > 45f -> 15.4
                else -> 16.0
            }
            val courseBearing = (arrowHeading ?: telemetry.bearingDegrees).toDouble()
            val topPaddingPx = (mapView.height * 0.42).coerceAtLeast(180.0)
            runCatching {
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(targetLatLng)
                            .zoom(drivingZoom)
                            .tilt(52.0)
                            .bearing(courseBearing)
                            .padding(0.0, topPaddingPx, 0.0, 0.0)
                            .build()
                    ),
                    340
                )
            }
        } else if (telemetry.hasFix) {
            runCatching {
                map.animateCamera(
                    CameraUpdateFactory.newLatLng(targetLatLng),
                    300
                )
            }
        }
    }

    // React to explicit camera focus commands (recenter, waypoint tap, map pack select)
    LaunchedEffect(mapLibreMap, cameraCommands) {
        cameraCommands.collect { cmd ->
            val map = mapLibreMap ?: return@collect
            if (!cmd.latitude.isFinite() || !cmd.longitude.isFinite()) return@collect
            val targetZoom = (cmd.zoom ?: map.cameraPosition.zoom.coerceAtLeast(12.0)).coerceIn(1.0, 19.0)
            runCatching {
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(
                                LatLng(
                                    cmd.latitude.coerceIn(-85.0, 85.0),
                                    cmd.longitude.coerceIn(-180.0, 180.0)
                                )
                            )
                            .zoom(targetZoom)
                            .tilt(0.0)
                            .bearing(0.0)
                            .padding(0.0, 0.0, 0.0, 0.0)
                            .build()
                    ),
                    600
                )
            }
        }
    }

    AndroidView(
        factory = {
            mapView.getMapAsync { map ->
                map.uiSettings.apply {
                    isCompassEnabled = false // Custom high-contrast compass in HUD
                    isLogoEnabled = false
                    isAttributionEnabled = false
                    isTiltGesturesEnabled = true
                    isRotateGesturesEnabled = true
                }
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(telemetry.latitude, telemetry.longitude))
                    .zoom(10.0)
                    .build()
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                        onUserPanMap()
                    }
                }
                map.addOnCameraIdleListener {
                    val target = map.cameraPosition.target
                    if (target != null && target.latitude.isFinite() && target.longitude.isFinite()) {
                        onMapCenterChanged(target.latitude, target.longitude)
                    }
                }
                map.addOnMapLongClickListener { latLng ->
                    onMapLongClick(latLng.latitude, latLng.longitude)
                    true
                }
                mapLibreMap = map
                onMapReady(map)
            }
            mapView
        },
        modifier = modifier
    )
}
