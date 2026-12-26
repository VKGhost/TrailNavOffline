package com.trailnav.offline.car

import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarLocation
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.PlaceListNavigationTemplate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.R
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.UnitSystem
import com.trailnav.offline.data.repository.TrailRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Secondary Android Auto screen using PlaceListNavigationTemplate to display
 * saved local waypoints and trailheads from offline Room storage.
 */
class TrailListScreen(
    carContext: CarContext,
    private val repository: TrailRepository,
    private val surfaceRenderer: CarMapSurfaceRenderer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var waypoints: List<WaypointEntity> = emptyList()

    init {
        lifecycle.addObserver(this)
        scope.launch {
            repository.waypoints.collect { list ->
                waypoints = list
                invalidate()
            }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        scope.cancel()
    }

    @Suppress("DEPRECATION")
    override fun onGetTemplate(): Template {
        val telemetry = repository.telemetry.value
        val units = repository.settings.value.unitSystem

        val listBuilder = ItemList.Builder()
            .setNoItemsMessage("No saved waypoints or trailheads yet. Add them in TrailNav on your phone.")

        // Car templates cap list length (typically 6 items for driving safety)
        waypoints.take(6).forEach { wpt ->
            val distMeters = GpxParser.haversineMeters(
                telemetry.latitude, telemetry.longitude,
                wpt.latitude, wpt.longitude
            )
            val carDistance = when (units) {
                UnitSystem.METRIC -> {
                    if (distMeters >= 1000.0) {
                        Distance.create(distMeters / 1000.0, Distance.UNIT_KILOMETERS)
                    } else {
                        Distance.create(distMeters, Distance.UNIT_METERS)
                    }
                }
                UnitSystem.IMPERIAL -> {
                    Distance.create(distMeters / 1609.344, Distance.UNIT_MILES)
                }
            }

            val subtitle = SpannableString("   • ${wpt.category}").apply {
                setSpan(DistanceSpan.create(carDistance), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            }

            val place = Place.Builder(CarLocation.create(wpt.latitude, wpt.longitude))
                .setMarker(PlaceMarker.Builder().build())
                .build()

            listBuilder.addItem(
                Row.Builder()
                    .setTitle(wpt.name)
                    .addText(subtitle)
                    .setBrowsable(false)
                    .setMetadata(Metadata.Builder().setPlace(place).build())
                    .setOnClickListener {
                        surfaceRenderer.focusLocation(wpt.latitude, wpt.longitude, 15.0)
                        screenManager.pop()
                    }
                    .build()
            )
        }

        return PlaceListNavigationTemplate.Builder()
            .setTitle(carContext.getString(R.string.car_trails_title))
            .setHeaderAction(Action.BACK)
            .setItemList(listBuilder.build())
            .build()
    }
}
