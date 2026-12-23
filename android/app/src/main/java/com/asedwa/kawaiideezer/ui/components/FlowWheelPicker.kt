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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.asedwa.kawaiideezer.ui.FlowPickerState
import kotlinx.coroutines.launch
import uniffi.plasmawave_core.FfiFlowVariety
import uniffi.plasmawave_core.FfiFlowVarietyKind
import uniffi.plasmawave_core.flowWheelColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal const val FLOW_DISC_CAPACITY = 10

private const val SCRIM_ALPHA = 0.92f
/** Degrees a disc turns while it travels one page. */
private const val ROLL_PER_PAGE = 80f
private val SidePanelWidth = 210.dp
private val MaxItemWidth = 78.dp
private val MinItemWidth = 48.dp
private val ItemHeight = 58.dp

/** One disc of the wheel; a group with many varieties continues on further discs. */
internal data class FlowDisc(val kind: FfiFlowVarietyKind, val varieties: List<FfiFlowVariety>)

internal fun flowDiscs(varieties: List<FfiFlowVariety>): List<FlowDisc> =
    listOf(FfiFlowVarietyKind.MOOD, FfiFlowVarietyKind.GENRE).flatMap { kind ->
        varieties.filter { it.kind == kind }.chunked(FLOW_DISC_CAPACITY).map { FlowDisc(kind, it) }
    }

/**
 * How far an item has come out of the hub, from 0 (hidden) to 1 (in place), while its disc is
 * [distance] pages away from the centre. Items follow each other around the disc.
 */
internal fun flowItemBloom(distance: Float, index: Int, count: Int): Float {
    val delay = 0.8f * index / count.coerceAtLeast(1)
    val progress = ((1f - abs(distance)) * 1.9f - delay).coerceIn(0f, 1f)
    val left = 1f - progress
    return 1f - left * left * left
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
        val animated = remember { ValueAnimator.areAnimatorsEnabled() }
        val entrance = remember { Animatable(if (animated) 0f else 1f) }
        val accent = MaterialTheme.colorScheme.primary
        val colors = remember(accent) { flowWheelColors(accent.toArgb().toUInt()) }
        LaunchedEffect(Unit) {
            entrance.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
        }

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color(colors.scrimArgb.toInt()).copy(alpha = SCRIM_ALPHA))
                // A plain tap handler: screen readers get the close button, not a page-sized one.
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                // The sides stay open, so a disc slides off the screen instead of stopping at an inset.
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
        ) {
            val landscape = maxWidth > maxHeight
            val discSize = if (landscape) {
                min(maxHeight - 16.dp, 372.dp)
            } else {
                min(min(maxWidth - 48.dp, maxHeight - 200.dp), 372.dp)
            }

            @Composable
            fun Disc(modifier: Modifier, padding: PaddingValues, spacing: Dp = 8.dp) = HorizontalPager(
                state = pager,
                pageSpacing = spacing,
                contentPadding = padding,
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
                    val disc = discs[page]
                    FlowDiscFace(
                        disc = disc,
                        color = Color((if (disc.kind == FfiFlowVarietyKind.GENRE) colors.genreArgb else colors.moodArgb).toInt()),
                        size = discSize,
                        // Read while drawing, so a swipe does not recompose the discs.
                        distance = { if (animated) page - pager.currentPage - pager.currentPageOffsetFraction else 0f },
                        state = state,
                        selectedId = selectedId,
                        onPick = onPick
                    )
                }
            }

            if (landscape) {
                val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
                val direction = LocalLayoutDirection.current
                val start = insets.calculateStartPadding(direction)
                val end = insets.calculateEndPadding(direction)
                val pageWidth = maxWidth - start - SidePanelWidth - end
                Disc(
                    Modifier.fillMaxSize(),
                    PaddingValues(start = start + SidePanelWidth, end = end),
                    // Far enough apart that a resting neighbour does not show behind the side panel.
                    spacing = max(8.dp, start + SidePanelWidth + (discSize - pageWidth) / 2)
                )
                Column(
                    Modifier.align(Alignment.CenterStart).padding(start = start).width(SidePanelWidth).padding(start = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowWheelTabs(discs, pager)
                    FlowDiscDots(discs, pager)
                    FlowListStatus(state, Color.White, onRetry)
                    WheelCloseButton(onDismiss)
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
                    Disc(
                        Modifier.fillMaxWidth(),
                        PaddingValues(horizontal = (this@BoxWithConstraints.maxWidth - discSize) / 2)
                    )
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
    color: Color,
    size: Dp,
    distance: () -> Float,
    state: FlowPickerState,
    selectedId: String,
    onPick: (FfiFlowVariety) -> Unit
) {
    // Keeps the corners of an item inside the disc at every angle it rolls through.
    val radius = size / 2 - hypot(MaxItemWidth.value / 2, ItemHeight.value / 2).dp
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
            FlowDiscButton(
                variety = variety,
                state = state,
                selected = variety.id == selectedId,
                discColor = color,
                idleColor = Color.Transparent,
                onPick = onPick,
                modifier = Modifier
                    .graphicsLayer {
                        val away = distance()
                        val bloom = flowItemBloom(away, index, disc.varieties.size)
                        val angle = 2 * PI * index / disc.varieties.size + Math.toRadians((away * ROLL_PER_PAGE).toDouble())
                        val reach = radius.toPx() * bloom
                        translationX = reach * sin(angle).toFloat()
                        translationY = -reach * cos(angle).toFloat()
                        scaleX = 0.3f + 0.7f * bloom
                        scaleY = scaleX
                        alpha = bloom
                    }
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
