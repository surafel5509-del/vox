package com.voxmotion.core.model

import java.util.Locale

object SrtCodec {

    private val timeRegex = Regex("""(\d{2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{3})""")

    fun parse(rawSrt: String): List<SubtitleCue> {
        val normalized = rawSrt.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n").trim()
        if (normalized.isEmpty()) return emptyList()

        val blocks = normalized.split(Regex("""\n\s*\n"""))
        val cues = mutableListOf<SubtitleCue>()
        var autoIndex = 1

        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.size < 2) continue

            val timingLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timingLineIdx < 0) continue

            val match = timeRegex.find(lines[timingLineIdx]) ?: continue
            val startMs = toMillis(
                match.groupValues[1].toLong(),
                match.groupValues[2].toLong(),
                match.groupValues[3].toLong(),
                match.groupValues[4].toLong()
            )
            val endMs = toMillis(
                match.groupValues[5].toLong(),
                match.groupValues[6].toLong(),
                match.groupValues[7].toLong(),
                match.groupValues[8].toLong()
            )
            val text = lines.drop(timingLineIdx + 1).joinToString("\n").trim()
            if (text.isNotEmpty() && endMs > startMs) {
                val parsedIdx = if (timingLineIdx > 0) lines[0].trim().toIntOrNull() ?: autoIndex else autoIndex
                cues.add(
                    SubtitleCue(
                        index = parsedIdx,
                        startMs = startMs,
                        endMs = endMs,
                        text = text
                    )
                )
                autoIndex++
            }
        }
        return cues.sortedBy { it.startMs }.mapIndexed { i, cue -> cue.copy(index = i + 1) }
    }

    fun serialize(cues: List<SubtitleCue>): String {
        return cues.sortedBy { it.startMs }
            .mapIndexed { idx, cue ->
                buildString {
                    append(idx + 1).append('\n')
                    append(formatTimestamp(cue.startMs)).append(" --> ").append(formatTimestamp(cue.endMs)).append('\n')
                    append(cue.text.trim())
                }
            }
            .joinToString("\n\n") + if (cues.isNotEmpty()) "\n" else ""
    }

    fun formatTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun splitCue(cue: SubtitleCue, splitTimeMs: Long): Pair<SubtitleCue, SubtitleCue>? {
        if (splitTimeMs <= cue.startMs + 200L || splitTimeMs >= cue.endMs - 200L) return null
        val words = cue.text.trim().split(Regex("""\s+"""))
        val mid = (words.size / 2).coerceAtLeast(1)
        val firstText = if (words.size > 1) words.take(mid).joinToString(" ") else cue.text
        val secondText = if (words.size > 1) words.drop(mid).joinToString(" ") else cue.text
        return cue.copy(endMs = splitTimeMs, text = firstText) to
            SubtitleCue(index = cue.index + 1, startMs = splitTimeMs, endMs = cue.endMs, text = secondText)
    }

    private fun toMillis(h: Long, m: Long, s: Long, ms: Long): Long =
        h * 3_600_000L + m * 60_000L + s * 1_000L + ms
}
