package org.kde.plasmawave.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.kde.plasmawave.player.SleepTimerState
import org.kde.plasmawave.theme.LocalPlasmaColors
import org.kde.plasmawave.ui.CustomThemeSpec
import org.kde.plasmawave.ui.MainViewModel
import uniffi.plasmawave_core.FfiHomeWidgetItem
import uniffi.plasmawave_core.FfiHomeWidgetSize
import uniffi.plasmawave_core.FfiQuickArtistItem
import uniffi.plasmawave_core.FfiTrack
import kotlin.random.Random

private fun formatWidgetClockMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}

private fun parseWidgetHexColor(hex: String, fallback: Color): Color = try {
    val clean = if (hex.startsWith("#")) hex else "#$hex"
    Color(AndroidColor.parseColor(clean))
} catch (_: Exception) {
    fallback
}

private fun mapWidgetQuickArtists(items: List<FfiQuickArtistItem>): List<Triple<String, String?, Int>> =
    items.map { Triple(it.artist, it.sampleTrack.artworkUrl, it.playCount.toInt()) }

@Composable
private fun PlasmaWidgetSurface(
    widgetItem: FfiHomeWidgetItem,
    icon: ImageVector,
    defaultTitle: String,
    subtitle: String? = null,
    trailing: (@Composable (Color) -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(HomeWidgetVisualTokens, Boolean) -> Unit
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    val visuals = resolveHomeWidgetVisuals(widgetItem, colors, primary)
    val isCompact = widgetItem.size == FfiHomeWidgetSize.COMPACT
    val isExpanded = widgetItem.size == FfiHomeWidgetSize.EXPANDED

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = visuals.containerColor,
        border = visuals.borderStroke ?: BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isCompact) 12.dp else 14.dp, vertical = if (isCompact) 10.dp else 13.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isCompact) 26.dp else 30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(visuals.accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = visuals.accentColor,
                        modifier = Modifier.size(if (isCompact) 15.dp else 17.dp)
                    )
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = widgetItem.customTitle?.takeIf { it.isNotBlank() } ?: defaultTitle,
                        style = if (isCompact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null && widgetItem.showSubtitle && (isExpanded || !isCompact)) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (trailing != null) {
                    trailing(visuals.accentColor)
                }
            }
            Spacer(Modifier.height(if (isCompact) 8.dp else 10.dp))
            content(visuals, isCompact)
        }
    }
}

