package app.resona.core.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IsoTimeTest {
    @Test
    fun parsesJellyfinSevenDigitFraction() =
        assertEquals(1_714_566_896_123L, parseIsoInstant("2024-05-01T12:34:56.1234567Z"))

    @Test
    fun parsesSubsonicMillisAndOffsets() {
        assertEquals(1_714_566_896_000L, parseIsoInstant("2024-05-01T12:34:56.000Z"))
        assertEquals(1_714_566_896_000L, parseIsoInstant("2024-05-01T18:04:56+05:30"))
        assertEquals(1_714_566_896_000L, parseIsoInstant("2024-05-01T12:34:56"))
    }

    @Test
    fun rejectsGarbage() = assertNull(parseIsoInstant("yesterday"))
}
