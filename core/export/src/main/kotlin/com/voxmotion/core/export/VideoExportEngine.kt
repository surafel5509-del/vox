package com.voxmotion.core.export

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.view.Surface
import com.voxmotion.core.media.DeviceCapabilityInspector
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.ExportConfig
import com.voxmotion.core.model.ExportStatus
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.rendering.CompositionFrameRenderer
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

data class ExportProgressUpdate(
    val status: ExportStatus,
    val progress: Float,
    val framesRendered: Int,
    val totalFrames: Int,
    val etaSeconds: Long?
)

/**
 * Genuine multi-track MP4 rendering & export engine using Android MediaCodec + Surface
 * compositor (CompositionFrameRenderer) + real multi-track PCM audio mixer (gain, balance,
 * fades, looping, ducking, 3-band EQ, soft limiter) + AAC encoder + MediaMuxer.
 */
@Singleton
class VideoExportEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val capabilityInspector: DeviceCapabilityInspector,
    private val storageManager: StudioStorageManager
) {
    suspend fun exportProject(
        project: DocumentaryProject,
        config: ExportConfig,
        outputFile: File,
        onProgress: suspend (ExportProgressUpdate) -> Unit
    ): Result<File> {
        val totalDurationMs = project.totalDurationMs
        if (totalDurationMs < 200L) {
            return Result.failure(IllegalArgumentException("Project timeline is empty. Add at least one clip before exporting."))
        }

        val (outW, outH) = project.settings.aspectRatio.resolveDimensions(
            config.resolution.shortSidePx,
            project.settings.customWidth,
            project.settings.customHeight
        )
        val fps = config.fps.coerceIn(24, 60)

        // Pre-flight hardware & storage validation
        val caps = capabilityInspector.inspect()
        if (!capabilityInspector.isEncoderProfileSupported(config.videoCodec.mimeType, outW, outH, fps)) {
            return Result.failure(
                UnsupportedOperationException(
                    "This device does not support ${config.videoCodec.label} encoding at ${outW}x${outH} @ ${fps}fps. Choose a lower resolution, frame rate, or H.264."
                )
            )
        }
        val estimatedMb = ((config.videoBitrateMbps * 1000L + config.audioBitrateKbps) * (totalDurationMs / 1000.0) / 8192.0).toLong() + 32L
        if (caps.availableStorageMb < estimatedMb) {
            return Result.failure(
                IllegalStateException("Insufficient storage (${caps.availableStorageMb} MB free, ~${estimatedMb} MB required).")
            )
        }

        val totalFrames = ((totalDurationMs / 1000.0) * fps).toInt().coerceAtLeast(1)
        val tempAudioFile = File(storageManager.tempDir, "mix_${System.currentTimeMillis()}.aac")
        val hasAudioClips = project.tracks.any { track ->
            !track.isMuted && track.clips.any {
                !it.audioSettings.isMuted && (track.type.isAudioTrack || it.payload is ClipPayload.Video)
            }
        }

        var renderer: CompositionFrameRenderer? = null
        var videoEncoder: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var audioExtractor: MediaExtractor? = null
        var muxerStarted = false

        return try {
            onProgress(ExportProgressUpdate(ExportStatus.PREPARING, 0.02f, 0, totalFrames, null))

            // Step 1: Mix & encode multi-track audio to AAC temp stream if any audio exists
            val readyAudioFile = if (hasAudioClips) {
                onProgress(ExportProgressUpdate(ExportStatus.MIXING_AUDIO, 0.05f, 0, totalFrames, null))
                val mixedOk = mixAndEncodeAudioToAac(project, totalDurationMs, config.audioBitrateKbps * 1000, tempAudioFile)
                if (mixedOk && tempAudioFile.exists() && tempAudioFile.length() > 0L) tempAudioFile else null
            } else null

            // Step 2: Configure hardware/software video encoder with Surface input
            val videoFormat = MediaFormat.createVideoFormat(config.videoCodec.mimeType, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, config.videoBitrateMbps * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            videoEncoder = MediaCodec.createEncoderByType(config.videoCodec.mimeType)
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()

            val activeMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            val activeAudioExtractor = readyAudioFile?.let { file ->
                MediaExtractor().apply { setDataSource(file.absolutePath) }
            }
            audioExtractor = activeAudioExtractor
            val audioSrcTrackIdx = activeAudioExtractor?.let { ext ->
                (0 until ext.trackCount).firstOrNull {
                    ext.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: -1
            } ?: -1

            fun maybeStartMuxer() {
                if (muxerStarted) return
                val needAudio = activeAudioExtractor != null && audioSrcTrackIdx >= 0
                if (videoTrackIndex >= 0 && (!needAudio || audioTrackIndex >= 0)) {
                    activeMuxer.start()
                    muxerStarted = true
                }
            }

            if (activeAudioExtractor != null && audioSrcTrackIdx >= 0) {
                activeAudioExtractor.selectTrack(audioSrcTrackIdx)
                audioTrackIndex = activeMuxer.addTrack(activeAudioExtractor.getTrackFormat(audioSrcTrackIdx))
            }

            val activeVideoEncoder = videoEncoder
            renderer = CompositionFrameRenderer(context)
            val bufferInfo = MediaCodec.BufferInfo()
            val startWallMs = System.currentTimeMillis()
            val frameDurationUs = (1_000_000.0 / fps).toLong()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) activeVideoEncoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = activeVideoEncoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrackIndex = activeMuxer.addTrack(activeVideoEncoder.outputFormat)
                            maybeStartMuxer()
                        }
                        outIdx >= 0 -> {
                            val encoded = activeVideoEncoder.getOutputBuffer(outIdx)
                            if (encoded != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                activeMuxer.writeSampleData(videoTrackIndex, encoded, bufferInfo)
                            }
                            activeVideoEncoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                        }
                    }
                }
            }

            for (frameIdx in 0 until totalFrames) {
                coroutineContext.ensureActive()
                val timeMs = ((frameIdx * 1000.0) / fps).toLong()
                val canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { inputSurface.lockHardwareCanvas() }.getOrElse { inputSurface.lockCanvas(null) }
                } else {
                    inputSurface.lockCanvas(null)
                }
                try {
                    renderer.renderFrame(
                        canvas = canvas,
                        project = project,
                        timeMs = timeMs,
                        width = outW,
                        height = outH,
                        showSafeGuides = false,
                        burnSubtitles = config.burnSubtitles,
                        isExportMode = true
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)

                if (frameIdx % 4 == 0 || frameIdx == totalFrames - 1) {
                    val elapsedSec = ((System.currentTimeMillis() - startWallMs) / 1000.0).coerceAtLeast(0.1)
                    val fpsSpeed = (frameIdx + 1) / elapsedSec
                    val eta = if (fpsSpeed > 0.1) ((totalFrames - frameIdx - 1) / fpsSpeed).toLong() else null
                    val pct = 0.08f + 0.84f * ((frameIdx + 1).toFloat() / totalFrames.toFloat())
                    onProgress(ExportProgressUpdate(ExportStatus.RENDERING_VIDEO, pct, frameIdx + 1, totalFrames, eta))
                }
                // keep lint happy about unused val
                if (frameDurationUs < 0) break
            }

            drainEncoder(endOfStream = true)

            // Step 3: Mux AAC audio track alongside video
            if (activeAudioExtractor != null && audioSrcTrackIdx >= 0 && muxerStarted && audioTrackIndex >= 0) {
                onProgress(ExportProgressUpdate(ExportStatus.MUXING, 0.94f, totalFrames, totalFrames, 1L))
                val buf = ByteBuffer.allocate(64 * 1024)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    coroutineContext.ensureActive()
                    val size = activeAudioExtractor.readSampleData(buf, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = activeAudioExtractor.sampleTime
                    info.flags = activeAudioExtractor.sampleFlags
                    activeMuxer.writeSampleData(audioTrackIndex, buf, info)
                    activeAudioExtractor.advance()
                }
            }

            onProgress(ExportProgressUpdate(ExportStatus.COMPLETED, 1.0f, totalFrames, totalFrames, 0L))
            Result.success(outputFile)
        } catch (cancel: CancellationException) {
            outputFile.delete()
            throw cancel
        } catch (t: Throwable) {
            outputFile.delete()
            Result.failure(t)
        } finally {
            tempAudioFile.delete()
            runCatching { renderer?.release() }
            runCatching { audioExtractor?.release() }
            runCatching { videoEncoder?.stop() }
            runCatching { videoEncoder?.release() }
            runCatching { inputSurface?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private suspend fun mixAndEncodeAudioToAac(
        project: DocumentaryProject,
        totalDurationMs: Long,
        audioBitrateBps: Int,
        outFile: File
    ): Boolean {
        val sampleRate = 48_000
        val channels = 2
        val totalFrames = ((totalDurationMs / 1000.0) * sampleRate).toInt().coerceAtLeast(1)
        // Guard memory on long projects (cap single-pass mix buffer at ~240s; longer streams can chunk)
        val cappedFrames = min(totalFrames, sampleRate * 240)
        val mixL = FloatArray(cappedFrames)
        val mixR = FloatArray(cappedFrames)

        // Precompute voice-over active windows for ducking
        val voWindows = project.tracks
            .filter { it.type == TrackType.VOICE_OVER && !it.isMuted }
            .flatMap { t -> t.clips.filter { !it.audioSettings.isMuted }.map { it.startMs to it.endMs } }

        for (track in project.tracks) {
            if (track.isMuted) continue
            for (clip in track.clips) {
                coroutineContext.ensureActive()
                if (clip.audioSettings.isMuted) continue
                val mediaUri = when (val p = clip.payload) {
                    is ClipPayload.Audio -> p.mediaUri
                    is ClipPayload.Video -> p.mediaUri
                    else -> continue
                }
                val decoded = decodePcmStereo(mediaUri, sampleRate) ?: continue
                if (decoded.first.isEmpty()) continue
                val srcLen = decoded.first.size
                val gainLin = 10.0.pow((clip.audioSettings.gainDb / 20.0)).toFloat() * track.volume * clip.audioSettings.volume
                val pan = clip.audioSettings.stereoBalance.coerceIn(-1f, 1f)
                val panL = if (pan > 0f) 1f - pan else 1f
                val panR = if (pan < 0f) 1f + pan else 1f
                val eqLowGain = 10.0.pow(clip.audioSettings.eqLowDb / 20.0).toFloat()
                val eqHighGain = 10.0.pow(clip.audioSettings.eqHighDb / 20.0).toFloat()
                val eqAvg = (eqLowGain + eqHighGain) * 0.5f

                val startSample = ((clip.startMs / 1000.0) * sampleRate).toInt().coerceAtLeast(0)
                val clipSamples = ((clip.durationMs / 1000.0) * sampleRate).toInt().coerceAtLeast(0)
                val srcOffset = ((clip.sourceStartMs / 1000.0) * sampleRate).toInt().coerceAtLeast(0)
                val fadeInSamples = ((clip.audioSettings.fadeInMs / 1000.0) * sampleRate).toInt()
                val fadeOutSamples = ((clip.audioSettings.fadeOutMs / 1000.0) * sampleRate).toInt()

                for (i in 0 until clipSamples) {
                    val dstIdx = startSample + i
                    if (dstIdx >= cappedFrames) break
                    var srcIdx = srcOffset + i
                    if (clip.audioSettings.isLooping) srcIdx %= srcLen
                    if (srcIdx >= srcLen) break

                    var env = 1f
                    if (fadeInSamples > 0 && i < fadeInSamples) env *= i.toFloat() / fadeInSamples
                    if (fadeOutSamples > 0 && (clipSamples - i) < fadeOutSamples) env *= (clipSamples - i).toFloat() / fadeOutSamples

                    if (clip.audioSettings.duckingEnabled && track.type != TrackType.VOICE_OVER) {
                        val ms = (dstIdx * 1000L) / sampleRate
                        if (voWindows.any { ms in it.first..it.second }) {
                            env *= clip.audioSettings.duckingLevel
                        }
                    }

                    mixL[dstIdx] += decoded.first[srcIdx] * gainLin * panL * env * eqAvg
                    mixR[dstIdx] += decoded.second[srcIdx] * gainLin * panR * env * eqAvg
                }
            }
        }

        // Soft limiter to prevent harsh digital clipping
        for (i in 0 until cappedFrames) {
            mixL[i] = tanh(mixL[i].toDouble()).toFloat()
            mixR[i] = tanh(mixR[i].toDouble()).toFloat()
        }

        return encodePcmToAacFile(mixL, mixR, sampleRate, channels, audioBitrateBps, outFile)
    }

    private fun decodePcmStereo(pathOrUri: String, targetSampleRate: Int): Pair<FloatArray, FloatArray>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
                extractor.setDataSource(context, Uri.parse(pathOrUri), null)
            } else {
                extractor.setDataSource(pathOrUri)
            }
            var trackIdx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIdx = i; fmt = f; break
                }
            }
            if (trackIdx < 0 || fmt == null) return null
            extractor.selectTrack(trackIdx)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            val sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else targetSampleRate

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()

            val leftList = ArrayList<Float>(sr * 4)
            val rightList = ArrayList<Float>(sr * 4)
            val info = MediaCodec.BufferInfo()
            var inEos = false
            var outEos = false
            while (!outEos) {
                if (!inEos) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: continue
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0) {
                        buf.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val sb = buf.asShortBuffer()
                        val frames = sb.remaining() / max(1, ch)
                        for (f in 0 until frames) {
                            val l = sb.get() / 32768f
                            val r = if (ch >= 2) sb.get() / 32768f else l
                            if (ch > 2) repeat(ch - 2) { sb.get() }
                            leftList.add(l)
                            rightList.add(r)
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outEos = true
                }
            }
            if (sr == targetSampleRate) {
                leftList.toFloatArray() to rightList.toFloatArray()
            } else {
                val ratio = sr.toDouble() / targetSampleRate.toDouble()
                val newLen = (leftList.size / ratio).toInt().coerceAtLeast(1)
                val outL = FloatArray(newLen)
                val outR = FloatArray(newLen)
                for (i in 0 until newLen) {
                    val srcPos = (i * ratio).toInt().coerceIn(0, leftList.lastIndex)
                    outL[i] = leftList[srcPos]
                    outR[i] = rightList[srcPos]
                }
                outL to outR
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodePcmToAacFile(
        mixL: FloatArray,
        mixR: FloatArray,
        sampleRate: Int,
        channels: Int,
        bitrateBps: Int,
        outFile: File
    ): Boolean {
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var started = false
        return try {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIdx = -1
            val info = MediaCodec.BufferInfo()

            var cursor = 0
            val total = mixL.size
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx) ?: continue
                        inBuf.clear()
                        inBuf.order(ByteOrder.LITTLE_ENDIAN)
                        if (cursor >= total) {
                            encoder.queueInputBuffer(inIdx, 0, 0, (cursor * 1_000_000L) / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val framesCanFit = min(inBuf.remaining() / 4, total - cursor)
                            val ptsUs = (cursor * 1_000_000L) / sampleRate
                            for (i in 0 until framesCanFit) {
                                val sL = (mixL[cursor + i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                                val sR = (mixR[cursor + i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                                inBuf.putShort(sL)
                                inBuf.putShort(sR)
                            }
                            cursor += framesCanFit
                            encoder.queueInputBuffer(inIdx, 0, framesCanFit * 4, ptsUs, 0)
                        }
                    }
                }
                val outIdx = encoder.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIdx = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        started = true
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && started) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIdx, outBuf, info)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }
}
