package com.trailnav.offline.car

import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.R
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.AppLocaleHelper
import com.trailnav.offline.data.nav.AddressSearchResult
import com.trailnav.offline.data.repository.TrailRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Android Auto address, place, lake, park, coordinate, and saved-waypoint search screen.
 * Uses SearchTemplate so drivers can type or voice-search a destination directly on Android Auto
 * and immediately launch turn-by-turn or off-road navigation.
 */
class CarSearchScreen(
    carContext: CarContext,
    private val repository: TrailRepository,
    private val surfaceRenderer: CarMapSurfaceRenderer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var waypointsJob: Job? = null
    private var searchJob: Job? = null
    private var savedWaypoints: List<WaypointEntity> = emptyList()
    private var searchResults: List<AddressSearchResult> = emptyList()
    private var currentQuery: String = ""
    private var isLoading: Boolean = false
    private var hasSearched: Boolean = false

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        waypointsJob?.cancel()
        waypointsJob = scope.launch {
            repository.waypoints.collect { list ->
                savedWaypoints = list
                if (currentQuery.isBlank()) {
                    invalidate()
                }
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        waypointsJob?.cancel()
        waypointsJob = null
    }

    override fun onDestroy(owner: LifecycleOwner) {
        waypointsJob?.cancel()
        searchJob?.cancel()
        scope.cancel()
    }

    private val searchCallback = object : SearchTemplate.SearchCallback {
        override fun onSearchTextChanged(searchText: String) {
            val trimmed = searchText.trim()
            currentQuery = trimmed
            searchJob?.cancel()

            if (trimmed.isEmpty()) {
                isLoading = false
                hasSearched = false
                searchResults = emptyList()
                invalidate()
                return
            }

            if (trimmed.length < 2) {
                isLoading = false
                invalidate()
                return
            }

            searchJob = scope.launch {
                delay(450L)
                runSearch(trimmed, showSpinner = false)
            }
        }

        override fun onSearchSubmitted(searchText: String) {
            val trimmed = searchText.trim()
            currentQuery = trimmed
            searchJob?.cancel()
            if (trimmed.isEmpty()) {
                isLoading = false
                hasSearched = false
                searchResults = emptyList()
                invalidate()
                return
            }
            searchJob = scope.launch {
                runSearch(trimmed, showSpinner = true)
            }
        }
    }

    private suspend fun runSearch(query: String, showSpinner: Boolean) {
        if (showSpinner) {
            isLoading = true
            invalidate()
        }
        val results = runCatching { repository.searchAddresses(query) }.getOrDefault(emptyList())
        if (currentQuery != query) return
        searchResults = results
        hasSearched = true
        isLoading = false
        invalidate()
    }

    private fun startNavigationTo(
        name: String,
        latitude: Double,
        longitude: Double,
        waypointId: Long? = null
    ) {
        val resCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
        CarToast.makeText(carContext, resCtx.getString(R.string.car_finding_routes, name), CarToast.LENGTH_SHORT).show()
        screenManager.popToRoot()
        repository.setActiveDestination(name, latitude, longitude, waypointId)
    }

    override fun onGetTemplate(): Template {
        val resCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
        val builder = SearchTemplate.Builder(searchCallback)
            .setHeaderAction(Action.BACK)
            .setSearchHint(resCtx.getString(R.string.car_search_hint))
            .setShowKeyboardByDefault(true)

        if (isLoading) {
            // Car App Library forbids setting an ItemList while loading is true
            return builder.setLoading(true).build()
        }

        val telemetry = repository.telemetry.value
        val units = repository.settings.value.unitSystem
        val listBuilder = ItemList.Builder()

        if (currentQuery.isBlank()) {
            listBuilder.setNoItemsMessage(resCtx.getString(R.string.car_search_prompt))
            savedWaypoints.take(6).forEach { wpt ->
                val distMeters = GpxParser.haversineMeters(
                    telemetry.latitude, telemetry.longitude,
                    wpt.latitude, wpt.longitude
                )
                val carDist = CarNavigationMapper.toCarDistance(distMeters, units)
                val subtitle = SpannableString("   • ${wpt.category}").apply {
                    setSpan(DistanceSpan.create(carDist), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                }
                listBuilder.addItem(
                    Row.Builder()
                        .setTitle(wpt.name)
                        .addText(subtitle)
                        .setOnClickListener {
                            startNavigationTo(wpt.name, wpt.latitude, wpt.longitude, wpt.id)
                        }
                        .build()
                )
            }
        } else {
            listBuilder.setNoItemsMessage(
                if (hasSearched) "No matches found for \"$currentQuery\"" else "Press search to find \"$currentQuery\""
            )
            searchResults.take(6).forEach { result ->
                val distMeters = GpxParser.haversineMeters(
                    telemetry.latitude, telemetry.longitude,
                    result.latitude, result.longitude
                )
                val carDist = CarNavigationMapper.toCarDistance(distMeters, units)
                val detail = result.subtitle.ifBlank { result.source }
                val line = SpannableString("   • $detail").apply {
                    setSpan(DistanceSpan.create(carDist), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                }
                val matchedWaypointId = if (result.source == "Saved Waypoint") {
                    savedWaypoints.firstOrNull {
                        it.name == result.title &&
                            kotlin.math.abs(it.latitude - result.latitude) < 1e-4 &&
                            kotlin.math.abs(it.longitude - result.longitude) < 1e-4
                    }?.id
                } else {
                    null
                }
                listBuilder.addItem(
                    Row.Builder()
                        .setTitle(result.title)
                        .addText(line)
                        .setOnClickListener {
                            startNavigationTo(result.title, result.latitude, result.longitude, matchedWaypointId)
                        }
                        .build()
                )
            }
        }

        return builder
            .setLoading(false)
            .setItemList(listBuilder.build())
            .build()
    }
}
