package com.trailnav.offline.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trailnav.offline.R
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.model.tr
import com.trailnav.offline.data.nav.AddressSearchResult
import com.trailnav.offline.data.nav.DestinationGeocoder
import com.trailnav.offline.ui.FormatUtils
import com.trailnav.offline.ui.theme.TrailAmber
import com.trailnav.offline.ui.theme.TrailBlack
import com.trailnav.offline.ui.theme.TrailBorder
import com.trailnav.offline.ui.theme.TrailCyan
import com.trailnav.offline.ui.theme.TrailLime
import com.trailnav.offline.ui.theme.TrailRed
import com.trailnav.offline.ui.theme.TrailSurface
import com.trailnav.offline.ui.theme.TrailTextPrimary
import com.trailnav.offline.ui.theme.TrailTextSecondary

@Composable
fun HudOverlay(
    telemetry: TelemetryState,
    settings: AppSettings,
    activePackName: String?,
    activeDestination: ActiveDestination?,
    activeRoute: ComputedRoute?,
    isComputingRoute: Boolean,
    addressResults: List<AddressSearchResult>,
    isSearchingAddress: Boolean,
    waypointCount: Int,
    followGps: Boolean,
    hasLocationPermission: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenNavigate: () -> Unit,
    onSearchAddress: (String) -> Unit,
    onClearAddressResults: () -> Unit,
    onSetDestination: (name: String, lat: Double, lon: Double, waypointId: Long?) -> Unit,
    onSaveSearchResultAsWaypoint: (AddressSearchResult) -> Unit,
    onStartDrivingView: () -> Unit,
    onNextWaypoint: () -> Unit,
    onClearDestination: () -> Unit,
    onToggleRecording: () -> Unit,
    onRecenter: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onToggleKeepScreenOn: () -> Unit,
    onQuickWaypoint: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (speedVal, speedUnit) = FormatUtils.formatSpeed(telemetry.speedMps, settings.unitSystem)
    val (elevVal, elevUnit) = FormatUtils.formatElevation(telemetry.altitudeMeters, settings.unitSystem)
    val accuracyText = FormatUtils.formatAccuracy(telemetry.accuracyMeters, settings.unitSystem)
    val headingText = FormatUtils.formatHeadingCardinal(telemetry.bearingDegrees)

    var searchQuery by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun submitSearch() {
        val trimmed = searchQuery.trim()
        if (trimmed.isNotEmpty()) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onSearchAddress(trimmed)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Top HUD telemetry bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = TrailBlack.copy(alpha = 0.86f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.2.dp, TrailBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Open Controls",
                            tint = TrailAmber,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    HudMetricBlock(
                        label = "SPEED",
                        value = speedVal,
                        unit = speedUnit,
                        accent = TrailAmber
                    )

                    HudMetricBlock(
                        label = "ELEV",
                        value = elevVal,
                        unit = elevUnit,
                        accent = TrailLime
                    )

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Explore,
                                contentDescription = "Heading",
                                tint = TrailCyan,
                                modifier = Modifier
                                    .size(16.dp)
                                    .rotate(-telemetry.bearingDegrees)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "HDG",
                                style = MaterialTheme.typography.labelSmall,
                                color = TrailTextSecondary
                            )
                        }
                        Text(
                            text = headingText,
                            style = MaterialTheme.typography.labelMedium,
                            color = TrailCyan
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (telemetry.hasFix) "GNSS" else "NO FIX",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (telemetry.hasFix) TrailLime else TrailRed
                        )
                        Text(
                            text = accuracyText,
                            style = MaterialTheme.typography.labelMedium,
                            color = TrailTextPrimary
                        )
                    }
                }
            }

            // Main-view Address / Lake / Park / Coordinate Search Bar
            Surface(
                color = TrailBlack.copy(alpha = 0.88f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.2.dp, TrailBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = TrailCyan,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { submitSearch() }
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = tr(R.string.search_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TrailTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { next ->
                                searchQuery = next
                                if (next.isBlank()) {
                                    onClearAddressResults()
                                }
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = TrailTextPrimary),
                            cursorBrush = SolidColor(TrailCyan),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (isSearchingAddress) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = TrailCyan
                        )
                    } else if (searchQuery.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = { submitSearch() },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = "Search Destination",
                                tint = TrailLime,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                onClearAddressResults()
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear Search",
                                tint = TrailTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Floating Search Results dropdown directly below the main search bar
            if (searchQuery.isNotBlank() && addressResults.isNotEmpty()) {
                Surface(
                    color = TrailBlack.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.2.dp, TrailCyan.copy(alpha = 0.65f))
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 250.dp)
                    ) {
                        items(addressResults.take(8)) { result ->
                            val distMeters = GpxParser.haversineMeters(
                                telemetry.latitude, telemetry.longitude,
                                result.latitude, result.longitude
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        searchQuery = ""
                                        onClearAddressResults()
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        onSetDestination(result.title, result.latitude, result.longitude, null)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Navigation,
                                    contentDescription = "Navigate",
                                    tint = TrailLime,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = result.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TrailTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FormatUtils.formatDistance(distMeters, settings.unitSystem)} • ${result.source} • ${result.subtitle}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TrailTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onSaveSearchResultAsWaypoint(result) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AddLocationAlt,
                                        contentDescription = "Save Waypoint",
                                        tint = TrailAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = TrailBorder.copy(alpha = 0.5f))
                        }
                    }
                }
            }

            // Active Destination live route distance / ETA / bearing banner
            if (activeDestination != null) {
                val directDistMeters = GpxParser.haversineMeters(
                    telemetry.latitude, telemetry.longitude,
                    activeDestination.latitude, activeDestination.longitude
                )
                val bearing = DestinationGeocoder.computeBearingDegrees(
                    telemetry.latitude, telemetry.longitude,
                    activeDestination.latitude, activeDestination.longitude
                )
                val hasRoadRoute = activeRoute != null && !activeRoute.isDirectFallback
                val borderColor = if (hasRoadRoute) TrailCyan else Color(0xFFFF4081)
                val detailLine = when {
                    isComputingRoute -> tr(R.string.hud_finding_route)
                    hasRoadRoute -> {
                        val r = activeRoute!!
                        val eta = FormatUtils.formatDuration(r.durationSeconds)
                        val distLabel = FormatUtils.formatDistance(r.distanceMeters, settings.unitSystem)
                        buildString {
                            append(distLabel)
                            if (eta != null) append(" • ").append(eta)
                            append(" • ").append(r.summary)
                        }
                    }
                    else -> "${FormatUtils.formatDistance(directDistMeters, settings.unitSystem)} • BRG ${FormatUtils.formatHeadingCardinal(bearing)} • Direct"
                }

                Surface(
                    color = TrailBlack.copy(alpha = 0.90f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, borderColor)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = null,
                            tint = borderColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeDestination.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = TrailTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = detailLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasRoadRoute) TrailCyan else Color(0xFFFF80AB),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val instr = activeRoute?.takeIf { !it.isDirectFallback }?.nextInstruction
                            if (!instr.isNullOrBlank()) {
                                Text(
                                    text = instr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TrailLime,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = onStartDrivingView, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = "Start Driving View",
                                tint = TrailLime
                            )
                        }
                        if (waypointCount > 1) {
                            IconButton(onClick = onNextWaypoint, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "Next Waypoint",
                                    tint = TrailAmber
                                )
                            }
                        }
                        IconButton(onClick = onClearDestination, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear Destination",
                                tint = TrailTextSecondary
                            )
                        }
                    }
                }
            }

            // Secondary status strip: Active Map Pack / Recording Banner / Permission warning
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = TrailSurface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TrailBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Layers,
                            contentDescription = null,
                            tint = TrailAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = activePackName ?: "Offline Grid (${settings.mapStylePreset.displayName})",
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailTextPrimary
                        )
                    }
                }

                if (telemetry.isRecording) {
                    Surface(
                        color = TrailRed.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "REC • ${FormatUtils.formatDistance(telemetry.recordedDistanceMeters, settings.unitSystem)} (${telemetry.recordedPointsCount} pts)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                } else if (!hasLocationPermission) {
                    Surface(
                        onClick = onRequestLocationPermission,
                        color = TrailAmber,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = tr(R.string.hud_tap_enable_gps),
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailBlack,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // Right-side map zoom, search destination, recenter & screen-on controls
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SmallFloatingActionButton(
                onClick = onOpenNavigate,
                containerColor = Color(0xFFFF4081),
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Search, contentDescription = "Destination Address or Degrees")
            }
            SmallFloatingActionButton(
                onClick = onZoomIn,
                containerColor = TrailSurface.copy(alpha = 0.92f),
                contentColor = TrailTextPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Zoom In")
            }
            SmallFloatingActionButton(
                onClick = onZoomOut,
                containerColor = TrailSurface.copy(alpha = 0.92f),
                contentColor = TrailTextPrimary
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Zoom Out")
            }
            SmallFloatingActionButton(
                onClick = onRecenter,
                containerColor = if (followGps) TrailCyan else TrailSurface.copy(alpha = 0.92f),
                contentColor = if (followGps) TrailBlack else TrailTextPrimary
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Recenter GPS")
            }
            SmallFloatingActionButton(
                onClick = onToggleKeepScreenOn,
                containerColor = if (settings.keepScreenOn) TrailAmber else TrailSurface.copy(alpha = 0.92f),
                contentColor = if (settings.keepScreenOn) TrailBlack else TrailTextSecondary
            ) {
                Icon(Icons.Default.BrightnessHigh, contentDescription = "Keep Screen On")
            }
        }

        // Bottom quick-action bar: Drop Waypoint + Record GPX Track
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FloatingActionButton(
                onClick = onQuickWaypoint,
                containerColor = TrailSurface.copy(alpha = 0.94f),
                contentColor = TrailLime,
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = "Drop Waypoint")
                    Text(tr(R.string.hud_waypoint), style = MaterialTheme.typography.labelMedium)
                }
            }

            FloatingActionButton(
                onClick = onToggleRecording,
                containerColor = if (telemetry.isRecording) TrailRed else TrailAmber,
                contentColor = if (telemetry.isRecording) Color.White else TrailBlack,
                shape = CircleShape
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (telemetry.isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                        contentDescription = if (telemetry.isRecording) "Stop Recording" else "Record GPX Track"
                    )
                    Text(
                        text = if (telemetry.isRecording) tr(R.string.hud_stop_gpx) else tr(R.string.hud_rec_gpx),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun HudMetricBlock(
    label: String,
    value: String,
    unit: String,
    accent: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TrailTextSecondary
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = TrailTextSecondary,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }
    }
}
