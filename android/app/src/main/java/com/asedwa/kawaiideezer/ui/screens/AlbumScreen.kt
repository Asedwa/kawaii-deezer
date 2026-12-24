package com.asedwa.kawaiideezer.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.MainViewModel
import com.asedwa.kawaiideezer.ui.components.PageEdge
import com.asedwa.kawaiideezer.ui.components.ArtworkImage
import com.asedwa.kawaiideezer.ui.components.TrackListItem
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import uniffi.plasmawave_core.FfiAlbum
import uniffi.plasmawave_core.FfiTrack

private sealed interface AlbumTracksState {
    data object Loading : AlbumTracksState
    data class Loaded(val tracks: List<FfiTrack>) : AlbumTracksState
    data object Failed : AlbumTracksState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(
    viewModel: MainViewModel,
    album: FfiAlbum,
    onBack: () -> Unit,
    onArtistClick: (String) -> Unit
) {
    val colors = LocalPlasmaColors.current
    var tracksState by remember(album.id) { mutableStateOf<AlbumTracksState>(AlbumTracksState.Loading) }
    var details by remember(album.id) { mutableStateOf<FfiAlbum?>(null) }
    var retry by remember(album.id) { mutableIntStateOf(0) }
    LaunchedEffect(album.id, retry) {
        tracksState = AlbumTracksState.Loading
        // Album track payloads can omit the album name and per-track artwork; fill them from
        // the album itself, as the search screen does.
        val tracks = viewModel.getAlbumTracks(album.id).map { track ->
            track.copy(
                album = track.album.ifBlank { album.title },
                artworkUrl = track.artworkUrl?.takeIf { it.isNotBlank() } ?: album.coverUrl
            )
        }
        tracksState = if (tracks.isEmpty()) AlbumTracksState.Failed else AlbumTracksState.Loaded(tracks)
    }
    LaunchedEffect(album.id) { details = viewModel.getAlbumDetails(album.id) }

    val tracks = (tracksState as? AlbumTracksState.Loaded)?.tracks.orEmpty()
    val savedAlbumIds by viewModel.savedAlbumIds.collectAsState()
    val isSaved = album.id in savedAlbumIds
    val currentTrackId by viewModel.playbackManager.currentTrackId.collectAsState()

    val year = (details?.releaseDate ?: album.releaseDate)?.takeIf { it.length >= 4 }?.take(4)
    val trackCount = if (tracks.isNotEmpty()) tracks.size else (details?.nbTracks ?: album.nbTracks).toInt()
    val totalMinutes = remember(tracks) { (tracks.sumOf { it.durationMs } / 60_000u).toLong() }
    val metaLine = listOfNotNull(
        year,
        trackCount.takeIf { it > 0 }?.let { "$it şarkı" },
        totalMinutes.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} sa ${it % 60} dk" else "$it dk" }
    ).joinToString(" · ")

    val listState = rememberLazyListState()
    val headerScrolledAway by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { if (headerScrolledAway) Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                windowInsets = WindowInsets.statusBars.only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = bottomBarClearance(16.dp))
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PageEdge),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val coverSize = if (isLandscape) 160.dp else 232.dp
                    ArtworkImage(
                        url = album.coverUrl ?: details?.coverUrl,
                        modifier = Modifier.size(coverSize),
                        fallback = Icons.Default.Album,
                        shape = RoundedCornerShape(14.dp),
                        background = colors.card,
                        sizeHint = coverSize
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        album.title,
                        style = MaterialTheme.typography.headlineLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (album.artistName.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            album.artistName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable { onArtistClick(album.artistName) }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (metaLine.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { viewModel.playbackManager.playTrackList(tracks, 0) },
                            enabled = tracks.isNotEmpty()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Çal")
                        }
                        OutlinedButton(
                            onClick = { viewModel.playbackManager.playTrackList(tracks.shuffled(), 0) },
                            enabled = tracks.isNotEmpty()
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Karıştır")
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = {
                            val target = details?.takeIf { it.id == album.id } ?: album
                            viewModel.toggleAlbumSaved(target)
                        }) {
                            Icon(
                                if (isSaved) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = if (isSaved) "Kitaplıktan kaldır" else "Kitaplığa kaydet",
                                tint = if (isSaved) MaterialTheme.colorScheme.primary else colors.textSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            when (tracksState) {
                AlbumTracksState.Loading -> item(key = "loading") {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
                AlbumTracksState.Failed -> item(key = "failed") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Şarkılar yüklenemedi", color = colors.textSecondary)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { retry++ }) { Text("Tekrar dene") }
                    }
                }
                is AlbumTracksState.Loaded -> itemsIndexed(
                    tracks,
                    key = { index, track -> "track:$index:${track.id}" }
                ) { index, track ->
                    TrackListItem(
                        track = track,
                        isPlaying = currentTrackId == track.id,
                        onClick = { viewModel.playbackManager.playTrackList(tracks, index) },
                        onLongClick = { viewModel.openTrackMenu(track) },
                        trackNumber = index + 1
                    )
                }
            }
        }
    }
}
