package com.trailnav.offline.data.maps

import android.database.sqlite.SQLiteDatabase
import android.util.Log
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

data class MbTilesMetadata(
    val format: String = "pbf",
    val isRaster: Boolean = false,
    val minZoom: Int = 0,
    val maxZoom: Int = 14,
    val centerLat: Double? = null,
    val centerLon: Double? = null
)

/**
 * Lightweight 100% offline loopback HTTP tile server that streams tiles directly from
 * a local .mbtiles SQLite database to MapLibre Native on 127.0.0.1.
 */
class MbTilesLocalServer {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: ExecutorService? = null
    private var workerExecutor: ExecutorService? = null

    @Volatile
    private var currentDb: SQLiteDatabase? = null

    @Volatile
    private var currentFilePath: String? = null

    @Volatile
    var currentMetadata: MbTilesMetadata = MbTilesMetadata()
        private set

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
            workerExecutor = Executors.newFixedThreadPool(4)
            acceptExecutor?.execute { acceptLoop(socket) }
            Log.i(TAG, "MbTilesLocalServer listening on 127.0.0.1:${socket.localPort}")
            return socket.localPort
        }
    }

    @Synchronized
    fun openMbTiles(filePath: String, forceReopen: Boolean = false): MbTilesMetadata {
        if (!forceReopen && currentFilePath == filePath && currentDb?.isOpen == true) {
            return currentMetadata
        }
        closeDatabase()
        val file = File(filePath)
        if (!file.exists()) {
            throw IllegalArgumentException("MBTiles file does not exist: $filePath")
        }
        val db = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        currentDb = db
        currentFilePath = filePath
        currentMetadata = readMetadata(db)
        ensureStarted()
        return currentMetadata
    }

    fun getTileUrlTemplate(): String {
        val activePort = ensureStarted()
        val ext = if (currentMetadata.isRaster) currentMetadata.format else "pbf"
        return "http://127.0.0.1:$activePort/tiles/{z}/{x}/{y}.$ext"
    }

    @Synchronized
    fun closeDatabase() {
        try {
            currentDb?.close()
        } catch (_: Exception) {
        }
        currentDb = null
        currentFilePath = null
    }

    fun shutdown() {
        running.set(false)
        closeDatabase()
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

                val match = TILE_PATH_REGEX.matchEntire(path)
                if (match == null) {
                    writeEmptyResponse(output, 404, "Not Found")
                    return
                }

                val z = match.groupValues[1].toIntOrNull()
                val x = match.groupValues[2].toIntOrNull()
                val y = match.groupValues[3].toIntOrNull()
                if (z == null || x == null || y == null) {
                    writeEmptyResponse(output, 400, "Bad Request")
                    return
                }

                val tileBytes = queryTile(z, x, y)
                if (tileBytes == null || tileBytes.isEmpty()) {
                    writeEmptyResponse(output, 204, "No Content")
                    return
                }

                val isGzip = tileBytes.size >= 2 &&
                    tileBytes[0] == 0x1f.toByte() &&
                    tileBytes[1] == 0x8b.toByte()

                val contentType = when (currentMetadata.format.lowercase()) {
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
                    append("Cache-Control: max-age=86400\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(headers.toByteArray(Charsets.US_ASCII))
                output.write(tileBytes)
                output.flush()
            }
        } catch (_: IOException) {
            // Normal when MapLibre cancels an in-flight tile fetch during rapid panning/zoom/fly-to (Broken pipe / ECONNRESET)
        } catch (e: Throwable) {
            Log.w(TAG, "Tile client handler error: ${e.message}")
        }
    }

    private fun writeEmptyResponse(out: java.io.OutputStream, code: Int, reason: String) {
        val response = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        out.write(response.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun queryTile(z: Int, x: Int, y: Int): ByteArray? {
        val db = currentDb ?: return null
        if (!db.isOpen) return null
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
        private val TILE_PATH_REGEX = Regex("^/tiles/(\\d+)/(\\d+)/(\\d+)(?:\\.[a-zA-Z0-9]+)?$")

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
            return MbTilesMetadata(
                format = format,
                isRaster = isRaster,
                minZoom = minZoom,
                maxZoom = maxZoom,
                centerLat = centerLat,
                centerLon = centerLon
            )
        }
    }
}
