package com.trailnav.offline.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.trailnav.offline.data.db.OfflineMapPackEntity
import com.trailnav.offline.data.db.TrackEntity
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.maps.PmTilesRegionExtractor
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.CountryRegionGroup
import com.trailnav.offline.data.model.DownloadStatus
import com.trailnav.offline.data.model.MapStylePreset
import com.trailnav.offline.data.model.MapUpdateState
import com.trailnav.offline.data.model.PackDownloadState
import com.trailnav.offline.data.model.RegionCatalog
import com.trailnav.offline.data.model.RegionDetailLevel
import com.trailnav.offline.data.model.RegionSubdivision
import com.trailnav.offline.data.model.RegionalPackCatalog
import com.trailnav.offline.data.model.RegionalPackItem
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.model.UnitSystem
import com.trailnav.offline.data.nav.AddressSearchResult
import com.trailnav.offline.data.nav.DestinationGeocoder
import com.trailnav.offline.ui.FormatUtils
import com.trailnav.offline.ui.theme.TrailAmber
import com.trailnav.offline.ui.theme.TrailBlack
import com.trailnav.offline.ui.theme.TrailBorder
import com.trailnav.offline.ui.theme.TrailCyan
import com.trailnav.offline.ui.theme.TrailLime
import com.trailnav.offline.ui.theme.TrailRed
import com.trailnav.offline.ui.theme.TrailSurfaceElevated
import com.trailnav.offline.ui.theme.TrailTextPrimary
import com.trailnav.offline.ui.theme.TrailTextSecondary
import java.util.Locale

private val TRACK_COLOR_PALETTE = listOf("#76FF03", "#00E5FF", "#FFB300", "#FF3D00", "#E040FB")
private val QUICK_WAYPOINT_CATEGORIES = listOf("Camp", "Hazard", "Fuel", "Water", "Trailhead", "Destination")

@Composable
fun ControlSheetContent(
    initialTab: Int = 0,
    telemetry: TelemetryState,
    settings: AppSettings,
    activeDestination: ActiveDestination?,
    activeRoute: ComputedRoute?,
    isComputingRoute: Boolean,
    addressResults: List<AddressSearchResult>,
    isSearchingAddress: Boolean,
    mapPacks: List<OfflineMapPackEntity>,
    downloadStates: Map<String, PackDownloadState>,
    mapUpdateState: MapUpdateState,
    tracks: List<TrackEntity>,
    waypoints: List<WaypointEntity>,
    onPickSafFolder: () -> Unit,
    onPickMapFile: () -> Unit,
    onFocusMapPack: (OfflineMapPackEntity) -> Unit,
    onDeleteMapPack: (OfflineMapPackEntity) -> Unit,
    onUpdateAllMaps: () -> Unit,
    onUpdateSingleMapPack: (OfflineMapPackEntity) -> Unit,
    onCancelMapUpdates: () -> Unit,
    onStartOrResumeDownload: (RegionalPackItem) -> Unit,
    onStartOrResumeRegionDownload: (RegionSubdivision, RegionDetailLevel) -> Unit,
    onDownloadTrailDetailHere: () -> Unit,
    onDownloadTrailDetailDestination: () -> Unit,
    onCancelRegionDownload: (String) -> Unit,
    onPauseDownload: (String) -> Unit,
    onSearchAddress: (String) -> Unit,
    onSetDestination: (name: String, lat: Double, lon: Double, waypointId: Long?) -> Unit,
    onClearDestination: () -> Unit,
    onNextWaypoint: () -> Unit,
    onImportGpx: () -> Unit,
    onToggleTrackVisibility: (Long, Boolean) -> Unit,
    onCycleTrackColor: (TrackEntity) -> Unit,
    onExportTrack: (Long) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onDropQuickWaypoint: (category: String, customName: String) -> Unit,
    onAddWaypointAt: (name: String, category: String, lat: Double, lon: Double, desc: String) -> Unit,
    onUpdateWaypoint: (WaypointEntity) -> Unit,
    onToggleWaypointVisibility: (Long, Boolean) -> Unit,
    onMoveWaypoint: (Long, Boolean) -> Unit,
    onFocusWaypoint: (WaypointEntity) -> Unit,
    onDeleteWaypoint: (WaypointEntity) -> Unit,
    onDeleteAllWaypoints: () -> Unit,
    onExportAllWaypoints: () -> Unit,
    onUpdateConnectWaypointsAsRoute: (Boolean) -> Unit,
    onUpdateAllowHighways: (Boolean) -> Unit,
    onUpdateAllowFerries: (Boolean) -> Unit,
    onUpdateAllowTolls: (Boolean) -> Unit,
    onUpdateVoiceNavigation: (Boolean) -> Unit,
    onUpdateUnits: (UnitSystem) -> Unit,
    onUpdateMapStyle: (MapStylePreset) -> Unit,
    onUpdateKeepScreenOn: (Boolean) -> Unit,
    onUpdateBrightnessLock: (Boolean, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    val tabs = listOf(
        "Maps" to Icons.Default.Map,
        "Navigate" to Icons.Default.Navigation,
        "Trails" to Icons.Default.Route,
        "Settings" to Icons.Default.Settings
    )

    Column(modifier = modifier.fillMaxWidth()) {
        TabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { index, (title, icon) ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, maxLines = 1) },
                    icon = { Icon(icon, contentDescription = title, modifier = Modifier.size(18.dp)) }
                )
            }
        }

        when (selectedTab) {
            0 -> OfflineMapsTab(
                safTreeUri = settings.safTreeUri,
                activeDestination = activeDestination,
                mapPacks = mapPacks,
                downloadStates = downloadStates,
                mapUpdateState = mapUpdateState,
                onPickSafFolder = onPickSafFolder,
                onPickMapFile = onPickMapFile,
                onFocusMapPack = onFocusMapPack,
                onDeleteMapPack = onDeleteMapPack,
                onUpdateAllMaps = onUpdateAllMaps,
                onUpdateSingleMapPack = onUpdateSingleMapPack,
                onCancelMapUpdates = onCancelMapUpdates,
                onStartOrResumeDownload = onStartOrResumeDownload,
                onStartOrResumeRegionDownload = onStartOrResumeRegionDownload,
                onDownloadTrailDetailHere = onDownloadTrailDetailHere,
                onDownloadTrailDetailDestination = onDownloadTrailDetailDestination,
                onCancelRegionDownload = onCancelRegionDownload,
                onPauseDownload = onPauseDownload
            )
            1 -> NavigateDestinationTab(
                telemetry = telemetry,
                settings = settings,
                activeDestination = activeDestination,
                activeRoute = activeRoute,
                isComputingRoute = isComputingRoute,
                addressResults = addressResults,
                isSearchingAddress = isSearchingAddress,
                waypointCount = waypoints.size,
                onSearchAddress = onSearchAddress,
                onSetDestination = onSetDestination,
                onClearDestination = onClearDestination,
                onNextWaypoint = onNextWaypoint,
                onAddWaypointAt = onAddWaypointAt,
                onUpdateAllowHighways = onUpdateAllowHighways,
                onUpdateAllowFerries = onUpdateAllowFerries,
                onUpdateAllowTolls = onUpdateAllowTolls,
                onUpdateVoiceNavigation = onUpdateVoiceNavigation
            )
            2 -> TrailsAndWaypointsTab(
                unitSystem = settings.unitSystem,
                connectWaypointsAsRoute = settings.connectWaypointsAsRoute,
                tracks = tracks,
                waypoints = waypoints,
                onImportGpx = onImportGpx,
                onToggleTrackVisibility = onToggleTrackVisibility,
                onCycleTrackColor = onCycleTrackColor,
                onExportTrack = onExportTrack,
                onDeleteTrack = onDeleteTrack,
                onDropQuickWaypoint = onDropQuickWaypoint,
                onSetDestination = onSetDestination,
                onUpdateWaypoint = onUpdateWaypoint,
                onToggleWaypointVisibility = onToggleWaypointVisibility,
                onMoveWaypoint = onMoveWaypoint,
                onFocusWaypoint = onFocusWaypoint,
                onDeleteWaypoint = onDeleteWaypoint,
                onDeleteAllWaypoints = onDeleteAllWaypoints,
                onExportAllWaypoints = onExportAllWaypoints,
                onUpdateConnectWaypointsAsRoute = onUpdateConnectWaypointsAsRoute
            )
            3 -> SettingsTab(
                settings = settings,
                onUpdateUnits = onUpdateUnits,
                onUpdateMapStyle = onUpdateMapStyle,
                onUpdateKeepScreenOn = onUpdateKeepScreenOn,
                onUpdateBrightnessLock = onUpdateBrightnessLock,
                onUpdateAllowHighways = onUpdateAllowHighways,
                onUpdateAllowFerries = onUpdateAllowFerries,
                onUpdateAllowTolls = onUpdateAllowTolls,
                onUpdateVoiceNavigation = onUpdateVoiceNavigation
            )
        }
    }
}

