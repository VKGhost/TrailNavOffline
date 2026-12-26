package com.trailnav.offline.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.R
import com.trailnav.offline.data.repository.TrailRepository
import com.trailnav.offline.service.LocationTrackingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Primary Android Auto screen rendering the live offline MapLibre surface under a
 * NavigationTemplate with a minimal action strip:
 * Zoom In (+), Zoom Out (-), Recenter on GPS, and Toggle Track Recording
 * (plus access to TrailListScreen for saved waypoints & trailheads).
 */
class TrailNavCarScreen(
    carContext: CarContext,
    private val repository: TrailRepository,
    private val surfaceRenderer: CarMapSurfaceRenderer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        lifecycle.addObserver(this)
        scope.launch {
            repository.telemetry
                .map { it.isRecording }
                .distinctUntilChanged()
                .collect { invalidate() }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        scope.cancel()
    }

    override fun onGetTemplate(): Template {
        val isRecording = repository.telemetry.value.isRecording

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

        val recordAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(
                    IconCompat.createWithResource(
                        carContext,
                        if (isRecording) R.drawable.ic_car_stop else R.drawable.ic_car_record
                    )
                ).build()
            )
            .setBackgroundColor(if (isRecording) CarColor.RED else CarColor.DEFAULT)
            .setOnClickListener {
                LocationTrackingService.toggleRecording(carContext)
                invalidate()
            }
            .build()

        val trailsListAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_waypoint))
                    .build()
            )
            .setOnClickListener {
                screenManager.push(TrailListScreen(carContext, repository, surfaceRenderer))
            }
            .build()

        val builder = NavigationTemplate.Builder()

        if (carContext.carAppApiLevel >= 4) {
            // Primary strip: Zoom In (+), Zoom Out (-), Recenter, Toggle Recording
            builder.setActionStrip(
                ActionStrip.Builder()
                    .addAction(zoomInAction)
                    .addAction(zoomOutAction)
                    .addAction(recenterAction)
                    .addAction(recordAction)
                    .build()
            )
            // Secondary map strip: Saved Waypoints & Trailheads (TrailListScreen)
            builder.setMapActionStrip(
                ActionStrip.Builder()
                    .addAction(trailsListAction)
                    .build()
            )
        } else {
            // Car API < 4: single strip with core 4 actions
            builder.setActionStrip(
                ActionStrip.Builder()
                    .addAction(zoomInAction)
                    .addAction(zoomOutAction)
                    .addAction(recenterAction)
                    .addAction(recordAction)
                    .build()
            )
        }

        return builder.build()
    }
}
