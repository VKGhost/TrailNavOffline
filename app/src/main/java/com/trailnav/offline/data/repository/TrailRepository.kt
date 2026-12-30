package com.trailnav.offline.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.trailnav.offline.data.db.OfflineMapPackEntity
import com.trailnav.offline.data.db.TrackEntity
import com.trailnav.offline.data.db.TrackPointEntity
import com.trailnav.offline.data.db.TrailDatabase
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.maps.MbTilesLocalServer
import com.trailnav.offline.data.maps.OfflineMapManager
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppLanguages
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.MapStylePreset
import com.trailnav.offline.data.model.MapUpdateState
import com.trailnav.offline.data.model.NavigationViewMode
import com.trailnav.offline.data.model.PackDownloadState
import com.trailnav.offline.data.model.RegionDetailLevel
import com.trailnav.offline.data.model.RegionSubdivision
import com.trailnav.offline.data.model.RegionalPackItem
import com.trailnav.offline.data.model.RoutePreviewState
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.model.UnitSystem
import com.trailnav.offline.data.nav.AddressSearchResult
import com.trailnav.offline.data.nav.DestinationGeocoder
import com.trailnav.offline.data.nav.NavigationGuidance
import com.trailnav.offline.data.nav.OffRouteDetector
import com.trailnav.offline.data.nav.RouteEngine
import com.trailnav.offline.data.nav.RouteProgressTracker
import com.trailnav.offline.data.nav.VoiceNavigationEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MapCameraCommand(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double? = null
)

data class TrackRenderData(
    val track: TrackEntity,
    val points: List<TrackPointEntity>
)

class TrailRepository(private val context: Context) {

    private val db = TrailDatabase.getInstance(context)
    private val dao = db.trailDao()
    val mbTilesServer = MbTilesLocalServer()
    val offlineMapManager = OfflineMapManager(context)
    val voiceNavigationEngine = VoiceNavigationEngine(context)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("trailnav_settings", Context.MODE_PRIVATE)

    private val _telemetry = MutableStateFlow(TelemetryState())
    val telemetry: StateFlow<TelemetryState> = _telemetry.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var routingJob: Job? = null
    private var previewCountdownJob: Job? = null
    private var mapUpdateJob: Job? = null
    private val routeProgressTracker = RouteProgressTracker()
    private val offRouteDetector = OffRouteDetector(
        baseThresholdMeters = 26.0,
        divergingSustainedMillis = 900L,
        sustainedOffRouteMillis = 1_500L,
        wrongWaySustainedMillis = 1_500L,
        rerouteCooldownMillis = 4_000L,
        failedRerouteCooldownMillis = 9_000L
    )
    private var routeSessionCounter = 0L

    private val _activeDestination = MutableStateFlow<ActiveDestination?>(null)
    val activeDestination: StateFlow<ActiveDestination?> = _activeDestination.asStateFlow()

    private val _activeRoute = MutableStateFlow<ComputedRoute?>(null)
    val activeRoute: StateFlow<ComputedRoute?> = _activeRoute.asStateFlow()

    private val _liveNavigation = MutableStateFlow<LiveNavigationState?>(null)
    val liveNavigation: StateFlow<LiveNavigationState?> = _liveNavigation.asStateFlow()

    private val _routePreview = MutableStateFlow<RoutePreviewState?>(null)
    val routePreview: StateFlow<RoutePreviewState?> = _routePreview.asStateFlow()

    private val _isComputingRoute = MutableStateFlow(false)
    val isComputingRoute: StateFlow<Boolean> = _isComputingRoute.asStateFlow()

    private val _navigationMode = MutableStateFlow(NavigationViewMode.OVERVIEW)
    val navigationMode: StateFlow<NavigationViewMode> = _navigationMode.asStateFlow()

    private val _styleRevision = MutableStateFlow(0)
    val styleRevision: StateFlow<Int> = _styleRevision.asStateFlow()

    private val _mapUpdateState = MutableStateFlow(MapUpdateState())
    val mapUpdateState: StateFlow<MapUpdateState> = _mapUpdateState.asStateFlow()

    private val _cameraCommands = MutableSharedFlow<MapCameraCommand>(extraBufferCapacity = 8)
    val cameraCommands: SharedFlow<MapCameraCommand> = _cameraCommands.asSharedFlow()

    private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

    val tracks: Flow<List<TrackEntity>> = dao.observeTracks()
    val waypoints: Flow<List<WaypointEntity>> = dao.observeWaypoints()
    val mapPacks: Flow<List<OfflineMapPackEntity>> = dao.observeMapPacks()
    // Every installed map pack is always active and seamlessly merged together
    val activeMapPacks: Flow<List<OfflineMapPackEntity>> = dao.observeMapPacks()
    val downloadStates: StateFlow<Map<String, PackDownloadState>> = offlineMapManager.downloads

    init {
        voiceNavigationEngine.setEnabled(_settings.value.voiceNavigationEnabled)
        syncVoiceLanguage(_settings.value)
        // Ensure any previously installed single-selection packs are all marked active & merged,
        // and auto-register any .mbtiles/.pmtiles files present in the local maps directory.
        repoScope.launch {
            runCatching {
                dao.markAllMapPacksActive()
                var addedAny = false
                offlineMapManager.scanLocalMapsDirectory().forEach { localPack ->
                    val existing = dao.findMapPackByPath(localPack.localFilePath)
                    if (existing == null) {
                        dao.insertMapPack(localPack.copy(isActive = true))
                        addedAny = true
                    }
                }
                if (addedAny) {
                    _styleRevision.update { it + 1 }
                }
            }
        }
    }

