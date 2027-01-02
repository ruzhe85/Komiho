package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap
import eu.kanade.tachiyomi.util.MihonSyEnhancer

/**
 * Komiho (2027-01-02): P3 拆分第一步 —— 「字节账本 + 预算 + 账本快照」从 WebtoonViewer.kt
 * 接出为扩展函数（只搬不改逻辑）。被搬出的成员在 WebtoonViewer 中已放宽为 internal。
 *
 * 预算语义（日志 143945 后定档）：
 *  - 预算内直接返回；超出时按「handoff → 分镜缓存（非当前 keep 集）→ ebc」顺序释放引用；
 *  - 当前页/在屏页/当前分镜 keep 集永不淘汰；view cache 固定为 [RECYCLER_VIEW_CACHE_SIZE]，
 *    预算**不再改动它**（缩 cache/清零会销毁刚算好的 230.9MB 分块页并引发重算）；
 *  - 软上限：滚动中无法释放（keep=0）时只记录日志。
 */

/** Komiho (2027-01-02): P4 —— 常驻增强结果位图字节总预算（2GiB）。 */
internal const val PANEL_RESULT_BUDGET_BYTES = 2048L shl 20

/** P4 —— 预算收紧时 ebc 保留的保底字节（保证最近页仍可命中）。 */
internal const val PANEL_EBC_MIN_BYTES = 64L shl 20

internal fun WebtoonViewer.bitmapBytes(b: Bitmap?): Long =
    if (b == null || b.isRecycled) 0L else b.byteCount.toLong()

internal fun WebtoonViewer.stripBytes(strip: MihonSyEnhancer.StripChunks?): Long =
    strip?.chunks?.sumOf { bitmapBytes(it) } ?: 0L

/**
 * Komiho (2027-01-02): P4 —— 常驻「增强结果位图」总字节估算（同一张位图多处引用只算一次）：
 * 所有已绑定 holder（含 view cache 离线 holder）显示位图/块列表 + 分镜 raw/enhanced/chunk 缓存
 * + handoff + shared + ebc。
 */
internal fun WebtoonViewer.estimateRetainedResultBytes(): Long {
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
    var total = 0L
    fun add(b: Bitmap?) {
        if (b != null && !b.isRecycled && seen.add(b)) total += b.byteCount.toLong()
    }
    fun addStrip(s: MihonSyEnhancer.StripChunks?) {
        s?.chunks?.forEach { add(it) }
    }
    for (holder in adapter.pageHoldersSnapshot()) {
        add(holder.displayedBitmap())
        addStrip(holder.panelStrip())
    }
    synchronized(panelBitmapLock) {
        panelRawCache.values.forEach { add(it) }
        panelEnhancedCache.values.forEach { add(it) }
        panelChunkCache.values.forEach { addStrip(it) }
        panelHandoffBitmaps.values.forEach { add(it) }
        panelHandoffStrips.values.forEach { addStrip(it) }
        holderSharedBitmaps.forEach { add(it) }
    }
    enhancedBitmapCache.forEachBitmap { add(it) }
    return total
}

/**
 * Komiho (2027-01-02): P4 —— 常驻结果位图字节预算（日志 143945 后定档 2GiB）。
 * 预算内直接返回；超出时按「handoff → 分镜缓存（非当前 keep 集）→ ebc」顺序释放引用。
 * 分镜模式下 keep = 当前格所在面板的页（预取/邻格可被预算释放）；非分镜 keep 为空。
 */
