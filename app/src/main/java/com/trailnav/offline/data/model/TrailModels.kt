package com.trailnav.offline.data.model

data class TelemetryState(
    val hasFix: Boolean = false,
    val latitude: Double = 45.5017,   // Default fallback center before GNSS lock
    val longitude: Double = -73.5673,
    val altitudeMeters: Double? = null,
    val speedMps: Float = 0f,
    val accuracyMeters: Float? = null,
    val bearingDegrees: Float = 0f,
    val provider: String = "NONE",
    val timestampMillis: Long = 0L,
    val isRecording: Boolean = false,
    val activeTrackId: Long? = null,
    val recordedDistanceMeters: Double = 0.0,
    val recordedPointsCount: Int = 0,
    val recordingStartedAtMillis: Long? = null
)

enum class UnitSystem {
    METRIC,
    IMPERIAL
}

enum class MapStylePreset(val displayName: String) {
    TOPO("Topo"),
    DARK("Dark"),
    HIGH_CONTRAST_TRAIL("High-Contrast Trail")
}

data class ActiveDestination(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val waypointId: Long? = null
)

data class RouteManeuver(
    val type: Int, // Valhalla maneuver type code
    val instruction: String,
    val streetName: String?,
    val latitude: Double,
    val longitude: Double,
    val shapeIndex: Int,
    val lengthMeters: Double
)

data class ComputedRoute(
    val points: List<Pair<Double, Double>>, // (lat, lon)
    val distanceMeters: Double,
    val durationSeconds: Double?,
    val summary: String,
    val isDirectFallback: Boolean,
    val nextInstruction: String? = null,
    val maneuvers: List<RouteManeuver> = emptyList(),
    val label: String = "Fastest",
    val routeId: String = "route_0"
)

data class RoutePreviewState(
    val destination: ActiveDestination,
    val candidates: List<ComputedRoute>,
    val selectedIndex: Int = 0,
    val secondsRemaining: Int = 5,
    val isLoading: Boolean = false
) {
    val selectedRoute: ComputedRoute?
        get() = candidates.getOrNull(selectedIndex) ?: candidates.firstOrNull()
}

enum class NavigationViewMode {
    OVERVIEW,
    DRIVING
}

data class LiveNavigationState(
    val isRoadRoute: Boolean,
    val distanceToNextTurnMeters: Double,
    val nextInstruction: String,
    val nextStreetName: String?,
    val nextManeuverType: Int,
    val followingInstruction: String?,
    val followingManeuverType: Int? = null,
    val remainingDistanceMeters: Double,
    val remainingDurationSeconds: Double?,
    val targetBearingDegrees: Float,
    val relativeBearingDegrees: Float, // 0 = straight ahead of vehicle nose, 90 = right, 270 = left
    val offRouteDistanceMeters: Double = 0.0,
    val upcomingManeuverIndex: Int = -1
)

data class AppSettings(
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val mapStylePreset: MapStylePreset = MapStylePreset.DARK,
    val keepScreenOn: Boolean = true,
    val brightnessLockEnabled: Boolean = false,
    val lockedBrightness: Float = 0.85f,
    val safTreeUri: String? = null,
    val connectWaypointsAsRoute: Boolean = false,
    val allowHighways: Boolean = true,
    val allowFerries: Boolean = true,
    val allowTolls: Boolean = true,
    val voiceNavigationEnabled: Boolean = true,
    val appLanguageCode: String = AppLanguages.SYSTEM_CODE,
    val voiceLanguageCode: String = AppLanguages.FOLLOW_APP_CODE
)

enum class DownloadStatus {
    IDLE,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    ERROR
}

data class RegionalPackItem(
    val id: String,
    val name: String,
    val region: String,
    val format: String, // "PMTILES" or "MBTILES"
    val url: String,
    val estimatedSizeLabel: String,
    val centerLat: Double,
    val centerLon: Double,
    val defaultZoom: Int = 11
)

data class PackDownloadState(
    val packId: String,
    val status: DownloadStatus = DownloadStatus.IDLE,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val progressOverride: Float? = null,
    val detailLabel: String? = null,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = when {
            progressOverride != null -> progressOverride.coerceIn(0f, 1f)
            totalBytes > 0L -> (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

data class MapUpdateState(
    val isUpdating: Boolean = false,
    val currentIndex: Int = 0,
    val totalCount: Int = 0,
    val currentMapName: String? = null,
    val progressFraction: Float = 0f,
    val detailLabel: String? = null,
    val lastSummary: String? = null
)

object RegionalPackCatalog {
    /**
     * Sample OpenStreetMap / Protomaps PMTiles regional pack descriptors plus user-custom URL support.
     * Users can download any HTTP/HTTPS .pmtiles or .mbtiles URL directly into app-external storage
     * with Range-based pause/resume support.
     */
    val defaultPacks: List<RegionalPackItem> = listOf(
        RegionalPackItem(
            id = "maplibre_world_overview",
            name = "World Basemap Overview (z0-z6)",
            region = "MapLibre Global Vector PMTiles",
            format = "PMTILES",
            url = "https://demotiles.maplibre.org/pmtiles/vector/world.pmtiles",
            estimatedSizeLabel = "~3.8 MB",
            centerLat = 45.5017,
            centerLon = -73.5673,
            defaultZoom = 4
        ),
        RegionalPackItem(
            id = "osm_alps_demo",
            name = "Regional Trail Extract (PMTiles)",
            region = "Protomaps OpenStreetMap Vector",
            format = "PMTILES",
            url = "https://pmtiles.io/protomaps(vector)ODbL_firenze.pmtiles",
            estimatedSizeLabel = "~4 MB",
            centerLat = 43.7696,
            centerLon = 11.2558,
            defaultZoom = 12
        )
    )
}
