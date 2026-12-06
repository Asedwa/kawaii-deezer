package com.asedwa.kawaiideezer.ui.screens

import com.asedwa.kawaiideezer.ui.components.playlistCoverSharedElement
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.flow.distinctUntilChanged
import com.asedwa.kawaiideezer.ui.components.LocalAmbientScrollPause
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import com.asedwa.kawaiideezer.ui.components.AmbientBackdropStyle
import com.asedwa.kawaiideezer.ui.components.ArtworkGlassBackdrop
import com.asedwa.kawaiideezer.ui.components.rememberArtworkGlassTheme
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import kotlinx.coroutines.CancellationException
import com.asedwa.kawaiideezer.PlasmaWaveApp
import com.asedwa.kawaiideezer.download.DownloadStorage
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.LOCAL_FAVORITES_ID
import com.asedwa.kawaiideezer.ui.DEEZER_FAVORITES_ID
import com.asedwa.kawaiideezer.ui.LOCAL_DOWNLOADS_ID
import com.asedwa.kawaiideezer.ui.LOCAL_DEVICE_MUSIC_ID
import com.asedwa.kawaiideezer.ui.MainViewModel
import com.asedwa.kawaiideezer.ui.PlaylistTrackEntry
import com.asedwa.kawaiideezer.ui.PlaylistTrackSort
import com.asedwa.kawaiideezer.ui.sortPlaylistTracks
import com.asedwa.kawaiideezer.ui.components.ArtworkImage
import com.asedwa.kawaiideezer.download.DownloadQuality
import com.asedwa.kawaiideezer.ui.components.DownloadQualityPickerSheet
import com.asedwa.kawaiideezer.ui.components.LocalDownloadStatus
import com.asedwa.kawaiideezer.ui.components.TrackListItem
import uniffi.plasmawave_core.FfiPlaylist
import uniffi.plasmawave_core.FfiTrack

