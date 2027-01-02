package eu.kanade.tachiyomi.ui.reader.viewer.pager

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.LayoutInflater
import androidx.core.view.isVisible
import eu.kanade.presentation.util.formattedMessage
import mihon.core.common.archive.ArchivePasswordException
import eu.kanade.tachiyomi.util.pdf.PdfPasswordException
import eu.kanade.tachiyomi.databinding.ReaderErrorBinding
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.panel.PanelCardImageLoader
import eu.kanade.tachiyomi.ui.reader.panel.PanelPage
import eu.kanade.tachiyomi.ui.reader.panel.PanelRepository
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderPageImageView
import eu.kanade.tachiyomi.ui.reader.viewer.ReaderProgressIndicator
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import eu.kanade.tachiyomi.util.EnhanceBurst
import eu.kanade.tachiyomi.widget.ViewPagerAdapter
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
import kotlin.math.max

/** Komiho 诊断 TAG：预处理 / 预载路径（沿用既有名字，抓取脚本不用改）。 */
private const val KOMIHA_PREFETCH_TAG = "Waifu2xPrefetch"

/** 双页合并前，等第二页进入终态的最长时间（超时就按现状渲染，不卡住页面）。 */
private const val PAIR_SETTLE_TIMEOUT_MS = 3000L

/** 页面是否已进入终态（就绪或失败）—— 双页合并必须等到这一步。 */
private fun Page.State.isSettled(): Boolean = this is Page.State.Ready || this is Page.State.Error

/**
 * View of the ViewPager that contains a page of a chapter.
 */
