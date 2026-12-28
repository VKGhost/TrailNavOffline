package com.trailnav.offline.data.maps

import com.trailnav.offline.data.db.OfflineMapPackEntity
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.MapStylePreset
import com.trailnav.offline.data.model.RegionCatalog
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.data.nav.DestinationGeocoder
import com.trailnav.offline.data.nav.NavigationGuidance
import com.trailnav.offline.data.nav.RouteEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class PmTilesRegionExtractorTest {

    @Test
    fun hilbertZxyToTileIdMatchesSpec() {
        assertEquals(0L, PmTilesRegionExtractor.zxyToTileId(0, 0, 0))
        assertEquals(1L, PmTilesRegionExtractor.zxyToTileId(1, 0, 0))
        assertEquals(2L, PmTilesRegionExtractor.zxyToTileId(1, 0, 1))
        assertEquals(3L, PmTilesRegionExtractor.zxyToTileId(1, 1, 1))
        assertEquals(4L, PmTilesRegionExtractor.zxyToTileId(1, 1, 0))
        assertEquals(5L, PmTilesRegionExtractor.zxyToTileId(2, 0, 0))
    }

    @Test
    fun catalogContainsCanadaProvincesAndUsStates() {
        val canada = RegionCatalog.countries.first { it.code == "CA" }
        val usa = RegionCatalog.countries.first { it.code == "US" }
        assertEquals(13, canada.subdivisions.size)
        assertTrue(usa.subdivisions.size >= 51)
        canada.subdivisions.forEach { reg ->
            val maxZ = PmTilesRegionExtractor.computeEffectiveMaxZoom(reg, 10)
            assertTrue("Expected maxZoom in 7..10 for ${reg.name}", maxZ in 7..10)
        }
    }

    @Test
    fun ontarioDetailedAndBackcountryZoomReachesZ11AndZ14() {
        val canada = RegionCatalog.countries.first { it.code == "CA" }
        val ontario = canada.subdivisions.first { it.id == "ca_on" }
        assertEquals(11, PmTilesRegionExtractor.computeEffectiveMaxZoom(ontario, 11))
        assertEquals(14, PmTilesRegionExtractor.computeEffectiveMaxZoom(ontario, 14))
    }

    @Test
    fun coordinateParserHandlesDecimalHemisphereAndDms() {
        val dd = DestinationGeocoder.parseCoordinates("45.4215, -75.6972")
        assertNotNull(dd)
        assertEquals(45.4215, dd!!.latitude, 0.0001)
        assertEquals(-75.6972, dd.longitude, 0.0001)

        val hemi = DestinationGeocoder.parseCoordinates("45.4215 N, 75.6972 W")
        assertNotNull(hemi)
        assertEquals(45.4215, hemi!!.latitude, 0.0001)
        assertEquals(-75.6972, hemi.longitude, 0.0001)

        val ddm = DestinationGeocoder.parseCoordinates("45° 25.29' N, 75° 41.83' W")
        assertNotNull(ddm)
        assertEquals(45.4215, ddm!!.latitude, 0.001)
        assertEquals(-75.6972, ddm.longitude, 0.001)

        val dms = DestinationGeocoder.parseCoordinates("""45°25'17.4"N 75°41'49.9"W""")
        assertNotNull(dms)
        assertEquals(45.4215, dms!!.latitude, 0.001)
        assertEquals(-75.6972, dms.longitude, 0.001)
    }

    @Test
    fun routeEngineComputesRoadRouteAndDirectFallback() = runBlocking {
        // Generic public landmarks: Toronto -> Kingston, Ontario (avoiding highways, ferries, tolls)
        val road = RouteEngine.computeBestRoute(
            stops = listOf(43.6532 to -79.3832, 44.2312 to -76.4860),
            allowHighways = false,
            allowFerries = false,
            allowTolls = false
        )
        assertFalse("Expected real road route in southern Ontario", road.isDirectFallback)
        assertTrue("Expected polyline with multiple vertices", road.points.size > 10)
        assertTrue("Expected turn-by-turn maneuvers", road.maneuvers.size >= 2)
        assertTrue("Expected positive distance", road.distanceMeters > 100_000.0)
        assertTrue(road.summary.contains("No Hwy"))

        val liveRoad = NavigationGuidance.computeLiveState(
            telemetry = TelemetryState(hasFix = true, latitude = 43.6532, longitude = -79.3832, bearingDegrees = 90f),
            destination = ActiveDestination("Kingston", 44.2312, -76.4860),
            route = road
        )
        assertNotNull(liveRoad)
        assertTrue(liveRoad!!.isRoadRoute)
        assertTrue(liveRoad.nextInstruction.isNotBlank())
        assertTrue(liveRoad.distanceToNextTurnMeters >= 0.0)

        // Unreachable remote Arctic / ocean coordinate -> automatic overhead dotted line fallback + off-road pointer
        val direct = RouteEngine.computeBestRoute(
            stops = listOf(43.6532 to -79.3832, 78.5 to -100.0),
            allowHighways = true,
            allowFerries = true,
            allowTolls = true
        )
        assertTrue("Expected direct dotted-line fallback when no road exists", direct.isDirectFallback)
        assertEquals(2, direct.points.size)

        val liveDirect = NavigationGuidance.computeLiveState(
            telemetry = TelemetryState(hasFix = true, latitude = 43.6532, longitude = -79.3832, bearingDegrees = 45f),
            destination = ActiveDestination("Arctic Point", 78.5, -100.0),
            route = direct
        )
        assertNotNull(liveDirect)
        assertFalse(liveDirect!!.isRoadRoute)
        assertTrue(liveDirect.relativeBearingDegrees in 0f..360f)
    }

    @Test
    fun tileBoundsIntersectionSeparatesOntarioAndQuebecCorrectly() {
        val ontario = doubleArrayOf(-95.16, 41.67, -74.32, 56.86)
        val quebec = doubleArrayOf(-79.76, 44.99, -57.10, 62.59)

        // z=11 tiles: Toronto (572, 755), Ottawa (593, 733), Montreal (605, 732)
        assertTrue(MbTilesLocalServer.tileIntersectsBounds(11, 572, 755, ontario))
        assertFalse(MbTilesLocalServer.tileIntersectsBounds(11, 572, 755, quebec))

        assertTrue(MbTilesLocalServer.tileIntersectsBounds(11, 593, 733, ontario))
        assertTrue(MbTilesLocalServer.tileIntersectsBounds(11, 593, 733, quebec))

        assertFalse(MbTilesLocalServer.tileIntersectsBounds(11, 605, 732, ontario))
        assertTrue(MbTilesLocalServer.tileIntersectsBounds(11, 605, 732, quebec))
    }

    @Test
    fun mapStyleBuilderStacksMultiplePacksBottomToTopWithUniqueIds() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "trailnav_style_test_${System.nanoTime()}")
        tempDir.mkdirs()
        try {
            fun writeFakePmTiles(name: String, minZoom: Int, maxZoom: Int): File {
                val bytes = ByteArray(127)
                "PMTiles".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
                bytes[7] = 3
                bytes[100] = minZoom.toByte()
                bytes[101] = maxZoom.toByte()
                return File(tempDir, name).apply { writeBytes(bytes) }
            }

            val worldFile = writeFakePmTiles("world.pmtiles", 0, 6)
            val regionFile = writeFakePmTiles("ontario.pmtiles", 0, 14)

            val worldPack = OfflineMapPackEntity(
                id = 10L,
                name = "World Overview",
                format = "PMTILES",
                localFilePath = worldFile.absolutePath,
                maxZoom = 15, // intentionally stale DB value; header says z6
                isActive = true,
                addedAtMillis = 2000L
            )
            val regionPack = OfflineMapPackEntity(
                id = 20L,
                name = "Ontario",
                format = "PMTILES",
                localFilePath = regionFile.absolutePath,
                maxZoom = 14,
                isActive = true,
                addedAtMillis = 1000L
            )

            val server = MbTilesLocalServer()
            try {
                val json = MapStyleBuilder.buildStyleJson(
                    preset = MapStylePreset.DARK,
                    activePacks = listOf(regionPack, worldPack),
                    mbTilesServer = server,
                    revision = 1
                )
                val root = JSONObject(json)
                val sources = root.getJSONObject("sources")
                assertTrue(sources.has("offline-pack-10"))
                assertTrue(sources.has("offline-pack-20"))

                val layers = root.getJSONArray("layers")
                val ids = mutableListOf<String>()
                var worldEarthIdx = -1
                var regionEarthIdx = -1
                var regionEarthOpacity = 0.0
                for (i in 0 until layers.length()) {
                    val lyr = layers.getJSONObject(i)
                    val id = lyr.getString("id")
                    ids.add(id)
                    if (id == "p10-pm-earth") worldEarthIdx = i
                    if (id == "p20-pm-earth") {
                        regionEarthIdx = i
                        regionEarthOpacity = lyr.getJSONObject("paint").getDouble("fill-opacity")
                    }
                }
                assertEquals("Every layer ID must be unique", ids.size, ids.toSet().size)
                assertTrue("World z6 pack must render underneath region z14 pack", worldEarthIdx in 0 until regionEarthIdx)
                assertEquals(1.0, regionEarthOpacity, 0.001)
            } finally {
                server.shutdown()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun liveProtomapsHeaderAndDirectoryDecode() {
        val url = "https://build.protomaps.com/20261226.pmtiles"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "TrailNavOffline/1.0")
            setRequestProperty("Range", "bytes=0-16383")
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        val initial = conn.inputStream.use { it.readBytes() }
        conn.disconnect()

        val header = PmTilesRegionExtractor.parseHeader(initial)
        assertEquals(0, header.minZoom)
        assertTrue(header.maxZoom >= 14)

        val rootRaw = initial.copyOfRange(
            header.rootDirOffset.toInt(),
            (header.rootDirOffset + header.rootDirLength).toInt()
        )
        val rootDecompressed = GZIPInputStream(ByteArrayInputStream(rootRaw)).use { it.readBytes() }
        val rootEntries = PmTilesRegionExtractor.decodeDirectory(rootDecompressed)
        assertTrue("Expected non-empty root directory", rootEntries.isNotEmpty())

        // Look up z=0, x=0, y=0 (tileId = 0) and Montreal/Quebec z=8, x=75, y=91
        val z0Entry = PmTilesRegionExtractor.findEntry(rootEntries, 0L)
        assertNotNull("Expected z=0 tile entry", z0Entry)
        assertTrue(z0Entry!!.length > 0)

        val qcTileId = PmTilesRegionExtractor.zxyToTileId(8, 75, 91)
        val qcEntry = PmTilesRegionExtractor.findEntry(rootEntries, qcTileId)
        assertNotNull("Expected root/leaf entry for Quebec z=8 tile", qcEntry)
    }
}
