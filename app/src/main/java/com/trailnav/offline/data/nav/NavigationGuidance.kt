package com.trailnav.offline.data.nav

import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.TelemetryState
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Precomputed polyline geometry for a [ComputedRoute] so every GPS fix can snap,
 * detect completed turns, and compute exact sub-meter remaining distances in <0.1 ms.
 */
class RouteGeometry(val points: List<Pair<Double, Double>>) {
    val cumDistMeters: DoubleArray
    val segLengthMeters: DoubleArray
    val segBearingDeg: FloatArray
    val totalLengthMeters: Double

    init {
        val n = points.size
        cumDistMeters = DoubleArray(n)
        val segCount = (n - 1).coerceAtLeast(0)
        segLengthMeters = DoubleArray(segCount)
        segBearingDeg = FloatArray(segCount)

        var total = 0.0
        for (i in 0 until segCount) {
            val a = points[i]
            val b = points[i + 1]
            val len = GpxParser.haversineMeters(a.first, a.second, b.first, b.second)
            segLengthMeters[i] = len
            segBearingDeg[i] = if (len > 0.25) {
                DestinationGeocoder.computeBearingDegrees(a.first, a.second, b.first, b.second)
            } else if (i > 0) {
                segBearingDeg[i - 1]
            } else {
                0f
            }
            total += len
            cumDistMeters[i + 1] = total
        }
        totalLengthMeters = total
    }

    /**
     * Smooth compass bearing looking ~[lookAheadMeters] forward along the route from [routeDistMeters].
     */
    fun bearingAtDistance(routeDistMeters: Double, lookAheadMeters: Double = 22.0): Float {
        if (segBearingDeg.isEmpty()) return 0f
        val startDist = routeDistMeters.coerceIn(0.0, totalLengthMeters)
        val endDist = (startDist + lookAheadMeters).coerceAtMost(totalLengthMeters)
        val startPt = pointAtDistance(startDist)
        val endPt = pointAtDistance(endDist)
        val gap = GpxParser.haversineMeters(startPt.first, startPt.second, endPt.first, endPt.second)
        if (gap >= 3.0) {
            return DestinationGeocoder.computeBearingDegrees(
                startPt.first, startPt.second,
                endPt.first, endPt.second
            )
        }
        val idx = segmentIndexAtDistance(startDist)
        return segBearingDeg[idx]
    }

    /**
     * Bearing approaching [shapeIndex] over the preceding [spanMeters] of road.
     */
    fun incomingBearingAt(shapeIndex: Int, spanMeters: Double = 22.0): Float? {
        if (points.size < 2 || shapeIndex <= 0) return null
        val targetIdx = shapeIndex.coerceIn(1, points.lastIndex)
        val endDist = cumDistMeters[targetIdx]
        val startDist = (endDist - spanMeters).coerceAtLeast(0.0)
        if (endDist - startDist < 2.0) return segBearingDeg[(targetIdx - 1).coerceIn(0, segBearingDeg.lastIndex)]
        val p1 = pointAtDistance(startDist)
        val p2 = points[targetIdx]
        val gap = GpxParser.haversineMeters(p1.first, p1.second, p2.first, p2.second)
        return if (gap >= 2.0) {
            DestinationGeocoder.computeBearingDegrees(p1.first, p1.second, p2.first, p2.second)
        } else {
            segBearingDeg[(targetIdx - 1).coerceIn(0, segBearingDeg.lastIndex)]
        }
    }

    /**
     * Bearing leaving [shapeIndex] over the following [spanMeters] of road.
     */
    fun outgoingBearingAt(shapeIndex: Int, spanMeters: Double = 22.0): Float? {
        if (points.size < 2 || shapeIndex >= points.lastIndex) return null
        val startIdx = shapeIndex.coerceIn(0, points.lastIndex - 1)
        val startDist = cumDistMeters[startIdx]
        val endDist = (startDist + spanMeters).coerceAtMost(totalLengthMeters)
        if (endDist - startDist < 2.0) return segBearingDeg[startIdx.coerceIn(0, segBearingDeg.lastIndex)]
        val p1 = points[startIdx]
        val p2 = pointAtDistance(endDist)
        val gap = GpxParser.haversineMeters(p1.first, p1.second, p2.first, p2.second)
        return if (gap >= 2.0) {
            DestinationGeocoder.computeBearingDegrees(p1.first, p1.second, p2.first, p2.second)
        } else {
            segBearingDeg[startIdx.coerceIn(0, segBearingDeg.lastIndex)]
        }
    }

