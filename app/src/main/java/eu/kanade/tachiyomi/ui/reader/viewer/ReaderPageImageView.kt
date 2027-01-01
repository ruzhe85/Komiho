package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.TextView
import android.widget.FrameLayout
import eu.kanade.tachiyomi.R
import androidx.annotation.AttrRes
import androidx.annotation.CallSuper
import androidx.annotation.StyleRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.os.postDelayed
import androidx.core.view.isVisible
import coil3.BitmapImage
import coil3.asDrawable
import coil3.dispose
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.ViewSizeResolver
import com.davemorrissey.labs.subscaleview.ImageSource
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView.EASE_IN_OUT_QUAD
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView.EASE_OUT_QUAD
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView.SCALE_TYPE_CENTER_INSIDE
import com.davemorrissey.labs.subscaleview.provider.InputProvider
import com.github.chrisbanes.photoview.PhotoView
import eu.kanade.tachiyomi.data.coil.cropBorders
import eu.kanade.tachiyomi.data.coil.cropBordersAggressive
import eu.kanade.tachiyomi.data.coil.customDecoder
import eu.kanade.tachiyomi.data.coil.chunkStripSlot
import eu.kanade.tachiyomi.data.coil.ChunkStripSlot
import eu.kanade.tachiyomi.data.coil.enhanced
import eu.kanade.tachiyomi.data.coil.originalSizeDisplay
import eu.kanade.tachiyomi.data.coil.pageIndex
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.ui.reader.panel.Panel
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.ChunkedPageView
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonSubsamplingImageView
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.EnhanceTimings
import eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks
import android.os.Build
import eu.kanade.tachiyomi.util.system.EinkMotion
import eu.kanade.tachiyomi.util.system.animatorDurationScale
import eu.kanade.tachiyomi.util.view.isVisibleOnScreen
import eu.kanade.tachiyomi.util.waifu2x.Waifu2x
import okio.BufferedSource
import tachiyomi.core.common.util.system.ImageUtil
import java.io.ByteArrayInputStream
import java.io.InputStream
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * A wrapper view for showing page image.
 *
 * Animated image will be drawn by [PhotoView] while [SubsamplingScaleImageView] will take non-animated image.
 *
 * @param isWebtoon if true, [WebtoonSubsamplingImageView] will be used instead of [SubsamplingScaleImageView]
 * and [AppCompatImageView] will be used instead of [PhotoView]
 */
