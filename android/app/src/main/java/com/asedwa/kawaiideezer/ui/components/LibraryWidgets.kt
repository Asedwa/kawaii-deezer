package com.asedwa.kawaiideezer.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import uniffi.plasmawave_core.FfiHomeWidgetItem
import uniffi.plasmawave_core.FfiHomeWidgetSize
import uniffi.plasmawave_core.FfiPlaylist
import uniffi.plasmawave_core.FfiTrack

private fun FfiHomeWidgetItem.verticalPad(): Dp = when (size) {
    FfiHomeWidgetSize.COMPACT -> 8.dp
    FfiHomeWidgetSize.NORMAL -> 12.dp
    FfiHomeWidgetSize.EXPANDED -> 18.dp
}

/** Shared card frame for Library widgets; honours the widget's style, accent and size. */
@Composable
private fun LibraryWidgetCard(
    item: FfiHomeWidgetItem,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable (ColumnScope.() -> Unit)? = null
) {
    val colors = LocalPlasmaColors.current
    val visuals = resolveHomeWidgetVisuals(item, colors, MaterialTheme.colorScheme.primary)
    Surface(
        color = visuals.containerColor,
        border = visuals.borderStroke,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = item.verticalPad())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    homeWidgetKindIcon(item.kind),
                    contentDescription = null,
                    tint = visuals.accentColor,
                    modifier = Modifier.size(if (item.size == FfiHomeWidgetSize.COMPACT) 18.dp else 22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.customTitle?.takeIf { it.isNotBlank() } ?: title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.showSubtitle && !subtitle.isNullOrBlank() && item.size != FfiHomeWidgetSize.COMPACT) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                trailing?.invoke()
            }
            if (content != null) {
                Spacer(Modifier.height(8.dp))
                content()
            }
        }
    }
}

@Composable
fun LibrarySummaryWidget(
    item: FfiHomeWidgetItem,
    playlistCount: Int,
    trackCount: Long,
    favoriteCount: Int,
    storageBytes: Long
) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    LibraryWidgetCard(item = item, title = defaultTitleForHomeKind(item.kind), subtitle = "Kitaplığının genel görünümü") {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            listOf(
                "$playlistCount" to "Liste",
                "$trackCount" to "Şarkı",
                "$favoriteCount" to "Favori",
                Formatter.formatShortFileSize(context, storageBytes) to "Depolama"
            ).forEach { (value, label) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = primary))
                    Text(label, style = MaterialTheme.typography.labelSmall.copy(color = LocalPlasmaColors.current.textSecondary))
                }
            }
        }
    }
}

@Composable
fun FavoritesShuffleWidget(item: FfiHomeWidgetItem, favoriteCount: Int, onShuffle: () -> Unit) {
    LibraryWidgetCard(
        item = item,
        title = defaultTitleForHomeKind(item.kind),
        subtitle = if (favoriteCount > 0) "$favoriteCount favori şarkı karışık çalınır" else "Henüz favori şarkın yok",
        onClick = onShuffle.takeIf { favoriteCount > 0 },
        trailing = {
            FilledTonalIconButton(onClick = onShuffle, enabled = favoriteCount > 0) {
                Icon(Icons.Default.Shuffle, contentDescription = "Karışık çal")
            }
        }
    )
}

@Composable
fun LuckyPlaylistWidget(item: FfiHomeWidgetItem, playlistCount: Int, onPick: () -> Unit) {
    LibraryWidgetCard(
        item = item,
        title = defaultTitleForHomeKind(item.kind),
        subtitle = "$playlistCount liste arasından rastgele biri açılır",
        onClick = onPick.takeIf { playlistCount > 0 },
        trailing = {
            FilledTonalIconButton(onClick = onPick, enabled = playlistCount > 0) {
                Icon(Icons.Default.Casino, contentDescription = "Rastgele liste aç")
            }
        }
    )
}

@Composable
fun MostPlayedWidget(
    item: FfiHomeWidgetItem,
    tracks: List<FfiTrack>,
    currentTrackId: String?,
    onPlay: (List<FfiTrack>, Int) -> Unit
) {
    val shown = tracks.take(item.maxItems.toInt())
    LibraryWidgetCard(item = item, title = defaultTitleForHomeKind(item.kind), subtitle = "En çok çaldığın şarkılar") {
        if (shown.isEmpty()) {
            Text(
                "Dinledikçe burada görünecek",
                style = MaterialTheme.typography.bodySmall.copy(color = LocalPlasmaColors.current.textSecondary)
            )
        }
        shown.forEachIndexed { index, track ->
            val active = track.id == currentTrackId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onPlay(shown, index) }
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(22.dp)
                )
                ArtworkImage(url = track.artworkUrl, modifier = Modifier.size(36.dp), sizeHint = 36.dp,
                    fallbackTitle = track.title, fallbackArtist = track.artist)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.bodySmall.copy(color = LocalPlasmaColors.current.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun RecentPlaylistsWidget(
    item: FfiHomeWidgetItem,
    playlists: List<FfiPlaylist>,
    coverFor: (FfiPlaylist) -> String?,
    onOpen: (FfiPlaylist) -> Unit
) {
    val shown = playlists.take(item.maxItems.toInt())
    val coverSize = when (item.size) {
        FfiHomeWidgetSize.COMPACT -> 72.dp
        FfiHomeWidgetSize.NORMAL -> 96.dp
        FfiHomeWidgetSize.EXPANDED -> 124.dp
    }
    LibraryWidgetCard(item = item, title = defaultTitleForHomeKind(item.kind), subtitle = "Son açtığın listelere hızlı dönüş") {
        if (shown.isEmpty()) {
            Text(
                "Açtığın listeler burada görünecek",
                style = MaterialTheme.typography.bodySmall.copy(color = LocalPlasmaColors.current.textSecondary)
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.id }) { playlist ->
                    Column(
                        modifier = Modifier
                            .width(coverSize)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpen(playlist) }
                    ) {
                        ArtworkImage(
                            url = coverFor(playlist),
                            modifier = Modifier.size(coverSize),
                            fallback = Icons.AutoMirrored.Filled.PlaylistPlay,
                            shape = RoundedCornerShape(12.dp),
                            sizeHint = coverSize
                        )
                        Text(
                            playlist.name,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
