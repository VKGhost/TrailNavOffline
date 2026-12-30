package com.trailnav.offline.car

import android.text.SpannableString
import android.text.Spanned
import androidx.activity.OnBackPressedCallback
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.DurationSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.RoutePreviewNavigationTemplate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.R
import com.trailnav.offline.data.model.AppLocaleHelper
import com.trailnav.offline.data.model.RoutePreviewState
import com.trailnav.offline.data.repository.TrailRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

/**
 * Android Auto Route Preview screen using the official [RoutePreviewNavigationTemplate].
 * Displays up to 3 selectable route options on the head unit while rendering all 3 lines
 * on the live MapLibre surface, with a live 5-second countdown to auto-start the default route.
 */
class CarRoutePreviewScreen(
    carContext: CarContext,
    private val repository: TrailRepository,
    private val surfaceRenderer: CarMapSurfaceRenderer
) : Screen(carContext), DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorJob: kotlinx.coroutines.Job? = null
    private var lastPreview: RoutePreviewState? = repository.routePreview.value

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            repository.clearActiveDestination()
            runCatching { finish() }
        }
    }

    init {
        lifecycle.addObserver(this)
        carContext.onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onStart(owner: LifecycleOwner) {
        collectorJob?.cancel()
        collectorJob = scope.launch {
            repository.routePreview.collect { preview ->
                val prev = lastPreview
                lastPreview = preview
                if (preview == null) {
                    // Countdown completed or navigation confirmed/cancelled -> close preview screen
                    if (repository.activeDestination.value != null) {
                        surfaceRenderer.enterNavigationMode()
                    }
                    runCatching { finish() }
                    return@collect
                }
                if (prev != preview) {
                    invalidate()
                }
            }
        }
        invalidate()
    }

    override fun onStop(owner: LifecycleOwner) {
        collectorJob?.cancel()
        collectorJob = null
    }

    override fun onDestroy(owner: LifecycleOwner) {
        collectorJob?.cancel()
        backCallback.remove()
        scope.cancel()
    }

    @Suppress("DEPRECATION")
    override fun onGetTemplate(): Template {
        val preview = repository.routePreview.value ?: lastPreview
        val resCtx = AppLocaleHelper.localizedContext(carContext, repository.settings.value.appLanguageCode)
        val destTitle = preview?.destination?.name ?: resCtx.getString(R.string.car_choose_route)

        val builder = RoutePreviewNavigationTemplate.Builder()
            .setTitle(destTitle)
            .setHeaderAction(Action.BACK)

        if (preview == null || preview.isLoading || preview.candidates.isEmpty()) {
            // Car App Library forbids setting ItemList or NavigateAction while loading is true
            return builder.setLoading(true).build()
        }

        val units = repository.settings.value.unitSystem
        val candidates = preview.candidates.take(3)
        val selectedIndex = preview.selectedIndex.coerceIn(0, candidates.lastIndex)

        val itemListBuilder = ItemList.Builder()
            .setSelectedIndex(selectedIndex)
            .setOnSelectedListener { index ->
                repository.selectPreviewRoute(index)
            }

        candidates.forEach { route ->
            val carDistance = CarNavigationMapper.toCarDistance(route.distanceMeters, units)
            val durationSec = route.durationSeconds?.takeIf { it.isFinite() && it >= 0.0 }?.roundToLong()

            // Every Row in RoutePreviewNavigationTemplate MUST contain a DurationSpan or DistanceSpan
            val titleSpan = if (durationSec != null) {
                SpannableString("   • ${route.label}").apply {
                    setSpan(DurationSpan.create(durationSec), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                }
            } else {
                SpannableString("   • ${route.label}").apply {
                    setSpan(DistanceSpan.create(carDistance), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                }
            }

            val detailSpan = SpannableString("   • ${route.summary}").apply {
                setSpan(DistanceSpan.create(carDistance), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            }

            itemListBuilder.addItem(
                Row.Builder()
                    .setTitle(titleSpan)
                    .addText(detailSpan)
                    .build()
            )
        }

        val countdownSec = preview.secondsRemaining.coerceAtLeast(0)
        val navigateAction = Action.Builder()
            .setTitle(resCtx.getString(R.string.car_start_countdown, countdownSec))
            .setOnClickListener {
                repository.confirmSelectedRouteAndStartNavigation()
            }
            .build()

        return builder
            .setLoading(false)
            .setItemList(itemListBuilder.build())
            .setNavigateAction(navigateAction)
            .build()
    }
}
