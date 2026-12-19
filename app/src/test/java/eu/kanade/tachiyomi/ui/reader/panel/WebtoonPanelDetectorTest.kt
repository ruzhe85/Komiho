package eu.kanade.tachiyomi.ui.reader.panel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WebtoonPanelDetectorTest {

    private fun profile(page: Int, contentRanges: List<IntRange>, height: Int = 100): WebtoonPanelDetector.PageProfile {
        val white = BooleanArray(height) { true }
        contentRanges.forEach { range -> for (y in range) white[y] = false }
        return WebtoonPanelDetector.profileFromWhiteRows(page, height, white, 24)
    }

    @Test
    fun `long white band splits two panels`() {
        val p = profile(0, listOf(0..29, 60..99))
        assertEquals(2, p.segments.size)
        assertEquals(0f, p.segments[0].top)
        assertEquals(1f, p.segments[1].bottom)
    }

    @Test
    fun `short white band does not split panel`() {
        val p = profile(0, listOf(0..44, 54..99))
        assertEquals(1, p.segments.size)
        assertEquals(0f, p.segments.single().top)
        assertEquals(1f, p.segments.single().bottom)
    }

    @Test
    fun `panel continues across page boundary when no white band`() {
        val p0 = profile(0, listOf(0..99))
        val p1 = profile(1, listOf(0..99))
        val panels = WebtoonPanelDetector.detect(listOf(p0, p1))
        assertEquals(1, panels.size)
        assertEquals(2, panels.single().slices.size)
        assertEquals(0, panels.single().startPageIndex)
        assertEquals(1, panels.single().endPageIndex)
    }

    @Test
    fun `white band split across page boundary splits panels`() {
        val p0 = profile(0, listOf(0..69)) // trailing 30
        val p1 = profile(1, listOf(20..99)) // leading 20; 50 >= 24 * 2
        val panels = WebtoonPanelDetector.detect(listOf(p0, p1))
        assertEquals(2, panels.size)
        assertEquals(0, panels[0].startPageIndex)
        assertEquals(1, panels[1].startPageIndex)
    }

    @Test
    fun `small white edges across page boundary still merge`() {
        val p0 = profile(0, listOf(0..89)) // trailing 10
        val p1 = profile(1, listOf(20..99)) // leading 20; 30 < 24 * 2
        val panels = WebtoonPanelDetector.detect(listOf(p0, p1))
        assertEquals(1, panels.size)
        assertEquals(2, panels.single().slices.size)
    }

    @Test
    fun `panel keeps white padding at top and bottom`() {
        val p = profile(0, listOf(20..79))
        val slice = WebtoonPanelDetector.detect(listOf(p)).single().slices.single()
        assertEquals(0.1f, slice.top, 0.001f)
        assertEquals(0.9f, slice.bottom, 0.001f)
    }

    @Test
    fun `cross page panel pads only outer edges`() {
        val p0 = profile(0, listOf(10..99))
        val p1 = profile(1, listOf(0..89))
        val slices = WebtoonPanelDetector.detect(listOf(p0, p1)).single().slices
        assertEquals(2, slices.size)
        assertEquals(0f, slices[0].top, 0.001f)
        assertEquals(1f, slices[0].bottom, 0.001f)
        assertEquals(0f, slices[1].top, 0.001f)
        assertEquals(1f, slices[1].bottom, 0.001f)
    }

    @Test
    fun `blank page is skipped and does not create empty panel`() {
        val p0 = profile(0, listOf(0..99))
        val blank = profile(1, emptyList())
        val p2 = profile(2, listOf(0..99))
        val panels = WebtoonPanelDetector.detect(listOf(p0, blank, p2))
        assertEquals(2, panels.size)
        assertTrue(panels.all { it.slices.isNotEmpty() })
    }
}
