package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage

/**
 * Komiho (2027-01-01): 条漫增强结果缓存（P1#4）。
 *
 * 解决的问题：Coil memory/disk 双 DISABLED + `holder.recycle()` 清守卫 —— 页面滚出
 * view cache（或分镜交接未覆盖）后再回来就是完整重解码 + 重增强。基线日志实证：22 页
 * 39 次推理，17 次重复（44%），单次 QNN 推理 ~275ms。
 *
 * 设计（与 [eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPreparedCache] 同语义）：
 *  - 键 = ReaderPage 身份（章节重载生成新对象，自然失效）+ 视图尺寸桶（旋转/分屏/折叠屏
 *    展开后尺寸变 → 键不同，不会复用错尺寸的位图）+ [enhancementCacheKey] 指纹；
 *  - 字节预算 LRU（accessOrder）：条漫增强图 22.5MB 级，按字节计而非「张数」；
 *  - 准入：只存真增强的终态位图（由调用方判定）；单张超过预算 1/2 的不存（防一张吃光预算）；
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
            val bitmap = entry?.bitmap
            if (bitmap != null && !bitmap.isRecycled) {
                hits++
                bitmap
            } else {
                if (entry != null) {
                    // 被外部回收（理论上不该发生）：移除死条目，按入缓存时记录的字节数扣账
                    // （recycled bitmap 的 byteCount 会变 0，不能现取，否则 bytes 永久虚高）。
                    map.remove(key)
                    bytes -= entry.size
                    eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                        "WebtoonEbc",
                        "dead entry removed page=${key.page.index} size=${entry.size} bytes=$bytes",
                    )
                }
                misses++
                null
            }
        }

    /** 该位图是否仍被本缓存引用（分镜侧显式回收前查一次，避免回收掉缓存仍在引用的位图）。 */
    fun contains(bitmap: Bitmap): Boolean = synchronized(lock) {
        map.values.any { it.bitmap === bitmap }
    }

    fun put(page: ReaderPage, viewW: Int, viewH: Int, fingerprint: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val size = bitmap.byteCount.toLong()
        // 单张准入门槛 = 预算的 1/2：保证常见的 22.5MB 单页在 64MiB 预算下也能入缓存（能存 2 张）。
        if (size <= 0L || size > budgetBytes / 2) return
        synchronized(lock) {
            syncFingerprintLocked(fingerprint)
            val key = Key(page, viewW, viewH, fingerprint)
            map.remove(key)?.let { old ->
                bytes -= old.size
            }
            map[key] = Entry(bitmap, size)
            bytes += size
            val iterator = map.entries.iterator()
            while (bytes > budgetBytes && iterator.hasNext()) {
                val entry = iterator.next()
                iterator.remove()
                bytes -= entry.value.size
                evictions++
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
         * 预算：堆上限的 1/4，钳制在 [64MiB, 128MiB]（下限 64MiB 保证 22.5MB 单页至少能存 2 张）。
         * 条漫增强图是 HARDWARE 位图（GPU 内存），峰值开销在解码瞬间而不在缓存驻留，故可放宽。
         */
        private fun defaultBudgetBytes(): Long {
            val quarter = Runtime.getRuntime().maxMemory() / 4
            return quarter.coerceIn(64L shl 20, 128L shl 20)
        }
    }
}
