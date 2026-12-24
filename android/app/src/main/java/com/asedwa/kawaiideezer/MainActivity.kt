package com.asedwa.kawaiideezer

import com.asedwa.kawaiideezer.ui.FlowPickerStyle
import com.asedwa.kawaiideezer.ui.components.FlowSheetPicker
import com.asedwa.kawaiideezer.ui.components.FlowWheelPicker
import com.asedwa.kawaiideezer.ui.components.ScreenTransitionHost
import com.asedwa.kawaiideezer.ui.components.NavBarStyle
import com.asedwa.kawaiideezer.ui.components.NavBarDestination
import com.asedwa.kawaiideezer.ui.components.NavBarNowPlaying
import com.asedwa.kawaiideezer.ui.components.DockBottomBar
import com.asedwa.kawaiideezer.ui.components.PillBottomBar
import com.asedwa.kawaiideezer.ui.components.CenterBottomBar
import com.asedwa.kawaiideezer.ui.components.LocalBottomBarPadding
import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.asedwa.kawaiideezer.download.DownloadQuality
import com.asedwa.kawaiideezer.player.summaryLabel
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.theme.PlasmaTheme
import com.asedwa.kawaiideezer.ui.MainViewModel
import com.asedwa.kawaiideezer.ui.SearchCategory
import com.asedwa.kawaiideezer.jam.JamMode
import com.asedwa.kawaiideezer.jam.isValidJamCode
import com.asedwa.kawaiideezer.ui.components.AmbientBackdropLayer
import com.asedwa.kawaiideezer.ui.components.CappedFontScale
import com.asedwa.kawaiideezer.ui.components.LocalSystemBarIcons
import com.asedwa.kawaiideezer.ui.components.SystemBarIcons
import com.asedwa.kawaiideezer.ui.components.SystemBarsEffect
import com.asedwa.kawaiideezer.ui.components.FullPlayerSheet
import com.asedwa.kawaiideezer.ui.components.FullPlayerSheetController
import com.asedwa.kawaiideezer.ui.components.JamSheet
import com.asedwa.kawaiideezer.ui.components.LocalAmbientBackdropEnabled
import com.asedwa.kawaiideezer.ui.components.LocalAmbientBackdropIntensity
import com.asedwa.kawaiideezer.ui.components.LocalAmbientBackdropSpeed
import com.asedwa.kawaiideezer.ui.components.LocalDeezerConnected
import com.asedwa.kawaiideezer.ui.components.LocalDownloadStatus
import com.asedwa.kawaiideezer.ui.components.MiniPlayer
import com.asedwa.kawaiideezer.ui.components.PlaylistPicker
import com.asedwa.kawaiideezer.ui.components.SleepTimerDialog
import com.asedwa.kawaiideezer.ui.components.SongLongPressBottomSheet
import com.asedwa.kawaiideezer.ui.components.UpdateDialog
import com.asedwa.kawaiideezer.ui.components.rememberFullPlayerSheetController
import com.asedwa.kawaiideezer.ui.screens.*
import uniffi.plasmawave_core.FfiAlbum
import uniffi.plasmawave_core.FfiArtist
import uniffi.plasmawave_core.FfiPlaylist
import uniffi.plasmawave_core.FfiTrack

sealed class Screen(val title: String, val icon: ImageVector) {
    data object Home : Screen("Ana sayfa", Icons.Default.Home)
    data object Library : Screen("Kitaplık", Icons.Default.LibraryMusic)
    data object Search : Screen("Ara", Icons.Default.Search)
    data object Queue : Screen("Sıra", Icons.AutoMirrored.Filled.QueueMusic)
    data object Settings : Screen("Ayarlar", Icons.Default.Settings)
}
private const val CALM_NAV_INDICATOR_ALPHA = 0.18f

sealed class SubScreen {
    data object None : SubScreen()
    class PlaylistDetail(val playlist: FfiPlaylist) : SubScreen()
    data object Themes : SubScreen()
    data class Customization(val initialCategory: CustomizationCategory? = null) : SubScreen()
    data object ModManager : SubScreen()
    data object Downloads : SubScreen()
    data object Stats : SubScreen()
    data object SavedAlbums : SubScreen()
    class ArtistDetail(val artistId: String, val seed: FfiArtist?) : SubScreen()
    class AlbumDetail(val album: FfiAlbum) : SubScreen()
}

