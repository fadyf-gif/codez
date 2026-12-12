package com.yuta4k.companion.subs

import androidx.media3.common.MimeTypes
import kotlin.math.max

object SubtitleUtil {
    /** Returns "srt", "vtt" or "ass" (SSA is treated as ass). */
    fun detect(text: String): String {
        val t = text.trimStart('﻿', ' ', '\n', '\r', '\t')
        return when {
            t.startsWith("WEBVTT") -> "vtt"
            t.contains("[Script Info]", true) || t.contains("[V4+ Styles]", true) || t.contains("[V4 Styles]", true) -> "ass"
            else -> "srt"
        }
    }

    fun playerMime(fmt: String) = when (fmt) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    fun fileMime(fmt: String) = when (fmt) {
        "vtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        else -> "application/x-subrip"
    }

    private val tc = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})""")

    private fun fmtMs(ms: Long, sep: Char): String {
        val v = max(0L, ms)
        return "%02d:%02d:%02d%c%03d".format(v / 3_600_000, v / 60_000 % 60, v / 1000 % 60, sep, v % 1000)
    }

    /** Shift every cue by offsetMs (positive = subtitles appear later). Pure function, original is untouched. */
    fun shift(text: String, fmt: String, offsetMs: Long): String {
        if (offsetMs == 0L) return text
        val nl = if (text.contains("\r\n")) "\r\n" else "\n"
        return text.split(Regex("\r?\n")).joinToString(nl) { line ->
            when {
                (fmt == "srt" || fmt == "vtt") && line.contains("-->") ->
                    tc.replace(line) { m ->
                        val h = m.groupValues[1].ifEmpty { "0" }.toLong()
                        val ms = h * 3_600_000 + m.groupValues[2].toLong() * 60_000 +
                            m.groupValues[3].toLong() * 1000 + m.groupValues[4].toLong()
                        fmtMs(ms + offsetMs, if (fmt == "vtt") '.' else ',')
                    }
                fmt == "ass" && (line.startsWith("Dialogue:") || line.startsWith("Comment:")) -> shiftAss(line, offsetMs)
                else -> line
            }
        }
    }

    private fun shiftAss(line: String, off: Long): String {
        val parts = line.split(",", limit = 10).toMutableList()
        if (parts.size < 10) return line
        fun conv(s: String): String {
            val m = Regex("""(\d+):(\d{2}):(\d{2})\.(\d{2})""").matchEntire(s.trim()) ?: return s
            val ms = m.groupValues[1].toLong() * 3_600_000 + m.groupValues[2].toLong() * 60_000 +
                m.groupValues[3].toLong() * 1000 + m.groupValues[4].toLong() * 10
            val v = max(0L, ms + off)
            return "%d:%02d:%02d.%02d".format(v / 3_600_000, v / 60_000 % 60, v / 1000 % 60, v % 1000 / 10)
        }
        parts[1] = conv(parts[1]); parts[2] = conv(parts[2])
        return parts.joinToString(",")
    }
}
