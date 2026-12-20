package com.voxmotion.core.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class RecorderState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMs: Long = 0L,
    val amplitudeNormalized: Float = 0f,
    val outputFile: File? = null,
    val error: String? = null
)

/**
 * Real Android voice-over recorder using MediaRecorder (AAC/M4A 48kHz 128kbps).
 * Supports pause/resume, timer tracking, live amplitude metering, retake, and safe release.
 */
@Singleton
class VoiceOverRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: StudioStorageManager
) {
    private var recorder: MediaRecorder? = null
    private var activeFile: File? = null
    private var startTimestampMs: Long = 0L
    private var accumulatedMs: Long = 0L

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    fun startRecording(): Result<File> = runCatching {
        stopRecording()
        val file = storageManager.createRecordingFile()
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        r.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(48_000)
            setAudioEncodingBitRate(128_000)
            setAudioChannels(1)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = r
        activeFile = file
        startTimestampMs = System.currentTimeMillis()
        accumulatedMs = 0L
        _state.value = RecorderState(isRecording = true, isPaused = false, outputFile = file)
        file
    }.onFailure { err ->
        releaseRecorder()
        _state.value = RecorderState(error = err.message ?: "Failed to start microphone recording")
    }

    fun pauseRecording() {
        val r = recorder ?: return
        if (!_state.value.isRecording || _state.value.isPaused) return
        runCatching {
            r.pause()
            accumulatedMs += System.currentTimeMillis() - startTimestampMs
            _state.value = _state.value.copy(isPaused = true, elapsedMs = accumulatedMs, amplitudeNormalized = 0f)
        }
    }

    fun resumeRecording() {
        val r = recorder ?: return
        if (!_state.value.isRecording || !_state.value.isPaused) return
        runCatching {
            r.resume()
            startTimestampMs = System.currentTimeMillis()
            _state.value = _state.value.copy(isPaused = false)
        }
    }

    fun pollMeter(): RecorderState {
        val current = _state.value
        if (!current.isRecording) return current
        val elapsed = if (current.isPaused) accumulatedMs else accumulatedMs + (System.currentTimeMillis() - startTimestampMs)
        val amp = if (current.isPaused) 0f else runCatching { ((recorder?.maxAmplitude ?: 0) / 32767f).coerceIn(0f, 1f) }.getOrDefault(0f)
        val updated = current.copy(elapsedMs = elapsed, amplitudeNormalized = amp)
        _state.value = updated
        return updated
    }

    fun stopRecording(): File? {
        val file = activeFile
        val elapsed = if (_state.value.isRecording && !_state.value.isPaused) {
            accumulatedMs + (System.currentTimeMillis() - startTimestampMs)
        } else accumulatedMs
        runCatching { recorder?.stop() }
        releaseRecorder()
        activeFile = null
        _state.value = RecorderState(
            isRecording = false,
            isPaused = false,
            elapsedMs = elapsed,
            outputFile = file?.takeIf { it.exists() && it.length() > 0L }
        )
        return _state.value.outputFile
    }

    fun discardLastRecording() {
        stopRecording()?.delete()
        _state.value = RecorderState()
    }

    private fun releaseRecorder() {
        runCatching { recorder?.release() }
        recorder = null
    }
}
