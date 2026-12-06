package com.asedwa.kawaiideezer.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.theme.PlasmaCustomColors
import com.asedwa.kawaiideezer.ui.MainViewModel
import com.asedwa.kawaiideezer.ui.SearchCategory
import com.asedwa.kawaiideezer.ui.SearchStatus
import com.asedwa.kawaiideezer.ui.components.ArtworkImage
import com.asedwa.kawaiideezer.ui.components.TrackListItem
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import uniffi.plasmawave_core.FfiAlbum
import uniffi.plasmawave_core.FfiArtist
import uniffi.plasmawave_core.FfiPlaylist
import uniffi.plasmawave_core.FfiSearchOverview
import uniffi.plasmawave_core.FfiSearchTopKind
import uniffi.plasmawave_core.FfiSearchTopResult
import uniffi.plasmawave_core.FfiTrack

private const val OVERVIEW_TRACK_COUNT = 4

private val searchChips = listOf(
    SearchCategory.ALL to "Tümü",
    SearchCategory.TRACKS to "Şarkılar",
    SearchCategory.ARTISTS to "Sanatçılar",
    SearchCategory.ALBUMS to "Albümler",
    SearchCategory.PLAYLISTS to "Çalma listeleri"
)

@Composable
fun SearchScreen(
    viewModel: MainViewModel,
    onPlaylistClick: (FfiPlaylist) -> Unit,
    onArtistClick: (FfiArtist) -> Unit,
    onAlbumClick: (FfiAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val externalTrigger by viewModel.externalSearchTrigger.collectAsState()
    val savedQuery by viewModel.searchQuery.collectAsState()
    var query by remember { mutableStateOf(externalTrigger?.first ?: savedQuery) }
    val category by viewModel.searchCategory.collectAsState()
    val overview by viewModel.searchOverview.collectAsState()
    val status by viewModel.searchStatus.collectAsState()
    val trackResults by viewModel.searchResults.collectAsState()
    val albumResults by viewModel.searchAlbums.collectAsState()
    val artistResults by viewModel.searchArtists.collectAsState()
    val playlistResults by viewModel.searchPlaylists.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val currentTrackId by viewModel.playbackManager.currentTrackId.collectAsState()
    val customColors = LocalPlasmaColors.current
    val focusManager = LocalFocusManager.current

    // Arama dışarıdan açıldığında (ör. eşleşmesi bulunamayan sanatçı adı) yalnızca sorgu
    // ve ilgili çip ayarlanır; artık otomatik olarak bir detay sayfası açılmaz.
    LaunchedEffect(externalTrigger) {
        externalTrigger?.let { (newQuery, newCat, _) ->
            query = newQuery
            viewModel.search(newQuery, newCat, immediate = true)
            viewModel.clearExternalSearchTrigger()
        }
    }

    val runSearch: (String) -> Unit = { text ->
        query = text
        viewModel.search(text, category, immediate = true)
    }
    val commitQuery: () -> Unit = { viewModel.commitRecentSearch(query) }
    val selectCategory: (SearchCategory) -> Unit = { cat ->
        viewModel.setCategory(cat)
        if (query.isNotBlank()) viewModel.search(query, cat, immediate = true)
    }
    val openArtist: (FfiArtist) -> Unit = { commitQuery(); onArtistClick(it) }
    val openAlbum: (FfiAlbum) -> Unit = { commitQuery(); onAlbumClick(it) }
    val openPlaylist: (FfiPlaylist) -> Unit = { commitQuery(); onPlaylistClick(it) }
    val playFrom: (List<FfiTrack>, Int) -> Unit = { list, index ->
        commitQuery()
        viewModel.playbackManager.playTrackList(list, index)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                viewModel.search(it, category)
            },
            placeholder = { Text("Şarkı, sanatçı, albüm ara") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = if (customColors.legacyUiMode) MaterialTheme.colorScheme.primary else customColors.textSecondary
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        viewModel.search("", category)
                    }) {
                        Icon(imageVector = Icons.Default.Clear, contentDescription = "Temizle")
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                commitQuery()
                if (query.isNotBlank()) viewModel.search(query, category, immediate = true)
                focusManager.clearFocus()
            }),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = customColors.card,
                unfocusedContainerColor = customColors.card,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = customColors.border
            ),
            modifier = Modifier.fillMaxWidth()
        )

        if (query.isBlank()) {
            RecentSearches(
                recent = recentSearches,
                onPick = { picked ->
                    runSearch(picked)
                    viewModel.commitRecentSearch(picked)
                },
                onRemove = { viewModel.removeRecentSearch(it) },
                onClear = { viewModel.clearRecentSearches() },
                customColors = customColors
            )
            return@Column
        }

        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(searchChips) { (cat, label) ->
                FilterChip(
                    selected = category == cat,
                    onClick = { selectCategory(cat) },
                    label = { Text(label) },
                    leadingIcon = {
                        Icon(imageVector = categoryIcon(cat), contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = customColors.card,
                        labelColor = customColors.textSecondary
                    ),
                    shape = RoundedCornerShape(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        val hasResults = when (category) {
            SearchCategory.ALL -> overview?.hasContent() == true
            SearchCategory.TRACKS -> trackResults.isNotEmpty()
            SearchCategory.ALBUMS -> albumResults.isNotEmpty()
            SearchCategory.ARTISTS -> artistResults.isNotEmpty()
            SearchCategory.PLAYLISTS -> playlistResults.isNotEmpty()
        }
        SearchStateGate(
            status = status,
            hasResults = hasResults,
            query = query,
            customColors = customColors,
            onRetry = { viewModel.search(query, category, immediate = true) }
        ) {
            when (category) {
                SearchCategory.ALL -> overview?.let { loaded ->
                    OverviewResults(
                        overview = loaded,
                        currentTrackId = currentTrackId,
                        customColors = customColors,
                        onSeeAll = selectCategory,
                        onPlay = playFrom,
                        onTrackMenu = { viewModel.openTrackMenu(it) },
                        onArtistClick = openArtist,
                        onAlbumClick = openAlbum,
                        onPlaylistClick = openPlaylist
                    )
                }
                SearchCategory.TRACKS -> ResultList {
                    itemsIndexed(trackResults, key = { _, it -> it.id }) { index, track ->
                        TrackListItem(
                            track = track,
                            isPlaying = currentTrackId == track.id,
                            onClick = { playFrom(trackResults, index) },
                            onLongClick = { viewModel.openTrackMenu(track) }
                        )
                    }
                }
                SearchCategory.ALBUMS -> ResultList {
                    items(albumResults, key = { it.id }) { album ->
                        ResultRow(
                            title = album.title,
                            subtitle = "${album.artistName} · Albüm",
                            imageUrl = album.coverUrl,
                            fallback = Icons.Default.Album,
                            circular = false,
                            customColors = customColors,
                            onClick = { openAlbum(album) }
                        )
                    }
                }
                SearchCategory.ARTISTS -> ResultList {
                    items(artistResults, key = { it.id }) { artist ->
                        ResultRow(
                            title = artist.name,
                            subtitle = "Sanatçı",
                            imageUrl = artist.pictureUrl,
                            fallback = Icons.Default.Person,
                            circular = true,
                            customColors = customColors,
                            onClick = { openArtist(artist) }
                        )
                    }
                }
                SearchCategory.PLAYLISTS -> ResultList {
                    items(playlistResults, key = { it.id }) { pl ->
                        ResultRow(
                            title = pl.name,
                            subtitle = "${pl.trackCount} şarkı · Çalma listesi",
                            imageUrl = pl.artworkUrl,
                            fallback = Icons.Default.CloudQueue,
                            circular = false,
                            customColors = customColors,
                            onClick = { openPlaylist(pl) }
                        )
                    }
                }
            }
        }
    }
}

private fun FfiSearchOverview.hasContent(): Boolean =
    topResult != null || tracks.isNotEmpty() || artists.isNotEmpty() ||
        albums.isNotEmpty() || playlists.isNotEmpty()

/**
 * Chooses between results, a loading indicator, the error state and the no-results text.
 * Previous results stay visible while a new search loads, with a thin progress bar on top.
 */
@Composable
private fun SearchStateGate(
    status: SearchStatus,
    hasResults: Boolean,
    query: String,
    customColors: PlasmaCustomColors,
    onRetry: () -> Unit,
    content: @Composable () -> Unit
) {
    when {
        status == SearchStatus.ERROR -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Arama başarısız oldu. Bağlantını kontrol et.",
                style = MaterialTheme.typography.bodyMedium.copy(color = customColors.textSecondary)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onRetry) { Text("Tekrar dene") }
        }
        hasResults -> Column(modifier = Modifier.fillMaxSize()) {
            if (status == SearchStatus.LOADING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            content()
        }
        status == SearchStatus.LOADING -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        }
        else -> CenteredHint("\"$query\" için sonuç bulunamadı", customColors)
    }
}

