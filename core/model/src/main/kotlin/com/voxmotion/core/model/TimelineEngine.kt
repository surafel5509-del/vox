package com.voxmotion.core.model

import kotlin.math.abs
import kotlin.math.roundToLong

object TimelineEngine {

    const val MIN_CLIP_DURATION_MS = 100L
    const val DEFAULT_SNAP_THRESHOLD_MS = 180L
    const val KEYFRAME_PROXIMITY_MS = 25L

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
        project.markers.forEach { targets.add(it.timeMs) }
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

    fun addTrack(project: DocumentaryProject, type: TrackType, name: String? = null): Pair<DocumentaryProject, TimelineTrack> {
        val countSame = project.tracks.count { it.type == type }
        val maxZ = project.tracks.maxOfOrNull { it.zOrder } ?: 0
        val newTrack = TimelineTrack(
            id = newId("trk_${type.name.lowercase().take(4)}"),
            type = type,
            name = name?.trim()?.takeIf { it.isNotEmpty() } ?: "${type.displayName} ${countSame + 1}",
            zOrder = maxZ + 1
        )
        return project.copy(
            tracks = project.tracks + newTrack,
            updatedAtMs = System.currentTimeMillis()
        ) to newTrack
    }

    fun removeTrack(project: DocumentaryProject, trackId: String): DocumentaryProject {
        if (project.tracks.size <= 1) return project
        val target = project.tracks.firstOrNull { it.id == trackId } ?: return project
        if (target.isLocked) return project
        val remaining = project.tracks.filterNot { it.id == trackId }
            .sortedBy { it.zOrder }
            .mapIndexed { idx, t -> t.copy(zOrder = idx + 1) }
        return project.copy(tracks = remaining, updatedAtMs = System.currentTimeMillis())
    }

    fun renameTrack(project: DocumentaryProject, trackId: String, name: String): DocumentaryProject =
        updateTrack(project, trackId) { it.copy(name = name.trim().ifEmpty { it.name }) }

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

    fun moveClipsByDelta(
        project: DocumentaryProject,
        clipIds: Set<String>,
        deltaMs: Long
    ): DocumentaryProject {
        var next = project
        for (id in clipIds) {
            val found = next.findClip(id) ?: continue
            val (track, clip) = found
            if (track.isLocked || clip.isLocked) continue
            next = moveClip(next, id, newStartMs = (clip.startMs + deltaMs).coerceAtLeast(0L), snap = false)
        }
        return next
    }

