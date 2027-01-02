package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Build
import eu.kanade.domain.ui.UiPreferences
import kotlinx.coroutines.Dispatchers
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanel
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelDetector
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelImageLoader
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelRenderSlice
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.withIOContext

// Komiho (2027-01-02): P3 拆分第四步 —— 「分镜 profile 检测 / 切片渲染 / 页就绪」从
// WebtoonViewer.kt 接出为扩展函数（只搬不改逻辑）。主文件已放宽所需成员为 internal。

internal fun WebtoonViewer.panelCropBorders(): Boolean =
        (config.imageCropBorders && isContinuous) || (config.continuousCropBorders && !isContinuous)

internal fun WebtoonViewer.panelCropAggressive(): Boolean =
        config.imageCropBordersAggressive && panelCropBorders()
internal suspend fun WebtoonViewer.loadPanelProfiles(
        from: Int,
        to: Int,
        cached: Map<Int, WebtoonPanelDetector.PageProfile>,
    ): Map<Int, WebtoonPanelDetector.PageProfile> {
        val result = HashMap<Int, WebtoonPanelDetector.PageProfile>()
        val crop = panelCropBorders()
        val aggressive = panelCropAggressive()
        for (index in from..to) {
            cached[index]?.let {
                result[index] = it
                continue
            }
            val page = panelPages.getOrNull(index) ?: continue
            // Komiho (2027-01-01): P1#6 解码复用 —— 分镜位图缓存里已有该页的软件位图
            // （原图槽/未超分的增强图）时，直接缩成 360 宽预览做检测，省掉 readBytes +
            // 预览解码。HARDWARE 位图读不了像素；位图本身已是 360 宽时 createScaledBitmap
            // 会返回同一对象（不能回收），这两种情况都回退原预览路径。
            val reusedPreview = synchronized(panelBitmapLock) {
                val cand = panelRawCache[index] ?: panelEnhancedCache[index]
                if (cand != null && !cand.isRecycled &&
                    cand.config != Bitmap.Config.HARDWARE &&
                    cand.width != WebtoonPanelDetector.PREVIEW_WIDTH
                ) {
                    runCatching { WebtoonPanelImageLoader.scalePreview(cand) }.getOrNull()
                } else {
                    null
                }
            }
            if (reusedPreview != null) {
                try {
                    result[index] = WebtoonPanelDetector.profileFromBitmap(index, reusedPreview)
                } finally {
                    runCatching { reusedPreview.recycle() }
                }
                continue
            }
            // 分镜检测固定从原图解小预览：不受 NPU/增强像素影响，保证跨页白行判定稳定。
            if (!ensurePageReady(page)) continue
            val preview = WebtoonPanelImageLoader.loadPreview(page, crop, aggressive) ?: continue
            try {
                result[index] = WebtoonPanelDetector.profileFromBitmap(index, preview)
            } finally {
                runCatching { preview.recycle() }
            }
        }
        return result
    }

internal suspend fun WebtoonViewer.ensurePageReady(page: ReaderPage): Boolean {
        if (page.status == Page.State.Ready && page.stream != null) return true
        val loader = page.chapter.pageLoader ?: return false
        val loadJob = scope.launch(Dispatchers.IO) {
            runCatching { loader.loadPage(page) }
        }
        return try {
            val result = withTimeoutOrNull(PANEL_PAGE_LOAD_TIMEOUT_MS) {
                page.statusFlow.first { state ->
                    (state == Page.State.Ready && page.stream != null) || state is Page.State.Error
                }
            }
            result == Page.State.Ready && page.stream != null
        } finally {
            loadJob.cancel()
        }
    }

