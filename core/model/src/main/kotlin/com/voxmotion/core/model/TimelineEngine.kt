package com.voxmotion.core.model

import kotlin.math.abs
import kotlin.math.roundToLong

object TimelineEngine {

    const val MIN_CLIP_DURATION_MS = 100L
    const val DEFAULT_SNAP_THRESHOLD_MS = 180L

    fun quantizeToFrame(timeMs: Long, fps: Int): Long {
        val frameMs = 1000.0 / fps.coerceIn(15, 60)
        return ((timeMs / frameMs).roundToLong() * frameMs).roundToLong().coerceAtLeast(0L)
    }

    fun findSnapTimeMs(
        project: DocumentaryProject,
        candidateMs: Long,
        playheadMs: Long,
        excludingClipId: String? = null,
        thresholdMs: Long = DEFAULT_SNAP_THRESHOLD_MS
    ): Long {
        if (!project.settings.snappingEnabled) return candidateMs.coerceAtLeast(0L)
        val targets = mutableListOf(0L, playheadMs)
        project.tracks.forEach { track ->
            track.clips.forEach { clip ->
                if (clip.id != excludingClipId) {
                    targets.add(clip.startMs)
                    targets.add(clip.endMs)
                }
            }
        }
        val nearest = targets.minByOrNull { abs(it - candidateMs) } ?: return candidateMs.coerceAtLeast(0L)
        return if (abs(nearest - candidateMs) <= thresholdMs) nearest.coerceAtLeast(0L) else candidateMs.coerceAtLeast(0L)
    }

    fun addClip(project: DocumentaryProject, trackId: String, clip: TimelineClip): DocumentaryProject {
        val updatedTracks = project.tracks.map { track ->
            if (track.id == trackId && !track.isLocked) {
                val safeClip = clip.copy(
                    trackId = trackId,
                    startMs = clip.startMs.coerceAtLeast(0L),
                    durationMs = clip.durationMs.coerceAtLeast(MIN_CLIP_DURATION_MS)
                )
                track.copy(clips = (track.clips + safeClip).sortedBy { it.startMs })
            } else track
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun moveClip(
        project: DocumentaryProject,
        clipId: String,
        targetTrackId: String? = null,
        newStartMs: Long,
        playheadMs: Long = 0L,
        snap: Boolean = true
    ): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (srcTrack, clip) = found
        if (srcTrack.isLocked || clip.isLocked) return project
        val destTrackId = targetTrackId ?: srcTrack.id
        val destTrack = project.tracks.firstOrNull { it.id == destTrackId } ?: return project
        if (destTrack.isLocked) return project

        val rawStart = newStartMs.coerceAtLeast(0L)
        val snappedStart = if (snap) findSnapTimeMs(project, rawStart, playheadMs, excludingClipId = clipId) else rawStart
        val quantized = quantizeToFrame(snappedStart, project.settings.fps)
        val moved = clip.copy(trackId = destTrack.id, startMs = quantized)

        val updatedTracks = project.tracks.map { track ->
            val without = if (track.id == srcTrack.id) track.clips.filterNot { it.id == clipId } else track.clips
            val withMoved = if (track.id == destTrack.id) (without + moved).sortedBy { it.startMs } else without
            track.copy(clips = withMoved)
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun trimClipStart(project: DocumentaryProject, clipId: String, newStartMs: Long): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked || clip.isLocked) return project

        val maxStart = clip.endMs - MIN_CLIP_DURATION_MS
        val clampedStart = newStartMs.coerceIn(0L, maxStart)
        val delta = clampedStart - clip.startMs
        val newDuration = clip.durationMs - delta
        val newSourceStart = (clip.sourceStartMs + delta).coerceAtLeast(0L)
        val shiftedKeyframes = clip.keyframes.map { kfTrack ->
            kfTrack.copy(
                keyframes = kfTrack.keyframes
                    .map { kf -> kf.copy(timeMs = (kf.timeMs - delta).coerceIn(0L, newDuration)) }
            )
        }
        val trimmed = clip.copy(
            startMs = clampedStart,
            durationMs = newDuration,
            sourceStartMs = newSourceStart,
            keyframes = shiftedKeyframes
        )
        return replaceClip(project, trimmed)
    }

    fun trimClipEnd(project: DocumentaryProject, clipId: String, newEndMs: Long): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked || clip.isLocked) return project

