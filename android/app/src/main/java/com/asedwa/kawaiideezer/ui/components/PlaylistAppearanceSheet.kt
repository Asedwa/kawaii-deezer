package com.asedwa.kawaiideezer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import uniffi.plasmawave_core.FfiPlaylist
import uniffi.plasmawave_core.FfiPlaylistAppearance
import uniffi.plasmawave_core.FfiPlaylistCardForm

/**
 * Edits one playlist's Library card. Cover and name come first (name is synced to Deezer for
 * Deezer playlists; the cover stays local), then the card form and background style.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistAppearanceSheet(
    playlist: FfiPlaylist,
    appearance: FfiPlaylistAppearance,
    coverUrl: String?,
    gridMode: Boolean,
    canEditDetails: Boolean,
    hasCustomCover: Boolean,
    /** Cover is app-local, so lists whose name is fixed (e.g. device lists) can still get one. */
    canEditCover: Boolean = canEditDetails,
    onChange: (FfiPlaylistAppearance) -> Unit,
    onRename: (String) -> Unit,
    onPickCover: () -> Unit,
    onRemoveCover: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    var name by remember(playlist.id, playlist.name) { mutableStateOf(playlist.name) }
    val isDeezer = playlist.id.startsWith("deezer:")

    @Composable
    fun SectionLabel(text: String) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }

    @Composable
    fun OptionTile(
        selected: Boolean,
        label: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        preview: @Composable BoxScope.() -> Unit
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) primary else colors.border.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp)
                )
                .background(if (selected) primary.copy(alpha = 0.10f) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp, horizontal = 4.dp)
        ) {
            Box(Modifier.height(34.dp).fillMaxWidth(), contentAlignment = Alignment.Center, content = preview)
            Spacer(Modifier.height(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    @Composable
    fun FormGlyph(width: Dp, height: Dp) {
        Box(
            Modifier
                .size(width, height)
                .clip(RoundedCornerShape(5.dp))
                .background(primary.copy(alpha = 0.55f))
        )
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1) Cover + name
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    ArtworkImage(
                        url = coverUrl,
                        modifier = Modifier
                            .size(96.dp)
                            .then(if (canEditCover) Modifier.clickable(onClick = onPickCover) else Modifier),
                        fallback = Icons.AutoMirrored.Filled.PlaylistPlay,
                        shape = RoundedCornerShape(14.dp),
                        sizeHint = 96.dp
                    )
                    if (canEditCover) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = "Kapak seç",
                                    tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (canEditDetails) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { if (it.length <= 120) name = it },
                            singleLine = true,
                            label = { Text("Liste adı") },
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { onRename(name) },
                                    enabled = name.isNotBlank() && name.trim() != playlist.name
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = "Adı kaydet")
                                }
                            }
                        )
                        Text(
                            if (isDeezer) "Ad Deezer'da da değişir; kapak yalnızca bu uygulamada görünür."
                            else "Bu cihazdaki liste",
                            style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                        )
                        if (hasCustomCover) {
                            TextButton(onClick = onRemoveCover, contentPadding = PaddingValues(0.dp)) {
                                Text("Özel kapağı kaldır")
                            }
                        }
                    } else {
                        Text(
                            playlist.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (canEditCover) "Ad değiştirilemez; kapak yalnızca bu uygulamada görünür."
                            else "Bu listenin adı ve kapağı değiştirilemez",
                            style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                        )
                        if (canEditCover && hasCustomCover) {
                            TextButton(onClick = onRemoveCover, contentPadding = PaddingValues(0.dp)) {
                                Text("Özel kapağı kaldır")
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.border.copy(alpha = 0.5f))

            // 2) Card form
            if (gridMode) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Kart biçimi")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            FfiPlaylistCardForm.DEFAULT to "Varsayılan",
                            FfiPlaylistCardForm.SQUARE to "Kare",
                            FfiPlaylistCardForm.RECTANGLE to "Dikdörtgen",
                            FfiPlaylistCardForm.BANNER to "Geniş"
                        ).forEach { (form, label) ->
                            OptionTile(
                                selected = appearance.form == form,
                                label = label,
                                onClick = { onChange(appearance.copy(form = form)) },
                                modifier = Modifier.weight(1f)
                            ) {
                                when (form) {
                                    FfiPlaylistCardForm.DEFAULT -> Icon(Icons.Default.AutoMode, null, tint = primary)
                                    FfiPlaylistCardForm.SQUARE -> FormGlyph(28.dp, 28.dp)
                                    FfiPlaylistCardForm.RECTANGLE -> FormGlyph(44.dp, 20.dp)
                                    FfiPlaylistCardForm.BANNER -> FormGlyph(60.dp, 26.dp)
                                }
                            }
                        }
                    }
                }
            }

            // 3) Background style
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Kart stili")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        null to "Varsayılan",
                        "CARD" to "Kart",
                        "TINTED" to "Renkli",
                        "OUTLINED" to "Çerçeveli"
                    ).forEach { (style, label) ->
                        OptionTile(
                            selected = appearance.style == style,
                            label = label,
                            onClick = { onChange(appearance.copy(style = style)) },
                            modifier = Modifier.weight(1f)
                        ) {
                            val glyph = Modifier.size(40.dp, 26.dp).clip(RoundedCornerShape(6.dp))
                            when (style) {
                                null -> Icon(Icons.Default.AutoMode, null, tint = primary)
                                "CARD" -> Box(glyph.background(colors.card))
                                "TINTED" -> Box(glyph.background(primary.copy(alpha = 0.30f)))
                                else -> Box(glyph.border(BorderStroke(1.5.dp, primary), RoundedCornerShape(6.dp)))
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sıfırla")
                }
                Button(
                    onClick = {
                        if (canEditDetails && name.isNotBlank() && name.trim() != playlist.name) {
                            onRename(name)
                        }
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Bitti", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
