package com.asedwa.kawaiideezer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.FlowPickerState
import uniffi.plasmawave_core.FfiFlowVariety

/** Every Flow variety on one scrolling page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowSheetPicker(
    state: FlowPickerState,
    selectedId: String,
    onPick: (FfiFlowVariety) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalPlasmaColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Flow çeşidi",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "Kapat", tint = colors.textSecondary)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 108.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "mix", span = { GridItemSpan(maxLineSpan) }) {
                FlowTile(
                    variety = state.mix,
                    subtitle = "Bütün zevklerinden, alıştığın Flow",
                    selected = selectedId == state.mix.id,
                    state = state,
                    onPick = onPick
                )
            }
            section("Ruh hâli", state.moods, selectedId, state, onPick)
            section("Tür", state.genres, selectedId, state, onPick)
            if (!state.hasVarieties) {
                item(key = "status", span = { GridItemSpan(maxLineSpan) }) {
                    FlowListStatus(state, colors.textSecondary, onRetry, Modifier.padding(vertical = 12.dp))
                }
            }
        }
    }
}

private fun LazyGridScope.section(
    title: String,
    varieties: List<FfiFlowVariety>,
    selectedId: String,
    state: FlowPickerState,
    onPick: (FfiFlowVariety) -> Unit
) {
    if (varieties.isEmpty()) return
    item(key = "title:$title", span = { GridItemSpan(maxLineSpan) }) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = LocalPlasmaColors.current.textSecondary,
            modifier = Modifier.padding(top = 12.dp, bottom = 2.dp).semantics { heading() }
        )
    }
    items(varieties, key = { it.id }) { variety ->
        FlowTile(variety, null, selectedId == variety.id, state, onPick)
    }
}

@Composable
private fun FlowTile(
    variety: FfiFlowVariety,
    subtitle: String?,
    selected: Boolean,
    state: FlowPickerState,
    onPick: (FfiFlowVariety) -> Unit
) {
    val colors = LocalPlasmaColors.current
    val scheme = MaterialTheme.colorScheme
    val content = if (selected) scheme.onPrimary else scheme.onSurface
    Surface(
        onClick = { onPick(variety) },
        enabled = state.loadingId == null,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) scheme.primary else colors.card,
        contentColor = content,
        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected }
    ) {
        Row(
            Modifier
                .heightIn(min = if (subtitle == null) 48.dp else 60.dp)
                .padding(horizontal = if (subtitle == null) 10.dp else 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowVarietyGlyph(
                iconKey = variety.iconKey,
                loading = state.loadingId == variety.id,
                tint = if (selected) content else scheme.primary,
                size = if (subtitle == null) 20.dp else 28.dp
            )
            Spacer(Modifier.width(if (subtitle == null) 8.dp else 14.dp))
            Column {
                Text(
                    variety.title,
                    style = if (subtitle == null) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) content else colors.textSecondary
                    )
                }
            }
        }
    }
}
