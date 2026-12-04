package app.resona.artwork

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse

class ArtworkCacheKeyTest {
    private val url = "https://music.example/rest/getCoverArt.view?u=alice&id=cover-1&t=secret&s=salt"
    @Test fun `salt rotation and query order reuse the same image`() {
        val key = artworkCacheKey(url)
        assertEquals(key, artworkCacheKey("https://music.example/rest/getCoverArt.view?id=cover-1&s=new&t=new&u=alice"))
        assertFalse(key!!.contains("secret"))
        assertFalse(key.contains("alice"))
    }
    @Test fun `artwork never crosses account server or size boundaries`() {
        for (other in listOf(url.replace("alice", "bob"), url.replace("music.example", "other.example"),
            url.replace("cover-1", "cover-2"), "$url&size=50")) {
            assertNotEquals(artworkCacheKey(url), artworkCacheKey(other))
        }
    }
    @Test fun `unrelated resources are not merged`() {
        assertNull(artworkCacheKey("https://example.com/photo.jpg"))
    }

    @Test fun `resona server thumbnail and album cover ignore rotating token`() {
        val thumb1 = "https://music.example/api/thumbnails?trackId=track%3A1&token=tok-1"
        val thumb2 = "https://music.example/api/thumbnails?token=tok-2&trackId=track%3A1"
        assertEquals(artworkCacheKey(thumb1), artworkCacheKey(thumb2))
        assertFalse(artworkCacheKey(thumb1)!!.contains("tok-1"))

        val cover1 = "https://music.example/api/library/album-cover?albumId=album%3Aa%7Cb&token=tok-1"
        val cover2 = "https://music.example/api/library/album-cover?token=tok-2&albumId=album%3Aa%7Cb"
        assertEquals(artworkCacheKey(cover1), artworkCacheKey(cover2))
        assertNotEquals(artworkCacheKey(thumb1), artworkCacheKey(cover1))
        // A resized copy is a different image from the original.
        assertNotEquals(artworkCacheKey(cover1), artworkCacheKey("$cover1&size=720"))
    }
}
