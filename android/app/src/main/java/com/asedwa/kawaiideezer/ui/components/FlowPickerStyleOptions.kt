package com.asedwa.kawaiideezer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.FlowPickerStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Settings rows that choose how Flow varieties are picked. */
@Composable
fun FlowPickerStyleOptions(selected: FlowPickerStyle, onSelect: (FlowPickerStyle) -> Unit) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowPickerStyle.entries.forEach { style ->
            val isSelected = style == selected
            Surface(
                shape = shape,
                color = colors.card,
                border = if (isSelected) BorderStroke(2.dp, primary) else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(style) }
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StylePreview(style, primary, colors.cardPressed, colors.textSecondary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(style.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            style.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    RadioButton(selected = isSelected, onClick = null)
                }
            }
        }
    }
}

/** A phone outline with the picker drawn where it appears. */
@Composable
private fun StylePreview(style: FlowPickerStyle, accent: Color, screen: Color, muted: Color) {
    Canvas(Modifier.size(width = 44.dp, height = 60.dp)) {
        val unit = size.width / 44f
        fun bar(x: Float, y: Float, w: Float, h: Float, color: Color, radius: Float = 2f) = drawRoundRect(
            color, Offset(x * unit, y * unit), Size(w * unit, h * unit), CornerRadius(radius * unit)
        )
        bar(0f, 0f, 44f, 60f, screen, 7f)
        when (style) {
            FlowPickerStyle.WHEEL -> {
                val center = Offset(22f * unit, 30f * unit)
                drawCircle(accent, 17f * unit, center)
                drawCircle(screen, 4.5f * unit, center)
                repeat(8) { index ->
                    val angle = 2 * PI * index / 8
                    drawCircle(
                        screen,
                        2f * unit,
                        center + Offset(sin(angle).toFloat(), -cos(angle).toFloat()) * (11.5f * unit)
                    )
                }
            }
            FlowPickerStyle.SHEET -> {
                bar(6f, 7f, 32f, 9f, muted.copy(alpha = 0.35f))
                bar(0f, 24f, 44f, 36f, accent.copy(alpha = 0.3f), 7f)
                for (row in 0..2) for (column in 0..2) {
                    bar(5f + column * 12f, 30f + row * 9f, 10f, 6f, accent)
                }
            }
            FlowPickerStyle.INLINE -> {
                bar(4f, 8f, 36f, 28f, muted.copy(alpha = 0.3f), 4f)
                bar(7f, 12f, 16f, 5f, muted)
                for (column in 0..2) {
                    bar(7f + column * 11f, 21f, 9f, 4.5f, accent)
                    bar(7f + column * 11f, 28f, 9f, 4.5f, accent)
                }
                bar(4f, 41f, 36f, 6f, muted.copy(alpha = 0.3f))
                bar(4f, 50f, 36f, 6f, muted.copy(alpha = 0.3f))
            }
        }
    }
}
