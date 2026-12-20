package com.voxmotion.core.data

import android.content.Context
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.voxmotion.core.common.DispatcherProvider
import com.voxmotion.core.database.AssetDao
import com.voxmotion.core.database.AssetEntity
import com.voxmotion.core.database.ExportJobDao
import com.voxmotion.core.database.ExportJobEntity
import com.voxmotion.core.database.FolderDao
import com.voxmotion.core.database.FolderEntity
import com.voxmotion.core.database.PreferencesManager
import com.voxmotion.core.database.ProjectDao
import com.voxmotion.core.database.ProjectEntity
import com.voxmotion.core.database.ProjectSnapshotEntity
import com.voxmotion.core.database.SnapshotDao
import com.voxmotion.core.export.ExportWorker
import com.voxmotion.core.media.MediaInspector
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.DocumentaryTemplatesCatalog
import com.voxmotion.core.model.ExportConfig
import com.voxmotion.core.model.ExportJob
import com.voxmotion.core.model.ExportStatus
import com.voxmotion.core.model.MediaAsset
import com.voxmotion.core.model.ProjectAspectRatio
import com.voxmotion.core.model.ProjectFolder
import com.voxmotion.core.model.ProjectSerializer
import com.voxmotion.core.model.ProjectSettings
import com.voxmotion.core.model.ProjectSnapshot
import com.voxmotion.core.model.VideoResolutionPreset
import com.voxmotion.core.model.newId
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class ProjectSummary(
    val id: String,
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
    val updatedAtMs: Long,
    val createdAtMs: Long
)

