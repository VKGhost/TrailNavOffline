package com.trailnav.offline.data.nav

import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.RouteManeuver
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.model.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests rapid turn-completion detection, continuous sub-meter distance tracking,
 * fast diverging off-route & wrong-way reroute triggers, and immediate next-turn voice heads-up.
 */
class NavigationLogicTest {

    // L-shaped then North route with long 200m+ segments:
    // P0 (45.0000, -75.0000) --222m North--> P1 (45.0020, -75.0000) [Turn Right onto Oak Ave]
    // P1 (45.0020, -75.0000) --236m East---> P2 (45.0020, -74.9970) [Turn Left onto Pine Rd]
    // P2 (45.0020, -74.9970) --222m North--> P3 (45.0040, -74.9970) [Arrive]
    private fun buildTurnTestRoute(): Pair<ActiveDestination, ComputedRoute> {
        val pts = listOf(
            45.0000 to -75.0000,
            45.0020 to -75.0000,
            45.0020 to -74.9970,
            45.0040 to -74.9970
        )
        val maneuvers = listOf(
            RouteManeuver(
                type = NavigationGuidance.MANEUVER_START,
                instruction = "Drive north on Maple St",
                streetName = "Maple St",
                latitude = pts[0].first,
                longitude = pts[0].second,
                shapeIndex = 0,
                lengthMeters = 222.0
            ),
            RouteManeuver(
                type = NavigationGuidance.MANEUVER_RIGHT,
                instruction = "Turn right onto Oak Ave",
                streetName = "Oak Ave",
                latitude = pts[1].first,
                longitude = pts[1].second,
                shapeIndex = 1,
                lengthMeters = 236.0
            ),
            RouteManeuver(
                type = NavigationGuidance.MANEUVER_LEFT,
                instruction = "Turn left onto Pine Rd",
                streetName = "Pine Rd",
                latitude = pts[2].first,
                longitude = pts[2].second,
                shapeIndex = 2,
                lengthMeters = 222.0
            ),
            RouteManeuver(
                type = NavigationGuidance.MANEUVER_ARRIVE,
                instruction = "Arrive at Destination",
                streetName = "Pine Rd",
                latitude = pts[3].first,
                longitude = pts[3].second,
                shapeIndex = 3,
                lengthMeters = 0.0
            )
        )
        val route = ComputedRoute(
            points = pts,
            distanceMeters = 680.0,
            durationSeconds = 60.0,
            summary = "Test Route",
            isDirectFallback = false,
            nextInstruction = maneuvers[1].instruction,
            maneuvers = maneuvers,
            routeId = "turn_test_route"
        )
        val dest = ActiveDestination("Pine Rd Destination", pts.last().first, pts.last().second)
        return dest to route
    }

    @Test
    fun detectsCompletedTurnInstantlyOnLongOutgoingSegment() {
        val (dest, route) = buildTurnTestRoute()
        val tracker = RouteProgressTracker()

        // 1. Approaching P1 on Maple St (55m south of P1, heading North 0 deg, 12 m/s)
        val approach = tracker.evaluate(
            TelemetryState(
                hasFix = true,
                latitude = 45.0015,
                longitude = -75.0000,
                speedMps = 12f,
                bearingDegrees = 0f
            ),
            dest,
            route
        )
        assertNotNull(approach)
        assertEquals(1, approach!!.liveState.upcomingManeuverIndex)
        assertEquals("Turn right onto Oak Ave", approach.liveState.nextInstruction)
        assertTrue(
            "Expected continuous distance ~55m, got ${approach.liveState.distanceToNextTurnMeters}",
            approach.liveState.distanceToNextTurnMeters in 45.0..65.0
        )

        // 2. Just 10m east onto Oak Ave (out of a 236m long segment! Vertex P1 is still far closer than P2!)
        // Previously, vertex-snapping stayed stuck on "Turn right onto Oak Ave" for 118+ meters!
        val justTurned = tracker.evaluate(
            TelemetryState(
                hasFix = true,
                latitude = 45.0020,
                longitude = -74.99987, // ~10.2m east of P1
                speedMps = 10f,
                bearingDegrees = 90f
            ),
            dest,
            route
        )
        assertNotNull(justTurned)
        assertEquals(
            "Should instantly advance to next turn on Pine Rd after turning onto Oak Ave",
            2,
            justTurned!!.liveState.upcomingManeuverIndex
        )
        assertEquals("Turn left onto Pine Rd", justTurned.liveState.nextInstruction)
        assertTrue(
            "Distance to Pine Rd should be ~225m, got ${justTurned.liveState.distanceToNextTurnMeters}",
            justTurned.liveState.distanceToNextTurnMeters in 205.0..240.0
        )

        // 3. Verify monotonic hysteresis: slight GPS jitter 2m behind apex does NOT flap back to Oak Ave
        val jitterBack = tracker.evaluate(
            TelemetryState(
                hasFix = true,
                latitude = 45.00198,
                longitude = -75.00002,
                speedMps = 8f,
                bearingDegrees = 85f
            ),
            dest,
            route
        )
        assertEquals(2, jitterBack!!.liveState.upcomingManeuverIndex)
    }

