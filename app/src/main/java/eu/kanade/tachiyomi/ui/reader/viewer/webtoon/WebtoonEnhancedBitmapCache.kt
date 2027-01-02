package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage

/**
 * Komiho (2027-01-01): 条漫增强结果缓存（P1#4）。
 *
 * 解决的问题：Coil memory/disk 双 DISABLED + `holder.recycle()` 清守卫 —— 页面滚出
 * view cache 后再回来就是完整重解码 + 重增强。
 *
 * 设计（与 [eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPreparedCache] 同语义）：
 *  - 键 = ReaderPage 身份（章节重载生成新对象，自然失效）+ 视图尺寸桶（旋转/分屏/折叠屏
 *    展开后尺寸变 → 键不同，不会复用错尺寸的位图）+ [enhancementCacheKey] 指纹；
 *  - 字节预算 LRU（accessOrder）；只缓存单图页（普通页/短页，约 20MB 级），单张准入
 *    ≤ budget/2；分块页（整页约 230.9MB）不进本缓存 —— 日志 123754 实证 1GiB 只装 ~4 页、
 *    小于 view cache 的 8 个 holder，顺序阅读命中恒 0；分块页改由更小的 view cache
 *    （[WebtoonViewer] 的 CHUNK_VIEW_CACHE_SIZE）覆盖同页/邻页回退；
 *  - 指纹变化整体作废（旧条目不可能再命中，防死条目占预算）；
 *  - 位图只移除引用、绝不显式 recycle —— 与全项目「Coil 位图靠 GC」约定一致，
 *    避免与仍持有该位图的 holder/SSIV 双回收。
 */
