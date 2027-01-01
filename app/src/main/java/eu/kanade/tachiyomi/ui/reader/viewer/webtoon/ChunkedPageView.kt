package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks
import kotlin.math.roundToInt

/**
 * Komiho (2027-01-02): P1#5-P2 分块显示视图（方案 B）。
 *
 * 直接消费 [StripChunks]（分段增强产出的竖直分块列表），按 fit-width 把块绘制到视口：
 *  - 只绘制与可见区相交的块（`canvas.clipBounds`），屏外块零绘制；
 *  - 块间在 2x 行坐标系里首尾相接（chunkRows2x 前缀和），以同一比例缩放后天然无缝；
 *  - 高度 = totalRows2x × viewWidth / outWidth（与整图路径的位图宽高比高度同公式）。
 *
 * 视图本身不处理触摸：外层 WebtoonRecyclerView/WebtoonFrame 的缩放/滚动不变
 * （与 SSIV 在条漫模式下的纯画布角色一致）。
 */
class ChunkedPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : View(context, attrs, defStyle) {

    private var chunks: List<android.graphics.Bitmap> = emptyList()
    private var chunkRows2x: List<Int> = emptyList()
    private var outWidth = 0
    private var totalRows2x = 0

    private val paint = Paint().apply {
        isFilterBitmap = true
        isAntiAlias = false
        isDither = false
    }
    private val srcRect = Rect()
    private val dstRect = RectF()

    /** 是否已设置块列表。 */
    fun hasChunks(): Boolean = chunks.isNotEmpty()

    /**
     * 设置块列表。块位图的所有权归调用方（解码器产出、ChunkStripSlot 交接），本视图不回收，
     * 只在 [clear] 时解除引用。
     */
    fun setChunks(strip: StripChunks) {
        chunks = strip.chunks
        chunkRows2x = strip.chunkRows2x
        outWidth = strip.chunks.firstOrNull()?.width ?: 0
        totalRows2x = strip.totalRows2x
        requestLayout()
        invalidate()
    }

    fun clear() {
        chunks = emptyList()
        chunkRows2x = emptyList()
        outWidth = 0
        totalRows2x = 0
        requestLayout()
        invalidate()
    }

    /** 给定条目宽度时的显示高度（供 holder 设置 LayoutParams）。 */
    fun displayHeightFor(viewWidth: Int): Int {
        if (outWidth <= 0 || totalRows2x <= 0 || viewWidth <= 0) return 0
        return (totalRows2x.toLong() * viewWidth / outWidth).toInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (outWidth > 0 && totalRows2x > 0 && w > 0) {
            displayHeightFor(w)
        } else {
            0
        }
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        if (chunks.isEmpty() || outWidth <= 0 || width <= 0) return
        val clip = canvas.clipBounds
        if (clip.isEmpty) return
        val scale = width.toFloat() / outWidth
        var top2x = 0
        for ((i, chunk) in chunks.withIndex()) {
            if (chunk.isRecycled) continue
            // HARDWARE 块只能画在硬件加速画布上；软件画布下跳过（正常阅读路径不会发生）。
            if (chunk.config == android.graphics.Bitmap.Config.HARDWARE && !canvas.isHardwareAccelerated) {
                continue
            }
            val rows2x = chunkRows2x.getOrElse(i) { chunk.height }
            val chunkTopV = top2x * scale
            val chunkBottomV = (top2x + rows2x) * scale
            if (chunkBottomV > clip.top && chunkTopV < clip.bottom) {
                // 可见区间（view px）映射回 2x 行
                val visTop = maxOf(clip.top.toFloat(), chunkTopV)
                val visBottom = minOf(clip.bottom.toFloat(), chunkBottomV)
                val srcTop2x = (((visTop - chunkTopV) / scale).roundToInt()).coerceIn(0, rows2x)
                val srcBottom2x = (((visBottom - chunkTopV) / scale).roundToInt()).coerceIn(srcTop2x, rows2x)
                if (srcBottom2x > srcTop2x) {
                    srcRect.set(0, srcTop2x, outWidth, srcBottom2x)
                    dstRect.set(
                        0f,
                        chunkTopV + srcTop2x * scale,
                        width.toFloat(),
                        chunkTopV + srcBottom2x * scale,
                    )
                    canvas.drawBitmap(chunk, srcRect, dstRect, paint)
                }
            }
            top2x += rows2x
        }
    }
}
