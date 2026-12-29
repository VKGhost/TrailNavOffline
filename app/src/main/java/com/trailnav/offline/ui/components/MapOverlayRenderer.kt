package com.trailnav.offline.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.Log
import com.trailnav.offline.data.db.WaypointEntity
import com.trailnav.offline.data.gpx.GpxParser
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.repository.TrackRenderData
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Shared MapLibre overlay renderer used by both the standalone MapView and the
 * Android Auto SurfaceCallback Presentation MapView.
 */
object MapOverlayRenderer {

    private const val SRC_TRACKS = "trailnav-tracks-src"
    private const val LYR_TRACKS_OUTLINE = "trailnav-tracks-outline"
    private const val LYR_TRACKS_LINE = "trailnav-tracks-line"

    private const val SRC_WAYPOINT_ROUTE = "trailnav-wpt-route-src"
    private const val LYR_WAYPOINT_ROUTE = "trailnav-wpt-route-line"

    private const val SRC_ALT_ROUTES = "trailnav-alt-routes-src"
    private const val LYR_ALT_ROUTES_CASING = "trailnav-alt-routes-casing"
    private const val LYR_ALT_ROUTES_LINE = "trailnav-alt-routes-line"

    private const val SRC_COMPUTED_ROUTE = "trailnav-computed-route-src"
    private const val LYR_COMPUTED_ROUTE_CASING = "trailnav-computed-route-casing"
    private const val LYR_COMPUTED_ROUTE_LINE = "trailnav-computed-route-line"

    private const val SRC_DEST_LINE = "trailnav-dest-line-src"
    private const val LYR_DEST_LINE = "trailnav-dest-line"

    private const val SRC_WAYPOINTS = "trailnav-waypoints-src"
    private const val LYR_WAYPOINTS_OUTER = "trailnav-waypoints-outer"
    private const val LYR_WAYPOINTS_INNER = "trailnav-waypoints-inner"
    private const val LYR_WAYPOINTS_LABEL = "trailnav-waypoints-label"

    private const val SRC_DESTINATION = "trailnav-destination-src"
    private const val LYR_DESTINATION_RING = "trailnav-destination-ring"
    private const val LYR_DESTINATION_CORE = "trailnav-destination-core"
    private const val LYR_DESTINATION_LABEL = "trailnav-destination-label"

    private const val SRC_GPS = "trailnav-gps-src"
    private const val LYR_GPS_HALO = "trailnav-gps-halo"
    private const val LYR_GPS_CORE = "trailnav-gps-core"
    private const val LYR_GPS_ARROW = "trailnav-gps-arrow"
    private const val IMG_NAV_ARROW = "trailnav-nav-arrow-img"

    private const val TAG = "MapOverlayRenderer"
    private const val EMPTY_FC = """{"type":"FeatureCollection","features":[]}"""

    fun ensureOverlayLayers(style: Style) {
        if (!style.isFullyLoaded) return
        runCatching {
            ensureOverlayLayersInternal(style)
        }.onFailure { Log.w(TAG, "ensureOverlayLayers error: ${it.message}") }
    }

