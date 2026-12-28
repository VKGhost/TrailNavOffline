package com.trailnav.offline.data.maps

import com.trailnav.offline.data.db.OfflineMapPackEntity
import com.trailnav.offline.data.model.MapStylePreset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Generates self-contained offline MapLibre Style JSON v8 documents for Topo, Dark,
 * and High-Contrast Trail modes. Stacks ALL installed local .pmtiles (via MapLibre native
 * pmtiles://) and local .mbtiles (via MbTilesLocalServer loopback URL) simultaneously so
 * neighboring provinces/regions are seamlessly glued and merged with zero manual switching.
 */
object MapStyleBuilder {

    private const val GRID_SOURCE_ID = "offline-grid"

    private data class Palette(
        val background: String,
        val gridLine: String,
        val water: String,
        val landuse: String,
        val park: String,
        val contour: String,
        val roadMinor: String,
        val roadMajor: String,
        val trail: String,
        val boundary: String,
        val building: String
    )

    private fun paletteFor(preset: MapStylePreset): Palette = when (preset) {
        MapStylePreset.TOPO -> Palette(
            background = "#18211C",
            gridLine = "#26342C",
            water = "#164A6E",
            landuse = "#1E2D24",
            park = "#213B29",
            contour = "#4D6352",
            roadMinor = "#7D8C7F",
            roadMajor = "#E0A44B",
            trail = "#84E864",
            boundary = "#A68A56",
            building = "#2A362E"
        )
        MapStylePreset.DARK -> Palette(
            background = "#0B0F14",
            gridLine = "#1A232E",
            water = "#0D2B45",
            landuse = "#121820",
            park = "#11241B",
            contour = "#2B3847",
            roadMinor = "#3B4A5A",
            roadMajor = "#FFB300",
            trail = "#00E5FF",
            boundary = "#556478",
            building = "#18212B"
        )
        MapStylePreset.HIGH_CONTRAST_TRAIL -> Palette(
            background = "#000000",
            gridLine = "#222222",
            water = "#0059B3",
            landuse = "#0D140D",
            park = "#0B2E13",
            contour = "#5E5E5E",
            roadMinor = "#D9D9D9",
            roadMajor = "#FFD600",
            trail = "#76FF03",
            boundary = "#FF6D00",
            building = "#2A2A2A"
        )
    }

    fun buildStyleJson(
        preset: MapStylePreset,
        activePacks: List<OfflineMapPackEntity>,
        mbTilesServer: MbTilesLocalServer,
        revision: Int = 0
    ): String {
        val palette = paletteFor(preset)
        val root = JSONObject()
        root.put("version", 8)
        root.put("name", "TrailNav ${preset.displayName}")
        // Bundled 100% offline SDF font glyphs in app/src/main/assets/fonts/
        root.put("glyphs", "asset://fonts/{fontstack}/{range}.pbf")

        val sources = JSONObject()
        val layers = JSONArray()

        // Background layer
        layers.put(
            JSONObject().apply {
                put("id", "background")
                put("type", "background")
                put("paint", JSONObject().put("background-color", palette.background))
            }
        )

        // Subtle offline coordinate graticule so the canvas is visually responsive even before loading a map pack
        sources.put(GRID_SOURCE_ID, buildGraticuleGeoJsonSource())
        layers.put(
            JSONObject().apply {
                put("id", "offline-graticule")
                put("type", "line")
                put("source", GRID_SOURCE_ID)
                put(
                    "paint",
                    JSONObject().apply {
                        put("line-color", palette.gridLine)
                        put("line-width", 0.8)
                        put("line-opacity", 0.55)
                    }
                )
            }
        )

        val existingPacks = activePacks.filter { File(it.localFilePath).exists() }
        val registeredMbTiles = mbTilesServer.syncPacks(existingPacks, revision)

        // Sort bottom-to-top: lowest detail / world overview packs at the bottom, highest zoom / newest on top
        val sortedPacks = existingPacks
            .map { pack ->
                val effectiveMaxZoom = when (pack.format.uppercase()) {
                    "MBTILES" -> registeredMbTiles[pack.id]?.metadata?.maxZoom ?: pack.maxZoom
                    "PMTILES" -> PmTilesRegionExtractor.inspectLocalPmTiles(pack.localFilePath)?.maxZoom ?: pack.maxZoom
                    else -> pack.maxZoom
                }
                pack to effectiveMaxZoom
            }
            .sortedWith(
                compareBy<Pair<OfflineMapPackEntity, Int>> { it.second }
                    .thenBy { it.first.addedAtMillis }
                    .thenBy { it.first.id }
            )

        for ((pack, _) in sortedPacks) {
            val sourceId = "offline-pack-${pack.id}"
            val layerPrefix = "p${pack.id}-"
            when (pack.format.uppercase()) {
                "PMTILES" -> {
                    val pmtilesUrl = "pmtiles://file://${pack.localFilePath}"
                    sources.put(
                        sourceId,
                        JSONObject().apply {
                            put("type", "vector")
                            put("url", pmtilesUrl)
                        }
                    )
                    appendVectorLayers(layers, sourceId, layerPrefix, palette)
                }
                "MBTILES" -> {
                    val reg = registeredMbTiles[pack.id] ?: continue
                    val meta = reg.metadata
                    val boundsArray = meta.bounds?.let { b ->
                        JSONArray().put(b[0]).put(b[1]).put(b[2]).put(b[3])
                    }
                    if (meta.isRaster) {
                        sources.put(
                            sourceId,
                            JSONObject().apply {
                                put("type", "raster")
                                put("tiles", JSONArray().put(reg.tileUrlTemplate))
                                put("tileSize", 256)
                                put("minzoom", meta.minZoom)
                                put("maxzoom", meta.maxZoom)
                                if (boundsArray != null) put("bounds", boundsArray)
                            }
                        )
                        layers.put(
                            JSONObject().apply {
                                put("id", "${layerPrefix}mbtiles-raster")
                                put("type", "raster")
                                put("source", sourceId)
                                put(
                                    "paint",
                                    JSONObject().apply {
                                        put(
                                            "raster-brightness-max",
                                            if (preset == MapStylePreset.DARK) 0.72 else 1.0
                                        )
                                        put(
                                            "raster-contrast",
                                            if (preset == MapStylePreset.HIGH_CONTRAST_TRAIL) 0.35 else 0.05
                                        )
                                    }
                                )
                            }
                        )
                    } else {
                        sources.put(
                            sourceId,
                            JSONObject().apply {
                                put("type", "vector")
                                put("tiles", JSONArray().put(reg.tileUrlTemplate))
                                put("minzoom", meta.minZoom)
                                put("maxzoom", meta.maxZoom)
                                if (boundsArray != null) put("bounds", boundsArray)
                            }
                        )
                        appendVectorLayers(layers, sourceId, layerPrefix, palette)
                    }
                }
            }
        }

        root.put("sources", sources)
        root.put("layers", layers)
        return root.toString()
    }

    /**
     * Adds clean vector layers matching OpenMapTiles, Protomaps, and MapLibre World schemas
     * (MapLibre safely ignores source-layers that do not exist in a given archive).
     */
    private fun appendVectorLayers(
        layers: JSONArray,
        sourceId: String,
        layerPrefix: String,
        palette: Palette
    ) {
        // World overview countries & coastlines (MapLibre demotiles world.pmtiles)
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}world-countries-fill")
                put("type", "fill")
                put("source", sourceId)
                put("source-layer", "countries")
                put("paint", JSONObject().put("fill-color", palette.landuse).put("fill-opacity", 0.9))
            }
        )
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}world-countries-outline")
                put("type", "line")
                put("source", sourceId)
                put("source-layer", "countries")
                put("paint", JSONObject().put("line-color", palette.roadMajor).put("line-width", 1.2))
            }
        )
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}world-geolines")
                put("type", "line")
                put("source", sourceId)
                put("source-layer", "geolines")
                put(
                    "paint",
                    JSONObject().apply {
                        put("line-color", palette.gridLine)
                        put("line-width", 0.8)
                        put("line-dasharray", JSONArray().put(3).put(3))
                    }
                )
            }
        )

        // Protomaps opaque land base (masks lower-zoom packs cleanly along overlapping border tiles)
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-earth")
                put("type", "fill")
                put("source", sourceId)
                put("source-layer", "earth")
                put("paint", JSONObject().put("fill-color", palette.landuse).put("fill-opacity", 1.0))
            }
        )

        // Landcover / parks (OpenMapTiles + Protomaps)
        for ((id, sourceLayer, color) in listOf(
            Triple("${layerPrefix}omt-landcover", "landcover", palette.landuse),
            Triple("${layerPrefix}omt-park", "park", palette.park),
            Triple("${layerPrefix}pm-landuse", "landuse", palette.park)
        )) {
            layers.put(
                JSONObject().apply {
                    put("id", id)
                    put("type", "fill")
                    put("source", sourceId)
                    put("source-layer", sourceLayer)
                    put("paint", JSONObject().put("fill-color", color).put("fill-opacity", 0.65))
                }
            )
        }

        // Water polygons & waterways (including Protomaps v4 LineString rivers/streams in "water" layer)
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}water-fill")
                put("type", "fill")
                put("source", sourceId)
                put("source-layer", "water")
                put("filter", JSONArray().put("==").put("\$type").put("Polygon"))
                put("paint", JSONObject().put("fill-color", palette.water))
            }
        )
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-water-streams")
                put("type", "line")
                put("source", sourceId)
                put("source-layer", "water")
                put("filter", JSONArray().put("==").put("\$type").put("LineString"))
                put("paint", JSONObject().put("line-color", palette.water).put("line-width", 1.8))
            }
        )
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}waterway-line")
                put("type", "line")
                put("source", sourceId)
                put("source-layer", "waterway")
                put("paint", JSONObject().put("line-color", palette.water).put("line-width", 1.8))
            }
        )

        // Buildings
        for ((id, sl) in listOf("${layerPrefix}omt-building" to "building", "${layerPrefix}pm-buildings" to "buildings")) {
            layers.put(
                JSONObject().apply {
                    put("id", id)
                    put("type", "fill")
                    put("source", sourceId)
                    put("source-layer", sl)
                    put("minzoom", 13)
                    put("paint", JSONObject().put("fill-color", palette.building).put("fill-opacity", 0.75))
                }
            )
        }

        // Contours (if present in topo vector packs)
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}topo-contour")
                put("type", "line")
                put("source", sourceId)
                put("source-layer", "contour")
                put("paint", JSONObject().put("line-color", palette.contour).put("line-width", 0.9))
            }
        )

        // Boundaries
        for ((id, sl) in listOf("${layerPrefix}omt-boundary" to "boundary", "${layerPrefix}pm-boundaries" to "boundaries")) {
            layers.put(
                JSONObject().apply {
                    put("id", id)
                    put("type", "line")
                    put("source", sourceId)
                    put("source-layer", sl)
                    put(
                        "paint",
                        JSONObject().apply {
                            put("line-color", palette.boundary)
                            put("line-width", 1.0)
                            put("line-dasharray", JSONArray().put(4).put(3))
                        }
                    )
                }
            )
        }

        // Roads (OpenMapTiles: transportation using "class", Protomaps v4: roads using "kind"/"kind_detail")
        for ((prefix, sl) in listOf("omt" to "transportation", "pm" to "roads")) {
            layers.put(
                JSONObject().apply {
                    put("id", "${layerPrefix}$prefix-roads-minor")
                    put("type", "line")
                    put("source", sourceId)
                    put("source-layer", sl)
                    put(
                        "paint",
                        JSONObject().apply {
                            put("line-color", palette.roadMinor)
                            put("line-width", 1.5)
                        }
                    )
                }
            )
            layers.put(
                JSONObject().apply {
                    put("id", "${layerPrefix}$prefix-roads-major")
                    put("type", "line")
                    put("source", sourceId)
                    put("source-layer", sl)
                    put(
                        "filter",
                        if (prefix == "pm") {
                            JSONArray().apply {
                                put("in")
                                put("kind")
                                put("highway")
                                put("major_road")
                            }
                        } else {
                            JSONArray().apply {
                                put("in")
                                put("class")
                                put("motorway")
                                put("trunk")
                                put("primary")
                                put("secondary")
                            }
                        }
                    )
                    put(
                        "paint",
                        JSONObject().apply {
                            put("line-color", palette.roadMajor)
                            put("line-width", 2.8)
                        }
                    )
                }
            )
            layers.put(
                JSONObject().apply {
                    put("id", "${layerPrefix}$prefix-trails-casing")
                    put("type", "line")
                    put("source", sourceId)
                    put("source-layer", sl)
                    put(
                        "filter",
                        if (prefix == "pm") {
                            JSONArray().apply {
                                put("any")
                                put(JSONArray().put("==").put("kind").put("path"))
                                put(
                                    JSONArray().apply {
                                        put("in")
                                        put("kind_detail")
                                        put("track")
                                        put("path")
                                        put("footway")
                                        put("cycleway")
                                        put("bridleway")
                                        put("steps")
                                        put("unclassified")
                                        put("service")
                                    }
                                )
                            }
                        } else {
                            JSONArray().apply {
                                put("in")
                                put("class")
                                put("path")
                                put("track")
                                put("footway")
                                put("cycleway")
                                put("bridleway")
                            }
                        }
                    )
                    put(
                        "paint",
                        JSONObject().apply {
                            put("line-color", "#000000")
                            put("line-width", 4.4)
                            put("line-opacity", 0.7)
                        }
                    )
                }
            )
            layers.put(
                JSONObject().apply {
                    put("id", "${layerPrefix}$prefix-trails")
                    put("type", "line")
                    put("source", sourceId)
                    put("source-layer", sl)
                    put(
                        "filter",
                        if (prefix == "pm") {
                            JSONArray().apply {
                                put("any")
                                put(JSONArray().put("==").put("kind").put("path"))
                                put(
                                    JSONArray().apply {
                                        put("in")
                                        put("kind_detail")
                                        put("track")
                                        put("path")
                                        put("footway")
                                        put("cycleway")
                                        put("bridleway")
                                        put("steps")
                                        put("unclassified")
                                    }
                                )
                            }
                        } else {
                            JSONArray().apply {
                                put("in")
                                put("class")
                                put("path")
                                put("track")
                                put("footway")
                                put("cycleway")
                                put("bridleway")
                            }
                        }
                    )
                    put(
                        "paint",
                        JSONObject().apply {
                            put("line-color", palette.trail)
                            put("line-width", 2.8)
                            put("line-dasharray", JSONArray().put(3).put(2))
                        }
                    )
                }
            )
        }

        appendLabelLayers(layers, sourceId, layerPrefix, palette)
    }

    /**
     * Renders crisp offline city/town/village names and regular road/highway names using
     * bundled NotoSans SDF glyphs. Trails/paths are deliberately left unlabeled.
     */
    private fun appendLabelLayers(
        layers: JSONArray,
        sourceId: String,
        layerPrefix: String,
        palette: Palette
    ) {
        val textPrimary = "#F5F8FA"
        val textRoad = "#E8EEF4"
        val textSecondary = "#C7D6E5"
        val haloColor = "#06090D"

        // --- Regular Roads & Highways Labels (Protomaps v4: roads, excluding paths/trails) ---
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-road-labels-major")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "roads")
                put("minzoom", 8)
                put(
                    "filter",
                    JSONArray().apply {
                        put("in")
                        put("kind")
                        put("highway")
                        put("major_road")
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put("symbol-placement", "line")
                        put("symbol-spacing", 260)
                        put(
                            "text-field",
                            JSONArray().apply {
                                put("coalesce")
                                put(JSONArray().put("get").put("name"))
                                put(JSONArray().put("get").put("ref"))
                                put(JSONArray().put("get").put("shield_text"))
                            }
                        )
                        put("text-font", JSONArray().put("NotoSans-Medium"))
                        put("text-size", 12)
                        put("text-max-angle", 30)
                        put("text-padding", 4)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", palette.roadMajor)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 2.0)
                    }
                )
            }
        )

        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-road-labels-minor")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "roads")
                put("minzoom", 10)
                put(
                    "filter",
                    JSONArray().apply {
                        put("==")
                        put("kind")
                        put("minor_road")
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put("symbol-placement", "line")
                        put("symbol-spacing", 240)
                        put("text-field", JSONArray().put("get").put("name"))
                        put("text-font", JSONArray().put("NotoSans-Regular"))
                        put("text-size", 11)
                        put("text-max-angle", 30)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textRoad)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 1.8)
                    }
                )
            }
        )

        // --- Regular Road Labels (OpenMapTiles compatibility: transportation_name, excluding trails) ---
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}omt-road-labels")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "transportation_name")
                put("minzoom", 9)
                put(
                    "filter",
                    JSONArray().apply {
                        put("in")
                        put("class")
                        put("motorway")
                        put("trunk")
                        put("primary")
                        put("secondary")
                        put("tertiary")
                        put("minor")
                        put("service")
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put("symbol-placement", "line")
                        put("symbol-spacing", 240)
                        put(
                            "text-field",
                            JSONArray().apply {
                                put("coalesce")
                                put(JSONArray().put("get").put("name"))
                                put(JSONArray().put("get").put("ref"))
                            }
                        )
                        put("text-font", JSONArray().put("NotoSans-Regular"))
                        put("text-size", 11)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textRoad)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 1.8)
                    }
                )
            }
        )

        // --- City, Town, Village & Region Names (Protomaps v4: places) ---
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-places-regions")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "places")
                put("minzoom", 3)
                put("maxzoom", 8)
                put(
                    "filter",
                    JSONArray().apply {
                        put("in")
                        put("kind")
                        put("country")
                        put("region")
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put(
                            "text-field",
                            JSONArray().apply {
                                put("coalesce")
                                put(JSONArray().put("get").put("name:en"))
                                put(JSONArray().put("get").put("name"))
                            }
                        )
                        put("text-font", JSONArray().put("NotoSans-Medium"))
                        put("text-size", 12)
                        put("text-transform", "uppercase")
                        put("text-letter-spacing", 0.12)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textSecondary)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 2.0)
                    }
                )
            }
        )

        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-places-cities")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "places")
                put("minzoom", 4)
                put(
                    "filter",
                    JSONArray().apply {
                        put("all")
                        put(JSONArray().put("==").put("kind").put("locality"))
                        put(
                            JSONArray().apply {
                                put("any")
                                put(JSONArray().put("==").put("kind_detail").put("city"))
                                put(JSONArray().put(">=").put("population_rank").put(8))
                            }
                        )
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put(
                            "text-field",
                            JSONArray().apply {
                                put("coalesce")
                                put(JSONArray().put("get").put("name:en"))
                                put(JSONArray().put("get").put("name"))
                            }
                        )
                        put("text-font", JSONArray().put("NotoSans-Medium"))
                        put("text-size", 15)
                        put("text-max-width", 10)
                        put("text-padding", 4)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textPrimary)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 2.2)
                    }
                )
            }
        )

        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}pm-places-towns")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "places")
                put("minzoom", 7)
                put(
                    "filter",
                    JSONArray().apply {
                        put("==")
                        put("kind")
                        put("locality")
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put(
                            "text-field",
                            JSONArray().apply {
                                put("coalesce")
                                put(JSONArray().put("get").put("name:en"))
                                put(JSONArray().put("get").put("name"))
                            }
                        )
                        put("text-font", JSONArray().put("NotoSans-Regular"))
                        put("text-size", 12.5)
                        put("text-max-width", 10)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textSecondary)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 1.8)
                    }
                )
            }
        )

        // --- City/Town Names (OpenMapTiles compatibility: place) ---
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}omt-places-cities")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "place")
                put("minzoom", 4)
                put(
                    "filter",
                    JSONArray().apply {
                        put("in")
                        put("class")
                        put("city")
                        put("town")
                        put("village")
                        put("hamlet")
                    }
                )
                put(
                    "layout",
                    JSONObject().apply {
                        put(
                            "text-field",
                            JSONArray().apply {
                                put("coalesce")
                                put(JSONArray().put("get").put("name:en"))
                                put(JSONArray().put("get").put("name"))
                            }
                        )
                        put("text-font", JSONArray().put("NotoSans-Medium"))
                        put("text-size", 13)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textPrimary)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 2.0)
                    }
                )
            }
        )

        // --- World Basemap Country Labels (world.pmtiles: centroids) ---
        layers.put(
            JSONObject().apply {
                put("id", "${layerPrefix}world-country-labels")
                put("type", "symbol")
                put("source", sourceId)
                put("source-layer", "centroids")
                put("minzoom", 1)
                put("maxzoom", 6)
                put(
                    "layout",
                    JSONObject().apply {
                        put("text-field", JSONArray().put("get").put("NAME"))
                        put("text-font", JSONArray().put("NotoSans-Medium"))
                        put("text-size", 11)
                    }
                )
                put(
                    "paint",
                    JSONObject().apply {
                        put("text-color", textSecondary)
                        put("text-halo-color", haloColor)
                        put("text-halo-width", 1.8)
                    }
                )
            }
        )
    }

    private fun buildGraticuleGeoJsonSource(): JSONObject {
        val features = JSONArray()
        // Meridians every 10 degrees
        var lon = -180
        while (lon <= 180) {
            val coords = JSONArray()
            var lat = -80
            while (lat <= 80) {
                coords.put(JSONArray().put(lon).put(lat))
                lat += 20
            }
            features.put(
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
            lon += 10
        }
        // Parallels every 10 degrees
        var lat = -80
        while (lat <= 80) {
            val coords = JSONArray()
            var x = -180
            while (x <= 180) {
                coords.put(JSONArray().put(x).put(lat))
                x += 20
            }
            features.put(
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
            lat += 10
        }

        return JSONObject().apply {
            put("type", "geojson")
            put(
                "data",
                JSONObject().apply {
                    put("type", "FeatureCollection")
                    put("features", features)
                }
            )
        }
    }
}
