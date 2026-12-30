package com.trailnav.offline.data.nav

import android.util.Log
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.RouteManeuver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/**
 * Auto-routes from current GPS to destination (or across multi-waypoint stops) using
 * Valhalla OpenStreetMap routing (native support for alternates + Highways, Ferries, and Tolls toggles)
 * with OSRM multi-alternative fallback and automatic offline/off-road direct dotted-line fallback
 * whenever no road route exists or the device is offline.
 */
object RouteEngine {

    private const val TAG = "RouteEngine"
    private const val VALHALLA_URL = "https://valhalla1.openstreetmap.de/route"
    private const val OSRM_BASE_URL = "https://router.project-osrm.org/route/v1/driving/"
    private const val USER_AGENT = "TrailNavOffline/1.0"

    suspend fun computeBestRoute(
        stops: List<Pair<Double, Double>>, // List of (lat, lon)
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean,
        originHeadingDegrees: Float? = null,
        languageTag: String = "en-US"
    ): ComputedRoute {
        val options = computeRouteOptions(
            stops = stops,
            allowHighways = allowHighways,
            allowFerries = allowFerries,
            allowTolls = allowTolls,
            maxRoutes = 1,
            originHeadingDegrees = originHeadingDegrees,
            languageTag = languageTag
        )
        return options.first()
    }

