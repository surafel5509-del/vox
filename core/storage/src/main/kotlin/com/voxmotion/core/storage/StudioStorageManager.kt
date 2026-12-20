package com.voxmotion.core.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.voxmotion.core.common.DispatcherProvider
import com.voxmotion.core.model.AssetKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class ImportedFileResult(
    val displayName: String,
    val mimeType: String,
    val localFile: File,
    val sizeBytes: Long,
    val sha256Hash: String
)

data class StorageStats(
    val assetsBytes: Long,
    val thumbnailsBytes: Long,
    val waveformsBytes: Long,
    val recordingsBytes: Long,
    val exportsBytes: Long,
    val tempBytes: Long,
    val deviceAvailableBytes: Long
) {
    val totalAppBytes: Long
        get() = assetsBytes + thumbnailsBytes + waveformsBytes + recordingsBytes + exportsBytes + tempBytes
}

@Singleton
class StudioStorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider
) {
    val rootDir: File by lazy { File(context.filesDir, "voxmotion").apply { mkdirs() } }
    val assetsDir: File by lazy { File(rootDir, "assets").apply { mkdirs() } }
    val thumbnailsDir: File by lazy { File(rootDir, "thumbnails").apply { mkdirs() } }
    val waveformsDir: File by lazy { File(rootDir, "waveforms").apply { mkdirs() } }
    val recordingsDir: File by lazy { File(rootDir, "recordings").apply { mkdirs() } }
    val exportsDir: File by lazy { File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: rootDir, "VoxMotionExports").apply { mkdirs() } }
    val tempDir: File by lazy { File(context.cacheDir, "voxmotion_temp").apply { mkdirs() } }

    suspend fun importFromSafUri(uri: Uri, kind: AssetKind): Result<ImportedFileResult> = withContext(dispatchers.io) {
        runCatching {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val mimeType = context.contentResolver.getType(uri) ?: defaultMimeForKind(kind)
            val displayName = queryDisplayName(uri) ?: "${kind.name.lowercase()}_${System.currentTimeMillis()}"
            val safeName = sanitizeFileName("${System.currentTimeMillis()}_$displayName")
            val destFile = File(assetsDir, safeName)

            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        totalBytes += read
                    }
                }
            } ?: error("Cannot open selected file stream")

            require(totalBytes > 0L) { "Selected file is empty or unreadable" }

            ImportedFileResult(
                displayName = displayName,
                mimeType = mimeType,
                localFile = destFile,
                sizeBytes = totalBytes,
                sha256Hash = digest.digest().joinToString("") { "%02x".format(it) }
            )
        }
    }

    suspend fun copyBytesToAsset(bytes: ByteArray, fileName: String, mimeType: String): ImportedFileResult =
        withContext(dispatchers.io) {
            val destFile = File(assetsDir, sanitizeFileName("${System.currentTimeMillis()}_$fileName"))
            destFile.writeBytes(bytes)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            ImportedFileResult(
                displayName = fileName,
                mimeType = mimeType,
                localFile = destFile,
                sizeBytes = bytes.size.toLong(),
                sha256Hash = hash
            )
        }

    fun isMediaAccessible(localPath: String?, uriString: String?): Boolean {
        if (!localPath.isNullOrBlank() && File(localPath).exists() && File(localPath).length() > 0L) {
            return true
        }
        if (!uriString.isNullOrBlank()) {
            return runCatching {
                context.contentResolver.openInputStream(Uri.parse(uriString))?.use { true } ?: false
            }.getOrDefault(false)
        }
        return false
    }

    fun createExportFile(fileName: String): File {
        val base = sanitizeFileName(fileName).let { if (it.endsWith(".mp4", ignoreCase = true)) it else "$it.mp4" }
        return File(exportsDir, "${System.currentTimeMillis()}_$base")
    }

    fun createRecordingFile(): File =
        File(recordingsDir, "vo_${System.currentTimeMillis()}.m4a")

    suspend fun saveVideoToGallery(sourceMp4: File, displayName: String): Result<Uri> = withContext(dispatchers.io) {
        runCatching {
            require(sourceMp4.exists()) { "Exported video file not found" }
            val cleanName = sanitizeFileName(displayName).let { if (it.endsWith(".mp4", ignoreCase = true)) it else "$it.mp4" }
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, cleanName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/VoxMotion Studio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val uri = resolver.insert(collection, values) ?: error("Unable to create gallery entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceMp4).use { input ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                    }
                } ?: error("Failed opening gallery output stream")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        }
    }

    suspend fun saveExportToFolder(sourceMp4: File, targetUri: Uri): Result<Unit> = withContext(dispatchers.io) {
        runCatching {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                FileInputStream(sourceMp4).use { input -> input.copyTo(out, 32 * 1024) }
            } ?: error("Unable to write to destination")
            Unit
        }
    }

    suspend fun computeStorageStats(): StorageStats = withContext(dispatchers.io) {
        val stat = StatFs(context.filesDir.absolutePath)
        StorageStats(
            assetsBytes = dirSize(assetsDir),
            thumbnailsBytes = dirSize(thumbnailsDir),
            waveformsBytes = dirSize(waveformsDir),
            recordingsBytes = dirSize(recordingsDir),
            exportsBytes = dirSize(exportsDir),
            tempBytes = dirSize(tempDir),
            deviceAvailableBytes = stat.availableBytes
        )
    }

    suspend fun clearCaches(): Long = withContext(dispatchers.io) {
        val freed = dirSize(tempDir) + dirSize(thumbnailsDir) + dirSize(waveformsDir)
        tempDir.listFiles()?.forEach { it.deleteRecursively() }
        thumbnailsDir.listFiles()?.forEach { it.deleteRecursively() }
        waveformsDir.listFiles()?.forEach { it.deleteRecursively() }
        freed
    }

    fun availableStorageMb(): Long {
        val stat = StatFs(context.filesDir.absolutePath)
        return stat.availableBytes / (1024L * 1024L)
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120)

    private fun defaultMimeForKind(kind: AssetKind): String = when (kind) {
        AssetKind.VIDEO -> "video/mp4"
        AssetKind.IMAGE, AssetKind.LOGO, AssetKind.GRAPHIC, AssetKind.TEXTURE -> "image/jpeg"
        AssetKind.AUDIO -> "audio/mpeg"
        AssetKind.FONT -> "font/ttf"
        AssetKind.DOCUMENT -> "application/pdf"
    }
}
