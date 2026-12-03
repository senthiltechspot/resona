package app.resona.server.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals

class LocalLrcFinderTest {

    @Test
    fun parsesTimestampsIntoCanonicalLrc() {
        val parsed = LocalLrcFinder.parseLrc("[00:12.00]Hello\n[00:27.5]World\nno timestamp line")
        assertEquals("[00:12.00] Hello\n[00:27.50] World", parsed.synced)
        assertEquals("no timestamp line", parsed.plain)
    }

    @Test
    fun expandsMultiTimestampLines() {
        val parsed = LocalLrcFinder.parseLrc("[00:10.00][00:40.00]Chorus")
        assertEquals(listOf("[00:10.00] Chorus", "[00:40.00] Chorus"), parsed.synced.lines())
    }

    @Test
    fun acceptsMillisecondPrecisionAndNormalises() {
        val parsed = LocalLrcFinder.parseLrc("[01:02.345]Line")
        assertEquals("[01:02.34] Line", parsed.synced)
    }

    @Test
    fun plainTextBecomesPlainLyrics() {
        val parsed = LocalLrcFinder.parseLrc("First line\nSecond line")
        assertEquals("", parsed.synced)
        assertEquals("First line\nSecond line", parsed.plain)
    }
}