    @Test
    fun stationaryVehicleAtIntersectionDoesNotPrematurelySkipTurn() {
        val (dest, route) = buildTurnTestRoute()
        val tracker = RouteProgressTracker()

        // Stopped at red light right at P1 with 8m forward GPS drift along Oak Ave, speed = 0 m/s
        val stopped = tracker.evaluate(
            TelemetryState(
                hasFix = true,
                latitude = 45.0020,
                longitude = -74.99990, // ~7.8m east of P1
                speedMps = 0f,
                bearingDegrees = 0f
            ),
            dest,
            route
        )
        assertNotNull(stopped)
        assertEquals(
            "Stationary jitter < 18m should not skip the upcoming right turn",
            1,
            stopped!!.liveState.upcomingManeuverIndex
        )
    }

    @Test
    fun fastDivergingOffRouteTriggersRapidlyWithoutFalseSpikes() {
        val (dest, route) = buildTurnTestRoute()
        val detector = OffRouteDetector()
        val tracker = RouteProgressTracker()

        // Driver misses the right turn at P1 and continues driving North (heading 0 deg, 14 m/s)
        // Fix 1: 30m north of P1 (cross-track ~30m > 26m, diverging 90 deg from Oak Ave) -> starts timer
        val t1 = TelemetryState(hasFix = true, latitude = 45.00227, longitude = -75.0000, speedMps = 14f, accuracyMeters = 8f, bearingDegrees = 0f)
        val e1 = tracker.evaluate(t1, dest, route)!!
        assertFalse(
            "First off-route fix should not trigger on single spike",
            detector.evaluateWithProjection(t1.latitude, t1.longitude, t1.accuracyMeters, t1.speedMps, t1.bearingDegrees, 10_000L, dest, route, e1.projection)
        )

        // Fix 2: 1.0s later, 44m north of P1 (elapsed 1000ms >= 900ms diverging threshold) -> triggers!
        val t2 = TelemetryState(hasFix = true, latitude = 45.00240, longitude = -75.0000, speedMps = 14f, accuracyMeters = 8f, bearingDegrees = 0f)
        val e2 = tracker.evaluate(t2, dest, route)!!
        assertTrue(
            "Diverging driver should trigger off-route reroute within ~1s once outside corridor",
            detector.evaluateWithProjection(t2.latitude, t2.longitude, t2.accuracyMeters, t2.speedMps, t2.bearingDegrees, 11_000L, dest, route, e2.projection)
        )
    }

    @Test
    fun wrongWayDrivingAlongRouteTriggersReroute() {
        val (dest, route) = buildTurnTestRoute()
        val detector = OffRouteDetector()
        val geometry = NavigationGuidance.geometryFor(route)

        // Vehicle is ON Maple St (0m cross-track) but driving SOUTH (180 deg) instead of NORTH (0 deg)
        val p1 = NavigationGuidance.projectOntoRoute(45.0016, -75.0000, geometry, headingDegrees = 180f, speedMps = 12f)
        assertFalse(
            detector.evaluateWithProjection(45.0016, -75.0000, 6f, 12f, 180f, 10_000L, dest, route, p1)
        )

        // 1.6s later, moved ~22m southward (backward along route)
        val p2 = NavigationGuidance.projectOntoRoute(45.0014, -75.0000, geometry, headingDegrees = 180f, speedMps = 12f)
        assertTrue(
            "Driving wrong-way along the route should trigger reroute",
            detector.evaluateWithProjection(45.0014, -75.0000, 6f, 12f, 180f, 11_600L, dest, route, p2)
        )
    }

    @Test
    fun voicePlannerGivesImmediateHeadsUpWhenAdvancingToCloseNextTurn() {
        val (dest, route) = buildTurnTestRoute()
        val tracker = RouteProgressTracker()
        val planner = VoicePromptPlanner()

        // Approach turn 1
        val nav1 = tracker.evaluate(
            TelemetryState(hasFix = true, latitude = 45.0018, longitude = -75.0000, speedMps = 10f, bearingDegrees = 0f),
            dest,
            route
        )!!.liveState
        val p1 = planner.nextSpokenPrompt("route_1", dest, nav1, UnitSystem.METRIC)
        assertNotNull(p1)
        assertTrue(p1!!.contains("Turn right onto Oak Ave"))

        // Complete turn 1 -> immediately advances to turn 2 (225m away on Pine Rd)
        val nav2 = tracker.evaluate(
            TelemetryState(hasFix = true, latitude = 45.0020, longitude = -74.99987, speedMps = 10f, bearingDegrees = 90f),
            dest,
            route
        )!!.liveState
        assertEquals(2, nav2.upcomingManeuverIndex)

        val headsUp = planner.nextSpokenPrompt("route_1", dest, nav2, UnitSystem.METRIC)
        assertNotNull("Expected immediate heads-up for next turn 225m ahead", headsUp)
        assertTrue(headsUp!!.contains("Turn left onto Pine Rd"))

        // Moving slightly closer in the same approach tier should NOT double-speak
        val nav2Closer = tracker.evaluate(
            TelemetryState(hasFix = true, latitude = 45.0020, longitude = -74.99970, speedMps = 10f, bearingDegrees = 90f),
            dest,
            route
        )!!.liveState
        assertEquals(null, planner.nextSpokenPrompt("route_1", dest, nav2Closer, UnitSystem.METRIC))
    }
}
