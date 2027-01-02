package eu.kanade.tachiyomi.data.coil

import android.content.Context
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Size
import coil3.size.SizeResolver
import eu.kanade.tachiyomi.util.waifu2x.Waifu2x
import okio.BufferedSource

/**
 * Komiho (2027-01-02): P1#6-⑤ 三路解码合一 —— 条漫「增强解码」的统一请求构建入口。
 *
 * 此前三条路径各自拼 `ImageRequest`（holder 现场解码 / 分块显示 / 分镜补算），参数
 * （enhanced / customDecoder / originalSizeDisplay / pageIndex / chunkStripSlot / 裁边 /
 * 缓存策略 / crossfade）逐一复制，任何一处改动都要同步三份，历史上已多次因此产生
 * 参数漂移与覆盖缺口（如分镜补算不写 ebc）。现在三条路径共用本入口构建请求：
 *  - holder：[eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView] 的 Coil 分支
 *  - 分镜补算：WebtoonViewer.decodePanelEnhancedPage
 *  - 分块显示：嵌在同一条解码链里（chunkStripSlot 门控由调用方按 originalSize 决定）
 *
 * 调用方拿到 [ImageRequest.Builder] 后自行补差异化部分（target / execute、尺寸解析方式）。
 */
data class WebtoonDecodeRequestParams(
    val source: BufferedSource,
    val pageIndex: Int,
    /** 真增强语义：enhancementMode != 0 且该页未 skipEnhance。 */
    val enhanced: Boolean,
    /** 原始尺寸显示（1:1）——不下调面积回缩、不走分块槽。 */
    val originalSizeDisplay: Boolean,
    val cropBorders: Boolean,
    val cropBordersAggressive: Boolean,
    /** 分镜补算来源标记（诊断日志 from=panel#N）；holder 路径保持 false。 */
    val panelDecode: Boolean = false,
    /** holder 路径的视图尺寸解析（ViewSizeResolver）。 */
    val sizeResolver: SizeResolver? = null,
    /** 分镜补算的固定解码尺寸。 */
    val size: Size? = null,
    /** 分块槽（超长页产出块列表）；null = 不分块（原始尺寸 / 非条漫）。 */
    val chunkSlot: ChunkStripSlot? = null,
    /** 增强回执显式 meta（挂 ReaderPage 上）；null = 页号无效，解码器不登记回执。 */
    val enhanceMeta: eu.kanade.tachiyomi.util.EnhanceMeta? = null,
)

fun webtoonDecodeRequestBuilder(
    context: Context,
    params: WebtoonDecodeRequestParams,
): ImageRequest.Builder {
    return ImageRequest.Builder(context)
        .data(params.source)
        // Komiho: Coil memory/disk 双 DISABLED —— 增强结果缓存走应用内 ebc，不走 Coil 缓存。
        .memoryCachePolicy(CachePolicy.DISABLED)
        .diskCachePolicy(CachePolicy.DISABLED)
        .enhanced(params.enhanced)
        .customDecoder(true)
        .originalSizeDisplay(params.originalSizeDisplay)
        .pageIndex(params.pageIndex)
        .panelDecode(params.panelDecode)
        .chunkStripSlot(params.chunkSlot)
        .enhanceMeta(params.enhanceMeta)
        .also { builder ->
            params.sizeResolver?.let { builder.size(it) }
            params.size?.let { builder.size(it) }
        }
        .precision(Precision.INEXACT)
        .cropBorders(params.cropBorders)
        .cropBordersAggressive(params.cropBordersAggressive)
        .crossfade(false)
}

/**
 * 增强解码结果回执的统一口径：skip / timing / aborted 三态从同一处消费，
 * holder（角标 + onDecodeCompleted）与分镜补算（状态角标 / PanelEnhancedDecode）共用。
 */
data class WebtoonDecodeOutcome(
    /** 真增强过（或登记为 skip——「跳过」也算终态，角标显示 SKIP 而非 CPU OK）。 */
    val enhanced: Boolean,
    val skipped: Boolean,
    /** 被抢占打断：无成功计时、无 skip 标记，但有打断记录。 */
    val aborted: Boolean,
    /** 解码 + 增强的实际计算耗时（剔除等锁）；null = 无成功计时。 */
    val timingMillis: Long?,
)

fun consumeWebtoonDecodeOutcome(
    pageIndex: Int,
    meta: eu.kanade.tachiyomi.util.EnhanceMeta?,
): WebtoonDecodeOutcome {
    // Komiho (2027-01-02): P2 —— meta 挂 ReaderPage；null（页号无效 -1）时三态全空，
    // 与旧全局 EnhanceTimings 对 -1 的忽略行为一致。
    val skipped = meta?.takeSkipped() == true
    val timing = meta?.takeTiming()
    // Komiho (2026-10-16): 判据加上应用层登记（EnhanceMeta.hasInterrupted，由增强器在
    // 抢占当场写入、按页保留）——原生那一个单槽会被下一次推理清掉。这里只读不消费：
    // hasInterrupted 保留，供 holder 的停顿补算兜底继续使用。
    val aborted = !skipped && timing == null &&
        (meta?.hasInterrupted() == true || Waifu2x.wasAborted(pageIndex))
    return WebtoonDecodeOutcome(
        enhanced = timing != null || skipped,
        skipped = skipped,
        aborted = aborted,
        timingMillis = timing,
    )
}
