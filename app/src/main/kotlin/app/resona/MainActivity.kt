package app.resona

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import app.resona.library.sortedSongs
import app.resona.library.sortedTracksIndexed
import app.resona.tv.TvCard
import app.resona.tv.TvSafeArea
import app.resona.tv.TvShelf
import app.resona.tv.TvTitle
import app.resona.tv.TvTwoPane
import app.resona.tv.tvFocusFrame
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Download
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.resona.account.AccountRecord
import app.resona.account.SignInResult
import app.resona.core.data.LibraryTrackRow
import app.resona.core.designsystem.ResonaTheme
import app.resona.core.designsystem.ResonaCircleButton
import app.resona.core.designsystem.ResonaSwitch
import app.resona.core.model.Track
import app.resona.ui.SwipeActionRow
import app.resona.ui.rememberReorderState
import app.resona.ui.reorderHandle
import app.resona.ui.reorderableItem
import app.resona.playback.LibraryPlayback
import app.resona.playback.artworkUrl
import app.resona.playback.remoteId
import app.resona.playback.wantsToPlay
import app.resona.playback.toTrack
import app.resona.core.player.ResonaPlaybackService
import app.resona.core.provider.ArtistProvider
import app.resona.core.provider.FavoritesProvider
import app.resona.core.provider.LyricKind
import app.resona.core.provider.TimedLyricLine
import app.resona.core.provider.LyricsProvider
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PlaylistProvider
import app.resona.core.provider.ScrobbleProvider
import app.resona.core.provider.subsonic.SubsonicMusicProvider
import app.resona.core.provider.ProviderResult
import app.resona.core.sync.SyncOutcome
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import app.resona.tv.tvPageEntry

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private val dependencies: ResonaDependencies get() = (application as ResonaApplication).dependencies

    /** Held true only until the first real screen is composed; keeps the system splash up so the
     *  cold-start window is the icon, not a skeleton flashing in and out. */
    @Volatile private var contentReady = false

    /**
     * A TV's "Sign in with your phone" QR code opened from the camera app. A link can come from any
     * app or web page, so it never counts as proof of the TV on screen: the code is still typed.
     */
    private var pairLink by mutableStateOf<app.resona.pairing.PairingTarget?>(null)

    private fun readPairLink(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return
        app.resona.pairing.PairingTarget.parse(intent.data?.toString().orEmpty())?.let { pairLink = it.copy(secret = null) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        readPairLink(intent)
    }

    override fun onStart() {
        super.onStart()
        dependencies.appUpdater.onForeground()
    }

    override fun onStop() {
        if (!isChangingConfigurations) dependencies.appUpdater.onBackground()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        splash.setKeepOnScreenCondition { !contentReady }
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readPairLink(intent)
        setContent {
            ResonaTheme(darkTheme = true) { TvFocusHighlight {
                // MaterialTheme alone does not set LocalContentColor — only a Surface does. Without
                // this the setup screen inherits Color.Black and its text is invisible on the dark
                // background.
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    var ready by remember { mutableStateOf(false) }
                    var failed by remember { mutableStateOf(false) }
                    var retry by remember { mutableStateOf(0) }
                    var account by remember { mutableStateOf<AccountRecord?>(null) }
                    var provider by remember { mutableStateOf<MusicProvider?>(null) }
                    var initialRows by remember { mutableStateOf(emptyList<LibraryTrackRow>()) }
                    LaunchedEffect(retry) {
                        failed = false
                        try {
                            val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                val record = dependencies.accountManager.current()
                                val active = record?.let { dependencies.accountManager.providerFor(it) }
                                val rows = if (active == null || record == null) emptyList() else dependencies.libraryRepository.libraryTracks(record.id).firstOrNull().orEmpty()
                                // Warm preferences and engines away from the first composition.
                                dependencies.appSettings
                                dependencies.syncEngine
                                dependencies.favoriteEngine
                                Triple(record.takeIf { active != null }, active, rows)
                            }
                            account = loaded.first
                            provider = loaded.second
                            initialRows = loaded.third
                            ready = true
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        }
                    }
                    // Let the system splash cover the load; only reveal Compose once there is a
                    // real screen to show. No skeleton — it read as "loading" every launch.
                    LaunchedEffect(ready, failed) { if (ready || failed) contentReady = true }
                    Box(Modifier.fillMaxSize()) {
                    when {
                        failed -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                            Text(stringResource(R.string.startup_failed))
                            TextButton(onClick = { retry++ }) { Text(stringResource(R.string.action_retry)) }
                        }
                        !ready -> Box(Modifier.fillMaxSize())
                        account == null -> AccountSetupScreen(
                            descriptors = dependencies.providerCatalog.visibleDescriptors(includeUnstable = false),
                            discover = { hints -> dependencies.serverDiscovery.discover(hints) },
                            onSignIn = { blueprint ->
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    dependencies.accountManager.signIn(blueprint)
                                }
                            },
                            onSignedIn = { ready = false; retry++ },
                        )
                        provider != null -> ResonaApp(dependencies, account!!, provider!!, initialRows, onSignOut = {
                            dependencies.accountManager.signOut()
                            account = null
                            provider = null
                            initialRows = emptyList()
                        })
                    }
                    app.resona.update.UpdateBanner(dependencies.appUpdater, remember { dependencies.appSettings.dismissedUpdate }, Modifier.align(Alignment.TopCenter))
                    pairLink?.let { link ->
                        if (!ready) return@let
                        if (account == null || provider == null) {
                            val context = androidx.compose.ui.platform.LocalContext.current
                            val message = stringResource(R.string.pair_phone_not_signed_in)
                            LaunchedEffect(link) {
                                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                                pairLink = null
                            }
                        } else {
                            val paired by androidx.compose.runtime.produceState<Result<app.resona.pairing.PairedAccount?>?>(null, link) {
                                value = Result.success(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dependencies.accountManager.exportForPairing() })
                            }
                            paired?.let { app.resona.pairing.SignInTvScreen(account = it.getOrNull(), initial = link, onClose = { pairLink = null }) }
                        }
                    }
                    }
                }
            } }
        }
    }
}

private enum class Destination { Home, Search, Library, Settings }

private fun destinationIcon(item: Destination): androidx.compose.ui.graphics.vector.ImageVector = when (item) {
    Destination.Home -> Icons.Outlined.Home
    Destination.Search -> Icons.Outlined.Search
    Destination.Library -> Icons.Outlined.LibraryMusic
    Destination.Settings -> Icons.Outlined.Settings
}

@Composable
private fun destinationLabel(item: Destination): String = stringResource(
    when (item) {
        Destination.Home -> R.string.tab_home
        Destination.Search -> R.string.tab_search
        Destination.Library -> R.string.tab_library
        Destination.Settings -> R.string.tab_settings
    },
)

@Composable
private fun DestinationIcon(item: Destination) {
    Icon(destinationIcon(item), contentDescription = null)
}

@Composable
private fun DestinationLabel(item: Destination) {
    Text(destinationLabel(item))
}

/** Android TV / Google TV: driven by a D-pad remote, viewed from across the room. */
@Composable
internal fun rememberIsTelevision(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) {
        val uiMode = context.getSystemService(android.app.UiModeManager::class.java)?.currentModeType
        uiMode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    }
}


/**
 * Focus is the only cursor on a TV, and Material's default 10% focus overlay is invisible from a
 * sofa. Boost the focused state layer for every ripple-based control on TV.
 */
@Composable
internal fun TvFocusHighlight(content: @Composable () -> Unit) {
    if (!rememberIsTelevision()) {
        content()
        return
    }
    androidx.compose.runtime.CompositionLocalProvider(
        app.resona.core.designsystem.LocalResonaTv provides true,
        androidx.compose.material3.LocalRippleConfiguration provides androidx.compose.material3.RippleConfiguration(
            color = MaterialTheme.colorScheme.primary,
            rippleAlpha = androidx.compose.material.ripple.RippleAlpha(
                draggedAlpha = 0.16f,
                focusedAlpha = 0.38f,
                hoveredAlpha = 0.08f,
                pressedAlpha = 0.24f,
            ),
        ),
        content = content,
    )
}

private typealias Descriptor = app.resona.core.provider.catalog.ProviderDescriptor
private typealias Blueprint = app.resona.core.provider.catalog.AccountBlueprint

private fun providerGlyph(d: Descriptor): androidx.compose.ui.graphics.vector.ImageVector = when {
    d.id.value == "localfolder" -> Icons.Default.Folder
    d.id.value == "webdav" || d.id.value in setOf("gdrive", "onedrive", "dropbox") -> Icons.Default.Cloud
    d.id.value == "smb" -> Icons.Default.Lan
    d.kind == app.resona.core.provider.catalog.ProviderKind.MusicServer -> Icons.Default.Dns
    else -> Icons.Default.Storage
}

@Composable
private fun AccountSetupScreen(
    descriptors: List<Descriptor>,
    discover: (List<app.resona.core.provider.catalog.DiscoveryHint>) -> kotlinx.coroutines.flow.Flow<app.resona.core.provider.discovery.DiscoveredServer>,
    onSignIn: suspend (Blueprint) -> SignInResult,
    onSignedIn: (AccountRecord) -> Unit,
) {
    val fallback = remember {
        Descriptor(
            id = app.resona.core.model.ProviderId("opensubsonic"),
            displayName = "Navidrome / OpenSubsonic",
            kind = app.resona.core.provider.catalog.ProviderKind.MusicServer,
            auth = app.resona.core.provider.catalog.AuthModel.UrlPassword(),
        )
    }
    val all = descriptors.ifEmpty { listOf(fallback) }
    var chosen by remember { mutableStateOf<SetupChoice?>(null) }
    // A TV starts with "Sign in with your phone": typing a server and password with a remote is slow.
    val isTv = rememberIsTelevision()
    var withPhone by rememberSaveable { mutableStateOf(isTv) }
    // System back / back gesture returns to the provider list from the credential step, and on a
    // TV from the provider list to "Sign in with your phone".
    BackHandler(enabled = chosen != null) { chosen = null }
    BackHandler(enabled = chosen == null && isTv && !withPhone) { withPhone = true }

    if (withPhone) {
        var signedIn by remember { mutableStateOf<AccountRecord?>(null) }
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            app.resona.pairing.TvPhoneSignIn(
                signIn = { paired ->
                    val blueprint = Blueprint(
                        providerId = app.resona.core.model.ProviderId(paired.providerId),
                        baseUrl = paired.baseUrl,
                        username = paired.username,
                        secret = paired.secret,
                        allowCleartext = paired.allowCleartext,
                        extras = paired.extras,
                    )
                    when (val result = onSignIn(blueprint)) {
                        is SignInResult.Success -> { signedIn = result.record; null }
                        is SignInResult.Failed -> result.reason
                        is SignInResult.InvalidInput -> result.reason
                    }
                },
                onSignedIn = { signedIn?.let(onSignedIn) },
                onUseRemote = { withPhone = false },
            )
        }
        return
    }

    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        androidx.compose.animation.AnimatedContent(
            targetState = chosen,
            transitionSpec = {
                if (targetState != null) {
                    (slideInVertically { it / 4 } + fadeIn()) togetherWith fadeOut()
                } else {
                    fadeIn() togetherWith (slideOutVertically { it / 4 } + fadeOut())
                }
            },
            label = "setup-step",
        ) { step ->
            if (step == null) {
                ProviderPickerStep(all, discover, onPick = { chosen = it })
            } else {
                CredentialStep(step, onBack = { chosen = null }, onSignIn = onSignIn, onSignedIn = onSignedIn)
            }
        }
    }
}

/** What the picker handed to the credential step: a backend plus anything a scan pre-filled. */
private data class SetupChoice(
    val descriptor: Descriptor,
    val prefillUrl: String? = null,
    val presetCleartext: Boolean = false,
)

