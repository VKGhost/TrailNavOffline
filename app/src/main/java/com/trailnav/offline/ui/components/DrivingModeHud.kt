package com.trailnav.offline.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.ForkLeft
import androidx.compose.material.icons.filled.ForkRight
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.RoundaboutRight
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.TurnSharpLeft
import androidx.compose.material.icons.filled.TurnSharpRight
import androidx.compose.material.icons.filled.TurnSlightLeft
import androidx.compose.material.icons.filled.TurnSlightRight
import androidx.compose.material.icons.filled.UTurnLeft
import androidx.compose.material.icons.filled.UTurnRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trailnav.offline.R
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.model.tr
import com.trailnav.offline.data.nav.NavigationGuidance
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

/**
 * Active Driving View HUD (Google Maps-style):
 * - Top turn-by-turn banner ("In X m • Turn ...") OR rotating off-road pointer arrow when no roads exist
 * - Right-side Overview toggle, Re-center, and Menu buttons
 * - Bottom dock with ETA/remaining distance, Exit, and full SPEED / ELEV / HDG / GNSS telemetry bar
 */
@Composable
fun DrivingModeHud(
    telemetry: TelemetryState,
    settings: AppSettings,
    destination: ActiveDestination,
    liveNav: LiveNavigationState?,
    isComputingRoute: Boolean,
    waypointCount: Int,
    followGps: Boolean,
    onSwitchToOverview: () -> Unit,
    onRecenter: () -> Unit,
    onOpenMenu: () -> Unit,
    onToggleRecording: () -> Unit,
    onToggleVoiceNavigation: () -> Unit,
    onNextWaypoint: () -> Unit,
    onExitNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (speedVal, speedUnit) = FormatUtils.formatSpeed(telemetry.speedMps, settings.unitSystem)
    val (elevVal, elevUnit) = FormatUtils.formatElevation(telemetry.altitudeMeters, settings.unitSystem)
    val accuracyText = FormatUtils.formatAccuracy(telemetry.accuracyMeters, settings.unitSystem)
    val headingText = FormatUtils.formatHeadingCardinal(telemetry.bearingDegrees)

    val isRoad = liveNav?.isRoadRoute == true
    val bannerBg = if (isRoad) Color(0xEE0B2A1E) else Color(0xEE261B0A)
    val bannerBorder = if (isRoad) TrailLime else TrailAmber

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Top Turn-by-Turn / Off-Road Pointer Driving Banner
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = bannerBg,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.8.dp, bannerBorder)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left: Giant Turn Arrow OR Live Rotating Off-Road Pointer Arrow
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .background(
                                    color = TrailBlack.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (liveNav != null && !liveNav.isRoadRoute) {
                                Icon(
                                    imageVector = Icons.Default.Navigation,
                                    contentDescription = "Direction Pointer",
                                    tint = TrailAmber,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .rotate(liveNav.relativeBearingDegrees)
                                )
                            } else {
                                Icon(
                                    imageVector = iconForManeuver(liveNav?.nextManeuverType ?: NavigationGuidance.MANEUVER_STRAIGHT),
                                    contentDescription = "Next Turn",
                                    tint = TrailLime,
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        // Right: "In X m" + Turn instruction (or Off-Road heading & distance)
                        Column(modifier = Modifier.weight(1f)) {
                            val primaryDistanceLine = when {
                                isComputingRoute -> tr(R.string.hud_calculating_route)
                                liveNav == null -> destination.name
                                liveNav.isRoadRoute -> tr(R.string.hud_in_distance, FormatUtils.formatDistance(liveNav.distanceToNextTurnMeters, settings.unitSystem))
                                else -> "${FormatUtils.formatDistance(liveNav.distanceToNextTurnMeters, settings.unitSystem)} • ${FormatUtils.formatHeadingCardinal(liveNav.targetBearingDegrees)}"
                            }
                            Text(
                                text = primaryDistanceLine,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 23.sp
                                ),
                                color = if (isRoad) TrailLime else TrailAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = liveNav?.nextInstruction ?: tr(R.string.hud_navigating_to, destination.name),
                                style = MaterialTheme.typography.titleMedium,
                                color = TrailTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (liveNav != null && !liveNav.isRoadRoute) {
                                Text(
                                    text = tr(R.string.hud_direct_offroad),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TrailAmber
                                )
                            }
                        }
                    }

                    // "Then:" secondary maneuver preview bar for road routes
                    val following = liveNav?.followingInstruction
                    if (isRoad && !following.isNullOrBlank()) {
                        HorizontalDivider(color = bannerBorder.copy(alpha = 0.35f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TrailBlack.copy(alpha = 0.35f))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr(R.string.hud_then),
                                style = MaterialTheme.typography.labelSmall,
                                color = TrailLime,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = following,
                                style = MaterialTheme.typography.labelMedium,
                                color = TrailTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 2. Right-side Driving Controls: Overview Mode toggle, Re-center, Menu, Record GPX
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SmallFloatingActionButton(
                onClick = onSwitchToOverview,
                containerColor = TrailSurface.copy(alpha = 0.94f),
                contentColor = TrailCyan
            ) {
                Icon(Icons.Default.Map, contentDescription = "Route Overview Mode")
            }
            SmallFloatingActionButton(
                onClick = onRecenter,
                containerColor = if (followGps) TrailCyan else TrailAmber,
                contentColor = TrailBlack
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Re-center Driving View")
            }
            SmallFloatingActionButton(
                onClick = onToggleVoiceNavigation,
                containerColor = if (settings.voiceNavigationEnabled) TrailSurface.copy(alpha = 0.94f) else TrailSurface.copy(alpha = 0.85f),
                contentColor = if (settings.voiceNavigationEnabled) TrailLime else TrailTextSecondary
            ) {
                Icon(
                    imageVector = if (settings.voiceNavigationEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    contentDescription = if (settings.voiceNavigationEnabled) "Mute Voice Navigation" else "Enable Voice Navigation"
                )
            }
            SmallFloatingActionButton(
                onClick = onToggleRecording,
                containerColor = if (telemetry.isRecording) TrailRed else TrailSurface.copy(alpha = 0.94f),
                contentColor = if (telemetry.isRecording) Color.White else TrailAmber
            ) {
                Icon(
                    imageVector = if (telemetry.isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                    contentDescription = "Toggle GPX Recording"
                )
            }
            SmallFloatingActionButton(
                onClick = onOpenMenu,
                containerColor = TrailSurface.copy(alpha = 0.94f),
                contentColor = TrailTextPrimary
            ) {
                Icon(Icons.Default.Menu, contentDescription = "Options")
            }
        }

        // 3. Bottom Driving Dock: Speedometer + ELEV + HDG + GNSS + ETA / Overview / Exit
        Surface(
            color = TrailBlack.copy(alpha = 0.92f),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            border = BorderStroke(1.2.dp, TrailBorder),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Telemetry strip: SPEED, ELEV, HDG, GNSS (always visible in driving view!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Speedometer pill
                    Surface(
                        color = TrailSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.2.dp, TrailAmber)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = speedVal,
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp),
                                color = TrailAmber
                            )
                            Text(
                                text = speedUnit.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = TrailTextSecondary
                            )
                        }
                    }

                    // ELEV
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("ELEV", style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(elevVal, style = MaterialTheme.typography.titleMedium, color = TrailLime, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(elevUnit, style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                        }
                    }

                    // HDG
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Explore,
                                contentDescription = "Heading",
                                tint = TrailCyan,
                                modifier = Modifier
                                    .size(14.dp)
                                    .rotate(-telemetry.bearingDegrees)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("HDG", style = MaterialTheme.typography.labelSmall, color = TrailTextSecondary)
                        }
                        Text(headingText, style = MaterialTheme.typography.labelMedium, color = TrailCyan)
                    }

                    // GNSS
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (telemetry.hasFix) "GNSS" else "NO FIX",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (telemetry.hasFix) TrailLime else TrailRed
                        )
                        Text(accuracyText, style = MaterialTheme.typography.labelMedium, color = TrailTextPrimary)
                    }
                }

                HorizontalDivider(color = TrailBorder)

                // Trip ETA / Remaining Distance + Overview + Exit buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val etaStr = FormatUtils.formatDuration(liveNav?.remainingDurationSeconds)
                        val remDist = FormatUtils.formatDistance(
                            liveNav?.remainingDistanceMeters ?: 0.0,
                            settings.unitSystem
                        )
                        Text(
                            text = if (etaStr != null) "$etaStr • $remDist" else "$remDist (Direct)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TrailTextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = destination.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = TrailTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (waypointCount > 1) {
                            IconButton(onClick = onNextWaypoint) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Next Waypoint", tint = TrailAmber)
                            }
                        }
                        Button(
                            onClick = onSwitchToOverview,
                            colors = ButtonDefaults.buttonColors(containerColor = TrailSurface, contentColor = TrailCyan),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(tr(R.string.hud_overview), style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = onExitNavigation,
                            colors = ButtonDefaults.buttonColors(containerColor = TrailRed, contentColor = Color.White),
                            shape = CircleShape
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Exit Driving", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun iconForManeuver(type: Int): ImageVector = when (type) {
    NavigationGuidance.MANEUVER_RIGHT,
    NavigationGuidance.MANEUVER_EXIT_RIGHT,
    NavigationGuidance.MANEUVER_RAMP_RIGHT -> Icons.Default.TurnRight
    NavigationGuidance.MANEUVER_LEFT,
    NavigationGuidance.MANEUVER_EXIT_LEFT,
    NavigationGuidance.MANEUVER_RAMP_LEFT -> Icons.Default.TurnLeft
    NavigationGuidance.MANEUVER_SLIGHT_RIGHT -> Icons.Default.TurnSlightRight
    NavigationGuidance.MANEUVER_SLIGHT_LEFT -> Icons.Default.TurnSlightLeft
    NavigationGuidance.MANEUVER_SHARP_RIGHT -> Icons.Default.TurnSharpRight
    NavigationGuidance.MANEUVER_SHARP_LEFT -> Icons.Default.TurnSharpLeft
    NavigationGuidance.MANEUVER_STAY_RIGHT -> Icons.Default.ForkRight
    NavigationGuidance.MANEUVER_STAY_LEFT -> Icons.Default.ForkLeft
    NavigationGuidance.MANEUVER_UTURN_LEFT -> Icons.Default.UTurnLeft
    NavigationGuidance.MANEUVER_UTURN_RIGHT -> Icons.Default.UTurnRight
    NavigationGuidance.MANEUVER_MERGE -> Icons.Default.Merge
    NavigationGuidance.MANEUVER_ROUNDABOUT_ENTER,
    NavigationGuidance.MANEUVER_ROUNDABOUT_EXIT -> Icons.Default.RoundaboutRight
    NavigationGuidance.MANEUVER_FERRY_ENTER,
    NavigationGuidance.MANEUVER_FERRY_EXIT -> Icons.Default.DirectionsBoat
    NavigationGuidance.MANEUVER_ARRIVE,
    NavigationGuidance.MANEUVER_ARRIVE_LEFT,
    NavigationGuidance.MANEUVER_ARRIVE_RIGHT -> Icons.Default.Flag
    else -> Icons.Default.Straight
}
