package com.voxmotion.core.export

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.voxmotion.core.database.ExportJobDao
import com.voxmotion.core.database.ProjectDao
import com.voxmotion.core.model.ExportConfig
import com.voxmotion.core.model.ExportStatus
import com.voxmotion.core.model.ProjectSerializer
import com.voxmotion.core.storage.StudioStorageManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

@HiltWorker
class ExportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val projectDao: ProjectDao,
    private val exportJobDao: ExportJobDao,
    private val exportEngine: VideoExportEngine,
    private val storageManager: StudioStorageManager
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val jobEntity = exportJobDao.getById(jobId) ?: return Result.failure()
        val projectEntity = projectDao.getById(jobEntity.projectId) ?: run {
            exportJobDao.upsert(jobEntity.copy(status = ExportStatus.FAILED.name, errorMessage = "Project no longer exists"))
            return Result.failure()
        }

        val project = ProjectSerializer.decode(projectEntity.documentJson).getOrElse { err ->
            exportJobDao.upsert(jobEntity.copy(status = ExportStatus.FAILED.name, errorMessage = err.message))
            return Result.failure()
        }
        val config = runCatching { ProjectSerializer.json.decodeFromString(ExportConfig.serializer(), jobEntity.configJson) }
            .getOrElse { ExportConfig() }

        ensureNotificationChannel()
        setForeground(createForegroundInfo(project.title, 0))

        val outFile = storageManager.createExportFile(config.outputFileName)
        var lastEncoderUsed: String? = null
        return try {
            val result = exportEngine.exportProject(project, config, outFile) { update ->
                if (!update.encoderUsed.isNullOrBlank()) lastEncoderUsed = update.encoderUsed
                exportJobDao.upsert(
                    jobEntity.copy(
                        status = update.status.name,
                        progress = update.progress,
                        framesRendered = update.framesRendered,
                        totalFrames = update.totalFrames,
                        etaSeconds = update.etaSeconds
                    )
                )
                setProgress(
                    workDataOf(
                        KEY_PROGRESS to update.progress,
                        KEY_STATUS to update.status.name,
                        KEY_ENCODER_USED to (lastEncoderUsed ?: "")
                    )
                )
                if (update.framesRendered % 8 == 0) {
                    setForeground(createForegroundInfo(project.title, (update.progress * 100).toInt()))
                }
            }
            result.fold(
                onSuccess = { file ->
                    val galleryUri = if (config.saveToGallery) {
                        storageManager.saveVideoToGallery(file, config.outputFileName).getOrNull()?.toString()
                    } else null
                    exportJobDao.upsert(
                        jobEntity.copy(
                            status = ExportStatus.COMPLETED.name,
                            progress = 1f,
                            outputPath = file.absolutePath,
                            galleryUri = galleryUri,
                            outputSizeBytes = file.length(),
                            durationMs = project.totalDurationMs,
                            completedAtMs = System.currentTimeMillis()
                        )
                    )
                    Result.success(
                        workDataOf(
                            KEY_OUTPUT_PATH to file.absolutePath,
                            KEY_ENCODER_USED to (lastEncoderUsed ?: "")
                        )
                    )
                },
                onFailure = { err ->
                    exportJobDao.upsert(
                        jobEntity.copy(
                            status = ExportStatus.FAILED.name,
                            errorMessage = err.message ?: "Export failed",
                            completedAtMs = System.currentTimeMillis()
                        )
                    )
                    Result.failure(workDataOf(KEY_ERROR to (err.message ?: "Export failed")))
                }
            )
        } catch (_: CancellationException) {
            exportJobDao.upsert(
                jobEntity.copy(
                    status = ExportStatus.CANCELLED.name,
                    errorMessage = "Cancelled by user",
                    completedAtMs = System.currentTimeMillis()
                )
            )
            Result.failure()
        }
    }

    private fun ensureNotificationChannel() {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Video Exports", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun createForegroundInfo(title: String, percent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Exporting $title")
            .setContentText("Rendering MP4 • $percent%")
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val KEY_PROGRESS = "progress"
        const val KEY_STATUS = "status"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_ENCODER_USED = "encoder_used"
        const val KEY_ERROR = "error"
        private const val CHANNEL_ID = "voxmotion_exports"
        private const val NOTIFICATION_ID = 4102
    }
}
