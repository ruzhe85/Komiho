package eu.kanade.tachiyomi.ui.reader.panel

/**
 * Komiho: 漫画分镜阅读顺序。
 *
 * 采用递归 X-Y 切割：
 * 1. 普通页优先找水平切线，把页面切成上下两组；
 * 2. 四格/竖列页优先按垂直列切，列内再从上到下；
 * 3. 都切不动时按 top 聚行，行内再按阅读方向排序。
 */
/** 分镜阅读顺序策略。方向（RTL/LTR）仍由阅读器设置单独决定。 */
enum class PanelOrderingMode {
    /** 普通页漫逐行优先；只有明确竖列时才按列。 */
    AUTO,

    /** 强制普通页漫：先横切逐行。 */
    ROW_FIRST,

    /** 强制四格/竖列：先竖切，列内从上到下。 */
    COLUMN_FIRST,

    ;

    companion object {
        fun fromPreference(value: Int): PanelOrderingMode = entries.getOrElse(value) { AUTO }
    }
}

object PanelOrdering {

    /** 面板允许越过分切线、仍归入同一侧的最大深度，相对自身宽/高。 */
    private const val STRADDLE_TOLERANCE = 0.25f

    /** 兜底聚行的 top 容差。依赖归一化坐标。 */
    private const val ROW_BAND = 0.12f

    private data class Cut(
        val first: List<Panel>,
        val second: List<Panel>,
    )

    fun order(
        panels: List<Panel>,
        rightToLeft: Boolean,
        mode: PanelOrderingMode = PanelOrderingMode.AUTO,
    ): List<Panel> {
        if (panels.size <= 1) return panels
        return cut(panels, rightToLeft, mode)
    }

    private fun cut(
        panels: List<Panel>,
        rightToLeft: Boolean,
        mode: PanelOrderingMode,
    ): List<Panel> {
        if (panels.size <= 1) return panels

        val horizontal = findCut(panels, vertical = false)
        val vertical = findCut(panels, vertical = true)

        // 四格漫画常见两列、每列多格：先横切会把左右同高度的格交错读成 1/2/3/4。
        // 自动模式两侧都达到 3 格以上时，把竖列当作主结构；用户也可显式强制某一策略。
        val preferVertical = when (mode) {
            PanelOrderingMode.COLUMN_FIRST -> vertical != null
            PanelOrderingMode.ROW_FIRST -> false
            PanelOrderingMode.AUTO -> vertical != null && (
                horizontal == null ||
                    (vertical.first.size >= 3 && vertical.second.size >= 3)
                )
        }

        if (preferVertical && vertical != null) {
            return if (rightToLeft) {
                cut(vertical.second, rightToLeft, mode) + cut(vertical.first, rightToLeft, mode)
            } else {
                cut(vertical.first, rightToLeft, mode) + cut(vertical.second, rightToLeft, mode)
            }
        }

        horizontal?.let {
            return cut(it.first, rightToLeft, mode) + cut(it.second, rightToLeft, mode)
        }

        vertical?.let {
            return if (rightToLeft) {
                cut(it.second, rightToLeft, mode) + cut(it.first, rightToLeft, mode)
            } else {
                cut(it.first, rightToLeft, mode) + cut(it.second, rightToLeft, mode)
            }
        }

        return fallbackRows(panels, rightToLeft)
    }

    /**
     * 返回切线前/后两组和空白间隔。水平切：上/下；垂直切：左/右。
     * null 表示这个轴没有一条安全切线。
     */
    private fun findCut(panels: List<Panel>, vertical: Boolean): Cut? {
        val start = { panel: Panel -> if (vertical) panel.left else panel.top }
        val end = { panel: Panel -> if (vertical) panel.right else panel.bottom }

        val maxEnd = panels.maxOf { end(it) }
        val candidates = panels.map { end(it) }.distinct().sorted()
        var best: Cut? = null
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
                    best = Cut(first, second)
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
