package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import eu.kanade.tachiyomi.ui.reader.viewer.PaperPageTexture
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import kotlin.math.max

/** 一条跨页拼接切片：bitmap 是整页解码图，src 是分镜在该页中的像素区域。 */
data class WebtoonPanelRenderSlice(
    val bitmap: Bitmap,
    val src: RectF,
    /** true = 本对象持有的临时解码位图，需要回收；false = 复用 holder 的超分位图。 */
    val owned: Boolean = true,
)

/**
 * 条漫分镜全屏层。
 * 固定按宽度适配；分镜高于屏幕时允许上下拖动查看剩余内容；点击翻格，右上角 × 退出。
 * 不做双击/捏合缩放。
 */
internal class WebtoonPanelOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val exitContentDescription = context.stringResource(MR.strings.panel_card_exit)

    private val backgroundPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        textSize = 13f * scaledDensity
    }
    private val exitBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(105, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val exitIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(235, 235, 235)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
    }

    private var slices: List<WebtoonPanelRenderSlice> = emptyList()
    private var loading = false
    private var scrollY = 0f
    private var contentHeightValue = 0f
    private var exitPressed = false
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var moved = false
    private val srcRect = Rect()
    private val destRect = RectF()

    var backgroundColorProvider: (() -> Int)? = null
    var onTap: ((x: Float, y: Float) -> Unit)? = null
    var onExit: (() -> Unit)? = null

    init {
        visibility = GONE
        isClickable = true
        contentDescription = exitContentDescription
        setWillNotDraw(false)
    }

    fun showLoading() {
        slices = emptyList()
        loading = true
        scrollY = 0f
        contentHeightValue = 0f
        exitPressed = false
        visibility = VISIBLE
        invalidate()
    }

    fun showPanel(newSlices: List<WebtoonPanelRenderSlice>) {
        slices = newSlices
        loading = false
        scrollY = 0f
        contentHeightValue = computeContentHeight()
        exitPressed = false
        visibility = VISIBLE
        invalidate()
    }

    /** 同一分镜内把原图替换为超分图时使用，保持当前滚动位置不跳到顶部。 */
    fun updatePanel(newSlices: List<WebtoonPanelRenderSlice>) {
        slices = newSlices
        loading = false
        contentHeightValue = computeContentHeight()
        scrollY = scrollY.coerceIn(0f, maxScroll())
        visibility = VISIBLE
        invalidate()
    }

    fun hide() {
        slices = emptyList()
        loading = false
        scrollY = 0f
        contentHeightValue = 0f
        exitPressed = false
        visibility = GONE
        invalidate()
    }

    /** 点击翻页时先滚动当前未显示完的分镜；已经到底/到顶才返回 false 让调用方切换分镜。 */
    fun scrollPage(down: Boolean): Boolean {
        val max = maxScroll()
        if (max <= 0f) return false
        val step = (height * 0.85f).coerceAtLeast(1f)
        return if (down) {
            if (scrollY >= max - 0.5f) return false
            scrollY = (scrollY + step).coerceAtMost(max)
            invalidate()
            true
        } else {
            if (scrollY <= 0.5f) return false
            scrollY = (scrollY - step).coerceAtLeast(0f)
            invalidate()
            true
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        contentHeightValue = computeContentHeight()
        scrollY = scrollY.coerceIn(0f, maxScroll())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        backgroundPaint.color = backgroundColorProvider?.invoke() ?: Color.BLACK
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        if (loading) {
            val text = "检测分镜…"
            val baseline = height / 2f - (hintPaint.descent() + hintPaint.ascent()) / 2f
            canvas.drawText(text, width / 2f, baseline, hintPaint)
        } else {
            val totalHeight = contentHeightValue
            var y = if (totalHeight < height) {
                (height - totalHeight) / 2f
            } else {
                -scrollY
            }
            for (slice in slices) {
                val bitmap = slice.bitmap
                if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) continue
                srcRect.set(
                    slice.src.left.toInt().coerceIn(0, bitmap.width - 1),
                    slice.src.top.toInt().coerceIn(0, bitmap.height - 1),
                    slice.src.right.toInt().coerceIn(1, bitmap.width),
                    slice.src.bottom.toInt().coerceIn(1, bitmap.height),
                )
                if (srcRect.width() <= 0 || srcRect.height() <= 0) continue
                val scale = width.toFloat() / srcRect.width()
                val destHeight = srcRect.height() * scale
                destRect.set(0f, y, width.toFloat(), y + destHeight)
                canvas.drawBitmap(bitmap, srcRect, destRect, bitmapPaint)
                y += destHeight
            }
        }
        drawExitButton(canvas)
        PaperPageTexture.drawOver(canvas, width, height)
    }

    private fun drawExitButton(canvas: Canvas) {
        val rect = exitButtonRect()
        exitBgPaint.color = Color.argb(if (exitPressed) 170 else 105, 255, 255, 255)
        canvas.drawRoundRect(rect, 6f * density, 6f * density, exitBgPaint)
        val inset = 7f * density
        canvas.drawLine(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset, exitIconPaint)
        canvas.drawLine(rect.right - inset, rect.top + inset, rect.left + inset, rect.bottom - inset, exitIconPaint)
    }

    private fun exitButtonRect(): RectF {
        val size = 24f * density
        val right = width - 14f * density
        val top = 20f * density
        return RectF(right - size, top, right, top + size)
    }

    private fun computeContentHeight(): Float {
        if (width <= 0) return 0f
        var total = 0f
        for (slice in slices) {
            val bitmap = slice.bitmap
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) continue
            val srcWidth = slice.src.right.toInt().coerceIn(1, bitmap.width) -
                slice.src.left.toInt().coerceIn(0, bitmap.width - 1)
            val srcHeight = slice.src.bottom.toInt().coerceIn(1, bitmap.height) -
                slice.src.top.toInt().coerceIn(0, bitmap.height - 1)
            if (srcWidth <= 0 || srcHeight <= 0) continue
            total += srcHeight * (width.toFloat() / srcWidth)
        }
        return total
    }

    private fun maxScroll(): Float = max(0f, contentHeightValue - height)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                exitPressed = exitButtonRect().contains(x, y)
                if (exitPressed) {
                    invalidate()
                } else {
                    downX = x
                    downY = y
                    lastY = y
                    moved = false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (exitPressed) return true
                val dy = y - lastY
                if (!moved && (kotlin.math.abs(x - downX) > touchSlop || kotlin.math.abs(y - downY) > touchSlop)) {
                    moved = true
                }
                val max = maxScroll()
                if (max > 0f) {
                    scrollY = (scrollY - dy).coerceIn(0f, max)
                    invalidate()
                }
                lastY = y
            }
            MotionEvent.ACTION_UP -> {
                if (exitPressed) {
                    exitPressed = false
                    if (exitButtonRect().contains(x, y)) onExit?.invoke()
                    invalidate()
                } else if (!moved) {
                    onTap?.invoke(x, y)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                exitPressed = false
                moved = false
                invalidate()
            }
        }
        return true
    }
}
