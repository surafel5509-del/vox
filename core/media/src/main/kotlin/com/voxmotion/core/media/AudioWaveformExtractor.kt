package com.voxmotion.core.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.voxmotion.core.common.DispatcherProvider
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Extracts real RMS audio amplitude waveform peaks from any Android-decodable audio or video
 * file (WAV, MP3, AAC, M4A, MP4 audio track) using MediaExtractor + MediaCodec and caches the
 * normalized float peaks [0..1] to disk so the timeline renders smoothly.
 */
@Singleton
class AudioWaveformExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: StudioStorageManager,
    private val dispatchers: DispatcherProvider
) {
    suspend fun extractOrLoad(
        assetId: String,
        pathOrUri: String,
        bucketCount: Int = 180
    ): FloatArray = withContext(dispatchers.io) {
        val cacheFile = File(storageManager.waveformsDir, "wf_${assetId}_$bucketCount.bin")
        if (cacheFile.exists() && cacheFile.length() == bucketCount * 4L) {
            return@withContext readCache(cacheFile, bucketCount)
        }
        val peaks = decodePeaks(pathOrUri, bucketCount)
        if (peaks.any { it > 0f }) {
            writeCache(cacheFile, peaks)
        }
        peaks
    }

    private fun decodePeaks(pathOrUri: String, bucketCount: Int): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val peaks = FloatArray(bucketCount)
        try {
            if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
                extractor.setDataSource(context, Uri.parse(pathOrUri), null)
            } else {
                extractor.setDataSource(pathOrUri)
            }

            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return peaks

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return peaks
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            val estimatedTotalSamples = if (durationUs > 0L) (durationUs * sampleRate / 1_000_000L).coerceAtLeast(1L) else 0L

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val bucketSums = DoubleArray(bucketCount)
            val bucketCounts = LongArray(bucketCount)
            var inputEos = false
            var outputEos = false
            var processedFrames = 0L

            while (!outputEos) {
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.asShortBuffer()
                        val shorts = shortBuf.remaining()
                        val step = channelCount.coerceAtLeast(1)
                        var idx = 0
                        while (idx < shorts) {
                            val sample = shortBuf.get(idx) / 32768.0
                            val bIdx = when {
                                estimatedTotalSamples > 0L ->
                                    ((processedFrames * bucketCount) / estimatedTotalSamples).toInt().coerceIn(0, bucketCount - 1)
                                durationUs > 0L ->
                                    ((info.presentationTimeUs * bucketCount) / durationUs).toInt().coerceIn(0, bucketCount - 1)
                                else -> ((processedFrames / 2048L) % bucketCount).toInt()
                            }
                            bucketSums[bIdx] += sample * sample
                            bucketCounts[bIdx]++
                            processedFrames++
                            idx += step
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputEos = true
                }
            }

            var maxPeak = 0.001
            for (i in 0 until bucketCount) {
                val rms = if (bucketCounts[i] > 0L) sqrt(bucketSums[i] / bucketCounts[i]) else 0.0
                peaks[i] = rms.toFloat()
                if (rms > maxPeak) maxPeak = rms
            }
            for (i in 0 until bucketCount) {
                peaks[i] = (abs(peaks[i]) / maxPeak.toFloat()).coerceIn(0.03f, 1f)
            }
        } catch (_: Throwable) {
            // Leave silent/empty peaks gracefully
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
        return peaks
    }

    private fun readCache(file: File, count: Int): FloatArray {
        val out = FloatArray(count)
        DataInputStream(FileInputStream(file)).use { input ->
            for (i in 0 until count) out[i] = input.readFloat()
        }
        return out
    }

    private fun writeCache(file: File, data: FloatArray) {
        DataOutputStream(FileOutputStream(file)).use { out ->
            data.forEach { out.writeFloat(it) }
        }
    }
}
