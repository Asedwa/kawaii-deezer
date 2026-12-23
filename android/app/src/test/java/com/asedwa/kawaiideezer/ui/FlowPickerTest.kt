package com.asedwa.kawaiideezer.ui

import com.asedwa.kawaiideezer.ui.components.FLOW_DISC_CAPACITY
import com.asedwa.kawaiideezer.ui.components.flowDiscs
import com.asedwa.kawaiideezer.ui.components.flowItemBloom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.plasmawave_core.FfiFlowVariety
import uniffi.plasmawave_core.FfiFlowVarietyKind

class FlowPickerTest {
    private fun varieties(kind: FfiFlowVarietyKind, count: Int) =
        List(count) { FfiFlowVariety("$kind$it", kind, "$kind $it", "flow") }

    @Test fun discsHoldTenVarietiesAndNeverMixGroups() {
        val moods = varieties(FfiFlowVarietyKind.MOOD, 10)
        val genres = varieties(FfiFlowVarietyKind.GENRE, 11)
        val discs = flowDiscs(FlowPickerState().varieties + moods + genres)
        assertEquals(listOf(10, 10, 1), discs.map { it.varieties.size })
        assertEquals(
            listOf(FfiFlowVarietyKind.MOOD, FfiFlowVarietyKind.GENRE, FfiFlowVarietyKind.GENRE),
            discs.map { it.kind }
        )
        assertEquals(moods + genres, discs.flatMap { it.varieties })
    }

    @Test fun wheelItemsAreInPlaceWhenTheDiscRestsAndHiddenOnePageAway() {
        for (count in 1..FLOW_DISC_CAPACITY) {
            for (index in 0 until count) {
                assertEquals(1f, flowItemBloom(0f, index, count), 0f)
                assertEquals(0f, flowItemBloom(1f, index, count), 0f)
                assertEquals(0f, flowItemBloom(-1f, index, count), 0f)
            }
        }
        val halfway = List(7) { flowItemBloom(0.5f, it, 7) }
        assertEquals(halfway.sortedDescending(), halfway)
        assertTrue(halfway.first() > halfway.last())
    }

    @Test fun nothingLoadedMeansNoDiscsButTheMixStays() {
        val state = FlowPickerState()
        assertTrue(flowDiscs(state.varieties).isEmpty())
        assertFalse(state.hasVarieties)
        assertEquals("mix", state.mix.id)
    }

    @Test fun unknownPickerStyleFallsBackToTheWheel() {
        assertEquals(FlowPickerStyle.WHEEL, FlowPickerStyle.fromId("??"))
        FlowPickerStyle.entries.forEach { assertEquals(it, FlowPickerStyle.fromId(it.id)) }
    }
}
