package eu.kanade.tachiyomi.util

/**
 * Komiho (2027-01-02): P2 —— 增强回执的**显式 meta**（取代原全局单例 `EnhanceTimings`）。
 *
 * 旧实现用 `pageIndex: Int` 作全局 key 存「纯计算耗时 / 永久跳过 / 被抢占」三份状态：
 * 不同章节的同号页、holder 与 panel/prewarm 的并发请求会互相覆盖或提前消费；未被消费的
 * 条目要靠 `MAX_PENDING` 上限整表清空。现在 meta 直接挂在 [eu.kanade.tachiyomi.ui.reader.model.ReaderPage]
 * 上（章节重载生成新 Page 对象即自然失效），Coil 请求通过 extras 携带 meta 引用，
 * 解码器/增强器写、显示端读，全程与具体请求一一对应。
 *
 * 语义与旧 `EnhanceTimings` 保持一致：
 *  - [put]（增强成功）会作废同页的 `interrupted` 登记（那页已经算好了，不需要再补算），
 *    但**不碰** `skipped`（skip 的消费方是角标 `takeSkipped`，与本次 put 可能属于同页的
 *    两个并发请求，替它清掉会把「未增强」的图误标成引擎 OK）；
 *  - `take*` 取走即删；
 *  - 「页号无效（-1）」等价于「meta 缺失」：所有写入忽略、所有读取为 false/null。
 */
class EnhanceMeta {

    private var timing: Long? = null
    private var skipped = false
    private var interrupted = false

    /** 登记本页「解码 + 增强实际计算耗时」（已剔除等锁）；同时作废 interrupted。 */
    @Synchronized
    fun put(pureMillis: Long) {
        if (pureMillis < 0) return
        timing = pureMillis
        interrupted = false
    }

    /** 取走该页的耗时（取到即删）。取不到时调用方回退到旧口径。 */
    @Synchronized
    fun takeTiming(): Long? = timing.also { timing = null }

    /** 登记「本页什么都没做（尺寸门 / HARDWARE / 输入已回收），永久跳过」。 */
    @Synchronized
    fun markSkipped() {
        skipped = true
    }

    /** 取走该页的「跳过」标记（取到即删）。 */
    @Synchronized
    fun takeSkipped(): Boolean = skipped.also { skipped = false }

    /** 该页是否有「永久跳过」标记（**只读、不消费**）。 */
    @Synchronized
    fun hasSkipped(): Boolean = skipped

    /** 登记「本页这次被抢占打断了，图没增强」（可重试的降级，停稳后补算用）。 */
    @Synchronized
    fun markInterrupted() {
        interrupted = true
    }

    /** 该页是否「被抢占过」（**只读、不消费**）。 */
    @Synchronized
    fun hasInterrupted(): Boolean = interrupted

    /** 取走该页的「被抢占」登记（取到即删）——补算真正要动手时才调。 */
    @Synchronized
    fun takeInterrupted(): Boolean = interrupted.also { interrupted = false }
}
