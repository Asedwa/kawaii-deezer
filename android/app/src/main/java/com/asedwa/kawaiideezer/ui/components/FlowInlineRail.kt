package com.asedwa.kawaiideezer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.ui.FlowPickerState
import com.asedwa.kawaiideezer.ui.FlowPickerStyle
import uniffi.plasmawave_core.FfiFlowVariety

/** Colours of a rail, so it can sit on a themed card or on the player's glass. */
data class FlowRailColors(
    val chip: Color,
    val content: Color,
    val icon: Color,
    val selectedChip: Color,
    val selectedContent: Color,
    val border: Color? = null
)

/** Flow varieties as one scrolling row of chips. */
@Composable
fun FlowInlineRail(
    varieties: List<FfiFlowVariety>,
    state: FlowPickerState,
    selectedId: String,
    colors: FlowRailColors,
    onPick: (FfiFlowVariety) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp)
) {
    val listState = rememberLazyListState()
    val selectedIndex = varieties.indexOfFirst { it.id == selectedId }
    LaunchedEffect(selectedIndex) {
        if (selectedIndex > 0) listState.scrollToItem(selectedIndex)
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(varieties, key = { it.id }) { variety ->
            val selected = variety.id == selectedId
            val content = if (selected) colors.selectedContent else colors.content
            Surface(
                onClick = { onPick(variety) },
                enabled = state.loadingId == null,
                shape = RoundedCornerShape(12.dp),
                color = if (selected) colors.selectedChip else colors.chip,
                contentColor = content,
                border = colors.border?.let { BorderStroke(1.dp, it) },
                modifier = Modifier.semantics { this.selected = selected }
            ) {
                Row(
                    Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FlowVarietyGlyph(
                        variety.iconKey,
                        state.loadingId == variety.id,
                        if (selected) content else colors.icon,
                        18.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(variety.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
        if (!state.hasVarieties) {
            item(key = "status") { FlowListStatus(state, colors.content, onRetry) }
        }
    }
}

/** The player's Flow row: a pill that opens the picker, or the rail for the inline style. */
@Composable
fun FlowPlayerRow(
    playing: FfiFlowVariety,
    state: FlowPickerState,
    style: FlowPickerStyle,
    accent: Color,
    glassSurface: Color,
    glassBorder: Color,
    onPick: (FfiFlowVariety) -> Unit,
    onOpenPicker: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (style == FlowPickerStyle.INLINE) {
        FlowInlineRail(
            varieties = state.varieties,
            state = state,
            selectedId = playing.id,
            colors = FlowRailColors(
                chip = glassSurface,
                content = Color.White,
                icon = accent,
                selectedChip = Color.White,
                selectedContent = Color(0xFF16181A),
                border = glassBorder
            ),
            onPick = onPick,
            onRetry = onRetry,
            modifier = modifier,
            contentPadding = PaddingValues(0.dp)
        )
        return
    }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            onClick = onOpenPicker,
            shape = RoundedCornerShape(12.dp),
            color = glassSurface,
            contentColor = Color.White,
            border = BorderStroke(1.dp, glassBorder)
        ) {
            Row(
                Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowVarietyGlyph(playing.iconKey, state.loadingId != null, accent, 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Flow: ${playing.title}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Çeşidi değiştir",
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