@SuppressLint("ViewConstructor")
class PagerPageHolder(
    readerThemedContext: Context,
    val viewer: PagerViewer,
    val page: ReaderPage,
    private var extraPage: ReaderPage? = null,
) : ReaderPageImageView(readerThemedContext), ViewPagerAdapter.PositionableView {

    /**
     * Item that identifies this view. Needed by the adapter to not recreate views.
     */
    override val item
        get() = page to extraPage

    /**
     * Loading progress bar to indicate the current progress.
     */
    private var progressIndicator: ReaderProgressIndicator? = null // = ReaderProgressIndicator(readerThemedContext)

    /**
     * Error layout to show when the image fails to load.
     */
    private var errorLayout: ReaderErrorBinding? = null

    private val scope = MainScope()

    /**
     * Job for loading the page and processing changes to the page's status.
     */
    private var loadJob: Job? = null

    /**
     * Job for loading the page.
     */
    private var extraLoadJob: Job? = null

    /** Komiho 诊断：本 holder 已执行过几次 setImage（用于识别重复增强）。 */
    private var setImageCount = 0

    /**
     * Komiho P1（双页性能）：本 holder 的两条加载任务（page / extraPage）都会在各自页面 Ready 时
     * 调 [setImage]，双页模式下会把整条流水线跑两遍（实测同一跨页算两次、各 ≈2.5s）。
     * 用互斥 + [renderedKey]「同一对页只渲染一次」把它收敛成一份。
     */
    private val renderMutex = Mutex()

    /** 已经渲染完成的 (page, extraPage)；null = 还没渲染过。 */
    private var renderedKey: Pair<ReaderPage, ReaderPage?>? = null

    /** 渲染 [renderedKey] 时的增强档位 —— 档位变了要允许重跑（否则改设置后这一页不刷新）。 */
    private var renderedEnhancementMode = -1

    /**
     * Komiho (2026-09-19): 渲染 [renderedKey] 时的「影响像素的设置」指纹
     * （[ReaderPreferences.enhancementCacheKey]）。空串 = 还没渲染过。
     *
     * 只比档位不够：换 AI 模型时档位仍是 5，同一对页会被判成「已渲染」直接跳过 ——
     * 表现就是改完设置要退出重进或一直划动才生效。
     */
    private var renderedEnhancementKey = ""

    // Komiho (2026-10-13): 停顿补算（快速翻页被抢占打断的页，停在此页时补超一次）。
    // currentImageEnhanced 定义在 ReaderPageImageView（预解码位图路径与现场解码路径共用）。

    /** 补算重发解码请求用的源（仅未增强时保留；内存 Buffer，零网络）。 */
    private var appliedSource: BufferedSource? = null

    /** 当前屏上图是否动图（动图不进增强链，不补算）。 */
    private var appliedAnimated = false

    /** 补算请求在飞标记——防止停顿回调与迟到回调叠加重复发。 */
    private var reEnhanceInFlight = false

    /**
     * Komiho (2026-10-25): 本 holder 连续补算次数。
     *
     * 引擎整页失败（例如 CPU 兜底后仍未出 AI 结果）时，补算会被反复重新登记，
     * 形成「渲染 → 失败 → 400ms 后再渲染」的循环。这里封顶，成功后清零。
     */
    private var reEnhanceAttempts = 0
    private val maxReEnhanceAttempts = 3

    /**
     * 迟到补算延迟（ms）。
     *
     * Komiho (2026-10-25)：400 → **150**。连点期间增强被整段跳过（见 [EnhanceBurst]），
     * 停稳后要尽快把当前页补上；原生那边置 abort 标志到真正退出只隔一两个 tile，
     * 150ms 足够，再等 400ms 只会让用户多看着原图 0.25s。
     */
    private val reEnhanceDelayMs = 150L

    private val pendingReEnhance = Runnable { maybeReEnhance("late") }

    // Komiho: 分镜阅读（测试）状态。slot 0 = 整页入场，1..n = 分镜，n+1 = 整页出场。
    private var lastPrepared: PagerPreparedPage? = null
    private var lastPreparedPair: Pair<ReaderPage, ReaderPage?>? = null
    private var lastPreparedPairComplete = false
    private var panelPage: PanelPage? = null
    private var panelSlot = 0
    /** 按 × 退出卡片时记住的分镜位置；再次进入分镜从此处继续，不回到第 1 格。 */
    private var panelResumeSlot = 0
    private var panelJob: Job? = null
    private var pendingPanelFocus = false
    private var panelRetryCount = 0
    private var pageSelectedOnce = false
    private var pendingInitialFullPage = false
    private val pendingPanelRetry = Runnable { ensurePanelDetection() }
    private var panelCardBitmap: Bitmap? = null
    private var panelCardBitmapOwned = false
    private var panelCardJob: Job? = null
    private var lastPanelKey: PanelRepository.Key? = null

    init {
        onPanelCardExit = { exitPanelCard() }
        onPanelCardSwipe = { dx ->
            if (viewer.isCurrentItem(item)) {
                viewer.handlePanelCardSwipe(dx)
            }
        }
        panelCardBackgroundColor = {
            val theme = Injekt.get<ReaderPreferences>().readerTheme.get()
            // 纸化档位先铺白，随后 ReaderPageImageView.dispatchDraw 的 PaperPageTexture
            // 会把纸纹乘上去（均值=纸色），与阅读器纸纹衬底一致；直接铺纸色会被二次压暗。
            if (ReaderPreferences.ReaderTheme.paperStyleOf(theme) != null) {
                Color.WHITE
            } else {
                viewer.config.pageCanvasColor
            }
        }
        onPanelCardProgressChanged = { current, total ->
            // 离屏 holder detach/hide 不能把当前可见页的分镜进度清掉。
            if (total > 0 || viewer.isCurrentItem(item)) {
                viewer.activity.viewModel.setPanelProgress(current, total)
            }
            if (viewer.isCurrentItem(item)) {
                viewer.activity.viewModel.setPanelModeActive(current in 1..total)
            }
        }
        onEnhanceStatusChanged = { status ->
            if (viewer.isCurrentItem(item)) {
                viewer.activity.viewModel.setEnhanceStatus(status)
            }
        }
        // Komiho 诊断：记录 holder 实例身份 —— 用于判断「同一页被增强两次」是
        // 两个 holder 实例各算一次，还是同一个 holder 被调了两次 setImage。
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "Waifu2xHolder",
            "CREATE page=${page.index} extra=${extraPage?.index ?: -1} id=${System.identityHashCode(this)}",
        )
        // Komiho (2026-10-13): 现场解码完成回执 —— 记录增强结果；未增强且被打断、
        // 用户就停在这一页时，安排一次迟到补算（停顿回调到达时 abort 可能还没发生）。
        onDecodeCompleted = { enhanced, aborted -> handleDecodeCompleted(enhanced, aborted) }
        loadJob = scope.launch { loadPageAndProcessStatus(1) }
        extraLoadJob = scope.launch { loadPageAndProcessStatus(2) }
    }

    /**
     * Komiho (2026-10-13): 现场解码完成。记录本次屏上图是否真增强；未增强且被抢占打断、
     * 且用户仍停在这一页时，延迟 [reEnhanceDelayMs] 安排补算（届时复核仍是当前页）。
     */
    private fun handleDecodeCompleted(enhanced: Boolean, aborted: Boolean) {
        currentImageEnhanced = enhanced
        reEnhanceInFlight = false
        if (enhanced) {
            reEnhanceAttempts = 0
            appliedSource = null
            removeCallbacks(pendingReEnhance)
            return
        }
        if (aborted && viewer.isCurrentItem(item)) {
            removeCallbacks(pendingReEnhance)
            postDelayed(pendingReEnhance, reEnhanceDelayMs)
        }
    }

    /**
     * Komiho (2026-10-13): 停顿补算——当前屏上图是「被抢占打断的未增强图」时，
     * 重跑一次解码 + 增强（reader 页请求缓存全 DISABLED，重发即真重算；源走内存
     * Buffer，零网络）。触发点：ViewPager 停顿回调（settle）与迟到回调（late）。
     *
     * 闸门（缺一不可）：
     * - 增强开着（mode != 0 或降噪开着）、非动图、非 skipEnhance 页；
     * - 页 meta（EnhanceMeta）hasInterrupted 为真——只有**真被抢占过**的页才有这份登记（尺寸门 /
     *   HARDWARE / 引擎失败等永久跳过不会登记），且真正动手时消费掉，天然防循环；
     * - 仍是当前页（快速翻页时只为停下的那一页补算，不形成重试风暴）；
     * - 没有已在飞的补算。
     */
    private fun maybeReEnhance(reason: String) {
        if (currentImageEnhanced || reEnhanceInFlight) return
        if (reEnhanceAttempts >= maxReEnhanceAttempts) return
        val src = appliedSource ?: return
        if (appliedAnimated) return
        if (page?.skipEnhance == true) return
        val preferences = Injekt.get<ReaderPreferences>()
        if (preferences.enhancementMode.get() == 0 && preferences.denoiseLevel.get() == 0) return
        // Komiho (2026-10-25): 还在连点 —— 等它停，别在这儿发起必然被打断的推理。
        // 每轮重排 150ms，连点结束后自然落到下面的正常流程（不消耗补算次数）。
        if (EnhanceBurst.isBursting) {
            removeCallbacks(pendingReEnhance)
            postDelayed(pendingReEnhance, reEnhanceDelayMs)
            return
        }
        // Komiho (2026-10-25): 刚离开连点 —— 顺手补一次邻居预热。
        // 预热只在换页时触发，连点期间被挡掉后如果用户就此停下、不再翻页，邻居会一直是冷的。
        // （viewer 内部有 1s 节流，多个 holder 同时回调也不会重复。）
        viewer.onBurstSettled()
        // Komiho (2026-10-16): 闸门换成**应用层**的「本页被抢占过」登记（由 MihonSyEnhancer 在
        // 抢占当场写入、按页保留）。原来查的是原生 `Waifu2x.wasAborted()` —— 那个槽位只有一个，
        // 下一次推理一起步就被清成 -1，而这里是几百毫秒后才回头看，实测必为 false ⇒ 这条兜底
        // 从未生效（issue #8 日志里 `Waifu2xReEnhance` 出现 0 次）。
        // 消费放在**其余闸门都通过之后**：否则一次「不满足条件」的检查就把标记吃掉，
        // 之后真需要补算时反倒读不到了。
        if (!page.enhanceMeta.hasInterrupted()) return
        if (!viewer.isCurrentItem(item)) return
        page.enhanceMeta.takeInterrupted()
        reEnhanceInFlight = true
        reEnhanceAttempts++
        // 作废预处理缓存里那份未增强位图 + 放行 already-rendered 守卫：否则回翻再命中
        // 还是原图，状态重发也被守卫挡掉。缓存删除后本 holder 持有的源是唯一引用。
        val key = viewer.preparedCache.key(page, extraPage)
        viewer.preparedCache.remove(key)
        renderedKey = null
        // Komiho (2026-10-25): 给这次补算开放行窗口 —— 否则它会被连点判定挡在门外
        // （停稳到真正发起补算之间可能只有 150ms，仍在 burst 窗口内）。
        EnhanceBurst.openResumeWindow()
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "Waifu2xReEnhance",
            "page=${page.index} reason=$reason id=${System.identityHashCode(this)}",
        )
        setImage(src.peek(), appliedAnimated, viewerImageConfig(), page?.skipEnhance ?: false)
    }

    /**
     * Komiho (2026-10-13): ViewPager 停顿回调 = 「翻页停止」。除既有的 landscapeZoom 外，
     * 若当前屏上图是被抢占打断的未增强图，补算一次（issue：快速翻页后停在此页停在原图）。
     */
    override fun onPageSelected(forward: Boolean) {
        // 先更新 Config 快照，再让 super 走 landscapeZoom，避免刚打开分镜时又被自动放大。
        setPanelReadingEnabled(viewer.config.panelReading && viewer.supportsPanelReading)
        super.onPageSelected(forward)
        val wasFocused = panelSlot != 0 || pendingPanelFocus
        val firstSelection = !pageSelectedOnce
        pageSelectedOnce = true
        panelSlot = 0
        panelResumeSlot = 0
        panelPage = null
        hidePanelSelection()
        clearPanelCardBitmap()
        pendingPanelFocus = false
        panelRetryCount = 0
        if (viewer.config.panelReading && viewer.supportsPanelReading) {
            // 首次进入这页要覆盖 zoomStartPosition（左/右起始缩放），保证分镜从整页开始。
            if (wasFocused || firstSelection) {
                pendingInitialFullPage = !showFullPage(1L)
            }
            ensurePanelDetection()
        }
        notifyEnhanceStatus()
        maybeReEnhance("settle")
    }

    /**
     * Komiho: 分镜推进/后退。返回 false 表示“这一页已经没有格了”，调用方继续走
     * 原有的平移优先/翻页逻辑。
     */
    fun stepPanel(forward: Boolean): Boolean {
        if (!viewer.config.panelReading || !viewer.supportsPanelReading) return false
        val result = panelPage ?: return false
        if (!result.isUsable) return false

        // 最后一格继续向前直接交给 Pager 翻下一页，不再插入“出场整页”这一拍。
        val lastSlot = result.panels.size
        panelSlot = panelSlot.coerceIn(0, lastSlot)

        // 从“×”退出后的整页重新进入分镜：回到退出时所在的分镜；
        // 继续翻进入下一格，后退进入上一格（第 1 格后退仍交给 Pager 翻上一页）。
        if (panelSlot == 0 && panelResumeSlot in 1..lastSlot) {
            val resume = panelResumeSlot
            panelResumeSlot = 0
            val target = if (forward) resume else resume - 1
            if (target >= 1) {
                panelSlot = target
                applyPanelSlot()
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "KomihoPanel",
                    "resume page=${page.index} forward=$forward slot=$panelSlot/${result.panels.size}",
                )
                return true
            }
            return false
        }

        val nextSlot = if (forward) panelSlot + 1 else panelSlot - 1
        if (nextSlot < 0 || nextSlot > lastSlot) return false

        panelSlot = nextSlot
        applyPanelSlot()
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "KomihoPanel",
            "step page=${page.index} forward=$forward slot=$panelSlot/${result.panels.size}",
        )
        return true
    }

    fun ensurePanelDetection() {
        // clear()/detach 之后旧的 postDelayed 可能晚于 removeCallbacks 执行。
        if (!isAttachedToWindow) return
        val prepared = lastPrepared ?: return
        if (lastPreparedPair != (page to extraPage)) return
        startPanelDetection(prepared)
    }

    /**
     * 本页检测仍在跑时，第一次点击应当被吞掉，避免用户刚翻到页就被带去下一页。
     */
    fun isPanelDetectionPending(): Boolean {
        return viewer.config.panelReading &&
            viewer.supportsPanelReading &&
            panelPage == null &&
            panelJob?.isActive == true
    }

    fun disablePanelMode() {
        panelJob?.cancel()
        panelJob = null
        panelPage = null
        hidePanelSelection()
        clearPanelCardBitmap()
        val wasFocused = panelSlot != 0 || pendingPanelFocus
        panelSlot = 0
        panelResumeSlot = 0
        pendingPanelFocus = false
        panelRetryCount = 0
        // 只在确实进入过分镜时才回整页；用户单纯关开关时不要打断他自己的缩放/平移。
        if (wasFocused) showFullPage()
    }

    private fun startPanelDetection(prepared: PagerPreparedPage) {
        lastPrepared = prepared
        lastPreparedPair = page to extraPage
        if (!viewer.config.panelReading || !viewer.supportsPanelReading) return
        if (prepared.isAnimated) return
        if (!viewer.isCurrentItem(item)) return

        // 先取消上一轮（可能是旧裁边/双页几何）的检测，避免它晚到后覆盖当前结果。
        panelJob?.cancel()
        val key = viewer.panelKey(
            page = page,
            extraPage = extraPage,
            // 只有第二页没有流时才确定是单页；超时但第二页有流时可能已经合成跨页，
            // 此时宁可让 spread 路径在“跨中缝/半页”时退整页，也不要用单页坐标套跨页图。
            forceSingle = !lastPreparedPairComplete && extraPage?.stream == null,
        )
        lastPanelKey = key
        viewer.panelRepository.cached(key)?.let {
            panelPage = it
            handlePanelPageReady(it)
            return
        }

        // 新几何的检测开始前先丢掉旧结果，避免用户点到上一套坐标的格子。
        panelPage = null
        panelSlot = 0
        panelResumeSlot = 0
        clearPanelCardBitmap()
        pendingPanelFocus = false
        panelJob = viewer.scope.launch {
            val result = try {
                viewer.panelRepository.request(
                    key = key,
                    prepared = prepared,
                    cropBorders = viewer.config.imageCropBorders,
                    cropBordersAggressive = viewer.config.imageCropBordersAggressive,
                    visible = true,
                ).await()
            } catch (error: CancellationException) {
                // 自己这个 panelJob 被新的检测/离开页面取消：正常终止。
                if (coroutineContext[Job]?.isActive != true) throw error
                // 仓库限流取消了这次请求：当前页重试一次，别让分镜静默失效。
                eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                    "KomihoPanel",
                    "page=${page.index} detection canceled by repository; retry=$panelRetryCount",
                )
                withUIContext {
                    if (panelRetryCount < 1 &&
                        viewer.isCurrentItem(item) &&
                        viewer.config.panelReading
                    ) {
                        panelRetryCount++
                        postDelayed(pendingPanelRetry, 120L)
                    }
                }
                return@launch
            } catch (error: Throwable) {
                eu.kanade.tachiyomi.diagnostic.DiagLog.e(
                    "KomihoPanel",
                    "page=${page.index} detection failed",
                    error,
                )
                return@launch
            }
            panelRetryCount = 0
            withUIContext {
                if (viewer.isCurrentItem(item) && viewer.config.panelReading) {
                    panelPage = result
                    handlePanelPageReady(result)
                    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                        "KomihoPanel",
                        "page=${page.index} ready=${result.isUsable} " +
                            "panels=${result.panels.size} slot=$panelSlot",
                    )
                }
            }
        }
    }

    /** 检测结果就绪后决定：留在整页预览，还是关闭预览后直接进入分镜。 */
    private fun handlePanelPageReady(result: PanelPage) {
        if (!result.isUsable) {
            panelSlot = 0
            panelResumeSlot = 0
        }
        when {
            panelSlot > 0 -> applyPanelSlot()
            result.isUsable && !viewer.config.panelPreview -> enterPanelFromPreview()
            else -> showPanelSelectionIfNeeded()
        }
    }

    private fun enterPanelFromPreview(): Boolean {
        val result = panelPage ?: return false
        if (!result.isUsable || result.panels.isEmpty()) return false
        val target = panelResumeSlot.takeIf { it in 1..result.panels.size } ?: 1
        panelResumeSlot = 0
        panelSlot = target
        applyPanelSlot()
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "KomihoPanel",
            "enter page=${page.index} slot=$panelSlot/${result.panels.size} preview=${viewer.config.panelPreview}",
        )
        return true
    }

    /** 快速设置里切换“新页分镜预览”时立即作用于当前页。 */
    fun onPanelPreviewChanged(enabled: Boolean) {
        if (!viewer.config.panelReading || !viewer.supportsPanelReading) return
        if (!enabled) {
            hidePanelSelection()
            if (panelSlot == 0) enterPanelFromPreview()
        } else if (panelSlot == 0) {
            showPanelSelectionIfNeeded()
        }
    }

    /** 分镜卡片“整页”按钮：退出卡片，回到整页预览并重新显示分镜框。 */
    private fun exitPanelCard() {
        if (panelSlot == 0) return
        viewer.suppressPanelCardExitTap()
        val lastSlot = panelPage?.panels?.size ?: 0
        panelResumeSlot = panelSlot.coerceIn(1, lastSlot.coerceAtLeast(1))
        pendingPanelFocus = false
        panelSlot = 0
        applyPanelSlot()
    }

    private fun applyPanelSlot() {
        val result = panelPage ?: return
        if (panelSlot == 0 || panelSlot > result.panels.size) {
            pendingPanelFocus = false
            hidePanelCard()
            showFullPage()
            showPanelSelectionIfNeeded()
            return
        }

        hidePanelSelection()
        // B 方案：底图整页保持静止，不再移动 SSIV 视口；只更新浮层卡片。
        showPanelCardIfNeeded()
    }

    /** B 方案：整页入场显示静态框；进入分镜后显示卡片浮层。 */
    private fun showPanelSelectionIfNeeded() {
        if (!viewer.config.panelReading || !viewer.supportsPanelReading) {
            hidePanelSelection()
            return
        }
        val result = panelPage
        if (result == null || !result.isUsable || panelSlot != 0) {
            hidePanelSelection()
            return
        }
        showPanelSelection(result.panels)
    }

    private fun showPanelCardIfNeeded() {
        val result = panelPage ?: return
        if (panelSlot !in 1..result.panels.size) {
            hidePanelCard()
            return
        }
        val panel = result.panels[panelSlot - 1]
        showPanelCard(
            bitmap = panelCardBitmap?.takeIf { !it.isRecycled },
            panel = panel,
            index = panelSlot,
            total = result.panels.size,
            doubleTapZoom = viewer.config.pagedDoubleTapZoom,
        )
        ensurePanelCardBitmap()
    }

    private fun ensurePanelCardBitmap() {
        val prepared = lastPrepared ?: return
        if (panelSlot <= 0) return
        if (panelCardBitmap?.isRecycled == false) return
        if (panelCardJob?.isActive == true) return
        panelCardJob = viewer.scope.launch {
            val loaded = withIOContext {
                val sharedBitmap = lastPanelKey?.let { viewer.panelRepository.takePreviewBitmap(it) }
                PanelCardImageLoader.load(
                    prepared = prepared,
                    cropBorders = viewer.config.imageCropBorders,
                    cropBordersAggressive = viewer.config.imageCropBordersAggressive,
                    sharedBitmap = sharedBitmap,
                )
            }
            if (loaded == null) return@launch
            var adopted = false
            try {
                withUIContext {
                    if (!isAttachedToWindow ||
                        !viewer.config.panelReading ||
                        panelSlot <= 0 ||
                        lastPrepared !== prepared
                    ) {
                        return@withUIContext
                    }
                    val old = panelCardBitmap
                    val oldOwned = panelCardBitmapOwned
                    panelCardBitmap = loaded.bitmap
                    panelCardBitmapOwned = loaded.owned
                    adopted = true
                    if (oldOwned) old?.recycle()
                    showPanelCardIfNeeded()
                }
            } finally {
                if (!adopted && loaded.owned) loaded.bitmap.recycle()
            }
        }
    }

    private fun clearPanelCardBitmap() {
        // 不取消正在解码的任务：它完成后会因 lastPrepared/panelSlot 不匹配自行回收位图。
        panelCardJob = null
        if (panelCardBitmapOwned) panelCardBitmap?.recycle()
        panelCardBitmap = null
        panelCardBitmapOwned = false
        hidePanelCard()
    }

    /**
     * Called when this view is detached from the window. Unsubscribes any active subscription.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // Komiho 诊断：holder 何时被回收（与 CREATE 配对即可看出是否同页多实例并存）。
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "Waifu2xHolder",
            "DETACH page=${page.index} id=${System.identityHashCode(this)}",
        )
        loadJob?.cancel()
        loadJob = null
        extraLoadJob?.cancel()
        extraLoadJob = null
        panelJob?.cancel()
        panelJob = null
        clearPanelCardBitmap()
        // Komiho (2026-10-13): 离屏即取消待执行的补算——补算只为「停下来的那一页」服务。
        removeCallbacks(pendingReEnhance)
        removeCallbacks(pendingPanelRetry)
    }

    private fun initProgressIndicator() {
        if (progressIndicator == null) {
            progressIndicator = ReaderProgressIndicator(context)
            addView(progressIndicator)
        }
    }

    /**
     * Loads the page and processes changes to the page's status.
     *
     * Returns immediately if the page has no PageLoader.
     * Otherwise, this function does not return. It will continue to process status changes until
     * the Job is cancelled.
     */
    private suspend fun loadPageAndProcessStatus(pageIndex: Int) {
        // SY -->
        val page = if (pageIndex == 1) page else extraPage
        page ?: return
        // SY <--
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
                            progressIndicator?.setProgress(value)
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
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is loading.
     */
    private fun setLoading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is downloading.
     */
    private fun setDownloading() {
        initProgressIndicator()
        progressIndicator?.show()
        removeErrorLayout()
    }

    /**
     * Called when the page is ready.
     *
     * Komiho P1（双页性能）：本 holder 有**两条**加载任务（page / extraPage），各自在所属页面
     * Ready 时进来一次 —— 单页模式只有一条（extraPage 为空时另一条直接退出），但**双页模式下
     * 两条都会跑到这里**，于是「合并 + 解码 + 增强」整条流水线被完整执行两遍。真机实测
     * （2026-09-17）：同一跨页被算两次、各 ≈2.5s，第二次还排在第一次后面等锁 ≈2.45s，
     * 用户实际要等 ≈5.0s；单页对照只有 1 次 ≈1.4s。
     * ⇒ 用「[renderMutex] 互斥 + [renderedKey] 同一对页只渲染一次」收敛成一份。
     */
    private suspend fun setImage() {
        renderMutex.withLock {
            val key = viewer.preparedCache.key(page, extraPage)
            val preferences = Injekt.get<ReaderPreferences>()
            val enhancementMode = preferences.enhancementMode.get()
            // Komiho: 档位之外还要比「影响像素的设置」指纹，否则换模型 / 换倍率 / 改裁边都
            // 会被判成「这一对页已渲染」而跳过（见 renderedEnhancementKey 的说明）。
            val enhancementKey = preferences.enhancementCacheKey()
            if (renderedKey == key && renderedEnhancementMode == enhancementMode &&
                renderedEnhancementKey == enhancementKey
            ) {
                // 同一对页已经渲染过（另一条 load 任务或状态重发）→ 直接退出，不再烧一次 GPU。
                // 放在最前面：省掉下面的等待与整条流水线。
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    KOMIHA_PREFETCH_TAG,
                    "page=${page.index} skip reason=already-rendered extra=${extraPage?.index ?: -1}",
                )
                return@withLock
            }

            // 双页：先等第二页也进入终态，否则会拿「只有一半」的输入去合并。
            // 超时只允许临时显示半页，不能写缓存、不能记 renderedKey，否则第二页到位后
            // 会被 already-rendered 守卫挡掉，半页永久固化。
            val pairSettled = awaitPairSettled() &&
                (extraPage == null || extraPage?.stream != null)

            // Komiho P3：可见页优先 —— 若上一份流水线是别的页（可能还在 GPU 上跑），把它打断，
            // 把引擎让给当前页（详见 PagerViewer.onPrepareStart）。
            viewer.onPrepareStart(pageIndex = page.index, visible = viewer.isCurrentItem(item))

            if (extraPage == null) {
                progressIndicator?.setProgress(0)
            } else {
                progressIndicator?.setProgress(95)
            }

            // SY（A+B+C，Page 流畅度优化）：
            // 1) 命中预处理缓存（预热/上次离开时算好的整图+标志+可能的增强预解码位图）→ 直接应用；
            // 2) 未命中走纯管线（PagerPagePreparer，无副作用）并把结果入缓存（B: 回翻/重建复用）；
            // 3) C 方案：副作用分支（双页分割 onPageSplit / 合并 splitDoublePages）不再整体放弃——
            //    纯管线缓存「通用预处理」（流物化+嗅探，layoutApplied=false），此处补跑布局；
            // 4) 补跑失败才回退完整旧管线 prepareLegacy（从流重新读取）。
            // Komiho 诊断：把页号写到 view 上（供增强日志区分为第几页），并记下是否命中预载结果。
            pageIndex = page.index
            // Komiho (2027-01-02): P2 —— 增强回执 meta 一并挂上（现场解码请求据此登记）。
            enhanceMeta = page.enhanceMeta
            val prepareGeneration = viewer.preparedCache.snapshotGeneration()
            var prepared = viewer.preparedCache.get(key)
            val prewarmHit = prepared != null
            if (prepared == null) {
                // Komiho (2026-10-25): 走单飞准备 —— 若预载正在算同一页，这里**等它的结果**，
                // 而不是再算一遍。否则两次抢同一把原生锁，先到的那次（预载）会被
                // `prewarm-far` 打断，白烧一次推理，这一页还可能落成 skip。
                prepared = viewer.prepareShared(
                    page = page,
                    extraPage = extraPage,
                    viewHeight = if (height > 0) height else viewer.pager.height,
                    cacheResult = pairSettled,
                )
            }
            if (prepared != null && !prepared.layoutApplied) {
                prepared = applyLegacyLayout(prepared)
            }
            if (prepared == null) {
                try {
                    prepared = prepareLegacy()
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR, e)
                    withUIContext { setError(e) }
                    return@withLock
                }
            }
            val result = prepared ?: return@withLock
            if (pairSettled) {
                viewer.preparedCache.putIfCurrent(key, result, prepareGeneration)
            } else {
                eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                    KOMIHA_PREFETCH_TAG,
                    "page=${page.index} pair not settled; show single page without caching",
                )
            }
            // 先记结果再显示：bitmap 路径的 SSIV 可能在 setImage 内同步回调 onImageLoaded，
            // 那时必须已经能拿到 prepared。
            // pair 是否完整只影响缓存/坐标语义，不能阻止本页做“单页或整页”兜底检测；
            // 否则第二页 Error 时这一页整个 holder 生命周期都不会再尝试分镜。
            lastPrepared = result
            lastPreparedPair = page to extraPage
            lastPreparedPairComplete = pairSettled

            withUIContext {
                val bitmap = result.decodedBitmap
                val visible = viewer.isCurrentItem(item)
                // Komiho 诊断：预载到底有没有省下等待。
                // usedPreDecoded=true 表示直接命中预解码位图（零等待）；false 表示要走现场解码+增强。
                // count>1 = 同一 holder 被调了不止一次（P1 修复后不该再出现）；
                // visible = 这次渲染的是不是当前显示页（P3 判据）。
                // ⚠️ 这里的 `this` 是 withUIContext 的 CoroutineScope，**不是 holder**，
                // 别拿它当 holder id（会得出「同一页有两个 holder」的错误结论）。
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    KOMIHA_PREFETCH_TAG,
                    "page=${page.index} prewarmHit=$prewarmHit usedPreDecoded=${bitmap != null} " +
                        "enhanceMs=${result.enhanceElapsedMillis} visible=$visible " +
                        "count=${++setImageCount}",
                )
                if (bitmap != null && !bitmap.isRecycled) {
                    // 增强预解码已完成：直接走 bitmap 路径（与旧增强成功路径等价）
                    setImage(
                        android.graphics.drawable.BitmapDrawable(resources, bitmap),
                        viewerImageConfig(),
                    )
                    // Komiho (2026-10-25): 这里必须自己解除「补算在飞」标记。
                    // 这条路径**不走 Coil 回调** ⇒ `handleDecodeCompleted` 永远不会被调，
                    // 而它是唯一清除点。补算落到这条分支后标记会永久为 true，
                    // 该页此后 `maybeReEnhance` 一律早退 —— 表现就是「快速连点后停在
                    // 未增强页上，那一页再也不会自己变清晰」。
                    reEnhanceInFlight = false
                    // Komiho (2026-10-13): 登记本次屏上图是否真增强。未增强（被抢占打断）时
                    // 保留源，停顿后由 maybeReEnhance 补算一次。
                    currentImageEnhanced = result.enhanced
                    if (result.enhanced) reEnhanceAttempts = 0
                    appliedAnimated = result.isAnimated
                    appliedSource = if (result.enhanced) null else result.source
                    // Komiho (2026-10-16): 预解码路径也要安排补算。这条路径**不走 Coil 回调**，
                    // `handleDecodeCompleted` 永远不会被调，所以「迟到的复核」以前只对现场解码路径
                    // 生效 —— 预解码降级图一旦渲染就没人再管，这正是 issue #8 里「翻回还是原图，
                    // 只有退出重进才恢复」的一半原因。命中可重试的降级图（被抢占、且没进缓存）时
                    // 也排一次，到时仍复核「是不是当前页」。
                    if (result.retryable && viewer.isCurrentItem(item)) {
                        removeCallbacks(pendingReEnhance)
                        postDelayed(pendingReEnhance, reEnhanceDelayMs)
                    }
                    // SY: 预解码路径补发增强角标（现场解码路径由 SSIV 的 Coil 回调触发）
                    // Komiho: enhanceElapsedMillis = -1 表示这份预处理**没有做过增强**（尺寸门 /
                    // 已解到位图等），角标要显示 SKIP 而不是 CPU OK。这条路径不走 Coil 解码，
                    // 因此顺手把 skip 标记消费掉，避免陈旧标记残留、误标后续同号页。
                    val enhancementSkipped = result.enhanceElapsedMillis < 0 ||
                        result.enhanceMeta?.takeSkipped() == true
                    showEnhancementOutcome(
                        success = !enhancementSkipped,
                        elapsedMillis = result.enhanceElapsedMillis,
                        output = "${bitmap.width}×${bitmap.height}",
                    )
                } else {
                    // Komiho (2026-10-13): 现场解码路径——先保留源（未增强时补算要用），
                    // 增强结果由 onDecodeCompleted 回执后置位（成功则顺手释放源）。
                    appliedAnimated = result.isAnimated
                    appliedSource = result.source
                    setImage(result.source.peek(), result.isAnimated, viewerImageConfig(), page?.skipEnhance ?: false)
                }
                if (!result.isAnimated) {
                    pageBackground = result.background
                }
                removeErrorLayout()
            }

            // 真的把图交出去之后才记「这一对页已渲染」；上面的 setError 分支是非局部 return，
            // 不会走到这里 ⇒ 失败后仍可重来。半页结果不记，第二页 Ready 时会再渲染一次。
            if (pairSettled) {
                renderedKey = key
                renderedEnhancementMode = enhancementMode
                renderedEnhancementKey = enhancementKey
            }
        }
    }

    /**
     * 双页：等「第二页」也进入终态（Ready / Error）再开始合并。
     * 超时（[PAIR_SETTLE_TIMEOUT_MS]）就照常继续 —— 宁可先出半页，也不要把整页卡住不显示。
     */
    private suspend fun awaitPairSettled(): Boolean {
        val second = extraPage ?: return true
        val settled = withTimeoutOrNull(PAIR_SETTLE_TIMEOUT_MS) {
            page.statusFlow.first { it.isSettled() }
            second.statusFlow.first { it.isSettled() }
            true
        }
        if (settled == null) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                KOMIHA_PREFETCH_TAG,
                "page=${page.index} pair settle timeout extra=${second.index}; 临时显示单页，不缓存",
            )
            return false
        }
        if (page.status is Page.State.Error || second.status is Page.State.Error) {
            return false
        }
        return true
    }

    private fun viewerImageConfig() = Config(
        zoomDuration = viewer.config.doubleTapAnimDuration,
        minimumScaleType = viewer.config.imageScaleType,
        cropBorders = viewer.config.imageCropBorders,
        panelReading = viewer.config.panelReading && viewer.supportsPanelReading,
        cropBordersAggressive = viewer.config.imageCropBordersAggressive,
        zoomStartPosition = viewer.config.imageZoomType,
        landscapeZoom = viewer.config.landscapeZoom,
        // Komiho: 关掉后双击不再放大，点击翻页才能「抬手即启动」（见 Pager.tapImmediate）。
        doubleTapZoom = viewer.config.pagedDoubleTapZoom,
    )

    /**
     * 旧同步管线（保留副作用：双页分割 onPageSplit / 合并 splitDoublePages 与进度回调），
     * 仅在纯管线放弃（双页相关配置）时使用。结果同样包装进缓存供回翻复用。
     */
    private suspend fun prepareLegacy(): PagerPreparedPage {
        val streamFn = page.stream ?: throw IllegalStateException("page stream is null")
        val streamFn2 = extraPage?.stream

        val (source, isAnimated, background) = withIOContext {
            streamFn().buffered(16).use { source ->
                // SY（教训留档）：这里曾加 check(source.read() != -1) 判空，但
                // InputStream.read() 会消费掉首字节（BufferedInputStream 缓冲区是
                // 读取位置不是 peek），每张图片被吃掉第一个字节 → JPEG/PNG 头损坏
                // → 解码器嗅探失败 "No decoder found" → pager 全部页面渲染失败
                // （webtoon 无此行不受影响）。空流兜底已由读取层
                // ArchivePageLoader.readEntryBytes 承担，此处不再判空。
                // SY -->
                if (extraPage != null) {
                    streamFn2?.invoke()
                        ?.buffered(16)
                } else {
                    null
                }.use { source2 ->
                    // Komiho (2026-10-28): 双页布局下不拆（否则宽图被切成两页，跨页配错）。
                    val itemSource = if (viewer.config.dualPageSplitActive) {
                        process(item.first, Buffer().readFrom(source))
                    } else {
                        mergePages(Buffer().readFrom(source), source2?.let { Buffer().readFrom(it) })
                    }
                    // SY <--
                    val isAnimated = ImageUtil.isAnimatedAndSupported(itemSource)
                    val background = if (!isAnimated) {
                        ImageUtil.pageBackground(context, itemSource, viewer.config.automaticBackground)
                    } else {
                        null
                    }
                    Triple(itemSource, isAnimated, background)
                }
            }
        }
        return PagerPreparedPage(
            source = source,
            source2 = null,
            isAnimated = isAnimated,
            background = background,
            decodedBitmap = null,
            enhancementMode = Injekt.get<ReaderPreferences>().enhancementMode.get(),
            cropBorders = viewer.config.imageCropBorders,
            enhanceElapsedMillis = -1L,
            layoutApplied = true,
        )
    }

    /**
     * SY（C 方案）：为「通用预处理已完成、布局未应用」（layoutApplied=false）的结果补跑
     * 旧布局管线（双页分割 onPageSplit / 合并 splitDoublePages 等副作用保留在本 holder）。
     * 输入流已物化（免重复 IO），失败返回 null，由调用方回退完整 prepareLegacy。
     */
    private suspend fun applyLegacyLayout(raw: PagerPreparedPage): PagerPreparedPage? {
        return try {
            val itemSource = withIOContext {
                if (viewer.config.dualPageSplitActive) {
                    process(page, raw.source)
                } else {
                    mergePages(raw.source, raw.source2)
                }
            }
            val isAnimated = ImageUtil.isAnimatedAndSupported(itemSource)
            val background = if (!isAnimated) {
                ImageUtil.pageBackground(context, itemSource, viewer.config.automaticBackground)
            } else {
                null
            }
            PagerPreparedPage(
                source = itemSource,
                source2 = null,
                isAnimated = isAnimated,
                background = background,
                decodedBitmap = null,
                enhancementMode = Injekt.get<ReaderPreferences>().enhancementMode.get(),
                cropBorders = viewer.config.imageCropBorders,
                enhanceElapsedMillis = -1L,
                layoutApplied = true,
            )
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "pager applyLegacyLayout failed, falling back to full legacy" }
            null
        }
    }

    private fun process(page: ReaderPage, imageSource: BufferedSource): BufferedSource {
        if (viewer.config.dualPageRotateToFit) {
            return rotateDualPage(imageSource)
        }

        // 双页布局下整条拆分管线都不该走（见 PagerConfig.dualPageSplitActive）。
        if (!viewer.config.dualPageSplitActive) {
            return imageSource
        }

        if (page is InsertPage) {
            return splitInHalf(imageSource)
        }

        val isDoublePage = ImageUtil.isWideImage(imageSource)
        if (!isDoublePage) {
            return imageSource
        }

        onPageSplit(page)

        return splitInHalf(imageSource)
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

    private fun mergePages(imageSource: BufferedSource, imageSource2: BufferedSource?): BufferedSource {
        // Handle adding a center margin to wide images if requested
        if (imageSource2 == null) {
            return handleWideImage(imageSource)
        }

        if (page.fullPage) return imageSource
        if (ImageUtil.isAnimatedAndSupported(imageSource)) {
            page.fullPage = true
            splitDoublePages()
            return imageSource
        } else if (ImageUtil.isAnimatedAndSupported(imageSource2)) {
            page.isolatedPage = true
            extraPage?.fullPage = true
            splitDoublePages()
            return imageSource
        }

        val imageBitmap = decodeImage(imageSource)
        if (imageBitmap == null) {
            imageSource2.close()
            page.fullPage = true
            splitDoublePages()
            logcat(LogPriority.ERROR) { "Cannot combine pages" }
            return imageSource
        }

        scope.launch { progressIndicator?.setProgress(96) }
        if (imageBitmap.height < imageBitmap.width) {
            imageSource2.close()
            page.fullPage = true
            splitDoublePages()
            return imageSource
        }

        val imageBitmap2 = decodeImage(imageSource2)
        if (imageBitmap2 == null) {
            imageSource2.close()
            extraPage?.fullPage = true
            page.isolatedPage = true
            splitDoublePages()
            logcat(LogPriority.ERROR) { "Cannot combine pages" }
            return imageSource
        }

        scope.launch { progressIndicator?.setProgress(97) }
        if (imageBitmap2.height < imageBitmap2.width) {
            imageSource2.close()
            extraPage?.fullPage = true
            page.isolatedPage = true
            splitDoublePages()
            return imageSource
        }

        val isLTR = (viewer !is R2LPagerViewer) xor viewer.config.invertDoublePages
        val centerMargin = calculateCenterMargin(imageBitmap.height, imageBitmap2.height)

        imageSource.close()
        imageSource2.close()

        return ImageUtil.mergeBitmaps(imageBitmap, imageBitmap2, isLTR, centerMargin, viewer.config.pageCanvasColor) {
            updateProgress(it)
        }
    }

    private fun handleWideImage(imageSource: BufferedSource): BufferedSource {
        if (
            ImageUtil.isAnimatedAndSupported(imageSource) ||
            !ImageUtil.isWideImage(imageSource) ||
            viewer.config.centerMarginType and PagerConfig.CenterMarginType.WIDE_PAGE_CENTER_MARGIN == 0 ||
            viewer.config.imageCropBorders
        ) {
            return imageSource
        }

        // Komiho: 宽页（4:1 的 logo、跨页插图）会被重复 setImage —— 打开、adapter 重建、预载、
        // 翻页各来一次，而补白要「整图解码 + 补边 + 整图重编码」。不缓存的话翻到这张图就是
        // 连着几次几百毫秒的卡。按「页号 + 视图高度」缓存处理结果。
        val cacheKey = "wide:${page.index}:$height:${viewer.config.pageCanvasColor}"
        viewer.cachedWidePage(cacheKey)?.let { cached ->
            imageSource.close()
            return okio.Buffer().write(cached)
        }

        val startedAt = android.os.SystemClock.uptimeMillis()
        val processed = ImageUtil.addHorizontalCenterMargin(imageSource, height, viewer.config.pageCanvasColor)
        val bytes = runCatching { processed.readByteArray() }.getOrNull()
        if (bytes == null || bytes.isEmpty()) return processed

        viewer.cacheWidePage(cacheKey, bytes)
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "KomihoPageShow",
            "wide-page margin page=${page.index} height=$height " +
                "cost=${android.os.SystemClock.uptimeMillis() - startedAt}ms bytes=${bytes.size}",
        )
        return okio.Buffer().write(bytes)
    }

    private fun decodeImage(imageSource: BufferedSource): Bitmap? {
        return try {
            // Komiho: 走统一整图解码（系统解码失败再走 JNI）——AVIF 在部分机型系统解不出，
            // 原先这里直接给 null，双页合并会退化成单页显示。
            ImageUtil.decodeFullBitmap(imageSource)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Cannot decode image" }
            null
        }
    }

    private fun calculateCenterMargin(height: Int, height2: Int): Int {
        return if (viewer.config.centerMarginType and PagerConfig.CenterMarginType.DOUBLE_PAGE_CENTER_MARGIN > 0 &&
            !viewer.config.imageCropBorders
        ) {
            96 / (this.height.coerceAtLeast(1) / max(height, height2).coerceAtLeast(1)).coerceAtLeast(1)
        } else {
            0
        }
    }

    private fun updateProgress(progress: Int) {
        scope.launch {
            if (progress == 100) {
                progressIndicator?.hide()
            } else {
                progressIndicator?.setProgress(progress)
            }
        }
    }

    private fun splitDoublePages() {
        scope.launch {
            delay(100)
            viewer.splitDoublePages(page)
            if (extraPage?.fullPage == true || page.fullPage) {
                extraPage = null
            }
        }
    }

    private fun splitInHalf(imageSource: BufferedSource): BufferedSource {
        var side = when {
            viewer is L2RPagerViewer && page is InsertPage -> ImageUtil.Side.RIGHT
            viewer !is L2RPagerViewer && page is InsertPage -> ImageUtil.Side.LEFT
            viewer is L2RPagerViewer && page !is InsertPage -> ImageUtil.Side.LEFT
            viewer !is L2RPagerViewer && page !is InsertPage -> ImageUtil.Side.RIGHT
            else -> error("We should choose a side!")
        }

        if (viewer.config.dualPageInvert) {
            side = when (side) {
                ImageUtil.Side.RIGHT -> ImageUtil.Side.LEFT
                ImageUtil.Side.LEFT -> ImageUtil.Side.RIGHT
            }
        }

        val sideMargin = if ((viewer.config.centerMarginType and PagerConfig.CenterMarginType.DOUBLE_PAGE_CENTER_MARGIN) >
            0 &&
            viewer.config.doublePages &&
            !viewer.config.imageCropBorders
        ) {
            48
        } else {
            0
        }

        return ImageUtil.splitInHalf(imageSource, side, sideMargin)
    }

    private fun onPageSplit(page: ReaderPage) {
        val newPage = InsertPage(page)
        viewer.onPageSplit(page, newPage)
    }

    /**
     * Called when the page has an error.
     */
    private fun setError(error: Throwable?) {
        progressIndicator?.hide()
        // Komiho: 页级失败（解码 / 读取 / 拆页）原先只显示在屏幕上，导出的诊断日志里看不到。
        // 带章节与页号记一条，才能区分「某页文件缺失」「解码器不支持」还是「章节已被回收」。
        if (error != null) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.e(
                "ReaderPage",
                "页加载失败 page=${page.number} chapter=${page.chapter.chapter.url}",
                error,
            )
        }
        showErrorLayout(error)
        // Komiho: 触发「正在打开」窗口的章节首图解码失败 → 收起提示（与 onImageLoaded 同源，避免卡在错误页上）。
        if (page.chapter.chapter.id != null &&
            page.chapter.chapter.id == viewer.activity.viewModel.openingChapterId
        ) {
            viewer.activity.viewModel.notifyFirstPageRendered()
        }
    }

    override fun onImageLoaded() {
        super.onImageLoaded()
        progressIndicator?.hide()
        if (pendingInitialFullPage) {
            val shouldShow = viewer.config.panelReading && viewer.supportsPanelReading && panelSlot == 0
            pendingInitialFullPage = shouldShow && !showFullPage(1L)
        }
        if (pendingPanelFocus) {
            // 不要先清标记：apply 失败时还要靠 onSizeChanged/下一次布局再试。
            applyPanelSlot()
        }
        // Komiho: 图片 ready 后再检测，确保不再和显示线程并发读取同一份 source。
        ensurePanelDetection()
        refreshPanelSelectionBounds()
        // MihonSY: page image is Ready — let the auto-webtoon check run immediately
        // (its own guards make it a cheap no-op once done/decided).
        viewer.activity.onPageLoaded(page)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        // 图片先 ready、视图后测量时，这两个 pending 需要在这里补一次。
        if (pendingInitialFullPage) {
            val shouldShow = viewer.config.panelReading &&
                viewer.supportsPanelReading &&
                panelSlot == 0
            pendingInitialFullPage = shouldShow && !showFullPage(1L)
        }
        if (pendingPanelFocus) {
            applyPanelSlot()
        }
        refreshPanelSelectionBounds()
    }

    /**
     * Called when an image fails to decode.
     */
    override fun onImageLoadError(error: Throwable?) {
        super.onImageLoadError(error)
        setError(error)
    }

    /**
     * Called when an image is zoomed in/out.
     */
    override fun onScaleChanged(newScale: Float) {
        super.onScaleChanged(newScale)
        refreshPanelSelectionBounds()
        viewer.activity.hideMenu()
    }

    private fun showErrorLayout(error: Throwable?): ReaderErrorBinding {
        // SY --> Komiho: 渲染期密码异常（WebDAV 加密包构造期漏网/密码被换）→ 直接弹密码框，
        // 输对后 submitArchivePassword 会整章重载，错误占位随之消失
        if (error is ArchivePasswordException) {
            viewer.activity.viewModel.openArchivePasswordDialog()
        } else if (error is PdfPasswordException) {
            viewer.activity.viewModel.openPdfPasswordDialog(wrongPassword = error.wrongPassword)
        }
        if (errorLayout == null) {
            errorLayout = ReaderErrorBinding.inflate(LayoutInflater.from(context), this, true)
            errorLayout?.actionRetry?.viewer = viewer
            errorLayout?.actionRetry?.setOnClickListener {
                if (error is ArchivePasswordException) {
                    viewer.activity.viewModel.openArchivePasswordDialog()
                } else if (error is PdfPasswordException) {
                    viewer.activity.viewModel.openPdfPasswordDialog(wrongPassword = error.wrongPassword)
                } else {
                    page.chapter.pageLoader?.retryPage(page)
                }
            }
        }

        val imageUrl = page.imageUrl
        errorLayout?.actionOpenInWebView?.isVisible = imageUrl != null
        if (imageUrl != null) {
            if (imageUrl.startsWith("http", true)) {
                errorLayout?.actionOpenInWebView?.viewer = viewer
                errorLayout?.actionOpenInWebView?.setOnClickListener {
                    val sourceId = viewer.activity.viewModel.manga?.source

                    val intent = WebViewActivity.newIntent(context, imageUrl, sourceId)
                    context.startActivity(intent)
                }
            }
        }

        errorLayout?.errorMessage?.text = with(context) { error?.formattedMessage }
            ?: context.stringResource(MR.strings.decode_image_error)

        errorLayout?.root?.isVisible = true
        return errorLayout!!
    }

    /**
     * Removes the decode error layout from the holder, if found.
     */
    private fun removeErrorLayout() {
        errorLayout?.root?.isVisible = false
        errorLayout = null
    }
}
