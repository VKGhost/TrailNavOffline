package com.trailnav.offline.data.maps

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.trailnav.offline.data.db.OfflineMapPackEntity
import com.trailnav.offline.data.model.DownloadStatus
import com.trailnav.offline.data.model.PackDownloadState
import com.trailnav.offline.data.model.RegionDetailLevel
import com.trailnav.offline.data.model.RegionSubdivision
import com.trailnav.offline.data.model.RegionalPackItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ScannedSafFiles(
    val mapFiles: List<DocumentFile>,
    val gpxFiles: List<DocumentFile>
)

/**
 * Manages local offline map files (.pmtiles / .mbtiles) stored in app-external storage,
 * SAF microSD card folder scanning/importing, and HTTP/HTTPS resumable pack downloads.
 */
class OfflineMapManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloads = MutableStateFlow<Map<String, PackDownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, PackDownloadState>> = _downloads.asStateFlow()

    val mapsDirectory: File
        get() {
            val base = context.getExternalFilesDir("maps") ?: File(context.filesDir, "maps")
            if (!base.exists()) base.mkdirs()
            return base
        }

    val gpxExportsDirectory: File
        get() {
            val base = context.getExternalFilesDir("gpx") ?: File(context.filesDir, "gpx")
            if (!base.exists()) base.mkdirs()
            return base
        }

    fun scanSafTree(treeUri: Uri): ScannedSafFiles {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return ScannedSafFiles(emptyList(), emptyList())
        val mapFiles = mutableListOf<DocumentFile>()
        val gpxFiles = mutableListOf<DocumentFile>()

        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 3) return
            dir.listFiles().forEach { entry ->
                if (entry.isDirectory) {
                    walk(entry, depth + 1)
                } else if (entry.isFile) {
                    val name = entry.name?.lowercase(Locale.US).orEmpty()
                    when {
                        name.endsWith(".pmtiles") || name.endsWith(".mbtiles") -> mapFiles.add(entry)
                        name.endsWith(".gpx") -> gpxFiles.add(entry)
                    }
                }
            }
        }
        walk(root, 0)
        return ScannedSafFiles(mapFiles = mapFiles, gpxFiles = gpxFiles)
    }

    /**
     * Copies a SAF document (.mbtiles or .pmtiles) from microSD/external storage into
     * app-external storage so SQLite & MapLibre can perform fast random-access reads offline.
     */
    suspend fun importMapFromUri(uri: Uri, displayNameOverride: String? = null): OfflineMapPackEntity =
        withContext(Dispatchers.IO) {
            val rawName = displayNameOverride ?: resolveDisplayName(uri) ?: "offline_map_${System.currentTimeMillis()}.pmtiles"
            val sanitizedName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val format = when {
                sanitizedName.lowercase(Locale.US).endsWith(".mbtiles") -> "MBTILES"
                sanitizedName.lowercase(Locale.US).endsWith(".pmtiles") -> "PMTILES"
                else -> throw IllegalArgumentException("Unsupported map file: $rawName (expected .mbtiles or .pmtiles)")
            }

            val destFile = File(mapsDirectory, sanitizedName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IllegalStateException("Unable to open selected map file")

            buildPackEntity(destFile, format, uri.toString(), rawName)
        }

    fun startOrResumeDownload(
        pack: RegionalPackItem,
        onCompleted: suspend (OfflineMapPackEntity) -> Unit
    ) {
        if (activeJobs[pack.id]?.isActive == true) return

        val job = scope.launch {
            val ext = if (pack.format.equals("MBTILES", ignoreCase = true)) "mbtiles" else "pmtiles"
            val safeBase = pack.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val finalFile = File(mapsDirectory, "$safeBase.$ext")
            val partFile = File(mapsDirectory, "$safeBase.$ext.part")

            var existingBytes = if (partFile.exists()) partFile.length() else 0L
            updateDownloadState(
                pack.id,
                PackDownloadState(
                    packId = pack.id,
                    status = DownloadStatus.DOWNLOADING,
                    bytesDownloaded = existingBytes,
                    totalBytes = -1L
                )
            )

            var conn: HttpURLConnection? = null
            try {
                val url = URL(pack.url)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "TrailNavOffline/1.0")
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                }
                conn.connect()

                val code = conn.responseCode
                val isResuming = code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IllegalStateException("HTTP $code ${conn.responseMessage}")
                }
                if (!isResuming) {
                    existingBytes = 0L
                }

                val contentLength = conn.contentLengthLong
                val totalBytes = if (contentLength > 0L) existingBytes + contentLength else -1L
                var downloaded = existingBytes

                updateDownloadState(
                    pack.id,
                    PackDownloadState(
                        packId = pack.id,
                        status = DownloadStatus.DOWNLOADING,
                        bytesDownloaded = downloaded,
                        totalBytes = totalBytes
                    )
                )

                conn.inputStream.use { input ->
                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (isResuming) {
                            raf.seek(existingBytes)
                        } else {
                            raf.setLength(0L)
                        }
                        val buffer = ByteArray(64 * 1024)
                        var lastUiUpdate = System.currentTimeMillis()
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate >= 250L) {
                                lastUiUpdate = now
                                updateDownloadState(
                                    pack.id,
                                    PackDownloadState(
                                        packId = pack.id,
                                        status = DownloadStatus.DOWNLOADING,
                                        bytesDownloaded = downloaded,
                                        totalBytes = totalBytes
                                    )
                                )
                            }
                        }
                    }
                }

                if (!isActive) {
                    updateDownloadState(
                        pack.id,
                        PackDownloadState(
                            packId = pack.id,
                            status = DownloadStatus.PAUSED,
                            bytesDownloaded = partFile.length(),
                            totalBytes = totalBytes
                        )
                    )
                    return@launch
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                val entity = buildPackEntity(
                    file = finalFile,
                    format = pack.format.uppercase(Locale.US),
                    sourceUri = pack.url,
                    displayName = pack.name,
                    fallbackCenterLat = pack.centerLat,
                    fallbackCenterLon = pack.centerLon
                )
                onCompleted(entity)

                updateDownloadState(
                    pack.id,
                    PackDownloadState(
                        packId = pack.id,
                        status = DownloadStatus.COMPLETED,
                        bytesDownloaded = finalFile.length(),
                        totalBytes = finalFile.length()
                    )
                )
            } catch (_: CancellationException) {
                updateDownloadState(
                    pack.id,
                    PackDownloadState(
                        packId = pack.id,
                        status = DownloadStatus.PAUSED,
                        bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = _downloads.value[pack.id]?.totalBytes ?: -1L
                    )
                )
            } catch (e: Exception) {
                updateDownloadState(
                    pack.id,
                    PackDownloadState(
                        packId = pack.id,
                        status = DownloadStatus.ERROR,
                        bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = _downloads.value[pack.id]?.totalBytes ?: -1L,
                        errorMessage = e.message ?: "Download failed"
                    )
                )
            } finally {
                conn?.disconnect()
                activeJobs.remove(pack.id)
            }
        }
        activeJobs[pack.id] = job
    }

    fun startOrResumeRegionExtract(
        region: RegionSubdivision,
        detailLevel: RegionDetailLevel,
        onCompleted: suspend (OfflineMapPackEntity) -> Unit
    ) {
        if (activeJobs[region.id]?.isActive == true) return

        val job = scope.launch {
            val safeBase = region.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val finalFile = File(mapsDirectory, "${safeBase}_z${detailLevel.targetMaxZoom}.mbtiles")
            val partFile = File(mapsDirectory, "${safeBase}_z${detailLevel.targetMaxZoom}.mbtiles.part")

            updateDownloadState(
                region.id,
                PackDownloadState(
                    packId = region.id,
                    status = DownloadStatus.DOWNLOADING,
                    bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                    totalBytes = -1L,
                    detailLabel = "Indexing ${region.name} tiles from Protomaps OSM..."
                )
            )

            try {
                val result = PmTilesRegionExtractor.extractRegionToMbTiles(
                    region = region,
                    requestedMaxZoom = detailLevel.targetMaxZoom,
                    partDbFile = partFile,
                    finalDbFile = finalFile
                ) { progress ->
                    val frac = (progress.tilesDone.toFloat() / progress.tilesTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    updateDownloadState(
                        region.id,
                        PackDownloadState(
                            packId = region.id,
                            status = DownloadStatus.DOWNLOADING,
                            bytesDownloaded = progress.bytesDownloaded,
                            totalBytes = progress.totalBytes,
                            progressOverride = frac,
                            detailLabel = "Zoom z${progress.currentZoom}/z${progress.effectiveMaxZoom} • ${progress.tilesDone}/${progress.tilesTotal} tiles"
                        )
                    )
                }

                val entity = buildPackEntity(
                    file = result.outputFile,
                    format = "MBTILES",
                    sourceUri = "protomaps://${region.id}",
                    displayName = "${region.name} (${region.countryCode}) z0-${result.effectiveMaxZoom}",
                    fallbackCenterLat = region.centerLat,
                    fallbackCenterLon = region.centerLon
                )
                onCompleted(entity)

                updateDownloadState(
                    region.id,
                    PackDownloadState(
                        packId = region.id,
                        status = DownloadStatus.COMPLETED,
                        bytesDownloaded = result.outputFile.length(),
                        totalBytes = result.outputFile.length(),
                        detailLabel = "${result.tileCount} tiles • z0-z${result.effectiveMaxZoom}"
                    )
                )
            } catch (_: CancellationException) {
                updateDownloadState(
                    region.id,
                    PackDownloadState(
                        packId = region.id,
                        status = DownloadStatus.PAUSED,
                        bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = _downloads.value[region.id]?.totalBytes ?: -1L,
                        detailLabel = _downloads.value[region.id]?.detailLabel
                    )
                )
            } catch (e: Exception) {
                updateDownloadState(
                    region.id,
                    PackDownloadState(
                        packId = region.id,
                        status = DownloadStatus.ERROR,
                        bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = _downloads.value[region.id]?.totalBytes ?: -1L,
                        detailLabel = _downloads.value[region.id]?.detailLabel,
                        errorMessage = e.message ?: "Region download failed"
                    )
                )
            } finally {
                activeJobs.remove(region.id)
            }
        }
        activeJobs[region.id] = job
    }

    fun startOrResumeTrailDetailExtract(
        packId: String,
        label: String,
        centerLat: Double,
        centerLon: Double,
        radiusKm: Double,
        mergeTargetPack: OfflineMapPackEntity?,
        onBeforeMerge: () -> Unit,
        onCompleted: suspend (OfflineMapPackEntity, Boolean) -> Unit
    ) {
        if (activeJobs[packId]?.isActive == true) return

        val job = scope.launch {
            val region = PmTilesRegionExtractor.buildRadiusRegion(
                id = packId,
                name = label,
                centerLat = centerLat,
                centerLon = centerLon,
                radiusKm = radiusKm
            )
            val willMerge = mergeTargetPack != null &&
                mergeTargetPack.format.equals("MBTILES", ignoreCase = true) &&
                File(mergeTargetPack.localFilePath).exists()
            val minZoom = if (willMerge) (mergeTargetPack!!.maxZoom + 1).coerceIn(12, 14) else 0
            val requestedMaxZoom = 14

            val safeBase = packId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val partFile = File(mapsDirectory, "${safeBase}_z14.mbtiles.part")
            val finalFile = File(mapsDirectory, "${safeBase}_z14.mbtiles")

            updateDownloadState(
                packId,
                PackDownloadState(
                    packId = packId,
                    status = DownloadStatus.DOWNLOADING,
                    bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                    totalBytes = -1L,
                    detailLabel = "Indexing z$minZoom-z$requestedMaxZoom trails around $label..."
                )
            )

            try {
                val result = PmTilesRegionExtractor.extractRegionToMbTiles(
                    region = region,
                    requestedMaxZoom = requestedMaxZoom,
                    partDbFile = partFile,
                    finalDbFile = finalFile,
                    minZoom = minZoom
                ) { progress ->
                    val frac = (progress.tilesDone.toFloat() / progress.tilesTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    updateDownloadState(
                        packId,
                        PackDownloadState(
                            packId = packId,
                            status = DownloadStatus.DOWNLOADING,
                            bytesDownloaded = progress.bytesDownloaded,
                            totalBytes = progress.totalBytes,
                            progressOverride = frac,
                            detailLabel = "Zoom z${progress.currentZoom}/z${progress.effectiveMaxZoom} • ${progress.tilesDone}/${progress.tilesTotal} trail tiles"
                        )
                    )
                }

                if (willMerge && mergeTargetPack != null) {
                    updateDownloadState(
                        packId,
                        PackDownloadState(
                            packId = packId,
                            status = DownloadStatus.DOWNLOADING,
                            bytesDownloaded = result.outputFile.length(),
                            totalBytes = result.outputFile.length(),
                            detailLabel = "Merging z$minZoom-z${result.effectiveMaxZoom} trails into ${mergeTargetPack.name}..."
                        )
                    )
                    onBeforeMerge()
                    val targetFile = File(mergeTargetPack.localFilePath)
                    PmTilesRegionExtractor.mergeMbTilesInto(
                        sourceMbTiles = result.outputFile,
                        targetMbTiles = targetFile,
                        newMaxZoom = result.effectiveMaxZoom
                    )
                    result.outputFile.delete()

                    val updatedEntity = mergeTargetPack.copy(
                        sizeBytes = targetFile.length(),
                        maxZoom = maxOf(mergeTargetPack.maxZoom, result.effectiveMaxZoom)
                    )
                    onCompleted(updatedEntity, true)

                    updateDownloadState(
                        packId,
                        PackDownloadState(
                            packId = packId,
                            status = DownloadStatus.COMPLETED,
                            bytesDownloaded = targetFile.length(),
                            totalBytes = targetFile.length(),
                            detailLabel = "Merged ${result.tileCount} z$minZoom-z${result.effectiveMaxZoom} trail tiles"
                        )
                    )
                } else {
                    val entity = buildPackEntity(
                        file = result.outputFile,
                        format = "MBTILES",
                        sourceUri = "protomaps://trail/$packId",
                        displayName = "$label Trails (z0-${result.effectiveMaxZoom})",
                        fallbackCenterLat = centerLat,
                        fallbackCenterLon = centerLon
                    )
                    onCompleted(entity, false)

                    updateDownloadState(
                        packId,
                        PackDownloadState(
                            packId = packId,
                            status = DownloadStatus.COMPLETED,
                            bytesDownloaded = result.outputFile.length(),
                            totalBytes = result.outputFile.length(),
                            detailLabel = "${result.tileCount} tiles • z0-z${result.effectiveMaxZoom}"
                        )
                    )
                }
            } catch (_: CancellationException) {
                updateDownloadState(
                    packId,
                    PackDownloadState(
                        packId = packId,
                        status = DownloadStatus.PAUSED,
                        bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = _downloads.value[packId]?.totalBytes ?: -1L,
                        detailLabel = _downloads.value[packId]?.detailLabel
                    )
                )
            } catch (e: Exception) {
                updateDownloadState(
                    packId,
                    PackDownloadState(
                        packId = packId,
                        status = DownloadStatus.ERROR,
                        bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = _downloads.value[packId]?.totalBytes ?: -1L,
                        detailLabel = _downloads.value[packId]?.detailLabel,
                        errorMessage = e.message ?: "Trail detail download failed"
                    )
                )
            } finally {
                activeJobs.remove(packId)
            }
        }
        activeJobs[packId] = job
    }

    fun pauseDownload(packId: String) {
        activeJobs[packId]?.cancel()
    }

    fun cancelRegionExtract(regionId: String) {
        activeJobs[regionId]?.cancel()
        val safeBase = regionId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        mapsDirectory.listFiles()?.forEach { file ->
            if (file.name.startsWith("${safeBase}_") && file.name.contains(".part")) {
                file.delete()
            }
        }
        _downloads.update { it - regionId }
    }

    fun cancelAndDeletePartial(packId: String, format: String) {
        activeJobs[packId]?.cancel()
        val ext = if (format.equals("MBTILES", ignoreCase = true)) "mbtiles" else "pmtiles"
        val safeBase = packId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        File(mapsDirectory, "$safeBase.$ext.part").delete()
        _downloads.update { it - packId }
    }

    private fun buildPackEntity(
        file: File,
        format: String,
        sourceUri: String?,
        displayName: String,
        fallbackCenterLat: Double? = null,
        fallbackCenterLon: Double? = null
    ): OfflineMapPackEntity {
        val meta = if (format == "MBTILES") {
            MbTilesLocalServer.inspectMetadata(file.absolutePath)
        } else {
            null
        }
        return OfflineMapPackEntity(
            name = displayName.substringBeforeLast("."),
            format = format,
            localFilePath = file.absolutePath,
            sourceUri = sourceUri,
            sizeBytes = file.length(),
            minZoom = meta?.minZoom ?: 0,
            maxZoom = meta?.maxZoom ?: 15,
            centerLat = meta?.centerLat ?: fallbackCenterLat,
            centerLon = meta?.centerLon ?: fallbackCenterLon,
            isActive = false
        )
    }

    private fun updateDownloadState(packId: String, state: PackDownloadState) {
        _downloads.update { current -> current + (packId to state) }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }
}
