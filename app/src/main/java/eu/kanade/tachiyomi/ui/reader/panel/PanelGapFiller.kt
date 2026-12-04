package eu.kanade.tachiyomi.ui.reader.panel

/**
 * Komiho: 纯几何补回模型漏检的大块面板。
 *
 * 在检测框的空隙里找“被已有框包在中间、而且近似矩形”的区域。贴页边的空白一律不补，
 * 避免把页边距/章末留白当成白屏分镜。只在已有至少 3 个框时工作；框太少时任何“补漏”
 * 都更像猜测，直接交给整页兜底。
 */
object PanelGapFiller {

    data class Config(
        val minAreaFraction: Float = 0.07f,
        val maxAreaFraction: Float = 0.40f,
        val minSideFraction: Float = 0.12f,
        val minDetectedPanels: Int = 3,
        val grid: Int = 64,
        val maxFills: Int = 8,
    )

    private data class GridRect(
        val x0: Int,
        val y0: Int,
        val x1: Int,
        val y1: Int,
        val cells: Int,
    )

    fun fill(panels: List<Panel>, config: Config = Config()): List<Panel> {
        // 1~2 个框的页面最常见的是“一个大格 + 大面积空白”，补漏收益低、误判代价高。
        if (panels.size < config.minDetectedPanels) return panels
        if (config.grid <= 0) return panels

        val n = config.grid
        val covered = BooleanArray(n * n)
        for (y in 0 until n) {
            val cy = (y + 0.5f) / n
            for (x in 0 until n) {
                val cx = (x + 0.5f) / n
                covered[y * n + x] = panels.any { panel ->
                    cx >= panel.left && cx <= panel.right && cy >= panel.top && cy <= panel.bottom
                }
            }
        }

        val cellArea = 1f / (n * n)
        // 补出来的框也会写进 covered；判断“是不是内部洞”只能用原始分镜覆盖，
        // 否则先补掉的页边留白会把旁边另一块空白伪装成内部洞。
        val panelCovered = covered.copyOf()
        val gaps = ArrayList<Panel>()
        var pass = 0
        while (pass < config.maxFills) {
            pass++
            val rect = largestEmptyRectangle(covered, n) ?: break
            if (rect.cells * cellArea < config.minAreaFraction) break

            for (y in rect.y0..rect.y1) {
                for (x in rect.x0..rect.x1) {
                    covered[y * n + x] = true
                }
            }

            val widthFraction = (rect.x1 - rect.x0 + 1).toFloat() / n
            val heightFraction = (rect.y1 - rect.y0 + 1).toFloat() / n
            val areaFraction = rect.cells * cellArea
            // 只补四面都被“原始分镜覆盖”包住的洞。贴页边的空白多数是页边距/章末留白，
            // 补进去会变成用户必须多点一次的白屏分镜。
            val internal = isBoundedByPanels(rect, n, panelCovered)
            if (internal &&
                areaFraction <= config.maxAreaFraction &&
                widthFraction >= config.minSideFraction &&
                heightFraction >= config.minSideFraction
            ) {
                gaps.add(
                    Panel(
                        left = rect.x0.toFloat() / n,
                        top = rect.y0.toFloat() / n,
                        right = (rect.x1 + 1).toFloat() / n,
                        bottom = (rect.y1 + 1).toFloat() / n,
                    ),
                )
            }
        }

        return if (gaps.isEmpty()) panels else panels + gaps
    }

    /**
     * 矩形四条边都要有足够比例的原始分镜覆盖，才算真正被分镜包围的内部洞。
     * 只要求“每边一个格子”会把标题页/四角散框中间的大留白误判成漏检面板。
     */
    private fun isBoundedByPanels(rect: GridRect, n: Int, panelCovered: BooleanArray): Boolean {
        if (rect.x0 <= 0 || rect.y0 <= 0 || rect.x1 >= n - 1 || rect.y1 >= n - 1) return false
        val width = rect.x1 - rect.x0 + 1
        val height = rect.y1 - rect.y0 + 1
        var left = 0
        var right = 0
        var top = 0
        var bottom = 0
        for (y in rect.y0..rect.y1) {
            if (panelCovered[y * n + rect.x0 - 1]) left++
            if (panelCovered[y * n + rect.x1 + 1]) right++
        }
        for (x in rect.x0..rect.x1) {
            if (panelCovered[(rect.y0 - 1) * n + x]) top++
            if (panelCovered[(rect.y1 + 1) * n + x]) bottom++
        }
        val minVertical = height * 0.4f
        val minHorizontal = width * 0.4f
        return left.toFloat() >= minVertical && right.toFloat() >= minVertical &&
            top.toFloat() >= minHorizontal && bottom.toFloat() >= minHorizontal
    }

    /**
     * 经典直方图法求最大全空矩形。
     * 返回 null 表示已经没有可补区域。
     */
    private fun largestEmptyRectangle(covered: BooleanArray, n: Int): GridRect? {
        val heights = IntArray(n)
        var best: GridRect? = null

        for (y in 0 until n) {
            for (x in 0 until n) {
                heights[x] = if (covered[y * n + x]) 0 else heights[x] + 1
            }

            val stack = ArrayDeque<Int>()
            for (x in 0..n) {
                val currentHeight = if (x == n) 0 else heights[x]
                while (stack.isNotEmpty() && heights[stack.last()] >= currentHeight) {
                    val barHeight = heights[stack.removeLast()]
                    val left = if (stack.isEmpty()) 0 else stack.last() + 1
                    val right = x - 1
                    if (barHeight <= 0 || right < left) continue

                    val cells = barHeight * (right - left + 1)
                    val current = best
                    if (current == null || cells > current.cells) {
                        best = GridRect(
                            x0 = left,
                            y0 = y - barHeight + 1,
                            x1 = right,
                            y1 = y,
                            cells = cells,
                        )
                    }
                }
                if (x < n) stack.addLast(x)
            }
        }

        return best
    }
}
