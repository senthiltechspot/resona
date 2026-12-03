package app.resona

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

/**
 * SEN-56 acceptance: a backup document round-trips through JSON and restores the preferences it
 * captured, without touching anything it did not capture.
 */
@RunWith(AndroidJUnit4::class)
class SettingsBackupTest {

    /** A simple preference holder that mirrors AppSettings' shape without extending it. */
    private class FakeSettings(
        var history: Boolean = true,
        var wifi: Boolean = false,
        var offline: Boolean = false,
        var queue: Int = 0,
        var position: Long = 0L,
    ) : SettingsBackup.Preferences {
        override var historyEnabled: Boolean
            get() = history
            set(value) { history = value }
        override var wifiOnlyTransfers: Boolean
            get() = wifi
            set(value) { wifi = value }
        override var offlineMode: Boolean
            get() = offline
            set(value) { offline = value }
        override var lastQueueIndex: Int
            get() = queue
            set(value) { queue = value }
        override var lastPositionMs: Long
            get() = position
            set(value) { position = value }
        override var normalizeVolume: Boolean = false
        override var playbackSpeed: Float = 1f
        override var audioFadeSeconds: Int = 0
        override var equalizerConfigRaw: String = ""
        override var preloadUpcoming: Boolean = true
    }

    private class FakeLibrary : SettingsBackup.BackupLibrary {
        var exported: JSONObject? = null
        var restored: JSONObject? = null
        override suspend fun toExportJson(): JSONObject = JSONObject().apply {
            put("downloads", org.json.JSONArray(listOf(JSONObject().apply {
                put("recordingId", "t-1")
                put("remoteId", "t-1")
                put("accountId", "acct-1")
                put("contentRevision", "rev-1")
            })))
            exported = this
        }
        override fun restoreFrom(snapshot: JSONObject?) {
            restored = snapshot
        }
    }

    @Test
    fun export_captures_every_user_facing_preference() = runBlocking {
        val prefs = FakeSettings(history = true, wifi = true, offline = false, queue = 3, position = 91_500L)
        val library = FakeLibrary()
        val document = SettingsBackup().export(prefs, library)

        val preferences = JSONObject(document.getString("preferences"))
        assertEquals(true, preferences.getBoolean("historyEnabled"))
        assertEquals(true, preferences.getBoolean("wifiOnlyTransfers"))
        assertEquals(false, preferences.getBoolean("offlineMode"))
        assertEquals(3, preferences.getInt("lastQueueIndex"))
        assertEquals(91_500L, preferences.getLong("lastPositionMs"))
        assertEquals(false, preferences.getBoolean("normalizeVolume"))
        assertEquals(1.0, preferences.getDouble("playbackSpeed"), 0.001)
        assertEquals(0, preferences.getInt("audioFadeSeconds"))
        assertEquals("", preferences.getString("equalizerConfigRaw"))
        assertEquals(true, preferences.getBoolean("preloadUpcoming"))
        assertTrue(document.has("generatedAtEpochMs"))
        assertEquals(1, document.getInt("version"))
        assertEquals("t-1", library.exported!!.getJSONArray("downloads").getJSONObject(0).getString("recordingId"))
    }

    @Test
    fun restore_round_trips_preferences_and_library_snapshot() {
        val original = JSONObject().apply {
            put("version", 1)
            put("preferences", JSONObject().apply {
                put("historyEnabled", false)
                put("wifiOnlyTransfers", true)
                put("offlineMode", true)
                put("lastQueueIndex", 7)
                put("lastPositionMs", 12345L)
            })
            put("library", JSONObject().apply {
                put("downloads", org.json.JSONArray(listOf(JSONObject().apply {
                    put("recordingId", "t-9")
                    put("remoteId", "t-9")
                    put("accountId", "acct-2")
                    put("contentRevision", "rev-2")
                })))
            })
        }

        val prefs = FakeSettings()
        val library = FakeLibrary()
        val restored = SettingsBackup().restore(original, prefs, library)

        assertEquals(5, restored)
        assertEquals(false, prefs.historyEnabled)
        assertEquals(true, prefs.wifiOnlyTransfers)
        assertEquals(true, prefs.offlineMode)
        assertEquals(7, prefs.lastQueueIndex)
        assertEquals(12345L, prefs.lastPositionMs)
        assertEquals("t-9", library.restored!!.getJSONArray("downloads").getJSONObject(0).getString("recordingId"))
    }

    @Test
    fun restore_without_preferences_is_a_noop() {
        val document = JSONObject().apply { put("library", JSONObject()) }
        val prefs = FakeSettings()
        val library = FakeLibrary()
        assertEquals(0, SettingsBackup().restore(document, prefs, library))
        assertEquals(true, prefs.historyEnabled)
        assertEquals(null, library.restored)
    }
}
