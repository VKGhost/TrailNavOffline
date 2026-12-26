package com.trailnav.offline.data.gpx

import android.util.Xml
import com.trailnav.offline.data.db.TrackEntity
import com.trailnav.offline.data.db.TrackPointEntity
import com.trailnav.offline.data.db.WaypointEntity
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class ParsedGpxTrack(
    val name: String,
    val points: List<ParsedGpxPoint>
)

data class ParsedGpxPoint(
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class ParsedGpxWaypoint(
    val name: String,
    val category: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double? = null
)

data class GpxParseResult(
    val tracks: List<ParsedGpxTrack>,
    val waypoints: List<ParsedGpxWaypoint>
)

/**
 * Lightweight offline XML pull parser & writer for GPX 1.1 tracks, routes, and waypoints.
 */
object GpxParser {

    private val isoFormats = listOf(
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX"
    )

    fun parse(inputStream: InputStream, fallbackTrackName: String = "Imported Trail"): GpxParseResult {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, "UTF-8")

        val tracks = mutableListOf<ParsedGpxTrack>()
        val waypoints = mutableListOf<ParsedGpxWaypoint>()

        var currentTrackName: String? = null
        var currentPoints: MutableList<ParsedGpxPoint>? = null

        var inTrk = false
        var inRte = false
        var inPointTag: String? = null // "trkpt", "rtept", or "wpt"

        var ptLat = 0.0
        var ptLon = 0.0
        var ptEle: Double? = null
        var ptTime: Long? = null
        var ptName: String? = null
        var ptDesc: String? = null
        var ptSym: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase(Locale.US)) {
                        "trk" -> {
                            inTrk = true
                            currentTrackName = null
                            currentPoints = mutableListOf()
                        }
                        "rte" -> {
                            inRte = true
                            currentTrackName = null
                            currentPoints = mutableListOf()
                        }
                        "trkpt", "rtept", "wpt" -> {
                            inPointTag = parser.name.lowercase(Locale.US)
                            ptLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                            ptLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                            ptEle = null
                            ptTime = null
                            ptName = null
                            ptDesc = null
                            ptSym = null
                        }
                        "name" -> {
                            val text = readSafeText(parser).trim()
                            if (inPointTag != null) {
                                ptName = text
                            } else if (inTrk || inRte) {
                                if (currentTrackName.isNullOrBlank()) {
                                    currentTrackName = text
                                }
                            }
                        }
                        "desc", "cmt" -> {
                            val text = readSafeText(parser).trim()
                            if (inPointTag == "wpt" && ptDesc.isNullOrBlank()) {
                                ptDesc = text
                            }
                        }
                        "sym", "type" -> {
                            val text = readSafeText(parser).trim()
                            if (inPointTag == "wpt" && ptSym.isNullOrBlank()) {
                                ptSym = text
                            }
                        }
                        "ele" -> {
                            val text = readSafeText(parser).trim()
                            if (inPointTag != null) {
                                ptEle = text.toDoubleOrNull()
                            }
                        }
                        "time" -> {
                            val text = readSafeText(parser).trim()
                            if (inPointTag != null) {
                                ptTime = parseIsoTime(text)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase(Locale.US)) {
                        "trkpt", "rtept" -> {
                            if (ptLat != 0.0 || ptLon != 0.0) {
                                currentPoints?.add(
                                    ParsedGpxPoint(
                                        latitude = ptLat,
                                        longitude = ptLon,
                                        elevationMeters = ptEle,
                                        timestampMillis = ptTime ?: System.currentTimeMillis()
                                    )
                                )
                            }
                            inPointTag = null
                        }
                        "wpt" -> {
                            if (ptLat != 0.0 || ptLon != 0.0) {
                                waypoints.add(
                                    ParsedGpxWaypoint(
                                        name = ptName?.ifBlank { null } ?: "Waypoint",
                                        category = normalizeCategory(ptSym),
                                        description = ptDesc.orEmpty(),
                                        latitude = ptLat,
                                        longitude = ptLon,
                                        elevationMeters = ptEle
                                    )
                                )
                            }
                            inPointTag = null
                        }
                        "trk" -> {
                            val pts = currentPoints.orEmpty()
                            if (pts.isNotEmpty()) {
                                tracks.add(
                                    ParsedGpxTrack(
                                        name = currentTrackName?.ifBlank { null } ?: fallbackTrackName,
                                        points = pts
                                    )
                                )
                            }
                            inTrk = false
                            currentPoints = null
                        }
                        "rte" -> {
                            val pts = currentPoints.orEmpty()
                            if (pts.isNotEmpty()) {
                                tracks.add(
                                    ParsedGpxTrack(
                                        name = currentTrackName?.ifBlank { null } ?: "$fallbackTrackName (Route)",
                                        points = pts
                                    )
                                )
                            }
                            inRte = false
                            currentPoints = null
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return GpxParseResult(tracks = tracks, waypoints = waypoints)
    }

    fun export(
        outputStream: OutputStream,
        track: TrackEntity,
        points: List<TrackPointEntity>,
        waypoints: List<WaypointEntity> = emptyList()
    ) {
        val serializer = Xml.newSerializer()
        serializer.setOutput(outputStream, "UTF-8")
        serializer.startDocument("UTF-8", true)
        serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true)

        serializer.startTag(null, "gpx")
        serializer.attribute(null, "version", "1.1")
        serializer.attribute(null, "creator", "TrailNav Offline")
        serializer.attribute(null, "xmlns", "http://www.topografix.com/GPX/1/1")

        serializer.startTag(null, "metadata")
        writeTag(serializer, "name", track.name)
        writeTag(serializer, "time", formatIsoTime(track.startedAtMillis))
        serializer.endTag(null, "metadata")

        waypoints.forEach { wpt ->
            serializer.startTag(null, "wpt")
            serializer.attribute(null, "lat", wpt.latitude.toString())
            serializer.attribute(null, "lon", wpt.longitude.toString())
            wpt.elevationMeters?.let { writeTag(serializer, "ele", String.format(Locale.US, "%.1f", it)) }
            writeTag(serializer, "name", wpt.name)
            if (wpt.description.isNotBlank()) {
                writeTag(serializer, "desc", wpt.description)
            }
            writeTag(serializer, "sym", wpt.category)
            serializer.endTag(null, "wpt")
        }

        serializer.startTag(null, "trk")
        writeTag(serializer, "name", track.name)
        serializer.startTag(null, "trkseg")
        points.forEach { pt ->
            serializer.startTag(null, "trkpt")
            serializer.attribute(null, "lat", pt.latitude.toString())
            serializer.attribute(null, "lon", pt.longitude.toString())
            pt.altitudeMeters?.let { writeTag(serializer, "ele", String.format(Locale.US, "%.1f", it)) }
            writeTag(serializer, "time", formatIsoTime(pt.timestampMillis))
            serializer.endTag(null, "trkpt")
        }
        serializer.endTag(null, "trkseg")
        serializer.endTag(null, "trk")

        serializer.endTag(null, "gpx")
        serializer.endDocument()
        serializer.flush()
    }

    fun computeTrackDistanceMeters(points: List<ParsedGpxPoint>): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 1 until points.size) {
            total += haversineMeters(
                points[i - 1].latitude, points[i - 1].longitude,
                points[i].latitude, points[i].longitude
            )
        }
        return total
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)).coerceIn(0.0, 1.0)
        val c = 2 * atan2(sqrt(a), sqrt(1.0 - a))
        return r * c
    }

    private fun readSafeText(parser: XmlPullParser): String {
        return try {
            parser.nextText()
        } catch (_: Exception) {
            ""
        }
    }

    private fun writeTag(serializer: org.xmlpull.v1.XmlSerializer, tag: String, value: String) {
        serializer.startTag(null, tag)
        serializer.text(value)
        serializer.endTag(null, tag)
    }

    private fun parseIsoTime(raw: String): Long? {
        for (pattern in isoFormats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val date = sdf.parse(raw)
                if (date != null) return date.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    private fun formatIsoTime(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMillis))
    }

    private fun normalizeCategory(sym: String?): String {
        val s = sym?.lowercase(Locale.US).orEmpty()
        return when {
            s.contains("camp") || s.contains("tent") -> "Camp"
            s.contains("hazard") || s.contains("danger") || s.contains("warn") -> "Hazard"
            s.contains("fuel") || s.contains("gas") -> "Fuel"
            s.contains("water") || s.contains("spring") -> "Water"
            s.contains("trail") || s.contains("park") -> "Trailhead"
            sym.isNullOrBlank() -> "Trailhead"
            else -> sym.take(20)
        }
    }
}