    val renderableTracks: Flow<List<TrackRenderData>> = combine(
        dao.observeTracks(),
        dao.observeAllTrackPoints()
    ) { trackList, allPoints ->
        val grouped = allPoints.groupBy { it.trackId }
        trackList.map { track ->
            TrackRenderData(track = track, points = grouped[track.id].orEmpty())
        }
    }

    private fun loadSettings(): AppSettings {
        val unitName = prefs.getString(KEY_UNIT_SYSTEM, UnitSystem.METRIC.name) ?: UnitSystem.METRIC.name
        val styleName = prefs.getString(KEY_MAP_STYLE, MapStylePreset.DARK.name) ?: MapStylePreset.DARK.name
        return AppSettings(
            unitSystem = runCatching { UnitSystem.valueOf(unitName) }.getOrDefault(UnitSystem.METRIC),
            mapStylePreset = runCatching { MapStylePreset.valueOf(styleName) }.getOrDefault(MapStylePreset.DARK),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true),
            brightnessLockEnabled = prefs.getBoolean(KEY_BRIGHTNESS_LOCK, false),
            lockedBrightness = prefs.getFloat(KEY_LOCKED_BRIGHTNESS, 0.85f),
            safTreeUri = prefs.getString(KEY_SAF_TREE_URI, null),
            connectWaypointsAsRoute = prefs.getBoolean(KEY_CONNECT_WAYPOINTS, false),
            allowHighways = prefs.getBoolean(KEY_ALLOW_HIGHWAYS, true),
            allowFerries = prefs.getBoolean(KEY_ALLOW_FERRIES, true),
            allowTolls = prefs.getBoolean(KEY_ALLOW_TOLLS, true),
            voiceNavigationEnabled = prefs.getBoolean(KEY_VOICE_NAV, true),
            appLanguageCode = prefs.getString(KEY_APP_LANGUAGE, AppLanguages.SYSTEM_CODE) ?: AppLanguages.SYSTEM_CODE,
            voiceLanguageCode = prefs.getString(KEY_VOICE_LANGUAGE, AppLanguages.FOLLOW_APP_CODE) ?: AppLanguages.FOLLOW_APP_CODE
        )
    }

    private fun effectiveVoiceLanguage(s: AppSettings = _settings.value) =
        AppLanguages.resolveEffectiveVoice(s.appLanguageCode, s.voiceLanguageCode)

    private fun syncVoiceLanguage(s: AppSettings = _settings.value): Boolean {
        val eff = effectiveVoiceLanguage(s)
        return voiceNavigationEngine.setLanguageCode(eff.code)
    }

    fun updateAppLanguage(languageCode: String) {
        prefs.edit().putString(KEY_APP_LANGUAGE, languageCode).apply()
        val updated = _settings.updateAndGet { it.copy(appLanguageCode = languageCode) }
        val voiceSupported = syncVoiceLanguage(updated)
        val effVoice = effectiveVoiceLanguage(updated)
        if (!voiceSupported) {
            postMessage("Install offline ${effVoice.englishName} voice data in Android TTS settings for native voice")
        }
        if (_activeDestination.value != null) {
            recalculateActiveRoute()
        }
    }

    fun updateVoiceLanguage(voiceLanguageCode: String) {
        prefs.edit().putString(KEY_VOICE_LANGUAGE, voiceLanguageCode).apply()
        val updated = _settings.updateAndGet { it.copy(voiceLanguageCode = voiceLanguageCode) }
        val voiceSupported = syncVoiceLanguage(updated)
        val effVoice = effectiveVoiceLanguage(updated)
        if (!voiceSupported) {
            postMessage("Install offline ${effVoice.englishName} voice data in Android TTS settings for native voice")
        }
        if (_activeDestination.value != null) {
            recalculateActiveRoute()
        }
    }

    fun testNavigationVoice() {
        val s = _settings.value
        syncVoiceLanguage(s)
        voiceNavigationEngine.testVoice(s.unitSystem)
    }

    fun updateVoiceNavigationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_NAV, enabled).apply()
        _settings.update { it.copy(voiceNavigationEnabled = enabled) }
        voiceNavigationEngine.setEnabled(enabled)
    }

    fun toggleVoiceNavigation() {
        updateVoiceNavigationEnabled(!_settings.value.voiceNavigationEnabled)
    }

    fun shutdown() {
        previewCountdownJob?.cancel()
        routingJob?.cancel()
        mapUpdateJob?.cancel()
        voiceNavigationEngine.shutdown()
        mbTilesServer.shutdown()
    }

    fun updateUnitSystem(unitSystem: UnitSystem) {
        prefs.edit().putString(KEY_UNIT_SYSTEM, unitSystem.name).apply()
        _settings.update { it.copy(unitSystem = unitSystem) }
    }

    fun updateMapStyle(preset: MapStylePreset) {
        prefs.edit().putString(KEY_MAP_STYLE, preset.name).apply()
        _settings.update { it.copy(mapStylePreset = preset) }
    }

    fun updateKeepScreenOn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
        _settings.update { it.copy(keepScreenOn = enabled) }
    }

    fun updateBrightnessLock(enabled: Boolean, level: Float = _settings.value.lockedBrightness) {
        val clamped = level.coerceIn(0.15f, 1.0f)
        prefs.edit()
            .putBoolean(KEY_BRIGHTNESS_LOCK, enabled)
            .putFloat(KEY_LOCKED_BRIGHTNESS, clamped)
            .apply()
        _settings.update { it.copy(brightnessLockEnabled = enabled, lockedBrightness = clamped) }
    }

    fun saveSafTreeUri(uriString: String) {
        prefs.edit().putString(KEY_SAF_TREE_URI, uriString).apply()
        _settings.update { it.copy(safTreeUri = uriString) }
    }

    fun updateConnectWaypointsAsRoute(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONNECT_WAYPOINTS, enabled).apply()
        _settings.update { it.copy(connectWaypointsAsRoute = enabled) }
    }

    fun updateRoutingPreferences(
        allowHighways: Boolean = _settings.value.allowHighways,
        allowFerries: Boolean = _settings.value.allowFerries,
        allowTolls: Boolean = _settings.value.allowTolls
    ) {
        prefs.edit()
            .putBoolean(KEY_ALLOW_HIGHWAYS, allowHighways)
            .putBoolean(KEY_ALLOW_FERRIES, allowFerries)
            .putBoolean(KEY_ALLOW_TOLLS, allowTolls)
            .apply()
        _settings.update {
            it.copy(
                allowHighways = allowHighways,
                allowFerries = allowFerries,
                allowTolls = allowTolls
            )
        }
        if (_activeDestination.value != null) {
            recalculateActiveRoute()
        }
    }

    fun setNavigationMode(mode: NavigationViewMode) {
        _navigationMode.value = mode
    }

    fun toggleNavigationMode() {
        _navigationMode.value = if (_navigationMode.value == NavigationViewMode.DRIVING) {
            NavigationViewMode.OVERVIEW
        } else {
            NavigationViewMode.DRIVING
        }
    }

    fun setActiveDestination(name: String, latitude: Double, longitude: Double, waypointId: Long? = null) {
        val dest = ActiveDestination(
            name = name,
            latitude = latitude,
            longitude = longitude,
            waypointId = waypointId
        )
        routingJob?.cancel()
        previewCountdownJob?.cancel()
        routeProgressTracker.reset()
        offRouteDetector.resetAll()
        voiceNavigationEngine.stopSpeaking()

        _activeDestination.value = dest
        _activeRoute.value = null
        _liveNavigation.value = null
        // Stay in Overview while presenting the 3 candidate routes & 5-second countdown
        _navigationMode.value = NavigationViewMode.OVERVIEW
        _routePreview.value = RoutePreviewState(
            destination = dest,
            candidates = emptyList(),
            selectedIndex = 0,
            secondsRemaining = ROUTE_PREVIEW_COUNTDOWN_SECONDS,
            isLoading = true
        )
        computePreviewRoutesFor(dest)
    }

    fun selectPreviewRoute(index: Int) {
        val current = _routePreview.value ?: return
        if (index !in current.candidates.indices) return
        val chosen = current.candidates[index]
        _activeRoute.value = chosen
        _routePreview.value = current.copy(
            selectedIndex = index,
            secondsRemaining = ROUTE_PREVIEW_COUNTDOWN_SECONDS
        )
        startPreviewCountdown()
    }

    fun confirmSelectedRouteAndStartNavigation() {
        val preview = _routePreview.value ?: return
        previewCountdownJob?.cancel()
        val chosen = preview.selectedRoute ?: _activeRoute.value
        _activeRoute.value = chosen
        _routePreview.value = null
        _navigationMode.value = NavigationViewMode.DRIVING
        routeProgressTracker.reset()
        offRouteDetector.resetAll()

        val dest = _activeDestination.value ?: preview.destination
        val routeKey = nextRouteSessionKey(dest, chosen)
        val liveNav = routeProgressTracker.evaluate(_telemetry.value, dest, chosen)?.liveState
        _liveNavigation.value = liveNav
        voiceNavigationEngine.announceRouteStarted(
            routeKey = routeKey,
            destination = dest,
            liveNav = liveNav,
            units = _settings.value.unitSystem,
            isRecalculated = false,
            playChimeFirst = false // Chime already played when routes were calculated
        )
    }

    fun clearActiveDestination() {
        routingJob?.cancel()
        previewCountdownJob?.cancel()
        routeProgressTracker.reset()
        offRouteDetector.resetAll()
        voiceNavigationEngine.stopSpeaking()
        voiceNavigationEngine.resetNavigationState(null)
        _activeDestination.value = null
        _activeRoute.value = null
        _liveNavigation.value = null
        _routePreview.value = null
        _isComputingRoute.value = false
        _navigationMode.value = NavigationViewMode.OVERVIEW
    }

    private fun computePreviewRoutesFor(dest: ActiveDestination) {
        routingJob?.cancel()
        routingJob = repoScope.launch {
            _isComputingRoute.value = true
            try {
                val start = _telemetry.value
                val s = _settings.value
                val headingHint = if (start.speedMps >= 2.0f) start.bearingDegrees else null
                val routeLangTag = effectiveVoiceLanguage(s).valhallaTag
                val options = RouteEngine.computeRouteOptions(
                    stops = listOf(start.latitude to start.longitude, dest.latitude to dest.longitude),
                    allowHighways = s.allowHighways,
                    allowFerries = s.allowFerries,
                    allowTolls = s.allowTolls,
                    maxRoutes = 3,
                    originHeadingDegrees = headingHint,
                    languageTag = routeLangTag
                )
                // Abort if destination changed or was cancelled while computing
                if (_activeDestination.value != dest) return@launch

                val defaultRoute = options.firstOrNull()
                _activeRoute.value = defaultRoute
                _routePreview.value = RoutePreviewState(
                    destination = dest,
                    candidates = options,
                    selectedIndex = 0,
                    secondsRemaining = ROUTE_PREVIEW_COUNTDOWN_SECONDS,
                    isLoading = false
                )
                // Chime when new route options are calculated
                voiceNavigationEngine.playRouteCalculatedChime()
                startPreviewCountdown()
            } finally {
                _isComputingRoute.value = false
            }
        }
    }

    private fun startPreviewCountdown() {
        previewCountdownJob?.cancel()
        previewCountdownJob = repoScope.launch {
            for (remaining in ROUTE_PREVIEW_COUNTDOWN_SECONDS downTo 1) {
                val current = _routePreview.value ?: return@launch
                if (current.isLoading) return@launch
                _routePreview.value = current.copy(secondsRemaining = remaining)
                delay(1_000L)
            }
            if (_routePreview.value != null && _activeDestination.value != null) {
                confirmSelectedRouteAndStartNavigation()
            }
        }
    }

    fun recalculateActiveRoute(isOffRouteReroute: Boolean = false) {
        val dest = _activeDestination.value ?: return
        // If user is still in route preview and changed routing preferences, recompute all 3 options
        if (!isOffRouteReroute && _routePreview.value != null) {
            previewCountdownJob?.cancel()
            _routePreview.value = RoutePreviewState(
                destination = dest,
                candidates = emptyList(),
                selectedIndex = 0,
                secondsRemaining = ROUTE_PREVIEW_COUNTDOWN_SECONDS,
                isLoading = true
            )
            computePreviewRoutesFor(dest)
            return
        }

        routingJob?.cancel()
        routingJob = repoScope.launch {
            _isComputingRoute.value = true
            try {
                val start = _telemetry.value
                val s = _settings.value
                val headingHint = if (start.speedMps >= 2.0f) start.bearingDegrees else null
                val routeLangTag = effectiveVoiceLanguage(s).valhallaTag
                val route = RouteEngine.computeBestRoute(
                    stops = listOf(start.latitude to start.longitude, dest.latitude to dest.longitude),
                    allowHighways = s.allowHighways,
                    allowFerries = s.allowFerries,
                    allowTolls = s.allowTolls,
                    originHeadingDegrees = headingHint,
                    languageTag = routeLangTag
                )
                if (_activeDestination.value != dest) return@launch

                if (isOffRouteReroute) {
                    // Only swap active route on off-course reroute if a valid road route was found
                    if (!route.isDirectFallback && route.points.size >= 2) {
                        routeProgressTracker.reset()
                        _activeRoute.value = route
                        offRouteDetector.reset()
                        val routeKey = nextRouteSessionKey(dest, route)
                        val liveNav = routeProgressTracker.evaluate(_telemetry.value, dest, route)?.liveState
                        _liveNavigation.value = liveNav
                        voiceNavigationEngine.announceRouteStarted(
                            routeKey = routeKey,
                            destination = dest,
                            liveNav = liveNav,
                            units = s.unitSystem,
                            isRecalculated = true,
                            playChimeFirst = true
                        )
                        postMessage("Off course — route recalculated")
                    } else {
                        offRouteDetector.notifyRerouteFailed()
                    }
                } else {
                    routeProgressTracker.reset()
                    _activeRoute.value = route
                    offRouteDetector.reset()
                    val routeKey = nextRouteSessionKey(dest, route)
                    val liveNav = routeProgressTracker.evaluate(_telemetry.value, dest, route)?.liveState
                    _liveNavigation.value = liveNav
                    voiceNavigationEngine.announceRouteStarted(
                        routeKey = routeKey,
                        destination = dest,
                        liveNav = liveNav,
                        units = s.unitSystem,
                        isRecalculated = true,
                        playChimeFirst = true
                    )
                }
            } finally {
                _isComputingRoute.value = false
            }
        }
    }

    private fun nextRouteSessionKey(dest: ActiveDestination, route: ComputedRoute?): String {
        routeSessionCounter++
        return "${routeSessionCounter}:${dest.name}:${route?.routeId ?: "none"}"
    }

    suspend fun searchAddresses(query: String): List<AddressSearchResult> {
        val snapshot = dao.getWaypointsSnapshot()
        val t = _telemetry.value
        return DestinationGeocoder.searchAddress(
            context = context,
            query = query,
            savedWaypoints = snapshot,
            nearLat = t.latitude,
            nearLon = t.longitude
        )
    }

    fun emitCameraFocus(latitude: Double, longitude: Double, zoom: Double? = 14.0) {
        _cameraCommands.tryEmit(MapCameraCommand(latitude, longitude, zoom))
    }

    fun postMessage(message: String) {
        _statusMessages.tryEmit(message)
    }

    // Telemetry & Track Recording
    fun updateLocationTelemetry(
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double?,
        speedMps: Float,
        accuracyMeters: Float?,
        bearingDegrees: Float?,
        provider: String,
        timestampMillis: Long
    ) {
        val prev = _telemetry.value
        val resolvedBearing: Float = when {
            bearingDegrees != null && bearingDegrees.isFinite() -> ((bearingDegrees % 360f) + 360f) % 360f
            prev.hasFix && speedMps >= 1.2f -> {
                val moved = GpxParser.haversineMeters(prev.latitude, prev.longitude, latitude, longitude)
                if (moved >= 2.5) {
                    DestinationGeocoder.computeBearingDegrees(prev.latitude, prev.longitude, latitude, longitude)
                } else {
                    prev.bearingDegrees
                }
            }
            else -> prev.bearingDegrees
        }

        val updatedTelemetry = prev.copy(
            hasFix = true,
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = altitudeMeters,
            speedMps = speedMps,
            accuracyMeters = accuracyMeters,
            bearingDegrees = resolvedBearing,
            provider = provider,
            timestampMillis = timestampMillis
        )
        _telemetry.value = updatedTelemetry

        // Rapid ordered navigation pipeline:
        // 1. Single authoritative route projection + instant turn-completion detection
        // 2. Immediate off-route / wrong-way check using the already-computed projection
        // 3. Fast heading-aware reroute OR immediate voice guidance
        val dest = _activeDestination.value
        val route = _activeRoute.value
        if (dest != null && _routePreview.value == null) {
            val evaluation = routeProgressTracker.evaluate(updatedTelemetry, dest, route)
            val liveNav = evaluation?.liveState
            _liveNavigation.value = liveNav

            if (!_isComputingRoute.value) {
                val nowMs = System.currentTimeMillis()
                val shouldReroute = offRouteDetector.evaluateWithProjection(
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    speedMps = speedMps,
                    bearingDegrees = resolvedBearing,
                    nowMillis = nowMs,
                    destination = dest,
                    route = route,
                    projection = evaluation?.projection
                )
                if (shouldReroute) {
                    recalculateActiveRoute(isOffRouteReroute = true)
                } else if (liveNav != null) {
                    val routeKey = "${routeSessionCounter}:${dest.name}:${route?.routeId ?: "none"}"
                    voiceNavigationEngine.onLiveNavigationUpdate(
                        routeKey = routeKey,
                        destination = dest,
                        liveNav = liveNav,
                        units = _settings.value.unitSystem
                    )
                }
            }
        } else {
            _liveNavigation.value = null
        }
    }

    suspend fun startNewRecordingTrack(): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.finishActiveRecordings(now)
        val label = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(now))
        val trackId = dao.insertTrack(
            TrackEntity(
                name = "Trail $label",
                colorHex = "#FF3D00",
                visible = true,
                isRecording = true,
                startedAtMillis = now
            )
        )
        _telemetry.update {
            it.copy(
                isRecording = true,
                activeTrackId = trackId,
                recordedDistanceMeters = 0.0,
                recordedPointsCount = 0,
                recordingStartedAtMillis = now
            )
        }
        trackId
    }

    suspend fun resumeExistingRecordingIfAny(): Long? = withContext(Dispatchers.IO) {
        val active = dao.getActiveRecordingTrack() ?: return@withContext null
        val points = dao.getPointsForTrack(active.id)
        _telemetry.update {
            it.copy(
                isRecording = true,
                activeTrackId = active.id,
                recordedDistanceMeters = active.distanceMeters,
                recordedPointsCount = points.size,
                recordingStartedAtMillis = active.startedAtMillis
            )
        }
        active.id
    }

    suspend fun stopRecordingTrack(): Long? = withContext(Dispatchers.IO) {
        val activeId = _telemetry.value.activeTrackId ?: dao.getActiveRecordingTrack()?.id
        dao.finishActiveRecordings(System.currentTimeMillis())
        _telemetry.update {
            it.copy(
                isRecording = false,
                activeTrackId = null,
                recordingStartedAtMillis = null
            )
        }
        activeId
    }

    suspend fun appendRecordingPoint(
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double?,
        speedMps: Float?,
        accuracyMeters: Float?,
        timestampMillis: Long
    ) = withContext(Dispatchers.IO) {
        val trackId = _telemetry.value.activeTrackId ?: return@withContext
        val lastPoint = dao.getLastPointForTrack(trackId)
        val deltaMeters = if (lastPoint != null) {
            GpxParser.haversineMeters(lastPoint.latitude, lastPoint.longitude, latitude, longitude)
        } else {
            0.0
        }
        // Ignore jitter smaller than 2m unless it's the first point
        if (lastPoint != null && deltaMeters < 2.0) return@withContext

        dao.insertTrackPoint(
            TrackPointEntity(
                trackId = trackId,
                latitude = latitude,
                longitude = longitude,
                altitudeMeters = altitudeMeters,
                speedMps = speedMps,
                accuracyMeters = accuracyMeters,
                timestampMillis = timestampMillis
            )
        )
        val newTotalDistance = _telemetry.value.recordedDistanceMeters + deltaMeters
        dao.updateTrackDistance(trackId, newTotalDistance)
        _telemetry.update {
            it.copy(
                recordedDistanceMeters = newTotalDistance,
                recordedPointsCount = it.recordedPointsCount + 1
            )
        }
    }

    // GPX Import & Export
    suspend fun importGpxFromUri(uri: Uri, fallbackName: String = "Imported Trail"): String =
        withContext(Dispatchers.IO) {
            val parsed = context.contentResolver.openInputStream(uri)?.use { stream ->
                GpxParser.parse(stream, fallbackName)
            } ?: throw IllegalStateException("Could not open GPX file")

            var importedTracks = 0
            var importedWaypoints = 0
            var firstLat: Double? = null
            var firstLon: Double? = null

            val paletteColors = listOf("#76FF03", "#00E5FF", "#FFB300", "#FF4081", "#B388FF")
            parsed.tracks.forEachIndexed { idx, track ->
                val dist = GpxParser.computeTrackDistanceMeters(track.points)
                val trackId = dao.insertTrack(
                    TrackEntity(
                        name = track.name,
                        colorHex = paletteColors[idx % paletteColors.size],
                        visible = true,
                        isRecording = false,
                        distanceMeters = dist,
                        sourceUri = uri.toString()
                    )
                )
                val entities = track.points.map { pt ->
                    TrackPointEntity(
                        trackId = trackId,
                        latitude = pt.latitude,
                        longitude = pt.longitude,
                        altitudeMeters = pt.elevationMeters,
                        speedMps = null,
                        accuracyMeters = null,
                        timestampMillis = pt.timestampMillis
                    )
                }
                dao.insertTrackPoints(entities)
                if (firstLat == null && entities.isNotEmpty()) {
                    firstLat = entities.first().latitude
                    firstLon = entities.first().longitude
                }
                importedTracks++
            }

            if (parsed.waypoints.isNotEmpty()) {
                val wpts = parsed.waypoints.map { w ->
                    if (firstLat == null) {
                        firstLat = w.latitude
                        firstLon = w.longitude
                    }
                    WaypointEntity(
                        name = w.name,
                        category = w.category,
                        description = w.description,
                        latitude = w.latitude,
                        longitude = w.longitude,
                        elevationMeters = w.elevationMeters
                    )
                }
                dao.insertWaypoints(wpts)
                importedWaypoints = wpts.size
            }

            if (firstLat != null && firstLon != null) {
                emitCameraFocus(firstLat!!, firstLon!!, 13.0)
            }
            "Imported $importedTracks track(s) and $importedWaypoints waypoint(s)"
        }

    suspend fun exportTrackToGpxFile(trackId: Long): File = withContext(Dispatchers.IO) {
        val track = dao.getTrackById(trackId) ?: throw IllegalArgumentException("Track not found")
        val points = dao.getPointsForTrack(trackId)
        val waypointsSnapshot = dao.getWaypointsSnapshot()
        val safeName = track.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(offlineMapManager.gpxExportsDirectory, "$safeName.gpx")
        FileOutputStream(outFile).use { out ->
            GpxParser.export(out, track, points, waypointsSnapshot)
        }
        outFile
    }

    suspend fun toggleTrackVisibility(trackId: Long, visible: Boolean) = withContext(Dispatchers.IO) {
        dao.setTrackVisibility(trackId, visible)
    }

    suspend fun setTrackColor(trackId: Long, colorHex: String) = withContext(Dispatchers.IO) {
        dao.setTrackColor(trackId, colorHex)
    }

    suspend fun deleteTrack(track: TrackEntity) = withContext(Dispatchers.IO) {
        dao.deleteTrack(track)
    }

    // Waypoints
    suspend fun addWaypoint(
        name: String,
        category: String,
        latitude: Double,
        longitude: Double,
        elevationMeters: Double? = null,
        description: String = ""
    ): Long = withContext(Dispatchers.IO) {
        val nextOrder = (dao.getMaxWaypointSortOrder() ?: -1) + 1
        dao.insertWaypoint(
            WaypointEntity(
                name = name,
                category = category,
                description = description,
                latitude = latitude,
                longitude = longitude,
                elevationMeters = elevationMeters,
                visible = true,
                sortOrder = nextOrder
            )
        )
    }

    suspend fun updateWaypoint(waypoint: WaypointEntity) = withContext(Dispatchers.IO) {
        dao.updateWaypoint(waypoint)
        // Keep active destination synced if it points to this waypoint
        val currentDest = _activeDestination.value
        if (currentDest?.waypointId == waypoint.id) {
            _activeDestination.value = currentDest.copy(
                name = waypoint.name,
                latitude = waypoint.latitude,
                longitude = waypoint.longitude
            )
        }
    }

    suspend fun toggleWaypointVisibility(waypointId: Long, visible: Boolean) = withContext(Dispatchers.IO) {
        dao.setWaypointVisibility(waypointId, visible)
    }

    suspend fun moveWaypoint(waypointId: Long, moveUp: Boolean) = withContext(Dispatchers.IO) {
        val list = dao.getWaypointsSnapshot().toMutableList()
        // Normalize sort orders first
        list.forEachIndexed { idx, w ->
            if (w.sortOrder != idx) dao.updateWaypointSortOrder(w.id, idx)
        }
        val idx = list.indexOfFirst { it.id == waypointId }
        if (idx < 0) return@withContext
        val targetIdx = if (moveUp) idx - 1 else idx + 1
        if (targetIdx !in list.indices) return@withContext
        dao.updateWaypointSortOrder(list[idx].id, targetIdx)
        dao.updateWaypointSortOrder(list[targetIdx].id, idx)
    }

    suspend fun advanceToNextWaypoint(): WaypointEntity? = withContext(Dispatchers.IO) {
        val visibleList = dao.getWaypointsSnapshot().filter { it.visible }
        if (visibleList.isEmpty()) return@withContext null
        val currentId = _activeDestination.value?.waypointId
        val nextIndex = if (currentId == null) {
            0
        } else {
            val idx = visibleList.indexOfFirst { it.id == currentId }
            if (idx < 0) 0 else (idx + 1) % visibleList.size
        }
        val next = visibleList[nextIndex]
        setActiveDestination(next.name, next.latitude, next.longitude, next.id)
        next
    }

    suspend fun deleteWaypoint(waypoint: WaypointEntity) = withContext(Dispatchers.IO) {
        dao.deleteWaypoint(waypoint)
        if (_activeDestination.value?.waypointId == waypoint.id) {
            _activeDestination.value = null
        }
    }

    suspend fun deleteAllWaypoints() = withContext(Dispatchers.IO) {
        dao.deleteAllWaypoints()
        if (_activeDestination.value?.waypointId != null) {
            _activeDestination.value = null
        }
    }

    suspend fun exportAllWaypointsToGpx(): File = withContext(Dispatchers.IO) {
        val waypointsSnapshot = dao.getWaypointsSnapshot()
        val label = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        val outFile = File(offlineMapManager.gpxExportsDirectory, "TrailNav_Waypoints_$label.gpx")
        val dummyTrack = TrackEntity(name = "TrailNav Waypoints $label", visible = false)
        FileOutputStream(outFile).use { out ->
            GpxParser.export(out, dummyTrack, emptyList(), waypointsSnapshot)
        }
        outFile
    }

    suspend fun getWaypointsSnapshot(): List<WaypointEntity> = withContext(Dispatchers.IO) {
        dao.getWaypointsSnapshot()
    }

    // Offline Map Packs (all installed packs stay active and seamlessly merged together)
    suspend fun importMapPackFromUri(uri: Uri, displayNameOverride: String? = null): OfflineMapPackEntity {
        val imported = offlineMapManager.importMapFromUri(uri, displayNameOverride).copy(isActive = true)
        val existing = dao.findMapPackByPath(imported.localFilePath)
        val packId = if (existing != null) {
            dao.insertMapPack(imported.copy(id = existing.id, isActive = true))
            existing.id
        } else {
            dao.insertMapPack(imported)
        }
        _styleRevision.update { it + 1 }
        imported.centerLat?.let { lat ->
            imported.centerLon?.let { lon ->
                emitCameraFocus(lat, lon, 11.0)
            }
        }
        return imported.copy(id = packId, isActive = true)
    }

    suspend fun scanAndImportSafFolder(treeUri: Uri): String = withContext(Dispatchers.IO) {
        saveSafTreeUri(treeUri.toString())
        val scanned = offlineMapManager.scanSafTree(treeUri)
        var importedMaps = 0
        var importedGpx = 0
        scanned.mapFiles.forEach { doc ->
            runCatching {
                importMapPackFromUri(doc.uri, doc.name)
                importedMaps++
            }
        }
        scanned.gpxFiles.forEach { doc ->
            runCatching {
                importGpxFromUri(doc.uri, doc.name?.substringBeforeLast(".") ?: "SD Trail")
                importedGpx++
            }
        }
        "Scanned folder: $importedMaps map pack(s), $importedGpx GPX file(s)"
    }

    fun startOrResumePackDownload(pack: RegionalPackItem) {
        offlineMapManager.startOrResumeDownload(pack) { entity ->
            val activeEntity = entity.copy(isActive = true)
            val existing = dao.findMapPackByPath(activeEntity.localFilePath)
            if (existing != null) {
                dao.insertMapPack(activeEntity.copy(id = existing.id, isActive = true))
            } else {
                dao.insertMapPack(activeEntity)
            }
            _styleRevision.update { it + 1 }
            emitCameraFocus(pack.centerLat, pack.centerLon, pack.defaultZoom.toDouble())
            postMessage("Downloaded & merged ${pack.name}")
        }
    }

    fun startOrResumeRegionDownload(region: RegionSubdivision, detailLevel: RegionDetailLevel) {
        offlineMapManager.startOrResumeRegionExtract(region, detailLevel) { entity ->
            val activeEntity = entity.copy(isActive = true)
            val existing = dao.findMapPackByPath(activeEntity.localFilePath)
            if (existing != null) {
                dao.insertMapPack(activeEntity.copy(id = existing.id, isActive = true))
            } else {
                dao.insertMapPack(activeEntity)
            }
            _styleRevision.update { it + 1 }
            emitCameraFocus(region.centerLat, region.centerLon, region.defaultZoom.toDouble())
            postMessage("Downloaded & merged ${region.name}")
        }
    }

    fun cancelRegionDownload(regionId: String) {
        offlineMapManager.cancelRegionExtract(regionId)
    }

    fun downloadHighDetailTrailsAround(
        packId: String,
        label: String,
        centerLat: Double,
        centerLon: Double,
        radiusKm: Double = 28.0
    ) {
        offlineMapManager.startOrResumeTrailDetailExtract(
            packId = packId,
            label = label,
            centerLat = centerLat,
            centerLon = centerLon,
            radiusKm = radiusKm
        ) { entity ->
            val activeEntity = entity.copy(isActive = true)
            val existing = dao.findMapPackByPath(activeEntity.localFilePath)
            if (existing != null) {
                dao.insertMapPack(activeEntity.copy(id = existing.id, isActive = true))
            } else {
                dao.insertMapPack(activeEntity)
            }
            _styleRevision.update { it + 1 }
            emitCameraFocus(centerLat, centerLon, 13.5)
            postMessage("Merged z0-z14 trails for $label")
        }
    }

    suspend fun focusMapPack(pack: OfflineMapPackEntity) = withContext(Dispatchers.IO) {
        if (!pack.isActive) {
            dao.markMapPackActive(pack.id)
        }
        if (pack.centerLat != null && pack.centerLon != null) {
            emitCameraFocus(pack.centerLat, pack.centerLon, 11.0)
        }
    }

    suspend fun deleteMapPack(pack: OfflineMapPackEntity) = withContext(Dispatchers.IO) {
        mbTilesServer.closePackByPath(pack.localFilePath)
        runCatching { File(pack.localFilePath).delete() }
        dao.deleteMapPack(pack)
        _styleRevision.update { it + 1 }
    }

    fun updateAllInstalledMaps() {
        if (mapUpdateJob?.isActive == true) return
        mapUpdateJob = repoScope.launch {
            val installed = dao.getAllMapPacksSnapshot()
            if (installed.isEmpty()) {
                val msg = "No downloaded maps installed to update"
                _mapUpdateState.value = MapUpdateState(isUpdating = false, lastSummary = msg)
                postMessage(msg)
                return@launch
            }
            val updatable = installed.filter { offlineMapManager.isPackUpdatable(it) }
            val skippedLocal = installed.size - updatable.size
            if (updatable.isEmpty()) {
                val msg = "Installed maps are local imports (no online source to update)"
                _mapUpdateState.value = MapUpdateState(isUpdating = false, lastSummary = msg)
                postMessage(msg)
                return@launch
            }
            runMapUpdatesSequentially(updatable, skippedLocal)
        }
    }

    fun updateSingleMapPack(pack: OfflineMapPackEntity) {
        if (mapUpdateJob?.isActive == true) {
            postMessage("A map update is already in progress")
            return
        }
        if (!offlineMapManager.isPackUpdatable(pack)) {
            postMessage("${pack.name} is a local file import and cannot be updated online")
            return
        }
        mapUpdateJob = repoScope.launch {
            runMapUpdatesSequentially(listOf(pack), skippedLocal = 0)
        }
    }

    fun cancelMapUpdates() {
        mapUpdateJob?.cancel()
        mapUpdateJob = null
        _mapUpdateState.update {
            it.copy(
                isUpdating = false,
                currentMapName = null,
                detailLabel = null,
                lastSummary = "Map update cancelled"
            )
        }
        postMessage("Map update cancelled")
    }

    private suspend fun runMapUpdatesSequentially(
        packsToUpdate: List<OfflineMapPackEntity>,
        skippedLocal: Int
    ) {
        var updatedCount = 0
        var failedCount = 0
        try {
            packsToUpdate.forEachIndexed { idx, pack ->
                _mapUpdateState.value = MapUpdateState(
                    isUpdating = true,
                    currentIndex = idx + 1,
                    totalCount = packsToUpdate.size,
                    currentMapName = pack.name,
                    progressFraction = 0f,
                    detailLabel = "Preparing update (${idx + 1}/${packsToUpdate.size})..."
                )
                val updated = runCatching {
                    offlineMapManager.updateInstalledMapPack(
                        pack = pack,
                        beforeReplaceFile = { path -> mbTilesServer.closePackByPath(path) },
                        onProgress = { frac, detail ->
                            _mapUpdateState.update { current ->
                                current.copy(
                                    progressFraction = frac,
                                    detailLabel = detail
                                )
                            }
                        }
                    )
                }.getOrElse { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    null
                }
                if (updated != null) {
                    dao.insertMapPack(updated)
                    _styleRevision.update { it + 1 }
                    updatedCount++
                } else {
                    failedCount++
                }
            }

            val summary = buildString {
                append("Updated $updatedCount/${packsToUpdate.size} map(s)")
                if (failedCount > 0) append(" • $failedCount failed")
                if (skippedLocal > 0) append(" • $skippedLocal local skipped")
            }
            _mapUpdateState.value = MapUpdateState(
                isUpdating = false,
                currentIndex = packsToUpdate.size,
                totalCount = packsToUpdate.size,
                progressFraction = 1f,
                lastSummary = summary
            )
            postMessage(summary)
        } catch (_: kotlinx.coroutines.CancellationException) {
            _mapUpdateState.update {
                it.copy(
                    isUpdating = false,
                    currentMapName = null,
                    detailLabel = null,
                    lastSummary = "Map update cancelled ($updatedCount updated)"
                )
            }
        }
    }

    companion object {
        private const val KEY_UNIT_SYSTEM = "unit_system"
        private const val KEY_MAP_STYLE = "map_style"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_BRIGHTNESS_LOCK = "brightness_lock"
        private const val KEY_LOCKED_BRIGHTNESS = "locked_brightness"
        private const val KEY_SAF_TREE_URI = "saf_tree_uri"
        private const val KEY_CONNECT_WAYPOINTS = "connect_waypoints_route"
        private const val KEY_ALLOW_HIGHWAYS = "allow_highways"
        private const val KEY_ALLOW_FERRIES = "allow_ferries"
        private const val KEY_ALLOW_TOLLS = "allow_tolls"
        private const val KEY_VOICE_NAV = "voice_navigation_enabled"
        private const val KEY_APP_LANGUAGE = "app_language_code"
        private const val KEY_VOICE_LANGUAGE = "voice_language_code"
        private const val ROUTE_PREVIEW_COUNTDOWN_SECONDS = 5
    }
}
