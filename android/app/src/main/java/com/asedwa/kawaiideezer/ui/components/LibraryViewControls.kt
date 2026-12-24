package com.asedwa.kawaiideezer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import uniffi.plasmawave_core.FfiLibrarySortOrder
import uniffi.plasmawave_core.FfiLibraryViewMode
import uniffi.plasmawave_core.FfiLibraryViewPrefs

/** Turkish label for each Rust-owned Library sort order. */
fun FfiLibrarySortOrder.label(): String = when (this) {
    FfiLibrarySortOrder.DEFAULT -> "Varsayılan"
    FfiLibrarySortOrder.ADDED_NEWEST -> "En yeni eklenen"
    FfiLibrarySortOrder.ADDED_OLDEST -> "En eski eklenen"
    FfiLibrarySortOrder.NAME_ASC -> "A–Z"
    FfiLibrarySortOrder.NAME_DESC -> "Z–A"
    FfiLibrarySortOrder.MOST_TRACKS -> "En çok şarkı"
}

private data class ViewModeOption(val mode: FfiLibraryViewMode, val label: String, val icon: ImageVector)

private val VIEW_MODE_OPTIONS = listOf(
    ViewModeOption(FfiLibraryViewMode.LIST, "Liste", Icons.AutoMirrored.Filled.ViewList),
    ViewModeOption(FfiLibraryViewMode.GRID, "Izgara", Icons.Default.GridView),
    ViewModeOption(FfiLibraryViewMode.COMPACT, "Kompakt", Icons.Default.ViewAgenda)
)

/**
 * Library view controls shared by the Library sheet and the Customization settings page.
 * All values are persisted by the Rust core; this composable only renders them.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryViewOptions(
    prefs: FfiLibraryViewPrefs,
    onChange: ((FfiLibraryViewPrefs) -> FfiLibraryViewPrefs) -> Unit,
    sortDateAvailable: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalPlasmaColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VIEW_MODE_OPTIONS.forEach { option ->
                val selected = prefs.mode == option.mode
                Surface(
                    onClick = { onChange { it.copy(mode = option.mode) } },
                    modifier = Modifier.weight(1f).height(76.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else colors.card,
                    border = BorderStroke(
                        1.5.dp,
                        if (selected) MaterialTheme.colorScheme.primary else colors.border.copy(alpha = 0.7f)
                    )
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            option.icon,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.primary else colors.textSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(option.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (prefs.mode == FfiLibraryViewMode.GRID) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Sütun sayısı", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                SingleChoiceSegmentedButtonRow {
                    val options = listOf(2, 3, 4)
                    options.forEachIndexed { index, n ->
                        SegmentedButton(
                            selected = prefs.gridColumns.toInt() == n,
                            onClick = { onChange { it.copy(gridColumns = n.toUByte()) } },
                            shape = SegmentedButtonDefaults.itemShape(index, options.size),
                            icon = {}
                        ) { Text(n.toString()) }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Sıralama")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FfiLibrarySortOrder.entries.forEach { order ->
                    val needsDate = order == FfiLibrarySortOrder.ADDED_NEWEST || order == FfiLibrarySortOrder.ADDED_OLDEST
                    FilterChip(
                        selected = prefs.sort == order,
                        onClick = { onChange { it.copy(sort = order) } },
                        enabled = !needsDate || sortDateAvailable,
                        label = { Text(order.label()) }
                    )
                }
            }
        }

        Column {
            SectionLabel("Ekranda göster")
            ToggleRow("Hızlı erişim kartları", "Sevdiğim Şarkılar, Flow ve İndirilenler en üstte", prefs.showQuickAccess) { v ->
                onChange { it.copy(showQuickAccess = v) }
            }
            ToggleRow("Sabitlenenler bölümü", "Ana sayfaya sabitlenen listeler ayrı başlıkta", prefs.showPinnedSection) { v ->
                onChange { it.copy(showPinnedSection = v) }
            }
            ToggleRow("Kaynak filtreleri", "Tümü / Deezer / Bu cihaz / Sabitlenenler", prefs.showSourceChips) { v ->
                onChange { it.copy(showSourceChips = v) }
            }
            ToggleRow("Alt bilgi", "Kaynak, şarkı sayısı ve indirildi işareti", prefs.showSubtitles) { v ->
                onChange { it.copy(showSubtitles = v) }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = LocalPlasmaColors.current.textSecondary,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalPlasmaColors.current.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        AppSwitch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryViewSheet(
    prefs: FfiLibraryViewPrefs,
    onChange: ((FfiLibraryViewPrefs) -> FfiLibraryViewPrefs) -> Unit,
    onReset: () -> Unit,
    sortDateAvailable: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Görünüm", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = onReset) { Text("Sıfırla") }
            }
            Spacer(Modifier.height(8.dp))
            LibraryViewOptions(prefs = prefs, onChange = onChange, sortDateAvailable = sortDateAvailable)
        }
    }
}

/** Large shortcut card shown in the Library quick-access row. */
@Composable
fun LibraryQuickAccessCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    /** Set for the Flow card only: opens the variety picker from the card's corner. */
    onChangeVariety: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = LocalPlasmaColors.current
    Surface(
        onClick = onClick,
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.5f))
    ) {
        if (onChangeVariety != null) {
            Box(contentAlignment = Alignment.TopEnd) {
                IconButton(onClick = onChangeVariety) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = "Flow çeşidini değiştir",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                if (loading) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Long-press actions for a Library playlist (replaces the per-card overflow button). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPlaylistActionsSheet(
    title: String,
    pinned: Boolean,
    onOpen: () -> Unit,
    onEditAppearance: () -> Unit,
    onTogglePin: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            val itemColors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
            ListItem(
                headlineContent = { Text("Aç") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable { onDismiss(); onOpen() }
            )
            ListItem(
                headlineContent = { Text("Görünümü düzenle") },
                supportingContent = { Text("Biçim, stil, ad ve kapak") },
                leadingContent = { Icon(Icons.Default.Edit, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable { onDismiss(); onEditAppearance() }
            )
            ListItem(
                headlineContent = { Text(if (pinned) "Ana sayfadan kaldır" else "Ana sayfaya sabitle") },
                leadingContent = { Icon(Icons.Default.PushPin, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier.clickable { onDismiss(); onTogglePin() }
            )
            if (onDownload != null) {
                ListItem(
                    headlineContent = { Text("Listeyi indir") },
                    supportingContent = { Text("Kalite seçerek çevrimdışı kaydet") },
                    leadingContent = { Icon(Icons.Default.Download, contentDescription = null) },
                    colors = itemColors,
                    modifier = Modifier.clickable { onDismiss(); onDownload() }
                )
            }
        }
    }
}
