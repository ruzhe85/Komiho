package eu.kanade.tachiyomi.ui.reader.panel

import android.graphics.Bitmap
import eu.kanade.tachiyomi.data.coil.TachiyomiImageDecoder
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPreparedPage
import tachiyomi.decoder.ImageDecoder
import kotlin.math.max

/**
 * 分镜检测预览图与卡片位图必须使用同一解码上限，否则开启裁边时两次解码的
 * 裁切边界可能不同，小格会按偏移后的坐标被裁掉边缘。
 */
internal const val PANEL_IMAGE_MAX_EDGE = 1920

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
        /** 检测时解码的预览位图；传入后所有权归调用方，不再重复解码。 */
        sharedBitmap: Bitmap? = null,
        maxEdge: Int = PANEL_IMAGE_MAX_EDGE,
    ): Loaded? {
        prepared.decodedBitmap?.takeIf { !it.isRecycled }?.let { decoded ->
            if (sharedBitmap != null && sharedBitmap !== decoded) runCatching { sharedBitmap.recycle() }
            return Loaded(decoded, owned = false)
        }
        if (prepared.isAnimated) {
            sharedBitmap?.let { runCatching { it.recycle() } }
            return null
        }
        sharedBitmap?.takeIf { !it.isRecycled }?.let {
            return Loaded(it, owned = true)
        }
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
