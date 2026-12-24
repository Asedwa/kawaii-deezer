package com.asedwa.kawaiideezer.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.asedwa.kawaiideezer.player.PlaybackManager
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.components.ArtworkImage
import com.asedwa.kawaiideezer.ui.components.EmptyState
import com.asedwa.kawaiideezer.ui.components.PageEdge
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import com.asedwa.kawaiideezer.ui.components.formatDuration
import uniffi.plasmawave_core.FfiQueueEntry
import uniffi.plasmawave_core.FfiTrack

@Composable
fun QueueScreen(
    playbackManager: PlaybackManager,
    onTrackMenu: (FfiTrack) -> Unit,
    /** Null when Flow is not available (no Deezer account). */
    onStartFlow: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val playerState by playbackManager.overview.collectAsState()
    val entries = playerState.queueSnapshot?.entries ?: emptyList()
    val currentIndex = playerState.queueSnapshot?.currentIndex?.toInt()
    val currentEntryId = currentIndex?.let { entries.getOrNull(it)?.entryId }
    val customColors = LocalPlasmaColors.current

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = PageEdge, end = 4.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Çalma sırası", style = MaterialTheme.typography.headlineLarge)
            if (entries.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    entries.size.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = customColors.textSecondary
                )
            }
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                TextButton(onClick = playbackManager::clearQueue) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Temizle")
                }
            }
        }

        if (entries.isEmpty()) {
            EmptyState(
                title = "Sırada şarkı yok",
                message = "Bir şarkı çaldığında sıradakiler burada görünür.",
                actionLabel = if (onStartFlow != null) "Flow başlat" else null,
                onAction = { onStartFlow?.invoke() }
            )
        } else {
            val listState = rememberLazyListState(
                initialFirstVisibleItemIndex = ((currentIndex ?: 0) - 1).coerceAtLeast(0)
            )
            val reorder = remember(listState) { QueueReorderState(listState) }
            // A fresh queue replaces the order shown while dragging.
            LaunchedEffect(entries) { reorder.sync(entries) }
            LaunchedEffect(reorder.draggingId) { reorder.autoScroll() }
            val shown = reorder.order ?: entries

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomBarClearance(16.dp))
            ) {
                itemsIndexed(shown, key = { _, entry -> entry.entryId.toLong() }) { _, entry ->
                    val dragged = reorder.draggingId == entry.entryId
                    QueueRow(
                        entry = entry,
                        isCurrent = entry.entryId == currentEntryId,
                        isDragged = dragged,
                        onClick = { playbackManager.jumpToQueueIndex(entry.entryId) },
                        onLongClick = { onTrackMenu(entry.track) },
                        onRemove = { playbackManager.removeQueueEntry(entry.entryId) },
                        onDragStart = { reorder.start(entry.entryId, entries) },
                        onDrag = reorder::drag,
                        onDragEnd = { reorder.finish()?.let { (id, index) -> playbackManager.moveQueueEntry(id, index) } },
                        modifier = if (dragged) {
                            Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offset }
                        } else {
                            Modifier
                        }
                    )
                }
            }
        }
    }
}

/** Order and offset of the row being dragged; the queue itself changes once, on release. */
@Stable
private class QueueReorderState(private val listState: LazyListState) {
    var draggingId by mutableStateOf<ULong?>(null)
        private set
    var order by mutableStateOf<List<FfiQueueEntry>?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    private var startIndex = -1

    fun start(id: ULong, entries: List<FfiQueueEntry>) {
        startIndex = entries.indexOfFirst { it.entryId == id }
        if (startIndex < 0) return
        order = entries
        offset = 0f
        draggingId = id
    }

    fun drag(deltaY: Float) {
        val id = draggingId ?: return
        offset += deltaY
        val items = listState.layoutInfo.visibleItemsInfo
        val own = items.firstOrNull { it.key == id.toLong() } ?: return
        val center = own.offset + offset + own.size / 2f
        val target = items.firstOrNull { it.index != own.index && center >= it.offset && center < it.offset + it.size } ?: return
        val current = order ?: return
        if (own.index !in current.indices || target.index !in current.indices) return
        // The list anchors on its first visible row; keep the position when that row takes part.
        if (own.index == listState.firstVisibleItemIndex || target.index == listState.firstVisibleItemIndex) {
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
        order = current.toMutableList().apply { add(target.index, removeAt(own.index)) }
        offset += own.offset - target.offset
    }

    /** The entry and its new index, or null when it was dropped where it started. */
    fun finish(): Pair<ULong, Int>? {
        val id = draggingId ?: return null
        val index = order?.indexOfFirst { it.entryId == id } ?: -1
        draggingId = null
        offset = 0f
        if (index < 0 || index == startIndex) {
            order = null
            return null
        }
        return id to index
    }

    fun sync(entries: List<FfiQueueEntry>) {
        val dragged = draggingId
        if (dragged == null) {
            order = null
        } else if (entries.none { it.entryId == dragged } || entries.size != order?.size) {
            // The queue changed under the finger (cleared, replaced or refilled).
            draggingId = null
            offset = 0f
            order = null
        }
    }

    /** Scrolls while the dragged row is held against the top or bottom edge. */
    suspend fun autoScroll() {
        val id = draggingId ?: return
        while (draggingId == id) {
            withFrameNanos { }
            val info = listState.layoutInfo
            val own = info.visibleItemsInfo.firstOrNull { it.key == id.toLong() } ?: continue
            val top = own.offset + offset
            val bottom = top + own.size
            val step = own.size * AUTO_SCROLL_ROWS_PER_FRAME
            val wanted = when {
                top < info.viewportStartOffset -> -step
                bottom > info.viewportEndOffset - info.afterContentPadding -> step
                else -> 0f
            }
            if (wanted != 0f) drag(listState.scrollBy(wanted))
        }
    }

    private companion object {
        const val AUTO_SCROLL_ROWS_PER_FRAME = 0.12f
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueRow(
    entry: FfiQueueEntry,
    isCurrent: Boolean,
    isDragged: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val customColors = LocalPlasmaColors.current
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                when {
                    isDragged -> customColors.cardPressed
                    isCurrent -> customColors.card
                    else -> Color.Transparent
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = PageEdge, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(
            url = entry.track.artworkUrl,
            modifier = Modifier.size(48.dp),
            fallback = if (isCurrent) Icons.Default.Equalizer else Icons.Default.MusicNote,
            background = if (isCurrent) MaterialTheme.colorScheme.primary else customColors.card,
            tint = if (isCurrent) MaterialTheme.colorScheme.onPrimary else customColors.textSecondary,
            fallbackTitle = entry.track.title,
            fallbackArtist = entry.track.artist,
            sizeHint = 48.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.track.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${entry.track.artist} • ${formatDuration(entry.track.durationMs)}",
                style = MaterialTheme.typography.bodyMedium.copy(color = customColors.textSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Sıradan çıkar",
                tint = customColors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .pointerInput(entry.entryId) {
                    detectDragGestures(
                        onDragStart = { start() },
                        onDragEnd = { end() },
                        onDragCancel = { end() },
                        onDrag = { change, amount ->
                            change.consume()
                            move(amount.y)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.DragHandle,
                contentDescription = "Sürükleyerek sırala",
                tint = customColors.textSecondary
            )
        }
    }
}
