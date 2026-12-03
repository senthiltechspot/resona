package app.resona

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSettingsTest {
    @Test
    fun playbackPositionSurvivesAnewSettingsInstance() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "resona_settings"
        context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE).edit().clear().commit()

        AppSettings(context).rememberPlaybackPosition(index = 3, positionMs = 91_500L)
        val restored = AppSettings(context)

        assertEquals(3, restored.lastQueueIndex)
        assertEquals(91_500L, restored.lastPositionMs)
    }

    @Test
    fun negativePlaybackStateIsClampedBeforePersistence() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("resona_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()

        AppSettings(context).rememberPlaybackPosition(index = -2, positionMs = -10L)
        val restored = AppSettings(context)

        assertEquals(0, restored.lastQueueIndex)
        assertEquals(0L, restored.lastPositionMs)
    }
}
