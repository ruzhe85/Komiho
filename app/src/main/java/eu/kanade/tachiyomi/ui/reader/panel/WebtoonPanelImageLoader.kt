package eu.kanade.tachiyomi.ui.reader.panel

import android.graphics.Bitmap
import eu.kanade.tachiyomi.data.coil.TachiyomiImageDecoder
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import tachiyomi.decoder.ImageDecoder
import java.io.ByteArrayInputStream
import kotlin.math.max

/** 条漫分镜检测/卡片显示用的页面解码器；与页漫卡片一样统一走 displayProfile 与裁边参数。 */
object WebtoonPanelImageLoader {

    private const val PREVIEW_MAX_SAMPLE_EDGE = 4096
    /** 显示用解码的宽度上限；条漫长图只按宽度采样，绝不用高度约束采样率。 */
    private const val DISPLAY_MAX_WIDTH = 2048

    /** 把已解码的最终位图（如超分图）缩成白边检测用的预览图；宽高不足时原样返回。 */
    fun scalePreview(bitmap: Bitmap): Bitmap? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val targetWidth = WebtoonPanelDetector.PREVIEW_WIDTH
        if (bitmap.width == targetWidth) return bitmap
        val targetHeight = max(1, (bitmap.height.toLong() * targetWidth / bitmap.width).toInt())
        return runCatching {
            Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        }.getOrNull()
    }

    fun loadPreview(
        page: ReaderPage,
        cropBorders: Boolean,
        cropBordersAggressive: Boolean,
    ): Bitmap? = runCatching {
        val bytes = readBytes(page) ?: return@runCatching null
        val decoder = ImageDecoder.newInstance(
            ByteArrayInputStream(bytes),
            cropBorders,
            cropBorders && cropBordersAggressive,
            TachiyomiImageDecoder.displayProfile,
        ) ?: return@runCatching null
        try {
            if (decoder.width <= 0 || decoder.height <= 0) return@runCatching null
            var sampleSize = 1
            while (decoder.width / sampleSize > WebtoonPanelDetector.PREVIEW_WIDTH * 2 ||
                max(decoder.width, decoder.height) / sampleSize > PREVIEW_MAX_SAMPLE_EDGE
            ) {
                sampleSize *= 2
            }
            val decoded = decoder.decode(sampleSize = sampleSize) ?: return@runCatching null
            val targetWidth = WebtoonPanelDetector.PREVIEW_WIDTH
            if (decoded.width == targetWidth) {
                decoded
            } else {
                val targetHeight = max(1, (decoded.height.toLong() * targetWidth / decoded.width).toInt())
                val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
                if (scaled !== decoded) decoded.recycle()
                scaled
            }
        } finally {
            runCatching { decoder.recycle() }
        }
    }.getOrNull()

    fun loadDisplayPage(
        page: ReaderPage,
        cropBorders: Boolean,
        cropBordersAggressive: Boolean,
        targetWidth: Int,
    ): Bitmap? = runCatching {
        val bytes = readBytes(page) ?: return@runCatching null
        val decoder = ImageDecoder.newInstance(
            ByteArrayInputStream(bytes),
            cropBorders,
            cropBorders && cropBordersAggressive,
            TachiyomiImageDecoder.displayProfile,
        ) ?: return@runCatching null
        try {
            if (decoder.width <= 0 || decoder.height <= 0) return@runCatching null
            // 条漫按宽度适配显示：采样只由宽度决定，且不能把宽度降到显示宽度以下，
            // 否则又窄又长的整页图会把宽度压成极小值，分镜放大后必然模糊。
            val minWidth = targetWidth.coerceAtLeast(1)
            var sampleSize = 1
            while (
                decoder.width / (sampleSize * 2) >= minWidth &&
                decoder.width / sampleSize > DISPLAY_MAX_WIDTH
            ) {
                sampleSize *= 2
            }
            decoder.decode(sampleSize = sampleSize)
        } finally {
            runCatching { decoder.recycle() }
        }
    }.getOrNull()

    private fun readBytes(page: ReaderPage): ByteArray? {
        val streamFn = page.stream ?: return null
        return streamFn().use { it.readBytes() }
    }
}
