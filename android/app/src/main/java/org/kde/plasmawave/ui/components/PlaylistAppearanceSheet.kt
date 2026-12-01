package org.kde.plasmawave.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.kde.plasmawave.theme.LocalPlasmaColors
import org.kde.plasmawave.ui.QuickCardShape
import org.kde.plasmawave.ui.QuickCardStyle
import uniffi.plasmawave_core.FfiPlaylist
import uniffi.plasmawave_core.FfiPlaylistAppearance
import uniffi.plasmawave_core.FfiPlaylistCardSpan

/**
 * Edits one playlist's Library card: span, shape, style (local only), name (synced to
 * Deezer for Deezer playlists) and a custom cover (local only).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistAppearanceSheet(
    playlist: FfiPlaylist,
    appearance: FfiPlaylistAppearance,
    gridMode: Boolean,
    canEditDetails: Boolean,
    hasCustomCover: Boolean,
    onChange: (FfiPlaylistAppearance) -> Unit,
    onRename: (String) -> Unit,
    onPickCover: () -> Unit,
    onRemoveCover: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalPlasmaColors.current
    var name by remember(playlist.id, playlist.name) { mutableStateOf(playlist.name) }
    val isDeezer = playlist.id.startsWith("deezer:")

    @Composable
    fun SectionLabel(text: String) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Text(
                    "Kartın kitaplıktaki görünümünü düzenle",
                    style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                )
            }

            if (gridMode) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Boyut")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            FfiPlaylistCardSpan.NORMAL to "1 sütun",
                            FfiPlaylistCardSpan.WIDE to "2 sütun",
                            FfiPlaylistCardSpan.FULL to "Tam satır"
                        ).forEach { (span, label) ->
                            FilterChip(
                                selected = appearance.span == span,
                                onClick = { onChange(appearance.copy(span = span)) },
                                label = { Text(label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Şekil")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = appearance.shape == null,
                        onClick = { onChange(appearance.copy(shape = null)) },
                        label = { Text("Varsayılan") }
                    )
                    QuickCardShape.entries.forEach { shape ->
                        FilterChip(
                            selected = appearance.shape == shape.name,
                            onClick = { onChange(appearance.copy(shape = shape.name)) },
                            label = { Text(shape.title) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Stil")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = appearance.style == null,
                        onClick = { onChange(appearance.copy(style = null)) },
                        label = { Text("Varsayılan") }
                    )
                    QuickCardStyle.entries.forEach { style ->
                        FilterChip(
                            selected = appearance.style == style.name,
                            onClick = { onChange(appearance.copy(style = style.name)) },
                            label = { Text(style.title) }
                        )
                    }
                }
            }

            if (canEditDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Liste adı")
                    OutlinedTextField(
                        value = name,
                        onValueChange = { if (it.length <= 120) name = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        supportingText = {
                            Text(if (isDeezer) "Deezer'daki liste adı da değişir" else "Yalnızca bu cihazdaki liste")
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { onRename(name) },
                                enabled = name.isNotBlank() && name.trim() != playlist.name
                            ) {
                                Icon(Icons.Default.Check, contentDescription = "Adı kaydet")
                            }
                        }
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Kapak fotoğrafı")
                    Text(
                        "Kapak yalnızca bu uygulamada görünür" + if (isDeezer) "; Deezer'daki kapak değişmez" else "",
                        style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = onPickCover, shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (hasCustomCover) "Değiştir" else "Fotoğraf seç")
                        }
                        if (hasCustomCover) {
                            OutlinedButton(onClick = onRemoveCover, shape = RoundedCornerShape(10.dp)) {
                                Text("Kapağı kaldır")
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Görünümü sıfırla")
                }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                    Text("Bitti", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
