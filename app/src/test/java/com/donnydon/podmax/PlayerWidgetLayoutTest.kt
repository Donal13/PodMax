package com.donnydon.podmax

import com.donnydon.podmax.widget.PlayerWidgetLayout
import com.donnydon.podmax.widget.PlayerWidgetLayout.BUTTON
import com.donnydon.podmax.widget.PlayerWidgetLayout.CARD
import com.donnydon.podmax.widget.PlayerWidgetLayout.ROW
import com.donnydon.podmax.widget.PlayerWidgetLayout.STACK
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerWidgetLayoutTest {
    @Test
    fun oneCellIsJustAButton() {
        assertEquals(BUTTON, PlayerWidgetLayout.of(57f, 50f))
        assertEquals(BUTTON, PlayerWidgetLayout.of(80f, 200f))
    }

    @Test
    fun oneRowOfThreeCellsHasAllControls() {
        // Low rows (small phones, landscape) put them next to the text, tall rows below it.
        assertEquals(ROW, PlayerWidgetLayout.of(200f, 55f))
        assertEquals(STACK, PlayerWidgetLayout.of(220f, 100f))
        assertEquals(ROW, PlayerWidgetLayout.of(360f, 100f))
    }

    @Test
    fun twoRowsShowTheCover() {
        assertEquals(CARD, PlayerWidgetLayout.of(360f, 150f))
        assertEquals(CARD, PlayerWidgetLayout.of(360f, 300f))
        assertEquals(CARD, PlayerWidgetLayout.of(150f, 200f))
    }
}
