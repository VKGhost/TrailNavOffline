package com.trailnav.offline.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorHex: String = "#76FF03",
    val visible: Boolean = true,
    val isRecording: Boolean = false,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val endedAtMillis: Long? = null,
    val distanceMeters: Double = 0.0,
    val sourceUri: String? = null
)

@Entity(
    tableName = "track_points",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId")]
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val speedMps: Float?,
    val accuracyMeters: Float?,
    val timestampMillis: Long
)

@Entity(tableName = "waypoints")
data class WaypointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String, // e.g., "Camp", "Hazard", "Fuel", "Trailhead", "Water", "Destination", "Custom"
    val description: String = "",
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double? = null,
    val visible: Boolean = true,
    val sortOrder: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "offline_map_packs")
data class OfflineMapPackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val format: String, // "PMTILES" or "MBTILES"
    val localFilePath: String,
    val sourceUri: String? = null,
    val sizeBytes: Long = 0L,
    val minZoom: Int = 0,
    val maxZoom: Int = 15,
    val centerLat: Double? = null,
    val centerLon: Double? = null,
    val isActive: Boolean = false,
    val addedAtMillis: Long = System.currentTimeMillis()
)
