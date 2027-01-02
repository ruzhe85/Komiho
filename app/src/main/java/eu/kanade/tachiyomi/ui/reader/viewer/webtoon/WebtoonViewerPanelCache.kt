package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanel
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelImageLoader
import eu.kanade.tachiyomi.util.MihonSyEnhancer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.withIOContext

/**
 * Komiho (2027-01-02): P3 拆分第二步 —— 「分镜位图缓存 + handoff 存取 + 收编」从
 * WebtoonViewer.kt 接出为扩展函数（只搬不改逻辑）。被搬出的成员在 WebtoonViewer 中
 * 已放宽为 internal；分镜增强 worker（runPanelEnhanceWorker/enhancePanelPage 等）
 * 仍留在主文件，通过 internal 成员/本文件扩展协作。
 *
 * 分镜缓存键一律是「在 panelPages 里的位置」（检测/切片用的 pageIndex），不是 page.index。
 */

/** 统一入口：限制 handoff 块列表上限，避免退出后把大量 200MB 级块列表长期挂在 map 里。 */
internal fun WebtoonViewer.putPanelHandoffStrip(page: ReaderPage, strip: MihonSyEnhancer.StripChunks) {
    if (!panelHandoffStrips.containsKey(page) && panelHandoffStrips.size >= PANEL_HANDOFF_MAX_PAGES) {
        panelHandoffStrips.keys.firstOrNull()?.let { panelHandoffStrips.remove(it) }
    }
    panelHandoffStrips[page] = strip
}

/**
 * Komiho (2027-01-02): 分镜补算完成时若已退出分镜，把结果转入 handoff（块列表/整页位图），
 * holder 绑定该页或下次进分镜可直接复用，避免退出/重进把同一页再推理一遍。
 */
internal fun WebtoonViewer.salvagePanelDecodeResult(page: ReaderPage, decoded: WebtoonViewer.PanelEnhancedDecode) {
    val chunks = decoded.chunks
    if (chunks != null) {
        // 分块页不进 ebc（见 enhancePanelPage 注释），只走 handoff 交给 holder/分镜复用。
        putPanelHandoffStrip(page, chunks)
    } else {
        val bitmap = decoded.bitmap
        if (bitmap != null && !bitmap.isRecycled) {
            var handedOff = false
            synchronized(panelBitmapLock) {
                if (panelHandoffBitmaps.size < PANEL_HANDOFF_MAX_PAGES) {
                    panelHandoffBitmaps.remove(page)?.let { old ->
                        if (old !== bitmap) releasePanelBitmap(old)
                    }
                    panelHandoffBitmaps[page] = bitmap
                    if (decoded.enhanced) panelHandoffEnhancedPages += page
                    else panelHandoffEnhancedPages -= page
                    handedOff = true
                }
            }
            if (handedOff && decoded.enhanced && !decoded.aborted) {
                // Komiho (2027-01-02): P1#6-⑤ —— 交接出去且未被回收的单图也写 ebc
                //（handoff bitmap 可能被 holder 回收，ebc 命中可复用）。
                val (bucketW, bucketH) = panelCacheBucket()
                enhancedBitmapCache.put(
                    page,
                    bucketW,
                    bucketH,
                    readerPreferences.enhancementCacheKey(),
                    bitmap,
                )
            }
            if (!handedOff && !bitmap.isRecycled) {
                runCatching { bitmap.recycle() }
            }
        }
    }
    // 退出分镜瞬间被 defer 的 holder 还在等这一页的结果：落地后立刻刷新它（会取走 handoff 显示）。
    notifyHoldersOfPanelResult(page)
}

/**
 * 补算结果落地后唤醒绑定该页的 holder：正常阅读下直接消费 handoff；若分镜又已进入，
 * setImage 会置 panelNeedsRefresh，保证下次退出时一定会重渲染（不依赖该页还在分镜缓存里）。
 */
internal fun WebtoonViewer.notifyHoldersOfPanelResult(page: ReaderPage) {
    val holders = adapter.pageHoldersSnapshot().filter { it.boundPage() === page }
    holders.forEach { it.refreshAfterPanelMode(force = true) }
}