        val minEnd = clip.startMs + MIN_CLIP_DURATION_MS
        val clampedEnd = newEndMs.coerceAtLeast(minEnd)
        val newDuration = clampedEnd - clip.startMs
        val clampedKeyframes = clip.keyframes.map { kfTrack ->
            kfTrack.copy(keyframes = kfTrack.keyframes.filter { it.timeMs <= newDuration })
        }
        val trimmed = clip.copy(
            durationMs = newDuration,
            keyframes = clampedKeyframes
        )
        return replaceClip(project, trimmed)
    }

    fun splitClipAt(project: DocumentaryProject, clipId: String, splitTimeMs: Long): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked || clip.isLocked) return project

        val relSplit = splitTimeMs - clip.startMs
        if (relSplit < MIN_CLIP_DURATION_MS || (clip.durationMs - relSplit) < MIN_CLIP_DURATION_MS) {
            return project
        }

        val leftKf = clip.keyframes.map { t ->
            t.copy(keyframes = t.keyframes.filter { it.timeMs <= relSplit })
        }
        val rightKf = clip.keyframes.map { t ->
            t.copy(keyframes = t.keyframes.filter { it.timeMs >= relSplit }.map { it.copy(id = newId("kf"), timeMs = it.timeMs - relSplit) })
        }

        val left = clip.copy(
            durationMs = relSplit,
            keyframes = leftKf,
            transitionOut = null,
            presetOut = null
        )
        val right = clip.copy(
            id = newId("clp"),
            label = "${clip.label} (2)",
            startMs = splitTimeMs,
            durationMs = clip.durationMs - relSplit,
            sourceStartMs = clip.sourceStartMs + relSplit,
            keyframes = rightKf,
            transitionIn = null,
            presetIn = null
        )

        val updatedTracks = project.tracks.map { t ->
            if (t.id == track.id) {
                t.copy(clips = (t.clips.filterNot { it.id == clipId } + left + right).sortedBy { it.startMs })
            } else t
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun duplicateClip(project: DocumentaryProject, clipId: String): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked) return project
        val copy = clip.copy(
            id = newId("clp"),
            label = "${clip.label} Copy",
            startMs = clip.endMs,
            keyframes = clip.keyframes.map { t -> t.copy(keyframes = t.keyframes.map { it.copy(id = newId("kf")) }) }
        )
        return addClip(project, track.id, copy)
    }

    fun deleteClip(project: DocumentaryProject, clipId: String): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked || clip.isLocked) return project
        val updatedTracks = project.tracks.map { t ->
            if (t.id == track.id) t.copy(clips = t.clips.filterNot { it.id == clipId }) else t
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun replaceClip(project: DocumentaryProject, updatedClip: TimelineClip): DocumentaryProject {
        val updatedTracks = project.tracks.map { track ->
            if (track.clips.any { it.id == updatedClip.id }) {
                track.copy(clips = track.clips.map { if (it.id == updatedClip.id) updatedClip else it }.sortedBy { it.startMs })
            } else track
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun toggleTrackLock(project: DocumentaryProject, trackId: String): DocumentaryProject =
        updateTrack(project, trackId) { it.copy(isLocked = !it.isLocked) }

    fun toggleTrackHidden(project: DocumentaryProject, trackId: String): DocumentaryProject =
        updateTrack(project, trackId) { it.copy(isHidden = !it.isHidden) }

    fun toggleTrackMuted(project: DocumentaryProject, trackId: String): DocumentaryProject =
        updateTrack(project, trackId) { it.copy(isMuted = !it.isMuted) }

    fun moveTrackZOrder(project: DocumentaryProject, trackId: String, delta: Int): DocumentaryProject {
        val ordered = project.tracks.sortedBy { it.zOrder }.toMutableList()
        val idx = ordered.indexOfFirst { it.id == trackId }
        if (idx < 0) return project
        val newIdx = (idx + delta).coerceIn(0, ordered.lastIndex)
        if (idx == newIdx) return project
        val item = ordered.removeAt(idx)
        ordered.add(newIdx, item)
        val reassigned = ordered.mapIndexed { i, track -> track.copy(zOrder = i + 1) }
        return project.copy(tracks = reassigned, updatedAtMs = System.currentTimeMillis())
    }

    fun upsertKeyframe(
        project: DocumentaryProject,
        clipId: String,
        property: AnimatableProperty,
        timeMs: Long,
        value: Float,
        easing: EasingType = EasingType.EASE_IN_OUT,
        bezier: CubicBezierParams = CubicBezierParams()
    ): DocumentaryProject {
        val (_, clip) = project.findClip(clipId) ?: return project
        val safeTime = timeMs.coerceIn(0L, clip.durationMs)
        val existingTrack = clip.keyframes.firstOrNull { it.property == property }
        val newKf = Keyframe(timeMs = safeTime, value = value, easing = easing, bezier = bezier)
        val nextTrack = if (existingTrack == null) {
            KeyframeTrack(property = property, keyframes = listOf(newKf))
        } else {
            val filtered = existingTrack.keyframes.filterNot { abs(it.timeMs - safeTime) <= 20L }
            existingTrack.copy(keyframes = (filtered + newKf).sortedBy { it.timeMs })
        }
        val nextKeyframes = clip.keyframes.filterNot { it.property == property } + nextTrack
        return replaceClip(project, clip.copy(keyframes = nextKeyframes))
    }

    fun deleteKeyframe(
        project: DocumentaryProject,
        clipId: String,
        property: AnimatableProperty,
        keyframeId: String
    ): DocumentaryProject {
        val (_, clip) = project.findClip(clipId) ?: return project
        val nextKeyframes = clip.keyframes.mapNotNull { track ->
            if (track.property == property) {
                val remaining = track.keyframes.filterNot { it.id == keyframeId }
                if (remaining.isEmpty()) null else track.copy(keyframes = remaining)
            } else track
        }
        return replaceClip(project, clip.copy(keyframes = nextKeyframes))
    }

    fun activeVisualClipsAt(project: DocumentaryProject, timeMs: Long): List<TimelineClip> {
        return project.tracks
            .filter { !it.type.isAudioTrack && !it.isHidden }
            .sortedBy { it.zOrder }
            .flatMap { track ->
                track.clips.filter { timeMs in it.startMs until it.endMs }
            }
    }

    fun activeAudioClipsAt(project: DocumentaryProject, timeMs: Long): List<Pair<TimelineTrack, TimelineClip>> {
        return project.tracks
            .filter { !it.isMuted }
            .flatMap { track ->
                track.clips
                    .filter { clip ->
                        timeMs in clip.startMs until clip.endMs &&
                            (track.type.isAudioTrack || clip.payload is ClipPayload.Video)
                    }
                    .map { track to it }
            }
    }

    fun isVoiceOverActiveAt(project: DocumentaryProject, timeMs: Long): Boolean {
        return project.tracks
            .filter { it.type == TrackType.VOICE_OVER && !it.isMuted }
            .any { track -> track.clips.any { !it.audioSettings.isMuted && timeMs in it.startMs until it.endMs } }
    }

    private fun updateTrack(
        project: DocumentaryProject,
        trackId: String,
        transform: (TimelineTrack) -> TimelineTrack
    ): DocumentaryProject {
        return project.copy(
            tracks = project.tracks.map { if (it.id == trackId) transform(it) else it },
            updatedAtMs = System.currentTimeMillis()
        )
    }
}
