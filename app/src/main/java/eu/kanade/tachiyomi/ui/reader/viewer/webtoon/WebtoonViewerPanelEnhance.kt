package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.content.res.Resources
import android.graphics.Bitmap
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.SuccessResult
import eu.kanade.tachiyomi.data.coil.ChunkStripSlot
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanel
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelDetector
import eu.kanade.tachiyomi.ui.reader.viewer.isStandardImageStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import logcat.LogPriority
import okio.Buffer
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat

/**
 * Komiho (2027-01-02): P3 拆分第三步 —— 「分镜增强 worker / 补算解码 / 状态角标」从
 * WebtoonViewer.kt 接出为扩展函数（只搬不改逻辑）。被搬出的成员在 WebtoonViewer 中
 * 已放宽为 internal；位图缓存/handoff 存储见 WebtoonViewerPanelCache.kt。
 */

internal suspend fun WebtoonViewer.decodePanelEnhancedPage(
    page: ReaderPage,
    pageIndex: Int,
    cropBorders: Boolean,
    cropAggressive: Boolean,
    profiles: Map<Int, WebtoonPanelDetector.PageProfile>,
    pageWidth: Int,
): WebtoonViewer.PanelEnhancedDecode? {
    val enhanced = readerPreferences.enhancementMode.get() != 0 && !page.skipEnhance
    val source = runCatching {
        val streamFn = page.stream ?: return@runCatching null
        streamFn().use { Buffer().readFrom(it) }
    }.getOrNull() ?: return null
    if (!isStandardImageStream(source)) return null
    val height = panelPageDisplayHeightPx(pageIndex, pageWidth, profiles)
    // Komiho (2027-01-02): 分镜解码同样走分块槽 —— 超长页直接产出块列表，
    // 避免非分块路径的 36MP 收口与 2121x16971（144MB）整页拼合。
    val chunkSlot = ChunkStripSlot()
    // Komiho (2027-01-02): P1#6-⑤ 三路解码合一 —— 请求参数与 holder 的 Coil 分支
    // 统一由 webtoonDecodeRequestBuilder 构建（同一条增强解码链，消除参数漂移）。
    val request = eu.kanade.tachiyomi.data.coil.webtoonDecodeRequestBuilder(
        activity,
        eu.kanade.tachiyomi.data.coil.WebtoonDecodeRequestParams(
            source = source,
            pageIndex = pageIndex,
            enhanced = enhanced,
            originalSizeDisplay = config.originalSize,
            cropBorders = cropBorders,
            cropBordersAggressive = cropAggressive,
            // Komiho (2027-01-01): 诊断标记 —— 日志 from=panel#N，与 holder 来源区分开。
            panelDecode = true,
            size = coil3.size.Size(pageWidth, height),
            // 与 holder 同口径：原始尺寸显示模式不分块（退出交接给 holder 时显示模式一致）。
            chunkSlot = if (config.originalSize) null else chunkSlot,
            enhanceMeta = page.enhanceMeta,
        ),
    ).build()
    val result = runCatching { activity.imageLoader.execute(request) }.getOrNull()
    val chunks = chunkSlot.chunks?.takeIf { it.chunks.isNotEmpty() }
    chunkSlot.chunks = null
    val bitmap = if (chunks == null) {
        ((result as? SuccessResult)?.image as? BitmapImage)?.bitmap
            ?.takeIf { !it.isRecycled } ?: return null
    } else {
        null
    }
    // Komiho (2027-01-02): P1#6-⑤ —— skip/计时/打断三态统一从
    // consumeWebtoonDecodeOutcome 消费（与 holder 的 Coil 分支同源）；
    // P2 起读本页显式 meta（挂 ReaderPage）。
    val outcome = eu.kanade.tachiyomi.data.coil.consumeWebtoonDecodeOutcome(
        pageIndex,
        page.enhanceMeta,
    )
    return WebtoonViewer.PanelEnhancedDecode(bitmap, chunks, outcome.enhanced, outcome.skipped, outcome.aborted)
}

internal fun WebtoonViewer.panelEnhanceStatusEnabled(): Boolean =
    readerPreferences.enhancementMode.get() != 0