internal suspend fun WebtoonViewer.loadPanelRenderSlices(
        panel: WebtoonPanel,
        cropBorders: Boolean,
        cropAggressive: Boolean,
        pageWidth: Int,
    ): List<WebtoonPanelRenderSlice> {
        val pages = panel.slices.map { it.pageIndex }.distinct()
        // 全分镜同档：全部超分才用超分图，否则统一原图，保证跨页拼接缝两侧画质一致。
        // Komiho (2027-01-02): chunk 页由 buildPanelRenderSlices 直接从块裁剪，不参与整页同档判定。
        val bitmapPages = pages.filter { !panelChunkCache.containsKey(it) }
        val useEnhanced = synchronized(panelBitmapLock) {
            panelBitmapCacheOpen && bitmapPages.all { panelEnhancedCache[it]?.isRecycled == false }
        }
        val bitmaps = HashMap<Int, Bitmap?>()
        for (slice in panel.slices) {
            if (slice.pageIndex in bitmaps) continue
            // Komiho (2027-01-02): P3 —— chunk 页由 buildPanelRenderSlices 直接从块裁剪，不解码。
            if (panelChunkCache.containsKey(slice.pageIndex)) continue
            val cached = synchronized(panelBitmapLock) {
                if (!panelBitmapCacheOpen) null
                else if (useEnhanced) {
                    panelEnhancedCache[slice.pageIndex]?.takeIf { !it.isRecycled }
                } else {
                    panelRawCache[slice.pageIndex]?.takeIf { !it.isRecycled }
                }
            }
            if (cached != null) {
                bitmaps[slice.pageIndex] = cached
                continue
            }
            // 缓存未命中才解全分辨率原图，超分交给后台队列逐页升级
            val page = panelPages.getOrNull(slice.pageIndex)
            if (page == null) {
                bitmaps[slice.pageIndex] = null
                continue
            }
            if (!ensurePageReady(page)) {
                bitmaps[slice.pageIndex] = null
                continue
            }
            val raw = WebtoonPanelImageLoader.loadDisplayPage(page, cropBorders, cropAggressive, pageWidth)
            bitmaps[slice.pageIndex] = raw?.let { storePanelBitmap(panelRawCache, slice.pageIndex, it) }
        }
        currentCoroutineContext().ensureActive()
        return buildPanelRenderSlices(panel, bitmaps)
    }

