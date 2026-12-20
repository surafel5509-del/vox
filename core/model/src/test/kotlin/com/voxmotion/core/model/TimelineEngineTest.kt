package com.voxmotion.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineEngineTest {

    private fun sampleProject(): DocumentaryProject {
        val base = DocumentaryProject(title = "Test Doc")
        val clip = TimelineClip(
            id = "c1",
            trackId = "trk_text",
            label = "Title",
            startMs = 1000L,
            durationMs = 4000L,
            payload = ClipPayload.Text(TextClipData(text = "Hello"))
        )
        return TimelineEngine.addClip(base, "trk_text", clip)
    }

    @Test
    fun addClip_placesClipAndComputesDuration() {
        val p = sampleProject()
        assertEquals(5000L, p.totalDurationMs)
        assertEquals(1, p.clipCount)
        assertNotNull(p.findClip("c1"))
    }

    @Test
    fun splitClipAt_splitsDurationSourceOffsetAndKeyframes() {
        var p = sampleProject()
        p = TimelineEngine.upsertKeyframe(p, "c1", AnimatableProperty.OPACITY, 500L, 0.2f)
        p = TimelineEngine.upsertKeyframe(p, "c1", AnimatableProperty.OPACITY, 3000L, 0.9f)

        val split = TimelineEngine.splitClipAt(p, "c1", 2500L)
        val textClips = split.tracks.first { it.id == "trk_text" }.clips
        assertEquals(2, textClips.size)
        assertEquals(1000L, textClips[0].startMs)
        assertEquals(1500L, textClips[0].durationMs)
        assertEquals(2500L, textClips[1].startMs)
        assertEquals(2500L, textClips[1].durationMs)
        assertEquals(1500L, textClips[1].sourceStartMs)
        // Right clip keyframe shifted relative to new clip start (3000 - 1500 = 1500)
        assertEquals(1500L, textClips[1].keyframes.first().keyframes.first().timeMs)
    }

    @Test
    fun trimClipStartAndEnd_respectsMinDurationAndUpdatesBounds() {
        val p = sampleProject()
        val trimmedStart = TimelineEngine.trimClipStart(p, "c1", 2000L)
        val cAfterStart = trimmedStart.findClip("c1")!!.second
        assertEquals(2000L, cAfterStart.startMs)
        assertEquals(3000L, cAfterStart.durationMs)
        assertEquals(1000L, cAfterStart.sourceStartMs)

        val trimmedEnd = TimelineEngine.trimClipEnd(trimmedStart, "c1", 2020L)
        val cAfterEnd = trimmedEnd.findClip("c1")!!.second
        assertEquals(TimelineEngine.MIN_CLIP_DURATION_MS, cAfterEnd.durationMs)
    }

    @Test
    fun lockedTrack_blocksMoveAndDelete() {
        val locked = TimelineEngine.toggleTrackLock(sampleProject(), "trk_text")
        val afterDelete = TimelineEngine.deleteClip(locked, "c1")
        assertEquals(1, afterDelete.clipCount)
        val afterMove = TimelineEngine.moveClip(locked, "c1", newStartMs = 3000L)
        assertEquals(1000L, afterMove.findClip("c1")!!.second.startMs)
    }

    @Test
    fun snapToPlayhead_snapsWithinThreshold() {
        val p = sampleProject()
        val snapped = TimelineEngine.findSnapTimeMs(p, candidateMs = 4920L, playheadMs = 2000L)
        assertEquals(5000L, snapped)
    }

    @Test
    fun moveClipAndDuplicate_updatesPositionsCorrectly() {
        val p = sampleProject()
        val moved = TimelineEngine.moveClip(p, "c1", newStartMs = 2500L, snap = false)
        assertEquals(2500L, moved.findClip("c1")!!.second.startMs)
        val duped = TimelineEngine.duplicateClip(moved, "c1")
        assertEquals(2, duped.clipCount)
        assertFalse(duped.tracks.first { it.id == "trk_text" }.clips[0].id == duped.tracks.first { it.id == "trk_text" }.clips[1].id)
    }

    @Test
    fun audioVoiceOverDetection_reportsActiveVo() {
        val p = sampleProject()
        val voClip = TimelineClip(
            trackId = "trk_voice_over",
            label = "Narration",
            startMs = 500L,
            durationMs = 2000L,
            payload = ClipPayload.Audio(assetId = "a1", mediaUri = "file:///vo.wav")
        )
        val withVo = TimelineEngine.addClip(p, "trk_voice_over", voClip)
        assertTrue(TimelineEngine.isVoiceOverActiveAt(withVo, 1200L))
        assertFalse(TimelineEngine.isVoiceOverActiveAt(withVo, 3000L))
    }

    @Test
    fun phase2TracksMarkersFreezeReverseCopyPasteAndKeyframes() {
        val base = DocumentaryProject(title = "Pro Timeline")
        val (withNewTrack, extraTrack) = TimelineEngine.addTrack(base, TrackType.SECONDARY_VIDEO, "B-Roll 2")
        assertEquals(13, withNewTrack.tracks.size)
        val renamed = TimelineEngine.renameTrack(withNewTrack, extraTrack.id, "Archive Overlay")
        assertEquals("Archive Overlay", renamed.tracks.first { it.id == extraTrack.id }.name)
        val removed = TimelineEngine.removeTrack(renamed, extraTrack.id)
        assertEquals(12, removed.tracks.size)

        // Video clip freeze frame + speed-aware split
        val videoClip = TimelineClip(
            id = "v1",
            trackId = "trk_main_video",
            label = "Footage",
            startMs = 0L,
            durationMs = 4000L,
            sourceDurationMs = 8000L,
            payload = ClipPayload.Video("a1", "file:///vid.mp4", playbackSpeed = 2.0f)
        )
        var p = TimelineEngine.addClip(removed, "trk_main_video", videoClip)
        val frozen = TimelineEngine.createFreezeFrameAt(p, "v1", 2000L, freezeDurationMs = 1500L)
        assertEquals(3, frozen.clipCount)
        val freezeClip = frozen.tracks.first { it.id == "trk_main_video" }.clips[1]
        assertTrue((freezeClip.payload as ClipPayload.Video).isFreezeFrame)
        assertEquals(4000L, (freezeClip.payload as ClipPayload.Video).freezeAtSourceMs)

        // Speed-aware split
        val split = TimelineEngine.splitClipAt(p, "v1", 1000L)
        val vClips = split.tracks.first { it.id == "trk_main_video" }.clips
        assertEquals(2000L, vClips[1].sourceStartMs) // 1000ms * 2x speed

        // Markers & magnetic snap
        p = TimelineEngine.addMarker(p, 3500L, "Beat Drop")
        assertEquals(3500L, TimelineEngine.findSnapTimeMs(p, 3420L, playheadMs = 0L))

        // Copy / paste / toggle hide
        val copied = TimelineEngine.copyClips(p, setOf("v1"))
        p = TimelineEngine.pasteClips(p, copied, 6000L)
        assertEquals(2, p.clipCount)
        p = TimelineEngine.toggleClipHidden(p, "v1")
        assertTrue(TimelineEngine.activeVisualClipsAt(p, 500L).isEmpty())

        // CapCut-style keyframe toggle + adjacent jump
        p = TimelineEngine.toggleKeyframeAt(p, "v1", AnimatableProperty.OPACITY, 500L, 0.2f)
        p = TimelineEngine.toggleKeyframeAt(p, "v1", AnimatableProperty.OPACITY, 1500L, 1.0f)
        val c1 = p.findClip("v1")!!.second
        assertTrue(TimelineEngine.hasKeyframeNear(c1, AnimatableProperty.OPACITY, 505L))
        assertEquals(1500L, TimelineEngine.findAdjacentKeyframeTimeMs(c1, AnimatableProperty.OPACITY, 500L, direction = 1))
        assertEquals(500L, TimelineEngine.findAdjacentKeyframeTimeMs(c1, AnimatableProperty.OPACITY, 1500L, direction = -1))
        p = TimelineEngine.toggleKeyframeAt(p, "v1", AnimatableProperty.OPACITY, 505L, 0.2f)
        assertFalse(TimelineEngine.hasKeyframeNear(p.findClip("v1")!!.second, AnimatableProperty.OPACITY, 505L))
    }
}
