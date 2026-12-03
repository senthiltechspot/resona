package app.resona

import android.content.ComponentName
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import app.resona.account.AccountRecord
import app.resona.core.data.*
import app.resona.core.designsystem.ResonaTheme
import app.resona.core.model.TrackId
import app.resona.core.player.ResonaPlaybackService
import app.resona.core.provider.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

class PlaybackUiRegressionTest {
    @get:Rule val ui = createAndroidComposeRule<UiTestActivity>()
    private lateinit var dependencies: ResonaDependencies
    private var controller: MediaController? = null
    private lateinit var fixtureContext: android.content.Context
    private val row = LibraryTrackRow("fixture", "Fixture Song", 1000, "Fixture Artist", "Fixture Album", "song", "fixture-account", albumId = "album", artistId = "artist")
    private val provider = object : MusicProvider by FakeMusicProvider(), PlaylistProvider, FavoritesProvider, ArtistProvider {
        override suspend fun playlists(page: PageRequest) = ProviderResult.Success(ProviderPage(listOf(RemotePlaylist("mix", "Fixture Mix")), stableSortKey = "id"))
        override suspend fun playlistTracks(playlistId: String, page: PageRequest) = ProviderResult.Success(ProviderPage(emptyList<app.resona.core.model.Track>(), stableSortKey = "id"))
        override suspend fun replacePlaylistEntries(playlistId: String, expectedRevision: String?, remoteTrackIds: List<String>) = ProviderResult.Success(RemotePlaylist(playlistId, "Fixture Mix"))
        override suspend fun createPlaylist(name: String) = ProviderResult.Success(RemotePlaylist("new", name))
        override suspend fun renamePlaylist(playlistId: String, name: String) = ProviderResult.Success(RemotePlaylist(playlistId, name))
        override suspend fun deletePlaylist(playlistId: String) = ProviderResult.Success(Unit)
        override suspend fun setFavorite(trackId: TrackId, favorite: Boolean) = ProviderResult.Success(Unit)
        override suspend fun artistAlbums(artistId: String) = ProviderResult.Failure(ProviderFailure.Unavailable)
    }
    @Before fun setup() {
        // The instrumentation package owns this fixture DB; never change a user's app library.
        fixtureContext = object : android.content.ContextWrapper(ui.activity.applicationContext) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("ui-fixture-$name", mode)
        }
        val base = DefaultResonaDependencies(fixtureContext)
        val db = androidx.room.Room.inMemoryDatabaseBuilder(ui.activity, ResonaDatabase::class.java).build()
        dependencies = object : ResonaDependencies by base {
            override val database = db
            override val libraryRepository = OfflineFirstLibraryRepository(db.libraryDao())
            override val syncEngine = app.resona.core.sync.LibrarySyncEngine(app.resona.core.sync.DaoLibraryWriter(db.libraryDao()))
            override val favoriteEngine = app.resona.core.sync.FavoriteSyncEngine(app.resona.core.sync.DaoFavoritesStore(db.libraryDao()))
        }
        runBlocking {
            val dao = dependencies.database.libraryDao()
            dao.clearAllLocalData()
            dao.upsertAccount(ProviderAccountEntity(row.accountId, "fixture", "Fixture", "none"))
            dao.upsertLibraryGraph(listOf(ArtistEntity("artist", "Fixture Artist")),
                listOf(AlbumEntity("album", "Fixture Album", "artist")),
                listOf(RecordingEntity(row.recordingId, row.title, row.durationMs)),
                listOf(TrackSourceEntity(row.accountId, row.remoteId, row.recordingId, albumId = "album", artistId = "artist")))
        }
        ui.setContent {
            ResonaTheme(darkTheme = true) {
                ResonaApp(dependencies, AccountRecord(row.accountId, "opensubsonic", "", "", "Fixture"), provider, listOf(row), {})
            }
        }
    }
    @After fun teardown() {
        ui.runOnIdle { controller?.release() }
        dependencies.database.close()
    }
    @Test fun switchingTabsDismissesSavedAndServerPlaylistDetails() {
        ui.onNodeWithContentDescription("Library", useUnmergedTree = true).performClick()
        ui.onNodeWithText("Liked Songs").performClick()
        ui.onNodeWithContentDescription("Home", useUnmergedTree = true).performClick()
        ui.onNodeWithText("Liked Songs").assertDoesNotExist()
        ui.onNodeWithContentDescription("Library", useUnmergedTree = true).performClick()
        ui.onNodeWithText("Fixture Mix").performClick()
        ui.onNodeWithContentDescription("Search", useUnmergedTree = true).performClick()
        ui.onNodeWithText("Fixture Mix").assertDoesNotExist()
        ui.onNodeWithText("Find something to play").assertIsDisplayed()
    }
    @Test fun unsyncedPlayerKeepsFavoritePlaylistAndOutputControls() {
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        ui.runOnIdle {
            future = MediaController.Builder(ui.activity, SessionToken(ui.activity, ComponentName(ui.activity, ResonaPlaybackService::class.java))).buildAsync()
        }
        controller = future.get(15, TimeUnit.SECONDS)
        ui.runOnIdle {
            controller!!.setMediaItem(MediaItem.Builder().setMediaId("unsynced").setUri(Uri.parse("file:///not-played-fixture.mp3"))
                .setMediaMetadata(MediaMetadata.Builder().setTitle("Unsynced Song").setArtist("Fixture Artist")
                    .setExtras(app.resona.playback.providerExtras("unsynced-remote")).build()).build())
        }
        ui.waitUntil(10_000) { ui.onAllNodesWithText("Unsynced Song").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Unsynced Song").performClick()
        ui.onNodeWithContentDescription("Add to playlist").assertIsDisplayed()
        ui.onNodeWithContentDescription("Add to favorites").assertIsDisplayed()
        ui.onNodeWithContentDescription("Cast devices").assertExists()
    }
    @Test fun autoCatalogBoundsLargeListsAndExposesOnlyLibraryIds() = runBlocking {
        fixtureContext.getSharedPreferences("resona_account", android.content.Context.MODE_PRIVATE).edit()
            .putString("id", row.accountId).putString("url", "https://fixture.invalid").putString("user", "fixture").commit()
        val dao = dependencies.database.libraryDao()
        dao.upsertLibraryGraph(emptyList(), emptyList(),
            (1..205).map { RecordingEntity("extra-$it", "Extra $it", 1000) },
            (1..205).map { TrackSourceEntity(row.accountId, "extra-$it", "extra-$it") })
        val catalog = app.resona.playback.AppMediaCatalog(ui.activity, dependencies)
        val groups = catalog.children("songs", 0, Int.MAX_VALUE)
        org.junit.Assert.assertEquals(2, groups.size)
        org.junit.Assert.assertTrue(groups.all { it.mediaMetadata.isBrowsable == true })
        val items = catalog.children(groups.first().mediaId, 0, Int.MAX_VALUE)
        org.junit.Assert.assertEquals(200, items.size)
        org.junit.Assert.assertTrue(items.all { it.localConfiguration == null && it.mediaMetadata.isPlayable == true })
        org.junit.Assert.assertNull(catalog.item("https://attacker.invalid/media"))
        org.junit.Assert.assertEquals(listOf(row.recordingId), catalog.search("Fixture Artist").map { it.mediaId })
        fixtureContext.getSharedPreferences("resona_account", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        Unit
    }
    @Test fun artistCardsOpenAnArtistWithSongAndAlbumFilters() {
        ui.onNodeWithContentDescription("Search", useUnmergedTree = true).performClick()
        ui.onAllNodesWithText("Fixture Artist").onFirst().performClick()
        ui.onAllNodesWithText("Fixture Album").onLast().assertIsDisplayed()
        ui.onAllNodesWithText("Tracks").onLast().performClick()
        ui.onAllNodesWithText("Fixture Song").onLast().assertIsDisplayed()
    }
}
