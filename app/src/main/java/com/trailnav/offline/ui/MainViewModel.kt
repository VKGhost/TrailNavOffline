package com.trailnav.offline.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trailnav.offline.TrailNavApp
import com.trailnav.offline.data.db.OfflineMapPackEntity
import com.trailnav.offline.data.db.TrackEntity
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.maps.MapStyleBuilder
import com.trailnav.offline.data.model.ActiveDestination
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
import com.trailnav.offline.data.nav.NavigationGuidance
import com.trailnav.offline.data.repository.MapCameraCommand
import com.trailnav.offline.data.repository.TrackRenderData
import com.trailnav.offline.service.LocationTrackingService
import com.trailnav.offline.ui.components.nextTrackColor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as TrailNavApp).repository

    val telemetry: StateFlow<TelemetryState> = repo.telemetry
    val settings: StateFlow<AppSettings> = repo.settings
    val activeDestination: StateFlow<ActiveDestination?> = repo.activeDestination
    val activeRoute: StateFlow<ComputedRoute?> = repo.activeRoute
    val routePreview: StateFlow<RoutePreviewState?> = repo.routePreview
    val isComputingRoute: StateFlow<Boolean> = repo.isComputingRoute
    val navigationMode: StateFlow<NavigationViewMode> = repo.navigationMode
    val downloadStates: StateFlow<Map<String, PackDownloadState>> = repo.downloadStates
    val mapUpdateState: StateFlow<MapUpdateState> = repo.mapUpdateState

    val liveNavigation: StateFlow<LiveNavigationState?> = repo.liveNavigation
    val cameraCommands: SharedFlow<MapCameraCommand> = repo.cameraCommands
    val statusMessages: SharedFlow<String> = repo.statusMessages

    private val _addressResults = MutableStateFlow<List<AddressSearchResult>>(emptyList())
    val addressResults: StateFlow<List<AddressSearchResult>> = _addressResults.asStateFlow()

    private val _isSearchingAddress = MutableStateFlow(false)
    val isSearchingAddress: StateFlow<Boolean> = _isSearchingAddress.asStateFlow()

    val tracks: StateFlow<List<TrackEntity>> = repo.tracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val renderableTracks: StateFlow<List<TrackRenderData>> = repo.renderableTracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val waypoints: StateFlow<List<WaypointEntity>> = repo.waypoints
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mapPacks: StateFlow<List<OfflineMapPackEntity>> = repo.mapPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeMapPacks: StateFlow<List<OfflineMapPackEntity>> = repo.activeMapPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mapStyleJson: StateFlow<String> = combine(
        repo.settings,
        repo.activeMapPacks,
        repo.styleRevision
    ) { s, packs, rev ->
        MapStyleBuilder.buildStyleJson(s.mapStylePreset, packs, repo.mbTilesServer, rev)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        MapStyleBuilder.buildStyleJson(repo.settings.value.mapStylePreset, emptyList(), repo.mbTilesServer)
    )

    fun toggleRecording() {
        LocationTrackingService.toggleRecording(getApplication())
    }

    fun startLocationMonitoring() {
        LocationTrackingService.startMonitoring(getApplication())
    }

    fun recenterOnGps() {
        val t = telemetry.value
        repo.emitCameraFocus(t.latitude, t.longitude, 14.5)
    }

    fun scanSafFolder(uri: Uri) {
        viewModelScope.launch {
            runCatching { repo.scanAndImportSafFolder(uri) }
                .onSuccess { repo.postMessage(it) }
                .onFailure { repo.postMessage("SAF scan failed: ${it.message}") }
        }
    }

    fun importMapFile(uri: Uri) {
        viewModelScope.launch {
            runCatching { repo.importMapPackFromUri(uri) }
                .onSuccess { repo.postMessage("Loaded offline map: ${it.name}") }
                .onFailure { repo.postMessage("Map import failed: ${it.message}") }
        }
    }

    fun importGpxFile(uri: Uri) {
        viewModelScope.launch {
            runCatching { repo.importGpxFromUri(uri) }
                .onSuccess { repo.postMessage(it) }
                .onFailure { repo.postMessage("GPX import failed: ${it.message}") }
        }
    }

    fun focusMapPack(pack: OfflineMapPackEntity) {
        viewModelScope.launch { repo.focusMapPack(pack) }
    }

    fun deleteMapPack(pack: OfflineMapPackEntity) {
        viewModelScope.launch { repo.deleteMapPack(pack) }
    }

    fun updateAllInstalledMaps() {
        repo.updateAllInstalledMaps()
    }

    fun updateSingleMapPack(pack: OfflineMapPackEntity) {
        repo.updateSingleMapPack(pack)
    }

    fun cancelMapUpdates() {
        repo.cancelMapUpdates()
    }

    fun startOrResumeDownload(pack: RegionalPackItem) {
        repo.startOrResumePackDownload(pack)
    }

    fun startOrResumeRegionDownload(region: RegionSubdivision, detailLevel: RegionDetailLevel) {
        repo.startOrResumeRegionDownload(region, detailLevel)
    }

    fun cancelRegionDownload(regionId: String) {
        repo.cancelRegionDownload(regionId)
    }

    fun downloadTrailDetailAround(label: String, lat: Double, lon: Double, radiusKm: Double = 28.0) {
        val id = "trail_hd_${label.replace(Regex("[^a-zA-Z0-9]"), "_").take(16)}_${"%.2f_%.2f".format(java.util.Locale.US, lat, lon)}"
        repo.downloadHighDetailTrailsAround(
            packId = id,
            label = label,
            centerLat = lat,
            centerLon = lon,
            radiusKm = radiusKm
        )
    }

    fun pauseDownload(packId: String) {
        repo.offlineMapManager.pauseDownload(packId)
    }

    fun toggleTrackVisibility(trackId: Long, visible: Boolean) {
        viewModelScope.launch { repo.toggleTrackVisibility(trackId, visible) }
    }

    fun cycleTrackColor(track: TrackEntity) {
        viewModelScope.launch { repo.setTrackColor(track.id, nextTrackColor(track.colorHex)) }
    }

    fun exportTrack(trackId: Long) {
        viewModelScope.launch {
            runCatching { repo.exportTrackToGpxFile(trackId) }
                .onSuccess { file -> repo.postMessage("Exported GPX: ${file.name}") }
                .onFailure { repo.postMessage("GPX export failed: ${it.message}") }
        }
    }

    fun deleteTrack(track: TrackEntity) {
        viewModelScope.launch { repo.deleteTrack(track) }
    }

    // Destination Search & Coordinates
    fun searchAddress(query: String) {
        viewModelScope.launch {
            _isSearchingAddress.value = true
            try {
                val results = repo.searchAddresses(query)
                _addressResults.value = results
                if (results.isEmpty()) {
                    repo.postMessage("No matches found (check spelling, internet, or enter coordinates)")
                }
            } finally {
                _isSearchingAddress.value = false
            }
        }
    }

    fun clearAddressResults() {
        _addressResults.value = emptyList()
    }

    fun setDestination(name: String, latitude: Double, longitude: Double, waypointId: Long? = null) {
        repo.setActiveDestination(name, latitude, longitude, waypointId)
    }

    fun selectPreviewRoute(index: Int) {
        repo.selectPreviewRoute(index)
    }

    fun confirmRoutePreview() {
        repo.confirmSelectedRouteAndStartNavigation()
    }

    fun clearDestination() {
        repo.clearActiveDestination()
    }

    fun advanceToNextWaypoint() {
        viewModelScope.launch {
            val next = repo.advanceToNextWaypoint()
            if (next != null) {
                repo.postMessage("Next waypoint: ${next.name}")
            } else {
                repo.postMessage("No visible waypoints to advance to")
            }
        }
    }

    // Multi-Waypoint Management
    fun dropQuickWaypoint(category: String, customName: String = "") {
        val t = telemetry.value
        val name = customName.ifBlank { "$category #${waypoints.value.size + 1}" }
        addWaypointAt(
            name = name,
            category = category,
            latitude = t.latitude,
            longitude = t.longitude,
            elevationMeters = t.altitudeMeters
        )
    }

    fun addWaypointAt(
        name: String,
        category: String,
        latitude: Double,
        longitude: Double,
        elevationMeters: Double? = null,
        description: String = ""
    ) {
        val label = name.ifBlank { "$category #${waypoints.value.size + 1}" }
        viewModelScope.launch {
            repo.addWaypoint(
                name = label,
                category = category,
                latitude = latitude,
                longitude = longitude,
                elevationMeters = elevationMeters,
                description = description
            )
            repo.postMessage("Saved waypoint: $label")
        }
    }

    fun updateWaypoint(waypoint: WaypointEntity) {
        viewModelScope.launch {
            repo.updateWaypoint(waypoint)
            repo.postMessage("Updated waypoint: ${waypoint.name}")
        }
    }

    fun toggleWaypointVisibility(waypointId: Long, visible: Boolean) {
        viewModelScope.launch { repo.toggleWaypointVisibility(waypointId, visible) }
    }

    fun moveWaypoint(waypointId: Long, moveUp: Boolean) {
        viewModelScope.launch { repo.moveWaypoint(waypointId, moveUp) }
    }

    fun focusWaypoint(waypoint: WaypointEntity) {
        repo.emitCameraFocus(waypoint.latitude, waypoint.longitude, 14.5)
    }

    fun deleteWaypoint(waypoint: WaypointEntity) {
        viewModelScope.launch { repo.deleteWaypoint(waypoint) }
    }

    fun deleteAllWaypoints() {
        viewModelScope.launch {
            repo.deleteAllWaypoints()
            repo.postMessage("Cleared all waypoints")
        }
    }

    fun exportAllWaypoints() {
        viewModelScope.launch {
            runCatching { repo.exportAllWaypointsToGpx() }
                .onSuccess { file -> repo.postMessage("Exported waypoints: ${file.name}") }
                .onFailure { repo.postMessage("Export failed: ${it.message}") }
        }
    }

    fun setNavigationMode(mode: NavigationViewMode) = repo.setNavigationMode(mode)
    fun toggleNavigationMode() = repo.toggleNavigationMode()
    fun updateConnectWaypointsAsRoute(enabled: Boolean) = repo.updateConnectWaypointsAsRoute(enabled)
    fun updateAllowHighways(allow: Boolean) = repo.updateRoutingPreferences(allowHighways = allow)
    fun updateAllowFerries(allow: Boolean) = repo.updateRoutingPreferences(allowFerries = allow)
    fun updateAllowTolls(allow: Boolean) = repo.updateRoutingPreferences(allowTolls = allow)
    fun updateVoiceNavigation(enabled: Boolean) = repo.updateVoiceNavigationEnabled(enabled)
    fun toggleVoiceNavigation() = repo.toggleVoiceNavigation()
    fun updateAppLanguage(languageCode: String) = repo.updateAppLanguage(languageCode)
    fun updateVoiceLanguage(voiceLanguageCode: String) = repo.updateVoiceLanguage(voiceLanguageCode)
    fun testNavigationVoice() = repo.testNavigationVoice()
    fun recalculateRoute() = repo.recalculateActiveRoute()
    fun updateUnitSystem(units: UnitSystem) = repo.updateUnitSystem(units)
    fun updateMapStyle(preset: MapStylePreset) = repo.updateMapStyle(preset)
    fun updateKeepScreenOn(enabled: Boolean) = repo.updateKeepScreenOn(enabled)
    fun updateBrightnessLock(enabled: Boolean, level: Float) = repo.updateBrightnessLock(enabled, level)
}