class WebtoonEnhancedBitmapCache(
    private val budgetBytes: Long = defaultBudgetBytes(),
) {
    private data class Key(
        val page: ReaderPage,
        val viewW: Int,
        val viewH: Int,
        val fingerprint: String,
    )

    private data class Entry(
        val bitmap: Bitmap,
        val size: Long,
    )

    private val lock = Any()
    private val map = LinkedHashMap<Key, Entry>(8, 0.75f, true)
    private var bytes = 0L
    private var currentFingerprint: String? = null

    private var hits = 0L
    private var misses = 0L
    private var evictions = 0L

    fun get(page: ReaderPage, viewW: Int, viewH: Int, fingerprint: String): Bitmap? =
        synchronized(lock) {
            syncFingerprintLocked(fingerprint)
            val key = Key(page, viewW, viewH, fingerprint)
            val entry = map[key]
            if (entry == null) {
                misses++
                return@synchronized null
            }
            val bitmap = entry.bitmap
            if (!bitmap.isRecycled) {
                hits++
                bitmap
            } else {
                deadEntryLocked(key, entry)
                misses++
                null
            }
        }

    private fun deadEntryLocked(key: Key, entry: Entry) {
        // 被外部回收（理论上不该发生）：移除死条目，按入缓存时记录的字节数扣账
        // （recycled bitmap 的 byteCount 会变 0，不能现取，否则 bytes 永久虚高）。
        map.remove(key)
        bytes -= entry.size
        eu.kanade.tachiyomi.diagnostic.DiagLog.w(
            "WebtoonEbc",
            "dead entry removed page=${key.page.index} size=${entry.size} bytes=$bytes",
        )
    }

    /** 该位图是否仍被本缓存引用（显式回收前查一次，避免回收掉缓存仍在引用的位图）。 */
    fun contains(bitmap: Bitmap): Boolean = synchronized(lock) {
        map.values.any { it.bitmap === bitmap }
    }

    fun put(page: ReaderPage, viewW: Int, viewH: Int, fingerprint: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val size = bitmap.byteCount.toLong()
        // 单张准入门槛 = 预算的 1/2。
        if (size <= 0L || size > budgetBytes / 2) return
        putEntry(
            Key(page, viewW, viewH, fingerprint),
            Entry(bitmap, size),
        )
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "WebtoonEbc",
            "put page=${page.index} size=${size}B total=${retainedBytes()}B",
        )
    }

    private fun putEntry(key: Key, entry: Entry) {
        synchronized(lock) {
            syncFingerprintLocked(key.fingerprint)
            map.remove(key)?.let { old ->
                bytes -= old.size
            }
            map[key] = entry
            bytes += entry.size
            var evicted = 0
            var evictedBytes = 0L
            val iterator = map.entries.iterator()
            while (bytes > budgetBytes && iterator.hasNext()) {
                val oldest = iterator.next()
                iterator.remove()
                bytes -= oldest.value.size
                evicted++
                evictedBytes += oldest.value.size
                evictions++
            }
            if (evicted > 0) {
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "WebtoonEbc",
                    "put evicted entries=$evicted bytes=${evictedBytes}B total=$bytes",
                )
            }
        }
    }

    /** 指纹变化（改设置）时整体作废；null 基线首次写入指纹。 */
    private fun syncFingerprintLocked(fingerprint: String) {
        if (currentFingerprint == null) {
            currentFingerprint = fingerprint
            return
        }
        if (currentFingerprint != fingerprint) {
            map.clear()
            bytes = 0L
            currentFingerprint = fingerprint
        }
    }

    /** 当前缓存占用的字节数（供统一账本/预算使用）。 */
    fun retainedBytes(): Long = synchronized(lock) { bytes }

    /**
     * Komiho (2027-01-02): P4 —— 按字节裁剪到 [limit]（淘汰最旧条目，只移除引用不 recycle）。
     * 供预算兜底与内存压力路径使用。
     */
    fun trimToBytes(limit: Long) {
        synchronized(lock) {
            if (bytes <= limit) return
            val before = bytes
            var evicted = 0
            val iterator = map.entries.iterator()
            while (bytes > limit && iterator.hasNext()) {
                val entry = iterator.next()
                iterator.remove()
                bytes -= entry.value.size
                evicted++
                evictions++
            }
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "WebtoonEbc",
                "trim limit=${limit}B before=${before}B after=${bytes}B evicted=$evicted",
            )
        }
    }

    /** 遍历所有缓存位图，调用方据此做去重计账。 */
    fun forEachBitmap(action: (Bitmap) -> Unit) {
        val bitmaps = synchronized(lock) { map.values.map { it.bitmap } }
        bitmaps.forEach(action)
    }

    /** 清空全部条目并返回其中的位图（供 viewer.destroy 显式回收，避免 HARDWARE 位图滞留到 GC）。 */
    fun drainAllBitmaps(): List<Bitmap> = synchronized(lock) {
        val out = map.values.map { it.bitmap }
        map.clear()
        bytes = 0L
        out
    }

    /**
     * Komiho (2027-01-01): P1#7 —— 系统内存压力响应（ComponentCallbacks2.onTrimMemory 转入）。
     * RUNNING_LOW(10) 及以上直接清空；RUNNING_MODERATE(5) 砍到一半预算。
     * 缓存条目可重建（代价一次解码+增强），不参与存活竞争。
     */
    fun onTrimMemory(level: Int) {
        synchronized(lock) {
            when {
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                    map.clear()
                    bytes = 0L
                }
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                    val target = budgetBytes / 2
                    val iterator = map.entries.iterator()
                    while (bytes > target && iterator.hasNext()) {
                        val entry = iterator.next()
                        iterator.remove()
                        bytes -= entry.value.size
                        evictions++
                    }
                }
            }
        }
    }

    /** 供 DiagLog 观测的一行统计。 */
    fun stats(): String = synchronized(lock) {
        "ebc=${map.size}/${bytes}B hits=$hits misses=$misses evict=$evictions"
    }

    companion object {
        /**
         * Komiho (2027-01-02): P4 —— 预算 1GiB（仅单图页；分块页不再进本缓存）。
         * 单图页约 20MB 级，1GiB 可驻留数十页，覆盖 view cache 之外的滚动回退；
         * 总驻留量由 WebtoonViewer 统一账本（1.5GB）统筹，超预算时由 [trimToBytes] 兜底收缩。
         */
        private fun defaultBudgetBytes(): Long = 1024L shl 20
    }
}
