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
    fun `short gap between two framed panels still splits`() {
        val height = 100
        val blank = BooleanArray(height) { true }
        for (y in 0..39) blank[y] = false
        for (y in 45..99) blank[y] = false
        val borders = BooleanArray(height) { false }
        borders[39] = true
        borders[45] = true
        val profile = WebtoonPanelDetector.profileFromWhiteRows(
            0,
            height,
            blank,
            24,
            blank,
            borders,
        )
        assertEquals(2, profile.segments.size)
    }

    @Test
    fun `chapter break prevents cross page merge`() {
        val p0 = profile(0, listOf(0..99))
        val p1 = profile(1, listOf(0..99))
        val panels = WebtoonPanelDetector.detect(listOf(p0, p1), chapterBreakBeforePages = setOf(1))
        assertEquals(2, panels.size)
        assertEquals(1, panels[1].startPageIndex)
    }

    @Test
    fun `sparse ink at page edge is not trimmed as white margin`() {
        val height = 100
        val whiteRows = BooleanArray(height) { true }
        val edgeWhiteRows = BooleanArray(height) { true }
        for (y in 20..80) {
            whiteRows[y] = false
            edgeWhiteRows[y] = false
        }
        // 第 19 行只有稀疏描边像素：普通白行判定为白，但空白行判定不是空白，必须保留。
        whiteRows[19] = true
        edgeWhiteRows[19] = false
        val profile = WebtoonPanelDetector.profileFromWhiteRows(0, height, whiteRows, 24, edgeWhiteRows)
        assertEquals(1, profile.segments.size)
        assertEquals(0.19f, profile.segments.single().top, 0.001f)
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
