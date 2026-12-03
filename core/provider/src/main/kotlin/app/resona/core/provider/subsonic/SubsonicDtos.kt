package app.resona.core.provider.subsonic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class SubsonicEnvelope(
    @SerialName("subsonic-response") val response: SubsonicResponse = SubsonicResponse(),
)

@Serializable
internal data class SubsonicResponse(
    val status: String = "ok",
    val version: String = "",
    val type: String? = null,
    val serverVersion: String? = null,
    val openSubsonic: Boolean = false,
    val error: SubsonicError? = null,
    val albumList2: AlbumListDto? = null,
    val album: AlbumDto? = null,
    val artist: ArtistDto? = null,
    val searchResult3: SearchResult3Dto? = null,
    val starred2: Starred2Dto? = null,
    val playlists: PlaylistsDto? = null,
    val playlist: PlaylistDto? = null,
    val lyricsList: LyricsListDto? = null,
    val lyrics: LyricsDto? = null,
)

@Serializable
internal data class SubsonicError(val code: Int = 0, val message: String = "")

@Serializable
internal data class AlbumListDto(val album: List<AlbumDto> = emptyList())

@Serializable
internal data class AlbumDto(
    val id: String,
    val name: String = "",
    val title: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val year: Int? = null,
    val songCount: Int? = null,
    val duration: Int? = null,
    val song: List<SongDto> = emptyList(),
)

@Serializable
internal data class SongDto(
    val id: String,
    val title: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val duration: Int? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val suffix: String? = null,
    val contentType: String? = null,
    val starred: String? = null,
    val musicBrainzId: String? = null,
    /** ISO-8601 time the server added the file. */
    val created: String? = null,
)

@Serializable
internal data class ArtistDto(
    val id: String,
    val name: String = "",
    val coverArt: String? = null,
    val albumCount: Int? = null,
    val album: List<AlbumDto> = emptyList(),
)

@Serializable
internal data class SearchResult3Dto(
    val song: List<SongDto> = emptyList(),
    val album: List<AlbumDto> = emptyList(),
)

@Serializable
internal data class Starred2Dto(val song: List<SongDto> = emptyList())

@Serializable
internal data class PlaylistsDto(val playlist: List<PlaylistDto> = emptyList())

@Serializable
internal data class PlaylistDto(
    val id: String,
    val name: String = "",
    val songCount: Int? = null,
    val coverArt: String? = null,
    val changed: String? = null,
    val entry: List<SongDto> = emptyList(),
)

@Serializable
internal data class LyricsListDto(
    val structuredLyrics: List<StructuredLyricsDto> = emptyList(),
)

@Serializable
internal data class StructuredLyricsDto(
    val synced: Boolean = false,
    val lang: String? = null,
    val line: List<LyricLineDto> = emptyList(),
)

@Serializable
internal data class LyricLineDto(val start: Long? = null, val value: String = "")

@Serializable
internal data class LyricsDto(val value: String = "")