@Composable
private fun NavigateDestinationTab(
    telemetry: TelemetryState,
    settings: AppSettings,
    activeDestination: ActiveDestination?,
    activeRoute: ComputedRoute?,
    isComputingRoute: Boolean,
    addressResults: List<AddressSearchResult>,
    isSearchingAddress: Boolean,
    waypointCount: Int,
    onSearchAddress: (String) -> Unit,
    onSetDestination: (name: String, lat: Double, lon: Double, waypointId: Long?) -> Unit,
    onClearDestination: () -> Unit,
    onNextWaypoint: () -> Unit,
    onAddWaypointAt: (name: String, category: String, lat: Double, lon: Double, desc: String) -> Unit,
    onUpdateAllowHighways: (Boolean) -> Unit,
    onUpdateAllowFerries: (Boolean) -> Unit,
    onUpdateAllowTolls: (Boolean) -> Unit,
    onUpdateVoiceNavigation: (Boolean) -> Unit
) {
    val unitSystem = settings.unitSystem
    var addressQuery by remember { mutableStateOf("") }
    var coordSingleInput by remember { mutableStateOf("") }
    var latInput by remember { mutableStateOf("") }
    var lonInput by remember { mutableStateOf("") }
    var coordName by remember { mutableStateOf("") }
    var coordCategory by remember { mutableStateOf("Destination") }
    var coordError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active Destination Banner inside sheet
        if (activeDestination != null) {
            item {
                val dist = GpxParser.haversineMeters(
                    telemetry.latitude, telemetry.longitude,
                    activeDestination.latitude, activeDestination.longitude
                )
                val brg = DestinationGeocoder.computeBearingDegrees(
                    telemetry.latitude, telemetry.longitude,
                    activeDestination.latitude, activeDestination.longitude
                )
                val hasRoadRoute = activeRoute != null && !activeRoute.isDirectFallback
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TrailSurfaceElevated,
                    border = BorderStroke(1.5.dp, if (hasRoadRoute) TrailCyan else Color(0xFFFF4081))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Flag, contentDescription = null, tint = if (hasRoadRoute) TrailCyan else Color(0xFFFF4081))
                                Text(activeDestination.name, style = MaterialTheme.typography.titleMedium)
                            }
                            Row {
                                if (waypointCount > 1) {
                                    IconButton(onClick = onNextWaypoint) {
                                        Icon(Icons.Default.SkipNext, contentDescription = "Next Waypoint", tint = TrailAmber)
                                    }
                                }
                                IconButton(onClick = onClearDestination) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear Destination", tint = TrailRed)
                                }
                            }
                        }
                        val routeLine = when {
                            isComputingRoute -> "Calculating best route..."
                            hasRoadRoute -> {
                                val r = activeRoute!!
                                val eta = FormatUtils.formatDuration(r.durationSeconds)
                                "${FormatUtils.formatDistance(r.distanceMeters, unitSystem)}" +
                                    (if (eta != null) " • $eta" else "") +
                                    " • ${r.summary}"
                            }
                            else -> "${FormatUtils.formatDistance(dist, unitSystem)} • Bearing ${FormatUtils.formatHeadingCardinal(brg)} • Direct Line"
                        }
                        Text(
                            text = routeLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (hasRoadRoute) TrailCyan else Color(0xFFFF80AB)
                        )
                        activeRoute?.takeIf { !it.isDirectFallback }?.nextInstruction?.let { instr ->
                            Text(text = instr, style = MaterialTheme.typography.labelSmall, color = TrailLime)
                        }
                        Text(
                            text = String.format(Locale.US, "%.5f°, %.5f°", activeDestination.latitude, activeDestination.longitude),
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailTextSecondary
                        )
                    }
                }
            }
        }

        // Route Preferences Quick Toggles (Highways, Ferries, Tolled Roads)
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.dp, TrailBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Route Preferences (Auto-Reroutes)", style = MaterialTheme.typography.labelMedium, color = TrailLime)
                    Text(
                        "Toggle road types allowed when auto-routing. Falls back to dotted direct line if no road route exists.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = settings.allowHighways,
                            onClick = { onUpdateAllowHighways(!settings.allowHighways) },
                            label = { Text(if (settings.allowHighways) "Highways: ON" else "Highways: OFF") }
                        )
                        FilterChip(
                            selected = settings.allowFerries,
                            onClick = { onUpdateAllowFerries(!settings.allowFerries) },
                            label = { Text(if (settings.allowFerries) "Ferries: ON" else "Ferries: OFF") }
                        )
                        FilterChip(
                            selected = settings.allowTolls,
                            onClick = { onUpdateAllowTolls(!settings.allowTolls) },
                            label = { Text(if (settings.allowTolls) "Tolls: ON" else "Tolls: OFF") }
                        )
                    }
                }
            }
        }

        // 1. Place, Lake, Park, or Street Address Lookup
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.dp, TrailBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Find Place, Lake, or Address", style = MaterialTheme.typography.titleMedium, color = TrailAmber)
                    Text(
                        "Find any lake, park, landmark, town, or street address by name (offline lakes/waypoints + OpenStreetMap online).",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = addressQuery,
                            onValueChange = { addressQuery = it },
                            label = { Text("Lake, Park, Place, or Address") },
                            placeholder = { Text("e.g. Lake Simcoe, Algonquin, 123 Main St") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onSearchAddress(addressQuery) },
                            enabled = addressQuery.isNotBlank() && !isSearchingAddress,
                            colors = ButtonDefaults.buttonColors(containerColor = TrailAmber, contentColor = TrailBlack)
                        ) {
                            if (isSearchingAddress) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TrailBlack)
                            } else {
                                Icon(Icons.Default.Search, contentDescription = "Search")
                            }
                        }
                    }

                    addressResults.forEach { res ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = TrailBlack.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, TrailBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(res.title, style = MaterialTheme.typography.labelMedium, color = TrailTextPrimary)
                                    Text(res.subtitle, style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary, maxLines = 2)
                                    Text(
                                        "${res.source} • ${String.format(Locale.US, "%.5f°, %.5f°", res.latitude, res.longitude)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TrailCyan
                                    )
                                }
                                TextButton(onClick = {
                                    onAddWaypointAt(res.title, "Destination", res.latitude, res.longitude, res.subtitle)
                                }) {
                                    Text("+Wpt", color = TrailLime)
                                }
                                Button(
                                    onClick = { onSetDestination(res.title, res.latitude, res.longitude, null) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF4081), contentColor = Color.White)
                                ) {
                                    Text("Go")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Destination Coordinates (Degrees - 100% Offline)
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.dp, TrailBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter Destination Degrees (100% Offline)", style = MaterialTheme.typography.titleMedium, color = TrailCyan)
                    Text(
                        "Supports Decimal (45.4215, -75.6972), Hemisphere (45.4215 N, 75.6972 W), or DMS (45°25'17\"N 75°41'50\"W).",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )

                    OutlinedTextField(
                        value = coordSingleInput,
                        onValueChange = {
                            coordSingleInput = it
                            coordError = null
                        },
                        label = { Text("Paste Full Coordinates (DD / DDM / DMS)") },
                        placeholder = { Text("45.4215, -75.6972 or 45°25'17\"N 75°41'50\"W") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = latInput,
                            onValueChange = {
                                latInput = it
                                coordError = null
                            },
                            label = { Text("Latitude (°)") },
                            placeholder = { Text("45.4215") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lonInput,
                            onValueChange = {
                                lonInput = it
                                coordError = null
                            },
                            label = { Text("Longitude (°)") },
                            placeholder = { Text("-75.6972") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = coordName,
                        onValueChange = { coordName = it },
                        label = { Text("Label (optional)") },
                        placeholder = { Text("e.g., Basecamp / Trailhead") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        QUICK_WAYPOINT_CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = coordCategory == cat,
                                onClick = { coordCategory = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    if (coordError != null) {
                        Text(coordError!!, style = MaterialTheme.typography.labelSmall, color = TrailRed)
                    }

                    fun resolveInputCoord() = if (coordSingleInput.isNotBlank()) {
                        DestinationGeocoder.parseCoordinates(coordSingleInput)
                    } else {
                        DestinationGeocoder.parseSeparateLatLon(latInput, lonInput)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val parsed = resolveInputCoord()
                                if (parsed == null) {
                                    coordError = "Invalid degrees. Try 45.4215, -75.6972 or 45°25'17\"N 75°41'50\"W"
                                } else {
                                    val label = coordName.trim().ifBlank {
                                        String.format(Locale.US, "%.4f°, %.4f°", parsed.latitude, parsed.longitude)
                                    }
                                    onSetDestination(label, parsed.latitude, parsed.longitude, null)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF4081), contentColor = Color.White)
                        ) {
                            Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Navigate To")
                        }
                        OutlinedButton(
                            onClick = {
                                val parsed = resolveInputCoord()
                                if (parsed == null) {
                                    coordError = "Invalid degrees. Try 45.4215, -75.6972 or 45°25'17\"N 75°41'50\"W"
                                } else {
                                    val label = coordName.trim().ifBlank {
                                        "$coordCategory (${String.format(Locale.US, "%.3f, %.3f", parsed.latitude, parsed.longitude)})"
                                    }
                                    onAddWaypointAt(label, coordCategory, parsed.latitude, parsed.longitude, "Added via degrees")
                                    coordSingleInput = ""
                                    latInput = ""
                                    lonInput = ""
                                    coordName = ""
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save Waypoint", color = TrailLime)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun OfflineMapsTab(
    safTreeUri: String?,
    activeDestination: ActiveDestination?,
    mapPacks: List<OfflineMapPackEntity>,
    downloadStates: Map<String, PackDownloadState>,
    mapUpdateState: MapUpdateState,
    onPickSafFolder: () -> Unit,
    onPickMapFile: () -> Unit,
    onFocusMapPack: (OfflineMapPackEntity) -> Unit,
    onDeleteMapPack: (OfflineMapPackEntity) -> Unit,
    onUpdateAllMaps: () -> Unit,
    onUpdateSingleMapPack: (OfflineMapPackEntity) -> Unit,
    onCancelMapUpdates: () -> Unit,
    onStartOrResumeDownload: (RegionalPackItem) -> Unit,
    onStartOrResumeRegionDownload: (RegionSubdivision, RegionDetailLevel) -> Unit,
    onDownloadTrailDetailHere: () -> Unit,
    onDownloadTrailDetailDestination: () -> Unit,
    onCancelRegionDownload: (String) -> Unit,
    onPauseDownload: (String) -> Unit
) {
    var customUrl by remember { mutableStateOf("") }
    var customName by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf<CountryRegionGroup?>(null) }
    var selectedSubdivision by remember { mutableStateOf<RegionSubdivision?>(null) }
    var selectedDetailLevel by remember { mutableStateOf(RegionDetailLevel.STANDARD) }
    var showDownloadedMapsDialog by remember { mutableStateOf(false) }
    val trailDetailStates = downloadStates.entries.filter { it.key.startsWith("trail_hd_") }.map { it.value }
    val totalInstalledBytes = remember(mapPacks) { mapPacks.sumOf { it.sizeBytes } }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Local Storage / microSD (SAF)", style = MaterialTheme.typography.titleMedium, color = TrailAmber)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onPickSafFolder,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = TrailAmber, contentColor = TrailBlack)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan SD Folder")
                }
                OutlinedButton(
                    onClick = onPickMapFile,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick Map File")
                }
            }
            if (!safTreeUri.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Linked SAF Folder: ${safTreeUri.takeLast(48)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TrailTextSecondary
                )
            }
        }

        // Compact Installed Maps Manager Card (replaces cluttered inline list)
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.2.dp, TrailLime.copy(alpha = 0.7f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Offline Maps on Device",
                            style = MaterialTheme.typography.titleMedium,
                            color = TrailTextPrimary
                        )
                        Text(
                            text = if (mapPacks.isEmpty()) {
                                "No offline maps downloaded yet. Download any country or region below."
                            } else {
                                "${mapPacks.size} map(s) active & seamlessly merged • ${FormatUtils.formatBytes(totalInstalledBytes)}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (mapPacks.isEmpty()) TrailTextSecondary else TrailLime
                        )
                    }

                    Button(
                        onClick = { showDownloadedMapsDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = TrailCyan, contentColor = TrailBlack)
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Maps downloaded on this device (${mapPacks.size})")
                    }

                    if (mapUpdateState.isUpdating) {
                        OutlinedButton(
                            onClick = onCancelMapUpdates,
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.2.dp, TrailRed)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp), tint = TrailRed)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cancel Map Update", color = TrailRed)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onUpdateAllMaps,
                            enabled = mapPacks.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(
                                1.2.dp,
                                if (mapPacks.isNotEmpty()) TrailLime else TrailBorder
                            )
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (mapPacks.isNotEmpty()) TrailLime else TrailTextSecondary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Update Maps",
                                color = if (mapPacks.isNotEmpty()) TrailLime else TrailTextSecondary
                            )
                        }
                    }

                    if (mapUpdateState.isUpdating) {
                        val pct = (mapUpdateState.progressFraction * 100f).toInt()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Updating ${mapUpdateState.currentIndex}/${mapUpdateState.totalCount}: ${mapUpdateState.currentMapName.orEmpty()} ($pct%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TrailCyan
                            )
                            if (mapUpdateState.progressFraction > 0f) {
                                LinearProgressIndicator(
                                    progress = { mapUpdateState.progressFraction },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = TrailLime
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = TrailLime
                                )
                            }
                            if (!mapUpdateState.detailLabel.isNullOrBlank()) {
                                Text(
                                    text = mapUpdateState.detailLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TrailTextSecondary
                                )
                            }
                        }
                    } else if (!mapUpdateState.lastSummary.isNullOrBlank()) {
                        Text(
                            text = mapUpdateState.lastSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailCyan
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(4.dp))
            // High-Detail Backcountry Terrain Trails (z12-z14) Merger Card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.2.dp, TrailLime.copy(alpha = 0.7f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "High-Detail Terrain Trails (z12–z14)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TrailLime
                    )
                    Text(
                        "Small backcountry paths, logging tracks, footpaths & creeks appear at z12–z14. Downloads a 28 km radius and merges seamlessly on top of your offline maps!",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )
                    Button(
                        onClick = onDownloadTrailDetailHere,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = TrailLime, contentColor = TrailBlack)
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add z12–z14 Trails Around Map View (28 km)")
                    }
                    if (activeDestination != null) {
                        OutlinedButton(
                            onClick = onDownloadTrailDetailDestination,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp), tint = TrailCyan)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add z12–z14 Trails Around ${activeDestination.name}", color = TrailCyan)
                        }
                    }
                    trailDetailStates.forEach { st ->
                        if (st.status != DownloadStatus.IDLE) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (!st.detailLabel.isNullOrBlank()) {
                                    Text(st.detailLabel, style = MaterialTheme.typography.labelSmall, color = TrailCyan)
                                }
                                if (st.totalBytes > 0L || st.progressOverride != null) {
                                    LinearProgressIndicator(
                                        progress = { st.progressFraction },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = if (st.status == DownloadStatus.ERROR) TrailRed else TrailLime
                                    )
                                } else if (st.status == DownloadStatus.DOWNLOADING) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TrailLime)
                                }
                                val pct = (st.progressFraction * 100f).toInt()
                                val label = when (st.status) {
                                    DownloadStatus.DOWNLOADING -> if (st.totalBytes > 0L) {
                                        "($pct%) ${FormatUtils.formatBytes(st.bytesDownloaded)} / ${FormatUtils.formatBytes(st.totalBytes)}"
                                    } else {
                                        "($pct%) ${FormatUtils.formatBytes(st.bytesDownloaded)} saved"
                                    }
                                    DownloadStatus.COMPLETED -> "Done! Zoom in to z12–z14 to see small trails."
                                    DownloadStatus.ERROR -> "Error: ${st.errorMessage ?: "Failed"}"
                                    DownloadStatus.PAUSED -> "Paused ($pct%)"
                                    DownloadStatus.IDLE -> ""
                                }
                                Text(label, style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                            }
                        }
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(4.dp))
            RegionSelectorDownloadSection(
                selectedCountry = selectedCountry,
                selectedSubdivision = selectedSubdivision,
                selectedDetailLevel = selectedDetailLevel,
                downloadStates = downloadStates,
                onSelectCountry = { country ->
                    selectedCountry = country
                    selectedSubdivision = null
                },
                onSelectDetailLevel = { selectedDetailLevel = it },
                onSelectSubdivisionAndAutoDownload = { region ->
                    selectedSubdivision = region
                    onStartOrResumeRegionDownload(region, selectedDetailLevel)
                },
                onPauseDownload = onPauseDownload,
                onResumeRegionDownload = { region ->
                    onStartOrResumeRegionDownload(region, selectedDetailLevel)
                },
                onCancelRegionDownload = onCancelRegionDownload
            )
        }

        item {
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Quick Sample Packs (Pause/Resume)", style = MaterialTheme.typography.titleMedium, color = TrailCyan)
        }

        items(RegionalPackCatalog.defaultPacks, key = { "catalog_pack_${it.id}" }) { pack ->
            val state = downloadStates[pack.id]
            DownloadPackCard(
                pack = pack,
                state = state,
                onStartOrResume = { onStartOrResumeDownload(pack) },
                onPause = { onPauseDownload(pack.id) }
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.dp, TrailBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Custom HTTP/HTTPS .pmtiles / .mbtiles URL", style = MaterialTheme.typography.labelMedium, color = TrailAmber)
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Pack Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text("https://.../region.pmtiles") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val trimmed = customUrl.trim()
                            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                                val fmt = if (trimmed.lowercase().contains(".mbtiles")) "MBTILES" else "PMTILES"
                                val id = "custom_${trimmed.hashCode()}"
                                onStartOrResumeDownload(
                                    RegionalPackItem(
                                        id = id,
                                        name = customName.ifBlank { "Custom Regional Pack" },
                                        region = "Custom URL",
                                        format = fmt,
                                        url = trimmed,
                                        estimatedSizeLabel = "Custom",
                                        centerLat = 45.5017,
                                        centerLon = -73.5673
                                    )
                                )
                            }
                        },
                        enabled = customUrl.trim().startsWith("http"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download Custom Pack")
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showDownloadedMapsDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadedMapsDialog = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Maps Downloaded on This Device (${mapPacks.size})")
                    if (mapPacks.isNotEmpty()) {
                        Text(
                            text = "Total: ${FormatUtils.formatBytes(totalInstalledBytes)} • Tap a map to view on map",
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailLime
                        )
                    }
                }
            },
            text = {
                if (mapPacks.isEmpty()) {
                    Text(
                        text = "No offline map packs are installed on this device yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TrailTextSecondary
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(mapPacks, key = { "dialog_pack_${it.id}" }) { pack ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = TrailSurfaceElevated,
                                border = BorderStroke(1.dp, TrailLime.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showDownloadedMapsDialog = false
                                        onFocusMapPack(pack)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pack.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TrailTextPrimary
                                        )
                                        Text(
                                            text = "${pack.format} • ${FormatUtils.formatBytes(pack.sizeBytes)} • z${pack.minZoom}-${pack.maxZoom}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TrailLime
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                showDownloadedMapsDialog = false
                                                onUpdateSingleMapPack(pack)
                                            },
                                            enabled = !mapUpdateState.isUpdating
                                        ) {
                                            Icon(
                                                Icons.Default.Refresh,
                                                contentDescription = "Update Map Pack",
                                                tint = if (mapUpdateState.isUpdating) TrailTextSecondary else TrailCyan
                                            )
                                        }
                                        IconButton(onClick = { onDeleteMapPack(pack) }) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete Map Pack",
                                                tint = TrailRed
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadedMapsDialog = false }) {
                    Text("Close")
                }
            },
            dismissButton = if (mapPacks.isNotEmpty() && !mapUpdateState.isUpdating) {
                {
                    TextButton(onClick = {
                        showDownloadedMapsDialog = false
                        onUpdateAllMaps()
                    }) {
                        Text("Update All", color = TrailLime)
                    }
                }
            } else {
                null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RegionSelectorDownloadSection(
    selectedCountry: CountryRegionGroup?,
    selectedSubdivision: RegionSubdivision?,
    selectedDetailLevel: RegionDetailLevel,
    downloadStates: Map<String, PackDownloadState>,
    onSelectCountry: (CountryRegionGroup) -> Unit,
    onSelectDetailLevel: (RegionDetailLevel) -> Unit,
    onSelectSubdivisionAndAutoDownload: (RegionSubdivision) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeRegionDownload: (RegionSubdivision) -> Unit,
    onCancelRegionDownload: (String) -> Unit
) {
    var showCountryPickerDialog by remember { mutableStateOf(false) }
    var showSubdivisionPickerDialog by remember { mutableStateOf(false) }
    var countrySearchQuery by remember { mutableStateOf("") }
    var subdivisionSearchQuery by remember { mutableStateOf("") }

    val activeState = selectedSubdivision?.let { downloadStates[it.id] }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TrailSurfaceElevated,
        border = BorderStroke(1.dp, TrailBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Public,
                    contentDescription = null,
                    tint = TrailLime,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Download by Country & Region (${RegionCatalog.countries.size} Countries)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TrailLime
                    )
                    Text(
                        text = "Pick any country worldwide, then select a region, province, or state to auto-download offline OSM vector maps.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )
                }
            }

            // Detail level selector
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                RegionDetailLevel.entries.forEach { level ->
                    FilterChip(
                        selected = selectedDetailLevel == level,
                        onClick = { onSelectDetailLevel(level) },
                        label = { Text(level.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            // 1. Searchable Country Picker Trigger
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        countrySearchQuery = ""
                        showCountryPickerDialog = true
                    }
            ) {
                OutlinedTextField(
                    value = selectedCountry?.name ?: "",
                    onValueChange = {},
                    readOnly = true,
                    enabled = false,
                    label = { Text("Country (${RegionCatalog.countries.size} Available)") },
                    placeholder = { Text("Tap to search & select a country") },
                    trailingIcon = {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Select Country", tint = TrailTextSecondary)
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 2. Province / Territory / State / Region Picker (or direct 1-tap button for single-region countries)
            if (selectedCountry != null) {
                if (selectedCountry.subdivisions.size == 1) {
                    val onlySub = selectedCountry.subdivisions.first()
                    val effZoom = PmTilesRegionExtractor.computeEffectiveMaxZoom(onlySub, selectedDetailLevel.targetMaxZoom)
                    Button(
                        onClick = { onSelectSubdivisionAndAutoDownload(onlySub) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = TrailLime, contentColor = TrailBlack)
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download ${onlySub.name} [z0-z$effZoom]")
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                subdivisionSearchQuery = ""
                                showSubdivisionPickerDialog = true
                            }
                    ) {
                        OutlinedTextField(
                            value = selectedSubdivision?.name ?: "",
                            onValueChange = {},
                            readOnly = true,
                            enabled = false,
                            label = { Text("${selectedCountry.subdivisionLabel} (Auto-Download)") },
                            placeholder = { Text("Tap to choose ${selectedCountry.subdivisionLabel}") },
                            trailingIcon = {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Select Region", tint = TrailTextSecondary)
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Active region download progress card with Pause / Resume / Cancel
            if (selectedSubdivision != null && activeState != null && activeState.status != DownloadStatus.IDLE) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = TrailBlack.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, TrailBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${selectedSubdivision.name} (${selectedSubdivision.countryCode})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TrailTextPrimary
                                )
                                if (!activeState.detailLabel.isNullOrBlank()) {
                                    Text(
                                        text = activeState.detailLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TrailCyan
                                    )
                                }
                            }
                            Row {
                                when (activeState.status) {
                                    DownloadStatus.DOWNLOADING -> {
                                        IconButton(onClick = { onPauseDownload(selectedSubdivision.id) }) {
                                            Icon(Icons.Default.Pause, contentDescription = "Pause", tint = TrailAmber)
                                        }
                                    }
                                    DownloadStatus.PAUSED, DownloadStatus.ERROR -> {
                                        IconButton(onClick = { onResumeRegionDownload(selectedSubdivision) }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume", tint = TrailLime)
                                        }
                                    }
                                    else -> Unit
                                }
                                if (activeState.status != DownloadStatus.COMPLETED) {
                                    IconButton(onClick = { onCancelRegionDownload(selectedSubdivision.id) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Cancel", tint = TrailRed)
                                    }
                                }
                            }
                        }

                        if (activeState.totalBytes > 0L || activeState.progressOverride != null) {
                            LinearProgressIndicator(
                                progress = { activeState.progressFraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = if (activeState.status == DownloadStatus.ERROR) TrailRed else TrailLime
                            )
                        } else if (activeState.status == DownloadStatus.DOWNLOADING) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TrailLime)
                        }

                        val pct = (activeState.progressFraction * 100f).toInt()
                        val msg = when (activeState.status) {
                            DownloadStatus.DOWNLOADING -> if (activeState.totalBytes > 0L) {
                                "Downloading ($pct%): ${FormatUtils.formatBytes(activeState.bytesDownloaded)} / ${FormatUtils.formatBytes(activeState.totalBytes)}"
                            } else {
                                "Downloading ($pct%): ${FormatUtils.formatBytes(activeState.bytesDownloaded)} saved so far"
                            }
                            DownloadStatus.PAUSED ->
                                "Paused at $pct% (${FormatUtils.formatBytes(activeState.bytesDownloaded)} saved) — tap play to resume"
                            DownloadStatus.COMPLETED ->
                                "Ready offline (${FormatUtils.formatBytes(activeState.bytesDownloaded)})"
                            DownloadStatus.ERROR ->
                                "Error: ${activeState.errorMessage ?: "Failed"} — tap play to resume"
                            DownloadStatus.IDLE -> ""
                        }
                        Text(msg, style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                    }
                }
            }
        }
    }

    if (showCountryPickerDialog) {
        val filteredCountries = remember(countrySearchQuery) {
            val q = countrySearchQuery.trim()
            if (q.isEmpty()) {
                RegionCatalog.countries
            } else {
                RegionCatalog.countries.filter {
                    it.name.contains(q, ignoreCase = true) || it.code.equals(q, ignoreCase = true)
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showCountryPickerDialog = false },
            title = { Text("Select Country (${RegionCatalog.countries.size})") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = countrySearchQuery,
                        onValueChange = { countrySearchQuery = it },
                        placeholder = { Text("Search countries...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = if (countrySearchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { countrySearchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                }
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredCountries, key = { "country_${it.code}" }) { country ->
                            val isSelected = selectedCountry?.code == country.code
                            val countLabel = if (country.subdivisions.size == 1) {
                                "Full country"
                            } else {
                                "${country.subdivisions.size} ${country.subdivisionLabel.lowercase()}s"
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) TrailLime.copy(alpha = 0.16f) else TrailSurfaceElevated,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) TrailLime else TrailBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectCountry(country)
                                        showCountryPickerDialog = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = country.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (isSelected) TrailLime else TrailTextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = countLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TrailTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCountryPickerDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showSubdivisionPickerDialog && selectedCountry != null) {
        val filteredSubdivisions = remember(selectedCountry, subdivisionSearchQuery) {
            val q = subdivisionSearchQuery.trim()
            if (q.isEmpty()) {
                selectedCountry.subdivisions
            } else {
                selectedCountry.subdivisions.filter { it.name.contains(q, ignoreCase = true) }
            }
        }
        AlertDialog(
            onDismissRequest = { showSubdivisionPickerDialog = false },
            title = { Text("${selectedCountry.name} — ${selectedCountry.subdivisionLabel}") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedCountry.subdivisions.size > 8) {
                        OutlinedTextField(
                            value = subdivisionSearchQuery,
                            onValueChange = { subdivisionSearchQuery = it },
                            placeholder = { Text("Search ${selectedCountry.subdivisionLabel.lowercase()}...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredSubdivisions, key = { "sub_${it.id}" }) { sub ->
                            val subState = downloadStates[sub.id]
                            val effZoom = PmTilesRegionExtractor.computeEffectiveMaxZoom(sub, selectedDetailLevel.targetMaxZoom)
                            val suffix = when (subState?.status) {
                                DownloadStatus.DOWNLOADING -> "Downloading..."
                                DownloadStatus.PAUSED -> "Paused"
                                DownloadStatus.COMPLETED -> "Installed"
                                else -> "z0-z$effZoom"
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = TrailSurfaceElevated,
                                border = BorderStroke(1.dp, TrailBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSubdivisionPickerDialog = false
                                        onSelectSubdivisionAndAutoDownload(sub)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = sub.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TrailTextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = suffix,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (subState?.status == DownloadStatus.COMPLETED) TrailLime else TrailCyan
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubdivisionPickerDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun DownloadPackCard(
    pack: RegionalPackItem,
    state: PackDownloadState?,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TrailSurfaceElevated,
        border = BorderStroke(1.dp, TrailBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(pack.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${pack.region} • ${pack.format} • ${pack.estimatedSizeLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )
                }
                when (state?.status) {
                    DownloadStatus.DOWNLOADING -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Default.Pause, contentDescription = "Pause Download", tint = TrailAmber)
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        IconButton(onClick = onStartOrResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume Download", tint = TrailLime)
                        }
                    }
                    else -> {
                        IconButton(onClick = onStartOrResume) {
                            Icon(Icons.Default.CloudDownload, contentDescription = "Download Pack", tint = TrailCyan)
                        }
                    }
                }
            }

            if (state != null && state.status != DownloadStatus.IDLE) {
                if (state.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { state.progressFraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (state.status == DownloadStatus.ERROR) TrailRed else TrailCyan
                    )
                } else if (state.status == DownloadStatus.DOWNLOADING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TrailCyan)
                }
                val statusText = when (state.status) {
                    DownloadStatus.DOWNLOADING -> "Downloading: ${FormatUtils.formatBytes(state.bytesDownloaded)} / ${FormatUtils.formatBytes(state.totalBytes)}"
                    DownloadStatus.PAUSED -> "Paused at ${FormatUtils.formatBytes(state.bytesDownloaded)} (tap play to resume)"
                    DownloadStatus.COMPLETED -> "Completed (${FormatUtils.formatBytes(state.bytesDownloaded)})"
                    DownloadStatus.ERROR -> "Error: ${state.errorMessage ?: "Failed"} (tap retry to resume)"
                    DownloadStatus.IDLE -> ""
                }
                Text(statusText, style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
            }
        }
    }
}

@Composable
private fun TrailsAndWaypointsTab(
    unitSystem: UnitSystem,
    connectWaypointsAsRoute: Boolean,
    tracks: List<TrackEntity>,
    waypoints: List<WaypointEntity>,
    onImportGpx: () -> Unit,
    onToggleTrackVisibility: (Long, Boolean) -> Unit,
    onCycleTrackColor: (TrackEntity) -> Unit,
    onExportTrack: (Long) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onDropQuickWaypoint: (String, String) -> Unit,
    onSetDestination: (name: String, lat: Double, lon: Double, waypointId: Long?) -> Unit,
    onUpdateWaypoint: (WaypointEntity) -> Unit,
    onToggleWaypointVisibility: (Long, Boolean) -> Unit,
    onMoveWaypoint: (Long, Boolean) -> Unit,
    onFocusWaypoint: (WaypointEntity) -> Unit,
    onDeleteWaypoint: (WaypointEntity) -> Unit,
    onDeleteAllWaypoints: () -> Unit,
    onExportAllWaypoints: () -> Unit,
    onUpdateConnectWaypointsAsRoute: (Boolean) -> Unit
) {
    var selectedCategory by remember { mutableStateOf("Camp") }
    var waypointLabel by remember { mutableStateOf("") }
    var filterCategory by remember { mutableStateOf("All") }
    var editingWaypoint by remember { mutableStateOf<WaypointEntity?>(null) }

    val filteredWaypoints = remember(waypoints, filterCategory) {
        if (filterCategory == "All") waypoints else waypoints.filter { it.category.equals(filterCategory, ignoreCase = true) }
    }

    val routeDistanceMeters = remember(waypoints) {
        val vis = waypoints.filter { it.visible }
        var total = 0.0
        for (i in 1 until vis.size) {
            total += GpxParser.haversineMeters(
                vis[i - 1].latitude, vis[i - 1].longitude,
                vis[i].latitude, vis[i].longitude
            )
        }
        total
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("GPX Tracks (${tracks.size})", style = MaterialTheme.typography.titleMedium, color = TrailAmber)
                Button(
                    onClick = onImportGpx,
                    colors = ButtonDefaults.buttonColors(containerColor = TrailAmber, contentColor = TrailBlack)
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import .GPX")
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                Text(
                    "No tracks yet. Tap REC GPX on the HUD or import a .gpx file.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TrailTextSecondary
                )
            }
        } else {
            items(tracks, key = { "track_${it.id}" }) { track ->
                val parsedColor = runCatching { Color(android.graphics.Color.parseColor(track.colorHex)) }
                    .getOrDefault(TrailLime)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TrailSurfaceElevated,
                    border = BorderStroke(1.dp, TrailBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(parsedColor)
                                .clickable { onCycleTrackColor(track) }
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                FormatUtils.formatDistance(track.distanceMeters, unitSystem) +
                                    if (track.isRecording) " • RECORDING" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (track.isRecording) TrailRed else TrailTextSecondary
                            )
                        }
                        IconButton(onClick = { onToggleTrackVisibility(track.id, !track.visible) }) {
                            Icon(
                                imageVector = if (track.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Toggle Visibility",
                                tint = if (track.visible) TrailLime else TrailTextSecondary
                            )
                        }
                        IconButton(onClick = { onExportTrack(track.id) }) {
                            Icon(Icons.Default.SaveAlt, contentDescription = "Export GPX", tint = TrailCyan)
                        }
                        IconButton(onClick = { onDeleteTrack(track) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Track", tint = TrailRed)
                        }
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Quick Waypoint at Current GPS", style = MaterialTheme.typography.titleMedium, color = TrailLime)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                QUICK_WAYPOINT_CATEGORIES.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = waypointLabel,
                    onValueChange = { waypointLabel = it },
                    label = { Text("Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onDropQuickWaypoint(selectedCategory, waypointLabel.trim())
                        waypointLabel = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TrailLime, contentColor = TrailBlack)
                ) {
                    Text("Drop")
                }
            }
        }

        // Multi-Waypoint Manager Header & Route Controls
        item {
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Waypoint Manager (${waypoints.size})", style = MaterialTheme.typography.titleMedium, color = TrailAmber)
                if (waypoints.isNotEmpty()) {
                    Row {
                        IconButton(onClick = onExportAllWaypoints) {
                            Icon(Icons.Default.SaveAlt, contentDescription = "Export All Waypoints GPX", tint = TrailCyan)
                        }
                        IconButton(onClick = onDeleteAllWaypoints) {
                            Icon(Icons.Default.Delete, contentDescription = "Clear All Waypoints", tint = TrailRed)
                        }
                    }
                }
            }

            // Connect waypoints as multi-stop route toggle
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = TrailSurfaceElevated,
                border = BorderStroke(1.dp, TrailBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Connect Waypoints as Route", style = MaterialTheme.typography.labelMedium, color = TrailTextPrimary)
                        Text(
                            if (waypoints.count { it.visible } >= 2) {
                                "Total route across ${waypoints.count { it.visible }} stops: ${FormatUtils.formatDistance(routeDistanceMeters, unitSystem)}"
                            } else {
                                "Add 2+ visible waypoints and use Up/Down to set route order"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailTextSecondary
                        )
                    }
                    Switch(
                        checked = connectWaypointsAsRoute,
                        onCheckedChange = onUpdateConnectWaypointsAsRoute
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                (listOf("All") + QUICK_WAYPOINT_CATEGORIES).forEach { cat ->
                    FilterChip(
                        selected = filterCategory == cat,
                        onClick = { filterCategory = cat },
                        label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        if (filteredWaypoints.isEmpty()) {
            item {
                Text(
                    "No waypoints in this category. Add via Quick Drop, Navigate tab (Address or Degrees), or long-press on the map.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TrailTextSecondary
                )
            }
        } else {
            itemsIndexed(filteredWaypoints, key = { _, w -> "wpt_${w.id}" }) { index, wpt ->
                val dotColor = runCatching {
                    Color(android.graphics.Color.parseColor(MapOverlayRenderer.colorForCategory(wpt.category)))
                }.getOrDefault(TrailAmber)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = TrailSurfaceElevated,
                    border = BorderStroke(1.dp, if (wpt.visible) TrailBorder else TrailBorder.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onFocusWaypoint(wpt) }
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(if (wpt.visible) dotColor else TrailTextSecondary)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (connectWaypointsAsRoute) "#${index + 1} ${wpt.name}" else wpt.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (wpt.visible) TrailTextPrimary else TrailTextSecondary
                                )
                                Text(
                                    "${wpt.category} • ${String.format(Locale.US, "%.5f°, %.5f°", wpt.latitude, wpt.longitude)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TrailTextSecondary
                                )
                                if (wpt.description.isNotBlank()) {
                                    Text(wpt.description, style = MaterialTheme.typography.labelSmall, color = TrailCyan, maxLines = 1)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onSetDestination(wpt.name, wpt.latitude, wpt.longitude, wpt.id) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Navigation, contentDescription = "Navigate To", tint = Color(0xFFFF4081))
                            }
                            if (filterCategory == "All") {
                                IconButton(
                                    onClick = { onMoveWaypoint(wpt.id, true) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", tint = TrailAmber)
                                }
                                IconButton(
                                    onClick = { onMoveWaypoint(wpt.id, false) },
                                    enabled = index < filteredWaypoints.lastIndex,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", tint = TrailAmber)
                                }
                            }
                            IconButton(
                                onClick = { onToggleWaypointVisibility(wpt.id, !wpt.visible) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (wpt.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = "Toggle Visibility",
                                    tint = if (wpt.visible) TrailLime else TrailTextSecondary
                                )
                            }
                            IconButton(
                                onClick = { editingWaypoint = wpt },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Waypoint", tint = TrailCyan)
                            }
                            IconButton(
                                onClick = { onDeleteWaypoint(wpt) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Waypoint", tint = TrailRed)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    editingWaypoint?.let { wpt ->
        EditWaypointDialog(
            waypoint = wpt,
            onDismiss = { editingWaypoint = null },
            onSave = { updated ->
                onUpdateWaypoint(updated)
                editingWaypoint = null
            }
        )
    }
}

@Composable
private fun EditWaypointDialog(
    waypoint: WaypointEntity,
    onDismiss: () -> Unit,
    onSave: (WaypointEntity) -> Unit
) {
    var name by remember(waypoint) { mutableStateOf(waypoint.name) }
    var category by remember(waypoint) { mutableStateOf(waypoint.category) }
    var latStr by remember(waypoint) { mutableStateOf(String.format(Locale.US, "%.6f", waypoint.latitude)) }
    var lonStr by remember(waypoint) { mutableStateOf(String.format(Locale.US, "%.6f", waypoint.longitude)) }
    var notes by remember(waypoint) { mutableStateOf(waypoint.description) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Waypoint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    QUICK_WAYPOINT_CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = latStr,
                        onValueChange = { latStr = it; error = null },
                        label = { Text("Lat (°)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lonStr,
                        onValueChange = { lonStr = it; error = null },
                        label = { Text("Lon (°)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.labelSmall, color = TrailRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = DestinationGeocoder.parseSeparateLatLon(latStr, lonStr)
                if (parsed == null) {
                    error = "Invalid latitude or longitude degrees"
                } else {
                    onSave(
                        waypoint.copy(
                            name = name.trim().ifBlank { waypoint.name },
                            category = category,
                            latitude = parsed.latitude,
                            longitude = parsed.longitude,
                            description = notes.trim()
                        )
                    )
                }
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SettingsTab(
    settings: AppSettings,
    onUpdateUnits: (UnitSystem) -> Unit,
    onUpdateMapStyle: (MapStylePreset) -> Unit,
    onUpdateKeepScreenOn: (Boolean) -> Unit,
    onUpdateBrightnessLock: (Boolean, Float) -> Unit,
    onUpdateAllowHighways: (Boolean) -> Unit,
    onUpdateAllowFerries: (Boolean) -> Unit,
    onUpdateAllowTolls: (Boolean) -> Unit,
    onUpdateVoiceNavigation: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("Routing Preferences", style = MaterialTheme.typography.titleMedium, color = TrailLime)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Allow Highways", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.allowHighways, onCheckedChange = onUpdateAllowHighways)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Allow Ferries", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.allowFerries, onCheckedChange = onUpdateAllowFerries)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Allow Tolled Roads", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.allowTolls, onCheckedChange = onUpdateAllowTolls)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Voice Navigation & Route Chime", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Speak turn-by-turn distances and chime on new routes",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailTextSecondary
                    )
                }
                Switch(
                    checked = settings.voiceNavigationEnabled,
                    onCheckedChange = onUpdateVoiceNavigation
                )
            }
            HorizontalDivider(color = TrailBorder)
        }

        item {
            Text("Units", style = MaterialTheme.typography.titleMedium, color = TrailAmber)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = settings.unitSystem == UnitSystem.METRIC,
                    onClick = { onUpdateUnits(UnitSystem.METRIC) },
                    label = { Text("Metric (km/h, m) - Default") }
                )
                FilterChip(
                    selected = settings.unitSystem == UnitSystem.IMPERIAL,
                    onClick = { onUpdateUnits(UnitSystem.IMPERIAL) },
                    label = { Text("Imperial (mph, ft)") }
                )
            }
        }

        item {
            Text("Offline Map Style", style = MaterialTheme.typography.titleMedium, color = TrailAmber)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                MapStylePreset.entries.forEach { preset ->
                    FilterChip(
                        selected = settings.mapStylePreset == preset,
                        onClick = { onUpdateMapStyle(preset) },
                        label = { Text(preset.displayName) }
                    )
                }
            }
        }

        item {
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Keep Screen On (FLAG_KEEP_SCREEN_ON)", style = MaterialTheme.typography.titleMedium)
                    Text("Prevent display sleep while navigating", style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                }
                Switch(
                    checked = settings.keepScreenOn,
                    onCheckedChange = onUpdateKeepScreenOn
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Screen Brightness Lock", style = MaterialTheme.typography.titleMedium)
                    Text("Override system brightness for bright outdoor trails or night dash", style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                }
                Switch(
                    checked = settings.brightnessLockEnabled,
                    onCheckedChange = { enabled -> onUpdateBrightnessLock(enabled, settings.lockedBrightness) }
                )
            }
            if (settings.brightnessLockEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Locked Brightness: ${(settings.lockedBrightness * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = TrailCyan
                )
                Slider(
                    value = settings.lockedBrightness,
                    onValueChange = { level -> onUpdateBrightnessLock(true, level) },
                    valueRange = 0.15f..1.0f
                )
            }
        }

        item {
            val context = LocalContext.current
            HorizontalDivider(color = TrailBorder)
            Spacer(modifier = Modifier.height(8.dp))
            Text("Privacy & Legal", style = MaterialTheme.typography.titleMedium, color = TrailCyan)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "TrailNav Offline stores tracks, waypoints, and offline maps locally on your device. View our full Privacy Policy online:",
                style = MaterialTheme.typography.labelSmall,
                color = TrailTextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open Privacy Policy", color = TrailCyan)
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private const val PRIVACY_POLICY_URL = "https://vkghost.github.io/TrailNavOffline/privacy-policy.html"

fun nextTrackColor(currentHex: String): String {
    val idx = TRACK_COLOR_PALETTE.indexOfFirst { it.equals(currentHex, ignoreCase = true) }
    return TRACK_COLOR_PALETTE[(idx + 1) % TRACK_COLOR_PALETTE.size]
}
