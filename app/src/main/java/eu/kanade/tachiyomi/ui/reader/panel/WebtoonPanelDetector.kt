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
 * 条漫间隔检测器。
 *
 * 条漫的分镜之间通常有一整段贯穿整行的空白间隔（白色或黑色背景都常见）。
 * 这里做纯行级判断：
 * - 一行中几乎全部像素接近白色，或几乎全部接近黑色 = 空白行；
 * - 连续足够长的空白行 = 分镜间隔；
 * - 每页先提取内容段落以及页首/页尾空白边，再跨页合并：
 *   上一页页尾空白 + 下一页页首空白 不足阈值 → 同一个分镜跨页；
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
    private const val BLACK_CHANNEL = 32
    private const val WHITE_ROW_RATIO = 0.995f
    /** 页边裁边用的更严格空白行阈值：几乎整行都必须是浅色或深色（允许少量压缩噪点），
     *  避免把夹带气泡/线稿稀疏像素的空白行误当页面留白裁掉。 */
    private const val EDGE_WHITE_CHANNEL = 220
    private const val EDGE_BLACK_CHANNEL = 44
    private const val EDGE_WHITE_ROW_RATIO = 0.995f
    /**
     * 整行颜色均匀度判定：与行均值的最大通道差在此范围内即视为该行接近底色。
     * 必须足够严格：平涂插画/地面纹理行色差很小，旧值 30 会把画面内部误当空白间隔切开分镜。
     */
    private const val ROW_BG_TOLERANCE = 14
    private const val EDGE_BG_TOLERANCE = 40
    /** 中性色背景（白/灰/黑）的色度容差。 */
    private const val NEUTRAL_ROW_CHROMA_TOLERANCE = 28
    /** 非中性纯色背景在整段空白里允许的颜色波动；必须很小，否则天空等缓慢渐变画面会被误判成空白间隔。 */
    private const val COLOR_STABLE_TOLERANCE = 8
    /** 面板水平边框：连续深色像素达到页面宽度的该比例即视为一条边框线。 */
    private const val BORDER_MIN_RUN_RATIO = 0.28f
    private const val BORDER_DARK_LUMA = 115
    /** 竖直边框线：足够长的连续深色竖线说明这一行处于带框文字/面板内部，不能再当空白行拆开。 */
    private const val VERTICAL_BORDER_LUMA = 150
    private const val VERTICAL_BORDER_MIN_PX = 24
    /** 只认细竖线：整片黑色底/黑色面板也会形成长竖列，必须按横向宽度排除。 */
    private const val VERTICAL_BORDER_MAX_WIDTH = 8
    /** 图片上下方的旁白/对白文字块与图片本体之间允许的最大空白（预览图像素）。 */
    private const val CAPTION_MAX_GAP_PX = 48
    /** 文字/气泡块本身的最大高度（预览图像素），避免把狭长的线稿分镜误判成文字。 */
    private const val CAPTION_MAX_HEIGHT_PX = 180
    private const val CAPTION_MAX_SATURATION_RATIO = 0.025f
    private const val CAPTION_MIN_BW_RATIO = 0.78f
    private const val CAPTION_MAX_GRAY_INK_RATIO = 0.22f
    /** 气泡封闭轮廓检测：轮廓深色阈值与内部区域约束。 */
    private const val BUBBLE_OUTLINE_LUMA = 125
    private const val BUBBLE_MIN_AREA_PX = 120
    private const val BUBBLE_MIN_AREA_RATIO = 0.02f
    private const val BUBBLE_MIN_WIDTH_PX = 24
    private const val BUBBLE_MIN_HEIGHT_PX = 14
    private const val BUBBLE_MAX_FILL_STDDEV = 42f

    data class Segment(
        val top: Float,
        val bottom: Float,
        /** 只包含文字/气泡等非画面内容、可并入相邻图片分镜的块。 */
        val textLike: Boolean = false,
    )

    data class PageProfile(
        val pageIndex: Int,
        val height: Int,
        val leadingWhiteRows: Int,
        val trailingWhiteRows: Int,
        val segments: List<Segment>,
        /**
         * Komiho (2027-01-01): 预览图逐行「空白行」标记（与检测同口径，PREVIEW_WIDTH 尺度）。
         * 用途：缝裁（拼缝白边裁剪）对 HARDWARE 位图读不了像素 —— 旧实现直接返回 false 导致
         * 超分页缝裁静默失效；改为把整页行按 y×height/bitmapHeight 映射到预览行查询此表。
         */
        val blankRows: BooleanArray = BooleanArray(0),
    )

    fun profileFromBitmap(pageIndex: Int, bitmap: Bitmap): PageProfile {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return PageProfile(pageIndex, 0, 0, 0, emptyList())
        }
        val row = IntArray(width)
        val uniformRows = BooleanArray(height)
        val edgeUniformRows = BooleanArray(height)
        val meanRowsR = IntArray(height)
        val meanRowsG = IntArray(height)
        val meanRowsB = IntArray(height)
        val horizontalBorderRows = BooleanArray(height)
        val maxDarkRunRows = IntArray(height)
        val rowLuma = FloatArray(height)
        val columnRunStart = IntArray(width) { -1 }
        val columnRunLength = IntArray(width)
        val verticalFrameDiff = IntArray(height + 1)
        val lumaRow = IntArray(width)
        val verticalLineMask = BooleanArray(width)
        val borderMinRun = (width * BORDER_MIN_RUN_RATIO).toInt().coerceAtLeast(1)
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var opaque = 0
            for (pixel in row) {
                val a = (pixel ushr 24) and 0xFF
                if (a < 128) continue
                sumR += (pixel shr 16) and 0xFF
                sumG += (pixel shr 8) and 0xFF
                sumB += pixel and 0xFF
                opaque++
            }
            val meanR = if (opaque > 0) (sumR / opaque).toInt() else 0
            val meanG = if (opaque > 0) (sumG / opaque).toInt() else 0
            val meanB = if (opaque > 0) (sumB / opaque).toInt() else 0
            meanRowsR[y] = meanR
            meanRowsG[y] = meanG
            meanRowsB[y] = meanB
            rowLuma[y] = (meanR * 299 + meanG * 587 + meanB * 114) / 1000f
            var blank = 0
            var edgeBlank = 0
            var darkRun = 0
            var maxDarkRun = 0
            for (x in 0 until width) {
                val pixel = row[x]
                val a = (pixel ushr 24) and 0xFF
                if (a < 128) {
                    blank++
                    edgeBlank++
                    darkRun = 0
                    lumaRow[x] = 255
                    continue
                }
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val colorDiff = maxOf(
                    kotlin.math.abs(r - meanR),
                    kotlin.math.abs(g - meanG),
                    kotlin.math.abs(b - meanB),
                )
                if (colorDiff <= ROW_BG_TOLERANCE) blank++
                if (colorDiff <= EDGE_BG_TOLERANCE) edgeBlank++
                val luma = (r * 299 + g * 587 + b * 114) / 1000
                lumaRow[x] = luma
                if (luma < BORDER_DARK_LUMA) {
                    darkRun++
                    if (darkRun > maxDarkRun) maxDarkRun = darkRun
                } else {
                    darkRun = 0
                }
            }
            // 仅把横向很窄的深色列当作竖直边框线候选，整片黑底/黑色面板不会误判。
            verticalLineMask.fill(false)
            var column = 0
            while (column < width) {
                if (lumaRow[column] >= VERTICAL_BORDER_LUMA) {
                    column++
                    continue
                }
                val runStart = column
                while (column < width && lumaRow[column] < VERTICAL_BORDER_LUMA) column++
                if (column - runStart <= VERTICAL_BORDER_MAX_WIDTH) {
                    for (i in runStart until column) verticalLineMask[i] = true
                }
            }
            for (x in 0 until width) {
                if (verticalLineMask[x]) {
                    if (columnRunLength[x] == 0) columnRunStart[x] = y
                    columnRunLength[x]++
                } else if (columnRunLength[x] > 0) {
                    if (columnRunLength[x] >= VERTICAL_BORDER_MIN_PX) {
                        verticalFrameDiff[columnRunStart[x]]++
                        verticalFrameDiff[y]--
                    }
                    columnRunLength[x] = 0
                }
            }
            uniformRows[y] = blank.toFloat() / width >= WHITE_ROW_RATIO
            edgeUniformRows[y] = edgeBlank.toFloat() / width >= EDGE_WHITE_ROW_RATIO
            maxDarkRunRows[y] = maxDarkRun
        }
        for (x in 0 until width) {
            if (columnRunLength[x] >= VERTICAL_BORDER_MIN_PX) {
                verticalFrameDiff[columnRunStart[x]]++
                verticalFrameDiff[height]--
            }
        }
        val verticalFrameRows = BooleanArray(height)
        var frameDepth = 0
        for (y in 0 until height) {
            frameDepth += verticalFrameDiff[y]
            verticalFrameRows[y] = frameDepth > 0
        }
        val blankRows = BooleanArray(height)
        val edgeBlankRows = BooleanArray(height)
        for (y in 0 until height) {
            val neutral = maxOf(meanRowsR[y], meanRowsG[y], meanRowsB[y]) -
                minOf(meanRowsR[y], meanRowsG[y], meanRowsB[y]) <= NEUTRAL_ROW_CHROMA_TOLERANCE
            if (neutral) {
                // 只有接近纯白/纯黑的中性底色直接算空白；中灰底交给下面整段纯色稳定性判断，
                // 避免灰阶渐变画面被逐行判成空白而切碎分镜。
                val extremeNeutral = minOf(meanRowsR[y], meanRowsG[y], meanRowsB[y]) >= EDGE_WHITE_CHANNEL ||
                    maxOf(meanRowsR[y], meanRowsG[y], meanRowsB[y]) <= EDGE_BLACK_CHANNEL
                if (extremeNeutral) {
                    if (uniformRows[y]) blankRows[y] = true
                    if (edgeUniformRows[y]) edgeBlankRows[y] = true
                }
            }
        }
        // 中灰/彩色纯色底：只有整段颜色稳定不变才当成背景；变色渐变/纹理画面不是空白。
        var scanY = 0
        while (scanY < height) {
            val chromaStart = maxOf(meanRowsR[scanY], meanRowsG[scanY], meanRowsB[scanY]) -
                minOf(meanRowsR[scanY], meanRowsG[scanY], meanRowsB[scanY])
            val extremeNeutralStart = chromaStart <= NEUTRAL_ROW_CHROMA_TOLERANCE && (
                minOf(meanRowsR[scanY], meanRowsG[scanY], meanRowsB[scanY]) >= EDGE_WHITE_CHANNEL ||
                    maxOf(meanRowsR[scanY], meanRowsG[scanY], meanRowsB[scanY]) <= EDGE_BLACK_CHANNEL
                )
            if (!uniformRows[scanY] || extremeNeutralStart) {
                scanY++
                continue
            }
            var end = scanY
            var minR = Int.MAX_VALUE
            var maxR = Int.MIN_VALUE
            var minG = Int.MAX_VALUE
            var maxG = Int.MIN_VALUE
            var minB = Int.MAX_VALUE
            var maxB = Int.MIN_VALUE
            while (end < height && uniformRows[end]) {
                val chroma = maxOf(meanRowsR[end], meanRowsG[end], meanRowsB[end]) -
                    minOf(meanRowsR[end], meanRowsG[end], meanRowsB[end])
                val extremeNeutral = chroma <= NEUTRAL_ROW_CHROMA_TOLERANCE && (
                    minOf(meanRowsR[end], meanRowsG[end], meanRowsB[end]) >= EDGE_WHITE_CHANNEL ||
                        maxOf(meanRowsR[end], meanRowsG[end], meanRowsB[end]) <= EDGE_BLACK_CHANNEL
                    )
                if (extremeNeutral) break
                minR = minOf(minR, meanRowsR[end]); maxR = maxOf(maxR, meanRowsR[end])
                minG = minOf(minG, meanRowsG[end]); maxG = maxOf(maxG, meanRowsG[end])
                minB = minOf(minB, meanRowsB[end]); maxB = maxOf(maxB, meanRowsB[end])
                end++
            }
            if (end > scanY &&
                maxR - minR <= COLOR_STABLE_TOLERANCE &&
                maxG - minG <= COLOR_STABLE_TOLERANCE &&
                maxB - minB <= COLOR_STABLE_TOLERANCE
            ) {
                for (i in scanY until end) {
                    blankRows[i] = true
                    if (edgeUniformRows[i]) edgeBlankRows[i] = true
                }
            }
            scanY = if (end > scanY) end else scanY + 1
        }
        // 页首/页尾的整行均匀中性渐变（白→黑页边）才按页边留白裁掉；
        // 彩色渐变画面（如天空）不是页边留白，避免被裁掉或影响跨页合并。
        for (y in 0 until height) {
            val chroma = maxOf(meanRowsR[y], meanRowsG[y], meanRowsB[y]) -
                minOf(meanRowsR[y], meanRowsG[y], meanRowsB[y])
            if (uniformRows[y] && chroma <= NEUTRAL_ROW_CHROMA_TOLERANCE) {
                edgeBlankRows[y] = true
            }
        }
        // 带竖直边框的框内行（文字框/对话框/面板内部）不能被当成空白间隔切开，
        // 否则大字留白会把框内文字切碎并丢掉上下框线。
        for (y in 0 until height) {
            if (verticalFrameRows[y]) {
                blankRows[y] = false
                edgeBlankRows[y] = false
            }
        }
        for (y in 0 until height) {
            if (maxDarkRunRows[y] < borderMinRun) continue
            val luma = rowLuma[y]
            val brighterAbove = y >= 3 && rowLuma[y - 3] - luma >= 35f
            val brighterBelow = y + 3 < height && rowLuma[y + 3] - luma >= 35f
            // 画框线是细的深色直线，附近应有明显更亮的背景/画面；整片黑底不算边框。
            horizontalBorderRows[y] = brighterAbove || brighterBelow
        }
        return profileFromWhiteRows(
            pageIndex,
            height,
            blankRows,
            MIN_GAP_PX,
            edgeBlankRows,
            horizontalBorderRows,
        ).withCaptionMerged(bitmap, row, width, height, horizontalBorderRows, blankRows)
    }

    /**
     * 识别紧贴图片上下方的纯文字块（旁白/独白常排在图片框外的白边里），
     * 把「文字 - 图片 - 文字」合并回同一个分镜，避免切成多个只有文字或只有画面的分镜。
     */
    private fun PageProfile.withCaptionMerged(
        bitmap: Bitmap,
        row: IntArray,
        width: Int,
        height: Int,
        horizontalBorderRows: BooleanArray,
        blankRows: BooleanArray,
    ): PageProfile {
        if (segments.isEmpty()) return this
        // 各段的像素范围，用来避免把文字块扩展到相邻分镜的边框上。
        val bounds = segments.map { segment ->
            val top = (segment.top * height).toInt().coerceIn(0, height - 1)
            val bottom = (segment.bottom * height).toInt().coerceIn(top + 1, height)
            intArrayOf(top, bottom)
        }
        val classified = ArrayList<Segment>(segments.size)
        for ((index, segment) in segments.withIndex()) {
            val textLike = isTextLikeSegment(bitmap, row, width, height, segment, horizontalBorderRows)
            // 旁白/对话框常带矩形边框，且文字与框线之间隔着一圈留白；
            // 细横框线可能被当成过短的碎片丢掉，导致切出来的分镜把文字框/气泡线切掉。
            // 向上下寻找附近不属于其他分镜的孤立水平边框线并把它们收回本段。
            var topPx = bounds[index][0]
            var bottomPx = bounds[index][1]
            var y = topPx - 1
            var scanned = 0
            while (y >= 0 && scanned <= CAPTION_MAX_GAP_PX) {
                if (isInsideOtherSegment(y, bounds, index)) break
                // 已经贴到上一段分镜边界，再往上就是别的分镜：不能把它的底边/框线收进来，
                // 否则会跨过空白间隔吞进上一格的内容。
                if (isInsideOtherSegment(y - 1, bounds, index)) break
                if (horizontalBorderRows[y] && !blankRows[y]) {
                    while (
                        y > 0 &&
                        horizontalBorderRows[y - 1] &&
                        !blankRows[y - 1] &&
                        !isInsideOtherSegment(y - 1, bounds, index)
                    ) {
                        y--
                    }
                    topPx = y
                    break
                }
                y--
                scanned++
            }
            y = bottomPx
            scanned = 0
            while (y < height && scanned <= CAPTION_MAX_GAP_PX) {
                if (isInsideOtherSegment(y, bounds, index)) break
                if (isInsideOtherSegment(y + 1, bounds, index)) break
                if (horizontalBorderRows[y] && !blankRows[y]) {
                    while (
                        y < height &&
                        horizontalBorderRows[y] &&
                        !blankRows[y] &&
                        !isInsideOtherSegment(y, bounds, index)
                    ) {
                        y++
                    }
                    bottomPx = y
                    break
                }
                y++
                scanned++
            }
            classified += segment.copy(
                top = topPx.toFloat() / height,
                bottom = bottomPx.toFloat() / height,
                textLike = textLike,
            )
        }
        val merged = ArrayList<Segment>(classified.size)
        for (segment in classified) merged += segment

        val maxGap = CAPTION_MAX_GAP_PX.toFloat() / height
        // 先合并「文字在上、图片在下」
        var i = 0
        while (i < merged.size - 1) {
            val current = merged[i]
            val next = merged[i + 1]
            if (current.textLike && !next.textLike && next.top - current.bottom <= maxGap) {
                merged[i] = Segment(current.top, next.bottom, textLike = false)
                merged.removeAt(i + 1)
            } else {
                i++
            }
        }
        // 再合并「图片在上、文字在下」
        i = 0
        while (i < merged.size - 1) {
            val current = merged[i]
            val next = merged[i + 1]
            if (!current.textLike && next.textLike && next.top - current.bottom <= maxGap) {
                merged[i] = Segment(current.top, next.bottom, textLike = false)
                merged.removeAt(i + 1)
            } else {
                i++
            }
        }
        return copy(segments = merged)
    }

    private fun isInsideOtherSegment(
        y: Int,
        bounds: List<IntArray>,
        excludeIndex: Int,
    ): Boolean {
        for (i in bounds.indices) {
            if (i == excludeIndex) continue
            if (y >= bounds[i][0] && y < bounds[i][1]) return true
        }
        return false
    }

    private fun isTextLikeSegment(
        bitmap: Bitmap,
        row: IntArray,
        width: Int,
        height: Int,
        segment: Segment,
        horizontalBorderRows: BooleanArray,
    ): Boolean {
        val top = (segment.top * height).toInt().coerceIn(0, height - 1)
        val bottom = (segment.bottom * height).toInt().coerceIn(top + 1, height)
        if (bottom - top > CAPTION_MAX_HEIGHT_PX) return false
        var total = 0
        var saturated = 0
        var bw = 0
        var grayInk = 0
        for (y in top until bottom) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            for (pixel in row) {
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val maxChannel = maxOf(r, g, b)
                val minChannel = minOf(r, g, b)
                if (maxChannel - minChannel > 25) {
                    saturated++
                }
                if ((r >= WHITE_CHANNEL && g >= WHITE_CHANNEL && b >= WHITE_CHANNEL) ||
                    (r <= BLACK_CHANNEL && g <= BLACK_CHANNEL && b <= BLACK_CHANNEL)
                ) {
                    bw++
                } else if (maxChannel < 100 || minChannel > 180) {
                    grayInk++
                }
            }
            total += width
        }
        if (total <= 0) return false
        val textStatsMatch = saturated.toFloat() / total <= CAPTION_MAX_SATURATION_RATIO &&
            bw.toFloat() / total >= CAPTION_MIN_BW_RATIO &&
            grayInk.toFloat() / total <= CAPTION_MAX_GRAY_INK_RATIO
        // 有整宽水平边框线的块通常是被画框包住的画面，不按旁白文字合并。
        val hasHorizontalFrame = (top until bottom).any { horizontalBorderRows[it] }
        if (hasHorizontalFrame) return false
        if (textStatsMatch) return true
        // 彩色对话框：文字统计会被气泡底色拉高饱和度，改用封闭轮廓 + 内部填充区域判定。
        return hasBubbleEnclosure(bitmap, width, top, bottom)
    }

    /**
     * 气泡检测：气泡描边/深色背景视为“墙”，从块边界向内泛洪后，
     * 剩余未连通的浅色/彩色区域就是被封闭的气泡内部；要求面积和颜色均匀度达到气泡标准，
     * 避免把字母封闭孔洞或画面中的小块空白误判为气泡。
     */
    private fun hasBubbleEnclosure(
        bitmap: Bitmap,
        width: Int,
        top: Int,
        bottom: Int,
    ): Boolean {
        val h = bottom - top
        if (h <= 0) return false
        val total = width * h
        val pixels = IntArray(total)
        bitmap.getPixels(pixels, 0, width, 0, top, width, h)
        val barrier = BooleanArray(total)
        for (i in 0 until total) {
            val pixel = pixels[i]
            val a = (pixel ushr 24) and 0xFF
            if (a < 128) {
                barrier[i] = true
                continue
            }
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val luma = (r * 299 + g * 587 + b * 114) / 1000
            barrier[i] = luma < BUBBLE_OUTLINE_LUMA
        }
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        fun enqueue(index: Int) {
            if (!barrier[index] && !visited[index]) {
                visited[index] = true
                queue[tail++] = index
            }
        }
        // 从块的四条边界向内泛洪，标记所有与外部相通的非轮廓像素。
        for (x in 0 until width) {
            enqueue(x)
            enqueue((h - 1) * width + x)
        }
        for (y in 1 until h - 1) {
            enqueue(y * width)
            enqueue(y * width + width - 1)
        }
        while (head < tail) {
            val idx = queue[head++]
            val x = idx % width
            val y = idx / width
            if (x > 0) enqueue(idx - 1)
            if (x < width - 1) enqueue(idx + 1)
            if (y > 0) enqueue(idx - width)
            if (y < h - 1) enqueue(idx + width)
        }
        val minArea = maxOf(BUBBLE_MIN_AREA_PX, (total * BUBBLE_MIN_AREA_RATIO).toInt())
        for (start in 0 until total) {
            if (barrier[start] || visited[start]) continue
            head = 0
            tail = 0
            visited[start] = true
            queue[tail++] = start
            var area = 0
            var minX = width
            var maxX = -1
            var minY = h
            var maxY = -1
            var sumL = 0.0
            var sumSqL = 0.0
            while (head < tail) {
                val idx = queue[head++]
                area++
                val x = idx % width
                val y = idx / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                val pixel = pixels[idx]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val luma = (r * 299 + g * 587 + b * 114) / 1000.0
                sumL += luma
                sumSqL += luma * luma
                val cx = x
                val cy = y
                if (cx > 0) {
                    val n = idx - 1
                    if (!barrier[n] && !visited[n]) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cx < width - 1) {
                    val n = idx + 1
                    if (!barrier[n] && !visited[n]) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy > 0) {
                    val n = idx - width
                    if (!barrier[n] && !visited[n]) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (cy < h - 1) {
                    val n = idx + width
                    if (!barrier[n] && !visited[n]) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
            }
            if (area < minArea) continue
            val boxWidth = maxX - minX + 1
            val boxHeight = maxY - minY + 1
            if (boxWidth < BUBBLE_MIN_WIDTH_PX || boxHeight < BUBBLE_MIN_HEIGHT_PX) continue
            val mean = sumL / area
            val variance = (sumSqL / area - mean * mean).coerceAtLeast(0.0)
            if (kotlin.math.sqrt(variance) <= BUBBLE_MAX_FILL_STDDEV.toDouble()) {
                return true
            }
        }
        return false
    }

    fun profileFromWhiteRows(
        pageIndex: Int,
        height: Int,
        whiteRows: BooleanArray,
        minGapPx: Int = MIN_GAP_PX,
        edgeWhiteRows: BooleanArray = whiteRows,
        horizontalBorderRows: BooleanArray? = null,
    ): PageProfile {
        if (height <= 0 || whiteRows.isEmpty()) {
            return PageProfile(pageIndex, 0, 0, 0, emptyList())
        }
        var leading = 0
        while (leading < height && edgeWhiteRows[leading]) leading++
        if (leading >= height) {
            return PageProfile(
                pageIndex, height, height, height, emptyList(),
                whiteRows.copyOf(),
            )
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
            while (next < runs.size) {
                val gap = runs[next][0] - end
                if (gap >= minGapPx) break
                // 间隙很短但两侧贴着的都是水平画框线：这是两个相邻画框而不是同一分镜内部留白。
                if (gap > 0 && horizontalBorderRows != null &&
                    end - 1 >= 0 && horizontalBorderRows[end - 1] &&
                    horizontalBorderRows[runs[next][0]]
                ) {
                    break
                }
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
            blankRows = whiteRows.copyOf(),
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
