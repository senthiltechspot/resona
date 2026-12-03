package app.resona.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SEN-49 acceptance: every codec in the matrix resolves to a playable outcome, and codecs the
 * client cannot decode are refused unless the server can transcode them.
 */
class CodecMatrixTest {

    @Test fun `every supported codec plays natively`() {
        val codecs = listOf("mp3", "aac", "ogg", "opus", "flac", "wav", "m4a", "alac")
        codecs.forEach { codec ->
            val r = CodecMatrix.resolve(codec, serverTranscodes = false)
            assertTrue(r.playable, "$codec should play natively")
            assertTrue(r.supported, "$codec should be marked supported")
            assertFalse(r.transcoded, "$codec should not need transcoding")
        }
    }

    @Test fun `case and audio prefix are normalised`() {
        val a = CodecMatrix.resolve("MP3", false)
        val b = CodecMatrix.resolve("audio/m4a", false)
        assertTrue(a.playable)
        assertTrue(b.played())
    }

    @Test fun `an unsupported codec is refused without a transcode server`() {
        val r = CodecMatrix.resolve("dts", serverTranscodes = false)
        assertFalse(r.playable)
        assertEquals(null, r.targetFormat)
        assertTrue(r.reason!!.contains("dts"))
    }

    @Test fun `an unsupported codec is transcodeable when the server can`() {
        // "ac3" is not in supportedCodecs, so it must be transcoded to play.
        val r = CodecMatrix.resolve("ac3", serverTranscodes = true)
        assertTrue(r.playable, "ac3 should be playable via transcode")
        assertTrue(r.transcoded)
        assertEquals("mp3", r.targetFormat)
    }

    @Test fun `the renderable set is exactly the supported codecs`() {
        assertEquals(CodecMatrix.supportedCodecs, CodecMatrix.renderableFormats())
    }
}

private fun CodecMatrix.Resolution.played(): Boolean = playable