package com.asedwa.kawaiideezer.ui.screens

import com.asedwa.kawaiideezer.ui.components.PageEdge
import com.asedwa.kawaiideezer.ui.components.fullBleed
import com.asedwa.kawaiideezer.ui.components.playlistCoverSharedElement
import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import kotlinx.coroutines.CancellationException
import com.asedwa.kawaiideezer.deezer.DeezerLoginDialog
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.*
import com.asedwa.kawaiideezer.ui.components.ArtworkImage
import com.asedwa.kawaiideezer.ui.components.LocalDownloadStatus
import com.asedwa.kawaiideezer.ui.components.TrackListItem
import uniffi.plasmawave_core.FfiPlaylist
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import com.asedwa.kawaiideezer.ui.components.AddHomeWidgetBottomSheet
import com.asedwa.kawaiideezer.ui.components.CustomizeHomeWidgetBottomSheet
import com.asedwa.kawaiideezer.ui.components.DownloadQualityPickerSheet
import com.asedwa.kawaiideezer.ui.components.FavoritesShuffleWidget
import com.asedwa.kawaiideezer.ui.components.HomeEditHoldIndicatorPill
import com.asedwa.kawaiideezer.ui.components.HomeEditToolbar
import com.asedwa.kawaiideezer.ui.components.HomeEditableItemShell
import com.asedwa.kawaiideezer.ui.components.ImageCropperDialog
import com.asedwa.kawaiideezer.ui.components.LibrarySummaryWidget
import com.asedwa.kawaiideezer.ui.components.LuckyPlaylistWidget
import com.asedwa.kawaiideezer.ui.components.MostPlayedWidget
import com.asedwa.kawaiideezer.ui.components.PlaylistAppearanceSheet
import com.asedwa.kawaiideezer.ui.components.RecentPlaylistsWidget
import com.asedwa.kawaiideezer.ui.components.defaultTitleForHomeKind
import com.asedwa.kawaiideezer.ui.components.homeEditHoldTrigger
import com.asedwa.kawaiideezer.ui.components.LibraryPlaylistActionsSheet
import com.asedwa.kawaiideezer.ui.components.LibraryQuickAccessCard
import com.asedwa.kawaiideezer.ui.components.LibraryViewSheet
import com.asedwa.kawaiideezer.ui.components.label
import uniffi.plasmawave_core.FfiHomeWidgetItem
import uniffi.plasmawave_core.FfiLibrarySortOrder
import uniffi.plasmawave_core.FfiLibraryViewMode
import uniffi.plasmawave_core.FfiPlaylistCardForm
import uniffi.plasmawave_core.FfiPlaylistAppearance
import uniffi.plasmawave_core.FfiAlbum
import uniffi.plasmawave_core.FfiTrack

private val LIBRARY_BLOCK_KINDS = setOf("lib_flow", "lib_downloads", "lib_device_music", "lib_playlists")

private enum class PlaylistFilter(val label: String) { ALL("Tümü"), DEEZER("Deezer"), LOCAL("Bu cihaz"), PINNED("Sabitlenenler") }

