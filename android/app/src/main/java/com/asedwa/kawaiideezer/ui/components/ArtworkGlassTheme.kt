package com.asedwa.kawaiideezer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.asedwa.kawaiideezer.theme.DynamicThemeHelper
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import uniffi.plasmawave_core.computeNowPlayingGlassPalette

/** Artwork-tinted translucent glass colors shared by Now Playing and the playlist screen. */
@Immutable
data class ArtworkGlassTheme(
    val accent: Color,
    val baseBackdrop: Color,
    val beamPrimary: Color,
    val beamSecondary: Color,
    val beamIntensity: Float,
    val veilTop: Color,
    val veilMid: Color,
    val veilBottom: Color,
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

    return remember(effectiveAccent, glassPalette) {
        ArtworkGlassTheme(
            accent = effectiveAccent,
            baseBackdrop = Color(glassPalette.baseBackdropArgb.toInt()),
            beamPrimary = Color(glassPalette.beamPrimaryArgb.toInt()),
            beamSecondary = Color(glassPalette.beamSecondaryArgb.toInt()),
            beamIntensity = glassPalette.beamIntensity,
            veilTop = Color(glassPalette.veilTopArgb.toInt()),
            veilMid = Color(glassPalette.veilMidArgb.toInt()),
            veilBottom = Color(glassPalette.veilBottomArgb.toInt()),
            glassSurface = Color(glassPalette.glassSurfaceArgb.toInt()),
            glassSurfaceActive = Color(glassPalette.glassSurfaceActiveArgb.toInt()),
            glassBorder = Color(glassPalette.glassBorderArgb.toInt()),
            textPrimary = Color(glassPalette.textPrimaryArgb.toInt()),
            textSecondary = Color(glassPalette.textSecondaryArgb.toInt())
        )
    }
}

/**
 * Base color, moving light beams and translucent veil drawn behind glass content.
 * Color transitions (500 ms) are isolated inside this leaf composable so parent screens
 * (Now Playing and PlaylistDetailScreen) do not recompose on every animation frame.
 */
@Composable
fun ArtworkGlassBackdrop(
    theme: ArtworkGlassTheme,
    ambientBackgroundEnabled: Boolean,
    ambientBackdropStyle: AmbientBackdropStyle,
    paused: Boolean,
    pauseDuringScroll: Boolean,
    modifier: Modifier = Modifier,
    beamModifier: Modifier = Modifier
) {
    val animBaseBackdrop = animateColorAsState(
        targetValue = theme.baseBackdrop,
        animationSpec = tween(500),
        label = "animBaseBackdrop"
    )
    val animBeamPrimary = animateColorAsState(
        targetValue = theme.beamPrimary,
        animationSpec = tween(500),
        label = "animBeamPrimary"
    )
    val animBeamSecondary = animateColorAsState(
        targetValue = theme.beamSecondary,
        animationSpec = tween(500),
        label = "animBeamSecondary"
    )
    val animVeilTop = animateColorAsState(
        targetValue = theme.veilTop,
        animationSpec = tween(500),
        label = "animVeilTop"
    )
    val animVeilMid = animateColorAsState(
        targetValue = theme.veilMid,
        animationSpec = tween(500),
        label = "animVeilMid"
    )
    val animVeilBottom = animateColorAsState(
        targetValue = theme.veilBottom,
        animationSpec = tween(500),
        label = "animVeilBottom"
    )

    Box(
        modifier = modifier.drawBehind {
            drawRect(animBaseBackdrop.value)
        }
    ) {
        if (ambientBackgroundEnabled && theme.beamIntensity > 0f) {
            AmbientBackdropLayer(
                style = ambientBackdropStyle,
                paused = paused,
                pauseDuringScroll = pauseDuringScroll,
                primaryOverride = animBeamPrimary.value,
                secondaryOverride = animBeamSecondary.value,
                backgroundOverride = animBaseBackdrop.value,
                intensityMultiplier = theme.beamIntensity,
                modifier = Modifier.fillMaxSize().then(beamModifier)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        Brush.verticalGradient(
                            0.0f to animVeilTop.value,
                            0.52f to animVeilMid.value,
                            1.0f to animVeilBottom.value
                        )
                    )
                }
        )
    }
}
