package app.resona.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FuzzyRankTest {

    @Test fun `exact and prefix score highest`() {
        assertEquals(1000, fuzzyScore("adaavadi", "Adaavadi"))
        assertTrue(fuzzyScore("adaa", "Adaavadi") >= 800)
    }

    @Test fun `dropped letter still matches via subsequence`() {
        assertTrue(fuzzyScore("adavadi", "Adaavadi") > 0)
        assertTrue(fuzzyScore("anirud", "Anirudh Ravichander") > 0)
    }

    @Test fun `word order does not matter`() {
        assertTrue(fuzzyScore("ravichander anirudh", "Anirudh Ravichander") > 0)
    }

    @Test fun `small typo matches through edit distance`() {
        assertTrue(fuzzyScore("achacho", "Achacho") > 0)
        assertTrue(fuzzyScore("acacho", "Achacho") > 0)
    }

    @Test fun `unrelated text does not match`() {
        assertEquals(0, fuzzyScore("zzzzz", "Adaavadi"))
        assertEquals(0, fuzzyScore("mozart", "Aaluma Doluma"))
    }

    @Test fun `blank inputs score zero`() {
        assertEquals(0, fuzzyScore("", "Adaavadi"))
        assertEquals(0, fuzzyScore("x", ""))
    }

    @Test fun `fuzzyMatches checks any field`() {
        assertTrue(fuzzyMatches("anirud", null, "Aaluma Doluma", "Anirudh Ravichander"))
        assertTrue(!fuzzyMatches("beethoven", "Aaluma Doluma", "Anirudh Ravichander"))
    }
}
