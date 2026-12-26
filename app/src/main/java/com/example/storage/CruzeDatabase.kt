package com.example.storage

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "tracks",
    indices = [Index(value = ["filePath"], unique = true)]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val folderName: String,
    val filePath: String,
    val contentUri: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val sourceType: String,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val lastPlayedAtMs: Long = 0L,
    val isCorrupted: Boolean = false,
    val corruptedReason: String? = null
)

@Entity(tableName = "quarantine_files")
data class QuarantineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalPath: String,
    val quarantinePath: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val quarantinedAtMs: Long,
    val classification: String,
    val reason: String
)

@Entity(tableName = "app_metadata")
data class AppMetadataEntity(
    @PrimaryKey val packageName: String,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val launchCount: Int = 0
)

@Entity(tableName = "fuel_trips")
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationMs: Long,
    val distanceKm: Float,
    val fuelLiters: Float,
    val avgConsumptionKmPerL: Float?,
    val avgSpeedKmh: Float?,
    val maxSpeedKmh: Float,
    val wasAutoSaved: Boolean = false
)

@Entity(tableName = "fuel_accumulator_state")
data class FuelAccumulatorEntity(
    @PrimaryKey val id: Int = 1,
    val overallDistanceKm: Float = 0f,
    val overallFuelLiters: Float = 0f,
    val currentTripStartedAtMs: Long = 0L,
    val currentTripActiveMs: Long = 0L,
    val currentTripDistanceKm: Float = 0f,
    val currentTripFuelLiters: Float = 0f,
    val currentTripMaxSpeedKmh: Float = 0f,
    val isTripActive: Boolean = false,
    val lastSampleAtMs: Long = 0L
)

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksOnce(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<TrackEntity>)

    @Query("DELETE FROM tracks WHERE filePath IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("UPDATE tracks SET isFavorite = :favorite WHERE id = :trackId")
    suspend fun setFavorite(trackId: Long, favorite: Boolean)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAtMs = :playedAtMs WHERE id = :trackId")
    suspend fun recordPlay(trackId: Long, playedAtMs: Long)

    @Query("UPDATE tracks SET isCorrupted = 1, corruptedReason = :reason WHERE id = :trackId")
    suspend fun markCorrupted(trackId: Long, reason: String)
}

@Dao
interface QuarantineDao {
    @Query("SELECT * FROM quarantine_files ORDER BY quarantinedAtMs DESC")
    fun observeAll(): Flow<List<QuarantineEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: QuarantineEntity): Long

    @Query("DELETE FROM quarantine_files WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM quarantine_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): QuarantineEntity?
}

@Dao
interface AppMetadataDao {
    @Query("SELECT * FROM app_metadata")
    fun observeAll(): Flow<List<AppMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppMetadataEntity)

    @Query("SELECT * FROM app_metadata WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): AppMetadataEntity?
}

@Dao
interface FuelTripDao {
    @Query("SELECT * FROM fuel_trips ORDER BY endedAtMs DESC")
    fun observeTrips(): Flow<List<TripEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripEntity): Long

    @Query("DELETE FROM fuel_trips WHERE id = :id")
    suspend fun deleteTripById(id: Long)

    @Query("DELETE FROM fuel_trips")
    suspend fun deleteAllTrips()

    @Query("SELECT * FROM fuel_accumulator_state WHERE id = 1 LIMIT 1")
    fun observeAccumulator(): Flow<FuelAccumulatorEntity?>

    @Query("SELECT * FROM fuel_accumulator_state WHERE id = 1 LIMIT 1")
    suspend fun getAccumulatorOnce(): FuelAccumulatorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccumulator(state: FuelAccumulatorEntity)
}

@Database(
    entities = [
        TrackEntity::class,
        QuarantineEntity::class,
        AppMetadataEntity::class,
        TripEntity::class,
        FuelAccumulatorEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CruzeDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun quarantineDao(): QuarantineDao
    abstract fun appMetadataDao(): AppMetadataDao
    abstract fun fuelTripDao(): FuelTripDao
}
