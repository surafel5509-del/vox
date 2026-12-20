package com.voxmotion.core.common

import java.util.Locale

object TimecodeFormatter {
    fun formatTimecode(ms: Long, fps: Int = 30): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSeconds = safe / 1000L
        val minutes = (totalSeconds % 3600L) / 60L
        val hours = totalSeconds / 3600L
        val seconds = totalSeconds % 60L
        val frame = (((safe % 1000L) / 1000.0) * fps.coerceIn(1, 60)).toInt()
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d.%02d", hours, minutes, seconds, frame)
        } else {
            String.format(Locale.US, "%02d:%02d.%02d", minutes, seconds, frame)
        }
    }

    fun formatDurationShort(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSec = safe / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        return if (m >= 60) {
            String.format(Locale.US, "%d:%02d:%02d", m / 60, m % 60, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1_073_741_824 -> String.format(Locale.US, "%.2f GB", b / 1_073_741_824)
            b >= 1_048_576 -> String.format(Locale.US, "%.1f MB", b / 1_048_576)
            b >= 1024 -> String.format(Locale.US, "%.1f KB", b / 1024)
            else -> "${bytes.coerceAtLeast(0L)} B"
        }
    }
}