open class ReaderPageImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    @AttrRes defStyleAttrs: Int = 0,
    @StyleRes defStyleRes: Int = 0,
    private val isWebtoon: Boolean = false,
) : FrameLayout(context, attrs, defStyleAttrs, defStyleRes) {

    // MihonSY: the alwaysDecodeLongStripWithSSIV preference no longer gates the decode
    // path — every mode decodes through Coil into a software bitmap so image
    // enhancement applies everywhere.

    private var pageView: View? = null

    /** 当前真正交给 SSIV 显示的位图（Coil 增强后的最终图）；供条漫分镜复用，不归调用方回收。 */
    private var currentDisplayedBitmap: Bitmap? = null

    fun displayedBitmap(): Bitmap? = currentDisplayedBitmap?.takeIf { !it.isRecycled }

    // Komiho (2027-01-02): P1#5-P2 分块显示状态。chunk 模式下 SSIV 隐藏、ChunkedPageView
    // 直接绘制块列表；不提供「惰性拼回整图」—— 分镜收编/守卫等高频路径会连环拼出多张
    // 137MB 整图，改为分镜对 chunk 页走自己的解码/增强路径（见 WebtoonViewer 收编跳过）。
    private var chunkedStrip: StripChunks? = null
    private var chunkedView: ChunkedPageView? = null

    /** 当前是否处于分块显示模式。 */
    val isChunkDisplay: Boolean
        get() = chunkedStrip != null

    /**
     * Komiho (2027-01-02): holder 是否仍持有终态画面（chunk 显示，或已增强且未回收的位图）。
     * 退出分镜时据此决定无需重发 Coil 解码/增强（通用路径，与分块无关）。
     */
    fun hasFinalDisplayedContent(): Boolean {
        if (chunkedStrip != null) return true
        val b = currentDisplayedBitmap
        return b != null && !b.isRecycled && currentImageEnhanced
    }

    /** P3：分镜直接消费的块列表（chunk 模式下非空；不拼合整页、不跑 NPU）。 */
    val panelStrip: StripChunks?
        get() = chunkedStrip

    /** chunk 模式的显示高度（按给定条目宽度换算整页高）。 */
    fun chunkDisplayHeight(viewWidth: Int): Int {
        val strip = chunkedStrip ?: return 0
        val w = strip.chunks.firstOrNull()?.width ?: return 0
        if (w <= 0 || viewWidth <= 0) return 0
        return (strip.totalRows2x.toLong() * viewWidth / w).toInt()
    }

    /** 切换到分块显示：隐藏 SSIV，ChunkedPageView 按可见区绘制块列表。 */
    fun setChunks(strip: StripChunks) {
        chunkedStrip = strip
        // Komiho (2027-01-02): P4 —— 分块模式不再经由 SSIV 显示，清掉旧的单图位图引用，
        // 避免已切到块显示后还占着上一页位图（GC/账本都看不到已释放）。
        currentDisplayedBitmap = null
        val v = ensureChunkedView()
        v.setChunks(strip)
        v.isVisible = true
        pageView?.isVisible = false
        isVisible = true
    }

    /** 退出分块显示（回到普通 SSIV 路径；换页/回收时调用）。 */
    fun clearChunks() {
        chunkedStrip = null
        chunkedView?.clear()
        chunkedView?.isVisible = false
        pageView?.isVisible = true
    }

    private fun ensureChunkedView(): ChunkedPageView {
        chunkedView?.let { return it }
        val v = ChunkedPageView(context)
        // 加在 SSIV 之上、角标之下：角标若已存在需重新置顶。
        addView(v, LayoutParams(MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        enhanceStatusView?.bringToFront()
        chunkedView = v
        return v
    }

    /** 正在进行的 Coil 增强/解码请求，可在进入分镜等场景取消，避免与分镜抢占 NPU。 */
    private var coilRequestDisposable: Disposable? = null

    fun cancelPendingCoilRequest(): Boolean {
        val disposable = coilRequestDisposable ?: return false
        coilRequestDisposable = null
        disposable.dispose()
        return true
    }

    /**
     * Komiho (2027-01-02): 当前是否还有在途 Coil 解码/增强。分镜模式收编 holder 时据此等待
     * 在途结果落地（不取消、不重跑 NPU）。
     */
    fun hasPendingCoilRequest(): Boolean = coilRequestDisposable != null
    private val panelSelectionOverlay = PanelSelectionOverlayView(context)
    private val panelCardOverlay = PanelCardOverlayView(context)

    private var config: Config? = null

    var onImageLoaded: (() -> Unit)? = null
    var onImageLoadError: ((Throwable?) -> Unit)? = null
    var onScaleChanged: ((newScale: Float) -> Unit)? = null
    var onViewClicked: (() -> Unit)? = null

    /**
     * Komiho: 纸化背景档位下，在页面内容之上乘一层纸纹（羊皮纸/牛皮纸），
     * 让白场漫画有纸的颗粒感。放在 dispatchDraw 里而不是 onDraw——本类是
     * FrameLayout，画面由子 View（SSIV / PhotoView / GIF）绘制，纹理必须盖在
     * 子视图之上。非纸档位零开销（[PaperPageTexture.drawOver] 直接返回）。
     */
    override fun dispatchDraw(canvas: Canvas) {
        // 实时跟随「显示增强状态」开关：关闭时隐藏详细角标，开启时恢复（无需等下一页重新解码）。
        enhanceStatusView?.let { tv ->
            val preferences = Injekt.get<ReaderPreferences>()
            val show = enhanceBadgeText != null &&
                preferences.enhancementMode.get() != 0 &&
                preferences.showEnhancementStatus.get()
            val target = if (show) View.VISIBLE else View.GONE
            if (tv.visibility != target) tv.visibility = target
        }
        super.dispatchDraw(canvas)
        PaperPageTexture.drawOver(canvas, width, height)
    }

    /**
     * MihonSY: the pixel height of the loaded image, or 0 if unknown. Exposed so the
     * webtoon holder can match the item height to the real 1:1 image height when
     * "original resolution" is enabled (avoids the black gap below each strip).
     */
    val imageSHeight: Int
        get() = (pageView as? SubsamplingScaleImageView)?.sHeight ?: 0

    // Komiho: 双击缩放的运行期状态。
    // `Config` 是图片加载那一刻的快照，改设置后不重新加载就不会变 —— 而点击翻页的
    // `Pager.tapImmediate` 是实时的，两边必须同步，否则会出现「点击没延迟了但双击还能放大」。
    private var doubleTapZoomEnabled = true
    private var doubleTapZoomScale = 1f

    /**
     * Komiho: 实时切换双击缩放 —— 不必重新加载图片。
     *
     * 关掉时把 SSIV 的双击目标设成当前缩放（等于不放大），PhotoView 则由
     * [doubleTapZoomEnabled] 直接拦下。
     */
    fun setDoubleTapZoomEnabled(enabled: Boolean) {
        doubleTapZoomEnabled = enabled
        val view = pageView as? SubsamplingScaleImageView ?: return
        // 视图还没布局时 scale 可能是 0，先跳过 —— 图片加载完 setupZoom 会按 config 再设一次。
        if (!enabled) {
            if (view.scale > 0f) view.setDoubleTapZoomScale(view.scale)
        } else if (doubleTapZoomScale > 0f) {
            view.setDoubleTapZoomScale(doubleTapZoomScale)
        }
    }

    /**
     * Komiho: 分镜模式可在本页加载后随时开关，不能只依赖 onReady 时的 Config 快照。
     * 关闭时不要压低用户当前的手动缩放，避免画面突然被强制拉回。
     */
    fun setPanelReadingEnabled(enabled: Boolean) {
        val previous = config
        config = config?.copy(panelReading = enabled)
        if (!enabled) {
            hidePanelSelection()
            hidePanelCard()
        }
        val view = pageView as? SubsamplingScaleImageView ?: return

        // 分镜模式使用独立的整页基准，不能继承用户当前缩放模式的 minScale；
        // 否则“适应宽度/高度/智能填充”会把分镜目标夹住，表现为点击不缩放。
        view.setMinimumScaleType(
            if (enabled) SCALE_TYPE_CENTER_INSIDE else previous?.minimumScaleType ?: SCALE_TYPE_CENTER_INSIDE,
        )
        view.setPanEnabled(!enabled)
        view.setZoomEnabled(!enabled)
        if (!view.isReady || view.minScale <= 0f) return
        val target = view.minScale * if (enabled) PANEL_MAX_ZOOM_SCALE else MAX_ZOOM_SCALE
        // 不强行压低当前 scale；只把后续可缩放上限恢复成普通 5×。
        view.maxScale = target
    }

    /** Komiho: 整页分镜提示层。框必须映射到图片实际显示区域，而不是整个 View。 */
    fun showPanelSelection(panels: List<Panel>) {
        panelSelectionOverlay.show(panels, displayedImageRect())
        panelSelectionOverlay.bringToFront()
    }

    fun refreshPanelSelectionBounds() {
        panelSelectionOverlay.updateImageBounds(displayedImageRect())
    }

    private fun displayedImageRect(): RectF {
        val view = pageView as? SubsamplingScaleImageView
        if (view != null &&
            view.isReady &&
            view.sWidth > 0 &&
            view.sHeight > 0 &&
            view.scale > 0f
        ) {
            val center = view.center
            if (center != null) {
                val left = width / 2f - center.x * view.scale
                val top = height / 2f - center.y * view.scale
                return RectF(
                    left,
                    top,
                    left + view.sWidth * view.scale,
                    top + view.sHeight * view.scale,
                )
            }
        }
        return RectF(0f, 0f, width.toFloat(), height.toFloat())
    }

    fun hidePanelSelection() {
        panelSelectionOverlay.hide()
    }

    /** Komiho: B 方案分镜卡片浮层。底图保持静止，卡片内展示当前面板。 */
    fun showPanelCard(
        bitmap: Bitmap?,
        panel: Panel,
        index: Int,
        total: Int,
        doubleTapZoom: Boolean,
    ) {
        panelCardOverlay.doubleTapZoomEnabled = doubleTapZoom
        panelCardOverlay.onExitPanel = onPanelCardExit
        panelCardOverlay.onHorizontalSwipe = onPanelCardSwipe
        panelCardOverlay.backgroundColorProvider = panelCardBackgroundColor
        panelCardOverlay.show(bitmap, panel, index, total)
        panelCardOverlay.bringToFront()
        onPanelCardProgressChanged?.invoke(index, total)
        notifyEnhanceStatus()
    }

    /** 当前显示内容的精简超分状态（"OK" / "SKIP"）；null 表示超分未开启。 */
    private var enhanceStatusValue: String? = null
    /** 详细增强角标文本；是否显示由「显示增强状态」开关实时决定。 */
    private var enhanceBadgeText: String? = null

    /** 当前页/分镜的超分状态变化时通知外层，用于状态栏的「超分状态」项。 */
    var onEnhanceStatusChanged: ((String?) -> Unit)? = null

    private fun enhanceStatusEnabled(): Boolean =
        Injekt.get<ReaderPreferences>().enhancementMode.get() != 0

    private fun resolvedEnhanceStatus(): String? =
        if (enhanceStatusEnabled()) enhanceStatusValue else null

    internal fun notifyEnhanceStatus() {
        onEnhanceStatusChanged?.invoke(resolvedEnhanceStatus())
    }

    internal fun setKnownEnhanceStatus(status: String?) {
        enhanceStatusValue = status
        notifyEnhanceStatus()
    }

    /** 分镜卡片内点击“整页”回到整页预览；由 PagerPageHolder 注入。 */
    var onPanelCardExit: (() -> Unit)? = null

    /** 分镜卡片内横向滑动（dx<0 左滑 / dx>0 右滑）；由 PagerPageHolder 注入。 */
    var onPanelCardSwipe: ((dx: Float) -> Unit)? = null

    /** 分镜卡片底色提供器；由 PagerPageHolder 按当前阅读主题注入。 */
    var panelCardBackgroundColor: (() -> Int)? = null

    /** 分镜进度（当前分镜/总分镜）变化；0/0 表示已退出分镜卡片。 */
    var onPanelCardProgressChanged: ((current: Int, total: Int) -> Unit)? = null

    fun hidePanelCard() {
        panelCardOverlay.hide()
        onPanelCardProgressChanged?.invoke(0, 0)
        notifyEnhanceStatus()
    }

    /**
     * For automatic background. Will be set as background color when [onImageLoaded] is called.
     */
    var pageBackground: Drawable? = null

    /**
     * Komiho 诊断：当前页序号（-1 = 未知），由 holder 在 setImage 前写入。
     * 只用于增强日志区分请求来源（`prewarm#N` / `holder#N`），不参与任何渲染逻辑。
     */
    var pageIndex: Int = -1

    /**
     * Komiho: 标记此页由系统渲染兜底产出位图（如 PDF 渲染页），无需再做图像增强。
     * 由 holder 在调用 setImage 时通过参数写入，避免对已成位图的页做无谓 2x 放大。
     */
    var skipEnhance: Boolean = false

    /** Komiho 诊断：本次 setImage 的起始时刻（uptimeMillis，0 = 无进行中的请求）。 */
    private var showStartedAt: Long = 0L

    /** Komiho 诊断：本次显示的来源（stream / animated / bitmap）。 */
    private var showKind: String = ""

    /**
     * Komiho (2026-10-13): 当前屏上图是否**真出过增强图**。false = 未增强
     * （被抢占打断 / 增强失败 / 门禁跳过）。预解码位图路径由 holder 置位
     * （见 `PagerPageHolder.setImage` 的 bitmap 分支），现场解码路径由
     * [onDecodeCompleted] 置位，两条路径汇聚到这一个字段。
     */
    internal var currentImageEnhanced: Boolean = true

    /**
     * Komiho (2026-10-13): 现场解码（Coil 链）完成、增强结果已知后的回执。
     * 供 holder 做「停顿后补算」的迟到判定——ViewPager 停顿回调到达时，
     * 预热抢占可见页推理的 abort 可能还没发生，只能在这里补上。
     *
     * @param enhanced 本次是否真出了增强图；@param aborted 是否被抢占打断
     * （无成功计时、无 skip 标记，但原生有打断记录）。
     */
    internal var onDecodeCompleted: ((enhanced: Boolean, aborted: Boolean) -> Unit)? = null

    @CallSuper
    open fun onImageLoaded() {
        // Komiho 诊断：从 setImage 到首帧的耗时 + 实际解码出的尺寸。
        val started = showStartedAt
        if (started > 0L) {
            showStartedAt = 0L
            val size = (pageView as? SubsamplingScaleImageView)
                ?.takeIf { it.sWidth > 0 }
                ?.let { "${it.sWidth}x${it.sHeight}" }
                .orEmpty()
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "KomihoPageShow",
                "page=$pageIndex 首帧 ${android.os.SystemClock.uptimeMillis() - started}ms " +
                    "kind=$showKind size=$size",
            )
        }
        onImageLoaded?.invoke()
        background = pageBackground
    }

    @CallSuper
    open fun onImageLoadError(error: Throwable?) {
        onImageLoadError?.invoke(error)
    }

    @CallSuper
    open fun onScaleChanged(newScale: Float) {
        onScaleChanged?.invoke(newScale)
    }

    @CallSuper
    open fun onViewClicked() {
        onViewClicked?.invoke()
    }

    /**
     * Komiho: 聚焦一个归一化分镜框。返回 false 表示图片还没 ready，调用方可以稍后重试。
     *
     * 只放大、不裁切内容：目标缩放让整个矩形放进可视区，并保留少量边距。真正的裁切仍由
     * SSIV 的缩放/平移完成，避免为了“填满屏幕”而把对白边缘切掉。
     */
    fun focusOnNormalizedRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        durationMs: Long = PANEL_FOCUS_DURATION_MS,
    ): Boolean {
        val view = pageView as? SubsamplingScaleImageView ?: return false
        if (!view.isReady || view.sWidth <= 0 || view.sHeight <= 0) return false
        if (width <= 0 || height <= 0) return false
        if (right <= left || bottom <= top) return false

        val sourceWidth = view.sWidth.toFloat()
        val sourceHeight = view.sHeight.toFloat()
        val rect = RectF(
            left.coerceIn(0f, 1f) * sourceWidth,
            top.coerceIn(0f, 1f) * sourceHeight,
            right.coerceIn(0f, 1f) * sourceWidth,
            bottom.coerceIn(0f, 1f) * sourceHeight,
        )
        if (rect.width() <= 0f || rect.height() <= 0f) return false

        val availableWidth = this.width * PANEL_FOCUS_PADDING
        val availableHeight = this.height * PANEL_FOCUS_PADDING
        val targetScale = minOf(
            availableWidth / rect.width(),
            availableHeight / rect.height(),
        ).coerceIn(view.minScale, view.maxScale)

        val animation = view.animateScaleAndCenter(
            targetScale,
            PointF(rect.centerX(), rect.centerY()),
        ) ?: return false
        animation
            .withDuration(durationMs)
            .withEasing(SubsamplingScaleImageView.EASE_IN_OUT_QUAD)
            .withInterruptible(true)
            .start()
        return true
    }

    /** Komiho: 回到整页视图。 */
    fun showFullPage(durationMs: Long = PANEL_FOCUS_DURATION_MS): Boolean {
        val view = pageView as? SubsamplingScaleImageView ?: return false
        if (!view.isReady || view.sWidth <= 0 || view.sHeight <= 0) return false
        val targetScale = view.minScale.coerceAtMost(view.maxScale)
        val animation = view.animateScaleAndCenter(
            targetScale,
            PointF(view.sWidth / 2f, view.sHeight / 2f),
        ) ?: return false
        animation
            .withDuration(durationMs)
            .withEasing(SubsamplingScaleImageView.EASE_IN_OUT_QUAD)
            .withInterruptible(true)
            .start()
        return true
    }

    open fun onPageSelected(forward: Boolean) {
        with(pageView as? SubsamplingScaleImageView) {
            if (this == null) return
            if (isReady) {
                landscapeZoom(forward)
            } else {
                setOnImageEventListener(
                    object : SubsamplingScaleImageView.DefaultOnImageEventListener() {
                        override fun onReady() {
                            setupZoom(config)
                            landscapeZoom(forward)
                            this@ReaderPageImageView.onImageLoaded()
                        }

                        override fun onImageLoadError(e: Exception) {
                            this@ReaderPageImageView.onImageLoadError(e)
                        }
                    },
                )
            }
        }
    }

    private fun SubsamplingScaleImageView.landscapeZoom(forward: Boolean) {
        val config = config
        if (config != null &&
            config.landscapeZoom &&
            !config.panelReading &&
            config.minimumScaleType == SCALE_TYPE_CENTER_INSIDE &&
            isSpreadAspectRatio() &&
            scale == minScale
        ) {
            handler?.postDelayed(500) {
                val point = when (config.zoomStartPosition) {
                    ZoomStartPosition.LEFT -> if (forward) PointF(0F, 0F) else PointF(sWidth.toFloat(), 0F)
                    ZoomStartPosition.RIGHT -> if (forward) PointF(sWidth.toFloat(), 0F) else PointF(0F, 0F)
                    ZoomStartPosition.CENTER -> center
                }

                val targetScale = height.toFloat() / sHeight.toFloat()
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "KomihoZoom",
                    "auto zoom page=$pageIndex ratio=${"%.2f".format(sWidth.toFloat() / sHeight.toFloat())} " +
                        "scale=${"%.2f".format(scale)} target=${"%.2f".format(targetScale)}",
                )
                (animateScaleAndCenter(targetScale, point) ?: return@postDelayed)
                    .withDuration(500)
                    .withEasing(EASE_IN_OUT_QUAD)
                    .withInterruptible(true)
                    .start()
            }
        }
    }

    /**
     * Komiho: 只有「一整张跨页扫描」才自动放大。
     *
     * 原来是 `sWidth > sHeight`（任何横图），于是竖屏看一张 2:1 的插图/标题 logo 也会被
     * 放大到「填满屏幕高度」（约 3 倍），只能左右平移，观感很差。随后改成按比例区间判断，
     * 但区间取宽了（1.3~1.8），把 1920×1080 这类**单页横图**也算了进去 —— 见 issue #18。
     * 现在的区间是 [SPREAD_MIN_RATIO]..[SPREAD_MAX_RATIO]（1.4~1.55），区间外一律不放大。
     *
     * 注意它判断的始终是**图片**比例，跟设备横竖屏无关 —— 名字里的 landscape 指的是「横向的图」。
     */
    private fun SubsamplingScaleImageView.isSpreadAspectRatio(): Boolean {
        if (sHeight <= 0) return false
        val ratio = sWidth.toFloat() / sHeight.toFloat()
        return ratio in SPREAD_MIN_RATIO..SPREAD_MAX_RATIO
    }

    fun setImage(drawable: Drawable, config: Config) {
        this.config = config
        currentDisplayedBitmap = (drawable as? BitmapDrawable)?.bitmap
        // Komiho (2027-01-02): 单图 drawable 路径一律退出 chunk 模式（chunk 页不进分镜收编/
        // ebc，正常不会走到这里；走到说明换页或设置变更，按普通单图显示即可）。
        clearChunks()
        // MihonSY: hide any leftover enhancement status from the previous image.
        enhanceStatusView?.visibility = View.GONE
        enhanceStatusValue = null
        enhanceBadgeText = null
        notifyEnhanceStatus()
        if (drawable is Animatable) {
            prepareAnimatedImageView()
            setAnimatedImage(drawable, config)
        } else {
            prepareNonAnimatedImageView()
            setNonAnimatedImage(drawable, config)
        }
    }

    fun setImage(source: BufferedSource, isAnimated: Boolean, config: Config, skipEnhance: Boolean = false) {
        this.config = config
        this.skipEnhance = skipEnhance
        currentDisplayedBitmap = null
        // Komiho (2027-01-02): 新解码开始 —— 退出 chunk 模式（成功后按请求槽重新进入）。
        clearChunks()
        // Komiho 诊断：记下「发起显示」的时刻，首帧回调时打一行耗时 —— 「某页特别卡」时用来
        // 分清是解码慢（耗时在大头）还是绘制卡（耗时很小但掉帧），也能看出同一页被重复 setImage。
        showStartedAt = android.os.SystemClock.uptimeMillis()
        showKind = if (isAnimated) "animated" else "stream"
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "KomihoPageShow",
            "page=$pageIndex setImage kind=$showKind skipEnhance=$skipEnhance",
        )
        // MihonSY: hide any leftover enhancement status from the previous image.
        enhanceStatusView?.visibility = View.GONE
        enhanceStatusValue = null
        enhanceBadgeText = null
        notifyEnhanceStatus()
        if (isAnimated) {
            prepareAnimatedImageView()
            setAnimatedImage(source, config)
        } else {
            prepareNonAnimatedImageView()
            setNonAnimatedImage(source, config)
        }
    }

    fun recycle() {
        cancelPendingCoilRequest()
        clearChunks()
        currentDisplayedBitmap = null
        pageView?.let {
            when (it) {
                is SubsamplingScaleImageView -> it.recycle()
                is AppCompatImageView -> it.dispose()
            }
            it.isVisible = false
        }
    }

    // MihonSY -->
    /**
     * MihonSY: small overlay at the bottom-left showing the image enhancement state.
     * Shows the real outcome (elapsed time on success, 跳过 on failure).
     * Created lazily and only when the "show enhancement status" toggle is on.
     */
    private var enhanceStatusView: TextView? = null

    private fun ensureEnhanceStatusView(): TextView {
        enhanceStatusView?.let { return it }
        val tv = TextView(context).apply {
            textSize = 11f
            setTextColor(0xFFFFFFFF.toInt()) // white text
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            alpha = 1f
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x99000000.toInt()) // dark translucent background for contrast on white pages
                cornerRadius = dpToPx(4f).toFloat()
            }
            setPadding(dpToPx(6f), dpToPx(2f), dpToPx(6f), dpToPx(2f))
            visibility = View.GONE
        }
        val lp = LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            marginStart = dpToPx(8f)
            bottomMargin = dpToPx(8f)
        }
        addView(tv, lp)
        enhanceStatusView = tv
        return tv
    }

    private fun dpToPx(dp: Float): Int = (dp * resources.displayMetrics.density).toInt()

    /**
     * MihonSY: shows the enhancement outcome badge. Success shows which engine actually ran
     * plus the real elapsed time; failure/skip shows 跳过. No-op unless enhancement is on
     * AND the status toggle is on. Enhancement itself runs synchronously inside the Coil
     * decoder, so this is only called from the Coil success/error listeners — plus
     * PagerPageHolder for the pre-decoded bitmap path (SY: Page 优化，耗时来自预处理阶段).
     *
     * Komiho (2026-09-17): the success label reports the **engine that really produced the
     * image** — `NPU OK` / `GPU OK` / `CPU OK` — read from [Waifu2x.engineFor] rather than
     * from the selected model. A silent NPU→Vulkan fallback used to render identically to a
     * genuine NPU run, which made the cross-HTP experiment unreadable from the screen.
     *
     * Komiho (2026-09-19): it is looked up **by page index**. Reading the single global slot
     * meant a concurrent page's fallback could mislabel this page (`CPU OK` on a page that ran
     * on the NPU); see [Waifu2x.engineFor].
     */
    internal fun showEnhancementOutcome(success: Boolean, elapsedMillis: Long, output: String? = null) {
        val preferences = Injekt.get<ReaderPreferences>()
        val enabled = preferences.enhancementMode.get() != 0
        enhanceStatusValue = if (enabled) {
            if (success && !skipEnhance) "OK" else "SKIP"
        } else {
            null
        }
        if (enabled) {
            val tv = ensureEnhanceStatusView()
            val badgeText = if (success) {
                String.format(
                    java.util.Locale.US,
                    "%s %.1fs",
                    enhancementEngineLabel(pageIndex),
                    elapsedMillis / 1000f,
                )
            } else {
                context.getString(R.string.reader_enhancement_skipped)
            }
            tv.text = if (success) {
                // Komiho (2026-09-26): 附输出分辨率（如 1080×1620）—— 降采样核/开关排障时
                // 直接看最终出图尺寸，不用再猜链路走到哪一步。
                badgeText + output?.let { " $it" }.orEmpty()
            } else {
                badgeText
            }
            enhanceBadgeText = badgeText
            tv.visibility = if (preferences.showEnhancementStatus.get()) View.VISIBLE else View.GONE
        } else {
            enhanceBadgeText = null
            enhanceStatusView?.visibility = View.GONE
        }
        notifyEnhanceStatus()
    }
    // MihonSY <--

    /**
     * Check if the image can be panned to the left
     */
    fun canPanLeft(): Boolean = canPan { it.left }

    /**
     * Check if the image can be panned to the right
     */
    fun canPanRight(): Boolean = canPan { it.right }

    /**
     * Check whether the image can be panned.
     * @param fn a function that returns the direction to check for
     */
    private fun canPan(fn: (RectF) -> Float): Boolean {
        (pageView as? SubsamplingScaleImageView)?.let { view ->
            RectF().let {
                view.getPanRemaining(it)
                return fn(it) > 1
            }
        }
        return false
    }

    /**
     * Pans the image to the left by a screen's width worth.
     */
    fun panLeft() {
        pan { center, view -> center.also { it.x -= view.width / view.scale } }
    }

    /**
     * Pans the image to the right by a screen's width worth.
     */
    fun panRight() {
        pan { center, view -> center.also { it.x += view.width / view.scale } }
    }

    /**
     * Pans the image.
     * @param fn a function that computes the new center of the image
     */
    private fun pan(fn: (PointF, SubsamplingScaleImageView) -> PointF) {
        (pageView as? SubsamplingScaleImageView)?.let { view ->

            val target = fn(view.center ?: return, view)
            view.animateCenter(target)!!
                .withEasing(EASE_OUT_QUAD)
                .withDuration(250)
                .withInterruptible(true)
                .start()
        }
    }

    private fun prepareNonAnimatedImageView() {
        if (pageView is SubsamplingScaleImageView) return
        removeView(pageView)

        pageView = if (isWebtoon) {
            WebtoonSubsamplingImageView(context)
        } else {
            SubsamplingScaleImageView(context)
        }.apply {
            setMaxTileSize(ImageUtil.hardwareBitmapThreshold)
            setDoubleTapZoomStyle(SubsamplingScaleImageView.ZOOM_FOCUS_CENTER)
            setPanLimit(SubsamplingScaleImageView.PAN_LIMIT_INSIDE)
            setMinimumTileDpi(180)
            setOnStateChangedListener(
                object : SubsamplingScaleImageView.OnStateChangedListener {
                    override fun onScaleChanged(newScale: Float, origin: Int) {
                        this@ReaderPageImageView.onScaleChanged(newScale)
                    }

                    override fun onCenterChanged(newCenter: PointF?, origin: Int) {
                        // Not used
                    }
                },
            )
            setOnClickListener { this@ReaderPageImageView.onViewClicked() }
        }
        addView(pageView, MATCH_PARENT, MATCH_PARENT)
        if (panelSelectionOverlay.parent == null) {
            addView(panelSelectionOverlay, MATCH_PARENT, MATCH_PARENT)
        }
        if (panelCardOverlay.parent == null) {
            addView(panelCardOverlay, MATCH_PARENT, MATCH_PARENT)
        }
        panelSelectionOverlay.bringToFront()
        panelCardOverlay.bringToFront()
    }

    private fun SubsamplingScaleImageView.setupZoom(config: Config?) {
        // 普通阅读 5x；分镜模式允许更大的自动聚焦倍数，否则小格会被截掉一部分。
        maxScale = scale * if (config?.panelReading == true) {
            PANEL_MAX_ZOOM_SCALE
        } else {
            MAX_ZOOM_SCALE
        }
        // Komiho: 关闭「双击缩放」时把双击目标设成当前缩放 —— 双击等于不放大。
        // 配合 `Pager.tapImmediate`：没有双击判定后，点击翻页才能做到抬手即启动。
        doubleTapZoomEnabled = config?.doubleTapZoom != false
        doubleTapZoomScale = scale * 2
        setDoubleTapZoomScale(if (doubleTapZoomEnabled) doubleTapZoomScale else scale)

        when (config?.zoomStartPosition) {
            ZoomStartPosition.LEFT -> setScaleAndCenter(scale, PointF(0F, 0F))
            ZoomStartPosition.RIGHT -> setScaleAndCenter(scale, PointF(sWidth.toFloat(), 0F))
            ZoomStartPosition.CENTER -> setScaleAndCenter(scale, center)
            null -> {}
        }
    }

    private fun setNonAnimatedImage(
        data: Any,
        config: Config,
    ) = (pageView as? SubsamplingScaleImageView)?.apply {
        setDoubleTapZoomDuration(config.zoomDuration.getSystemScaledDuration())
        setMinimumScaleType(
            if (config.panelReading) SCALE_TYPE_CENTER_INSIDE else config.minimumScaleType,
        )
        setPanEnabled(!config.panelReading)
        setZoomEnabled(!config.panelReading)
        setMinimumDpi(1) // Just so that very small image will be fit for initial load
        setCropBorders(config.cropBorders)
        setOnImageEventListener(
            object : SubsamplingScaleImageView.DefaultOnImageEventListener() {
                override fun onReady() {
                    setupZoom(config)
                    if (isVisibleOnScreen()) landscapeZoom(true)
                    this@ReaderPageImageView.onImageLoaded()
                }

                override fun onImageLoadError(e: Exception) {
                    this@ReaderPageImageView.onImageLoadError(e)
                }
            },
        )

        when (data) {
            is BitmapDrawable -> {
                currentDisplayedBitmap = data.bitmap
                // Komiho (2027-01-02): P4 —— 一律按 cached 源交给 SSIV：增强结果位图可能同时被
                // ebc / 分镜 handoff 引用，SSIV recycle() 时不回收位图（由 GC 统一回收），
                // 避免共享位图被提前 recycle 导致缓存死条目与整页重算。
                setImage(ImageSource.cachedBitmap(data.bitmap))
                isVisible = true
            }
            // MihonSY: when enhancement is on, decode through Coil so the enhancer
            // runs inside the decoder (on a background thread, at higher resolution).
            // When enhancement is off, keep the original SSIV direct-decode path.
            // Enhancement now applies to every reading mode (webtoon/strip included).
            is BufferedSource -> {
                val preferences = Injekt.get<ReaderPreferences>()
                // Komiho 诊断：这一页到底是什么格式。JPEG/PNG/WebP/GIF 走标准链，AVIF/JXL/HEIF
                // 只有 JNI 解码器认得 —— 「某页特别卡」时格式是第一嫌疑（AVIF/HEIF 软解很慢）。
                val detectedType = runCatching {
                    ImageUtil.findImageType { data.peek().inputStream() }?.name ?: "UNKNOWN"
                }.getOrNull() ?: "?"
                // Komiho: E-Ink 灰阶化也必须走这条 Coil / 自定义解码器链 ——
                // 下面那条 SSIV 直解路径完全绕过位图处理，灰阶化会形同虚设。
                // 这与「必须强制 customDecoder」是同一个原因。
                val einkGrayOn = Injekt.get<UiPreferences>().isEinkGrayscaleActive
                // MihonSY: only enhance streams that actually look like a standard
                // image (JPEG/PNG/WebP/GIF magic). Downloaded chapters packed as CBZ
                // (encrypted or raw archives) can yield non-image streams; feeding
                // those to the enhancement decoder crashed the reader. Non-standard
                // streams fall back to the original SSIV direct-decode path.
                // Komiho: 深度裁剪边缘开启时也必须走这条链 —— SSIV 直解路径带不上
                // aggressiveCrop 参数（它内部按纯白边算法裁边），会退回标准裁切。
                // Komiho: 伽马在 12 以下走解码期 LUT，也必须走这条链，否则 SSIV 直解绕过像素处理，
                // 滤镜静默失效。12+ 由显示层 shader 做，不需要为它改解码路径。
                val gammaNeedsDecode = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                    preferences.gammaValueOrNull() != null
                val enhancementOn = (
                    preferences.enhancementMode.get() != 0 ||
                        einkGrayOn ||
                        config.cropBordersAggressive ||
                        gammaNeedsDecode
                    ) &&
                    isStandardImageStream(data)
                if (!enhancementOn) {
                    setHardwareConfig(ImageUtil.canUseHardwareBitmap(data))
                    // Komiho: 这里不能再用 `ImageSource.inputStream(data.inputStream())` ——
                    // SSIV 的 OpenStreamProvider 明确标注「not reusable」，每次 openStream() 都返回
                    // 同一个流实例。只要 SSIV 二次打开（View 复用换页 / 尺寸变化重建 / 首帧失败
                    // 重试），拿到的就是已读空的流 → 它的 Decoder.init 里 newInstance 返回 null →
                    // 抛 "Image decoder failed to initialize and get image size"。
                    // 开「拆分双页」时一页被拆成两半、View 复用与重建最频繁，最先暴露。
                    // 改为「字节物化一次 + 每次 openStream 给一条新流」，彻底消掉这个失效模式。
                    val bytes = runCatching { data.readByteArray() }.getOrNull()
                    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                        "KomihoPageShow",
                        "page=$pageIndex engine=ssiv type=$detectedType bytes=${bytes?.size ?: 0}",
                    )
                    if (bytes == null || bytes.isEmpty()) {
                        onImageLoadError(
                            IllegalStateException("页面数据为空，无法交给查看器解码（page=$pageIndex）"),
                        )
                        return@apply
                    }
                    setImage(
                        ImageSource.provider(
                            object : InputProvider {
                                override fun openStream(): InputStream = ByteArrayInputStream(bytes)
                            },
                        ),
                    )
                    isVisible = true
                    return@apply
                }

                val startTime = android.os.SystemClock.uptimeMillis()
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "KomihoPageShow",
                    "page=$pageIndex engine=coil type=$detectedType enhanced=${preferences.enhancementMode.get() != 0 && !this@ReaderPageImageView.skipEnhance}",
                )
                // Komiho (2027-01-02): P1#5-P2 —— 每个请求独立的块槽（onSuccess 闭包捕获），
                // 旧请求被取消后迟到写槽也不会串到新请求。
                val chunkReqSlot = ChunkStripSlot()
                val request = ImageRequest.Builder(context)
                    .data(data)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    // Komiho: enhanced 只表达「真增强」。E-Ink 灰阶化开启时也要走这条链，
                    // 但不能因此把解码目标抬到 2048 再回缩 —— 那是白跑一趟高分辨率解码。
                    .enhanced(preferences.enhancementMode.get() != 0 && !this@ReaderPageImageView.skipEnhance)
                    .customDecoder(true)
                    // Komiho: webtoon 原始尺寸模式（1:1 显示）不下调 AI 面积回缩 ——
                    // 没有缩小就没有摩尔纹，回缩只会丢细节。
                    .originalSizeDisplay(config.minimumScaleType == SubsamplingScaleImageView.SCALE_TYPE_ORIGINAL_SIZE)
                    // Komiho 诊断：带上页号（prewarm 保持默认 false → 日志里显示 holder#N）。
                    .pageIndex(this@ReaderPageImageView.pageIndex)
                    // Komiho (2027-01-02): P1#5-P2 分块显示 —— webtoon 非原始尺寸模式下，
                    // 满足门控的超长页由解码器产出块列表写进**本请求独有**的 chunkSlot
                    // （局部 val 被 onSuccess 闭包捕获；每次请求新建，迟到的旧解码写进它
                    // 自己的孤儿槽，不会串到新请求。enhanceStripChunks 内部判门控）。
                    .chunkStripSlot(
                        if (
                            isWebtoon &&
                            config.minimumScaleType != SubsamplingScaleImageView.SCALE_TYPE_ORIGINAL_SIZE
                        ) {
                            chunkReqSlot
                        } else {
                            null
                        },
                    )
                    .target(
                        onSuccess = { result ->
                            coilRequestDisposable = null
                            val image = result as BitmapImage
                            currentDisplayedBitmap = image.bitmap
                            // Komiho (2027-01-02): P1#5-P2 分块显示 —— 取走本请求解码器写入的
                            // 块列表；命中则切 ChunkedPageView，首块占位图不进 SSIV。
                            val chunks = chunkReqSlot?.chunks
                            if (chunkReqSlot != null) chunkReqSlot.chunks = null
                            if (chunks != null) {
                                setChunks(chunks)
                                isVisible = true
                                // chunk 模式不走 SSIV（无 onReady），手动补首帧回执，
                                // 否则 holder 的进度圈与 imageLoaded 日志不会结束。
                                this@ReaderPageImageView.onImageLoaded()
                            } else {
                                // Komiho (2027-01-02): P4 —— 共享位图交 SSIV 时用 cached 源，禁止 SSIV
                                // recycle（位图可能同时在 ebc/handoff/其他 holder 中）。
                                setImage(ImageSource.cachedBitmap(image.bitmap))
                                isVisible = true
                            }
                            // Komiho: webtoon 条目是 WRAP_CONTENT，NPU 增强是同步解码，
                            // 常在 holder 还离屏（高度已量到 0）时就跑完。若此刻不把视图高度
                            // 定下来，增强图会落进 0 高度 SSIV，要等下次 RV 布局（滚进可视区）
                            // 才撑开 —— 表现就是「滚到才显示」。这里按 bitmap 宽高比预置真实
                            // 高度并立即 requestLayout，让增强图一算完就显示。
                            if (this@ReaderPageImageView.isWebtoon) {
                                val bmp = image.bitmap
                                if (bmp.width > 0) {
                                    val lpBefore = this@ReaderPageImageView.layoutParams
                                    val mBefore = lpBefore as? android.view.ViewGroup.MarginLayoutParams
                                    val viewWidth = this@ReaderPageImageView.width.takeIf { it > 0 }
                                        ?: this@ReaderPageImageView.context.resources.displayMetrics.widthPixels
                                    val computedHeight = if (chunks != null) {
                                        chunkDisplayHeight(viewWidth)
                                    } else {
                                        (bmp.height * viewWidth / bmp.width.toFloat()).toInt()
                                    }
                                    this@ReaderPageImageView.layoutParams?.height = computedHeight
                                    this@ReaderPageImageView.requestLayout()
                                    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                                        "WebtoonLayout",
                                        "imgSet page=$pageIndex bmp=${bmp.width}x${bmp.height} " +
                                            "chunks=${chunks?.chunks?.size ?: 0} " +
                                            "viewW=${this@ReaderPageImageView.width} viewH=${this@ReaderPageImageView.height} " +
                                            "useW=$viewWidth computedH=$computedHeight " +
                                            "lp=${lpBefore?.javaClass?.simpleName} lpW=${lpBefore?.width} " +
                                            "lpH=${lpBefore?.height}->${this@ReaderPageImageView.layoutParams?.height} " +
                                            "ms=${mBefore?.marginStart} me=${mBefore?.marginEnd}",
                                    )
                                }
                            }
                            // Komiho: 尺寸门 / HARDWARE / 输入已回收这些「什么都没做」的情况由增强器
                            // 登记成 skip。角标必须显示 skip —— 否则会落回 engineLabel 的默认值
                            // `CPU OK`，看着像 CPU 做过增强（实测 1600×10064 这类大图就是如此）。
                            val skipped = EnhanceTimings.takeSkipped(pageIndex)
                            // Komiho (2026-10-13): 计时只取一次——既做角标耗时，也判「真增强过」。
                            val timing = EnhanceTimings.take(pageIndex)
                            // Komiho (2026-10-13): 被抢占打断（快速翻页 / 预热抢占）的页：
                            // 无成功计时、无 skip 标记，但有打断记录。角标要显示「跳过」，
                            // 不能冒充引擎 OK + 墙钟假耗时；holder 也据此在停顿后补算一次。
                            // Komiho (2026-10-16): 判据加上应用层登记（[EnhanceTimings.hasInterrupted]，
                            // 由 MihonSyEnhancer 在抢占当场写入、按页保留）—— 原生那一个单槽会被下一次
                            // 推理清掉，只靠它会让角标在部分抢占页上误报成引擎 OK。这里**只读不消费**：
                            // 消费留给 holder 的停顿补算（否则它永远看不到这份标记）。
                            val aborted = !skipped && timing == null &&
                                (EnhanceTimings.hasInterrupted(pageIndex) || Waifu2x.wasAborted(pageIndex))
                            currentImageEnhanced = timing != null || skipped
                            onDecodeCompleted?.invoke(currentImageEnhanced, aborted)
                            showEnhancementOutcome(
                                success = !skipped && !aborted,
                                // Komiho: 优先用解码器登记的实际计算耗时（解码 + 增强，已剔除等锁）；
                                // 取不到才回退 Coil 外层墙钟（含排队会虚高）。
                                elapsedMillis = when {
                                    skipped -> 0L
                                    timing != null -> timing
                                    else -> android.os.SystemClock.uptimeMillis() - startTime
                                },
                                output = "${image.bitmap.width}×${image.bitmap.height}",
                            )
                        },
                    )
                    .listener(
                        onError = { _, _ ->
                            coilRequestDisposable = null
                            onImageLoadError(null)
                            // Komiho (2026-10-13): 失败也要回执——否则 holder 的补算在飞标记
                            // 永远不释放，之后真需要补算时会被自己挡住。
                            currentImageEnhanced = false
                            onDecodeCompleted?.invoke(false, false)
                            showEnhancementOutcome(
                                success = false,
                                elapsedMillis = android.os.SystemClock.uptimeMillis() - startTime,
                            )
                        },
                    )
                    .size(ViewSizeResolver(this@ReaderPageImageView))
                    .precision(Precision.INEXACT)
                    .cropBorders(config.cropBorders)
                    .cropBordersAggressive(config.cropBordersAggressive)
                    .crossfade(false)
                    .build()
                cancelPendingCoilRequest()
                coilRequestDisposable = context.imageLoader.enqueue(request)
            }
            else -> {
                throw IllegalArgumentException("Not implemented for class ${data::class.simpleName}")
            }
        }
    }

    private fun prepareAnimatedImageView() {
        if (pageView is AppCompatImageView) return
        removeView(pageView)

        pageView = if (isWebtoon) {
            AppCompatImageView(context)
        } else {
            PhotoView(context)
        }.apply {
            adjustViewBounds = true

            if (this is PhotoView) {
                setScaleLevels(1F, 2F, MAX_ZOOM_SCALE)
                // Force 2 scale levels on double tap
                setOnDoubleTapListener(
                    object : GestureDetector.SimpleOnGestureListener() {
                        override fun onDoubleTap(e: MotionEvent): Boolean {
                            // Komiho: 关闭「双击缩放」后不再放大。
                            // 读字段而不是 config —— 开关要能即时生效，config 是加载那一刻的快照。
                            if (!doubleTapZoomEnabled) return false
                            if (scale > 1F) {
                                setScale(1F, e.x, e.y, true)
                            } else {
                                setScale(2F, e.x, e.y, true)
                            }
                            return true
                        }

                        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                            this@ReaderPageImageView.onViewClicked()
                            return super.onSingleTapConfirmed(e)
                        }
                    },
                )
                setOnScaleChangeListener { _, _, _ ->
                    this@ReaderPageImageView.onScaleChanged(scale)
                }
            }
        }
        addView(pageView, MATCH_PARENT, MATCH_PARENT)
    }

    private fun setAnimatedImage(
        data: Any,
        config: Config,
    ) = (pageView as? AppCompatImageView)?.apply {
        if (this is PhotoView) {
            setZoomTransitionDuration(config.zoomDuration.getSystemScaledDuration())
        }

        val request = ImageRequest.Builder(context)
            .data(data)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .target(
                onSuccess = { result ->
                    val drawable = result.asDrawable(context.resources)
                    setImageDrawable(drawable)
                    (drawable as? Animatable)?.start()
                    isVisible = true
                    this@ReaderPageImageView.onImageLoaded()
                },
            )
            .listener(
                onError = { _, result ->
                    onImageLoadError(result.throwable)
                },
            )
            .crossfade(false)
            .build()
        context.imageLoader.enqueue(request)
    }

    private fun Int.getSystemScaledDuration(): Int {
        // Komiho: E-Ink 下取 **1ms**（= 阅读器「双击动画时长」里那个"无动画"档位），
        // **不能给 0** —— 这条时长会喂给 SSIV 的双击缩放动画，而它的缓动是手写的：
        // `easeInOutQuad(time, from, change, duration)` 里 `timeF = time / (duration / 2f)`，
        // duration=0 时 `0 / 0f` = NaN → `scale` 被写成 NaN（图画不出来、缩放失效），
        // 而且 `finished = scaleElapsed > 0` 会立刻判成动画已完成、把动画对象丢掉，
        // 之后再双击也回不到正常值，只能换页 / 重开阅读器重建视图（真机上复现）。
        // 1ms 时首帧取起始值（画面与当前完全一致）、次帧直接到终值，观感等同瞬时。
        // 这里同时覆盖 PhotoView 的 `setZoomTransitionDuration`。
        if (EinkMotion.isAnimationOff) return 1
        return (this * context.animatorDurationScale).toInt().coerceAtLeast(1)
    }

    /**
     * All of the config except [zoomDuration] will only be used for non-animated image.
     */
    data class Config(
        val zoomDuration: Int,
        val minimumScaleType: Int = SCALE_TYPE_CENTER_INSIDE,
        val cropBorders: Boolean = false,
        /** Komiho: 分镜模式开启时禁用横页自动放大，避免和分镜聚焦抢缩放。 */
        val panelReading: Boolean = false,
        // Komiho: 深度裁剪边缘；单独为 true 无效果，解码器按 cropBorders && cropBordersAggressive 消费。
        val cropBordersAggressive: Boolean = false,
        val zoomStartPosition: ZoomStartPosition = ZoomStartPosition.CENTER,
        val landscapeZoom: Boolean = false,
        /**
         * Komiho: 是否允许双击放大。
         *
         * 关闭后页漫的点击翻页才能做到「抬手即启动」—— 打开时 `GestureDetector` 必须等
         * 双击判定超时（约 300ms）才敢确认是单击，那 300ms 就是点击翻页的固定延迟。
         */
        val doubleTapZoom: Boolean = true,
    )

    enum class ZoomStartPosition {
        LEFT,
        CENTER,
        RIGHT,
    }
}

