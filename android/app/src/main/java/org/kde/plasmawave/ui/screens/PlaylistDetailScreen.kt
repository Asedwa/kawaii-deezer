package org.kde.plasmawave.ui.screens

import androidx.compose.foundation.layout.*
import android.os.Build
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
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
import kotlinx.coroutines.CancellationException
import org.kde.plasmawave.PlasmaWaveApp
import org.kde.plasmawave.download.DownloadStorage
import org.kde.plasmawave.theme.LocalPlasmaColors
import org.kde.plasmawave.ui.LOCAL_FAVORITES_ID
import org.kde.plasmawave.ui.DEEZER_FAVORITES_ID
import org.kde.plasmawave.ui.LOCAL_DOWNLOADS_ID
import org.kde.plasmawave.ui.LOCAL_DEVICE_MUSIC_ID
import org.kde.plasmawave.ui.MainViewModel
import org.kde.plasmawave.ui.PlaylistTrackEntry
import org.kde.plasmawave.ui.PlaylistTrackSort
import org.kde.plasmawave.ui.sortPlaylistTracks
import org.kde.plasmawave.ui.components.ArtworkImage
import org.kde.plasmawave.ui.components.LocalDownloadStatus
import org.kde.plasmawave.ui.components.TrackListItem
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
    onDownloadPlaylist: (List<FfiTrack>, String?, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var state by remember(playlist.id) {
        val cached = viewModel.getCachedPlaylistTrackEntries(playlist.id)
        mutableStateOf<PlaylistLoadState>(
            if (cached != null) PlaylistLoadState.Loaded(cached) else PlaylistLoadState.Loading
        )
    }
    var retry by remember(playlist.id) { mutableIntStateOf(0) }
    val sortKey = "sort:tracks:${playlist.id}"
    var sort by rememberSaveable(playlist.id) {
        mutableStateOf(runCatching { PlaylistTrackSort.valueOf(org.kde.plasmawave.ui.RustPrefs.getString(sortKey, null) ?: "ORIGINAL") }.getOrDefault(PlaylistTrackSort.ORIGINAL))
    }
    var showSort by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var query by rememberSaveable(playlist.id) { mutableStateOf("") }
    val currentTrackId by viewModel.playbackManager.currentTrackId.collectAsState()
    val playlistRevisions by viewModel.playlistRevisions.collectAsState()
    val playlistRevision = playlistRevisions[playlist.id] ?: 0L
    val colors = LocalPlasmaColors.current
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

    PlaylistGlassSheet(
        artworkUrl = playlist.artworkUrl ?: entries.firstOrNull()?.track?.artworkUrl,
        onDismissed = onBack,
        modifier = modifier
    ) { requestDismiss, handleDragModifier ->
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
          Column(modifier = handleDragModifier) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f))
                )
            }
            TopAppBar(
                title = { Text(playlist.name, maxLines = 1) },
                navigationIcon = { IconButton(onClick = requestDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") } },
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
                        IconButton(onClick = { showDelete = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Listeyi sil", tint = colors.negative)
                        }
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
          }
        },
        containerColor = Color.Transparent,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    ) { padding ->
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            item {
                val count = if (state is PlaylistLoadState.Loaded) entries.size else playlist.trackCount.toInt()
                val fallbackIcon = when (playlist.id) {
                    LOCAL_FAVORITES_ID -> Icons.Default.Favorite
                    LOCAL_DOWNLOADS_ID -> Icons.Default.DownloadDone
                    LOCAL_DEVICE_MUSIC_ID -> Icons.Default.LibraryMusic
                    else -> Icons.AutoMirrored.Filled.PlaylistPlay
                }
                if (isLandscape) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ArtworkImage(
                                url = playlist.artworkUrl ?: tracks.firstOrNull()?.artworkUrl,
                                modifier = Modifier.size(96.dp),
                                fallback = fallbackIcon,
                                shape = RoundedCornerShape(10.dp),
                                background = colors.card
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(playlist.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                                Text(
                                    "Çalma listesi • $count şarkı" + if (playlist.isLocal) " • Bu cihaz" else " • Deezer",
                                    style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                                )
                                if (totalCount > 0 && (downloadedCount > 0 || activeDownloadCount > 0 || failedDownloadCount > 0 || unavailableCount > 0)) {
                                    Spacer(Modifier.height(6.dp))
                                    PlaylistDownloadStatusPill(
                                        downloadedCount = downloadedCount,
                                        availableCount = availableCount,
                                        activeCount = activeDownloadCount,
                                        failedCount = failedDownloadCount,
                                        unavailableCount = unavailableCount,
                                        isFullyDownloaded = isFullyDownloaded
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (tracks.isNotEmpty()) {
                                        Button(onClick = { viewModel.playbackManager.playTrackList(tracks) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Çal")
                                        }
                                        OutlinedButton(onClick = { viewModel.playbackManager.playTrackList(tracks.shuffled()) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                                            Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Karıştır")
                                        }
                                    }
                                    if (entries.any { it.track.provider == "deezer" }) {
                                        if (isFullyDownloaded) {
                                            FilledTonalButton(
                                                onClick = { onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name) },
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = Color(0xFF10B981).copy(alpha = 0.16f),
                                                    contentColor = Color(0xFF10B981)
                                                )
                                            ) {
                                                Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("İndirildi")
                                            }
                                        } else if (activeDownloadCount > 0) {
                                            OutlinedButton(
                                                onClick = { onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name) },
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                                Spacer(Modifier.width(6.dp))
                                                Text("İndiriliyor ($downloadedCount/$totalCount)")
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = { onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name) },
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                            ) {
                                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(if (downloadedCount > 0 && remainingDeezerCount > 0) "Eksikleri indir ($remainingDeezerCount)" else "İndir")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (entries.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                placeholder = { Text("Listede şarkı veya sanatçı ara") }, singleLine = true
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(modifier = Modifier.height(12.dp))
                        ArtworkImage(
                            url = playlist.artworkUrl ?: tracks.firstOrNull()?.artworkUrl,
                            modifier = Modifier.size(200.dp),
                            fallback = fallbackIcon,
                            shape = RoundedCornerShape(10.dp),
                            background = colors.card
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(playlist.name, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Çalma listesi • $count şarkı" + if (playlist.isLocal) " • Bu cihaz" else " • Deezer",
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodyMedium.copy(color = colors.textSecondary)
                        )
                        if (totalCount > 0 && (downloadedCount > 0 || activeDownloadCount > 0 || failedDownloadCount > 0 || unavailableCount > 0)) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                PlaylistDownloadStatusPill(
                                    downloadedCount = downloadedCount,
                                    availableCount = availableCount,
                                    activeCount = activeDownloadCount,
                                    failedCount = failedDownloadCount,
                                    unavailableCount = unavailableCount,
                                    isFullyDownloaded = isFullyDownloaded
                                )
                            }
                        }
                        if (entries.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                placeholder = { Text("Listede şarkı veya sanatçı ara") }, singleLine = true
                            )
                        }
                        if (tracks.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = { viewModel.playbackManager.playTrackList(tracks) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Text("Tümünü çal")
                                }
                                OutlinedButton(onClick = { viewModel.playbackManager.playTrackList(tracks.shuffled()) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Shuffle, contentDescription = null)
                                    Text("Karıştır")
                                }
                            }
                        }
                        if (entries.any { it.track.provider == "deezer" }) {
                            if (isFullyDownloaded) {
                                FilledTonalButton(
                                    onClick = { onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = Color(0xFF10B981).copy(alpha = 0.16f),
                                        contentColor = Color(0xFF10B981)
                                    )
                                ) {
                                    Icon(Icons.Default.DownloadDone, contentDescription = null)
                                    Text("  Liste indirildi • Çevrimdışı hazır")
                                }
                            } else if (activeDownloadCount > 0) {
                                OutlinedButton(
                                    onClick = { onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text("  İndiriliyor ($downloadedCount / $totalCount)")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onDownloadPlaylist(downloadableEntries.map { it.track }, playlist.id, playlist.name) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                ) {
                                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                                    Text(
                                        when {
                                            failedDownloadCount > 0 && failedDownloadCount == remainingDeezerCount ->
                                                "  Başarısızları tekrar dene ($failedDownloadCount şarkı)"
                                            downloadedCount > 0 && remainingDeezerCount > 0 ->
                                                "  Eksikleri indir ($remainingDeezerCount şarkı)"
                                            else ->
                                                "  Listeyi indir"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                    if (entries.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Şarkılar", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                            Box {
                                TextButton(onClick = { showSort = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(" Sırala")
                                }
                                DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                                    PlaylistTrackSort.entries.forEach { option ->
                                        val needsDate = option == PlaylistTrackSort.DATE_NEWEST || option == PlaylistTrackSort.DATE_OLDEST
                                        DropdownMenuItem(
                                            text = { Text(option.label) },
                                            enabled = !needsDate || hasAddedDates,
                                            leadingIcon = { if (sort == option) Icon(Icons.Default.Check, contentDescription = null) },
                                            onClick = { sort = option; org.kde.plasmawave.ui.RustPrefs.putString(sortKey, option.name); showSort = false }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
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
            item { Spacer(modifier = Modifier.height(100.dp)) }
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
private fun PlaylistDownloadStatusPill(
    downloadedCount: Int,
    availableCount: Int,
    activeCount: Int,
    failedCount: Int,
    unavailableCount: Int,
    isFullyDownloaded: Boolean
) {
    val green = Color(0xFF10B981)
    val containerColor = when {
        isFullyDownloaded -> green.copy(alpha = 0.14f)
        activeCount > 0 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        failedCount > 0 -> LocalPlasmaColors.current.negative.copy(alpha = 0.12f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val contentColor = when {
        isFullyDownloaded -> green
        activeCount > 0 -> MaterialTheme.colorScheme.primary
        failedCount > 0 -> LocalPlasmaColors.current.negative
        else -> LocalPlasmaColors.current.textSecondary
    }
    val unavailableSuffix = if (unavailableCount > 0) " ($unavailableCount kullanılamıyor)" else ""
    val label = when {
        isFullyDownloaded -> "Çevrimdışı hazır • $downloadedCount/$availableCount$unavailableSuffix"
        activeCount > 0 -> "İndiriliyor • $downloadedCount/$availableCount"
        failedCount > 0 -> "$downloadedCount/$availableCount indirildi • $failedCount indirilemedi"
        downloadedCount > 0 -> "$downloadedCount/$availableCount şarkı indirildi$unavailableSuffix"
        else -> "$unavailableCount şarkı Deezer'da kullanılamıyor"
    }
    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (activeCount > 0) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.8.dp,
                    color = contentColor
                )
            } else {
                Icon(
                    imageVector = Icons.Default.DownloadDone,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = contentColor
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor
            )
        }
    }
}

private val PlaylistSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/**
 * Translucent "glass" sheet that hosts the playlist detail over the previous screen.
 * The sheet slides up on entry and can be dismissed by dragging the handle/top bar
 * or by pulling the track list down while it is scrolled to the top.
 */
@Composable
private fun PlaylistGlassSheet(
    artworkUrl: String?,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (requestDismiss: () -> Unit, handleDragModifier: Modifier) -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val currentOnDismissed by rememberUpdatedState(onDismissed)
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var enterProgress by remember { mutableFloatStateOf(0f) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dismissing by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var windowTopPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        animate(0f, 1f, animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)) { value, _ ->
            enterProgress = value
        }
    }

    val requestDismiss: () -> Unit = remember {
        {
            if (!dismissing) {
                dismissing = true
                settleJob?.cancel()
                scope.launch {
                    val target = sheetHeightPx.coerceAtLeast(1f)
                    animate(dragOffset, target, animationSpec = tween(durationMillis = 220, easing = FastOutLinearInEasing)) { value, _ ->
                        dragOffset = value
                    }
                    currentOnDismissed()
                }
            }
        }
    }
    val settle: (Float) -> Unit = remember {
        { velocity ->
            if (!dismissing) {
                if (dragOffset > sheetHeightPx * 0.22f || velocity > 1800f) {
                    requestDismiss()
                } else if (dragOffset > 0f) {
                    settleJob?.cancel()
                    settleJob = scope.launch {
                        animate(dragOffset, 0f, initialVelocity = velocity, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                            dragOffset = value
                        }
                    }
                }
            }
        }
    }
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // While the sheet is pulled down, upward scrolling first moves the sheet back.
                if (available.y < 0f && dragOffset > 0f && !dismissing) {
                    val consumed = maxOf(available.y, -dragOffset)
                    dragOffset += consumed
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Pulling down past the top of the list drags the sheet; flings never do.
                if (available.y > 0f && source == NestedScrollSource.UserInput && !dismissing) {
                    settleJob?.cancel()
                    dragOffset += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffset > 0f) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    val draggableState = rememberDraggableState { delta ->
        if (!dismissing) {
            settleJob?.cancel()
            dragOffset = (dragOffset + delta).coerceAtLeast(0f)
        }
    }
    val handleDragModifier = Modifier.draggable(
        state = draggableState,
        orientation = Orientation.Vertical,
        onDragStopped = { velocity -> settle(velocity) }
    )

    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    val topGap = with(density) { (statusBarTopPx - windowTopPx).coerceAtLeast(0f).toDp() } + 10.dp
    val glassBase = MaterialTheme.colorScheme.background
    val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { windowTopPx = it.positionInWindow().y }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val dragFraction = if (sheetHeightPx > 0f) (dragOffset / sheetHeightPx).coerceIn(0f, 1f) else 0f
                    alpha = enterProgress * (1f - dragFraction)
                }
                .background(Color.Black.copy(alpha = 0.40f))
                .pointerInput(Unit) { detectTapGestures { requestDismiss() } }
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topGap)
                .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                .graphicsLayer { translationY = (1f - enterProgress) * size.height + dragOffset }
                .clip(PlaylistSheetShape)
                .background(glassBase.copy(alpha = if (supportsBlur) 0.74f else 0.86f))
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f), Color.Transparent)
                    ),
                    shape = PlaylistSheetShape
                )
                .nestedScroll(nestedScrollConnection)
        ) {
            if (!artworkUrl.isNullOrBlank()) {
                ArtworkImage(
                    url = artworkUrl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .graphicsLayer {
                            alpha = if (supportsBlur) 0.55f else 0.22f
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent)),
                                blendMode = BlendMode.DstIn
                            )
                        }
                        .blur(48.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded),
                    shape = RectangleShape,
                    background = Color.Transparent,
                    sizeHint = 160.dp
                )
            }
            content(requestDismiss, handleDragModifier)
        }
    }
}