internal fun WebtoonViewer.panelEnhanceStatusText(decoded: WebtoonViewer.PanelEnhancedDecode): String {
    val success = decoded.enhanced && !decoded.skipped && !decoded.aborted
    return if (success) "OK" else "SKIP"
}

internal fun WebtoonViewer.panelEnhanceStatusForPage(pageIndex: Int): String =
    panelEnhanceStatusByPage[pageIndex] ?: "OK"

internal fun WebtoonViewer.updatePanelEnhanceStatus(panel: WebtoonPanel) {
    val status = if (panelEnhanceStatusEnabled()) {
        val pages = panel.slices.map { it.pageIndex }.distinct()
        val displayedEnhanced = synchronized(panelBitmapLock) {
            panelBitmapCacheOpen &&
                pages.isNotEmpty() &&
                // Komiho (2027-01-02): P3 —— chunk 页的块列表已是增强终态，同样算 enhanced。
                pages.all { panelEnhancedCache.containsKey(it) || panelChunkCache.containsKey(it) }
        }
        if (!displayedEnhanced) {
            // 超分尚未完成的原图占位阶段
            "SKIP"
        } else {
            pages.firstNotNullOfOrNull { panelEnhanceStatusByPage[it] } ?: "OK"
        }
    } else {
        null
    }
    activity.viewModel.setEnhanceStatus(status)
}

internal fun WebtoonViewer.panelPageWidthPx(): Int {
    val margin = Resources.getSystem().displayMetrics.widthPixels * (config.sidePadding / 100f)
    val recyclerWidth = if (recycler.width > 0) {
        recycler.width
    } else {
        activity.resources.displayMetrics.widthPixels
    }
    return (recyclerWidth - 2f * margin).toInt().coerceAtLeast(1)
}

internal fun WebtoonViewer.panelPageDisplayHeightPx(
    pageIndex: Int,
    width: Int,
    profiles: Map<Int, WebtoonPanelDetector.PageProfile>,
): Int {
    val profile = profiles[pageIndex]
    if (profile != null && profile.height > 0) {
        return (width.toLong() * profile.height / WebtoonPanelDetector.PREVIEW_WIDTH)
            .toInt()
            .coerceAtLeast(1)
    }
    return activity.resources.displayMetrics.heightPixels.coerceAtLeast(1)
}

internal fun WebtoonViewer.schedulePanelEnhancements(panelIndex: Int) {
    if (!panelModeActive) return
    val panel = panels.getOrNull(panelIndex) ?: return
    val desired = ArrayList<Int>()
    val seen = HashSet<Int>()
    fun addPanelPages(target: WebtoonPanel) {
        for (slice in target.slices) {
            if (seen.add(slice.pageIndex)) desired += slice.pageIndex
        }
    }
    addPanelPages(panel)
    var extraPages = 0
    var nextIndex = panelIndex + 1
    while (nextIndex < panels.size && extraPages < PANEL_ENHANCE_PREFETCH_PAGES) {
        val before = seen.size
        addPanelPages(panels[nextIndex])
        extraPages += seen.size - before
        nextIndex++
    }
    val aggressive = panelCropAggressive()
    val candidates = desired.filter { pageIndex ->
        val page = panelPages.getOrNull(pageIndex)
        page != null && shouldUseCoilEnhance(page, aggressive)
    }
    var shouldSignal = false
    synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) return
        panelWantedPages.clear()
        panelWantedPages.addAll(desired)
        panelPendingPages.clear()
        for (pageIndex in candidates) {
            if (pageIndex == panelEnhanceInFlight) continue
            if (panelEnhancedCache.containsKey(pageIndex)) continue
            panelPendingPages.add(pageIndex)
        }
        shouldSignal = panelPendingPages.isNotEmpty()
    }
    if (shouldSignal) {
        panelEnhanceSignal?.trySend(Unit)
    }
}

