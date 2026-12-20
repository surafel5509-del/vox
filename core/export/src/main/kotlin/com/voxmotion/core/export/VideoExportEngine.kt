package com.voxmotion.core.export

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.view.Surface
import com.voxmotion.core.media.DeviceCapabilityInspector
import com.voxmotion.core.model.AnimationEvaluator
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.ExportConfig
import com.voxmotion.core.model.ExportStatus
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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

data class ExportProgressUpdate(
    val status: ExportStatus,
    val progress: Float,
    val framesRendered: Int,
    val totalFrames: Int,
    val etaSeconds: Long?,
    val encoderUsed: String? = null
)

/**
 * Genuine multi-track MP4 rendering & export engine using Android MediaCodec (hardware
 * acceleration preferred with automatic software fallback) + Surface compositor
 * (CompositionFrameRenderer) + chunked multi-track PCM audio mixer (gain, balance,
 * fades, looping, ducking, audio volume keyframes, reverse audio, 3-band EQ filtering,
 * rumble high-pass noise gate, soft limiter) + AAC encoder + MediaMuxer.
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

        val targetRatio = config.aspectRatioOverride ?: project.settings.aspectRatio
        val (outW, outH) = targetRatio.resolveDimensions(
            config.resolution.shortSidePx,
            project.settings.customWidth,
            project.settings.customHeight
        )
        val fps = config.fps.coerceIn(24, 60)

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
                !it.audioSettings.isMuted && (track.type.isAudioTrack || (it.payload is ClipPayload.Video && !(it.payload as ClipPayload.Video).isFreezeFrame))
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

            val readyAudioFile = if (hasAudioClips) {
                onProgress(ExportProgressUpdate(ExportStatus.MIXING_AUDIO, 0.05f, 0, totalFrames, null))
                val sampleRate = if (config.audioSampleRateHz == 44_100) 44_100 else 48_000
                val channels = config.audioChannels.coerceIn(1, 2)
                val mixedOk = mixAndEncodeAudioChunked(project, totalDurationMs, sampleRate, channels, config.audioBitrateKbps * 1000, tempAudioFile)
                if (mixedOk && tempAudioFile.exists() && tempAudioFile.length() > 0L) tempAudioFile else null
            } else null

            val videoFormat = MediaFormat.createVideoFormat(config.videoCodec.mimeType, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, config.videoBitrateMbps * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            // Hardware-preferred encoder with automatic software fallback
            val (createdEncoder, encoderName) = createVideoEncoderWithFallback(config.videoCodec.mimeType, videoFormat, outW, outH, fps)
            videoEncoder = createdEncoder
            inputSurface = createdEncoder.createInputSurface()
            createdEncoder.start()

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
                    onProgress(ExportProgressUpdate(ExportStatus.RENDERING_VIDEO, pct, frameIdx + 1, totalFrames, eta, encoderName))
                }
            }

            drainEncoder(endOfStream = true)

            if (activeAudioExtractor != null && audioSrcTrackIdx >= 0 && muxerStarted && audioTrackIndex >= 0) {
                onProgress(ExportProgressUpdate(ExportStatus.MUXING, 0.94f, totalFrames, totalFrames, 1L, encoderName))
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

            onProgress(ExportProgressUpdate(ExportStatus.COMPLETED, 1.0f, totalFrames, totalFrames, 0L, encoderName))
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

    private fun createVideoEncoderWithFallback(
        mime: String,
        format: MediaFormat,
        width: Int,
        height: Int,
        fps: Int
    ): Pair<MediaCodec, String> {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val candidates = list.codecInfos.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                runCatching {
                    val vc = info.getCapabilitiesForType(mime).videoCapabilities
                    vc != null && vc.isSizeSupported(width, height) &&
                        runCatching { vc.areSizeAndRateSupported(width, height, fps.toDouble()) }.getOrDefault(true)
                }.getOrDefault(false)
        }

        val hardware = candidates.filter { !isSoftwareCodec(it) }
        val software = candidates.filter { isSoftwareCodec(it) }
        for (info in hardware + software) {
            val attempt = runCatching {
                val codec = MediaCodec.createByCodecName(info.name)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec to "${info.name} (${if (isSoftwareCodec(info)) "SW" else "HW"})"
            }.getOrNull()
            if (attempt != null) return attempt
        }
        val fallback = MediaCodec.createEncoderByType(mime)
        fallback.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        return fallback to fallback.name
    }

    private fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isSoftwareOnly
        } else {
            info.name.startsWith("OMX.google.", ignoreCase = true) || info.name.startsWith("c2.android.", ignoreCase = true)
        }
    }

    /**
     * Chunked stereo PCM mixing & AAC encoding (30-second sliding chunks).
     * Supports arbitrarily long documentaries without hitting a 240s buffer cap while
     * keeping peak memory modest (~11 MB per chunk @ 48 kHz).
     */
    private suspend fun mixAndEncodeAudioChunked(
        project: DocumentaryProject,
        totalDurationMs: Long,
        sampleRate: Int,
        channels: Int,
        audioBitrateBps: Int,
        outFile: File
    ): Boolean {
        val totalFrames = ((totalDurationMs / 1000.0) * sampleRate).toLong().coerceAtLeast(1L)
        val chunkFrames = sampleRate * 30 // 30s sliding window

        // Precompute voice-over windows for ducking
        val voWindows = project.tracks
            .filter { it.type == TrackType.VOICE_OVER && !it.isMuted }
            .flatMap { t -> t.clips.filter { !it.audioSettings.isMuted }.map { it.startMs to it.endMs } }

        // Decode referenced clips once per unique URI (bounded cache)
        val decodedCache = mutableMapOf<String, Pair<FloatArray, FloatArray>>()
        val audioClips = project.tracks
            .filter { !it.isMuted }
            .flatMap { track ->
                track.clips.filter { !it.audioSettings.isMuted }.mapNotNull { clip ->
                    val uri = when (val p = clip.payload) {
                        is ClipPayload.Audio -> p.mediaUri
                        is ClipPayload.Video -> if (p.isFreezeFrame) null else p.mediaUri
                        else -> null
                    } ?: return@mapNotNull null
                    Triple(track, clip, uri)
                }
            }
        if (audioClips.isEmpty()) return false

        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var started = false

        return try {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, audioBitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            val activeEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder = activeEncoder
            activeEncoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            activeEncoder.start()
            val activeMuxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            var trackIdx = -1
            val info = MediaCodec.BufferInfo()

            fun drainAudio(endOfStream: Boolean) {
                while (true) {
                    val outIdx = activeEncoder.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            trackIdx = activeMuxer.addTrack(activeEncoder.outputFormat)
                            activeMuxer.start()
                            started = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = activeEncoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && started) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                activeMuxer.writeSampleData(trackIdx, outBuf, info)
                            }
                            activeEncoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                        }
                    }
                }
            }

            // Simple 1-pole filter coefficients for real 3-band EQ & rumble high-pass
            val hpAlpha = exp(-2.0 * Math.PI * 85.0 / sampleRate).toFloat()
            val lpLowAlpha = (1.0 - exp(-2.0 * Math.PI * 220.0 / sampleRate)).toFloat()
            val lpHighAlpha = (1.0 - exp(-2.0 * Math.PI * 3800.0 / sampleRate)).toFloat()

            var chunkStart = 0L
            while (chunkStart < totalFrames) {
                coroutineContext.ensureActive()
                val curLen = min(chunkFrames.toLong(), totalFrames - chunkStart).toInt()
                val chunkEnd = chunkStart + curLen
                val chunkStartMs = (chunkStart * 1000L) / sampleRate
                val chunkEndMs = (chunkEnd * 1000L) / sampleRate

                val mixL = FloatArray(curLen)
                val mixR = FloatArray(curLen)

                for ((track, clip, uri) in audioClips) {
                    if (clip.endMs <= chunkStartMs || clip.startMs >= chunkEndMs) continue
                    val decoded = decodedCache.getOrPut(uri) {
                        decodePcmStereo(uri, sampleRate) ?: (FloatArray(0) to FloatArray(0))
                    }
                    if (decoded.first.isEmpty()) continue
                    val srcLen = decoded.first.size
                    val vp = clip.payload as? ClipPayload.Video
                    val speed = (vp?.playbackSpeed ?: 1.0f).coerceIn(0.25f, 4.0f)
                    val isReversed = vp?.isReversed ?: false

                    val clipStartFrame = ((clip.startMs / 1000.0) * sampleRate).toLong()
                    val clipEndFrame = ((clip.endMs / 1000.0) * sampleRate).toLong()
                    val clipLenFrames = (clipEndFrame - clipStartFrame).coerceAtLeast(1L)
                    val srcOffset = ((clip.sourceStartMs / 1000.0) * sampleRate).toLong().coerceAtLeast(0L)
                    val overlapStart = max(chunkStart, clipStartFrame)
                    val overlapEnd = min(chunkEnd, clipEndFrame)
                    if (overlapStart >= overlapEnd) continue

                    val gainDbLin = 10.0.pow(clip.audioSettings.gainDb / 20.0).toFloat() * track.volume
                    val pan = clip.audioSettings.stereoBalance.coerceIn(-1f, 1f)
                    val panL = if (pan > 0f) 1f - pan else 1f
                    val panR = if (pan < 0f) 1f + pan else 1f
                    val eqLowGain = 10.0.pow(clip.audioSettings.eqLowDb / 20.0).toFloat()
                    val eqMidGain = 10.0.pow(clip.audioSettings.eqMidDb / 20.0).toFloat()
                    val eqHighGain = 10.0.pow(clip.audioSettings.eqHighDb / 20.0).toFloat()
                    val applyEq = abs(clip.audioSettings.eqLowDb) > 0.1f || abs(clip.audioSettings.eqMidDb) > 0.1f || abs(clip.audioSettings.eqHighDb) > 0.1f

                    val fadeInFrames = ((clip.audioSettings.fadeInMs / 1000.0) * sampleRate).toLong()
                    val fadeOutFrames = ((clip.audioSettings.fadeOutMs / 1000.0) * sampleRate).toLong()
                    var lowL = 0f; var lowR = 0f
                    var midLpL = 0f; var midLpR = 0f
                    var hpPrevInL = 0f; var hpPrevInR = 0f; var hpOutL = 0f; var hpOutR = 0f

                    for (gIdx in overlapStart until overlapEnd) {
                        val relFrame = gIdx - clipStartFrame
                        val relMs = (relFrame * 1000L) / sampleRate
                        val dstIdx = (gIdx - chunkStart).toInt()
                        val scaledOffset = (relFrame * speed).toLong()
                        var srcIdxLong = if (isReversed) {
                            (srcOffset + (clipLenFrames * speed).toLong() - scaledOffset).coerceAtLeast(0L)
                        } else {
                            srcOffset + scaledOffset
                        }
                        if (clip.audioSettings.isLooping) srcIdxLong %= srcLen
                        if (srcIdxLong !in 0 until srcLen) continue
                        val srcIdx = srcIdxLong.toInt()

                        var sL = decoded.first[srcIdx]
                        var sR = decoded.second[srcIdx]

                        // Rumble high-pass + soft noise gate
                        if (clip.audioSettings.noiseReductionEnabled) {
                            hpOutL = hpAlpha * (hpOutL + sL - hpPrevInL)
                            hpOutR = hpAlpha * (hpOutR + sR - hpPrevInR)
                            hpPrevInL = sL; hpPrevInR = sR
                            sL = hpOutL; sR = hpOutR
                            val energy = max(abs(sL), abs(sR))
                            if (energy < 0.018f) {
                                val gate = (energy / 0.018f).pow(2)
                                sL *= gate; sR *= gate
                            }
                        }

                        // Real 3-band EQ filter bank (low-shelf / mid-band / high-shelf)
                        if (applyEq) {
                            lowL += lpLowAlpha * (sL - lowL); lowR += lpLowAlpha * (sR - lowR)
                            midLpL += lpHighAlpha * (sL - midLpL); midLpR += lpHighAlpha * (sR - midLpR)
                            val midL = midLpL - lowL; val midR = midLpR - lowR
                            val hiL = sL - midLpL; val hiR = sR - midLpR
                            sL = lowL * eqLowGain + midL * eqMidGain + hiL * eqHighGain
                            sR = lowR * eqLowGain + midR * eqMidGain + hiR * eqHighGain
                        }

                        // Envelope: volume keyframes, fades, ducking
                        var env = AnimationEvaluator.evaluateAudioVolume(clip, relMs)
                        if (fadeInFrames > 0 && relFrame < fadeInFrames) env *= relFrame.toFloat() / fadeInFrames
                        if (fadeOutFrames > 0 && (clipLenFrames - relFrame) < fadeOutFrames) {
                            env *= (clipLenFrames - relFrame).toFloat() / fadeOutFrames
                        }
                        if (clip.audioSettings.duckingEnabled && track.type != TrackType.VOICE_OVER) {
                            val absMs = (gIdx * 1000L) / sampleRate
                            if (voWindows.any { absMs in it.first..it.second }) env *= clip.audioSettings.duckingLevel
                        }

                        mixL[dstIdx] += sL * gainDbLin * panL * env
                        mixR[dstIdx] += sR * gainDbLin * panR * env
                    }
                }

                // Soft limiter (or clamp)
                for (i in 0 until curLen) {
                    mixL[i] = tanh(mixL[i].toDouble()).toFloat()
                    mixR[i] = tanh(mixR[i].toDouble()).toFloat()
                }

                // Feed chunk frames to AAC encoder
                var cursor = 0
                val bytesPerFrame = channels * 2
                while (cursor < curLen) {
                    val inIdx = activeEncoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = activeEncoder.getInputBuffer(inIdx) ?: continue
                        inBuf.clear(); inBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val fit = min(inBuf.remaining() / bytesPerFrame, curLen - cursor)
                        val ptsUs = ((chunkStart + cursor) * 1_000_000L) / sampleRate
                        for (i in 0 until fit) {
                            val l = (mixL[cursor + i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                            val r = (mixR[cursor + i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                            if (channels == 1) {
                                inBuf.putShort(((l + r) / 2).toShort())
                            } else {
                                inBuf.putShort(l); inBuf.putShort(r)
                            }
                        }
                        cursor += fit
                        activeEncoder.queueInputBuffer(inIdx, 0, fit * bytesPerFrame, ptsUs, 0)
                    }
                    drainAudio(endOfStream = false)
                }

                chunkStart = chunkEnd
            }

            // Signal EOS
            var eosQueued = false
            while (!eosQueued) {
                val inIdx = activeEncoder.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    activeEncoder.queueInputBuffer(inIdx, 0, 0, (totalFrames * 1_000_000L) / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                }
            }
            drainAudio(endOfStream = true)
            true
        } catch (_: Throwable) {
            false
        } finally {
            decodedCache.clear()
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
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
            var trackIdx = -1; var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) { trackIdx = i; fmt = f; break }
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
            var inEos = false; var outEos = false
            // Safety cap per source clip decode (~360s stereo) to prevent OOM on giant files
            val maxSourceSamples = sr * 360
            while (!outEos && leftList.size < maxSourceSamples) {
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
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val sb = buf.asShortBuffer()
                        val frames = sb.remaining() / max(1, ch)
                        for (f in 0 until frames) {
                            val l = sb.get() / 32768f
                            val r = if (ch >= 2) sb.get() / 32768f else l
                            if (ch > 2) repeat(ch - 2) { sb.get() }
                            leftList.add(l); rightList.add(r)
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
                val outL = FloatArray(newLen); val outR = FloatArray(newLen)
                for (i in 0 until newLen) {
                    val srcPos = (i * ratio).toInt().coerceIn(0, leftList.lastIndex)
                    outL[i] = leftList[srcPos]; outR[i] = rightList[srcPos]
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
}
