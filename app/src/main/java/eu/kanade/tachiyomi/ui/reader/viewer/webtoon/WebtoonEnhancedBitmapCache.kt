package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.MihonSyEnhancer

/**
 * Komiho (2027-01-01): 条漫增强结果缓存（P1#4）。
 *
 * 解决的问题：Coil memory/disk 双 DISABLED + `holder.recycle()` 清守卫 —— 页面滚出
 * view cache（或分镜交接未覆盖）后再回来就是完整重解码 + 重增强。基线日志实证：22 页
 * 39 次推理，17 次重复（44%），单次 QNN 推理 ~275ms。
 *
 * 设计（与 [eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPreparedCache] 同语义）：
 *  - 键 = ReaderPage 身份（章节重载生成新对象，自然失效）+ 结果类别（单图 / 分块列表）
 *    + 视图尺寸桶（旋转/分屏/折叠屏展开后尺寸变 → 键不同，不会复用错尺寸的位图）
 *    + [enhancementCacheKey] 指纹；
 *  - 字节预算 LRU（accessOrder）：条漫增强图 22.5MB 级，分块页整页约 230.9MB，按字节计而非
 *    「张数」；单图准入 ≤ budget/2，分块列表准入 ≤ budget（块本身已有 CHUNK_MAX_BYTES 硬上限）；
 *  - 指纹变化整体作废（旧条目不可能再命中，防死条目占预算）；
 *  - 位图只移除引用、绝不显式 recycle —— 与全项目「Coil 位图靠 GC」约定一致，
 *    避免与仍持有该位图的 holder/SSIV 双回收。
 */
class WebtoonEnhancedBitmapCache(
    private val budgetBytes: Long = defaultBudgetBytes(),
) {
    private data class Key(
        val page: ReaderPage,
        /** 0 = 普通单图；1 = 分块列表（[Entry.strip]）。 */
        val kind: Int,
        val viewW: Int,
        val viewH: Int,
        val fingerprint: String,
    )

    private data class Entry(
        val bitmap: Bitmap?,
        val strip: MihonSyEnhancer.StripChunks?,
        val size: Long,
    ) {
        fun containsBitmap(target: Bitmap): Boolean =
            bitmap === target || strip?.chunks?.any { it === target } == true

        fun forEachBitmap(action: (Bitmap) -> Unit) {
            bitmap?.let(action)
            strip?.chunks?.forEach(action)
        }
    }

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
            val key = Key(page, KIND_BITMAP, viewW, viewH, fingerprint)
            val entry = map[key]
            if (entry == null) {
                misses++
                return@synchronized null
            }
            val bitmap = entry.bitmap
            if (bitmap != null && !bitmap.isRecycled) {
                hits++
                bitmap
            } else {
                deadEntryLocked(key, entry)
                misses++
                null
            }
        }

    /** 分块列表命中：整页所有块都还在才算命中。 */
    fun getChunks(page: ReaderPage, viewW: Int, viewH: Int, fingerprint: String): MihonSyEnhancer.StripChunks? =
        synchronized(lock) {
            syncFingerprintLocked(fingerprint)
            val key = Key(page, KIND_CHUNKS, viewW, viewH, fingerprint)
            val entry = map[key]
            if (entry == null) {
                misses++
                return@synchronized null
            }
            val strip = entry.strip
            if (strip != null && strip.chunks.isNotEmpty() && strip.chunks.none { it.isRecycled }) {
                hits++
                strip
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
            "dead entry removed page=${key.page.index} kind=${key.kind} size=${entry.size} bytes=$bytes",
        )
    }

    /** 该位图是否仍被本缓存引用（分镜侧显式回收前查一次，避免回收掉缓存仍在引用的位图）。 */
    fun contains(bitmap: Bitmap): Boolean = synchronized(lock) {
        map.values.any { it.containsBitmap(bitmap) }
    }

    fun put(page: ReaderPage, viewW: Int, viewH: Int, fingerprint: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val size = bitmap.byteCount.toLong()
        // 单张准入门槛 = 预算的 1/2。
        if (size <= 0L || size > budgetBytes / 2) return
        putEntry(
            Key(page, KIND_BITMAP, viewW, viewH, fingerprint),
            Entry(bitmap, null, size),
        )
    }

    /** 分块列表入缓存（整页按一个条目计账，LRU 淘汰时整页一起走，避免半页命中）。 */
    fun putChunks(
        page: ReaderPage,
        viewW: Int,
        viewH: Int,
        fingerprint: String,
        strip: MihonSyEnhancer.StripChunks,
    ) {
        if (strip.chunks.isEmpty() || strip.chunks.any { it.isRecycled }) return
        val size = strip.chunks.sumOf { it.byteCount.toLong() }
        // 分块列表准入 ≤ 整份预算（单块本身受 CHUNK_MAX_BYTES 硬上限约束）。
        if (size <= 0L) return
        if (size > budgetBytes) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                "WebtoonEbc",
                "skip putChunks page=${page.index} chunks=${strip.chunks.size} size=${size}B budget=${budgetBytes}B",
            )
            return
        }
        putEntry(
            Key(page, KIND_CHUNKS, viewW, viewH, fingerprint),
            Entry(null, strip, size),
        )
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "WebtoonEbc",
            "putChunks page=${page.index} chunks=${strip.chunks.size} size=${size}B total=${retainedBytes()}B",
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

    /** 当前缓存占用的字节数（供分镜统一账本/预算使用）。 */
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

    /** 遍历所有缓存位图（含分块列表的块），调用方据此做去重计账。 */
    fun forEachBitmap(action: (Bitmap) -> Unit) {
        val bitmaps = synchronized(lock) {
            val out = ArrayList<Bitmap>()
            for (entry in map.values) entry.forEachBitmap { out += it }
            out
        }
        bitmaps.forEach(action)
    }

    /** 清空全部条目并返回其中的位图（供 viewer.destroy 显式回收，避免 HARDWARE 位图滞留到 GC）。 */
    fun drainAllBitmaps(): List<Bitmap> = synchronized(lock) {
        val out = ArrayList<Bitmap>()
        for (entry in map.values) entry.forEachBitmap { out += it }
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
        private const val KIND_BITMAP = 0
        private const val KIND_CHUNKS = 1

        /**
         * Komiho (2027-01-02): P4 —— 预算 1GiB。分块页整页约 230.9MB（实测 230,889,472B），
         * 512MiB 只装得下 2 页，顺序阅读时每次 putChunks 都触发淘汰、命中率恒 0；1GiB 可驻留
         * 约 4 页，覆盖当前屏附近回滚。总驻留量由 WebtoonViewer 统一账本（1.5GB）统筹，
         * 本缓存超预算时由 [trimToBytes] 兜底收缩。
         */
        private fun defaultBudgetBytes(): Long = 1024L shl 20
    }
}
