package app.resona.core.provider.jellyfin

import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.RecordingId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import app.resona.core.provider.ArtistProvider
import app.resona.core.provider.ArtworkProvider
import app.resona.core.provider.Capability
import app.resona.core.provider.FavoritesProvider
import app.resona.core.provider.LyricKind
import app.resona.core.provider.LyricsProvider
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.net.HttpOptions
import app.resona.core.provider.net.applyHttpOptions
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.PlaylistProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.RemotePlaylist
import app.resona.core.provider.ScrobbleProvider
import app.resona.core.provider.TimedLyricLine
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/** Jellyfin ticks are 100 ns; 10,000 per millisecond. */
private const val TICKS_PER_MS = 10_000L

/**
 * Jellyfin (and, over the same API, Emby) music provider — feature parity with the Subsonic one:
 * browse, search, streaming, artwork, playlists (read + write), favourites, synced lyrics,
 * per-artist albums, scrobbling.
 *
 * The password is exchanged for an access token lazily and kept in memory only. Recording identity
 * prefers the MusicBrainz track id the server exposes, else an account-scoped source id, so the
 * same file always maps to one canonical recording.
 */
class JellyfinMusicProvider(
    private val config: JellyfinConfig,
    override val accountId: ProviderAccountId,
    override val displayName: String,
    httpClient: OkHttpClient? = null,
) : MusicProvider, PlaylistProvider, LyricsProvider, FavoritesProvider, ScrobbleProvider, ArtistProvider,
    ArtworkProvider {

    override val id: ProviderId = ProviderId("jellyfin")

    private val base = config.baseUrl.trim().trimEnd('/')
    private val host = base.substringAfter("://", base).substringBefore('/').substringBefore(':')
    private val deviceId = "resona-" + accountId.value

    private val stripCredentialsOffHost = okhttp3.Interceptor { chain ->
        val request = chain.request()
        if (request.url.host.equals(host, ignoreCase = true)) {
            chain.proceed(request)
        } else {
            val sanitized = request.url.newBuilder()
                .removeAllQueryParameters("api_key").removeAllQueryParameters("ApiKey").build()
            chain.proceed(request.newBuilder().url(sanitized).removeHeader("Authorization").build())
        }
    }

    private val http: OkHttpClient = (httpClient?.newBuilder() ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true))
        .addNetworkInterceptor(stripCredentialsOffHost)
        .applyHttpOptions(
            HttpOptions(
                host = host,
                allowInsecureTls = config.allowInsecureTls,
                extraHeaders = config.extraHeaders,
            ),
        )
        .build()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    private val _connection = MutableStateFlow(ProviderConnection.Offline)
    override val connection: StateFlow<ProviderConnection> = _connection.asStateFlow()

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        browse = Capability.Supported,
        search = Capability.Supported,
        playlists = Capability.Supported,
        playlistWrite = Capability.Supported,
        favorites = Capability.Supported,
        lyrics = Capability.Supported,
        syncedLyrics = Capability.Supported,
        downloads = Capability.Supported,
        transcoding = Capability.Supported,
        scrobbling = Capability.Supported,
        changeFeed = Capability.Unsupported,
    )

    // --- session ---------------------------------------------------------------------------------

    // Jellyfin keeps one session per DeviceId: signing in again revokes the previous token. One
    // process holds several provider instances for the same account (UI, library sync, media
    // catalog), so they share one token rather than each minting its own and revoking the
    // others' — which left stream URLs carrying a dead token that the server rejected with 401.
    private val sessionKey = "$base|${config.username}|$deviceId"
    // Shared too: two instances signing in at once would still revoke each other's fresh token.
    private val authLock: Mutex = sharedAuthLocks.computeIfAbsent(sessionKey) { Mutex() }
    private var token: String?
        get() = sharedTokens[sessionKey]
        set(value) {
            if (value == null) sharedTokens.remove(sessionKey) else sharedTokens[sessionKey] = value
        }

    @Volatile private var ownUid: String? = config.cachedUserId
    private var uid: String?
        get() = ownUid ?: sharedUserIds[sessionKey]
        set(value) {
            ownUid = value
            value?.let { sharedUserIds[sessionKey] = it }
        }

    init {
        config.cachedToken?.let { sharedTokens.putIfAbsent(sessionKey, it) }
        config.cachedUserId?.let { sharedUserIds.putIfAbsent(sessionKey, it) }
    }

    val cachedToken: String? get() = token
    val cachedUserId: String? get() = uid

    private fun authHeader(): String = buildString {
        append("MediaBrowser Client=\"Resona\", Device=\"Android\", DeviceId=\"").append(deviceId).append("\", Version=\"1\"")
        token?.let { append(", Token=\"").append(it).append('"') }
    }

    private suspend fun session(): ProviderResult<Pair<String, String>> {
        token?.let { t -> uid?.let { u -> return ProviderResult.Success(t to u) } }
        return authLock.withLock {
            token?.let { t -> uid?.let { u -> return@withLock ProviderResult.Success(t to u) } }
            val payload = json.encodeToString(JfAuthRequest.serializer(), JfAuthRequest(config.username, config.password))
            when (val res = call<JfAuthResult>("POST", "/Users/AuthenticateByName", body = jsonBody(payload), authed = false)) {
                is ProviderResult.Failure -> res
                is ProviderResult.Success -> {
                    val t = res.value.accessToken
                    val u = res.value.user?.id
                    if (t.isNullOrBlank() || u.isNullOrBlank()) {
                        ProviderResult.Failure(ProviderFailure.AuthenticationRequired)
                    } else {
                        token = t; uid = u
                        _connection.value = ProviderConnection.Connected
                        ProviderResult.Success(t to u)
                    }
                }
            }
        }
    }

    private suspend fun userId(): String? = uid ?: (session() as? ProviderResult.Success)?.value?.second

    /** Verify credentials and warm the session. Safe to call on every app start. */
    suspend fun connect(): ProviderResult<JellyfinServerInfo> {
        val info = call<JellyfinServerInfo>("GET", "/System/Info/Public", authed = false)
        return when (val s = session()) {
            is ProviderResult.Failure -> {
                _connection.value = if (s.reason is ProviderFailure.AuthenticationRequired) {
                    ProviderConnection.AuthenticationRequired
                } else {
                    ProviderConnection.Offline
                }
                s
            }
            is ProviderResult.Success -> (info as? ProviderResult.Success) ?: ProviderResult.Success(JellyfinServerInfo())
        }
    }

    // --- browse ---------------------------------------------------------------------------------

    override suspend fun albums(page: PageRequest): ProviderResult<ProviderPage<Album>> {
        val u = userId() ?: return authFail()
        return items(page, "/Users/$u/Items",
            "IncludeItemTypes" to "MusicAlbum", "Recursive" to "true",
            "SortBy" to "SortName", "SortOrder" to "Ascending", "Fields" to "ProviderIds",
        ).page(page) { it.toAlbum() }
    }

    override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val u = userId() ?: return authFail()
        val extra = if (albumId != null) {
            arrayOf("ParentId" to albumId, "SortBy" to "ParentIndexNumber,IndexNumber,SortName")
        } else {
            arrayOf("Recursive" to "true", "SortBy" to "AlbumArtist,Album,ParentIndexNumber,IndexNumber,SortName")
        }
        return items(page, "/Users/$u/Items",
            "IncludeItemTypes" to "Audio", "Fields" to "Artists,AlbumArtist,ProviderIds,DateCreated", *extra,
        ).page(page) { it.toTrack() }
    }

    override suspend fun search(query: String, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val u = userId() ?: return authFail()
        return items(page, "/Users/$u/Items",
            "SearchTerm" to query, "IncludeItemTypes" to "Audio", "Recursive" to "true",
            "Fields" to "Artists,AlbumArtist,ProviderIds,DateCreated",
        ).page(page) { it.toTrack() }
    }

    override suspend fun artistAlbums(artistId: String): ProviderResult<ProviderPage<Album>> {
        val u = userId() ?: return authFail()
        return items(PageRequest(size = 500), "/Users/$u/Items",
            "ArtistIds" to artistId, "IncludeItemTypes" to "MusicAlbum", "Recursive" to "true",
            "SortBy" to "ProductionYear,SortName", "Fields" to "ProviderIds",
        ).page(PageRequest(size = 500)) { it.toAlbum() }
    }

    override suspend fun streamUri(trackId: TrackId): ProviderResult<String> {
        val (t, u) = when (val s = session()) {
            is ProviderResult.Failure -> return s
            is ProviderResult.Success -> s.value
        }
        val url = "$base/Audio/${trackId.value}/universal".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("UserId", u)
            // The player fetches this URL itself, without our Authorization header, so the token
            // rides in the query. Jellyfin 10.9+ reads "ApiKey"; "api_key" is legacy auth that
            // newer servers reject by default (HTTP 401) but older ones still need.
            ?.addQueryParameter("ApiKey", t)
            ?.addQueryParameter("api_key", t)
            ?.addQueryParameter("DeviceId", deviceId)
            ?.addQueryParameter("Container", "opus,mp3,aac,m4a,m4b,flac,webma,webm,wav,ogg")
            ?.addQueryParameter("TranscodingContainer", "ts")
            ?.addQueryParameter("TranscodingProtocol", "hls")
            ?.addQueryParameter("AudioCodec", "aac")
            ?.addQueryParameter("MaxStreamingBitrate", "320000000")
            ?.build()?.toString()
            ?: return ProviderResult.Failure(ProviderFailure.MalformedData("baseUrl"))
        return ProviderResult.Success(url)
    }

    override fun artworkUri(artworkId: String, size: Int?): String {
        val (item, tag) = artworkId.split('|', limit = 2).let { it[0] to it.getOrNull(1) }
        val b = "$base/Items/$item/Images/Primary".toHttpUrlOrNull()?.newBuilder() ?: return ""
        if (!tag.isNullOrBlank()) b.addQueryParameter("tag", tag)
        if (size != null && size > 0) b.addQueryParameter("fillWidth", size.toString())
        token?.let { b.addQueryParameter("ApiKey", it).addQueryParameter("api_key", it) }
        return b.build().toString()
    }

    // --- playlists ------------------------------------------------------------------------------

    override suspend fun playlists(page: PageRequest): ProviderResult<ProviderPage<RemotePlaylist>> {
        val u = userId() ?: return authFail()
        return items(page, "/Users/$u/Items",
            "IncludeItemTypes" to "Playlist", "Recursive" to "true", "SortBy" to "SortName",
        ).page(page) { RemotePlaylist(it.id, it.name, trackCount = it.childCount, coverArtId = it.artworkKey()) }
    }

    override suspend fun playlistTracks(playlistId: String, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val u = userId() ?: return authFail()
        return items(page, "/Playlists/$playlistId/Items",
            "UserId" to u, "Fields" to "Artists,AlbumArtist,ProviderIds,DateCreated",
        ).page(page) { it.toTrack() }
    }

    override suspend fun createPlaylist(name: String): ProviderResult<RemotePlaylist> {
        val u = userId() ?: return authFail()
        val body = """{"Name":${name.quoted()},"Ids":[],"UserId":"$u","MediaType":"Audio"}"""
        return when (val r = call<JfCreatePlaylistResult>("POST", "/Playlists", body = jsonBody(body))) {
            is ProviderResult.Failure -> r
            is ProviderResult.Success -> ProviderResult.Success(RemotePlaylist(r.value.id, name))
        }
    }

    override suspend fun renamePlaylist(playlistId: String, name: String): ProviderResult<RemotePlaylist> =
        when (val r = call<Unit>("POST", "/Playlists/$playlistId", body = jsonBody("""{"Name":${name.quoted()}}"""))) {
            is ProviderResult.Failure -> r
            is ProviderResult.Success -> ProviderResult.Success(RemotePlaylist(playlistId, name))
        }

    override suspend fun deletePlaylist(playlistId: String): ProviderResult<Unit> =
        call("DELETE", "/Items/$playlistId")

    override suspend fun replacePlaylistEntries(
        playlistId: String,
        expectedRevision: String?,
        remoteTrackIds: List<String>,
    ): ProviderResult<RemotePlaylist> {
        val u = userId() ?: return authFail()
        val current = when (val r = call<JfItemsResponse>("GET", "/Playlists/$playlistId/Items", query = listOf("UserId" to u))) {
            is ProviderResult.Failure -> return r
            is ProviderResult.Success -> r.value.items
        }
        val entryIds = current.mapNotNull { it.playlistItemId }
        if (entryIds.isNotEmpty()) {
            val del = call<Unit>("DELETE", "/Playlists/$playlistId/Items", query = listOf("EntryIds" to entryIds.joinToString(",")))
            if (del is ProviderResult.Failure) return del
        }
        if (remoteTrackIds.isNotEmpty()) {
            val add = call<Unit>("POST", "/Playlists/$playlistId/Items",
                query = listOf("Ids" to remoteTrackIds.joinToString(","), "UserId" to u))
            if (add is ProviderResult.Failure) return add
        }
        return ProviderResult.Success(RemotePlaylist(playlistId, "", trackCount = remoteTrackIds.size))
    }

    // --- favourites / scrobble / lyrics --------------------------------------------------------

    override suspend fun setFavorite(trackId: TrackId, favorite: Boolean): ProviderResult<Unit> {
        val u = userId() ?: return authFail()
        return call(if (favorite) "POST" else "DELETE", "/Users/$u/FavoriteItems/${trackId.value}")
    }

    override suspend fun reportPlayback(trackId: TrackId, playedAtEpochMs: Long, completed: Boolean): ProviderResult<Unit> {
        if (!completed) return ProviderResult.Success(Unit)
        val u = userId() ?: return authFail()
        return call("POST", "/Users/$u/PlayedItems/${trackId.value}")
    }

    override suspend fun lyrics(trackId: TrackId, artist: String?, title: String?): ProviderResult<List<TimedLyricLine>> =
        when (val r = call<JfLyrics>("GET", "/Audio/${trackId.value}/Lyrics")) {
            is ProviderResult.Failure ->
                if (r.reason is ProviderFailure.NotFound) ProviderResult.Success(emptyList()) else r
            is ProviderResult.Success -> ProviderResult.Success(
                r.value.lyrics.map {
                    val startMs = it.start?.div(TICKS_PER_MS)
                    TimedLyricLine(if (startMs != null) LyricKind.Synced else LyricKind.Plain, startMs, it.text)
                },
            )
        }

    // --- mapping -------------------------------------------------------------------------------

    private fun JfItem.artworkKey(): String? {
        val hasOwn = imageTags.containsKey("Primary")
        val item = if (hasOwn) id else albumId ?: id
        val tag = if (hasOwn) imageTags["Primary"] else albumPrimaryImageTag
        return "$item|${tag.orEmpty()}"
    }

    private fun JfItem.artistOf(): Artist {
        val named = artistItems.firstOrNull() ?: albumArtists.firstOrNull()
        val name = named?.name ?: artists.firstOrNull() ?: albumArtist ?: "Unknown artist"
        return Artist(ArtistId(named?.id ?: "artist:${name.lowercase()}"), name)
    }

    private fun JfItem.toAlbum(): Album = Album(
        id = AlbumId(id),
        title = name,
        artist = artistOf(),
        year = productionYear,
        artworkUrl = artworkKey()?.let { artworkUri(it) },
    )

    private fun JfItem.toTrack(): Track {
        val a = artistOf()
        val albumModel = albumId?.let {
            Album(AlbumId(it), album ?: "Unknown album", a, productionYear, artworkKey()?.let { k -> artworkUri(k) })
        }
        val mbid = providerIds["MusicBrainzTrack"] ?: providerIds["MusicBrainzRecording"]
        val recording = mbid?.takeIf { it.isNotBlank() }?.let { RecordingId("mbid:$it") }
            ?: RecordingId("src:${accountId.value}:$id")
        val art = artworkKey()
        return Track(
            id = TrackId(id),
            recordingId = recording,
            providerId = this@JellyfinMusicProvider.id,
            providerAccountId = accountId,
            providerTrackId = id,
            title = name,
            artist = a,
            album = albumModel,
            durationMs = (runTimeTicks ?: 0) / TICKS_PER_MS,
            artworkUrl = art?.let { artworkUri(it) } ?: albumModel?.artworkUrl,
            artworkId = art,
            streamUri = null,
            addedAtEpochMs = dateCreated?.let { app.resona.core.provider.parseIsoInstant(it) },
        )
    }

    // --- transport ----------------------------------------------------------------------------

    private fun <T> authFail(): ProviderResult<T> = ProviderResult.Failure(ProviderFailure.AuthenticationRequired)

    private fun String.quoted(): String = json.encodeToString(kotlinx.serialization.serializer<String>(), this)

    private fun jsonBody(raw: String): RequestBody = raw.toRequestBody("application/json".toMediaType())

    private suspend fun items(
        page: PageRequest,
        path: String,
        vararg query: Pair<String, String>,
    ): ProviderResult<List<JfItem>> {
        val start = page.cursor?.value?.toIntOrNull() ?: 0
        val q = query.toList() + listOf("StartIndex" to start.toString(), "Limit" to page.size.toString())
        return when (val r = call<JfItemsResponse>("GET", path, query = q)) {
            is ProviderResult.Failure -> r
            is ProviderResult.Success -> ProviderResult.Success(r.value.items)
        }
    }

    private inline fun <T> ProviderResult<List<JfItem>>.page(
        request: PageRequest,
        transform: (JfItem) -> T,
    ): ProviderResult<ProviderPage<T>> = when (this) {
        is ProviderResult.Failure -> this
        is ProviderResult.Success -> {
            val start = request.cursor?.value?.toIntOrNull() ?: 0
            ProviderResult.Success(
                ProviderPage(
                    items = value.map(transform),
                    nextCursor = if (value.size < request.size) null else PageCursor((start + request.size).toString()),
                    stableSortKey = "jellyfin:$start",
                ),
            )
        }
    }

    private suspend inline fun <reified T> call(
        method: String,
        path: String,
        body: RequestBody? = null,
        query: List<Pair<String, String>> = emptyList(),
        authed: Boolean = true,
    ): ProviderResult<T> {
        if (authed && token == null) {
            when (val s = session()) {
                is ProviderResult.Failure -> return s
                is ProviderResult.Success -> Unit
            }
        }
        val url = (base + path).toHttpUrlOrNull()?.newBuilder()?.apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }?.build() ?: return ProviderResult.Failure(ProviderFailure.MalformedData("baseUrl"))
        if (url.scheme == "http" && !config.allowCleartext) {
            return ProviderResult.Failure(ProviderFailure.MalformedData("cleartext"))
        }
        val effectiveBody = body ?: if (method == "POST" || method == "DELETE") ByteArray(0).toRequestBody() else null
        val sentToken = token
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeader())
            .header("Accept", "application/json")
            .method(method, effectiveBody)
            .build()
        return withContext(Dispatchers.IO) {
            try {
                http.newCall(req).execute().use { resp ->
                    when {
                        resp.code == 401 -> {
                            // Only drop the token this request used; another instance may already
                            // have replaced it with a fresh one.
                            sentToken?.let { sharedTokens.remove(sessionKey, it) }
                            _connection.value = ProviderConnection.AuthenticationRequired
                            ProviderResult.Failure(ProviderFailure.AuthenticationRequired)
                        }
                        resp.code == 403 -> ProviderResult.Failure(ProviderFailure.Forbidden)
                        resp.code == 404 -> ProviderResult.Failure(ProviderFailure.NotFound)
                        resp.code == 429 -> ProviderResult.Failure(
                            ProviderFailure.RateLimited(resp.header("Retry-After")?.toLongOrNull()?.times(1000)),
                        )
                        !resp.isSuccessful -> ProviderResult.Failure(ProviderFailure.Remote(resp.code, "HTTP ${resp.code}"))
                        T::class == Unit::class -> {
                            @Suppress("UNCHECKED_CAST")
                            ProviderResult.Success(Unit as T)
                        }
                        else -> {
                            _connection.value = ProviderConnection.Connected
                            val text = resp.body?.string().orEmpty()
                            if (text.isBlank()) {
                                ProviderResult.Failure(ProviderFailure.MalformedData(null))
                            } else {
                                ProviderResult.Success(json.decodeFromString<T>(text))
                            }
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: IOException) {
                _connection.value = ProviderConnection.Offline
                ProviderResult.Failure(ProviderFailure.Transport(app.resona.core.provider.errorDetail(e)))
            } catch (e: Throwable) {
                ProviderResult.Failure(ProviderFailure.Transport(app.resona.core.provider.errorDetail(e)))
            }
        }
    }
}

/** Connection parameters for one Jellyfin / Emby account. Password held only to mint a token. */
/** Process-wide Jellyfin access tokens, keyed by server, user and device. In memory only. */
private val sharedTokens = java.util.concurrent.ConcurrentHashMap<String, String>()
private val sharedUserIds = java.util.concurrent.ConcurrentHashMap<String, String>()
private val sharedAuthLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

data class JellyfinConfig(
    val baseUrl: String,
    val username: String,
    val password: String,
    val allowCleartext: Boolean = false,
    val cachedToken: String? = null,
    val cachedUserId: String? = null,
    /** Accept self-signed / invalid TLS for this host only. Explicit, warned opt-in — never global. */
    val allowInsecureTls: Boolean = false,
    /** Extra request headers for this host (reverse-proxy auth). Never logged. */
    val extraHeaders: Map<String, String> = emptyMap(),
) {
    init {
        require(baseUrl.isNotBlank()) { "baseUrl is required" }
        require(username.isNotBlank()) { "username is required" }
    }
}
