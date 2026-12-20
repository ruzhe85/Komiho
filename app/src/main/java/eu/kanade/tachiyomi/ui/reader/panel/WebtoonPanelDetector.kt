package eu.kanade.tachiyomi.ui.reader.panel

import android.graphics.Bitmap

/**
 * 条漫分镜切片：一页中的一段内容区域，坐标归一化到该页。
 * 一个跨页分镜会包含多页的切片。
 */
data class WebtoonPanelSlice(
    val pageIndex: Int,
    val top: Float,
    val bottom: Float,
    val left: Float = 0f,
    val right: Float = 1f,
)

/** 条漫逻辑分镜，按从上到下排列；允许跨越相邻页面。 */
data class WebtoonPanel(
    val slices: List<WebtoonPanelSlice>,
) {
    val startPageIndex: Int get() = slices.first().pageIndex
    val endPageIndex: Int get() = slices.last().pageIndex
}

/**
 * 条漫白色间隔检测器。
 *
 * 条漫的分镜之间通常有一整段贯穿整行的白色间隔。这里只做纯行级判断：
 * - 一行中几乎全部像素接近白色 = 白色行；
 * - 连续足够长的白色行 = 分镜间隔；
 * - 每页先提取内容段落以及页首/页尾白边，再跨页合并：
 *   上一页页尾白边 + 下一页页首白边 不足阈值 → 同一个分镜跨页；
 *   达到阈值 → 真正的分镜间隔。
 */
object WebtoonPanelDetector {

    /** 预览图统一缩放到这个宽度后再检测，行高阈值以该宽度为基准。 */
    const val PREVIEW_WIDTH = 360

    /** 分数间隔最小高度（预览图像素）。约 6.7% 预览宽度的一整段白。 */
    const val MIN_GAP_PX = 24

    private const val MIN_PANEL_PX = 6
    /** 面板边缘保留的白色像素（预览图尺度），避免裁得太贴边。 */
    private const val PANEL_PADDING_PX = 10
    /** 跨页分镜最多合并页数；避免整章没有白色间隔时把所有页合成一个超大分镜。 */
    private const val MAX_CROSS_PAGE_SLICES = 8
    /** 页缝处允许的白色余量是内部间隔的 2 倍：切图自带的页边白不应把连续分镜切开。 */
    private const val CROSS_PAGE_GAP_FACTOR = 2
    private const val WHITE_CHANNEL = 240
    private const val WHITE_ROW_RATIO = 0.985f
    /** 页边裁白用的更严格空白行阈值：几乎整行都必须是浅色（允许少量压缩噪点），
     *  避免把夹带气泡/线稿稀疏像素的白行误当页面留白裁掉。 */
    private const val EDGE_WHITE_CHANNEL = 220
    private const val EDGE_WHITE_ROW_RATIO = 0.995f

    data class Segment(
        val top: Float,
        val bottom: Float,
    )

    data class PageProfile(
        val pageIndex: Int,
        val height: Int,
        val leadingWhiteRows: Int,
        val trailingWhiteRows: Int,
        val segments: List<Segment>,
    )

