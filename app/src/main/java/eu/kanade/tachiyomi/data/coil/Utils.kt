package eu.kanade.tachiyomi.data.coil

import coil3.Extras
import coil3.getExtra
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Scale
import coil3.size.Size
import coil3.size.isOriginal
import coil3.size.pxOrElse

internal inline fun Size.widthPx(scale: Scale, original: () -> Int): Int {
    return if (isOriginal) original() else width.toPx(scale)
}

internal inline fun Size.heightPx(scale: Scale, original: () -> Int): Int {
    return if (isOriginal) original() else height.toPx(scale)
}

internal fun Dimension.toPx(scale: Scale): Int = pxOrElse {
    when (scale) {
        Scale.FILL -> Int.MIN_VALUE
        Scale.FIT -> Int.MAX_VALUE
    }
}

fun ImageRequest.Builder.cropBorders(enable: Boolean) = apply {
    extras[cropBordersKey] = enable
}

val Options.cropBorders: Boolean
    get() = getExtra(cropBordersKey)

private val cropBordersKey = Extras.Key(default = false)

// Komiho: 深度裁剪边缘 —— 只在 cropBorders 同时为 true 时由解码器消费
// （ImageDecoder.newInstance 的 aggressiveCrop），单独为 true 无效果。
fun ImageRequest.Builder.cropBordersAggressive(enable: Boolean) = apply {
    extras[cropBordersAggressiveKey] = enable
}

val Options.cropBordersAggressive: Boolean
    get() = getExtra(cropBordersAggressiveKey)

private val cropBordersAggressiveKey = Extras.Key(default = false)

fun ImageRequest.Builder.customDecoder(enable: Boolean) = apply {
    extras[customDecoderKey] = enable
}

val Options.customDecoder: Boolean
    get() = getExtra(customDecoderKey)

private val customDecoderKey = Extras.Key(default = false)

// MihonSY: signal the decoder to run Lanczos3 enhancement on the decoded bitmap.
fun ImageRequest.Builder.enhanced(enable: Boolean) = apply {
    extras[enhancedKey] = enable
}

val Options.enhanced: Boolean
    get() = getExtra(enhancedKey)

private val enhancedKey = Extras.Key(default = false)

// Komiho: 诊断用 —— 标记该请求来自「预载（prewarm）」还是「当前页 holder」。
// PagerPagePreparer 是唯一会置 true 的地方；其余（ReaderPageImageView）保持默认 false。
fun ImageRequest.Builder.prewarm(enable: Boolean) = apply {
    extras[prewarmKey] = enable
}

val Options.prewarm: Boolean
    get() = getExtra(prewarmKey)

private val prewarmKey = Extras.Key(default = false)

// Komiho (2027-01-01): 诊断用 —— 分镜增强 worker 的 Coil 请求单独标记，日志里
// Waifu2xTiming 的 from= 得以区分「panel#N」与 holder#N / prewarm#N
// （基线排查时 from=holder#N 混着 panel worker 的推理，导致重复推理来源只能反推）。
fun ImageRequest.Builder.panelDecode(enable: Boolean) = apply {
    extras[panelDecodeKey] = enable
}

val Options.panelDecode: Boolean
    get() = getExtra(panelDecodeKey)

private val panelDecodeKey = Extras.Key(default = false)

// Komiho: 诊断用 —— 请求所属页的序号（-1 = 未知），用于判断并发请求是否落在同一页。
fun ImageRequest.Builder.pageIndex(index: Int) = apply {
    extras[pageIndexKey] = index
}

val Options.pageIndex: Int
    get() = getExtra(pageIndexKey)

private val pageIndexKey = Extras.Key(default = -1)

// Komiho: webtoon「原始尺寸」模式 —— 页面按 1:1 显示（无缩小），AI 面积回缩不应触发
// （回缩会把 1:1 显示的图永久降到屏宽，细节丢失且无防摩尔纹收益）。
// ReaderPageImageView 按 Config.minimumScaleType 置位；PagerPreparedCache 走默认 false。
fun ImageRequest.Builder.originalSizeDisplay(enable: Boolean) = apply {
    extras[originalSizeDisplayKey] = enable
}

val Options.originalSizeDisplay: Boolean
    get() = getExtra(originalSizeDisplayKey)

private val originalSizeDisplayKey = Extras.Key(default = false)

// Komiho (2027-01-02): P1#5-P2 分块显示 —— 解码器对满足门控的超长页产出块列表，直接写进
// per-request 的 [ChunkStripSlot]（RPIV 在 onSuccess 取走）。随请求携带、与 holder 一一
// 对应：不需要全局键/指纹/LRU，并发多页解码也不会互相顶掉；槽里为空 = 未命中门控或失败，
// 此时 Coil 结果走普通整图路径，显示层照常处理。
class ChunkStripSlot {
    @Volatile
    var chunks: eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks? = null
}

fun ImageRequest.Builder.chunkStripSlot(slot: ChunkStripSlot?) = apply {
    if (slot != null) extras[chunkStripSlotKey] = slot
}

val Options.chunkStripSlot: ChunkStripSlot?
    get() = getExtra(chunkStripSlotKey)

private val chunkStripSlotKey = Extras.Key<ChunkStripSlot?>(default = null)

// Komiho (2027-01-02): P2 —— 增强回执的显式 meta（挂在 ReaderPage 上，见 EnhanceMeta）。
// 解码器/增强器把「纯计算耗时 / skip / interrupted」写进它，显示端按同一 meta 读，
// 取代旧全局单例 EnhanceTimings（按页号串号/残留）。meta == null（页号无效 -1）时
// 全部写入忽略、读取为空，语义与旧实现一致。
fun ImageRequest.Builder.enhanceMeta(meta: eu.kanade.tachiyomi.util.EnhanceMeta?) = apply {
    if (meta != null) extras[enhanceMetaKey] = meta
}

val Options.enhanceMeta: eu.kanade.tachiyomi.util.EnhanceMeta?
    get() = getExtra(enhanceMetaKey)

private val enhanceMetaKey = Extras.Key<eu.kanade.tachiyomi.util.EnhanceMeta?>(default = null)