/** Saved albums, artist, and album pages share the detail back stack. */
private val SubScreen.isDetail: Boolean
    get() = this is SubScreen.SavedAlbums || this is SubScreen.ArtistDetail || this is SubScreen.AlbumDetail

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val openPlayerTrigger = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private val pendingJamInviteCode = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    private fun handleIncomingIntent(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra("open_full_player", false) == true) {
            intent.removeExtra("open_full_player")
            openPlayerTrigger.value = System.currentTimeMillis()
        }
        val uri = intent?.data ?: return
        if (uri.scheme == "kawaiideezer" && uri.host == "jam") {
            intent.data = null
            val code = uri.lastPathSegment?.trim()?.uppercase()?.removePrefix("PW-").orEmpty()
            if (isValidJamCode(code)) {
                pendingJamInviteCode.value = code
            } else {
                Toast.makeText(this, "Geçersiz Jam bağlantısı", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.resumePendingUpdateInstallIfPermitted()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Compose 1.7 crashes ("LayoutNode should be attached to an owner") when the screen
            // changes during a scrolling screenshot. Ordinary screenshots are unaffected.
            window.decorView.scrollCaptureHint = View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS
        }
        handleIncomingIntent(intent)
        setContent {
            val activeTheme by viewModel.activeTheme.collectAsState()
            val legacyUiMode by viewModel.legacyUiMode.collectAsState()
            val ambientBackgroundEnabled by viewModel.ambientBackgroundEnabled.collectAsState()
            val ambientBackdropStyle by viewModel.ambientBackdropStyle.collectAsState()
            val ambientSpeed by viewModel.ambientSpeed.collectAsState()
            val ambientIntensity by viewModel.ambientIntensity.collectAsState()
            val navBarStyle by viewModel.navBarStyle.collectAsState()
            val screenTransition by viewModel.screenTransition.collectAsState()
            val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsState()
            val hasCurrentEntry by remember {
                viewModel.playbackManager.overview
                    .map { it.currentEntry != null }
                    .distinctUntilChanged()
            }.collectAsState(initial = viewModel.playbackManager.overview.value.currentEntry != null)
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    val prefs = getSharedPreferences("kawaiideezer_permissions", MODE_PRIVATE)
                    if (!prefs.getBoolean("post_notifications_requested", false)) {
                        prefs.edit().putBoolean("post_notifications_requested", true).apply()
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
            val deezerUser by viewModel.deezerUser.collectAsState()
            val downloadStatus by viewModel.downloadStatus.collectAsState()
            val statusMessage by viewModel.statusMessage.collectAsState()
            val highRefresh by viewModel.highRefreshRate.collectAsState()

            var trackForPlaylist by remember { mutableStateOf<FfiTrack?>(null) }
            var showSleepTimerDialog by remember { mutableStateOf(false) }
            data class PendingDownloadRequest(
                val tracks: List<FfiTrack>,
                val playlistId: String?,
                val playlistName: String?,
                val quality: DownloadQuality?
            )
            var requestedDownloads by remember { mutableStateOf<PendingDownloadRequest?>(null) }
            val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                val request = requestedDownloads
                if (granted && request != null) {
                    viewModel.downloadFullTracks(
                        tracks = request.tracks,
                        playlistId = request.playlistId,
                        playlistName = request.playlistName,
                        quality = request.quality ?: viewModel.downloadQuality.value
                    )
                } else if (!granted) Toast.makeText(this@MainActivity, "Şarkıları kaydetmek için depolama izni gerekli", Toast.LENGTH_LONG).show()
                requestedDownloads = null
            }
            val requestDownload: (List<FfiTrack>, String?, String?, DownloadQuality?) -> Unit = { tracks, playlistId, playlistName, quality ->
                if (deezerUser == null) Toast.makeText(this@MainActivity, "Şarkıları indirmek için Deezer'a giriş yap", Toast.LENGTH_LONG).show()
                else if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    requestedDownloads = PendingDownloadRequest(tracks, playlistId, playlistName, quality)
                    storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else viewModel.downloadFullTracks(
                    tracks = tracks,
                    playlistId = playlistId,
                    playlistName = playlistName,
                    quality = quality ?: viewModel.downloadQuality.value
                )
            }

            var currentScreen by remember { mutableStateOf<Screen>(Screen.Home) }
            var currentSubScreen by remember { mutableStateOf<SubScreen>(SubScreen.None) }
            // Earlier artist/album pages behind the current one; empty unless a detail page is showing.
            val detailStack = remember { mutableStateListOf<SubScreen>() }
            // Identity of the last screen reached by popping, so the transition plays as "back".
            val lastPoppedDetail = remember { arrayOfNulls<SubScreen>(1) }
            val navScope = rememberCoroutineScope()
            var resolveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
            val openDetail: (SubScreen) -> Unit = { target ->
                if (currentSubScreen.isDetail) detailStack.add(currentSubScreen) else detailStack.clear()
                currentSubScreen = target
            }
            val popSubScreen: () -> Unit = {
                resolveJob?.cancel()
                val previous = if (currentSubScreen.isDetail) detailStack.removeLastOrNull() else null
                lastPoppedDetail[0] = previous
                currentSubScreen = previous ?: SubScreen.None
            }
            val openArtistByName: (String) -> Unit = { artistName ->
                resolveJob?.cancel()
                resolveJob = navScope.launch {
                    val artist = viewModel.resolveArtist(artistName)
                    if (artist != null) {
                        openDetail(SubScreen.ArtistDetail(artist.id, artist))
                    } else {
                        currentScreen = Screen.Search
                        currentSubScreen = SubScreen.None
                        viewModel.navigateToSearch(artistName, SearchCategory.ARTISTS)
                    }
                }
            }
            LaunchedEffect(currentSubScreen) {
                // Leaving the artist/album pages for any other screen drops their history.
                if (!currentSubScreen.isDetail) detailStack.clear()
            }
            val externalSearchTrigger by viewModel.externalSearchTrigger.collectAsState()
            val tabStateHolder = rememberSaveableStateHolder()
            val fullPlayerController = rememberFullPlayerSheetController()
            val menuSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val playerOpenSignal by openPlayerTrigger.collectAsState()
            LaunchedEffect(playerOpenSignal, hasCurrentEntry) {
                if (playerOpenSignal > 0L && hasCurrentEntry) {
                    fullPlayerController.open()
                    openPlayerTrigger.value = 0L
                }
            }

            LaunchedEffect(externalSearchTrigger) {
                if (externalSearchTrigger != null) {
                    fullPlayerController.close()
                    currentSubScreen = SubScreen.None
                    currentScreen = Screen.Search
                }
            }
            LaunchedEffect(highRefresh) { applyRefreshRate(highRefresh) }
            // Back returns to the first tab before it leaves the app.
            BackHandler(enabled = currentSubScreen == SubScreen.None && currentScreen != Screen.Home && !fullPlayerController.isOpen) {
                currentScreen = Screen.Home
            }
            BackHandler(enabled = currentSubScreen != SubScreen.None && !fullPlayerController.isOpen) {
                popSubScreen()
            }
            LaunchedEffect(statusMessage) {
                statusMessage?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show(); viewModel.clearStatusMessage() }
            }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(2_500L)
                viewModel.checkForUpdates(manual = false)
            }

            PlasmaTheme(
                activeTheme = activeTheme,
                legacyUiMode = legacyUiMode,
                ambientBackgroundEnabled = ambientBackgroundEnabled
            ) {
                val systemBarIcons = remember { SystemBarIcons() }
                SystemBarsEffect(window, systemBarIcons)
                CompositionLocalProvider(
                    LocalSystemBarIcons provides systemBarIcons,
                    LocalDeezerConnected provides (deezerUser != null),
                    LocalDownloadStatus provides downloadStatus,
                    LocalAmbientBackdropEnabled provides ambientBackgroundEnabled,
                    LocalAmbientBackdropSpeed provides ambientSpeed,
                    LocalAmbientBackdropIntensity provides ambientIntensity
                ) {
                    val colors = LocalPlasmaColors.current
                    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

                    val contentArea: @Composable (Dp) -> Unit = { topPadding ->
                        ScreenTransitionHost(
                            target = currentSubScreen,
                            transition = screenTransition,
                            contentKey = { sub ->
                                when (sub) {
                                    is SubScreen.PlaylistDetail -> "playlist:${sub.playlist.id}"
                                    is SubScreen.ArtistDetail -> "artist:${sub.artistId}"
                                    is SubScreen.AlbumDetail -> "album:${sub.album.id}"
                                    else -> sub::class
                                }
                            },
                            // Leaving a sub-screen for the tabs, or popping the detail stack, is "back";
                            // anything else opens a screen.
                            isForward = { _, to -> to != SubScreen.None && to !== lastPoppedDetail[0] }
                        ) { sub ->
                            when (sub) {
                                is SubScreen.PlaylistDetail -> PlaylistDetailScreen(
                                    sub.playlist, viewModel,
                                    onBack = { currentSubScreen = SubScreen.None },
                                    onDownloadPlaylist = requestDownload,
                                    dynamicColorEnabled = dynamicColorEnabled,
                                    ambientBackgroundEnabled = ambientBackgroundEnabled,
                                    ambientBackdropStyle = ambientBackdropStyle,
                                    backdropPaused = fullPlayerController.isFullyExpanded
                                )
                                is SubScreen.ArtistDetail -> ArtistScreen(
                                    viewModel = viewModel,
                                    artistId = sub.artistId,
                                    seed = sub.seed,
                                    onBack = popSubScreen,
                                    onAlbumClick = { openDetail(SubScreen.AlbumDetail(it)) },
                                    onArtistClick = { openDetail(SubScreen.ArtistDetail(it.id, it)) }
                                )
                                is SubScreen.AlbumDetail -> AlbumScreen(
                                    viewModel = viewModel,
                                    album = sub.album,
                                    onBack = popSubScreen,
                                    onArtistClick = openArtistByName
                                )
                                else -> Box(
                                    // Home draws behind the status bar and adds the inset to its own header.
                                    modifier = Modifier.fillMaxSize().padding(
                                        top = if (sub == SubScreen.None && currentScreen == Screen.Home) 0.dp else topPadding
                                    )
                                ) {
                                    when (sub) {
                                        SubScreen.Themes -> ThemesScreen(viewModel, onBack = { currentSubScreen = SubScreen.None })
                                        is SubScreen.Customization -> CustomizationScreen(
                                            viewModel,
                                            onBack = { currentSubScreen = SubScreen.None },
                                            initialCategory = sub.initialCategory
                                        )
                                        SubScreen.ModManager -> ModManagerScreen(viewModel, onBack = { currentSubScreen = SubScreen.None })
                                        SubScreen.Downloads -> DownloadsScreen(viewModel, onBack = { currentSubScreen = SubScreen.None })
                                        SubScreen.Stats -> StatsScreen(viewModel, onBack = { currentSubScreen = SubScreen.None })
                                        SubScreen.SavedAlbums -> SavedAlbumsScreen(
                                            viewModel = viewModel,
                                            onBack = popSubScreen,
                                            onAlbumClick = { openDetail(SubScreen.AlbumDetail(it)) }
                                        )
                                        SubScreen.None -> tabStateHolder.SaveableStateProvider(currentScreen.title) {
                                            when (currentScreen) {
                                                Screen.Home -> HomeScreen(
                                                    viewModel,
                                                    onPlaylistClick = { currentSubScreen = SubScreen.PlaylistDetail(it) },
                                                    onDownloadsClick = { currentSubScreen = SubScreen.Downloads },
                                                    onStatsClick = { currentSubScreen = SubScreen.Stats }
                                                )
                                                Screen.Library -> LibraryScreen(
                                                    viewModel,
                                                    onPlaylistClick = { currentSubScreen = SubScreen.PlaylistDetail(it) },
                                                    onAlbumClick = { openDetail(SubScreen.AlbumDetail(it)) },
                                                    onSavedAlbumsClick = { openDetail(SubScreen.SavedAlbums) }
                                                )
                                                Screen.Search -> SearchScreen(
                                                    viewModel,
                                                    onPlaylistClick = { currentSubScreen = SubScreen.PlaylistDetail(it) },
                                                    onArtistClick = { openDetail(SubScreen.ArtistDetail(it.id, it)) },
                                                    onAlbumClick = { openDetail(SubScreen.AlbumDetail(it)) }
                                                )
                                                Screen.Queue -> QueueScreen(
                                                    playbackManager = viewModel.playbackManager,
                                                    onTrackMenu = { viewModel.openTrackMenu(it) },
                                                    onStartFlow = if (deezerUser != null) ({ viewModel.startFlow() }) else null
                                                )
                                                Screen.Settings -> SettingsScreen(
                                                    viewModel,
                                                    onNavigateThemes = { currentSubScreen = SubScreen.Themes },
                                                    onNavigateMods = { currentSubScreen = SubScreen.ModManager },
                                                    onNavigateDownloads = { currentSubScreen = SubScreen.Downloads },
                                                    onNavigateCustomization = { category -> currentSubScreen = SubScreen.Customization(category) },
                                                    onNavigateStats = { currentSubScreen = SubScreen.Stats }
                                                )
                                            }
                                        }
                                        is SubScreen.PlaylistDetail,
                                        is SubScreen.ArtistDetail,
                                        is SubScreen.AlbumDetail -> Unit
                                    }
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        if (ambientBackgroundEnabled) {
                            AmbientBackdropLayer(
                                style = ambientBackdropStyle,
                                // The playlist screen draws its own artwork-tinted backdrop.
                                paused = fullPlayerController.isFullyExpanded || currentSubScreen is SubScreen.PlaylistDetail,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Row(modifier = Modifier.fillMaxSize()) {
                        if (isLandscape) {
                            NavigationRail(
                                containerColor = if (colors.legacyUiMode) colors.card else MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                Spacer(Modifier.height(8.dp))
                                listOf(Screen.Home, Screen.Library, Screen.Search, Screen.Queue, Screen.Settings).forEach { screen ->
                                    NavigationRailItem(
                                        selected = currentScreen == screen,
                                        onClick = { resolveJob?.cancel(); currentScreen = screen; currentSubScreen = SubScreen.None },
                                        icon = { Icon(screen.icon, contentDescription = screen.title) },
                                        label = { CappedFontScale { Text(screen.title, maxLines = 1, softWrap = false) } },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            unselectedIconColor = colors.textSecondary,
                                            unselectedTextColor = colors.textSecondary,
                                            indicatorColor = if (colors.legacyUiMode) {
                                                colors.border
                                            } else {
                                                MaterialTheme.colorScheme.primary.copy(alpha = CALM_NAV_INDICATOR_ALPHA)
                                            }
                                        )
                                    )
                                }
                            }
                        }
                        // One Scaffold for both orientations: a second content host would claim the
                        // saved tab state while the first one still holds it, which crashes.
                        Scaffold(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            // The rail already keeps clear of the start edge in landscape.
                            contentWindowInsets = if (isLandscape) {
                                WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Vertical + WindowInsetsSides.End)
                            } else ScaffoldDefaults.contentWindowInsets,
                            containerColor = if (ambientBackgroundEnabled) Color.Transparent else MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                            bottomBar = {
                                val tabs = listOf(Screen.Home, Screen.Library, Screen.Search, Screen.Queue, Screen.Settings)
                                fun destination(screen: Screen) = NavBarDestination(
                                    label = screen.title,
                                    icon = screen.icon,
                                    selected = currentScreen == screen,
                                    onClick = { resolveJob?.cancel(); currentScreen = screen; currentSubScreen = SubScreen.None }
                                )
                                val floatingMiniPlayer: (@Composable () -> Unit)? =
                                    if (hasCurrentEntry) ({ LiveMiniPlayer(viewModel, onClick = { fullPlayerController.open() }, embedded = true) }) else null
                                // The rail replaces the tabs in landscape; only the mini player stays below.
                                when (if (isLandscape) null else navBarStyle) {
                                    null -> AnimatedVisibility(
                                        visible = hasCurrentEntry,
                                        enter = slideInVertically(initialOffsetY = { it }),
                                        exit = slideOutVertically(targetOffsetY = { it })
                                    ) {
                                        Box(
                                            Modifier
                                                .background(MaterialTheme.colorScheme.surface)
                                                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                                        ) {
                                            LiveMiniPlayer(viewModel, onClick = { fullPlayerController.open() })
                                        }
                                    }
                                    NavBarStyle.DOCK -> DockBottomBar(
                                        destinations = tabs.map(::destination),
                                        miniPlayer = floatingMiniPlayer
                                    )
                                    NavBarStyle.PILL -> PillBottomBar(
                                        destinations = tabs.map(::destination),
                                        miniPlayer = floatingMiniPlayer
                                    )
                                    NavBarStyle.CENTER -> {
                                        val playerOverview by viewModel.playbackManager.overview.collectAsState()
                                        val entry = playerOverview.currentEntry
                                        CenterBottomBar(
                                            leading = listOf(destination(Screen.Home), destination(Screen.Library)),
                                            trailing = listOf(destination(Screen.Search), destination(Screen.Settings)),
                                            // Queue stays reachable from the full player the center button opens.
                                            centerFallback = destination(Screen.Queue),
                                            nowPlaying = entry?.let {
                                                NavBarNowPlaying(
                                                    title = it.track.title,
                                                    artworkUrl = it.track.artworkUrl,
                                                    isPlaying = playerOverview.isPlaying,
                                                    onOpen = { fullPlayerController.open() }
                                                )
                                            }
                                        )
                                    }
                                    NavBarStyle.CLASSIC -> {
                                        Column {
                                            AnimatedVisibility(
                                                visible = hasCurrentEntry,
                                                enter = slideInVertically(initialOffsetY = { it }),
                                                exit = slideOutVertically(targetOffsetY = { it })
                                            ) {
                                                LiveMiniPlayer(viewModel, onClick = { fullPlayerController.open() })
                                            }
                                            NavigationBar(
                                                containerColor = if (colors.legacyUiMode) colors.card else MaterialTheme.colorScheme.surface,
                                                tonalElevation = 0.dp
                                            ) {
                                                listOf(Screen.Home, Screen.Library, Screen.Search, Screen.Queue, Screen.Settings).forEach { screen ->
                                                    NavigationBarItem(
                                                        selected = currentScreen == screen,
                                                        onClick = { resolveJob?.cancel(); currentScreen = screen; currentSubScreen = SubScreen.None },
                                                        icon = { Icon(screen.icon, contentDescription = screen.title) },
                                                        label = { CappedFontScale { Text(screen.title, maxLines = 1, softWrap = false) } },
                                                        colors = NavigationBarItemDefaults.colors(
                                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                                            unselectedIconColor = colors.textSecondary,
                                                            unselectedTextColor = colors.textSecondary,
                                                            indicatorColor = if (colors.legacyUiMode) {
                                                        colors.border
                                                    } else {
                                                        MaterialTheme.colorScheme.primary.copy(alpha = CALM_NAV_INDICATOR_ALPHA)
                                                    }
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        ) { padding ->
                            val barTakesSpace = isLandscape || navBarStyle == NavBarStyle.CLASSIC
                            val layoutDirection = LocalLayoutDirection.current
                            // Single Box across both Classic and Floating styles so toggling
                            // navBarStyle never destroys/recreates ScreenTransitionHost or sub-screen state.
                            Box(
                                Modifier.fillMaxSize().padding(
                                    start = padding.calculateStartPadding(layoutDirection),
                                    top = 0.dp,
                                    end = padding.calculateEndPadding(layoutDirection),
                                    bottom = if (barTakesSpace) padding.calculateBottomPadding() else 0.dp
                                )
                            ) {
                                CompositionLocalProvider(
                                    LocalBottomBarPadding provides if (barTakesSpace) 0.dp else padding.calculateBottomPadding()
                                ) {
                                    contentArea(padding.calculateTopPadding())
                                }
                            }
                        }
                    }

                        if (fullPlayerController.isActive) {
                            FullPlayerHost(
                                viewModel = viewModel,
                                sheetController = fullPlayerController,
                                onDismiss = { fullPlayerController.close() },
                                onAddToPlaylist = { trackForPlaylist = it },
                                onOpenMenu = { track ->
                                    viewModel.openTrackMenu(track, fromNowPlaying = true)
                                },
                                onShowSleepTimer = { showSleepTimerDialog = true },
                                onOpenQueue = {
                                    resolveJob?.cancel()
                                    currentSubScreen = SubScreen.None
                                    currentScreen = Screen.Queue
                                    fullPlayerController.close()
                                },
                                onArtistClick = { artistName ->
                                    fullPlayerController.close()
                                    openArtistByName(artistName)
                                },
                                onAlbumClick = { albumName, artistName ->
                                    fullPlayerController.close()
                                    resolveJob?.cancel()
                                    resolveJob = navScope.launch {
                                        val album = viewModel.resolveAlbum(albumName, artistName)
                                        if (album != null) {
                                            openDetail(SubScreen.AlbumDetail(album))
                                        } else {
                                            currentScreen = Screen.Search
                                            currentSubScreen = SubScreen.None
                                            viewModel.navigateToSearch(albumName, SearchCategory.ALBUMS)
                                        }
                                    }
                                }
                            )
                        }
                    }

                    SongMenuHost(
                        viewModel = viewModel,
                        sheetState = menuSheetState,
                        onAddToPlaylist = { trackForPlaylist = it },
                        onRequestDownload = { requestDownload(listOf(it), null, null, null) },
                        onShowSleepTimer = { showSleepTimerDialog = true }
                    )

                    FlowPickerHost(viewModel)

                    if (showSleepTimerDialog) {
                        SleepTimerDialogHost(
                            viewModel = viewModel,
                            onDismiss = { showSleepTimerDialog = false }
                        )
                    }

                    trackForPlaylist?.let { track ->
                        PlaylistPickerHost(
                            viewModel = viewModel,
                            track = track,
                            onDismiss = { trackForPlaylist = null }
                        )
                    }

                    val updateDialogVisible by viewModel.updateDialogVisible.collectAsState()
                    val updateState by viewModel.updateState.collectAsState()
                    if (updateDialogVisible) {
                        UpdateDialog(
                            state = updateState,
                            onStartDownload = { viewModel.downloadAppUpdate(it) },
                            onCancelDownload = { viewModel.cancelAppUpdateDownload() },
                            onInstallApk = { viewModel.installDownloadedUpdate(it) },
                            onSkipVersion = { viewModel.skipUpdateVersion(it) },
                            onDismiss = { viewModel.dismissUpdateDialog() }
                        )
                    }

                    val jamInviteCode by pendingJamInviteCode.collectAsState()
                    jamInviteCode?.let { inviteCode ->
                        AlertDialog(
                            onDismissRequest = { pendingJamInviteCode.value = null },
                            title = { Text("Jam Oturumuna Katıl") },
                            text = {
                                Text("#$inviteCode kodlu Jam oturumuna katılmak istiyor musun? Mevcut çalma sırası ev sahibiyle eşitlenecek.")
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        pendingJamInviteCode.value = null
                                        viewModel.jamManager.joinJamByCode(inviteCode)
                                        Toast.makeText(this@MainActivity, "Jam #$inviteCode oturumuna bağlanılıyor...", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Text("Katıl")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingJamInviteCode.value = null }) {
                                    Text("İptal")
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyRefreshRate(enabled: Boolean) {
        val screen: Display = (if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
        val current = screen.mode
        val mode = screen.supportedModes.filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight && it.refreshRate <= 120.5f }
            .maxByOrNull { it.refreshRate }
        val targetModeId = if (enabled) mode?.modeId ?: 0 else 0
        val targetRefreshRate = if (enabled) mode?.refreshRate ?: 0f else 0f
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId != targetModeId || attrs.preferredRefreshRate != targetRefreshRate) {
            attrs.preferredDisplayModeId = targetModeId
            attrs.preferredRefreshRate = targetRefreshRate
            window.attributes = attrs
        }
    }
}

@Composable
private fun JamControlBlockedDialog(
    onLeaveJam: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jam Kontrolü Kapalı") },
        text = {
            Text("Ev sahibi misafirlerin müziği kontrol etmesini kapattı. Müziği kendin değiştirmek için Jam'den çıkmak ister misin?")
        },
        confirmButton = {
            TextButton(onClick = onLeaveJam) {
                Text("Jam'den Çık", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Jam'de Kal")
            }
        }
    )
}

@Composable
private fun LiveMiniPlayer(viewModel: MainViewModel, onClick: () -> Unit, embedded: Boolean = false) {
    val state by viewModel.playbackManager.overview.collectAsState()
    val jamState by viewModel.jamState.collectAsState()
    val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsState()
    var showBlockedDialog by remember { mutableStateOf(false) }

    if (showBlockedDialog) {
        JamControlBlockedDialog(
            onLeaveJam = {
                viewModel.jamManager.stopJam()
                showBlockedDialog = false
            },
            onDismiss = { showBlockedDialog = false }
        )
    }

    MiniPlayer(
        state,
        viewModel.playbackManager.progress,
        onTogglePlayPause = {
            if (jamState.mode == JamMode.GUEST) {
                if (jamState.allowGuestControls) viewModel.jamManager.sendGuestControl("toggle")
                else showBlockedDialog = true
            } else {
                viewModel.playbackManager.togglePlayPause()
            }
        },
        onSkipNext = {
            if (jamState.mode == JamMode.GUEST) {
                if (jamState.allowGuestControls) viewModel.jamManager.sendGuestControl("next")
                else showBlockedDialog = true
            } else {
                viewModel.playbackManager.skipNext()
            }
        },
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        dynamicColorEnabled = dynamicColorEnabled,
        embedded = embedded
    )
}

@Composable
private fun FullPlayerHost(
    viewModel: MainViewModel,
    sheetController: FullPlayerSheetController,
    onDismiss: () -> Unit,
    onAddToPlaylist: (FfiTrack) -> Unit,
    onOpenMenu: (FfiTrack) -> Unit,
    onShowSleepTimer: () -> Unit,
    onOpenQueue: () -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String, String) -> Unit
) {
    val state by viewModel.playbackManager.overview.collectAsState()
    val deezerUser by viewModel.deezerUser.collectAsState()
    val deezerFavorites by viewModel.deezerFavorites.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsState()
    val ambientBackgroundEnabled by viewModel.ambientBackgroundEnabled.collectAsState()
    val ambientBackdropStyle by viewModel.ambientBackdropStyle.collectAsState()
    val seekbarStyle by viewModel.seekbarStyle.collectAsState()
    val albumFrame by viewModel.albumFrame.collectAsState()
    val swipeToSkipEnabled by viewModel.swipeToSkipEnabled.collectAsState()
    val pinnedPlayerActions by viewModel.pinnedPlayerActions.collectAsState()
    val soundBoostEnabled by viewModel.playbackManager.soundBoostEnabled.collectAsState()
    val soundBoostPercent by viewModel.playbackManager.soundBoostPercent.collectAsState()
    val flowPicker by viewModel.flowPicker.collectAsState()
    val flowPickerStyle by viewModel.flowPickerStyle.collectAsState()
    val jamState by viewModel.jamState.collectAsState()
    var showJamSheet by remember { mutableStateOf(false) }
    var showJamBlockedDialog by remember { mutableStateOf(false) }

    if (showJamBlockedDialog) {
        JamControlBlockedDialog(
            onLeaveJam = {
                viewModel.jamManager.stopJam()
                showJamBlockedDialog = false
            },
            onDismiss = { showJamBlockedDialog = false }
        )
    }

    var lastTrack by remember { mutableStateOf<FfiTrack?>(null) }
    val nowPlaying = state.currentEntry?.track ?: lastTrack ?: return
    LaunchedEffect(state.currentEntry?.track) {
        state.currentEntry?.track?.let { lastTrack = it }
    }

    val isFav = if (nowPlaying.provider == "deezer" && deezerUser != null) {
        deezerFavorites.any { it.id == nowPlaying.id }
    } else {
        favorites.any { it.id == nowPlaying.id }
    }

    FullPlayerSheet(
        playerState = state,
        progressFlow = viewModel.playbackManager.progress,
        sheetController = sheetController,
        dynamicColorEnabled = dynamicColorEnabled,
        ambientBackgroundEnabled = ambientBackgroundEnabled,
        ambientBackdropStyle = ambientBackdropStyle,
        seekbarStyle = seekbarStyle,
        albumFrame = albumFrame,
        swipeToSkipEnabled = swipeToSkipEnabled,
        pinnedPlayerActions = pinnedPlayerActions,
        soundBoostEnabled = soundBoostEnabled,
        soundBoostPercent = soundBoostPercent,
        onSoundBoostChange = viewModel.playbackManager::setSoundBoostPercent,
        onDismiss = onDismiss,
        onTogglePlayPause = {
            if (jamState.mode == JamMode.GUEST) {
                if (jamState.allowGuestControls) viewModel.jamManager.sendGuestControl("toggle")
                else showJamBlockedDialog = true
            } else {
                viewModel.playbackManager.togglePlayPause()
            }
        },
        onSkipNext = {
            if (jamState.mode == JamMode.GUEST) {
                if (jamState.allowGuestControls) viewModel.jamManager.sendGuestControl("next")
                else showJamBlockedDialog = true
            } else {
                viewModel.playbackManager.skipNext()
            }
        },
        onSkipPrevious = {
            if (jamState.mode == JamMode.GUEST) {
                if (jamState.allowGuestControls) viewModel.jamManager.sendGuestControl("prev")
                else showJamBlockedDialog = true
            } else {
                viewModel.playbackManager.skipPrevious()
            }
        },
        onSeekTo = { pos ->
            if (jamState.mode == JamMode.GUEST) {
                if (jamState.allowGuestControls) viewModel.jamManager.sendGuestControl("seek", pos)
                else showJamBlockedDialog = true
            } else {
                viewModel.playbackManager.seekTo(pos)
            }
        },
        onToggleShuffle = {
            if (jamState.mode == JamMode.GUEST && !jamState.allowGuestControls) {
                showJamBlockedDialog = true
            } else {
                viewModel.playbackManager.toggleShuffle()
            }
        },
        onToggleRepeat = {
            if (jamState.mode == JamMode.GUEST && !jamState.allowGuestControls) {
                showJamBlockedDialog = true
            } else {
                viewModel.playbackManager.toggleRepeat()
            }
        },
        isFavorite = isFav,
        onToggleFavorite = { viewModel.toggleFavorite(nowPlaying) },
        onAddToPlaylist = { onAddToPlaylist(nowPlaying) },
        onOpenMenu = { onOpenMenu(nowPlaying) },
        onStartMix = { viewModel.startTrackMix(nowPlaying) },
        canStartMix = nowPlaying.provider == "deezer" && deezerUser != null,
        onShowSleepTimer = onShowSleepTimer,
        onOpenQueue = onOpenQueue,
        onArtistClick = onArtistClick,
        onAlbumClick = onAlbumClick,
        isJamActive = jamState.mode != JamMode.NONE,
        onOpenJam = { showJamSheet = true },
        flowPicker = flowPicker,
        flowPickerStyle = flowPickerStyle,
        onPickFlow = viewModel::startFlow,
        onOpenFlowPicker = viewModel::openFlowPicker,
        onLoadFlowVarieties = viewModel::ensureFlowVarieties
    )

    if (showJamSheet) {
        JamSheet(
            jamState = jamState,
            localQueueTracks = state.queueSnapshot?.entries?.map { it.track }.orEmpty(),
            accountName = deezerUser?.name,
            onDismiss = { showJamSheet = false },
            onStartHost = { viewModel.jamManager.startHostJam(it) },
            onJoinByCode = { code, name -> viewModel.jamManager.joinJamByCode(code, name) },
            onJoinJam = { addr, code, name -> viewModel.jamManager.joinJam(addr, code, name) },
            onStopJam = { viewModel.jamManager.stopJam() },
            onToggleGuestControls = { viewModel.jamManager.setAllowGuestControls(it) },
            onStartDiscovery = { viewModel.jamManager.startDiscovery() },
            onStopDiscovery = { viewModel.jamManager.stopDiscovery() },
            onAddTrack = { viewModel.jamManager.addTrackToJam(it) },
            onSearchTracks = { viewModel.searchTracksForJam(it) }
        )
    }
}

/** The Flow variety picker, above every screen and the full player. */
@Composable
private fun FlowPickerHost(viewModel: MainViewModel) {
    val state by viewModel.flowPicker.collectAsState()
    if (!state.open) return
    val style by viewModel.flowPickerStyle.collectAsState()
    val playerState by viewModel.playbackManager.overview.collectAsState()
    val selectedId = (playerState.queueSnapshot?.flow ?: state.lastVariety).id
    val onRetry = { viewModel.ensureFlowVarieties(force = true) }
    if (style == FlowPickerStyle.WHEEL) {
        FlowWheelPicker(state, selectedId, viewModel::startFlow, onRetry, viewModel::closeFlowPicker)
    } else {
        FlowSheetPicker(state, selectedId, viewModel::startFlow, onRetry, viewModel::closeFlowPicker)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongMenuHost(
    viewModel: MainViewModel,
    sheetState: SheetState,
    onAddToPlaylist: (FfiTrack) -> Unit,
    onRequestDownload: (FfiTrack) -> Unit,
    onShowSleepTimer: () -> Unit
) {
    val selectedTrack by viewModel.selectedTrackForMenu.collectAsState()
    val track = selectedTrack ?: return

    val menuContext by viewModel.trackMenuContext.collectAsState()
    val fromNowPlaying by viewModel.trackMenuFromNowPlaying.collectAsState()
    val ambientBackgroundEnabled by viewModel.ambientBackgroundEnabled.collectAsState()
    val legacyUiMode = LocalPlasmaColors.current.legacyUiMode
    val themeBackgroundArgb = MaterialTheme.colorScheme.background.toArgb()
    val customActions by viewModel.customTrackActions.collectAsState()
    val pins by viewModel.pins.collectAsState()
    val deezerUser by viewModel.deezerUser.collectAsState()
    val deezerFavorites by viewModel.deezerFavorites.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val sleepTimerState by viewModel.playbackManager.sleepTimerState.collectAsState()
    val scope = rememberCoroutineScope()

    val isFav = if (track.provider == "deezer" && deezerUser != null) {
        deezerFavorites.any { it.id == track.id }
    } else {
        favorites.any { it.id == track.id }
    }
    val isPinned = pins.any { it.id == "track:${track.id}" }

    SongLongPressBottomSheet(
        track = track,
        sheetState = sheetState,
        onDismiss = {
            scope.launch {
                sheetState.hide()
                viewModel.closeTrackMenu()
            }
        },
        onPlayNext = { viewModel.playbackManager.playNext(listOf(it)) },
        onAddToQueue = { viewModel.playbackManager.addToQueue(listOf(it)) },
        onToggleFavorite = viewModel::toggleFavorite,
        onAddToPlaylist = onAddToPlaylist,
        onDownload = onRequestDownload,
        isFavorite = isFav,
        isPinned = isPinned,
        onTogglePin = viewModel::togglePinnedTrack,
        canDownloadDeezer = deezerUser != null,
        onMix = viewModel::startTrackMix,
        canRemove = menuContext != null,
        onRemove = { t -> menuContext?.let { ctx -> viewModel.removeTrackFromPlaylist(t, ctx) } },
        sleepTimerSummary = sleepTimerState.summaryLabel(),
        onSleepTimer = onShowSleepTimer,
        customModActions = customActions,
        onExecuteModAction = { mod, t -> viewModel.executeModAction(mod.id, t) },
        onCopyAlbumTheme = if (fromNowPlaying) {
            { t ->
                viewModel.copyAlbumThemeAsCustomTheme(
                    track = t,
                    calmMode = !legacyUiMode,
                    themeBackgroundArgb = themeBackgroundArgb,
                    ambientEnabled = ambientBackgroundEnabled
                )
            }
        } else null
    )
}

@Composable
private fun SleepTimerDialogHost(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val sleepTimerState by viewModel.playbackManager.sleepTimerState.collectAsState()
    SleepTimerDialog(
        sleepTimerState = sleepTimerState,
        onSelectMinutes = viewModel.playbackManager::startSleepTimerMinutes,
        onSelectEndOfTrack = viewModel.playbackManager::startSleepTimerEndOfTrack,
        onCancelTimer = { viewModel.playbackManager.cancelSleepTimer() },
        onDismiss = onDismiss
    )
}

@Composable
private fun PlaylistPickerHost(
    viewModel: MainViewModel,
    track: FfiTrack,
    onDismiss: () -> Unit
) {
    val localPlaylists by viewModel.playlists.collectAsState()
    val deezerPlaylists by viewModel.deezerPlaylists.collectAsState()
    val deezerUser by viewModel.deezerUser.collectAsState()
    val allPlaylists = remember(deezerPlaylists, localPlaylists) {
        (deezerPlaylists.map { it.playlist } + localPlaylists).distinctBy { it.id }
    }

    var query by remember(track.id) { mutableStateOf("") }
    var refreshTick by remember(track.id) { mutableIntStateOf(0) }
    var pendingIds by remember(track.id) { mutableStateOf(emptySet<String>()) }
    var items by remember(track.id) { mutableStateOf<List<uniffi.plasmawave_core.FfiPlaylistPickerItem>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(track.id, allPlaylists) {
        viewModel.ensureUncachedDeezerPlaylistsIndexed(allPlaylists) {
            refreshTick++
        }
    }

    LaunchedEffect(track.id, allPlaylists, query, refreshTick) {
        items = viewModel.getPlaylistPickerItems(allPlaylists, track, query)
    }

    PlaylistPicker(
        track = track,
        items = items,
        query = query,
        onQueryChange = { query = it },
        pendingPlaylistIds = pendingIds,
        canCreateDeezer = deezerUser != null,
        onDismiss = onDismiss,
        onToggle = { item ->
            val pid = item.playlist.id
            if (pendingIds.contains(pid)) return@PlaylistPicker
            pendingIds = pendingIds + pid
            scope.launch {
                viewModel.toggleTrackInPlaylist(item.playlist, track, item.isMember)
                pendingIds = pendingIds - pid
                refreshTick++
            }
        },
        onCreate = { name, onDeezer ->
            viewModel.createPlaylist(name, onDeezer, initialTrack = track) {
                refreshTick++
            }
        }
    )
}
