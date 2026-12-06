package com.asedwa.kawaiideezer.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/**
 * Sub-screen open/close animations. The id list and fallback for unknown values live in Rust
 * (`core_settings::SCREEN_TRANSITIONS` / `normalize_screen_transition`); this enum adds labels.
 */
enum class ScreenTransition(val id: String, val title: String, val subtitle: String) {
    SLIDE("SLIDE", "Kayma", "Yeni ekran sağdan kayarak gelir"),
    ZOOM("ZOOM", "Büyüyerek açılma", "Ekran dokunduğun yerden büyüyerek açılır"),
    SHARED("SHARED", "Kapak uçuşu", "Liste kapağı kitaplıktan başlığa uçar"),
    NONE("NONE", "Kapalı", "Animasyon yok, ekran anında değişir");

    companion object {
        fun fromId(id: String): ScreenTransition = entries.firstOrNull { it.id == id } ?: SLIDE
    }
}

/** Set only while the "Kapak uçuşu" transition is active, so other styles pay nothing. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScreenAnimatedScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Marks a playlist cover as the same element on the library tile and the playlist header,
 * so it flies between them. A no-op unless the "Kapak uçuşu" transition is selected.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.playlistCoverSharedElement(playlistId: String): Modifier {
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val animatedScope = LocalScreenAnimatedScope.current ?: return this
    return with(sharedScope) {
        this@playlistCoverSharedElement.sharedElement(
            rememberSharedContentState(key = "playlist-cover:$playlistId"),
            animatedVisibilityScope = animatedScope
        )
    }
}

private const val DURATION_MS = 340

/**
 * Animates between top-level content and sub-screens. [isForward] tells whether moving from
 * the first state to the second opens a screen (true) or goes back (false).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <T> ScreenTransitionHost(
    target: T,
    transition: ScreenTransition,
    contentKey: (T) -> Any?,
    isForward: (from: T, to: T) -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    // Remember where the last touch landed so "Büyüyerek açılma" grows from the tapped card.
    // Plain holders (not Compose state) because these are only read inside transitionSpec,
    // avoiding snapshot state writes on every screen press.
    val lastTouch = remember { arrayOf<Offset?>(null) }
    val hostSize = remember { arrayOf(IntSize.Zero) }
    // Origin used when the screen opened, so closing shrinks back into the same card.
    val openOrigin = remember { arrayOf(TransformOrigin.Center) }
    val currentContent = rememberUpdatedState(content)
    val movableBody = remember {
        movableContentOf<T> { state -> currentContent.value(state) }
    }

    val animatedHost: @Composable (SharedTransitionScope?) -> Unit = { sharedScope ->
        AnimatedContent(
            targetState = target,
            contentKey = contentKey,
            transitionSpec = {
                val forward = isForward(initialState, targetState)
                val origin = if (forward) {
                    val size = hostSize[0]
                    (lastTouch[0]
                        ?.takeIf { size.width > 0 && size.height > 0 }
                        ?.let { TransformOrigin(it.x / size.width, it.y / size.height) }
                        ?: TransformOrigin.Center).also { openOrigin[0] = it }
                } else {
                    openOrigin[0]
                }
                transitionSpecFor(transition, forward, origin)
            },
            label = "screenTransition"
        ) { state ->
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedScope,
                LocalScreenAnimatedScope provides (if (sharedScope != null) this else null)
            ) {
                movableBody(state)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { hostSize[0] = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            lastTouch[0] = event.changes.firstOrNull()?.position
                        }
                    }
                }
            }
    ) {
        if (transition == ScreenTransition.SHARED) {
            SharedTransitionLayout {
                animatedHost(this)
            }
        } else {
            animatedHost(null)
        }
    }
}

private fun transitionSpecFor(transition: ScreenTransition, forward: Boolean, origin: TransformOrigin): ContentTransform {
    val move = tween<androidx.compose.ui.unit.IntOffset>(DURATION_MS, easing = FastOutSlowInEasing)
    val scale = tween<Float>(DURATION_MS, easing = FastOutSlowInEasing)
    val fade = tween<Float>(DURATION_MS / 2)
    return when (transition) {
        ScreenTransition.SLIDE -> if (forward) {
            (slideInHorizontally(move) { it } + fadeIn(fade)) togetherWith
                (slideOutHorizontally(move) { -it / 5 } + fadeOut(fade))
        } else {
            ((slideInHorizontally(move) { -it / 5 } + fadeIn(fade)) togetherWith
                (slideOutHorizontally(move) { it } + fadeOut(fade))).apply { targetContentZIndex = -1f }
        }
        ScreenTransition.ZOOM -> if (forward) {
            (scaleIn(scale, initialScale = 0.4f, transformOrigin = origin) + fadeIn(fade)) togetherWith
                (scaleOut(scale, targetScale = 0.96f) + fadeOut(fade))
        } else {
            ((scaleIn(scale, initialScale = 0.96f) + fadeIn(fade)) togetherWith
                (scaleOut(scale, targetScale = 0.4f, transformOrigin = origin) + fadeOut(fade))).apply { targetContentZIndex = -1f }
        }
        ScreenTransition.SHARED ->
            fadeIn(tween(DURATION_MS, delayMillis = 60)) togetherWith fadeOut(tween(DURATION_MS - 60))
        ScreenTransition.NONE -> EnterTransition.None togetherWith ExitTransition.None
    }
}
