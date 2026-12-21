package mihon.core.common.archive

import eu.kanade.tachiyomi.diagnostic.DiagLog

/**
 * Komiho：115 直链**全局单连接闸门**。
 *
 * 115 直链（CDN）限制并发连接：同一时刻只允许 1 个连接，多开直接 403（p115player 实测
 * c=2 实际只允许 1；它的 proxy 靠一个全局 `upstream_lock` 串行化所有上游请求）。
 *
 * Komiho 侧原本只有 [Cloud115RandomAccessSource] 自己的实例 `lock` 保证「单实例内单连接」，
 * 但阅读器并发预取多页、封面后台生成会各开 source/各自 GET —— 多个实例之间失控并发，
 * 这正是打开目录/翻页撞 403 的原因。这里把闸门提到**进程级**，所有直链 GET 统一串行。
 *
 * 只闸「直链 CDN 的 GET」，不闸 API：
 *  - 取链 `/open/ufile/downurl`、列目录/搜索/详情走 proapi.115.com，是不同的域，
 *    且取链侧自带 300ms 全局节流与缓存；
 *  - 若把取链也放进闸内，会白白持闸 300ms，把直链吞吐拖垮。
 * 所以 [withConnection] 只包 `call.execute()` + 读响应体，取链必须在闸外完成。
 *
 * 调用方须保证：进闸前 `newCall` 已拿到 Call 并赋给可 cancel 的字段（阅读器 close 要能
 * 取消在途请求）；闸内不嵌套调用本闸门（当前调用链无嵌套）。
 */
object Cloud115LinkGate {

    private val gate = Object()
    private var inUse = false

    /** 等待超过这个时长就记一条诊断（排查「翻页卡住」用）。 */
    private const val SLOW_WAIT_MS = 2000L

    /**
     * 独占一个 115 直链连接执行 [block]，同一时刻全局只有一个 block 在跑。
     * 必须短握：只包 `execute()` + 读响应体，别把取链/解码/落盘放进来。
     */
    fun <T> withConnection(block: () -> T): T {
        val waited = synchronized(gate) {
            if (!inUse) {
                inUse = true
                0L
            } else {
                val start = System.currentTimeMillis()
                while (inUse) gate.wait()
                inUse = true
                System.currentTimeMillis() - start
            }
        }
        if (waited >= SLOW_WAIT_MS) {
            DiagLog.d("Cloud115LinkGate", "直链连接等待 ${waited}ms（并发被串行，符合 115 单连接约束）")
        }
        return try {
            block()
        } finally {
            synchronized(gate) {
                inUse = false
                gate.notifyAll()
            }
        }
    }
}
