package app.resona.core.provider

import app.resona.core.model.Album
import app.resona.core.model.ProviderId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import kotlinx.coroutines.flow.Flow

enum class Capability { Supported, Unsupported, Unknown }

data class ProviderCapabilities(
    val browse: Capability = Capability.Unknown,
    val search: Capability = Capability.Unknown,
    val playlists: Capability = Capability.Unknown,
    val playlistWrite: Capability = Capability.Unknown,
    val favorites: Capability = Capability.Unknown,
    val ratings: Capability = Capability.Unknown,
    val lyrics: Capability = Capability.Unknown,
    val syncedLyrics: Capability = Capability.Unknown,
    val downloads: Capability = Capability.Unknown,
    val transcoding: Capability = Capability.Unknown,
    val scrobbling: Capability = Capability.Unknown,
    /** Continue playback across the user's devices ([PlaybackSyncProvider]). */
    val playbackSync: Capability = Capability.Unknown,
    val changeFeed: Capability = Capability.Unknown,
)

@JvmInline value class PageCursor(val value: String)

data class PageRequest(val cursor: PageCursor? = null, val size: Int = 100) {
    init { require(size in 1..500) }
}

data class ProviderPage<T>(
    val items: List<T>,
    val nextCursor: PageCursor? = null,
    val stableSortKey: String,
)

sealed interface ProviderResult<out T> {
    data class Success<T>(val value: T) : ProviderResult<T>
    data class Failure(val reason: ProviderFailure) : ProviderResult<Nothing>
}

sealed interface ProviderFailure {
    data object AuthenticationRequired : ProviderFailure
    data object Forbidden : ProviderFailure
    data object Unavailable : ProviderFailure

    /** A transport-level failure (no route, refused, timeout, TLS) with the underlying detail. */
    data class Transport(val detail: String) : ProviderFailure

    data class RateLimited(val retryAfterMs: Long?) : ProviderFailure
    data object Unsupported : ProviderFailure
    data object NotFound : ProviderFailure
    data class MalformedData(val field: String?) : ProviderFailure
    data object StorageFull : ProviderFailure
    data object Cancelled : ProviderFailure
    data class Remote(val code: Int?, val message: String) : ProviderFailure
}

interface MusicProvider {
    val id: ProviderId
    val accountId: ProviderAccountId
    val displayName: String
    val capabilities: ProviderCapabilities
    val connection: Flow<ProviderConnection>

    suspend fun albums(page: PageRequest = PageRequest()): ProviderResult<ProviderPage<Album>>
    suspend fun tracks(albumId: String? = null, page: PageRequest = PageRequest()): ProviderResult<ProviderPage<Track>>
    suspend fun search(query: String, page: PageRequest = PageRequest()): ProviderResult<ProviderPage<Track>>
    suspend fun streamUri(trackId: TrackId): ProviderResult<String>

    /**
     * The stream as the listener wants it. Providers that can send a lighter form (only the sound of
     * a video, a smaller video) honour [options]; the rest return [streamUri]. The bytes behind a
     * returned URL never change, so it is safe to cache under a key that includes the URL's form.
     */
    suspend fun streamUri(trackId: TrackId, options: StreamOptions): ProviderResult<String> = streamUri(trackId)
}

/** How to stream one track. */
data class StreamOptions(
    /** The track is a video. */
    val isVideo: Boolean,
    /** Only the sound is wanted (a video played as a song). */
    val audioOnly: Boolean = false,
    /** Prefer a smaller, widely decodable copy of a video when the provider has one ready. */
    val preferLightVideo: Boolean = true,
    /** A slow connection (or the user's choice): the smallest form that still sounds fine, if there is one. */
    val lowBandwidth: Boolean = false,
)

enum class ProviderConnection { Connected, Syncing, Offline, AuthenticationRequired }
