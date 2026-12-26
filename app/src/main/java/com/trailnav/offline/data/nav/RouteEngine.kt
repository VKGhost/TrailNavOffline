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

/**
 * Auto-routes from current GPS to destination (or across multi-waypoint stops) using
 * Valhalla OpenStreetMap routing (native support for Highways, Ferries, and Tolls toggles)
 * with OSRM fallback and automatic offline/off-road direct dotted-line fallback whenever
 * no road route exists or the device is offline.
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
        allowTolls: Boolean
    ): ComputedRoute = withContext(Dispatchers.IO) {
        if (stops.size < 2) {
            return@withContext ComputedRoute(
                points = stops,
                distanceMeters = 0.0,
                durationSeconds = null,
                summary = "Direct",
                isDirectFallback = true
            )
        }

        // 1. Primary: Valhalla OSM router (supports exact highway / ferry / toll toggles)
        val valhalla = queryValhalla(stops, allowHighways, allowFerries, allowTolls)
        if (valhalla != null && valhalla.points.size >= 2) {
            return@withContext valhalla
        }

        // 2. Secondary: OSRM public router fallback
        val osrm = queryOsrm(stops, allowHighways, allowFerries, allowTolls)
        if (osrm != null && osrm.points.size >= 2) {
            return@withContext osrm
        }

        // 3. Fallback: Offline or no road route exists -> overhead dotted bearing line
        var directDist = 0.0
        for (i in 1 until stops.size) {
            directDist += GpxParser.haversineMeters(
                stops[i - 1].first, stops[i - 1].second,
                stops[i].first, stops[i].second
            )
        }
        ComputedRoute(
            points = stops,
            distanceMeters = directDist,
            durationSeconds = null,
            summary = "Direct line (no road route / offline)",
            isDirectFallback = true
        )
    }

    private fun queryValhalla(
        stops: List<Pair<Double, Double>>,
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean
    ): ComputedRoute? {
        var conn: HttpURLConnection? = null
        return try {
            val locationsArr = JSONArray()
            stops.forEach { (lat, lon) ->
                locationsArr.put(
                    JSONObject().apply {
                        put("lat", lat)
                        put("lon", lon)
                        put("radius", 2500) // Allow snapping near backcountry lakes/trailheads
                    }
                )
            }

            val autoOptions = JSONObject().apply {
                put("use_highways", if (allowHighways) 1.0 else 0.0)
                put("use_ferry", if (allowFerries) 1.0 else 0.0)
                put("use_tolls", if (allowTolls) 1.0 else 0.0)
            }

            val payload = JSONObject().apply {
                put("locations", locationsArr)
                put("costing", "auto")
                put("costing_options", JSONObject().put("auto", autoOptions))
                put("units", "kilometers")
            }

            conn = (URL(VALHALLA_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 12_000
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
                return null
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val trip = JSONObject(body).optJSONObject("trip") ?: return null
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

            ComputedRoute(
                points = allPoints,
                distanceMeters = distMeters,
                durationSeconds = durationSec,
                summary = buildAvoidanceSummary(allowHighways, allowFerries, allowTolls),
                isDirectFallback = false,
                nextInstruction = firstInstruction,
                maneuvers = allManeuvers
            )
        } catch (e: Exception) {
            Log.w(TAG, "Valhalla routing failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun queryOsrm(
        stops: List<Pair<Double, Double>>,
        allowHighways: Boolean,
        allowFerries: Boolean,
        allowTolls: Boolean
    ): ComputedRoute? {
        var conn: HttpURLConnection? = null
        return try {
            val coordsPath = stops.joinToString(";") { (lat, lon) -> "$lon,$lat" }
            val excludes = mutableListOf<String>()
            if (!allowHighways) excludes.add("motorway")
            if (!allowFerries) excludes.add("ferry")
            if (!allowTolls) excludes.add("toll")
            val excludeParam = if (excludes.isNotEmpty()) "&exclude=${excludes.joinToString(",")}" else ""
            val urlStr = "${OSRM_BASE_URL}${coordsPath}?overview=full&geometries=polyline$excludeParam"

            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") return null
            val routes = root.optJSONArray("routes") ?: return null
            if (routes.length() == 0) return null
            val route = routes.getJSONObject(0)
            val geometry = route.optString("geometry")
            val pts = decodePolyline(geometry, precision = 1e5)
            if (pts.size < 2) return null

            val target = stops.last()
            val endPt = pts.last()
            val endGapMeters = GpxParser.haversineMeters(endPt.first, endPt.second, target.first, target.second)
            if (endGapMeters > 25_000.0) {
                return null
            }

            ComputedRoute(
                points = pts,
                distanceMeters = route.optDouble("distance", 0.0),
                durationSeconds = route.optDouble("duration", -1.0).takeIf { it >= 0.0 },
                summary = buildAvoidanceSummary(allowHighways, allowFerries, allowTolls),
                isDirectFallback = false
            )
        } catch (e: Exception) {
            Log.w(TAG, "OSRM fallback failed: ${e.message}")
            null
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
