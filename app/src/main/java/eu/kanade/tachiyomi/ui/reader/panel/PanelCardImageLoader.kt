package eu.kanade.tachiyomi.ui.reader.panel

import android.graphics.Bitmap
import eu.kanade.tachiyomi.data.coil.TachiyomiImageDecoder
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPreparedPage
import tachiyomi.decoder.ImageDecoder
import kotlin.math.max

/**
 * Komiho: 为分镜卡片解一张“最终显示内容”的页面位图。
 * 增强页直接复用已经解码好的位图；普通页从最终 source 解码一份，避免卡片裁小格时糊。
 */
internal object PanelCardImageLoader {

    data class Loaded(
        val bitmap: Bitmap,
        val owned: Boolean,
    )

    fun load(
        prepared: PagerPreparedPage,
        cropBorders: Boolean,
        cropBordersAggressive: Boolean,
        maxEdge: Int = 1920,
    ): Loaded? {
        prepared.decodedBitmap?.takeIf { !it.isRecycled }?.let {
            return Loaded(it, owned = false)
        }
        if (prepared.isAnimated) return null
        if (prepared.source.buffer.size <= 0L) return null

        return runCatching {
            val source = prepared.source.peek()
            val decoder = ImageDecoder.newInstance(
                source.inputStream(),
                cropBorders,
                cropBorders && cropBordersAggressive,
                TachiyomiImageDecoder.displayProfile,
            ) ?: return@runCatching null
            try {
                if (decoder.width <= 0 || decoder.height <= 0) return@runCatching null
                var sampleSize = 1
                while (max(decoder.width, decoder.height) / sampleSize > maxEdge) {
                    sampleSize *= 2
                }
                val bitmap = decoder.decode(sampleSize = sampleSize)
                    ?: return@runCatching null
                Loaded(bitmap, owned = true)
            } finally {
                runCatching { decoder.recycle() }
            }
        }.getOrNull()
    }
}
