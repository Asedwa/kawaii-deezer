package org.kde.plasmawave.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import org.kde.plasmawave.theme.DynamicThemeHelper
import org.kde.plasmawave.theme.LocalPlasmaColors
import uniffi.plasmawave_core.computeNowPlayingGlassPalette

/** Artwork-tinted translucent glass colors shared by Now Playing and the playlist screen. */
@Immutable
data class ArtworkGlassTheme(
    val accent: Color,
    val baseBackdrop: Color,
    val beamPrimary: Color,
    val beamSecondary: Color,
    val beamIntensity: Float,
    val veilBrush: Brush,
    val glassSurface: Color,
    val glassSurfaceActive: Color,
    val glassBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color
)

/**
 * Extracts colors from [artworkUrl] (when dynamic color is enabled) and turns them into the
 * glass palette computed in Rust. Colors animate over 500 ms when the artwork changes.
 */
@Composable
fun rememberArtworkGlassTheme(
    artworkUrl: String?,
    dynamicColorEnabled: Boolean,
    ambientBackgroundEnabled: Boolean
): ArtworkGlassTheme {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val bg = MaterialTheme.colorScheme.background
    val context = LocalContext.current

    var extractedColors by remember(artworkUrl, dynamicColorEnabled, colors.legacyUiMode) {
        mutableStateOf(
            if (dynamicColorEnabled) {
                DynamicThemeHelper.getCachedColors(artworkUrl, calmMode = !colors.legacyUiMode)
            } else null
        )
    }
    LaunchedEffect(artworkUrl, dynamicColorEnabled, colors.legacyUiMode) {
        val artUrl = artworkUrl
        if (dynamicColorEnabled && !artUrl.isNullOrBlank()) {
            if (extractedColors == null) {
                extractedColors = DynamicThemeHelper.extractColors(
                    context = context,
                    url = artUrl,
                    calmMode = !colors.legacyUiMode
                )
            }
        } else {
            extractedColors = null
        }
    }

    val extracted = if (dynamicColorEnabled) extractedColors else null
    val targetTopColor = extracted?.backgroundTop ?: if (colors.legacyUiMode) {
        Color(androidx.core.graphics.ColorUtils.blendARGB(bg.toArgb(), primary.toArgb(), 0.25f))
    } else {
        bg
    }
    val targetBottomColor = extracted?.backgroundBottom ?: bg
    val effectiveAccent = extracted?.accent ?: primary
    val targetSecondaryColor = extracted?.secondary ?: secondary

    // Pure-Rust palette computation (invoked once per track/theme/setting change, zero per-frame FFI)
    val glassPalette = remember(
        targetTopColor,
        targetBottomColor,
        effectiveAccent,
        targetSecondaryColor,
        bg,
        ambientBackgroundEnabled
    ) {
        computeNowPlayingGlassPalette(
            topArgb = targetTopColor.toArgb().toUInt(),
            bottomArgb = targetBottomColor.toArgb().toUInt(),
            accentArgb = effectiveAccent.toArgb().toUInt(),
            secondaryArgb = targetSecondaryColor.toArgb().toUInt(),
            themeBgArgb = bg.toArgb().toUInt(),
            ambientEnabled = ambientBackgroundEnabled
        )
    }

    val animBaseBackdrop by animateColorAsState(
        targetValue = Color(glassPalette.baseBackdropArgb.toInt()),
        animationSpec = tween(500),
        label = "animBaseBackdrop"
    )
    val animBeamPrimary by animateColorAsState(
        targetValue = Color(glassPalette.beamPrimaryArgb.toInt()),
        animationSpec = tween(500),
        label = "animBeamPrimary"
    )
    val animBeamSecondary by animateColorAsState(
        targetValue = Color(glassPalette.beamSecondaryArgb.toInt()),
        animationSpec = tween(500),
        label = "animBeamSecondary"
    )
    val animVeilTop by animateColorAsState(
        targetValue = Color(glassPalette.veilTopArgb.toInt()),
        animationSpec = tween(500),
        label = "animVeilTop"
    )
    val animVeilMid by animateColorAsState(
        targetValue = Color(glassPalette.veilMidArgb.toInt()),
        animationSpec = tween(500),
        label = "animVeilMid"
    )
    val animVeilBottom by animateColorAsState(
        targetValue = Color(glassPalette.veilBottomArgb.toInt()),
        animationSpec = tween(500),
        label = "animVeilBottom"
    )

    val veilBrush = remember(animVeilTop, animVeilMid, animVeilBottom) {
        Brush.verticalGradient(
            0.0f to animVeilTop,
            0.52f to animVeilMid,
            1.0f to animVeilBottom
        )
    }

    return ArtworkGlassTheme(
        accent = effectiveAccent,
        baseBackdrop = animBaseBackdrop,
        beamPrimary = animBeamPrimary,
        beamSecondary = animBeamSecondary,
        beamIntensity = glassPalette.beamIntensity,
        veilBrush = veilBrush,
        glassSurface = Color(glassPalette.glassSurfaceArgb.toInt()),
        glassSurfaceActive = Color(glassPalette.glassSurfaceActiveArgb.toInt()),
        glassBorder = Color(glassPalette.glassBorderArgb.toInt()),
        textPrimary = Color(glassPalette.textPrimaryArgb.toInt()),
        textSecondary = Color(glassPalette.textSecondaryArgb.toInt())
    )
}

/** Base color, moving light beams and translucent veil drawn behind glass content. */
@Composable
fun ArtworkGlassBackdrop(
    theme: ArtworkGlassTheme,
    ambientBackgroundEnabled: Boolean,
    ambientBackdropStyle: AmbientBackdropStyle,
    paused: Boolean,
    pauseDuringScroll: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.background(theme.baseBackdrop)) {
        if (ambientBackgroundEnabled && theme.beamIntensity > 0f) {
            AmbientBackdropLayer(
                style = ambientBackdropStyle,
                paused = paused,
                pauseDuringScroll = pauseDuringScroll,
                primaryOverride = theme.beamPrimary,
                secondaryOverride = theme.beamSecondary,
                backgroundOverride = theme.baseBackdrop,
                intensityMultiplier = theme.beamIntensity,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(theme.veilBrush))
    }
}
