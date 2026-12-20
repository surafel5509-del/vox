package com.voxmotion.core.media

import com.voxmotion.core.common.DispatcherProvider
import com.voxmotion.core.storage.StudioStorageManager
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

enum class BuiltInSfxPreset(
    val id: String,
    val title: String,
    val category: String,
    val durationMs: Long,
    val description: String
) {
    WHOOSH("sfx_whoosh", "Cinematic Whoosh", "Transition", 700L, "Filtered noise sweep for fast scene cuts"),
    BOOM_HIT("sfx_boom", "Documentary Boom", "Impact", 1200L, "Deep sub-bass impact for dramatic reveals"),
    RISER("sfx_riser", "Tension Riser", "Build", 1800L, "Ascending harmonic sweep into a title drop"),
    SHUTTER_CLICK("sfx_shutter", "Camera Shutter", "Archive", 220L, "Crisp mechanical photo click for evidence cards"),
    TYPEWRITER_TAP("sfx_type", "Typewriter Tap", "Editorial", 140L, "Short percussive key click for text reveals"),
    SOFT_CHIME("sfx_chime", "Atlas Chime", "Map", 900L, "Warm bell tone for pins & map milestones"),
    SUB_DROP("sfx_subdrop", "Sub Drop", "Impact", 1100L, "Descending bass pitch drop for chapter endings"),
    SOFT_SWEEP("sfx_sweep", "Air Sweep", "Transition", 600L, "Gentle high-air transition brush"),
    TENSION_PULSE("sfx_pulse", "Pulse Tick", "Build", 1500L, "Rhythmic low documentary pulse bed"),
    FILM_HUM("sfx_hum", "Projector Hum", "Archive", 2000L, "Subtle vintage reel texture for historical scenes")
}

/**
 * Generates real, playable 44.1 kHz 16-bit mono PCM WAV documentary sound effects locally
 * with zero external downloads or licensing risk.
 */
@Singleton
class SoundEffectsLibrary @Inject constructor(
    private val storageManager: StudioStorageManager,
    private val dispatchers: DispatcherProvider
) {
    val presets: List<BuiltInSfxPreset> = BuiltInSfxPreset.entries

    suspend fun getOrSynthesizeWav(preset: BuiltInSfxPreset): File = withContext(dispatchers.io) {
        val dir = File(storageManager.assetsDir, "builtin_sfx").apply { mkdirs() }
        val file = File(dir, "${preset.id}.wav")
        if (file.exists() && file.length() > 100L) return@withContext file

        val sampleRate = 44_100
        val sampleCount = ((preset.durationMs / 1000.0) * sampleRate).toInt().coerceAtLeast(1024)
        val samples = ShortArray(sampleCount)
        val rng = Random(preset.id.hashCode())
        var lpState = 0.0
        var phase = 0.0

        for (i in 0 until sampleCount) {
            val t = i.toDouble() / sampleRate
            val u = i.toDouble() / sampleCount.toDouble()
            val sample = when (preset) {
                BuiltInSfxPreset.WHOOSH -> {
                    val noise = rng.nextDouble() * 2.0 - 1.0
                    val cutoff = 0.02 + 0.45 * sin(u * PI).pow(2)
                    lpState += cutoff * (noise - lpState)
                    val env = sin(u * PI).pow(1.4)
                    lpState * env * 1.4
                }
                BuiltInSfxPreset.BOOM_HIT -> {
                    val freq = 95.0 * exp(-t * 3.2) + 32.0
                    phase += 2.0 * PI * freq / sampleRate
                    val env = exp(-t * 3.0)
                    val click = if (t < 0.015) (rng.nextDouble() * 2 - 1) * (1.0 - t / 0.015) * 0.45 else 0.0
                    (sin(phase) * env * 0.9 + click)
                }
                BuiltInSfxPreset.RISER -> {
                    val freq = 110.0 * 2.0.pow(u * 2.6)
                    phase += 2.0 * PI * freq / sampleRate
                    val noise = (rng.nextDouble() * 2 - 1) * 0.25
                    lpState += (0.04 + 0.35 * u) * (noise - lpState)
                    val env = u.pow(1.8) * (1.0 - if (u > 0.96) (u - 0.96) / 0.04 else 0.0)
                    (sin(phase) * 0.45 + lpState * 0.9) * env
                }
                BuiltInSfxPreset.SHUTTER_CLICK -> {
                    val burst1 = if (t < 0.025) (rng.nextDouble() * 2 - 1) * exp(-t * 140.0) else 0.0
                    val burst2 = if (t in 0.055..0.09) (rng.nextDouble() * 2 - 1) * exp(-(t - 0.055) * 160.0) * 0.85 else 0.0
                    (burst1 + burst2) * 0.95
                }
                BuiltInSfxPreset.TYPEWRITER_TAP -> {
                    val env = exp(-t * 85.0)
                    val tone = sin(2 * PI * 920.0 * t) * 0.35 + (rng.nextDouble() * 2 - 1) * 0.65
                    tone * env * 0.9
                }
                BuiltInSfxPreset.SOFT_CHIME -> {
                    val env = exp(-t * 4.2) * (t / 0.01).coerceAtMost(1.0)
                    (sin(2 * PI * 587.33 * t) * 0.55 + sin(2 * PI * 1174.66 * t) * 0.25 + sin(2 * PI * 1760.0 * t) * 0.1) * env
                }
                BuiltInSfxPreset.SUB_DROP -> {
                    val freq = 130.0 * exp(-t * 2.5) + 28.0
                    phase += 2.0 * PI * freq / sampleRate
                    val env = exp(-t * 1.9) * (t / 0.012).coerceAtMost(1.0)
                    sin(phase) * env * 0.92
                }
                BuiltInSfxPreset.SOFT_SWEEP -> {
                    val noise = rng.nextDouble() * 2.0 - 1.0
                    val cutoff = 0.06 + 0.22 * u
                    lpState += cutoff * (noise - lpState)
                    (noise - lpState) * sin(u * PI).pow(2) * 0.65
                }
                BuiltInSfxPreset.TENSION_PULSE -> {
                    val beatPhase = (t * 2.0) % 1.0
                    val env = exp(-beatPhase * 12.0)
                    (sin(2 * PI * 72.0 * t) * 0.7 + sin(2 * PI * 144.0 * t) * 0.2) * env * 0.85
                }
                BuiltInSfxPreset.FILM_HUM -> {
                    val flutter = 1.0 + 0.2 * sin(2 * PI * 18.0 * t)
                    val crackle = if (rng.nextDouble() > 0.996) (rng.nextDouble() * 2 - 1) * 0.65 else 0.0
                    val hum = (sin(2 * PI * 60.0 * t) * 0.12 + sin(2 * PI * 120.0 * t) * 0.07) * flutter
                    val fade = sin(u * PI).pow(0.25)
                    (hum + crackle + (rng.nextDouble() * 2 - 1) * 0.04) * fade
                }
            }
            samples[i] = (sample.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
        }
        writeMonoWav(file, samples, sampleRate)
        file
    }

    private fun writeMonoWav(file: File, samples: ShortArray, sampleRate: Int) {
        val dataSize = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray())
            putInt(dataSize)
        }.array()

        val pcmBytes = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) pcmBytes.putShort(s)

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmBytes.array())
        }
    }
}