/** 分镜补算是否仍在跑该页（退出分镜瞬间 holder 据此让路，避免同一页再起一次推理）。 */
internal fun WebtoonViewer.isPanelDecodeInFlight(page: ReaderPage): Boolean = panelDecodingPages.contains(page)

/** 该页是否有尚未消费的分镜 handoff 结果（块列表或未回收位图）。 */
internal fun WebtoonViewer.hasPanelHandoff(page: ReaderPage): Boolean {
    if (panelHandoffStrips.containsKey(page)) return true
    val b = synchronized(panelBitmapLock) { panelHandoffBitmaps[page] }
    return b != null && !b.isRecycled
}

internal fun WebtoonViewer.holderForPage(page: ReaderPage): WebtoonPageHolder? =
    adapter.pageHoldersSnapshot().firstOrNull { it.boundPage() === page }

/** 该页是否已有「增强终态」结果（块列表或整页增强位图）；仅原图占位不算。 */
internal fun WebtoonViewer.hasEnhancedPanelResult(pageIndex: Int): Boolean =
    panelChunkCache.containsKey(pageIndex) ||
        synchronized(panelBitmapLock) { panelEnhancedCache[pageIndex]?.isRecycled == false }

/**
 * Komiho (2027-01-02): 把 handoff 里该页的结果收编进当前分镜会话缓存。
 * 返回 true = 已有增强终态（块列表/增强位图）；仅原图占位时放入原图槽并返回 false 继续补算。
 */
internal fun WebtoonViewer.adoptPanelHandoffForPage(pageIndex: Int, page: ReaderPage): Boolean {
    val open = synchronized(panelBitmapLock) { panelBitmapCacheOpen }
    if (!open) return false
    val strip = panelHandoffStrips.remove(page)
    if (strip != null) {
        synchronized(panelBitmapLock) {
            if (panelBitmapCacheOpen) {
                if (panelChunkCache.size > 16) panelChunkCache.clear()
                panelChunkCache[pageIndex] = strip
            }
        }
        if (panelEnhanceStatusEnabled()) panelEnhanceStatusByPage[pageIndex] = "OK"
        return true
    }
    var bitmap: Bitmap? = null
    var enhanced = false
    synchronized(panelBitmapLock) {
        val b = panelHandoffBitmaps.remove(page)
        if (b != null && !b.isRecycled) {
            bitmap = b
            enhanced = page in panelHandoffEnhancedPages
        }
        panelHandoffEnhancedPages.remove(page)
    }
    val bmp = bitmap ?: return false
    synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) return false
        holderSharedBitmaps += bmp
        if (enhanced) {
            panelEnhancedCache[pageIndex] = bmp
        } else if (!panelRawCache.containsKey(pageIndex)) {
            panelRawCache[pageIndex] = bmp
        }
    }
    if (panelEnhanceStatusEnabled()) {
        panelEnhanceStatusByPage[pageIndex] = if (enhanced) "OK" else "SKIP"
    }
    return enhanced
}

internal fun WebtoonViewer.panelCacheBucket(): Pair<Int, Int> {
    val w = recycler.width.takeIf { it > 0 }
        ?: activity.resources.displayMetrics.widthPixels
    val h = recycler.height.takeIf { it > 0 }
        ?: activity.resources.displayMetrics.heightPixels
    return w to h
}

internal fun WebtoonViewer.adoptEnhancedBitmapCacheForPanel(pageIndex: Int, page: ReaderPage): Boolean {
    val (viewW, viewH) = panelCacheBucket()
    val fingerprint = readerPreferences.enhancementCacheKey()
    // ebc 仅缓存单图页；分块页不进 ebc（由 view cache/handoff 复用）。
    val cached = enhancedBitmapCache.get(page, viewW, viewH, fingerprint)
        ?.takeIf { !it.isRecycled } ?: return false
    adoptEnhancedBitmapForPanel(pageIndex, cached)
    return true
}

