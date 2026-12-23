package com.asedwa.kawaiideezer.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.ui.components.DownloadQualityPickerSheet
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import com.asedwa.kawaiideezer.ui.components.formatStorageSizeTr
import com.asedwa.kawaiideezer.ui.components.shortLabel
import com.asedwa.kawaiideezer.download.DownloadQuality
import com.asedwa.kawaiideezer.download.SavedDownload
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.DEEZER_FAVORITES_ID
import com.asedwa.kawaiideezer.ui.MainViewModel
import uniffi.plasmawave_core.FfiPlaylist

private data class PlaylistDownloadGroup(
    val key: String,
    val name: String,
    val tasks: List<SavedDownload>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(viewModel: MainViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val downloads by viewModel.fullDownloads.collectAsState()
    val oldDownloads by viewModel.downloads.collectAsState()
    val quality by viewModel.downloadQuality.collectAsState()
    val mobileAllowed by viewModel.mobileDownloadsAllowed.collectAsState()
    val storageBreakdown by viewModel.storageBreakdown.collectAsState()
    val deezerUser by viewModel.deezerUser.collectAsState()
    val deezerPlaylists by viewModel.deezerPlaylists.collectAsState()
    val deezerFavorites by viewModel.deezerFavorites.collectAsState()
    val colors = LocalPlasmaColors.current
    var showQuality by remember { mutableStateOf(false) }
    var showBulkPlaylistPicker by remember { mutableStateOf(false) }
    var bulkSelectedPlaylists by remember { mutableStateOf<List<FfiPlaylist>>(emptyList()) }
    var showBulkQualitySheet by remember { mutableStateOf(false) }
    var pendingDeleteGroup by remember { mutableStateOf<PlaylistDownloadGroup?>(null) }
    var pendingDeleteSingle by remember { mutableStateOf<SavedDownload?>(null) }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(downloads.size) { viewModel.refreshStorageBreakdown() }
    val storageByPlaylistKey = remember(storageBreakdown.downloadedPlaylists) {
        storageBreakdown.downloadedPlaylists.associateBy { it.key }
    }

    val downloadablePlaylists = remember(deezerUser, deezerPlaylists, deezerFavorites) {
        buildList {
            if (deezerUser != null || deezerFavorites.isNotEmpty()) {
                add(
                    FfiPlaylist(
                        id = DEEZER_FAVORITES_ID,
                        name = "Sevdiğim Şarkılar",
                        description = null,
                        isLocal = false,
                        trackCount = deezerFavorites.size.toUInt(),
                        artworkUrl = null,
                        origin = "real"
                    )
                )
            }
            addAll(deezerPlaylists.map { it.playlist })
        }
    }

    pendingDeleteGroup?.let { target ->
        val sizeText = storageByPlaylistKey[target.key]?.let { " • ${formatStorageSizeTr(it.sizeBytes)}" }.orEmpty()
        AlertDialog(
            onDismissRequest = { pendingDeleteGroup = null },
            title = { Text("İndirilen Listeyi Sil", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "\"${target.name}\" (${target.tasks.size} şarkı$sizeText) cihazdan silinecek. Başka indirilen listelerde ortak kullanılan şarkılar korunur."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDownloadedPlaylist(target.tasks.map { it.id }, target.name)
                        pendingDeleteGroup = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Cihazdan Sil") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteGroup = null }) { Text("İptal") } }
        )
    }

    pendingDeleteSingle?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSingle = null },
            title = { Text("İndirilen Şarkıyı Sil", fontWeight = FontWeight.Bold) },
            text = { Text("\"${target.track.title}\" cihazdan silinecek.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSingleDownload(target.id)
                        pendingDeleteSingle = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteSingle = null }) { Text("İptal") } }
        )
    }

    if (showBulkPlaylistPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var pickedIds by remember { mutableStateOf(setOf<String>()) }
        ModalBottomSheet(
            onDismissRequest = { showBulkPlaylistPicker = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
                    .navigationBarsPadding()
            ) {
                Text("Liste Halinde İndir", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "İndirmek istediğin Deezer listelerini seç, ardından kalitesini belirle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                if (deezerUser == null) {
                    Text(
                        "Liste indirmek için önce Deezer hesabına giriş yap.",
                        color = colors.textSecondary,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else if (downloadablePlaylists.isEmpty()) {
                    Text(
                        "İndirilebilir Deezer çalma listesi bulunamadı.",
                        color = colors.textSecondary,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(downloadablePlaylists, key = { it.id }) { pl ->
                            val checked = pl.id in pickedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        pickedIds = if (checked) pickedIds - pl.id else pickedIds + pl.id
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        pickedIds = if (it) pickedIds + pl.id else pickedIds - pl.id
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(pl.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${pl.trackCount} şarkı", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            bulkSelectedPlaylists = downloadablePlaylists.filter { it.id in pickedIds }
                            showBulkPlaylistPicker = false
                            if (bulkSelectedPlaylists.isNotEmpty()) showBulkQualitySheet = true
                        },
                        enabled = pickedIds.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Kalite Seç (${pickedIds.size} liste)", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showBulkQualitySheet && bulkSelectedPlaylists.isNotEmpty()) {
        val label = if (bulkSelectedPlaylists.size == 1) bulkSelectedPlaylists.first().name
        else "${bulkSelectedPlaylists.size} çalma listesi"
        val totalTracks = bulkSelectedPlaylists.sumOf { it.trackCount.toInt() }
        DownloadQualityPickerSheet(
            title = label,
            trackCount = totalTracks,
            defaultQuality = quality,
            onConfirm = { chosen ->
                bulkSelectedPlaylists.forEach { pl ->
                    viewModel.downloadDeezerPlaylistById(pl, chosen)
                }
                bulkSelectedPlaylists = emptyList()
            },
            onDismiss = { showBulkQualitySheet = false }
        )
    }

    val totalPending = remember(downloads) { downloads.count { it.state == "running" || it.state == "queued" } }
    val playlistGroups = remember(downloads) {
        downloads
            .filter { !it.playlistName.isNullOrBlank() }
            .groupBy { it.playlistId ?: it.playlistName!! }
            .map { (key, items) ->
                PlaylistDownloadGroup(
                    key = key,
                    name = items.firstNotNullOfOrNull { it.playlistName } ?: key,
                    tasks = items
                )
            }
            .reversed()
            .sortedByDescending { group ->
                if (group.tasks.any { it.state == "running" || it.state == "queued" }) 1 else 0
            }
    }
    val singleDownloads = remember(downloads) { downloads.filter { it.playlistName.isNullOrBlank() } }
    val singlePending = remember(singleDownloads) { singleDownloads.filter { it.state == "running" || it.state == "queued" } }
    val singleFinished = remember(singleDownloads) { singleDownloads.filterNot { it.state == "running" || it.state == "queued" }.asReversed() }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = bottomBarClearance())
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri") }
                Text("İndirmeler", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                FilledTonalButton(
                    onClick = { showBulkPlaylistPicker = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Liste İndir", style = MaterialTheme.typography.labelLarge)
                }
            }
            Text(
                "${storageBreakdown.downloadedTrackCount} şarkı • ${formatStorageSizeTr(storageBreakdown.downloadsBytes)} • Müzik / KawaiiDeezer",
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(14.dp))
            Card(colors = CardDefaults.cardColors(containerColor = colors.card), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Varsayılan indirme kalitesi", fontWeight = FontWeight.SemiBold)
                            Text("Yeni indirmelerde kullanılır", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Box {
                            TextButton(onClick = { showQuality = true }) { Text(quality.label) }
                            DropdownMenu(expanded = showQuality, onDismissRequest = { showQuality = false }) {
                                DownloadQuality.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        leadingIcon = { if (option == quality) Icon(Icons.Default.Check, contentDescription = null) },
                                        onClick = { viewModel.setDownloadQuality(option); showQuality = false }
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.divider)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            Text("Mobil veriyle indir", fontWeight = FontWeight.SemiBold)
                            Text("Kapalıyken Wi-Fi beklenir", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = mobileAllowed, onCheckedChange = viewModel::setMobileDownloadsAllowed)
                    }
                }
            }
            if (totalPending > 0) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Aktif indirmeler ($totalPending)",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = viewModel::cancelAllDownloads) { Text("Tümünü iptal et") }
                }
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }

        if (playlistGroups.isNotEmpty()) {
            item {
                Text(
                    "İndirilen Listeler (${playlistGroups.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
            }
            items(playlistGroups, key = { "pl:${it.key}" }) { group ->
                val expanded = expandedGroups[group.key] == true
                val sizeBytes = storageByPlaylistKey[group.key]?.sizeBytes ?: 0L
                PlaylistDownloadCard(
                    group = group,
                    sizeBytes = sizeBytes,
                    expanded = expanded,
                    onToggleExpand = { expandedGroups[group.key] = !expanded },
                    onDeleteGroup = { pendingDeleteGroup = group },
                    onDeleteSingle = { pendingDeleteSingle = it },
                    viewModel = viewModel
                )
            }
        }

        if (singlePending.isNotEmpty()) {
            item {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Tekli İndirme Sırası (${singlePending.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
            }
            itemsIndexed(singlePending, key = { _, it -> it.id }) { index, task ->
                DownloadCard(task, index + 1, viewModel, onDeleteSingle = { pendingDeleteSingle = task })
            }
        }

        if (singleFinished.isNotEmpty()) {
            item {
                Spacer(Modifier.height(16.dp))
                Text(
                    if (playlistGroups.isNotEmpty()) "Tekli Şarkılar" else "Tamamlananlar ve geçmiş",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
            }
            items(singleFinished, key = { it.id }) { task ->
                DownloadCard(task, null, viewModel, onDeleteSingle = { pendingDeleteSingle = task })
            }
        }

        if (downloads.isEmpty() && oldDownloads.isEmpty()) item {
            Text(
                "Henüz indirilmiş şarkı yok. Bir şarkının menüsünden veya bir listeden indirme başlatabilirsin.",
                color = colors.textSecondary,
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)
            )
        }

        if (oldDownloads.isNotEmpty()) {
            item { Spacer(Modifier.height(16.dp)); Text("Eski indirmeler", fontWeight = FontWeight.Bold) }
            items(oldDownloads, key = { "old:${it.id}" }) { task ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(task.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (task.trackId.startsWith("deezer:")) "Eski Deezer önizlemesi • ${task.state}" else task.state,
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (task.state == "completed") {
                        IconButton(onClick = { viewModel.playDownloadedTask(task) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Eski indirmeyi çal")
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun PlaylistDownloadCard(
    group: PlaylistDownloadGroup,
    sizeBytes: Long,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onDeleteGroup: () -> Unit,
    onDeleteSingle: (SavedDownload) -> Unit,
    viewModel: MainViewModel
) {
    val colors = LocalPlasmaColors.current
    val totalCount = group.tasks.size
    val completedTasks = remember(group.tasks) { group.tasks.filter { it.state == "completed" && it.uri != null } }
    val completedCount = completedTasks.size
    val activeTasks = remember(group.tasks) { group.tasks.filter { it.state == "running" || it.state == "queued" } }
    val activeCount = activeTasks.size
    val failedCount = remember(group.tasks) { group.tasks.count { it.state == "failed" } }
    val runningTask = remember(group.tasks) { group.tasks.firstOrNull { it.state == "running" } }
    val qualityLabel = remember(group.tasks) {
        group.tasks.map { it.fileQuality }.distinct().joinToString("/") { it.shortLabel() }
    }
    val sizeSuffix = if (sizeBytes > 0L) " • ${formatStorageSizeTr(sizeBytes)}" else ""

    val progressFraction = if (totalCount > 0) {
        val currentFraction = (runningTask?.progress ?: 0) / 100f
        ((completedCount + currentFraction) / totalCount.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val statusText = when {
        activeCount > 0 -> "$completedCount/$totalCount • $activeCount sırada • $qualityLabel"
        failedCount > 0 -> "$completedCount/$totalCount • $failedCount başarısız • $qualityLabel"
        completedCount == totalCount -> "$totalCount şarkı • $qualityLabel$sizeSuffix"
        else -> "$completedCount/$totalCount şarkı • $qualityLabel$sizeSuffix"
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onToggleExpand() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Filled.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        group.name,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        statusText,
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (completedTasks.isNotEmpty()) {
                    IconButton(onClick = { viewModel.playDownloadedPlaylist(completedTasks) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Listeyi çevrimdışı çal")
                    }
                }
                if (activeCount > 0) {
                    IconButton(onClick = { viewModel.cancelDownloadGroup(activeTasks.map { it.id }) }) {
                        Icon(Icons.Default.Cancel, contentDescription = "Liste indirmesini iptal et")
                    }
                } else {
                    IconButton(onClick = onDeleteGroup) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "İndirilen listeyi cihazdan sil",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
                IconButton(onClick = onToggleExpand) {
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Daralt" else "Şarkıları göster"
                    )
                }
            }

            if (activeCount > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(Modifier.height(6.dp))
                group.tasks.forEachIndexed { idx, task ->
                    val queuePos = if (task.state == "queued" || task.state == "running") idx + 1 else null
                    val completedIndex = completedTasks.indexOfFirst { it.id == task.id }
                    DownloadCard(
                        task = task,
                        queuePosition = queuePos,
                        viewModel = viewModel,
                        onPlayOverride = if (completedIndex >= 0) {
                            { viewModel.playDownloadedPlaylist(completedTasks, completedIndex) }
                        } else null,
                        onDeleteSingle = { onDeleteSingle(task) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadCard(
    task: SavedDownload,
    queuePosition: Int?,
    viewModel: MainViewModel,
    onPlayOverride: (() -> Unit)? = null,
    onDeleteSingle: (() -> Unit)? = null
) {
    val colors = LocalPlasmaColors.current
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(task.track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${task.track.artist} • ${task.fileQuality.label}", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val status = when (task.state) {
                        "queued" -> task.error ?: "Sırada • $queuePosition"
                        "running" -> "İndiriliyor • %${task.progress}"
                        "completed" -> "İndirildi"
                        "cancelled" -> "İptal edildi"
                        else -> "İndirilemedi"
                    }
                    Text(status, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when (task.state) {
                    "completed" -> IconButton(onClick = { onPlayOverride?.invoke() ?: viewModel.playFullDownload(task) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "İndirileni çal")
                    }
                    "queued", "running" -> IconButton(onClick = { viewModel.cancelFullDownload(task.id) }) {
                        Icon(Icons.Default.Cancel, contentDescription = "İndirmeyi iptal et")
                    }
                    else -> IconButton(onClick = { viewModel.retryFullDownload(task) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Tekrar dene")
                    }
                }
                if (task.state !in listOf("queued", "running")) {
                    IconButton(onClick = { onDeleteSingle?.invoke() ?: viewModel.deleteSingleDownload(task.id) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Cihazdan sil")
                    }
                }
            }
            if (task.state == "running") {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (task.state == "failed") task.error?.let { Text(it, color = colors.negative, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