internal fun WebtoonViewer.enforceResultBudget() {
    var total = estimateRetainedResultBytes()
    if (total <= PANEL_RESULT_BUDGET_BYTES) return
    val before = total
    var freedStrip = 0L
    var freedHandoff = 0L
    var freedChunk = 0L
    var freedPanel = 0L
    val keep: Set<Int> = if (panelModeActive) {
        // 日志 163002：分镜反复进出时 panelKeepPages()（±1 格 + panelWantedPages 预取）
        // 把 5~8 页 chunk 全护住，超预算时 enforce 每次只能掉 1 页、追不上 2.5GB 峰值。
        // 预算释放只硬保「当前格所在面板」的页；预取/邻格页超预算时可先丢（只丢缓存引用
        // 不 recycle），翻到那格时由 worker 补算一次。面板列表未就绪时退回完整 keep 防误清。
        val current = panels.getOrNull(currentPanelIndex)
        if (current != null && current.slices.isNotEmpty()) {
            current.slices.mapTo(HashSet()) { it.pageIndex }
        } else {
            panelKeepPages()
        }
    } else {
        emptySet()
    }
    // 注意：total 是「去重后的位图总字节」，同一张位图常被 holder 与多个缓存同时引用：
    // 删除一个缓存条目必须重新估算 total，不能直接减去条目字节（否则会高估释放量、提前停止淘汰）。
    fun refreshTotal(freedInto: (Long) -> Unit) {
        val prev = total
        val now = estimateRetainedResultBytes()
        val freed = prev - now
        if (freed > 0) freedInto(freed)
        total = now
    }
    // 1) handoff 块列表（非 keep 页先丢引用）
    val stripPages = synchronized(panelBitmapLock) { panelHandoffStrips.keys.toList() }
    for (page in stripPages) {
        if (total <= PANEL_RESULT_BUDGET_BYTES) break
        val idx = panelPages.indexOf(page)
        if (idx in keep) continue
        synchronized(panelBitmapLock) { panelHandoffStrips.remove(page) }
        refreshTotal { freedStrip += it }
    }
    // 2) handoff 整页位图
    val handoffPages = synchronized(panelBitmapLock) { panelHandoffBitmaps.keys.toList() }
    for (page in handoffPages) {
        if (total <= PANEL_RESULT_BUDGET_BYTES) break
        val idx = panelPages.indexOf(page)
        if (idx in keep) continue
        val removed = synchronized(panelBitmapLock) {
            panelHandoffEnhancedPages.remove(page)
            panelHandoffBitmaps.remove(page)
        } ?: continue
        releasePanelBitmap(removed)
        refreshTotal { freedHandoff += it }
    }
    // 3) 分镜块缓存（非 keep）
    val chunkKeys = synchronized(panelBitmapLock) { panelChunkCache.keys.toList() }
    for (key in chunkKeys) {
        if (total <= PANEL_RESULT_BUDGET_BYTES) break
        if (key in keep) continue
        synchronized(panelBitmapLock) { panelChunkCache.remove(key) }
        refreshTotal { freedChunk += it }
    }
    // 4) 分镜整页缓存（非 keep）
    val caches: List<LinkedHashMap<Int, Bitmap>> = listOf(panelEnhancedCache, panelRawCache)
    for (cache in caches) {
        val keys = synchronized(panelBitmapLock) { cache.keys.toList() }
        for (key in keys) {
            if (total <= PANEL_RESULT_BUDGET_BYTES) break
            if (key in keep) continue
            val removed = synchronized(panelBitmapLock) {
                if (panelBitmapCacheOpen) cache.remove(key) else null
            } ?: continue
            releasePanelBitmap(removed)
            refreshTotal { freedPanel += it }
        }
    }
    // 5) ebc 兜底裁剪
    val ebcBefore = enhancedBitmapCache.retainedBytes()
    if (total > PANEL_RESULT_BUDGET_BYTES) {
        val excess = total - PANEL_RESULT_BUDGET_BYTES
        val target = (enhancedBitmapCache.retainedBytes() - excess)
            .coerceAtLeast(PANEL_EBC_MIN_BYTES)
        enhancedBitmapCache.trimToBytes(target)
    }
    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
        "ResultBudget",
        "over budget: before=${before}B after=${estimateRetainedResultBytes()}B " +
            "budget=${PANEL_RESULT_BUDGET_BYTES}B keep=${keep.size} " +
            "freedStrip=${freedStrip}B freedHandoff=${freedHandoff}B " +
            "freedChunk=${freedChunk}B freedPanel=${freedPanel}B " +
            "viewCache=${RECYCLER_VIEW_CACHE_SIZE} " +
            "ebc=${ebcBefore}B->${enhancedBitmapCache.retainedBytes()}B panelMode=$panelModeActive",
    )
}

/** Komiho (2027-01-01): 基线测量 —— 分镜位图账本快照 + 进程内存一行快照（全部走 DiagLog）。 */
internal fun WebtoonViewer.logPanelLedgerSnapshot(where: String) {
    val summary = synchronized(panelBitmapLock) {
        fun ledgerBytes(cache: LinkedHashMap<Int, Bitmap>): Long =
            cache.values.sumOf { if (it.isRecycled) 0L else it.byteCount.toLong() }
        fun setBytes(bitmaps: Collection<Bitmap>): Long =
            bitmaps.sumOf { if (it.isRecycled) 0L else it.byteCount.toLong() }
        "raw=${panelRawCache.size}/${ledgerBytes(panelRawCache)}B " +
            "enhanced=${panelEnhancedCache.size}/${ledgerBytes(panelEnhancedCache)}B " +
            "chunk=${panelChunkCache.size}/${panelChunkCache.values.sumOf { stripBytes(it) }}B " +
            "handoff=${panelHandoffBitmaps.size}/${setBytes(panelHandoffBitmaps.values)}B " +
            "handoffStrip=${panelHandoffStrips.size}/${panelHandoffStrips.values.sumOf { stripBytes(it) }}B " +
            "shared=${holderSharedBitmaps.size}/${setBytes(holderSharedBitmaps)}B " +
            "deferred=${panelDeferredRecycles.size}/${setBytes(panelDeferredRecycles)}B"
    } + " " + enhancedBitmapCache.stats() +
        " retained=${estimateRetainedResultBytes()}B budget=${PANEL_RESULT_BUDGET_BYTES}B"
    eu.kanade.tachiyomi.diagnostic.MemoryDiag.snapshot("panel:$where", summary)
}