internal fun WebtoonViewer.adoptEnhancedBitmapForPanel(pageIndex: Int, bitmap: Bitmap) {
    synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) return
        // ebc 不回收位图（靠 GC），标记为共享避免分镜侧显式 recycle。
        holderSharedBitmaps += bitmap
        panelRawCache.remove(pageIndex)?.let { old ->
            if (old !== bitmap) releasePanelBitmap(old)
        }
        panelEnhancedCache.put(pageIndex, bitmap)?.let { old ->
            if (old !== bitmap) releasePanelBitmap(old)
        }
    }
    if (panelEnhanceStatusEnabled()) {
        panelEnhanceStatusByPage[pageIndex] = "OK"
    }
}

/**
 * 把 holder 当前持有的终态（chunk 块列表 / 整页位图）收编进分镜缓存。
 * 返回 true 表示缓存有更新，调用方应刷新当前分镜。
 */
internal fun WebtoonViewer.adoptHolderResultForPanel(pageIndex: Int, holder: WebtoonPageHolder): Boolean {
    val page = panelPages.getOrNull(pageIndex) ?: return false
    if (holder.boundPage() !== page) return false
    if (holder.isChunkDisplay()) {
        val strip = holder.panelStrip() ?: return false
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return false
            if (panelChunkCache.size > 16) panelChunkCache.clear()
            panelChunkCache[pageIndex] = strip
        }
        if (panelEnhanceStatusEnabled()) {
            panelEnhanceStatusByPage[pageIndex] = "OK"
        }
        return true
    }
    val bitmap = holder.displayedBitmap() ?: return false
    if (bitmap.isRecycled) return false
    val enhanced = holder.isDisplayingFinalBitmap()
    var adopted = false
    synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) return false
        if (enhanced) {
            holderSharedBitmaps += bitmap
            panelRawCache.remove(pageIndex)?.let { old ->
                if (old !== bitmap) releasePanelBitmap(old)
            }
            panelEnhancedCache.put(pageIndex, bitmap)?.let { old ->
                if (old !== bitmap) releasePanelBitmap(old)
            }
            adopted = true
        } else if (!panelEnhancedCache.containsKey(pageIndex) && !panelRawCache.containsKey(pageIndex)) {
            holderSharedBitmaps += bitmap
            panelRawCache[pageIndex] = bitmap
            adopted = true
        }
    }
    if (!adopted) return false
    if (panelEnhanceStatusEnabled()) {
        panelEnhanceStatusByPage[pageIndex] = if (enhanced) "OK" else "SKIP"
    }
    return true
}

/**
 * Komiho (2027-01-02): 分镜期间 holder 的在途解码落地 —— 收编进分镜缓存并刷新当前分镜。
 * 由 [WebtoonPageHolder] 的 onDecodeCompleted 在主线程回调。
 */
internal fun WebtoonViewer.onHolderDecodeCompletedDuringPanel(page: ReaderPage, holder: WebtoonPageHolder) {
    if (!panelModeActive) return
    val pageIndex = panelPages.indexOf(page)
    if (pageIndex < 0) return
    if (adoptHolderResultForPanel(pageIndex, holder)) {
        refreshCurrentPanelAfterEnhance(pageIndex)
    }
}

internal fun WebtoonViewer.refreshCurrentPanelAfterEnhance(pageIndex: Int) {
    if (!panelModeActive) return
    if (panelTransitionPage != null) return
    val panel = panels.getOrNull(currentPanelIndex) ?: return
    if (panel.slices.none { it.pageIndex == pageIndex }) return
    if (panel.slices.any { panelChunkCache.containsKey(it.pageIndex) }) {
        // Komiho (2027-01-02): 含块页的切片要从 HARDWARE 块裁出（拷贝不能放主线程），
        // 走异步原地刷新：构建完成后 updatePanel 直接替换画面，保留当前格内滚动位置，
        // 不再走 showWebtoonPanel（那会把 scrollY 重置回格首，表现为增强完成后画面跳回起点）。
        reloadCurrentPanelInPlace(panel, currentPanelIndex)
        return
    }
    val render = buildPanelRenderFromCache(panel) ?: return
    panelOverlay.updatePanel(render)
    updatePanelEnhanceStatus(panel)
    notifyPanelPageLoaded(panel)
    trimPanelCachesForPanel(panel)
}

