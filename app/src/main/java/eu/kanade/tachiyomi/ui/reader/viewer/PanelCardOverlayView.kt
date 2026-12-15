package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import eu.kanade.tachiyomi.ui.reader.panel.Panel

/**
 * Komiho: B2 全屏分镜舞台。
 *
 * 底图整页隐藏，当前分镜按“宽度铺满屏幕”显示；竖长格在规划阶段已经拆段，
 * 这里只负责把当前段尽可能放大到屏幕宽度。
 */
internal class PanelCardOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val labelHeight = 30f * density

    private val backgroundPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 14f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
    }

    private var bitmap: Bitmap? = null
    private var panel: Panel? = null
    private var pageIndex = 0
    private var pageCount = 0

    init {
        visibility = GONE
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun show(bitmap: Bitmap?, panel: Panel, index: Int, total: Int) {
        this.bitmap = bitmap?.takeIf { !it.isRecycled }
        this.panel = panel
        this.pageIndex = index
        this.pageCount = total
        visibility = VISIBLE
        invalidate()
    }

    fun hide() {
        bitmap = null
        panel = null
        pageIndex = 0
        pageCount = 0
        visibility = GONE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        val stage = stageRect()
        val image = bitmap
        val rect = panel
        if (image != null && rect != null) {
            drawPanel(canvas, image, rect, stage)
        } else {
            val text = if (pageCount > 0) "加载分镜 $pageIndex / $pageCount" else "加载分镜…"
            val baseline = stage.centerY() - (hintPaint.descent() + hintPaint.ascent()) / 2f
            canvas.drawText(text, stage.centerX(), baseline, hintPaint)
        }

        if (pageCount > 0) {
            val label = "$pageIndex / $pageCount"
            val baseline = height - 12f * density
            canvas.drawText(label, width / 2f, baseline, labelPaint)
        }
    }

    private fun drawPanel(canvas: Canvas, image: Bitmap, panel: Panel, stage: RectF) {
        val src = Rect(
            (panel.left.coerceIn(0f, 1f) * image.width).toInt(),
            (panel.top.coerceIn(0f, 1f) * image.height).toInt(),
            (panel.right.coerceIn(0f, 1f) * image.width).toInt(),
            (panel.bottom.coerceIn(0f, 1f) * image.height).toInt(),
        )
        if (src.width() <= 0 || src.height() <= 0) return

        // 优先铺满屏幕宽度；极端例外（拆到上限仍然过高）才回退完整 contain，避免裁掉内容。
        val widthScale = stage.width() / src.width()
        val heightScale = stage.height() / src.height()
        val scale = if (src.height() * widthScale > stage.height()) {
            minOf(widthScale, heightScale)
        } else {
            widthScale
        }
        val destWidth = src.width() * scale
        val destHeight = src.height() * scale
        val top = if (destHeight >= stage.height()) {
            stage.top
        } else {
            stage.centerY() - destHeight / 2f
        }
        val dest = RectF(
            stage.centerX() - destWidth / 2f,
            top,
            stage.centerX() + destWidth / 2f,
            top + destHeight,
        )
        canvas.drawBitmap(image, src, dest, bitmapPaint)
    }

    private fun stageRect(): RectF {
        return RectF(0f, 0f, width.toFloat(), (height - labelHeight).coerceAtLeast(1f))
    }
}
