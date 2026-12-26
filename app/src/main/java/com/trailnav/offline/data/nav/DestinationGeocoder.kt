package com.trailnav.offline.data.nav

import android.content.Context
import android.location.Geocoder
import android.os.Build
import com.trailnav.offline.data.db.WaypointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class ParsedCoordinate(
    val latitude: Double,
    val longitude: Double
)

data class AddressSearchResult(
    val title: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val source: String // "Coordinates", "Saved Waypoint", "Offline Index", "OSM Address"
)

/**
 * Offline coordinate (DD / DDM / DMS) parser, bearing calculator, and hybrid offline + online
 * address geocoder (saved waypoints -> offline city/park index -> OSM Nominatim / Android Geocoder).
 */
object DestinationGeocoder {

    private const val USER_AGENT = "TrailNavOffline/1.0"

    /**
     * Parses latitude & longitude in Decimal Degrees, Degrees + Hemisphere, DDM, or DMS.
     * Examples:
     *   "45.4215, -75.6972"
     *   "45.4215 N, 75.6972 W"
     *   "45°25'17.4\"N 75°41'49.9\"W"
     *   "45° 25.29' N, 75° 41.83' W"
     */
    fun parseCoordinates(raw: String): ParsedCoordinate? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null

        // Split into latitude part and longitude part cleanly:
        // 1) Explicit comma or semicolon separator
        val commaParts = cleaned.split(Regex("""[,;]+""")).map { it.trim() }.filter { it.isNotEmpty() }
        if (commaParts.size == 2) {
            val lat = parseSingleCoordinate(commaParts[0], isLat = true)
            val lon = parseSingleCoordinate(commaParts[1], isLat = false)
            if (lat != null && lon != null) return ParsedCoordinate(lat, lon)
        }

        // 2) Split right after a latitude hemisphere marker N or S (e.g. "45°25'17.4\"N 75°41'49.9\"W")
        val nsSplit = Regex("""(?i)^(.+?[NS])\s+(.+)$""").matchEntire(cleaned)
        if (nsSplit != null) {
            val lat = parseSingleCoordinate(nsSplit.groupValues[1], isLat = true)
            val lon = parseSingleCoordinate(nsSplit.groupValues[2], isLat = false)
            if (lat != null && lon != null) return ParsedCoordinate(lat, lon)
        }

        // 3) Split right before an E or W prefix marker (e.g. "N45.4215 W75.6972")
        val ewPrefixSplit = Regex("""(?i)^(.+?)\s+([EW].+)$""").matchEntire(cleaned)
        if (ewPrefixSplit != null) {
            val lat = parseSingleCoordinate(ewPrefixSplit.groupValues[1], isLat = true)
            val lon = parseSingleCoordinate(ewPrefixSplit.groupValues[2], isLat = false)
            if (lat != null && lon != null) return ParsedCoordinate(lat, lon)
        }

        // 4) Plain whitespace-separated pair (e.g. "45.4215 -75.6972")
        val wsParts = cleaned.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (wsParts.size == 2) {
            val lat = parseSingleCoordinate(wsParts[0], isLat = true)
            val lon = parseSingleCoordinate(wsParts[1], isLat = false)
            if (lat != null && lon != null) return ParsedCoordinate(lat, lon)
        }