internal suspend fun WebtoonViewer.runPanelEnhanceWorker(signal: Channel<Unit>, generation: Int) {
    while (panelModeActive && generation == panelWorkerGeneration) {
        val pageIndex = synchronized(panelBitmapLock) {
            var found = -1
            while (panelPendingPages.isNotEmpty()) {
                val candidate = panelPendingPages.first()
                panelPendingPages.remove(candidate)
                if (
                    panelBitmapCacheOpen &&
                    candidate in panelWantedPages &&
                    panelEnhancedCache[candidate] == null &&
                    panelEnhanceInFlight != candidate
                ) {
                    panelEnhanceInFlight = candidate
                    found = candidate
                    break
                }
            }
            found
        }
        if (pageIndex < 0) {
            try {
                signal.receive()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                break
            }
            continue
        }
        if (generation != panelWorkerGeneration) break
        try {
            enhancePanelPage(pageIndex)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e)
        } finally {
            synchronized(panelBitmapLock) {
                if (panelEnhanceInFlight == pageIndex) panelEnhanceInFlight = -1
            }
        }
    }
}

/**
 * Komiho (2027-01-02): 分镜按需补算 —— 优先复用已有增强结果（块缓存 / holder 终态 / ebc），
 * holder 正在解码的页等其完成回调收编；确实没有增强结果且无在途 holder 的页，
 * 才用普通 Coil 增强链补算一次（单页单飞，不重复跑 NPU）。
 */