@Composable
private fun ProviderPickerStep(
    providers: List<Descriptor>,
    discover: (List<app.resona.core.provider.catalog.DiscoveryHint>) -> kotlinx.coroutines.flow.Flow<app.resona.core.provider.discovery.DiscoveredServer>,
    onPick: (SetupChoice) -> Unit,
) {
    val scanScope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(false) }
    val found = remember { androidx.compose.runtime.mutableStateListOf<app.resona.core.provider.discovery.DiscoveredServer>() }
    val allHints = remember(providers) { providers.flatMap { it.discovery }.distinct() }

    fun scan() {
        if (scanning) return
        scanning = true; scanned = false; found.clear()
        scanScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(20_000) {
                discover(allHints).collect { s ->
                    // The same server can answer twice: a reply that says what it is (and its name) wins.
                    val at = found.indexOfFirst { it.baseUrl == s.baseUrl }
                    if (at < 0) found.add(s) else if (found[at].name == found[at].host && s.name != s.host) found[at] = s
                }
            }
            scanning = false; scanned = true
        }
    }
    // Look straight away: most people's server is on the same Wi-Fi.
    LaunchedEffect(allHints) { if (allHints.isNotEmpty() && !scanned) scan() }

    val isTv = rememberIsTelevision()
    val scanFocus = remember { androidx.compose.ui.focus.FocusRequester() }

    val header: @Composable () -> Unit = {
        Box(
            Modifier.size(if (isTv) 52.dp else 60.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.LibraryMusic, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(if (isTv) 28.dp else 32.dp))
        }
        Spacer(Modifier.height(if (isTv) 20.dp else 24.dp))
        Text(stringResource(R.string.setup_pick_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.setup_pick_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val scanSection: @Composable () -> Unit = {
        SetupOptionCard(
            icon = Icons.Default.Wifi,
            title = if (scanning) stringResource(R.string.setup_scanning) else stringResource(R.string.setup_scan),
            subtitle = when {
                scanning -> stringResource(R.string.setup_scan_running)
                scanned && found.isEmpty() -> stringResource(R.string.setup_scan_none)
                else -> stringResource(R.string.setup_scan_help)
            },
            trailing = { if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
            enabled = !scanning,
            modifier = Modifier.focusRequester(scanFocus),
            onClick = ::scan,
        )
        // A TV screen never scrolls, so it shows only the first couple of servers found.
        found.take(if (isTv) 2 else found.size).forEach { s ->
            val match = providers.firstOrNull { it.id == s.providerId && !it.comingSoon }
                ?: providers.first { !it.comingSoon && it.auth is app.resona.core.provider.catalog.AuthModel.UrlPassword }
            SetupOptionCard(
                icon = Icons.Default.Dns,
                title = s.name,
                subtitle = s.baseUrl,
                onClick = {
                    onPick(
                        SetupChoice(
                            descriptor = match,
                            prefillUrl = s.baseUrl,
                            presetCleartext = s.baseUrl.startsWith("http://"),
                        ),
                    )
                },
            )
        }
    }

    val backendCard: @Composable (Descriptor, Modifier) -> Unit = { d, modifier ->
        SetupOptionCard(
            icon = providerGlyph(d),
            title = d.displayName,
            subtitle = if (d.comingSoon) stringResource(R.string.setup_coming_soon) else d.tagline,
            dimmed = d.comingSoon,
            enabled = !d.comingSoon,
            modifier = modifier,
            onClick = { onPick(SetupChoice(d)) },
        )
    }

    val chooseLabel: @Composable () -> Unit = {
        Text(
            stringResource(R.string.setup_or_choose),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
    }

    if (isTv) {
        // TV: one fixed screen, no scrolling — intro and network scan on the left, backends as a
        // grid on the right. Focus starts on the scan so the remote has somewhere to begin.
        LaunchedEffect(Unit) { runCatching { scanFocus.requestFocus() } }
        Row(
            Modifier.fillMaxSize().padding(TvSafeArea),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(0.42f)) {
                header()
                Spacer(Modifier.height(28.dp))
                if (allHints.isNotEmpty()) scanSection()
            }
            Column(Modifier.weight(0.58f)) {
                chooseLabel()
                providers.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { d -> backendCard(d, Modifier.weight(1f).fillMaxHeight()) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 36.dp),
    ) {
        header()
        Spacer(Modifier.height(28.dp))

        if (allHints.isNotEmpty()) {
            scanSection()
            Spacer(Modifier.height(20.dp))
            chooseLabel()
        }

        providers.forEach { d -> backendCard(d, Modifier) }
    }
}

@Composable
private fun SetupOptionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    dimmed: Boolean = false,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(bottom = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (dimmed) 0.4f else 0.7f))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (dimmed) 0.25f else 1f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun CredentialStep(
    choice: SetupChoice,
    onBack: () -> Unit,
    onSignIn: suspend (Blueprint) -> SignInResult,
    onSignedIn: (AccountRecord) -> Unit,
) {
    val descriptor = choice.descriptor
    val urlPassword = descriptor.auth as? app.resona.core.provider.catalog.AuthModel.UrlPassword
    var url by rememberSaveable(descriptor.id.value) { mutableStateOf(choice.prefillUrl.orEmpty()) }
    var user by rememberSaveable(descriptor.id.value) { mutableStateOf("") }
    var pass by rememberSaveable(descriptor.id.value) { mutableStateOf("") }
    var allowCleartext by rememberSaveable(descriptor.id.value) { mutableStateOf(choice.presetCleartext) }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var advancedOpen by rememberSaveable(descriptor.id.value) { mutableStateOf(false) }
    var accountLabel by rememberSaveable(descriptor.id.value) { mutableStateOf("") }
    var insecureTls by rememberSaveable(descriptor.id.value) { mutableStateOf(false) }
    var customHeaders by rememberSaveable(descriptor.id.value) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val cleartext = url.trim().startsWith("http://", ignoreCase = true)

    fun submit(blueprint: Blueprint) {
        busy = true; error = null
        scope.launch {
            when (val result = onSignIn(blueprint)) {
                is SignInResult.Success -> onSignedIn(result.record)
                is SignInResult.Failed -> error = result.reason
                is SignInResult.InvalidInput -> error = result.reason
            }
            busy = false
        }
    }

    val isTv = rememberIsTelevision()
    val firstFieldFocus = remember { androidx.compose.ui.focus.FocusRequester() }

    val header: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !busy) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
            }
            Text(descriptor.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(20.dp))
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(providerGlyph(descriptor), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (descriptor.tagline.isNotBlank()) descriptor.tagline else stringResource(R.string.setup_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val errorRow: @Composable () -> Unit = {
        error?.let {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                Text(it, Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    // Folder and coming-soon backends have no form; both layouts show the same short body.
    val simpleBody: (@Composable () -> Unit)? = when {
        descriptor.auth is app.resona.core.provider.catalog.AuthModel.LocalFolder -> {
            {
                val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
                ) { uri ->
                    if (uri != null) {
                        submit(Blueprint(descriptor.id, baseUrl = uri.toString(), extras = mapOf("treeUri" to uri.toString())))
                    }
                }
                Button(
                    onClick = { folderPicker.launch(null) },
                    enabled = !busy,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp).focusRequester(firstFieldFocus),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(stringResource(R.string.setup_choose_folder), fontWeight = FontWeight.SemiBold)
                    }
                }
                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        urlPassword == null -> {
            { Text(stringResource(R.string.setup_coming_soon_body), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        else -> null
    }

    val fields: @Composable () -> Unit = {
        val form = urlPassword!!
        SetupField(
            value = url, onValueChange = { url = it },
            label = form.urlLabel,
            placeholder = form.urlPlaceholder ?: "https://music.example.com",
            leading = Icons.Default.Language,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(14.dp))
        SetupField(
            value = user, onValueChange = { user = it },
            label = form.usernameLabel, leading = Icons.Default.Person,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(14.dp))
        SetupField(
            value = pass, onValueChange = { pass = it },
            label = stringResource(R.string.setup_password), leading = Icons.Default.Lock,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            visualTransformation = if (passwordVisible) {
                androidx.compose.ui.text.input.VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailing = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = stringResource(
                            if (passwordVisible) R.string.setup_hide_password else R.string.setup_show_password,
                        ),
                    )
                }
            },
        )
    }

    val cleartextConsent: @Composable () -> Unit = {
        if (cleartext) {
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.errorContainer).padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = allowCleartext, onCheckedChange = { allowCleartext = it })
                    Text(
                        stringResource(R.string.setup_allow_cleartext),
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                Text(
                    stringResource(R.string.setup_cleartext_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }

    val hasAdvanced = urlPassword != null &&
        (urlPassword.allowAccountLabel || urlPassword.allowInsecureTlsToggle || urlPassword.allowCustomHeaders)

    val advancedToggle: @Composable () -> Unit = {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { advancedOpen = !advancedOpen }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.setup_advanced), style = MaterialTheme.typography.labelLarge)
            Icon(
                if (advancedOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
            )
        }
    }

    val advancedFields: @Composable () -> Unit = {
        val form = urlPassword!!
        Column {
            if (form.allowAccountLabel) {
                SetupField(
                    value = accountLabel, onValueChange = { accountLabel = it },
                    label = stringResource(R.string.setup_account_label), leading = Icons.Default.Edit,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                Spacer(Modifier.height(14.dp))
            }
            if (form.allowCustomHeaders) {
                val remote = rememberRemoteTextField()
                OutlinedTextField(
                    value = customHeaders,
                    onValueChange = { customHeaders = it },
                    label = { Text(stringResource(R.string.setup_custom_headers)) },
                    minLines = 2,
                    maxLines = if (isTv) 2 else Int.MAX_VALUE,
                    shape = RoundedCornerShape(12.dp),
                    readOnly = remote.readOnly,
                    modifier = Modifier.fillMaxWidth().remoteFriendly(remote),
                )
                Spacer(Modifier.height(14.dp))
            }
            if (form.allowInsecureTlsToggle) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer).padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = insecureTls, onCheckedChange = { insecureTls = it })
                        Text(
                            stringResource(R.string.setup_insecure_tls),
                            Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    Text(
                        stringResource(R.string.setup_insecure_tls_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            Text(
                stringResource(R.string.setup_encrypted_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val connectButton: @Composable () -> Unit = {
        Button(
            onClick = {
                submit(
                    Blueprint(
                        providerId = descriptor.id,
                        baseUrl = url.trim(),
                        username = user.trim(),
                        secret = pass,
                        allowCleartext = allowCleartext,
                        extras = buildMap {
                            accountLabel.trim().takeIf { it.isNotEmpty() }?.let { put("label", it) }
                            if (insecureTls) put("insecureTls", "true")
                            customHeaders.trim().takeIf { it.isNotEmpty() }?.let { put("headers", it) }
                        },
                    ),
                )
            },
            enabled = !busy && url.isNotBlank() && user.isNotBlank() && pass.isNotEmpty() &&
                (!cleartext || allowCleartext),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Text(stringResource(R.string.setup_connect), fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (isTv) {
        // TV: one fixed screen, no scrolling. What this backend is (and any security consent) sits
        // on the left; the form sits on the right. "Advanced" swaps the form fields for the
        // advanced ones instead of growing the page. Text fields are never auto-focused: that would
        // open the on-screen keyboard over the form before the user picks a field.
        if (descriptor.auth is app.resona.core.provider.catalog.AuthModel.LocalFolder) {
            LaunchedEffect(Unit) { runCatching { firstFieldFocus.requestFocus() } }
        }
        Row(
            Modifier.fillMaxSize().padding(TvSafeArea),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(0.42f)) {
                header()
                cleartextConsent()
                if (hasAdvanced && simpleBody == null) advancedToggle()
            }
            Column(Modifier.weight(0.58f)) {
                if (simpleBody != null) {
                    simpleBody()
                } else {
                    if (advancedOpen) advancedFields() else fields()
                    errorRow()
                    Spacer(Modifier.height(24.dp))
                    connectButton()
                }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        header()
        Spacer(Modifier.height(28.dp))
        if (simpleBody != null) {
            simpleBody()
            return@Column
        }
        fields()
        cleartextConsent()
        if (hasAdvanced) {
            advancedToggle()
            AnimatedVisibility(visible = advancedOpen) { advancedFields() }
        }
        errorRow()
        Spacer(Modifier.height(28.dp))
        connectButton()
    }
}

/** Text field for the connect form: labelled, icon-led, and readable on the dark ground. */
@Composable
private fun SetupField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leading: androidx.compose.ui.graphics.vector.ImageVector,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation =
        androidx.compose.ui.text.input.VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val remote = rememberRemoteTextField()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        leadingIcon = { Icon(leading, contentDescription = null) },
        trailingIcon = trailing,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        readOnly = remote.readOnly,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = Color.Transparent,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier.fillMaxWidth().remoteFriendly(remote),
    )
}

@Composable
private fun rememberMediaController(): MediaController? {
    val context = androidx.compose.ui.platform.LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        val token = SessionToken(context, ComponentName(context, ResonaPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        var watch: AutoCloseable? = null
        future.addListener(
            {
                runCatching { future.get() }.onSuccess {
                    watch = app.resona.playback.VideoOutput.watch(it)
                    controller = it
                }
            },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            runCatching { watch?.close() }
            controller = null
            MediaController.releaseFuture(future)
        }
    }
    return controller
}

@Composable
internal fun ResonaApp(dependencies: ResonaDependencies, account: AccountRecord, provider: MusicProvider,
    initialRows: List<LibraryTrackRow>, onSignOut: () -> Unit) {
    val libraryPlayback = remember(provider) { LibraryPlayback(dependencies.libraryRepository, provider) }
    val playlistEditor = remember(provider, account.id) {
        val processor = app.resona.core.sync.OutboxProcessor(
            app.resona.core.sync.DaoOutboxStore(dependencies.database.libraryDao()),
            app.resona.playback.playlistHandlers { provider as? PlaylistProvider },
        )
        app.resona.playback.PlaylistEditor(dependencies.database.libraryDao(), processor, account.id)
    }
    val playlistUndoStack = remember(playlistEditor) { app.resona.playback.PlaylistUndoStack(playlistEditor) }
    var canUndo by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var tracksLoadFailed by remember { mutableStateOf(false) }
    var libraryTracks by remember(account.id) { mutableStateOf(initialRows) }
    var destination by remember { mutableStateOf(Destination.Home) }
    val syncState by dependencies.syncEngine.state.collectAsState()
    val controller = rememberMediaController()
    var nowPlaying by remember { mutableStateOf<NowPlaying?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showAllSongs by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var openSavedList by rememberSaveable { mutableStateOf<String?>(null) }
    var openAlbum by remember { mutableStateOf<app.resona.core.model.Album?>(null) }
    var openArtist by remember { mutableStateOf<String?>(null) }
    var openArtistAlbums by remember { mutableStateOf<app.resona.core.model.Artist?>(null) }
    var playlists by remember { mutableStateOf(emptyList<app.resona.core.provider.RemotePlaylist>()) }
    var openPlaylist by remember { mutableStateOf<app.resona.core.provider.RemotePlaylist?>(null) }
    var addingToPlaylist by remember { mutableStateOf<List<LibraryTrackRow>>(emptyList()) }
    var pendingDownload by remember { mutableStateOf<List<LibraryTrackRow>>(emptyList()) }
    var offlineMode by remember { mutableStateOf(dependencies.appSettings.offlineMode) }
    var queueRestored by remember { mutableStateOf(false) }
    // Cancels an in-flight progressive queue load so a rapid series of taps/skips does not stack up
    // dozens of stream-URL fetches, each racing to call setMediaItems.
    var playbackJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Shared playback state so every list row can show a play/pause toggle and a live progress bar
    // for whatever is currently playing.
    var currentMediaId by remember { mutableStateOf<String?>(null) }
    var progressFraction by remember { mutableStateOf(0f) }
    // Identity for whatever we queue, keyed by mediaId (the recording id). MediaMetadata.extras do
    // not reliably survive the controller↔session round trip, so the Now Playing actions read this
    // rather than depending on them.
    val queuedIdentity = remember { mutableStateMapOf<String, LibraryTrackRow>() }
    fun rememberIdentity(rows: List<LibraryTrackRow>) {
        rows.forEach { queuedIdentity[it.recordingId] = it }
    }

    val scope = rememberCoroutineScope()
    // A dedicated SupervisorJob scope for playback: one failed job here (a bad stream URL, a
    // provider error) must not cancel the scope and leave every later "play this song" tap dead.
    val playbackScope = remember {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    }
    DisposableEffect(Unit) { onDispose { playbackScope.cancel() } }

    /**
     * Start playback at [startIndex] the instant its one stream URL resolves, then fill the rest of
     * the queue around it in the background. A long list used to resolve every track's URL up front
     * — one network round trip each — before the first note could play, which left the mini-player
     * stuck and piled up on every quick skip.
     */
    fun startProgressiveQueue(
        startIndex: Int,
        count: Int,
        startPositionMs: Long,
        autoPlay: Boolean,
        resolve: suspend (Int) -> MediaItem?,
        onHeadReady: (() -> Unit)? = null,
        onNoneAvailable: (() -> Unit)? = null,
    ) {
        val player = controller ?: return
        if (count <= 0) return
        val start = startIndex.coerceIn(0, count - 1)
        // Never let a resolve failure escape: a single bad stream URL used to crash this coroutine,
        // which cancels the whole rememberCoroutineScope — after that every later tap silently did
        // nothing ("adds to the player but doesn't play").
        suspend fun tryResolve(i: Int): MediaItem? =
            try { resolve(i) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { null }
        playbackJob?.cancel()
        playbackJob = playbackScope.launch {
            try {
                // Head: the tapped track, or the nearest playable one if it is unavailable.
                var headIdx = -1
                var head: MediaItem? = tryResolve(start)
                if (head != null) {
                    headIdx = start
                } else {
                    for (i in start + 1 until count) { head = tryResolve(i); if (head != null) { headIdx = i; break } }
                    if (head == null) for (i in start - 1 downTo 0) { head = tryResolve(i); if (head != null) { headIdx = i; break } }
                }
                val headItem = head ?: run { onNoneAvailable?.invoke(); return@launch }
                player.setMediaItems(listOf(headItem), 0, startPositionMs)
                player.prepare()
                if (autoPlay) player.play()
                onHeadReady?.invoke()

                // Everything after the head, appended in small batches so it is queued before needed.
                val batch = ArrayList<MediaItem>(6)
                for (i in headIdx + 1 until count) {
                    ensureActive()
                    tryResolve(i)?.let { batch += it }
                    if (batch.size >= 6) { player.addMediaItems(batch.toList()); batch.clear() }
                }
                ensureActive()
                if (batch.isNotEmpty()) player.addMediaItems(batch.toList())

                // Everything before the head, spliced in as one block so "previous" reaches it in order.
                val before = ArrayList<MediaItem>(headIdx.coerceAtLeast(0))
                for (i in 0 until headIdx) { ensureActive(); tryResolve(i)?.let { before += it } }
                ensureActive()
                if (before.isNotEmpty()) player.addMediaItems(0, before.toList())
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Throwable) {
                onNoneAvailable?.invoke()
            }
        }
    }

    val appContext = androidx.compose.ui.platform.LocalContext.current
    val backupExportedFormat = stringResource(R.string.settings_backup_exported)
    val backupFailedText = stringResource(R.string.settings_backup_failed)
    val backupImportedFormat = stringResource(R.string.settings_backup_imported)
    val backupImportFailedText = stringResource(R.string.settings_backup_import_failed)
    var backupStatus by remember { mutableStateOf<String?>(null) }
    val backupDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val backup = SettingsBackup()
                val document = backup.export(
                    dependencies.appSettings,
                    JsonLibrarySnapshot(dependencies.database.libraryDao()),
                )
                val bytes = backup.write(uri, appContext, document)
                backupStatus = backupExportedFormat.format(bytes)
            } catch (_: Exception) {
                backupStatus = backupFailedText
            }
        }
    }
    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val backup = SettingsBackup()
                val text = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("could not open backup")
                val document = backup.parse(text)
                require(document.optInt("version", -1) == SettingsBackup.CURRENT_VERSION)
                val restored = backup.restore(
                    document,
                    dependencies.appSettings,
                    JsonLibrarySnapshot(dependencies.database.libraryDao()),
                )
                offlineMode = dependencies.appSettings.offlineMode
                backupStatus = backupImportedFormat.format(restored)
            } catch (_: Exception) {
                backupStatus = backupImportFailedText
            }
        }
    }
    fun enqueueDownloads(rows: List<LibraryTrackRow>) {
        scope.launch {
            rows.forEach { runCatching { dependencies.downloads.enqueue(it.accountId, it.remoteId, null, provider) } }
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        val targets = pendingDownload
        pendingDownload = emptyList()
        if (targets.isNotEmpty()) enqueueDownloads(targets)
    }

    /** Enqueue [rows] for offline, asking for the notification permission first when needed. */
    fun requestDownload(rows: List<LibraryTrackRow>) {
        if (rows.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = rows
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            enqueueDownloads(rows)
        }
    }

    LaunchedEffect(provider) {
        tracksLoadFailed = false
        if (initialRows.isEmpty()) when (val result = provider.tracks()) {
            is ProviderResult.Success -> tracks = result.value.items
            is ProviderResult.Failure -> {
                tracks = emptyList()
                tracksLoadFailed = true
            }
        }
        playlists = (provider as? PlaylistProvider)?.let {
            (it.playlists() as? ProviderResult.Success)?.value?.items
        }.orEmpty()
    }
    LaunchedEffect(Unit) {
        dependencies.libraryRepository.libraryTracks(account.id).collectLatest { libraryTracks = it }
    }
    // Home is offline-first: the synced library is the source of truth, so a relaunch shows music
    // immediately instead of waiting on the network. The live fetch only fills the gap before the
    // first sync has produced anything.
    val homeTracks = remember(libraryTracks, tracks, provider) {
        val source = if (libraryTracks.isNotEmpty()) libraryTracks.map { it.toTrack(provider) } else tracks
        // The server often holds the same song as several files (a single and an album cut), each
        // its own recording, so the raw list shows visible duplicates. Collapse by title+artist.
        source
            .distinctBy { "${it.title.trim().lowercase()}|${it.artist.name.trim().lowercase()}" }
            .distinctBy { it.id.value } // guard the LazyColumn keys: a repeated id crashes the list
            .take(200)
    }
    var recentlyPlayed by remember { mutableStateOf(emptyList<LibraryTrackRow>()) }
    LaunchedEffect(Unit) {
        dependencies.libraryRepository.recentHistory(account.id, 20).collectLatest { history ->
            recentlyPlayed = history.distinctBy { it.recordingId }
        }
    }
    var starredIds by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) {
        dependencies.libraryRepository.starredRecordingIds().collectLatest { starredIds = it.toSet() }
    }
    var offlineIds by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) {
        dependencies.libraryRepository.offlineRecordingIds().collectLatest { offlineIds = it.toSet() }
    }
    var blockedSyncCount by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        dependencies.libraryRepository.blockedSyncCount().collectLatest { blockedSyncCount = it }
    }
    // The library must fill itself in after setup — nobody should have to find "Sync now" in
    // Settings to see their music. Runs once per process, when this account has never synced —
    // per account, not "database empty", so switching servers still gets its first sync.
    var autoSyncDone by remember(provider) { mutableStateOf(false) }
    LaunchedEffect(provider) {
        if (autoSyncDone) return@LaunchedEffect
        autoSyncDone = true
        if (dependencies.database.libraryDao().sourceCount(account.id) == 0) {
            runCatching { dependencies.syncEngine.sync(provider) }
            playlists = reloadPlaylists(provider)
        }
    }
    // On start: recover and drain the async engines (outbox, pending favourites, queued downloads).
    LaunchedEffect(provider) {
        runCatching {
            playlistEditor.recoverAndRun()
            (provider as? FavoritesProvider)?.let { dependencies.favoriteEngine.pushPending(it) }
            // Media3's DownloadManager resumes its own queue; nothing to drain here (ADR-002).
        }
    }
    // Restore the persisted queue into an empty player exactly once per process.
    LaunchedEffect(controller, libraryTracks) {
        val player = controller ?: return@LaunchedEffect
        if (queueRestored || player.mediaItemCount > 0 || libraryTracks.isEmpty()) return@LaunchedEffect
        val byId = libraryTracks.associateBy { it.recordingId }
        val queued = dependencies.libraryRepository.queue().firstOrNull()
            .orEmpty().sortedBy { it.position }.mapNotNull { byId[it.recordingId] }
        rememberIdentity(queued)
        queueRestored = true
        if (queued.isNotEmpty()) {
            // Resume where playback actually stopped, not at the top of the queue. Progressive so a
            // long queue does not block the first frame on resolving every stream URL.
            val index = dependencies.appSettings.lastQueueIndex.coerceIn(0, queued.lastIndex)
            startProgressiveQueue(
                startIndex = index,
                count = queued.size,
                startPositionMs = dependencies.appSettings.lastPositionMs,
                autoPlay = false,
                resolve = { libraryPlayback.mediaItemFor(queued[it], allowNetwork = !offlineMode) },
            )
        }
    }
    // Persist the position whenever playback pauses or the item changes; writing on every tick
    // would hammer prefs for no benefit, and Media3 reports both of these reliably.
    DisposableEffect(controller) {
        val player = controller
        val positionListener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                if (!playing) player?.let {
                    dependencies.appSettings.rememberPlaybackPosition(it.currentMediaItemIndex, it.currentPosition)
                }
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                player?.let { dependencies.appSettings.rememberPlaybackPosition(it.currentMediaItemIndex, 0L) }
            }
        }
        player?.addListener(positionListener)
        onDispose {
            player?.let { dependencies.appSettings.rememberPlaybackPosition(it.currentMediaItemIndex, it.currentPosition) }
            player?.removeListener(positionListener)
        }
    }
    DisposableEffect(controller) {
        val player = controller
        fun refreshNowPlaying(p: Player) {
            // Keep the mini-player sticky. setMediaItems()/prepare() (new playlist, next song, Cast
            // handoff) briefly reports an empty timeline or blank metadata while the swap is in
            // flight; clearing on those frames made the player flicker away and back. Only drop it
            // on a genuine stop: the queue is empty *and* the player has gone idle.
            if (p.mediaItemCount == 0 && p.currentMediaItem == null && p.playbackState == Player.STATE_IDLE) {
                nowPlaying = null
                currentMediaId = null
                return
            }
            val meta = p.mediaMetadata
            val mediaId = p.currentMediaItem?.mediaId
            val sameItem = mediaId == null || mediaId == currentMediaId
            mediaId?.let { currentMediaId = it }
            val title = meta.title?.toString() ?: nowPlaying?.title
            if (title != null) {
                val artist = meta.artist?.toString()?.takeIf { it.isNotBlank() } ?: nowPlaying?.artist.orEmpty()
                val artwork = meta.artworkUri?.toString() ?: nowPlaying?.artworkUrl
                // The next item's own type: keeping the last one left a video box (and its
                // full-screen controls) up when a video was followed by a song.
                val mimeType = mediaId?.let { queuedIdentity[it] }?.mimeType
                    ?: nowPlaying?.mimeType?.takeIf { sameItem }
                nowPlaying = NowPlaying(title, artist, artwork, mimeType)
            }
        }
        // Accurate play-duration tracking. onMediaItemTransition fires *after* the player has moved
        // on, so currentPosition/mediaId there describe the next track, not the one that ended — the
        // old code credited every skip to the wrong song with ~0 ms. Instead accrue wall-clock time
        // spent playing the current item and flush it (against the item that just ended) on
        // transition, end, and dispose.
        var trackedId: String? = player?.currentMediaItem?.mediaId
        var accruedMs = 0L
        var segmentStart = if (player?.isPlaying == true) android.os.SystemClock.elapsedRealtime() else 0L
        fun pauseAccrual() {
            if (segmentStart > 0L) {
                accruedMs += android.os.SystemClock.elapsedRealtime() - segmentStart
                segmentStart = 0L
            }
        }
        fun flush(id: String?, completed: Boolean) {
            pauseAccrual()
            if (id != null && accruedMs >= 3_000) {
                recordHistory(dependencies, scope, id, accruedMs, completed)
                scrobbleIfSupported(provider, libraryTracks, scope, id, completed, accruedMs)
            }
            accruedMs = 0L
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) {
                isPlaying = value
                if (value) { if (segmentStart == 0L) segmentStart = android.os.SystemClock.elapsedRealtime() } else pauseAccrual()
            }
            override fun onMediaMetadataChanged(metadata: MediaMetadata) { player?.let(::refreshNowPlaying) }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                player?.let(::refreshNowPlaying)
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                val auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                flush(trackedId, completed = auto)
                trackedId = item?.mediaId
                segmentStart = if (player?.isPlaying == true) android.os.SystemClock.elapsedRealtime() else 0L
                player?.let(::refreshNowPlaying)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) flush(trackedId, completed = true)
            }
        }
        player?.let {
            isPlaying = it.isPlaying
            refreshNowPlaying(it)
            it.addListener(listener)
        }
        onDispose {
            flush(trackedId, completed = false)
            player?.removeListener(listener)
        }
    }

    // Position for the in-row progress bars. One ticker for the whole app; cheap while paused.
    LaunchedEffect(controller, isPlaying) {
        val player = controller ?: return@LaunchedEffect
        while (true) {
            val dur = player.duration
            progressFraction = if (dur > 0) (player.currentPosition.toFloat() / dur).coerceIn(0f, 1f) else 0f
            kotlinx.coroutines.delay(if (isPlaying) 500 else 1500)
        }
    }

    fun rememberIdentity(tracks: List<Track>) {
        tracks.forEach { t ->
            queuedIdentity[t.recordingId.value] = LibraryTrackRow(
                recordingId = t.recordingId.value,
                title = t.title,
                durationMs = t.durationMs,
                artistName = t.artist.name,
                albumTitle = t.album?.title,
                remoteId = t.providerTrackId,
                accountId = account.id,
                coverArtId = t.artworkId,
                albumId = t.album?.id?.value,
                artistId = t.artist.id.value,
                mimeType = t.mimeType,
            )
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun mediaItemFor(track: Track): MediaItem? {
        val isVideo = app.resona.playback.StreamChoice.isVideo(track.mimeType)
        val uri = track.streamUri
            ?: dependencies.libraryRepository.completedLocalUri(track.recordingId.value)
            ?: if (!offlineMode) {
                // A download plays its kept original; the rest may stream lighter (StreamChoice).
                val result = if (track.recordingId.value in offlineIds) provider.streamUri(track.id)
                    else provider.streamUri(track.id, app.resona.playback.StreamChoice.options(track.mimeType))
                (result as? ProviderResult.Success)?.value
            } else null
            ?: return null
        return MediaItem.Builder()
            .setMediaId(track.recordingId.value)
            .setUri(uri)
            .apply {
                // A stable key: the URL holds a token that changes, and must not name cached files.
                if (track.streamUri == null && uri?.startsWith("http", ignoreCase = true) == true) {
                    setCustomCacheKey(app.resona.playback.StreamChoice.cacheKey(
                        app.resona.core.player.download.ResonaDownloads.cacheKey(track.providerAccountId.value, track.providerTrackId), uri,
                    ))
                }
            }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setTitle(track.title)
                    .setArtist(track.artist.name)
                    .setAlbumTitle(track.album?.title)
                    .setArtworkUri(track.artworkUrl?.let(android.net.Uri::parse))
                    .setExtras(app.resona.playback.providerExtras(track.providerTrackId).apply {
                        if (isVideo && track.streamUri == null) putBoolean(app.resona.playback.StreamChoice.EXTRA_IS_VIDEO, true)
                    })
                    .build(),
            )
            .build()
    }

    fun playTracks(list: List<Track>, startIndex: Int) {
        if (controller == null || list.isEmpty()) return
        rememberIdentity(list)
        // Show the mini-player straight away from what we already know, so it appears the instant the
        // song is tapped instead of after the stream URL resolves. refreshNowPlaying corrects it once
        // the player has real metadata.
        list.getOrNull(startIndex.coerceIn(0, list.lastIndex))?.let {
            nowPlaying = NowPlaying(it.title, it.artist.name, it.artworkUrl, it.mimeType)
        }
        startProgressiveQueue(
            startIndex = startIndex,
            count = list.size,
            startPositionMs = 0L,
            autoPlay = true,
            resolve = { mediaItemFor(list[it]) },
            onNoneAvailable = { if ((controller?.mediaItemCount ?: 0) == 0) nowPlaying = null },
        )
    }

    fun playTrack(track: Track) = playTracks(listOf(track), 0)

    fun playLibrary(rows: List<LibraryTrackRow>, startIndex: Int, startPositionMs: Long = 0L) {
        if (controller == null || rows.isEmpty()) return
        rememberIdentity(rows)
        rows.getOrNull(startIndex.coerceIn(0, rows.lastIndex))?.let {
            val t = it.toTrack(provider)
            nowPlaying = NowPlaying(t.title, t.artist.name, t.artworkUrl, t.mimeType)
        }
        scope.launch { runCatching { libraryPlayback.persistQueue(rows) } }
        startProgressiveQueue(
            startIndex = startIndex,
            count = rows.size,
            startPositionMs = startPositionMs,
            autoPlay = true,
            resolve = { libraryPlayback.mediaItemFor(rows[it], allowNetwork = !offlineMode) },
            onNoneAvailable = { if ((controller?.mediaItemCount ?: 0) == 0) nowPlaying = null },
        )
    }

    // Playback sync with the user's other devices (web player, other phones): see PlaybackSyncSession.
    val latestRows by androidx.compose.runtime.rememberUpdatedState(libraryTracks)
    val syncSession = remember(provider, controller) {
        val syncProvider = provider as? app.resona.core.provider.PlaybackSyncProvider
        if (syncProvider == null || provider.capabilities.playbackSync != app.resona.core.provider.Capability.Supported || controller == null) null
        else app.resona.playback.PlaybackSyncSession(
            provider = syncProvider,
            snapshot = snapshot@{
                val player = controller
                val current = player.currentMediaItem?.mediaId ?: return@snapshot null
                val synced = latestRows.associate { it.recordingId to it.remoteId }
                val remoteOf = { id: String -> synced[id] ?: queuedIdentity[id]?.remoteId }
                val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
                val queue = ids.mapNotNull(remoteOf)
                // Songs played straight from the server may not be in the synced library yet.
                val trackId = remoteOf(current) ?: return@snapshot null
                app.resona.core.provider.SyncedPlayback(
                    deviceId = syncProvider.playbackDevice.id,
                    deviceName = syncProvider.playbackDevice.name,
                    trackId = trackId,
                    positionMs = player.currentPosition.coerceAtLeast(0),
                    playing = player.isPlaying || player.wantsToPlay(),
                    queue = queue,
                    queueIndex = queue.indexOf(trackId).coerceAtLeast(0),
                )
            },
            pause = { controller.pause() },
        )
    }
    val syncBar by (syncSession?.bar ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsState()
    fun continueHere(state: app.resona.core.provider.SyncedPlayback) {
        val session = syncSession ?: return
        val byRemote = libraryTracks.associateBy { it.remoteId }
        val rows = state.queue.mapNotNull { byRemote[it] }.ifEmpty { listOfNotNull(state.trackId?.let { byRemote[it] }) }
        val index = rows.indexOfFirst { it.remoteId == state.trackId }.coerceAtLeast(0)
        val row = rows.getOrNull(index) ?: run { session.dismiss(); return }
        session.dismiss()
        playLibrary(rows, index, session.resumePositionMs(state, row.durationMs))
    }
    // The other device counts as the player while it plays, and when it pauses after playing; one
    // that was already paused when the app opened is only offered on Home.
    var heardFrom by remember(syncSession) { mutableStateOf<String?>(null) }
    val elsewhereNow = syncBar as? app.resona.playback.SyncBar.PlayingElsewhere
    LaunchedEffect(elsewhereNow?.state?.deviceId, elsewhereNow?.state?.playing) {
        elsewhereNow?.state?.let { if (it.playing) heardFrom = it.deviceId }
    }
    val remotePlayer = elsewhereNow?.takeIf { it.state.playing || it.state.deviceId == heardFrom }
    val remoteRow = syncBar?.state?.trackId?.let { id -> remember(id, libraryTracks) { libraryTracks.firstOrNull { it.remoteId == id } } }
    val remoteArtwork = remoteRow?.artworkUrl(provider)
    // Saves, the live stream and remote control: see LivePlaybackSync.
    app.resona.playback.LivePlaybackSync(syncSession, provider, controller, isPlaying)

    fun persistControllerQueue() {
        val player = controller ?: return
        scope.launch {
            val rowsByRecording = libraryTracks.associateBy { it.recordingId }
            val rows = (0 until player.mediaItemCount).mapNotNull { index ->
                rowsByRecording[player.getMediaItemAt(index).mediaId]
            }
            libraryPlayback.persistQueue(rows)
        }
    }

    // One back handler follows the same order as the visible layers.
    BackHandler(enabled = addingToPlaylist.isNotEmpty() || showEqualizer || showNowPlaying || openPlaylist != null ||
        openAlbum != null || openArtistAlbums != null || openArtist != null || showDownloads ||
        showHistory || showStats || showAllSongs || openSavedList != null || destination != Destination.Home) {
        when {
            addingToPlaylist.isNotEmpty() -> addingToPlaylist = emptyList()
            showEqualizer -> showEqualizer = false
            showNowPlaying -> showNowPlaying = false
            openPlaylist != null -> openPlaylist = null
            showStats -> showStats = false
            showAllSongs -> showAllSongs = false
            showDownloads -> showDownloads = false
            showHistory -> showHistory = false
            openArtist != null -> openArtist = null
            openAlbum != null -> openAlbum = null
            openArtistAlbums != null -> openArtistAlbums = null
            openSavedList != null -> openSavedList = null
            else -> destination = Destination.Home
        }
    }

    // Stored artwork ids are opaque; the credentialed URL is built per render, never persisted.
    val artworkResolver: (String?) -> String? = remember(provider) {
        { id -> id?.let { (provider as? app.resona.core.provider.ArtworkProvider)?.artworkUri(it) } }
    }
    // One definition of each tab, shared by the animated and reduced-motion paths. The opaque
    // background matters: without it the outgoing tab shows through the incoming one during the
    // crossfade, so switching away from Playlists left that list visible under the new screen.
    @Composable
    fun DestinationContent(selected: Destination) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (selected) {
            Destination.Home -> HomeScreen(
                account.displayName, homeTracks, syncState, tracksLoadFailed && homeTracks.isEmpty(),
                recentlyPlayed = recentlyPlayed.map { it.toTrack(provider) }.distinctBy { it.id.value },
                onPlay = { list, index -> playTracks(list, index) },
                onSync = {
                    if (dependencies.appSettings.transfersAllowed(appContext)) {
                        scope.launch { dependencies.syncEngine.sync(provider) }
                    }
                },
                onOpenAlbum = { openAlbum = it },
                onShowAllRecent = { showHistory = true },
                onOpenArtist = if (provider is ArtistProvider) { a -> openArtistAlbums = a } else null,
                onAddToPlaylist = if (provider is PlaylistProvider) {
                    { t -> addingToPlaylist = listOfNotNull(queuedIdentity[t.recordingId.value]
                        ?: libraryTracks.firstOrNull { it.remoteId == t.providerTrackId }) }
                } else null,
                hasPlayer = nowPlaying != null || remotePlayer != null,
                elsewhere = syncBar?.takeIf { remotePlayer == null && !isPlaying && remoteRow != null }?.let { bar ->
                    ContinueElsewhere(
                        title = bar.state.title ?: remoteRow?.title.orEmpty(),
                        device = bar.state.deviceName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sync_other_device),
                        artworkUrl = remoteArtwork,
                        onContinue = { continueHere(bar.state) },
                        onDismiss = { syncSession?.dismiss() },
                    )
                },
            )
            Destination.Search -> SearchScreen(
                provider = provider,
                recent = libraryTracks,
                offlineMode = offlineMode,
                onPlay = { list, index -> playTracks(list, index) },
                onPlayLibrary = { list, index -> playLibrary(list, index) },
                onOpenAlbum = { openAlbum = it },
                onOpenArtist = if (provider is ArtistProvider) { a -> openArtistAlbums = a } else null,
                onAddToPlaylist = if (provider is PlaylistProvider) {
                    { t -> addingToPlaylist = listOfNotNull(queuedIdentity[t.recordingId.value]
                        ?: libraryTracks.firstOrNull { it.remoteId == t.providerTrackId }) }
                } else null,
            )
            Destination.Library -> LibraryScreen(
                playlists = playlists,
                songCount = libraryTracks.size,
                favouriteCount = libraryTracks.count { it.recordingId in starredIds },
                offlineCount = libraryTracks.count { it.recordingId in offlineIds },
                onOpenAllSongs = { showAllSongs = true },
                albumCount = remember(libraryTracks) { libraryTracks.mapNotNull { r -> r.albumTitle?.let { r.albumId ?: it } }.distinct().size },
                artistCount = remember(libraryTracks) { libraryTracks.mapNotNull { it.artistName }.distinct().size },
                onOpenAlbums = { openSavedList = "albums" },
                onOpenArtists = { openSavedList = "artists" },
                onOpenFavourites = { openSavedList = "liked" },
                onOpenOffline = { openSavedList = "downloaded" },
                onOpenPlaylist = { openPlaylist = it },
                onCreatePlaylist = if (provider is PlaylistProvider) {
                    { name ->
                        scope.launch {
                            playlistEditor.create(name)
                            playlists = reloadPlaylists(provider)
                        }
                    }
                } else {
                    null
                },
            )
            Destination.Settings -> SettingsScreen(
                dependencies = dependencies,
                provider = provider,
                account = account,
                blockedSyncCount = blockedSyncCount,
                onOpenHistory = { showHistory = true },
                onOpenStats = { showStats = true },
                onOpenDownloads = { showDownloads = true },
                onOpenEqualizer = { showEqualizer = true },
                offlineMode = offlineMode,
                onOfflineModeChanged = {
                    offlineMode = it
                    dependencies.appSettings.offlineMode = it
                },
                backupStatus = backupStatus,
                onExportBackup = { backupDocumentLauncher.launch("resona-backup.json") },
                onImportBackup = { backupImportLauncher.launch(arrayOf("application/json", "text/plain")) },
                onSignOut = onSignOut,
            )
        }
        }
    }

    // Toggle for row play buttons: resume/pause if it's the current track, otherwise start it from
    // whatever list it belongs to. The lists themselves pass an id→(list,index) via rememberIdentity
    // + queuedIdentity, so we can just seek within the existing queue when the track is queued.
    val liveRow = remember(currentMediaId, libraryTracks) { libraryTracks.firstOrNull { it.recordingId == currentMediaId } }
    val rowPlayback = RowPlayback(
        currentMediaId = currentMediaId,
        isPlaying = isPlaying,
        progress = progressFraction,
        live = app.resona.ui.LiveIdentity(liveRow?.albumId, liveRow?.albumTitle, liveRow?.artistName),
        onToggle = { mediaId ->
            val player = controller ?: return@RowPlayback
            if (mediaId == currentMediaId) {
                if (player.isPlaying) player.pause() else player.play()
            } else {
                val idx = (0 until player.mediaItemCount).firstOrNull {
                    player.getMediaItemAt(it).mediaId == mediaId
                }
                if (idx != null) {
                    player.seekTo(idx, 0L)
                    player.play()
                } else {
                    queuedIdentity[mediaId]?.let { playLibrary(listOf(it), 0) }
                }
            }
        },
    )

    val isTv = rememberIsTelevision()
    val contentFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val railFocus = remember { Destination.entries.associateWith { androidx.compose.ui.focus.FocusRequester() } }
    val tvPageEntry = remember { app.resona.tv.TvPageEntry() }
    // TV: start with focus on the page (the first Home card), not nowhere — otherwise the first
    // press of the remote only wakes focus up. Retries while the page's first items load, and
    // stops as soon as anything has focus so it never pulls focus away from the viewer.
    var tvAnythingFocused by remember { mutableStateOf(false) }
    LaunchedEffect(isTv) {
        if (!isTv) return@LaunchedEffect
        repeat(20) {
            if (tvAnythingFocused) return@LaunchedEffect
            runCatching { contentFocus.requestFocus() }
            kotlinx.coroutines.delay(150)
        }
    }
    // TV: detail pages stack over the tab content in this order. Only the top one may take D-pad
    // focus, otherwise focus wanders onto pages hidden underneath.
    fun tvCovered(layer: Int): Boolean {
        val open = listOf(
            openSavedList != null, openArtistAlbums != null, openAlbum != null, openArtist != null,
            showHistory, showStats, showAllSongs, showDownloads, openPlaylist != null,
        )
        return open.drop(layer + 1).any { it }
    }
    fun selectDestination(item: Destination) {
        openSavedList = null
        openPlaylist = null
        openAlbum = null
        openArtist = null
        openArtistAlbums = null
        showDownloads = false
        showHistory = false
        showStats = false
        showNowPlaying = false
        addingToPlaylist = emptyList()
        showAllSongs = false
        destination = item
    }

    // TV: Back on the Home tab with nothing open asks before leaving (TV launchers have no swipe-away,
    // and leaving stops playback).
    var tvConfirmExit by remember { mutableStateOf(false) }
    BackHandler(enabled = isTv && destination == Destination.Home && !showNowPlaying && !showEqualizer &&
        addingToPlaylist.isEmpty() && !tvCovered(-1)) { tvConfirmExit = true }
    if (tvConfirmExit) {
        val activity = androidx.activity.compose.LocalActivity.current
        app.resona.tv.TvExitDialog(
            onConfirm = {
                controller?.stop()
                activity?.finishAndRemoveTask()
            },
            onDismiss = { tvConfirmExit = false },
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalArtworkResolver provides artworkResolver,
        LocalRowPlayback provides rowPlayback,
        LocalArtistImages provides dependencies.artistImages,
    ) {
        TvLayer(active = true, covered = showNowPlaying || showEqualizer, takeFocusOnShow = false) {
        Scaffold(
            // Let content reach under the status bar; each screen adds its own top inset. The Home
            // header gradient then runs edge to edge instead of leaving a black band above it.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                Column {
                    if (isTv) {
                        syncBar?.let { bar ->
                            syncSession?.let { session ->
                                app.resona.playback.RemotePlaybackBar(bar, session, onPlayHere = { continueHere(bar.state) }, isTv = true)
                            }
                        }
                    }
                    // One player at a time: the other device's while it is the one playing (this
                    // phone's queue waits), otherwise this phone's. TV shows what's playing in the
                    // rail instead; height is the scarce axis there.
                    val elsewhere = remotePlayer
                    val session = syncSession
                    if (!isTv && elsewhere != null && session != null) {
                        app.resona.playback.RemoteMiniPlayer(
                            bar = elsewhere,
                            session = session,
                            artworkUrl = remoteArtwork,
                            onPlayHere = { continueHere(elsewhere.state) },
                        )
                    } else if (!isTv) nowPlaying?.let { np ->
                        MiniPlayer(
                            np,
                            isPlaying,
                            progress = progressFraction,
                            onOpen = { showNowPlaying = true },
                            onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                            onPrevious = { controller?.seekToPrevious() },
                            onNext = { controller?.seekToNext() },
                        )
                    }
                    if (!isTv) {
                        NavigationBar {
                            Destination.entries.forEach { item ->
                                NavigationBarItem(
                                    selected = destination == item,
                                    onClick = { selectDestination(item) },
                                    icon = { DestinationIcon(item) },
                                    label = { DestinationLabel(item) },
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            val reduceMotion = rememberReduceMotion()
            // Detail screens render inside the scaffold rather than over it, so the mini player
            // and navigation bar stay on screen everywhere except full-screen Now Playing.
            // TV: a left rail replaces the bottom bar (a remote reaches it with one press of Left),
            // and content keeps clear of the overscan edges.
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .then(if (isTv) Modifier.padding(TvSafeArea).onFocusChanged { if (it.hasFocus) tvAnythingFocused = true } else Modifier),
            ) {
                if (isTv) {
                    // TV: tabs across the top (Up from the page's first row always reaches them, and
                    // entering them lands on the current tab). Exit lives in Settings and on Back
                    // from Home, never one press away from a tab.
                    app.resona.tv.TvTopBar(
                        tabs = Destination.entries.map { app.resona.tv.TvTab(destinationLabel(it), destinationIcon(it)) },
                        selected = destination.ordinal,
                        onSelect = { selectDestination(Destination.entries[it]) },
                        tabFocus = Destination.entries.map { railFocus.getValue(it) },
                        // Down from a tab: the page's own first control when it names one (Home:
                        // Resume), else back to where focus was on the page.
                        contentFocus = if (tvPageEntry.attached > 0 && !tvCovered(-1)) tvPageEntry.requester else contentFocus,
                    ) {
                        nowPlaying?.let { np ->
                            app.resona.tv.TvNowPlayingPill(
                                title = np.title,
                                subtitle = np.artist,
                                playing = isPlaying,
                                onClick = { showNowPlaying = true },
                            ) { Artwork(np.title, Modifier.fillMaxSize(), url = np.artworkUrl) }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    // Entering the page from the tabs returns to the item focused there last.
                    .then(if (isTv) Modifier.focusRequester(contentFocus).focusRestorer() else Modifier),
            ) {
                TvLayer(active = true, covered = tvCovered(-1), takeFocusOnShow = false) {
                androidx.compose.runtime.CompositionLocalProvider(app.resona.tv.LocalTvPageEntry provides tvPageEntry.takeIf { isTv }) {
                if (reduceMotion) {
                    DestinationContent(destination)
                } else {
                    AnimatedContent(
                        targetState = destination,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "destination",
                    ) { selected -> DestinationContent(selected) }
                }
                }
                }

                TvLayer(active = openSavedList != null, covered = tvCovered(0)) {
                openSavedList?.takeIf { it == "albums" || it == "artists" }?.let { kind ->
                    CollectionGridScreen(
                        kind = kind,
                        rows = libraryTracks,
                        onOpenAlbum = { openAlbum = it },
                        onOpenArtist = { openArtistAlbums = it },
                        onClose = { openSavedList = null },
                    )
                }
                openSavedList?.takeIf { it == "liked" || it == "downloaded" }?.let { savedList ->
                    val liked = savedList == "liked"
                    val ids = if (liked) starredIds else offlineIds
                    LibraryRowListScreen(
                        title = stringResource(if (liked) R.string.smart_liked_songs else R.string.smart_downloaded),
                        rows = libraryTracks.filter { it.recordingId in ids },
                        onPlay = { list, index -> playLibrary(list, index) },
                        onClose = { openSavedList = null },
                        emptyMessage = stringResource(if (liked) R.string.library_no_favourites else R.string.library_no_offline),
                        onOpenArtist = { openArtist = it },
                        onAddToPlaylist = if (provider is PlaylistProvider) {
                            { row -> addingToPlaylist = listOf(row) }
                        } else null,
                    )
                }
                }

                TvLayer(active = openArtistAlbums != null, covered = tvCovered(1)) {
                openArtistAlbums?.let { artist ->
                    ArtistDetailScreen(
                        artist = artist,
                        provider = provider,
                        onOpenAlbum = { openAlbum = it },
                        libraryRows = libraryTracks,
                        offlineMode = offlineMode,
                        onPlay = ::playTracks,
                        onClose = { openArtistAlbums = null },
                    )
                }
                }

                TvLayer(active = openAlbum != null, covered = tvCovered(2)) {
                openAlbum?.let { album ->
                    AlbumDetailScreen(
                        album = album,
                        provider = provider,
                        onPlay = { list, index -> playTracks(list, index) },
                        onClose = { openAlbum = null },
                    )
                }
                }

                TvLayer(active = openArtist != null, covered = tvCovered(3)) {
                openArtist?.let { artist ->
                    val artistRows = remember(artist, libraryTracks) {
                        libraryTracks.filter { (it.artistName ?: "Unknown artist") == artist }
                    }
                    LibraryRowListScreen(
                        title = artist,
                        rows = artistRows,
                        onPlay = { list, index -> playLibrary(list, index) },
                        onClose = { openArtist = null },
                    )
                }
                }

                TvLayer(active = showHistory, covered = tvCovered(4)) {
                if (showHistory) {
                    LibraryRowListScreen(
                        title = "Listening history",
                        rowsFlow = dependencies.libraryRepository.recentHistory(account.id),
                        defaultSortLabel = R.string.sort_recently_played,
                        onPlay = { list, index -> playLibrary(list, index) },
                        onClose = { showHistory = false },
                    )
                }
                }
                TvLayer(active = showStats, covered = tvCovered(5)) {
                if (showStats) {
                    ListeningStatsScreen(
                        totalsFlow = { since -> dependencies.libraryRepository.listeningTotals(since) },
                        topTracksFlow = { since -> dependencies.libraryRepository.topTracks(since, 25) },
                        topArtistsFlow = { since -> dependencies.libraryRepository.topArtists(since, 15) },
                        pulseFlow = { since -> dependencies.libraryRepository.historyPulse(since) },
                        artworkUrl = { id -> artworkResolver(id) },
                        onPlayRecording = { id ->
                            libraryTracks.firstOrNull { it.recordingId == id }?.let { playLibrary(listOf(it), 0) }
                        },
                        onClose = { showStats = false },
                    )
                }
                }
                TvLayer(active = showAllSongs, covered = tvCovered(6)) {
                if (showAllSongs) {
                    AllSongsScreen(
                        rows = libraryTracks,
                        onClose = { showAllSongs = false },
                        onPlay = { list, index -> playLibrary(list, index) },
                        onAddToPlaylist = if (provider is PlaylistProvider) {
                            { chosen -> addingToPlaylist = chosen }
                        } else null,
                        onDownload = { chosen -> requestDownload(chosen) },
                        onOpenArtist = { openArtist = it },
                    )
                }
                }
                TvLayer(active = showDownloads, covered = tvCovered(7)) {
                if (showDownloads) {
                    DownloadsScreen(
                        downloadsFlow = dependencies.libraryRepository.downloads(),
                        onCancel = { download ->
                            dependencies.downloads.cancel(download.accountId, download.remoteId)
                        },
                        onClose = { showDownloads = false },
                    )
                }
                }
                TvLayer(active = openPlaylist != null, covered = tvCovered(8)) {
                openPlaylist?.let { playlist ->
                    val playlistProvider = provider as? PlaylistProvider
                    var renaming by remember(playlist.remoteId) { mutableStateOf(false) }
                    var confirmingDelete by remember(playlist.remoteId) { mutableStateOf(false) }
                    if (renaming) {
                        TextPromptDialog(
                            title = stringResource(R.string.playlist_rename),
                            label = stringResource(R.string.playlist_name),
                            initial = playlist.name,
                            onDismiss = { renaming = false },
                            onConfirm = { name ->
                                renaming = false
                                scope.launch {
                                    playlistEditor.rename(playlist.remoteId, playlist.revision, name)
                                    playlists = reloadPlaylists(provider)
                                    openPlaylist = null
                                }
                            },
                        )
                    }
                    if (confirmingDelete) {
                        AlertDialog(
                            onDismissRequest = { confirmingDelete = false },
                            title = { Text(stringResource(R.string.playlist_delete)) },
                            text = { Text(stringResource(R.string.playlist_delete_confirm, playlist.name)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmingDelete = false
                                    scope.launch {
                                        playlistEditor.delete(playlist.remoteId, playlist.revision)
                                        playlists = reloadPlaylists(provider)
                                        openPlaylist = null
                                    }
                                }) { Text(stringResource(R.string.action_delete)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmingDelete = false }) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            },
                        )
                    }
                    TrackListDetailScreen(
                        title = playlist.name,
                        subtitle = stringResource(R.string.playlist),
                        showCollage = true,
                        header = if (playlistProvider == null) null else {
                            {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { renaming = true }) {
                                        Icon(Icons.Default.Edit, contentDescription = null)
                                        Text(stringResource(R.string.playlist_rename), Modifier.padding(start = 6.dp))
                                    }
                                    TextButton(onClick = { confirmingDelete = true }) {
                                        Icon(Icons.Default.Delete, contentDescription = null)
                                        Text(stringResource(R.string.playlist_delete), Modifier.padding(start = 6.dp))
                                    }
                                }
                            }
                        },
                        loader = {
                            playlistProvider?.let {
                                (it.playlistTracks(playlist.remoteId) as? ProviderResult.Success)?.value?.items
                            }.orEmpty()
                        },
                        onPlay = { list, index -> playTracks(list, index) },
                        onAddToPlaylist = if (provider !is PlaylistProvider) {
                            null
                        } else {
                            { track ->
                                addingToPlaylist = listOfNotNull(libraryTracks.firstOrNull { it.remoteId == track.providerTrackId })
                            }
                        },
                        onReorder = if (playlistProvider == null) null else { previous, moved ->
                            scope.launch {
                                playlistUndoStack.snapshot(playlist.remoteId, playlist.revision, previous.map { it.providerTrackId })
                                playlistEditor.replace(playlist.remoteId, playlist.revision, moved.map { it.providerTrackId })
                                canUndo = true
                                playlists = reloadPlaylists(provider)
                            }
                        },
                        onRemove = if (playlistProvider == null) null else { previous, remaining ->
                            scope.launch {
                                playlistUndoStack.snapshot(playlist.remoteId, playlist.revision, previous.map { it.providerTrackId })
                                playlistEditor.replace(playlist.remoteId, playlist.revision, remaining.map { it.providerTrackId })
                                canUndo = true
                                playlists = reloadPlaylists(provider)
                            }
                        },
                        onBulkDelete = if (playlistProvider == null) null else { selectedIndexes ->
                            scope.launch {
                                val current = ((playlistProvider.playlistTracks(playlist.remoteId) as? ProviderResult.Success)?.value?.items.orEmpty())
                                val remaining = app.resona.playback.removeIndices(current, selectedIndexes)
                                playlistUndoStack.snapshot(playlist.remoteId, playlist.revision, current.map { it.providerTrackId })
                                playlistEditor.replace(playlist.remoteId, playlist.revision, remaining.map { it.providerTrackId })
                                canUndo = true
                                playlists = reloadPlaylists(provider)
                            }
                        },
                        onUndo = { scope.launch { if (playlistUndoStack.undo()) canUndo = true } },
                        canUndo = canUndo,
                        onClose = { openPlaylist = null },
                    )
                }
                }
                }
            }
        }

        addingToPlaylist.takeIf { it.isNotEmpty() }?.let { rows ->
            val target = provider as? PlaylistProvider
            val newRemoteIds = rows.map { it.remoteId }.distinct()
            AlertDialog(
                onDismissRequest = { addingToPlaylist = emptyList() },
                title = {
                    Text(
                        if (rows.size == 1) stringResource(R.string.playlist_add_to)
                        else stringResource(R.string.playlist_add_n_to, rows.size),
                    )
                },
                text = {
                    Column {
                        if (rows.size == 1) {
                            MediaListRow(
                                title = rows[0].title,
                                subtitle = rows[0].artistName,
                                artworkUrl = LocalArtworkResolver.current(rows[0].coverArtId),
                                artworkSeed = rows[0].title,
                            )
                        }
                        androidx.compose.material3.HorizontalDivider(
                            Modifier.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.outline,
                        )
                        if (playlists.isEmpty()) {
                            Text(
                                stringResource(R.string.playlist_none_yet),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                                items(playlists, key = { it.remoteId }) { pl ->
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                addingToPlaylist = emptyList()
                                                scope.launch {
                                                    // Whole-list replace guarded by the revision we
                                                    // just read (SEN-37); skip ids already present.
                                                    val currentIds = target
                                                        ?.let {
                                                            (it.playlistTracks(pl.remoteId) as? ProviderResult.Success)
                                                                ?.value?.items
                                                        }
                                                        .orEmpty().map { it.providerTrackId }
                                                    playlistEditor.replace(
                                                        pl.remoteId, pl.revision,
                                                        currentIds + newRemoteIds.filter { it !in currentIds },
                                                    )
                                                    playlists = reloadPlaylists(provider)
                                                }
                                            }
                                            .padding(vertical = 14.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Default.LibraryMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            pl.name,
                                            Modifier.padding(start = 14.dp).weight(1f),
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { addingToPlaylist = emptyList() }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }

        }

        // Server admins can fix a track's details from Now Playing; the app re-syncs afterwards.
        val serverAdmin = rememberIsServerAdmin(provider)
        var editingDetailsId by remember { mutableStateOf<String?>(null) }
        val adminClient = (provider as? app.resona.provider.ResonaServerProvider)?.client
        if (editingDetailsId != null && adminClient != null) {
            app.resona.admin.EditDetailsDialog(
                client = adminClient,
                trackId = editingDetailsId!!,
                onDismiss = { editingDetailsId = null },
                onSaved = { scope.launch { runCatching { dependencies.syncEngine.sync(provider) } } },
            )
        }
        val nowPlayingVisible = showNowPlaying && nowPlaying != null && controller != null
        val overlayReduceMotion = rememberReduceMotion()
        AnimatedVisibility(
            visible = nowPlayingVisible,
            enter = if (overlayReduceMotion) fadeIn(tween(0)) else slideInVertically(initialOffsetY = { it }, animationSpec = tween(260)),
            exit = if (overlayReduceMotion) fadeOut(tween(0)) else slideOutVertically(targetOffsetY = { it }, animationSpec = tween(220)),
        ) {
            if (nowPlaying != null && controller != null) TvLayer(active = true, covered = showEqualizer, takeFocusOnShow = false) {
            val recordingId = controller.currentMediaItem?.mediaId
            val metadata = controller.currentMediaItem?.mediaMetadata
            val remoteId = metadata?.remoteId()
            // Prefer the identity we stashed when queueing (always complete), then the synced
            // library, then a metadata-only fallback for anything played from another app.
            val row = queuedIdentity[recordingId]
                ?: app.resona.playback.resolveActionTrack(
                    libraryTracks, account.id, recordingId, remoteId,
                    metadata?.title?.toString().orEmpty(), metadata?.artist?.toString(),
                    metadata?.albumTitle?.toString(), controller.duration.coerceAtLeast(0),
                )
            NowPlayingScreen(
                controller = controller,
                nowPlaying = nowPlaying!!,
                isPlaying = isPlaying,
                isFavorite = row?.recordingId in starredIds,
                canFavorite = row != null && provider is FavoritesProvider,
                isDownloaded = recordingId != null && recordingId in offlineIds,
                canDownload = row != null,
                // Resolved from the media item itself, so lyrics work for anything playing — not
                // only for tracks that happen to be in the synced library.
                lyricsLoader = {
                    val meta = controller.currentMediaItem?.mediaMetadata
                    val remoteId = meta?.remoteId() ?: row?.remoteId
                    val artist = meta?.artist?.toString() ?: row?.artistName
                    val title = meta?.title?.toString() ?: row?.title
                    val fromProvider = (provider as? LyricsProvider)?.takeIf { remoteId != null }?.let { lp ->
                        // Artist/title too: servers without the structured lyrics extension can
                        // still match on name.
                        runCatching {
                            (lp.lyrics(app.resona.core.model.TrackId(remoteId!!), artist = artist, title = title)
                                as? ProviderResult.Success)?.value
                        }.getOrNull().orEmpty()
                    }.orEmpty()
                    when {
                        fromProvider.isNotEmpty() -> fromProvider
                        !dependencies.appSettings.onlineLyrics -> emptyList()
                        else -> dependencies.onlineLyrics.lookup(
                            artist = artist,
                            title = title,
                            album = meta?.albumTitle?.toString() ?: row?.albumTitle,
                            durationMs = controller.duration.takeIf { it > 0 },
                        )
                    }
                },
                onDownload = { row?.let { requestDownload(listOf(it)) } },
                onAddToPlaylist = if (provider is PlaylistProvider && row != null) {
                    { addingToPlaylist = listOf(row) }
                } else {
                    null
                },
                onEditDetails = if (serverAdmin && row != null) {
                    { editingDetailsId = row.remoteId }
                } else {
                    null
                },
                onToggleFavorite = {
                    val favProvider = provider as? FavoritesProvider ?: return@NowPlayingScreen
                    val target = row ?: return@NowPlayingScreen
                    scope.launch {
                        dependencies.favoriteEngine.toggle(
                            provider = favProvider,
                            recordingId = target.recordingId,
                            remoteId = target.remoteId,
                            accountId = target.accountId,
                            starred = target.recordingId !in starredIds,
                        )
                    }
                },
                onQueueChanged = ::persistControllerQueue,
                onOpenEqualizer = { showEqualizer = true },
                onClose = { showNowPlaying = false },
            )
            }
        }

        // Above Now Playing so it can be opened from the player's overflow menu.
        AnimatedVisibility(
            visible = showEqualizer,
            enter = if (overlayReduceMotion) fadeIn(tween(0)) else slideInVertically(initialOffsetY = { it }, animationSpec = tween(260)),
            exit = if (overlayReduceMotion) fadeOut(tween(0)) else slideOutVertically(targetOffsetY = { it }, animationSpec = tween(220)),
        ) {
            TvLayer(active = true, covered = false) {
                app.resona.audio.EqualizerScreen(
                    settings = dependencies.appSettings,
                    onClose = { showEqualizer = false },
                )
            }
        }
    }
}

/**
 * Video surface for video tracks — Media3 `PlayerView` bound to the controller. With
 * [onFullscreen], its controls show a full-screen button ([fullscreen] picks its icon). [onView]
 * hands out the view so the ambient backdrop can sample its frames.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoPlayerSurface(
    controller: MediaController,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
    onFullscreen: (() -> Unit)? = null,
    onView: (androidx.media3.ui.PlayerView?) -> Unit = {},
) {
    val latestOnFullscreen by androidx.compose.runtime.rememberUpdatedState(onFullscreen)
    val isTv = rememberIsTelevision()
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { context ->
            androidx.media3.ui.PlayerView(context).apply {
                setPlayer(controller)
                app.resona.playback.VideoOutput.viewAttached(controller)
                keepScreenOn = true
                // The small picture on a TV's Now Playing can't take focus: its controls sit next to
                // it. Full screen on a TV gets the remote (see FullscreenVideo).
                useController = !(isTv && !fullscreen)
                if (onFullscreen != null && !isTv) {
                    setFullscreenButtonState(fullscreen)
                    setFullscreenButtonClickListener { latestOnFullscreen?.invoke() }
                }
                if (isTv && fullscreen) {
                    controllerShowTimeoutMs = 4_000
                    controllerHideOnTouch = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    post { requestFocus(); showController() }
                }
                onView(this)
            }
        },
        // Hand the picture back to whichever surface takes over (inline <-> full screen).
        onRelease = { view ->
            onView(null)
            view.player = null
            app.resona.playback.VideoOutput.viewDetached(controller)
        },
        modifier = modifier,
    )
}

/** Full-screen video: edge to edge, system bars hidden, turned sideways for a landscape video. */
@Composable
private fun FullscreenVideo(controller: MediaController, onExit: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) {
        var c = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        c as? android.app.Activity
    }
    if (rememberIsTelevision()) {
        // A window of its own: the remote's keys reach the player's controls instead of moving
        // focus between the Now Playing buttons hidden underneath.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onExit,
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                VideoPlayerSurface(controller, Modifier.fillMaxSize(), fullscreen = true)
            }
        }
        return
    }
    BackHandler(onBack = onExit)
    DisposableEffect(activity) {
        val window = activity?.window
        val insets = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val previous = activity?.requestedOrientation
        val size = controller.videoSize
        if (size.width > 0 && size.width * size.pixelWidthHeightRatio > size.height) {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            insets?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            if (previous != null) activity.requestedOrientation = previous
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoPlayerSurface(controller, Modifier.fillMaxSize(), fullscreen = true, onFullscreen = onExit)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingScreen(
    controller: MediaController,
    nowPlaying: NowPlaying,
    isPlaying: Boolean,
    isFavorite: Boolean,
    canFavorite: Boolean,
    isDownloaded: Boolean,
    canDownload: Boolean,
    lyricsLoader: (suspend () -> List<TimedLyricLine>)?,
    onDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    /** When non-null, an "add to playlist" action appears beside the other track actions. */
    onAddToPlaylist: (() -> Unit)? = null,
    /** Server admins: edit the track's title, artist, album and year. */
    onEditDetails: (() -> Unit)? = null,
    onQueueChanged: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onClose: () -> Unit,
) {
    val dismissOffset = remember { Animatable(0f) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    val tuningContext = androidx.compose.ui.platform.LocalContext.current
    val appSettings = remember { (tuningContext.applicationContext as ResonaApplication).dependencies.appSettings }
    val sleepState by (app.resona.core.player.ResonaPlaybackService.sleepTimer?.state
        ?: remember { kotlinx.coroutines.flow.MutableStateFlow(app.resona.core.player.audio.SleepTimerState.Idle) })
        .collectAsState()
    val dismissThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 180.dp.toPx() }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var buffering by remember { mutableStateOf(false) }
    var bufferedMs by remember { mutableStateOf(0L) }
    var playbackFailed by remember { mutableStateOf(false) }
    // "Music" mode for videos: the video track is switched off in the player, so the file plays as
    // audio (less data and battery) and the screen shows the cover like any song.
    val musicModeScope = rememberCoroutineScope()
    var musicMode by remember(controller) {
        mutableStateOf(app.resona.playback.VideoOutput.isMusicMode(controller))
    }
    fun setMusicMode(on: Boolean) {
        app.resona.playback.VideoOutput.musicModeChanged()
        controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, on).build()
        musicMode = on
        // Stream only the sound while a video plays as a song (a few MB instead of 100+), and the
        // picture again when switching back; the server makes the sound-only copy on demand.
        val deps = (tuningContext.applicationContext as ResonaApplication).dependencies
        musicModeScope.launch {
            app.resona.playback.StreamChoice.setVideosAsAudio(on, controller, deps.activeProvider())
        }
    }
    LaunchedEffect(isPlaying) {
        while (true) {
            positionMs = controller.currentPosition.coerceAtLeast(0)
            durationMs = controller.duration.let { if (it > 0) it else 0 }
            // Media3 reports playback suppression (buffering / seeking) as isPlaying == false while
            // the item is not actually paused — surface it so the user sees a spinner, not a pause.
            buffering = controller.playbackState == Player.STATE_BUFFERING
            bufferedMs = controller.bufferedPosition.coerceAtLeast(0)
            playbackFailed = controller.playerError != null
            kotlinx.coroutines.delay(if (buffering) 250 else 500)
        }
    }
    var lyrics by remember { mutableStateOf<List<TimedLyricLine>?>(null) }
    val scope = rememberCoroutineScope()
    // Sideways is for reading along; the queue is a bottom sheet, so a swipe never lands you in a
    // list when you meant to see the words.
    // Always two pages, so a sideways swipe always lands on lyrics and never on anything else. When
    // the provider has no lyrics the page says so rather than disappearing and changing the gesture.
    val pages = remember { listOf(NowPlayingPage.Art, NowPlayingPage.Lyrics) }
    var showQueue by remember { mutableStateOf(false) }
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { pages.size })
    // Fetch lyrics only once the reader actually swipes to them, and again when the track changes.
    val tvLyrics = rememberIsTelevision()
    var tvLyricsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage, nowPlaying, tvLyricsOpen) {
        val showing = if (tvLyrics) tvLyricsOpen else pages.getOrNull(pagerState.currentPage) == NowPlayingPage.Lyrics
        if (!showing) return@LaunchedEffect
        lyrics = null
        lyrics = lyricsLoader?.invoke().orEmpty()
    }

    val isTv = rememberIsTelevision()
    val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var tvPanel by remember { mutableStateOf(NowPlayingPage.Art) }
    val isVideo = nowPlaying.mimeType?.startsWith("video/") == true
    // Full screen (edge to edge, sideways) and expanded (the video across the whole width).
    var videoFullscreen by rememberSaveable { mutableStateOf(false) }
    var videoExpanded by rememberSaveable { mutableStateOf(false) }
    if (!isVideo || musicMode) { videoFullscreen = false }
    // The backdrop glows with what's on screen: the video's frames, or the cover.
    var videoView by remember { mutableStateOf<androidx.media3.ui.PlayerView?>(null) }
    var videoFrame by remember(nowPlaying.title, nowPlaying.artworkUrl) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val coverGlow = app.resona.playback.rememberArtworkAmbient(nowPlaying.artworkUrl)
    if (isVideo && !musicMode && !videoFullscreen) {
        app.resona.playback.VideoFrameSampler(videoView, controller) { videoFrame = it }
    }
    val glow = if (isVideo && !musicMode) videoFrame ?: coverGlow else coverGlow
    val onLyricsPage = pages.getOrNull(pagerState.currentPage) == NowPlayingPage.Lyrics
    fun showPage(page: NowPlayingPage) {
        scope.launch { pagerState.animateScrollToPage(pages.indexOf(page)) }
    }
    val topBar: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.action_close)) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.now_playing_title), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (isVideo && !musicMode) {
                IconButton(onClick = { videoExpanded = !videoExpanded }) {
                    Icon(
                        if (videoExpanded) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                        contentDescription = stringResource(if (videoExpanded) R.string.video_shrink else R.string.video_expand),
                    )
                }
            }
            Box {
                IconButton(onClick = { showMoreMenu = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.nowplaying_more),
                        tint = if (sleepState != app.resona.core.player.audio.SleepTimerState.Idle) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            LocalContentColor.current
                        },
                    )
                }
                NowPlayingMoreMenu(
                    expanded = showMoreMenu,
                    onDismiss = { showMoreMenu = false },
                    onEqualizer = onOpenEqualizer,
                    onSpeed = { showSpeedSheet = true },
                    onSleep = { showSleepSheet = true },
                    onAddToPlaylist = onAddToPlaylist,
                    onEditDetails = onEditDetails,
                )
            }
        }
    }
    val failureNotice: @Composable () -> Unit = {
        if (playbackFailed) {
            Text(stringResource(R.string.playback_failed), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { controller.prepare(); controller.play() }) { Text(stringResource(R.string.action_retry)) }
        }
    }
    val titleBlock: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // Long titles scroll rather than getting silently chopped mid-word.
                Text(
                    nowPlaying.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    nowPlaying.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isTv) {
                if (canDownload) {
                    IconButton(onClick = onDownload, enabled = !isDownloaded) {
                        Icon(
                            if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                            contentDescription = if (isDownloaded) stringResource(R.string.downloaded) else stringResource(R.string.download_offline),
                            tint = if (isDownloaded) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                }
                if (canFavorite) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = if (isFavorite) stringResource(R.string.remove_favourite) else stringResource(R.string.add_favourite),
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                }
            }
        }
    }
    val seekBlock: @Composable () -> Unit = {
        SeekBar(
            positionMs = positionMs,
            durationMs = durationMs,
            onSeek = { controller.seekTo(it) },
            bufferedMs = bufferedMs,
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                formatTime(positionMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // While the stream loads, say so and how far ahead it has arrived, so a slow start reads
            // as progress rather than a frozen player.
            if (buffering && !playbackFailed) {
                val ahead = (bufferedMs - positionMs).coerceAtLeast(0)
                Text(
                    if (ahead > 0) stringResource(R.string.now_playing_loading_ahead, formatTime(ahead)) else stringResource(R.string.now_playing_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            // Remaining time (counting down), not the fixed duration — matches how most players
            // show it, so a listener can see "how much is left" at a glance.
            Text(
                "-" + formatTime((durationMs - positionMs).coerceAtLeast(0)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val backdropColor = MaterialTheme.colorScheme.background
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dismissOffset.value }
            .pointerInput(Unit) {
                kotlinx.coroutines.coroutineScope {
                    detectVerticalDragGestures(
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        if (!videoFullscreen && (amount > 0f || dismissOffset.value > 0f)) {
                            launch { dismissOffset.snapTo((dismissOffset.value + amount).coerceAtLeast(0f)) }
                        }
                    },
                    onDragEnd = {
                        launch {
                            if (dismissOffset.value >= dismissThreshold) {
                                onClose()
                                dismissOffset.snapTo(0f)
                            } else {
                                dismissOffset.animateTo(0f, spring())
                            }
                        }
                    },
                    onDragCancel = { launch { dismissOffset.animateTo(0f, spring()) } },
                    )
                }
            },
        color = Color.Transparent,
        // A transparent Surface has no mapped content colour, so without this every icon and label
        // inside inherits Color.Unspecified and paints near-black on the dark gradient.
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        app.resona.playback.AmbientBackdrop(glow, backdropColor)
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val artworkSize = minOf(maxWidth - 48.dp, maxHeight * 0.42f).coerceAtLeast(64.dp)
        // Song · Video · Lyrics. Song on a video file plays it as audio (video track off); Video
        // turns the picture back on; Lyrics keeps whichever of the two was playing.
        val currentView = when {
            (if (isTv) tvPanel == NowPlayingPage.Lyrics else onLyricsPage) -> app.resona.playback.NowPlayingView.Lyrics
            isVideo && !musicMode -> app.resona.playback.NowPlayingView.Video
            else -> app.resona.playback.NowPlayingView.Song
        }
        fun selectView(view: app.resona.playback.NowPlayingView) {
            showQueue = false
            when (view) {
                app.resona.playback.NowPlayingView.Song -> {
                    if (isTv) tvPanel = NowPlayingPage.Art else showPage(NowPlayingPage.Art)
                    if (isVideo && !musicMode) setMusicMode(true)
                }
                app.resona.playback.NowPlayingView.Video -> {
                    if (isTv) tvPanel = NowPlayingPage.Art else showPage(NowPlayingPage.Art)
                    if (musicMode) setMusicMode(false)
                }
                app.resona.playback.NowPlayingView.Lyrics ->
                    if (isTv) tvPanel = NowPlayingPage.Lyrics else showPage(NowPlayingPage.Lyrics)
            }
        }
        val sleeping = sleepState != app.resona.core.player.audio.SleepTimerState.Idle
        if (isTv) {
            // TV: one row across the top (close, the view switch, where it plays), the picture or
            // lyrics on the left with title, timeline and transport on the right, and every action
            // spread across the full width at the bottom. Play/pause takes focus on open, so OK on
            // the remote toggles playback straight away; Down reaches the actions.
            LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
            LaunchedEffect(tvPanel) { tvLyricsOpen = tvPanel == NowPlayingPage.Lyrics }
            val wideLeft = currentView != app.resona.playback.NowPlayingView.Song || showQueue
            Column(Modifier.fillMaxSize().padding(TvSafeArea)) {
                Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        app.resona.core.designsystem.ResonaRoundButton(
                            Icons.Default.KeyboardArrowDown,
                            stringResource(R.string.action_close),
                            onClick = onClose,
                            size = 48.dp,
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            stringResource(R.string.now_playing_title).uppercase(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                            maxLines = 1,
                        )
                    }
                    app.resona.playback.NowPlayingViewSwitch(currentView, isVideo, { selectView(it) }, fillWidth = false)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.widthIn(max = 260.dp)) { app.resona.playback.OutputControls() }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BoxWithConstraints(Modifier.weight(if (wideLeft) 0.54f else 0.38f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val art = minOf(maxWidth, maxHeight)
                        when {
                            showQueue -> Column(Modifier.fillMaxSize()) {
                                Text(stringResource(R.string.panel_up_next), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(10.dp))
                                QueuePanel(controller, onQueueChanged)
                            }
                            currentView == app.resona.playback.NowPlayingView.Lyrics -> LyricsPanel(lyrics, positionMs)
                            currentView == app.resona.playback.NowPlayingView.Video -> if (!videoFullscreen) {
                                VideoPlayerSurface(
                                    controller,
                                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black),
                                    onView = { videoView = it },
                                )
                            }
                            else -> Artwork(
                                nowPlaying.title,
                                Modifier.size(art).shadow(24.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)),
                                url = nowPlaying.artworkUrl,
                            )
                        }
                    }
                    Column(Modifier.weight(if (wideLeft) 0.46f else 0.62f), verticalArrangement = Arrangement.Center) {
                        Text(
                            nowPlaying.title,
                            fontSize = 34.sp,
                            lineHeight = 40.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                        )
                        Text(
                            nowPlaying.artist,
                            fontSize = 20.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        failureNotice()
                        Spacer(Modifier.height(20.dp))
                        seekBlock()
                        Spacer(Modifier.height(14.dp))
                        app.resona.playback.NowPlayingTransport(controller, isPlaying, buffering, playFocus = playFocus)
                    }
                }
                Spacer(Modifier.height(18.dp))
                // Every action at the same size, spread across the width under the picture and
                // the transport, each with its name so nothing is a guess from the sofa.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                    if (canFavorite) app.resona.playback.NowPlayingAction(
                        if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        stringResource(if (isFavorite) R.string.np_action_liked else R.string.np_action_like),
                        onToggleFavorite,
                        active = isFavorite,
                    )
                    if (onAddToPlaylist != null) app.resona.playback.NowPlayingAction(
                        Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.np_action_add), onAddToPlaylist,
                    )
                    app.resona.playback.NowPlayingAction(
                        app.resona.playback.UpNextIcon, stringResource(R.string.panel_up_next), { showQueue = !showQueue }, active = showQueue,
                    )
                    if (currentView == app.resona.playback.NowPlayingView.Video) app.resona.playback.NowPlayingAction(
                        Icons.Filled.Fullscreen, stringResource(R.string.video_fullscreen),
                        { tvPanel = NowPlayingPage.Art; showQueue = false; videoFullscreen = true },
                    )
                    app.resona.playback.NowPlayingAction(
                        Icons.Default.Bedtime, stringResource(R.string.np_action_sleep), { showSleepSheet = true }, active = sleeping,
                    )
                    app.resona.playback.NowPlayingAction(Icons.Default.Speed, stringResource(R.string.np_action_speed), { showSpeedSheet = true })
                    app.resona.playback.NowPlayingAction(Icons.Default.Tune, stringResource(R.string.np_action_equalizer), onOpenEqualizer)
                    if (onEditDetails != null || canDownload) Box {
                        app.resona.playback.NowPlayingAction(Icons.Filled.MoreHoriz, stringResource(R.string.np_action_more), { showMoreMenu = true })
                        NowPlayingMoreMenu(
                            expanded = showMoreMenu,
                            onDismiss = { showMoreMenu = false },
                            onEqualizer = onOpenEqualizer,
                            onSpeed = { showSpeedSheet = true },
                            onSleep = { showSleepSheet = true },
                            onEditDetails = onEditDetails,
                            onDownload = if (canDownload && !isDownloaded) onDownload else null,
                            showTuning = false,
                        )
                    }
                }
            }
        } else Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            // Top: close, "Now playing", more; then Song · Video · Lyrics across the full width.
            // Middle: the cover, the video or the lyrics, in the same place (swipe sideways too).
            // Bottom: what's playing, the timeline, the transport across the full width, then one
            // row for where it plays and the quick actions. Nothing floats over the picture.
            topBar()
            app.resona.playback.NowPlayingViewSwitch(currentView, isVideo, { selectView(it) }, Modifier.fillMaxWidth())
            failureNotice()
            Spacer(Modifier.height(12.dp))
            // Expanded video: the pager reaches past the side margins so the picture runs edge to edge.
            val edgeToEdge = videoExpanded && isVideo && !musicMode
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().weight(1f).then(
                    if (edgeToEdge) Modifier.layout { measurable, constraints ->
                        val extra = 40.dp.roundToPx()
                        val wide = constraints.maxWidth + extra
                        val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
                        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
                    } else Modifier,
                ),
                pageSpacing = 16.dp,
            ) { pageIndex ->
                when (pages[pageIndex]) {
                    NowPlayingPage.Art -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val shape = RoundedCornerShape(16.dp)
                        val artModifier = Modifier.size(artworkSize)
                            .shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                            .clip(shape)
                        if (isVideo && !musicMode) {
                            // A video keeps its own shape (usually 16:9) across the full width,
                            // rather than letterboxed inside a square cover frame.
                            val size = controller.videoSize
                            val ratio = if (size.width > 0 && size.height > 0) {
                                (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(0.5f, 2.4f)
                            } else {
                                16f / 9f
                            }
                            if (!videoFullscreen) {
                                // Expanded: edge to edge and as tall as the space allows.
                                val videoShape = if (videoExpanded) RoundedCornerShape(0.dp) else shape
                                VideoPlayerSurface(
                                    controller,
                                    (if (videoExpanded && ratio < 1f) Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true)
                                    else if (videoExpanded) Modifier.fillMaxWidth().aspectRatio(ratio, matchHeightConstraintsFirst = false)
                                    else Modifier.fillMaxWidth().heightIn(max = artworkSize).aspectRatio(ratio, matchHeightConstraintsFirst = false))
                                        .shadow(24.dp, videoShape, ambientColor = Color.Black, spotColor = Color.Black)
                                        .clip(videoShape).background(Color.Black),
                                    onFullscreen = { videoFullscreen = true },
                                    onView = { videoView = it },
                                )
                            }
                        } else {
                            Artwork(nowPlaying.title, artModifier, url = nowPlaying.artworkUrl)
                        }
                    }
                    NowPlayingPage.Lyrics -> Box(Modifier.padding(horizontal = if (edgeToEdge) 20.dp else 0.dp)) { LyricsPanel(lyrics, positionMs) }
                }
            }
            Spacer(Modifier.height(20.dp))
            titleBlock()
            Spacer(Modifier.height(14.dp))
            seekBlock()
            Spacer(Modifier.height(10.dp))
            app.resona.playback.NowPlayingTransport(controller, isPlaying, buffering, playFocus = playFocus)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { app.resona.playback.OutputControls() }
                if (onAddToPlaylist != null) app.resona.playback.NowPlayingAction(
                    Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.np_action_add), onAddToPlaylist, showLabel = false,
                )
                app.resona.playback.NowPlayingAction(
                    Icons.Default.Bedtime, stringResource(R.string.np_action_sleep), { showSleepSheet = true }, active = sleeping, showLabel = false,
                )
                app.resona.playback.NowPlayingAction(
                    app.resona.playback.UpNextIcon, stringResource(R.string.now_playing_queue_open), { showQueue = true }, active = showQueue, showLabel = false,
                )
            }
        }

        if (showQueue && !isTv) {
            androidx.compose.material3.ModalBottomSheet(
                onDismissRequest = { showQueue = false },
                sheetState = androidx.compose.material3.rememberModalBottomSheetState(
                    skipPartiallyExpanded = true,
                ),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Text(
                        stringResource(R.string.panel_up_next),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        QueuePanel(controller, onQueueChanged)
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }

        if (showSpeedSheet) {
            app.resona.audio.PlaybackSpeedSheet(
                initialSpeed = appSettings.playbackSpeed,
                onSpeedChange = {
                    appSettings.playbackSpeed = it
                    controller.setPlaybackParameters(androidx.media3.common.PlaybackParameters(it))
                },
                onDismiss = { showSpeedSheet = false },
            )
        }
        if (showSleepSheet) {
            app.resona.audio.SleepTimerSheet(onDismiss = { showSleepSheet = false })
        }
    }
    if (videoFullscreen) FullscreenVideo(controller, onExit = { videoFullscreen = false })
}
}