internal fun WebtoonViewer.buildPanelRenderSlices(
        panel: WebtoonPanel,
        bitmaps: Map<Int, Bitmap?>,
    ): List<WebtoonPanelRenderSlice> {
        val result = ArrayList<WebtoonPanelRenderSlice>()
        var renderedSlices = 0
        val lastIndex = panel.slices.lastIndex
        for ((index, slice) in panel.slices.withIndex()) {
            // Komiho (2027-01-02): P3 —— 块页直接引用 HARDWARE 块本身作为渲染切片（不拷贝、
            // 不拼合、零额外位图分配）：整页高的超大切片在 2x 宽度下会生成上百 MB 的 ARGB 位图，
            // 硬件画布直接拒绝绘制（Canvas: trying to draw too large bitmap），且拷贝本身也卡顿。
            val chunkStrip = panelChunkCache[slice.pageIndex]
            if (chunkStrip != null) {
                val chunks = chunkStrip.chunks
                val rows2x = chunkStrip.chunkRows2x
                val totalH = chunkStrip.totalRows2x
                val fullW = chunks.firstOrNull()?.width ?: 0
                if (fullW > 0 && totalH > 0) {
                    val l = (slice.left * fullW).toInt().coerceIn(0, fullW - 1)
                    val r = (slice.right * fullW).toInt().coerceIn(l + 1, fullW)
                    var t = (slice.top * totalH).toInt().coerceIn(0, totalH - 1)
                    var b = (slice.bottom * totalH).toInt().coerceIn(t + 1, totalH)
                    // Komiho (2027-01-02): 跨页拼缝裁行 —— 块是 HARDWARE 读不了像素，按检测
                    // 阶段预览行标记（profile.blankRows）沿缝向内裁近白行（与 isSeamBlankRow
                    // 的 HARDWARE 回退同口径，坐标按 2x 页高 totalH 映射）。
                    if (lastIndex > 0) {
                        val profile = panelProfiles[slice.pageIndex]
                        if (profile != null && profile.height > 0 && profile.blankRows.isNotEmpty()) {
                            val maxTrim = ((fullW * PANEL_SEAM_TRIM_MAX_PREVIEW_ROWS) /
                                WebtoonPanelDetector.PREVIEW_WIDTH).toInt().coerceAtLeast(1)
                            val isBlankAt = { y: Int ->
                                val py = ((y.toLong() * profile.height) / totalH).toInt()
                                    .coerceIn(0, profile.blankRows.size - 1)
                                profile.blankRows[py]
                            }
                            if (index > 0) {
                                var trimmed = 0
                                while (t < b - 1 && trimmed < maxTrim && isBlankAt(t)) {
                                    t++
                                    trimmed++
                                }
                            }
                            if (index < lastIndex) {
                                var trimmed = 0
                                while (b > t + 1 && trimmed < maxTrim && isBlankAt(b - 1)) {
                                    b--
                                    trimmed++
                                }
                            }
                        }
                    }
                    // 按块拆成相邻渲染切片：overlay 逐片按 srcRect 宽度缩放并纵向累加，等价于
                    // 一条连续的分镜切片，但每片都直接引用 46MB 级的 HARDWARE 块，零拷贝。
                    var emitted = false
                    var cTop = 0
                    for (ci in chunks.indices) {
                        val c = chunks[ci]
                        val cr = rows2x.getOrElse(ci) { c.height }
                        val cEnd = cTop + cr
                        val segS = maxOf(t, cTop)
                        val segE = minOf(b, cEnd)
                        if (segE > segS && !c.isRecycled) {
                            result += WebtoonPanelRenderSlice(
                                bitmap = c,
                                src = android.graphics.RectF(
                                    l.toFloat(),
                                    (segS - cTop).toFloat(),
                                    r.toFloat(),
                                    (segE - cTop).toFloat(),
                                ),
                                owned = false,
                            )
                            emitted = true
                        }
                        cTop = cEnd
                    }
                    if (emitted) renderedSlices++
                }
                continue
            }
            val bitmap = bitmaps[slice.pageIndex] ?: continue
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) continue
            val left = (slice.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val right = (slice.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
            var top = (slice.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            var bottom = (slice.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
            if (lastIndex > 0) {
                // 跨页拼接缝：检测用的是缩略图，边界可能残留半行到几行白边/浅灰页面边，
                // 在整页位图上沿缝向内裁掉这些近白行，避免原图或超分下出现明显拼缝。
                val maxTrim = ((bitmap.width * PANEL_SEAM_TRIM_MAX_PREVIEW_ROWS) /
                    WebtoonPanelDetector.PREVIEW_WIDTH).toInt().coerceAtLeast(1)
                val pixels = IntArray(bitmap.width)
                // Komiho (2027-01-01): HARDWARE 位图读不了像素 —— 用检测阶段预览行标记回退（P1#6）。
                val profile = panelProfiles[slice.pageIndex]
                if (index > 0) {
                    var trimmed = 0
                    while (top < bottom - 1 && trimmed < maxTrim &&
                        isSeamBlankRow(bitmap, profile, top, left, right, pixels)
                    ) {
                        top++
                        trimmed++
                    }
                }
                if (index < lastIndex) {
                    var trimmed = 0
                    while (bottom > top + 1 && trimmed < maxTrim &&
                        isSeamBlankRow(bitmap, profile, bottom - 1, left, right, pixels)
                    ) {
                        bottom--
                        trimmed++
                    }
                }
            }
            val src = android.graphics.RectF(
                left.toFloat(),
                top.toFloat(),
                right.toFloat(),
                bottom.toFloat(),
            )
            if (src.width() > 0f && src.height() > 0f) {
                result += WebtoonPanelRenderSlice(
                    bitmap = bitmap,
                    src = src,
                    owned = false,
                )
                renderedSlices++
            }
        }
        // 跨页分镜必须所有切片齐全才能显示，缺页时宁可等齐也不要只显示其中一页的残片。
        if (renderedSlices != panel.slices.size) return emptyList()
        return result
    }

    /**
     * Komiho (2027-01-01): 缝裁行判定（P1#6 缝裁软件化）：
     *  - 软件位图：保持原像素精判 [isSeamWhiteRow]；
     *  - HARDWARE 位图（超分增强产物）：读不了像素，旧实现 [isSeamWhiteRow] 直接返回 false
     *    导致超分页拼缝白边静默保留。改用检测阶段的预览行空白标记（[PageProfile.blankRows]），
     *    把整页行 y 按比例映射到预览行（y*profile.height/bitmap.height）。
     */
internal fun WebtoonViewer.isSeamBlankRow(
        bitmap: Bitmap,
        profile: WebtoonPanelDetector.PageProfile?,
        y: Int,
        left: Int,
        right: Int,
        pixels: IntArray,
    ): Boolean {
        if (bitmap.config != Bitmap.Config.HARDWARE) {
            return isSeamWhiteRow(bitmap, y, left, right, pixels)
        }
        if (profile == null || profile.height <= 0 || profile.blankRows.isEmpty()) return false
        if (bitmap.height <= 0) return false
        val py = ((y.toLong() * profile.height) / bitmap.height).toInt()
            .coerceIn(0, profile.blankRows.size - 1)
        return profile.blankRows[py]
    }

internal fun WebtoonViewer.isSeamWhiteRow(
        bitmap: Bitmap,
        y: Int,
        left: Int,
        right: Int,
        pixels: IntArray,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            return false
        }
        val width = right - left
        if (width <= 0 || y < 0 || y >= bitmap.height) return false
        bitmap.getPixels(pixels, 0, width, left, y, width, 1)
        var blank = 0
        for (i in 0 until width) {
            val pixel = pixels[i]
            val a = (pixel ushr 24) and 0xFF
            if (a < 128) {
                blank++
                continue
            }
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val isWhite = r >= PANEL_SEAM_WHITE_CHANNEL &&
                g >= PANEL_SEAM_WHITE_CHANNEL &&
                b >= PANEL_SEAM_WHITE_CHANNEL
            val isBlack = r <= PANEL_SEAM_BLACK_CHANNEL &&
                g <= PANEL_SEAM_BLACK_CHANNEL &&
                b <= PANEL_SEAM_BLACK_CHANNEL
            if (isWhite || isBlack) {
                blank++
            }
        }
        return blank.toFloat() / width >= PANEL_SEAM_WHITE_RATIO
    }

internal fun WebtoonViewer.buildPanelRenderFromCache(panel: WebtoonPanel): List<WebtoonPanelRenderSlice>? {
        val pages = panel.slices.map { it.pageIndex }.distinct()
        if (pages.isEmpty()) return null
        // Komiho (2027-01-02): 含块页的分镜切片要拷贝 HARDWARE 块，不能留在主线程同步做 ——
        // 交给 loadPanelRenderSlices 在 IO 线程构建（切格/刷新走异步分支）。
        if (pages.any { panelChunkCache.containsKey(it) }) return null
        val bitmaps = HashMap<Int, Bitmap?>()
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return null
            val crossPage = panel.slices.size > 1
            val allEnhanced = pages.all { panelEnhancedCache[it]?.isRecycled == false }
            // 跨页拼接分镜必须整组同档（全原图或全超分），避免页缝两侧画质不一致；
            // 单页分镜则逐页优先用超分图，部分页超分也能立即显示。
            val useEnhanced = !crossPage || allEnhanced
            for (pageIndex in pages) {
                val bitmap = if (useEnhanced) {
                    panelEnhancedCache[pageIndex]?.takeIf { !it.isRecycled }
                        ?: if (crossPage) null else panelRawCache[pageIndex]?.takeIf { !it.isRecycled }
                } else {
                    panelRawCache[pageIndex]?.takeIf { !it.isRecycled }
                }
                if (bitmap != null) bitmaps[pageIndex] = bitmap
            }
        }
        if (pages.any { it !in bitmaps }) return null
        return buildPanelRenderSlices(panel, bitmaps).takeIf { it.isNotEmpty() }
    }

internal fun WebtoonViewer.shouldUseCoilEnhance(page: ReaderPage, cropAggressive: Boolean): Boolean {
        val einkGrayOn = Injekt.get<UiPreferences>().isEinkGrayscaleActive
        val gammaNeedsDecode = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            readerPreferences.gammaValueOrNull() != null
        val enhanced = readerPreferences.enhancementMode.get() != 0 && !page.skipEnhance
        return enhanced || einkGrayOn || cropAggressive || gammaNeedsDecode
    }

