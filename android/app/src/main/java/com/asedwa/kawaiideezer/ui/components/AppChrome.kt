package com.asedwa.kawaiideezer.ui.components

import android.os.Build
import android.view.Window
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.asedwa.kawaiideezer.R
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors

/** Distance of page content from the screen edge; every page uses the same one. */
val PageEdge = 16.dp

/**
 * Lets a list row reach the screen edges inside a container padded by [PageEdge], so its press
 * highlight spans the page while its content still lines up with the text around it.
 */
fun Modifier.fullBleed(): Modifier = layout { measurable, constraints ->
    val edge = PageEdge.roundToPx()
    val width = constraints.maxWidth + 2 * edge
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-edge, 0) }
}

/**
 * Lets a page with its own backdrop choose the status bar icon colour. The full player lies above
 * every page, so its choice wins.
 */
@Stable
class SystemBarIcons {
    private var page by mutableStateOf<Pair<Any, Boolean>?>(null)
    private var player by mutableStateOf<Pair<Any, Boolean>?>(null)

    val playerDarkIcons: Boolean? get() = player?.second
    val darkIcons: Boolean? get() = player?.second ?: page?.second

    internal fun set(owner: Any, dark: Boolean, isPlayer: Boolean) {
        if (isPlayer) player = owner to dark else page = owner to dark
    }

    /** A page that leaves while the next one is already shown must not clear the new choice. */
    internal fun clear(owner: Any) {
        if (player?.first === owner) player = null
        if (page?.first === owner) page = null
    }
}

val LocalSystemBarIcons = staticCompositionLocalOf { SystemBarIcons() }

/** Status bar icons for a page whose backdrop does not follow the theme background. */
@Composable
fun StatusBarIconsFor(contentColor: Color, isPlayer: Boolean = false, active: Boolean = true) {
    val icons = LocalSystemBarIcons.current
    val owner = remember { Any() }
    val dark = contentColor.luminance() < 0.5f
    DisposableEffect(icons, dark, active) {
        if (active) icons.set(owner, dark, isPlayer)
        onDispose { icons.clear(owner) }
    }
}

/** Applies the icon colours to the window; call once, inside the theme. */
@Composable
fun SystemBarsEffect(window: Window, icons: SystemBarIcons) {
    val background = MaterialTheme.colorScheme.background
    val surface = MaterialTheme.colorScheme.surface
    val themeDarkIcons = background.luminance() > 0.5f
    // Before Android 15 the bars are opaque and nothing is drawn behind them.
    val edgeToEdge = Build.VERSION.SDK_INT >= 35
    val statusDark = if (edgeToEdge) icons.darkIcons ?: themeDarkIcons else themeDarkIcons
    val navigationDark = if (edgeToEdge) icons.playerDarkIcons ?: themeDarkIcons else themeDarkIcons
    LaunchedEffect(window, statusDark, navigationDark, background, surface) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = statusDark
            isAppearanceLightNavigationBars = navigationDark
        }
        if (!edgeToEdge) {
            @Suppress("DEPRECATION")
            window.statusBarColor = background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = surface.toArgb()
        }
    }
}

/** The one switch of the app: on and off stay distinguishable on every card colour. */
@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val outline = LocalPlasmaColors.current.controlOutline
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = outline,
            uncheckedTrackColor = Color.Transparent,
            uncheckedBorderColor = outline
        )
    )
}

/** Tab labels share one narrow row, so they stop growing before the words are cut. */
@Composable
fun CappedFontScale(max: Float = 1.15f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    if (density.fontScale <= max) {
        content()
    } else {
        CompositionLocalProvider(LocalDensity provides Density(density.density, max), content = content)
    }
}

/**
 * Back arrow and title of a page opened from a tab. Placed inside content that already has
 * [PageEdge] padding; the arrow moves out so that its glyph, not its touch area, meets the edge.
 */
@Composable
fun PageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Same start as the title of a top app bar.
            modifier = Modifier.weight(1f).offset(x = (-8).dp)
        )
        actions()
    }
}

/** What an empty list shows: the mascot, one sentence and, when there is one, the next step. */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    val colors = LocalPlasmaColors.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.ic_header_logo),
            contentDescription = null,
            modifier = Modifier.size(96.dp),
            colorFilter = ColorFilter.tint(
                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
                BlendMode.Modulate
            )
        )
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/**
 * Softens the line where scrolled content meets the status bar. A plain gradient on top of the
 * content, reaching up behind the status bar: no offscreen layer, so scrolling costs one extra
 * rectangle per frame. [belowStatusBar] is false when the page itself starts at the screen edge.
 */
@Composable
fun Modifier.topEdgeFade(belowStatusBar: Boolean = true, visible: () -> Boolean): Modifier {
    val color = MaterialTheme.colorScheme.background
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    return drawWithCache {
        val status = statusBarTop.toPx()
        val top = if (belowStatusBar) -status else 0f
        val bottom = top + status + 16.dp.toPx()
        val brush = Brush.verticalGradient(
            0f to color.copy(alpha = 0.96f),
            (status / (bottom - top)).coerceIn(0f, 0.99f) to color.copy(alpha = 0.90f),
            1f to color.copy(alpha = 0f),
            startY = top,
            endY = bottom
        )
        onDrawWithContent {
            drawContent()
            if (visible()) drawRect(brush, topLeft = Offset(0f, top), size = Size(size.width, bottom - top))
        }
    }
}

/** A theme at a glance: its surface with its accent inside. The accent alone is not unique. */
@Composable
fun ThemeDot(surface: Color, accent: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(18.dp)) {
        drawCircle(surface)
        drawCircle(accent, radius = size.minDimension * 0.27f)
        drawCircle(accent.copy(alpha = 0.55f), radius = size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
    }
}