private sealed interface PlaylistLoadState {
    data object Loading : PlaylistLoadState
    data class Loaded(val entries: List<PlaylistTrackEntry>) : PlaylistLoadState
    data object Failed : PlaylistLoadState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlist: FfiPlaylist,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onDownloadPlaylist: (List<FfiTrack>, String?, String?, DownloadQuality?) -> Unit,
    dynamicColorEnabled: Boolean,
    ambientBackgroundEnabled: Boolean,
    ambientBackdropStyle: AmbientBackdropStyle,
    backdropPaused: Boolean,
    modifier: Modifier = Modifier
) {
    var state by remember(playlist.id) {
        val cached = viewModel.getCachedPlaylistTrackEntries(playlist.id)
        mutableStateOf<PlaylistLoadState>(
            if (cached != null) PlaylistLoadState.Loaded(cached) else PlaylistLoadState.Loading
        )
    }
    var retry by remember(playlist.id) { mutableIntStateOf(0) }
    LaunchedEffect(playlist.id) { viewModel.recordPlaylistOpen(playlist) }
    val sortPrefs = LocalContext.current.getSharedPreferences("playlist_sort", Context.MODE_PRIVATE)
    val sortKey = "tracks:${playlist.id}"
    var sort by rememberSaveable(playlist.id) {
        mutableStateOf(runCatching { PlaylistTrackSort.valueOf(sortPrefs.getString(sortKey, null) ?: "ORIGINAL") }.getOrDefault(PlaylistTrackSort.ORIGINAL))
    }
    var showSort by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showDownloadQualityPicker by remember { mutableStateOf(false) }
    var showDownloadedOptions by remember { mutableStateOf(false) }
    val defaultDownloadQuality by viewModel.downloadQuality.collectAsState()
    val fullDownloads by viewModel.fullDownloads.collectAsState()
    var query by rememberSaveable(playlist.id) { mutableStateOf("") }
    var searchOpen by rememberSaveable(playlist.id) { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val currentTrackId by viewModel.playbackManager.currentTrackId.collectAsState()
    val playlistRevisions by viewModel.playlistRevisions.collectAsState()
    val playlistRevision = playlistRevisions[playlist.id] ?: 0L
    val baseColors = LocalPlasmaColors.current
    val entries = (state as? PlaylistLoadState.Loaded)?.entries.orEmpty()
    val sortedEntries = remember(entries, sort) { sortPlaylistTracks(entries, sort) }
    val filteredEntries = remember(sortedEntries, query) {
        val text = query.trim()
        if (text.isBlank()) sortedEntries else sortedEntries.filter {
            it.track.title.contains(text, ignoreCase = true) || it.track.artist.contains(text, ignoreCase = true) ||
                it.track.album.contains(text, ignoreCase = true)
        }
    }
    val tracks = remember(filteredEntries) { filteredEntries.map { it.track } }
    val playerState by viewModel.playbackManager.overview.collectAsState()
    // The queue snapshot already lives on this side, so compare it here instead of sending the
    // whole id list across FFI on every queue change. True when the active queue was started from
    // this playlist (in list order or shuffled, full list or the current search result), so the
    // big button pauses/resumes instead of restarting the list.
    val queueIsThisPlaylist = remember(playerState.queueSnapshot, entries, tracks) {
        val queued = playerState.queueSnapshot?.entries.orEmpty()
        if (queued.isEmpty()) {
            false
        } else {
            val queuedIds = queued.mapTo(HashSet(queued.size)) { it.track.id }
            (entries.size == queued.size && entries.all { it.track.id in queuedIds }) ||
                (tracks.size == queued.size && tracks.all { it.id in queuedIds })
        }
    }
    val playlistIsPlaying = queueIsThisPlaylist && playerState.isPlaying
    val hasAddedDates = remember(entries) { entries.any { it.addedAt != null } }
    val downloadStatus = LocalDownloadStatus.current
    val totalCount = entries.size
    val downloadedCount = remember(entries, downloadStatus.downloadedTrackIds) {
        entries.count { entry ->
            val t = entry.track
            t.provider == "local" || DownloadStorage.normalizeTrackId(t.id) in downloadStatus.downloadedTrackIds
        }
    }
    val activeDownloadCount = remember(entries, downloadStatus.activeTrackProgress, downloadStatus.downloadedTrackIds) {
        entries.count { entry ->
            val norm = DownloadStorage.normalizeTrackId(entry.track.id)
            norm.isNotBlank() && norm !in downloadStatus.downloadedTrackIds && norm in downloadStatus.activeTrackProgress
        }
    }
    val unavailableCount = remember(entries, downloadStatus.unavailableTrackIds, downloadStatus.downloadedTrackIds, downloadStatus.activeTrackProgress) {
        entries.count { entry ->
            val norm = DownloadStorage.normalizeTrackId(entry.track.id)
            val isDown = entry.track.provider == "local" || norm in downloadStatus.downloadedTrackIds
            val isAct = norm.isNotBlank() && norm in downloadStatus.activeTrackProgress
            !isDown && !isAct && (entry.isUnavailable || (norm.isNotBlank() && norm in downloadStatus.unavailableTrackIds))
        }
    }
    val availableCount = (totalCount - unavailableCount).coerceAtLeast(0)
    val downloadableEntries = remember(entries, downloadStatus.unavailableTrackIds) {
        entries.filterNot { entry ->
            val norm = DownloadStorage.normalizeTrackId(entry.track.id)
            entry.isUnavailable || (norm.isNotBlank() && norm in downloadStatus.unavailableTrackIds)
        }
    }
    val remainingDeezerCount = remember(downloadableEntries, downloadStatus.downloadedTrackIds, downloadStatus.activeTrackProgress) {
        downloadableEntries.count { entry ->
            val t = entry.track
            if (t.provider != "deezer") false
            else {
                val norm = DownloadStorage.normalizeTrackId(t.id)
                norm.isNotBlank() && norm.all(Char::isDigit) && norm !in downloadStatus.downloadedTrackIds && norm !in downloadStatus.activeTrackProgress
            }
        }
    }
    val failedDownloadCount = remember(downloadableEntries, downloadStatus.failedTrackErrors, downloadStatus.downloadedTrackIds, downloadStatus.activeTrackProgress) {
        downloadableEntries.count { entry ->
            val norm = DownloadStorage.normalizeTrackId(entry.track.id)
            norm.isNotBlank() && norm !in downloadStatus.downloadedTrackIds && norm !in downloadStatus.activeTrackProgress && norm in downloadStatus.failedTrackErrors
        }
    }
    val isFullyDownloaded = availableCount > 0 && downloadedCount >= availableCount && activeDownloadCount == 0

    LaunchedEffect(playlist.id, retry, playlistRevision) {
        if (state !is PlaylistLoadState.Loaded) {
            state = PlaylistLoadState.Loading
        }
        try {
            val loaded = viewModel.getPlaylistTrackEntries(playlist.id)
            state = PlaylistLoadState.Loaded(loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (state !is PlaylistLoadState.Loaded) {
                state = PlaylistLoadState.Failed
            }
        }
    }

    // Same artwork-tinted glass as Now Playing. The glass base is always dark, so text colors
    // come from the Rust palette instead of the (possibly light) app theme.
    val appearances by viewModel.playlistAppearances.collectAsState()
    val coverVersion by viewModel.playlistCoverVersion.collectAsState()
    // A custom cover set from the library wins over the service/track artwork, same as the library card.
    val coverUrl = viewModel.playlistCoverUrl(appearances[playlist.id], coverVersion)
        ?: playlist.artworkUrl ?: tracks.firstOrNull()?.artworkUrl
    val glass = rememberArtworkGlassTheme(
        artworkUrl = coverUrl,
        dynamicColorEnabled = dynamicColorEnabled,
        ambientBackgroundEnabled = ambientBackgroundEnabled
    )
    val colors = baseColors.copy(textSecondary = glass.textSecondary)
    // Theme primary can be dark (light themes / dynamic color off); lift it so accent text and
    // icons stay readable on the always-dark glass.
    val glassAccent = remember(glass.accent) {
        if (glass.accent.luminance() < 0.35f) lerp(glass.accent, Color.White, 0.45f) else glass.accent
    }
    val onAccent = if (glassAccent.luminance() > 0.5f) Color.Black else Color.White
    val baseScheme = MaterialTheme.colorScheme
    val glassScheme = remember(baseScheme, glass.textPrimary, glass.textSecondary, glassAccent, glass.glassSurface, glass.baseBackdrop) {
        baseScheme.copy(
            primary = glassAccent,
            onPrimary = onAccent,
            onBackground = glass.textPrimary,
            onSurface = glass.textPrimary,
            onSurfaceVariant = glass.textSecondary,
            surfaceVariant = glass.glassSurface,
            // Popups (sort menu) are not drawn over the glass; give them an opaque glass base.
            surfaceContainer = glass.baseBackdrop
        )
    }
    val glassOutlinedColors = ButtonDefaults.outlinedButtonColors(containerColor = glass.glassSurface, contentColor = glassAccent)
    val glassOutlinedBorder = remember(glass.glassBorder) { BorderStroke(1.dp, glass.glassBorder) }
    val playButtonColors = ButtonDefaults.buttonColors(
        containerColor = glass.accent,
        contentColor = if (glass.accent.luminance() > 0.5f) Color.Black else Color.White
    )
    val glassFieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedContainerColor = glass.glassSurface,
        focusedContainerColor = glass.glassSurfaceActive,
        unfocusedBorderColor = glass.glassBorder,
        focusedBorderColor = glassAccent,
        cursorColor = glassAccent
    )

    // Freeze the beams while the track list scrolls, as on the home screen.
    val listState = rememberLazyListState()
    val headerScrolledAway by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val ambientScrollPause = LocalAmbientScrollPause.current
    if (ambientScrollPause != null && ambientBackgroundEnabled) {
        LaunchedEffect(listState, ambientScrollPause) {
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { ambientScrollPause.isScrolling = it }
        }
        DisposableEffect(ambientScrollPause) {
            onDispose { ambientScrollPause.isScrolling = false }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
    ArtworkGlassBackdrop(
        theme = glass,
        ambientBackgroundEnabled = ambientBackgroundEnabled,
        ambientBackdropStyle = ambientBackdropStyle,
        paused = backdropPaused,
        pauseDuringScroll = true,
        modifier = Modifier.matchParentSize()
    )
    MaterialTheme(colorScheme = glassScheme) {
    CompositionLocalProvider(LocalPlasmaColors provides colors) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                // The header already shows the name; only repeat it once the header scrolls away.
                title = { if (headerScrolledAway) Text(playlist.name, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
                actions = {
                    if (playlist.id == LOCAL_DEVICE_MUSIC_ID) {
                        val scanBusy by viewModel.localScanBusy.collectAsState()
                        if (scanBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.padding(end = 12.dp).size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            IconButton(onClick = { viewModel.scanDeviceMusic() }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Yenile")
                            }
                        }
                    }
                    if (playlist.id != LOCAL_FAVORITES_ID && playlist.id != DEEZER_FAVORITES_ID && playlist.id != LOCAL_DOWNLOADS_ID && playlist.id != LOCAL_DEVICE_MUSIC_ID) {
                        Box {
                            IconButton(onClick = { showOverflow = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Diğer seçenekler")
                            }
                            DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                                DropdownMenuItem(
                                    text = { Text("Listeyi sil", color = colors.negative) },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = colors.negative) },
                                    onClick = { showOverflow = false; showDelete = true }
                                )
                            }
                        }
                    }
                },
                windowInsets = WindowInsets.statusBars.only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                )
            )
        },
        containerColor = Color.Transparent,
        contentColor = glass.textPrimary
    ) { padding ->
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = bottomBarClearance())
        ) {
            item {
                val count = if (state is PlaylistLoadState.Loaded) entries.size else playlist.trackCount.toInt()
                val fallbackIcon = when (playlist.id) {
                    LOCAL_FAVORITES_ID -> Icons.Default.Favorite
                    LOCAL_DOWNLOADS_ID -> Icons.Default.DownloadDone
                    LOCAL_DEVICE_MUSIC_ID -> Icons.Default.LibraryMusic
                    else -> Icons.AutoMirrored.Filled.PlaylistPlay
                }
                val hasDeezerTracks = entries.any { it.track.provider == "deezer" }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    // Cover on the left, identity and download progress on the right.
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        ArtworkImage(
                            url = coverUrl,
                            modifier = Modifier.playlistCoverSharedElement(playlist.id).size(if (isLandscape) 104.dp else 136.dp),
                            fallback = fallbackIcon,
                            shape = RoundedCornerShape(14.dp),
                            background = colors.card
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "ÇALMA LİSTESİ",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp),
                                color = colors.textSecondary
                            )
                            Text(
                                playlist.name,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "$count şarkı" + if (playlist.isLocal) " • Bu cihaz" else " • Deezer",
                                style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                            )
                            if (totalCount > 0 && (downloadedCount > 0 || activeDownloadCount > 0 || failedDownloadCount > 0 || unavailableCount > 0)) {
                                Spacer(Modifier.height(2.dp))
                                PlaylistDownloadProgress(
                                    downloadedCount = downloadedCount,
                                    availableCount = availableCount,
                                    activeCount = activeDownloadCount,
                                    failedCount = failedDownloadCount,
                                    unavailableCount = unavailableCount,
                                    isFullyDownloaded = isFullyDownloaded
                                )
                            }
                        }
                    }

                    // Secondary actions as compact controls on the left, the primary play action on the right.
                    if (tracks.isNotEmpty() || hasDeezerTracks || entries.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (hasDeezerTracks) {
                                val playlistTaskIds = remember(fullDownloads, playlist.id, playlist.name) {
                                    fullDownloads.filter {
                                        it.playlistId == playlist.id || it.playlistName == playlist.name
                                    }.map { it.id }
                                }
                                if (showDownloadQualityPicker) {
                                    DownloadQualityPickerSheet(
                                        title = playlist.name,
                                        trackCount = downloadableEntries.size,
                                        defaultQuality = defaultDownloadQuality,
                                        onConfirm = { chosen ->
                                            onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name, chosen)
                                        },
                                        onDismiss = { showDownloadQualityPicker = false }
                                    )
                                }
                                if (showDownloadedOptions) {
                                    AlertDialog(
                                        onDismissRequest = { showDownloadedOptions = false },
                                        title = { Text(playlist.name, fontWeight = FontWeight.Bold) },
                                        text = { Text("Bu liste çevrimdışı için indirildi. Farklı kalitede yeniden indirebilir veya cihazdan silebilirsin.") },
                                        confirmButton = {
                                            TextButton(onClick = {
                                                showDownloadedOptions = false
                                                showDownloadQualityPicker = true
                                            }) { Text("Farklı Kalitede İndir") }
                                        },
                                        dismissButton = {
                                            if (playlistTaskIds.isNotEmpty()) {
                                                TextButton(
                                                    onClick = {
                                                        showDownloadedOptions = false
                                                        viewModel.deleteDownloadedPlaylist(playlistTaskIds, playlist.name)
                                                    },
                                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                                ) { Text("Cihazdan Sil") }
                                            } else {
                                                TextButton(onClick = { showDownloadedOptions = false }) { Text("Kapat") }
                                            }
                                        }
                                    )
                                }
                                when {
                                    isFullyDownloaded -> FilledTonalButton(
                                        onClick = { showDownloadedOptions = true },
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = Color(0xFF10B981).copy(alpha = 0.16f),
                                            contentColor = Color(0xFF10B981)
                                        )
                                    ) {
                                        Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("İndirildi")
                                    }
                                    activeDownloadCount > 0 -> OutlinedButton(
                                        onClick = { showDownloadQualityPicker = true },
                                        colors = glassOutlinedColors,
                                        border = glassOutlinedBorder,
                                        contentPadding = PaddingValues(horizontal = 14.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("İndiriliyor")
                                    }
                                    else -> OutlinedButton(
                                        onClick = { showDownloadQualityPicker = true },
                                        colors = glassOutlinedColors,
                                        border = glassOutlinedBorder,
                                        contentPadding = PaddingValues(horizontal = 14.dp)
                                    ) {
                                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            when {
                                                failedDownloadCount > 0 && failedDownloadCount == remainingDeezerCount -> "Tekrar dene"
                                                downloadedCount > 0 && remainingDeezerCount > 0 -> "Eksikleri indir"
                                                else -> "İndir"
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }
                                Spacer(Modifier.width(4.dp))
                            }
                            if (tracks.isNotEmpty()) {
                                IconButton(onClick = { viewModel.playbackManager.playTrackList(tracks.shuffled()) }) {
                                    Icon(Icons.Default.Shuffle, contentDescription = "Karıştır")
                                }
                            }
                            if (entries.isNotEmpty()) {
                                IconButton(onClick = {
                                    if (searchOpen) query = ""
                                    searchOpen = !searchOpen
                                }) {
                                    Icon(
                                        if (searchOpen) Icons.Default.SearchOff else Icons.Default.Search,
                                        contentDescription = if (searchOpen) "Aramayı kapat" else "Listede ara",
                                        tint = if (searchOpen) glassAccent else LocalContentColor.current
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (tracks.isNotEmpty()) {
                                FilledIconButton(
                                    onClick = {
                                        if (queueIsThisPlaylist) viewModel.playbackManager.togglePlayPause()
                                        else viewModel.playbackManager.playTrackList(tracks)
                                    },
                                    modifier = Modifier.size(60.dp),
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = playButtonColors.containerColor,
                                        contentColor = playButtonColors.contentColor
                                    )
                                ) {
                                    Icon(
                                        if (playlistIsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = when {
                                            playlistIsPlaying -> "Duraklat"
                                            queueIsThisPlaylist -> "Devam et"
                                            else -> "Tümünü çal"
                                        },
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (entries.isNotEmpty() && searchOpen) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = query, onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Aramayı temizle")
                                }
                            },
                            placeholder = { Text("Listede şarkı veya sanatçı ara") }, singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = glassFieldColors
                        )
                        LaunchedEffect(Unit) { searchFocus.requestFocus() }
                    }
                }
                    if (entries.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (query.isBlank()) "${entries.size} şarkı" else "${filteredEntries.size} / ${entries.size} şarkı",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                            )
                            Box {
                                TextButton(onClick = { showSort = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(sort.label, maxLines = 1)
                                }
                                DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                                    PlaylistTrackSort.entries.forEach { option ->
                                        val needsDate = option == PlaylistTrackSort.DATE_NEWEST || option == PlaylistTrackSort.DATE_OLDEST
                                        DropdownMenuItem(
                                            text = { Text(option.label) },
                                            enabled = !needsDate || hasAddedDates,
                                            leadingIcon = { if (sort == option) Icon(Icons.Default.Check, contentDescription = null) },
                                            onClick = { sort = option; sortPrefs.edit().putString(sortKey, option.name).apply(); showSort = false }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
            when (state) {
                PlaylistLoadState.Loading -> item {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Şarkılar yükleniyor…", color = colors.textSecondary)
                        }
                    }
                }
                PlaylistLoadState.Failed -> item {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Çalma listesi yüklenemedi. Bağlantını kontrol edip tekrar dene.", color = colors.textSecondary, textAlign = TextAlign.Center)
                        TextButton(onClick = { retry++ }) { Text("Tekrar dene") }
                    }
                }
                is PlaylistLoadState.Loaded -> {
                    if (tracks.isEmpty()) item {
                        Text(if (query.isBlank()) "Bu çalma listesi boş." else "Aramayla eşleşen şarkı yok.", modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), color = colors.textSecondary, textAlign = TextAlign.Center)
                    }
                    else itemsIndexed(filteredEntries, key = { _, entry -> "${entry.originalIndex}:${entry.track.id}" }) { index, entry ->
                        val track = entry.track
                        TrackListItem(
                            track = track,
                            isPlaying = currentTrackId == track.id,
                            isUnavailable = entry.isUnavailable,
                            onClick = { viewModel.playbackManager.playTrackList(tracks, index) },
                            onLongClick = { viewModel.openTrackMenu(track, playlist, entry.originalIndex) }
                        )
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
    }
    }
    }
    if (showDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showDelete = false },
        title = { Text("Listeyi sil?") },
        text = { Text("${playlist.name} kalıcı olarak silinir. Bu işlem geri alınamaz.") },
        confirmButton = { TextButton(onClick = { showDelete = false; viewModel.deletePlaylist(playlist, onBack) }) { Text("Sil", color = colors.negative) } },
        dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Vazgeç") } }
    )
}

@Composable
private fun PlaylistDownloadProgress(
    downloadedCount: Int,
    availableCount: Int,
    activeCount: Int,
    failedCount: Int,
    unavailableCount: Int,
    isFullyDownloaded: Boolean
) {
    val green = Color(0xFF10B981)
    val contentColor = when {
        isFullyDownloaded -> green
        activeCount > 0 -> MaterialTheme.colorScheme.primary
        failedCount > 0 -> LocalPlasmaColors.current.negative
        else -> LocalPlasmaColors.current.textSecondary
    }
    val barColor = when {
        isFullyDownloaded -> green
        failedCount > 0 && activeCount == 0 -> LocalPlasmaColors.current.negative
        else -> MaterialTheme.colorScheme.primary
    }
    val unavailableSuffix = if (unavailableCount > 0) " • $unavailableCount kullanılamıyor" else ""
    val label = when {
        isFullyDownloaded -> "Çevrimdışı hazır • $downloadedCount/$availableCount$unavailableSuffix"
        activeCount > 0 -> "İndiriliyor • $downloadedCount/$availableCount"
        failedCount > 0 -> "$downloadedCount/$availableCount indirildi • $failedCount indirilemedi"
        downloadedCount > 0 -> "$downloadedCount/$availableCount indirildi$unavailableSuffix"
        else -> "$unavailableCount şarkı Deezer'da kullanılamıyor"
    }
    val fraction = if (availableCount > 0) (downloadedCount.toFloat() / availableCount).coerceIn(0f, 1f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (availableCount > 0) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                color = barColor,
                trackColor = Color.White.copy(alpha = 0.14f),
                drawStopIndicator = {}
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
