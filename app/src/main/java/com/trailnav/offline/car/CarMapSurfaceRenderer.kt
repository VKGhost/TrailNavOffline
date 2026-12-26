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
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.data.maps.MapStyleBuilder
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
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Renders the live offline MapLibre map onto the Android Auto head unit surface via
 * SurfaceCallback -> VirtualDisplay -> Presentation -> MapView(textureMode = true).
 */
class CarMapSurfaceRenderer(
    private val carContext: CarContext,
    private val repository: TrailRepository
) : SurfaceCallback, DefaultLifecycleObserver {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: CarMapPresentation? = null
    private var mapView: MapView? = null
    private var mapLibreMap: MapLibreMap? = null
    private var loadedStyle: Style? = null
    private var appliedStyleJson: String? = null
    private var followGps: Boolean = true
    private var observersJob: Job? = null

    fun attachToHost() {
        MapLibre.getInstance(carContext.applicationContext)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        releaseSurface()
        scope.cancel()
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        mainHandler.post {
            val surface = surfaceContainer.surface ?: return@post
            val width = surfaceContainer.width.coerceAtLeast(1)
            val height = surfaceContainer.height.coerceAtLeast(1)
            val dpi = surfaceContainer.dpi.coerceAtLeast(120)

            releaseSurface()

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

            val pres = CarMapPresentation(carContext, vd.display) { createdMapView ->
                mapView = createdMapView
                createdMapView.onCreate(null)
                createdMapView.onStart()
                createdMapView.onResume()
                createdMapView.getMapAsync { map ->
                    configureCarMap(map)
                }
            }
            presentation = pres
            pres.show()
            Log.i(TAG, "Android Auto MapLibre surface ready (${width}x${height} @ ${dpi}dpi)")
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        mainHandler.post { releaseSurface() }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        mainHandler.post {
            val map = mapLibreMap ?: return@post
            val view = mapView ?: return@post
            if (view.width > 0 && view.height > 0) {
                val left = visibleArea.left.coerceAtLeast(0)
                val top = visibleArea.top.coerceAtLeast(0)
                val right = (view.width - visibleArea.right).coerceAtLeast(0)
                val bottom = (view.height - visibleArea.bottom).coerceAtLeast(0)
                map.setPadding(left, top, right, bottom)
            }
        }
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        // Handled through visibleArea padding updates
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

    fun recenterOnGps() {
        mainHandler.post {
            followGps = true
            val t = repository.telemetry.value
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(t.latitude, t.longitude))
                        .zoom(14.5)
                        .build()
                ),
                450
            )
        }
    }

    fun focusLocation(latitude: Double, longitude: Double, zoom: Double = 14.5) {
        mainHandler.post {
            followGps = false
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(latitude, longitude))
                        .zoom(zoom)
                        .build()
                ),
                500
            )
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
        map.cameraPosition = CameraPosition.Builder()
            .target(LatLng(t.latitude, t.longitude))
            .zoom(13.0)
            .build()

        startObservingRepository(map)
    }

    private fun startObservingRepository(map: MapLibreMap) {
        observersJob?.cancel()
        observersJob = scope.launch {
            launch {
                combine(repository.settings, repository.activeMapPack) { settings, pack ->
                    MapStyleBuilder.buildStyleJson(settings.mapStylePreset, pack, repository.mbTilesServer)
                }.collect { json ->
                    if (json != appliedStyleJson) {
                        appliedStyleJson = json
                        loadedStyle = null
                        map.setStyle(Style.Builder().fromJson(json)) { style ->
                            MapOverlayRenderer.ensureOverlayLayers(style)
                            MapOverlayRenderer.updateDestination(
                                style,
                                repository.activeDestination.value,
                                repository.activeRoute.value,
                                repository.telemetry.value
                            )
                            MapOverlayRenderer.updateGpsPuck(style, repository.telemetry.value)
                            loadedStyle = style
                        }
                    }
                }
            }
            launch {
                repository.renderableTracks.collect { tracks ->
                    loadedStyle?.let { MapOverlayRenderer.updateTracks(it, tracks) }
                }
            }
            launch {
                combine(repository.waypoints, repository.settings) { waypoints, settings ->
                    waypoints to settings.connectWaypointsAsRoute
                }.collect { (waypoints, connectRoute) ->
                    loadedStyle?.let { MapOverlayRenderer.updateWaypoints(it, waypoints, connectRoute) }
                }
            }
            launch {
                combine(
                    repository.activeDestination,
                    repository.activeRoute,
                    repository.telemetry
                ) { dest, route, telemetry ->
                    Triple(dest, route, telemetry)
                }.collect { (dest, route, telemetry) ->
                    loadedStyle?.let {
                        MapOverlayRenderer.updateDestination(it, dest, route, telemetry)
                        MapOverlayRenderer.updateGpsPuck(it, telemetry)
                    }
                    if (followGps && telemetry.hasFix) {
                        map.animateCamera(
                            CameraUpdateFactory.newLatLng(LatLng(telemetry.latitude, telemetry.longitude)),
                            400
                        )
                    }
                }
            }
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
        runCatching { presentation?.dismiss() }
        presentation = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
    }

    private class CarMapPresentation(
        context: Context,
        display: Display,
        private val onMapViewCreated: (MapView) -> Unit
    ) : Presentation(context, display) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val options = MapLibreMapOptions.createFromAttributes(context).apply {
                textureMode(true)
            }
            val mv = MapView(context, options)
            setContentView(mv)
            onMapViewCreated(mv)
        }
    }

    companion object {
        private const val TAG = "CarMapSurfaceRenderer"
    }
}