@Composable
fun TrendingChartsWidgetCard(
    viewModel: MainViewModel,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val tracks by viewModel.trendingChartTracks.collectAsState()
    val colors = LocalPlasmaColors.current

    LaunchedEffect(Unit) {
        if (tracks.isEmpty()) {
            viewModel.refreshTrendingCharts()
        }
    }

    val limit = widgetItem.maxItems.toInt().coerceIn(4, 20)
    val visible = remember(tracks, limit) { tracks.take(limit) }
    val cardWidth = when (widgetItem.size) {
        FfiHomeWidgetSize.COMPACT -> 96.dp
        FfiHomeWidgetSize.NORMAL -> 114.dp
        FfiHomeWidgetSize.EXPANDED -> 132.dp
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.AutoMirrored.Filled.TrendingUp,
        defaultTitle = "Trend Şarkılar",
        subtitle = "Deezer listelerinde öne çıkanlar",
        trailing = { accent ->
            IconButton(
                onClick = { viewModel.refreshTrendingCharts(forceRefresh = true) },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Yenile", tint = accent, modifier = Modifier.size(17.dp))
            }
        },
        modifier = modifier
    ) { visuals, _ ->
        if (visible.isEmpty()) {
            Text(
                text = "Trendler yükleniyor...",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(visible, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                    Column(
                        modifier = Modifier
                            .width(cardWidth)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.playbackManager.playTrackList(visible, idx) }
                    ) {
                        Box(modifier = Modifier.size(cardWidth)) {
                            ArtworkImage(
                                url = track.artworkUrl,
                                modifier = Modifier.fillMaxSize(),
                                fallback = Icons.Default.MusicNote,
                                shape = RoundedCornerShape(12.dp),
                                fallbackTitle = track.title,
                                fallbackArtist = track.artist,
                                sizeHint = cardWidth
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.68f),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (idx < 3) visuals.accentColor else Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(visuals.accentColor.copy(alpha = 0.92f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Çal", tint = Color.White, modifier = Modifier.size(17.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatsHomeWidgetCard(
    viewModel: MainViewModel,
    onOpenFullStats: () -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val stats by viewModel.trackListeningStats.collectAsState()
    val totalListeningMs by viewModel.totalListeningTimeMs.collectAsState()
    val totalListeningFormatted = remember(totalListeningMs) { viewModel.formatDurationTr(totalListeningMs) }
    val colors = LocalPlasmaColors.current
    val totalPlays = remember(stats) { stats.sumOf { it.playCount } }
    val itemLimit = if (widgetItem.size == FfiHomeWidgetSize.COMPACT) {
        widgetItem.maxItems.toInt().coerceAtMost(2)
    } else {
        widgetItem.maxItems.toInt().coerceIn(1, 8)
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.BarChart,
        defaultTitle = "En Çok Dinlenenler",
        subtitle = if (totalPlays > 0) "$totalListeningFormatted • $totalPlays dinlenme" else null,
        trailing = { accent ->
            TextButton(
                onClick = onOpenFullStats,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Tümü", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
            }
        },
        modifier = modifier
    ) { visuals, isCompact ->
        if (stats.isEmpty()) {
            Text(
                text = "Şarkı dinledikçe burada sıralanır",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(if (isCompact) 4.dp else 6.dp)) {
                stats.take(itemLimit).forEachIndexed { idx, s ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.32f))
                            .clickable {
                                val tracks = stats.map { it.track }
                                if (tracks.isNotEmpty()) viewModel.playbackManager.playTrackList(tracks, idx)
                            }
                            .padding(horizontal = 8.dp, vertical = if (isCompact) 5.dp else 6.dp)
                    ) {
                        Text(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (idx == 0) visuals.accentColor else colors.textSecondary,
                            modifier = Modifier.width(20.dp)
                        )
                        val thumbSize = if (isCompact) 32.dp else 38.dp
                        ArtworkImage(
                            url = s.track.artworkUrl,
                            modifier = Modifier.size(thumbSize),
                            fallback = Icons.Default.MusicNote,
                            shape = RoundedCornerShape(7.dp),
                            fallbackTitle = s.track.title,
                            fallbackArtist = s.track.artist,
                            sizeHint = thumbSize
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = s.track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = s.track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = visuals.accentColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "${s.playCount}x",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = visuals.accentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QuickArtistWidgetCard(
    viewModel: MainViewModel,
    allTracks: List<FfiTrack>,
    onArtistClick: (String) -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val stats by viewModel.trackListeningStats.collectAsState()
    val colors = LocalPlasmaColors.current
    val artistLimit = widgetItem.maxItems.toInt().coerceIn(4, 20)

    var artists by remember(artistLimit) {
        mutableStateOf(mapWidgetQuickArtists(viewModel.getCachedQuickArtists(artistLimit)))
    }
    LaunchedEffect(allTracks.size, stats.size, artistLimit) {
        val mapped = mapWidgetQuickArtists(
            viewModel.loadQuickArtists(limit = artistLimit, fallbackTracks = allTracks)
        )
        if (mapped != artists) {
            artists = mapped
        }
    }

    val avatarSize = when (widgetItem.size) {
        FfiHomeWidgetSize.COMPACT -> 48.dp
        FfiHomeWidgetSize.NORMAL -> 58.dp
        FfiHomeWidgetSize.EXPANDED -> 68.dp
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.PersonSearch,
        defaultTitle = "Sanatçılar",
        subtitle = "Tek dokunuşla sanatçının parçalarına git",
        modifier = modifier
    ) { visuals, isCompact ->
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (isCompact) 10.dp else 12.dp)) {
            items(artists, key = { it.first }) { (artistName, artUrl, _) ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(avatarSize + 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onArtistClick(artistName) }
                        .padding(vertical = 2.dp)
                ) {
                    ArtworkImage(
                        url = artUrl,
                        modifier = Modifier
                            .size(avatarSize)
                            .clip(CircleShape)
                            .border(1.5.dp, visuals.accentColor.copy(alpha = 0.55f), CircleShape),
                        fallback = Icons.Default.Person,
                        shape = CircleShape,
                        sizeHint = avatarSize
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = artistName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun QuickThemeWidgetCard(
    activeThemeId: String,
    customThemes: List<CustomThemeSpec>,
    onSelectTheme: (String) -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val presets = remember(customThemes) {
        listOf(
            Triple("org.kde.breeze-dark", "Breeze Dark", Color(0xFF3DAEE9)),
            Triple("org.kde.oxygen-night", "Oxygen Night", Color(0xFF60A5FA)),
            Triple("org.kde.nothing", "Nothing", Color(0xFFD71921)),
            Triple("org.kde.oxidized-copper", "Copper", Color(0xFF4FB3A2)),
            Triple("org.kde.breeze-light", "Breeze Light", Color(0xFF0078D7)),
            Triple("org.kde.twilight-sparkle", "Twilight", Color(0xFFA855F7)),
            Triple("org.kde.pinkie-pie", "Pinkie", Color(0xFFEC4899))
        ) + customThemes.map { spec ->
            Triple(spec.id, spec.name, parseWidgetHexColor(spec.accentHex, Color(0xFF3DAEE9)))
        }
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.Palette,
        defaultTitle = "Hızlı Tema",
        modifier = modifier
    ) { _, _ ->
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets, key = { it.first }) { (id, label, swatch) ->
                val selected = id == activeThemeId
                Surface(
                    onClick = { onSelectTheme(id) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) swatch.copy(alpha = 0.22f) else MaterialTheme.colorScheme.background.copy(alpha = 0.42f),
                    border = BorderStroke(
                        width = if (selected) 1.4.dp else 1.dp,
                        color = if (selected) swatch else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(swatch)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LuckyPickWidgetCard(
    viewModel: MainViewModel,
    tracks: List<FfiTrack>,
    onPlayTrack: (FfiTrack) -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val colors = LocalPlasmaColors.current
    var seed by remember(tracks.size) { mutableLongStateOf(Random.nextLong().let { if (it < 0) -it else it }) }
    val chosenTrack = remember(tracks, seed) {
        viewModel.pickLuckyTrack(tracks, seed)
    } ?: return

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.Casino,
        defaultTitle = "Şanslı Seçim",
        trailing = { accent ->
            IconButton(
                onClick = { seed = Random.nextLong().let { if (it < 0) -it else it } },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Başka seç", tint = accent, modifier = Modifier.size(18.dp))
            }
        },
        modifier = modifier
    ) { visuals, isCompact ->
        val artSize = if (isCompact) 42.dp else 50.dp
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            visuals.accentColor.copy(alpha = 0.12f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.45f)
                        )
                    )
                )
                .clickable { onPlayTrack(chosenTrack) }
                .padding(if (isCompact) 8.dp else 10.dp)
        ) {
            ArtworkImage(
                url = chosenTrack.artworkUrl,
                modifier = Modifier.size(artSize),
                fallback = Icons.Default.MusicNote,
                shape = RoundedCornerShape(10.dp),
                fallbackTitle = chosenTrack.title,
                fallbackArtist = chosenTrack.artist,
                sizeHint = artSize
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = chosenTrack.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = chosenTrack.artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledIconButton(
                onClick = { onPlayTrack(chosenTrack) },
                modifier = Modifier.size(36.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = visuals.accentColor,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Çal", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
fun SleepTimerWidgetCard(
    viewModel: MainViewModel,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val sleepTimerState = viewModel.playbackManager.sleepTimerState.collectAsState().value

    val statusBadge = when (sleepTimerState) {
        is SleepTimerState.Off -> null
        is SleepTimerState.EndOfTrack -> "Şarkı sonu"
        is SleepTimerState.Countdown -> formatWidgetClockMs(sleepTimerState.remainingMs)
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.Bedtime,
        defaultTitle = "Uyku Zamanlayıcı",
        trailing = { accent ->
            if (statusBadge != null) {
                Surface(
                    onClick = { viewModel.playbackManager.cancelSleepTimer() },
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = statusBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Close, contentDescription = "Kapat", tint = accent, modifier = Modifier.size(13.dp))
                    }
                }
            }
        },
        modifier = modifier
    ) { visuals, _ ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf(15, 30, 45).forEach { mins ->
                Surface(
                    onClick = { viewModel.playbackManager.startSleepTimerMinutes(mins) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, visuals.accentColor.copy(alpha = 0.25f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "$mins dk",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            Surface(
                onClick = { viewModel.playbackManager.startSleepTimerEndOfTrack() },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, visuals.accentColor.copy(alpha = 0.25f)),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Son",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
fun MoodMixWidgetCard(
    viewModel: MainViewModel,
    tracks: List<FfiTrack>,
    onStartMix: (List<FfiTrack>) -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val moods = remember {
        listOf(
            Triple("energetic", "Enerjik Miks" to "Yüksek tempo", Icons.Default.Bolt to Color(0xFFF59E0B)),
            Triple("night", "Gece Sürüşü" to "Karanlık & akıcı", Icons.Default.NightsStay to Color(0xFF6366F1)),
            Triple("focus", "Odak Modu" to "Sakin & derin", Icons.Default.CenterFocusStrong to Color(0xFF10B981)),
            Triple("chill", "Rahatlatıcı" to "Hafif tınılar", Icons.Default.Spa to Color(0xFF38BDF8))
        )
    }

    val cardWidth = when (widgetItem.size) {
        FfiHomeWidgetSize.COMPACT -> 118.dp
        FfiHomeWidgetSize.NORMAL -> 134.dp
        FfiHomeWidgetSize.EXPANDED -> 150.dp
    }
    val cardHeight = when (widgetItem.size) {
        FfiHomeWidgetSize.COMPACT -> 118.dp
        FfiHomeWidgetSize.NORMAL -> 136.dp
        FfiHomeWidgetSize.EXPANDED -> 152.dp
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.AutoAwesome,
        defaultTitle = "Ruh Hali Miksleri",
        subtitle = "Anında tek dokunuşla miks başlat",
        modifier = modifier
    ) { _, _ ->
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(moods, key = { it.first }) { (moodId, labels, iconAndColor) ->
                val (title, sub) = labels
                val (icon, tint) = iconAndColor
                Box(
                    modifier = Modifier
                        .width(cardWidth)
                        .height(cardHeight)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    tint.copy(alpha = 0.42f),
                                    tint.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.surface
                                )
                            )
                        )
                        .border(1.dp, tint.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                        .clickable {
                            val mixed = viewModel.filterMoodMixTracks(tracks, moodId, 20)
                            onStartMix(mixed)
                        }
                        .padding(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tint.copy(alpha = 0.24f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(end = 36.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalPlasmaColors.current.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(tint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "Başlat",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RecentTracksWidgetCard(
    tracks: List<FfiTrack>,
    onPlayTrack: (Int) -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val colors = LocalPlasmaColors.current
    val limit = widgetItem.maxItems.toInt().coerceIn(3, 20)
    val sliced = remember(tracks, limit) { tracks.take(limit) }
    val coverSize = when (widgetItem.size) {
        FfiHomeWidgetSize.COMPACT -> 76.dp
        FfiHomeWidgetSize.NORMAL -> 94.dp
        FfiHomeWidgetSize.EXPANDED -> 112.dp
    }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.History,
        defaultTitle = "Son Dinlenenler",
        modifier = modifier
    ) { visuals, _ ->
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(sliced, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                Column(
                    modifier = Modifier
                        .width(coverSize)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPlayTrack(idx) }
                ) {
                    Box(modifier = Modifier.size(coverSize)) {
                        ArtworkImage(
                            url = track.artworkUrl,
                            modifier = Modifier.fillMaxSize(),
                            fallback = Icons.Default.MusicNote,
                            shape = RoundedCornerShape(12.dp),
                            fallbackTitle = track.title,
                            fallbackArtist = track.artist,
                            sizeHint = coverSize
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(visuals.accentColor.copy(alpha = 0.9f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun ListeningSummaryWidgetCard(
    viewModel: MainViewModel,
    onOpenFullStats: () -> Unit,
    widgetItem: FfiHomeWidgetItem,
    modifier: Modifier = Modifier
) {
    val stats by viewModel.trackListeningStats.collectAsState()
    val totalListeningMs by viewModel.totalListeningTimeMs.collectAsState()
    val totalListeningFormatted = remember(totalListeningMs) { viewModel.formatDurationTr(totalListeningMs) }
    val colors = LocalPlasmaColors.current
    val totalPlays = remember(stats) { stats.sumOf { it.playCount } }

    PlasmaWidgetSurface(
        widgetItem = widgetItem,
        icon = Icons.Default.Speed,
        defaultTitle = "Dinleme Özeti",
        trailing = { accent ->
            TextButton(
                onClick = onOpenFullStats,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Detay", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
            }
        },
        modifier = modifier
    ) { visuals, isCompact ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SummaryBentoTile(
                label = "Süre",
                value = totalListeningFormatted.ifBlank { "0 dk" },
                accent = visuals.accentColor,
                textSecondary = colors.textSecondary,
                compact = isCompact,
                modifier = Modifier.weight(1f)
            )
            SummaryBentoTile(
                label = "Şarkı",
                value = "${stats.size}",
                accent = visuals.accentColor,
                textSecondary = colors.textSecondary,
                compact = isCompact,
                modifier = Modifier.weight(1f)
            )
            SummaryBentoTile(
                label = "Dinlenme",
                value = "$totalPlays",
                accent = visuals.accentColor,
                textSecondary = colors.textSecondary,
                compact = isCompact,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SummaryBentoTile(
    label: String,
    value: String,
    accent: Color,
    textSecondary: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.10f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 9.dp)
        ) {
            Text(
                text = value,
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = textSecondary
            )
        }
    }
}
