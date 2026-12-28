package com.trailnav.offline.data.maps

import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.trailnav.offline.data.db.OfflineMapPackEntity
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

data class MbTilesMetadata(
    val format: String = "pbf",
    val isRaster: Boolean = false,
    val minZoom: Int = 0,
    val maxZoom: Int = 14,
    val centerLat: Double? = null,
    val centerLon: Double? = null,
    val bounds: DoubleArray? = null // [minLon, minLat, maxLon, maxLat]
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MbTilesMetadata) return false
        return format == other.format &&
            isRaster == other.isRaster &&
            minZoom == other.minZoom &&
            maxZoom == other.maxZoom &&
            centerLat == other.centerLat &&
            centerLon == other.centerLon &&
            (bounds?.contentEquals(other.bounds) ?: (other.bounds == null))
    }

    override fun hashCode(): Int {
        var result = format.hashCode()
        result = 31 * result + isRaster.hashCode()
        result = 31 * result + minZoom
        result = 31 * result + maxZoom
        result = 31 * result + (centerLat?.hashCode() ?: 0)
        result = 31 * result + (centerLon?.hashCode() ?: 0)
        result = 31 * result + (bounds?.contentHashCode() ?: 0)
        return result
    }
}

data class RegisteredMbTilesPack(
    val packId: Long,
    val filePath: String,
    val metadata: MbTilesMetadata,
    val tileUrlTemplate: String
)

/**
 * Lightweight 100% offline loopback HTTP tile server that streams tiles simultaneously from
 * ALL active local .mbtiles SQLite databases to MapLibre Native on 127.0.0.1.
 *
 * Overlapping vector packs are seamlessly deduplicated so higher-detail packs win in shared
 * regions while preserving crisp overzooming on lower-zoom neighboring packs (with zero
 * boundary gaps along province/region borders).
 */
class MbTilesLocalServer {

    private data class OpenPack(
        val packId: Long,
        val filePath: String,
        val lastModified: Long,
        val fileSize: Long,
        val addedAtMillis: Long,
        val db: SQLiteDatabase,
        val metadata: MbTilesMetadata
    )

    private data class TileResult(
        val bytes: ByteArray,
        val format: String
    )

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: ExecutorService? = null
    private var workerExecutor: ExecutorService? = null

    private val lock = ReentrantReadWriteLock()
    private val openPacksById = LinkedHashMap<Long, OpenPack>()

    // Vector packs ordered highest-priority first (higher maxZoom, then newer)
    private var orderedVectorPacks: List<OpenPack> = emptyList()

    val port: Int
        get() = serverSocket?.localPort ?: -1

    fun ensureStarted(): Int {
        if (running.get() && serverSocket != null && !serverSocket!!.isClosed) {
            return port
        }
        synchronized(this) {
            if (running.get() && serverSocket != null && !serverSocket!!.isClosed) {
                return port
            }
            val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            running.set(true)
            acceptExecutor = Executors.newSingleThreadExecutor()
            workerExecutor = Executors.newFixedThreadPool(6)
            acceptExecutor?.execute { acceptLoop(socket) }
            Log.i(TAG, "MbTilesLocalServer listening on 127.0.0.1:${socket.localPort}")
            return socket.localPort
        }
    }

