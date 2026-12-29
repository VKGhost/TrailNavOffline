package com.trailnav.offline.data.nav

import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.TelemetryState
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Computes live turn-by-turn guidance ("In X meters, turn ...") along a routed polyline,
 * true point-to-segment off-route cross-track distance, or live heading-relative off-road
 * pointer guidance when no road route exists.
 */
object NavigationGuidance {

    fun computeLiveState(
        telemetry: TelemetryState,
        destination: ActiveDestination?,
        route: ComputedRoute?
    ): LiveNavigationState? {
        if (destination == null) return null

        val directDistance = GpxParser.haversineMeters(
            telemetry.latitude, telemetry.longitude,
            destination.latitude, destination.longitude
        )
        val directBearing = DestinationGeocoder.computeBearingDegrees(
            telemetry.latitude, telemetry.longitude,
            destination.latitude, destination.longitude
        )
        val relativeDirectBearing = ((directBearing - telemetry.bearingDegrees) % 360f + 360f) % 360f

        // Direct / Off-Road / Offline fallback driving guidance
        if (route == null || route.isDirectFallback || route.points.size < 2) {
            val arrival = directDistance < 40.0
            return LiveNavigationState(
                isRoadRoute = false,
                distanceToNextTurnMeters = directDistance,
                nextInstruction = if (arrival) "Arrived at ${destination.name}" else "Head toward ${destination.name}",
                nextStreetName = "Direct Off-Road Guidance (No Road Route)",
                nextManeuverType = if (arrival) MANEUVER_ARRIVE else MANEUVER_DIRECT_COMPASS,
                followingInstruction = null,
                remainingDistanceMeters = directDistance,
                remainingDurationSeconds = null,
                targetBearingDegrees = directBearing,
                relativeBearingDegrees = relativeDirectBearing,
                offRouteDistanceMeters = 0.0,
                upcomingManeuverIndex = if (arrival) 0 else -1
            )
        }

        // Road Route Turn-by-Turn Tracking
        val pts = route.points
        var nearestIdx = 0
        var nearestDist = Double.MAX_VALUE
        for (i in pts.indices) {
            val d = GpxParser.haversineMeters(
                telemetry.latitude, telemetry.longitude,
                pts[i].first, pts[i].second
            )
            if (d < nearestDist) {
                nearestDist = d
                nearestIdx = i
            }
        }

        val crossTrackMeters = computeCrossTrackDistanceMeters(
            telemetry.latitude,
            telemetry.longitude,
            pts
        )

        // Cumulative distance along route from nearestIdx to any targetIdx
        fun routeDistanceBetween(fromIdx: Int, toIdx: Int): Double {
            val start = fromIdx.coerceIn(0, pts.lastIndex)
            val end = toIdx.coerceIn(start, pts.lastIndex)
            var sum = 0.0
            for (i in start until end) {
                sum += GpxParser.haversineMeters(
                    pts[i].first, pts[i].second,
                    pts[i + 1].first, pts[i + 1].second
                )
            }
            return sum
        }

        val remainingDist = routeDistanceBetween(nearestIdx, pts.lastIndex)
        val remainingDuration = route.durationSeconds?.let { totalSec ->
            if (route.distanceMeters > 1.0) {
                (totalSec * (remainingDist / route.distanceMeters)).coerceAtLeast(0.0)
            } else {
                totalSec
            }
        }

        val maneuvers = route.maneuvers
        // Find next maneuver strictly ahead (or the upcoming start/turn maneuver if at start of trip)
        val upcomingIndex = maneuvers.indexOfFirst { m ->
            m.shapeIndex > nearestIdx + 1 ||
                (m.shapeIndex >= nearestIdx && m.type != MANEUVER_START && m.type != MANEUVER_START_RIGHT && m.type != MANEUVER_START_LEFT)
        }.let { idx ->
            when {
                idx >= 0 -> idx
                maneuvers.isNotEmpty() -> maneuvers.lastIndex
                else -> -1
            }
        }

        if (upcomingIndex < 0) {
            return LiveNavigationState(
                isRoadRoute = true,
                distanceToNextTurnMeters = remainingDist,
                nextInstruction = route.nextInstruction ?: "Follow route to ${destination.name}",
                nextStreetName = route.summary,
                nextManeuverType = MANEUVER_STRAIGHT,
                followingInstruction = null,
                remainingDistanceMeters = remainingDist,
                remainingDurationSeconds = remainingDuration,
                targetBearingDegrees = directBearing,
                relativeBearingDegrees = relativeDirectBearing,
                offRouteDistanceMeters = crossTrackMeters,
                upcomingManeuverIndex = -1
            )
        }

        val nextManeuver = maneuvers[upcomingIndex]
        val followingManeuver = maneuvers.getOrNull(upcomingIndex + 1)
        val distToTurn = if (nextManeuver.shapeIndex > nearestIdx) {
            routeDistanceBetween(nearestIdx, nextManeuver.shapeIndex)
        } else {
            GpxParser.haversineMeters(
                telemetry.latitude, telemetry.longitude,
                nextManeuver.latitude, nextManeuver.longitude
            )
        }

        // Compute bearing along the road segment immediately ahead
        val lookAheadIdx = (nearestIdx + 2).coerceAtMost(pts.lastIndex)
        val roadBearing = if (lookAheadIdx > nearestIdx) {
            DestinationGeocoder.computeBearingDegrees(
                pts[nearestIdx].first, pts[nearestIdx].second,
                pts[lookAheadIdx].first, pts[lookAheadIdx].second
            )
        } else {
            directBearing
        }
        val relRoadBearing = ((roadBearing - telemetry.bearingDegrees) % 360f + 360f) % 360f

        return LiveNavigationState(
            isRoadRoute = true,
            distanceToNextTurnMeters = distToTurn,
            nextInstruction = nextManeuver.instruction,
            nextStreetName = nextManeuver.streetName,
            nextManeuverType = nextManeuver.type,
            followingInstruction = followingManeuver?.instruction,
            remainingDistanceMeters = remainingDist,
            remainingDurationSeconds = remainingDuration,
            targetBearingDegrees = roadBearing,
            relativeBearingDegrees = relRoadBearing,
            offRouteDistanceMeters = crossTrackMeters,
            upcomingManeuverIndex = upcomingIndex
        )
    }

