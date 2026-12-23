package com.messengerviewer.unified

import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformBandsTest {
    @Test fun bandsMeetHalfwayAndReachTheEdges() {
        val spans = PlatformBands.bandSpans(listOf(10f to 50f, 60f to 100f, 110f to 150f), 200f)
        assertEquals(listOf(0f to 55f, 55f to 105f, 105f to 200f), spans)
    }

    @Test fun aRowPartlyAboveTheTopKeepsItsOwnTop() {
        val spans = PlatformBands.bandSpans(listOf(-30f to 40f), 100f)
        assertEquals(listOf(-30f to 100f), spans)
    }

    @Test fun noRowsNoBands() {
        assertEquals(emptyList<Pair<Float, Float>>(), PlatformBands.bandSpans(emptyList(), 100f))
    }
}
