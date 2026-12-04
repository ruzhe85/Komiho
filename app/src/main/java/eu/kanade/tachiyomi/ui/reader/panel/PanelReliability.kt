package eu.kanade.tachiyomi.ui.reader.panel

/**
 * Komiho: 检测结果是否值得逐格阅读。
 *
 * 正常漫画格通常彼此分开；无边框、网点、跨页动作页上，模型容易吐出大量重叠框。
 * 一旦出现“整页大框 + 噪声”或明显重叠，宁可整页显示，也不能让用户在一堆错框之间跳。
 */
object PanelReliability {

    private const val MAX_OVERLAP_RATIO = 0.04f
    private const val DOMINATING_PANEL_AREA = 0.92f

    fun isReliable(panels: List<Panel>): Boolean {
        if (panels.size < 2) return false
        if (panels.any { it.area >= DOMINATING_PANEL_AREA }) return false
        return overlapScore(panels) <= MAX_OVERLAP_RATIO
    }

    fun overlapScore(panels: List<Panel>): Float {
        if (panels.size < 2) return 0f
        val totalArea = panels.sumOf { it.area.toDouble() }.toFloat()
        if (totalArea <= 0f) return 0f
        var overlap = 0f
        for (i in panels.indices) {
            for (j in i + 1 until panels.size) {
                overlap += panels[i].intersectionArea(panels[j])
            }
        }
        return overlap / totalArea
    }
}