private fun categoryIcon(cat: SearchCategory): ImageVector = when (cat) {
    SearchCategory.ALL -> Icons.Default.ViewModule
    SearchCategory.TRACKS -> Icons.Default.MusicNote
    SearchCategory.ALBUMS -> Icons.Default.Album
    SearchCategory.ARTISTS -> Icons.Default.Person
    SearchCategory.PLAYLISTS -> Icons.Default.Folder
}

@Composable
private fun RecentSearches(
    recent: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    customColors: PlasmaCustomColors
) {
    if (recent.isEmpty()) {
        CenteredHint("Şarkı, sanatçı veya albüm ara", customColors)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = bottomBarClearance(16.dp))
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Son aramalar",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClear) { Text("Temizle") }
            }
        }
        items(recent, key = { it }) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onPick(entry) }
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = customColors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    entry,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { onRemove(entry) }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Kaldır",
                        tint = customColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewResults(
    overview: FfiSearchOverview,
    currentTrackId: String?,
    customColors: PlasmaCustomColors,
    onSeeAll: (SearchCategory) -> Unit,
    onPlay: (List<FfiTrack>, Int) -> Unit,
    onTrackMenu: (FfiTrack) -> Unit,
    onArtistClick: (FfiArtist) -> Unit,
    onAlbumClick: (FfiAlbum) -> Unit,
    onPlaylistClick: (FfiPlaylist) -> Unit
) {
    val top = overview.topResult
    val shownTracks = overview.tracks.take(OVERVIEW_TRACK_COUNT)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomBarClearance(16.dp))
    ) {
        if (top != null) {
            item(key = "top") {
                OverviewSectionTitle("En iyi sonuç")
                TopResultCard(
                    top = top,
                    customColors = customColors,
                    onArtistClick = onArtistClick,
                    onAlbumClick = onAlbumClick,
                    onTrackClick = { track ->
                        // Şarkı en iyi sonuçsa, özet şarkı listesinden o şarkıdan itibaren çalınır.
                        val index = overview.tracks.indexOfFirst { it.id == track.id }
                        if (index >= 0) onPlay(overview.tracks, index) else onPlay(listOf(track), 0)
                    }
                )
            }
        }
        if (shownTracks.isNotEmpty()) {
            item(key = "tracks-title") {
                OverviewSectionTitle("Şarkılar") { onSeeAll(SearchCategory.TRACKS) }
            }
            itemsIndexed(shownTracks, key = { _, it -> "track:${it.id}" }) { index, track ->
                TrackListItem(
                    track = track,
                    isPlaying = currentTrackId == track.id,
                    onClick = { onPlay(overview.tracks, index) },
                    onLongClick = { onTrackMenu(track) }
                )
            }
        }
        if (overview.artists.isNotEmpty()) {
            item(key = "artists") {
                OverviewSectionTitle("Sanatçılar") { onSeeAll(SearchCategory.ARTISTS) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(overview.artists, key = { it.id }) { artist ->
                        RowTile(
                            title = artist.name,
                            subtitle = "Sanatçı",
                            imageUrl = artist.pictureUrl,
                            fallback = Icons.Default.Person,
                            circular = true,
                            customColors = customColors,
                            onClick = { onArtistClick(artist) }
                        )
                    }
                }
            }
        }
        if (overview.albums.isNotEmpty()) {
            item(key = "albums") {
                OverviewSectionTitle("Albümler") { onSeeAll(SearchCategory.ALBUMS) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(overview.albums, key = { it.id }) { album ->
                        RowTile(
                            title = album.title,
                            subtitle = album.artistName,
                            imageUrl = album.coverUrl,
                            fallback = Icons.Default.Album,
                            circular = false,
                            customColors = customColors,
                            onClick = { onAlbumClick(album) }
                        )
                    }
                }
            }
        }
        if (overview.playlists.isNotEmpty()) {
            item(key = "playlists") {
                OverviewSectionTitle("Çalma listeleri") { onSeeAll(SearchCategory.PLAYLISTS) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(overview.playlists, key = { it.id }) { pl ->
                        RowTile(
                            title = pl.name,
                            subtitle = "${pl.trackCount} şarkı",
                            imageUrl = pl.artworkUrl,
                            fallback = Icons.Default.CloudQueue,
                            circular = false,
                            customColors = customColors,
                            onClick = { onPlaylistClick(pl) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewSectionTitle(text: String, onSeeAll: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.weight(1f)
        )
        if (onSeeAll != null) {
            TextButton(onClick = onSeeAll) { Text("Tümünü gör") }
        }
    }
}

@Composable
private fun TopResultCard(
    top: FfiSearchTopResult,
    customColors: PlasmaCustomColors,
    onArtistClick: (FfiArtist) -> Unit,
    onAlbumClick: (FfiAlbum) -> Unit,
    onTrackClick: (FfiTrack) -> Unit
) {
    // Seçim Rust çekirdeğinde yapılır; burada yalnızca türüne göre gösterilir.
    val artist = top.artist
    val album = top.album
    val track = top.track
    val content: TopResultContent = when (top.kind) {
        FfiSearchTopKind.ARTIST -> artist?.let {
            TopResultContent(it.name, "Sanatçı", it.pictureUrl, Icons.Default.Person, true) { onArtistClick(it) }
        }
        FfiSearchTopKind.ALBUM -> album?.let {
            TopResultContent(it.title, "Albüm · ${it.artistName}", it.coverUrl, Icons.Default.Album, false) { onAlbumClick(it) }
        }
        FfiSearchTopKind.TRACK -> track?.let {
            TopResultContent(it.title, "Şarkı · ${it.artist}", it.artworkUrl, Icons.Default.MusicNote, false) { onTrackClick(it) }
        }
    } ?: return

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = content.onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = customColors.card)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                url = content.imageUrl,
                modifier = Modifier.size(92.dp),
                fallback = content.fallback,
                shape = if (content.circular) CircleShape else RoundedCornerShape(10.dp),
                background = customColors.border,
                sizeHint = 92.dp
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    content.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    content.label,
                    style = MaterialTheme.typography.bodyMedium.copy(color = customColors.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private class TopResultContent(
    val title: String,
    val label: String,
    val imageUrl: String?,
    val fallback: ImageVector,
    val circular: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun RowTile(
    title: String,
    subtitle: String,
    imageUrl: String?,
    fallback: ImageVector,
    circular: Boolean,
    customColors: PlasmaCustomColors,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(130.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = if (circular) Alignment.CenterHorizontally else Alignment.Start
    ) {
        ArtworkImage(
            url = imageUrl,
            modifier = Modifier.size(130.dp),
            fallback = fallback,
            shape = if (circular) CircleShape else RoundedCornerShape(10.dp),
            background = customColors.border,
            sizeHint = 130.dp
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall.copy(color = customColors.textSecondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ResultList(
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomBarClearance(16.dp)),
        content = content
    )
}

@Composable
private fun ResultRow(
    title: String,
    subtitle: String,
    imageUrl: String?,
    fallback: ImageVector,
    circular: Boolean,
    customColors: PlasmaCustomColors,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = customColors.card)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                url = imageUrl,
                modifier = Modifier.size(48.dp),
                fallback = fallback,
                shape = if (circular) CircleShape else RoundedCornerShape(6.dp),
                background = customColors.border
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = customColors.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CenteredHint(text: String, customColors: PlasmaCustomColors) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(color = customColors.textSecondary)
        )
    }
}