    /**
     * Computes up to [maxRoutes] distinct candidate routes (default 3) to the destination:
     * 1. Queries Valhalla with `alternates = maxRoutes - 1`.
     * 2. If fewer than [maxRoutes] distinct road routes are returned, queries complementary
     *    costing variants (e.g., shortest distance, scenic / avoid highways) and deduplicates.
     * 3. Falls back to OSRM with `alternatives=3` if Valhalla is unavailable.
     * 4. Falls back to a single direct off-road route when offline or unreachable by road.
     */
    suspend fun computeRouteOptions(
        stops: List<Pair<Double, Double>>,
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean,
        maxRoutes: Int = 3,
        originHeadingDegrees: Float? = null,
        languageTag: String = "en-US"
    ): List<ComputedRoute> = withContext(Dispatchers.IO) {
        val desiredCount = maxRoutes.coerceIn(1, 3)
        if (stops.size < 2) {
            return@withContext listOf(
                ComputedRoute(
                    points = stops,
                    distanceMeters = 0.0,
                    durationSeconds = null,
                    summary = "Direct",
                    isDirectFallback = true,
                    label = "Direct",
                    routeId = "route_direct"
                )
            )
        }

        val collected = mutableListOf<ComputedRoute>()

        // 1. Primary: Valhalla OSM router with requested alternates
        val primaryValhalla = queryValhalla(
            stops = stops,
            allowHighways = allowHighways,
            allowFerries = allowFerries,
            allowTolls = allowTolls,
            alternates = (desiredCount - 1).coerceAtLeast(0),
            shortest = false,
            originHeadingDegrees = originHeadingDegrees,
            languageTag = languageTag
        )
        primaryValhalla.forEach { addIfDistinct(collected, it) }

        // 2. If we have at least 1 road route and still need more options, try complementary profiles
        if (collected.isNotEmpty() && collected.size < desiredCount && stops.size == 2) {
            // Try shortest-distance route
            val shortestRoutes = queryValhalla(
                stops = stops,
                allowHighways = allowHighways,
                allowFerries = allowFerries,
                allowTolls = allowTolls,
                alternates = 0,
                shortest = true,
                summaryOverride = "Shortest Route",
                languageTag = languageTag
            )
            shortestRoutes.forEach { addIfDistinct(collected, it) }
        }

        if (collected.isNotEmpty() && collected.size < desiredCount && stops.size == 2 && allowHighways) {
            // Try scenic / backroads (avoid highways) as an additional distinct route option
            val scenicRoutes = queryValhalla(
                stops = stops,
                allowHighways = false,
                allowFerries = allowFerries,
                allowTolls = allowTolls,
                alternates = 0,
                shortest = false,
                summaryOverride = "Scenic (No Highways)",
                languageTag = languageTag
            )
            scenicRoutes.forEach { addIfDistinct(collected, it) }
        }

        if (collected.isNotEmpty() && collected.size < desiredCount && stops.size == 2 && allowTolls) {
            // Try toll-free route as an extra option
            val noTollRoutes = queryValhalla(
                stops = stops,
                allowHighways = allowHighways,
                allowFerries = allowFerries,
                allowTolls = false,
                alternates = 0,
                shortest = false,
                summaryOverride = "No Tolls",
                languageTag = languageTag
            )
            noTollRoutes.forEach { addIfDistinct(collected, it) }
        }

        // 3. Secondary: OSRM public router fallback (if Valhalla returned nothing, or to top up)
        if (collected.isEmpty()) {
            val osrm = queryOsrm(
                stops = stops,
                allowHighways = allowHighways,
                allowFerries = allowFerries,
                allowTolls = allowTolls,
                maxRoutes = desiredCount
            )
            osrm.forEach { addIfDistinct(collected, it) }
        }

        if (collected.isNotEmpty()) {
            // Sort fastest first (or shortest if duration unavailable) and assign clear labels/IDs
            val sorted = collected
                .sortedBy { it.durationSeconds ?: (it.distanceMeters / 15.0) }
                .take(desiredCount)
            val fastestDur = sorted.first().durationSeconds
            val shortestIdx = sorted.indices.minByOrNull { sorted[it].distanceMeters } ?: 0

            return@withContext sorted.mapIndexed { idx, route ->
                val label = when {
                    idx == 0 -> "Route 1 • Fastest"
                    route.summary.contains("Scenic", ignoreCase = true) -> "Route ${idx + 1} • Scenic"
                    idx == shortestIdx && sorted[idx].distanceMeters < sorted[0].distanceMeters * 0.98 ->
                        "Route ${idx + 1} • Shortest"
                    fastestDur != null && route.durationSeconds != null -> {
                        val deltaMin = ((route.durationSeconds - fastestDur) / 60.0).toInt()
                        if (deltaMin > 0) "Route ${idx + 1} • +${deltaMin}m Alt" else "Route ${idx + 1} • Alternate"
                    }
                    else -> "Route ${idx + 1} • Alternate"
                }
                route.copy(label = label, routeId = "route_$idx")
            }
        }

        // 4. Fallback: Offline or no road route exists -> overhead dotted bearing line
        var directDist = 0.0
        for (i in 1 until stops.size) {
            directDist += GpxParser.haversineMeters(
                stops[i - 1].first, stops[i - 1].second,
                stops[i].first, stops[i].second
            )
        }
        listOf(
            ComputedRoute(
                points = stops,
                distanceMeters = directDist,
                durationSeconds = null,
                summary = "Direct line (no road route / offline)",
                isDirectFallback = true,
                label = "Direct Off-Road",
                routeId = "route_direct"
            )
        )
    }

    private fun addIfDistinct(list: MutableList<ComputedRoute>, candidate: ComputedRoute) {
        if (candidate.points.size < 2) return
        val isDuplicate = list.any { existing -> isNearlySameRoute(existing, candidate) }
        if (!isDuplicate) {
            list.add(candidate)
        }
    }

    private fun isNearlySameRoute(a: ComputedRoute, b: ComputedRoute): Boolean {
        val distDiffRatio = abs(a.distanceMeters - b.distanceMeters) /
            maxOf(a.distanceMeters, b.distanceMeters, 1.0)
        if (distDiffRatio > 0.03) return false
        // Compare midpoint separation to detect genuinely different corridors of similar length
        val midA = a.points[a.points.size / 2]
        val midB = b.points[b.points.size / 2]
        val midGap = GpxParser.haversineMeters(midA.first, midA.second, midB.first, midB.second)
        return midGap < 250.0
    }