/** True when [provider] is a Resona Server signed in as an admin (asked once per account). */
@Composable
private fun rememberIsServerAdmin(provider: MusicProvider?): Boolean {
    val client = (provider as? app.resona.provider.ResonaServerProvider)?.client
    val admin by androidx.compose.runtime.produceState(false, client) {
        value = client != null && runCatching { client.me()?.isAdmin == true }.getOrDefault(false)
    }
    return admin
}

/** The Now Playing overflow: equalizer, speed and sleep timer. */
@Composable
private fun NowPlayingMoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onEqualizer: () -> Unit,
    onSpeed: () -> Unit,
    onSleep: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onEditDetails: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    /** False where equalizer, speed and sleep already have their own buttons (TV). */
    showTuning: Boolean = true,
) {
    androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (onDownload != null) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.download_offline)) },
                leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                onClick = { onDismiss(); onDownload() },
            )
        }
        if (onEditDetails != null) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.admin_edit_details)) },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = { onDismiss(); onEditDetails() },
            )
        }
        if (onAddToPlaylist != null) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.playlist_add_to)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                onClick = { onDismiss(); onAddToPlaylist() },
            )
        }
        if (showTuning) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.equalizer_title)) },
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                onClick = { onDismiss(); onEqualizer() },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.speed_title)) },
                leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null) },
                onClick = { onDismiss(); onSpeed() },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.sleep_timer_title)) },
                leadingIcon = { Icon(Icons.Default.Bedtime, contentDescription = null) },
                onClick = { onDismiss(); onSleep() },
            )
        }
    }
}

