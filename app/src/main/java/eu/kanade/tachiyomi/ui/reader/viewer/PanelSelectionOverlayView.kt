package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import eu.kanade.tachiyomi.ui.reader.panel.Panel

/**
 * Komiho: 整页分镜提示层。
 *
 * 只画检测框和编号，不接收点击/滑动；所有前进后退都由底层阅读器处理，
 * 避免在翻页边缘误触分镜框跳到错误格子。
 */
internal class PanelSelectionOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(36, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 12f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val numberBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 0, 0, 0)
        style = Paint.Style.FILL
    }

    private var panels: List<Panel> = emptyList()
    private var imageBounds = RectF()

    init {
        visibility = GONE
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun show(panels: List<Panel>, bounds: RectF) {
        this.panels = panels
        this.imageBounds = RectF(bounds)
        visibility = VISIBLE
        invalidate()
    }

    /** 图片实际显示区域变化（letterbox、布局变化、缩放）时刷新框的位置。 */
    fun updateImageBounds(bounds: RectF) {
        if (visibility != VISIBLE) return
        if (imageBounds == bounds) return
        imageBounds = RectF(bounds)
        invalidate()
    }

    fun hide() {
        panels = emptyList()
        imageBounds = RectF()
        visibility = GONE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (panels.isEmpty() || width <= 0 || height <= 0) return

        val radius = 9f * density
        for ((index, panel) in panels.withIndex()) {
            val rect = panelRect(panel) ?: continue
            canvas.drawRect(rect, fillPaint)
            canvas.drawRect(rect, strokePaint)

            // 编号放在框的左上角内侧，避免挡住画面中心的文字。
            val cx = (rect.left + radius + 3f * density)
                .coerceIn(radius, width - radius)
            val cy = (rect.top + radius + 3f * density)
                .coerceIn(radius, height - radius)
            canvas.drawCircle(cx, cy, radius, numberBackgroundPaint)
            val baseline = cy - (numberPaint.descent() + numberPaint.ascent()) / 2f
            canvas.drawText((index + 1).toString(), cx, baseline, numberPaint)
        }
    }

    private fun panelRect(panel: Panel): RectF? {
        if (imageBounds.width() <= 0f || imageBounds.height() <= 0f) return null
        val imageWidth = imageBounds.width()
        val imageHeight = imageBounds.height()
        val left = imageBounds.left + panel.left.coerceIn(0f, 1f) * imageWidth
        val top = imageBounds.top + panel.top.coerceIn(0f, 1f) * imageHeight
        val right = imageBounds.left + panel.right.coerceIn(0f, 1f) * imageWidth
        val bottom = imageBounds.top + panel.bottom.coerceIn(0f, 1f) * imageHeight
        if (right <= left || bottom <= top) return null
        return RectF(left, top, right, bottom)
    }
}