    /**
     * Synchronizes all active .mbtiles packs with the local HTTP server, keeping existing
     * open SQLite handles alive when unchanged and returning per-pack tile URL templates.
     */
    fun syncPacks(
        packs: List<OfflineMapPackEntity>,
        revision: Int = 0
    ): Map<Long, RegisteredMbTilesPack> {
        val mbtilesPacks = packs.filter {
            it.format.equals("MBTILES", ignoreCase = true) && File(it.localFilePath).exists()
        }
        val activePort = ensureStarted()

        // Fast-path check under read lock: avoid acquiring write lock when nothing changed
        val fastMatch = lock.read {
            if (openPacksById.size == mbtilesPacks.size &&
                mbtilesPacks.all { p ->
                    val existing = openPacksById[p.id]
                    val f = File(p.localFilePath)
                    existing != null &&
                        existing.db.isOpen &&
                        existing.filePath == p.localFilePath &&
                        existing.lastModified == f.lastModified() &&
                        existing.fileSize == f.length()
                }
            ) {
                buildRegistrationsLocked(activePort, revision)
            } else {
                null
            }
        }
        if (fastMatch != null) return fastMatch

        return lock.write {
            val desiredIds = mbtilesPacks.map { it.id }.toSet()

            // Close removed or stale packs
            val toRemove = openPacksById.values.filter { existing ->
                if (existing.packId !in desiredIds) return@filter true
                val desired = mbtilesPacks.firstOrNull { it.id == existing.packId } ?: return@filter true
                val f = File(desired.localFilePath)
                !existing.db.isOpen ||
                    existing.filePath != desired.localFilePath ||
                    existing.lastModified != f.lastModified() ||
                    existing.fileSize != f.length()
            }
            toRemove.forEach { old ->
                runCatching { old.db.close() }
                openPacksById.remove(old.packId)
            }

            // Open new or updated packs
            for (pack in mbtilesPacks) {
                if (openPacksById.containsKey(pack.id)) continue
                val file = File(pack.localFilePath)
                if (!file.exists()) continue
                try {
                    val db = SQLiteDatabase.openDatabase(
                        file.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                    )
                    val meta = readMetadata(db)
                    openPacksById[pack.id] = OpenPack(
                        packId = pack.id,
                        filePath = pack.localFilePath,
                        lastModified = file.lastModified(),
                        fileSize = file.length(),
                        addedAtMillis = pack.addedAtMillis,
                        db = db,
                        metadata = meta
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to open MBTiles pack ${pack.name}: ${e.message}")
                }
            }

            orderedVectorPacks = openPacksById.values
                .filter { !it.metadata.isRaster }
                .sortedWith(
                    compareByDescending<OpenPack> { it.metadata.maxZoom }
                        .thenByDescending { it.addedAtMillis }
                        .thenByDescending { it.packId }
                )

            buildRegistrationsLocked(activePort, revision)
        }
    }

    private fun buildRegistrationsLocked(
        activePort: Int,
        revision: Int
    ): Map<Long, RegisteredMbTilesPack> {
        val result = LinkedHashMap<Long, RegisteredMbTilesPack>(openPacksById.size)
        val querySuffix = if (revision > 0) "?v=$revision" else ""
        for (open in openPacksById.values) {
            val ext = if (open.metadata.isRaster) open.metadata.format else "pbf"
            val url = "http://127.0.0.1:$activePort/tiles/${open.packId}/{z}/{x}/{y}.$ext$querySuffix"
            result[open.packId] = RegisteredMbTilesPack(
                packId = open.packId,
                filePath = open.filePath,
                metadata = open.metadata,
                tileUrlTemplate = url
            )
        }
        return result
    }

    fun closePackByPath(filePath: String) {
        lock.write {
            val matching = openPacksById.values.filter { it.filePath == filePath }
            matching.forEach { pack ->
                runCatching { pack.db.close() }
                openPacksById.remove(pack.packId)
            }
            orderedVectorPacks = orderedVectorPacks.filter { it.filePath != filePath }
        }
    }

    fun closeAllDatabases() {
        lock.write {
            openPacksById.values.forEach { pack ->
                runCatching { pack.db.close() }
            }
            openPacksById.clear()
            orderedVectorPacks = emptyList()
        }
    }

    fun shutdown() {
        running.set(false)
        closeAllDatabases()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        acceptExecutor?.shutdownNow()
        workerExecutor?.shutdownNow()
        serverSocket = null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            try {
                val client = server.accept()
                try {
                    workerExecutor?.execute { handleClient(client) }
                } catch (_: Exception) {
                    runCatching { client.close() }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "Accept error: ${e.message}")
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.use { client ->
                client.soTimeout = 5000
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                val requestLine = reader.readLine() ?: return
                // Drain headers
                while (true) {
                    val line = reader.readLine()
                    if (line.isNullOrEmpty()) break
                }

                val parts = requestLine.split(" ")
                val path = parts.getOrNull(1)?.substringBefore("?") ?: "/"
                val output = client.getOutputStream()

                val tileResult = resolveRequestPath(path)
                if (tileResult == null) {
                    if (!PACK_TILE_PATH_REGEX.matches(path) && !LEGACY_TILE_PATH_REGEX.matches(path)) {
                        writeEmptyResponse(output, 404, "Not Found")
                    } else {
                        writeEmptyResponse(output, 204, "No Content")
                    }
                    return
                }

                val tileBytes = tileResult.bytes
                val isGzip = tileBytes.size >= 2 &&
                    tileBytes[0] == 0x1f.toByte() &&
                    tileBytes[1] == 0x8b.toByte()

                val contentType = when (tileResult.format.lowercase()) {
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    else -> "application/x-protobuf"
                }

                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(contentType).append("\r\n")
                    if (isGzip) {
                        append("Content-Encoding: gzip\r\n")
                    }
                    append("Content-Length: ").append(tileBytes.size).append("\r\n")
                    append("Cache-Control: no-cache\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(headers.toByteArray(Charsets.US_ASCII))
                output.write(tileBytes)
                output.flush()
            }
        } catch (_: IOException) {
            // Normal when MapLibre cancels an in-flight tile fetch during rapid panning/zoom/fly-to
        } catch (e: Throwable) {
            Log.w(TAG, "Tile client handler error: ${e.message}")
        }
    }

    private fun resolveRequestPath(path: String): TileResult? {
        val packMatch = PACK_TILE_PATH_REGEX.matchEntire(path)
        if (packMatch != null) {
            val packId = packMatch.groupValues[1].toLongOrNull() ?: return null
            val z = packMatch.groupValues[2].toIntOrNull() ?: return null
            val x = packMatch.groupValues[3].toIntOrNull() ?: return null
            val y = packMatch.groupValues[4].toIntOrNull() ?: return null
            return queryTileForPack(packId, z, x, y)
        }

        val legacyMatch = LEGACY_TILE_PATH_REGEX.matchEntire(path)
        if (legacyMatch != null) {
            val z = legacyMatch.groupValues[1].toIntOrNull() ?: return null
            val x = legacyMatch.groupValues[2].toIntOrNull() ?: return null
            val y = legacyMatch.groupValues[3].toIntOrNull() ?: return null
            return queryTileMergedFallback(z, x, y)
        }

        return null
    }

    private fun writeEmptyResponse(out: java.io.OutputStream, code: Int, reason: String) {
        val response = "HTTP/1.1 $code $reason\r\nCache-Control: no-cache\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        out.write(response.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun queryTileForPack(packId: Long, z: Int, x: Int, y: Int): TileResult? {
        return lock.read {
            val target = openPacksById[packId] ?: return@read null
            if (!target.db.isOpen) return@read null

            // For overlapping vector packs, suppress tiles completely superseded by a higher-priority pack
            // so shared border zones render cleanly once without double-drawing or ghost artifacts.
            if (!target.metadata.isRaster && isSupersededByHigherVectorPackLocked(target, z, x, y)) {
                return@read null
            }

            val bytes = queryTileRaw(target.db, z, x, y) ?: return@read null
            if (bytes.isEmpty()) return@read null
            TileResult(bytes = bytes, format = target.metadata.format)
        }
    }

    private fun queryTileMergedFallback(z: Int, x: Int, y: Int): TileResult? {
        return lock.read {
            for (pack in orderedVectorPacks) {
                if (!pack.db.isOpen) continue
                if (pack.metadata.bounds != null && !tileIntersectsBounds(z, x, y, pack.metadata.bounds)) {
                    continue
                }
                val bytes = queryTileRaw(pack.db, z, x, y)
                if (bytes != null && bytes.isNotEmpty()) {
                    return@read TileResult(bytes = bytes, format = pack.metadata.format)
                }
            }
            null
        }
    }

    private fun isSupersededByHigherVectorPackLocked(
        target: OpenPack,
        z: Int,
        x: Int,
        y: Int
    ): Boolean {
        for (higher in orderedVectorPacks) {
            if (higher.packId == target.packId) {
                // Reached target's own priority rank; remaining packs have lower priority
                return false
            }
            if (!higher.db.isOpen) continue
            if (z < higher.metadata.minZoom || z > higher.metadata.maxZoom) continue
            val hBounds = higher.metadata.bounds
            if (hBounds != null && !tileIntersectsBounds(z, x, y, hBounds)) continue

            if (!hasTile(higher.db, z, x, y)) continue

            // Below target's maxZoom (or when higher doesn't extend deeper), exact tile presence is full coverage.
            if (z < target.metadata.maxZoom || higher.metadata.maxZoom <= z) {
                return true
            }

            // At target's maxZoom, MapLibre will overzoom this tile into deeper zooms.
            // Only suppress it if the higher-priority pack covers all 4 corners at its own maxZoom,
            // ensuring zero blank strips along the exact border edge tile.
            val shift = higher.metadata.maxZoom - z
            if (shift in 1..10) {
                val higherMax = higher.metadata.maxZoom
                val minCx = x shl shift
                val maxCx = ((x + 1) shl shift) - 1
                val minCy = y shl shift
                val maxCy = ((y + 1) shl shift) - 1
                if (hasTile(higher.db, higherMax, minCx, minCy) &&
                    hasTile(higher.db, higherMax, maxCx, minCy) &&
                    hasTile(higher.db, higherMax, minCx, maxCy) &&
                    hasTile(higher.db, higherMax, maxCx, maxCy)
                ) {
                    return true
                }
            }
        }
        return false
    }

    private fun hasTile(db: SQLiteDatabase, z: Int, x: Int, y: Int): Boolean {
        val tmsY = (1 shl z) - 1 - y
        return try {
            db.rawQuery(
                "SELECT 1 FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
                arrayOf(z.toString(), x.toString(), tmsY.toString())
            ).use { cursor -> cursor.moveToFirst() }
        } catch (_: Exception) {
            false
        }
    }

    private fun queryTileRaw(db: SQLiteDatabase, z: Int, x: Int, y: Int): ByteArray? {
        val tmsY = (1 shl z) - 1 - y
        return try {
            db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
                arrayOf(z.toString(), x.toString(), tmsY.toString())
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getBlob(0) else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Tile query failed z=$z x=$x y=$y: ${e.message}")
            null
        }
    }

    companion object {
        private const val TAG = "MbTilesLocalServer"
        private val PACK_TILE_PATH_REGEX =
            Regex("^/tiles/(\\d+)/(\\d+)/(\\d+)/(\\d+)(?:\\.[a-zA-Z0-9]+)?$")
        private val LEGACY_TILE_PATH_REGEX =
            Regex("^/tiles/(\\d+)/(\\d+)/(\\d+)(?:\\.[a-zA-Z0-9]+)?$")

        internal fun tileIntersectsBounds(z: Int, x: Int, y: Int, bounds: DoubleArray): Boolean {
            if (bounds.size < 4) return true
            val n = (1 shl z).toDouble()
            val tileWest = x / n * 360.0 - 180.0
            val tileEast = (x + 1) / n * 360.0 - 180.0
            val tileNorth = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / n))))
            val tileSouth = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * (y + 1) / n))))
            val eps = 1e-5
            val west = bounds[0] - eps
            val south = bounds[1] - eps
            val east = bounds[2] + eps
            val north = bounds[3] + eps
            return tileEast >= west && tileWest <= east && tileNorth >= south && tileSouth <= north
        }

        fun inspectMetadata(filePath: String): MbTilesMetadata {
            return try {
                SQLiteDatabase.openDatabase(
                    filePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                ).use { db -> readMetadata(db) }
            } catch (_: Exception) {
                MbTilesMetadata()
            }
        }

        private fun readMetadata(db: SQLiteDatabase): MbTilesMetadata {
            val map = mutableMapOf<String, String>()
            try {
                db.rawQuery("SELECT name, value FROM metadata", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0)?.lowercase() ?: continue
                        val value = cursor.getString(1) ?: continue
                        map[name] = value
                    }
                }
            } catch (_: Exception) {
            }

            val format = map["format"]?.lowercase() ?: "pbf"
            val isRaster = format in setOf("png", "jpg", "jpeg", "webp")
            val minZoom = map["minzoom"]?.toIntOrNull() ?: 0
            val maxZoom = map["maxzoom"]?.toIntOrNull() ?: 14
            var centerLon: Double? = null
            var centerLat: Double? = null
            map["center"]?.split(",")?.let { parts ->
                if (parts.size >= 2) {
                    centerLon = parts[0].trim().toDoubleOrNull()
                    centerLat = parts[1].trim().toDoubleOrNull()
                }
            }
            val bounds = map["bounds"]?.split(",")?.let { parts ->
                if (parts.size >= 4) {
                    val w = parts[0].trim().toDoubleOrNull()
                    val s = parts[1].trim().toDoubleOrNull()
                    val e = parts[2].trim().toDoubleOrNull()
                    val n = parts[3].trim().toDoubleOrNull()
                    if (w != null && s != null && e != null && n != null &&
                        w.isFinite() && s.isFinite() && e.isFinite() && n.isFinite() &&
                        w < e && s < n
                    ) {
                        doubleArrayOf(
                            w.coerceIn(-180.0, 180.0),
                            s.coerceIn(-85.0511, 85.0511),
                            e.coerceIn(-180.0, 180.0),
                            n.coerceIn(-85.0511, 85.0511)
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
            return MbTilesMetadata(
                format = format,
                isRaster = isRaster,
                minZoom = minZoom,
                maxZoom = maxZoom,
                centerLat = centerLat,
                centerLon = centerLon,
                bounds = bounds
            )
        }
    }
}
