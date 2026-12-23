package com.asedwa.kawaiideezer.ui.components

import android.animation.ValueAnimator
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.asedwa.kawaiideezer.ui.FlowPickerState
import kotlinx.coroutines.launch
import uniffi.plasmawave_core.FfiFlowVariety
import uniffi.plasmawave_core.FfiFlowVarietyKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val FLOW_DISC_CAPACITY = 10

// Flow's own colours: the wheel looks the same on every theme.
private val MoodDisc = Color(0xFF5B3FA6)
private val GenreDisc = Color(0xFFA3305F)
private val WheelScrim = Color(0xEB0C0E0F)
private val MaxItemWidth = 78.dp
private val MinItemWidth = 48.dp
private val ItemHeight = 58.dp

/** One disc of the wheel; a group with many varieties continues on further discs. */
internal data class FlowDisc(val kind: FfiFlowVarietyKind, val varieties: List<FfiFlowVariety>)

internal fun flowDiscs(varieties: List<FfiFlowVariety>): List<FlowDisc> =
    listOf(FfiFlowVarietyKind.MOOD, FfiFlowVarietyKind.GENRE).flatMap { kind ->
        varieties.filter { it.kind == kind }.chunked(FLOW_DISC_CAPACITY).map { FlowDisc(kind, it) }
    }

/** Full-screen picker: varieties sit around a disc, the plain Flow in its centre. */
@Composable
fun FlowWheelPicker(
    state: FlowPickerState,
    selectedId: String,
    onPick: (FfiFlowVariety) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        CoverSystemBars()
        val discs = remember(state.varieties) {
            flowDiscs(state.varieties).ifEmpty { listOf(FlowDisc(FfiFlowVarietyKind.MOOD, emptyList())) }
        }
        val pager = rememberPagerState(
            initialPage = discs.indexOfFirst { disc -> disc.varieties.any { it.id == selectedId } }.coerceAtLeast(0)
        ) { discs.size }
        val entrance = remember { Animatable(if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f) }
        LaunchedEffect(Unit) {
            entrance.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
        }

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(WheelScrim)
                // A plain tap handler: screen readers get the close button, not a page-sized one.
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                .safeDrawingPadding()
        ) {
            val landscape = maxWidth > maxHeight
            val discSize = if (landscape) {
                min(maxHeight - 16.dp, 372.dp)
            } else {
                min(min(maxWidth - 48.dp, maxHeight - 200.dp), 372.dp)
            }

            @Composable
            fun Disc(modifier: Modifier, sidePadding: Dp) = HorizontalPager(
                state = pager,
                pageSpacing = 8.dp,
                contentPadding = PaddingValues(horizontal = sidePadding),
                verticalAlignment = Alignment.CenterVertically,
                key = { "${discs[it].kind}$it" },
                modifier = modifier.graphicsLayer {
                    alpha = entrance.value.coerceIn(0f, 1f)
                    scaleX = 0.8f + 0.2f * entrance.value
                    scaleY = scaleX
                    rotationZ = -24f * (1f - entrance.value)
                }
            ) { page ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    FlowDiscFace(discs[page], discSize, state, selectedId, onPick)
                }
            }

            if (landscape) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.width(210.dp).padding(start = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowWheelTabs(discs, pager)
                        FlowDiscDots(discs, pager)
                        FlowListStatus(state, Color.White, onRetry)
                        WheelCloseButton(onDismiss)
                    }
                    Disc(Modifier.weight(1f), sidePadding = 0.dp)
                }
            } else {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    FlowWheelTabs(discs, pager)
                    Spacer(Modifier.height(16.dp))
                    // Leaves the edge of the next disc in sight.
                    Disc(Modifier.fillMaxWidth(), sidePadding = (this@BoxWithConstraints.maxWidth - discSize) / 2)
                    Spacer(Modifier.height(12.dp))
                    FlowDiscDots(discs, pager)
                    FlowListStatus(state, Color.White, onRetry)
                    Spacer(Modifier.height(12.dp))
                    WheelCloseButton(onDismiss)
                }
            }
        }
    }
}

/** Dialog windows stay out of the status bar and cutout by default, which leaves a bright strip. */
@Composable
private fun CoverSystemBars() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        window.setDimAmount(0f)
        window.attributes = window.attributes.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }
}

