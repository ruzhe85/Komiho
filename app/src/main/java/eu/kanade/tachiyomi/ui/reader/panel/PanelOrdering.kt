package eu.kanade.tachiyomi.ui.reader.panel

/**
 * Komiho: 漫画分镜阅读顺序。
 *
 * 采用递归 X-Y 切割：
 * 1. 优先找水平切线，把页面切成上下两组；
 * 2. 水平切不动时找垂直切线，按 RTL/LTR 决定先左还是先右；
 * 3. 都切不动时按 top 聚行，行内再按阅读方向排序。
 *
 * 与“按中心点 Y/X 排序”相比，这套方法能处理同一行里高低错落的格子，也不会因为
 * 一个高格跨两行就把后面整页顺序打乱。切分不确定时宁可少切，也不硬猜。
 */
object PanelOrdering {

    /** 面板允许越过分切线、仍归入同一侧的最大深度，相对自身宽/高。 */
    private const val STRADDLE_TOLERANCE = 0.25f

    /** 兜底聚行的 top 容差。依赖归一化坐标。 */
    private const val ROW_BAND = 0.12f

    fun order(panels: List<Panel>, rightToLeft: Boolean): List<Panel> {
        if (panels.size <= 1) return panels
        return cut(panels, rightToLeft)
    }

    private fun cut(panels: List<Panel>, rightToLeft: Boolean): List<Panel> {
        if (panels.size <= 1) return panels

        findCut(panels, vertical = false)?.let { (top, bottom) ->
            return cut(top, rightToLeft) + cut(bottom, rightToLeft)
        }

        findCut(panels, vertical = true)?.let { (left, right) ->
            return if (rightToLeft) {
                cut(right, rightToLeft) + cut(left, rightToLeft)
            } else {
                cut(left, rightToLeft) + cut(right, rightToLeft)
            }
        }

        return fallbackRows(panels, rightToLeft)
    }

    /**
     * 返回 (切线前, 切线后)。水平切：上/下；垂直切：左/右。
     * null 表示这个轴没有一条安全切线。
     */
    private fun findCut(panels: List<Panel>, vertical: Boolean): Pair<List<Panel>, List<Panel>>? {
        val start = { panel: Panel -> if (vertical) panel.left else panel.top }
        val end = { panel: Panel -> if (vertical) panel.right else panel.bottom }

        val maxEnd = panels.maxOf { end(it) }
        val candidates = panels.map { end(it) }.distinct().sorted()
        var best: Pair<List<Panel>, List<Panel>>? = null
        var bestSeparation = Float.NEGATIVE_INFINITY

        for (line in candidates) {
            if (line >= maxEnd) continue

            val first = ArrayList<Panel>(panels.size)
            val second = ArrayList<Panel>(panels.size)
            var valid = true

            for (panel in panels) {
                val panelStart = start(panel)
                val panelEnd = end(panel)
                when {
                    panelEnd <= line -> first.add(panel)
                    panelStart >= line -> second.add(panel)
                    else -> {
                        val length = (panelEnd - panelStart).coerceAtLeast(0.0001f)
                        val crossDepth = minOf(panelEnd - line, line - panelStart)
                        if (crossDepth / length > STRADDLE_TOLERANCE) {
                            valid = false
                            break
                        }
                        if (line - panelStart >= panelEnd - line) {
                            first.add(panel)
                        } else {
                            second.add(panel)
                        }
                    }
                }
            }

            if (valid && first.isNotEmpty() && second.isNotEmpty()) {
                // 优先选最宽的空白沟，而不是“第一条刚好能切”的线；后者在错落格上
                // 常常把同一组画面切碎，导致阅读顺序来回跳。
                val separation = second.minOf(start) - first.maxOf(end)
                if (separation > bestSeparation) {
                    bestSeparation = separation
                    best = first to second
                }
            }
        }

        return best
    }

    private fun fallbackRows(panels: List<Panel>, rightToLeft: Boolean): List<Panel> {
        val rows = ArrayList<MutableList<Panel>>()
        panels.sortedBy { it.top }.forEach { panel ->
            val last = rows.lastOrNull()
            if (last != null && sameRow(last, panel)) {
                last.add(panel)
            } else {
                rows.add(mutableListOf(panel))
            }
        }

        val rowComparator = if (rightToLeft) {
            compareByDescending<Panel> { it.left }
        } else {
            compareBy<Panel> { it.left }
        }

        return rows.flatMap { row -> row.sortedWith(rowComparator) }
    }

    private fun sameRow(row: List<Panel>, panel: Panel): Boolean {
        val rowTop = row.minOf { it.top }
        val rowBottom = row.maxOf { it.bottom }
        val rowHeight = (rowBottom - rowTop).coerceAtLeast(0.0001f)
        val overlap = (minOf(rowBottom, panel.bottom) - maxOf(rowTop, panel.top))
            .coerceAtLeast(0f)
        if (overlap / minOf(rowHeight, panel.height).coerceAtLeast(0.0001f) >= 0.4f) {
            return true
        }
        val rowCenter = (rowTop + rowBottom) / 2f
        return kotlin.math.abs(panel.centerY - rowCenter) <= ROW_BAND
    }
}