    private fun ensureOverlayLayersInternal(style: Style) {
        // 1. GPX Tracks
        if (style.getSource(SRC_TRACKS) == null) {
            style.addSource(GeoJsonSource(SRC_TRACKS, EMPTY_FC))
        }
        if (style.getLayer(LYR_TRACKS_OUTLINE) == null) {
            style.addLayer(
                LineLayer(LYR_TRACKS_OUTLINE, SRC_TRACKS).withProperties(
                    PropertyFactory.lineColor(Color.BLACK),
                    PropertyFactory.lineWidth(7.5f),
                    PropertyFactory.lineOpacity(0.8f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }
        if (style.getLayer(LYR_TRACKS_LINE) == null) {
            style.addLayer(
                LineLayer(LYR_TRACKS_LINE, SRC_TRACKS).withProperties(
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineWidth(4.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        // 2. Multi-Waypoint Connected Route Line
        if (style.getSource(SRC_WAYPOINT_ROUTE) == null) {
            style.addSource(GeoJsonSource(SRC_WAYPOINT_ROUTE, EMPTY_FC))
        }
        if (style.getLayer(LYR_WAYPOINT_ROUTE) == null) {
            style.addLayer(
                LineLayer(LYR_WAYPOINT_ROUTE, SRC_WAYPOINT_ROUTE).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#FFB300")),
                    PropertyFactory.lineWidth(3.5f),
                    PropertyFactory.lineDasharray(arrayOf(3f, 2f)),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
                )
            )
        }

        // 2b. Alternative Route Preview Lines (rendered beneath the selected primary route)
        if (style.getSource(SRC_ALT_ROUTES) == null) {
            style.addSource(GeoJsonSource(SRC_ALT_ROUTES, EMPTY_FC))
        }
        if (style.getLayer(LYR_ALT_ROUTES_CASING) == null) {
            style.addLayer(
                LineLayer(LYR_ALT_ROUTES_CASING, SRC_ALT_ROUTES).withProperties(
                    PropertyFactory.lineColor(Color.BLACK),
                    PropertyFactory.lineWidth(7.5f),
                    PropertyFactory.lineOpacity(0.65f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }
        if (style.getLayer(LYR_ALT_ROUTES_LINE) == null) {
            style.addLayer(
                LineLayer(LYR_ALT_ROUTES_LINE, SRC_ALT_ROUTES).withProperties(
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineWidth(4.5f),
                    PropertyFactory.lineOpacity(0.82f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        // 3. Computed Best Road Route (solid high-contrast cyan with dark casing)
        if (style.getSource(SRC_COMPUTED_ROUTE) == null) {
            style.addSource(GeoJsonSource(SRC_COMPUTED_ROUTE, EMPTY_FC))
        }
        if (style.getLayer(LYR_COMPUTED_ROUTE_CASING) == null) {
            style.addLayer(
                LineLayer(LYR_COMPUTED_ROUTE_CASING, SRC_COMPUTED_ROUTE).withProperties(
                    PropertyFactory.lineColor(Color.BLACK),
                    PropertyFactory.lineWidth(9.0f),
                    PropertyFactory.lineOpacity(0.85f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }
        if (style.getLayer(LYR_COMPUTED_ROUTE_LINE) == null) {
            style.addLayer(
                LineLayer(LYR_COMPUTED_ROUTE_LINE, SRC_COMPUTED_ROUTE).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#00E5FF")),
                    PropertyFactory.lineWidth(5.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
        }

        // 4. Overhead Dotted Fallback / Final Off-Road Leg (GPS -> Destination)
        if (style.getSource(SRC_DEST_LINE) == null) {
            style.addSource(GeoJsonSource(SRC_DEST_LINE, EMPTY_FC))
        }
        if (style.getLayer(LYR_DEST_LINE) == null) {
            style.addLayer(
                LineLayer(LYR_DEST_LINE, SRC_DEST_LINE).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#FF4081")),
                    PropertyFactory.lineWidth(3.0f),
                    PropertyFactory.lineDasharray(arrayOf(4f, 3f)),
                    PropertyFactory.lineOpacity(0.9f)
                )
            )
        }

        // 4. Saved Waypoints + Offline Labels
        if (style.getSource(SRC_WAYPOINTS) == null) {
            style.addSource(GeoJsonSource(SRC_WAYPOINTS, EMPTY_FC))
        }
        if (style.getLayer(LYR_WAYPOINTS_OUTER) == null) {
            style.addLayer(
                CircleLayer(LYR_WAYPOINTS_OUTER, SRC_WAYPOINTS).withProperties(
                    PropertyFactory.circleColor(Color.BLACK),
                    PropertyFactory.circleRadius(10.0f),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleStrokeColor(Color.WHITE)
                )
            )
        }
        if (style.getLayer(LYR_WAYPOINTS_INNER) == null) {
            style.addLayer(
                CircleLayer(LYR_WAYPOINTS_INNER, SRC_WAYPOINTS).withProperties(
                    PropertyFactory.circleColor(Expression.get("color")),
                    PropertyFactory.circleRadius(6.5f)
                )
            )
        }
        if (style.getLayer(LYR_WAYPOINTS_LABEL) == null) {
            style.addLayer(
                SymbolLayer(LYR_WAYPOINTS_LABEL, SRC_WAYPOINTS).withProperties(
                    PropertyFactory.textField(Expression.get("label")),
                    PropertyFactory.textFont(arrayOf("NotoSans-Medium")),
                    PropertyFactory.textSize(12.5f),
                    PropertyFactory.textOffset(arrayOf(0f, 1.5f)),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                    PropertyFactory.textColor(Color.WHITE),
                    PropertyFactory.textHaloColor(Color.BLACK),
                    PropertyFactory.textHaloWidth(2.0f),
                    PropertyFactory.textAllowOverlap(false)
                )
            )
        }

        // 5. Active Destination Marker + Label
        if (style.getSource(SRC_DESTINATION) == null) {
            style.addSource(GeoJsonSource(SRC_DESTINATION, EMPTY_FC))
        }
        if (style.getLayer(LYR_DESTINATION_RING) == null) {
            style.addLayer(
                CircleLayer(LYR_DESTINATION_RING, SRC_DESTINATION).withProperties(
                    PropertyFactory.circleColor(Color.parseColor("#FF4081")),
                    PropertyFactory.circleOpacity(0.28f),
                    PropertyFactory.circleRadius(20.0f),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor(Color.parseColor("#FF4081"))
                )
            )
        }
        if (style.getLayer(LYR_DESTINATION_CORE) == null) {
            style.addLayer(
                CircleLayer(LYR_DESTINATION_CORE, SRC_DESTINATION).withProperties(
                    PropertyFactory.circleColor(Color.parseColor("#FF4081")),
                    PropertyFactory.circleRadius(8.0f),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor(Color.WHITE)
                )
            )
        }
        if (style.getLayer(LYR_DESTINATION_LABEL) == null) {
            style.addLayer(
                SymbolLayer(LYR_DESTINATION_LABEL, SRC_DESTINATION).withProperties(
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("NotoSans-Medium")),
                    PropertyFactory.textSize(13.5f),
                    PropertyFactory.textOffset(arrayOf(0f, -1.6f)),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_BOTTOM),
                    PropertyFactory.textColor(Color.parseColor("#FF80AB")),
                    PropertyFactory.textHaloColor(Color.BLACK),
                    PropertyFactory.textHaloWidth(2.2f),
                    PropertyFactory.textAllowOverlap(true)
                )
            )
        }

        // 6. Current GPS Puck + Directional Navigation Chevron
        if (style.getImage(IMG_NAV_ARROW) == null) {
            style.addImage(IMG_NAV_ARROW, createNavChevronBitmap())
        }
        if (style.getSource(SRC_GPS) == null) {
            style.addSource(GeoJsonSource(SRC_GPS, EMPTY_FC))
        }
        if (style.getLayer(LYR_GPS_HALO) == null) {
            style.addLayer(
                CircleLayer(LYR_GPS_HALO, SRC_GPS).withProperties(
                    PropertyFactory.circleColor(Color.parseColor("#00E5FF")),
                    PropertyFactory.circleOpacity(0.24f),
                    PropertyFactory.circleRadius(20.0f),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleStrokeColor(Color.parseColor("#00E5FF"))
                )
            )
        }
        if (style.getLayer(LYR_GPS_CORE) == null) {
            style.addLayer(
                CircleLayer(LYR_GPS_CORE, SRC_GPS).withProperties(
                    PropertyFactory.circleColor(Color.parseColor("#00E5FF")),
                    PropertyFactory.circleRadius(6.5f),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleStrokeColor(Color.WHITE)
                )
            )
        }
        if (style.getLayer(LYR_GPS_ARROW) == null) {
            style.addLayer(
                SymbolLayer(LYR_GPS_ARROW, SRC_GPS).withProperties(
                    PropertyFactory.iconImage(IMG_NAV_ARROW),
                    PropertyFactory.iconSize(0.85f),
                    PropertyFactory.iconRotate(Expression.get("bearing")),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true)
                )
            )
        }
    }

    private fun createNavChevronBitmap(): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val path = Path().apply {
            moveTo(cx, 10f)
            lineTo(size - 16f, size - 14f)
            lineTo(cx, size - 30f)
            lineTo(16f, size - 14f)
            close()
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 8f
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, outline)
        canvas.drawPath(path, fill)
        return bmp
    }

    fun updateTracks(style: Style, tracks: List<TrackRenderData>) {
        if (!style.isFullyLoaded) return
        runCatching {
            val source = style.getSourceAs<GeoJsonSource>(SRC_TRACKS) ?: return
            val features = JSONArray()
            tracks.forEach { item ->
                if (!item.track.visible || item.points.size < 2) return@forEach
                val coords = JSONArray()
                item.points.forEach { pt ->
                    if (pt.latitude.isFinite() && pt.longitude.isFinite()) {
                        coords.put(JSONArray().put(pt.longitude).put(pt.latitude))
                    }
                }
                if (coords.length() < 2) return@forEach
                features.put(
                    JSONObject().apply {
                        put("type", "Feature")
                        put(
                            "properties",
                            JSONObject().apply {
                                put("id", item.track.id)
                                put("name", item.track.name)
                                put("color", item.track.colorHex)
                            }
                        )
                        put(
                            "geometry",
                            JSONObject().apply {
                                put("type", "LineString")
                                put("coordinates", coords)
                            }
                        )
                    }
                )
            }
            source.setGeoJson(JSONObject().put("type", "FeatureCollection").put("features", features).toString())
        }.onFailure { Log.w(TAG, "updateTracks error: ${it.message}") }
    }

    fun updateWaypoints(
        style: Style,
        waypoints: List<WaypointEntity>,
        connectAsRoute: Boolean = false
    ) {
        if (!style.isFullyLoaded) return
        runCatching {
            val visibleWaypoints = waypoints.filter { it.visible && it.latitude.isFinite() && it.longitude.isFinite() }

            val wptSource = style.getSourceAs<GeoJsonSource>(SRC_WAYPOINTS)
            if (wptSource != null) {
                val features = JSONArray()
                visibleWaypoints.forEachIndexed { idx, wpt ->
                    val displayLabel = if (connectAsRoute) "${idx + 1}. ${wpt.name}" else wpt.name
                    features.put(
                        JSONObject().apply {
                            put("type", "Feature")
                            put(
                                "properties",
                                JSONObject().apply {
                                    put("id", wpt.id)
                                    put("name", wpt.name)
                                    put("label", displayLabel)
                                    put("category", wpt.category)
                                    put("color", colorForCategory(wpt.category))
                                }
                            )
                            put(
                                "geometry",
                                JSONObject().apply {
                                    put("type", "Point")
                                    put("coordinates", JSONArray().put(wpt.longitude).put(wpt.latitude))
                                }
                            )
                        }
                    )
                }
                wptSource.setGeoJson(JSONObject().put("type", "FeatureCollection").put("features", features).toString())
            }

            val routeSource = style.getSourceAs<GeoJsonSource>(SRC_WAYPOINT_ROUTE)
            if (routeSource != null) {
                if (!connectAsRoute || visibleWaypoints.size < 2) {
                    routeSource.setGeoJson(EMPTY_FC)
                } else {
                    val coords = JSONArray()
                    visibleWaypoints.forEach { wpt ->
                        coords.put(JSONArray().put(wpt.longitude).put(wpt.latitude))
                    }
                    val fc = JSONObject().apply {
                        put("type", "FeatureCollection")
                        put(
                            "features",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("type", "Feature")
                                    put("properties", JSONObject())
                                    put(
                                        "geometry",
                                        JSONObject().apply {
                                            put("type", "LineString")
                                            put("coordinates", coords)
                                        }
                                    )
                                }
                            )
                        )
                    }
                    routeSource.setGeoJson(fc.toString())
                }
            }
        }.onFailure { Log.w(TAG, "updateWaypoints error: ${it.message}") }
    }

    fun updateDestination(
        style: Style,
        destination: ActiveDestination?,
        route: ComputedRoute?,
        telemetry: TelemetryState,
        alternativeRoutes: List<ComputedRoute> = emptyList()
    ) {
        if (!style.isFullyLoaded) return
        runCatching {
            val destSource = style.getSourceAs<GeoJsonSource>(SRC_DESTINATION)
            val altRoutesSource = style.getSourceAs<GeoJsonSource>(SRC_ALT_ROUTES)
            val routeSource = style.getSourceAs<GeoJsonSource>(SRC_COMPUTED_ROUTE)
            val lineSource = style.getSourceAs<GeoJsonSource>(SRC_DEST_LINE)

            if (destination == null || !destination.latitude.isFinite() || !destination.longitude.isFinite()) {
                destSource?.setGeoJson(EMPTY_FC)
                altRoutesSource?.setGeoJson(EMPTY_FC)
                routeSource?.setGeoJson(EMPTY_FC)
                lineSource?.setGeoJson(EMPTY_FC)
                return
            }

            // Render unselected candidate routes underneath the active highlighted route
            if (alternativeRoutes.isEmpty()) {
                altRoutesSource?.setGeoJson(EMPTY_FC)
            } else {
                val altPalette = listOf("#FFB300", "#B388FF", "#90A4AE")
                val altFeatures = JSONArray()
                alternativeRoutes.forEachIndexed { idx, alt ->
                    if (alt.isDirectFallback || alt.points.size < 2) return@forEachIndexed
                    val coords = JSONArray()
                    alt.points.forEach { (lat, lon) ->
                        if (lat.isFinite() && lon.isFinite()) {
                            coords.put(JSONArray().put(lon).put(lat))
                        }
                    }
                    if (coords.length() < 2) return@forEachIndexed
                    altFeatures.put(
                        JSONObject().apply {
                            put("type", "Feature")
                            put(
                                "properties",
                                JSONObject().apply {
                                    put("routeId", alt.routeId)
                                    put("color", altPalette[idx % altPalette.size])
                                }
                            )
                            put(
                                "geometry",
                                JSONObject().apply {
                                    put("type", "LineString")
                                    put("coordinates", coords)
                                }
                            )
                        }
                    )
                }
                altRoutesSource?.setGeoJson(
                    JSONObject()
                        .put("type", "FeatureCollection")
                        .put("features", altFeatures)
                        .toString()
                )
            }

            destSource?.setGeoJson(
                JSONObject().apply {
                    put("type", "FeatureCollection")
                    put(
                        "features",
                        JSONArray().put(
                            JSONObject().apply {
                                put("type", "Feature")
                                put("properties", JSONObject().put("name", destination.name))
                                put(
                                    "geometry",
                                    JSONObject().apply {
                                        put("type", "Point")
                                        put("coordinates", JSONArray().put(destination.longitude).put(destination.latitude))
                                    }
                                )
                            }
                        )
                    )
                }.toString()
            )

            val hasRoadRoute = route != null && !route.isDirectFallback && route.points.size >= 2
            if (hasRoadRoute) {
                val routeCoords = JSONArray()
                route!!.points.forEach { (lat, lon) ->
                    if (lat.isFinite() && lon.isFinite()) {
                        routeCoords.put(JSONArray().put(lon).put(lat))
                    }
                }
                routeSource?.setGeoJson(buildLineFeatureCollection(routeCoords))

                // If road ends >150m from final backcountry/lake destination pin, draw a short dotted connector
                val endPt = route.points.last()
                val gapMeters = GpxParser.haversineMeters(endPt.first, endPt.second, destination.latitude, destination.longitude)
                if (gapMeters > 150.0) {
                    val tailCoords = JSONArray()
                        .put(JSONArray().put(endPt.second).put(endPt.first))
                        .put(JSONArray().put(destination.longitude).put(destination.latitude))
                    lineSource?.setGeoJson(buildLineFeatureCollection(tailCoords))
                } else {
                    lineSource?.setGeoJson(EMPTY_FC)
                }
            } else {
                // No road route available (off-road / offline) -> show overhead dotted bearing line
                routeSource?.setGeoJson(EMPTY_FC)
                if (telemetry.latitude.isFinite() && telemetry.longitude.isFinite()) {
                    val coords = JSONArray()
                        .put(JSONArray().put(telemetry.longitude).put(telemetry.latitude))
                        .put(JSONArray().put(destination.longitude).put(destination.latitude))
                    lineSource?.setGeoJson(buildLineFeatureCollection(coords))
                } else {
                    lineSource?.setGeoJson(EMPTY_FC)
                }
            }
        }.onFailure { Log.w(TAG, "updateDestination error: ${it.message}") }
    }

    private fun buildLineFeatureCollection(coords: JSONArray): String {
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put(
                "features",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "Feature")
                        put("properties", JSONObject())
                        put(
                            "geometry",
                            JSONObject().apply {
                                put("type", "LineString")
                                put("coordinates", coords)
                            }
                        )
                    }
                )
            )
        }.toString()
    }

    fun updateGpsPuck(style: Style, telemetry: TelemetryState, overrideBearingDegrees: Float? = null) {
        if (!style.isFullyLoaded) return
        runCatching {
            val source = style.getSourceAs<GeoJsonSource>(SRC_GPS) ?: return
            if (!telemetry.latitude.isFinite() || !telemetry.longitude.isFinite()) {
                source.setGeoJson(EMPTY_FC)
                return
            }
            val displayBearing = (overrideBearingDegrees ?: telemetry.bearingDegrees).toDouble()
            val fc = JSONObject().apply {
                put("type", "FeatureCollection")
                put(
                    "features",
                    JSONArray().put(
                        JSONObject().apply {
                            put("type", "Feature")
                            put("properties", JSONObject().put("bearing", displayBearing))
                            put(
                                "geometry",
                                JSONObject().apply {
                                    put("type", "Point")
                                    put("coordinates", JSONArray().put(telemetry.longitude).put(telemetry.latitude))
                                }
                            )
                        }
                    )
                )
            }
            source.setGeoJson(fc.toString())
        }.onFailure { Log.w(TAG, "updateGpsPuck error: ${it.message}") }
    }

    fun colorForCategory(category: String): String = when (category.lowercase()) {
        "camp" -> "#76FF03"
        "hazard" -> "#FF3D00"
        "fuel" -> "#FFB300"
        "water" -> "#00E5FF"
        "trailhead" -> "#E040FB"
        "destination" -> "#FF4081"
        else -> "#FFFFFF"
    }
}
