package app.resona.server.streaming

import app.resona.server.ServerLog
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.TrackKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Needs ffmpeg + ffprobe on PATH (they ship in the Docker image); skipped quietly without them. */
class StreamVariantsTest {

    private fun tool(name: String): String? = listOf("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin")
        .map { File(it, name) }.firstOrNull { it.canExecute() }?.absolutePath

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor(120, TimeUnit.SECONDS) && p.exitValue() == 0) { out }
        return out
    }

    private fun streams(ffprobe: String, file: File): String =
        run(ffprobe, "-v", "error", "-show_entries", "stream=codec_type,width,height", "-of", "csv=p=0", file.absolutePath).trim()

    @Test
    fun `makes a sound-only copy and a 720p copy of a 1080p video`() = runBlocking {
        val ffmpeg = tool("ffmpeg") ?: return@runBlocking
        val ffprobe = tool("ffprobe") ?: return@runBlocking
        val dir = createTempDirectory("stream-variants").toFile()
        val source = File(dir, "clip.mp4")
        run(ffmpeg, "-v", "error", "-f", "lavfi", "-i", "testsrc=size=1920x1080:rate=25", "-f", "lavfi", "-i", "sine=frequency=440",
            "-t", "2", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac", "-shortest", source.absolutePath)
        fun track(mime: String) = ServerTrack(
            id = "track:local:${source.path}", path = source.absolutePath, kind = TrackKind.LOCAL,
            artistId = "a", artistName = "A", albumId = null, albumTitle = null, title = "Clip",
            durationMs = 2000, mimeType = mime, sizeBytes = source.length(), codec = null, year = null, addedAtMs = 0,
        )
        val track = track("video/mp4")
        val variants = StreamVariants(File(dir, "data"), { ffmpeg }, ServerLog("test"), CoroutineScope(Dispatchers.IO))

        assertNull(variants.ready(track, StreamVariants.Kind.VIDEO))
        val audio = assertNotNull(variants.ensure(track, StreamVariants.Kind.AUDIO))
        assertEquals("audio", streams(ffprobe, audio), "sound only: no picture left in the copy")
        assertTrue(audio.length() < source.length())

        val video = assertNotNull(variants.ensure(track, StreamVariants.Kind.VIDEO))
        val lines = streams(ffprobe, video).lines()
        assertTrue("video,1280,720" in lines, "scaled to 720p: $lines")
        assertTrue("audio" in lines.map { it.substringBefore(',') })
        assertEquals(video, variants.ready(track, StreamVariants.Kind.VIDEO))
        assertEquals(listOf(track.id), run { variants.schedule(listOf(track)); variants.readyIds(StreamVariants.Kind.VIDEO) })

        // Songs never get copies.
        assertNull(variants.ensure(track("audio/mpeg"), StreamVariants.Kind.AUDIO))
    }
}
