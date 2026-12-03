package app.resona.server.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals

class TitleCleanerTest {

    @Test
    fun stripsYouTubeNoiseFromTitles() {
        assertEquals("Pesamale", TitleCleaner.cleanTitle("Pesamale - Official Music Video Song | Siri Xander | Arra Aria Khayal"))
        assertEquals("Pesamale", TitleCleaner.cleanTitle("Pesamale (Official Music Video)"))
        assertEquals("Pesamale", TitleCleaner.cleanTitle("Pesamale [Official Lyric Video]"))
        assertEquals("Pesamale", TitleCleaner.cleanTitle("Pesamale | Official Audio"))
        assertEquals("Pesamale", TitleCleaner.cleanTitle("Pesamale - Lyric Video"))
        assertEquals("Pesamale", TitleCleaner.cleanTitle("Pesamale ｜ Official Video"))
        assertEquals("Song", TitleCleaner.cleanTitle("Song (Remastered 2011)"))
        assertEquals("Song", TitleCleaner.cleanTitle("Song feat. Other Artist"))
        assertEquals("", TitleCleaner.cleanTitle("").trim())
    }

    @Test
    fun keepsMeaningfulBrackets() {
        assertEquals("Song", TitleCleaner.cleanTitle("Song (Live at Wembley)"))
        assertEquals("Song (Part 2)", TitleCleaner.cleanTitle("Song (Part 2)"))
    }

    @Test
    fun cleansChannelArtists() {
        assertEquals("Siri Xander", TitleCleaner.cleanArtist("Siri Xander - Topic"))
        assertEquals("Siri Xander", TitleCleaner.cleanArtist("Siri XanderVEVO"))
        assertEquals("Siri Xander", TitleCleaner.cleanArtist("Siri Xander | Label"))
    }
}