    /**
     * Computes minimum perpendicular distance (in meters) from (lat, lon) to any segment
     * of the polyline [points] using local equirectangular tangent-plane projection.
     */
    fun computeCrossTrackDistanceMeters(
        lat: Double,
        lon: Double,
        points: List<Pair<Double, Double>>
    ): Double {
        if (points.isEmpty()) return Double.MAX_VALUE
        if (points.size == 1) {
            return GpxParser.haversineMeters(lat, lon, points[0].first, points[0].second)
        }
        val metersPerDegLat = 111_320.0
        val metersPerDegLon = 111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.01)

        var best = Double.MAX_VALUE
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val ax = (a.second - lon) * metersPerDegLon
            val ay = (a.first - lat) * metersPerDegLat
            val bx = (b.second - lon) * metersPerDegLon
            val by = (b.first - lat) * metersPerDegLat

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val dist = if (lenSq <= 1e-6) {
                hypot(ax, ay)
            } else {
                // Project origin (0,0) onto segment AB
                val t = (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                hypot(px, py)
            }
            if (dist < best) best = dist
        }
        return best
    }

    // Standard Valhalla maneuver type constants
    const val MANEUVER_DIRECT_COMPASS = -1
    const val MANEUVER_START = 1
    const val MANEUVER_START_RIGHT = 2
    const val MANEUVER_START_LEFT = 3
    const val MANEUVER_ARRIVE = 4
    const val MANEUVER_ARRIVE_RIGHT = 5
    const val MANEUVER_ARRIVE_LEFT = 6
    const val MANEUVER_CONTINUE = 8
    const val MANEUVER_SLIGHT_RIGHT = 9
    const val MANEUVER_RIGHT = 10
    const val MANEUVER_SHARP_RIGHT = 11
    const val MANEUVER_UTURN_RIGHT = 12
    const val MANEUVER_UTURN_LEFT = 13
    const val MANEUVER_SHARP_LEFT = 14
    const val MANEUVER_LEFT = 15
    const val MANEUVER_SLIGHT_LEFT = 16
    const val MANEUVER_RAMP_STRAIGHT = 17
    const val MANEUVER_RAMP_RIGHT = 18
    const val MANEUVER_RAMP_LEFT = 19
    const val MANEUVER_EXIT_RIGHT = 20
    const val MANEUVER_EXIT_LEFT = 21
    const val MANEUVER_STAY_STRAIGHT = 22
    const val MANEUVER_STAY_RIGHT = 23
    const val MANEUVER_STAY_LEFT = 24
    const val MANEUVER_MERGE = 25
    const val MANEUVER_ROUNDABOUT_ENTER = 26
    const val MANEUVER_ROUNDABOUT_EXIT = 27
    const val MANEUVER_FERRY_ENTER = 28
    const val MANEUVER_FERRY_EXIT = 29
    const val MANEUVER_STRAIGHT = 8
}

