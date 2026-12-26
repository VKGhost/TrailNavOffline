package com.trailnav.offline.ui

import com.trailnav.offline.data.model.UnitSystem
import java.util.Locale

object FormatUtils {

    fun formatSpeed(speedMps: Float, unitSystem: UnitSystem): Pair<String, String> {
        return when (unitSystem) {
            UnitSystem.METRIC -> String.format(Locale.US, "%.1f", speedMps * 3.6f) to "km/h"
            UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f", speedMps * 2.23694f) to "mph"
        }
    }

    fun formatElevation(altitudeMeters: Double?, unitSystem: UnitSystem): Pair<String, String> {
        if (altitudeMeters == null) return "--" to if (unitSystem == UnitSystem.METRIC) "m" else "ft"
        return when (unitSystem) {
            UnitSystem.METRIC -> String.format(Locale.US, "%.0f", altitudeMeters) to "m"
            UnitSystem.IMPERIAL -> String.format(Locale.US, "%.0f", altitudeMeters * 3.28084) to "ft"
        }
    }

    fun formatAccuracy(accuracyMeters: Float?, unitSystem: UnitSystem): String {
        if (accuracyMeters == null) return "--"
        return when (unitSystem) {
            UnitSystem.METRIC -> String.format(Locale.US, "±%.0fm", accuracyMeters)
            UnitSystem.IMPERIAL -> String.format(Locale.US, "±%.0fft", accuracyMeters * 3.28084f)
        }
    }

    fun formatDistance(distanceMeters: Double, unitSystem: UnitSystem): String {
        return when (unitSystem) {
            UnitSystem.METRIC -> {
                if (distanceMeters >= 1000.0) {
                    String.format(Locale.US, "%.2f km", distanceMeters / 1000.0)
                } else {
                    String.format(Locale.US, "%.0f m", distanceMeters)
                }
            }
            UnitSystem.IMPERIAL -> {
                val miles = distanceMeters / 1609.344
                if (miles >= 0.1) {
                    String.format(Locale.US, "%.2f mi", miles)
                } else {
                    String.format(Locale.US, "%.0f ft", distanceMeters * 3.28084)
                }
            }
        }
    }

    fun formatHeadingCardinal(bearingDegrees: Float): String {
        val normalized = ((bearingDegrees % 360f) + 360f) % 360f
        val directions = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = (((normalized + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
        return String.format(Locale.US, "%03.0f° %s", normalized, directions[index])
    }

    fun formatDuration(durationSeconds: Double?): String? {
        if (durationSeconds == null || !durationSeconds.isFinite() || durationSeconds <= 0.0) return null
        val totalMinutes = (durationSeconds / 60.0).toInt().coerceAtLeast(1)
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return if (hours > 0) "${hours}h ${mins}m" else "${mins} min"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "--"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