internal fun WebtoonViewer.releasePanelBitmap(bitmap: Bitmap) {
    if (bitmap.isRecycled) return
    // ebc 不回收位图（靠 GC），且可能仍引用同一张共享位图：显式回收前必须避开。
    if (enhancedBitmapCache.contains(bitmap)) return
    val deferred = synchronized(panelBitmapLock) {
        // holder 仍在显示的位图只共享引用，回收由 holder 生命周期负责。
        if (bitmap in holderSharedBitmaps) return
        if (panelTransitionActive) {
            panelDeferredRecycles += bitmap
            true
        } else {
            false
        }
    }
    if (!deferred) {
        // Komiho (2027-01-01): P0 保险 —— 回收前核对该位图没有被任何 holder 正在显示。
        // 覆盖「handoff 残留位图被 open 裁剪回收、但某 holder 仍以其为显示对象」的畸形路径；
        // 命中即跳过回收并记 DiagLog（真机分镜进出确认无命中后，这条只是零成本的断言）。
        if (isBitmapDisplayedByAnyHolder(bitmap)) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                "PanelBitmapGuard",
                "release skipped: bitmap still displayed by a holder",
            )
            return
        }
        runCatching { bitmap.recycle() }
    }
}

internal fun WebtoonViewer.flushPanelDeferredRecycles() {
    val pending = synchronized(panelBitmapLock) {
        val copy = ArrayList(panelDeferredRecycles)
        panelDeferredRecycles.clear()
        copy
    }
    pending.forEach { bitmap ->
        // Komiho (2027-01-01): 与 releasePanelBitmap 同一道保险。
        if (isBitmapDisplayedByAnyHolder(bitmap)) return@forEach
        if (enhancedBitmapCache.contains(bitmap)) return@forEach
        runCatching { bitmap.recycle() }
    }
}

/** [bitmap] 是否正被任一已绑定 holder（含 view cache 里的 detached）作为显示位图（身份比较）。 */
internal fun WebtoonViewer.isBitmapDisplayedByAnyHolder(bitmap: Bitmap): Boolean {
    for (holder in adapter.pageHoldersSnapshot()) {
        if (holder.displayedBitmap() === bitmap) return true
    }
    return false
}

internal fun WebtoonViewer.cachedPanelBitmap(cache: LinkedHashMap<Int, Bitmap>, pageIndex: Int): Bitmap? =
    synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) return@synchronized null
        val bitmap = cache.remove(pageIndex) ?: return@synchronized null
        if (bitmap.isRecycled) return@synchronized null
        cache[pageIndex] = bitmap
        bitmap
    }

internal fun WebtoonViewer.storePanelBitmap(
    cache: LinkedHashMap<Int, Bitmap>,
    pageIndex: Int,
    bitmap: Bitmap,
): Bitmap? {
    var discard = false
    synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) {
            discard = true
        } else {
            cache.remove(pageIndex)?.let { old ->
                if (old !== bitmap) releasePanelBitmap(old)
            }
            cache[pageIndex] = bitmap
        }
    }
    if (discard) {
        releasePanelBitmap(bitmap)
        return null
    }
    return bitmap
}

internal fun WebtoonViewer.trimPanelBitmapCache(
    cache: LinkedHashMap<Int, Bitmap>,
    limit: Int,
    keep: Set<Int>,
) {
    val evicted = ArrayList<Bitmap>()
    synchronized(panelBitmapLock) {
        val iterator = cache.entries.iterator()
        while (cache.size > limit && iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key in keep) continue
            iterator.remove()
            evicted += entry.value
        }
    }
    evicted.forEach { releasePanelBitmap(it) }
}

/** 当前分镜 + 前后各一个分镜涉及的页；窗口内不淘汰，避免来回翻格反复解码。 */
internal fun WebtoonViewer.panelKeepPages(): Set<Int> {
    val keep = HashSet<Int>()
    for (delta in -1..1) {
        panels.getOrNull(currentPanelIndex + delta)?.let { panel ->
            for (slice in panel.slices) keep += slice.pageIndex
        }
    }
    synchronized(panelBitmapLock) { keep.addAll(panelWantedPages) }
    return keep
}

