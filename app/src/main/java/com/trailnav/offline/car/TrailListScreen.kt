package com.trailnav.offline.car

import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarLocation
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.PlaceListNavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.R
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.AppLocaleHelper
import com.trailnav.offline.data.repository.TrailRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Secondary Android Auto screen using PlaceListNavigationTemplate to display
 * saved local waypoints and trailheads from offline Room storage.
 * Selecting a waypoint immediately starts turn-by-turn / off-road navigation to it.
 */
class TrailListScreen(
    carContext: CarContext,
    private val repository: TrailRepository,
    private val surfaceRenderer: CarMapSurfaceRenderer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var waypointsJob: kotlinx.coroutines.Job? = null
    private var waypoints: List<WaypointEntity> = emptyList()

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        waypointsJob?.cancel()
        waypointsJob = scope.launch {
            repository.waypoints.collect { list ->
                waypoints = list
                invalidate()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        waypointsJob?.cancel()
        waypointsJob = null
    }

    override fun onDestroy(owner: LifecycleOwner) {
        waypointsJob?.cancel()
        scope.cancel()
    }

    @Suppress("DEPRECATION")
    override fun onGetTemplate(): Template {
        val telemetry = repository.telemetry.value
        val settings = repository.settings.value
        val units = settings.unitSystem
        val resCtx = AppLocaleHelper.localizedContext(carContext, settings.appLanguageCode)

        val listBuilder = ItemList.Builder()
            .setNoItemsMessage(resCtx.getString(R.string.car_no_waypoints))

        // Car templates cap list length (typically 6 items for driving safety)
        waypoints.take(6).forEach { wpt ->
            val distMeters = GpxParser.haversineMeters(
                telemetry.latitude, telemetry.longitude,
                wpt.latitude, wpt.longitude
            )
            val carDistance = CarNavigationMapper.toCarDistance(distMeters, units)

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
                        val toastCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
                        CarToast.makeText(carContext, toastCtx.getString(R.string.car_finding_routes, wpt.name), CarToast.LENGTH_SHORT).show()
                        screenManager.popToRoot()
                        repository.setActiveDestination(wpt.name, wpt.latitude, wpt.longitude, wpt.id)
                    }
                    .build()
            )
        }

        val searchAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_search))
                    .build()
            )
            .setTitle(resCtx.getString(R.string.car_search))
            .setOnClickListener {
                screenManager.push(CarSearchScreen(carContext, repository, surfaceRenderer))
            }
            .build()

        return PlaceListNavigationTemplate.Builder()
            .setTitle(resCtx.getString(R.string.car_trails_title))
            .setHeaderAction(Action.BACK)
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(searchAction)
                    .build()
            )
            .setItemList(listBuilder.build())
            .build()
    }
}
