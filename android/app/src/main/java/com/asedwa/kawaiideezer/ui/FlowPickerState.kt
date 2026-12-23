package com.asedwa.kawaiideezer.ui

import com.asedwa.kawaiideezer.deezer.FLOW_MIX_ID
import uniffi.plasmawave_core.FfiFlowVariety
import uniffi.plasmawave_core.FfiFlowVarietyKind

/** How the Flow variety picker looks. Ids are normalized in Rust (`FLOW_PICKER_STYLES`). */
enum class FlowPickerStyle(val title: String, val description: String) {
    WHEEL("Çark", "Ruh hâli ve türler dönen bir çarkta"),
    SHEET("Alt sayfa", "Tüm çeşitler tek listede, alttan açılır"),
    INLINE("Kart üstünde", "Çeşitler Flow kartının ve oynatıcının içinde");

    val id: String get() = name

    companion object {
        fun fromId(id: String): FlowPickerStyle = entries.firstOrNull { it.name == id } ?: SHEET
    }
}

private val MIX = FfiFlowVariety(FLOW_MIX_ID, FfiFlowVarietyKind.MIX, "Karışık", "mix")

/** One state for all three pickers. The playing variety lives in the queue snapshot, not here. */
data class FlowPickerState(
    /** The plain Flow first, then Deezer's moods and genres. */
    val varieties: List<FfiFlowVariety> = listOf(MIX),
    val lastVariety: FfiFlowVariety = MIX,
    /** Variety whose tracks are being fetched. */
    val loadingId: String? = null,
    val refreshing: Boolean = false,
    val listFailed: Boolean = false,
    val open: Boolean = false
) {
    val mix: FfiFlowVariety get() = varieties.firstOrNull { it.kind == FfiFlowVarietyKind.MIX } ?: MIX
    val moods: List<FfiFlowVariety> get() = varieties.filter { it.kind == FfiFlowVarietyKind.MOOD }
    val genres: List<FfiFlowVariety> get() = varieties.filter { it.kind == FfiFlowVarietyKind.GENRE }
    val hasVarieties: Boolean get() = varieties.any { it.kind != FfiFlowVarietyKind.MIX }
}
