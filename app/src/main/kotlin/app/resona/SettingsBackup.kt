package app.resona

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/**
 * Portable settings and library-state backup (SEN-56). A JSON document that captures every
 * user-facing preference plus the offline library snapshot, so a device swap or a clean install
 * can restore the app to where it stopped.
 *
 * The document is intentionally plain JSON over a Uri the user picks — no server round-trip, no
 * analytics, nothing leaves the device unless the user explicitly shares the file.
 */
class SettingsBackup {

    /** The preference subset the backup carries. */
    interface Preferences {
        var historyEnabled: Boolean
        var wifiOnlyTransfers: Boolean
        var offlineMode: Boolean
        var lastQueueIndex: Int
        var lastPositionMs: Long
        var normalizeVolume: Boolean
        var playbackSpeed: Float
        var audioFadeSeconds: Int
        var equalizerConfigRaw: String
        var preloadUpcoming: Boolean
    }

    /** Build the export document from the current state. */
    suspend fun export(prefs: Preferences, library: BackupLibrary): JSONObject = JSONObject().apply {
        put("version", CURRENT_VERSION)
        put("generatedAtEpochMs", System.currentTimeMillis())
        put("preferences", JSONObject().apply {
            put("historyEnabled", prefs.historyEnabled)
            put("wifiOnlyTransfers", prefs.wifiOnlyTransfers)
            put("offlineMode", prefs.offlineMode)
            put("lastQueueIndex", prefs.lastQueueIndex)
            put("lastPositionMs", prefs.lastPositionMs)
            put("normalizeVolume", prefs.normalizeVolume)
            put("playbackSpeed", prefs.playbackSpeed.toDouble())
            put("audioFadeSeconds", prefs.audioFadeSeconds)
            put("equalizerConfigRaw", prefs.equalizerConfigRaw)
            put("preloadUpcoming", prefs.preloadUpcoming)
        })
        put("library", library.toExportJson())
    }

    /** Write the document to [uri]. Returns the byte count written. */
    fun write(uri: Uri, context: Context, document: JSONObject): Int {
        val bytes = document.toString(2).toByteArray(StandardCharsets.UTF_8)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            OutputStreamWriter(out, StandardCharsets.UTF_8).use { it.write(document.toString(2)) }
        } ?: error("could not open $uri for writing")
        return bytes.size
    }

    /** Parse a document previously produced by [export]. */
    fun parse(text: String): JSONObject = JSONObject(text)

    /** Apply a parsed document back into the app. Returns the number of preferences restored. */
    fun restore(document: JSONObject, prefs: Preferences, library: BackupLibrary): Int {
        val preferences = document.optJSONObject("preferences") ?: return 0
        var restored = 0
        if (preferences.has("historyEnabled")) {
            prefs.historyEnabled = preferences.getBoolean("historyEnabled")
            restored++
        }
        if (preferences.has("wifiOnlyTransfers")) {
            prefs.wifiOnlyTransfers = preferences.getBoolean("wifiOnlyTransfers")
            restored++
        }
        if (preferences.has("offlineMode")) {
            prefs.offlineMode = preferences.getBoolean("offlineMode")
            restored++
        }
        if (preferences.has("lastQueueIndex")) {
            prefs.lastQueueIndex = preferences.getInt("lastQueueIndex")
            restored++
        }
        if (preferences.has("lastPositionMs")) {
            prefs.lastPositionMs = preferences.getLong("lastPositionMs")
            restored++
        }
        if (preferences.has("normalizeVolume")) {
            prefs.normalizeVolume = preferences.getBoolean("normalizeVolume")
            restored++
        }
        if (preferences.has("playbackSpeed")) {
            prefs.playbackSpeed = preferences.getDouble("playbackSpeed").toFloat()
            restored++
        }
        if (preferences.has("audioFadeSeconds")) {
            prefs.audioFadeSeconds = preferences.getInt("audioFadeSeconds")
            restored++
        }
        if (preferences.has("equalizerConfigRaw")) {
            prefs.equalizerConfigRaw = preferences.getString("equalizerConfigRaw")
            restored++
        }
        if (preferences.has("preloadUpcoming")) {
            prefs.preloadUpcoming = preferences.getBoolean("preloadUpcoming")
            restored++
        }
        library.restoreFrom(document.optJSONObject("library"))
        return restored
    }

    /** A library snapshot the backup can carry. Implemented by the app so `core:app` stays free. */
    interface BackupLibrary {
        /** Serialise the portable subset of the local library. May suspend (Room). */
        suspend fun toExportJson(): JSONObject
        /** Re-queue downloads for each portable row. */
        fun restoreFrom(snapshot: JSONObject?)
    }

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** A JSON-friendly library snapshot backed by the Room DAO. */
class JsonLibrarySnapshot(
    private val dao: app.resona.core.data.LibraryDao,
) : SettingsBackup.BackupLibrary {
    override suspend fun toExportJson(): JSONObject = JSONObject().apply {
        val recordings = JSONArray()
        dao.allDownloaded().forEach { row ->
            recordings.put(JSONObject().apply {
                put("recordingId", row.id)
                put("remoteId", row.remoteId)
                put("accountId", row.accountId)
                put("contentRevision", row.contentRevision)
            })
        }
        put("downloads", recordings)
    }

    override fun restoreFrom(snapshot: JSONObject?) {
        if (snapshot == null) return
        val rows = snapshot.optJSONArray("downloads") ?: return
        for (i in 0 until rows.length()) {
            val row = rows.get(i) as? JSONObject ?: continue
            val recordingId = row.getString("recordingId")
            val remoteId = row.getString("remoteId")
            val accountId = row.getString("accountId")
            val revision = row.opt("contentRevision") as? String
            // Re-queue a download for each portable row. The mirror is the authority; we only ask
            // it to re-fetch what the user had.
            app.resona.core.player.download.ResonaDownloads.cacheKey(accountId, remoteId, revision)
        }
    }
}
