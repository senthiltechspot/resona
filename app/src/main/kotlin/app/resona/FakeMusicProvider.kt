package app.resona

import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.ProviderId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.RecordingId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.Capability
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderResult
import kotlinx.coroutines.flow.MutableStateFlow

class FakeMusicProvider : MusicProvider {
    override val id = ProviderId("demo")
    override val accountId = ProviderAccountId("demo-account")
    override val displayName = "Resona Demo Library"
    override val capabilities = ProviderCapabilities(browse = Capability.Supported, search = Capability.Supported)
    override val connection = MutableStateFlow(ProviderConnection.Connected)

    private val artist = Artist(ArtistId("signal-collective"), "Signal Collective")
    private val album = Album(AlbumId("afterglow"), "Afterglow", artist, 2026)
    private val demoTracks = listOf(
        Track(TrackId("night-drive"), RecordingId("night-drive"), id, accountId, "night-drive", "Night Drive", artist, album, 356_000,
            streamUri = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"),
        Track(TrackId("slow-orbit"), RecordingId("slow-orbit"), id, accountId, "slow-orbit", "Slow Orbit", artist, album, 412_000,
            streamUri = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3"),
        Track(TrackId("open-sky"), RecordingId("open-sky"), id, accountId, "open-sky", "Open Sky", artist, album, 384_000,
            streamUri = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3"),
    )

    override suspend fun albums(page: PageRequest) = ProviderResult.Success(ProviderPage(listOf(album), stableSortKey = "title,id"))
    override suspend fun tracks(albumId: String?, page: PageRequest) = ProviderResult.Success(ProviderPage(demoTracks, stableSortKey = "disc,track,id"))
    override suspend fun search(query: String, page: PageRequest) = ProviderResult.Success(ProviderPage(
        demoTracks.filter { it.title.contains(query, ignoreCase = true) || it.artist.name.contains(query, ignoreCase = true) }, stableSortKey = "score,title,id",
    ))
    override suspend fun streamUri(trackId: TrackId): ProviderResult<String> {
        val uri = demoTracks.firstOrNull { it.id == trackId }?.streamUri
        return if (uri != null) ProviderResult.Success(uri)
        else ProviderResult.Failure(app.resona.core.provider.ProviderFailure.Remote(404, "Track not found"))
    }
}
