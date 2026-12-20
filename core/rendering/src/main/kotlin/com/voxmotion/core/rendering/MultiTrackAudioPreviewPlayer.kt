package com.voxmotion.core.rendering

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.voxmotion.core.model.AnimationEvaluator
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TrackType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.abs

/**
 * Lightweight ExoPlayer pool syncing active voice-over, music, video & SFX tracks during
 * interactive timeline preview. Respects speed control, audio volume keyframes, fades,
 * ducking, and cleanly mutes reversed/freeze-frame video clips in live preview (reversed
 * PCM is synthesized accurately during MP4 export).
 */
class MultiTrackAudioPreviewPlayer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val players = mutableMapOf<String, ExoPlayer>()

    fun syncToProject(project: DocumentaryProject, timeMs: Long, isPlaying: Boolean) {
        val active = TimelineEngine.activeAudioClipsAt(project, timeMs)
        val voActive = TimelineEngine.isVoiceOverActiveAt(project, timeMs)
        val activeIds = active.map { it.second.id }.toSet()

        players.keys.filterNot { it in activeIds }.forEach { id ->
            players[id]?.let {
                if (it.isPlaying) it.pause()
            }
        }

        for ((track, clip) in active) {
            val videoPayload = clip.payload as? ClipPayload.Video
            val uriString = when (val p = clip.payload) {
                is ClipPayload.Audio -> p.mediaUri
                is ClipPayload.Video -> p.mediaUri
                else -> continue
            }
            if (clip.audioSettings.isMuted || videoPayload?.isFreezeFrame == true || videoPayload?.isReversed == true) {
                players[clip.id]?.let {
                    it.volume = 0f
                    if (it.isPlaying) it.pause()
                }
                continue
            }

            val player = players.getOrPut(clip.id) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
                    prepare()
                }
            }

            val speed = (videoPayload?.playbackSpeed ?: 1.0f).coerceIn(0.25f, 4.0f)
            if (abs(player.playbackParameters.speed - speed) > 0.01f) {
                player.setPlaybackParameters(PlaybackParameters(speed))
            }

            val relMs = (timeMs - clip.startMs).coerceAtLeast(0L)
            val targetPos = (clip.sourceStartMs + (relMs * speed).toLong()).coerceAtLeast(0L)
            if (abs(player.currentPosition - targetPos) > 180L) {
                player.seekTo(targetPos)
            }

            val keyframedVol = AnimationEvaluator.evaluateAudioVolume(clip, relMs)
            var vol = track.volume * keyframedVol
            if (clip.audioSettings.duckingEnabled && voActive && track.type != TrackType.VOICE_OVER) {
                vol *= clip.audioSettings.duckingLevel
            }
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
