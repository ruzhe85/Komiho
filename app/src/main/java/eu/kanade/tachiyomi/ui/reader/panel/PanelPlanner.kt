package eu.kanade.tachiyomi.ui.reader.panel

import kotlin.math.min

/**
 * Komiho: 把检测框整理成真正适合手机阅读的取景框。
 *
 * 检测器给出的是“画面里有哪些格子”，不是“用户应该按什么节奏看”。这里负责：
 * - 相邻小格合并，避免连点很多次只移动一点；
 * - 普通格和宽横幅不做无意义的横竖切分；
 * - 一个检测框就是一个分镜，不再按高宽比把竖长方格拆成多格。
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

    @Suppress("UNUSED_PARAMETER")
    fun plan(
        ordered: List<Panel>,
        bubbles: List<Panel>,
        pageWidth: Int,
        pageHeight: Int,
        config: Config = Config(),
        areaScale: Float = 1f,
    ): List<Panel> {
        if (ordered.isEmpty()) return emptyList()
        return mergeSmall(ordered, config, areaScale)
            .map { it.panel }
            .filter { it.isValid() }
    }

    private fun mergeSmall(ordered: List<Panel>, config: Config, areaScale: Float): List<Region> {
        val regions = ArrayList<Region>(ordered.size)
        var index = 0
        while (index < ordered.size) {
            val current = ordered[index]
            if (current.area * areaScale >= config.smallAreaFraction) {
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
                if (next.area * areaScale >= config.smallAreaFraction) break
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

}
