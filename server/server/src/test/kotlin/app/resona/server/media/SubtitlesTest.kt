package app.resona.server.media

import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitlesTest {

    @Test
    fun `srt becomes valid webvtt with dotted milliseconds`() {
        val srt = "﻿1\r\n00:00:01,500 --> 00:00:03,25\r\nHello, world\r\n\r\n2\r\n00:01:02,000 --> 00:01:04,000\r\nSecond, line\r\n"
        val vtt = Subtitles.srtToVtt(srt)
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:03.250"))
        assertTrue(vtt.contains("Hello, world"), "commas in cue text are left alone")
        assertTrue(!vtt.contains("\r"))
    }

    @Test
    fun `finds only subtitles named after the video, with languages`() {
        val dir = Files.createTempDirectory("subs").toFile()
        try {
            val video = File(dir, "Live at the Pier.mp4").apply { writeText("x") }
            File(dir, "Live at the Pier.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\nHi\n")
            File(dir, "Live at the Pier.ta.vtt").writeText("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nவணக்கம்\n")
            File(dir, "Live at the Pier.en.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\nHi\n")
            File(dir, "Other Video.srt").writeText("nope")
            File(dir, "Live at the Pier 2.srt").writeText("nope")
            val found = Subtitles.find(video.path)
            assertEquals(listOf("Subtitles", "English", "Tamil"), found.map { it.label })
            assertEquals(listOf(null, "en", "ta"), found.map { it.lang })
            assertTrue(Subtitles.readAsVtt(found.first { it.lang == "ta" }).contains("வணக்கம்"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