internal fun WebtoonViewer.trimPanelCachesForPanel(panel: WebtoonPanel) {
    val keepPages = panelKeepPages()
    trimPanelBitmapCache(panelRawCache, PANEL_RAW_CACHE_LIMIT, keepPages)
    trimPanelBitmapCache(panelEnhancedCache, PANEL_ENHANCED_CACHE_LIMIT, keepPages)
    evictRawForEnhancedPages()
    enforceResultBudget()
}

/**
 * 淘汰已有超分图的原图；跨页拼接分镜要等整组页都超分后才淘汰，
 * 否则另一页仍是原图时会破坏页缝两侧的画质一致性。
 */
internal fun WebtoonViewer.evictRawForEnhancedPages() {
    val evicted = ArrayList<Bitmap>()
    synchronized(panelBitmapLock) {
        val iterator = panelRawCache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val pageIndex = entry.key
            if (panelEnhancedCache[pageIndex]?.isRecycled != false && !panelChunkCache.containsKey(pageIndex)) {
                continue
            }
            val blocked = panels.any { panel ->
                panel.slices.size > 1 &&
                    panel.slices.any { it.pageIndex == pageIndex } &&
                    panel.slices.any {
                        panelEnhancedCache[it.pageIndex]?.isRecycled != false &&
                            !panelChunkCache.containsKey(it.pageIndex)
                    }
            }
            if (blocked) continue
            iterator.remove()
            evicted += entry.value
        }
    }
    evicted.forEach { releasePanelBitmap(it) }
}

/** 后台预解前后相邻分镜的共享页位图，让前后翻格直接命中缓存、不闪“加载中”。 */
internal fun WebtoonViewer.prewarmAdjacentPanelPages(index: Int) {
    if (!panelModeActive) return
    val targets = buildList {
        panels.getOrNull(index - 1)?.let { addAll(it.slices.map { slice -> slice.pageIndex }) }
        panels.getOrNull(index + 1)?.let { addAll(it.slices.map { slice -> slice.pageIndex }) }
    }.distinct()
    if (targets.isEmpty()) return
    val keep = panelKeepPages()
    val missing = synchronized(panelBitmapLock) {
        if (!panelBitmapCacheOpen) return
        targets.filter {
            !panelChunkCache.containsKey(it) && it !in panelEnhancedCache && it !in panelRawCache
        }
    }
    if (missing.isEmpty()) return
    scope.launch {
        val crop = panelCropBorders()
        val aggressive = panelCropAggressive()
        val pageWidth = panelPageWidthPx()
        for (pageIndex in missing) {
            if (!panelModeActive) break
            currentCoroutineContext().ensureActive()
            val exists = synchronized(panelBitmapLock) {
                !panelBitmapCacheOpen ||
                    panelChunkCache.containsKey(pageIndex) ||
                    pageIndex in panelEnhancedCache ||
                    pageIndex in panelRawCache
            }
            if (exists) continue
            val page = panelPages.getOrNull(pageIndex) ?: continue
            val bitmap = withIOContext {
                if (!ensurePageReady(page)) null
                else WebtoonPanelImageLoader.loadDisplayPage(page, crop, aggressive, pageWidth)
            } ?: continue
            if (storePanelBitmap(panelRawCache, pageIndex, bitmap) == null) continue
            trimPanelBitmapCache(panelRawCache, PANEL_RAW_CACHE_LIMIT, keep)
        }
    }
}