    private fun queryValhalla(
        stops: List<Pair<Double, Double>>,
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean,
        alternates: Int = 0,
        shortest: Boolean = false,
        summaryOverride: String? = null,
        originHeadingDegrees: Float? = null,
        languageTag: String = "en-US"
    ): List<ComputedRoute> {
        var conn: HttpURLConnection? = null
        return try {
            val locationsArr = JSONArray()
            stops.forEachIndexed { idx, (lat, lon) ->
                locationsArr.put(
                    JSONObject().apply {
                        put("lat", lat)
                        put("lon", lon)
                        put("radius", 2500) // Allow snapping near backcountry lakes/trailheads
                        if (idx == 0 && originHeadingDegrees != null && originHeadingDegrees.isFinite()) {
                            put("heading", ((originHeadingDegrees % 360f) + 360f) % 360f)
                            put("heading_tolerance", 50)
                        }
                    }
                )
            }

            val autoOptions = JSONObject().apply {
                put("use_highways", if (allowHighways) 1.0 else 0.0)
                put("use_ferry", if (allowFerries) 1.0 else 0.0)
                put("use_tolls", if (allowTolls) 1.0 else 0.0)
                if (shortest) {
                    put("shortest", true)
                }
            }

            val payload = JSONObject().apply {
                put("locations", locationsArr)
                put("costing", "auto")
                put("costing_options", JSONObject().put("auto", autoOptions))
                put("units", "kilometers")
                put("language", languageTag)
                if (alternates > 0) {
                    put("alternates", alternates)
                }
            }

            conn = (URL(VALHALLA_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6_000
                readTimeout = 9_000
                doOutput = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }

            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Valhalla HTTP ${conn.responseCode}")
                return emptyList()
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val baseSummary = summaryOverride ?: buildAvoidanceSummary(allowHighways, allowFerries, allowTolls)

            val results = mutableListOf<ComputedRoute>()
            root.optJSONObject("trip")?.let { trip ->
                parseValhallaTrip(trip, stops, baseSummary)?.let { results.add(it) }
            }

            val alts = root.optJSONArray("alternates")
            if (alts != null) {
                for (i in 0 until alts.length()) {
                    val altWrapper = alts.optJSONObject(i) ?: continue
                    val altTrip = altWrapper.optJSONObject("trip") ?: continue
                    parseValhallaTrip(altTrip, stops, baseSummary)?.let { results.add(it) }
                }
            }
            results
        } catch (e: Exception) {
            Log.w(TAG, "Valhalla routing failed: ${e.message}")
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseValhallaTrip(
        trip: JSONObject,
        stops: List<Pair<Double, Double>>,
        summaryLabel: String
    ): ComputedRoute? {
        val summaryObj = trip.optJSONObject("summary")
        val legs = trip.optJSONArray("legs") ?: return null

        val allPoints = ArrayList<Pair<Double, Double>>()
        val allManeuvers = ArrayList<RouteManeuver>()
        var firstInstruction: String? = null

        for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            val shape = leg.optString("shape")
            val legStartOffset = if (allPoints.isEmpty()) 0 else allPoints.size - 1
            if (shape.isNotBlank()) {
                val decoded = decodePolyline(shape, precision = 1e6)
                if (allPoints.isNotEmpty() && decoded.isNotEmpty()) {
                    allPoints.addAll(decoded.drop(1))
                } else {
                    allPoints.addAll(decoded)
                }
            }
            val maneuvers = leg.optJSONArray("maneuvers")
            if (maneuvers != null) {
                for (mIdx in 0 until maneuvers.length()) {
                    val m = maneuvers.getJSONObject(mIdx)
                    val instr = m.optString("instruction").ifBlank { continue }
                    if (firstInstruction == null) firstInstruction = instr
                    val localShapeIdx = m.optInt("begin_shape_index", 0)
                    val globalShapeIdx = (legStartOffset + localShapeIdx).coerceIn(0, (allPoints.size - 1).coerceAtLeast(0))
                    val pt = allPoints.getOrNull(globalShapeIdx) ?: stops.last()
                    val streetNames = m.optJSONArray("street_names")
                    val streetName = if (streetNames != null && streetNames.length() > 0) {
                        streetNames.optString(0).ifBlank { null }
                    } else {
                        null
                    }
                    allManeuvers.add(
                        RouteManeuver(
                            type = m.optInt("type", NavigationGuidance.MANEUVER_STRAIGHT),
                            instruction = instr,
                            streetName = streetName,
                            latitude = pt.first,
                            longitude = pt.second,
                            shapeIndex = globalShapeIdx,
                            lengthMeters = m.optDouble("length", 0.0) * 1000.0
                        )
                    )
                }
            }
        }

        if (allPoints.size < 2) return null

        // If road endpoint is > 25 km from the target, treat as unreachable by road -> direct dotted fallback
        val target = stops.last()
        val endPt = allPoints.last()
        val endGapMeters = GpxParser.haversineMeters(endPt.first, endPt.second, target.first, target.second)
        if (endGapMeters > 25_000.0) {
            return null
        }

        val distMeters = (summaryObj?.optDouble("length", 0.0) ?: 0.0) * 1000.0
        val durationSec = summaryObj?.optDouble("time", -1.0)?.takeIf { it >= 0.0 }

        return ComputedRoute(
            points = allPoints,
            distanceMeters = distMeters,
            durationSeconds = durationSec,
            summary = summaryLabel,
            isDirectFallback = false,
            nextInstruction = firstInstruction,
            maneuvers = allManeuvers
        )
    }

    private fun queryOsrm(
        stops: List<Pair<Double, Double>>,
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean,
        maxRoutes: Int = 3
    ): List<ComputedRoute> {
        var conn: HttpURLConnection? = null
        return try {
            val coordsPath = stops.joinToString(";") { (lat, lon) -> "$lon,$lat" }
            val excludes = mutableListOf<String>()
            if (!allowHighways) excludes.add("motorway")
            if (!allowFerries) excludes.add("ferry")
            if (!allowTolls) excludes.add("toll")
            val excludeParam = if (excludes.isNotEmpty()) "&exclude=${excludes.joinToString(",")}" else ""
            val altParam = if (maxRoutes > 1) "&alternatives=$maxRoutes" else ""
            val urlStr = "${OSRM_BASE_URL}${coordsPath}?overview=full&geometries=polyline$altParam$excludeParam"

            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") return emptyList()
            val routes = root.optJSONArray("routes") ?: return emptyList()
            if (routes.length() == 0) return emptyList()

            val target = stops.last()
            val summary = buildAvoidanceSummary(allowHighways, allowFerries, allowTolls)
            val parsed = mutableListOf<ComputedRoute>()
            for (i in 0 until routes.length().coerceAtMost(maxRoutes)) {
                val route = routes.getJSONObject(i)
                val geometry = route.optString("geometry")
                val pts = decodePolyline(geometry, precision = 1e5)
                if (pts.size < 2) continue
                val endPt = pts.last()
                val endGapMeters = GpxParser.haversineMeters(endPt.first, endPt.second, target.first, target.second)
                if (endGapMeters > 25_000.0) continue

                parsed.add(
                    ComputedRoute(
                        points = pts,
                        distanceMeters = route.optDouble("distance", 0.0),
                        durationSeconds = route.optDouble("duration", -1.0).takeIf { it >= 0.0 },
                        summary = summary,
                        isDirectFallback = false
                    )
                )
            }
            parsed
        } catch (e: Exception) {
            Log.w(TAG, "OSRM fallback failed: ${e.message}")
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun buildAvoidanceSummary(
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean
    ): String {
        val avoids = mutableListOf<String>()
        if (!allowHighways) avoids.add("No Hwy")
        if (!allowFerries) avoids.add("No Ferry")
        if (!allowTolls) avoids.add("No Tolls")
        return if (avoids.isEmpty()) "Best Road Route" else "Route (${avoids.joinToString(", ")})"
    }

    /**
     * Decodes Google Encoded Polyline (precision = 1e6 for Valhalla, 1e5 for OSRM).
     */
    fun decodePolyline(encoded: String, precision: Double = 1e6): List<Pair<Double, Double>> {
        val points = ArrayList<Pair<Double, Double>>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0

        while (index < len) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < len)
            val dLat = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lat += dLat

            if (index >= len) break
            shift = 0
            result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < len)
            val dLng = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lng += dLng

            points.add((lat / precision) to (lng / precision))
        }
        return points
    }
}
