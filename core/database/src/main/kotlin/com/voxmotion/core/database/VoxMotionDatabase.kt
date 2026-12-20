package com.voxmotion.core.database

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val folderId: String?,
    val templateId: String?,
    val thumbnailPath: String?,
    val aspectRatio: String,
    val widthPx: Int,
    val heightPx: Int,
    val fps: Int,
    val durationMs: Long,
    val clipCount: Int,
    val versionNumber: Int,
    val documentJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "project_snapshots")
data class ProjectSnapshotEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val label: String,
    val jsonPayload: String,
    val isCrashRecovery: Boolean,
    val createdAtMs: Long
)

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorHex: Long,
    val createdAtMs: Long
)

@Entity(tableName = "assets")
data class AssetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String,
    val uriString: String,
    val localPath: String?,
    val thumbnailPath: String?,
    val waveformCachePath: String?,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val sha256Hash: String?,
    val folderName: String,
    val isFavorite: Boolean,
    val isMissing: Boolean,
    val createdAtMs: Long,
    val lastUsedAtMs: Long
)

@Entity(tableName = "export_jobs")
data class ExportJobEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val projectTitle: String,
    val configJson: String,
    val status: String,
    val progress: Float,
    val framesRendered: Int,
    val totalFrames: Int,
    val etaSeconds: Long?,
    val outputPath: String?,
    val galleryUri: String?,
    val outputSizeBytes: Long,
    val durationMs: Long,
    val errorMessage: String?,
    val createdAtMs: Long,
    val completedAtMs: Long?
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ProjectEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM projects")
    suspend fun count(): Int
}

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM project_snapshots WHERE projectId = :projectId ORDER BY createdAtMs DESC")
    fun observeForProject(projectId: String): Flow<List<ProjectSnapshotEntity>>

    @Query("SELECT * FROM project_snapshots WHERE isCrashRecovery = 1 ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun latestCrashRecovery(): ProjectSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ProjectSnapshotEntity)

    @Query("DELETE FROM project_snapshots WHERE projectId = :projectId AND isCrashRecovery = 1")
    suspend fun clearRecoveryForProject(projectId: String)

    @Query("DELETE FROM project_snapshots WHERE projectId = :projectId AND isCrashRecovery = 0 AND id NOT IN (SELECT id FROM project_snapshots WHERE projectId = :projectId AND isCrashRecovery = 0 ORDER BY createdAtMs DESC LIMIT 15)")
    suspend fun pruneOldVersions(projectId: String)

    @Query("DELETE FROM project_snapshots WHERE projectId = :projectId")
    suspend fun deleteAllForProject(projectId: String)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AssetDao {
    @Query("SELECT * FROM assets ORDER BY lastUsedAtMs DESC")
    fun observeAll(): Flow<List<AssetEntity>>

    @Query("SELECT * FROM assets WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AssetEntity?

    @Query("SELECT * FROM assets WHERE sha256Hash = :hash AND sha256Hash IS NOT NULL")
    suspend fun findByHash(hash: String): List<AssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AssetEntity)

    @Query("UPDATE assets SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE assets SET isMissing = :missing WHERE id = :id")
    suspend fun setMissing(id: String, missing: Boolean)

    @Query("UPDATE assets SET lastUsedAtMs = :ts WHERE id = :id")
    suspend fun touchLastUsed(id: String, ts: Long)

    @Query("UPDATE assets SET folderName = :folderName WHERE id = :id")
    suspend fun updateFolder(id: String, folderName: String)

    @Query("DELETE FROM assets WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ExportJobDao {
    @Query("SELECT * FROM export_jobs ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<ExportJobEntity>>

    @Query("SELECT * FROM export_jobs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ExportJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ExportJobEntity)

    @Query("DELETE FROM export_jobs WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [
        ProjectEntity::class,
        ProjectSnapshotEntity::class,
        FolderEntity::class,
        AssetEntity::class,
        ExportJobEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class VoxMotionDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun folderDao(): FolderDao
    abstract fun assetDao(): AssetDao
    abstract fun exportJobDao(): ExportJobDao
}
