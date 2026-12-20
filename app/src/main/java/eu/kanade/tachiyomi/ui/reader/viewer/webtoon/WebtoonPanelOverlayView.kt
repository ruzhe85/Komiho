package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.Interpolator
import androidx.core.animation.doOnEnd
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
private const val PANEL_SLICE_OVERLAP_PX = 2f
private const val STYLE_SLIDE = 1
private const val STYLE_COVER = 2
private const val STYLE_EASE_OUT = 3

/** 与标准条漫翻页动画 v2 一致的减速曲线。 */
private val CUBIC_OUT = Interpolator { t ->
    val f = t - 1f
    f * f * f + 1f
}
private const val COVER_SHADOW_ALPHA = 90

/** 条漫分镜模式在章节边界显示的过渡页文案。 */
data class WebtoonPanelTransitionContent(
    val topHeader: String,
    val topTitle: String,
    val topScanlator: String?,
    val bottomHeader: String,
    val bottomTitle: String,
    val bottomScanlator: String?,
)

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
    private val transitionHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 15f * scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val transitionTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 20f * scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val transitionSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12f * scaledDensity
    }

    private var slices: List<WebtoonPanelRenderSlice> = emptyList()
    private var loading = false
    private var scrollY = 0f
    private var contentHeightValue = 0f
    private var scrollAnimator: ValueAnimator? = null
    private var previousSlices: List<WebtoonPanelRenderSlice> = emptyList()
    private var transitionAnimator: ValueAnimator? = null
    private var transitionDirection = 0
    private var transitionStyle = STYLE_SLIDE
    private var transitionFraction = 1f
    private var transitionOldContentHeight = 0f
    private var transitionOldScrollY = 0f
    private var coverShadowRadius = 16f * density
    private val coverShadowLeft = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, coverShadowRadius, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(COVER_SHADOW_ALPHA, 0, 0, 0)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val coverShadowRight = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, coverShadowRadius, 0f,
            intArrayOf(Color.argb(COVER_SHADOW_ALPHA, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private var exitPressed = false
    private var transitionContent: WebtoonPanelTransitionContent? = null
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var moved = false
    private val srcRect = Rect()
    private val destRect = RectF()

    var backgroundColorProvider: (() -> Int)? = null
    var onTap: ((x: Float, y: Float) -> Unit)? = null
    var onExit: (() -> Unit)? = null
    var onTransitionFinished: (() -> Unit)? = null

    init {
        visibility = GONE
        isClickable = true
        contentDescription = exitContentDescription
        setWillNotDraw(false)
    }

    val isShowingTransition: Boolean
        get() = transitionContent != null

    fun showTransition(content: WebtoonPanelTransitionContent) {
        cancelScrollAnimation()
        finishTransition()
        slices = emptyList()
        loading = false
        scrollY = 0f
        contentHeightValue = 0f
        exitPressed = false
        transitionContent = content
        visibility = VISIBLE
        invalidate()
    }

    fun showLoading() {
        cancelScrollAnimation()
        finishTransition()
        slices = emptyList()
        loading = true
        scrollY = 0f
        contentHeightValue = 0f
        exitPressed = false
        transitionContent = null
        visibility = VISIBLE
        invalidate()
    }

    /**
     * 显示一个分镜。direction：+1 下一格（从下滑入），-1 上一格（从上滑入），0 无切换动画。
     * 返回是否开启了切换动画。
     */
    fun showPanel(
        newSlices: List<WebtoonPanelRenderSlice>,
        direction: Int = 0,
        durationMs: Int = 0,
        style: Int = STYLE_SLIDE,
    ): Boolean {
        cancelScrollAnimation()
        finishTransition()
        val oldSlices = slices
        val oldHeight = contentHeightValue
        val oldScroll = scrollY
        val canAnimate = direction != 0 &&
            durationMs > 0 &&
            oldSlices.isNotEmpty() &&
            visibility == VISIBLE &&
            !loading
        slices = newSlices
        loading = false
        scrollY = 0f
        contentHeightValue = computeContentHeight()
        exitPressed = false
        transitionContent = null
        visibility = VISIBLE
        if (canAnimate) {
            previousSlices = oldSlices
            transitionOldContentHeight = oldHeight
            transitionOldScrollY = oldScroll
            transitionDirection = direction
            transitionStyle = style
            transitionFraction = 0f
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                this.duration = durationMs.toLong()
                interpolator = if (style == STYLE_EASE_OUT) CUBIC_OUT else AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    transitionFraction = anim.animatedValue as Float
                    invalidate()
                }
                doOnEnd {
                    if (transitionAnimator === this) finishTransition()
                }
                start()
            }
            transitionAnimator = animator
        } else {
            previousSlices = emptyList()
            transitionDirection = 0
            transitionFraction = 1f
            transitionAnimator = null
        }
        invalidate()
        return canAnimate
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
        cancelScrollAnimation()
        finishTransition()
        slices = emptyList()
        loading = false
        scrollY = 0f
        contentHeightValue = 0f
        exitPressed = false
        transitionContent = null
        visibility = GONE
        invalidate()
    }

    private fun cancelScrollAnimation() {
        scrollAnimator?.cancel()
        scrollAnimator = null
    }

    private fun finishTransition() {
        val animator = transitionAnimator
        transitionAnimator = null
        animator?.cancel()
        val hadTransition = previousSlices.isNotEmpty() || transitionDirection != 0
        previousSlices = emptyList()
        transitionDirection = 0
        transitionFraction = 1f
        if (hadTransition) {
            scrollY = scrollY.coerceIn(0f, maxScroll())
            invalidate()
            onTransitionFinished?.invoke()
        }
    }

    /** 点击翻页时先滚动当前未显示完的分镜；已经到底/到顶才返回 false 让调用方切换分镜。 */
    fun scrollPage(
        down: Boolean,
        stepPx: Float = height * 0.85f,
        durationMs: Int = 0,
        style: Int = STYLE_SLIDE,
    ): Boolean {
        val max = maxScroll()
        if (max <= 0f) return false
        val step = stepPx.coerceAtLeast(1f)
        val target = if (down) {
            if (scrollY >= max - 0.5f) return false
            (scrollY + step).coerceAtMost(max)
        } else {
            if (scrollY <= 0.5f) return false
            (scrollY - step).coerceAtLeast(0f)
        }
        cancelScrollAnimation()
        if (durationMs <= 0) {
            scrollY = target
            invalidate()
            return true
        }
        val from = scrollY
        val animator = ValueAnimator.ofFloat(from, target).apply {
            duration = durationMs.toLong()
            interpolator = if (style == STYLE_EASE_OUT) CUBIC_OUT else AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                scrollY = (anim.animatedValue as Float).coerceIn(0f, maxScroll())
                invalidate()
            }
            doOnEnd {
                if (scrollAnimator === this) scrollAnimator = null
            }
            start()
        }
        scrollAnimator = animator
        return true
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
        } else if (transitionContent != null) {
            drawPanelTransition(canvas, transitionContent!!)
        } else if (previousSlices.isNotEmpty() && transitionFraction < 1f) {
            val fraction = transitionFraction
            val oldBase = panelBaseStart(transitionOldContentHeight)
            val newBase = panelBaseStart(contentHeightValue)
            when (transitionStyle) {
                STYLE_COVER -> {
                    drawPanelSlices(
                        canvas, previousSlices, transitionOldContentHeight,
                        transitionOldScrollY, 0f, 0f,
                    )
                    val newOffsetX = if (transitionDirection > 0) {
                        width * (1f - fraction)
                    } else {
                        -width * (1f - fraction)
                    }
                    if (transitionDirection > 0) {
                        val edgeX = newOffsetX
                        if (edgeX > 0f) {
                            val save = canvas.save()
                            canvas.translate(edgeX - coverShadowRadius, 0f)
                            canvas.drawRect(0f, 0f, coverShadowRadius, height.toFloat(), coverShadowLeft)
                            canvas.restoreToCount(save)
                        }
                    } else {
                        val edgeX = width + newOffsetX
                        if (edgeX < width) {
                            val save = canvas.save()
                            canvas.translate(edgeX, 0f)
                            canvas.drawRect(0f, 0f, coverShadowRadius, height.toFloat(), coverShadowRight)
                            canvas.restoreToCount(save)
                        }
                    }
                    drawPanelSlices(
                        canvas, slices, contentHeightValue,
                        0f, newOffsetX, 0f,
                    )
                }
                STYLE_EASE_OUT -> {
                    val oldOffsetY: Float
                    val newOffsetY: Float
                    if (transitionDirection > 0) {
                        oldOffsetY = -(oldBase + transitionOldContentHeight) * fraction
                        newOffsetY = (height - newBase) * (1f - fraction)
                    } else {
                        oldOffsetY = (height - oldBase) * fraction
                        newOffsetY = -(newBase + contentHeightValue) * (1f - fraction)
                    }
                    drawPanelSlices(
                        canvas, previousSlices, transitionOldContentHeight,
                        transitionOldScrollY, 0f, oldOffsetY,
                    )
                    drawPanelSlices(
                        canvas, slices, contentHeightValue,
                        0f, 0f, newOffsetY,
                    )
                }
                else -> {
                    // 平移：照搬页漫横向平移，两页同时左右滑动。
                    val oldOffsetX: Float
                    val newOffsetX: Float
                    if (transitionDirection > 0) {
                        oldOffsetX = -width * fraction
                        newOffsetX = width * (1f - fraction)
                    } else {
                        oldOffsetX = width * fraction
                        newOffsetX = -width * (1f - fraction)
                    }
                    drawPanelSlices(
                        canvas, previousSlices, transitionOldContentHeight,
                        transitionOldScrollY, oldOffsetX, 0f,
                    )
                    drawPanelSlices(
                        canvas, slices, contentHeightValue,
                        0f, newOffsetX, 0f,
                    )
                }
            }
        } else {
            drawPanelSlices(canvas, slices, contentHeightValue, scrollY, 0f, 0f)
        }
        drawExitButton(canvas)
        PaperPageTexture.drawOver(canvas, width, height)
    }

    private fun panelBaseStart(totalHeight: Float): Float =
        if (totalHeight < height) (height - totalHeight) / 2f else 0f

    private fun drawPanelSlices(
        canvas: Canvas,
        panelSlices: List<WebtoonPanelRenderSlice>,
        totalHeight: Float,
        panelScrollY: Float,
        offsetX: Float,
        offsetY: Float,
    ) {
        var y = panelBaseStart(totalHeight) + offsetY +
            if (totalHeight < height) 0f else -panelScrollY
        for ((index, slice) in panelSlices.withIndex()) {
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
            // 相邻切片边界在硬件缩放取整后可能漏出不到 1px 的黑底，形成灰色细缝；
            // 非末尾切片向下多画一点，由下一块切片覆盖，彻底消除接缝。
            val overlap = if (index == panelSlices.lastIndex) 0f else PANEL_SLICE_OVERLAP_PX
            destRect.set(
                offsetX,
                y,
                width.toFloat() + offsetX,
                y + destHeight + overlap,
            )
            canvas.drawBitmap(bitmap, srcRect, destRect, bitmapPaint)
            y += destHeight
        }
    }

    private fun drawExitButton(canvas: Canvas) {
        val rect = exitButtonRect()
        val inset = 7f * density
        val left = rect.left + inset
        val top = rect.top + inset
        val right = rect.right - inset
        val bottom = rect.bottom - inset
        exitOutlinePaint.alpha = if (exitPressed) 190 else 255
        canvas.drawLine(left, top, right, bottom, exitOutlinePaint)
        canvas.drawLine(right, top, left, bottom, exitOutlinePaint)
        exitIconPaint.alpha = if (exitPressed) 150 else 255
        canvas.drawLine(left, top, right, bottom, exitIconPaint)
        canvas.drawLine(right, top, left, bottom, exitIconPaint)
    }

    private fun drawPanelTransition(canvas: Canvas, content: WebtoonPanelTransitionContent) {
        val bg = backgroundPaint.color
        val luminance = (
            0.299f * Color.red(bg) +
                0.587f * Color.green(bg) +
                0.114f * Color.blue(bg)
            ) / 255f
        val textColor = if (luminance < 0.5f) Color.rgb(235, 235, 235) else Color.rgb(35, 35, 35)
        transitionHeaderPaint.color = textColor
        transitionTitlePaint.color = textColor
        transitionSubPaint.color = Color.argb(
            160,
            Color.red(textColor),
            Color.green(textColor),
            Color.blue(textColor),
        )

        val contentWidth = (width - 96f * density).toInt().coerceAtLeast(1)
        val blocks = listOf(
            buildTransitionBlock(content.topHeader, content.topTitle, content.topScanlator, contentWidth),
            buildTransitionBlock(content.bottomHeader, content.bottomTitle, content.bottomScanlator, contentWidth),
        )
        val spacer = 28f * density
        val totalHeight = blocks.sumOf { it.height.toDouble() }.toFloat() + spacer
        var y = ((height - totalHeight) / 2f).coerceAtLeast(24f * density)
        for ((index, block) in blocks.withIndex()) {
            drawTransitionBlock(canvas, block, y)
            y += block.height
            if (index == 0) y += spacer
        }
    }

    private data class TransitionBlock(
        val header: String,
        val titleLayout: StaticLayout,
        val subLayout: StaticLayout?,
        val headerHeight: Float,
        val subHeight: Float,
        val gapAfterHeader: Float,
        val gapBeforeSub: Float,
    ) {
        val height: Int
            get() = (headerHeight + gapAfterHeader + titleLayout.height + gapBeforeSub + subHeight).toInt()
    }

    private fun buildTransitionBlock(
        header: String,
        title: String,
        scanlator: String?,
        contentWidth: Int,
    ): TransitionBlock {
        val headerMetrics = transitionHeaderPaint.fontMetrics
        val headerHeight = headerMetrics.descent - headerMetrics.ascent
        val titleLayout = StaticLayout.Builder
            .obtain(title, 0, title.length, transitionTitlePaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        val subLayout = scanlator
            ?.takeIf { it.isNotBlank() }
            ?.let { text ->
                StaticLayout.Builder
                    .obtain(text, 0, text.length, transitionSubPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
        return TransitionBlock(
            header = header,
            titleLayout = titleLayout,
            subLayout = subLayout,
            headerHeight = headerHeight,
            subHeight = if (subLayout != null) subLayout.height.toFloat() else 0f,
            gapAfterHeader = 4f * density,
            gapBeforeSub = if (subLayout != null) 4f * density else 0f,
        )
    }

    private fun drawTransitionBlock(canvas: Canvas, block: TransitionBlock, top: Float) {
        val headerMetrics = transitionHeaderPaint.fontMetrics
        var baseline = top - headerMetrics.ascent
        canvas.drawText(block.header, width / 2f, baseline, transitionHeaderPaint)
        var y = top + block.headerHeight + block.gapAfterHeader
        val titleSave = canvas.save()
        canvas.translate((width - block.titleLayout.width) / 2f, y)
        block.titleLayout.draw(canvas)
        canvas.restoreToCount(titleSave)
        y += block.titleLayout.height + block.gapBeforeSub
        val subLayout = block.subLayout
        if (subLayout != null) {
            val subSave = canvas.save()
            canvas.translate((width - subLayout.width) / 2f, y)
            subLayout.draw(canvas)
            canvas.restoreToCount(subSave)
        }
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
                cancelScrollAnimation()
                finishTransition()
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