private const val MAX_ZOOM_SCALE = 5F

/** 分镜模式的最大自动聚焦倍数（相对整页 fit 比例）。 */
private const val PANEL_MAX_ZOOM_SCALE = 10F

/** 分镜聚焦动画时长。 */
private const val PANEL_FOCUS_DURATION_MS = 280L

/** 分镜取景保留边距：可用区域占视图的比例。 */
private const val PANEL_FOCUS_PADDING = 0.92F

/**
 * 「跨页扫描」的宽高比区间。
 *
 * 只有落在这个区间的图才被当成「左右并排两页」自动放大到填满高度（见 [isSpreadAspectRatio]）。
 *
 * 原来是 `1.3..1.8`，把常见**单页横图**也圈了进去 —— 最典型的是 1920×1080（1.78），
 * 于是「适应屏幕」先完整显示、500ms 后又被放大成「适应高度」的样子，左右被裁掉
 * （issue #18）。相邻的 16:10（1.6）和 4:3（1.33）同样会被误伤。
 *
 * 收紧到 `1.4..1.55`：两页 3:4 并排 ≈ 1.5、A4 双页 ≈ 1.414 仍会放大，
 * 而 4:3 / 16:10 / 16:9 的单页横图不再触发。比例在这个区间之外的跨页扫描
 * 只是不自动放大，双击仍可手动放。
 */