@Singleton
class ProjectRepository @Inject constructor(
    private val projectDao: ProjectDao,
    private val snapshotDao: SnapshotDao,
    private val folderDao: FolderDao,
    private val preferencesManager: PreferencesManager,
    private val dispatchers: DispatcherProvider
) {
    fun observeProjects(): Flow<List<ProjectSummary>> = projectDao.observeAll().map { list ->
        list.map { it.toSummary() }
    }

    fun observeFolders(): Flow<List<ProjectFolder>> = folderDao.observeAll().map { list ->
        list.map { ProjectFolder(it.id, it.name, it.colorHex, it.createdAtMs) }
    }

    fun observeSnapshots(projectId: String): Flow<List<ProjectSnapshot>> =
        snapshotDao.observeForProject(projectId).map { list ->
            list.map { ProjectSnapshot(it.id, it.projectId, it.label, it.jsonPayload, it.isCrashRecovery, it.createdAtMs) }
        }

    suspend fun createProject(
        title: String,
        description: String = "",
        aspectRatio: ProjectAspectRatio = ProjectAspectRatio.LANDSCAPE_16_9,
        resolution: VideoResolutionPreset = VideoResolutionPreset.FHD_1080P,
        fps: Int = 30,
        customW: Int = 1920,
        customH: Int = 1080,
        folderId: String? = null
    ): DocumentaryProject = withContext(dispatchers.io) {
        val project = DocumentaryProject(
            title = title.trim().ifEmpty { "Untitled Documentary" },
            description = description.trim(),
            folderId = folderId,
            settings = ProjectSettings(
                aspectRatio = aspectRatio,
                resolution = resolution,
                customWidth = customW,
                customHeight = customH,
                fps = fps
            )
        )
        saveProject(project, createVersionSnapshot = true, snapshotLabel = "Initial creation")
        project
    }

    suspend fun createFromTemplate(
        templateId: String,
        title: String? = null,
        aspectRatio: ProjectAspectRatio? = null,
        folderId: String? = null
    ): DocumentaryProject = withContext(dispatchers.io) {
        val project = DocumentaryTemplatesCatalog.instantiateProject(templateId, title, aspectRatio, folderId)
        saveProject(project, createVersionSnapshot = true, snapshotLabel = "Created from template")
        project
    }

    suspend fun loadProject(projectId: String): DocumentaryProject? = withContext(dispatchers.io) {
        val entity = projectDao.getById(projectId) ?: return@withContext null
        ProjectSerializer.decode(entity.documentJson).getOrNull()
    }

    suspend fun saveProject(
        project: DocumentaryProject,
        createVersionSnapshot: Boolean = false,
        snapshotLabel: String = "Manual save",
        markCrashRecovery: Boolean = false
    ) = withContext(dispatchers.io) {
        val now = System.currentTimeMillis()
        val bumped = if (createVersionSnapshot) project.copy(versionNumber = project.versionNumber + 1, updatedAtMs = now)
        else project.copy(updatedAtMs = now)
        val encoded = ProjectSerializer.encode(bumped)
        projectDao.upsert(bumped.toEntity(encoded))
        if (createVersionSnapshot) {
            snapshotDao.insert(
                ProjectSnapshotEntity(
                    id = newId("snp"),
                    projectId = bumped.id,
                    label = snapshotLabel,
                    jsonPayload = encoded,
                    isCrashRecovery = false,
                    createdAtMs = now
                )
            )
            snapshotDao.pruneOldVersions(bumped.id)
        }
        if (markCrashRecovery) {
            snapshotDao.clearRecoveryForProject(bumped.id)
            snapshotDao.insert(
                ProjectSnapshotEntity(
                    id = newId("rec"),
                    projectId = bumped.id,
                    label = "Auto-recovery checkpoint",
                    jsonPayload = encoded,
                    isCrashRecovery = true,
                    createdAtMs = now
                )
            )
        }
    }

    suspend fun setActiveEditingSession(projectId: String?) {
        preferencesManager.setActiveEditingProjectId(projectId)
        if (projectId == null) return
    }

    suspend fun markSessionCleanlyClosed(projectId: String) = withContext(dispatchers.io) {
        snapshotDao.clearRecoveryForProject(projectId)
        preferencesManager.setActiveEditingProjectId(null)
    }

    suspend fun findCrashRecoverySnapshot(): ProjectSnapshot? = withContext(dispatchers.io) {
        snapshotDao.latestCrashRecovery()?.let {
            ProjectSnapshot(it.id, it.projectId, it.label, it.jsonPayload, it.isCrashRecovery, it.createdAtMs)
        }
    }

    suspend fun restoreSnapshot(snapshot: ProjectSnapshot): DocumentaryProject? = withContext(dispatchers.io) {
        val decoded = ProjectSerializer.decode(snapshot.jsonPayload).getOrNull() ?: return@withContext null
        saveProject(decoded, createVersionSnapshot = true, snapshotLabel = "Restored: ${snapshot.label}")
        snapshotDao.clearRecoveryForProject(decoded.id)
        decoded
    }

    suspend fun renameProject(projectId: String, newTitle: String) = withContext(dispatchers.io) {
        val p = loadProject(projectId) ?: return@withContext
        saveProject(p.copy(title = newTitle.trim().ifEmpty { p.title }))
    }

    suspend fun updateProjectSettings(
        projectId: String,
        newTitle: String,
        aspectRatio: ProjectAspectRatio,
        resolution: VideoResolutionPreset,
        fps: Int
    ) = withContext(dispatchers.io) {
        val p = loadProject(projectId) ?: return@withContext
        saveProject(
            p.copy(
                title = newTitle.trim().ifEmpty { p.title },
                settings = p.settings.copy(aspectRatio = aspectRatio, resolution = resolution, fps = fps.coerceIn(24, 60))
            )
        )
    }

    suspend fun duplicateProject(projectId: String): DocumentaryProject? = withContext(dispatchers.io) {
        val p = loadProject(projectId) ?: return@withContext null
        val copy = p.copy(
            id = newId("prj"),
            title = "${p.title} (Copy)",
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            versionNumber = 1
        )
        saveProject(copy, createVersionSnapshot = true, snapshotLabel = "Duplicated project")
        copy
    }

    suspend fun deleteProject(projectId: String) = withContext(dispatchers.io) {
        snapshotDao.deleteAllForProject(projectId)
        projectDao.deleteById(projectId)
    }

    suspend fun createFolder(name: String, colorHex: Long = 0xFF6957E8): ProjectFolder = withContext(dispatchers.io) {
        val folder = ProjectFolder(name = name.trim().ifEmpty { "New Folder" }, colorHex = colorHex)
        folderDao.upsert(FolderEntity(folder.id, folder.name, folder.colorHex, folder.createdAtMs))
        folder
    }

    suspend fun deleteFolder(folderId: String) = withContext(dispatchers.io) {
        folderDao.deleteById(folderId)
    }

    private fun ProjectEntity.toSummary() = ProjectSummary(
        id = id, title = title, description = description, folderId = folderId,
        templateId = templateId, thumbnailPath = thumbnailPath, aspectRatio = aspectRatio,
        widthPx = widthPx, heightPx = heightPx, fps = fps, durationMs = durationMs,
        clipCount = clipCount, versionNumber = versionNumber, updatedAtMs = updatedAtMs, createdAtMs = createdAtMs
    )

    private fun DocumentaryProject.toEntity(json: String) = ProjectEntity(
        id = id, title = title, description = description, folderId = folderId,
        templateId = templateId, thumbnailPath = thumbnailPath, aspectRatio = settings.aspectRatio.label,
        widthPx = settings.outputWidth, heightPx = settings.outputHeight, fps = settings.fps,
        durationMs = totalDurationMs, clipCount = clipCount, versionNumber = versionNumber,
        documentJson = json, createdAtMs = createdAtMs, updatedAtMs = updatedAtMs
    )
}

