package app.resona.core.provider.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class JfAuthRequest(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val pw: String,
)

@Serializable
internal data class JfAuthResult(
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("ServerId") val serverId: String? = null,
    @SerialName("User") val user: JfUser? = null,
)

@Serializable
internal data class JfUser(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
)

@Serializable
data class JellyfinServerInfo(
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null,
    @SerialName("Id") val id: String? = null,
)

@Serializable
internal data class JfItemsResponse(
    @SerialName("Items") val items: List<JfItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
internal data class JfItem(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String? = null,
    @SerialName("Album") val album: String? = null,
    @SerialName("AlbumId") val albumId: String? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("AlbumPrimaryImageTag") val albumPrimaryImageTag: String? = null,
    @SerialName("Artists") val artists: List<String> = emptyList(),
    @SerialName("ArtistItems") val artistItems: List<JfNamedId> = emptyList(),
    @SerialName("AlbumArtists") val albumArtists: List<JfNamedId> = emptyList(),
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("DateCreated") val dateCreated: String? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("ProviderIds") val providerIds: Map<String, String> = emptyMap(),
    @SerialName("UserData") val userData: JfUserData? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
    /** Present only on items read from inside a playlist; needed to remove that entry. */
    @SerialName("PlaylistItemId") val playlistItemId: String? = null,
)

@Serializable
internal data class JfNamedId(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
)

@Serializable
internal data class JfUserData(
    @SerialName("IsFavorite") val isFavorite: Boolean = false,
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0,
)

@Serializable
internal data class JfLyrics(
    @SerialName("Lyrics") val lyrics: List<JfLyricLine> = emptyList(),
)

@Serializable
internal data class JfLyricLine(
    @SerialName("Text") val text: String = "",
    /** Start offset in ticks (100 ns). Absent for unsynced lyrics. */
    @SerialName("Start") val start: Long? = null,
)

@Serializable
internal data class JfCreatePlaylistResult(
    @SerialName("Id") val id: String,
)
