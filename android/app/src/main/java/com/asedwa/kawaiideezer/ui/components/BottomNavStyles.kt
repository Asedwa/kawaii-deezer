package com.asedwa.kawaiideezer.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors

/**
 * Bottom navigation layouts. The id list and the fallback for unknown values live in Rust
 * (`core_settings::NAV_BAR_STYLES` / `normalize_nav_bar_style`); this enum only adds labels.
 */
enum class NavBarStyle(val id: String, val title: String, val subtitle: String) {
    CLASSIC("CLASSIC", "Klasik", "Tam genişlikte çubuk ve üstünde mini oynatıcı"),
    DOCK("DOCK", "Yüzen cam dock", "Mini oynatıcı ve sekmeler tek yuvarlak kutuda"),
    PILL("PILL", "Yüzen hap", "Ortada ikonlu hap, seçili sekme adıyla genişler"),
    CENTER("CENTER", "Ortada çalan şarkı", "Çalan şarkının kapağı sekmelerin ortasında");

    companion object {
        fun fromId(id: String): NavBarStyle = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/**
 * Height a floating bottom bar covers at the bottom of the content. Content is drawn behind the
 * floating styles so the backdrop shows around them; scroll containers add this to their bottom
 * padding so the last items can still scroll above the bar.
 */
val LocalBottomBarPadding = compositionLocalOf { 0.dp }

/** Trailing padding for a scroll container: [minimum], or enough to clear a floating bottom bar. */
@Composable
fun bottomBarClearance(minimum: Dp = 0.dp): Dp {
    val bar = LocalBottomBarPadding.current
    return if (bar > 0.dp) maxOf(minimum, bar + 12.dp) else minimum
}

/** One bottom-bar destination as drawn by the floating styles. */
data class NavBarDestination(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    val onClick: () -> Unit
)

/** Now-playing info the CENTER style needs; null when nothing is loaded. */
data class NavBarNowPlaying(
    val title: String,
    val artworkUrl: String?,
    val isPlaying: Boolean,
    val onOpen: () -> Unit
)

/** Artwork in the CENTER style; sized to sit inside the 72dp bar row rather than above it. */
private val CENTER_ARTWORK_SIZE = 56.dp

/** Translucent enough for the ambient backdrop and scrolled content to show through. */
private const val FLOATING_BAR_ALPHA = 0.86f

@Composable
private fun floatingBarColor(): Color =
    if (LocalPlasmaColors.current.legacyUiMode) LocalPlasmaColors.current.card
    else MaterialTheme.colorScheme.surface.copy(alpha = FLOATING_BAR_ALPHA)

@Composable
private fun floatingBarBorder(): BorderStroke = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))

/** A: mini player and tabs inside one floating rounded glass container. */
@Composable
fun DockBottomBar(
    destinations: List<NavBarDestination>,
    miniPlayer: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .shadow(14.dp, RoundedCornerShape(28.dp)),
        shape = RoundedCornerShape(28.dp),
        color = floatingBarColor(),
        border = floatingBarBorder()
    ) {
        Column(modifier = Modifier.animateContentSize()) {
            if (miniPlayer != null) {
                Box(modifier = Modifier.padding(top = 2.dp)) { miniPlayer() }
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(64.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { destination ->
                    LabeledNavItem(destination, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** B: mini player as its own floating card above a centered icon pill. */
@Composable
fun PillBottomBar(
    destinations: List<NavBarDestination>,
    miniPlayer: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (miniPlayer != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .shadow(10.dp, RoundedCornerShape(18.dp)),
                shape = RoundedCornerShape(18.dp),
                color = floatingBarColor(),
                border = floatingBarBorder()
            ) { miniPlayer() }
            Spacer(Modifier.height(10.dp))
        }
        Surface(
            modifier = Modifier.shadow(14.dp, CircleShape),
            shape = CircleShape,
            color = floatingBarColor(),
            border = floatingBarBorder()
        ) {
            Row(
                // No animateContentSize here: each item animates its own width, so the pill
                // follows them frame by frame without a second, lagging size animation.
                modifier = Modifier.height(60.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                destinations.forEach { destination -> PillNavItem(destination) }
            }
        }
    }
}

/**
 * C: tabs with the playing track's artwork raised in the middle; tapping it opens the player.
 * With nothing playing, [centerFallback] takes the middle slot as a normal tab.
 */
@Composable
fun CenterBottomBar(
    leading: List<NavBarDestination>,
    trailing: List<NavBarDestination>,
    centerFallback: NavBarDestination,
    nowPlaying: NavBarNowPlaying?,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val barColor = floatingBarColor()
    val edgeColor = floatingBarBorder().brush
    // A plain Box rather than a Surface: Surface clips its content, which cut off the top of the
    // raised artwork. Only a top hairline is drawn, matching the floating styles' border.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(barColor)
            .drawBehind {
                drawLine(edgeColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            }
    ) {
        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(72.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leading.forEach { LabeledNavItem(it, modifier = Modifier.weight(1f)) }
                if (nowPlaying == null) {
                    LabeledNavItem(centerFallback, modifier = Modifier.weight(1f))
                } else {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(CENTER_ARTWORK_SIZE)
                                .shadow(12.dp, CircleShape)
                                .clip(CircleShape)
                                .border(3.dp, accent, CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "Oynatıcıyı aç",
                                    onClick = nowPlaying.onOpen
                                )
                                .semantics { contentDescription = "Çalan şarkı: ${nowPlaying.title}" },
                            contentAlignment = Alignment.Center
                        ) {
                            ArtworkImage(
                                url = nowPlaying.artworkUrl,
                                modifier = Modifier.size(CENTER_ARTWORK_SIZE),
                                shape = CircleShape,
                                sizeHint = CENTER_ARTWORK_SIZE
                            )
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (nowPlaying.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                trailing.forEach { LabeledNavItem(it, modifier = Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LabeledNavItem(destination: NavBarDestination, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val color = if (destination.selected) accent else LocalPlasmaColors.current.textSecondary
    Column(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Tab, onClick = destination.onClick)
            .semantics { selected = destination.selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(30.dp)
                .background(if (destination.selected) accent.copy(alpha = 0.18f) else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(destination.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(3.dp))
        CappedFontScale {
            Text(
                destination.label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (destination.selected) FontWeight.Bold else FontWeight.Medium),
                color = color,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun PillNavItem(destination: NavBarDestination) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val selected = destination.selected
    val background by animateColorAsState(
        targetValue = if (selected) accent else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillItemBackground"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) onAccent else LocalPlasmaColors.current.textSecondary,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillItemIconTint"
    )
    val horizontalPadding by animateDpAsState(
        targetValue = if (selected) 14.dp else 11.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillItemPadding"
    )
    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Tab, onClick = destination.onClick)
            .semantics {
                this.selected = selected
                contentDescription = destination.label
            }
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            destination.icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        AnimatedVisibility(
            visible = selected,
            enter = expandHorizontally(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                expandFrom = Alignment.Start
            ) + fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
            exit = shrinkHorizontally(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                shrinkTowards = Alignment.Start
            ) + fadeOut(spring(stiffness = Spring.StiffnessMedium)),
            label = "pillItemLabel"
        ) {
            CappedFontScale {
                Text(
                    destination.label,
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = onAccent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
