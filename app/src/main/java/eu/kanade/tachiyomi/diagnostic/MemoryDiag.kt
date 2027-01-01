package eu.kanade.tachiyomi.diagnostic

import android.os.Debug

/**
 * Komiho (2027-01-01): 条漫阅读器优化 P0 基线测量 —— 进程内存一行快照。
 *
 * 全部走 [DiagLog]（导出诊断日志可见）。改造前先靠它采出真机基线
 * （每页解码 / 分镜进出 / 分镜位图账本），后续 P1 各项改造以同一口径对比。
 */
object MemoryDiag {

    fun snapshot(where: String, extra: String = "") {
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        DiagLog.d(
            "MemoryDiag",
            "where=$where pss=${mi.totalPss}K nativePD=${mi.nativePrivateDirty}K " +
                "dalvikPD=${mi.dalvikPrivateDirty}K${if (extra.isEmpty()) "" else " $extra"}",
        )
    }
}