    fun profileFromBitmap(pageIndex: Int, bitmap: Bitmap): PageProfile {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return PageProfile(pageIndex, 0, 0, 0, emptyList())
        }
        val row = IntArray(width)
        val whiteRows = BooleanArray(height)
        val edgeWhiteRows = BooleanArray(height)
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            var white = 0
            var edgeWhite = 0
            for (pixel in row) {
                val a = (pixel ushr 24) and 0xFF
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val translucent = a < 128
                if (translucent || (r >= WHITE_CHANNEL && g >= WHITE_CHANNEL && b >= WHITE_CHANNEL)) {
                    white++
                }
                if (translucent || (r >= EDGE_WHITE_CHANNEL && g >= EDGE_WHITE_CHANNEL && b >= EDGE_WHITE_CHANNEL)) {
                    edgeWhite++
                }
            }
            whiteRows[y] = white.toFloat() / width >= WHITE_ROW_RATIO
            edgeWhiteRows[y] = edgeWhite.toFloat() / width >= EDGE_WHITE_ROW_RATIO
        }
        return profileFromWhiteRows(pageIndex, height, whiteRows, MIN_GAP_PX, edgeWhiteRows)
    }

    fun profileFromWhiteRows(
        pageIndex: Int,
        height: Int,
        whiteRows: BooleanArray,
        minGapPx: Int = MIN_GAP_PX,
        edgeWhiteRows: BooleanArray = whiteRows,
    ): PageProfile {
        if (height <= 0 || whiteRows.isEmpty()) {
            return PageProfile(pageIndex, 0, 0, 0, emptyList())
        }
        var leading = 0
        while (leading < height && edgeWhiteRows[leading]) leading++
        if (leading >= height) {
            return PageProfile(pageIndex, height, height, height, emptyList())
        }
        var trailing = 0
        while (trailing < height && edgeWhiteRows[height - 1 - trailing]) trailing++
        val contentEnd = height - trailing

        // 严格白行（用于页边裁剪）与普通白行（用于内部间隔判断）在稀疏线稿行上可能不同：
        // 页边那一小段夹带线稿的白行必须作为内容保留，否则跨页缝合处会少几行、气泡会被压扁。
        var strictLeading = 0
        while (strictLeading < height && whiteRows[strictLeading]) strictLeading++
        var strictTrailing = 0
        while (strictTrailing < height && whiteRows[height - 1 - strictTrailing]) strictTrailing++
        val strictContentEnd = height - strictTrailing

        // 先找所有连续非白段，再把间隔 < minGapPx 的相邻段合并成同一个分镜。
        val runs = ArrayList<IntArray>()
        var y = leading
        while (y < contentEnd) {
            while (
                y < contentEnd &&
                whiteRows[y] &&
                y >= strictLeading &&
                y < strictContentEnd
            ) {
                y++
            }
            if (y >= contentEnd) break
            val start = y
            while (
                y < contentEnd &&
                (!whiteRows[y] || y < strictLeading || y >= strictContentEnd)
            ) {
                y++
            }
            runs += intArrayOf(start, y)
        }
        val segments = ArrayList<Segment>()
        var index = 0
        while (index < runs.size) {
            var start = runs[index][0]
            var end = runs[index][1]
            var next = index + 1
            while (next < runs.size && runs[next][0] - end < minGapPx) {
                end = runs[next][1]
                next++
            }
            if (end - start >= MIN_PANEL_PX) {
                segments += Segment(start.toFloat() / height, end.toFloat() / height)
            }
            index = next
        }
        return PageProfile(
            pageIndex = pageIndex,
            height = height,
            leadingWhiteRows = leading,
            trailingWhiteRows = trailing,
            segments = segments,
        )
    }

    /**
     * 把多页的 [PageProfile] 合并为连续逻辑分镜。
     * 页缝处累加「上一页页尾白 + 下一页页首白」，不足阈值就合并为同一个分镜。
     */
    fun detect(
        profiles: List<PageProfile>,
        minGapPx: Int = MIN_GAP_PX,
        chapterBreakBeforePages: Set<Int> = emptySet(),
    ): List<WebtoonPanel> {
        val ordered = profiles.sortedBy { it.pageIndex }
        val result = ArrayList<MutableList<WebtoonPanelSlice>>()
        var previousPanel: MutableList<WebtoonPanelSlice>? = null
        var previousTrailingWhite = Int.MAX_VALUE / 2
        var previousPageIndex = Int.MIN_VALUE

        for (profile in ordered) {
            if (profile.segments.isEmpty()) {
                // 全白/解码失败页：不生成空分镜，并断开跨页合并链。
                previousPanel = null
                previousTrailingWhite = profile.trailingWhiteRows
                previousPageIndex = profile.pageIndex
                continue
            }
            profile.segments.forEachIndexed { index, segment ->
                val slice = WebtoonPanelSlice(
                    pageIndex = profile.pageIndex,
                    top = segment.top,
                    bottom = segment.bottom,
                )
                val canMerge = index == 0 &&
                    previousPanel != null &&
                    previousPanel!!.size < MAX_CROSS_PAGE_SLICES &&
                    previousPageIndex == profile.pageIndex - 1 &&
                    profile.pageIndex !in chapterBreakBeforePages &&
                    previousTrailingWhite + profile.leadingWhiteRows < minGapPx * CROSS_PAGE_GAP_FACTOR
                if (canMerge) {
                    previousPanel!!.add(slice)
                } else {
                    val panel = mutableListOf(slice)
                    result += panel
                    previousPanel = panel
                }
            }
            previousTrailingWhite = profile.trailingWhiteRows
            previousPageIndex = profile.pageIndex
        }
        val profileByPage = ordered.associateBy { it.pageIndex }
        return result.map { raw -> padPanel(raw, profileByPage) }
    }

    /** 只在分镜整体最上/最下保留白色边缘；跨页拼接缝不插白边。 */
    private fun padPanel(
        raw: List<WebtoonPanelSlice>,
        profiles: Map<Int, PageProfile>,
    ): WebtoonPanel {
        val slices = raw.toMutableList()
        val first = slices.first()
        profiles[first.pageIndex]?.takeIf { it.height > 0 }?.let { profile ->
            val topPx = first.top * profile.height
            val pad = minOf(PANEL_PADDING_PX.toFloat(), topPx)
            slices[0] = first.copy(top = ((topPx - pad) / profile.height).coerceIn(0f, first.bottom))
        }
        val lastIndex = slices.lastIndex
        val last = slices[lastIndex]
        profiles[last.pageIndex]?.takeIf { it.height > 0 }?.let { profile ->
            val bottomPx = last.bottom * profile.height
            val room = profile.height - bottomPx
            val pad = minOf(PANEL_PADDING_PX.toFloat(), room.coerceAtLeast(0f))
            slices[lastIndex] = last.copy(
                bottom = ((bottomPx + pad) / profile.height).coerceIn(last.top, 1f),
            )
        }
        return WebtoonPanel(slices)
    }
}
