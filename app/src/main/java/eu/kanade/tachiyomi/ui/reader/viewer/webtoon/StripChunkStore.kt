package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks

/**
 * Komiho (2027-01-02): P1#5-P2 分块结果的过程级存储 —— 解码器产出、显示层（ChunkedPageView）
 * 与后续 ebc 分块键（P4）共用。分镜（panel）不消费本存储：收编跳过 chunk 页，分镜走自己的
 * 解码/增强路径（P3 再做分镜按块映射）。
 *
 * 键 = 调用方提供的稳定页键（建议 `chapterId:index`，跨章不冲突）；值 = 块列表 + 产出时
 * 的增强指纹（设置变更后旧块失效）。LRU 保留最近 [MAX_ENTRIES] 页：每页块数
 * = totalRows2x / CHUNK_MAX_ROWS（≈5 块 × ≤40MB ≈ 200MB/页），2 页 ≈ 400MB —— P4 接入
 * 统一字节账本后按视口驻留进一步收敛；滚出保留窗的页重进时重走解码+增强（P4 前的代价）。
 */
object StripChunkStore {

    private data class Entry(val chunks: StripChunks, val fingerprint: String)

    private const val MAX_ENTRIES = 2

    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
            size > MAX_ENTRIES
    }

    /** 存入（覆盖同键旧值；LRU 淘汰最旧页）。 */
    @Synchronized
    fun put(pageKey: String, chunks: StripChunks, fingerprint: String) {
        entries[pageKey] = Entry(chunks, fingerprint)
    }

    /** 取出（指纹不一致视为失效返回 null；命中会刷新 LRU）。 */
    @Synchronized
    fun get(pageKey: String, fingerprint: String): StripChunks? {
        val entry = entries[pageKey] ?: return null
        if (entry.fingerprint != fingerprint) return null
        return entry.chunks.takeUnless { it.chunks.any { chunk -> chunk.isRecycled } }
    }

    /** 是否存在指定页的有效块（不刷新 LRU）。 */
    @Synchronized
    fun has(pageKey: String, fingerprint: String): Boolean = get(pageKey, fingerprint) != null

    @Synchronized
    fun clear(pageKey: String) {
        entries.remove(pageKey)
    }

    @Synchronized
    fun clearAll() {
        entries.clear()
    }
}
