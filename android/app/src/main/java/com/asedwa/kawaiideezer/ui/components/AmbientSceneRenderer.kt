package com.asedwa.kawaiideezer.ui.components

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import uniffi.plasmawave_core.FfiAmbientCloudLayer
import uniffi.plasmawave_core.FfiAmbientMeteor
import uniffi.plasmawave_core.FfiAmbientPalette
import uniffi.plasmawave_core.FfiAmbientScene
import uniffi.plasmawave_core.FfiAmbientShape
import uniffi.plasmawave_core.FfiAmbientSprite
import uniffi.plasmawave_core.FfiAmbientStaff
import uniffi.plasmawave_core.FfiAmbientTone
import uniffi.plasmawave_core.ambientWrapMargin
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU = (2.0 * PI).toFloat()
private const val HALF_TURN = PI.toFloat()
private const val MAX_ALPHA = 0.95f

/**
 * Draws a shaped scene built by the Rust core. Geometry that only depends on the canvas size is
 * cached, so a frame just moves, rotates and fades it. UI thread only.
 */
internal class AmbientSceneRenderer(private val scene: FfiAmbientScene) {
    val loopMillis: Int = scene.loopMillis.toInt().coerceAtLeast(1_000)
    private val wrapMargin = ambientWrapMargin()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val matrix = Matrix()
    private val arcBounds = RectF()