private const val SPREAD_MIN_RATIO = 1.4F
private const val SPREAD_MAX_RATIO = 1.55F

/**
 * MihonSY: true when the stream begins with a known image magic number
 * (JPEG/PNG/WebP/GIF). Downloaded CBZ-packed chapters can hand the reader a
 * non-image stream (encrypted/raw archive data); the enhancement decoder
 * crashes on those, so they must skip enhancement and use the standard path.
 * [BufferedSource.peek] does not consume the stream.
 */
internal fun isStandardImageStream(source: BufferedSource): Boolean {
    return try {
        source.peek().use { peek ->
            val head = peek.readByteArray(16)
            (head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()) || // JPEG
                (head.size >= 8 && head[0] == 0x89.toByte() && head[1] == 0x50.toByte() && head[2] == 0x4E.toByte() && head[3] == 0x47.toByte() && head[4] == 0x0D.toByte() && head[5] == 0x0A.toByte() && head[6] == 0x1A.toByte() && head[7] == 0x0A.toByte()) || // PNG
                (head.size >= 12 && head[0] == 0x52.toByte() && head[1] == 0x49.toByte() && head[2] == 0x46.toByte() && head[3] == 0x46.toByte() && head[8] == 0x57.toByte() && head[9] == 0x45.toByte() && head[10] == 0x42.toByte() && head[11] == 0x50.toByte()) || // WEBP
                (head.size >= 6 && head[0] == 0x47.toByte() && head[1] == 0x49.toByte() && head[2] == 0x46.toByte() && head[3] == 0x38.toByte()) // GIF
        }
    } catch (e: Exception) {
        false
    }
}