@Composable
fun LibraryScreen(
    viewModel: MainViewModel,
    onPlaylistClick: (FfiPlaylist) -> Unit,
    modifier: Modifier = Modifier,
    onAlbumClick: (FfiAlbum) -> Unit = {},
    onSavedAlbumsClick: () -> Unit = {}
) {
    val savedAlbums by viewModel.savedAlbums.collectAsState()
    val localPlaylists by viewModel.playlists.collectAsState()
    val deezerPlaylists by viewModel.deezerPlaylists.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val deezerFavorites by viewModel.deezerFavorites.collectAsState()
    val downloadedTracks by viewModel.downloadedTracks.collectAsState()
    val localTracks by viewModel.localTracks.collectAsState()
    val localScanBusy by viewModel.localScanBusy.collectAsState()
    val downloadsLibraryPinned by viewModel.downloadsLibraryPinned.collectAsState()
    val downloadsQuickAccessPinned by viewModel.downloadsQuickAccessPinned.collectAsState()
    val currentTrackId by viewModel.playbackManager.currentTrackId.collectAsState()
    val pins by viewModel.pins.collectAsState()
    val deezerUser by viewModel.deezerUser.collectAsState()
    val flowLibraryPinned by viewModel.flowLibraryPinned.collectAsState()
    val flowQuickAccessPinned by viewModel.flowQuickAccessPinned.collectAsState()
    val flowLoading by viewModel.flowLoading.collectAsState()
    val deezerBusy by viewModel.deezerBusy.collectAsState()
    val deezerLoginError by viewModel.deezerLoginError.collectAsState()
    val loading by viewModel.deezerLibraryLoading.collectAsState()
    val librarySyncWithQuick by viewModel.librarySyncWithQuick.collectAsState()
    val quickCardStyle by viewModel.quickCardStyle.collectAsState()
    val quickCardScale by viewModel.quickCardScale.collectAsState()
    val quickIconScale by viewModel.quickIconScale.collectAsState()
    val quickCardShape by viewModel.quickCardShape.collectAsState()
    val quickCardLayout by viewModel.quickCardLayout.collectAsState()
    val quickCardContentMode by viewModel.quickCardContentMode.collectAsState()
    val libraryCardStyle by viewModel.libraryCardStyle.collectAsState()
    val libraryCardScale by viewModel.libraryCardScale.collectAsState()
    val libraryIconScale by viewModel.libraryIconScale.collectAsState()
    val libraryCardShape by viewModel.libraryCardShape.collectAsState()
    val libraryCardLayout by viewModel.libraryCardLayout.collectAsState()
    val libraryCardContentMode by viewModel.libraryCardContentMode.collectAsState()
    val effectiveStyle = if (librarySyncWithQuick) quickCardStyle else libraryCardStyle
    val effectiveCardScale = if (librarySyncWithQuick) quickCardScale else libraryCardScale
    val effectiveIconScale = if (librarySyncWithQuick) quickIconScale else libraryIconScale
    val effectiveShape = if (librarySyncWithQuick) quickCardShape else libraryCardShape
    val effectiveLayout = if (librarySyncWithQuick) quickCardLayout else libraryCardLayout
    val effectiveContentMode = if (librarySyncWithQuick) quickCardContentMode else libraryCardContentMode
    val context = LocalContext.current
    var hasAudioPerm by remember { mutableStateOf(viewModel.hasLocalAudioPermission(context)) }
    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted
        if (granted) {
            viewModel.scanDeviceMusic()
        }
    }
    val requestAudioScan = {
        if (hasAudioPerm || viewModel.hasLocalAudioPermission(context)) {
            hasAudioPerm = true
            viewModel.scanDeviceMusic()
        } else {
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            audioPermLauncher.launch(perm)
        }
    }
    val colors = LocalPlasmaColors.current
    var filter by rememberSaveable { mutableStateOf(PlaylistFilter.ALL) }
    // Görünüm tercihleri (mod, sütun, sıralama, bölümler) Rust çekirdeğinde saklanır.
    val viewPrefs by viewModel.libraryViewPrefs.collectAsState()
    val viewMode = viewPrefs.mode
    val grid = viewMode != FfiLibraryViewMode.LIST
    val sort = remember(viewPrefs.sort) {
        runCatching { LibraryPlaylistSort.valueOf(viewPrefs.sort.name) }.getOrDefault(LibraryPlaylistSort.DEFAULT)
    }
    var showViewSheet by remember { mutableStateOf(false) }
    var actionsTargetId by remember { mutableStateOf<String?>(null) }
    var downloadQualityTarget by remember { mutableStateOf<FfiPlaylist?>(null) }
    val defaultDownloadQuality by viewModel.downloadQuality.collectAsState()
    LaunchedEffect(viewPrefs.showSourceChips) { if (!viewPrefs.showSourceChips) filter = PlaylistFilter.ALL }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var createOnDeezer by remember(deezerUser) { mutableStateOf(deezerUser != null) }
    var showLogin by remember { mutableStateOf(false) }
    if (showLogin) {
        LaunchedEffect(deezerUser) { if (deezerUser != null) showLogin = false }
        DeezerLoginDialog(busy = deezerBusy, error = deezerLoginError, onDismiss = { showLogin = false }, onLogin = viewModel::connectDeezerArl)
    }
    val liked = if (favorites.isNotEmpty()) FfiPlaylist(LOCAL_FAVORITES_ID, "Beğenilen Şarkılar", null, true,
        favorites.size.toUInt(), null, "real") else null
    val deezerLiked = if (deezerUser != null || deezerFavorites.isNotEmpty()) FfiPlaylist(DEEZER_FAVORITES_ID, "Deezer • Sevdiğim Şarkılar", null, false,
        deezerFavorites.size.toUInt(), null, "real") else null
    val downloadedPlaylist = remember(downloadedTracks) {
        FfiPlaylist(
            id = LOCAL_DOWNLOADS_ID,
            name = "İndirilen Müzikler",
            description = "Cihaza indirilen çevrimdışı şarkılar",
            isLocal = true,
            trackCount = downloadedTracks.size.toUInt(),
            artworkUrl = downloadedTracks.firstOrNull()?.artworkUrl,
            origin = "real"
        )
    }
    val deviceMusicPlaylist = remember(localTracks) {
        FfiPlaylist(
            id = LOCAL_DEVICE_MUSIC_ID,
            name = "Cihazdaki Müzikler",
            description = "Telefondaki yerel ses dosyaları",
            isLocal = true,
            trackCount = localTracks.size.toUInt(),
            artworkUrl = localTracks.firstOrNull()?.artworkUrl,
            origin = "real"
        )
    }
    val entries = remember(localPlaylists, deezerPlaylists, liked, deezerLiked) {
        listOfNotNull(deezerLiked, liked).map { LibraryPlaylistEntry(it, addedAt = null) } + deezerPlaylists +
            localPlaylists.filter { it.origin != "development_fixture" }.map { LibraryPlaylistEntry(it, it.id.removePrefix("local:").toLongOrNull()) }
    }.distinctBy { it.playlist.id }
    val pinnedIds = remember(pins) { pins.map { it.id }.toSet() }
    val visible = remember(entries, sort, filter, query, pinnedIds) {
        sortLibraryPlaylists(entries.filter { entry ->
            entry.playlist.name.contains(query.trim(), ignoreCase = true) && when (filter) {
                PlaylistFilter.ALL -> true
                PlaylistFilter.DEEZER -> !entry.playlist.isLocal
                PlaylistFilter.LOCAL -> entry.playlist.isLocal
                PlaylistFilter.PINNED -> "playlist:${entry.playlist.id}" in pinnedIds
            }
        }, sort)
    }

    val showFlow = remember(flowLibraryPinned, deezerUser, filter, query) {
        flowLibraryPinned && deezerUser != null &&
            (filter == PlaylistFilter.ALL || filter == PlaylistFilter.DEEZER || filter == PlaylistFilter.PINNED) &&
            (query.isBlank() || "deezer flow".contains(query.trim(), ignoreCase = true) || "flow".contains(query.trim(), ignoreCase = true))
    }

    val showDownloadsCard = remember(downloadsLibraryPinned, filter, query, downloadedTracks) {
        val matchesQuery = query.isBlank() ||
            "indirilen müzikler".contains(query.trim(), ignoreCase = true) ||
            "indirilenler".contains(query.trim(), ignoreCase = true)
        matchesQuery && when (filter) {
            PlaylistFilter.LOCAL -> true
            PlaylistFilter.ALL, PlaylistFilter.PINNED -> downloadsLibraryPinned
            PlaylistFilter.DEEZER -> false
        }
    }

    val showDeviceMusicCard = remember(filter, query, localTracks, pinnedIds) {
        val matchesQuery = query.isBlank() ||
            "cihazdaki müzikler".contains(query.trim(), ignoreCase = true) ||
            "yerel".contains(query.trim(), ignoreCase = true)
        matchesQuery && when (filter) {
            PlaylistFilter.LOCAL -> true
            PlaylistFilter.ALL -> localTracks.isNotEmpty()
            PlaylistFilter.PINNED -> "playlist:$LOCAL_DEVICE_MUSIC_ID" in pinnedIds
            PlaylistFilter.DEEZER -> false
        }
    }

    val filteredDownloadedTracks = remember(downloadedTracks, query) {
        val q = query.trim()
        if (q.isBlank()) downloadedTracks else downloadedTracks.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
    }

    // --- Library layout & edit mode (Rust is the source of truth for widgets/appearance) ---
    val libraryLayout by viewModel.libraryLayout.collectAsState()
    val libraryLayoutLoaded by viewModel.libraryLayoutLoaded.collectAsState()
    val canUndoLibraryLayout by viewModel.canUndoLibraryLayout.collectAsState()
    val appearances by viewModel.playlistAppearances.collectAsState()
    val coverVersion by viewModel.playlistCoverVersion.collectAsState()
    val recentPlaylistRecords by viewModel.recentPlaylists.collectAsState()
    val mostPlayedTracks by viewModel.mostPlayedTracks.collectAsState()
    val storageBreakdown by viewModel.storageBreakdown.collectAsState()
    val holdSeconds by viewModel.homeEditHoldSeconds.collectAsState()
    val haptics = LocalHapticFeedback.current
    var isEditMode by rememberSaveable { mutableStateOf(false) }
    var holdProgress by remember { mutableStateOf<Float?>(null) }
    var showAddWidget by remember { mutableStateOf(false) }
    var customizingId by remember { mutableStateOf<String?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var appearanceTargetId by remember { mutableStateOf<String?>(null) }
    var coverTargetId by remember { mutableStateOf<String?>(null) }
    var cropUri by remember { mutableStateOf<Uri?>(null) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    var dragLayout by remember { mutableStateOf(libraryLayout) }
    val activeLayout = if (draggingId != null) dragLayout else libraryLayout
    BackHandler(enabled = isEditMode) {
        isEditMode = false
        showAddWidget = false
        customizingId = null
    }
    fun enterEditMode() {
        if (!isEditMode) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            isEditMode = true
        }
    }
    val gridState = rememberLazyGridState()
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && coverTargetId != null) cropUri = uri else coverTargetId = null
    }
    fun coverUrlFor(playlistId: String): String? =
        viewModel.playlistCoverUrl(appearances[playlistId], coverVersion)
    val entriesById = remember(entries) { entries.associateBy { it.playlist.id } }
    val enabledLayout = remember(activeLayout) { activeLayout.filter { it.enabled } }
    val showExtraWidgets = filter == PlaylistFilter.ALL && query.isBlank()
    val allFavorites = remember(favorites, deezerFavorites) { (deezerFavorites + favorites).distinctBy { it.id } }

    // Hızlı erişim satırı: favoriler, Flow ve İndirilenler ızgaradan çıkarılıp üstte büyük kart olur.
    val quickAccessActive = viewPrefs.showQuickAccess && filter == PlaylistFilter.ALL && query.isBlank() && !isEditMode
    val quickFlow = quickAccessActive && showFlow && enabledLayout.any { it.kind == "lib_flow" }
    val quickDownloads = quickAccessActive && showDownloadsCard && enabledLayout.any { it.kind == "lib_downloads" }
    val quickFavorites = if (quickAccessActive && enabledLayout.any { it.kind == "lib_playlists" }) listOfNotNull(deezerLiked, liked) else emptyList()
    val quickIds = remember(quickFavorites) { quickFavorites.map { it.id }.toSet() }
    val pinnedSectionActive = viewPrefs.showPinnedSection && filter == PlaylistFilter.ALL && query.isBlank()
    val pinnedVisible = remember(visible, pinnedIds, quickIds, pinnedSectionActive) {
        if (!pinnedSectionActive) emptyList()
        else visible.filter { "playlist:${it.playlist.id}" in pinnedIds && it.playlist.id !in quickIds }
    }
    val restVisible = remember(visible, pinnedVisible, quickIds) {
        val pinnedSet = pinnedVisible.map { it.playlist.id }.toSet()
        visible.filter { it.playlist.id !in quickIds && it.playlist.id !in pinnedSet }
    }
    // Separates the playlist grid from the horizontal saved-albums row above it.
    val showPlaylistsHeader = showExtraWidgets && enabledLayout.any { it.kind == "lib_saved_albums" }
    if (enabledLayout.any { it.kind == "lib_summary" }) {
        LaunchedEffect(Unit) { viewModel.refreshStorageBreakdown() }
    }

    val customizingItem = customizingId?.let { id -> libraryLayout.find { it.instanceId == id } }
    if (showAddWidget) {
        AddHomeWidgetBottomSheet(
            catalog = viewModel.libraryWidgetCatalog,
            activeLayout = libraryLayout,
            onAddKind = { kind ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.addLibraryWidget(kind)
            },
            onDismiss = { showAddWidget = false },
            sheetTitle = "Kitaplığa Öğe Ekle",
            sheetSubtitle = "Kitaplığına yeni widget'lar veya bölümler ekle."
        )
    }
    if (customizingItem != null) {
        CustomizeHomeWidgetBottomSheet(
            item = customizingItem,
            catalogEntry = viewModel.libraryWidgetCatalog.find { it.kind == customizingItem.kind },
            onApplyPatch = { patch -> viewModel.customizeLibraryWidget(customizingItem.instanceId, patch) },
            onDismiss = { customizingId = null }
        )
    }
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Kitaplığı Sıfırla", fontWeight = FontWeight.Bold) },
            text = { Text("Widget sırası, eklenen widget'lar ve stilleri varsayılana döner. Liste görünümleri ve kapaklar korunur.") },
            confirmButton = {
                Button(onClick = { viewModel.resetLibraryLayout(); showResetConfirm = false }) { Text("Sıfırla") }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("İptal") } }
        )
    }
    if (showViewSheet) {
        LibraryViewSheet(
            prefs = viewPrefs,
            onChange = viewModel::updateLibraryViewPrefs,
            onReset = viewModel::resetLibraryViewPrefs,
            sortDateAvailable = entries.any { it.addedAt != null },
            onDismiss = { showViewSheet = false }
        )
    }
    val actionsTarget = actionsTargetId?.let { id -> entriesById[id]?.playlist }
    if (actionsTarget != null) {
        val canDownloadPlaylist = deezerUser != null && !actionsTarget.isLocal
        LibraryPlaylistActionsSheet(
            title = actionsTarget.name,
            pinned = "playlist:${actionsTarget.id}" in pinnedIds,
            onOpen = { onPlaylistClick(actionsTarget) },
            onEditAppearance = { appearanceTargetId = actionsTarget.id },
            onTogglePin = { viewModel.togglePinnedPlaylist(actionsTarget) },
            onDownload = if (canDownloadPlaylist) ({ downloadQualityTarget = actionsTarget }) else null,
            onDismiss = { actionsTargetId = null }
        )
    }
    downloadQualityTarget?.let { target ->
        DownloadQualityPickerSheet(
            title = target.name,
            trackCount = target.trackCount.toInt(),
            defaultQuality = defaultDownloadQuality,
            onConfirm = { chosen -> viewModel.downloadDeezerPlaylistById(target, chosen) },
            onDismiss = { downloadQualityTarget = null }
        )
    }
    val appearanceTarget = appearanceTargetId?.let { id ->
        entriesById[id]?.playlist ?: listOf(downloadedPlaylist, deviceMusicPlaylist).firstOrNull { it.id == id }
    }
    if (appearanceTarget != null) {
        val current = appearances[appearanceTarget.id] ?: FfiPlaylistAppearance(
            playlistId = appearanceTarget.id, form = FfiPlaylistCardForm.DEFAULT, style = null, customCoverFile = null
        )
        PlaylistAppearanceSheet(
            playlist = appearanceTarget,
            appearance = current,
            coverUrl = coverUrlFor(appearanceTarget.id) ?: appearanceTarget.artworkUrl,
            gridMode = grid,
            canEditDetails = viewModel.isEditablePlaylist(appearanceTarget),
            canEditCover = viewModel.isEditablePlaylist(appearanceTarget) ||
                appearanceTarget.id == LOCAL_DOWNLOADS_ID || appearanceTarget.id == LOCAL_DEVICE_MUSIC_ID,
            hasCustomCover = current.customCoverFile != null,
            onChange = viewModel::setPlaylistAppearance,
            onRename = { viewModel.renamePlaylist(appearanceTarget, it) },
            onPickCover = {
                coverTargetId = appearanceTarget.id
                viewModel.ensurePlaylistCoverDir()
                pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onRemoveCover = { viewModel.removePlaylistCover(appearanceTarget.id) },
            onReset = { viewModel.resetPlaylistAppearance(appearanceTarget.id) },
            onDismiss = { appearanceTargetId = null }
        )
    }
    val cropTarget = coverTargetId
    val pendingCrop = cropUri
    if (cropTarget != null && pendingCrop != null) {
        ImageCropperDialog(
            imageUri = pendingCrop,
            targetFileName = "playlist_covers/" + viewModel.playlistCoverFileName(cropTarget),
            titleText = "Kapağı Kırp ve Konumlandır",
            onDismiss = { cropUri = null; coverTargetId = null },
            onCroppedSaved = {
                viewModel.onPlaylistCoverSaved(cropTarget)
                cropUri = null
                coverTargetId = null
            }
        )
    }

    val isCompactHorizontal = viewMode == FfiLibraryViewMode.COMPACT &&
        effectiveContentMode != QuickCardContentMode.IMAGE_ONLY
    val gridColumns = when (viewMode) {
        FfiLibraryViewMode.LIST -> 1
        FfiLibraryViewMode.GRID -> viewPrefs.gridColumns.toInt().coerceIn(2, 4)
        FfiLibraryViewMode.COMPACT -> if (isCompactHorizontal) {
            when {
                effectiveCardScale <= 0.78f -> 3
                effectiveCardScale >= 1.18f -> 1
                else -> 2
            }
        } else {
            when {
                effectiveCardScale <= 0.65f -> 5
                effectiveCardScale <= 0.82f -> 4
                effectiveCardScale >= 1.18f -> 2
                else -> 3
            }
        }
    }
    // Hızlı erişim satırı veriler yüklendikten sonra eklenince ızgara onun altına kaymasın.
    val quickRowVisible = quickFavorites.isNotEmpty() || quickFlow || quickDownloads
    LaunchedEffect(quickRowVisible) {
        if (quickRowVisible && gridState.firstVisibleItemIndex <= 1) gridState.scrollToItem(0)
    }
    val nothingVisible = visible.isEmpty() && quickFavorites.isEmpty() && !showFlow && !showDownloadsCard && !showDeviceMusicCard &&
        (filter != PlaylistFilter.LOCAL || filteredDownloadedTracks.isEmpty())

    Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(horizontal = PageEdge)) {
        Spacer(Modifier.height(16.dp))
        if (isEditMode) {
            HomeEditToolbar(
                canUndo = canUndoLibraryLayout,
                onAddWidgetClick = { showAddWidget = true },
                onUndoClick = { viewModel.undoLibraryLayoutChange() },
                onResetClick = { showResetConfirm = true },
                onDoneClick = { isEditMode = false }
            )
            Text(
                "Widget'ları sırala veya özelleştir; bir listeye dokunarak boyutunu, şeklini, adını ve kapağını düzenle.",
                style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (colors.legacyUiMode) MaterialTheme.colorScheme.primary else colors.cardPressed),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    deezerUser?.name?.take(1)?.uppercase() ?: "P",
                    color = if (colors.legacyUiMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Text("Kitaplığın", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
            IconButton(onClick = { showSearch = !showSearch; if (!showSearch) query = "" }) { Icon(Icons.Default.Search, contentDescription = "Kitaplıkta ara") }
            IconButton(onClick = { showCreate = true }) { Icon(Icons.Default.Add, contentDescription = "Yeni çalma listesi") }
        }
        if (showSearch) OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, placeholder = { Text("Kitaplığında ara") }, singleLine = true, shape = RoundedCornerShape(12.dp))
        if (viewPrefs.showSourceChips) {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                items(PlaylistFilter.entries) { option -> FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option.label) }) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                // The button's own padding would push its icon off the page edge.
                TextButton(onClick = { showViewSheet = true }, modifier = Modifier.offset(x = (-12).dp)) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  ${if (viewPrefs.sort == FfiLibrarySortOrder.DEFAULT) "Sıralama: Varsayılan" else viewPrefs.sort.label()}", maxLines = 1)
                }
            }
            IconButton(onClick = { showViewSheet = true }) {
                Icon(Icons.Default.Tune, contentDescription = "Görünümü özelleştir")
            }
        }
        if (filter == PlaylistFilter.LOCAL) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                shape = RoundedCornerShape(10.dp),
                color = colors.card,
                border = androidx.compose.foundation.BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (hasAudioPerm) Icons.Default.LibraryMusic else Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (hasAudioPerm) "Cihazdaki Müzikler (${localTracks.size})" else "Cihazdaki müzikleri tara",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (hasAudioPerm) "Telefonundaki şarkıları yenilemek için dokun" else "Telefondaki şarkıları dinlemek için ses izni ver",
                            style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (localScanBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        FilledTonalButton(
                            onClick = requestAudioScan,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                if (hasAudioPerm) Icons.Default.Refresh else Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (hasAudioPerm) "Yenile" else "Tara", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(gridColumns),
            modifier = Modifier
                .fillMaxSize()
                .homeEditHoldTrigger(
                    enabled = !isEditMode,
                    holdDurationMs = holdSeconds * 1_000L,
                    // A card long-press opens its edit sheet; don't also start edit mode then.
                    onHoldProgress = { holdProgress = it?.takeIf { appearanceTargetId == null && actionsTargetId == null } },
                    onTriggered = { if (appearanceTargetId == null && actionsTargetId == null) enterEditMode() }
                ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(if (!grid) 0.dp else if (isCompactHorizontal) 8.dp else 14.dp),
            contentPadding = PaddingValues(bottom = bottomBarClearance(24.dp))
        ) {
            val fullSpan: (LazyGridItemSpanScope) -> GridItemSpan = { GridItemSpan(it.maxLineSpan) }

            fun LazyGridItemSpanScope.spanFor(playlistId: String): GridItemSpan =
                when (appearances[playlistId]?.form) {
                    // A horizontal card needs two square-grid cells to stay readable.
                    FfiPlaylistCardForm.RECTANGLE ->
                        GridItemSpan(if (isCompactHorizontal) 1 else minOf(2, maxLineSpan))
                    FfiPlaylistCardForm.BANNER -> GridItemSpan(maxLineSpan)
                    else -> GridItemSpan(1)
                }

            fun LazyGridScope.playlistItems(editMode: Boolean, list: List<LibraryPlaylistEntry> = visible) {
                items(
                    list,
                    key = { it.playlist.id },
                    span = { entry -> spanFor(entry.playlist.id) }
                ) { entry ->
                    PlaylistCell(
                        playlist = entry.playlist,
                        pinned = "playlist:${entry.playlist.id}" in pinnedIds,
                        viewModel = viewModel,
                        onClick = onPlaylistClick,
                        grid = grid,
                        cardStyle = effectiveStyle,
                        cardShape = effectiveShape,
                        contentMode = effectiveContentMode,
                        cardScale = effectiveCardScale,
                        iconScale = effectiveIconScale,
                        compactHorizontal = isCompactHorizontal,
                        appearance = appearances[entry.playlist.id],
                        customCoverUrl = coverUrlFor(entry.playlist.id),
                        editMode = editMode,
                        onEditAppearance = { appearanceTargetId = entry.playlist.id },
                        showMenuButton = editMode || viewMode == FfiLibraryViewMode.COMPACT,
                        showSubtitle = viewPrefs.showSubtitles,
                        onLongPress = if (!editMode && viewMode != FfiLibraryViewMode.COMPACT) {
                            { actionsTargetId = entry.playlist.id }
                        } else null
                    )
                }
            }

            @Composable
            fun ExtraWidget(item: FfiHomeWidgetItem) {
                when (item.kind) {
                    "lib_summary" -> LibrarySummaryWidget(
                        item = item,
                        playlistCount = entries.size,
                        trackCount = entries.sumOf { it.playlist.trackCount.toLong() },
                        favoriteCount = allFavorites.size,
                        storageBytes = storageBreakdown.totalBytes
                    )
                    "lib_favorites_shuffle" -> FavoritesShuffleWidget(item, allFavorites.size) {
                        if (allFavorites.isNotEmpty()) viewModel.playbackManager.playTrackList(allFavorites.shuffled(), 0)
                    }
                    "lib_lucky_playlist" -> LuckyPlaylistWidget(item, entries.size) {
                        entries.randomOrNull()?.let { onPlaylistClick(it.playlist) }
                    }
                    "lib_most_played" -> MostPlayedWidget(item, mostPlayedTracks, currentTrackId) { tracks, index ->
                        viewModel.playbackManager.playTrackList(tracks, index)
                    }
                    "lib_saved_albums" -> SavedAlbumsBlock(savedAlbums, onAlbumClick, onHeaderClick = onSavedAlbumsClick)
                    "lib_recent_playlists" -> RecentPlaylistsWidget(
                        item = item,
                        playlists = recentPlaylistRecords.mapNotNull { entriesById[it.playlistId]?.playlist },
                        coverFor = { coverUrlFor(it.id) ?: it.artworkUrl },
                        onOpen = onPlaylistClick
                    )
                }
            }

            if (isEditMode) {
                enabledLayout.forEachIndexed { idx, widget ->
                    item(key = widget.instanceId, span = fullSpan) {
                        val isDraggingThis = draggingId == widget.instanceId
                        HomeEditableItemShell(
                            item = widget,
                            title = defaultTitleForHomeKind(widget.kind),
                            indexInLayout = idx,
                            totalCount = enabledLayout.size,
                            isEditMode = true,
                            holdDurationMs = holdSeconds * 1_000L,
                            allowHoldOnShell = false,
                            dragKey = gridState,
                            isDraggingThis = isDraggingThis,
                            dragOffsetY = if (isDraggingThis) dragDeltaY else 0f,
                            onHoldProgress = {},
                            onEnterEditMode = {},
                            onDragStart = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragLayout = libraryLayout
                                draggingId = widget.instanceId
                                dragDeltaY = 0f
                            },
                            onDragDeltaY = { dy ->
                                val activeId = draggingId ?: return@HomeEditableItemShell
                                val live = dragLayout.filter { it.enabled }
                                var next = dragDeltaY + dy
                                val visibleInfo = gridState.layoutInfo.visibleItemsInfo
                                val cur = visibleInfo.find { it.key == activeId }
                                val curIdx = live.indexOfFirst { it.instanceId == activeId }
                                if (cur != null && curIdx >= 0) {
                                    val center = cur.offset.y + cur.size.height / 2f + next
                                    val neighbourIdx = if (next > 0f) curIdx + 1 else curIdx - 1
                                    val neighbour = live.getOrNull(neighbourIdx)
                                    val info = neighbour?.let { n -> visibleInfo.find { it.key == n.instanceId } }
                                    if (info != null) {
                                        val passed = if (next > 0f) center > info.offset.y + info.size.height * 0.5f
                                        else center < info.offset.y + info.size.height * 0.5f
                                        if (passed) {
                                            val reordered = live.toMutableList().apply { add(neighbourIdx, removeAt(curIdx)) }
                                            dragLayout = reordered + dragLayout.filter { !it.enabled }
                                            next += if (next > 0f) -info.size.height.toFloat() else info.size.height.toFloat()
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                                dragDeltaY = next
                            },
                            onDragEnd = {
                                val finalOrder = dragLayout.map { it.instanceId }
                                draggingId = null
                                dragDeltaY = 0f
                                viewModel.reorderLibraryWidgets(finalOrder)
                            },
                            onMoveUp = { viewModel.moveLibraryWidgetStep(widget.instanceId, -1) },
                            onMoveDown = { viewModel.moveLibraryWidgetStep(widget.instanceId, 1) },
                            onCustomize = { customizingId = widget.instanceId },
                            onRemove = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.removeLibraryWidget(widget.instanceId)
                            },
                            modifier = if (draggingId != null) Modifier else Modifier.animateItem()
                        ) {
                            if (widget.kind in LIBRARY_BLOCK_KINDS) {
                                Text(
                                    viewModel.libraryWidgetCatalog.find { it.kind == widget.kind }?.description.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                                )
                            } else {
                                Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) { ExtraWidget(widget) }
                            }
                        }
                    }
                    if (widget.kind == "lib_playlists") playlistItems(editMode = true)
                }
                item(key = "library_edit_add", span = fullSpan) {
                    OutlinedButton(
                        onClick = { showAddWidget = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                    ) {
                        Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Yeni Widget veya Bölüm Ekle", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                if (quickRowVisible) {
                    item(key = "library_quick_access", span = fullSpan) {
                        val quickEntries = buildList<@Composable (Modifier) -> Unit> {
                            quickFavorites.forEach { fav ->
                                add { mod ->
                                    LibraryQuickAccessCard(
                                        title = if (fav.id == DEEZER_FAVORITES_ID) "Sevdiğim Şarkılar" else fav.name,
                                        icon = Icons.Default.Favorite,
                                        modifier = mod,
                                        onClick = { onPlaylistClick(fav) }
                                    )
                                }
                            }
                            if (quickFlow) {
                                add { mod ->
                                    LibraryQuickAccessCard(
                                        title = "Deezer Flow",
                                        icon = Icons.Default.AllInclusive,
                                        modifier = mod,
                                        loading = flowLoading,
                                        onChangeVariety = viewModel::openFlowPicker,
                                        onClick = { viewModel.startFlow() }
                                    )
                                }
                            }
                            if (quickDownloads) {
                                add { mod ->
                                    LibraryQuickAccessCard(
                                        title = "İndirilenler",
                                        icon = Icons.Default.DownloadDone,
                                        modifier = mod,
                                        onClick = { onPlaylistClick(downloadedPlaylist) }
                                    )
                                }
                            }
                        }
                        if (quickEntries.size <= 3) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                quickEntries.forEach { render -> render(Modifier.weight(1f)) }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                quickEntries.chunked(2).forEach { rowItems ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowItems.forEach { render -> render(Modifier.weight(1f)) }
                                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
                if (libraryLayoutLoaded && enabledLayout.isEmpty()) {
                    item(key = "library_empty_recovery", span = fullSpan) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = colors.card),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).clickable { enterEditMode() }
                        ) {
                            Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Widgets, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(8.dp))
                                Text("Kitaplığın Boş", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                                Text("Widget eklemek için dokun veya basılı tut", style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                enabledLayout.forEach { widget ->
                    when (widget.kind) {
                        "lib_flow" -> if (showFlow && !quickFlow) item(key = "flow:deezer") {
                            if (grid) FlowGridCell(
                                viewModel = viewModel,
                                isQuickAccessPinned = flowQuickAccessPinned,
                                isLoading = flowLoading,
                                cardStyle = effectiveStyle,
                                cardShape = effectiveShape,
                                contentMode = effectiveContentMode,
                                cardScale = effectiveCardScale,
                                iconScale = effectiveIconScale,
                                compactHorizontal = isCompactHorizontal
                            ) else FlowListCell(
                                viewModel = viewModel,
                                isQuickAccessPinned = flowQuickAccessPinned,
                                isLoading = flowLoading,
                                cardStyle = effectiveStyle,
                                cardShape = effectiveShape,
                                contentMode = effectiveContentMode,
                                cardScale = effectiveCardScale,
                                iconScale = effectiveIconScale
                            )
                        }
                        "lib_downloads" -> if (showDownloadsCard && !quickDownloads) item(
                            key = "downloads:local",
                            span = { if (grid) spanFor(LOCAL_DOWNLOADS_ID) else GridItemSpan(1) }
                        ) {
                            if (grid) DownloadsGridCell(
                                playlist = downloadedPlaylist,
                                downloadedTracks = downloadedTracks,
                                isLibraryPinned = downloadsLibraryPinned,
                                isQuickAccessPinned = downloadsQuickAccessPinned,
                                viewModel = viewModel,
                                onClick = { onPlaylistClick(downloadedPlaylist) },
                                cardStyle = effectiveStyle,
                                cardShape = effectiveShape,
                                contentMode = effectiveContentMode,
                                cardScale = effectiveCardScale,
                                iconScale = effectiveIconScale,
                                compactHorizontal = isCompactHorizontal,
                                appearance = appearances[LOCAL_DOWNLOADS_ID],
                                customCoverUrl = coverUrlFor(LOCAL_DOWNLOADS_ID),
                                onEditAppearance = { appearanceTargetId = LOCAL_DOWNLOADS_ID }
                            ) else DownloadsListCell(
                                playlist = downloadedPlaylist,
                                downloadedTracks = downloadedTracks,
                                isLibraryPinned = downloadsLibraryPinned,
                                isQuickAccessPinned = downloadsQuickAccessPinned,
                                viewModel = viewModel,
                                onClick = { onPlaylistClick(downloadedPlaylist) },
                                cardStyle = effectiveStyle,
                                cardShape = effectiveShape,
                                contentMode = effectiveContentMode,
                                cardScale = effectiveCardScale,
                                iconScale = effectiveIconScale,
                                customCoverUrl = coverUrlFor(LOCAL_DOWNLOADS_ID),
                                onEditAppearance = { appearanceTargetId = LOCAL_DOWNLOADS_ID }
                            )
                        }
                        "lib_device_music" -> if (showDeviceMusicCard) item(
                            key = "device_music:local",
                            span = { if (grid) spanFor(LOCAL_DEVICE_MUSIC_ID) else GridItemSpan(1) }
                        ) {
                            PlaylistCell(
                                playlist = deviceMusicPlaylist,
                                pinned = "playlist:$LOCAL_DEVICE_MUSIC_ID" in pinnedIds,
                                viewModel = viewModel,
                                onClick = onPlaylistClick,
                                grid = grid,
                                cardStyle = effectiveStyle,
                                cardShape = effectiveShape,
                                contentMode = effectiveContentMode,
                                cardScale = effectiveCardScale,
                                iconScale = effectiveIconScale,
                                compactHorizontal = isCompactHorizontal,
                                appearance = appearances[LOCAL_DEVICE_MUSIC_ID],
                                customCoverUrl = coverUrlFor(LOCAL_DEVICE_MUSIC_ID),
                                onEditAppearance = { appearanceTargetId = LOCAL_DEVICE_MUSIC_ID },
                                showSubtitle = viewPrefs.showSubtitles
                            )
                        }
                        "lib_playlists" -> {
                            if (nothingVisible) {
                                item(key = "library_empty_state", span = fullSpan) {
                                    Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        if (loading && entries.isEmpty()) {
                                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                            Spacer(Modifier.height(12.dp))
                                            Text("Kitaplığın yükleniyor…", color = colors.textSecondary)
                                        } else {
                                            Text(if (entries.isEmpty()) "Henüz çalma listesi yok." else "Eşleşen çalma listesi yok.", color = colors.textSecondary)
                                            if (deezerUser == null && entries.isEmpty()) TextButton(onClick = { showLogin = true }) { Text("Deezer hesabını bağla") }
                                        }
                                    }
                                }
                            }
                            if (pinnedVisible.isNotEmpty()) {
                                item(key = "library_pinned_header", span = fullSpan) { LibrarySectionHeader("Sabitlenenler") }
                                playlistItems(editMode = false, list = pinnedVisible)
                                if (restVisible.isNotEmpty()) {
                                    item(key = "library_all_header", span = fullSpan) { LibrarySectionHeader("Tüm listeler") }
                                }
                            }
                            if (pinnedVisible.isEmpty() && restVisible.isNotEmpty() && showPlaylistsHeader) {
                                item(key = "library_playlists_header", span = fullSpan) { LibrarySectionHeader("Çalma listeleri") }
                            }
                            playlistItems(editMode = false, list = restVisible)
                            if (filter == PlaylistFilter.LOCAL && filteredDownloadedTracks.isNotEmpty()) {
                                item(key = "local_downloaded_tracks_header", span = fullSpan) {
                                    DownloadedTracksSectionHeader(
                                        count = filteredDownloadedTracks.size,
                                        onPlayAll = { viewModel.playbackManager.playTrackList(filteredDownloadedTracks, 0) },
                                        onShuffleAll = { viewModel.playbackManager.playTrackList(filteredDownloadedTracks.shuffled(), 0) }
                                    )
                                }
                                itemsIndexed(
                                    filteredDownloadedTracks,
                                    key = { _, track -> "local_dl:${track.id}" },
                                    span = { _, _ -> GridItemSpan(maxLineSpan) }
                                ) { index, track ->
                                    TrackListItem(
                                        track = track,
                                        isPlaying = currentTrackId == track.id,
                                        onClick = { viewModel.playbackManager.playTrackList(filteredDownloadedTracks, index) },
                                        onLongClick = { viewModel.openTrackMenu(track, downloadedPlaylist, index) },
                                        modifier = Modifier.fullBleed()
                                    )
                                }
                            }
                        }
                        else -> if (showExtraWidgets) item(key = widget.instanceId, span = fullSpan) {
                            Box(Modifier.padding(vertical = if (grid) 0.dp else 6.dp)) { ExtraWidget(widget) }
                        }
                    }
                }
            }
        }
    }
    val progress = holdProgress
    if (!isEditMode && progress != null) {
        HomeEditHoldIndicatorPill(
            progress = progress,
            holdSeconds = holdSeconds,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp).zIndex(25f)
        )
    }
    }
    if (showCreate) AlertDialog(onDismissRequest = { showCreate = false }, title = { Text("Yeni çalma listesi") },
        text = { Column {
            OutlinedTextField(newName, { newName = it }, label = { Text("Liste adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !createOnDeezer, onClick = { createOnDeezer = false }, label = { Text("Bu cihaz") })
                if (deezerUser != null) FilterChip(selected = createOnDeezer, onClick = { createOnDeezer = true }, label = { Text("Deezer") })
            }
        } },
        confirmButton = { Button(onClick = { viewModel.createPlaylist(newName.trim(), createOnDeezer); newName = ""; showCreate = false }, enabled = newName.isNotBlank()) { Text("Oluştur") } },
        dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Vazgeç") } })
}

@Composable
private fun SavedAlbumsBlock(
    albums: List<FfiAlbum>,
    onAlbumClick: (FfiAlbum) -> Unit,
    onHeaderClick: () -> Unit = {}
) {
    val colors = LocalPlasmaColors.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onHeaderClick)
                .padding(top = 10.dp, bottom = 6.dp)
        ) {
            Text("Albümler", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (albums.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text("${albums.size}", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
            }
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Tüm albümleri gör",
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        if (albums.isEmpty()) {
            Text(
                "Albüm sayfasındaki ♡ ile albümleri buraya kaydet",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(albums, key = { it.id }) { album ->
                    Column(Modifier.width(120.dp).clickable { onAlbumClick(album) }) {
                        ArtworkImage(
                            url = album.coverUrl,
                            modifier = Modifier.size(120.dp),
                            shape = RoundedCornerShape(10.dp),
                            fallbackTitle = album.title,
                            fallbackArtist = album.artistName
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(album.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(album.artistName, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibrarySectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
    )
}

@Composable
private fun LibrarySpecialCover(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    gradient: Brush,
    cardStyle: QuickCardStyle,
    cardShape: QuickCardShape,
    iconScale: Float,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    val legacyUi = colors.legacyUiMode
    val shape = cardShape.toComposeShape()
    val useThemeAdaptive = cardStyle == QuickCardStyle.THEME_ADAPTIVE
    val iconFraction = (0.44f * iconScale).coerceIn(0.28f, 0.70f)
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (!legacyUi) {
                    Modifier.background(colors.card)
                } else if (useThemeAdaptive) {
                    Modifier
                        .background(Brush.verticalGradient(listOf(primary.copy(alpha = 0.24f), colors.card)))
                        .border(1.dp, colors.border.copy(alpha = 0.65f), shape)
                } else {
                    Modifier.background(gradient)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = if (!legacyUi) MaterialTheme.colorScheme.onSurface else if (useThemeAdaptive) primary else Color.White,
                strokeWidth = 2.5.dp
            )
        } else if (!legacyUi) {
            Icon(
                icon,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize((0.38f * iconScale).coerceIn(0.24f, 0.58f)),
                tint = MaterialTheme.colorScheme.onSurface
            )
        } else if (useThemeAdaptive) {
            Box(
                modifier = Modifier
                    .fillMaxSize(0.58f)
                    .clip(CircleShape)
                    .background(primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize((0.60f * iconScale).coerceIn(0.35f, 0.85f)),
                    tint = primary
                )
            }
        } else {
            Icon(
                icon,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(iconFraction),
                tint = Color.White
            )
        }
    }
}

/** Per-playlist card background; null keeps the existing default look. */
private fun playlistStyleBackground(style: String?, card: Color, primary: Color, shape: Shape): Modifier? = when (style) {
    "CARD" -> Modifier.background(card)
    "TINTED" -> Modifier.background(primary.copy(alpha = 0.20f)).border(1.dp, primary.copy(alpha = 0.35f), shape)
    "OUTLINED" -> Modifier.border(1.5.dp, primary.copy(alpha = 0.65f), shape)
    else -> null
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PlaylistCell(
    playlist: FfiPlaylist,
    pinned: Boolean,
    viewModel: MainViewModel,
    onClick: (FfiPlaylist) -> Unit,
    grid: Boolean,
    cardStyle: QuickCardStyle = QuickCardStyle.THEME_ADAPTIVE,
    cardShape: QuickCardShape = QuickCardShape.ROUNDED,
    contentMode: QuickCardContentMode = QuickCardContentMode.BOTH,
    cardScale: Float = 1.0f,
    iconScale: Float = 1.0f,
    compactHorizontal: Boolean = false,
    appearance: FfiPlaylistAppearance? = null,
    customCoverUrl: String? = null,
    editMode: Boolean = false,
    onEditAppearance: (() -> Unit)? = null,
    showMenuButton: Boolean = true,
    showSubtitle: Boolean = true,
    onLongPress: (() -> Unit)? = null
) {
    // Per-playlist form (Rust-validated) overrides the global Library card layout.
    val form = appearance?.form ?: FfiPlaylistCardForm.DEFAULT
    val compactHorizontal = when (form) {
        FfiPlaylistCardForm.SQUARE -> false
        FfiPlaylistCardForm.RECTANGLE, FfiPlaylistCardForm.BANNER -> true
        FfiPlaylistCardForm.DEFAULT -> compactHorizontal
    }
    val isBanner = form == FfiPlaylistCardForm.BANNER
    val editHandler = onEditAppearance?.takeIf { editMode }
    val handleClick: (FfiPlaylist) -> Unit = { p -> if (editHandler != null) editHandler() else onClick(p) }
    val handleLongClick: () -> Unit = { (onLongPress ?: onEditAppearance)?.invoke() }
    val colors = LocalPlasmaColors.current
    val downloadStatus = LocalDownloadStatus.current
    val isPlaylistDownloaded = playlist.id in downloadStatus.downloadedPlaylistIds
    var showMenu by remember { mutableStateOf(false) }
    var artwork by remember(playlist.id, playlist.artworkUrl, playlist.trackCount, customCoverUrl) {
        mutableStateOf(customCoverUrl ?: playlist.artworkUrl)
    }
    LaunchedEffect(playlist.id, playlist.artworkUrl, playlist.trackCount, customCoverUrl) {
        if (customCoverUrl == null && artwork.isNullOrBlank() && playlist.isLocal && playlist.trackCount > 0u && playlist.id != LOCAL_FAVORITES_ID) {
            artwork = viewModel.getCachedLocalPlaylistArtwork(playlist.id)
        }
    }
    val primary = MaterialTheme.colorScheme.primary
    val shape = cardShape.toComposeShape()
    val styleBackground = playlistStyleBackground(appearance?.style, colors.card, primary, shape)
    val favoritesBrush = remember(primary) {
        Brush.linearGradient(listOf(primary, Color(0xFF5968DF), Color(0xFFA8D7D0)))
    }
    @Composable fun Cover(modifier: Modifier) {
        if (customCoverUrl == null && (playlist.id == LOCAL_FAVORITES_ID || playlist.id == DEEZER_FAVORITES_ID)) {
            LibrarySpecialCover(
                icon = Icons.Default.Favorite,
                contentDescription = playlist.name,
                gradient = favoritesBrush,
                cardStyle = cardStyle,
                cardShape = cardShape,
                iconScale = iconScale,
                modifier = Modifier.playlistCoverSharedElement(playlist.id).then(modifier)
            )
        } else ArtworkImage(url = artwork, modifier = Modifier.playlistCoverSharedElement(playlist.id).then(modifier), fallback = Icons.AutoMirrored.Filled.PlaylistPlay, shape = shape)
    }
    @Composable fun Menu() {
        if (editHandler != null) {
            IconButton(onClick = editHandler, modifier = Modifier.size(if (compactHorizontal) 28.dp else 32.dp)) {
                Icon(Icons.Default.Tune, contentDescription = "Görünümü düzenle", modifier = Modifier.size(if (compactHorizontal) 16.dp else 20.dp), tint = MaterialTheme.colorScheme.primary)
            }
            return
        }
        if (!showMenuButton) return
        Box {
            IconButton(onClick = { showMenu = true }, modifier = Modifier.size(if (compactHorizontal) 28.dp else 32.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Liste seçenekleri", modifier = Modifier.size(if (compactHorizontal) 16.dp else 20.dp), tint = colors.textSecondary)
            }
            if (showMenu) {
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (onEditAppearance != null) {
                        DropdownMenuItem(text = { Text("Düzenle") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) }, onClick = { showMenu = false; onEditAppearance() })
                    }
                    DropdownMenuItem(text = { Text(if (pinned) "Ana sayfadan kaldır" else "Ana sayfaya sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) }, onClick = { viewModel.togglePinnedPlaylist(playlist); showMenu = false })
                }
            }
        }
    }
    val legacyUi = colors.legacyUiMode
    if (grid) {
        if (compactHorizontal) {
            val cardHeight = if (isBanner) 96.dp else (58.dp * cardScale).coerceIn(44.dp, 76.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .clip(shape)
                    .then(styleBackground ?: Modifier.background(colors.card))
                    .then(if (legacyUi && styleBackground == null) Modifier.border(1.dp, colors.border.copy(alpha = 0.6f), shape) else Modifier)
                    .combinedClickable(onClick = { handleClick(playlist) }, onLongClick = handleLongClick),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (contentMode != QuickCardContentMode.TITLE_ONLY) {
                    Cover(Modifier.size(cardHeight))
                }
                Text(
                    playlist.name,
                    modifier = Modifier.weight(1f).padding(start = if (contentMode == QuickCardContentMode.TITLE_ONLY) 12.dp else 10.dp, end = 2.dp),
                    style = if (isBanner) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Menu()
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    // Without a card behind it, the rounded corner would only cut into the label.
                    .then(if (styleBackground != null) Modifier.clip(shape).then(styleBackground).padding(6.dp) else Modifier)
                    .combinedClickable(onClick = { handleClick(playlist) }, onLongClick = handleLongClick)
            ) {
                if (contentMode == QuickCardContentMode.TITLE_ONLY) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(shape)
                            .then(
                                if (legacyUi) {
                                    Modifier
                                        .background(Brush.verticalGradient(listOf(primary.copy(alpha = 0.24f), colors.card)))
                                        .border(1.dp, colors.border.copy(alpha = 0.65f), shape)
                                } else {
                                    Modifier.background(colors.card)
                                }
                            )
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            playlist.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Cover(Modifier.fillMaxWidth().aspectRatio(1f))
                }
                if (contentMode == QuickCardContentMode.BOTH) {
                    Spacer(Modifier.height(7.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isPlaylistDownloaded) {
                            Icon(
                                Icons.Default.DownloadDone,
                                contentDescription = "İndirildi",
                                tint = colors.positive,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            playlist.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = if (legacyUi) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!legacyUi) Menu()
                    }
                    if (!legacyUi && showSubtitle) {
                        Text(
                            if (playlist.isLocal) "Bu cihaz" else "Deezer",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1
                        )
                    }
                    if (legacyUi) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (pinned) Icon(Icons.Default.PushPin, contentDescription = "Sabitlendi", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                            Text(if (playlist.isLocal) "Liste • Bu cihaz" else "Liste • Deezer", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Menu()
                        }
                    }
                }
            }
        }
    } else {
        val thumbSize = (60.dp * cardScale).coerceIn(42.dp, 78.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(if (styleBackground != null) styleBackground.padding(horizontal = 6.dp) else Modifier)
                .combinedClickable(onClick = { handleClick(playlist) }, onLongClick = handleLongClick)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (contentMode != QuickCardContentMode.TITLE_ONLY) {
                Cover(Modifier.size(thumbSize))
                Spacer(Modifier.width(12.dp))
            }
            if (contentMode != QuickCardContentMode.IMAGE_ONLY) {
                Column(Modifier.weight(1f)) {
                    Text(playlist.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (showSubtitle) Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isPlaylistDownloaded) {
                            Icon(
                                Icons.Default.DownloadDone,
                                contentDescription = "İndirildi",
                                tint = colors.positive,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text("${playlist.trackCount} şarkı • " + if (playlist.isLocal) "Bu cihaz" else "Deezer", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            Menu()
        }
    }
}

@Composable
private fun FlowGridCell(
    viewModel: MainViewModel,
    isQuickAccessPinned: Boolean,
    isLoading: Boolean,
    cardStyle: QuickCardStyle = QuickCardStyle.THEME_ADAPTIVE,
    cardShape: QuickCardShape = QuickCardShape.ROUNDED,
    contentMode: QuickCardContentMode = QuickCardContentMode.BOTH,
    cardScale: Float = 1.0f,
    iconScale: Float = 1.0f,
    compactHorizontal: Boolean = false
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    var showMenu by remember { mutableStateOf(false) }
    val shape = cardShape.toComposeShape()
    val flowGradient = remember {
        Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFFF97316)))
    }

    @Composable
    fun FlowMenu(iconSize: androidx.compose.ui.unit.Dp, btnSize: androidx.compose.ui.unit.Dp) {
        Box {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(btnSize)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Flow seçenekleri",
                    modifier = Modifier.size(iconSize),
                    tint = colors.textSecondary
                )
            }
            if (showMenu) {
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Flow başlat") },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        onClick = {
                            viewModel.startFlow()
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Çeşidi değiştir") },
                        leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                        onClick = {
                            viewModel.openFlowPicker()
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Kitaplıktan kaldır") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setFlowLibraryPinned(false)
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isQuickAccessPinned) "Hızlı erişimden kaldır" else "Hızlı erişime sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setFlowQuickAccessPinned(!isQuickAccessPinned)
                            showMenu = false
                        }
                    )
                }
            }
        }
    }

    val legacyUi = colors.legacyUiMode
    if (compactHorizontal) {
        val cardHeight = (58.dp * cardScale).coerceIn(44.dp, 76.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .clip(shape)
                .background(colors.card)
                .then(if (legacyUi) Modifier.border(1.dp, colors.border.copy(alpha = 0.6f), shape) else Modifier)
                .clickable { viewModel.startFlow() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (contentMode != QuickCardContentMode.TITLE_ONLY) {
                LibrarySpecialCover(
                    icon = Icons.Default.AllInclusive,
                    contentDescription = "Deezer Flow",
                    gradient = flowGradient,
                    cardStyle = cardStyle,
                    cardShape = cardShape,
                    iconScale = iconScale,
                    isLoading = isLoading,
                    modifier = Modifier.size(cardHeight)
                )
            }
            Text(
                "Deezer Flow",
                modifier = Modifier.weight(1f).padding(start = if (contentMode == QuickCardContentMode.TITLE_ONLY) 12.dp else 10.dp, end = 2.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            FlowMenu(iconSize = 16.dp, btnSize = 28.dp)
        }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable { viewModel.startFlow() }
        ) {
            if (contentMode == QuickCardContentMode.TITLE_ONLY) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(shape)
                        .then(
                            if (legacyUi) {
                                Modifier
                                    .background(Brush.verticalGradient(listOf(primary.copy(alpha = 0.24f), colors.card)))
                                    .border(1.dp, colors.border.copy(alpha = 0.65f), shape)
                            } else {
                                Modifier.background(colors.card)
                            }
                        )
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Deezer Flow", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            } else {
                LibrarySpecialCover(
                    icon = Icons.Default.AllInclusive,
                    contentDescription = "Deezer Flow",
                    gradient = flowGradient,
                    cardStyle = cardStyle,
                    cardShape = cardShape,
                    iconScale = iconScale,
                    isLoading = isLoading,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                )
            }
            if (contentMode == QuickCardContentMode.BOTH) {
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Deezer Flow",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (legacyUi) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!legacyUi) FlowMenu(iconSize = 20.dp, btnSize = 32.dp)
                }
                if (legacyUi) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "Sabitlendi",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            "Flow • Deezer",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        FlowMenu(iconSize = 20.dp, btnSize = 32.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowListCell(
    viewModel: MainViewModel,
    isQuickAccessPinned: Boolean,
    isLoading: Boolean,
    cardStyle: QuickCardStyle = QuickCardStyle.THEME_ADAPTIVE,
    cardShape: QuickCardShape = QuickCardShape.ROUNDED,
    contentMode: QuickCardContentMode = QuickCardContentMode.BOTH,
    cardScale: Float = 1.0f,
    iconScale: Float = 1.0f
) {
    val colors = LocalPlasmaColors.current
    var showMenu by remember { mutableStateOf(false) }
    val shape = cardShape.toComposeShape()
    val thumbSize = (60.dp * cardScale).coerceIn(42.dp, 78.dp)
    val flowGradient = remember {
        Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFFF97316)))
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { viewModel.startFlow() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (contentMode != QuickCardContentMode.TITLE_ONLY) {
            LibrarySpecialCover(
                icon = Icons.Default.AllInclusive,
                contentDescription = "Deezer Flow",
                gradient = flowGradient,
                cardStyle = cardStyle,
                cardShape = cardShape,
                iconScale = iconScale,
                isLoading = isLoading,
                modifier = Modifier.size(thumbSize)
            )
            Spacer(Modifier.width(12.dp))
        }
        if (contentMode != QuickCardContentMode.IMAGE_ONLY) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Deezer Flow",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (colors.legacyUiMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Flow • Deezer (Kişisel Akış)",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        "Kişisel akış",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        IconButton(
            onClick = { viewModel.startFlow() },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = "Flow Başlat",
                tint = if (colors.legacyUiMode) MaterialTheme.colorScheme.primary else colors.textSecondary
            )
        }
        Box {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Flow seçenekleri",
                    modifier = Modifier.size(20.dp),
                    tint = colors.textSecondary
                )
            }
            if (showMenu) {
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Çeşidi değiştir") },
                        leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                        onClick = {
                            viewModel.openFlowPicker()
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Kitaplıktan kaldır") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setFlowLibraryPinned(false)
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isQuickAccessPinned) "Hızlı erişimden kaldır" else "Hızlı erişime sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setFlowQuickAccessPinned(!isQuickAccessPinned)
                            showMenu = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadedTracksSectionHeader(
    count: Int,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit
) {
    val colors = LocalPlasmaColors.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        HorizontalDivider(color = colors.divider)
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "İndirilen Şarkılar ($count)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Bu cihazdaki çevrimdışı müziklerin",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            OutlinedButton(
                onClick = onShuffleAll,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Karıştır", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onPlayAll,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Çal", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DownloadsGridCell(
    playlist: FfiPlaylist,
    downloadedTracks: List<FfiTrack>,
    isLibraryPinned: Boolean,
    isQuickAccessPinned: Boolean,
    viewModel: MainViewModel,
    onClick: () -> Unit,
    cardStyle: QuickCardStyle = QuickCardStyle.THEME_ADAPTIVE,
    cardShape: QuickCardShape = QuickCardShape.ROUNDED,
    contentMode: QuickCardContentMode = QuickCardContentMode.BOTH,
    cardScale: Float = 1.0f,
    iconScale: Float = 1.0f,
    compactHorizontal: Boolean = false,
    appearance: FfiPlaylistAppearance? = null,
    customCoverUrl: String? = null,
    onEditAppearance: (() -> Unit)? = null
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    var showMenu by remember { mutableStateOf(false) }
    val shape = cardShape.toComposeShape()
    val downloadsGradient = remember(primary) {
        Brush.linearGradient(listOf(Color(0xFF0EA5E9), colors.positive, primary))
    }
    // Per-playlist form/style/cover, same rules as regular playlist cards.
    val form = appearance?.form ?: FfiPlaylistCardForm.DEFAULT
    val compactHorizontal = when (form) {
        FfiPlaylistCardForm.SQUARE -> false
        FfiPlaylistCardForm.RECTANGLE, FfiPlaylistCardForm.BANNER -> true
        FfiPlaylistCardForm.DEFAULT -> compactHorizontal
    }
    val isBanner = form == FfiPlaylistCardForm.BANNER
    val styleBackground = playlistStyleBackground(appearance?.style, colors.card, primary, shape)
    @Composable fun Cover(modifier: Modifier) {
        if (customCoverUrl != null) {
            ArtworkImage(url = customCoverUrl, modifier = Modifier.playlistCoverSharedElement(playlist.id).then(modifier), fallback = Icons.Default.DownloadDone, shape = shape)
        } else LibrarySpecialCover(
            icon = Icons.Default.DownloadDone,
            contentDescription = "İndirilen Müzikler",
            gradient = downloadsGradient,
            cardStyle = cardStyle,
            cardShape = cardShape,
            iconScale = iconScale,
            modifier = modifier
        )
    }

    @Composable
    fun DownloadsMenu(iconSize: androidx.compose.ui.unit.Dp, btnSize: androidx.compose.ui.unit.Dp) {
        Box {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(btnSize)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "İndirilenler seçenekleri",
                    modifier = Modifier.size(iconSize),
                    tint = colors.textSecondary
                )
            }
            if (showMenu) {
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (onEditAppearance != null) {
                        DropdownMenuItem(text = { Text("Düzenle") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) }, onClick = { showMenu = false; onEditAppearance() })
                    }
                    if (downloadedTracks.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("Tümünü çal") },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                            onClick = {
                                viewModel.playbackManager.playTrackList(downloadedTracks, 0)
                                showMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Karıştır") },
                            leadingIcon = { Icon(Icons.Default.Shuffle, contentDescription = null) },
                            onClick = {
                                viewModel.playbackManager.playTrackList(downloadedTracks.shuffled(), 0)
                                showMenu = false
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (isLibraryPinned) "Kitaplıktan kaldır" else "Kitaplığa sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setDownloadsLibraryPinned(!isLibraryPinned)
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isQuickAccessPinned) "Ana sayfadan kaldır" else "Ana sayfaya sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setDownloadsQuickAccessPinned(!isQuickAccessPinned)
                            showMenu = false
                        }
                    )
                }
            }
        }
    }

    val legacyUi = colors.legacyUiMode
    if (compactHorizontal) {
        val cardHeight = if (isBanner) 96.dp else (58.dp * cardScale).coerceIn(44.dp, 76.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .clip(shape)
                .then(styleBackground ?: Modifier.background(colors.card))
                .then(if (legacyUi && styleBackground == null) Modifier.border(1.dp, colors.border.copy(alpha = 0.6f), shape) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onEditAppearance),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (contentMode != QuickCardContentMode.TITLE_ONLY) {
                Cover(Modifier.size(cardHeight))
            }
            Text(
                playlist.name,
                modifier = Modifier.weight(1f).padding(start = if (contentMode == QuickCardContentMode.TITLE_ONLY) 12.dp else 10.dp, end = 2.dp),
                style = if (isBanner) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            DownloadsMenu(iconSize = 16.dp, btnSize = 28.dp)
        }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(if (styleBackground != null) styleBackground.padding(6.dp) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onEditAppearance)
        ) {
            if (contentMode == QuickCardContentMode.TITLE_ONLY) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(shape)
                        .then(
                            if (legacyUi) {
                                Modifier
                                    .background(Brush.verticalGradient(listOf(primary.copy(alpha = 0.24f), colors.card)))
                                    .border(1.dp, colors.border.copy(alpha = 0.65f), shape)
                            } else {
                                Modifier.background(colors.card)
                            }
                        )
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(playlist.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            } else {
                Cover(Modifier.fillMaxWidth().aspectRatio(1f))
            }
            if (contentMode == QuickCardContentMode.BOTH) {
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        playlist.name,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (legacyUi) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!legacyUi) DownloadsMenu(iconSize = 20.dp, btnSize = 32.dp)
                }
                if (legacyUi) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isLibraryPinned) {
                            Icon(
                                Icons.Default.PushPin,
                                contentDescription = "Sabitlendi",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                        }
                        Text(
                            "${downloadedTracks.size} şarkı • Bu cihaz",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        DownloadsMenu(iconSize = 20.dp, btnSize = 32.dp)
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DownloadsListCell(
    playlist: FfiPlaylist,
    downloadedTracks: List<FfiTrack>,
    isLibraryPinned: Boolean,
    isQuickAccessPinned: Boolean,
    viewModel: MainViewModel,
    onClick: () -> Unit,
    cardStyle: QuickCardStyle = QuickCardStyle.THEME_ADAPTIVE,
    cardShape: QuickCardShape = QuickCardShape.ROUNDED,
    contentMode: QuickCardContentMode = QuickCardContentMode.BOTH,
    cardScale: Float = 1.0f,
    iconScale: Float = 1.0f,
    customCoverUrl: String? = null,
    onEditAppearance: (() -> Unit)? = null
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    var showMenu by remember { mutableStateOf(false) }
    val shape = cardShape.toComposeShape()
    val thumbSize = (60.dp * cardScale).coerceIn(42.dp, 78.dp)
    val downloadsGradient = remember(primary) {
        Brush.linearGradient(listOf(Color(0xFF0EA5E9), colors.positive, primary))
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onEditAppearance)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (contentMode != QuickCardContentMode.TITLE_ONLY) {
            if (customCoverUrl != null) {
                ArtworkImage(url = customCoverUrl, modifier = Modifier.playlistCoverSharedElement(playlist.id).size(thumbSize), fallback = Icons.Default.DownloadDone, shape = shape)
            } else LibrarySpecialCover(
                icon = Icons.Default.DownloadDone,
                contentDescription = "İndirilen Müzikler",
                gradient = downloadsGradient,
                cardStyle = cardStyle,
                cardShape = cardShape,
                iconScale = iconScale,
                modifier = Modifier.size(thumbSize)
            )
            Spacer(Modifier.width(12.dp))
        }
        if (contentMode != QuickCardContentMode.IMAGE_ONLY) {
            Column(Modifier.weight(1f)) {
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (colors.legacyUiMode && isLibraryPinned) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        "${downloadedTracks.size} şarkı",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (downloadedTracks.isNotEmpty()) {
            IconButton(
                onClick = { viewModel.playbackManager.playTrackList(downloadedTracks, 0) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "İndirilenleri Çal",
                    tint = if (colors.legacyUiMode) MaterialTheme.colorScheme.primary else colors.textSecondary
                )
            }
        }
        Box {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "İndirilenler seçenekleri",
                    modifier = Modifier.size(20.dp),
                    tint = colors.textSecondary
                )
            }
            if (showMenu) {
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (onEditAppearance != null) {
                        DropdownMenuItem(text = { Text("Düzenle") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) }, onClick = { showMenu = false; onEditAppearance() })
                    }
                    DropdownMenuItem(
                        text = { Text(if (isLibraryPinned) "Kitaplıktan kaldır" else "Kitaplığa sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setDownloadsLibraryPinned(!isLibraryPinned)
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isQuickAccessPinned) "Ana sayfadan kaldır" else "Ana sayfaya sabitle") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            viewModel.setDownloadsQuickAccessPinned(!isQuickAccessPinned)
                            showMenu = false
                        }
                    )
                }
            }
        }
    }
}