@Composable
private fun WheelCloseButton(onDismiss: () -> Unit) {
    FilledIconButton(
        onClick = onDismiss,
        modifier = Modifier.size(56.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = Color.White.copy(alpha = 0.14f),
            contentColor = Color.White
        )
    ) {
        Icon(Icons.Default.Close, contentDescription = "Kapat")
    }
}

@Composable
private fun FlowWheelTabs(discs: List<FlowDisc>, pager: PagerState) {
    val scope = rememberCoroutineScope()
    val current = discs.getOrNull(pager.currentPage)?.kind
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(FfiFlowVarietyKind.MOOD to "Ruh hâli", FfiFlowVarietyKind.GENRE to "Tür").forEach { (kind, title) ->
            val target = discs.indexOfFirst { it.kind == kind }
            if (target < 0) return@forEach
            val active = kind == current
            TextButton(
                onClick = { if (!active) scope.launch { pager.animateScrollToPage(target) } },
                modifier = Modifier.heightIn(min = 48.dp).semantics { selected = active }
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}

/** Shows how many discs the current group has. */
@Composable
private fun FlowDiscDots(discs: List<FlowDisc>, pager: PagerState) {
    val kind = discs.getOrNull(pager.currentPage)?.kind ?: return
    val pages = discs.indices.filter { discs[it].kind == kind }
    if (pages.size < 2) {
        Spacer(Modifier.height(8.dp))
        return
    }
    val position = pages.indexOf(pager.currentPage) + 1
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = "Sayfa $position / ${pages.size}" }
    ) {
        pages.forEach { page ->
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (page == pager.currentPage) 1f else 0.35f))
            )
        }
    }
}

@Composable
private fun FlowDiscFace(
    disc: FlowDisc,
    size: Dp,
    state: FlowPickerState,
    selectedId: String,
    onPick: (FfiFlowVariety) -> Unit
) {
    val color = if (disc.kind == FfiFlowVarietyKind.GENRE) GenreDisc else MoodDisc
    val radius = size / 2 - ItemHeight / 2 - 12.dp
    // Neighbours at the top of the disc are the closest ones side by side.
    val itemWidth = if (disc.varieties.size < 5) MaxItemWidth else {
        (radius * sin(2 * PI / disc.varieties.size).toFloat()).coerceIn(MinItemWidth, MaxItemWidth)
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            // Swallows taps between the buttons, which would otherwise close the wheel.
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        disc.varieties.forEachIndexed { index, variety ->
            val angle = 2 * PI * index / disc.varieties.size
            FlowDiscButton(
                variety = variety,
                state = state,
                selected = variety.id == selectedId,
                discColor = color,
                idleColor = Color.Transparent,
                onPick = onPick,
                modifier = Modifier
                    .offset(x = radius * sin(angle).toFloat(), y = -radius * cos(angle).toFloat())
                    .size(itemWidth, ItemHeight)
            )
        }
        FlowDiscButton(
            variety = state.mix,
            state = state,
            selected = state.mix.id == selectedId,
            discColor = color,
            idleColor = Color.Black.copy(alpha = 0.22f),
            onPick = onPick,
            modifier = Modifier.size(min(104.dp, size * 0.3f)),
            round = true
        )
    }
}

@Composable
private fun FlowDiscButton(
    variety: FfiFlowVariety,
    state: FlowPickerState,
    selected: Boolean,
    discColor: Color,
    idleColor: Color,
    onPick: (FfiFlowVariety) -> Unit,
    modifier: Modifier,
    round: Boolean = false
) {
    val content = if (selected) discColor else Color.White
    Surface(
        onClick = { onPick(variety) },
        enabled = state.loadingId == null,
        shape = if (round) CircleShape else RoundedCornerShape(14.dp),
        color = if (selected) Color.White else idleColor,
        contentColor = content,
        modifier = modifier.semantics { this.selected = selected }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            FlowVarietyGlyph(variety.iconKey, state.loadingId == variety.id, content, if (round) 30.dp else 22.dp)
            Text(
                variety.title,
                fontSize = if (round) 14.sp else 12.sp,
                lineHeight = if (round) 17.sp else 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = if (round) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}
