package com.trailnav.offline.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.TelemetryState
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
    waypointCount: Int,
    followGps: Boolean,
    hasLocationPermission: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenNavigate: () -> Unit,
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
                    isComputingRoute -> "Finding best route..."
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
                            text = "TAP TO ENABLE GPS",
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
                    Text("WAYPOINT", style = MaterialTheme.typography.labelMedium)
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
                        text = if (telemetry.isRecording) "STOP GPX" else "REC GPX",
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
