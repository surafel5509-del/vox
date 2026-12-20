package com.voxmotion.core.media

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.voxmotion.core.common.DispatcherProvider
import com.voxmotion.core.model.DeviceCapabilities
import com.voxmotion.core.model.VideoCodec
import com.voxmotion.core.model.VideoResolutionPreset
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class MediaMetadataInfo(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val rotationDeg: Int = 0,
    val bitrateBps: Long = 0L
)

@Singleton
class DeviceCapabilityInspector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: StudioStorageManager
) {
    fun inspect(): DeviceCapabilities {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        var maxW = 1920
        var maxH = 1080
        var supportsH264 = false
        var supportsH265 = false
        var maxFps1080 = 30
        var maxFps4k = 24

        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            for (type in info.supportedTypes) {
                if (type.equals(VideoCodec.H264.mimeType, ignoreCase = true) ||
                    type.equals(VideoCodec.H265.mimeType, ignoreCase = true)
                ) {
                    if (type.equals(VideoCodec.H264.mimeType, true)) supportsH264 = true
                    if (type.equals(VideoCodec.H265.mimeType, true)) supportsH265 = true
                    runCatching {
                        val caps = info.getCapabilitiesForType(type).videoCapabilities ?: return@runCatching
                        maxW = maxOf(maxW, caps.supportedWidths.upper)
                        maxH = maxOf(maxH, caps.supportedHeights.upper)
                        if (caps.isSizeSupported(1920, 1080)) {
                            maxFps1080 = maxOf(maxFps1080, caps.getSupportedFrameRatesFor(1920, 1080).upper.toInt())
                        }
                        if (caps.isSizeSupported(3840, 2160)) {
                            maxFps4k = maxOf(maxFps4k, caps.getSupportedFrameRatesFor(3840, 2160).upper.toInt())
                        }
                    }
                }
            }
        }

        val supportedRes = buildList {
            add(VideoResolutionPreset.SD_480P)
            add(VideoResolutionPreset.HD_720P)
            if (maxW >= 1920 && maxH >= 1080) add(VideoResolutionPreset.FHD_1080P)
            if (maxW >= 2560 && maxH >= 1440) add(VideoResolutionPreset.QHD_1440P)
            if (maxW >= 3840 && maxH >= 2160) add(VideoResolutionPreset.UHD_4K)
        }

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val availRamMb = mi.availMem / (1024L * 1024L)
        val availStorageMb = storageManager.availableStorageMb()

        return DeviceCapabilities(
            supportsH264 = supportsH264,
            supportsH265 = supportsH265,
            maxVideoWidth = maxW,
            maxVideoHeight = maxH,
            maxFpsAt1080p = maxFps1080.coerceIn(24, 120),
            maxFpsAt4k = maxFps4k.coerceIn(24, 60),
            supportedResolutions = supportedRes,
            supportedFps = listOf(24, 25, 30, 50, 60).filter { it <= maxFps1080 },
            availableRamMb = availRamMb,
            availableStorageMb = availStorageMb,
            deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    fun isEncoderProfileSupported(mime: String, width: Int, height: Int, fps: Int): Boolean {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
            val videoCaps = runCatching { info.getCapabilitiesForType(mime).videoCapabilities }.getOrNull() ?: continue
            if (videoCaps.isSizeSupported(width, height)) {
                val ok = runCatching { videoCaps.areSizeAndRateSupported(width, height, fps.toDouble()) }.getOrDefault(true)
                if (ok) return true
            }
        }
        return false
    }
}

@Singleton
class MediaInspector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: StudioStorageManager,
    private val dispatchers: DispatcherProvider
) {
    suspend fun probeVideo(pathOrUri: String): MediaMetadataInfo = withContext(dispatchers.io) {
        val mmr = MediaMetadataRetriever()
        try {
            setDataSource(mmr, pathOrUri)
            MediaMetadataInfo(
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0,
                rotationDeg = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0,
                bitrateBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            )
        } catch (_: Throwable) {
            MediaMetadataInfo()
        } finally {
            runCatching { mmr.release() }
        }
    }

    suspend fun probeAudio(pathOrUri: String): MediaMetadataInfo = withContext(dispatchers.io) {
        val mmr = MediaMetadataRetriever()
        try {
            setDataSource(mmr, pathOrUri)
            MediaMetadataInfo(
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                bitrateBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            )
        } catch (_: Throwable) {
            MediaMetadataInfo()
        } finally {
            runCatching { mmr.release() }
        }
    }

    suspend fun probeImage(localFile: File): MediaMetadataInfo = withContext(dispatchers.io) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(localFile.absolutePath, opts)
        val rotation = runCatching {
            when (ExifInterface(localFile.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        MediaMetadataInfo(width = opts.outWidth.coerceAtLeast(0), height = opts.outHeight.coerceAtLeast(0), rotationDeg = rotation)
    }

    suspend fun generateVideoThumbnail(pathOrUri: String, assetId: String, timeUs: Long = 500_000L): String? =
        withContext(dispatchers.io) {
            val outFile = File(storageManager.thumbnailsDir, "thumb_${assetId}.jpg")
            val mmr = MediaMetadataRetriever()
            try {
                setDataSource(mmr, pathOrUri)
                val frame = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.getFrameAtTime(0L) ?: return@withContext null
                val scaled = scaleDownBitmap(frame, 480)
                FileOutputStream(outFile).use { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                if (scaled !== frame) frame.recycle()
                scaled.recycle()
                outFile.absolutePath
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { mmr.release() }
            }
        }

    suspend fun generateImageThumbnail(localFile: File, assetId: String): String? = withContext(dispatchers.io) {
        val outFile = File(storageManager.thumbnailsDir, "thumb_${assetId}.jpg")
        runCatching {
            val bitmap = decodeSampledBitmap(localFile, 480, 480) ?: return@withContext null
            FileOutputStream(outFile).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 84, it) }
            bitmap.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outHeight / inSampleSize > reqHeight * 2 || bounds.outWidth / inSampleSize > reqWidth * 2) {
            inSampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { this.inSampleSize = inSampleSize; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        ) ?: return null

        val rot = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        return if (rot != 0f) {
            val m = Matrix().apply { postRotate(rot) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else decoded
    }

    private fun scaleDownBitmap(src: Bitmap, maxEdge: Int): Bitmap {
        val ratio = maxEdge.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1)
        if (ratio >= 1f) return src
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun setDataSource(mmr: MediaMetadataRetriever, pathOrUri: String) {
        if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
            mmr.setDataSource(context, Uri.parse(pathOrUri))
        } else {
            mmr.setDataSource(pathOrUri)
        }
    }
}
