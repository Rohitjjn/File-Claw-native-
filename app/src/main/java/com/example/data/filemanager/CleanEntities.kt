package com.example.data.filemanager

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "clean_scan_stage_cache")
data class CleanScanStageCacheEntity(
    @PrimaryKey
    val categoryName: String,
    val payloadJson: String,
    val itemCount: Int,
    val totalBytes: Long,
    val updatedAtMs: Long,
    val mediaStoreGeneration: Long
)

@Entity(tableName = "clean_ignore_paths")
data class CleanIgnorePathEntity(
    @PrimaryKey
    val path: String,
    val categoryName: String,
    val ignoredAtMs: Long
)

@Entity(tableName = "duplicate_hash_cache")
data class DuplicateHashCacheEntity(
    @PrimaryKey
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val quickHash: String,
    val sha256: String,
    val updatedAtMs: Long
)

@Entity(tableName = "clean_meta")
data class CleanMetaEntity(
    @PrimaryKey
    val metaKey: String,
    val valueText: String,
    val updatedAtMs: Long
)

@Dao
interface CleanDao {
    @Query("SELECT * FROM clean_scan_stage_cache")
    suspend fun getAllStageCaches(): List<CleanScanStageCacheEntity>

    @Query("SELECT * FROM clean_scan_stage_cache WHERE categoryName = :categoryName LIMIT 1")
    suspend fun getStageCache(categoryName: String): CleanScanStageCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStageCache(entity: CleanScanStageCacheEntity)

    @Query("DELETE FROM clean_scan_stage_cache")
    suspend fun clearAllStageCaches()

    @Query("SELECT * FROM clean_ignore_paths")
    suspend fun getAllIgnoredPaths(): List<CleanIgnorePathEntity>

    @Query("SELECT path FROM clean_ignore_paths")
    fun observeIgnoredPaths(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIgnoredPath(entity: CleanIgnorePathEntity)

    @Query("DELETE FROM clean_ignore_paths WHERE path = :path")
    suspend fun deleteIgnoredPath(path: String)

    @Query("SELECT * FROM duplicate_hash_cache WHERE path = :path AND sizeBytes = :sizeBytes AND lastModifiedMs = :lastModifiedMs LIMIT 1")
    suspend fun findCachedHash(path: String, sizeBytes: Long, lastModifiedMs: Long): DuplicateHashCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDuplicateHash(entity: DuplicateHashCacheEntity)

    @Query("DELETE FROM duplicate_hash_cache WHERE updatedAtMs < :olderThanMs")
    suspend fun pruneOldDuplicateHashes(olderThanMs: Long)

    @Query("SELECT * FROM clean_meta WHERE metaKey = :key LIMIT 1")
    suspend fun getMeta(key: String): CleanMetaEntity?

    @Query("SELECT * FROM clean_meta")
    suspend fun getAllMeta(): List<CleanMetaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(entity: CleanMetaEntity)
}
