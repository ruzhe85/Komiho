package eu.kanade.tachiyomi.ui.reader.panel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PanelReadingTest {

    @Test
    fun `orders two rows left to right`() {
        val topLeft = Panel(0.05f, 0.05f, 0.45f, 0.40f)
        val topRight = Panel(0.55f, 0.05f, 0.95f, 0.40f)
        val bottom = Panel(0.05f, 0.50f, 0.95f, 0.95f)

        val ordered = PanelOrdering.order(listOf(bottom, topRight, topLeft), rightToLeft = false)

        assertEquals(listOf(topLeft, topRight, bottom), ordered)
    }

    @Test
    fun `orders the same rows right to left`() {
        val topLeft = Panel(0.05f, 0.05f, 0.45f, 0.40f)
        val topRight = Panel(0.55f, 0.05f, 0.95f, 0.40f)
        val bottom = Panel(0.05f, 0.50f, 0.95f, 0.95f)

        val ordered = PanelOrdering.order(listOf(bottom, topLeft, topRight), rightToLeft = true)

        assertEquals(listOf(topRight, topLeft, bottom), ordered)
    }

    @Test
    fun `orders four panel columns top to bottom`() {
        val left = (0 until 4).map { row ->
            Panel(0.05f, 0.03f + row * 0.24f, 0.45f, 0.21f + row * 0.24f)
        }
        val right = (0 until 4).map { row ->
            Panel(0.55f, 0.03f + row * 0.24f, 0.95f, 0.21f + row * 0.24f)
        }

        val ordered = PanelOrdering.order(left + right, rightToLeft = true)

        assertEquals(right + left, ordered)
    }

    @Test
    fun `explicit ordering modes switch between rows and four panel columns`() {
        val left = (0 until 4).map { row ->
            Panel(0.05f, 0.03f + row * 0.24f, 0.45f, 0.21f + row * 0.24f)
        }
        val right = (0 until 4).map { row ->
            Panel(0.55f, 0.03f + row * 0.24f, 0.95f, 0.21f + row * 0.24f)
        }

        val rowFirst = PanelOrdering.order(
            left + right,
            rightToLeft = true,
            mode = PanelOrderingMode.ROW_FIRST,
        )
        val columnFirst = PanelOrdering.order(
            left + right,
            rightToLeft = true,
            mode = PanelOrderingMode.COLUMN_FIRST,
        )

        assertEquals((0 until 4).flatMap { listOf(right[it], left[it]) }, rowFirst)
        assertEquals(right + left, columnFirst)
    }

    @Test
    fun `rejects a dominating page box plus noise`() {
        val pageBox = Panel(0.01f, 0.01f, 0.99f, 0.99f)
        val noise = Panel(0.1f, 0.1f, 0.2f, 0.2f)

        assertFalse(PanelReliability.isReliable(listOf(pageBox, noise)))
    }

    @Test
    fun `rejects heavily overlapping panels`() {
        val first = Panel(0.05f, 0.05f, 0.70f, 0.90f)
        val second = Panel(0.35f, 0.10f, 0.95f, 0.90f)

        assertFalse(PanelReliability.isReliable(listOf(first, second)))
    }

    @Test
    fun `pipeline falls back to full page when nothing is detected`() {
        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = emptyList(),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
            rightToLeft = true,
        )

        assertEquals(listOf(Panel.FULL_PAGE), panels)
        assertFalse(reliable)
    }

    @Test
    fun `planner merges two tiny adjacent panels`() {
        val left = Panel(0.10f, 0.10f, 0.18f, 0.20f)
        val right = Panel(0.20f, 0.10f, 0.28f, 0.20f)

        val planned = PanelPlanner.plan(
            ordered = listOf(left, right),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
        )

        assertEquals(1, planned.size)
        assertEquals(0.10f, planned.single().left)
        assertEquals(0.28f, planned.single().right)
    }

    @Test
    fun `pipeline keeps two tiny panels instead of falling back to full page`() {
        val left = Panel(0.10f, 0.10f, 0.18f, 0.20f)
        val right = Panel(0.20f, 0.10f, 0.28f, 0.20f)

        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = listOf(left, right),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
            rightToLeft = false,
        )

        assertTrue(reliable)
        assertEquals(2, panels.size)
    }

    @Test
    fun `planner leaves two normal side by side panels separate`() {
        val left = Panel(0.04f, 0.25f, 0.48f, 0.70f)
        val right = Panel(0.52f, 0.25f, 0.96f, 0.70f)

        val planned = PanelPlanner.plan(
            ordered = listOf(left, right),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
        )

        assertEquals(2, planned.size)
    }

    @Test
    fun `planner splits more slices for landscape viewport`() {
        val panel = Panel(0.20f, 0.10f, 0.70f, 0.70f)

        val portrait = PanelPlanner.plan(
            ordered = listOf(panel),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
            viewportHeightWidth = 2.0f,
        )
        val landscape = PanelPlanner.plan(
            ordered = listOf(panel),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
            viewportHeightWidth = 0.45f,
        )

        assertTrue(landscape.size > portrait.size)
        assertTrue(landscape.size >= 4)
    }

    @Test
    fun `planner splits a tall panel for width fill card`() {
        val tall = Panel(0.20f, 0.02f, 0.70f, 0.98f)

        val planned = PanelPlanner.plan(
            ordered = listOf(tall),
            bubbles = emptyList(),
            pageWidth = 1200,
            pageHeight = 1800,
        )

        assertTrue(planned.size >= 2)
        assertTrue(planned.first().top <= 0.02f + 0.0001f)
        assertTrue(planned.last().bottom >= 0.98f - 0.0001f)
    }

    @Test
    fun `gap filler ignores the thin page margin`() {
        val left = Panel(0.05f, 0.05f, 0.48f, 0.95f)
        val right = Panel(0.52f, 0.05f, 0.95f, 0.95f)

        val filled = PanelGapFiller.fill(listOf(left, right))

        assertEquals(listOf(left, right), filled)
    }

    @Test
    fun `gap filler ignores a large blank margin below the panels`() {
        val topLeft = Panel(0.05f, 0.05f, 0.45f, 0.55f)
        val topRight = Panel(0.55f, 0.05f, 0.95f, 0.55f)
        val middle = Panel(0.05f, 0.60f, 0.95f, 0.68f)

        val filled = PanelGapFiller.fill(listOf(topLeft, topRight, middle))

        assertEquals(listOf(topLeft, topRight, middle), filled)
    }

    @Test
    fun `gap filler restores an internal missing panel`() {
        val top = Panel(0.05f, 0.05f, 0.95f, 0.20f)
        val bottom = Panel(0.05f, 0.80f, 0.95f, 0.95f)
        val left = Panel(0.05f, 0.20f, 0.20f, 0.80f)
        val right = Panel(0.80f, 0.20f, 0.95f, 0.80f)

        val filled = PanelGapFiller.fill(listOf(top, bottom, left, right))

        assertEquals(5, filled.size)
        assertTrue(filled.any { it.left > 0.2f && it.right < 0.8f && it.top > 0.2f && it.bottom < 0.8f })
    }

    @Test
    fun `spread ignores a cross gutter box and still detects the page`() {
        val leftTop = Panel(0.05f, 0.05f, 0.45f, 0.45f)
        val leftBottom = Panel(0.05f, 0.55f, 0.45f, 0.95f)
        val crossGutter = Panel(0.30f, 0.30f, 0.70f, 0.70f)

        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = listOf(leftTop, leftBottom, crossGutter),
            bubbles = emptyList(),
            pageWidth = 2400,
            pageHeight = 1800,
            rightToLeft = true,
            spread = true,
        )

        assertTrue(reliable)
        assertEquals(2, panels.size)
    }

    @Test
    fun `spread keeps working when one half has no panels`() {
        val leftTop = Panel(0.05f, 0.05f, 0.45f, 0.45f)
        val leftBottom = Panel(0.05f, 0.55f, 0.45f, 0.95f)

        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = listOf(leftTop, leftBottom),
            bubbles = emptyList(),
            pageWidth = 2400,
            pageHeight = 1800,
            rightToLeft = true,
            spread = true,
        )

        assertTrue(reliable)
        assertEquals(2, panels.size)
    }

    @Test
    fun `spread can be inverted for right to left manga`() {
        val leftTop = Panel(0.05f, 0.05f, 0.45f, 0.45f)
        val leftBottom = Panel(0.05f, 0.55f, 0.45f, 0.95f)
        val rightTop = Panel(0.55f, 0.05f, 0.95f, 0.45f)
        val rightBottom = Panel(0.55f, 0.55f, 0.95f, 0.95f)

        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = listOf(leftTop, leftBottom, rightTop, rightBottom),
            bubbles = emptyList(),
            pageWidth = 2400,
            pageHeight = 1800,
            rightToLeft = true,
            spread = true,
            invertDoublePages = true,
        )

        assertTrue(reliable)
        assertEquals(4, panels.size)
        assertTrue(panels[0].centerX < 0.5f)
        assertTrue(panels[1].centerX < 0.5f)
        assertTrue(panels[2].centerX > 0.5f)
        assertTrue(panels[3].centerX > 0.5f)
    }

    @Test
    fun `spread reads the right page first for right to left manga`() {
        val leftTop = Panel(0.05f, 0.05f, 0.45f, 0.45f)
        val leftBottom = Panel(0.05f, 0.55f, 0.45f, 0.95f)
        val rightTop = Panel(0.55f, 0.05f, 0.95f, 0.45f)
        val rightBottom = Panel(0.55f, 0.55f, 0.95f, 0.95f)

        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = listOf(leftTop, leftBottom, rightTop, rightBottom),
            bubbles = emptyList(),
            pageWidth = 2400,
            pageHeight = 1800,
            rightToLeft = true,
            spread = true,
        )

        assertTrue(reliable)
        assertEquals(4, panels.size)
        assertTrue(panels[0].centerX > 0.5f)
        assertTrue(panels[1].centerX > 0.5f)
        assertTrue(panels[2].centerX < 0.5f)
        assertTrue(panels[3].centerX < 0.5f)
    }

    @Test
    fun `panel page is usable only with a reliable multi panel result`() {
        val single = PanelPage(listOf(Panel.FULL_PAGE), 100, 100, reliable = true)
        val multi = PanelPage(
            listOf(Panel(0f, 0f, 0.5f, 1f), Panel(0.5f, 0f, 1f, 1f)),
            100,
            100,
            reliable = true,
        )

        assertFalse(single.isUsable)
        assertTrue(multi.isUsable)
    }
}
