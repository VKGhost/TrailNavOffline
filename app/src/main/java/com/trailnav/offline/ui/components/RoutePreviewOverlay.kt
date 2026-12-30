package com.trailnav.offline.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trailnav.offline.R
import com.trailnav.offline.data.model.RoutePreviewState
import com.trailnav.offline.data.model.UnitSystem
import com.trailnav.offline.data.model.tr
import com.trailnav.offline.ui.FormatUtils
import com.trailnav.offline.ui.theme.TrailAmber
import com.trailnav.offline.ui.theme.TrailBlack
import com.trailnav.offline.ui.theme.TrailBorder
import com.trailnav.offline.ui.theme.TrailCyan
import com.trailnav.offline.ui.theme.TrailLime
import com.trailnav.offline.ui.theme.TrailSurface
import com.trailnav.offline.ui.theme.TrailSurfaceElevated
import com.trailnav.offline.ui.theme.TrailTextPrimary
import com.trailnav.offline.ui.theme.TrailTextSecondary

/**
 * Displays up to 3 selectable route options on the map with a live 5-second auto-start countdown
 * to the default (or user-selected) route before launching Active Driving Mode.
 */
@Composable
fun RoutePreviewOverlay(
    preview: RoutePreviewState,
    unitSystem: UnitSystem,
    onSelectRoute: (Int) -> Unit,
    onStartNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        Surface(
            color = TrailBlack.copy(alpha = 0.94f),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            border = BorderStroke(1.5.dp, TrailCyan.copy(alpha = 0.7f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header row: Destination name + Cancel button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Route,
                        contentDescription = null,
                        tint = TrailCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preview.destination.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = TrailTextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (preview.isLoading) {
                                tr(R.string.preview_calculating)
                            } else {
                                tr(R.string.preview_choose_auto, preview.secondsRemaining)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (preview.isLoading) TrailAmber else TrailLime
                        )
                    }
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel Route Preview",
                            tint = TrailTextSecondary
                        )
                    }
                }

                if (preview.isLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = TrailCyan
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = tr(R.string.preview_finding_3),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TrailTextPrimary
                        )
                    }
                } else {
                    // Countdown progress bar (5s -> 0s)
                    val progress = (preview.secondsRemaining.coerceIn(0, 5)) / 5f
                    LinearProgressIndicator(
                        progress = { progress },
                        color = TrailLime,
                        trackColor = TrailSurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                    )

                    // Candidate route list (up to 3 options)
                    val altDotColors = listOf(TrailAmber, Color(0xFFB388FF), Color(0xFF90A4AE))
                    var altColorIdx = 0

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        preview.candidates.forEachIndexed { idx, route ->
                            val isSelected = idx == preview.selectedIndex
                            val dotColor = if (isSelected) {
                                TrailCyan
                            } else {
                                altDotColors[altColorIdx++ % altDotColors.size]
                            }
                            val distText = FormatUtils.formatDistance(route.distanceMeters, unitSystem)
                            val etaText = FormatUtils.formatDuration(route.durationSeconds)
                            val metricsLine = buildString {
                                if (etaText != null) {
                                    append(etaText).append(" • ")
                                }
                                append(distText)
                                append(" • ")
                                append(route.summary)
                            }

                            Surface(
                                color = if (isSelected) Color(0xFF102A33) else TrailSurface,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) TrailCyan else TrailBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectRoute(idx) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .background(dotColor, CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = route.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isSelected) TrailCyan else TrailTextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = metricsLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TrailTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Surface(
                                            color = TrailCyan.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = tr(R.string.preview_selected),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TrailCyan,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Primary Start Navigation button showing live countdown
                    Button(
                        onClick = onStartNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TrailLime,
                            contentColor = TrailBlack
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Navigation,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr(R.string.preview_start_nav, preview.secondsRemaining),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}
