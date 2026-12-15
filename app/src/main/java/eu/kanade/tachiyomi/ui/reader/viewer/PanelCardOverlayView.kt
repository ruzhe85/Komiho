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
 * Komiho: B 方案的分镜卡片浮层。
 *
 * 底图整页保持静止并压暗，当前分镜只在这张卡片内按比例展示；
 * 大格和小格都在同一个舞台里，不再移动整页视口。
 */
internal class PanelCardOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val cardRadius = 14f * density
    private val cardPadding = 10f * density

    private val dimPaint = Paint().apply {
        color = Color.argb(178, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(18, 18, 18)
        style = Paint.Style.FILL
    }
    private val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 14f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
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

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)

        val card = cardRect()
        canvas.drawRoundRect(card, cardRadius, cardRadius, cardPaint)

        val image = bitmap
        val rect = panel
        if (image != null && rect != null) {
            drawPanel(canvas, image, rect, card)
        } else {
            val text = if (pageCount > 0) "加载分镜 $pageIndex / $pageCount" else "加载分镜…"
            val baseline = card.centerY() - (hintPaint.descent() + hintPaint.ascent()) / 2f
            canvas.drawText(text, card.centerX(), baseline, hintPaint)
        }

        canvas.drawRoundRect(card, cardRadius, cardRadius, cardStrokePaint)

        if (pageCount > 0) {
            val label = "$pageIndex / $pageCount"
            val baseline = height - 24f * density
            canvas.drawText(label, width / 2f, baseline, labelPaint)
        }
    }

    private fun drawPanel(canvas: Canvas, image: Bitmap, panel: Panel, card: RectF) {
        val src = Rect(
            (panel.left.coerceIn(0f, 1f) * image.width).toInt(),
            (panel.top.coerceIn(0f, 1f) * image.height).toInt(),
            (panel.right.coerceIn(0f, 1f) * image.width).toInt(),
            (panel.bottom.coerceIn(0f, 1f) * image.height).toInt(),
        )
        if (src.width() <= 0 || src.height() <= 0) return

        val inner = RectF(
            card.left + cardPadding,
            card.top + cardPadding,
            card.right - cardPadding,
            card.bottom - cardPadding,
        )
        if (inner.width() <= 0f || inner.height() <= 0f) return

        val scale = minOf(inner.width() / src.width(), inner.height() / src.height())
        val destWidth = src.width() * scale
        val destHeight = src.height() * scale
        val dest = RectF(
            inner.centerX() - destWidth / 2f,
            inner.centerY() - destHeight / 2f,
            inner.centerX() + destWidth / 2f,
            inner.centerY() + destHeight / 2f,
        )
        canvas.drawBitmap(image, src, dest, bitmapPaint)
    }

    private fun cardRect(): RectF {
        val marginX = width * 0.055f
        val top = height * 0.055f
        val bottom = height * 0.91f
        return RectF(marginX, top, width - marginX, bottom)
    }
}