@Singleton
class AssetRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val storageManager: StudioStorageManager,
    private val mediaInspector: MediaInspector,
    private val dispatchers: DispatcherProvider
) {
    fun observeAssets(): Flow<List<MediaAsset>> = assetDao.observeAll().map { list ->
        list.map { it.toModel() }
    }

    suspend fun importFromUri(uri: Uri, kind: AssetKind, folderName: String = "All Media"): Result<MediaAsset> =
        withContext(dispatchers.io) {
            storageManager.importFromSafUri(uri, kind).mapCatching { imported ->
                val id = newId("ast")
                val meta = when (kind) {
                    AssetKind.VIDEO -> mediaInspector.probeVideo(imported.localFile.absolutePath)
                    AssetKind.AUDIO -> mediaInspector.probeAudio(imported.localFile.absolutePath)
                    AssetKind.IMAGE, AssetKind.LOGO, AssetKind.GRAPHIC, AssetKind.TEXTURE -> mediaInspector.probeImage(imported.localFile)
                    else -> com.voxmotion.core.media.MediaMetadataInfo()
                }
                val thumb = when (kind) {
                    AssetKind.VIDEO -> mediaInspector.generateVideoThumbnail(imported.localFile.absolutePath, id)
                    AssetKind.IMAGE, AssetKind.LOGO, AssetKind.GRAPHIC, AssetKind.TEXTURE -> mediaInspector.generateImageThumbnail(imported.localFile, id)
                    else -> null
                }
                val asset = MediaAsset(
                    id = id,
                    name = imported.displayName,
                    kind = kind,
                    uriString = Uri.fromFile(imported.localFile).toString(),
                    localPath = imported.localFile.absolutePath,
                    thumbnailPath = thumb,
                    mimeType = imported.mimeType,
                    sizeBytes = imported.sizeBytes,
                    durationMs = meta.durationMs,
                    width = meta.width,
                    height = meta.height,
                    rotationDegrees = meta.rotationDeg,
                    sha256Hash = imported.sha256Hash,
                    folderName = folderName
                )
                assetDao.upsert(asset.toEntity())
                asset
            }
        }

    suspend fun registerLocalFile(
        file: File,
        displayName: String,
        kind: AssetKind,
        mimeType: String,
        folderName: String = "Generated"
    ): MediaAsset = withContext(dispatchers.io) {
        val id = newId("ast")
        val meta = when (kind) {
            AssetKind.AUDIO -> mediaInspector.probeAudio(file.absolutePath)
            AssetKind.VIDEO -> mediaInspector.probeVideo(file.absolutePath)
            AssetKind.IMAGE, AssetKind.GRAPHIC, AssetKind.LOGO, AssetKind.TEXTURE -> mediaInspector.probeImage(file)
            else -> com.voxmotion.core.media.MediaMetadataInfo()
        }
        val thumb = when (kind) {
            AssetKind.VIDEO -> mediaInspector.generateVideoThumbnail(file.absolutePath, id)
            AssetKind.IMAGE, AssetKind.GRAPHIC, AssetKind.LOGO, AssetKind.TEXTURE -> mediaInspector.generateImageThumbnail(file, id)
            else -> null
        }
        val asset = MediaAsset(
            id = id,
            name = displayName,
            kind = kind,
            uriString = Uri.fromFile(file).toString(),
            localPath = file.absolutePath,
            thumbnailPath = thumb,
            mimeType = mimeType,
            sizeBytes = file.length(),
            durationMs = meta.durationMs,
            width = meta.width,
            height = meta.height,
            rotationDegrees = meta.rotationDeg,
            folderName = folderName
        )
        assetDao.upsert(asset.toEntity())
        asset
    }

    suspend fun toggleFavorite(assetId: String, current: Boolean) = withContext(dispatchers.io) {
        assetDao.setFavorite(assetId, !current)
    }

    suspend fun touchLastUsed(assetId: String) = withContext(dispatchers.io) {
        assetDao.touchLastUsed(assetId, System.currentTimeMillis())
    }

    suspend fun updateFolder(assetId: String, folderName: String) = withContext(dispatchers.io) {
        assetDao.updateFolder(assetId, folderName.trim().ifEmpty { "All Media" })
    }

    suspend fun scanMissingMedia(): Int = withContext(dispatchers.io) {
        val current = assetDao.observeAll().first()
        var missingCount = 0
        for (entity in current) {
            val ok = storageManager.isMediaAccessible(entity.localPath, entity.uriString)
            if (entity.isMissing != !ok) {
                assetDao.setMissing(entity.id, !ok)
            }
            if (!ok) missingCount++
        }
        missingCount
    }

    suspend fun findDuplicateHashes(assets: List<MediaAsset>): Set<String> = withContext(dispatchers.io) {
        assets.filter { !it.sha256Hash.isNullOrBlank() }
            .groupBy { it.sha256Hash!! }
            .filter { it.value.size > 1 }
            .keys
    }

    suspend fun deleteAsset(asset: MediaAsset) = withContext(dispatchers.io) {
        asset.localPath?.let { runCatching { File(it).delete() } }
        asset.thumbnailPath?.let { runCatching { File(it).delete() } }
        assetDao.deleteById(asset.id)
    }

    suspend fun verifySingleAsset(asset: MediaAsset): Boolean = withContext(dispatchers.io) {
        val ok = storageManager.isMediaAccessible(asset.localPath, asset.uriString)
        assetDao.setMissing(asset.id, !ok)
        ok
    }

    suspend fun replaceAsset(existing: MediaAsset, newUri: Uri): Result<MediaAsset> = withContext(dispatchers.io) {
        storageManager.importFromSafUri(newUri, existing.kind).mapCatching { imported ->
            val meta = when (existing.kind) {
                AssetKind.VIDEO -> mediaInspector.probeVideo(imported.localFile.absolutePath)
                AssetKind.AUDIO -> mediaInspector.probeAudio(imported.localFile.absolutePath)
                AssetKind.IMAGE, AssetKind.LOGO, AssetKind.GRAPHIC, AssetKind.TEXTURE -> mediaInspector.probeImage(imported.localFile)
                else -> com.voxmotion.core.media.MediaMetadataInfo()
            }
            val thumb = when (existing.kind) {
                AssetKind.VIDEO -> mediaInspector.generateVideoThumbnail(imported.localFile.absolutePath, existing.id)
                AssetKind.IMAGE, AssetKind.LOGO, AssetKind.GRAPHIC, AssetKind.TEXTURE -> mediaInspector.generateImageThumbnail(imported.localFile, existing.id)
                else -> existing.thumbnailPath
            }
            val updated = existing.copy(
                name = imported.displayName,
                uriString = Uri.fromFile(imported.localFile).toString(),
                localPath = imported.localFile.absolutePath,
                thumbnailPath = thumb,
                mimeType = imported.mimeType,
                sizeBytes = imported.sizeBytes,
                durationMs = meta.durationMs,
                width = meta.width,
                height = meta.height,
                rotationDegrees = meta.rotationDeg,
                sha256Hash = imported.sha256Hash,
                isMissing = false,
                lastUsedAtMs = System.currentTimeMillis()
            )
            assetDao.upsert(updated.toEntity())
            updated
        }
    }

    private fun AssetEntity.toModel() = MediaAsset(
        id = id, name = name, kind = runCatching { AssetKind.valueOf(kind) }.getOrDefault(AssetKind.IMAGE),
        uriString = uriString, localPath = localPath, thumbnailPath = thumbnailPath,
        waveformCachePath = waveformCachePath, mimeType = mimeType, sizeBytes = sizeBytes,
        durationMs = durationMs, width = width, height = height, rotationDegrees = rotationDegrees,
        sha256Hash = sha256Hash, folderName = folderName, isFavorite = isFavorite,
        isMissing = isMissing, createdAtMs = createdAtMs, lastUsedAtMs = lastUsedAtMs
    )

    private fun MediaAsset.toEntity() = AssetEntity(
        id = id, name = name, kind = kind.name, uriString = uriString, localPath = localPath,
        thumbnailPath = thumbnailPath, waveformCachePath = waveformCachePath, mimeType = mimeType,
        sizeBytes = sizeBytes, durationMs = durationMs, width = width, height = height,
        rotationDegrees = rotationDegrees, sha256Hash = sha256Hash, folderName = folderName,
        isFavorite = isFavorite, isMissing = isMissing, createdAtMs = createdAtMs, lastUsedAtMs = lastUsedAtMs
    )
}

