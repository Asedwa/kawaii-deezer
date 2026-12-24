package com.asedwa.kawaiideezer.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.MainViewModel
import com.asedwa.kawaiideezer.ui.components.StatusBarIconsFor
import com.asedwa.kawaiideezer.ui.components.ArtworkImage
import com.asedwa.kawaiideezer.ui.components.TrackListItem
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import uniffi.plasmawave_core.FfiAlbum
import uniffi.plasmawave_core.FfiArtist
import uniffi.plasmawave_core.FfiArtistProfile
import uniffi.plasmawave_core.upscaleArtworkUrl

private const val POPULAR_COLLAPSED_COUNT = 5
private const val ARTIST_HERO_SIZE_PX = 1000u

private sealed interface ArtistLoadState {
    data object Loading : ArtistLoadState
    data class Loaded(val profile: FfiArtistProfile) : ArtistLoadState
    data object Failed : ArtistLoadState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistScreen(
    viewModel: MainViewModel,
    artistId: String,
    seed: FfiArtist?,
    onBack: () -> Unit,
    onAlbumClick: (FfiAlbum) -> Unit,
    onArtistClick: (FfiArtist) -> Unit
) {
    val colors = LocalPlasmaColors.current
    var state by remember(artistId) { mutableStateOf<ArtistLoadState>(ArtistLoadState.Loading) }
    var retry by remember(artistId) { mutableIntStateOf(0) }
    var popularExpanded by rememberSaveable(artistId) { mutableStateOf(false) }
    LaunchedEffect(artistId, retry) {
        state = ArtistLoadState.Loading
        state = viewModel.getArtistProfile(artistId)
            ?.let { ArtistLoadState.Loaded(it) }
            ?: ArtistLoadState.Failed
    }

    val profile = (state as? ArtistLoadState.Loaded)?.profile
    val artist = profile?.artist ?: seed
    val topTracks = profile?.topTracks.orEmpty()
    val currentTrackId by viewModel.playbackManager.currentTrackId.collectAsState()
    // The upscale itself lives in the Rust core; Deezer only returns a medium-sized picture here.
    val heroUrl = remember(artist?.pictureUrl) {
        artist?.pictureUrl?.takeIf { it.isNotBlank() }?.let { upscaleArtworkUrl(it, ARTIST_HERO_SIZE_PX) }
    }
    val fansLabel = remember(artist?.nbFans) {
        artist?.nbFans?.takeIf { it > 0u }?.let {
            NumberFormat.getIntegerInstance(Locale.forLanguageTag("tr-TR")).format(it.toLong()) + " hayran"
        }
    }

    val listState = rememberLazyListState()
    val headerScrolledAway by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // White over the photo; the theme's own icons once the solid top bar covers it.
    StatusBarIconsFor(if (headerScrolledAway) MaterialTheme.colorScheme.onSurface else Color.White)
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomBarClearance(16.dp))
        ) {
            item(key = "hero") {
                Box(modifier = Modifier.fillMaxWidth().height(if (isLandscape) 240.dp else 340.dp)) {
                    ArtworkImage(
                        url = heroUrl,
                        modifier = Modifier.fillMaxSize(),
                        fallback = Icons.Default.Person,
                        shape = RectangleShape,
                        background = colors.card
                    )
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.35f),
                                0.35f to Color.Transparent,
                                0.6f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.78f)
                            )
                        )
                    )
                    Column(
                        modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            artist?.name.orEmpty(),
                            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (fansLabel != null) {
                            Text(
                                fansLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                        }
                    }
                }
            }

            item(key = "actions") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { viewModel.playbackManager.playTrackList(topTracks, 0) },
                        enabled = topTracks.isNotEmpty()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Çal")
                    }
                    OutlinedButton(
                        onClick = { viewModel.playbackManager.playTrackList(topTracks.shuffled(), 0) },
                        enabled = topTracks.isNotEmpty()
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Karıştır")
                    }
                }
            }

            when (state) {
                ArtistLoadState.Loading -> item(key = "loading") {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
                ArtistLoadState.Failed -> item(key = "failed") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Sanatçı yüklenemedi", color = colors.textSecondary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { retry++ }) { Text("Tekrar dene") }
                    }
                }
                is ArtistLoadState.Loaded -> Unit
            }

            if (topTracks.isNotEmpty()) {
                item(key = "popular_title") { SectionTitle("Popüler") }
                val visible = if (popularExpanded) topTracks else topTracks.take(POPULAR_COLLAPSED_COUNT)
                itemsIndexed(visible, key = { index, track -> "top:$index:${track.id}" }) { index, track ->
                    TrackListItem(
                        track = track,
                        isPlaying = currentTrackId == track.id,
                        onClick = { viewModel.playbackManager.playTrackList(topTracks, index) },
                        onLongClick = { viewModel.openTrackMenu(track) }
                    )
                }
                if (topTracks.size > POPULAR_COLLAPSED_COUNT) {
                    item(key = "popular_toggle") {
                        TextButton(
                            onClick = { popularExpanded = !popularExpanded },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text(if (popularExpanded) "Daha az" else "Daha fazla")
                        }
                    }
                }
            }

            profile?.albums?.takeIf { it.isNotEmpty() }?.let { albums ->
                item(key = "albums") { AlbumRowSection("Albümler", albums, onAlbumClick) }
            }
            profile?.singles?.takeIf { it.isNotEmpty() }?.let { singles ->
                item(key = "singles") { AlbumRowSection("Single ve EP'ler", singles, onAlbumClick) }
            }
            profile?.related?.takeIf { it.isNotEmpty() }?.let { related ->
                item(key = "related") {
                    Column {
                        SectionTitle("Benzer sanatçılar")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(related) { other ->
                                Column(
                                    modifier = Modifier
                                        .width(116.dp)
                                        .clickable { onArtistClick(other) },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    ArtworkImage(
                                        url = other.pictureUrl,
                                        modifier = Modifier.size(116.dp),
                                        fallback = Icons.Default.Person,
                                        shape = CircleShape,
                                        sizeHint = 116.dp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        other.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        TopAppBar(
            title = { if (headerScrolledAway) Text(artist?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .background(
                            if (headerScrolledAway) Color.Transparent else Color.Black.copy(alpha = 0.32f),
                            CircleShape
                        )
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Geri",
                        tint = if (headerScrolledAway) MaterialTheme.colorScheme.onSurface else Color.White
                    )
                }
            },
            windowInsets = WindowInsets.statusBars.only(WindowInsetsSides.Top),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (headerScrolledAway) MaterialTheme.colorScheme.surface else Color.Transparent
            )
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp)
    )
}

@Composable
private fun AlbumRowSection(title: String, albums: List<FfiAlbum>, onAlbumClick: (FfiAlbum) -> Unit) {
    val colors = LocalPlasmaColors.current
    Column {
        SectionTitle(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(albums) { album ->
                Column(
                    modifier = Modifier
                        .width(140.dp)
                        .clickable { onAlbumClick(album) }
                ) {
                    ArtworkImage(
                        url = album.coverUrl,
                        modifier = Modifier.size(140.dp),
                        fallback = Icons.Default.Album,
                        shape = RoundedCornerShape(10.dp),
                        sizeHint = 140.dp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        album.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    album.releaseDate?.takeIf { it.length >= 4 }?.let { date ->
                        Text(
                            date.take(4),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
