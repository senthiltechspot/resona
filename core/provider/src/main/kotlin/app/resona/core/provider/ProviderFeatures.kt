package app.resona.core.provider

import app.resona.core.model.Album
import app.resona.core.model.Track
import app.resona.core.model.TrackId

data class RemotePlaylist(
    val remoteId: String,
    val name: String,
    val revision: String? = null,
    val trackCount: Int? = null,
    /** Opaque artwork id; the credentialed URL is derived per render, never persisted. */
    val coverArtId: String? = null,
)

data class LyricLine(val startMs: Long?, val text: String)

/** Whether a lyric line is timed to the timeline or just a block of text. */
enum class LyricKind { Synced, Plain }

/**
 * A lyric line tagged with its kind. `LyricKind.Synced` lines carry a timestamp and scroll with
 * playback; `LyricKind.Plain` lines have no timestamp and render as static text (SEN-16).
 */
data class TimedLyricLine(val kind: LyricKind, val startMs: Long?, val text: String) {
    val isSynced: Boolean get() = kind == LyricKind.Synced
}

interface PlaylistProvider : MusicProvider {
    suspend fun playlists(page: PageRequest = PageRequest()): ProviderResult<ProviderPage<RemotePlaylist>>
    suspend fun playlistTracks(
        playlistId: String,
        page: PageRequest = PageRequest(),
    ): ProviderResult<ProviderPage<Track>>
    suspend fun replacePlaylistEntries(
        playlistId: String,
        expectedRevision: String?,
        remoteTrackIds: List<String>,
    ): ProviderResult<RemotePlaylist>

    /** Create an empty playlist. The server assigns the id, which the result carries back. */
    suspend fun createPlaylist(name: String): ProviderResult<RemotePlaylist>

    suspend fun renamePlaylist(playlistId: String, name: String): ProviderResult<RemotePlaylist>

    suspend fun deletePlaylist(playlistId: String): ProviderResult<Unit>
}

interface LyricsProvider : MusicProvider {
    /**
     * Lines tagged with whether they are synced or plain.
     *
     * [artist] and [title] are optional hints: some servers only expose lyrics through a
     * name-matched lookup rather than by track id, so passing them widens coverage.
     */
    suspend fun lyrics(
        trackId: TrackId,
        artist: String? = null,
        title: String? = null,
    ): ProviderResult<List<TimedLyricLine>>
}

interface ArtistProvider : MusicProvider {
    suspend fun artistAlbums(artistId: String): ProviderResult<ProviderPage<Album>>
}

/**
 * Rebuilds an artwork URL from the stored artwork id. Only the id is persisted — the URL carries
 * per-request credentials (SEC-11), so it is derived at render time and never written to the
 * database.
 */
interface ArtworkProvider : MusicProvider {
    fun artworkUri(artworkId: String, size: Int? = null): String
}

interface FavoritesProvider : MusicProvider {
    suspend fun setFavorite(trackId: TrackId, favorite: Boolean): ProviderResult<Unit>
}

interface ScrobbleProvider : MusicProvider {
    suspend fun reportPlayback(trackId: TrackId, playedAtEpochMs: Long, completed: Boolean): ProviderResult<Unit>

    /**
     * The same report with how long the track was listened to. Providers that keep listening time
     * (the Resona Server's per-device history) override this; others fall back to [reportPlayback].
     */
    suspend fun reportPlayback(
        trackId: TrackId,
        playedAtEpochMs: Long,
        completed: Boolean,
        playedMs: Long,
        durationMs: Long,
    ): ProviderResult<Unit> = reportPlayback(trackId, playedAtEpochMs, completed)
}

/**
 * This install as the user sees it in "Playing on …" and per-device history: a random id made on
 * first launch (never a hardware id) and the phone's model name.
 */
data class PlaybackDevice(val id: String, val name: String)

/** Where a user's player is, shared between their devices. Track ids are the provider's own. */
data class SyncedPlayback(
    val deviceId: String,
    val deviceName: String?,
    val trackId: String?,
    val positionMs: Long,
    val playing: Boolean,
    val queue: List<String>,
    val queueIndex: Int,
    /** Server time of the save (UTC epoch ms). */
    val updatedAtMs: Long = 0,
    /** The current song as the server describes it, for showing it on other devices. */
    val title: String? = null,
    val artist: String? = null,
    val durationMs: Long = 0,
)

sealed interface PlaybackSaveOutcome {
    data class Saved(val updatedAtMs: Long) : PlaybackSaveOutcome
    /** Another device started playing since [since]: this one should pause and offer "Play here". */
    data class TakenOver(val deviceName: String?, val updatedAtMs: Long) : PlaybackSaveOutcome
}

/** Continue on another device: save where this player is, read where the others are. */
interface PlaybackSyncProvider : MusicProvider {
    val playbackDevice: PlaybackDevice
    suspend fun syncedPlayback(): ProviderResult<SyncedPlayback?>
    /** [since] is the updatedAtMs of this device's last save; [takeover] when playback starts here. */
    suspend fun savePlayback(state: SyncedPlayback, since: Long, takeover: Boolean): ProviderResult<PlaybackSaveOutcome>
}

/** A remote-control command for another of the user's devices. */
enum class RemotePlaybackAction(val wire: String) {
    Play("play"), Pause("pause"), Next("next"), Previous("previous"), Seek("seek");

    companion object {
        fun of(wire: String?): RemotePlaybackAction? = entries.firstOrNull { it.wire == wire }
    }
}

/** What the live playback stream pushes. */
sealed interface PlaybackEvent {
    /** The user's saved playback changed (or, first on every connect, what it is now). */
    data class State(val state: SyncedPlayback?, val serverTimeMs: Long) : PlaybackEvent

    /** Which of the user's devices have the stream open now. */
    data class Devices(val deviceIds: Set<String>, val serverTimeMs: Long) : PlaybackEvent

    /** Another device asks this one to play, pause, skip or seek. */
    data class Command(val action: RemotePlaybackAction, val positionMs: Long?, val fromDeviceName: String?) : PlaybackEvent

    /** Keep-alive; carries the server clock. */
    data class Ping(val serverTimeMs: Long) : PlaybackEvent
}

/** The server has no live playback stream (an older version): read the state now and then instead. */
class PlaybackPushUnsupportedException : RuntimeException("live playback stream not available")

/** Live playback across devices: a pushed stream of [PlaybackEvent]s plus remote control. */
interface PlaybackPushProvider : PlaybackSyncProvider {
    /**
     * Opens the stream (cold): emits until the server ends it (completes) or the connection fails
     * (throws; [PlaybackPushUnsupportedException] when the server has no stream). The caller
     * reconnects. Cancelling the collector closes the connection.
     */
    fun playbackEvents(): kotlinx.coroutines.flow.Flow<PlaybackEvent>

    /** Sends [action] to [targetDeviceId]; fails with [ProviderFailure.Unavailable] when that device is offline. */
    suspend fun sendPlaybackCommand(targetDeviceId: String, action: RemotePlaybackAction, positionMs: Long? = null): ProviderResult<Unit>
}

fun MusicProvider.supports(capability: ProviderCapabilities.() -> Capability): Boolean =
    capabilities.capability() == Capability.Supported