@Singleton
class ExportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val exportJobDao: ExportJobDao,
    private val dispatchers: DispatcherProvider
) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun observeExports(): Flow<List<ExportJob>> = exportJobDao.observeAll().map { list ->
        list.map { it.toModel() }
    }

    suspend fun enqueueExport(project: DocumentaryProject, config: ExportConfig): ExportJob = withContext(dispatchers.io) {
        val job = ExportJob(
            projectId = project.id,
            projectTitle = project.title,
            config = config,
            status = ExportStatus.QUEUED,
            durationMs = project.totalDurationMs
        )
        exportJobDao.upsert(
            ExportJobEntity(
                id = job.id,
                projectId = job.projectId,
                projectTitle = job.projectTitle,
                configJson = json.encodeToString(ExportConfig.serializer(), config),
                status = job.status.name,
                progress = 0f,
                framesRendered = 0,
                totalFrames = 0,
                etaSeconds = null,
                outputPath = null,
                galleryUri = null,
                outputSizeBytes = 0L,
                durationMs = project.totalDurationMs,
                errorMessage = null,
                createdAtMs = job.createdAtMs,
                completedAtMs = null
            )
        )
        val req = OneTimeWorkRequestBuilder<ExportWorker>()
            .setInputData(workDataOf(ExportWorker.KEY_JOB_ID to job.id))
            .addTag("export_${job.id}")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("export_${job.id}", ExistingWorkPolicy.KEEP, req)
        job
    }

    suspend fun cancelExport(jobId: String) = withContext(dispatchers.io) {
        WorkManager.getInstance(context).cancelUniqueWork("export_$jobId")
        exportJobDao.getById(jobId)?.let {
            exportJobDao.upsert(it.copy(status = ExportStatus.CANCELLED.name, errorMessage = "Cancelled by user"))
        }
    }

    suspend fun deleteExport(job: ExportJob) = withContext(dispatchers.io) {
        job.outputPath?.let { runCatching { File(it).delete() } }
        exportJobDao.deleteById(job.id)
    }

    private fun ExportJobEntity.toModel() = ExportJob(
        id = id, projectId = projectId, projectTitle = projectTitle,
        config = runCatching { json.decodeFromString(ExportConfig.serializer(), configJson) }.getOrElse { ExportConfig() },
        status = runCatching { ExportStatus.valueOf(status) }.getOrDefault(ExportStatus.FAILED),
        progress = progress, framesRendered = framesRendered, totalFrames = totalFrames,
        etaSeconds = etaSeconds, outputPath = outputPath, galleryUri = galleryUri,
        outputSizeBytes = outputSizeBytes, durationMs = durationMs, errorMessage = errorMessage,
        createdAtMs = createdAtMs, completedAtMs = completedAtMs
    )
}
