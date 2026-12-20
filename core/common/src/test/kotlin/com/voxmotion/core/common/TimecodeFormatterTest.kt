package com.voxmotion.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class TimecodeFormatterTest {
    @Test
    fun formatTimecode_andDuration_andBytes() {
        assertEquals("01:05.15", TimecodeFormatter.formatTimecode(65_500L, 30))
        assertEquals("01:00:02.00", TimecodeFormatter.formatTimecode(3_602_000L, 30))
        assertEquals("2:05", TimecodeFormatter.formatDurationShort(125_000L))
        assertEquals("1.5 MB", TimecodeFormatter.formatBytes(1_572_864L))
    }
}