/**
 * Playback scrubber. Built from primitives rather than [androidx.compose.material3.Slider] so the
 * track, thumb and drag behaviour stay identical across Material versions — the stock slider renders
 * a detached bar thumb plus a stray end-of-track dot that reads as a broken control.
 *
 * While dragging, the thumb follows the finger and the position label is driven by the drag, so it
 * never fights the 500 ms playback tick.
 */
@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    bufferedMs: Long = 0L,
) {
    val seekable = durationMs > 0
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var focused by remember { mutableStateOf(false) }
    val fraction = dragFraction
        ?: if (seekable) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(seekable) {
                if (!seekable) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset -> dragFraction = (offset.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ ->
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragFraction?.let { onSeek((it * durationMs).toLong()) }
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                )
            }
            .pointerInput(seekable) {
                if (!seekable) return@pointerInput
                detectTapGestures { offset ->
                    onSeek(((offset.x / size.width).coerceIn(0f, 1f) * durationMs).toLong())
                }
            }
            // D-pad (TV remotes, keyboards): Left/Right step 10 s while the bar has focus.
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (!seekable || event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = when (event.key) {
                    androidx.compose.ui.input.key.Key.DirectionLeft -> -10_000L
                    androidx.compose.ui.input.key.Key.DirectionRight -> 10_000L
                    else -> return@onPreviewKeyEvent false
                }
                onSeek((positionMs + step).coerceIn(0L, durationMs))
                true
            }
            .focusable(enabled = seekable),
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidth = maxWidth
        val thumbRadius = if (focused) 10.dp else 7.dp
        Box(
            Modifier.fillMaxWidth().height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)),
        )
        // How much of the song has arrived: a lighter bar ahead of the playhead.
        val bufferedFraction = if (seekable) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        if (bufferedFraction > fraction) {
            Box(
                Modifier.fillMaxWidth(bufferedFraction).height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)),
            )
        }
        if (fraction > 0f) {
            Box(
                Modifier.fillMaxWidth(fraction).height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Box(
            Modifier
                .offset(x = (trackWidth - thumbRadius * 2) * fraction)
                .size(thumbRadius * 2)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

private enum class NowPlayingPage { Art, Lyrics }

@Composable
private fun NowPlayingPanelChip(label: String, selected: Boolean, onClick: () -> Unit) {
    // Same pill as every other filter, so TV focus is white and the chosen filter mint.
    app.resona.core.designsystem.ResonaPillButton(label, null, onClick, selected = selected)
}

@Composable
private fun LyricsPanel(lines: List<TimedLyricLine>?, positionMs: Long) {
    when {
        // Both non-content states fill the page so the lyrics tab never looks like a blank screen.
        lines == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        lines.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.lyrics_none),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        else -> {
            // Synced lines scroll with the timeline; plain lines are static text with no highlight.
            val synced = lines.any { it.isSynced }
            val activeIndex = if (synced) {
                lines.indexOfLast { line ->
                    val start = line.startMs ?: return@indexOfLast false
                    start <= positionMs
                }
            } else {
                -1
            }
            val listState = rememberLazyListState()
            val reduceMotion = rememberReduceMotion()
            val density = androidx.compose.ui.platform.LocalDensity.current
            LaunchedEffect(activeIndex, reduceMotion) {
                if (activeIndex < 0 || activeIndex >= lines.size) return@LaunchedEffect
                // Keep the active line a third of the way down, not glued to the top, and ease into
                // it so the words don't jump on every timestamp.
                val offset = with(density) { -(120.dp).toPx() }.toInt()
                if (reduceMotion) {
                    listState.scrollToItem(activeIndex, offset)
                } else {
                    listState.animateScrollToItem(activeIndex, offset)
                }
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 24.dp),
            ) {
                itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
                    val active = synced && index == activeIndex
                    // Colour and weight fade in rather than snapping when the active line moves.
                    val color by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (synced) 0.55f else 1f),
                        animationSpec = tween(220),
                        label = "lyricColor",
                    )
                    val scale by animateFloatAsState(if (active) 1f else 0.94f, tween(220), label = "lyricScale")
                    Text(
                        line.text.ifBlank { "♪" },
                        style = MaterialTheme.typography.titleMedium,
                        color = color,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.graphicsLayer {
                            scaleX = scale; scaleY = scale
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(controller: MediaController, onQueueChanged: () -> Unit) {
    // Recompose on timeline changes.
    var version by remember { mutableStateOf(0) }
    DisposableEffect(controller) {
        val l = object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { version++ }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { version++ }
        }
        controller.addListener(l)
        onDispose { controller.removeListener(l) }
    }
    val items = remember(version) {
        (0 until controller.mediaItemCount).map { i ->
            val item = controller.getMediaItemAt(i)
            QueueRow(id = item.mediaId.ifBlank { "index:$i" }, index = i, metadata = item.mediaMetadata)
        }.let { rows ->
            // A song can be queued twice: the second copy needs its own key.
            val seen = HashMap<String, Int>()
            rows.map { row -> val n = seen.merge(row.id, 1, Int::plus)!!; if (n == 1) row else row.copy(key = "${row.id}#$n") }
        }
    }
    val current = remember(version) { controller.currentMediaItemIndex }

    // Opens at the current song with the one before it peeking out, so it's plain that the songs
    // already played are up there.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (controller.currentMediaItemIndex - 1).coerceAtLeast(0))
    // Move the item live so the list tracks the finger, but persist the queue once on release.
    val reorder = rememberReorderState(
        listState = listState,
        onCommit = onQueueChanged,
        onMove = { from, to -> controller.moveMediaItem(from, to) },
    )

    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // Keyed by media id, not position: the row must keep its identity while it is being dragged
        // past its neighbours.
        items(items, key = { it.key }) { row ->
            val index = row.index
            val meta = row.metadata
            // Section labels live inside the rows, so a row's place in the list stays its place in
            // the queue (drag to reorder relies on that).
            Column(Modifier.then(if (reorder.isDragging(row.key)) Modifier else Modifier.animateItem()).reorderableItem(reorder, row.key)) {
            when {
                index == current -> R.string.queue_now_playing
                index == current + 1 -> R.string.queue_next_up
                index == 0 -> R.string.queue_previous
                else -> null
            }?.let { label ->
                Text(
                    stringResource(label),
                    Modifier.padding(start = 4.dp, top = if (index == 0) 4.dp else 16.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val subtitle = listOfNotNull(
                meta.artist?.toString()?.takeIf { it.isNotBlank() },
                meta.albumTitle?.toString()?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            SwipeActionRow(
                modifier = Modifier.graphicsLayer { alpha = if (index < current) 0.7f else 1f },
                onRemove = if (index != current) {
                    { controller.removeMediaItem(index); onQueueChanged() }
                } else {
                    null
                },
            ) {
                MediaListRow(
                    title = meta.title?.toString() ?: stringResource(R.string.queue_track_number, index + 1),
                    subtitle = subtitle,
                    artworkUrl = meta.artworkUri?.toString(),
                    artworkSeed = meta.title?.toString() ?: row.id,
                    mediaId = row.id,
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                    onClick = { controller.seekTo(index, 0L); controller.play() },
                    trailing = { DragHandle(Modifier.reorderHandle(reorder, row.key)) },
                )
            }
            }
        }
    }
}

/** [key] is unique in the list; [id] is the song's media id. */
private data class QueueRow(val id: String, val index: Int, val metadata: MediaMetadata, val key: String = id)

/**
 * One row of a reorderable media list. Queue and playlist share it so the two lists are visually
 * identical: artwork, title, a supporting line, then the drag handle hard against the right edge.
 */
@Composable
private fun MediaListRow(
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    artworkSeed: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    /** When set, a play/pause + progress toggle is shown and the row tints while it is current. */
    mediaId: String? = null,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val isCurrent = mediaId != null && mediaId == LocalRowPlayback.current.currentMediaId
    // TV: the focused row turns white with dark text and lifts, like every other TV control.
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused = app.resona.core.designsystem.rememberFocusState(interaction)
    val tv = app.resona.core.designsystem.LocalResonaTv.current
    // Rows fill the list width, so a scale lift would be clipped at its edge: colour + shadow only.
    val scale = 1f
    val shape = RoundedCornerShape(if (tv) 14.dp else 8.dp)
    val focusText = Color(0xFF0D0F0E)
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focused) Modifier.shadow(12.dp, shape) else Modifier)
            .clip(shape)
            // Only the playing row is tinted; everything else sits on the page background so the
            // list reads as one surface rather than a stack of differently-shaded boxes.
            .background(
                when {
                    focused -> Color.White
                    highlighted || isCurrent -> MaterialTheme.colorScheme.surfaceContainerHigh
                    else -> Color.Transparent
                },
            )
            .then(
                when {
                    onLongPress != null && onClick != null ->
                        Modifier.combinedClickable(
                            interactionSource = interaction,
                            indication = if (tv) null else androidx.compose.material3.ripple(),
                            onLongClick = onLongPress,
                            onClick = onClick,
                        )
                    onClick != null -> Modifier.clickable(
                        interactionSource = interaction,
                        indication = if (tv) null else androidx.compose.material3.ripple(),
                    ) { onClick() }
                    else -> Modifier
                },
            )
            .padding(vertical = 8.dp, horizontal = if (tv) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Artwork(artworkSeed, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), url = artworkUrl)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (tv) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = when {
                    focused -> focusText
                    highlighted || isCurrent -> MaterialTheme.colorScheme.primary
                    else -> LocalContentColor.current
                },
            )
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) Color(0xFF4A524E) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
        if (mediaId != null) androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides if (focused) focusText else LocalContentColor.current) {
            TrackPlayToggle(mediaId, contentDescription = "Play $title")
        }
    }
}

/** The grab bar that starts a reorder drag. */
@Composable
private fun DragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Default.DragHandle,
            contentDescription = stringResource(R.string.reorder_drag_handle),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DetailBackBar(onClose: () -> Unit, title: String? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
        }
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** Home's offer to carry on with what another device stopped playing. */
private class ContinueElsewhere(
    val title: String,
    val device: String,
    val artworkUrl: String?,
    val onContinue: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
private fun HomeScreen(
    serverName: String,
    tracks: List<Track>,
    syncState: app.resona.core.sync.SyncState,
    tracksLoadFailed: Boolean,
    recentlyPlayed: List<Track>,
    // Takes the surrounding list, not just the track: tapping a song has to queue what follows it,
    // otherwise playback stops after one song.
    onPlay: (List<Track>, Int) -> Unit,
    onSync: () -> Unit,
    onOpenAlbum: (app.resona.core.model.Album) -> Unit,
    onShowAllRecent: () -> Unit,
    onOpenArtist: ((app.resona.core.model.Artist) -> Unit)?,
    onAddToPlaylist: ((Track) -> Unit)?,
    hasPlayer: Boolean = false,
    elsewhere: ContinueElsewhere? = null,
) {
    fun Track.identity() = "${title.trim().lowercase()}|${artist.name.trim().lowercase()}"
    val quickAccess = remember(tracks) { tracks.take(6) }
    val albums = remember(tracks) { tracks.mapNotNull { it.album }.distinctBy { it.id }.take(15) }
    // Anything already shown as a quick-access tile or in Recently played is not repeated in the
    // main list — the screen was showing the same songs two and three times over. Match on
    // title+artist, not id: the same song is often several recordings with different ids.
    val quickIds = remember(quickAccess) { quickAccess.map { it.identity() }.toSet() }
    val recentIds = remember(recentlyPlayed) { recentlyPlayed.map { it.identity() }.toSet() }
    val listTracks = remember(tracks, quickIds, recentIds) {
        tracks.filter { it.identity() !in quickIds && it.identity() !in recentIds }
            .distinctBy { it.id.value }
    }

    if (rememberIsTelevision()) {
        TvHomeScreen(
            serverName, tracks, syncState, tracksLoadFailed, recentlyPlayed, quickAccess, albums, listTracks,
            onPlay, onSync, onOpenAlbum, onShowAllRecent, onOpenArtist, onAddToPlaylist,
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            // The gradient fills to the very top of the screen (behind the status bar); only the
            // text is pushed below the bar, so there is no black band between the two.
            Column(
                Modifier.fillMaxWidth().background(
                    Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.background)),
                ).windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                Text(stringResource(R.string.tab_home), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(serverName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // The last song played (or the library's first on a fresh install), ready to pick up again.
        val hero = recentlyPlayed.firstOrNull() ?: quickAccess.firstOrNull()
        // Another device's song to carry on with comes first. Neither shows next to a player at the
        // bottom that already offers the same thing.
        if (elsewhere != null) item(key = "continue") {
            app.resona.ui.PhoneContinueCard(
                title = elsewhere.title,
                subtitle = stringResource(R.string.sync_continue_from, elsewhere.device),
                artworkUrl = elsewhere.artworkUrl,
                onResume = elsewhere.onContinue,
                onShuffle = null,
                onOpenAlbum = null,
                onDismiss = elsewhere.onDismiss,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        } else if (hero != null && !hasPlayer) item(key = "continue") {
            val heroAlbum = hero.album
            val pb = LocalRowPlayback.current
            app.resona.ui.PhoneContinueCard(
                title = hero.title,
                subtitle = listOfNotNull(hero.artist.name.takeIf { it.isNotBlank() }, heroAlbum?.title).joinToString(" · "),
                artworkUrl = hero.artworkUrl,
                onResume = { onPlay(if (recentlyPlayed.isNotEmpty()) recentlyPlayed else quickAccess, 0) },
                onShuffle = if (tracks.size > 1) ({ onPlay(tracks.shuffled(), 0) }) else null,
                onOpenAlbum = heroAlbum?.let { a -> { onOpenAlbum(a) } },
                modifier = Modifier.padding(horizontal = 20.dp),
                live = hero.recordingId.value == pb.currentMediaId,
            )
        }
        if (quickAccess.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    quickAccess.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { track ->
                                QuickAccessCard(
                                    track,
                                    onPlay = { onPlay(quickAccess, quickAccess.indexOf(track).coerceAtLeast(0)) },
                                    Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            when {
                tracksLoadFailed ->
                    SyncStateCard(stringResource(R.string.home_load_failed), stringResource(R.string.home_load_failed_help), false, onSync)
                syncState == app.resona.core.sync.SyncState.Running && tracks.isNotEmpty() ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.home_updating),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                syncState == app.resona.core.sync.SyncState.Running ->
                    SyncStateCard(stringResource(R.string.home_updating), stringResource(R.string.home_updating_help), true, onSync)
                syncState == app.resona.core.sync.SyncState.Failed && tracks.isEmpty() ->
                    SyncStateCard(stringResource(R.string.home_paused), stringResource(R.string.home_paused_help), false, onSync)
                syncState == app.resona.core.sync.SyncState.Idle && tracks.isEmpty() ->
                    SyncStateCard(stringResource(R.string.home_ready), stringResource(R.string.home_ready_help), false, onSync)
                else -> Unit
            }
        }

        if (recentlyPlayed.isNotEmpty()) {
            val recentShown = recentlyPlayed.take(5)
            item {
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.home_recently_played),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (recentlyPlayed.size > recentShown.size) {
                        TextButton(onClick = onShowAllRecent) { Text(stringResource(R.string.home_show_all)) }
                    }
                }
            }
            itemsIndexed(recentShown, key = { _, t -> "recent-${t.id.value}" }) { index, track ->
                Box(Modifier.padding(horizontal = 20.dp)) {
                    TrackRow(track, onPlay = { onPlay(recentShown, index) }, onOpenAlbum, onOpenArtist, onAddToPlaylist = onAddToPlaylist?.let { { it(track) } })
                }
            }
        }

        if (albums.isNotEmpty()) {
            item {
                Text(stringResource(R.string.albums), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(albums, key = { it.id.value }) { album ->
                        val live = app.resona.ui.isLiveAlbum(album.id.value, album.title, album.artist.name)
                        Column(Modifier.width(148.dp).clickable { onOpenAlbum(album) }) {
                            LiveArtwork(live) { Artwork(album.title, Modifier.size(148.dp), url = album.artworkUrl) }
                            Spacer(Modifier.height(8.dp))
                            Text(album.title, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                color = if (live) MaterialTheme.colorScheme.primary else Color.Unspecified)
                        }
                    }
                }
            }
        }

        if (listTracks.isNotEmpty()) {
            item {
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.home_recently_available), modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onSync) { Text(stringResource(R.string.home_refresh)) }
                }
            }
            itemsIndexed(listTracks, key = { _, track -> track.id.value }) { index, track ->
                Box(Modifier.padding(horizontal = 20.dp)) {
                    TrackRow(track, onPlay = { onPlay(listTracks, index) }, onOpenAlbum, onOpenArtist, onAddToPlaylist = onAddToPlaylist?.let { { it(track) } })
                }
            }
        }
    }
}

/**
 * TV Home: a header, then horizontal shelves of large cover cards — the Google TV browsing idiom —
 * instead of the phone's single column of rows. Shelves only appear when they have content.
 */
@Composable
private fun TvHomeScreen(
    serverName: String,
    tracks: List<Track>,
    syncState: app.resona.core.sync.SyncState,
    tracksLoadFailed: Boolean,
    recentlyPlayed: List<Track>,
    quickAccess: List<Track>,
    albums: List<app.resona.core.model.Album>,
    listTracks: List<Track>,
    onPlay: (List<Track>, Int) -> Unit,
    onSync: () -> Unit,
    onOpenAlbum: (app.resona.core.model.Album) -> Unit,
    onShowAllRecent: () -> Unit,
    onOpenArtist: ((app.resona.core.model.Artist) -> Unit)?,
    onAddToPlaylist: ((Track) -> Unit)?,
) {
    // The hero takes the last song played (or, on a fresh install, the first in the library), so the
    // shelves below skip it rather than show it twice.
    val hero = recentlyPlayed.firstOrNull() ?: quickAccess.firstOrNull()
    val heroList = if (recentlyPlayed.isNotEmpty()) recentlyPlayed else quickAccess
    val newInLibrary = remember(tracks, hero) { tracks.filter { it.id != hero?.id }.distinctBy { it.id.value }.take(40) }
    val pb = LocalRowPlayback.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    val resumeFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // App start: put focus on Resume. The shell's own start-up focus lands on whatever loaded
    // first (often a shelf further down), which skips past the hero. Once per launch: selecting the
    // Home tab later leaves focus on the tabs, like every other tab.
    LaunchedEffect(hero != null) {
        if (hero == null || app.resona.tv.TvStartFocus.done) return@LaunchedEffect
        repeat(10) {
            if (runCatching { resumeFocus.requestFocus() }.isSuccess) { app.resona.tv.TvStartFocus.done = true; return@LaunchedEffect }
            kotlinx.coroutines.delay(100)
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (hero != null) item(key = "hero") {
            val heroAlbum = hero.album
            app.resona.tv.TvContinueHero(
                title = hero.title,
                subtitle = listOfNotNull(hero.artist.name.takeIf { it.isNotBlank() }, heroAlbum?.title).joinToString(" · "),
                artworkUrl = hero.artworkUrl,
                onResume = { onPlay(heroList, 0) },
                onShuffle = if (tracks.size > 1) ({ onPlay(tracks.shuffled(), 0) }) else null,
                onOpenAlbum = heroAlbum?.let { a -> { onOpenAlbum(a) } },
                live = hero.recordingId.value == pb.currentMediaId,
                resumeFocus = resumeFocus,
                // Focus only scrolls far enough to show the button; show the whole card instead.
                modifier = Modifier.onFocusChanged {
                    if (it.hasFocus) scope.launch {
                        // After the focus system's own bring-into-view has started, or it wins.
                        androidx.compose.runtime.withFrameNanos { }
                        listState.animateScrollToItem(0)
                    }
                },
            )
        }
        item {
            when {
                tracksLoadFailed ->
                    SyncStateCard(stringResource(R.string.home_load_failed), stringResource(R.string.home_load_failed_help), false, onSync)
                syncState == app.resona.core.sync.SyncState.Running && tracks.isEmpty() ->
                    SyncStateCard(stringResource(R.string.home_updating), stringResource(R.string.home_updating_help), true, onSync)
                syncState == app.resona.core.sync.SyncState.Failed && tracks.isEmpty() ->
                    SyncStateCard(stringResource(R.string.home_paused), stringResource(R.string.home_paused_help), false, onSync)
                syncState == app.resona.core.sync.SyncState.Idle && tracks.isEmpty() ->
                    SyncStateCard(stringResource(R.string.home_ready), stringResource(R.string.home_ready_help), false, onSync)
                else -> Unit
            }
        }
        if (recentlyPlayed.size > 1) item {
            val shown = recentlyPlayed.drop(1).take(20)
            TvShelf(
                stringResource(R.string.home_recently_played),
                trailing = if (recentlyPlayed.size > shown.size + 1) {
                    { TextButton(onClick = onShowAllRecent) { Text(stringResource(R.string.home_show_all)) } }
                } else {
                    null
                },
            ) {
                itemsIndexed(shown, key = { _, t -> "recent-${t.id.value}" }) { index, track ->
                    TvTrackCard(track, { onPlay(shown, index) }, onOpenAlbum, onOpenArtist, onAddToPlaylist)
                }
            }
        }
        if (albums.isNotEmpty()) item {
            TvShelf(stringResource(R.string.albums)) {
                items(albums, key = { "album-${it.id.value}" }) { album ->
                    TvCard(
                        title = album.title,
                        subtitle = listOfNotNull(album.artist.name.takeIf { it.isNotBlank() }, album.year?.toString()).joinToString(" · "),
                        artworkUrl = album.artworkUrl,
                        onClick = { onOpenAlbum(album) },
                        live = app.resona.ui.isLiveAlbum(album.id.value, album.title, album.artist.name),
                    )
                }
            }
        }
        if (newInLibrary.isNotEmpty()) item {
            TvShelf(
                stringResource(R.string.home_recently_available),
                trailing = {
                    if (syncState == app.resona.core.sync.SyncState.Running) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = onSync) { Text(stringResource(R.string.home_refresh)) }
                    }
                },
            ) {
                itemsIndexed(newInLibrary, key = { _, t -> "new-${t.id.value}" }) { index, track ->
                    TvTrackCard(track, { onPlay(newInLibrary, index) }, onOpenAlbum, onOpenArtist, onAddToPlaylist)
                }
            }
        }
    }
}

