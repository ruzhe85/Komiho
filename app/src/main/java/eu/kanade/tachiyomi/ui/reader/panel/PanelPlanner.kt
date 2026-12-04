package eu.kanade.tachiyomi.ui.reader.panel

import kotlin.math.min

/**
 * Komiho: 把检测框整理成真正适合手机阅读的取景框。
 *
 * 检测器给出的是“画面里有哪些格子”，不是“用户应该按什么节奏看”。这里负责：
 * - 相邻小格合并，避免连点很多次只移动一点；
 * - 极窄且高的长条格按气泡间隙拆分；
 * - 不切断完整对白气泡；
 * - 普通格和宽横幅不做无意义的横竖切分。
 */
object PanelPlanner {

    data class Config(
        val smallAreaFraction: Float = 0.10f,
        val squareAspectLow: Float = 0.8f,
        val squareAspectHigh: Float = 1.25f,
        val adjacencyGap: Float = 0.05f,
        val adjacencyOverlap: Float = 0.4f,
        val maxMergeCount: Int = 3,
        val maxMergedWidthFraction: Float = 0.55f,
        val maxMergedHeightFraction: Float = 0.45f,
        val cutCentralMin: Float = 0.30f,
        val cutCentralMax: Float = 0.70f,
    ) {
        companion object {
            val MANGA = Config(
                smallAreaFraction = 0.05f,
                maxMergeCount = 2,
            )
        }
    }

    private data class Region(
        val panel: Panel,
        val merged: Boolean = false,
    )

    private enum class Direction {
        NONE,
        HORIZONTAL,
        VERTICAL,
    }

    /** 极窄且高的单格（少见的长条分镜）才拆成多屏，避免普通竖格被误切。 */
    private const val NARROW_PANEL_WIDTH = 0.32f
    private const val NARROW_PANEL_HEIGHT = 0.75f

    fun plan(
        ordered: List<Panel>,
        bubbles: List<Panel>,
        pageWidth: Int,
        pageHeight: Int,
        config: Config = Config(),
    ): List<Panel> {
        if (ordered.isEmpty()) return emptyList()
        val pageAspect = if (pageHeight > 0) pageWidth.toFloat() / pageHeight else 1f
        val merged = mergeSmall(ordered, config)

        val result = ArrayList<Panel>(merged.size)
        for (region in merged) {
            if (!region.merged && shouldDivide(region.panel, pageAspect, config)) {
                result += splitTopBottom(region.panel, bubbles, config)
            } else {
                result += region.panel
            }
        }
        return result.filter { it.isValid() }
    }

    private fun mergeSmall(ordered: List<Panel>, config: Config): List<Region> {
        val regions = ArrayList<Region>(ordered.size)
        var index = 0
        while (index < ordered.size) {
            val current = ordered[index]
            if (current.area >= config.smallAreaFraction) {
                regions += Region(current)
                index++
                continue
            }

            var union = current
            var nextIndex = index
            var count = 1
            var direction = Direction.NONE

            while (nextIndex + 1 < ordered.size && count < config.maxMergeCount) {
                val next = ordered[nextIndex + 1]
                if (next.area >= config.smallAreaFraction) break
                val stepDirection = adjacencyDirection(ordered[nextIndex], next, config)
                if (stepDirection == Direction.NONE) break
                if (direction != Direction.NONE && direction != stepDirection) break

                val candidate = union.union(next)
                if (candidate.width > config.maxMergedWidthFraction) break
                if (candidate.height > config.maxMergedHeightFraction) break

                direction = stepDirection
                union = candidate
                nextIndex++
                count++
            }

            regions += Region(union, merged = count > 1)
            index = nextIndex + 1
        }
        return regions
    }

    private fun adjacencyDirection(a: Panel, b: Panel, config: Config): Direction {
        val minHeight = min(a.height, b.height).coerceAtLeast(0.0001f)
        val minWidth = min(a.width, b.width).coerceAtLeast(0.0001f)

        val verticalOverlap =
            (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0f) / minHeight
        val horizontalOverlap =
            (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0f) / minWidth

        val horizontalGap = (maxOf(a.left, b.left) - minOf(a.right, b.right)).coerceAtLeast(0f)
        val verticalGap = (maxOf(a.top, b.top) - minOf(a.bottom, b.bottom)).coerceAtLeast(0f)

        val sideBySide = verticalOverlap >= config.adjacencyOverlap &&
            horizontalGap <= config.adjacencyGap
        val stacked = horizontalOverlap >= config.adjacencyOverlap &&
            verticalGap <= config.adjacencyGap

        return when {
            sideBySide && stacked -> {
                if (horizontalGap <= verticalGap) Direction.HORIZONTAL else Direction.VERTICAL
            }
            sideBySide -> Direction.HORIZONTAL
            stacked -> Direction.VERTICAL
            else -> Direction.NONE
        }
    }

    private fun shouldDivide(panel: Panel, pageAspect: Float, config: Config): Boolean {
        // 跨页图不在这里拆：半页归属已经由 PanelPipeline 处理，单个半页内的
        // 普通竖格不应该被切成上下两块。单页只处理极窄且高的长条格。
        if (pageAspect >= 1.15f) return false
        return panel.width <= NARROW_PANEL_WIDTH &&
            panel.height >= NARROW_PANEL_HEIGHT &&
            !isSquare(panel, pageAspect, config)
    }

    private fun isSquare(panel: Panel, pageAspect: Float, config: Config): Boolean {
        if (panel.height <= 0f) return false
        val realAspect = (panel.width / panel.height) * pageAspect
        return realAspect in config.squareAspectLow..config.squareAspectHigh
    }

    private fun splitTopBottom(
        panel: Panel,
        bubbles: List<Panel>,
        config: Config,
    ): List<Panel> {
        val cut = cutPosition(
            lowEdges = bubbles.filter { panel.containsCenterOf(it) }.map { it.top },
            highEdges = bubbles.filter { panel.containsCenterOf(it) }.map { it.bottom },
            start = panel.top,
            end = panel.bottom,
            config = config,
        )
        return listOf(
            Panel(panel.left, panel.top, panel.right, cut),
            Panel(panel.left, cut, panel.right, panel.bottom),
        ).filter { it.isValid() }
    }

    private fun cutPosition(
        lowEdges: List<Float>,
        highEdges: List<Float>,
        start: Float,
        end: Float,
        config: Config,
    ): Float {
        val span = end - start
        if (span <= 0.0001f) return end
        val center = start + span / 2f
        val low = start + span * config.cutCentralMin
        val high = start + span * config.cutCentralMax

        if (lowEdges.size >= 2 && lowEdges.size == highEdges.size) {
            val spans = lowEdges.indices
                .map { lowEdges[it] to highEdges[it] }
                .sortedBy { it.first }
            var bestGap = 0f
            var bestMid = center
            var cursor = spans[0].second
            for (index in 1 until spans.size) {
                val (bubbleLow, bubbleHigh) = spans[index]
                val gap = bubbleLow - cursor
                if (gap > bestGap) {
                    bestGap = gap
                    bestMid = (cursor + bubbleLow) / 2f
                }
                cursor = maxOf(cursor, bubbleHigh)
            }
            if (bestGap > 0f && bestMid in low..high) return bestMid
        }

        return center.coerceIn(low, high)
    }
}
