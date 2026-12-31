package com.donnydon.podmax

import com.donnydon.podmax.widget.PlayerWidgetLayout
import com.donnydon.podmax.widget.PlayerWidgetLayout.BUTTON
import com.donnydon.podmax.widget.PlayerWidgetLayout.CARD
import com.donnydon.podmax.widget.PlayerWidgetLayout.ROW
import com.donnydon.podmax.widget.PlayerWidgetLayout.STACK
import com.donnydon.podmax.widget.PlayerWidgetPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerWidgetLayoutTest {
    @Test
    fun oneCellIsJustAButton() {
        assertEquals(BUTTON, PlayerWidgetLayout.of(57f, 50f))
        assertEquals(BUTTON, PlayerWidgetLayout.of(80f, 200f))
    }

    @Test
    fun oneRowPutsTheControlsNextToTheText() {
        // The last is one row on a Pixel 9a.
        for ((w, h) in listOf(267f to 109f, 277f to 96f, 360f to 100f, 374f to 96f)) {
            val plan = plan(w, h)
            assertEquals(ROW, plan.layout)
            assertTrue(plan.showText && plan.showDetails)
            assertTrue("the text has about half", plan.pictureWidth > w * 0.45)
        }
        assertEquals(3, plan(277f, 96f).titleLines)
        assertEquals(2, plan(374f, 96f).titleLines)
    }

    @Test
    fun theControlsAreAsWideAsInAudiMax() {
        // Measured on a Pixel 9a, with both widgets four cells wide and one row high.
        val plan = plan(373.7f, 95.6f)
        assertEquals(157.7f, 373.7f - plan.pictureWidth, 0.3f)
    }

    @Test
    fun lowRowsPreferTheTitle() {
        val long = plan(277f, 60f)
        assertTrue(long.showText && !long.showDetails)
        assertEquals(2, long.titleLines)
        assertTrue(plan(277f, 60f, title = "Pilot").showDetails)
    }

    @Test
    fun twoCellsPutTheTextOnTop() {
        assertEquals(STACK, PlayerWidgetLayout.of(180f, 96f))
        // Too low for that: only the controls, next to a bit of the cover.
        val low = plan(180f, 60f)
        assertEquals(ROW, low.layout)
        assertFalse(low.showText)
    }

    @Test
    fun moreRowsShowTheCover() {
        val two = plan(374f, 202f)
        assertEquals(CARD, two.layout)
        assertTrue(two.showDetails && two.showTimes && !two.showNext)
        assertEquals(2, two.titleLines)
        assertEquals(1, plan(374f, 202f, title = "Pilot").titleLines)
        assertTrue("most of it is cover", two.pictureHeight > 202 * 0.6)

        assertTrue(plan(374f, 309f).showNext)
        assertFalse(plan(374f, 309f, hasNext = false).showNext)
        assertFalse(plan(180f, 202f).showTimes)
    }

    @Test
    fun withoutSkipButtonsTheTextGetsTheirRoom() {
        assertTrue(plan(277f, 96f, canSkip = false).pictureWidth > plan(277f, 96f).pictureWidth + 70)
    }

    @Test
    fun everythingFitsAtAnySizeAndTextSize() {
        for (w in (130..140) + (57..700 step 9)) for (h in 50..700 step 7) for (scale in listOf(0.85f, 1f, 1.3f, 2f)) {
            val at = "${w}x$h at $scale"
            val plan = plan(w.toFloat(), h.toFloat(), scale)
            if (plan.layout == BUTTON) continue
            assertTrue("$at: controls ${plan.button}, ${plan.play}", plan.button >= 26 && plan.play >= 26)
            assertTrue("$at: too wide", plan.blockWidth <= w - 12)
            assertTrue("$at: picture ${plan.pictureWidth}x${plan.pictureHeight}", plan.pictureWidth >= 0 && plan.pictureHeight > 0)
            if (plan.layout == CARD) assertTrue("$at: text", plan.textTop >= 0)
        }
    }

    private fun plan(
        width: Float,
        height: Float,
        fontScale: Float = 1f,
        title: String = "301: Plot Twists! Ft. Shayne Topp & Courtney Miller",
        canSkip: Boolean = true,
        hasNext: Boolean = true,
    ) = PlayerWidgetPlan(width, height, fontScale, title, canSkip, hasNext)
}
