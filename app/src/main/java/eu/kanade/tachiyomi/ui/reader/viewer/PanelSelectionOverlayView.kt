package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import eu.kanade.tachiyomi.ui.reader.panel.Panel

/**
 * Komiho: 整页分镜选择层。
 *
 * 页面保持静止，只在页面上画出检测框和编号；点击某个框后才进入对应分镜。
 * 它不负责缩放/移动页面，避免把“选择分镜”做成“镜头乱跑”。
 */
internal class PanelSelectionOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(42, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val selectedStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 196, 0)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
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
    private var selectedIndex = -1
    private var pressed = false
    private var downPanel = -1

    var onPanelSelected: ((Int) -> Unit)? = null

    init {
        visibility = GONE
        isClickable = true
        setWillNotDraw(false)
    }

    fun show(panels: List<Panel>, selected: Int = -1) {
        this.panels = panels
        this.selectedIndex = selected
        visibility = VISIBLE
        invalidate()
    }

    fun hide() {
        panels = emptyList()
        selectedIndex = -1
        pressed = false
        downPanel = -1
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
            canvas.drawRect(
                rect,
                if (index == selectedIndex) selectedStrokePaint else strokePaint,
            )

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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE || panels.isEmpty()) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downPanel = panelAt(event.x, event.y)
                pressed = downPanel >= 0
                return pressed
            }

            MotionEvent.ACTION_MOVE -> {
                if (!pressed) return false
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!pressed) return false
                val index = panelAt(event.x, event.y)
                pressed = false
                downPanel = -1
                if (index >= 0) {
                    selectedIndex = index
                    invalidate()
                    onPanelSelected?.invoke(index)
                    performClick()
                    return true
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                pressed = false
                downPanel = -1
                return false
            }
        }
        return false
    }

    /** 供 Pager 的顶层 tap 处理器判断“这一下是否已经被分镜框接管”。 */
    fun containsPanel(x: Float, y: Float): Boolean {
        return visibility == VISIBLE && panelAt(x, y) >= 0
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun panelAt(x: Float, y: Float): Int {
        // 重叠框必须命中阅读顺序靠前的那一个；反序命中会跳过 2 直接选 3。
        for (index in panels.indices) {
            val rect = panelRect(panels[index]) ?: continue
            if (rect.contains(x, y)) return index
        }
        return -1
    }

    private fun panelRect(panel: Panel): RectF? {
        if (width <= 0 || height <= 0) return null
        val left = panel.left.coerceIn(0f, 1f) * width
        val top = panel.top.coerceIn(0f, 1f) * height
        val right = panel.right.coerceIn(0f, 1f) * width
        val bottom = panel.bottom.coerceIn(0f, 1f) * height
        if (right <= left || bottom <= top) return null
        return RectF(left, top, right, bottom)
    }
}
