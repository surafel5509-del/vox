package com.voxmotion.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtCodecTest {

    @Test
    fun parseAndSerialize_preservesUnicodeAndAmharicText() {
        val sample = """
            1
            00:00:01,250 --> 00:00:04,500
            Welcome to VoxMotion Studio.

            2
            00:00:05,000 --> 00:00:08,750
            አዲስ አበባ የኢትዮጵያ ዋና ከተማ ናት።
        """.trimIndent()

        val cues = SrtCodec.parse(sample)
        assertEquals(2, cues.size)
        assertEquals(1250L, cues[0].startMs)
        assertEquals(4500L, cues[0].endMs)
        assertEquals("አዲስ አበባ የኢትዮጵያ ዋና ከተማ ናት።", cues[1].text)

        val reserialized = SrtCodec.serialize(cues)
        val reparsed = SrtCodec.parse(reserialized)
        assertEquals(cues.map { it.text }, reparsed.map { it.text })
        assertEquals(cues.map { it.startMs }, reparsed.map { it.startMs })
        assertEquals(cues.map { it.endMs }, reparsed.map { it.endMs })
    }

    @Test
    fun splitCue_dividesWordsAndTiming() {
        val cue = SubtitleCue(index = 1, startMs = 1000L, endMs = 5000L, text = "History leaves clues behind")
        val split = SrtCodec.splitCue(cue, 3000L)
        assertNotNull(split)
        assertEquals("History leaves", split!!.first.text)
        assertEquals("clues behind", split.second.text)
        assertEquals(3000L, split.first.endMs)
        assertEquals(3000L, split.second.startMs)
    }

    @Test
    fun formatTimestamp_padsHoursMinutesSecondsMillis() {
        assertEquals("01:02:03,045", SrtCodec.formatTimestamp(3_723_045L))
        assertTrue(SrtCodec.parse("invalid").isEmpty())
    }
}
