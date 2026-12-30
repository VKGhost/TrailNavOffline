package com.trailnav.offline.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class TrackWithPoints(
    val track: TrackEntity,
    val points: List<TrackPointEntity>
)

@Dao
interface TrailDao {
    // Tracks
    @Query("SELECT * FROM tracks ORDER BY startedAtMillis DESC")
    fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isRecording = 1 LIMIT 1")
    suspend fun getActiveRecordingTrack(): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getTrackById(trackId: Long): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(track: TrackEntity): Long

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Query("UPDATE tracks SET visible = :visible WHERE id = :trackId")
    suspend fun setTrackVisibility(trackId: Long, visible: Boolean)

    @Query("UPDATE tracks SET colorHex = :colorHex WHERE id = :trackId")
    suspend fun setTrackColor(trackId: Long, colorHex: String)

    @Query("UPDATE tracks SET isRecording = 0, endedAtMillis = :endedAt WHERE isRecording = 1")
    suspend fun finishActiveRecordings(endedAt: Long)

    @Query("UPDATE tracks SET distanceMeters = :distanceMeters WHERE id = :trackId")
    suspend fun updateTrackDistance(trackId: Long, distanceMeters: Double)

    @Delete
    suspend fun deleteTrack(track: TrackEntity)

    // Track points
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrackPoint(point: TrackPointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrackPoints(points: List<TrackPointEntity>)

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY timestampMillis ASC, id ASC")
    suspend fun getPointsForTrack(trackId: Long): List<TrackPointEntity>

    @Query("SELECT * FROM track_points ORDER BY trackId ASC, timestampMillis ASC, id ASC")
    fun observeAllTrackPoints(): Flow<List<TrackPointEntity>>

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY timestampMillis DESC, id DESC LIMIT 1")
    suspend fun getLastPointForTrack(trackId: Long): TrackPointEntity?

    // Waypoints
    @Query("SELECT * FROM waypoints ORDER BY sortOrder ASC, createdAtMillis ASC")
    fun observeWaypoints(): Flow<List<WaypointEntity>>

    @Query("SELECT * FROM waypoints ORDER BY sortOrder ASC, createdAtMillis ASC")
    suspend fun getWaypointsSnapshot(): List<WaypointEntity>

    @Query("SELECT MAX(sortOrder) FROM waypoints")
    suspend fun getMaxWaypointSortOrder(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWaypoint(waypoint: WaypointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWaypoints(waypoints: List<WaypointEntity>)

    @Update
    suspend fun updateWaypoint(waypoint: WaypointEntity)

    @Query("UPDATE waypoints SET visible = :visible WHERE id = :waypointId")
    suspend fun setWaypointVisibility(waypointId: Long, visible: Boolean)

    @Query("UPDATE waypoints SET sortOrder = :sortOrder WHERE id = :waypointId")
    suspend fun updateWaypointSortOrder(waypointId: Long, sortOrder: Int)

    @Delete
    suspend fun deleteWaypoint(waypoint: WaypointEntity)

    @Query("DELETE FROM waypoints")
    suspend fun deleteAllWaypoints()

    // Offline Map Packs
    @Query("SELECT * FROM offline_map_packs ORDER BY addedAtMillis DESC")
    fun observeMapPacks(): Flow<List<OfflineMapPackEntity>>

    @Query("SELECT * FROM offline_map_packs ORDER BY addedAtMillis DESC")
    suspend fun getAllMapPacksSnapshot(): List<OfflineMapPackEntity>

    @Query("SELECT * FROM offline_map_packs WHERE isActive = 1 ORDER BY addedAtMillis ASC")
    fun observeActiveMapPacks(): Flow<List<OfflineMapPackEntity>>

    @Query("SELECT * FROM offline_map_packs WHERE isActive = 1 LIMIT 1")
    fun observeActiveMapPack(): Flow<OfflineMapPackEntity?>

    @Query("SELECT * FROM offline_map_packs WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveMapPackSnapshot(): OfflineMapPackEntity?

    @Query("SELECT * FROM offline_map_packs WHERE localFilePath = :path LIMIT 1")
    suspend fun findMapPackByPath(path: String): OfflineMapPackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMapPack(pack: OfflineMapPackEntity): Long

    @Query("UPDATE offline_map_packs SET isActive = 0")
    suspend fun clearActiveMapPack()

    @Query("UPDATE offline_map_packs SET isActive = 1")
    suspend fun markAllMapPacksActive()

    @Query("UPDATE offline_map_packs SET isActive = 1 WHERE id = :packId")
    suspend fun markMapPackActive(packId: Long)

    @Transaction
    suspend fun setActiveMapPack(packId: Long) {
        clearActiveMapPack()
        markMapPackActive(packId)
    }

    @Delete
    suspend fun deleteMapPack(pack: OfflineMapPackEntity)
}