internal fun WebtoonViewer.openPanelBitmapCache() {
    cancelPanelEnhanceWorker()
    // 退出分镜时交接给 holder、但尚未被取走的位图可直接复用，避免再次进入分镜时重解码。
    // Komiho (2027-01-01): 复用位图按交接真值归槽（P0#2）—— 增强图进超分槽，不再全部
    // 塞进原图槽（旧行为会把已增强页当原图再跑一次 NPU，白白降级画质）。
    val reusable = ArrayList<Triple<Int, Bitmap, Boolean>>()
    val old = ArrayList<Bitmap>()
    synchronized(panelBitmapLock) {
        // Komiho (2027-01-02): 退出时交接的块列表同样可复用（按当前页列表映射位置）。
        val reusableStrips = ArrayList<Pair<Int, MihonSyEnhancer.StripChunks>>()
        val stripPageIndexes = HashSet<Int>()
        for ((page, strip) in panelHandoffStrips) {
            val pageIndex = panelPages.indexOf(page)
            if (pageIndex >= 0) {
                reusableStrips += pageIndex to strip
                stripPageIndexes += pageIndex
            }
        }
        panelHandoffStrips.clear()
        for ((pageIndex, strip) in reusableStrips) {
            if (panelChunkCache.size > 16) panelChunkCache.clear()
            panelChunkCache[pageIndex] = strip
        }
        for ((page, bitmap) in panelHandoffBitmaps.entries.toList()) {
            val pageIndex = panelPages.indexOf(page)
            // 该页已有块交接（增强终态）时，原图占位位图不再交接，避免重复占内存。
            if (pageIndex >= 0 && !bitmap.isRecycled && pageIndex !in stripPageIndexes) {
                reusable += Triple(pageIndex, bitmap, page in panelHandoffEnhancedPages)
            } else {
                releasePanelBitmap(bitmap)
            }
        }
        panelHandoffBitmaps.clear()
        panelHandoffEnhancedPages.clear()
        old += panelRawCache.values
        old += panelEnhancedCache.values
        panelRawCache.clear()
        panelEnhancedCache.clear()
        for ((pageIndex, bitmap, enhanced) in reusable) {
            if (enhanced) panelEnhancedCache[pageIndex] = bitmap
            else panelRawCache[pageIndex] = bitmap
        }
        panelPendingPages.clear()
        panelWantedPages.clear()
        panelEnhanceInFlight = -1
        panelBitmapCacheOpen = true
    }
    old.forEach { releasePanelBitmap(it) }
    trimPanelBitmapCache(panelRawCache, PANEL_RAW_CACHE_LIMIT, emptySet())
    trimPanelBitmapCache(panelEnhancedCache, PANEL_ENHANCED_CACHE_LIMIT, emptySet())
    val signal = Channel<Unit>(Channel.CONFLATED)
    panelEnhanceSignal = signal
    val generation = panelWorkerGeneration
    panelEnhanceJob = scope.launch { runPanelEnhanceWorker(signal, generation) }
}

