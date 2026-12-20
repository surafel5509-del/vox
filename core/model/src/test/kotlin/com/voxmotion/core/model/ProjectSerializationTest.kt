package com.voxmotion.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectSerializationTest {

    @Test
    fun allTwelveTemplates_roundTripThroughJsonSerializer() {
        assertEquals(12, DocumentaryTemplatesCatalog.allTemplates.size)
        for (tpl in DocumentaryTemplatesCatalog.allTemplates) {
            val project = DocumentaryTemplatesCatalog.instantiateProject(tpl.id)
            assertEquals(12, project.tracks.size)
            assertTrue("Template ${tpl.id} must have clips", project.clipCount > 0)
            val encoded = ProjectSerializer.encode(project)
            val decoded = ProjectSerializer.decode(encoded).getOrThrow()
            assertEquals(project.id, decoded.id)
            assertEquals(project.title, decoded.title)
            assertEquals(project.clipCount, decoded.clipCount)
            assertEquals(project.totalDurationMs, decoded.totalDurationMs)
        }
    }

    @Test
    fun phase2Features_roundTripAndLegacyDecodeUpgradesTo12Tracks() {
        var proj = DocumentaryProject(title = "Phase 2 Doc")
        proj = TimelineEngine.addMarker(proj, 2500L, "Act I")
        val fxClip = TimelineClip(
            trackId = "trk_effects",
            label = "Glitch FX",
            startMs = 0L,
            durationMs = 2000L,
            payload = ClipPayload.EffectOverlay(VisualEffect(type = VisualEffectType.GLITCH, intensity = 0.7f)),
            motionPath = listOf(MotionPathPoint(0.1f, 0.2f, 0f), MotionPathPoint(0.9f, 0.8f, 1f)),
            autoOrientToPath = true,
            isHidden = false
        )
        val stkClip = TimelineClip(
            trackId = "trk_sticker",
            label = "REC",
            startMs = 500L,
            durationMs = 1500L,
            payload = ClipPayload.Sticker(StickerClipData(kind = StickerKind.REC_BADGE, label = "LIVE"))
        )
        proj = TimelineEngine.addClip(proj, "trk_effects", fxClip)
        proj = TimelineEngine.addClip(proj, "trk_sticker", stkClip)
        val decoded = ProjectSerializer.decode(ProjectSerializer.encode(proj)).getOrThrow()
        assertEquals(12, decoded.tracks.size)
        assertEquals(1, decoded.markers.size)
        assertEquals("Act I", decoded.markers.first().label)
        assertEquals(2, decoded.clipCount)

        // Legacy minimal JSON with empty tracks auto-upgrades to 12 tracks
        val legacyJson = """{"id":"leg_1","title":"Legacy Project","tracks":[]}"""
        val upgraded = ProjectSerializer.decode(legacyJson).getOrThrow()
        assertEquals(12, upgraded.tracks.size)
        assertTrue(upgraded.tracks.any { it.type == TrackType.EFFECTS })
        assertTrue(upgraded.tracks.any { it.type == TrackType.STICKER })
    }

    @Test
    fun corruptJson_returnsFailureResult() {
        assertTrue(ProjectSerializer.decode("{broken json").isFailure)
    }

    @Test
    fun undoRedoHistory_restoresAndClearsRedoOnNewPush() {
        val history = UndoRedoHistory<Int>(maxDepth = 3)
        history.push(1)
        history.push(2)
        history.push(3)
        history.push(4) // evicts 1
        assertEquals(3, history.undoDepth)

        assertEquals(4, history.undo(5))
        assertEquals(3, history.undo(4))
        assertEquals(4, history.redo(3))
        history.push(99)
        assertFalse(history.canRedo)
        assertNull(history.redo(100))
    }

    @Test
    fun aspectRatioDimensions_alwaysProduceEvenPixels() {
        val (w1, h1) = ProjectAspectRatio.LANDSCAPE_16_9.resolveDimensions(1080)
        assertEquals(1920, w1)
        assertEquals(1080, h1)
        val (w2, h2) = ProjectAspectRatio.VERTICAL_9_16.resolveDimensions(1080)
        assertEquals(1080, w2)
        assertEquals(1920, h2)
        val (w3, h3) = ProjectAspectRatio.PORTRAIT_4_5.resolveDimensions(720)
        assertTrue(w3 % 2 == 0 && h3 % 2 == 0)
        val (w4, h4) = ProjectAspectRatio.CUSTOM.resolveDimensions(1080, 1081, 1351)
        assertTrue(w4 % 2 == 0 && h4 % 2 == 0)
    }
}