internal suspend fun WebtoonViewer.enhancePanelPage(pageIndex: Int) {
    if (!panelModeActive) return
    if (panelChunkCache.containsKey(pageIndex)) return
    if (synchronized(panelBitmapLock) { panelEnhancedCache[pageIndex]?.isRecycled == false }) return
    val page = panelPages.getOrNull(pageIndex) ?: return
    // 0) 上一会话/收尾 worker 落下的 handoff 结果先收编：退出重进后旧 worker 才完成补算时，
    //    新会话 worker 之前只看 panel 缓存，会忽略 handoff 并把同一页再推理一遍。
    if (adoptPanelHandoffForPage(pageIndex, page)) {
        refreshCurrentPanelAfterEnhance(pageIndex)
        return
    }
    // 1) holder 已有终态就收编；在途解码等回调，不另起推理。
    //    只收编到原图占位不算完成 —— 继续走补算，不能让原图占位把该页卡在未增强状态。
    holderForPage(page)?.let { holder ->
        val adopted = adoptHolderResultForPanel(pageIndex, holder)
        if (adopted && hasEnhancedPanelResult(pageIndex)) {
            refreshCurrentPanelAfterEnhance(pageIndex)
            return
        }
        if (holder.isDecodePending()) return
    }
    // 2) ebc 命中直接收编，避免 holder 回收后再跑一遍 NPU。
    if (adoptEnhancedBitmapCacheForPanel(pageIndex, page)) {
        refreshCurrentPanelAfterEnhance(pageIndex)
        return
    }
    val cropBorders = panelCropBorders()
    val cropAggressive = panelCropAggressive()
    if (!shouldUseCoilEnhance(page, cropAggressive)) return
    val pageWidth = panelPageWidthPx()
    val profiles = HashMap(panelProfiles)
    if (!ensurePageReady(page)) return
    if (!panelModeActive) return
    // ensurePageReady 期间 holder/缓存可能已有结果（或新起在途解码），二次确认后再补算。
    if (panelChunkCache.containsKey(pageIndex)) return
    if (synchronized(panelBitmapLock) { panelEnhancedCache[pageIndex]?.isRecycled == false }) return
    holderForPage(page)?.let { holder ->
        val adopted = adoptHolderResultForPanel(pageIndex, holder)
        if (adopted && hasEnhancedPanelResult(pageIndex)) {
            refreshCurrentPanelAfterEnhance(pageIndex)
            return
        }
        if (holder.isDecodePending()) return
    }
    var decoded: WebtoonViewer.PanelEnhancedDecode? = null
    if (!panelDecodingPages.add(page)) return
    try {
        decoded = withIOContext {
            decodePanelEnhancedPage(page, pageIndex, cropBorders, cropAggressive, profiles, pageWidth)
        }
    } finally {
        panelDecodingPages.remove(page)
    }
    val result = decoded
    if (result == null) {
        // 补算失败/无结果：被 defer 的 holder 立刻放行，走它自己的常规 Coil 路径。
        adapter.pageHoldersSnapshot().filter { it.boundPage() === page }
            .forEach { it.refreshAfterPanelMode(force = true) }
        return
    }
    // decode 期间分镜可能已退出/重进/翻页：按页对象重新定位当前 panelPages 下标，
    // 不再需要（分镜已关或该页不在预取窗口）时转入 handoff，别把刚算完的推理结果丢掉。
    // 注意不能只看「!panelModeActive」——重进后该页可能不在新会话预取窗口里，
    // 而退出瞬间被 defer 的 holder 还在等结果，必须一律走 handoff + 唤醒。
    val currentIndex = panelPages.indexOf(page)
    if (result.chunks != null) {
        // Komiho (2027-01-02): 超长页分镜补算产出的是块列表（走分块槽，无整页拼合）。
        // 分块页不进 ebc（日志 123754：1GiB 只装 ~4 页、命中恒 0）；结果只进 panelChunkCache/
        // handoff，退出分镜后由分块页专用 view cache（2 个离屏 holder）覆盖邻页回退。
        val stillNeeded = currentIndex >= 0 && synchronized(panelBitmapLock) {
            panelBitmapCacheOpen && currentIndex in panelWantedPages
        }
        var handled = false
        if (stillNeeded) {
            var storedStrip: eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks? = null
            synchronized(panelBitmapLock) {
                if (panelBitmapCacheOpen) {
                    if (panelChunkCache.size > 16) panelChunkCache.clear()
                    panelChunkCache[currentIndex] = result.chunks
                    storedStrip = result.chunks
                }
            }
            if (storedStrip != null) {
                if (panelEnhanceStatusEnabled()) {
                    panelEnhanceStatusByPage[currentIndex] = panelEnhanceStatusText(result)
                }
                refreshCurrentPanelAfterEnhance(currentIndex)
                notifyHoldersOfPanelResult(page)
                handled = true
            }
        }
        if (!handled) {
            salvagePanelDecodeResult(page, result)
        }
        return
    }
    val bitmap = result.bitmap ?: return
    var stored: Bitmap? = null
    try {
        val stillNeeded = currentIndex >= 0 && synchronized(panelBitmapLock) {
            panelBitmapCacheOpen && currentIndex in panelWantedPages
        }
        var handled = false
        if (stillNeeded && panelModeActive) {
            stored = storePanelBitmap(panelEnhancedCache, currentIndex, bitmap)
            if (stored != null) {
                if (panelEnhanceStatusEnabled()) {
                    panelEnhanceStatusByPage[currentIndex] = panelEnhanceStatusText(result)
                }
                // Komiho (2027-01-02): P1#6-⑤ —— 分镜补算单图结果同样写 ebc
                // （此前只进 panelEnhancedCache，滚出重进会重跑 NPU）。
                // 口径与 holder onDecodeCompleted 一致：enhanced 且非 aborted 才写
                //（skipped 是确定性终态，也缓存原图；aborted/失败不写）。
                if (result.enhanced && !result.aborted) {
                    val (bucketW, bucketH) = panelCacheBucket()
                    enhancedBitmapCache.put(
                        page,
                        bucketW,
                        bucketH,
                        readerPreferences.enhancementCacheKey(),
                        bitmap,
                    )
                }
                val keep = synchronized(panelBitmapLock) { panelWantedPages.toSet() }
                trimPanelBitmapCache(panelEnhancedCache, PANEL_ENHANCED_CACHE_LIMIT, keep)
                evictRawForEnhancedPages()
                refreshCurrentPanelAfterEnhance(currentIndex)
                notifyHoldersOfPanelResult(page)
                handled = true
            }
        }
        if (!handled) {
            salvagePanelDecodeResult(page, result)
            // handoff 已接管或丢弃该位图，finally 不再回收。
            stored = bitmap
        }
    } finally {
        if (stored == null && !bitmap.isRecycled) {
            runCatching { bitmap.recycle() }
        }
    }
}