    fun trimClipStart(project: DocumentaryProject, clipId: String, newStartMs: Long): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked || clip.isLocked) return project

        val maxStart = clip.endMs - MIN_CLIP_DURATION_MS
        val clampedStart = newStartMs.coerceIn(0L, maxStart)
        val delta = clampedStart - clip.startMs
        val newDuration = clip.durationMs - delta
        val speed = (clip.payload as? ClipPayload.Video)?.playbackSpeed?.coerceIn(0.1f, 8f) ?: 1f
        val isReversed = (clip.payload as? ClipPayload.Video)?.isReversed ?: false
        val newSourceStart = if (isReversed) clip.sourceStartMs else (clip.sourceStartMs + (delta * speed).toLong()).coerceAtLeast(0L)
        val shiftedKeyframes = clip.keyframes.map { kfTrack ->
            kfTrack.copy(
                keyframes = kfTrack.keyframes
                    .map { kf -> kf.copy(timeMs = (kf.timeMs - delta).coerceIn(0L, newDuration)) }
            )
        }
        val shiftedEffects = clip.effects.map { fx ->
            fx.copy(keyframes = fx.keyframes.map { kf -> kf.copy(timeMs = (kf.timeMs - delta).coerceIn(0L, newDuration)) })
        }
        val trimmed = clip.copy(
            startMs = clampedStart,
            durationMs = newDuration,
            sourceStartMs = newSourceStart,
            keyframes = shiftedKeyframes,
            effects = shiftedEffects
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
        val clampedEffects = clip.effects.map { fx ->
            fx.copy(keyframes = fx.keyframes.filter { it.timeMs <= newDuration })
        }
        val trimmed = clip.copy(
            durationMs = newDuration,
            keyframes = clampedKeyframes,
            effects = clampedEffects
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

        val speed = (clip.payload as? ClipPayload.Video)?.playbackSpeed?.coerceIn(0.1f, 8f) ?: 1f
        val isReversed = (clip.payload as? ClipPayload.Video)?.isReversed ?: false
        val rightSourceStart = if (isReversed) {
            clip.sourceStartMs
        } else {
            clip.sourceStartMs + (relSplit * speed).toLong()
        }

        val leftKf = clip.keyframes.map { t ->
            t.copy(keyframes = t.keyframes.filter { it.timeMs <= relSplit })
        }
        val rightKf = clip.keyframes.map { t ->
            t.copy(keyframes = t.keyframes.filter { it.timeMs >= relSplit }.map { it.copy(id = newId("kf"), timeMs = it.timeMs - relSplit) })
        }

        val leftFx = clip.effects.map { fx -> fx.copy(keyframes = fx.keyframes.filter { it.timeMs <= relSplit }) }
        val rightFx = clip.effects.map { fx ->
            fx.copy(
                id = newId("fx"),
                keyframes = fx.keyframes.filter { it.timeMs >= relSplit }.map { it.copy(id = newId("kf"), timeMs = it.timeMs - relSplit) }
            )
        }

        val left = clip.copy(
            durationMs = relSplit,
            keyframes = leftKf,
            effects = leftFx,
            transitionOut = null,
            presetOut = null
        )
        val right = clip.copy(
            id = newId("clp"),
            label = "${clip.label} (2)",
            startMs = splitTimeMs,
            durationMs = clip.durationMs - relSplit,
            sourceStartMs = rightSourceStart,
            keyframes = rightKf,
            effects = rightFx,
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

    /**
     * Inserts a real freeze frame clip at [atTimeMs] inside a video clip, shifting the tail
     * portion right by [freezeDurationMs] so the frozen moment holds cleanly in place.
     */
    fun createFreezeFrameAt(
        project: DocumentaryProject,
        clipId: String,
        atTimeMs: Long,
        freezeDurationMs: Long = 2000L
    ): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        val videoPayload = clip.payload as? ClipPayload.Video ?: return project
        if (track.isLocked || clip.isLocked) return project

        val safeFreezeDur = freezeDurationMs.coerceIn(MIN_CLIP_DURATION_MS, 15_000L)
        val relMs = (atTimeMs - clip.startMs).coerceIn(0L, clip.durationMs)
        val freezeSourceMs = if (videoPayload.isReversed) {
            (clip.sourceStartMs + clip.sourceDurationMs - (relMs * videoPayload.playbackSpeed).toLong()).coerceAtLeast(0L)
        } else {
            (clip.sourceStartMs + (relMs * videoPayload.playbackSpeed).toLong()).coerceAtLeast(0L)
        }
        val freezeClip = TimelineClip(
            id = newId("frz"),
            trackId = track.id,
            label = "${clip.label} [Freeze]",
            startMs = atTimeMs,
            durationMs = safeFreezeDur,
            sourceStartMs = freezeSourceMs,
            sourceDurationMs = safeFreezeDur,
            transform = clip.transform,
            payload = videoPayload.copy(isFreezeFrame = true, freezeAtSourceMs = freezeSourceMs, playbackSpeed = 1.0f),
            effects = clip.effects.map { it.copy(id = newId("fx"), keyframes = emptyList()) },
            audioSettings = clip.audioSettings.copy(isMuted = true)
        )

        if (relMs <= MIN_CLIP_DURATION_MS || (clip.durationMs - relMs) <= MIN_CLIP_DURATION_MS) {
            // Insert right after clip if playhead is at edges
            return addClip(project, track.id, freezeClip.copy(startMs = clip.endMs))
        }

        val left = clip.copy(durationMs = relMs, transitionOut = null, presetOut = null)
        val right = clip.copy(
            id = newId("clp"),
            label = "${clip.label} (after freeze)",
            startMs = atTimeMs + safeFreezeDur,
            durationMs = clip.durationMs - relMs,
            sourceStartMs = freezeSourceMs,
            transitionIn = null,
            presetIn = null
        )
        val updatedTracks = project.tracks.map { t ->
            if (t.id == track.id) {
                t.copy(clips = (t.clips.filterNot { it.id == clipId } + left + freezeClip + right).sortedBy { it.startMs })
            } else t
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun duplicateClip(project: DocumentaryProject, clipId: String): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked) return project
        val copy = cloneClipWithFreshIds(clip, track.id, clip.endMs, "${clip.label} Copy")
        return addClip(project, track.id, copy)
    }

    fun copyClips(project: DocumentaryProject, clipIds: Set<String>): List<TimelineClip> {
        return project.tracks.flatMap { track ->
            track.clips.filter { it.id in clipIds }
        }.sortedBy { it.startMs }
    }

    fun pasteClips(
        project: DocumentaryProject,
        copied: List<TimelineClip>,
        atTimeMs: Long,
        targetTrackIdOverride: String? = null
    ): DocumentaryProject {
        if (copied.isEmpty()) return project
        val baseStart = copied.minOf { it.startMs }
        var next = project
        for (src in copied) {
            val offset = src.startMs - baseStart
            val destTrack = targetTrackIdOverride?.let { tid -> next.tracks.firstOrNull { it.id == tid } }
                ?: next.tracks.firstOrNull { it.id == src.trackId && !it.isLocked }
                ?: next.tracks.firstOrNull { !it.isLocked && it.type.isAudioTrack == (src.payload is ClipPayload.Audio) }
                ?: continue
            if (destTrack.isLocked) continue
            val pasted = cloneClipWithFreshIds(src, destTrack.id, (atTimeMs + offset).coerceAtLeast(0L), src.label)
            next = addClip(next, destTrack.id, pasted)
        }
        return next
    }

    private fun cloneClipWithFreshIds(clip: TimelineClip, trackId: String, startMs: Long, label: String): TimelineClip =
        clip.copy(
            id = newId("clp"),
            trackId = trackId,
            label = label,
            startMs = startMs,
            keyframes = clip.keyframes.map { t -> t.copy(keyframes = t.keyframes.map { it.copy(id = newId("kf")) }) },
            effects = clip.effects.map { fx -> fx.copy(id = newId("fx"), keyframes = fx.keyframes.map { it.copy(id = newId("kf")) }) }
        )

    fun deleteClip(project: DocumentaryProject, clipId: String): DocumentaryProject {
        val found = project.findClip(clipId) ?: return project
        val (track, clip) = found
        if (track.isLocked || clip.isLocked) return project
        val updatedTracks = project.tracks.map { t ->
            if (t.id == track.id) t.copy(clips = t.clips.filterNot { it.id == clipId }) else t
        }
        return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }

    fun deleteClips(project: DocumentaryProject, clipIds: Set<String>): DocumentaryProject {
        var next = project
        clipIds.forEach { id -> next = deleteClip(next, id) }
        return next
    }

    fun toggleClipLock(project: DocumentaryProject, clipId: String): DocumentaryProject {
        val (_, clip) = project.findClip(clipId) ?: return project
        return replaceClip(project, clip.copy(isLocked = !clip.isLocked))
    }

    fun toggleClipHidden(project: DocumentaryProject, clipId: String): DocumentaryProject {
        val (_, clip) = project.findClip(clipId) ?: return project
        return replaceClip(project, clip.copy(isHidden = !clip.isHidden))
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

    fun addMarker(project: DocumentaryProject, timeMs: Long, label: String = "Marker", colorArgb: Long = 0xFFF4C542): DocumentaryProject {
        val marker = TimelineMarker(timeMs = timeMs.coerceAtLeast(0L), label = label.trim().ifEmpty { "Marker" }, colorArgb = colorArgb)
        return project.copy(
            markers = (project.markers + marker).sortedBy { it.timeMs },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun updateMarker(project: DocumentaryProject, markerId: String, label: String, colorArgb: Long): DocumentaryProject {
        return project.copy(
            markers = project.markers.map { if (it.id == markerId) it.copy(label = label.trim().ifEmpty { it.label }, colorArgb = colorArgb) else it },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun deleteMarker(project: DocumentaryProject, markerId: String): DocumentaryProject {
        return project.copy(
            markers = project.markers.filterNot { it.id == markerId },
            updatedAtMs = System.currentTimeMillis()
        )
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
            val filtered = existingTrack.keyframes.filterNot { abs(it.timeMs - safeTime) <= KEYFRAME_PROXIMITY_MS }
            existingTrack.copy(keyframes = (filtered + newKf).sortedBy { it.timeMs })
        }
        val nextKeyframes = clip.keyframes.filterNot { it.property == property } + nextTrack
        return replaceClip(project, clip.copy(keyframes = nextKeyframes))
    }

    /**
     * CapCut-style toggle: removes a keyframe at [timeMs] (within proximity) if present,
     * otherwise inserts a new keyframe using the current evaluated value.
     */
    fun toggleKeyframeAt(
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
        val existing = clip.keyframes.firstOrNull { it.property == property }
            ?.keyframes?.firstOrNull { abs(it.timeMs - safeTime) <= KEYFRAME_PROXIMITY_MS }
        return if (existing != null) {
            deleteKeyframe(project, clipId, property, existing.id)
        } else {
            upsertKeyframe(project, clipId, property, safeTime, value, easing, bezier)
        }
    }

    fun hasKeyframeNear(clip: TimelineClip, property: AnimatableProperty?, timeMs: Long): Boolean {
        val tracks = if (property == null) clip.keyframes else clip.keyframes.filter { it.property == property }
        return tracks.any { t -> t.keyframes.any { abs(it.timeMs - timeMs) <= KEYFRAME_PROXIMITY_MS } }
    }

    fun findAdjacentKeyframeTimeMs(clip: TimelineClip, property: AnimatableProperty?, clipTimeMs: Long, direction: Int): Long? {
        val allTimes = (if (property == null) clip.keyframes else clip.keyframes.filter { it.property == property })
            .flatMap { t -> t.keyframes.map { it.timeMs } }
            .distinct()
            .sorted()
        return if (direction < 0) {
            allTimes.lastOrNull { it < clipTimeMs - KEYFRAME_PROXIMITY_MS }
        } else {
            allTimes.firstOrNull { it > clipTimeMs + KEYFRAME_PROXIMITY_MS }
        }
    }

    fun upsertEffectKeyframe(
        project: DocumentaryProject,
        clipId: String,
        effectType: VisualEffectType,
        timeMs: Long,
        intensity: Float,
        easing: EasingType = EasingType.EASE_IN_OUT
    ): DocumentaryProject {
        val (_, clip) = project.findClip(clipId) ?: return project
        val safeTime = timeMs.coerceIn(0L, clip.durationMs)
        val nextEffects = clip.effects.map { fx ->
            if (fx.type != effectType) fx
            else {
                val filtered = fx.keyframes.filterNot { abs(it.timeMs - safeTime) <= KEYFRAME_PROXIMITY_MS }
                fx.copy(keyframes = (filtered + Keyframe(timeMs = safeTime, value = intensity.coerceIn(0f, 1f), easing = easing)).sortedBy { it.timeMs })
            }
        }
        return replaceClip(project, clip.copy(effects = nextEffects))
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
                track.clips.filter { !it.isHidden && timeMs in it.startMs until it.endMs }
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
