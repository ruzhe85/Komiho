package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.content.res.Resources
import android.graphics.drawable.BitmapDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import mihon.core.common.archive.ArchivePasswordException
import eu.kanade.tachiyomi.util.pdf.PdfPasswordException
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMargins
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.databinding.ReaderErrorBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import eu.kanade.tachiyomi.util.system.dpToPx
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import okio.Buffer
import okio.BufferedSource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Komiho 诊断：条漫路径的绑定 / 增强日志。pager 那侧用的是 `Waifu2xPrefetch` / `Waifu2xHolder`，
 * 条漫原先一条日志都没有，重复解码只能从 Waifu2xTiming 的 `holder#N` 反推。
 */
private const val KOMIHA_WEBTOON_TAG = "Waifu2xWebtoon"

/**
 * Holder of the webtoon reader for a single page of a chapter.
 *
 * @param frame the root view for this holder.
 * @param viewer the webtoon viewer.
 * @constructor creates a new webtoon holder.
 */
class WebtoonPageHolder(
    private val frame: ReaderPageImageView,
    viewer: WebtoonViewer,
) : WebtoonBaseHolder(frame, viewer) {

    /** 当前 holder 已超分/已显示的最终位图；未就绪时返回 null。 */
    fun displayedBitmap(): android.graphics.Bitmap? = frame.displayedBitmap()

    /**
     * Komiho (2027-01-01): 当前显示位图是否「终态图」的真值（P0#2）—— 即无需再跑增强：
     * 真增强成功（EnhanceTimings 有耗时）或永久跳过（尺寸门 / HARDWARE 输入，重算也只会被
     * 同一道门挡回来）。注意 [ReaderPageImageView.currentImageEnhanced] 对 skipped 也为 true，
     * 所以命名为 Final 而非 Enhanced，避免把「跳过但已是终态」误读成「被增强过」。
     *
     * [displayedEnhancedOverride] 覆写不经过 Coil 的两条路径（分镜交接 / PDF 增强）；
     * 其余回退 frame.currentImageEnhanced（Coil 成功/失败回调维护）。
     * 分镜收编位图（pauseHolders / collectVisible / open 复用）据此归槽，替代按偏好猜。
     */
    private var displayedEnhancedOverride: Boolean? = null

    fun isDisplayingFinalBitmap(): Boolean =
        (frame.isChunkDisplay || displayedBitmap() != null) &&
            (displayedEnhancedOverride ?: frame.currentImageEnhanced)

    /** Komiho (2027-01-02): P1#5-P2 —— 当前是否分块显示（分镜收编/退出补齐跳过此类页，
     * 由分镜自己的解码/增强路径负责，P3 再做分镜按块映射）。 */
    fun isChunkDisplay(): Boolean = frame.isChunkDisplay

    /** P3：分镜直接消费的块列表（chunk 页非空）。 */
    fun panelStrip(): eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks? = frame.panelStrip

    /**
     * Komiho (2027-01-01): P1#4 缓存键的视图尺寸桶 —— 旋转 / 分屏 / 折叠屏展开后尺寸变化，
     * 键不同 → 不会复用按旧视图尺寸生成的位图（areaDownscale 依赖视图尺寸）。
     */
    private fun viewBucket(): Pair<Int, Int> {
        val w = viewer.recycler.width.takeIf { it > 0 }
            ?: viewer.activity.resources.displayMetrics.widthPixels
        val h = viewer.recycler.height.takeIf { it > 0 }
            ?: viewer.activity.resources.displayMetrics.heightPixels
        return w to h
    }

    private var panelNeedsRefresh = false

    /**
     * Komiho (2027-01-02): holder 当前是否有在途 Coil 解码/增强。
     * 进入分镜不再取消在途请求（取消会让分镜对同一页重跑一遍 NPU）：未落成的页由分镜等待
     * holder 解码完成回调收编（见 WebtoonViewer.onHolderDecodeCompletedDuringPanel）。
     */
    fun isDecodePending(): Boolean = frame.hasPendingCoilRequest()

    fun boundPage(): ReaderPage? = page

    /** 退出分镜模式：只在确实需要时重置渲染守卫并重新走正常渲染流程（可复用分镜缓存的增强图）。 */
    fun refreshAfterPanelMode(force: Boolean = false) {
        val shouldRefresh = force || panelNeedsRefresh
        panelNeedsRefresh = false
        if (!shouldRefresh) return
        if (page == null) return
        // Komiho (2027-01-02): 通用修复 —— 「进分镜取消过在途请求 / 有 handoff」不等于画面丢了。
        // holder 仍持有终态画面时不重渲染：既避免重发 Coil（普通页重新增强、分块页重 5 段推理），
        // 也避免 setImage 改页高造成退出分镜位置漂移。仅当画面确实为空/被回收/曾为原图才重建。
        if (frame.hasFinalDisplayedContent()) return
        loadJob?.cancel()
        renderedPage = null
        renderedEnhancementMode = -1
        renderedEnhancementKey = ""
        // Komiho (2027-01-01): 重新渲染前清掉来源真值覆写，避免沿用上一张位图的来源（P0#2）。
        displayedEnhancedOverride = null
        frame.cancelPendingCoilRequest()
        loadJob = scope.launch { loadPageAndProcessStatus() }
    }

    /**
     * Loading progress bar to indicate the current progress.
     */
    private val progressIndicator = createProgressIndicator()

    /**
     * Progress bar container. Needed to keep a minimum height size of the holder, otherwise the
     * adapter would create more views to fill the screen, which is not wanted.
     */
    private lateinit var progressContainer: ViewGroup

    /**
     * Error layout to show when the image fails to load.
     */
    private var errorLayout: ReaderErrorBinding? = null

    /**
     * Getter to retrieve the height of the recycler view.
     */
    private val parentHeight
        get() = viewer.recycler.height

    /**
     * Page of a chapter.
     */
    private var page: ReaderPage? = null

    private val scope = MainScope()

    /**
     * Job for loading the page.
     */
    private var loadJob: Job? = null

    /**
     * Komiho (2026-09-23): 已经渲染出来的页，以及当时的增强指纹。
     *
     * [bind] 每次都会重启 [loadPageAndProcessStatus]，而后者用 `collectLatest` 订阅
     * [ReaderPage.statusFlow] —— StateFlow 会把当前值**重放**给新订阅者，所以一页只要已经是
     * Ready，**任何一次重新绑定都会立刻再跑一遍 [setImage]**。偏偏增强请求是 memory/disk 双
     * DISABLED 的（[ReaderPageImageView] 里刻意不留缓存），重跑一次就是一次完整解码 + 增强
     * （实测单页 2.5~6s，日志里同一页连着算两遍）。
     *
     * pager 那边靠 `renderedKey` 系列挡住同页重复渲染，条漫一直没有这道守卫 —— 这里补上。
     * 指纹取 [ReaderPreferences.enhancementCacheKey]：换模型 / 换倍率 / 改裁边都会变，
     * 所以「改设置要立刻生效」不受影响；只有设置没变时的重复绑定才会被跳过（画面还在，不需重画）。
     */
    private var renderedPage: ReaderPage? = null
    private var renderedEnhancementMode = -1
    private var renderedEnhancementKey = ""

    init {
        refreshLayoutParams()

        frame.onImageLoaded = {
            onImageDecoded()
            run {
                val lp = frame.layoutParams as? android.view.ViewGroup.MarginLayoutParams
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "WebtoonLayout",
                    "imageLoaded page=${page?.index ?: -1} side=${viewer.config.sidePadding} " +
                        "frameW=${frame.width} frameH=${frame.height} " +
                        "lp=${frame.layoutParams?.javaClass?.simpleName} lpW=${lp?.width} lpH=${lp?.height} " +
                        "ms=${lp?.marginStart} me=${lp?.marginEnd}",
                )
            }
            // MihonSY: with "original resolution" the image is drawn at 1:1 pixels, but the
            // view still measures its height at fit-width ratio (imageWidth * screenWidth),
            // which is taller than the 1:1 image and leaves a large black gap below each
            // strip. Match the item height to the image's real 1:1 height instead.
            if (viewer.config.originalSize && frame.imageSHeight > 0) {
                frame.layoutParams?.height = frame.imageSHeight
                frame.requestLayout()
            }
            // MihonSY: page image is Ready — let the auto-webtoon check run immediately
            // (its own guards make it a cheap no-op once done/decided).
            page?.let { viewer.activity.onPageLoaded(it) }
        }
        frame.onImageLoadError = { error -> setError(error) }
        frame.onScaleChanged = { viewer.activity.hideMenu() }
        frame.onEnhanceStatusChanged = { status ->
            if (!viewer.isPanelModeActive && viewer.currentPage === page) {
                viewer.activity.viewModel.setEnhanceStatus(status)
            }
        }
        // Komiho (2027-01-01): P1#4 —— Coil 解码成功且为终态图时写进增强缓存，滚出 view cache
        // 后重绑可直接命中（免 Coil 重解码 + 重增强）。失败/未增强不写。
        frame.onDecodeCompleted = { enhanced, aborted ->
            val p = page
            if (p != null && enhanced && !aborted && renderedPage === p) {
                val bucket = viewBucket()
                if (frame.isChunkDisplay) {
                    // Komiho (2027-01-02): P4 —— 分块结果整页入 ebc（键含分块类别），滚出重进命中
                    // 直接显示块列表，不再重跑 5 段 NPU。分镜期间也写：P4 已保证共享位图不被
                    // SSIV/持有方提前 recycle（cachedBitmap + ebc contains 守卫），写入安全。
                    frame.panelStrip?.let { strip ->
                        viewer.enhancedBitmapCache.putChunks(
                            p,
                            bucket.first,
                            bucket.second,
                            renderedEnhancementKey,
                            strip,
                        )
                    }
                } else {
                    // Komiho (2027-01-01): P1#4 —— Coil 解码成功且为终态图时写进增强缓存，滚出 view cache
                    // 后重绑可直接命中（免 Coil 重解码 + 重增强）。失败/未增强不写。
                    val bmp = frame.displayedBitmap()
                    if (bmp != null && !bmp.isRecycled) {
                        viewer.enhancedBitmapCache.put(
                            p,
                            bucket.first,
                            bucket.second,
                            renderedEnhancementKey,
                            bmp,
                        )
                    }
                }
            }
            if (p != null && viewer.isPanelModeActive) {
                // Komiho (2027-01-02): 分镜期间 holder 的在途解码落地 —— 交给分镜收编进缓存
                // （分镜自身不跑 NPU）。
                viewer.onHolderDecodeCompletedDuringPanel(p, this)
            } else if (p != null && enhanced && !aborted && renderedPage === p) {
                viewer.onHolderResultReady()
            }
        }
    }

    fun notifyEnhanceStatus() {
        if (!viewer.isPanelModeActive && viewer.currentPage === page) {
            frame.notifyEnhanceStatus()
        }
    }

    /**
     * Binds the given [page] with this view holder, subscribing to its state.
     */
    fun bind(page: ReaderPage) {
        // Komiho 诊断：条漫没有 pager 那套 holder 日志，重复绑定只能靠这一行看出来
        // （同一 id 出现两次 = 同一个 holder 被重绑；不同 id = holder 被重建）。
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            KOMIHA_WEBTOON_TAG,
            "bind page=${page.index} id=${System.identityHashCode(this)}",
        )
        this.page = page
        displayedEnhancedOverride = null
        loadJob?.cancel()
        loadJob = scope.launch { loadPageAndProcessStatus() }
        refreshLayoutParams()
    }

    private fun refreshLayoutParams() {
        val margin = (Resources.getSystem().displayMetrics.widthPixels * (viewer.config.sidePadding / 100f)).toInt()
        frame.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            if (!viewer.isContinuous) {
                bottomMargin = 15.dpToPx
            }

            marginEnd = margin
            marginStart = margin
        }
        val lp = frame.layoutParams as? android.view.ViewGroup.MarginLayoutParams
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "WebtoonLayout",
            "refreshLayout page=${page?.index ?: -1} side=${viewer.config.sidePadding} margin=$margin " +
                "frameW=${frame.width} frameH=${frame.height} " +
                "lp=${frame.layoutParams?.javaClass?.simpleName} lpW=${lp?.width} lpH=${lp?.height} " +
                "ms=${lp?.marginStart} me=${lp?.marginEnd}",
        )
    }

    /** 图片显示配置 —— 字节流与预渲染位图两条路径共用同一套。 */
    private fun imageConfig() = ReaderPageImageView.Config(
        zoomDuration = viewer.config.doubleTapAnimDuration,
        minimumScaleType = if (viewer.config.originalSize) {
            SubsamplingScaleImageView.SCALE_TYPE_ORIGINAL_SIZE
        } else {
            SubsamplingScaleImageView.SCALE_TYPE_FIT_WIDTH
        },
        cropBorders =
        (viewer.config.imageCropBorders && viewer.isContinuous) ||
            (viewer.config.continuousCropBorders && !viewer.isContinuous),
        // Komiho: 深度裁剪边缘只在裁边开启的那条分支上有意义。
        cropBordersAggressive = viewer.config.imageCropBordersAggressive && (
            (viewer.config.imageCropBorders && viewer.isContinuous) ||
                (viewer.config.continuousCropBorders && !viewer.isContinuous)
            ),
    )

    /**
     * Called when the view is recycled and added to the view pool.
     */
    override fun recycle() {
        loadJob?.cancel()
        loadJob = null

        removeErrorLayout()
        frame.recycle()
        progressIndicator.setProgress(0)
        progressContainer.isVisible = true
        // Komiho (2026-09-26): frame.recycle() 已把当前图像清空，但这里必须同步清掉
        // 「已渲染」标记。否则 holder 被回收后重绑到同一页（该页仍 Ready）时，setImage()
        // 的 renderedPage===currentPage 守卫会命中而直接 return —— 既不重绘清空的图、也不隐藏
        // 转圈，表现为「转圈卡死，退出重进才恢复」。100+ 小图时回收/重绑极频繁，最易触发。
        // 清掉后重绑必走完整 setImage 重绘并隐藏转圈；非回收的重绑（适配器通知）不受影响。
        renderedPage = null
        renderedEnhancementMode = -1
        renderedEnhancementKey = ""
        panelNeedsRefresh = false
        // Komiho (2027-01-01): 回收后位图来源未知，清掉来源真值覆写（P0#2）。
        displayedEnhancedOverride = null
    }

    /**
     * Loads the page and processes changes to the page's status.
     *
     * Returns immediately if there is no page or the page has no PageLoader.
     * Otherwise, this function does not return. It will continue to process status changes until
     * the Job is cancelled.
     */
    private suspend fun loadPageAndProcessStatus() {
        val page = page ?: return
        val loader = page.chapter.pageLoader ?: return
        supervisorScope {
            launchIO {
                loader.loadPage(page)
            }
            page.statusFlow.collectLatest { state ->
                when (state) {
                    Page.State.Queue -> setQueued()
                    Page.State.LoadPage -> setLoading()
                    Page.State.DownloadImage -> {
                        setDownloading()
                        page.progressFlow.collectLatest { value ->
                            progressIndicator.setProgress(value)
                        }
                    }
                    Page.State.Ready -> setImage()
                    is Page.State.Error -> setError(state.error)
                }
            }
        }
    }

    /**
     * Called when the page is queued.
     */
    private fun setQueued() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is loading.
     */
    private fun setLoading() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is downloading
     */
    private fun setDownloading() {
        progressContainer.isVisible = true
        progressIndicator.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is ready.
     */
    private suspend fun setImage() {
        val currentPage = page ?: return
        if (viewer.isPanelModeActive) {
            panelNeedsRefresh = true
            return
        }
        // Komiho (2027-01-02): 分镜补算仍在跑这一页时不重复起 Coil（否则同一页双份 NPU）；
        // 等补算完成由 viewer 回调 refreshAfterPanelMode(force=true) 取 handoff 结果。
        if (viewer.isPanelDecodeInFlight(currentPage)) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                KOMIHA_WEBTOON_TAG,
                "page=${currentPage.index} defer reason=panel-decode-inflight " +
                    "id=${System.identityHashCode(this)}",
            )
            return
        }
        val preferences = Injekt.get<ReaderPreferences>()
        val enhancementMode = preferences.enhancementMode.get()
        val enhancementKey = preferences.enhancementCacheKey()
        if (
            renderedPage === currentPage &&
            renderedEnhancementMode == enhancementMode &&
            renderedEnhancementKey == enhancementKey
        ) {
            // 同一页 + 同一套「影响像素的设置」已经渲染过（另一条状态重发，或同一 holder 被重绑）
            // → 直接退出，不再烧一次解码 + 增强。画面还在，跳过不影响显示。
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                KOMIHA_WEBTOON_TAG,
                "page=${currentPage.index} skip reason=already-rendered " +
                    "id=${System.identityHashCode(this)}",
            )
            return
        }

        progressIndicator.setProgress(0)

        // Komiho (2027-01-02): 分镜退出时交接的块列表：直接分块显示，不再重复解码/增强。
        viewer.takePanelHandoffStrip(currentPage)?.let { strip ->
            displayedEnhancedOverride = true
            withUIContext {
                frame.pageIndex = currentPage.index
                frame.pageBackground = null
                frame.setChunks(strip)
                frame.setKnownEnhanceStatus(viewer.panelEnhanceStatusForPage(currentPage.index))
                val viewWidth = frame.width.takeIf { it > 0 }
                    ?: frame.context.resources.displayMetrics.widthPixels
                val height = frame.chunkDisplayHeight(viewWidth)
                frame.layoutParams?.let { lp ->
                    if (height > 0 && lp.height != height) {
                        lp.height = height
                        frame.requestLayout()
                    }
                }
                removeErrorLayout()
                frame.onImageLoaded()
            }
            renderedPage = currentPage
            renderedEnhancementMode = enhancementMode
            renderedEnhancementKey = enhancementKey
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                KOMIHA_WEBTOON_TAG,
                "render page=${currentPage.index} source=panel-strip " +
                    "id=${System.identityHashCode(this)}",
            )
            return
        }

        // 分镜退出时交接的整页增强位图：直接显示，不再重复解码/增强。
        viewer.takePanelHandoffBitmap(currentPage)?.takeIf { !it.bitmap.isRecycled }?.let { handoff ->
            val bitmap = handoff.bitmap
            // Komiho (2027-01-01): 来源真值随交接而来（P0#2）。
            displayedEnhancedOverride = handoff.enhanced
            withUIContext {
                frame.pageIndex = currentPage.index
                frame.pageBackground = null
                // 分镜收编的位图可能仍是本 holder 的 SSIV 正在显示的对象；
                // 再 setImage 会让 SSIV 先 recycle 当前位图，导致退出分镜直接黑屏。
                if (frame.displayedBitmap() !== bitmap) {
                    frame.setImage(BitmapDrawable(frame.resources, bitmap), imageConfig())
                }
                frame.setKnownEnhanceStatus(viewer.panelEnhanceStatusForPage(currentPage.index))
                if (bitmap.width > 0) {
                    val viewWidth = frame.width.takeIf { it > 0 }
                        ?: frame.context.resources.displayMetrics.widthPixels
                    frame.layoutParams?.let { lp ->
                        lp.height = (bitmap.height * viewWidth / bitmap.width.toFloat()).toInt()
                        frame.requestLayout()
                    }
                }
                removeErrorLayout()
            }
            renderedPage = currentPage
            renderedEnhancementMode = enhancementMode
            renderedEnhancementKey = enhancementKey
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                KOMIHA_WEBTOON_TAG,
                "render page=${currentPage.index} source=panel-cache " +
                    "id=${System.identityHashCode(this)}",
            )
            return
        }

        // Komiho (2027-01-01): P1#4 —— 增强结果缓存命中：滚出 view cache 再回来直接复用终态位图，
        // 免掉完整 Coil 重解码 + 重增强（基线：22 页 39 次推理，17 次重复）。
        // 键含视图尺寸桶与 enhancementCacheKey：旋转/分屏/改设置后键不同，不会复用到错尺寸位图。
        val vb = viewBucket()
        // Komiho (2027-01-02): P4 —— 分块列表命中：直接恢复块列表显示，不重跑 NPU。
        viewer.enhancedBitmapCache.getChunks(currentPage, vb.first, vb.second, enhancementKey)
            ?.let { strip ->
                displayedEnhancedOverride = true
                withUIContext {
                    frame.pageIndex = currentPage.index
                    frame.pageBackground = null
                    frame.setChunks(strip)
                    frame.setKnownEnhanceStatus("OK")
                    val viewWidth = frame.width.takeIf { it > 0 }
                        ?: frame.context.resources.displayMetrics.widthPixels
                    val height = frame.chunkDisplayHeight(viewWidth)
                    frame.layoutParams?.let { lp ->
                        if (height > 0 && lp.height != height) {
                            lp.height = height
                            frame.requestLayout()
                        }
                    }
                    removeErrorLayout()
                    frame.onImageLoaded()
                }
                renderedPage = currentPage
                renderedEnhancementMode = enhancementMode
                renderedEnhancementKey = enhancementKey
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    KOMIHA_WEBTOON_TAG,
                    "render page=${currentPage.index} source=enhanced-chunks " +
                        "id=${System.identityHashCode(this)}",
                )
                return
            }
        viewer.enhancedBitmapCache.get(currentPage, vb.first, vb.second, enhancementKey)
            ?.takeIf { !it.isRecycled }?.let { cached ->
                displayedEnhancedOverride = true
                withUIContext {
                    frame.pageIndex = currentPage.index
                    frame.pageBackground = null
                    if (frame.displayedBitmap() !== cached) {
                        frame.setImage(BitmapDrawable(frame.resources, cached), imageConfig())
                    }
                    frame.setKnownEnhanceStatus("OK")
                    if (cached.width > 0) {
                        val viewWidth = frame.width.takeIf { it > 0 }
                            ?: frame.context.resources.displayMetrics.widthPixels
                        frame.layoutParams?.let { lp ->
                            lp.height = (cached.height * viewWidth / cached.width.toFloat()).toInt()
                            frame.requestLayout()
                        }
                    }
                    removeErrorLayout()
                }
                renderedPage = currentPage
                renderedEnhancementMode = enhancementMode
                renderedEnhancementKey = enhancementKey
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    KOMIHA_WEBTOON_TAG,
                    "render page=${currentPage.index} source=enhanced-cache " +
                        "id=${System.identityHashCode(this)}",
                )
                return
            }

        // Komiho (2026-11-05): PDF 渲染兜底页直接给位图 —— 与分页模式同一条旁路，
        // 省掉「栅格化 → 编码成 WebP/JPEG → 再解码」的往返（编码 250–470ms/页 + 解码 ~40ms）。
        // 返回 null（渲染失败 / 超预算）时继续走下面的字节路径。
        currentPage.preRenderedBitmap?.let { provider ->
            val raw = withIOContext { runCatching { provider() }.getOrNull() }
            if (raw != null && !raw.isRecycled) {
                // 增强 / E-Ink 直接对渲染位图做，省掉「编码成字节 → 再解码」的往返。
                val metrics = viewer.activity.resources.displayMetrics
                val processed = runCatching {
                    withIOContext {
                        eu.kanade.tachiyomi.util.PdfRenderPostProcess.process(
                            raw,
                            viewWidth = metrics.widthPixels,
                            viewHeight = metrics.heightPixels,
                            pageIndex = currentPage.index,
                        )
                    }
                }.getOrNull()
                val bitmap = processed?.bitmap ?: raw
                // Komiho (2027-01-01): PDF 路径不经过 Coil，真值来自 process 的 enhanceMillis（P0#2）。
                displayedEnhancedOverride = processed != null && processed.enhanceMillis >= 0
                if (viewer.isPanelModeActive) {
                    panelNeedsRefresh = true
                    return
                }
                withUIContext {
                    frame.pageIndex = currentPage.index
                    frame.pageBackground = null
                    frame.setImage(BitmapDrawable(frame.resources, bitmap), imageConfig())
                    removeErrorLayout()
                }
                renderedPage = currentPage
                renderedEnhancementMode = enhancementMode
                renderedEnhancementKey = enhancementKey
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    KOMIHA_WEBTOON_TAG,
                    "render page=${currentPage.index} source=preRendered " +
                        "id=${System.identityHashCode(this)}",
                )
                return
            }
        }

        val streamFn = currentPage.stream ?: return

        try {
            val (source, isAnimated) = withIOContext {
                val source = streamFn().use { process(Buffer().readFrom(it)) }
                val isAnimated = ImageUtil.isAnimatedAndSupported(source)
                Pair(source, isAnimated)
            }
            if (viewer.isPanelModeActive) {
                panelNeedsRefresh = true
                return
            }
            // Komiho (2027-01-02): IO 读流期间分镜补算可能刚起跑/刚落成 —— 交图前再确认一次，
            // 避免同一页与分镜补算各跑一遍推理，或错过已落地的 handoff 结果。
            if (viewer.isPanelDecodeInFlight(currentPage)) {
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    KOMIHA_WEBTOON_TAG,
                    "page=${currentPage.index} defer reason=panel-decode-inflight-after-io " +
                        "id=${System.identityHashCode(this)}",
                )
                return
            }
            if (viewer.hasPanelHandoff(currentPage)) {
                setImage()
                return
            }
            withUIContext {
                // Komiho 诊断：条漫页号（条漫不走 PagerPreparedCache，来源只会是 holder）。
                frame.pageIndex = page?.index ?: -1
                frame.setImage(
                    source,
                    isAnimated,
                    imageConfig(),
                    page?.skipEnhance ?: false,
                )
                removeErrorLayout()
            }
            // 真的把图交出去之后才记账：上面的 catch 分支走不到这里 ⇒ 失败后仍可重来。
            renderedPage = currentPage
            renderedEnhancementMode = enhancementMode
            renderedEnhancementKey = enhancementKey
            // Komiho (2027-01-01): Coil 路径的真值由 frame.currentImageEnhanced 维护，清掉覆写（P0#2）。
            displayedEnhancedOverride = null
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                KOMIHA_WEBTOON_TAG,
                "render page=${currentPage.index} mode=$enhancementMode " +
                    "id=${System.identityHashCode(this)}",
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Komiho (2027-01-02): 回收/重绑取消 loadJob 属于正常流程，不能当错误弹错误布局
            //（日志 121022 中 view cache 收缩时出现 E/WebtoonPageHolder JobCancellationException）。
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e)
            withUIContext {
                setError(e)
            }
        }
    }

    private fun process(imageSource: BufferedSource): BufferedSource {
        if (viewer.config.dualPageRotateToFit) {
            return rotateDualPage(imageSource)
        }

        if (viewer.config.dualPageSplit) {
            val isDoublePage = ImageUtil.isWideImage(imageSource)
            if (isDoublePage) {
                val upperSide = if (viewer.config.dualPageInvert) ImageUtil.Side.LEFT else ImageUtil.Side.RIGHT
                return ImageUtil.splitAndMerge(imageSource, upperSide)
            }
        }

        return imageSource
    }

    private fun rotateDualPage(imageSource: BufferedSource): BufferedSource {
        val isDoublePage = ImageUtil.isWideImage(imageSource)
        return if (isDoublePage) {
            val rotation = if (viewer.config.dualPageRotateToFitInvert) -90f else 90f
            ImageUtil.rotateImage(imageSource, rotation)
        } else {
            imageSource
        }
    }

    /**
     * Called when the page has an error.
     */
    private fun setError(error: Throwable?) {
        progressContainer.isVisible = false
        initErrorLayout(error)
        // Komiho: 触发「正在打开」窗口的章节首图解码失败 → 收起提示（与条漫页同源）。
        val pg = page
        if (pg != null && pg.chapter.chapter.id == viewer.activity.viewModel.openingChapterId) {
            viewer.activity.viewModel.notifyFirstPageRendered()
        }
    }

    /**
     * Called when the image is decoded and going to be displayed.
     */
    private fun onImageDecoded() {
        progressContainer.isVisible = false
        removeErrorLayout()
    }

    /**
     * Creates a new progress bar.
     */
    private fun createProgressIndicator(): ReaderProgressIndicator {
        progressContainer = FrameLayout(context)
        frame.addView(progressContainer, MATCH_PARENT, parentHeight)

        val progress = ReaderProgressIndicator(context).apply {
            updateLayoutParams<FrameLayout.LayoutParams> {
                updateMargins(top = parentHeight / 4)
            }
        }
        progressContainer.addView(progress)
        return progress
    }

    /**
     * Initializes a button to retry pages.
     */
    private fun initErrorLayout(error: Throwable?): ReaderErrorBinding {
        // SY --> Komiho: 渲染期密码异常（WebDAV 加密包构造期漏网/密码被换）→ 直接弹密码框，
        // 输对后 submitArchivePassword 会整章重载，错误占位随之消失
        if (error is ArchivePasswordException) {
            viewer.activity.viewModel.openArchivePasswordDialog()
        } else if (error is PdfPasswordException) {
            viewer.activity.viewModel.openPdfPasswordDialog(wrongPassword = error.wrongPassword)
        }
        if (errorLayout == null) {
            errorLayout = ReaderErrorBinding.inflate(LayoutInflater.from(context), frame, true)
            errorLayout?.root?.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, (parentHeight * 0.8).toInt())
            errorLayout?.actionRetry?.setOnClickListener {
                if (error is ArchivePasswordException) {
                    viewer.activity.viewModel.openArchivePasswordDialog()
                } else if (error is PdfPasswordException) {
                    viewer.activity.viewModel.openPdfPasswordDialog(wrongPassword = error.wrongPassword)
                } else {
                    page?.let { it.chapter.pageLoader?.retryPage(it) }
                }
            }
        }

        val imageUrl = page?.imageUrl
        errorLayout?.actionOpenInWebView?.isVisible = imageUrl != null
        if (imageUrl != null) {
            if (imageUrl.startsWith("http", true)) {
                errorLayout?.actionOpenInWebView?.setOnClickListener {
                    val sourceId = viewer.activity.viewModel.manga?.source

                    val intent = WebViewActivity.newIntent(context, imageUrl, sourceId)
                    context.startActivity(intent)
                }
            }
        }

        errorLayout?.errorMessage?.text = with(context) { error?.formattedMessage }
            ?: context.stringResource(MR.strings.decode_image_error)

        return errorLayout!!
    }

    /**
     * Removes the decode error layout from the holder, if found.
     */
    private fun removeErrorLayout() {
        errorLayout?.let {
            frame.removeView(it.root)
            errorLayout = null
        }
    }
}
