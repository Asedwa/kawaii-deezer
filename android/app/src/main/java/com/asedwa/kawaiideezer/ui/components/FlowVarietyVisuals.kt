package com.asedwa.kawaiideezer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Forest
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Nightlife
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SentimentDissatisfied
import androidx.compose.material.icons.filled.SentimentSatisfied
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.ui.FlowPickerState

/** Icon for a Rust `icon_key`; varieties the app does not know share the note. */
fun flowVarietyIcon(iconKey: String): ImageVector = when (iconKey) {
    "mix" -> Icons.Default.AllInclusive
    "happy" -> Icons.Default.SentimentSatisfied
    "love" -> Icons.Default.Favorite
    "workout" -> Icons.Default.FitnessCenter
    "chill" -> Icons.Default.Spa
    "sad" -> Icons.Default.SentimentDissatisfied
    "focus" -> Icons.Default.CenterFocusStrong
    "party" -> Icons.Default.Celebration
    "sleep" -> Icons.Default.Bedtime
    "discovery" -> Icons.Default.Explore
    "library" -> Icons.Default.LibraryMusic
    "pop" -> Icons.Default.Mic
    "anime" -> Icons.Default.AutoAwesome
    "rock" -> Icons.Default.Bolt
    "metal" -> Icons.Default.Whatshot
    "folk" -> Icons.Default.Forest
    "electronic" -> Icons.Default.GraphicEq
    "rap" -> Icons.Default.RecordVoiceOver
    "rnb" -> Icons.Default.Headphones
    "jazz" -> Icons.Default.Nightlife
    "classical" -> Icons.Default.Piano
    "latin" -> Icons.Default.LocalFireDepartment
    "reggae" -> Icons.Default.WbSunny
    else -> Icons.Default.MusicNote
}

/** The variety's icon, or a spinner while its tracks are loading. */
@Composable
internal fun FlowVarietyGlyph(iconKey: String, loading: Boolean, tint: Color, size: Dp) {
    if (loading) {
        CircularProgressIndicator(Modifier.size(size), color = tint, strokeWidth = 2.dp)
    } else {
        // The label next to it names the variety.
        Icon(flowVarietyIcon(iconKey), contentDescription = null, tint = tint, modifier = Modifier.size(size))
    }
}

/** Stands in for the varieties until Deezer has answered once. */
@Composable
internal fun FlowListStatus(state: FlowPickerState, color: Color, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    if (state.hasVarieties) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.listFailed) {
            Text("Çeşitler yüklenemedi", style = MaterialTheme.typography.bodyMedium, color = color)
            TextButton(onClick = onRetry) { Text("Yeniden dene") }
        } else {
            CircularProgressIndicator(Modifier.size(18.dp), color = color, strokeWidth = 2.dp)
            Text("Çeşitler yükleniyor", style = MaterialTheme.typography.bodyMedium, color = color)
        }
    }
}