/**
 * Komiho: engine tag for the badge. CPU 档（Lanczos3 / Catmull-Rom）本身就是 CPU，直接标
 * `CPU OK`；AI 档要看原生侧真正跑的是哪台引擎 —— 见 [Waifu2x.engineFor]。
 *
 * 2026-09-19：按**页号**取引擎，而不是读全局 `lastEngine`。增强是并发跑的（预取 + 当前页），
 * 全局槽会被别的页覆盖 —— 曾出现「明明跑的是 NPU，角标却显示 CPU OK」。
 */
internal fun enhancementEngineLabel(pageIndex: Int): String =
    when (Injekt.get<ReaderPreferences>().enhancementMode.get()) {
        // CPU resampler modes (2 = Lanczos3, 3 = Catmull-Rom) never touch the native engines.
        2, 3 -> "CPU OK"
        else -> when (Waifu2x.engineFor(pageIndex)) {
            // 骁龙 HTP 与 MTK APU 都算 NPU —— 两者都已校验「全量委托」，不会把 CPU 回退
            // 标成 NPU（见 QNN/LiteRT 的初始化分支）。
            Waifu2x.EngineKind.QNN_HTP -> "NPU OK"
            Waifu2x.EngineKind.LITERT_NPU -> "NPU OK"
            Waifu2x.EngineKind.NCNN_VULKAN -> "GPU OK"
            // Komiho (2026-10-25): NONE 不再表示「CPU 兜底」—— 那条路径已删除。
            // 它现在只表示「本页没有 AI 结果」，此时 `success` 必为 false、角标走
            // 「跳过」文案，这里的值只是兜底，不再冒充 CPU 完成。
            Waifu2x.EngineKind.NONE -> "SKIP"
        }
    }