/**
 * A song as a TV card: select plays it, a long press of select opens the track's actions (the
 * phone's overflow menu, which has no room on a card).
 */
@Composable
private fun TvTrackCard(
    track: Track,
    onPlay: () -> Unit,
    onOpenAlbum: ((app.resona.core.model.Album) -> Unit)?,
    onOpenArtist: ((app.resona.core.model.Artist) -> Unit)?,
    onAddToPlaylist: ((Track) -> Unit)?,
    width: androidx.compose.ui.unit.Dp = 148.dp,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val pb = LocalRowPlayback.current
    val isCurrent = track.recordingId.value == pb.currentMediaId
    val album = track.album
    val hasActions = onAddToPlaylist != null || onOpenArtist != null || (onOpenAlbum != null && album != null)
    Box {
        TvCard(
            title = track.title,
            subtitle = track.artist.name,
            artworkUrl = track.artworkUrl,
            width = width,
            current = isCurrent,
            onClick = onPlay,
            onLongClick = if (hasActions) ({ menuOpen = true }) else null,
            overlay = if (isCurrent) {
                {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).size(32.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (pb.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                null
            },
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (onAddToPlaylist != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.playlist_add_to)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                    onClick = { menuOpen = false; onAddToPlaylist(track) },
                )
            }
            if (onOpenArtist != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.open_artist_named, track.artist.name)) },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    onClick = { menuOpen = false; onOpenArtist(track.artist) },
                )
            }
            if (onOpenAlbum != null && album != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.open_album_named, album.title)) },
                    leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                    onClick = { menuOpen = false; onOpenAlbum(album) },
                )
            }
        }
    }
}

/** Artwork with the live "Playing / Paused" badge laid over it when [live]. */
@Composable
private fun LiveArtwork(live: Boolean, circle: Boolean = false, compact: Boolean = false, content: @Composable () -> Unit) {
    Box {
        content()
        if (live) app.resona.ui.LiveBadge(
            Modifier.align(if (circle) Alignment.BottomCenter else if (compact) Alignment.BottomStart else Alignment.TopStart)
                .padding(if (compact) 4.dp else 8.dp),
            compact = compact,
        )
    }
}

@Composable
private fun QuickAccessCard(track: Track, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onPlay() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val live = app.resona.ui.isLiveTrack(track.recordingId.value)
        LiveArtwork(live, compact = true) { Artwork(track.title, Modifier.size(60.dp), url = track.artworkUrl) }
        Text(track.title, Modifier.padding(horizontal = 10.dp), maxLines = 2, style = MaterialTheme.typography.bodyMedium,
            color = if (live) MaterialTheme.colorScheme.primary else Color.Unspecified)
    }
}

@Composable
private fun SyncStateCard(title: String, message: String, running: Boolean, onRetry: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (running) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!running) TextButton(onClick = onRetry) { Text(stringResource(R.string.home_try_again)) }
    }
}

/**
 * TV detail page, left pane: back, cover, title and summary, then Play / Shuffle. Play takes focus
 * as soon as there is something to play, so OK on the remote starts the collection.
 */
@Composable
private fun ColumnScope.TvDetailIdentity(
    onClose: () -> Unit,
    title: String,
    summary: String?,
    playable: Boolean,
    onPlay: () -> Unit,
    onShuffle: (() -> Unit)?,
    cover: (@Composable () -> Unit)? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(playable) { if (playable) runCatching { playFocus.requestFocus() } }
    // Round back button inset a little, so its focus lift is never clipped by the pane edge.
    app.resona.core.designsystem.ResonaRoundButton(
        Icons.AutoMirrored.Filled.ArrowBack,
        stringResource(R.string.action_close),
        onClick = onClose,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        size = 44.dp,
    )
    Spacer(Modifier.height(14.dp))
    if (cover != null) {
        cover()
        Spacer(Modifier.height(18.dp))
    }
    Text(title, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    summary?.takeIf { it.isNotBlank() }?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Spacer(Modifier.height(20.dp))
    // Play fills the pane; Shuffle is a round button beside it, so neither label is ever cut off.
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        app.resona.core.designsystem.ResonaPillButton(
            stringResource(R.string.action_play), Icons.Default.PlayArrow, onPlay,
            modifier = Modifier.weight(1f).focusRequester(playFocus), primary = true, enabled = playable,
        )
        if (onShuffle != null) {
            app.resona.core.designsystem.ResonaRoundButton(
                Icons.Default.Shuffle, stringResource(R.string.shuffle_all), onShuffle, size = 56.dp, enabled = playable,
            )
        }
    }
    extra?.invoke(this)
}

/** Cover size for a TV detail pane: large, but leaves room for the title and actions below. */
private val TvCoverSize = 168.dp

