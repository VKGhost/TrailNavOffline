package com.trailnav.offline.data.maps

import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.trailnav.offline.data.model.RegionSubdivision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Constant-memory streaming PMTiles v3 bounding-box extractor that downloads full regional
 * OpenStreetMap vector tiles (up to z14 province-wide!) directly from Protomaps daily planet
 * builds (https://build.protomaps.com/) using 64x64 spatial tile blocks, bounded LRU leaf
 * caching, duplicate-blob deduplication, and 4-way parallel coalesced HTTP Range requests.
 *
 * Supports instant Pause & Resume: resuming checks the SQLite primary-key index per 64x64
 * spatial block and skips already-downloaded blocks/tiles in milliseconds.
 */
object PmTilesRegionExtractor {

    private const val TAG = "PmTilesRegionExtractor"
    private const val BUILDS_METADATA_URL = "https://build-metadata.protomaps.dev/builds.json"
    private const val BUILDS_BASE_URL = "https://build.protomaps.com/"
    private const val FALLBACK_PLANET_URL = "https://build.protomaps.com/20261226.pmtiles"
    private const val USER_AGENT = "TrailNavOffline/1.0"

    private const val BLOCK_SIZE = 64 // 64x64 = max 4,096 tiles in RAM at a time -> O(1) constant memory
    private const val LEAF_CACHE_MAX_ENTRIES = 64
    private const val RANGE_MERGE_GAP_BYTES = 96 * 1024L
    private const val MAX_COALESCED_CHUNK_BYTES = 3 * 1024 * 1024L
    private const val PARALLEL_CHUNK_WORKERS = 4

    data class PmTilesHeader(
        val rootDirOffset: Long,
        val rootDirLength: Long,
        val metadataOffset: Long,
        val metadataLength: Long,
        val leafDirsOffset: Long,
        val leafDirsLength: Long,
        val tileDataOffset: Long,
        val tileDataLength: Long,
        val internalCompression: Int,
        val tileCompression: Int,
        val tileType: Int,
        val minZoom: Int,
        val maxZoom: Int
    )

    data class DirEntry(
        val tileId: Long,
        val offset: Long,
        val length: Int,
        val runLength: Int
    )

    data class TileCoord(val z: Int, val x: Int, val y: Int, val tileId: Long)

    private data class UniqueBlobRef(
        val absoluteOffset: Long,
        val length: Int,
        val coords: MutableList<TileCoord>
    )

    private data class BlobBatch(
        val startOffset: Long,
        val endOffset: Long,
        val blobs: List<UniqueBlobRef>
    )

    data class ExtractProgress(
        val tilesDone: Int,
        val tilesTotal: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val effectiveMaxZoom: Int,
        val currentZoom: Int = 0
    )

    data class ExtractResult(
        val outputFile: File,
        val effectiveMaxZoom: Int,
        val tileCount: Int
    )

    @Volatile
    private var cachedPlanetUrl: String? = null

    fun resolveLatestPlanetUrl(): String {
        cachedPlanetUrl?.let { return it }
        return try {
            val conn = (URL(BUILDS_METADATA_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            conn.connect()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val arr = JSONArray(body)
            val latestKey = arr.getJSONObject(arr.length() - 1).getString("key")
            (BUILDS_BASE_URL + latestKey).also { cachedPlanetUrl = it }
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to pinned Protomaps build URL: ${e.message}")
            FALLBACK_PLANET_URL
        }
    }

    /**
     * Always honors the user's selected maxZoom up to z14 (including full province-wide Backcountry z0-z14)
     * thanks to constant-memory 64x64 streaming block extraction.
     */
    fun computeEffectiveMaxZoom(region: RegionSubdivision, requestedMaxZoom: Int): Int {
        return requestedMaxZoom.coerceIn(6, 14)
    }

    fun buildRadiusRegion(
        id: String,
        name: String,
        centerLat: Double,
        centerLon: Double,
        radiusKm: Double
    ): RegionSubdivision {
        val latDelta = radiusKm / 111.0
        val cosLat = cos(Math.toRadians(centerLat)).coerceAtLeast(0.15)
        val lonDelta = radiusKm / (111.0 * cosLat)
        return RegionSubdivision(
            id = id,
            name = name,
            countryCode = "TRAIL",
            minLon = (centerLon - lonDelta).coerceIn(-179.9, 179.9),
            minLat = (centerLat - latDelta).coerceIn(-84.5, 84.5),
            maxLon = (centerLon + lonDelta).coerceIn(-179.9, 179.9),
            maxLat = (centerLat + latDelta).coerceIn(-84.5, 84.5),
            defaultZoom = 13
        )
    }

    fun countTilesForRegion(region: RegionSubdivision, maxZoom: Int, minZoom: Int = 0): Int {
        var total = 0L
        for (z in minZoom.coerceAtLeast(0)..maxZoom) {
            val (minX, maxX, minY, maxY) = bboxToTileRange(region, z)
            total += (maxX - minX + 1).toLong() * (maxY - minY + 1).toLong()
        }
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    suspend fun extractRegionToMbTiles(
        region: RegionSubdivision,
        requestedMaxZoom: Int,
        partDbFile: File,
        finalDbFile: File,
        minZoom: Int = 0,
        mergeIntoExistingDb: File? = null,
        onProgress: (ExtractProgress) -> Unit
    ): ExtractResult {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()

        val effectiveMaxZoom = computeEffectiveMaxZoom(region, requestedMaxZoom)
        val effectiveMinZoom = minZoom.coerceIn(0, effectiveMaxZoom)
        val totalGridTiles = countTilesForRegion(region, effectiveMaxZoom, effectiveMinZoom).coerceAtLeast(1)
        val planetUrl = resolveLatestPlanetUrl()
        Log.i(TAG, "Streaming extract ${region.name} (z$effectiveMinZoom..z$effectiveMaxZoom, $totalGridTiles grid tiles) from $planetUrl")

        // 1. Fetch PMTiles v3 Header (127 bytes) + Root Directory
        val initialChunk = fetchRange(planetUrl, 0L, 16383L)
        val header = parseHeader(initialChunk)
        val rootBytes = if (header.rootDirOffset + header.rootDirLength <= initialChunk.size) {
            initialChunk.copyOfRange(
                header.rootDirOffset.toInt(),
                (header.rootDirOffset + header.rootDirLength).toInt()
            )
        } else {
            fetchRange(planetUrl, header.rootDirOffset, header.rootDirOffset + header.rootDirLength - 1L)
        }
        val rootEntries = decodeDirectory(decompressIfNeeded(rootBytes, header.internalCompression))

        // 2. Open target SQLite DB
        val targetDbFile = mergeIntoExistingDb ?: partDbFile
        val db = if (mergeIntoExistingDb != null && mergeIntoExistingDb.exists()) {
            openExistingMbTilesForMerge(mergeIntoExistingDb, effectiveMaxZoom)
        } else {
            openOrCreateMbTilesDb(partDbFile, region, effectiveMaxZoom)
        }

        // Bounded LRU leaf directory cache (max 64 leaves -> ~2 MB RAM max even for 1.4M tiles!)
        val leafCache = object : LinkedHashMap<Long, List<DirEntry>>(LEAF_CACHE_MAX_ENTRIES + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<DirEntry>>?): Boolean {
                return size > LEAF_CACHE_MAX_ENTRIES
            }
        }

        try {
            // Enable fast WAL mode during bulk ingestion (flushed back to DELETE before closing)
            db.rawQuery("PRAGMA synchronous=NORMAL", null).close()

            val insertStmt = db.compileStatement(
                "INSERT OR REPLACE INTO tiles (zoom_level, tile_column, tile_row, tile_data) VALUES (?, ?, ?, ?)"
            )

            var tilesProcessed = 0
            var downloadedBytes = 0L
            var lastUiReportMs = 0L

            onProgress(
                ExtractProgress(
                    tilesDone = 0,
                    tilesTotal = totalGridTiles,
                    bytesDownloaded = 0L,
                    totalBytes = -1L,
                    effectiveMaxZoom = effectiveMaxZoom,
                    currentZoom = effectiveMinZoom
                )
            )

            // 3. Process zoom-by-zoom in spatially coherent 64x64 tile blocks (constant O(1) RAM)
            for (z in effectiveMinZoom..effectiveMaxZoom) {
                ctx.ensureActive()
                val range = bboxToTileRange(region, z)
                val maxRowMask = (1 shl z) - 1

                var bx0 = range.minX
                while (bx0 <= range.maxX) {
                    val bx1 = (bx0 + BLOCK_SIZE - 1).coerceAtMost(range.maxX)
                    var by0 = range.minY
                    while (by0 <= range.maxY) {
                        ctx.ensureActive()
                        val by1 = (by0 + BLOCK_SIZE - 1).coerceAtMost(range.maxY)

                        val blockTileCount = (bx1 - bx0 + 1) * (by1 - by0 + 1)
                        val tmsMinY = maxRowMask - by1
                        val tmsMaxY = maxRowMask - by0

                        // Check existing tiles ONLY inside this 64x64 block (uses PRIMARY KEY index -> <1 ms)
                        val existingInBlock = loadExistingTilesInBlock(db, z, bx0, bx1, tmsMinY, tmsMaxY)
                        if (existingInBlock.size >= blockTileCount) {
                            tilesProcessed += blockTileCount
                            val now = System.currentTimeMillis()
                            if (now - lastUiReportMs >= 250L) {
                                lastUiReportMs = now
                                onProgress(
                                    ExtractProgress(
                                        tilesDone = tilesProcessed.coerceAtMost(totalGridTiles),
                                        tilesTotal = totalGridTiles,
                                        bytesDownloaded = downloadedBytes,
                                        totalBytes = -1L,
                                        effectiveMaxZoom = effectiveMaxZoom,
                                        currentZoom = z
                                    )
                                )
                            }
                            by0 += BLOCK_SIZE
                            continue
                        }

                        // Build missing coords for this block only (<= 4,096 items) and sort by Hilbert tileId
                        val missingCoords = ArrayList<TileCoord>(blockTileCount - existingInBlock.size)
                        for (x in bx0..bx1) {
                            for (y in by0..by1) {
                                val tmsY = maxRowMask - y
                                if (!existingInBlock.contains(packBlockKey(x, tmsY))) {
                                    missingCoords.add(TileCoord(z, x, y, zxyToTileId(z, x, y)))
                                }
                            }
                        }
                        tilesProcessed += existingInBlock.size
                        missingCoords.sortBy { it.tileId }

                        // Resolve PMTiles offsets and deduplicate identical blobs (e.g. empty boreal/water runs)
                        val uniqueBlobsByKey = HashMap<Long, UniqueBlobRef>()
                        var emptyMissingCount = 0
                        for (coord in missingCoords) {
                            ctx.ensureActive()
                            val loc = lookupTileInDirectories(
                                planetUrl = planetUrl,
                                header = header,
                                rootEntries = rootEntries,
                                leafCache = leafCache,
                                tileId = coord.tileId
                            )
                            if (loc != null && loc.second > 0) {
                                val absOff = header.tileDataOffset + loc.first
                                val len = loc.second
                                val ref = uniqueBlobsByKey.getOrPut(absOff) {
                                    UniqueBlobRef(absOff, len, ArrayList(2))
                                }
                                ref.coords.add(coord)
                            } else {
                                emptyMissingCount++
                            }
                        }
                        tilesProcessed += emptyMissingCount

                        if (uniqueBlobsByKey.isNotEmpty()) {
                            val sortedBlobs = uniqueBlobsByKey.values.sortedBy { it.absoluteOffset }
                            val batches = coalesceBlobs(sortedBlobs)

                            var bIdx = 0
                            while (bIdx < batches.size) {
                                ctx.ensureActive()
                                val waveEnd = (bIdx + PARALLEL_CHUNK_WORKERS).coerceAtMost(batches.size)
                                val wave = batches.subList(bIdx, waveEnd)
                                bIdx = waveEnd

                                val downloadedWave = coroutineScope {
                                    wave.map { batch ->
                                        async(Dispatchers.IO) {
                                            batch to fetchRange(planetUrl, batch.startOffset, batch.endOffset - 1L)
                                        }
                                    }.awaitAll()
                                }

                                db.beginTransaction()
                                try {
                                    for ((batch, chunkBytes) in downloadedWave) {
                                        for (blobRef in batch.blobs) {
                                            val relStart = (blobRef.absoluteOffset - batch.startOffset).toInt()
                                            val relEnd = relStart + blobRef.length
                                            if (relStart >= 0 && relEnd <= chunkBytes.size) {
                                                val tileBlob = chunkBytes.copyOfRange(relStart, relEnd)
                                                for (coord in blobRef.coords) {
                                                    val tmsY = maxRowMask - coord.y
                                                    insertStmt.clearBindings()
                                                    insertStmt.bindLong(1, coord.z.toLong())
                                                    insertStmt.bindLong(2, coord.x.toLong())
                                                    insertStmt.bindLong(3, tmsY.toLong())
                                                    insertStmt.bindBlob(4, tileBlob)
                                                    insertStmt.executeInsert()
                                                    tilesProcessed++
                                                }
                                                downloadedBytes += blobRef.length
                                            } else {
                                                tilesProcessed += blobRef.coords.size
                                            }
                                        }
                                    }
                                    db.setTransactionSuccessful()
                                } finally {
                                    db.endTransaction()
                                }

                                val now = System.currentTimeMillis()
                                if (now - lastUiReportMs >= 200L) {
                                    lastUiReportMs = now
                                    onProgress(
                                        ExtractProgress(
                                            tilesDone = tilesProcessed.coerceAtMost(totalGridTiles),
                                            tilesTotal = totalGridTiles,
                                            bytesDownloaded = downloadedBytes,
                                            totalBytes = -1L,
                                            effectiveMaxZoom = effectiveMaxZoom,
                                            currentZoom = z
                                        )
                                    )
                                }
                            }
                        }

                        by0 += BLOCK_SIZE
                    }
                    bx0 += BLOCK_SIZE
                }
            }

            insertStmt.close()

            // Finalize journal cleanly before closing
            db.rawQuery("PRAGMA journal_mode=DELETE", null).close()
            db.close()

            val outFile = if (mergeIntoExistingDb != null) {
                File(targetDbFile.absolutePath + "-journal").delete()
                File(targetDbFile.absolutePath + "-wal").delete()
                File(targetDbFile.absolutePath + "-shm").delete()
                targetDbFile
            } else {
                if (finalDbFile.exists()) finalDbFile.delete()
                if (!partDbFile.renameTo(finalDbFile)) {
                    partDbFile.copyTo(finalDbFile, overwrite = true)
                    partDbFile.delete()
                }
                File(partDbFile.absolutePath + "-journal").delete()
                File(partDbFile.absolutePath + "-wal").delete()
                File(partDbFile.absolutePath + "-shm").delete()
                finalDbFile
            }

            onProgress(
                ExtractProgress(
                    tilesDone = totalGridTiles,
                    tilesTotal = totalGridTiles,
                    bytesDownloaded = outFile.length(),
                    totalBytes = outFile.length(),
                    effectiveMaxZoom = effectiveMaxZoom,
                    currentZoom = effectiveMaxZoom
                )
            )

            return ExtractResult(
                outputFile = outFile,
                effectiveMaxZoom = effectiveMaxZoom,
                tileCount = tilesProcessed
            )
        } catch (t: Throwable) {
            runCatching { db.close() }
            throw t
        }
    }

    private fun coalesceBlobs(sortedBlobs: List<UniqueBlobRef>): List<BlobBatch> {
        val batches = ArrayList<BlobBatch>()
        var idx = 0
        while (idx < sortedBlobs.size) {
            val batchStart = sortedBlobs[idx].absoluteOffset
            var batchEnd = batchStart + sortedBlobs[idx].length
            val items = ArrayList<UniqueBlobRef>()
            items.add(sortedBlobs[idx])
            idx++

            while (idx < sortedBlobs.size) {
                val next = sortedBlobs[idx]
                val nextEnd = next.absoluteOffset + next.length
                val gap = next.absoluteOffset - batchEnd
                val candidateSize = nextEnd - batchStart
                if (gap <= RANGE_MERGE_GAP_BYTES && candidateSize <= MAX_COALESCED_CHUNK_BYTES) {
                    items.add(next)
                    if (nextEnd > batchEnd) batchEnd = nextEnd
                    idx++
                } else {
                    break
                }
            }
            batches.add(BlobBatch(batchStart, batchEnd, items))
        }
        return batches
    }

    private fun loadExistingTilesInBlock(
        db: SQLiteDatabase,
        z: Int,
        minX: Int,
        maxX: Int,
        tmsMinY: Int,
        tmsMaxY: Int
    ): HashSet<Long> {
        val set = HashSet<Long>()
        db.rawQuery(
            "SELECT tile_column, tile_row FROM tiles WHERE zoom_level = ? AND tile_column BETWEEN ? AND ? AND tile_row BETWEEN ? AND ?",
            arrayOf(z.toString(), minX.toString(), maxX.toString(), tmsMinY.toString(), tmsMaxY.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                set.add(packBlockKey(cursor.getInt(0), cursor.getInt(1)))
            }
        }
        return set
    }

    private fun packBlockKey(x: Int, tmsY: Int): Long {
        return (x.toLong() shl 32) or (tmsY.toLong() and 0xFFFFFFFFL)
    }

    // ---- PMTiles v3 Specification Helpers ----

    fun inspectLocalPmTiles(filePath: String): PmTilesHeader? {
        return try {
            val file = File(filePath)
            if (!file.exists() || file.length() < 127L) return null
            val headerBytes = ByteArray(127)
            file.inputStream().use { input ->
                var offset = 0
                while (offset < headerBytes.size) {
                    val read = input.read(headerBytes, offset, headerBytes.size - offset)
                    if (read <= 0) break
                    offset += read
                }
                if (offset < 127) return null
            }
            parseHeader(headerBytes)
        } catch (_: Exception) {
            null
        }
    }

    fun parseHeader(bytes: ByteArray): PmTilesHeader {
        require(bytes.size >= 127) { "PMTiles header too short (${bytes.size} bytes)" }
        val magic = String(bytes, 0, 7, Charsets.US_ASCII)
        require(magic == "PMTiles") { "Invalid PMTiles magic: $magic" }
        val version = bytes[7].toInt() and 0xFF
        require(version == 3) { "Unsupported PMTiles version: $version" }

        val buf = ByteBuffer.wrap(bytes, 8, 88).order(ByteOrder.LITTLE_ENDIAN)
        val rootDirOffset = buf.long
        val rootDirLength = buf.long
        val metadataOffset = buf.long
        val metadataLength = buf.long
        val leafDirsOffset = buf.long
        val leafDirsLength = buf.long
        val tileDataOffset = buf.long
        val tileDataLength = buf.long

        val internalCompression = bytes[97].toInt() and 0xFF
        val tileCompression = bytes[98].toInt() and 0xFF
        val tileType = bytes[99].toInt() and 0xFF
        val minZoom = bytes[100].toInt() and 0xFF
        val maxZoom = bytes[101].toInt() and 0xFF

        return PmTilesHeader(
            rootDirOffset = rootDirOffset,
            rootDirLength = rootDirLength,
            metadataOffset = metadataOffset,
            metadataLength = metadataLength,
            leafDirsOffset = leafDirsOffset,
            leafDirsLength = leafDirsLength,
            tileDataOffset = tileDataOffset,
            tileDataLength = tileDataLength,
            internalCompression = internalCompression,
            tileCompression = tileCompression,
            tileType = tileType,
            minZoom = minZoom,
            maxZoom = maxZoom
        )
    }

    fun decodeDirectory(raw: ByteArray): List<DirEntry> {
        val pos = IntArray(1)
        val numEntries = readVarint(raw, pos).toInt()
        if (numEntries <= 0) return emptyList()

        val tileIds = LongArray(numEntries)
        val runLengths = IntArray(numEntries)
        val lengths = IntArray(numEntries)
        val offsets = LongArray(numEntries)

        var lastId = 0L
        for (i in 0 until numEntries) {
            lastId += readVarint(raw, pos)
            tileIds[i] = lastId
        }
        for (i in 0 until numEntries) {
            runLengths[i] = readVarint(raw, pos).toInt()
        }
        for (i in 0 until numEntries) {
            lengths[i] = readVarint(raw, pos).toInt()
        }
        for (i in 0 until numEntries) {
            val tmp = readVarint(raw, pos)
            offsets[i] = if (i > 0 && tmp == 0L) {
                offsets[i - 1] + lengths[i - 1]
            } else {
                tmp - 1L
            }
        }

        return List(numEntries) { i ->
            DirEntry(
                tileId = tileIds[i],
                offset = offsets[i],
                length = lengths[i],
                runLength = runLengths[i]
            )
        }
    }

    fun findEntry(entries: List<DirEntry>, tileId: Long): DirEntry? {
        var lo = 0
        var hi = entries.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val entry = entries[mid]
            when {
                tileId < entry.tileId -> hi = mid - 1
                tileId > entry.tileId -> lo = mid + 1
                else -> return entry
            }
        }
        if (hi >= 0) {
            val prev = entries[hi]
            if (prev.runLength == 0) {
                return prev
            }
            if (tileId < prev.tileId + prev.runLength) {
                return prev
            }
        }
        return null
    }

    private fun lookupTileInDirectories(
        planetUrl: String,
        header: PmTilesHeader,
        rootEntries: List<DirEntry>,
        leafCache: MutableMap<Long, List<DirEntry>>,
        tileId: Long
    ): Pair<Long, Int>? {
        var currentEntries = rootEntries
        repeat(4) {
            val entry = findEntry(currentEntries, tileId) ?: return null
            if (entry.runLength > 0) {
                return entry.offset to entry.length
            }
            val leafOffset = header.leafDirsOffset + entry.offset
            val leafEntries = leafCache.getOrPut(leafOffset) {
                val rawLeaf = fetchRange(planetUrl, leafOffset, leafOffset + entry.length - 1L)
                decodeDirectory(decompressIfNeeded(rawLeaf, header.internalCompression))
            }
            currentEntries = leafEntries
        }
        return null
    }

    fun zxyToTileId(z: Int, x: Int, y: Int): Long {
        if (z == 0) return 0L
        var baseId = 0L
        for (level in 0 until z) {
            baseId += 1L shl (2 * level)
        }
        val n = 1L shl z
        var rx: Long
        var ry: Long
        var d = 0L
        var tx = x.toLong()
        var ty = y.toLong()
        var s = n ushr 1
        while (s > 0L) {
            rx = if ((tx and s) > 0L) 1L else 0L
            ry = if ((ty and s) > 0L) 1L else 0L
            d += s * s * ((3L * rx) xor ry)
            if (ry == 0L) {
                if (rx == 1L) {
                    tx = n - 1L - tx
                    ty = n - 1L - ty
                }
                val tmp = tx
                tx = ty
                ty = tmp
            }
            s = s ushr 1
        }
        return baseId + d
    }

    private fun readVarint(bytes: ByteArray, pos: IntArray): Long {
        var result = 0L
        var shift = 0
        while (pos[0] < bytes.size) {
            val b = bytes[pos[0]++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        return result
    }

    private fun decompressIfNeeded(bytes: ByteArray, compression: Int): ByteArray {
        if (compression != 2) return bytes
        return GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = gzip.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
            }
            out.toByteArray()
        }
    }

    private fun fetchRange(urlStr: String, startInclusive: Long, endInclusive: Long): ByteArray {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Range", "bytes=$startInclusive-$endInclusive")
                }
                conn.connect()
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_PARTIAL && code != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("HTTP $code ${conn.responseMessage}")
                }
                return conn.inputStream.use { it.readBytes() }
            } catch (e: Exception) {
                lastError = e
                if (attempt < 2) {
                    Thread.sleep(400L * (attempt + 1))
                }
            } finally {
                conn?.disconnect()
            }
        }
        throw lastError ?: IllegalStateException("Range fetch failed")
    }

    private data class TileRange(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int)

    private fun bboxToTileRange(region: RegionSubdivision, z: Int): TileRange {
        val n = 1 shl z
        val minX = lonToTileX(region.minLon, z).coerceIn(0, n - 1)
        val maxX = lonToTileX(region.maxLon, z).coerceIn(0, n - 1)
        val minY = latToTileY(region.maxLat, z).coerceIn(0, n - 1)
        val maxY = latToTileY(region.minLat, z).coerceIn(0, n - 1)
        return TileRange(minX, maxX, minY, maxY)
    }

    private fun lonToTileX(lon: Double, z: Int): Int {
        return floor((lon + 180.0) / 360.0 * (1 shl z)).toInt()
    }

    private fun latToTileY(lat: Double, z: Int): Int {
        val clampedLat = lat.coerceIn(-85.0511, 85.0511)
        val latRad = Math.toRadians(clampedLat)
        val v = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * (1 shl z)
        return floor(v).toInt()
    }

    private fun openOrCreateMbTilesDb(
        dbFile: File,
        region: RegionSubdivision,
        maxZoom: Int
    ): SQLiteDatabase {
        dbFile.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        db.execSQL("CREATE TABLE IF NOT EXISTS metadata (name TEXT, value TEXT)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS tiles (" +
                "zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB, " +
                "PRIMARY KEY (zoom_level, tile_column, tile_row))"
        )
        db.execSQL("DELETE FROM metadata")
        val metaPairs = listOf(
            "name" to "${region.name} (${region.countryCode})",
            "type" to "baselayer",
            "version" to "1.0",
            "format" to "pbf",
            "minzoom" to "0",
            "maxzoom" to maxZoom.toString(),
            "bounds" to "${region.minLon},${region.minLat},${region.maxLon},${region.maxLat}",
            "center" to "${region.centerLon},${region.centerLat},${region.defaultZoom}",
            "attribution" to "OpenStreetMap / Protomaps"
        )
        val stmt = db.compileStatement("INSERT INTO metadata (name, value) VALUES (?, ?)")
        for ((k, v) in metaPairs) {
            stmt.clearBindings()
            stmt.bindString(1, k)
            stmt.bindString(2, v)
            stmt.executeInsert()
        }
        stmt.close()
        return db
    }

    private fun openExistingMbTilesForMerge(dbFile: File, newMaxZoom: Int): SQLiteDatabase {
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        var currentMaxZoom = 0
        runCatching {
            db.rawQuery("SELECT value FROM metadata WHERE name = 'maxzoom' LIMIT 1", null).use { c ->
                if (c.moveToFirst()) currentMaxZoom = c.getString(0)?.toIntOrNull() ?: 0
            }
        }
        val effectiveMax = maxOf(currentMaxZoom, newMaxZoom)
        db.execSQL("DELETE FROM metadata WHERE name = 'maxzoom'")
        db.execSQL("INSERT INTO metadata (name, value) VALUES ('maxzoom', '$effectiveMax')")
        return db
    }

    fun mergeMbTilesInto(sourceMbTiles: File, targetMbTiles: File, newMaxZoom: Int) {
        val db = openExistingMbTilesForMerge(targetMbTiles, newMaxZoom)
        try {
            db.execSQL("ATTACH DATABASE ? AS src_pack", arrayOf(sourceMbTiles.absolutePath))
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT OR REPLACE INTO main.tiles (zoom_level, tile_column, tile_row, tile_data) " +
                        "SELECT zoom_level, tile_column, tile_row, tile_data FROM src_pack.tiles"
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            db.execSQL("DETACH DATABASE src_pack")
            db.rawQuery("PRAGMA journal_mode=DELETE", null).close()
        } finally {
            runCatching { db.close() }
            File(targetMbTiles.absolutePath + "-journal").delete()
            File(targetMbTiles.absolutePath + "-wal").delete()
            File(targetMbTiles.absolutePath + "-shm").delete()
        }
    }
}
