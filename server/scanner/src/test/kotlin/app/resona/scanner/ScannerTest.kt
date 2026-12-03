package app.resona.scanner

import app.resona.server.shared.ScanRoot
import app.resona.server.shared.TrackKind
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals

class ScannerTest {

    @Test
    fun `scanRoot returns filename fallback track`() {
        val dir = createTempDirectory("scanner-test").toFile()
        val file = File(dir, "01 - Test Song.mp3")
        file.writeBytes(ByteArray(100))
        File(dir, "notes.txt").writeBytes(ByteArray(100)) // not audio

        val tracks = Scanner().scanRoot(ScanRoot.Local(dir))
        assertEquals(1, tracks.size)
        val track = tracks[0]
        assertEquals("Test Song", track.title)
        assertEquals("Unknown artist", track.artistName)
        assertEquals(TrackKind.LOCAL, track.kind)
        assertEquals("audio/mpeg", track.mimeType)
        assertEquals(file.absolutePath, track.path)
    }
}