    private var width = 0f
    private var height = 0f
    private var unit = 0f
    private val raysPath = scene.rays?.let { unitRays(it.count.toInt()) }
    private var gridPoints = FloatArray(0)
    private var staffPaths = emptyList<Path>()
    private var cloudPaths = emptyList<Path>()
    private var raysShader: RadialGradient? = null
    private var raysRgb = 0
    private var meteorShader: LinearGradient? = null
    private var meteorRgb = 0

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        phase: Float,
        palette: FfiAmbientPalette,
        backgroundArgb: Int,
        gain: Float,
        glowShaders: AmbientFrameScratch
    ) {
        if (width <= 0f || height <= 0f) return
        if (width != this.width || height != this.height) resize(width, height)

        drawRays(canvas, phase, palette, gain)
        drawDotGrid(canvas, phase, palette, gain)
        for (i in scene.staves.indices) drawStaff(canvas, scene.staves[i], staffPaths[i], phase, palette, gain)
        for (i in scene.sprites.indices) drawSprite(canvas, scene.sprites[i], phase, palette, gain, glowShaders)
        for (i in scene.meteors.indices) drawMeteor(canvas, scene.meteors[i], phase, palette, gain)
        for (i in scene.clouds.indices) {
            drawClouds(canvas, scene.clouds[i], cloudPaths[i], phase, palette, backgroundArgb, gain)
        }
    }

    private fun resize(width: Float, height: Float) {
        this.width = width
        this.height = height
        // Wide, short canvases (picker cards, landscape) would otherwise shrink shapes to specks.
        unit = minOf(width, height) * sqrt(width / height).coerceIn(1f, 1.6f)
        gridPoints = scene.dotGrid?.let { dotGridPoints(it.step * unit) } ?: FloatArray(0)
        staffPaths = scene.staves.map(::staffPath)
        cloudPaths = scene.clouds.map(::cloudRowPath)
    }

    private fun drawRays(canvas: Canvas, phase: Float, palette: FfiAmbientPalette, gain: Float) {
        val rays = scene.rays ?: return
        val path = raysPath ?: return
        val reach = hypot(width, height)
        val rgb = palette.argb(rays.tone) and 0xFFFFFF
        val shader = raysShader?.takeIf { raysRgb == rgb }
            ?: RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(
                    rgb or (0xFF shl 24),
                    rgb or (0xD8 shl 24),
                    rgb or (0x4D shl 24),
                    rgb
                ),
                floatArrayOf(0f, 0.38f, 0.76f, 1f),
                Shader.TileMode.CLAMP
            ).also {
                raysShader = it
                raysRgb = rgb
            }
        fill.color = withAlpha(0xFFFFFF, rays.alpha * gain)
        fill.shader = shader
        canvas.save()
        canvas.translate(rays.x * width, rays.y * height)
        canvas.rotate(phase * rays.slotsPerLoop * 360f / rays.count.toInt())
        canvas.scale(reach, reach)
        canvas.drawPath(path, fill)
        canvas.restore()
        fill.shader = null
    }

    private fun drawDotGrid(canvas: Canvas, phase: Float, palette: FfiAmbientPalette, gain: Float) {
        val grid = scene.dotGrid ?: return
        val step = grid.step * unit
        stroke.shader = null
        stroke.color = withAlpha(palette.argb(grid.tone), grid.alpha * gain)
        stroke.strokeWidth = grid.radius * unit * 2f
        canvas.save()
        canvas.translate(-step * 0.5f * phase, step * phase)
        canvas.drawPoints(gridPoints, stroke)
        canvas.restore()
    }

    private fun drawStaff(
        canvas: Canvas,
        staff: FfiAmbientStaff,
        path: Path,
        phase: Float,
        palette: FfiAmbientPalette,
        gain: Float
    ) {
        stroke.shader = null
        stroke.color = withAlpha(palette.argb(staff.tone), staff.alpha * gain)
        stroke.strokeWidth = (staff.lineWidth * unit).coerceAtLeast(1f)
        canvas.save()
        canvas.translate(fraction(staff.cycles * phase) * width / staff.waves, staff.y * height)
        canvas.drawPath(path, stroke)
        canvas.restore()
    }

    private fun drawSprite(
        canvas: Canvas,
        sprite: FfiAmbientSprite,
        phase: Float,
        palette: FfiAmbientPalette,
        gain: Float,
        glowShaders: AmbientFrameScratch
    ) {
        val sway = TAU * sprite.swayCycles * phase + sprite.swayPhase
        val hop = sprite.hop * abs(sin(HALF_TURN * sprite.hopCycles * phase + sprite.swayPhase))
        val cx = travel(sprite.x, sprite.travelX, phase) * width + sprite.swayX * unit * cos(sway)
        val cy = travel(sprite.y, sprite.travelY, phase) * height +
            (sprite.offsetY + sprite.swayY * sin(sway) - hop) * unit
        val fade = 0.5f + 0.5f * sin(TAU * sprite.twinkleCycles * phase + sprite.swayPhase)
        val alpha = sprite.alpha * (1f - sprite.twinkle * fade) * gain
        val size = sprite.size * unit
        val argb = palette.argb(sprite.tone)

        when (sprite.shape) {
            FfiAmbientShape.GLOW -> {
                val shader = glowShaders.shadersFor(argb).orbRadial
                matrix.setScale(size, size)
                matrix.postTranslate(cx, cy)
                shader.setLocalMatrix(matrix)
                fill.color = withAlpha(0xFFFFFF, alpha)
                fill.shader = shader
                canvas.drawCircle(cx, cy, size, fill)
                fill.shader = null
            }
            FfiAmbientShape.DOT -> {
                fill.shader = null
                fill.color = withAlpha(argb, alpha)
                canvas.drawCircle(cx, cy, size.coerceAtLeast(0.8f), fill)
            }
            FfiAmbientShape.SOFT_DOT -> {
                val radius = (size * 1.45f).coerceAtLeast(1.5f)
                val shader = glowShaders.shadersFor(argb).orbRadial
                matrix.setScale(radius, radius)
                matrix.postTranslate(cx, cy)
                shader.setLocalMatrix(matrix)
                fill.color = withAlpha(0xFFFFFF, alpha)
                fill.shader = shader
                canvas.drawCircle(cx, cy, radius, fill)
                fill.shader = null
            }
            FfiAmbientShape.BUBBLE -> drawBubble(canvas, cx, cy, size, argb, alpha)
            else -> {
                val path = UnitPaths.of(sprite.shape) ?: return
                val flip = if (sprite.flutterCycles == 0) {
                    1f
                } else {
                    0.25f + 0.75f * abs(cos(HALF_TURN * sprite.flutterCycles * phase + sprite.swayPhase))
                }
                val rock = if (sprite.rockDeg == 0f) 0f else sprite.rockDeg * sin(sway)
                fill.shader = null
                fill.color = withAlpha(argb, alpha)
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(sprite.rotationDeg + rock + 360f * sprite.spinTurns * phase)
                canvas.scale(size * flip, size)
                canvas.drawPath(path, fill)
                canvas.restore()
            }
        }
    }

    private fun drawBubble(canvas: Canvas, cx: Float, cy: Float, radius: Float, argb: Int, alpha: Float) {
        fill.shader = null
        fill.color = withAlpha(argb, alpha * 0.14f)
        canvas.drawCircle(cx, cy, radius, fill)
        stroke.shader = null
        stroke.color = withAlpha(argb, alpha * 0.95f)
        stroke.strokeWidth = (radius * 0.06f).coerceAtLeast(1f)
        canvas.drawCircle(cx, cy, radius, stroke)
        val inner = radius * 0.70f
        arcBounds.set(cx - inner, cy - inner, cx + inner, cy + inner)
        stroke.strokeWidth = (radius * 0.12f).coerceAtLeast(1f)
        canvas.drawArc(arcBounds, 196f, 50f, false, stroke)
        // Subtle lower-right ambient bounce reflection + glossy specular dot.
        stroke.color = withAlpha(argb, alpha * 0.50f)
        stroke.strokeWidth = (radius * 0.07f).coerceAtLeast(0.8f)
        canvas.drawArc(arcBounds, 28f, 30f, false, stroke)
        if (radius >= 8f) {
            fill.color = withAlpha(argb, alpha * 0.85f)
            canvas.drawCircle(
                cx - inner * 0.54f,
                cy - inner * 0.50f,
                (radius * 0.10f).coerceAtLeast(1.2f),
                fill
            )
        }
    }

    private fun drawMeteor(
        canvas: Canvas,
        meteor: FfiAmbientMeteor,
        phase: Float,
        palette: FfiAmbientPalette,
        gain: Float
    ) {
        val progress = (phase - meteor.start) / meteor.duration
        if (progress <= 0f || progress >= 1f) return
        val length = hypot(meteor.dx, meteor.dy)
        if (length <= 0f) return
        val alpha = meteor.alpha * sin(HALF_TURN * progress) * gain
        val headX = meteor.x * width + meteor.dx * unit * progress
        val headY = meteor.y * height + meteor.dy * unit * progress
        val traveled = length * unit * progress
        val tail = (minOf(meteor.tail * unit, traveled * 1.15f) * (1f - 0.35f * progress)).coerceAtLeast(2f)
        val tailX = headX - meteor.dx / length * tail
        val tailY = headY - meteor.dy / length * tail

        val rgb = palette.argb(FfiAmbientTone.HIGHLIGHT) and 0xFFFFFF
        val shader = meteorShader?.takeIf { meteorRgb == rgb }
            ?: LinearGradient(0f, 0f, 1f, 0f, rgb, rgb or (0xFF shl 24), Shader.TileMode.CLAMP).also {
                meteorShader = it
                meteorRgb = rgb
            }
        matrix.setScale(tail, tail)
        matrix.postRotate(Math.toDegrees(kotlin.math.atan2(meteor.dy, meteor.dx).toDouble()).toFloat())
        matrix.postTranslate(tailX, tailY)
        shader.setLocalMatrix(matrix)
        stroke.color = withAlpha(0xFFFFFF, alpha)
        stroke.shader = shader
        stroke.strokeWidth = (unit * 0.005f).coerceAtLeast(1.5f)
        canvas.drawLine(tailX, tailY, headX, headY, stroke)
        stroke.shader = null
        fill.shader = null
        fill.color = withAlpha(rgb, alpha)
        canvas.drawCircle(headX, headY, unit * 0.006f, fill)
    }

    private fun drawClouds(
        canvas: Canvas,
        layer: FfiAmbientCloudLayer,
        path: Path,
        phase: Float,
        palette: FfiAmbientPalette,
        backgroundArgb: Int,
        gain: Float
    ) {
        val patternWidth = layer.spacing * layer.pattern.size * unit
        fill.shader = null
        fill.color = withAlpha(
            blendArgb(palette.argb(layer.tone), backgroundArgb, layer.backgroundMix),
            layer.alpha * gain
        )
        canvas.save()
        canvas.translate(fraction(layer.patternsPerLoop * phase) * patternWidth, 0f)
        canvas.drawPath(path, fill)
        canvas.restore()
    }

    private fun travel(start: Float, crossings: Int, phase: Float): Float {
        if (crossings == 0) return start
        val span = 1f + 2f * wrapMargin
        return fraction((start + wrapMargin) / span + crossings * phase) * span - wrapMargin
    }

    private fun dotGridPoints(step: Float): FloatArray {
        if (step <= 0f) return FloatArray(0)
        val columns = ceil(width / step).toInt() + 3
        val rows = ceil(height / step).toInt() + 3
        val points = FloatArray(columns * rows * 2)
        var next = 0
        for (row in 0 until rows) {
            // Rows are staggered from the top, so one loop of drift lands on the same lattice.
            val shift = if (row % 2 == 0) 0f else step * 0.5f
            for (column in 0 until columns) {
                points[next++] = (column - 1) * step + shift
                points[next++] = (row - 1) * step
            }
        }
        return points
    }

    /** Covers one extra wavelength on the left, so shifting right by up to one never shows a gap. */
    private fun staffPath(staff: FfiAmbientStaff): Path {
        val path = Path()
        val wavelength = width / staff.waves
        val segments = ceil((staff.waves + 1f) * STAFF_SEGMENTS_PER_WAVE).toInt()
        for (line in -2..2) {
            for (i in 0..segments) {
                val waves = i.toFloat() / STAFF_SEGMENTS_PER_WAVE - 1f
                val x = waves * wavelength
                val y = (line * staff.lineGap + staff.amplitude * sin(TAU * waves)) * unit
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        return path
    }

    /** Covers one extra pattern on the left. All parts wind the same way, so overlaps stay solid. */
    private fun cloudRowPath(layer: FfiAmbientCloudLayer): Path {
        val path = Path()
        val spacing = layer.spacing * unit
        val count = layer.pattern.size
        if (spacing <= 0f || count == 0) return path
        val baseline = layer.y * height
        val last = ceil(width / spacing).toInt() + 1
        for (i in -count - 1..last) {
            val size = layer.size * unit * layer.pattern[Math.floorMod(i, count)]
            val x = i * spacing
            path.addCircle(x, baseline, size * 0.62f, Path.Direction.CW)
            path.addCircle(x - size * 0.62f, baseline + size * 0.22f, size * 0.42f, Path.Direction.CW)
            path.addCircle(x + size * 0.58f, baseline + size * 0.16f, size * 0.48f, Path.Direction.CW)
        }
        path.addRect(
            (-count - 1) * spacing,
            baseline + layer.size * unit * 0.2f,
            (last + 1) * spacing,
            maxOf(height, baseline + layer.size * unit),
            Path.Direction.CW
        )
        return path
    }

    private companion object {
        const val STAFF_SEGMENTS_PER_WAVE = 32

        fun fraction(value: Float): Float = value - floor(value)

        fun withAlpha(rgb: Int, alpha: Float): Int =
            ((alpha.coerceIn(0f, MAX_ALPHA) * 255f).roundToInt() shl 24) or (rgb and 0xFFFFFF)

        fun FfiAmbientPalette.argb(tone: FfiAmbientTone): Int = when (tone) {
            FfiAmbientTone.SOFT -> soft
            FfiAmbientTone.DEEP -> deep
            FfiAmbientTone.MID -> mid
            FfiAmbientTone.BRIGHT -> bright
            FfiAmbientTone.HIGHLIGHT -> highlight
        }.toInt()

        fun unitRays(count: Int): Path {
            val path = Path()
            val slot = TAU / count
            for (i in 0 until count) {
                path.moveTo(0f, 0f)
                path.lineTo(cos(i * slot), sin(i * slot))
                path.lineTo(cos((i + 0.5f) * slot), sin((i + 0.5f) * slot))
                path.close()
            }
            return path
        }
    }
}

/** Shapes of radius ~1 around the origin, built once and scaled per sprite. */
private object UnitPaths {
    private val heart by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            moveTo(0f, 0.9f)
            cubicTo(-1.5f, -0.1f, -0.85f, -1.2f, 0f, -0.42f)
            cubicTo(0.85f, -1.2f, 1.5f, -0.1f, 0f, 0.9f)
            close()
        }
    }

    private val star by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            for (i in 0 until 10) {
                val angle = -HALF_TURN / 2f + i * HALF_TURN / 5f
                val radius = if (i % 2 == 0) 1f else 0.52f
                if (i == 0) moveTo(cos(angle) * radius, sin(angle) * radius)
                else lineTo(cos(angle) * radius, sin(angle) * radius)
            }
            close()
        }
    }

    private val sparkle by lazy(LazyThreadSafetyMode.NONE) {
        val waist = 0.15f
        Path().apply {
            moveTo(0f, -1f)
            quadTo(waist, -waist, 1f, 0f)
            quadTo(waist, waist, 0f, 1f)
            quadTo(-waist, waist, -1f, 0f)
            quadTo(-waist, -waist, 0f, -1f)
            close()
        }
    }

    private val petal by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            moveTo(0f, 1f)
            cubicTo(-0.95f, 0.35f, -0.8f, -0.75f, -0.22f, -1f)
            lineTo(0f, -0.72f)
            lineTo(0.22f, -1f)
            cubicTo(0.8f, -0.75f, 0.95f, 0.35f, 0f, 1f)
            close()
        }
    }

    private val crescent by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            addCircle(0f, 0f, 1f, Path.Direction.CW)
            val bite = Path().apply { addCircle(-0.48f, -0.16f, 0.86f, Path.Direction.CW) }
            op(bite, Path.Op.DIFFERENCE)
        }
    }

    private val note by lazy(LazyThreadSafetyMode.NONE) {
        noteHead(0f, 0f).apply {
            op(noteStem(0.80f, -2.9f, 0f), Path.Op.UNION)
            val flag = Path().apply {
                moveTo(0.80f, -2.9f)
                cubicTo(1.0f, -2.1f, 2.0f, -2.0f, 1.6f, -0.95f)
                cubicTo(1.6f, -1.55f, 1.1f, -1.75f, 0.80f, -1.8f)
                close()
            }
            op(flag, Path.Op.UNION)
        }
    }

    private val beamedNotes by lazy(LazyThreadSafetyMode.NONE) {
        noteHead(-1.2f, 0.2f).apply {
            op(noteHead(1.2f, -0.2f), Path.Op.UNION)
            op(noteStem(-0.40f, -2.5f, 0.2f), Path.Op.UNION)
            op(noteStem(2.0f, -2.9f, -0.2f), Path.Op.UNION)
            val beam = Path().apply {
                moveTo(-0.53f, -2.5f)
                lineTo(2.13f, -2.95f)
                lineTo(2.13f, -2.2f)
                lineTo(-0.53f, -1.75f)
                close()
            }
            op(beam, Path.Op.UNION)
        }
    }

    fun of(shape: FfiAmbientShape): Path? = when (shape) {
        FfiAmbientShape.HEART -> heart
        FfiAmbientShape.STAR -> star
        FfiAmbientShape.SPARKLE -> sparkle
        FfiAmbientShape.PETAL -> petal
        FfiAmbientShape.CRESCENT -> crescent
        FfiAmbientShape.NOTE -> note
        FfiAmbientShape.BEAMED_NOTES -> beamedNotes
        FfiAmbientShape.GLOW, FfiAmbientShape.DOT, FfiAmbientShape.SOFT_DOT, FfiAmbientShape.BUBBLE -> null
    }

    private fun noteHead(x: Float, y: Float): Path = Path().apply {
        addOval(RectF(-0.95f, -0.70f, 0.95f, 0.70f), Path.Direction.CW)
        transform(Matrix().apply {
            setRotate(-20f)
            postTranslate(x, y)
        })
    }

    private fun noteStem(x: Float, top: Float, bottom: Float): Path = Path().apply {
        addRect(x - 0.13f, top, x + 0.13f, bottom, Path.Direction.CW)
    }
}
