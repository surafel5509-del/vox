package com.voxmotion.core.rendering

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.TimelineEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Lightweight ExoPlayer pool syncing active voice-over, music, and SFX tracks during
 * interactive timeline preview. Properly released on lifecycle disposal.
 */
class MultiTrackAudioPreviewPlayer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val players = mutableMapOf<String, ExoPlayer>()

    fun syncToProject(project: DocumentaryProject, timeMs: Long, isPlaying: Boolean) {
        val active = TimelineEngine.activeAudioClipsAt(project, timeMs)
        val voActive = TimelineEngine.isVoiceOverActiveAt(project, timeMs)
        val activeIds = active.map { it.second.id }.toSet()

        // Pause inactive tracks without leaking players
        players.keys.filterNot { it in activeIds }.forEach { id ->
            players[id]?.let {
                if (it.isPlaying) it.pause()
            }
        }

        for ((track, clip) in active) {
            val uriString = when (val p = clip.payload) {
                is ClipPayload.Audio -> p.mediaUri
                is ClipPayload.Video -> p.mediaUri
                else -> continue
            }
            if (clip.audioSettings.isMuted) {
                players[clip.id]?.volume = 0f
                continue
            }

            val player = players.getOrPut(clip.id) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
                    prepare()
                }
            }

            val targetPos = (clip.sourceStartMs + (timeMs - clip.startMs)).coerceAtLeast(0L)
            if (kotlin.math.abs(player.currentPosition - targetPos) > 180L) {
                player.seekTo(targetPos)
            }

            var vol = track.volume * clip.audioSettings.volume
            if (clip.audioSettings.duckingEnabled && voActive && track.type != com.voxmotion.core.model.TrackType.VOICE_OVER) {
                vol *= clip.audioSettings.duckingLevel
            }
            val relMs = timeMs - clip.startMs
            if (clip.audioSettings.fadeInMs > 0 && relMs < clip.audioSettings.fadeInMs) {
                vol *= (relMs.toFloat() / clip.audioSettings.fadeInMs).coerceIn(0f, 1f)
            }
            val remainingMs = clip.endMs - timeMs
            if (clip.audioSettings.fadeOutMs > 0 && remainingMs < clip.audioSettings.fadeOutMs) {
                vol *= (remainingMs.toFloat() / clip.audioSettings.fadeOutMs).coerceIn(0f, 1f)
            }
            player.volume = vol.coerceIn(0f, 1f)

            if (isPlaying && !player.isPlaying) {
                player.play()
            } else if (!isPlaying && player.isPlaying) {
                player.pause()
            }
        }
    }

    fun pauseAll() {
        players.values.forEach { runCatching { it.pause() } }
    }

    fun release() {
        players.values.forEach { runCatching { it.release() } }
        players.clear()
    }
}