internal fun WebtoonViewer.closePanelBitmapCache(handOffEnhanced: Boolean) {
    cancelPanelEnhanceWorker()
    // (pageIndex, bitmap, enhanced) —— Komiho (2027-01-01): 交接带上真值（P0#2）。
    val transfer = ArrayList<Triple<Int, Bitmap, Boolean>>()
    // Komiho (2027-01-02): 块列表交接 —— 分镜补算出的块不带整页图，单独按页交接给 holder。
    val transferStrips = ArrayList<Pair<Int, MihonSyEnhancer.StripChunks>>()
    val old = ArrayList<Bitmap>()
    synchronized(panelBitmapLock) {
        panelBitmapCacheOpen = false
        if (handOffEnhanced) {
            for ((pageIndex, strip) in panelChunkCache) {
                transferStrips += pageIndex to strip
            }
        }
        panelChunkCache.clear()
        panelPendingPages.clear()
        panelWantedPages.clear()
        panelEnhanceInFlight = -1
        val stripPages = transferStrips.mapTo(HashSet()) { it.first }
        val enhancedPages = HashSet<Int>()
        if (handOffEnhanced) {
            for ((pageIndex, bitmap) in panelEnhancedCache) {
                // 该页已有块交接（增强终态）时不再交接整页位图，避免重复占内存。
                if (!bitmap.isRecycled && pageIndex !in stripPages) {
                    enhancedPages += pageIndex
                    transfer += Triple(pageIndex, bitmap, true)
                } else {
                    old += bitmap
                }
            }
            for ((pageIndex, bitmap) in panelRawCache) {
                // 该页已有超分图就用超分图；没有超分图时原图也一并交接，避免退出后重新解码。
                // Komiho (2027-01-02): 但「待增强且当前还没增强结果」的页不要把原图占位
                // 当作终态交接给 holder —— 否则 holder 会把原图当终态显示，永远不再跑 NPU。
                val page = panelPages.getOrNull(pageIndex)
                val rawIsFinal = page != null &&
                    !shouldUseCoilEnhance(page, panelCropAggressive())
                if (pageIndex !in enhancedPages && pageIndex !in stripPages &&
                    !bitmap.isRecycled && rawIsFinal
                ) {
                    transfer += Triple(pageIndex, bitmap, false)
                } else {
                    old += bitmap
                }
            }
        } else {
            old += panelEnhancedCache.values
            old += panelRawCache.values
        }
        panelEnhancedCache.clear()
        panelRawCache.clear()
    }
    old.forEach { releasePanelBitmap(it) }
    synchronized(panelBitmapLock) {
        if (handOffEnhanced) {
            for ((pageIndex, bitmap, enhanced) in transfer) {
                val page = panelPages.getOrNull(pageIndex)
                if (page == null) {
                    releasePanelBitmap(bitmap)
                } else {
                    if (!panelHandoffBitmaps.containsKey(page) &&
                        panelHandoffBitmaps.size >= PANEL_HANDOFF_MAX_PAGES
                    ) {
                        panelHandoffBitmaps.keys.firstOrNull()?.let { victim ->
                            panelHandoffBitmaps.remove(victim)?.let { old ->
                                releasePanelBitmap(old)
                            }
                            panelHandoffEnhancedPages.remove(victim)
                        }
                    }
                    panelHandoffBitmaps.remove(page)?.let { releasePanelBitmap(it) }
                    panelHandoffBitmaps[page] = bitmap
                    // Komiho (2027-01-01): 真值与位图同生命周期，take 时一并交给 holder。
                    if (enhanced) panelHandoffEnhancedPages += page
                    else panelHandoffEnhancedPages -= page
                }
            }
        } else {
            val stale = panelHandoffBitmaps.values.toList()
            panelHandoffBitmaps.clear()
            panelHandoffEnhancedPages.clear()
            panelHandoffStrips.clear()
            stale.forEach { releasePanelBitmap(it) }
        }
        if (handOffEnhanced) {
            for ((pageIndex, strip) in transferStrips) {
                val page = panelPages.getOrNull(pageIndex) ?: continue
                putPanelHandoffStrip(page, strip)
            }
        }
        holderSharedBitmaps.clear()
    }
}

internal fun WebtoonViewer.cancelPanelEnhanceWorker() {
    panelWorkerGeneration++
    val signal = panelEnhanceSignal
    panelEnhanceSignal = null
    panelEnhanceJob = null
    // Komiho (2027-01-02): 不取消在途 worker job —— 正在跑的 decode 会继续收尾，结果由
    // enhancePanelPage 收编或转入 handoff；job 收到关闭的 signal / 看到 !panelModeActive 自行退出。
    // 取消 job 会把已经跑完的推理结果丢掉，退出/重进后再对同一页重跑一遍 NPU。
    signal?.close()
}

/**
 * Komiho (2027-01-01): 交接位图带上「真增强过」标记（P0#2），holder 据此维护显示来源真值。
 */
internal fun WebtoonViewer.takePanelHandoffBitmap(page: ReaderPage): WebtoonViewer.PanelHandoffBitmap? {
    val enhanced = synchronized(panelBitmapLock) { panelHandoffEnhancedPages.remove(page) }
    val bitmap = panelHandoffBitmaps.remove(page) ?: return null
    return bitmap.takeIf { !it.isRecycled }?.let { WebtoonViewer.PanelHandoffBitmap(it, enhanced) }
}

/**
 * Komiho (2027-01-02): 取分镜交接的块列表（holder 退出分镜后直接分块显示，不再跑 NPU）。
 * 不在这里移除条目 —— 日志 130410 实证退出分镜布局重绑期间同一页会被多个 holder 先后绑定，
 * 首次取走后再绑定就没有兜底（分块页也不进 ebc），只能重跑 5 段推理。条目改由这些路径清理：
 * 下次进分镜收编（openPanelBitmapCache / adoptPanelHandoffForPage）、预算超限裁剪、成像设置重建
 * 或 destroy。
 */
internal fun WebtoonViewer.peekPanelHandoffStrip(page: ReaderPage): MihonSyEnhancer.StripChunks? =
    panelHandoffStrips[page]
