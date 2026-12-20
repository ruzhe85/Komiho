package eu.kanade.tachiyomi.ui.reader.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import eu.kanade.tachiyomi.ui.reader.panel.Panel
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import kotlin.math.max

/**
 * Komiho: B2 全屏分镜舞台。
 *
 * 底图整页隐藏，当前分镜按“宽度铺满屏幕”显示；双击在“分镜窗适配”和
 * “图片实际 1:1（位图像素 = 屏幕像素）”之间切换，1:1 超出屏幕时支持拖动查看。
 * 点击翻格仍由 Pager 处理；右上角 × 可退出分镜回到整页预览。
 */
internal class PanelCardOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val exitContentDescription = context.stringResource(MR.strings.panel_card_exit)

    private val backgroundPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        textSize = 12f * scaledDensity
    }
    private val exitOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(45, 45, 45)
        style = Paint.Style.STROKE
        strokeWidth = 4.4f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val exitIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(235, 235, 235)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val enhanceBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
        style = Paint.Style.FILL
    }
    private val enhanceTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private var bitmap: Bitmap? = null
    private var panel: Panel? = null
    private var pageIndex = 0
    private var pageCount = 0

    private val srcRect = Rect()
    private val baseDest = RectF()
    private val actualDest = RectF()
    private var actualSize = false
    private var panX = 0f
    private var panY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var exitPressed = false
    private var enhanceStatusText: String? = null

    /** 跟随阅读器主题：纯色用主题底色；纸化铺白底，再由 PaperPageTexture 叠加纸纹。 */
    var backgroundColorProvider: (() -> Int)? = null
    private var backgroundColor = Color.BLACK

    /** 跟随阅读器“双击缩放”开关；关闭时单击立即翻格，不做双击 1:1 切换。 */
    var doubleTapZoomEnabled: Boolean = true
    var onExitPanel: (() -> Unit)? = null

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!doubleTapZoomEnabled) return false
                toggleActualSize()
                return true
            }
        },
    )

    init {
        visibility = GONE
        isClickable = true
        isFocusable = false
        contentDescription = exitContentDescription
        setWillNotDraw(false)
    }

    fun show(bitmap: Bitmap?, panel: Panel, index: Int, total: Int) {
        val panelChanged = this.panel != panel || this.pageIndex != index
        this.bitmap = bitmap?.takeIf { !it.isRecycled }
        this.panel = panel
        this.pageIndex = index
        this.pageCount = total
        if (panelChanged) {
            actualSize = false
            resetPan()
        }
        visibility = VISIBLE
        invalidate()
    }

    fun hide() {
        bitmap = null
        panel = null
        pageIndex = 0
        pageCount = 0
        exitPressed = false
        enhanceStatusText = null
        actualSize = false
        resetPan()
        visibility = GONE
        invalidate()
    }

    fun setEnhanceStatus(text: String?) {
        if (enhanceStatusText == text) return
        enhanceStatusText = text
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        backgroundPaint.color = backgroundColorProvider?.invoke() ?: backgroundColor
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        val stage = stageRect()
        val image = bitmap
        val rect = panel
        if (image != null && rect != null && fitBaseRect(image, rect, stage)) {
            if (actualSize) {
                // 图片实际 1:1：位图 1px = 屏幕 1px，不缩放；超出舞台时靠拖动平移。
                val contentWidth = srcRect.width().toFloat()
                val contentHeight = srcRect.height().toFloat()
                val left = stage.centerX() - contentWidth / 2f + panX
                val top = stage.centerY() - contentHeight / 2f + panY
                actualDest.set(left, top, left + contentWidth, top + contentHeight)
                canvas.drawBitmap(image, srcRect, actualDest, bitmapPaint)
            } else {
                canvas.drawBitmap(image, srcRect, baseDest, bitmapPaint)
            }
        } else {
            val text = if (pageCount > 0) "加载分镜 $pageIndex / $pageCount" else "加载分镜…"
            val baseline = stage.centerY() - (hintPaint.descent() + hintPaint.ascent()) / 2f
            canvas.drawText(text, stage.centerX(), baseline, hintPaint)
        }

        if (pageCount > 0) {
            drawExitButton(canvas)
        }
        drawEnhanceStatus(canvas)
    }

    private fun drawExitButton(canvas: Canvas) {
        val rect = exitButtonRect()
        val inset = 7f * density
        val left = rect.left + inset
        val top = rect.top + inset
        val right = rect.right - inset
        val bottom = rect.bottom - inset
        val outlineAlpha = if (exitPressed) 190 else 255
        val iconAlpha = if (exitPressed) 150 else 255
        exitOutlinePaint.alpha = outlineAlpha
        canvas.drawLine(left, top, right, bottom, exitOutlinePaint)
        canvas.drawLine(right, top, left, bottom, exitOutlinePaint)
        exitIconPaint.alpha = iconAlpha
        canvas.drawLine(left, top, right, bottom, exitIconPaint)
        canvas.drawLine(right, top, left, bottom, exitIconPaint)
    }

    private fun drawEnhanceStatus(canvas: Canvas) {
        val text = enhanceStatusText ?: return
        if (text.isEmpty()) return
        val padH = 6f * density
        val padV = 2f * density
        val margin = 8f * density
        val metrics = enhanceTextPaint.fontMetrics
        val textHeight = metrics.descent - metrics.ascent
        val textWidth = enhanceTextPaint.measureText(text)
        val left = margin
        val bottom = height - margin
        val top = bottom - textHeight - padV * 2f
        val right = left + textWidth + padH * 2f
        canvas.drawRoundRect(left, top, right, bottom, 4f * density, 4f * density, enhanceBgPaint)
        canvas.drawText(text, left + padH, bottom - padV - metrics.descent, enhanceTextPaint)
    }

    private fun exitButtonRect(): RectF {
        val size = 24f * density
        val right = width - 14f * density
        val top = 20f * density
        return RectF(right - size, top, right, top + size)
    }

    private fun fitBaseRect(image: Bitmap, panel: Panel, stage: RectF): Boolean {
        val imageWidth = image.width
        val imageHeight = image.height
        if (imageWidth <= 0 || imageHeight <= 0) return false
        // 左/上向下取整、右/下向上取整，避免小格的边缘因坐标截断被裁掉。
        val left = kotlin.math.floor(panel.left.coerceIn(0f, 1f) * imageWidth).toInt()
            .coerceIn(0, imageWidth - 1)
        val top = kotlin.math.floor(panel.top.coerceIn(0f, 1f) * imageHeight).toInt()
            .coerceIn(0, imageHeight - 1)
        val right = kotlin.math.ceil(panel.right.coerceIn(0f, 1f) * imageWidth).toInt()
            .coerceIn(left + 1, imageWidth)
        val bottom = kotlin.math.ceil(panel.bottom.coerceIn(0f, 1f) * imageHeight).toInt()
            .coerceIn(top + 1, imageHeight)
        srcRect.set(left, top, right, bottom)
        if (srcRect.width() <= 0 || srcRect.height() <= 0) return false

        // 优先铺满屏幕宽度；过高面板回退完整 contain，避免裁掉内容。
        val widthScale = stage.width() / srcRect.width()
        val heightScale = stage.height() / srcRect.height()
        val scale = if (srcRect.height() * widthScale > stage.height()) {
            minOf(widthScale, heightScale)
        } else {
            widthScale
        }
        val destWidth = srcRect.width() * scale
        val destHeight = srcRect.height() * scale
        val topDest = if (destHeight >= stage.height()) {
            stage.top
        } else {
            stage.centerY() - destHeight / 2f
        }
        baseDest.set(
            stage.centerX() - destWidth / 2f,
            topDest,
            stage.centerX() + destWidth / 2f,
            topDest + destHeight,
        )
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        val x = event.x
        val y = event.y

        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            exitPressed = pageCount > 0 && exitButtonRect().contains(x, y)
            if (exitPressed) {
                invalidate()
                return true
            }
            lastX = x
            lastY = y
            if (actualSize && isActualLargerThanStage()) {
                requestParentDisallowIntercept(true)
            }
        }

        if (exitPressed) {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    val inside = exitButtonRect().contains(x, y)
                    exitPressed = false
                    invalidate()
                    if (inside) onExitPanel?.invoke()
                }
                MotionEvent.ACTION_CANCEL -> {
                    exitPressed = false
                    invalidate()
                }
            }
            return true
        }

        if (event.pointerCount > 1 || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            // 不再做捏合缩放；多指事件不交给 Pager 翻页/触发点击即可。
            requestParentDisallowIntercept(true)
        }

        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (actualSize && event.pointerCount == 1) {
                    panX += x - lastX
                    panY += y - lastY
                    clampPan()
                    invalidate()
                }
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val remainingIndex = if (event.actionIndex == 0) 1 else 0
                if (remainingIndex < event.pointerCount) {
                    lastX = event.getX(remainingIndex)
                    lastY = event.getY(remainingIndex)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                requestParentDisallowIntercept(false)
            }
        }
        return true
    }

    private fun toggleActualSize() {
        actualSize = !actualSize
        resetPan()
        invalidate()
    }

    private fun resetPan() {
        panX = 0f
        panY = 0f
    }

    private fun isActualLargerThanStage(): Boolean {
        val stage = stageRect()
        return srcRect.width() > stage.width() || srcRect.height() > stage.height()
    }

    private fun clampPan() {
        val stage = stageRect()
        val maxX = ((srcRect.width() - stage.width()) / 2f).coerceAtLeast(0f)
        val maxY = ((srcRect.height() - stage.height()) / 2f).coerceAtLeast(0f)
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
        if (panX.isNaN()) panX = 0f
        if (panY.isNaN()) panY = 0f
    }

    private fun requestParentDisallowIntercept(disallow: Boolean) {
        parent?.requestDisallowInterceptTouchEvent(disallow)
    }

    private fun stageRect(): RectF {
        return RectF(0f, 0f, width.toFloat(), max(1f, height.toFloat()))
    }
}
