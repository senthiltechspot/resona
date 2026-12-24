package app.resona

import android.content.Context
import app.resona.account.AccountManager
import app.resona.core.data.CredentialStore
import app.resona.core.data.KeystoreCredentialStore
import app.resona.core.data.LibraryRepository
import app.resona.core.data.OfflineFirstLibraryRepository
import app.resona.core.data.ResonaDatabase
import app.resona.core.data.ResonaDatabaseFactory
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.catalog.DefaultProviderCatalog
import app.resona.core.provider.catalog.ProviderCatalog
import app.resona.core.provider.jellyfin.JellyfinProviderFactory
import app.resona.core.provider.subsonic.SubsonicProviderFactory
import app.resona.core.sync.DaoFavoritesStore
import app.resona.core.sync.DaoLibraryWriter
import app.resona.core.sync.FavoriteSyncEngine
import app.resona.core.sync.LibrarySyncEngine
import app.resona.playback.Downloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

interface ResonaDependencies {
    val database: ResonaDatabase
    val libraryRepository: LibraryRepository
    val credentialStore: CredentialStore
    val providerCatalog: ProviderCatalog
    val serverDiscovery: app.resona.core.provider.discovery.ServerDiscovery
    val accountManager: AccountManager
    val appSettings: AppSettings
    val syncEngine: LibrarySyncEngine
    val favoriteEngine: FavoriteSyncEngine
    val downloads: Downloads
    val artistImages: app.resona.artwork.ArtistImageResolver
    val onlineLyrics: app.resona.metadata.LrcLibLyrics
    val appUpdater: app.resona.update.AppUpdater

    /** The configured provider, or the bundled demo provider when no account exists. */
    fun activeProvider(): MusicProvider
}

class DefaultResonaDependencies(context: Context) : ResonaDependencies {
    private val appContext = context.applicationContext

    override val database: ResonaDatabase by lazy { ResonaDatabaseFactory.create(appContext) }
    override val libraryRepository: LibraryRepository by lazy { OfflineFirstLibraryRepository(database.libraryDao()) }
    override val credentialStore: CredentialStore by lazy { KeystoreCredentialStore(appContext) }
    private val lanHttp by lazy { app.resona.net.LanHttp(appContext) }
    override val providerCatalog: ProviderCatalog by lazy {
        val lan: (String) -> okhttp3.OkHttpClient? = { host -> lanHttp.forHost(host) }
        DefaultProviderCatalog(
            listOf(
                SubsonicProviderFactory(lan),
                JellyfinProviderFactory(lan),
                app.resona.core.provider.filetree.WebDavProviderFactory(lan),
                app.resona.provider.LocalFolderProviderFactory(appContext),
                app.resona.provider.ResonaServerProviderFactory(lan, sessionsFor = { app.resona.account.ServerSessions(credentialStore, it) }, device = { appSettings.playbackDevice }),
            ),
        )
    }
    override val serverDiscovery: app.resona.core.provider.discovery.ServerDiscovery by lazy {
        app.resona.discovery.AndroidServerDiscovery(appContext)
    }
    override val accountManager: AccountManager by lazy { AccountManager(appContext, credentialStore, providerCatalog) }
    override val appSettings: AppSettings by lazy { AppSettings(appContext) }
    override val syncEngine: LibrarySyncEngine by lazy {
        LibrarySyncEngine(DaoLibraryWriter(database.libraryDao()))
    }
    override val favoriteEngine: FavoriteSyncEngine by lazy {
        FavoriteSyncEngine(DaoFavoritesStore(database.libraryDao()))
    }
    /** Outlives any screen: a transfer that finishes with the app closed still updates the mirror. */
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val artistImages by lazy { app.resona.artwork.ArtistImageResolver(appContext) }
    override val appUpdater by lazy { app.resona.update.AppUpdater(appContext, appSettings) }
    override val onlineLyrics by lazy { app.resona.metadata.LrcLibLyrics() }

    override val downloads: Downloads by lazy {
        Downloads(appContext, database.libraryDao(), downloadScope).also { it.start() }
    }

    override fun activeProvider(): MusicProvider {
        val record = accountManager.current() ?: return FakeMusicProvider()
        return accountManager.providerFor(record) ?: FakeMusicProvider()
    }
}