@Composable
private fun ArtistDetailScreen(
    artist: app.resona.core.model.Artist,
    provider: MusicProvider,
    libraryRows: List<LibraryTrackRow>,
    offlineMode: Boolean,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenAlbum: (app.resona.core.model.Album) -> Unit,
    onClose: () -> Unit,
) {
    val localSongs = remember(artist.id, libraryRows) {
        libraryRows.filter { it.artistId == artist.id.value }.map { it.toTrack(provider) }
    }
    var albums by remember(artist.id) { mutableStateOf(localSongs.mapNotNull { it.album }.distinctBy { it.id }) }
    var songs by remember(artist.id) { mutableStateOf(localSongs) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var filter by rememberSaveable(artist.id.value) { mutableStateOf("albums") }
    LaunchedEffect(artist.id, offlineMode, retry, localSongs) {
        albums = localSongs.mapNotNull { it.album }.distinctBy { it.id }
        songs = localSongs
        failed = false
        if (offlineMode) return@LaunchedEffect
        loading = true
        when (val response = (provider as? ArtistProvider)?.artistAlbums(artist.id.value)) {
            is ProviderResult.Success -> albums = (response.value.items + albums).distinctBy { it.id }
            is ProviderResult.Failure -> failed = true
            null -> Unit
        }
        loading = false
    }
    LaunchedEffect(artist.id, filter, albums, offlineMode, retry) {
        if (filter != "songs" || offlineMode) return@LaunchedEffect
        loading = true
        when (val response = app.resona.browse.loadAlbumSongs(provider, albums)) {
            is ProviderResult.Success -> songs = (response.value + localSongs).distinctBy { it.providerTrackId }
            is ProviderResult.Failure -> failed = true
        }
        loading = false
    }
    if (rememberIsTelevision()) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TvTwoPane(
                left = {
                    TvDetailIdentity(
                        onClose = onClose,
                        title = artist.name,
                        summary = listOfNotNull(
                            albums.size.takeIf { it > 0 }?.let { "$it ${stringResource(R.string.albums).lowercase()}" },
                            localSongs.size.takeIf { it > 0 }?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, it, it) },
                        ).joinToString(" · "),
                        playable = songs.isNotEmpty(),
                        onPlay = { onPlay(songs, 0) },
                        onShuffle = { onPlay(songs.shuffled(), 0) },
                        cover = {
                            ArtistArtwork(artist.name, artist.artworkUrl, Modifier.size(TvCoverSize).clip(androidx.compose.foundation.shape.CircleShape))
                        },
                        extra = {
                            Spacer(Modifier.height(16.dp))
                            Row(Modifier.padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NowPlayingPanelChip(stringResource(R.string.search_albums), filter == "albums") { filter = "albums" }
                                NowPlayingPanelChip(stringResource(R.string.section_tracks), filter == "songs") { filter = "songs" }
                            }
                            if (failed) {
                                Spacer(Modifier.height(10.dp))
                                app.resona.core.designsystem.ResonaPillButton(stringResource(R.string.action_retry), Icons.Filled.Refresh, { retry++ }, modifier = Modifier.padding(start = 4.dp))
                            }
                        },
                    )
                },
            ) {
                Column(Modifier.fillMaxSize()) {
                    if (loading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (filter == "albums") {
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(148.dp),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            items(albums.size, key = { albums[it].id.value }) { i ->
                                val album = albums[i]
                                TvCard(album.title, album.year?.toString(), album.artworkUrl, onClick = { onOpenAlbum(album) }, live = app.resona.ui.isLiveAlbum(album.id.value, album.title, album.artist.name))
                            }
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                            itemsIndexed(songs, key = { _, track -> track.providerTrackId }) { index, track ->
                                TrackRow(track, onPlay = { onPlay(songs, index) }, onOpenAlbum, onOpenArtist = null)
                            }
                        }
                    }
                    if (!loading && (if (filter == "albums") albums.isEmpty() else songs.isEmpty())) {
                        Text(stringResource(R.string.list_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        return
    }
    androidx.compose.material3.Surface(Modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                DetailBackBar(onClose)
                ArtistArtwork(artist.name, artist.artworkUrl, Modifier.size(128.dp).clip(androidx.compose.foundation.shape.CircleShape))
                Text(artist.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NowPlayingPanelChip(stringResource(R.string.search_albums), filter == "albums") { filter = "albums" }
                    NowPlayingPanelChip(stringResource(R.string.section_tracks), filter == "songs") { filter = "songs" }
                }
                if (loading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) {
                    Text(stringResource(R.string.search_failed))
                    TextButton(onClick = { retry++ }) { Text(stringResource(R.string.action_retry)) }
                }
            }
            if (filter == "albums") {
                items(albums, key = { it.id.value }) { album ->
                    MediaListRow(title = album.title, subtitle = album.year?.toString(), artworkUrl = album.artworkUrl,
                        artworkSeed = album.title, onClick = { onOpenAlbum(album) })
                }
            } else {
                itemsIndexed(songs, key = { _, track -> track.providerTrackId }) { index, track ->
                    TrackRow(track, onPlay = { onPlay(songs, index) }, onOpenAlbum, onOpenArtist = null)
                }
            }
            if (!loading && (if (filter == "albums") albums.isEmpty() else songs.isEmpty())) item {
                Text(stringResource(R.string.list_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AlbumDetailScreen(
    album: app.resona.core.model.Album,
    provider: MusicProvider,
    onPlay: (List<Track>, Int) -> Unit,
    onClose: () -> Unit,
) {
    var tracks by remember(album.id) { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(album.id) {
        tracks = (provider.tracks(albumId = album.id.value) as? ProviderResult.Success)?.value?.items.orEmpty()
    }
    if (rememberIsTelevision()) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val current = tracks
            TvTwoPane(
                left = {
                    TvDetailIdentity(
                        onClose = onClose,
                        title = album.title,
                        summary = listOfNotNull(
                            album.artist.name.takeIf { it.isNotBlank() },
                            album.year?.toString(),
                            current?.let { stringResource(R.string.track_count, it.size) },
                        ).joinToString(" · "),
                        playable = !current.isNullOrEmpty(),
                        onPlay = { current?.let { onPlay(it, 0) } },
                        onShuffle = { current?.let { onPlay(it.shuffled(), 0) } },
                        cover = { Artwork(album.title, Modifier.size(TvCoverSize).clip(RoundedCornerShape(10.dp)), url = album.artworkUrl) },
                    )
                },
            ) {
                when {
                    current == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    current.isEmpty() -> Text(stringResource(R.string.list_empty), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        itemsIndexed(current, key = { index, track -> "${track.id.value}#$index" }) { index, track ->
                            MediaListRow(
                                title = track.title,
                                subtitle = track.artist.name,
                                artworkUrl = track.artworkUrl ?: album.artworkUrl,
                                artworkSeed = track.title,
                                mediaId = track.recordingId.value,
                                onClick = { onPlay(current, index) },
                                leading = {
                                    Text("${index + 1}", Modifier.width(36.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                            )
                        }
                    }
                }
            }
        }
        return
    }
    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
                        MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.background,
                    ))).padding(horizontal = 20.dp),
                ) {
                    DetailBackBar(onClose)
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                        Artwork(album.title, Modifier.size(240.dp), url = album.artworkUrl)
                    }
                    Text(album.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(album.artist.name, style = MaterialTheme.typography.titleSmall)
                    album.year?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.track_count, tracks?.size ?: 0), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ResonaCircleButton(
                            onClick = { tracks?.takeIf { it.isNotEmpty() }?.let { onPlay(it, 0) } },
                            contentDescription = stringResource(R.string.play_all),
                            primary = true,
                        ) { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(32.dp)) }
                    }
                }
            }
            val current = tracks
            when {
                current == null -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                current.isEmpty() -> item {
                    Text(stringResource(R.string.list_empty), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> itemsIndexed(current, key = { index, track -> "${track.id.value}#$index" }) { index, track ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPlay(current, index) }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${index + 1}", Modifier.width(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f)) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            Text(track.artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(
    provider: MusicProvider,
    recent: List<LibraryTrackRow>,
    offlineMode: Boolean,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayLibrary: (List<LibraryTrackRow>, Int) -> Unit,
    onOpenAlbum: (app.resona.core.model.Album) -> Unit,
    onOpenArtist: ((app.resona.core.model.Artist) -> Unit)?,
    onAddToPlaylist: ((Track) -> Unit)? = null,
) {
    fun List<Track>.dedupe() =
        distinctBy { "${it.title.trim().lowercase()}|${it.artist.name.trim().lowercase()}" }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val appSettings = remember { (appContext.applicationContext as ResonaApplication).dependencies.appSettings }
    var query by rememberSaveable { mutableStateOf("") }
    var recentSearches by remember { mutableStateOf(appSettings.recentSearches) }
    var results by remember { mutableStateOf(emptyList<Track>()) }
    var searching by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    val voiceLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.let { query = it }
    }
    val voiceAvailable = remember {
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .resolveActivity(appContext.packageManager) != null
    }
    LaunchedEffect(query, recent, offlineMode, retry) {
        val trimmed = query.trim()
        results = emptyList()
        searching = false
        searchFailed = false
        if (trimmed.isEmpty()) return@LaunchedEffect
        results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            recent.asSequence()
                .mapNotNull { row ->
                    val score = maxOf(
                        app.resona.search.fuzzyScore(trimmed, row.title),
                        row.artistName?.let { app.resona.search.fuzzyScore(trimmed, it) } ?: 0,
                        row.albumTitle?.let { app.resona.search.fuzzyScore(trimmed, it) } ?: 0,
                    )
                    if (score > 0) row to score else null
                }
                .sortedByDescending { it.second }
                .take(200)
                .map { it.first.toTrack(provider) }
                .toList()
        }
        if (offlineMode) return@LaunchedEffect
        searching = true
        kotlinx.coroutines.delay(350)
        when (val response = provider.search(trimmed)) {
            is ProviderResult.Success -> {
                results = (results + response.value.items).dedupe()
                appSettings.rememberSearch(trimmed)
                recentSearches = appSettings.recentSearches
            }
            is ProviderResult.Failure -> searchFailed = true
        }
        searching = false
    }
    val discovery = remember(recent, results, query) {
        (if (query.isBlank()) recent.take(500).map { it.toTrack(provider) } else results).dedupe()
    }
    var filter by rememberSaveable { mutableStateOf("all") }
    val isTvSearch = rememberIsTelevision()
    val searchField: @Composable () -> Unit = {
        val remote = rememberRemoteTextField()
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(if (isTvSearch) R.string.search_press_ok else R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_clear))
                    }
                } else if (voiceAvailable) {
                    IconButton(onClick = {
                        runCatching {
                            voiceLauncher.launch(
                                android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(
                                        android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                        android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                                    )
                                },
                            )
                        }
                    }) {
                        Icon(Icons.Default.Mic, contentDescription = stringResource(R.string.search_voice))
                    }
                }
            },
            shape = RoundedCornerShape(if (isTvSearch) 32.dp else 12.dp),
            textStyle = if (isTvSearch) MaterialTheme.typography.titleLarge else LocalTextStyle.current,
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                focusedTextColor = MaterialTheme.colorScheme.onSurface, unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedLeadingIconColor = MaterialTheme.colorScheme.onSurface, unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedTrailingIconColor = MaterialTheme.colorScheme.onSurface, unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            singleLine = true,
            readOnly = remote.readOnly,
            // TV: Down from the Search tab lands here first.
            modifier = Modifier.fillMaxWidth().remoteFriendly(remote).let { if (isTvSearch) it.tvPageEntry() else it },
        )
    }
    val filterIcons = mapOf(
        "all" to null,
        "songs" to Icons.Filled.MusicNote,
        "artists" to Icons.Default.Person,
        "albums" to Icons.Default.Album,
    )
    val filters = listOf("all" to R.string.filter_all, "songs" to R.string.section_tracks,
        "artists" to R.string.search_artists, "albums" to R.string.search_albums)

    if (rememberIsTelevision()) {
        // TV: one wide search field across the top, filters with icons under it, then results
        // (artists and albums as shelves, songs as rows) across the full width.
        Column(Modifier.fillMaxSize()) {
            searchField()
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                filters.forEach { (key, label) ->
                    app.resona.core.designsystem.ResonaPillButton(stringResource(label), filterIcons[key], { filter = key }, selected = filter == key)
                }
                if (query.isBlank() && recentSearches.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    recentSearches.take(4).forEach { term ->
                        app.resona.core.designsystem.ResonaPillButton(term, Icons.Default.History, { query = term })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                if (searching) item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (searchFailed) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.search_failed), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.action_retry)) }
                    }
                }
                if (filter == "all" || filter == "artists") {
                    val artists = discovery.distinctBy { it.artist.id }.take(40)
                    if (artists.isNotEmpty()) item {
                        TvShelf(stringResource(R.string.search_artists)) {
                            items(artists, key = { it.artist.id.value }) { track ->
                                Box {
                                    ArtistArtworkCard(track.artist, onClick = { onOpenArtist?.invoke(track.artist) })
                                }
                            }
                        }
                    }
                }
                if (filter == "all" || filter == "albums") {
                    val albums = discovery.mapNotNull { it.album }.distinctBy { it.id }.take(40)
                    if (albums.isNotEmpty()) item {
                        TvShelf(stringResource(R.string.search_albums)) {
                            items(albums, key = { it.id.value }) { album ->
                                TvCard(album.title, album.artist.name, album.artworkUrl, onClick = { onOpenAlbum(album) }, live = app.resona.ui.isLiveAlbum(album.id.value, album.title, album.artist.name))
                            }
                        }
                    }
                }
                if (filter == "all" || filter == "songs") {
                    val songs = if (query.isBlank()) discovery.take(30) else results.dedupe()
                    if (songs.isNotEmpty()) item {
                        Text(stringResource(R.string.section_tracks), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    itemsIndexed(songs, key = { _, track -> track.id.value }) { index, track ->
                        TrackRow(track, onPlay = { onPlay(songs, index) }, onOpenAlbum, onOpenArtist, onAddToPlaylist = onAddToPlaylist?.let { { it(track) } })
                    }
                }
                if (discovery.isEmpty() && !searching) item {
                    Text(
                        stringResource(if (query.isBlank()) R.string.search_empty_hint else R.string.list_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp, vertical = 24.dp)) {
        Text(stringResource(R.string.search_title), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.search_prompt), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        searchField()
        Spacer(Modifier.height(14.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isBlank() && recentSearches.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.search_recent),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recentSearches, key = { it }) { term ->
                            androidx.compose.material3.InputChip(
                                selected = false,
                                onClick = { query = term },
                                label = { Text(term) },
                                trailingIcon = {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.search_recent_clear),
                                        modifier = Modifier.size(16.dp).clickable {
                                            appSettings.forgetSearch(term)
                                            recentSearches = appSettings.recentSearches
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filters) { (key, label) ->
                        app.resona.core.designsystem.ResonaPillButton(stringResource(label), filterIcons[key], { filter = key }, selected = filter == key)
                    }
                }
            }
            if (searching) item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (searchFailed) item {
                Text(stringResource(R.string.search_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.action_retry)) }
            }
            if (filter == "all" || filter == "artists") {
                val artists = discovery.distinctBy { it.artist.id }.take(40)
                if (artists.isNotEmpty()) item {
                    Text(stringResource(R.string.search_artists), style = MaterialTheme.typography.titleLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(artists, key = { it.artist.id.value }) { track ->
                            Column(Modifier.width(132.dp).clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = onOpenArtist != null) { onOpenArtist?.invoke(track.artist) }
                                .padding(6.dp)) {
                                val live = app.resona.ui.isLiveArtist(track.artist.name)
                                LiveArtwork(live, circle = true) { ArtistArtwork(track.artist.name, track.artist.artworkUrl, Modifier.size(120.dp).clip(androidx.compose.foundation.shape.CircleShape)) }
                                Text(track.artist.name, Modifier.padding(top = 8.dp), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = if (live) MaterialTheme.colorScheme.primary else Color.Unspecified)
                            }
                        }
                    }
                }
            }
            if (filter == "all" || filter == "albums") {
                val albums = discovery.mapNotNull { it.album }.distinctBy { it.id }.take(40)
                if (albums.isNotEmpty()) item {
                    Text(stringResource(R.string.search_albums), style = MaterialTheme.typography.titleLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(albums, key = { it.id.value }) { album ->
                            val live = app.resona.ui.isLiveAlbum(album.id.value, album.title, album.artist.name)
                            Column(Modifier.width(144.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpenAlbum(album) }.padding(6.dp)) {
                                LiveArtwork(live) { Artwork(album.title, Modifier.size(132.dp), url = album.artworkUrl) }
                                Text(album.title, Modifier.padding(top = 8.dp), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = if (live) MaterialTheme.colorScheme.primary else Color.Unspecified)
                            }
                        }
                    }
                }
            }
            if (filter == "all" || filter == "songs") {
                val songs = if (query.isBlank()) discovery.take(30) else results.dedupe()
                itemsIndexed(songs, key = { _, track -> track.id.value }) { index, track ->
                    TrackRow(
                        track,
                        onPlay = { onPlay(songs, index) },
                        onOpenAlbum, onOpenArtist,
                        onAddToPlaylist = onAddToPlaylist?.let { { it(track) } },
                    )
                }
            }
            if (discovery.isEmpty() && !searching) item {
                Text(stringResource(if (query.isBlank()) R.string.search_empty_hint else R.string.list_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Square cover for a collection: a 2×2 collage of the first four distinct artworks it contains,
 * falling back to a single cover — or the generated gradient — when there is less to work with. It
 * gives a playlist a recognisable face without needing the server to store one.
 */
@Composable
private fun CollectionCollage(tracks: List<Track>, title: String, size: androidx.compose.ui.unit.Dp = 220.dp) {
    val artwork = remember(tracks) {
        tracks.mapNotNull { it.artworkUrl }.distinct().take(4)
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            when {
                artwork.size >= 4 -> Column(Modifier.fillMaxSize()) {
                    listOf(artwork[0] to artwork[1], artwork[2] to artwork[3]).forEach { (left, right) ->
                        Row(Modifier.fillMaxWidth().weight(1f)) {
                            CollageCell(left, Modifier.weight(1f).fillMaxSize())
                            CollageCell(right, Modifier.weight(1f).fillMaxSize())
                        }
                    }
                }
                artwork.isNotEmpty() -> CollageCell(artwork.first(), Modifier.fillMaxSize())
                else -> Artwork(title, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun CollageCell(url: String, modifier: Modifier = Modifier) {
    coil.compose.AsyncImage(
        model = url,
        contentDescription = null,
        modifier = modifier,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    )
}

@Composable
private fun TrackListDetailScreen(
    title: String,
    subtitle: String,
    loader: suspend () -> List<Track>,
    onPlay: (List<Track>, Int) -> Unit,
    onClose: () -> Unit,
    onRemove: ((previous: List<Track>, remaining: List<Track>) -> Unit)? = null,
    onReorder: ((previous: List<Track>, moved: List<Track>) -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    /** When non-null, the user can select multiple rows for bulk deletion (SEN-74). */
    onBulkDelete: (suspend (Set<Int>) -> Unit)? = null,
    /** When non-null, an Undo button restores the previous list via the undo stack. */
    onUndo: (() -> Unit)? = null,
    canUndo: Boolean = false,
    /** When non-null, swiping a row right offers it for adding to another playlist. */
    onAddToPlaylist: ((Track) -> Unit)? = null,
    /** Show a cover collage built from the collection's own artwork. */
    showCollage: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(title) { tracks = loader() }
    var sort by rememberSongSort("playlist")
    // Shown order, each track keeping its index in the real list so removal and selection still
    // address the right entry. Drag-reordering only makes sense in the playlist's own order.
    val display = remember(tracks, sort) { tracks.orEmpty().sortedTracksIndexed(sort) }
    val displayTracks = remember(display) { display.map { it.value } }
    val canReorder = onReorder != null && sort == app.resona.library.SongSort.Default
    var bulkMode by remember { mutableStateOf(false) }
    val selected = remember { mutableSetOf<Int>() }
    val listState = rememberLazyListState()
    // The order the drag started from, so undo restores one gesture rather than every swap.
    var orderBeforeDrag by remember { mutableStateOf<List<Track>?>(null) }
    val reorder = rememberReorderState(
        listState = listState,
        onCommit = {
            val before = orderBeforeDrag
            val after = tracks
            orderBeforeDrag = null
            if (before != null && after != null) onReorder?.invoke(before, after)
        },
        onMove = { from, to ->
            // Read live state, not the value captured at composition: several swaps can land
            // between two recompositions during one drag.
            tracks?.let { list ->
                // Header items sit in the same LazyColumn, so list indices are offset from the
                // LazyList's own indices.
                val f = from - HEADER_ITEMS
                val t = to - HEADER_ITEMS
                if (f in list.indices && t in list.indices) {
                    if (orderBeforeDrag == null) orderBeforeDrag = list.toList()
                    tracks = list.toMutableList().apply { add(t, removeAt(f)) }
                }
            }
        },
    )

    if (rememberIsTelevision()) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val current = tracks
            TvTwoPane(
                left = {
                    TvDetailIdentity(
                        onClose = { if (bulkMode) { bulkMode = false; selected.clear() } else onClose() },
                        title = title,
                        summary = if (current != null) stringResource(R.string.collection_summary, subtitle, current.size) else subtitle,
                        playable = !current.isNullOrEmpty(),
                        onPlay = { onPlay(displayTracks, 0) },
                        onShuffle = { onPlay(displayTracks.shuffled(), 0) },
                        cover = if (showCollage) {
                            { Box(Modifier.width(TvCoverSize)) { CollectionCollage(current.orEmpty(), title, size = TvCoverSize) } }
                        } else {
                            null
                        },
                        extra = {
                            Spacer(Modifier.height(8.dp))
                            SongSortButton(sort, { sort = it }, R.string.sort_playlist_order, labelled = true)
                            header?.invoke()
                            if (onUndo != null && canUndo) {
                                Spacer(Modifier.height(10.dp))
                                app.resona.core.designsystem.ResonaPillButton(stringResource(R.string.action_undo), Icons.AutoMirrored.Filled.Undo, { onUndo() }, modifier = Modifier.padding(start = 4.dp))
                            }
                            if (bulkMode && onBulkDelete != null && current != null) {
                                Spacer(Modifier.height(10.dp))
                                Text(stringResource(R.string.bulk_selected, selected.size), Modifier.padding(start = 4.dp), fontSize = 17.sp)
                                Spacer(Modifier.height(8.dp))
                                Column(Modifier.padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    app.resona.core.designsystem.ResonaPillButton(stringResource(R.string.bulk_clear_selection), Icons.Default.Close, { bulkMode = false; selected.clear() })
                                    app.resona.core.designsystem.ResonaPillButton(
                                        stringResource(R.string.bulk_delete_selected, selected.size),
                                        Icons.Default.Delete,
                                        {
                                            val indexes = selected.toSet()
                                            tracks = app.resona.playback.removeIndices(current, indexes)
                                            selected.clear()
                                            bulkMode = false
                                            scope.launch { onBulkDelete(indexes) }
                                        },
                                        enabled = selected.isNotEmpty(),
                                    )
                                }
                            }
                        },
                    )
                },
            ) {
                when {
                    current == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    current.isEmpty() -> Text(stringResource(R.string.list_empty), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        itemsIndexed(display, key = { _, iv -> iv.value.id.value }) { position, iv ->
                            val index = iv.index
                            val track = iv.value
                            val chosen = index in selected
                            MediaListRow(
                                title = track.title,
                                subtitle = listOfNotNull(
                                    track.artist.name.takeIf { it.isNotBlank() },
                                    track.album?.title?.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                artworkUrl = track.artworkUrl,
                                artworkSeed = track.title,
                                mediaId = track.recordingId.value,
                                highlighted = chosen,
                                // Hold OK to select rows for removal; there is no swipe or drag on a remote.
                                onClick = {
                                    if (bulkMode) {
                                        if (chosen) selected.remove(index) else selected.add(index)
                                        bulkMode = selected.isNotEmpty()
                                    } else {
                                        onPlay(displayTracks, position)
                                    }
                                },
                                onLongPress = if (onBulkDelete != null) {
                                    {
                                        if (chosen) selected.remove(index) else selected.add(index)
                                        bulkMode = selected.isNotEmpty()
                                    }
                                } else {
                                    null
                                },
                                trailing = if (onAddToPlaylist != null) {
                                    {
                                        IconButton(onClick = { onAddToPlaylist(track) }) {
                                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = stringResource(R.string.playlist_add_to))
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        return
    }

    androidx.compose.material3.Surface(Modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.background) {
        val current = tracks
        // One scrolling surface: the cover, title and actions scroll away with the tracks rather
        // than staying pinned while only the list moves.
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    DetailBackBar(onClose = {
                        if (bulkMode) { bulkMode = false; selected.clear() } else onClose()
                    })
                    if (showCollage) {
                        CollectionCollage(current.orEmpty(), title)
                        Spacer(Modifier.height(18.dp))
                    }
                    Text(
                        title,
                        style = if (showCollage) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (showCollage && current != null) {
                            stringResource(R.string.collection_summary, subtitle, current.size)
                        } else {
                            subtitle
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onUndo != null && canUndo) {
                        TextButton(onClick = { onUndo() }) { Text(stringResource(R.string.action_undo)) }
                    }
                    header?.invoke()
                    if (!current.isNullOrEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        if (bulkMode && onBulkDelete != null) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.bulk_selected, selected.size), Modifier.weight(1f))
                                TextButton(onClick = { bulkMode = false; selected.clear() }) {
                                    Text(stringResource(R.string.bulk_clear_selection))
                                }
                                TextButton(
                                    onClick = {
                                        val indexes = selected.toSet()
                                        tracks = app.resona.playback.removeIndices(current, indexes)
                                        selected.clear()
                                        bulkMode = false
                                        scope.launch { onBulkDelete(indexes) }
                                    },
                                    enabled = selected.isNotEmpty(),
                                ) { Text(stringResource(R.string.bulk_delete_selected, selected.size)) }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { onPlay(displayTracks, 0) }) { Text(stringResource(R.string.action_play)) }
                            Spacer(Modifier.weight(1f))
                            SongSortButton(sort, { sort = it }, R.string.sort_playlist_order)
                        }
                        if (onReorder != null || onRemove != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.swipe_hint_playlist),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            when {
                current == null -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                current.isEmpty() -> item {
                    Text(
                        stringResource(R.string.list_empty),
                        Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> itemsIndexed(display, key = { _, iv -> iv.value.id.value }) { position, iv ->
                    val index = iv.index
                    val track = iv.value
                    val chosen = index in selected
                    SwipeActionRow(
                        modifier = Modifier
                            .then(if (reorder.isDragging(track.id.value)) Modifier else Modifier.animateItem())
                            .reorderableItem(reorder, track.id.value),
                        onRemove = onRemove?.let {
                            {
                                val previous = current.toList()
                                val remaining = current.filterIndexed { i, _ -> i != index }
                                tracks = remaining
                                it(previous, remaining)
                            }
                        },
                        onAdd = onAddToPlaylist?.let { add -> { add(track) } },
                    ) {
                        MediaListRow(
                            title = track.title,
                            subtitle = listOfNotNull(
                                track.artist.name.takeIf { it.isNotBlank() },
                                track.album?.title?.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            artworkUrl = track.artworkUrl,
                            artworkSeed = track.title,
                            mediaId = track.recordingId.value,
                            highlighted = chosen,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 12.dp),
                            onClick = { onPlay(displayTracks, position) },
                            onLongPress = if (onBulkDelete != null) {
                                {
                                    if (chosen) selected.remove(index) else selected.add(index)
                                    bulkMode = selected.isNotEmpty()
                                }
                            } else {
                                null
                            },
                            trailing = if (canReorder) {
                                { DragHandle(Modifier.reorderHandle(reorder, track.id.value)) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Header cells that precede the tracks in the detail list, offsetting LazyList indices. */
private const val HEADER_ITEMS = 1

@Composable
private fun LibraryTrackRowItem(
    row: LibraryTrackRow,
    onClick: () -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(row.title, Modifier.size(60.dp), url = LocalArtworkResolver.current(row.coverArtId))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(row.artistName ?: "Unknown artist", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (onAddToPlaylist != null) {
            IconButton(onClick = onAddToPlaylist) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = stringResource(R.string.playlist_add_to))
            }
        }
        if (onOpenArtist != null) {
            IconButton(onClick = { onOpenArtist(row.artistName ?: "Unknown artist") }) {
                Icon(Icons.Default.Person, contentDescription = "Open artist")
            }
        }
        Icon(Icons.Default.PlayArrow, contentDescription = "Play ${row.title}")
    }
}

/**
 * The Playlists tab: your saved-track shortcuts pinned at the top, then the playlists themselves.
 * No filter chips — Favourites and Downloaded are their own destinations, not a mode that takes
 * over the whole screen.
 */
@Composable
private fun LibraryScreen(
    playlists: List<app.resona.core.provider.RemotePlaylist>,
    songCount: Int,
    favouriteCount: Int,
    offlineCount: Int,
    onOpenAllSongs: () -> Unit,
    onOpenFavourites: () -> Unit,
    onOpenOffline: () -> Unit,
    onOpenPlaylist: (app.resona.core.provider.RemotePlaylist) -> Unit,
    onCreatePlaylist: ((String) -> Unit)? = null,
    albumCount: Int = 0,
    artistCount: Int = 0,
    onOpenAlbums: (() -> Unit)? = null,
    onOpenArtists: (() -> Unit)? = null,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating && onCreatePlaylist != null) {
        TextPromptDialog(
            title = stringResource(R.string.playlist_new),
            label = stringResource(R.string.playlist_name),
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                onCreatePlaylist(name)
            },
        )
    }

    if (rememberIsTelevision()) {
        // TV: a side list of the library's sections (like Settings) with Playlists, shown on the
        // right, selected; the other sections open their own pages. Playlists are a cover grid
        // under a header with New playlist.
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                app.resona.tv.TvPageTitle(stringResource(R.string.tab_library), Modifier.padding(bottom = 10.dp))
                app.resona.tv.TvSideItem(
                    Icons.AutoMirrored.Filled.QueueMusic, app.resona.core.designsystem.ResonaTile.Teal,
                    stringResource(R.string.section_playlists), onClick = {}, value = playlists.size.toString(),
                    selected = true, showChevron = false, height = 54.dp,
                )
                app.resona.tv.TvSideItem(
                    Icons.Filled.MusicNote, app.resona.core.designsystem.ResonaTile.Gray,
                    stringResource(R.string.all_songs), onOpenAllSongs, value = songCount.toString(), height = 54.dp,
                )
                app.resona.tv.TvSideItem(
                    Icons.Default.Favorite, app.resona.core.designsystem.ResonaTile.Pink,
                    stringResource(R.string.smart_liked_songs), onOpenFavourites, value = favouriteCount.toString(), height = 54.dp,
                )
                app.resona.tv.TvSideItem(
                    Icons.Default.DownloadDone, app.resona.core.designsystem.ResonaTile.Green,
                    stringResource(R.string.smart_downloaded), onOpenOffline, value = offlineCount.toString(), height = 54.dp,
                )
                if (onOpenAlbums != null) app.resona.tv.TvSideItem(
                    Icons.Default.Album, app.resona.core.designsystem.ResonaTile.Orange,
                    stringResource(R.string.albums), onOpenAlbums, value = albumCount.toString(), height = 54.dp,
                )
                if (onOpenArtists != null) app.resona.tv.TvSideItem(
                    Icons.Default.Person, app.resona.core.designsystem.ResonaTile.Purple,
                    stringResource(R.string.artists), onOpenArtists, value = artistCount.toString(), height = 54.dp,
                )
            }
            Spacer(Modifier.width(40.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.section_playlists), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        playlists.size.toString(),
                        Modifier.weight(1f),
                        fontSize = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onCreatePlaylist != null) {
                        app.resona.core.designsystem.ResonaPillButton(
                            stringResource(R.string.playlist_new), Icons.Default.Add, { creating = true },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (playlists.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(if (onCreatePlaylist != null) R.string.playlist_none_yet_create else R.string.playlist_none_yet),
                            fontSize = 19.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else BoxWithConstraints(Modifier.fillMaxSize()) {
                    // Four even columns that fill the pane edge to edge.
                    val columns = 4
                    val gap = 20.dp
                    val cardWidth = (maxWidth - 16.dp - gap * (columns - 1)) / columns
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        items(playlists.size, key = { playlists[it].remoteId }) { i ->
                            val pl = playlists[i]
                            TvCard(
                                title = pl.name,
                                subtitle = pl.trackCount?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, it, it) },
                                artworkUrl = LocalArtworkResolver.current(pl.coverArtId),
                                onClick = { onOpenPlaylist(pl) },
                                width = cardWidth,
                            )
                        }
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 28.dp),
    ) {
        item {
            Text(
                stringResource(R.string.tab_library),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(16.dp))
        }

        // One grouped list with coloured icon tiles, the same pattern as Settings.
        item {
            app.resona.core.designsystem.ResonaListGroup {
                app.resona.core.designsystem.ResonaListRow(
                    stringResource(R.string.all_songs),
                    icon = Icons.Filled.MusicNote, tile = app.resona.core.designsystem.ResonaTile.Gray,
                    value = songCount.toString(), onClick = onOpenAllSongs,
                )
                if (onOpenAlbums != null && albumCount > 0) app.resona.core.designsystem.ResonaListRow(
                    stringResource(R.string.albums),
                    icon = Icons.Default.Album, tile = app.resona.core.designsystem.ResonaTile.Orange,
                    value = albumCount.toString(), onClick = onOpenAlbums,
                )
                if (onOpenArtists != null && artistCount > 0) app.resona.core.designsystem.ResonaListRow(
                    stringResource(R.string.search_artists),
                    icon = Icons.Default.Person, tile = app.resona.core.designsystem.ResonaTile.Purple,
                    value = artistCount.toString(), onClick = onOpenArtists,
                )
                app.resona.core.designsystem.ResonaListRow(
                    stringResource(R.string.smart_liked_songs),
                    icon = Icons.Default.Favorite, tile = app.resona.core.designsystem.ResonaTile.Pink,
                    value = favouriteCount.toString(), onClick = onOpenFavourites,
                )
                app.resona.core.designsystem.ResonaListRow(
                    stringResource(R.string.smart_downloaded),
                    icon = Icons.Default.DownloadDone, tile = app.resona.core.designsystem.ResonaTile.Green,
                    value = offlineCount.toString(), onClick = onOpenOffline,
                )
            }
        }

        item {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.section_playlists),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (onCreatePlaylist != null) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { creating = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.playlist_new), Modifier.padding(start = 6.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        if (playlists.isEmpty()) {
            item {
                Text(
                    stringResource(
                        if (onCreatePlaylist != null) R.string.playlist_none_yet_create
                        else R.string.playlist_none_yet,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        } else {
            items(playlists, key = { it.remoteId }) { pl ->
                PlaylistRow(pl, onClick = { onOpenPlaylist(pl) })
            }
        }
    }
}

/** A pinned pseudo-playlist (Liked Songs, Downloaded): a coloured icon tile rather than artwork. */
@Composable
private fun SmartListRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.9f), tint.copy(alpha = 0.35f)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlaylistRow(
    playlist: app.resona.core.provider.RemotePlaylist,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Artwork(
                playlist.name,
                Modifier.fillMaxSize(),
                url = LocalArtworkResolver.current(playlist.coverArtId),
            )
            if (playlist.coverArtId == null) {
                Icon(
                    Icons.Default.LibraryMusic,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(
                playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                playlist.trackCount?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, it, it) }
                    ?: stringResource(R.string.playlist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LibraryRowListScreen(
    title: String,
    rowsFlow: kotlinx.coroutines.flow.Flow<List<LibraryTrackRow>>,
    onPlay: (List<LibraryTrackRow>, Int) -> Unit,
    onClose: () -> Unit,
    @androidx.annotation.StringRes defaultSortLabel: Int = R.string.sort_title_az,
) {
    val rows by rowsFlow.collectAsState(initial = emptyList())
    LibraryRowListScreen(title, rows, onPlay, onClose, defaultSortLabel = defaultSortLabel)
}

@Composable
private fun LibraryRowListScreen(
    title: String,
    rows: List<LibraryTrackRow>,
    onPlay: (List<LibraryTrackRow>, Int) -> Unit,
    onClose: () -> Unit,
    emptyMessage: String = stringResource(R.string.list_empty),
    onOpenArtist: ((String) -> Unit)? = null,
    onAddToPlaylist: ((LibraryTrackRow) -> Unit)? = null,
    @androidx.annotation.StringRes defaultSortLabel: Int = R.string.sort_title_az,
) {
    var sort by rememberSongSort("library")
    // Shadows the parameter on purpose: everything below shows and plays the sorted order.
    @Suppress("NAME_SHADOWING")
    val rows = remember(rows, sort) { rows.sortedSongs(sort) }
    if (rememberIsTelevision()) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TvTwoPane(
                left = {
                    TvDetailIdentity(
                        onClose = onClose,
                        title = title,
                        summary = androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, rows.size, rows.size),
                        playable = rows.isNotEmpty(),
                        onPlay = { onPlay(rows, 0) },
                        onShuffle = { onPlay(rows.shuffled(), 0) },
                        extra = {
                            Spacer(Modifier.height(8.dp))
                            SongSortButton(sort, { sort = it }, defaultSortLabel, labelled = true)
                        },
                    )
                },
            ) {
                if (rows.isEmpty()) {
                    Text(emptyMessage, Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        itemsIndexed(rows, key = { _, r -> r.recordingId }) { index, row ->
                            LibraryTrackRowItem(
                                row,
                                onClick = { onPlay(rows, index) },
                                onOpenArtist = onOpenArtist,
                                onAddToPlaylist = onAddToPlaylist?.let { add -> { add(row) } },
                            )
                        }
                    }
                }
            }
        }
        return
    }
    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { DetailBackBar(onClose, title = title) }
                if (rows.isNotEmpty()) SongSortButton(sort, { sort = it }, defaultSortLabel)
            }
            Spacer(Modifier.height(12.dp))
            if (rows.isEmpty()) {
                Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(rows, key = { _, r -> r.recordingId }) { index, row ->
                        SwipeActionRow(onAdd = onAddToPlaylist?.let { add -> { add(row) } }) {
                            Box(Modifier.background(MaterialTheme.colorScheme.background)) {
                                LibraryTrackRowItem(
                                    row,
                                    onClick = { onPlay(rows, index) },
                                    onOpenArtist = onOpenArtist,
                                    onAddToPlaylist = onAddToPlaylist?.let { add -> { add(row) } },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One album or artist in [CollectionGridScreen], built from the synced library rows. */
private data class CollectionItem(
    val key: String,
    val title: String,
    val subtitle: String?,
    val artworkId: String?,
    val year: Int?,
    val addedAt: Long,
    val songs: Int,
    val album: app.resona.core.model.Album?,
    val artist: app.resona.core.model.Artist,
)

private enum class CollectionSort(@androidx.annotation.StringRes val label: Int) {
    Recent(R.string.sort_added_newest), TitleAz(R.string.sort_title_az), Artist(R.string.sort_artist),
    Year(R.string.sort_year_newest), MostSongs(R.string.sort_most_songs);

    companion object {
        fun forKind(kind: String) = if (kind == "artists") listOf(TitleAz, Recent, MostSongs) else listOf(Recent, TitleAz, Artist, Year)
    }
}

/**
 * Albums or artists as a grid with a remembered sort (recently added, A–Z, artist, year, most
 * songs) — the app's counterpart of the web player's Albums / Artists pages.
 */
@Composable
private fun CollectionGridScreen(
    kind: String,
    rows: List<LibraryTrackRow>,
    onOpenAlbum: (app.resona.core.model.Album) -> Unit,
    onOpenArtist: (app.resona.core.model.Artist) -> Unit,
    onClose: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { (context.applicationContext as ResonaApplication).dependencies.appSettings }
    val options = CollectionSort.forKind(kind)
    var sort by remember(kind) {
        mutableStateOf(settings.songSort("grid-$kind")?.let { saved -> options.firstOrNull { it.name == saved } } ?: options.first())
    }
    val resolve = LocalArtworkResolver.current
    val items = remember(rows, kind) {
        if (kind == "artists") {
            rows.filter { it.artistName != null }.groupBy { it.artistName!! }.map { (name, list) ->
                val first = list.first()
                CollectionItem(
                    key = name, title = name, subtitle = null,
                    artworkId = list.firstNotNullOfOrNull { it.coverArtId }, year = null,
                    addedAt = list.maxOf { it.addedAtEpochMs ?: 0L }, songs = list.size, album = null,
                    artist = app.resona.core.model.Artist(app.resona.core.model.ArtistId(first.artistId ?: name), name),
                )
            }
        } else {
            rows.filter { it.albumTitle != null }.groupBy { it.albumId ?: it.albumTitle!! }.map { (key, list) ->
                val first = list.first()
                val artist = app.resona.core.model.Artist(
                    app.resona.core.model.ArtistId(first.artistId ?: first.artistName.orEmpty()), first.artistName ?: "Unknown artist",
                )
                CollectionItem(
                    key = key, title = first.albumTitle!!,
                    subtitle = listOfNotNull(first.artistName, first.albumYear?.toString()).joinToString(" · "),
                    artworkId = list.firstNotNullOfOrNull { it.coverArtId }, year = first.albumYear,
                    addedAt = list.maxOf { it.addedAtEpochMs ?: 0L }, songs = list.size,
                    album = app.resona.core.model.Album(app.resona.core.model.AlbumId(key), first.albumTitle!!, artist, first.albumYear),
                    artist = artist,
                )
            }
        }
    }
    val sorted = remember(items, sort) {
        val byTitle = compareBy<CollectionItem, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
        when (sort) {
            CollectionSort.Recent -> items.sortedWith(compareByDescending<CollectionItem> { it.addedAt }.then(byTitle))
            CollectionSort.TitleAz -> items.sortedWith(byTitle)
            CollectionSort.Artist -> items.sortedWith(compareBy<CollectionItem, String>(String.CASE_INSENSITIVE_ORDER) { it.artist.name }.then(byTitle))
            CollectionSort.Year -> items.sortedWith(compareByDescending<CollectionItem> { it.year ?: 0 }.then(byTitle))
            CollectionSort.MostSongs -> items.sortedWith(compareByDescending<CollectionItem> { it.songs }.then(byTitle))
        }
    }
    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    DetailBackBar(onClose, title = stringResource(if (kind == "artists") R.string.search_artists else R.string.albums))
                }
                Box {
                    var open by remember { mutableStateOf(false) }
                    TextButton(onClick = { open = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(sort.label), Modifier.padding(start = 8.dp))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        options.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(stringResource(option.label)) },
                                leadingIcon = {
                                    if (option == sort) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    else Spacer(Modifier.size(24.dp))
                                },
                                onClick = { open = false; sort = option; settings.setSongSort("grid-$kind", option.name) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(148.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(sorted.size, key = { sorted[it].key }) { i ->
                    val item = sorted[i]
                    val circle = item.album == null
                    TvCard(
                        title = item.title,
                        subtitle = item.subtitle ?: androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, item.songs, item.songs),
                        artworkUrl = resolve(item.artworkId),
                        onClick = { item.album?.let(onOpenAlbum) ?: onOpenArtist(item.artist) },
                        circle = circle,
                        live = if (item.album != null) app.resona.ui.isLiveAlbum(item.key, item.title, item.artist.name) else app.resona.ui.isLiveArtist(item.title),
                    )
                }
            }
        }
    }
}

/**
 * The full song list with multi-select. Long-press a row to start selecting; a bottom bar then
 * offers Play, Add to playlist and Download for the whole selection.
 */
@Composable
private fun AllSongsScreen(
    rows: List<LibraryTrackRow>,
    onClose: () -> Unit,
    onPlay: (List<LibraryTrackRow>, Int) -> Unit,
    onAddToPlaylist: ((List<LibraryTrackRow>) -> Unit)?,
    onDownload: ((List<LibraryTrackRow>) -> Unit)?,
    onOpenArtist: ((String) -> Unit)? = null,
) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val selected = remember { mutableStateListOf<String>() }
    var selectMode by remember { mutableStateOf(false) }
    val selecting by remember { derivedStateOf { selectMode || selected.isNotEmpty() } }

    fun toggle(id: String) {
        if (!selected.remove(id)) selected.add(id)
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }
    fun clearSelection() { selected.clear(); selectMode = false }

    BackHandler(enabled = selecting) { clearSelection() }

    var sort by rememberSongSort("library")
    @Suppress("NAME_SHADOWING")
    val rows = remember(rows, sort) { rows.sortedSongs(sort) }

    if (rememberIsTelevision()) {
        val chosen = rows.filter { it.recordingId in selected }
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TvTwoPane(
                left = {
                    TvDetailIdentity(
                        onClose = { if (selecting) clearSelection() else onClose() },
                        title = stringResource(R.string.all_songs),
                        summary = if (selecting) stringResource(R.string.selection_count, selected.size)
                        else androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, rows.size, rows.size),
                        playable = rows.isNotEmpty(),
                        onPlay = { if (selecting && chosen.isNotEmpty()) { onPlay(chosen, 0); clearSelection() } else onPlay(rows, 0) },
                        onShuffle = { onPlay(rows.shuffled(), 0) },
                        extra = {
                            Spacer(Modifier.height(18.dp))
                            SongSortButton(sort, { sort = it }, R.string.sort_title_az, labelled = true)
                            if (rows.isEmpty() || (onAddToPlaylist == null && onDownload == null)) return@TvDetailIdentity
                            Spacer(Modifier.height(10.dp))
                            if (!selecting) {
                                app.resona.core.designsystem.ResonaPillButton(
                                    stringResource(R.string.bulk_select), Icons.Default.Checklist, { selectMode = true },
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            } else {
                                val allSelected = selected.size == rows.size
                                Column(Modifier.padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    app.resona.core.designsystem.ResonaPillButton(
                                        stringResource(if (allSelected) R.string.unselect_all else R.string.select_all),
                                        Icons.Default.Checklist,
                                        {
                                            if (allSelected) selected.clear()
                                            else rows.forEach { if (it.recordingId !in selected) selected.add(it.recordingId) }
                                        },
                                    )
                                    if (onAddToPlaylist != null) app.resona.core.designsystem.ResonaPillButton(
                                        stringResource(R.string.selection_add_to_playlist), Icons.AutoMirrored.Filled.PlaylistAdd,
                                        { onAddToPlaylist(chosen) }, enabled = chosen.isNotEmpty(),
                                    )
                                    if (onDownload != null) app.resona.core.designsystem.ResonaPillButton(
                                        stringResource(R.string.selection_download), Icons.Default.Download,
                                        { onDownload(chosen); clearSelection() }, enabled = chosen.isNotEmpty(),
                                    )
                                }
                            }
                        },
                    )
                },
            ) {
                if (rows.isEmpty()) {
                    Text(stringResource(R.string.list_empty), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        itemsIndexed(rows, key = { _, r -> r.recordingId }) { index, row ->
                            val checked = row.recordingId in selected
                            MediaListRow(
                                title = row.title,
                                subtitle = row.artistName ?: stringResource(R.string.unknown_artist),
                                artworkUrl = LocalArtworkResolver.current(row.coverArtId),
                                artworkSeed = row.title,
                                mediaId = if (selecting) null else row.recordingId,
                                highlighted = checked,
                                onClick = { if (selecting) toggle(row.recordingId) else onPlay(rows, index) },
                                onLongPress = { toggle(row.recordingId) },
                                leading = if (selecting) {
                                    {
                                        androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = null)
                                        Spacer(Modifier.width(6.dp))
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        return
    }

    androidx.compose.material3.Surface(Modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selecting) {
                    IconButton(onClick = { clearSelection() }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                    Text(
                        stringResource(R.string.selection_count, selected.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    val allSelected = selected.size == rows.size && rows.isNotEmpty()
                    TextButton(onClick = {
                        if (allSelected) selected.clear()
                        else rows.forEach { if (it.recordingId !in selected) selected.add(it.recordingId) }
                    }) {
                        Text(stringResource(if (allSelected) R.string.unselect_all else R.string.select_all))
                    }
                } else {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
                    }
                    Text(
                        stringResource(R.string.all_songs),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    if (rows.isNotEmpty()) SongSortButton(sort, { sort = it }, R.string.sort_title_az)
                    if (rows.isNotEmpty() && (onAddToPlaylist != null || onDownload != null)) {
                        IconButton(onClick = {
                            selectMode = true
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        }) {
                            Icon(Icons.Default.Checklist, contentDescription = stringResource(R.string.select_all))
                        }
                    }
                }
            }

            if (rows.isEmpty()) {
                Text(
                    stringResource(R.string.list_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            } else {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp)) {
                    itemsIndexed(rows, key = { _, r -> r.recordingId }) { index, row ->
                        val checked = row.recordingId in selected
                        Row(
                            Modifier.fillMaxWidth()
                                .background(
                                    if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else androidx.compose.ui.graphics.Color.Transparent,
                                )
                                .combinedClickable(
                                    onClick = { if (selecting) toggle(row.recordingId) else onPlay(rows, index) },
                                    onLongClick = {
                                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                        toggle(row.recordingId)
                                    },
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (selecting) {
                                androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = { toggle(row.recordingId) })
                                Spacer(Modifier.width(6.dp))
                            }
                            Artwork(row.title, Modifier.size(52.dp), url = LocalArtworkResolver.current(row.coverArtId))
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(row.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    row.artistName ?: "Unknown artist",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!selecting) TrackPlayToggle(row.recordingId, contentDescription = "Play ${row.title}")
                        }
                    }
                }
            }

            AnimatedVisibility(visible = selecting) {
                val chosen = rows.filter { it.recordingId in selected }
                androidx.compose.material3.Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { onPlay(chosen, 0); clearSelection() }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text(stringResource(R.string.selection_play), Modifier.padding(start = 4.dp))
                        }
                        if (onAddToPlaylist != null) {
                            TextButton(onClick = { onAddToPlaylist(chosen) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null)
                                Text(stringResource(R.string.selection_add_to_playlist), Modifier.padding(start = 4.dp), maxLines = 1)
                            }
                        }
                        if (onDownload != null) {
                            TextButton(onClick = { onDownload(chosen); clearSelection() }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Text(stringResource(R.string.selection_download), Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsScreen(
    downloadsFlow: kotlinx.coroutines.flow.Flow<List<app.resona.core.data.DownloadEntity>>,
    onCancel: (app.resona.core.data.DownloadEntity) -> Unit,
    onClose: () -> Unit,
) {
    val downloads by downloadsFlow.collectAsState(initial = emptyList())
    val isTv = rememberIsTelevision()
    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (isTv) {
            TvTwoPane(
                left = {
                    IconButton(onClick = onClose, modifier = Modifier.offset(x = (-12).dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
                    }
                    Spacer(Modifier.height(8.dp))
                    TvTitle(
                        stringResource(R.string.settings_downloads),
                        downloads.count { it.state == "Completed" }.let { androidx.compose.ui.res.pluralStringResource(R.plurals.song_count, it, it) },
                    )
                },
            ) { DownloadList(downloads, onCancel) }
            return@Surface
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(20.dp)) {
            DetailBackBar(onClose)
                Text(stringResource(R.string.settings_downloads), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            DownloadList(downloads, onCancel)
        }
    }
}

@Composable
private fun DownloadList(
    downloads: List<app.resona.core.data.DownloadEntity>,
    onCancel: (app.resona.core.data.DownloadEntity) -> Unit,
) {
    if (downloads.isEmpty()) {
        Text(stringResource(R.string.downloads_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(downloads, key = { it.id }) { d ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(d.remoteId, maxLines = 1, fontWeight = FontWeight.Medium)
                        Text(
                            d.state + (d.totalBytes?.let { " · ${it / 1024} KB" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        if (d.state == "Completed") Icons.Default.DownloadDone else Icons.Default.Download,
                        contentDescription = d.state,
                    )
                    if (d.state != "Completed") {
                        TextButton(onClick = { onCancel(d) }) { Text(stringResource(R.string.downloads_remove)) }
                    }
                }
            }
        }
    }
}

/** TV: the settings section currently shown; null shows every section (phones). */
private val LocalSettingsFilter = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** A titled group of settings rows: grouped inset list with icon tiles (shared phone/TV look). */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    // TV shows one section at a time, picked from the category list.
    LocalSettingsFilter.current?.let { if (it != title) return }
    app.resona.core.designsystem.ResonaListGroup(header = title, content = content)
}

/** One settings row: icon tile, title, optional supporting line, value/chevron or trailing control. */
@Composable
private fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    tile: app.resona.core.designsystem.ResonaTile = app.resona.core.designsystem.ResonaTile.Gray,
    value: String? = null,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    app.resona.core.designsystem.ResonaListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        tile = tile,
        value = value,
        onClick = onClick,
        destructive = destructive,
        trailing = trailing,
    )
}

@Composable
private fun SettingsSwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tile: app.resona.core.designsystem.ResonaTile = app.resona.core.designsystem.ResonaTile.Gray,
) {
    // The whole row toggles; the switch only shows the state, so the remote has one stop per row.
    SettingsRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        tile = tile,
        onClick = { onCheckedChange(!checked) },
        trailing = { ResonaSwitch(checked = checked, onCheckedChange = null) },
    )
}

private val app.resona.playback.StreamQuality.label: Int
    get() = when (this) {
        app.resona.playback.StreamQuality.Auto -> R.string.settings_quality_auto
        app.resona.playback.StreamQuality.Original -> R.string.settings_quality_original
        app.resona.playback.StreamQuality.DataSaver -> R.string.settings_quality_saver
    }

private val app.resona.playback.StreamQuality.help: Int
    get() = when (this) {
        app.resona.playback.StreamQuality.Auto -> R.string.settings_quality_auto_help
        app.resona.playback.StreamQuality.Original -> R.string.settings_quality_original_help
        app.resona.playback.StreamQuality.DataSaver -> R.string.settings_quality_saver_help
    }

@Composable
private fun SettingsScreen(
    dependencies: ResonaDependencies,
    provider: MusicProvider,
    account: AccountRecord,
    blockedSyncCount: Int,
    onOpenHistory: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenEqualizer: () -> Unit,
    offlineMode: Boolean,
    onOfflineModeChanged: (Boolean) -> Unit,
    backupStatus: String?,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onSignOut: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val appContext = androidx.compose.ui.platform.LocalContext.current
    var status by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var historyEnabled by remember { mutableStateOf(dependencies.appSettings.historyEnabled) }
    var wifiOnly by remember { mutableStateOf(dependencies.appSettings.wifiOnlyTransfers) }
    var artistImages by remember { mutableStateOf(dependencies.appSettings.artistImagesOnline) }
    var normalizeVolume by remember { mutableStateOf(dependencies.appSettings.normalizeVolume) }
    var audioFade by remember { mutableStateOf(dependencies.appSettings.audioFadeSeconds) }
    var preloadUpcoming by remember { mutableStateOf(dependencies.appSettings.preloadUpcoming) }
    var lightVideo by remember { mutableStateOf(dependencies.appSettings.lightVideoStreams) }
    var streamQuality by remember { mutableStateOf(dependencies.appSettings.streamQuality) }
    var showQuality by remember { mutableStateOf(false) }
    var autoUpdate by remember { mutableStateOf(dependencies.appSettings.autoUpdate) }
    var checkUpdates by remember { mutableStateOf(dependencies.appSettings.checkForUpdates) }
    val updater = dependencies.appUpdater
    val updateState by updater.state.collectAsState()
    var showSpeedSheet by remember { mutableStateOf(false) }
    val controller = rememberMediaController()
    var onlineLyrics by remember { mutableStateOf(dependencies.appSettings.onlineLyrics) }
    var showEraseConfirm by remember { mutableStateOf(false) }
    val syncingText = stringResource(R.string.settings_syncing)
    val syncedFmt = stringResource(R.string.settings_synced)
    val syncFailedFmt = stringResource(R.string.settings_sync_failed)
    val syncRunningText = stringResource(R.string.settings_sync_running)
    val privacyUrl = stringResource(R.string.privacy_policy_url)
    val licencesUrl = stringResource(R.string.open_source_licences_url)
    val serverClient = (provider as? app.resona.provider.ResonaServerProvider)?.client
    val isServerAdmin = rememberIsServerAdmin(provider)
    var showManageLibrary by remember { mutableStateOf(false) }
    var showSignInTv by remember { mutableStateOf(false) }
    if (showSignInTv) {
        val paired by androidx.compose.runtime.produceState<Result<app.resona.pairing.PairedAccount?>?>(null) {
            value = Result.success(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dependencies.accountManager.exportForPairing() })
        }
        paired?.let { app.resona.pairing.SignInTvScreen(account = it.getOrNull(), initial = null, onClose = { showSignInTv = false }) }
    }
    if (showManageLibrary && serverClient != null) {
        app.resona.admin.ManageLibraryScreen(
            client = serverClient,
            onClose = { showManageLibrary = false },
            onLibraryChanged = { scope.launch { runCatching { dependencies.syncEngine.sync(provider) } } },
        )
    }

    fun open(url: String) = runCatching {
        appContext.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
        )
    }

    val downloads by dependencies.libraryRepository.downloads().collectAsState(initial = emptyList())
    val downloadBytes = remember(downloads) {
        downloads.filter { it.state == "Completed" }.sumOf { (it.totalBytes ?: it.bytesDownloaded).coerceAtLeast(0) }
    }
    val cacheBytes = remember(appContext) {
        runCatching {
            java.io.File(appContext.filesDir, "resona-downloads").walkTopDown().sumOf { it.length() }
        }.getOrDefault(0L)
    }
    val totalStorage = downloadBytes + cacheBytes
    val isTv = rememberIsTelevision()

    val body: @Composable ColumnScope.() -> Unit = {
        if (!isTv) {
            Text(
                stringResource(R.string.tab_settings),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
        }

        if (blockedSyncCount > 0) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.errorContainer).padding(14.dp),
            ) {
                Text(
                    stringResource(R.string.settings_blocked_title, blockedSyncCount),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    stringResource(R.string.settings_blocked_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                TextButton(onClick = { scope.launch { dependencies.libraryRepository.discardBlockedSync() } }) {
                    Text(stringResource(R.string.settings_blocked_discard))
                }
            }
        }

        SettingsSection(stringResource(R.string.settings_group_account)) {
            SettingsRow(
                icon = Icons.Default.Person,
                tile = app.resona.core.designsystem.ResonaTile.Blue,
                title = account.username,
                subtitle = account.baseUrl,
            )
            if (!isTv && account.providerId != "localfolder") {
                SettingsRow(
                    icon = Icons.Default.Tv,
                    tile = app.resona.core.designsystem.ResonaTile.Teal,
                    title = stringResource(R.string.pair_phone_title),
                    subtitle = stringResource(R.string.pair_phone_help),
                    onClick = { showSignInTv = true },
                )
            }
            SettingsRow(
                icon = Icons.Default.Logout,
                tile = app.resona.core.designsystem.ResonaTile.Gray,
                title = stringResource(R.string.settings_sign_out),
                onClick = onSignOut,
            )
        }

        SettingsSection(stringResource(R.string.settings_group_library)) {
            if (isServerAdmin && serverClient != null) {
                SettingsRow(
                    icon = Icons.Default.LibraryAdd,
                    tile = app.resona.core.designsystem.ResonaTile.Orange,
                    title = stringResource(R.string.admin_manage_library),
                    subtitle = stringResource(R.string.admin_manage_library_help),
                    onClick = { showManageLibrary = true },
                )
            }
            SettingsRow(
                icon = Icons.Default.Sync,
                tile = app.resona.core.designsystem.ResonaTile.Teal,
                title = stringResource(R.string.settings_sync_now),
                subtitle = status,
                onClick = {
                    if (!dependencies.appSettings.transfersAllowed(appContext) || syncing) return@SettingsRow
                    syncing = true
                    status = syncingText
                    scope.launch {
                        status = when (val outcome = dependencies.syncEngine.sync(provider)) {
                            is SyncOutcome.Succeeded -> syncedFmt.format(outcome.sourcesSeen)
                            is SyncOutcome.Failed -> syncFailedFmt.format(outcome.reason.toString())
                            is SyncOutcome.LocalFailure -> syncFailedFmt.format(outcome.message)
                            SyncOutcome.AlreadyRunning -> syncRunningText
                        }
                        syncing = false
                    }
                },
                trailing = if (syncing) {
                    { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }
                } else {
                    null
                },
            )
            SettingsRow(
                icon = Icons.Default.History,
                tile = app.resona.core.designsystem.ResonaTile.Blue,
                title = stringResource(R.string.settings_history),
                onClick = onOpenHistory,
            )
            SettingsRow(
                icon = Icons.Default.Insights,
                tile = app.resona.core.designsystem.ResonaTile.Purple,
                title = stringResource(R.string.settings_listening_stats),
                subtitle = stringResource(R.string.settings_listening_stats_help),
                onClick = onOpenStats,
            )
            SettingsRow(
                icon = Icons.Default.Download,
                tile = app.resona.core.designsystem.ResonaTile.Green,
                title = stringResource(R.string.settings_downloads),
                subtitle = if (totalStorage > 0) {
                    stringResource(
                        R.string.storage_usage,
                        android.text.format.Formatter.formatShortFileSize(appContext, totalStorage),
                    )
                } else {
                    null
                },
                onClick = onOpenDownloads,
            )
        }

        SettingsSection(stringResource(R.string.settings_group_playback)) {
            SettingsSwitchRow(
                icon = Icons.Default.CloudOff,
                tile = app.resona.core.designsystem.ResonaTile.Gray,
                title = stringResource(R.string.settings_offline_mode),
                subtitle = stringResource(R.string.settings_offline_mode_help),
                checked = offlineMode,
                onCheckedChange = onOfflineModeChanged,
            )
            SettingsSwitchRow(
                icon = Icons.Default.Wifi,
                tile = app.resona.core.designsystem.ResonaTile.Blue,
                title = stringResource(R.string.wifi_only_transfers),
                subtitle = stringResource(R.string.wifi_only_transfers_help),
                checked = wifiOnly,
                onCheckedChange = {
                    wifiOnly = it
                    dependencies.appSettings.wifiOnlyTransfers = it
                },
            )
            SettingsRow(
                icon = Icons.Default.Tune,
                tile = app.resona.core.designsystem.ResonaTile.Orange,
                title = stringResource(R.string.settings_equalizer),
                subtitle = stringResource(R.string.settings_equalizer_sub),
                onClick = onOpenEqualizer,
            )
            SettingsRow(
                icon = Icons.Default.Speed,
                tile = app.resona.core.designsystem.ResonaTile.Teal,
                title = stringResource(R.string.settings_playback_speed),
                value = "%.2f×".format(dependencies.appSettings.playbackSpeed),
                onClick = { showSpeedSheet = true },
            )
            SettingsSwitchRow(
                icon = Icons.Default.Bolt,
                tile = app.resona.core.designsystem.ResonaTile.Purple,
                title = stringResource(R.string.settings_preload),
                subtitle = stringResource(R.string.settings_preload_sub),
                checked = preloadUpcoming,
                onCheckedChange = {
                    preloadUpcoming = it
                    dependencies.appSettings.preloadUpcoming = it
                },
            )
            SettingsRow(
                icon = Icons.Default.NetworkCheck,
                tile = app.resona.core.designsystem.ResonaTile.Green,
                title = stringResource(R.string.settings_quality),
                subtitle = stringResource(R.string.settings_quality_sub),
                value = stringResource(streamQuality.label),
                onClick = { showQuality = true },
            )
            SettingsSwitchRow(
                icon = Icons.Default.Movie,
                tile = app.resona.core.designsystem.ResonaTile.Teal,
                title = stringResource(R.string.settings_light_video),
                subtitle = stringResource(R.string.settings_light_video_sub),
                checked = lightVideo,
                onCheckedChange = {
                    lightVideo = it
                    app.resona.playback.StreamChoice.setLightVideo(dependencies.appSettings, it)
                },
            )
            SettingsSwitchRow(
                icon = Icons.Default.VolumeUp,
                tile = app.resona.core.designsystem.ResonaTile.Pink,
                title = stringResource(R.string.settings_normalize_volume),
                subtitle = stringResource(R.string.settings_normalize_volume_sub),
                checked = normalizeVolume,
                onCheckedChange = {
                    normalizeVolume = it
                    dependencies.appSettings.normalizeVolume = it
                },
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(if (isTv) 18.dp else 0.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = if (isTv) 18.dp else 12.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    app.resona.core.designsystem.ResonaIconTile(
                        Icons.Default.GraphicEq,
                        app.resona.core.designsystem.ResonaTile.Green,
                        size = if (isTv) 40.dp else 30.dp,
                    )
                    Column(Modifier.weight(1f).padding(horizontal = if (isTv) 18.dp else 12.dp)) {
                        Text(stringResource(R.string.settings_audio_fade), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.settings_audio_fade_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (audioFade == 0) stringResource(R.string.settings_audio_fade_off)
                        else stringResource(R.string.settings_audio_fade_value, audioFade),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                androidx.compose.material3.Slider(
                    value = audioFade.toFloat(),
                    onValueChange = { audioFade = it.toInt() },
                    onValueChangeFinished = { dependencies.appSettings.audioFadeSeconds = audioFade },
                    valueRange = 0f..12f,
                    steps = 11,
                )
            }
        }
        if (showSpeedSheet) {
            app.resona.audio.PlaybackSpeedSheet(
                initialSpeed = dependencies.appSettings.playbackSpeed,
                onSpeedChange = {
                    dependencies.appSettings.playbackSpeed = it
                    controller?.setPlaybackParameters(androidx.media3.common.PlaybackParameters(it))
                },
                onDismiss = { showSpeedSheet = false },
            )
        }

        SettingsSection(stringResource(R.string.settings_group_privacy)) {
            SettingsSwitchRow(
                icon = Icons.Default.History,
                tile = app.resona.core.designsystem.ResonaTile.Blue,
                title = stringResource(R.string.settings_record_history),
                checked = historyEnabled,
                onCheckedChange = {
                    historyEnabled = it
                    dependencies.appSettings.historyEnabled = it
                },
            )
            SettingsSwitchRow(
                icon = Icons.Default.Person,
                tile = app.resona.core.designsystem.ResonaTile.Purple,
                title = stringResource(R.string.settings_artist_images),
                subtitle = stringResource(R.string.settings_artist_images_help),
                checked = artistImages,
                onCheckedChange = {
                    artistImages = it
                    dependencies.appSettings.artistImagesOnline = it
                },
            )
            SettingsSwitchRow(
                icon = Icons.Default.Language,
                tile = app.resona.core.designsystem.ResonaTile.Teal,
                title = stringResource(R.string.settings_online_lyrics),
                subtitle = stringResource(R.string.settings_online_lyrics_help),
                checked = onlineLyrics,
                onCheckedChange = {
                    onlineLyrics = it
                    dependencies.appSettings.onlineLyrics = it
                },
            )
            SettingsRow(
                icon = Icons.Default.Delete,
                tile = app.resona.core.designsystem.ResonaTile.Red,
                title = stringResource(R.string.settings_clear_history),
                onClick = { scope.launch { dependencies.libraryRepository.clearHistory() } },
            )
            SettingsRow(
                icon = Icons.Default.Shield,
                tile = app.resona.core.designsystem.ResonaTile.Green,
                title = stringResource(R.string.privacy_policy),
                subtitle = stringResource(R.string.settings_privacy),
                onClick = { open(privacyUrl) },
            )
            SettingsRow(
                icon = Icons.Default.Info,
                tile = app.resona.core.designsystem.ResonaTile.Gray,
                title = stringResource(R.string.open_source_licences),
                onClick = { open(licencesUrl) },
            )
        }

        SettingsSection(stringResource(R.string.settings_group_data)) {
            SettingsRow(
                icon = Icons.Default.Upload,
                tile = app.resona.core.designsystem.ResonaTile.Blue,
                title = stringResource(R.string.settings_backup_export),
                subtitle = backupStatus,
                onClick = onExportBackup,
            )
            SettingsRow(
                icon = Icons.Default.Download,
                tile = app.resona.core.designsystem.ResonaTile.Green,
                title = stringResource(R.string.settings_backup_import),
                onClick = onImportBackup,
            )
            SettingsRow(
                icon = Icons.Default.DeleteForever,
                title = stringResource(R.string.erase_all_data),
                subtitle = stringResource(R.string.erase_all_confirm),
                destructive = true,
                onClick = { showEraseConfirm = true },
            )
        }

        SettingsSection(stringResource(R.string.settings_group_updates)) {
            val status = app.resona.update.updateStatusText(updateState)
            SettingsRow(
                icon = Icons.Default.SystemUpdate,
                tile = app.resona.core.designsystem.ResonaTile.Blue,
                title = stringResource(R.string.version),
                subtitle = if (updater.enabled) status ?: stringResource(R.string.update_tap_to_check) else stringResource(R.string.update_debug_build),
                value = app.resona.BuildConfig.VERSION_NAME,
                onClick = if (!updater.enabled) null else ({
                    when (val s = updateState) {
                        is app.resona.update.UpdateState.Available -> updater.update(s.release)
                        is app.resona.update.UpdateState.Ready -> updater.install(s.release)
                        is app.resona.update.UpdateState.Failed ->
                            if (s.problem == app.resona.update.UpdateProblem.OtherSignature && s.release != null) open(s.release.pageUrl) else updater.check(manual = true)
                        else -> updater.check(manual = true)
                    }
                }),
            )
            if (updater.enabled) {
                SettingsSwitchRow(
                    icon = Icons.Default.Autorenew,
                    tile = app.resona.core.designsystem.ResonaTile.Green,
                    title = stringResource(R.string.update_auto),
                    subtitle = stringResource(R.string.update_auto_sub),
                    checked = autoUpdate,
                    onCheckedChange = {
                        autoUpdate = it
                        dependencies.appSettings.autoUpdate = it
                        if (it) {
                            checkUpdates = true
                            dependencies.appSettings.checkForUpdates = true
                            if (updater.needsPermission()) updater.askToAllowInstalls() else updater.check(manual = true)
                        }
                    },
                )
                SettingsSwitchRow(
                    icon = Icons.Default.Notifications,
                    tile = app.resona.core.designsystem.ResonaTile.Orange,
                    title = stringResource(R.string.update_check_setting),
                    subtitle = stringResource(R.string.update_check_setting_sub),
                    checked = checkUpdates,
                    onCheckedChange = {
                        checkUpdates = it
                        dependencies.appSettings.checkForUpdates = it
                        if (!it) {
                            autoUpdate = false
                            dependencies.appSettings.autoUpdate = false
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showQuality) {
        AlertDialog(
            onDismissRequest = { showQuality = false },
            title = { Text(stringResource(R.string.settings_quality)) },
            text = {
                Column {
                    app.resona.playback.StreamQuality.entries.forEach { option ->
                        val pick = {
                            streamQuality = option
                            app.resona.playback.StreamChoice.setQuality(dependencies.appSettings, option)
                            showQuality = false
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = pick).padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            androidx.compose.material3.RadioButton(selected = option == streamQuality, onClick = null)
                            Column {
                                Text(stringResource(option.label), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(option.help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQuality = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (isTv) {
        // TV: categories on the left (moving focus over one shows it, like Android TV Settings),
        // the chosen section on the right.
        val groups = listOf(
            Triple(Icons.Default.Person, app.resona.core.designsystem.ResonaTile.Blue, stringResource(R.string.settings_group_account)),
            Triple(Icons.Default.LibraryMusic, app.resona.core.designsystem.ResonaTile.Orange, stringResource(R.string.settings_group_library)),
            Triple(Icons.Default.Tune, app.resona.core.designsystem.ResonaTile.Green, stringResource(R.string.settings_group_playback)),
            Triple(Icons.Default.Lock, app.resona.core.designsystem.ResonaTile.Purple, stringResource(R.string.settings_group_privacy)),
            Triple(Icons.Default.Storage, app.resona.core.designsystem.ResonaTile.Gray, stringResource(R.string.settings_group_data)),
            Triple(Icons.Default.SystemUpdate, app.resona.core.designsystem.ResonaTile.Teal, stringResource(R.string.settings_group_updates)),
        )
        var selectedGroup by rememberSaveable { mutableStateOf(0) }
        var confirmExit by remember { mutableStateOf(false) }
        val activity = androidx.activity.compose.LocalActivity.current
        if (confirmExit) {
            app.resona.tv.TvExitDialog(
                onConfirm = {
                    controller?.stop()
                    activity?.finishAndRemoveTask()
                },
                onDismiss = { confirmExit = false },
            )
        }
        Row(Modifier.fillMaxSize()) {
            // Scrolls so Exit, the last row, is reachable on a 540dp-high screen; the inset keeps the
            // focused row's lift from being clipped.
            Column(
                Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                app.resona.tv.TvPageTitle(stringResource(R.string.tab_settings), Modifier.padding(bottom = 10.dp))
                groups.forEachIndexed { index, (icon, tile, label) ->
                    // Moving focus over a category shows it, like Android TV / Apple TV settings.
                    app.resona.tv.TvSideItem(
                        icon = icon,
                        tile = tile,
                        label = label,
                        selected = index == selectedGroup,
                        onFocused = { selectedGroup = index },
                        onClick = { selectedGroup = index },
                    )
                }
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(8.dp))
                app.resona.tv.TvSideItem(
                    icon = Icons.Default.PowerSettingsNew,
                    tile = app.resona.core.designsystem.ResonaTile.Red,
                    label = stringResource(R.string.tv_exit_app),
                    destructive = true,
                    showChevron = false,
                    onClick = { confirmExit = true },
                )
            }
            Spacer(Modifier.width(40.dp))
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 62.dp, bottom = 24.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                androidx.compose.runtime.CompositionLocalProvider(LocalSettingsFilter provides groups[selectedGroup].third) {
                    body()
                }
            }
        }
    } else {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            content = body,
        )
    }

    if (showEraseConfirm) {
        AlertDialog(
            onDismissRequest = { showEraseConfirm = false },
            title = { Text(stringResource(R.string.erase_all_data)) },
            text = { Text(stringResource(R.string.erase_all_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showEraseConfirm = false
                    scope.launch {
                        app.resona.core.player.download.ResonaDownloads.eraseAll(appContext)
                        dependencies.libraryRepository.clearAllLocalData()
                        dependencies.appSettings.clear()
                        onSignOut()
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showEraseConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

/**
 * A small play/pause control + progress ring for one track, driven by [LocalRowPlayback]. Shows the
 * ▶ affordance for any other track, a ⏸ for the one that is playing, ▶ for the one that is paused,
 * and a thin arc of progress around it while it is current.
 */
@Composable
private fun TrackPlayToggle(mediaId: String, contentDescription: String) {
    val pb = LocalRowPlayback.current
    val isCurrent = mediaId == pb.currentMediaId
    val playing = isCurrent && pb.isPlaying
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        if (isCurrent) {
            androidx.compose.foundation.Canvas(Modifier.size(36.dp)) {
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * pb.progress.coerceIn(0f, 1f),
                    useCenter = false,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()),
                )
            }
        }
        IconButton(onClick = { pb.onToggle(mediaId) }, modifier = Modifier.size(40.dp)) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = contentDescription,
                tint = if (isCurrent) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    onPlay: (Track) -> Unit,
    onOpenAlbum: ((app.resona.core.model.Album) -> Unit)? = null,
    onOpenArtist: ((app.resona.core.model.Artist) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val album = track.album
    val mediaId = track.recordingId.value
    val isCurrent = mediaId == LocalRowPlayback.current.currentMediaId

    val content: @Composable () -> Unit = {
        // TV: white focus with dark text and a small lift, as on every TV control.
        val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val focused = app.resona.core.designsystem.rememberFocusState(interaction)
        val tv = app.resona.core.designsystem.LocalResonaTv.current
        // Rows fill the list width, so a scale lift would be clipped at its edge: colour + shadow only.
        val scale = 1f
        val shape = RoundedCornerShape(if (tv) 14.dp else 10.dp)
        Row(
            modifier = Modifier.fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(if (focused) Modifier.shadow(12.dp, shape) else Modifier)
                .clip(shape)
                .background(
                    when {
                        focused -> Color.White
                        isCurrent -> MaterialTheme.colorScheme.surfaceContainerHigh
                        else -> MaterialTheme.colorScheme.background
                    },
                )
                .then(
                    if (onLongPress != null) {
                        Modifier.combinedClickable(
                            interactionSource = interaction,
                            indication = if (tv) null else androidx.compose.material3.ripple(),
                            onLongClick = onLongPress,
                            onClick = { onPlay(track) },
                        )
                    } else {
                        Modifier.clickable(
                            interactionSource = interaction,
                            indication = if (tv) null else androidx.compose.material3.ripple(),
                        ) { onPlay(track) }
                    },
                )
                .padding(horizontal = if (tv) 12.dp else 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track.title, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)), url = track.artworkUrl)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = when {
                        focused -> Color(0xFF0D0F0E)
                        isCurrent -> MaterialTheme.colorScheme.primary
                        else -> LocalContentColor.current
                    },
                )
                Text(
                    track.artist.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) Color(0xFF4A524E) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onOpenArtist != null || (onOpenAlbum != null && album != null) || onAddToPlaylist != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.track_more_actions, track.title),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (onAddToPlaylist != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.playlist_add_to)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                                onClick = { menuOpen = false; onAddToPlaylist() },
                            )
                        }
                        if (onOpenArtist != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.open_artist_named, track.artist.name)) },
                                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                onClick = { menuOpen = false; onOpenArtist(track.artist) },
                            )
                        }
                        if (onOpenAlbum != null && album != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.open_album_named, album.title)) },
                                leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                                onClick = { menuOpen = false; onOpenAlbum(album) },
                            )
                        }
                    }
                }
            }
            TrackPlayToggle(mediaId, contentDescription = "Play ${track.title}")
        }
    }

    if (onAddToPlaylist != null) {
        app.resona.ui.SwipeActionRow(onAdd = onAddToPlaylist, content = content)
    } else {
        content()
    }
}

data class NowPlaying(
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    /** Container-level mime of the playing track (e.g. `video/mp4`); null when unknown. */
    val mimeType: String? = null,
)

@Composable
private fun MiniPlayer(
    nowPlaying: NowPlaying,
    playing: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    // Inset 12 dp with 8 dp inside, so the cover lines up with the 20 dp page margin above it; the
    // progress line runs inside the card's bottom edge rather than across the whole screen.
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(12.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = stringResource(R.string.now_playing_title)) { onOpen() },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(nowPlaying.title, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), url = nowPlaying.artworkUrl)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(nowPlaying.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyLarge)
                Text(
                    nowPlaying.artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onPrevious) {
                Icon(Icons.Default.SkipPrevious, contentDescription = stringResource(R.string.action_previous))
            }
            IconButton(onClick = onToggle) {
                Icon(
                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (playing) stringResource(R.string.action_pause) else stringResource(R.string.action_play),
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Default.SkipNext, contentDescription = stringResource(R.string.action_next))
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).height(3.dp)
                .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.12f)),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary))
        }
    }
}

/**
 * TV focus layer for pages stacked on top of each other. A covered layer refuses D-pad focus; a
 * layer that becomes the top one takes focus (back to the item focused there before, if any), so
 * the remote never steers through pages the viewer cannot see. No-op on phones.
 */
@Composable
private fun TvLayer(
    active: Boolean,
    covered: Boolean,
    takeFocusOnShow: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!rememberIsTelevision()) {
        content()
        return
    }
    if (!active) return
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    var shownOnce by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (!covered && (shownOnce || takeFocusOnShow)) runCatching { requester.requestFocus() }
        shownOnce = true
    }
    Box(
        Modifier.fillMaxSize()
            .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
            .focusGroup(),
    ) {
        Box(Modifier.fillMaxSize().focusRequester(requester).focusRestorer()) { content() }
    }
}

/** True when the OS animation scale is 0 ("Remove animations" / Reduce motion). */
@Composable
private fun rememberReduceMotion(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember {
        runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

private fun recordHistory(
    dependencies: ResonaDependencies,
    scope: kotlinx.coroutines.CoroutineScope,
    recordingId: String,
    playedMs: Long,
    completed: Boolean,
) {
    if (!dependencies.appSettings.historyEnabled) return
    scope.launch {
        runCatching {
            dependencies.libraryRepository.recordPlayback(
                recordingId = recordingId,
                playedMs = playedMs.coerceAtLeast(0),
                completed = completed,
                atEpochMs = System.currentTimeMillis(),
            )
        }
    }
}

private fun scrobbleIfSupported(
    provider: MusicProvider,
    libraryTracks: List<app.resona.core.data.LibraryTrackRow>,
    scope: kotlinx.coroutines.CoroutineScope,
    recordingId: String,
    completed: Boolean,
    playedMs: Long = 0,
) {
    val scrobbleProvider = provider as? ScrobbleProvider ?: return
    val row = libraryTracks.find { it.recordingId == recordingId } ?: return
    scope.launch {
        runCatching {
            // With the listened time, so the Resona Server's per-device history shows it.
            scrobbleProvider.reportPlayback(
                trackId = app.resona.core.model.TrackId(row.remoteId),
                playedAtEpochMs = System.currentTimeMillis() - playedMs,
                completed = completed,
                playedMs = playedMs,
                durationMs = row.durationMs,
            )
        }
    }
}

/**
 * Turns the opaque `coverArtId` persisted in `track_sources` into a displayable URL. The URL carries
 * credentials, so it is built here at render time and never written to the database (SEC-8).
 */
val LocalArtworkResolver = androidx.compose.runtime.staticCompositionLocalOf<(String?) -> String?> { { null } }

/**
 * Playback state every list row needs: which track (by media id) is current, whether it is playing,
 * how far through it is, and how to toggle it. Rows use this to show a play/pause button and a live
 * progress line without threading callbacks through every screen.
 */
data class RowPlayback(
    val currentMediaId: String?,
    val isPlaying: Boolean,
    val progress: Float,
    val onToggle: (mediaId: String) -> Unit,
    /** Album / artist of the current track, for live badges on cards. */
    val live: app.resona.ui.LiveIdentity = app.resona.ui.LiveIdentity(),
)

val LocalRowPlayback = androidx.compose.runtime.compositionLocalOf {
    RowPlayback(currentMediaId = null, isPlaying = false, progress = 0f, onToggle = {})
}

/** Non-null only when the user has opted into online artist photos. */
val LocalArtistImages =
    androidx.compose.runtime.staticCompositionLocalOf<app.resona.artwork.ArtistImageResolver?> { null }

/**
 * Artwork for an artist: the server's own image if it has one, otherwise — when the user opted in —
 * a photo from Deezer, falling back to the generated gradient. The lookup is cached so it happens
 * once per artist.
 */
@Composable
private fun ArtistArtwork(name: String, serverUrl: String?, modifier: Modifier = Modifier) {
    val resolver = LocalArtistImages.current
    val online by androidx.compose.runtime.produceState<String?>(initialValue = null, name, serverUrl, resolver) {
        value = null
        if (serverUrl != null || resolver == null || !resolver.enabled()) return@produceState
        value = resolver.cached(name) ?: runCatching { resolver.resolve(name) }.getOrNull()
    }
    Artwork(name, modifier, url = serverUrl ?: online)
}

/** The remembered sort for one kind of song list ("library" or "playlist"). */
@Composable
private fun rememberSongSort(scope: String): androidx.compose.runtime.MutableState<app.resona.library.SongSort> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { (context.applicationContext as ResonaApplication).dependencies.appSettings }
    val state = remember(scope) { mutableStateOf(app.resona.library.SongSort.parse(settings.songSort(scope))) }
    return remember(state) {
        object : androidx.compose.runtime.MutableState<app.resona.library.SongSort> by state {
            override var value: app.resona.library.SongSort
                get() = state.value
                set(v) { state.value = v; settings.setSongSort(scope, v.name) }
        }
    }
}

/**
 * Sort menu for a song list. Phones get a compact icon; TV gets a labelled button in the left pane
 * so the current order is visible from the sofa.
 */
@Composable
private fun SongSortButton(
    sort: app.resona.library.SongSort,
    onSort: (app.resona.library.SongSort) -> Unit,
    @androidx.annotation.StringRes defaultLabel: Int,
    labelled: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (labelled) {
            app.resona.core.designsystem.ResonaPillButton(
                stringResource(R.string.sort_by, stringResource(sort.label(defaultLabel))),
                Icons.AutoMirrored.Filled.Sort,
                { open = true },
                modifier = Modifier.padding(start = 4.dp),
            )
        } else {
            IconButton(onClick = { open = true }) {
                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.sort_songs))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            app.resona.library.SongSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label(defaultLabel))) },
                    leadingIcon = {
                        if (option == sort) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.size(24.dp))
                    },
                    onClick = { open = false; onSort(option) },
                )
            }
        }
    }
}

/** TV: a round artist card that resolves its photo the same way [ArtistArtwork] does. */
@Composable
private fun ArtistArtworkCard(artist: app.resona.core.model.Artist, onClick: () -> Unit) {
    val resolver = LocalArtistImages.current
    val online by androidx.compose.runtime.produceState<String?>(initialValue = null, artist.name, artist.artworkUrl, resolver) {
        value = null
        if (artist.artworkUrl != null || resolver == null || !resolver.enabled()) return@produceState
        value = resolver.cached(artist.name) ?: runCatching { resolver.resolve(artist.name) }.getOrNull()
    }
    TvCard(artist.name, null, artist.artworkUrl ?: online, onClick = onClick, width = 128.dp, circle = true, live = app.resona.ui.isLiveArtist(artist.name))
}

/** Single-field prompt used for creating and renaming playlists. Confirm is disabled while blank. */
@Composable
private fun TextPromptDialog(
    title: String,
    label: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val remote = rememberRemoteTextField()
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                readOnly = remote.readOnly,
                modifier = Modifier.remoteFriendly(remote),
            )
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { onConfirm(value.trim()) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Re-reads the server's playlists after a write so the list reflects what actually applied. */
private suspend fun reloadPlaylists(provider: MusicProvider): List<app.resona.core.provider.RemotePlaylist> =
    (provider as? PlaylistProvider)?.let {
        (it.playlists() as? ProviderResult.Success)?.value?.items
    }.orEmpty()

@Composable
private fun Artwork(seed: String, modifier: Modifier = Modifier, url: String? = null) {
    // Delegates to the shared design-system primitive (SEN-11) so every artwork thumbnail in the
    // app — rows, mini-player, Now Playing — repaints from one implementation.
    app.resona.core.designsystem.ResonaArtwork(seed = seed, modifier = modifier, url = url)
}