/**
 * Stateful detector that triggers an off-route recalculation once the vehicle remains
 * off the active road route continuously for [sustainedOffRouteMillis] (default 2.5 s)
 * while respecting a cooldown window [rerouteCooldownMillis] (default 8 s).
 */
class OffRouteDetector(
    private val baseThresholdMeters: Double = 45.0,
    private val sustainedOffRouteMillis: Long = 2_500L,
    private val rerouteCooldownMillis: Long = 8_000L,
    private val maxAcceptedAccuracyMeters: Float = 55f,
    private val arrivalExclusionMeters: Double = 45.0
) {
    private var offRouteSinceMillis: Long? = null
    private var lastRerouteTriggeredMillis: Long = 0L

    fun reset() {
        offRouteSinceMillis = null
    }

    fun resetAll() {
        offRouteSinceMillis = null
        lastRerouteTriggeredMillis = 0L
    }

    /**
     * Evaluates the current GPS fix against the active route.
     * Returns `true` when off-route recalculation should be triggered right now.
     */
    fun evaluate(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        nowMillis: Long,
        destination: ActiveDestination?,
        route: ComputedRoute?
    ): Boolean {
        if (destination == null || route == null || route.isDirectFallback || route.points.size < 2) {
            offRouteSinceMillis = null
            return false
        }

        // Ignore poor/coarse GPS fixes that could cause false off-route spikes
        if (accuracyMeters != null && accuracyMeters > maxAcceptedAccuracyMeters) {
            return false
        }

        // Don't reroute when already arriving at the destination
        val distToDest = GpxParser.haversineMeters(latitude, longitude, destination.latitude, destination.longitude)
        if (distToDest <= arrivalExclusionMeters) {
            offRouteSinceMillis = null
            return false
        }

        val threshold = maxOf(baseThresholdMeters, (accuracyMeters?.toDouble() ?: 10.0) * 1.5)
        val crossTrack = NavigationGuidance.computeCrossTrackDistanceMeters(latitude, longitude, route.points)

        if (crossTrack <= threshold) {
            offRouteSinceMillis = null
            return false
        }

        val since = offRouteSinceMillis
        if (since == null) {
            offRouteSinceMillis = nowMillis
            return false
        }

        if (nowMillis - since < sustainedOffRouteMillis) {
            return false
        }

        if (lastRerouteTriggeredMillis > 0L && nowMillis - lastRerouteTriggeredMillis < rerouteCooldownMillis) {
            return false
        }

        offRouteSinceMillis = null
        lastRerouteTriggeredMillis = nowMillis
        return true
    }
}