        return null
    }

    private fun parseSingleCoordinate(token: String, isLat: Boolean): Double? {
        val t = token.trim().uppercase(Locale.US)
        if (t.isEmpty()) return null

        val hasNorth = t.contains('N')
        val hasSouth = t.contains('S')
        val hasEast = t.contains('E')
        val hasWest = t.contains('W')

        // Reject mismatched hemisphere markers or unexpected alphabetic words (addresses)
        val lettersOnly = t.filter { it.isLetter() }
        if (lettersOnly.length > 1) return null
        if (isLat && (hasEast || hasWest)) return null
        if (!isLat && (hasNorth || hasSouth)) return null
        if (lettersOnly.isNotEmpty() && !(hasNorth || hasSouth || hasEast || hasWest)) return null

        val numbers = Regex("""[+-]?\d+(?:\.\d+)?""").findAll(t).mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (numbers.isEmpty() || numbers.size > 3) return null

        val deg = numbers[0]
        val min = numbers.getOrElse(1) { 0.0 }
        val sec = numbers.getOrElse(2) { 0.0 }
        if (min < 0.0 || min >= 60.0 || sec < 0.0 || sec >= 60.0) return null

        var value = kotlin.math.abs(deg) + min / 60.0 + sec / 3600.0
        val isNegative = deg < 0.0 || t.startsWith("-") || (isLat && hasSouth) || (!isLat && hasWest)
        if (isNegative) value = -value

        val maxAbs = if (isLat) 90.0 else 180.0
        return if (value in -maxAbs..maxAbs) value else null
    }

    /**
     * Parses separate latitude and longitude text inputs (each may be decimal or DMS).
     */
    fun parseSeparateLatLon(latText: String, lonText: String): ParsedCoordinate? {
        val combined = "${latText.trim()}, ${lonText.trim()}"
        return parseCoordinates(combined)
    }

    /**
     * Initial forward bearing (azimuth) in degrees [0, 360) from point 1 to point 2.
     */
    fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val theta = Math.toDegrees(atan2(y, x))
        return ((theta + 360.0) % 360.0).toFloat()
    }

    suspend fun searchAddress(
        context: Context,
        query: String,
        savedWaypoints: List<WaypointEntity>,
        nearLat: Double? = null,
        nearLon: Double? = null
    ): List<AddressSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val results = mutableListOf<AddressSearchResult>()

        // 1. Direct coordinate entry works 100% offline
        parseCoordinates(trimmed)?.let { coord ->
            results.add(
                AddressSearchResult(
                    title = String.format(Locale.US, "%.5f°, %.5f°", coord.latitude, coord.longitude),
                    subtitle = "Entered Coordinates",
                    latitude = coord.latitude,
                    longitude = coord.longitude,
                    source = "Coordinates"
                )
            )
        }

        val lower = trimmed.lowercase(Locale.US)

        // 2. Saved local waypoints (100% offline)
        savedWaypoints.filter { w ->
            w.name.lowercase(Locale.US).contains(lower) ||
                w.category.lowercase(Locale.US).contains(lower) ||
                w.description.lowercase(Locale.US).contains(lower)
        }.take(4).forEach { w ->
            results.add(
                AddressSearchResult(
                    title = w.name,
                    subtitle = "${w.category} • ${String.format(Locale.US, "%.4f, %.4f", w.latitude, w.longitude)}",
                    latitude = w.latitude,
                    longitude = w.longitude,
                    source = "Saved Waypoint"
                )
            )
        }

        // 3. Built-in offline major lakes, parks, cities & trail hubs index (100% offline)
        OFFLINE_PLACES.filter { p ->
            p.first.lowercase(Locale.US).contains(lower) ||
                p.second.lowercase(Locale.US).contains(lower)
        }.take(6).forEach { (name, region, lat, lon, kind) ->
            results.add(
                AddressSearchResult(
                    title = name,
                    subtitle = region,
                    latitude = lat,
                    longitude = lon,
                    source = "Offline $kind"
                )
            )
        }

        // 4. Online Photon (Komoot OSM) — location-biased natural features (lakes, parks, peaks) & addresses
        val photonResults = queryPhoton(trimmed, nearLat, nearLon)
        results.addAll(photonResults)

        // 5. Online OpenStreetMap Nominatim full street-address & named-place search
        val nominatimResults = queryNominatim(trimmed)
        if (nominatimResults.isNotEmpty()) {
            results.addAll(nominatimResults)
        } else if (photonResults.isEmpty()) {
            // 6. Android platform Geocoder fallback
            results.addAll(queryPlatformGeocoder(context, trimmed))
        }

        results.distinctBy { "${"%.3f".format(Locale.US, it.latitude)},${"%.3f".format(Locale.US, it.longitude)}" }
    }

    private fun queryPhoton(query: String, nearLat: Double?, nearLon: Double?): List<AddressSearchResult> {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val bias = if (nearLat != null && nearLon != null && nearLat.isFinite() && nearLon.isFinite()) {
                "&lat=$nearLat&lon=$nearLon"
            } else {
                ""
            }
            val url = URL("https://photon.komoot.io/api/?q=$encoded&limit=8$bias")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
            val out = mutableListOf<AddressSearchResult>()
            for (i in 0 until features.length()) {
                val feat = features.getJSONObject(i)
                val props = feat.optJSONObject("properties") ?: continue
                val geom = feat.optJSONObject("geometry") ?: continue
                val coords = geom.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue

                val name = props.optString("name").ifBlank {
                    listOfNotNull(
                        props.optString("housenumber").ifBlank { null },
                        props.optString("street").ifBlank { null }
                    ).joinToString(" ").ifBlank { query }
                }
                val regionParts = listOfNotNull(
                    props.optString("city").ifBlank { null },
                    props.optString("county").ifBlank { null },
                    props.optString("state").ifBlank { null },
                    props.optString("country").ifBlank { null }
                ).distinct()
                val osmKey = props.optString("osm_key").lowercase(Locale.US)
                val osmVal = props.optString("osm_value").lowercase(Locale.US)
                val badge = classifyOsmFeature(osmKey, osmVal)

                out.add(
                    AddressSearchResult(
                        title = name,
                        subtitle = regionParts.joinToString(", ").ifBlank { badge },
                        latitude = lat,
                        longitude = lon,
                        source = badge
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun classifyOsmFeature(osmKey: String, osmVal: String): String = when {
        osmVal in setOf("lake", "pond", "reservoir", "lagoon") -> "Lake"
        osmVal in setOf("river", "stream", "bay", "strait", "water", "waterfall") || osmKey == "water" -> "Water / Lake"
        osmVal in setOf("national_park", "nature_reserve", "park", "protected_area", "forest") -> "Park / Nature"
        osmVal in setOf("peak", "mountain_range", "ridge", "volcano", "cliff") -> "Peak / Terrain"
        osmVal in setOf("camp_site", "caravan_site", "alpine_hut", "wilderness_hut") -> "Camp"
        osmVal in setOf("beach", "island", "islet", "peninsula") -> "Landmark"
        osmKey == "natural" -> "Natural Place"
        osmVal in setOf("city", "town", "village", "hamlet") -> "City / Town"
        else -> "OSM Place"
    }

    private fun queryNominatim(query: String): List<AddressSearchResult> {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&q=$encoded")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(body)
            val out = mutableListOf<AddressSearchResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                val display = obj.optString("display_name", query)
                val shortName = obj.optString("name").ifBlank { display.substringBefore(",") }
                out.add(
                    AddressSearchResult(
                        title = shortName,
                        subtitle = display,
                        latitude = lat,
                        longitude = lon,
                        source = "OSM Address"
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun queryPlatformGeocoder(context: Context, query: String): List<AddressSearchResult> {
        if (!Geocoder.isPresent()) return emptyList()
        return try {
            val geocoder = Geocoder(context, Locale.getDefault())
            val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Synchronous fallback kept simple; Nominatim is primary on API 33+
                emptyList()
            } else {
                geocoder.getFromLocationName(query, 5).orEmpty()
            }
            addresses.map { addr ->
                AddressSearchResult(
                    title = addr.featureName ?: addr.locality ?: query,
                    subtitle = addr.getAddressLine(0) ?: "${addr.latitude}, ${addr.longitude}",
                    latitude = addr.latitude,
                    longitude = addr.longitude,
                    source = "Geocoder"
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private data class OfflinePlace(
        val first: String,
        val second: String,
        val lat: Double,
        val lon: Double,
        val kind: String = "Place"
    )

    private val OFFLINE_PLACES = listOf(
        // Ontario & Canadian Lakes & Waterways (100% offline lookup)
        OfflinePlace("Lake Simcoe", "Ontario, Canada", 44.3980, -79.3441, "Lake"),
        OfflinePlace("Lake Muskoka", "Muskoka, Ontario, Canada", 45.0167, -79.4500, "Lake"),
        OfflinePlace("Lake Rosseau", "Muskoka, Ontario, Canada", 45.1667, -79.6000, "Lake"),
        OfflinePlace("Lake Joseph", "Muskoka, Ontario, Canada", 45.1833, -79.7167, "Lake"),
        OfflinePlace("Lake Huron", "Ontario / Michigan", 44.8000, -82.4000, "Lake"),
        OfflinePlace("Lake Erie", "Ontario / Ohio", 42.2000, -81.2000, "Lake"),
        OfflinePlace("Lake Ontario", "Ontario / New York", 43.7000, -77.9000, "Lake"),
        OfflinePlace("Lake Superior", "Ontario / Michigan / Minnesota", 47.7000, -87.5000, "Lake"),
        OfflinePlace("Lake St. Clair", "Southwestern Ontario, Canada", 42.4500, -82.6667, "Lake"),
        OfflinePlace("Georgian Bay", "Lake Huron, Ontario, Canada", 45.3000, -80.9000, "Bay"),
        OfflinePlace("Lake Nipissing", "North Bay, Ontario, Canada", 46.2667, -79.7500, "Lake"),
        OfflinePlace("Lake Opeongo", "Algonquin Park, Ontario, Canada", 45.6950, -78.3730, "Lake"),
        OfflinePlace("Lake Temagami", "Northeastern Ontario, Canada", 47.0000, -80.0667, "Lake"),
        OfflinePlace("Lake of the Woods", "Northwestern Ontario, Canada", 49.4167, -94.6833, "Lake"),
        OfflinePlace("Lake Nipigon", "Northwestern Ontario, Canada", 49.8333, -88.5000, "Lake"),
        OfflinePlace("Rice Lake", "Kawartha / Northumberland, Ontario, Canada", 44.1833, -78.1667, "Lake"),
        OfflinePlace("Pigeon Lake", "Kawartha Lakes, Ontario, Canada", 44.5000, -78.5000, "Lake"),
        OfflinePlace("Balsam Lake", "Kawartha Lakes, Ontario, Canada", 44.5833, -78.8333, "Lake"),
        OfflinePlace("Lake Scugog", "Durham / Kawartha, Ontario, Canada", 44.1667, -78.8333, "Lake"),
        OfflinePlace("Lake Couchiching", "Orillia, Ontario, Canada", 44.6667, -79.3667, "Lake"),
        OfflinePlace("Lake of Bays", "Muskoka, Ontario, Canada", 45.2500, -79.0000, "Lake"),
        OfflinePlace("Killarney Lake", "Killarney Park, Ontario, Canada", 46.0667, -81.3667, "Lake"),
        OfflinePlace("Lake Louise", "Banff National Park, Alberta, Canada", 51.4167, -116.2167, "Lake"),
        OfflinePlace("Moraine Lake", "Banff National Park, Alberta, Canada", 51.3217, -116.1860, "Lake"),
        OfflinePlace("Emerald Lake", "Yoho National Park, BC, Canada", 51.4430, -116.5415, "Lake"),
        OfflinePlace("Okanagan Lake", "British Columbia, Canada", 49.8500, -119.5500, "Lake"),
        OfflinePlace("Lac Saint-Jean", "Quebec, Canada", 48.5833, -72.0000, "Lake"),
        OfflinePlace("Lake Memphremagog", "Quebec / Vermont", 45.1333, -72.2667, "Lake"),
        OfflinePlace("Great Slave Lake", "Northwest Territories, Canada", 61.6667, -114.0000, "Lake"),
        OfflinePlace("Lake Winnipeg", "Manitoba, Canada", 52.1167, -97.2500, "Lake"),
        OfflinePlace("Lake Tahoe", "California / Nevada, USA", 39.0968, -120.0324, "Lake"),
        OfflinePlace("Crater Lake", "Oregon, USA", 42.9446, -122.1090, "Lake"),
        OfflinePlace("Flathead Lake", "Montana, USA", 47.8783, -114.1328, "Lake"),
        // Ontario & Canada parks & cities
        OfflinePlace("Algonquin Provincial Park", "Ontario, Canada", 45.8372, -78.3791, "Park"),
        OfflinePlace("Killarney Provincial Park", "Ontario, Canada", 46.0125, -81.4017, "Park"),
        OfflinePlace("Tobermory / Bruce Peninsula", "Ontario, Canada", 45.2535, -81.6645, "Park"),
        OfflinePlace("Sandbanks Provincial Park", "Prince Edward County, Ontario", 43.9022, -77.2345, "Park"),
        OfflinePlace("Pinery Provincial Park", "Grand Bend, Ontario, Canada", 43.2554, -81.8295, "Park"),
        OfflinePlace("Rondeau Provincial Park", "Chatham-Kent, Ontario, Canada", 42.2908, -81.8482, "Park"),
        OfflinePlace("Point Pelee National Park", "Leamington, Ontario, Canada", 41.9628, -82.5182, "Park"),
        OfflinePlace("Bon Echo Provincial Park", "Ontario, Canada", 44.8965, -77.1945, "Park"),
        OfflinePlace("Wasaga Beach", "Ontario, Canada", 44.5207, -80.0161, "Beach"),
        OfflinePlace("Toronto", "Ontario, Canada", 43.6532, -79.3832, "City"),
        OfflinePlace("Ottawa", "Ontario, Canada", 45.4215, -75.6972, "City"),
        OfflinePlace("Sudbury", "Ontario, Canada", 46.4917, -80.9930, "City"),
        OfflinePlace("Thunder Bay", "Ontario, Canada", 48.3809, -89.2477, "City"),
        OfflinePlace("North Bay", "Ontario, Canada", 46.3091, -79.4608, "City"),
        OfflinePlace("Sault Ste. Marie", "Ontario, Canada", 46.5219, -84.3461, "City"),
        OfflinePlace("Timmins", "Ontario, Canada", 48.4758, -81.3305, "City"),
        OfflinePlace("Kingston", "Ontario, Canada", 44.2312, -76.4860, "City"),
        OfflinePlace("London", "Ontario, Canada", 42.9849, -81.2453, "City"),
        OfflinePlace("Windsor", "Ontario, Canada", 42.3149, -83.0364, "City"),
        OfflinePlace("Chatham", "Ontario, Canada", 42.4048, -82.1910, "City"),
        OfflinePlace("Sarnia", "Ontario, Canada", 42.9745, -82.4066, "City"),
        OfflinePlace("Barrie", "Ontario, Canada", 44.3894, -79.6903, "City"),
        OfflinePlace("Huntsville / Muskoka", "Ontario, Canada", 45.3269, -79.2168, "Town"),
        OfflinePlace("Kenora", "Ontario, Canada", 49.7670, -94.4894, "City"),
        OfflinePlace("Montreal", "Quebec, Canada", 45.5017, -73.5673, "City"),
        OfflinePlace("Quebec City", "Quebec, Canada", 46.8139, -71.2080, "City"),
        OfflinePlace("Mont-Tremblant", "Quebec, Canada", 46.1185, -74.5962, "Park"),
        OfflinePlace("Gatineau", "Quebec, Canada", 45.4765, -75.7013, "City"),
        OfflinePlace("Vancouver", "British Columbia, Canada", 49.2827, -123.1207, "City"),
        OfflinePlace("Whistler", "British Columbia, Canada", 50.1163, -122.9574, "Town"),
        OfflinePlace("Banff", "Alberta, Canada", 51.1784, -115.5708, "Park"),
        OfflinePlace("Jasper", "Alberta, Canada", 52.8737, -118.0814, "Park"),
        OfflinePlace("Calgary", "Alberta, Canada", 51.0447, -114.0719, "City"),
        OfflinePlace("Edmonton", "Alberta, Canada", 53.5461, -113.4938, "City"),
        OfflinePlace("Winnipeg", "Manitoba, Canada", 49.8951, -97.1384, "City"),
        OfflinePlace("Halifax", "Nova Scotia, Canada", 44.6488, -63.5752, "City"),
        OfflinePlace("Whitehorse", "Yukon, Canada", 60.7212, -135.0568, "City"),
        OfflinePlace("Yellowknife", "Northwest Territories, Canada", 62.4540, -114.3718, "City"),
        OfflinePlace("Moab", "Utah, USA", 38.5733, -109.5498, "Town"),
        OfflinePlace("Denver", "Colorado, USA", 39.7392, -104.9903, "City"),
        OfflinePlace("Seattle", "Washington, USA", 47.6062, -122.3321, "City"),
        OfflinePlace("Anchorage", "Alaska, USA", 61.2181, -149.9003, "City"),
        OfflinePlace("Burlington", "Vermont, USA", 44.4759, -73.2121, "City"),
        OfflinePlace("Lake Placid", "New York, USA", 44.2795, -73.9799, "Lake")
    )
}
