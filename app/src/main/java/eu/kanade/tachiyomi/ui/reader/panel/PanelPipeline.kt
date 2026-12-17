package eu.kanade.tachiyomi.ui.reader.panel

/**
 * Komiho: 检测框 -> 可导航分镜的统一入口。
 *
 * 顺序固定为：可靠性判断 -> 补漏 -> 阅读顺序 -> 合并/拆分 -> 外扩边距。
 * 不要把这些步骤拆到调用方分别执行，否则 Android/阅读器几处行为会慢慢漂移。
 */
object PanelPipeline {

    /** 单边留白比例。最终面板大致占屏幕 88%，避免文字贴边。 */
    private const val PANEL_MARGIN = 0.057f

    fun zoomRegions(
        panels: List<Panel>,
        bubbles: List<Panel>,
        pageWidth: Int,
        pageHeight: Int,
        rightToLeft: Boolean,
        spread: Boolean = false,
        invertDoublePages: Boolean = false,
        orderingMode: PanelOrderingMode = PanelOrderingMode.AUTO,
        viewportHeightWidth: Float = 0f,
    ): Pair<List<Panel>, Boolean> {
        if (panels.isEmpty()) {
            return listOf(Panel.FULL_PAGE) to false
        }

        // 双页先过滤跨中缝的框，再判断可靠性：一个跨页大框不应该把整张跨页的
        // 其余分镜一起判成不可靠（横屏/平板双页分镜失效的常见原因）。
        val basePanels = if (spread) panels.filterNot { it.crossesGutter() } else panels
        if (!PanelReliability.isReliable(basePanels)) {
            return listOf(Panel.FULL_PAGE) to false
        }
        // 双页合并图不能跨中缝补漏：补出来的中心框会被 planSpread 判定为跨页大格，
        // 导致横屏/平板双页时整页直接退整页。
        val filled = if (spread) basePanels else PanelGapFiller.fill(panels)
        if (!spread && filled !== panels && !PanelReliability.isReliable(filled)) {
            return listOf(Panel.FULL_PAGE) to false
        }

        val planned = if (spread) {
            planSpread(
                panels = filled,
                bubbles = bubbles,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                rightToLeft = rightToLeft,
                invertDoublePages = invertDoublePages,
                orderingMode = orderingMode,
                viewportHeightWidth = viewportHeightWidth,
            )
        } else {
            planSinglePage(
                panels = filled,
                bubbles = bubbles,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                rightToLeft = rightToLeft,
                orderingMode = orderingMode,
                viewportHeightWidth = viewportHeightWidth,
            )
        }

        // 规划器可能把两个小格合成一格，导致整页退整页；单页场景宁可保留原始
        // 两个框，也不要让本来有分镜的页完全不可用。
        val effective = if (planned.size >= 2) {
            planned
        } else if (!spread && filled.size >= 2) {
            PanelOrdering.order(filled, rightToLeft, orderingMode)
        } else {
            emptyList()
        }
        if (effective.size < 2) {
            return listOf(Panel.FULL_PAGE) to false
        }

        val padded = effective.map { panel ->
            if (panel == Panel.FULL_PAGE) panel else panel.expand(PANEL_MARGIN)
        }.filter { it.isValid() }

        if (padded.size < 2) {
            return listOf(Panel.FULL_PAGE) to false
        }
        return padded to true
    }

    private fun planSinglePage(
        panels: List<Panel>,
        bubbles: List<Panel>,
        pageWidth: Int,
        pageHeight: Int,
        rightToLeft: Boolean,
        orderingMode: PanelOrderingMode,
        viewportHeightWidth: Float,
    ): List<Panel> {
        val ordered = PanelOrdering.order(panels, rightToLeft, orderingMode)
        return PanelPlanner.plan(
            ordered = ordered,
            bubbles = bubbles,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            config = configFor(rightToLeft),
            viewportHeightWidth = viewportHeightWidth,
        )
    }

    /**
     * 双页合并图：先按左右半页分区，再各自排序。
     *
     * 不能直接对整张跨页图做全局 XY 切割——那会把左右页同一水平线上的格子交错读出来。
     * 先按合并图里第一页实际在左还是右决定半页顺序（受 invertDoublePages 影响）；
     * 跨中缝大格无法可靠归属，直接退整页。
     */
    private fun planSpread(
        panels: List<Panel>,
        bubbles: List<Panel>,
        pageWidth: Int,
        pageHeight: Int,
        rightToLeft: Boolean,
        invertDoublePages: Boolean,
        orderingMode: PanelOrderingMode,
        viewportHeightWidth: Float,
    ): List<Panel> {
        val nonCrossing = panels.filterNot { it.crossesGutter() }
        if (nonCrossing.size < 2) return emptyList()

        val leftPanels = nonCrossing.filter { it.centerX < 0.5f }
        val rightPanels = nonCrossing.filter { it.centerX >= 0.5f }
        if (leftPanels.isEmpty() && rightPanels.isEmpty()) return emptyList()

        // 第一页画在左还是右由 PagerPageHolder.mergePages 的 isLTR 决定：
        // isLTR = (viewer !is R2LPagerViewer) xor invertDoublePages
        // 所以第一页（阅读顺序第一页）在右侧 = rightToLeft xor invertDoublePages。
        val firstHalfIsRight = rightToLeft xor invertDoublePages
        val halves = buildList {
            if (firstHalfIsRight) {
                if (rightPanels.isNotEmpty()) add(0.5f..1f to rightPanels)
                if (leftPanels.isNotEmpty()) add(0f..0.5f to leftPanels)
            } else {
                if (leftPanels.isNotEmpty()) add(0f..0.5f to leftPanels)
                if (rightPanels.isNotEmpty()) add(0.5f..1f to rightPanels)
            }
        }
        val result = ArrayList<Panel>(panels.size)

        for ((range, half) in halves) {
            val halfBubbles = bubbles.filter { it.centerX in range }
            val ordered = PanelOrdering.order(half, rightToLeft, orderingMode)
            result += PanelPlanner.plan(
                ordered = ordered,
                bubbles = halfBubbles,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                config = configFor(rightToLeft),
                viewportHeightWidth = viewportHeightWidth,
            )
        }
        return result
    }

    private fun configFor(rightToLeft: Boolean): PanelPlanner.Config {
        return if (rightToLeft) PanelPlanner.Config.MANGA else PanelPlanner.Config()
    }

    private fun Panel.crossesGutter(): Boolean = left < 0.45f && right > 0.55f
}