    private fun segmentIndexAtDistance(dist: Double): Int {
        if (segLengthMeters.isEmpty()) return 0
        var lo = 0
        var hi = segLengthMeters.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (cumDistMeters[mid] <= dist) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun pointAtDistance(dist: Double): Pair<Double, Double> {
        if (points.size == 1) return points[0]
        val idx = segmentIndexAtDistance(dist)
        val segLen = segLengthMeters[idx]
        if (segLen <= 1e-6) return points[idx]
        val t = ((dist - cumDistMeters[idx]) / segLen).coerceIn(0.0, 1.0)
        val a = points[idx]
        val b = points[idx + 1]
        return (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
    }
}

/**
 * Exact continuous projection of the vehicle onto the active road route.
 */
data class RouteProjection(
    val matchedSegIndex: Int,
    val matchedT: Double,
    val projectedRouteDistMeters: Double,
    val matchedCrossTrackMeters: Double,
    val rawMinCrossTrackMeters: Double,
    val matchedSegBearingDeg: Float,
    val lookAheadBearingDeg: Float
)

data class LiveNavigationEvaluation(
    val liveState: LiveNavigationState,
    val projection: RouteProjection?
)

/**
 * Computes live turn-by-turn guidance ("In X meters, turn ...") along a routed polyline,
 * heading-aware continuous segment projection, instant turn-completion advancement,
 * true point-to-segment off-route cross-track distance, or live heading-relative off-road
 * pointer guidance when no road route exists.
 */
object NavigationGuidance {

    private const val METERS_PER_DEG_LAT = 111_320.0
    private val geometryCache = WeakHashMap<ComputedRoute, RouteGeometry>()

    fun geometryFor(route: ComputedRoute): RouteGeometry {
        synchronized(geometryCache) {
            return geometryCache.getOrPut(route) { RouteGeometry(route.points) }
        }
    }

    fun smallestAngleDiffDegrees(a: Float, b: Float): Float {
        val raw = abs((a - b) % 360f)
        return if (raw > 180f) 360f - raw else raw
    }

    /**
     * Projects (lat, lon) continuously onto the polyline [geometry], combining Euclidean
     * distance with vehicle heading alignment and mild forward-progress continuity so
     * intersection turns snap immediately onto the outgoing road segment.
     */
    fun projectOntoRoute(
        lat: Double,
        lon: Double,
        geometry: RouteGeometry,
        headingDegrees: Float? = null,
        speedMps: Float = 0f,
        previousRouteDistMeters: Double? = null
    ): RouteProjection {
        val pts = geometry.points
        if (pts.size < 2) {
            return RouteProjection(
                matchedSegIndex = 0,
                matchedT = 0.0,
                projectedRouteDistMeters = 0.0,
                matchedCrossTrackMeters = Double.MAX_VALUE,
                rawMinCrossTrackMeters = Double.MAX_VALUE,
                matchedSegBearingDeg = 0f,
                lookAheadBearingDeg = 0f
            )
        }

        val metersPerDegLon = METERS_PER_DEG_LAT * cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        val useHeading = headingDegrees != null && headingDegrees.isFinite() && speedMps >= 1.5f

        var rawBestDist = Double.MAX_VALUE
        var bestScore = Double.MAX_VALUE
        var bestSegIdx = 0
        var bestT = 0.0
        var bestPerpDist = Double.MAX_VALUE
        var bestRouteDist = 0.0

        for (i in 0 until pts.lastIndex) {
            val a = pts[i]
            val b = pts[i + 1]
            val ax = (a.second - lon) * metersPerDegLon
            val ay = (a.first - lat) * METERS_PER_DEG_LAT
            val bx = (b.second - lon) * metersPerDegLon
            val by = (b.first - lat) * METERS_PER_DEG_LAT

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t: Double
            val perpDist: Double
            if (lenSq <= 1e-6) {
                t = 0.0
                perpDist = hypot(ax, ay)
            } else {
                t = (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                perpDist = hypot(px, py)
            }

            if (perpDist < rawBestDist) {
                rawBestDist = perpDist
            }

            val routeDist = geometry.cumDistMeters[i] + t * geometry.segLengthMeters[i]
            var score = perpDist

            if (useHeading) {
                val angleDiff = smallestAngleDiffDegrees(headingDegrees!!, geometry.segBearingDeg[i])
                if (angleDiff > 40f) {
                    score += (angleDiff - 40f) * 0.40
                }
            }

            if (previousRouteDistMeters != null) {
                val backwardMeters = previousRouteDistMeters - routeDist
                if (backwardMeters > 15.0) {
                    score += minOf(45.0, (backwardMeters - 15.0) * 0.18)
                }
            }

            if (score < bestScore) {
                bestScore = score
                bestSegIdx = i
                bestT = t
                bestPerpDist = perpDist
                bestRouteDist = routeDist
            }
        }

        val lookAheadBearing = geometry.bearingAtDistance(bestRouteDist, lookAheadMeters = 24.0)
        return RouteProjection(
            matchedSegIndex = bestSegIdx,
            matchedT = bestT,
            projectedRouteDistMeters = bestRouteDist,
            matchedCrossTrackMeters = bestPerpDist,
            rawMinCrossTrackMeters = rawBestDist,
            matchedSegBearingDeg = geometry.segBearingDeg[bestSegIdx],
            lookAheadBearingDeg = lookAheadBearing
        )
    }

    /**
     * Stateless live navigation calculation (used as fallback or in unit tests).
     * Active navigation in [com.trailnav.offline.data.repository.TrailRepository] uses
     * [RouteProgressTracker] for monotonic turn hysteresis and forward-progress continuity.
     */
    fun computeLiveState(
        telemetry: TelemetryState,
        destination: ActiveDestination?,
        route: ComputedRoute?
    ): LiveNavigationState? {
        return evaluateStateless(telemetry, destination, route)?.liveState
    }

    internal fun evaluateStateless(
        telemetry: TelemetryState,
        destination: ActiveDestination?,
        route: ComputedRoute?,
        previousRouteDistMeters: Double? = null,
        lastCompletedManeuverIndex: Int = -1
    ): LiveNavigationEvaluation? {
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
            return LiveNavigationEvaluation(
                liveState = LiveNavigationState(
                    isRoadRoute = false,
                    distanceToNextTurnMeters = directDistance,
                    nextInstruction = if (arrival) "Arrived at ${destination.name}" else "Head toward ${destination.name}",
                    nextStreetName = "Direct Off-Road Guidance (No Road Route)",
                    nextManeuverType = if (arrival) MANEUVER_ARRIVE else MANEUVER_DIRECT_COMPASS,
                    followingInstruction = null,
                    followingManeuverType = null,
                    remainingDistanceMeters = directDistance,
                    remainingDurationSeconds = null,
                    targetBearingDegrees = directBearing,
                    relativeBearingDegrees = relativeDirectBearing,
                    offRouteDistanceMeters = 0.0,
                    upcomingManeuverIndex = if (arrival) 0 else -1
                ),
                projection = null
            )
        }

        val geometry = geometryFor(route)
        val projection = projectOntoRoute(
            lat = telemetry.latitude,
            lon = telemetry.longitude,
            geometry = geometry,
            headingDegrees = telemetry.bearingDegrees,
            speedMps = telemetry.speedMps,
            previousRouteDistMeters = previousRouteDistMeters
        )

        val remainingDist = (geometry.totalLengthMeters - projection.projectedRouteDistMeters).coerceAtLeast(0.0)
        val remainingDuration = route.durationSeconds?.let { totalSec ->
            if (geometry.totalLengthMeters > 1.0) {
                (totalSec * (remainingDist / geometry.totalLengthMeters)).coerceAtLeast(0.0)
            } else {
                totalSec
            }
        }

        val roadBearing = projection.lookAheadBearingDeg
        val relRoadBearing = ((roadBearing - telemetry.bearingDegrees) % 360f + 360f) % 360f

        val maneuvers = route.maneuvers
        if (maneuvers.isEmpty()) {
            return LiveNavigationEvaluation(
                liveState = LiveNavigationState(
                    isRoadRoute = true,
                    distanceToNextTurnMeters = remainingDist,
                    nextInstruction = route.nextInstruction ?: "Follow route to ${destination.name}",
                    nextStreetName = route.summary,
                    nextManeuverType = MANEUVER_STRAIGHT,
                    followingInstruction = null,
                    followingManeuverType = null,
                    remainingDistanceMeters = remainingDist,
                    remainingDurationSeconds = remainingDuration,
                    targetBearingDegrees = roadBearing,
                    relativeBearingDegrees = relRoadBearing,
                    offRouteDistanceMeters = projection.rawMinCrossTrackMeters,
                    upcomingManeuverIndex = -1
                ),
                projection = projection
            )
        }

        val upcomingIndex = resolveUpcomingManeuverIndex(
            telemetry = telemetry,
            geometry = geometry,
            projection = projection,
            maneuvers = maneuvers,
            lastCompletedManeuverIndex = lastCompletedManeuverIndex
        )

        val nextManeuver = maneuvers[upcomingIndex]
        val followingManeuver = maneuvers.getOrNull(upcomingIndex + 1)
        val nextShapeIdx = nextManeuver.shapeIndex.coerceIn(0, geometry.points.lastIndex)
        val maneuverDistAlongRoute = geometry.cumDistMeters[nextShapeIdx]
        val distToTurn = if (maneuverDistAlongRoute >= projection.projectedRouteDistMeters) {
            (maneuverDistAlongRoute - projection.projectedRouteDistMeters).coerceAtLeast(0.0)
        } else {
            GpxParser.haversineMeters(
                telemetry.latitude, telemetry.longitude,
                nextManeuver.latitude, nextManeuver.longitude
            )
        }

        return LiveNavigationEvaluation(
            liveState = LiveNavigationState(
                isRoadRoute = true,
                distanceToNextTurnMeters = distToTurn,
                nextInstruction = nextManeuver.instruction,
                nextStreetName = nextManeuver.streetName,
                nextManeuverType = nextManeuver.type,
                followingInstruction = followingManeuver?.instruction,
                followingManeuverType = followingManeuver?.type,
                remainingDistanceMeters = remainingDist,
                remainingDurationSeconds = remainingDuration,
                targetBearingDegrees = roadBearing,
                relativeBearingDegrees = relRoadBearing,
                offRouteDistanceMeters = projection.rawMinCrossTrackMeters,
                upcomingManeuverIndex = upcomingIndex
            ),
            projection = projection
        )
    }

    /**
     * Resolves the next upcoming maneuver with instant turn-completion detection:
     * 1. Skips initial START maneuvers whenever a subsequent turn/arrival maneuver exists.
     * 2. Advances immediately once the projected route position passes [TURN_PASSED_MOVING_METERS]
     *    (6 m when moving, 18 m when stationary) past the maneuver intersection vertex.
     * 3. Advances instantaneously right at the intersection apex when moving if the vehicle's
     *    matched segment is on the outgoing road and its heading has already aligned with the
     *    outgoing road bearing.
     * 4. Preserves monotonic hysteresis so completed turns never flap backward unless the
     *    vehicle genuinely moves > 35 m behind the intersection.
     */
    private fun resolveUpcomingManeuverIndex(
        telemetry: TelemetryState,
        geometry: RouteGeometry,
        projection: RouteProjection,
        maneuvers: List<com.trailnav.offline.data.model.RouteManeuver>,
        lastCompletedManeuverIndex: Int
    ): Int {
        val isMoving = telemetry.speedMps >= 1.5f
        val passedThreshold = if (isMoving) TURN_PASSED_MOVING_METERS else TURN_PASSED_STATIONARY_METERS

        for (idx in 0 until maneuvers.lastIndex) {
            val m = maneuvers[idx]
            val shapeIdx = m.shapeIndex.coerceIn(0, geometry.points.lastIndex)
            val mDist = geometry.cumDistMeters[shapeIdx]

            // Leading START maneuvers are immediately superseded by the first upcoming turn
            if (isStartManeuver(m.type) && idx == 0) {
                continue
            }

            // Hysteresis: if already completed, don't regress unless vehicle moved >35m back before intersection
            if (idx <= lastCompletedManeuverIndex && projection.projectedRouteDistMeters >= mDist - 35.0) {
                continue
            }

            // 1. Continuous route-distance pass detection (6 m past turn when moving)
            if (projection.projectedRouteDistMeters >= mDist + passedThreshold) {
                continue
            }

            // 2. Instant apex turn detection via heading alignment on the outgoing road
            if (isMoving &&
                projection.projectedRouteDistMeters >= mDist - 10.0 &&
                projection.matchedSegIndex >= shapeIdx &&
                projection.matchedCrossTrackMeters <= 25.0
            ) {
                val incoming = geometry.incomingBearingAt(shapeIdx)
                val outgoing = geometry.outgoingBearingAt(shapeIdx)
                if (incoming != null && outgoing != null) {
                    val turnAngle = smallestAngleDiffDegrees(incoming, outgoing)
                    if (turnAngle >= 25f) {
                        val diffToOut = smallestAngleDiffDegrees(telemetry.bearingDegrees, outgoing)
                        val diffToIn = smallestAngleDiffDegrees(telemetry.bearingDegrees, incoming)
                        if (diffToOut <= 35f && (diffToIn - diffToOut) >= 20f) {
                            continue
                        }
                    }
                }
            }

            return idx
        }

        return maneuvers.lastIndex
    }

    private fun isStartManeuver(type: Int): Boolean {
        return type == MANEUVER_START ||
            type == MANEUVER_START_RIGHT ||
            type == MANEUVER_START_LEFT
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
        val metersPerDegLon = METERS_PER_DEG_LAT * cos(Math.toRadians(lat)).coerceAtLeast(0.01)

        var best = Double.MAX_VALUE
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val ax = (a.second - lon) * metersPerDegLon
            val ay = (a.first - lat) * METERS_PER_DEG_LAT
            val bx = (b.second - lon) * metersPerDegLon
            val by = (b.first - lat) * METERS_PER_DEG_LAT

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val dist = if (lenSq <= 1e-6) {
                hypot(ax, ay)
            } else {
                val t = (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                hypot(px, py)
            }
            if (dist < best) best = dist
        }
        return best
    }

    private const val TURN_PASSED_MOVING_METERS = 6.0
    private const val TURN_PASSED_STATIONARY_METERS = 18.0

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
 * Stateful per-route progress tracker used by [com.trailnav.offline.data.repository.TrailRepository]
 * so turn advancement is instantaneous, monotonic (no flapping), and forward-biased on loops/crossings.
 */
class RouteProgressTracker {

    private var trackedRoute: ComputedRoute? = null
    private var lastProjectedRouteDistMeters: Double? = null
    private var lastCompletedManeuverIndex: Int = -1

    @Synchronized
    fun reset() {
        trackedRoute = null
        lastProjectedRouteDistMeters = null
        lastCompletedManeuverIndex = -1
    }

    @Synchronized
    fun evaluate(
        telemetry: TelemetryState,
        destination: ActiveDestination?,
        route: ComputedRoute?
    ): LiveNavigationEvaluation? {
        if (route !== trackedRoute) {
            trackedRoute = route
            lastProjectedRouteDistMeters = null
            lastCompletedManeuverIndex = -1
        }
        val eval = NavigationGuidance.evaluateStateless(
            telemetry = telemetry,
            destination = destination,
            route = route,
            previousRouteDistMeters = lastProjectedRouteDistMeters,
            lastCompletedManeuverIndex = lastCompletedManeuverIndex
        ) ?: return null

        eval.projection?.let { proj ->
            lastProjectedRouteDistMeters = proj.projectedRouteDistMeters
        }
        val upcoming = eval.liveState.upcomingManeuverIndex
        if (upcoming > 0) {
            lastCompletedManeuverIndex = maxOf(lastCompletedManeuverIndex, upcoming - 1)
        }
        return eval
    }
}

/**
 * Fast, noise-resilient off-route detector:
 * - Tighter dynamic corridor (`baseThresholdMeters = 26 m`, gently scaled with GPS accuracy).
 * - Fast diverging trigger (`divergingSustainedMillis = 900 ms`, >=2 fixes) when heading diverges
 *   from the route or cross-track distance is actively growing.
 * - Large-deviation fast trigger (`largeDeviationMeters = 48 m`, >=700 ms, >=2 fixes).
 * - Wrong-way / U-turn detection even while still near the route corridor.
 * - Requires at least 2 consecutive off-route fixes so single GPS spikes never cause false reroutes.
 */
class OffRouteDetector(
    private val baseThresholdMeters: Double = 26.0,
    private val maxThresholdMeters: Double = 46.0,
    private val largeDeviationMeters: Double = 48.0,
    private val divergingSustainedMillis: Long = 900L,
    private val sustainedOffRouteMillis: Long = 1_500L,
    private val wrongWaySustainedMillis: Long = 1_500L,
    private val rerouteCooldownMillis: Long = 4_000L,
    private val failedRerouteCooldownMillis: Long = 9_000L,
    private val maxAcceptedAccuracyMeters: Float = 55f,
    private val arrivalExclusionMeters: Double = 40.0
) {
    private var offRouteSinceMillis: Long? = null
    private var consecutiveOffRouteFixes: Int = 0
    private var lastCrossTrackMeters: Double? = null

    private var wrongWaySinceMillis: Long? = null
    private var wrongWayStartRouteDist: Double? = null
    private var consecutiveWrongWayFixes: Int = 0

    private var lastRerouteTriggeredMillis: Long = 0L
    private var activeCooldownMillis: Long = rerouteCooldownMillis

    @Synchronized
    fun reset() {
        offRouteSinceMillis = null
        consecutiveOffRouteFixes = 0
        lastCrossTrackMeters = null
        wrongWaySinceMillis = null
        wrongWayStartRouteDist = null
        consecutiveWrongWayFixes = 0
    }

    @Synchronized
    fun resetAll() {
        reset()
        lastRerouteTriggeredMillis = 0L
        activeCooldownMillis = rerouteCooldownMillis
    }

    @Synchronized
    fun notifyRerouteFailed(nowMillis: Long = System.currentTimeMillis()) {
        lastRerouteTriggeredMillis = nowMillis
        activeCooldownMillis = failedRerouteCooldownMillis
    }

    /**
     * Backward-compatible evaluation overload (computes projection on the fly).
     */
    @Synchronized
    fun evaluate(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        nowMillis: Long,
        destination: ActiveDestination?,
        route: ComputedRoute?,
        speedMps: Float = 0f,
        bearingDegrees: Float? = null
    ): Boolean {
        if (destination == null || route == null || route.isDirectFallback || route.points.size < 2) {
            reset()
            return false
        }
        val geometry = NavigationGuidance.geometryFor(route)
        val projection = NavigationGuidance.projectOntoRoute(
            lat = latitude,
            lon = longitude,
            geometry = geometry,
            headingDegrees = bearingDegrees,
            speedMps = speedMps
        )
        return evaluateWithProjection(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            speedMps = speedMps,
            bearingDegrees = bearingDegrees,
            nowMillis = nowMillis,
            destination = destination,
            route = route,
            projection = projection
        )
    }

    /**
     * Fast zero-duplicate-work evaluation using the [RouteProjection] already computed for live guidance.
     */
    @Synchronized
    fun evaluateWithProjection(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        speedMps: Float,
        bearingDegrees: Float?,
        nowMillis: Long,
        destination: ActiveDestination?,
        route: ComputedRoute?,
        projection: RouteProjection?
    ): Boolean {
        if (destination == null || route == null || route.isDirectFallback || route.points.size < 2 || projection == null) {
            reset()
            return false
        }

        // Ignore poor/coarse GPS fixes that could cause false off-route spikes
        if (accuracyMeters != null && accuracyMeters > maxAcceptedAccuracyMeters) {
            return false
        }

        // Don't reroute when already arriving at the destination
        val distToDest = GpxParser.haversineMeters(latitude, longitude, destination.latitude, destination.longitude)
        if (distToDest <= arrivalExclusionMeters) {
            reset()
            return false
        }

        val threshold = maxOf(baseThresholdMeters, (accuracyMeters?.toDouble() ?: 8.0) * 1.25)
            .coerceAtMost(maxThresholdMeters)
        val crossTrack = projection.rawMinCrossTrackMeters

        // 1. Check corridor departure (cross-track > threshold)
        if (crossTrack > threshold) {
            wrongWaySinceMillis = null
            wrongWayStartRouteDist = null
            consecutiveWrongWayFixes = 0

            val prevCrossTrack = lastCrossTrackMeters
            lastCrossTrackMeters = crossTrack
            consecutiveOffRouteFixes++

            val since = offRouteSinceMillis
            if (since == null) {
                offRouteSinceMillis = nowMillis
                return false
            }

            val elapsed = nowMillis - since
            val isMoving = speedMps >= 1.5f
            val isHeadingDiverging = bearingDegrees != null &&
                bearingDegrees.isFinite() &&
                speedMps >= 2.2f &&
                NavigationGuidance.smallestAngleDiffDegrees(bearingDegrees, projection.matchedSegBearingDeg) > 50f
            val isGrowingAway = isMoving && prevCrossTrack != null && (crossTrack - prevCrossTrack) >= 6.0

            val requiredDuration = when {
                isMoving && crossTrack >= largeDeviationMeters -> minOf(700L, sustainedOffRouteMillis)
                isHeadingDiverging || isGrowingAway -> minOf(divergingSustainedMillis, sustainedOffRouteMillis)
                else -> sustainedOffRouteMillis
            }

            if (consecutiveOffRouteFixes >= 2 && elapsed >= requiredDuration) {
                return tryTriggerReroute(nowMillis)
            }
            return false
        }

        // Back inside corridor -> reset cross-track departure tracker
        offRouteSinceMillis = null
        consecutiveOffRouteFixes = 0
        lastCrossTrackMeters = crossTrack

        // 2. Check wrong-way / U-turn driving along the route corridor
        val isDrivingOpposite = bearingDegrees != null &&
            bearingDegrees.isFinite() &&
            speedMps >= 3.0f &&
            NavigationGuidance.smallestAngleDiffDegrees(bearingDegrees, projection.matchedSegBearingDeg) > 135f

        if (isDrivingOpposite) {
            consecutiveWrongWayFixes++
            val since = wrongWaySinceMillis
            val startDist = wrongWayStartRouteDist
            if (since == null || startDist == null) {
                wrongWaySinceMillis = nowMillis
                wrongWayStartRouteDist = projection.projectedRouteDistMeters
                return false
            }
            val elapsed = nowMillis - since
            val movedBackwardMeters = startDist - projection.projectedRouteDistMeters
            if (consecutiveWrongWayFixes >= 2 && elapsed >= wrongWaySustainedMillis && movedBackwardMeters >= 18.0) {
                return tryTriggerReroute(nowMillis)
            }
        } else {
            wrongWaySinceMillis = null
            wrongWayStartRouteDist = null
            consecutiveWrongWayFixes = 0
        }

        return false
    }

    private fun tryTriggerReroute(nowMillis: Long): Boolean {
        if (lastRerouteTriggeredMillis > 0L && nowMillis - lastRerouteTriggeredMillis < activeCooldownMillis) {
            return false
        }
        reset()
        lastRerouteTriggeredMillis = nowMillis
        activeCooldownMillis = rerouteCooldownMillis
        return true
    }
}
