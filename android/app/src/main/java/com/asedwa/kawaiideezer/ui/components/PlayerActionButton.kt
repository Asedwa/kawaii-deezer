package com.asedwa.kawaiideezer.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.ui.graphics.vector.ImageVector

enum class PlayerActionButton(
    val title: String,
    val shortLabel: String,
    val icon: ImageVector
) {
    REPEAT("Tekrarla", "Tekrarla", Icons.Default.Repeat),
    SHUFFLE("Karıştır", "Karıştır", Icons.Default.Shuffle),
    MIX("Şarkı miksi", "Miks", Icons.Default.Radio),
    SLEEP_TIMER("Uyku zamanlayıcı", "Uyku", Icons.Default.Bedtime),
    FAVORITE("Beğen", "Beğen", Icons.Default.Favorite),
    ADD_TO_PLAYLIST("Listeye ekle", "Ekle", Icons.AutoMirrored.Filled.PlaylistAdd),
    OPTIONS("Seçenekler", "Diğer", Icons.Default.MoreHoriz);

    companion object {
        val DEFAULT_PINNED: List<PlayerActionButton> = listOf(REPEAT, SHUFFLE)
    }
}
