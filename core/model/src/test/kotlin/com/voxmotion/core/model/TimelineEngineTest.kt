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
}
