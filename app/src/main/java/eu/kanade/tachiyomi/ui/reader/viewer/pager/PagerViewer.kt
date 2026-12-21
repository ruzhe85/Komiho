package eu.kanade.tachiyomi.ui.reader.viewer.pager

import android.graphics.PointF
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.widget.FrameLayout
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.viewpager.widget.ViewPager
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderItem
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.panel.PanelRepository
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.NavigationRegion
import eu.kanade.tachiyomi.util.EnhanceBurst
import eu.kanade.tachiyomi.util.waifu2x.Waifu2x
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.injectLazy
import kotlin.math.abs
import kotlin.math.min

/**
 * Implementation of a [Viewer] to display pages with a [ViewPager].
 */
@Suppress("LeakingThis")
abstract class PagerViewer(val activity: ReaderActivity) : Viewer {

    val downloadManager: DownloadManager by injectLazy()

    val scope = MainScope()

    /** Komiho: 合并中的适配器重建任务（见 [refreshAdapter]），null = 没有待办。 */
    private var refreshJob: Job? = null

    /**
     * Komiho: 上一次「真正重建」时的成像指纹（见 `ViewerConfig.imageFingerprint()`）。
     * 构造时先按当前偏好记下基线，随后 config 里各 register 的首发回调就会因指纹相同而被跳过。
     */
    private var lastImageFingerprint: String? = null

    /**
     * View pager used by this viewer. It's abstract to implement L2R, R2L and vertical pagers on
     * top of this class.
     */
    val pager = createPager()

    /**
     * Komiho: 「覆盖翻页」的会话控制 + 叠加绘制层（见 [PageFlipController]）。
     * 翻页判定仍归 [pager]，这里只负责钉住当前页与进度换算。
     */
    internal val pageFlip = PageFlipController(this)

    /**
     * Komiho: pager 的宿主容器。叠加层必须画在 pager **之上**，而 [getView] 只能返回一个
     * View，所以再包一层 FrameLayout（与 `WebtoonViewer` 的 `frame` 同一个套路）。
     */
    private val pagerFrame = FrameLayout(activity)

    /**
     * Configuration used by the pager, like allow taps, scale mode on images, page transitions...
     */
    val config = PagerConfig(this, scope)

    // SY（A+B，Page 流畅度优化）：预处理结果缓存 + 相邻页预热。
    // 借鉴 webtoon「解码好了等你滑」：翻页选定后，后台提前把相邻页的
    // stream 物化/处理/增强预解码做完，holder 实例化时直接命中缓存。
    val preparedCache = PagerPreparedCache()

    /**
     * Komiho: 分镜检测元数据缓存。独立于 [preparedCache]，避免 3 项位图 LRU 把分镜结果顶掉。
     * 检测失败、模型缺失都返回整页，不会阻断正常翻页。
     */
    val panelRepository = PanelRepository(activity.applicationContext)

    /** 垂直 Pager 不做分镜；只有左右翻页的 Paged 支持。 */
    open val supportsPanelReading: Boolean get() = true

    fun panelKey(
        page: ReaderPage,
        extraPage: ReaderPage?,
        forceSingle: Boolean = false,
    ): PanelRepository.Key {
        return PanelRepository.Key(
            page = page,
            extraPage = extraPage,
            rightToLeft = this is R2LPagerViewer,
            // 只有真正合成了一跨才按双页排序；fullPage/第二页无流时屏幕上仍是单页。
            // forceSingle：双页 settle 失败时临时显示单页，检测结果必须写入单页 key，
            // 不能和稍后完整跨页的 key 混用。
            spread = !forceSingle &&
                config.doublePages &&
                extraPage != null &&
                !page.fullPage &&
                extraPage?.fullPage != true &&
                extraPage?.stream != null,
            invertDoublePages = config.invertDoublePages,
            orderingMode = config.panelOrderingMode,
            transformKey = config.panelGeometryFingerprint(),
        )
    }

    /**
     * Komiho: 宽页「居中留白」结果缓存。
     *
     * [ImageUtil.addHorizontalCenterMargin] 是「整图解码 → 补白 → 整图重新编码」的重量级操作，
     * 而宽页（EPUB 里 4:1 的 logo、跨页插图这类）在打开、adapter 重建、预载、翻页时会各 setImage
     * 一次，同一页能被处理很多遍 —— 现象就是一翻到那张图就卡住。这里按「页号 + 视图高度」缓存
     * 处理后的字节，只付一次代价。
     */
    private val widePageCache = object : android.util.LruCache<String, ByteArray>(MAX_WIDE_PAGE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    fun cachedWidePage(key: String): ByteArray? = widePageCache.get(key)

    fun cacheWidePage(key: String, bytes: ByteArray) {
        // 单页超过总量 1/4 就不进缓存，免得把一整本大图都顶出去。
        if (bytes.size <= MAX_WIDE_PAGE_CACHE_BYTES / 4) widePageCache.put(key, bytes)
    }

    fun clearWidePageCache() = widePageCache.evictAll()

    /** 预热串行锁：避免前后两页同时跑 Lanczos 预解码打满 CPU（教训同 offscreen 调高）。 */
    private val prewarmMutex = kotlinx.coroutines.sync.Mutex()

    /**
     * Komiho P1：预热「意图代数」。每次翻页自增；排队等锁的预热任务若发现代数已变，
     * 说明用户又翻了页、目标已过期，直接放弃（避免白跑一次 1–3 秒的 GPU 增强）。
     */
    private val prewarmGeneration = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * Adapter of the pager.
     */
    private val adapter = PagerViewerAdapter(this)

    /**
     * Currently active item. It can be a chapter page or a chapter transition.
     */
    /* [EXH] private */
    var currentPage: ReaderItem? = null

    /**
     * Viewer chapters to set when the pager enters idle mode. Otherwise, if the view was settling
     * or dragging, there'd be a noticeable and annoying jump.
     */
    private var awaitingIdleViewerChapters: ViewerChapters? = null

    /**
     * Whether the view pager is currently in idle mode. It sets the awaiting chapters if setting
     * this field to true.
     */
    private var isIdle = true
        set(value) {
            field = value
            if (value) {
                awaitingIdleViewerChapters?.let { viewerChapters ->
                    setChaptersDoubleShift(viewerChapters)
                    awaitingIdleViewerChapters = null
                    if (viewerChapters.currChapter.pages?.size == 1) {
                        adapter.nextTransition?.to?.let(activity::requestPreloadChapter)
                    }
                }
            }
        }

    private val pagerListener = object : ViewPager.SimpleOnPageChangeListener() {
        override fun onPageSelected(position: Int) {
            // SY -->
            if (pager.isRestoring) return
            // SY <--
            // Komiho (2026-10-25): 只有**拖动结算**才在这里计入连点。
            // 点击 / 音量键 / 翻页键已经在 moveRight/moveLeft 计过一次了；同一次翻页计两次的话，
            // 「落地」与「下一次点击」只隔 ~100ms，会让**慢速阅读**也被判成连点 —— 表现得就是
            // 「skip → NPU OK → skip」来回抖。判据必须是「一次用户操作 = 一次计数」。
            if (scrolledSinceSelection) {
                scrolledSinceSelection = false
                EnhanceBurst.onTurn()
            }
            if (!activity.isScrollingThroughPages) {
                activity.hideMenu()
            }
            onPageChange(position)
        }

        override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
            // Komiho: 翻书动画唯一的驱动源。拖动与 setCurrentItem(…, true) 都会走到这里，
            // 所以速度判定、边界、取消回弹全部沿用 ViewPager，不另写一套。
            pageFlip.onPageScrolled(position, positionOffset)
        }

        override fun onPageScrollStateChanged(state: Int) {
            isIdle = state == ViewPager.SCROLL_STATE_IDLE
            // Komiho (2026-10-01): 手指拖动期间让原生推理让位（见 [Waifu2x.setUiBusy]）。
            // 只认 DRAGGING、不认 SETTLING：抬手后的惯性动画很短，而批次大小本身已被时间窗口
            // 封顶（`waifu2x.cpp`），连惯性期也让位只会白白推迟出图。
            // 这套让位逻辑在原生里一直存在，但此前没有任何 Kotlin 调用点 —— 等于死代码。
            Waifu2x.setUiBusy(state == ViewPager.SCROLL_STATE_DRAGGING)
            // Komiho (2026-10-25): 记下「这次换页来自手指拖动」—— 拖动没有请求事件，
            // 只能在落地时补记一次连点计数（见 onPageSelected）。停稳即清，避免拖了又回去
            // 的那一次残留到下一个点击上。
            if (state == ViewPager.SCROLL_STATE_DRAGGING) {
                scrolledSinceSelection = true
            } else if (state == ViewPager.SCROLL_STATE_IDLE) {
                scrolledSinceSelection = false
            }
            // Komiho: 停稳即收尾（复位透明度/位移/叠加层）。放在这里而不是 onPageSelected，
            // 因为取消回弹（拖了一点又回去）不会触发 onPageSelected。
            pageFlip.onScrollStateChanged(state)
        }
    }

    init {
        pager.isVisible = false // Don't layout the pager yet
        pager.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        pager.isFocusable = false
        // Komiho: 翻书叠加层挂在 pager 之上。它不消费触摸（不可点击），因此点击/拖动/
        // 双指缩放全部照旧落到下面的 pager 与页 View。
        pagerFrame.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        pagerFrame.addView(pager)
        pagerFrame.addView(
            pageFlip.overlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        // Komiho: 点击翻页动画途中用户触摸 → 立刻落位，把控制权交回手势。
        // Komiho (2026-10-26): 折线不再跟按下位置（实测拖慢输入、点击/拖动常有掉帧般无响应）。
        // 恢复固定中点：倾角恒定，手势路径最短。
        pager.onTouchDownListener = { pageFlip.abortTapFlip() }
        // SY: 离屏缓冲 = 1（前后各 1 页）。流畅度由「并发解码密度」决定而非 Mutex：
        // offscreen 越高，ViewPager 同时撑起的页面越多，5000×2400 整页解码+Lanczos 增强
        // 并发打满 CPU/GC 导致掉帧。降回 1 恢复最早顺滑感；独立的 ByteArray 内存流已
        // 根治大跳页「解码失败」错误与活 archive 流崩溃，不会随 offscreen 变化复发。
        // 代价：极快连翻可能偶现黑屏（同最早，但无 Mutex 拖慢会比最早轻）。条页模式不变。
        // Komiho：现在这个值由「阅读设置 → 预载页数」控制（1/2/3，默认 1），见 PagerConfig；
        // 抬高仍是上面那笔账：每档多 2 页已解码的增强位图 + 每页一次推测性 GPU 推理。
        pager.offscreenPageLimit = config.offscreenPageLimit
        pager.id = R.id.reader_pager
        pager.adapter = adapter
        pager.addOnPageChangeListener(pagerListener)
        pager.tapListener = tap@{ event ->
            if (android.os.SystemClock.uptimeMillis() <= suppressTapUntil) return@tap
            val viewPosition = IntArray(2)
            pager.getLocationOnScreen(viewPosition)
            val viewPositionRelativeToWindow = IntArray(2)
            pager.getLocationInWindow(viewPositionRelativeToWindow)
            val pos = PointF(
                (event.rawX - viewPosition[0] + viewPositionRelativeToWindow[0]) / pager.width,
                (event.rawY - viewPosition[1] + viewPositionRelativeToWindow[1]) / pager.height,
            )
            when (config.navigator.getAction(pos)) {
                NavigationRegion.MENU -> activity.toggleMenu()
                NavigationRegion.NEXT -> moveToNext()
                NavigationRegion.PREV -> moveToPrevious()
                NavigationRegion.RIGHT -> moveRight()
                NavigationRegion.LEFT -> moveLeft()
            }
        }
        pager.longTapListener = f@{
            if (activity.viewModel.state.value.menuVisible || config.longTapEnabled) {
                val item = adapter.joinedItems.getOrNull(pager.currentItem)
                val firstPage = item?.first as? ReaderPage
                val secondPage = item?.second as? ReaderPage
                if (firstPage is ReaderPage) {
                    activity.onPageLongTap(firstPage, secondPage)
                    return@f true
                }
            }
            false
        }
        // Komiho (2026-10-04): E-Ink「不跟手翻页」——滑动只在抬手时结算一次，按位移主轴分派到
        // 现成的 moveRight/moveLeft（横向）或 moveDown/moveUp（纵向）：边界判断、navigateToPan
        // （放大后平移优先）全部沿用，不另写一套。换页本身经 moveXxx → setCurrentItem(
        // …, config.pageSlideAnimationsEnabled)，而它在 E-Ink 下恒为 false → 瞬时换页、无中间帧。
        pager.swipePageListener = swipe@{ dx, dy ->
            val horizontal = abs(dx) >= abs(dy)
            when {
                horizontal && dx < 0 -> moveRight()
                horizontal && dx > 0 -> moveLeft()
                !horizontal && dy < 0 -> moveDown()
                !horizontal && dy > 0 -> moveUp()
            }
        }

        config.dualPageSplitChangedListener = { enabled ->
            if (!enabled) {
                cleanupPageSplit()
            }
        }

        config.reloadChapterListener = {
            preparedCache.clear() // SY: 章节重载（如加密包换密码）后旧预处理结果一律作废
            clearWidePageCache()
            activity.reloadChapters(it)
        }

        config.imagePropertyChangedListener = {
            config.onImagePropertyChanged()
        }
        config.bindRefreshAdapter { refreshAdapter() }

        config.panelReadingChangedListener = { enabled ->
            applyPanelZoom(enabled)
            val page = currentPage as? ReaderPage
            val holder = page?.let(::getPageHolder)
            if (enabled) {
                holder?.ensurePanelDetection()
            } else {
                holder?.disablePanelMode()
            }
        }

        config.panelOrderingChangedListener = {
            panelRepository.clear()
            val page = currentPage as? ReaderPage
            page?.let(::getPageHolder)?.ensurePanelDetection()
        }

        config.panelPreviewChangedListener = { enabled ->
            val page = currentPage as? ReaderPage
            page?.let(::getPageHolder)?.onPanelPreviewChanged(enabled)
        }

        // 基线：此刻适配器就是按这些设置建的，所以紧接着的首发回调不该触发重建。
        lastImageFingerprint = config.imageFingerprint()

        config.navigationModeChangedListener = {
            val showOnStart = config.navigationOverlayOnStart || config.forceNavigationOverlay
            activity.binding.navigationOverlay.setNavigation(config.navigator, showOnStart)
        }
    }

    override fun destroy() {
        super.destroy()
        // Komiho (2026-10-16): 退出阅读器 / 切到 webtoon 时清掉「可见页」标记 —— 它是**章内页号**，
        // 留着会被下一个阅读会话或另一种阅读模式当成同一页：`abortProcessing` 的守卫会因此少打断
        // 一次、`MihonSyEnhancer` 也可能把一张并不在看的页当成可见页去重试（issue #8 那套逻辑
        // 依赖这个字段，不能再让它跨会话残留）。
        Waifu2x.visiblePageIndex = -1
        lastPreparePage = -1
        pageFlip.release()
        // Komiho (2026-10-25): 连点节奏不该跨会话残留（否则刚退出时的翻页速度会带进下一本）。
        EnhanceBurst.reset()
        pager.removeCallbacks(prewarmWhenQuiet)
        panelRepository.close()
        scope.cancel()
    }

    /**
     * Creates a new ViewPager.
     */
    abstract fun createPager(): Pager

    /**
     * Returns the view this viewer uses.
     */
    override fun getView(): View {
        return pagerFrame
    }

    /**
     * Komiho: `joinedItems` 下标 → 当前项。翻书动画据此确认「这一页是 ReaderPage 还是
     * 章节过渡页」，也只有拿到具体项才能把参与翻页的两页认出来（不能靠 position 浮点）。
     */
    fun itemAt(position: Int): Any? = adapter.joinedItems.getOrNull(position)?.first

    /**
     * Komiho: 该位置当前是否为「双页合并」的一跨。
     *
     * 用于翻页动画的时长补偿：一屏承载两页内容时，相同时长下信息量翻倍、观感更快，
     * 所以双页那一跨要多给一点时间（见 `PageFlipController.tapFlipDuration`）。
     */
    fun isDoubleSpread(position: Int): Boolean =
        adapter.joinedItems.getOrNull(position)?.second != null

    /**
     * Komiho: 双击缩放实时生效 —— 遍历当前页 View 逐个切换，不必重新加载图片。
     *
     * 页 View 的 `Config` 是加载那一刻的快照，只改设置不会影响已经渲染出来的页；
     * 而 [Pager.tapImmediate] 是实时的，两者必须一起变。
     */
    /**
     * Komiho: 上一次翻页是否还没结束（用于连点时忽略新点击）。
     *
     * - 平移：`ViewPager` 还在 DRAGGING / SETTLING（[isIdle] 为 false）；
     * - 覆盖翻页：ViewPager 全程不动、[isIdle] 一直是 true，要看叠加层自己的动画。
     */
    private fun isBusyWithFlip(): Boolean = !isIdle || pageFlip.isBusy

    /**
     * Komiho (2026-10-25): 本次换页是不是**手指拖动**造成的。
     *
     * 拖动没有「请求」事件，只能在落地时补记一次连点计数；而点击翻页已经在
     * `moveRight/moveLeft` 记过，落地时不能再记（否则一次操作算两次，慢读也会被判成连点）。
     * 覆盖翻页全程不滚动 ⇒ 这里保持 false，不会重复计数。
     */
    private var scrolledSinceSelection = false

    fun applyDoubleTapZoom(enabled: Boolean) {
        for (i in 0 until pager.childCount) {
            (pager.getChildAt(i) as? PagerPageHolder)?.setDoubleTapZoomEnabled(enabled)
        }
    }

    private fun applyPanelZoom(enabled: Boolean) {
        val effective = enabled && supportsPanelReading
        for (i in 0 until pager.childCount) {
            (pager.getChildAt(i) as? PagerPageHolder)?.setPanelReadingEnabled(effective)
        }
    }

    /**
     * Returns the PagerPageHolder for the provided page
     */
    private fun getPageHolder(page: ReaderPage): PagerPageHolder? =
        pager.children
            .filterIsInstance<PagerPageHolder>()
            .firstOrNull { it.item.first == page || it.item.second == page }

    private var suppressTapUntil = 0L

    /** 分镜卡片“整页”按钮消费掉当前这次点击，避免同一次抬手又被 Pager 当成翻格。 */
    fun suppressPanelCardExitTap() {
        suppressTapUntil = android.os.SystemClock.uptimeMillis() + 600L
    }

    /**
     * [item] 是否为当前显示项（Komiho P3 判「可见页」用；双页时 item = page to extraPage）。
     */
    fun isCurrentItem(item: Any): Boolean = adapter.joinedItems.getOrNull(pager.currentItem) == item

    /**
     * Komiho P3：可见页优先。
     *
     * 记下「最近一份开始跑的重活是第几页」，并在**可见页**开始跑时，若上一份是别的页，
     * 调 [Waifu2x.abortProcessing] 把它打断 —— 原生在 tile 边界返回（几十 ms），把 GPU 让给当前页。
     *
     * 为什么需要：GPU 只有一个引擎，且原生 `g_lock` 覆盖**整次推理**（双页一次 ≈2.5s）。
     * GPU 上没有优先级，谁先进 `nativeProcess` 谁先跑 ⇒ 快速连翻或单↔双页切换时，
     * 新可见页会被上一页/邻居的推理拖着排队（实测 5 次推理 wait 累积到 9.7s、total 12.1s，
     * 可见页排在第 3）。
     *
     * 安全性：[Waifu2x.process] 每次进入都会先 `nativeClearAbortProcessing()`，所以「打断」
     * 只对**当前正在跑的那一次**推理生效；对排队中的、以及后续任务都是空操作。
     */
    fun onPrepareStart(pageIndex: Int, visible: Boolean) {
        val previous = lastPreparePage
        lastPreparePage = pageIndex
        // Komiho (2026-10-01): 标记「当前可见页」，供 Waifu2x 的可见页优先闸门把这张页的推理
        // 排到预取之前（见 Waifu2x.prioritizeEnhancement）。只在 visible 时写 —— 预取调用点
        // 传 false，不能把它解读成「可见页已经换了」。
        if (visible) Waifu2x.visiblePageIndex = pageIndex
        if (!visible || previous < 0 || previous == pageIndex) return
        // Komiho (2026-10-16): 把「原生此刻在跑的页号」一起记下来 —— 这条打断会不会误伤可见页，
        // 看 running 就知道（守卫在 Waifu2x.abortProcessing 内，running == visiblePageIndex 时
        // 会拒绝打断并打 `Waifu2xAbort ... skip reason=protect-visible`）。
        prewarmLog("preempt page=$previous by-page=$pageIndex running=${Waifu2x.currentInferencePage()}")
        Waifu2x.abortProcessing()
    }

    /** 最近一份开始跑的重活是第几页（-1 = 还没跑过）。见 [onPrepareStart]。 */
    @Volatile
    private var lastPreparePage = -1

    /**
     * Called when a new page (either a [ReaderPage] or [ChapterTransition]) is marked as active
     */
    fun onPageChange(position: Int) {
        val pagePair = adapter.joinedItems.getOrNull(position)
        val page = pagePair?.first
        if (page != null && currentPage != page) {
            val allowPreload = checkAllowPreload(page as? ReaderPage)
            val forward = when {
                currentPage is ReaderPage && page is ReaderPage -> {
                    // if both pages have the same number, it's a split page with an InsertPage
                    if (page.number == (currentPage as ReaderPage).number) {
                        // the InsertPage is always the second in the reading direction
                        page is InsertPage
                    } else {
                        page.number > (currentPage as ReaderPage).number
                    }
                }
                currentPage is ChapterTransition.Prev && page is ReaderPage ->
                    false
                else -> true
            }
            currentPage = page
            // Komiho (2026-10-25): 立刻更新「可见页」，不要等 holder 开始准备时才写
            // （见 onPrepareStart）。翻页瞬间若它仍指向旧页，`prewarm-far` 会判定「跑远了」
            // 而把**刚变成可见页**的那次推理打断 —— 实测一次会话 34 页因此被打断，
            // 表现就是「停在某页显示 skip」。这个标记同时是可见页优先与打断守卫的参考值。
            (page as? ReaderPage)?.let { Waifu2x.visiblePageIndex = it.index }
            when (page) {
                is ReaderPage -> onReaderPageSelected(page, allowPreload, forward, pagePair.second != null)
                is ChapterTransition -> onTransitionSelected(page)
            }
        }
    }

    private fun checkAllowPreload(page: ReaderPage?): Boolean {
        // Page is transition page - preload allowed
        page ?: return true

        // Initial opening - preload allowed
        currentPage ?: return true

        // Allow preload for
        // 1. Going to next chapter from chapter transition
        // 2. Going between pages of same chapter
        // 3. Next chapter page
        return when (page.chapter) {
            (currentPage as? ChapterTransition.Next)?.to -> true
            (currentPage as? ReaderPage)?.chapter -> true
            adapter.nextTransition?.to -> true
            else -> false
        }
    }

    /**
     * Called when a [ReaderPage] is marked as active. It notifies the
     * activity of the change and requests the preload of the next chapter if this is the last page.
     */
    private fun onReaderPageSelected(page: ReaderPage, allowPreload: Boolean, forward: Boolean, hasExtraPage: Boolean) {
        val pages = page.chapter.pages ?: return
        logcat { "onReaderPageSelected: ${page.number}/${pages.size}" }
        activity.onPageSelected(page, hasExtraPage)

        // Notify holder of page change
        getPageHolder(page)?.onPageSelected(forward)

        // Skip preload on inserts it causes unwanted page jumping
        if (page is InsertPage) {
            return
        }

        // Preload next chapter once we're within the last 5 pages of the current chapter
        val inPreloadRange = pages.size - page.number < 5
        if (inPreloadRange && allowPreload && page.chapter == adapter.currentChapter) {
            logcat { "Request preload next chapter because we're at page ${page.number} of ${pages.size}" }
            adapter.nextTransition?.to?.let(activity::requestPreloadChapter)
        }

        // SY（A）：相邻页预热（前+后各一页），解码好等用户翻
        prewarmAdjacentPages(forward)
    }

    /**
     * 预热当前页相邻页（offscreen=1 之外的"第 2 页"由此获得与 webtoon 同级的提前量）。
     * 双页合并配置（pair.second != null）会命中副作用分支，预热无意义，跳过。
     */
    // SY（OOM 降峰）：增强开启时预热解码含全流程，峰值更高——只预热 1 页。
    // Komiho P1：该页的**方向跟随阅读方向**（原先固定「下一页」，导致回翻永远无预热）；
    // 另加「意图代数 + 运行位置」两个状态：翻页后排队中的过期预热直接放弃、
    // GPU 上正在为已跑远的目标做的推理主动 abort，避免新目标被旧任务拖住。
    private val readerPrefs: ReaderPreferences by injectLazy()

    /**
     * Komiho (2026-10-16)：「跑远就打断」判定用的**参考页号**（页 index，-1 = 未知）。
     *
     * 与 [Waifu2x.currentInferencePage] 同坐标系（都是页 index；`pos=`/`pager.currentItem` 是
     * joinedItems 下标，**不能**拿来比）。首选 [Waifu2x.visiblePageIndex]——它由 holder 在真正
     * 可见时写入；尚未写过（刚进阅读器、holder 还没渲染出可见页）时退回当前 ViewPager 项的
     * 页号，否则「跑太远」的保护会整体失效。
     */
    /** 上一次预热用的方向（供 [onBurstSettled] 复用，避免猜错邻居）。 */
    private var lastPrewarmForward = true

    /** [onBurstSettled] 的节流时刻（多个 holder 会同时回调）。 */
    private var lastBurstSettleAt = 0L

    /**
     * Komiho (2026-10-25): 连点结束后补一次邻居预热。
     *
     * 预热只在**换页**时触发；连点期间它被 [EnhanceBurst] 挡掉之后，如果用户就此停下、
     * 不再翻页，邻居页会一直冷着 —— 表现就是「停下后要等很久预载才恢复」。
     * 补算链路只负责当前页，这里把邻居那一份补上（1 秒内只跑一次，多个 holder 同时回调也不会重复）。
     */
    fun onBurstSettled() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastBurstSettleAt < 1_000L) return
        lastBurstSettleAt = now
        // 直接走 prewarmAdjacentPages：它内部会判断「是否仍在连续阅读」，
        // 需要时自动延后到静默之后（见 prewarmWhenQuiet）。
        prewarmAdjacentPages(forward = lastPrewarmForward)
    }

    private fun currentPageIndexForAbortGuard(): Int {
        val visible = Waifu2x.visiblePageIndex
        if (visible >= 0) return visible
        return (adapter.joinedItems.getOrNull(pager.currentItem)?.first as? ReaderPage)?.index ?: -1
    }

    /**
     * Komiho (2026-10-25): **单飞准备** —— 同一页只算一次。
     *
     * 预载与 holder 都会准备同一页：预载正在算 N+1 时用户翻到 N+1，holder 只看自己的
     * `renderedKey`（没算过）就另起一次，两次抢同一把原生锁，先到的那次被 `prewarm-far`
     * 打断 —— 白算一遍，而且那一页最终可能落成 skip。
     *
     * 现在两个入口都走这里：先查缓存，再查「正在算」；命中就等它的结果，不重复烧推理。
     */
    suspend fun prepareShared(
        page: ReaderPage,
        extraPage: ReaderPage?,
        viewHeight: Int,
        cacheResult: Boolean = true,
    ): PagerPreparedPage? {
        val key = preparedCache.key(page, extraPage)
        preparedCache.get(key)?.let { return it }

        val prepareGeneration = preparedCache.snapshotGeneration()
        val mine = CompletableDeferred<PagerPreparedPage?>()
        val existing = preparedCache.beginInFlight(key, mine, prepareGeneration)
        if (existing != null) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "Waifu2xPrefetch",
                "page=${page.index} join in-flight extra=${extraPage?.index ?: -1}",
            )
            return existing.await()
        }
        var result: PagerPreparedPage? = null
        try {
            result = PagerPagePreparer.preparePure(
                viewer = this,
                page = page,
                extraPage = extraPage,
                viewHeight = viewHeight,
            )
            if (cacheResult) {
                result?.let { preparedCache.putIfCurrent(key, it, prepareGeneration) }
            }
            return result
        } finally {
            // 必须无条件结束登记：等待方可能正卡在 await 上，漏一次就会永久挂住。
            // 半页/旧几何结果不能作为可复用结果广播给等待方。
            // 广播生产者自己的结果，而不是回查缓存：retryable 结果被 put 丢弃，
            // 但它仍然应该交给同一时刻正在等的 holder，不能让对方退回完整旧管线。
            preparedCache.endInFlight(
                key = key,
                mine = mine,
                result = if (cacheResult) result else null,
            )
        }
    }

    /**
     * Komiho (2026-10-25): 只在进度不超过这个百分比时才打断跑远的预载。
     *
     * 超过它说明这次推理快跑完了 —— 打断后仍要整页重算，比让它跑完更亏。
     * 70 的依据：单次约 540ms，70% ≈ 380ms，剩下 160ms 内完成的概率高。
     */
    private val ABORT_MAX_PROGRESS = 70

    /** 连点期间被推迟的预载，延后多久再试（`EnhanceBurst.EXIT_MS` 之后即可）。 */
    private val prewarmDeferMs = 300L

    /** 连点结束后的那次预载。 */
    private val prewarmWhenQuiet = Runnable {
        if (EnhanceBurst.isBursting) return@Runnable
        prewarmAdjacentPages(forward = lastPrewarmForward)
    }

    private fun prewarmAdjacentPages(forward: Boolean) {
        lastPrewarmForward = forward
        // Komiho (2026-10-25): **只在连点期间**让位，其余情况照常预载。
        // 预载的意义就是「翻过去时已经算完」，正常阅读（每页停留 1~3 秒）完全来得及；
        // 但连点时节奏 200~400ms/页，预载追不上，只会占住引擎让可见页排在自己后面，
        // 最后被 `prewarm-far` 打断、那一页落成 skip。这类场景推迟到连点结束再补。
        if (EnhanceBurst.isBursting) {
            pager.removeCallbacks(prewarmWhenQuiet)
            pager.postDelayed(prewarmWhenQuiet, prewarmDeferMs)
            prewarmLog("defer pos=${pager.currentItem} reason=bursting")
            return
        }
        val enhancementOn = readerPrefs.enhancementMode.get() != 0
        val generation = prewarmGeneration.incrementAndGet()

        if (enhancementOn) {
            // Komiho (2026-10-16)：判据不再用「预热槽位」—— 它记的是 **joinedItems 下标**，而且在
            // 整个 prewarmMutex 临界区里一直保持（中间要等 Coil 线程与原生锁），实测滞后好几页：
            // 用户连翻 2 页就误判「跑远」⇒ 静默 abort 打断「此刻正在跑的那一次推理」，而那往往正是
            // **刚变成可见页自己的预解码**（issue #8 主根因：日志里 16 次 preempted 却一条 `preempt`
            // 都没有，被打断的正是 `from=prewarm#N` 的同页请求）。
            // 现在问原生「实际在跑哪一页」，只在确实跑远（相差 > 1 页）时才打断；打断本身还有
            // Waifu2x.abortProcessing 的可见页守卫兜第二道。
            val running = Waifu2x.currentInferencePage()
            val reference = currentPageIndexForAbortGuard()
            if (running >= 0 && reference >= 0 && abs(running - reference) > 1) {
                // Komiho (2026-10-25): **快跑完的就让它跑完**。
                // 单次推理约 540ms，实测被掐掉的那些多数已经跑到 400~600ms —— 掐在 90%
                // 之后仍要整页重算，代价比「让它跑完并进缓存」更大。只有还没跑多少时才值得打断。
                val progress = Waifu2x.progressPercent()
                val worthAborting = progress < 0 || progress <= ABORT_MAX_PROGRESS
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "Waifu2xAbort",
                    "want reason=prewarm-far running=$running ref=$reference " +
                        "progress=$progress abort=$worthAborting",
                )
                if (worthAborting) Waifu2x.abortProcessing()
            }
        }

        // R2L 下 joinedItems 被 reverse，阅读下一页对应 position - 1。
        val direction = if (this is R2LPagerViewer) -1 else 1
        val positions = if (enhancementOn) {
            listOf(pager.currentItem + if (forward) direction else -direction)
        } else {
            listOf(pager.currentItem + direction, pager.currentItem - direction)
        }
        for (position in positions) {
            val pair = adapter.joinedItems.getOrNull(position)
            if (pair == null) {
                prewarmLog("skip pos=$position reason=no-item")
                continue
            }
            if (pair.second != null) {
                prewarmLog("skip pos=$position reason=dual-page-pair")
                continue // 双页合并模式：纯管线放弃，预热无收益
            }
            val next = pair.first as? ReaderPage
            if (next == null) {
                prewarmLog("skip pos=$position reason=not-ReaderPage(${pair.first?.javaClass?.simpleName})")
                continue
            }
            if (next is InsertPage) {
                prewarmLog("skip pos=$position reason=InsertPage")
                continue // 插入页没有自己的流，预热无意义
            }
            val key = preparedCache.key(next, pair.second as? ReaderPage)
            if (preparedCache.get(key) != null) {
                prewarmLog("skip pos=$position page=${next.index} reason=cache-hit")
                continue
            }
            prewarmLog("launch pos=$position page=${next.index} gen=$generation")
            scope.launchIO {
                prewarmMutex.withLock {
                    // Komiho P1：等锁期间用户可能又翻了页 —— 目标过期就放弃，否则会白跑
                    // 一次昂贵的增强（GPU 1–3 秒），把真正需要的页面继续往后推。
                    if (generation != prewarmGeneration.get()) {
                        prewarmLog(
                            "abort page=${next.index} reason=stale-gen " +
                                "gen=$generation now=${prewarmGeneration.get()}",
                        )
                        return@withLock
                    }
                    // 拿到锁后复查：可能已被相邻预热或 holder 计算填入
                    if (preparedCache.get(key) != null) {
                        prewarmLog("abort page=${next.index} reason=cache-filled-while-waiting")
                        return@withLock
                    }
                    // Komiho P3：把预热也登记进「谁在跑」，这样可见页 holder 开始跑时能把它打断
                    // （否则新可见页会排在一条已无人要的预热推理后面，实测可拖到 +2.5s）。
                    onPrepareStart(pageIndex = next.index, visible = false)
                    // Komiho (2026-10-25): 走单飞准备（见 prepareShared）—— 若 holder 已经在算
                    // 同一页，就等它的结果，不重复烧一次推理。
                    val prepared = prepareShared(
                        page = next,
                        extraPage = pair.second as? ReaderPage,
                        viewHeight = pager.height,
                    )
                    prewarmLog(
                        "done page=${next.index} ok=${prepared != null} " +
                            "enhanceMs=${prepared?.enhanceElapsedMillis} " +
                            "layoutApplied=${prepared?.layoutApplied}",
                    )

                    // Komiho: 预热下一页的分镜；只对已应用最终布局的非动图页面检测，
                    // 否则拿拆页/双页之前的源图算出的坐标会错位。
                    val extraPage = pair.second as? ReaderPage
                    if (prepared != null && prepared.layoutApplied && !prepared.isAnimated &&
                        prepared.decodedBitmap != null &&
                        config.panelReading && supportsPanelReading
                    ) {
                        val panelKey = panelKey(next, extraPage)
                        if (panelRepository.cached(panelKey) == null) {
                            panelRepository.request(
                                key = panelKey,
                                prepared = prepared,
                                cropBorders = config.imageCropBorders,
                                cropBordersAggressive = config.imageCropBordersAggressive,
                                prewarm = true,
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Called when a [ChapterTransition] is marked as active. It request the
     * preload of the destination chapter of the transition.
     */
    private fun onTransitionSelected(transition: ChapterTransition) {
        logcat { "onTransitionSelected: $transition" }
        val toChapter = transition.to
        if (toChapter != null) {
            logcat { "Request preload destination chapter because we're on the transition" }
            activity.requestPreloadChapter(toChapter)
        } else if (transition is ChapterTransition.Next) {
            // No more chapters, show menu because the user is probably going to close the reader
            activity.showMenu()
        }
    }

    /**
     * Tells this viewer to set the given [chapters] as active. If the pager is currently idle,
     * it sets the chapters immediately, otherwise they are saved and set when it becomes idle.
     */
    override fun setChapters(chapters: ViewerChapters) {
        if (isIdle) {
            setChaptersDoubleShift(chapters)
        } else {
            awaitingIdleViewerChapters = chapters
        }
    }

    /**
     * Sets the active [chapters] on this pager.
     */
    private fun setChaptersInternal(chapters: ViewerChapters) {
        // Komiho: 章节/页列表重建会让 holder 全部重造，进行中的翻书会话必须立刻收尾，
        // 否则它会攥着一个即将被回收的 View 去改 alpha。
        pageFlip.end()
        // Remove listener so the change in item doesn't trigger it
        pager.removeOnPageChangeListener(pagerListener)
        // Komiho: 章节切换后旧 ReaderPage 不应被分镜 LRU 继续持有，但不打断当前页检测。
        panelRepository.invalidateCache()

        val forceTransition =
            config.alwaysShowChapterTransition ||
                adapter.joinedItems.getOrNull(pager.currentItem)?.first is ChapterTransition
        adapter.setChapters(chapters, forceTransition)

        // Layout the pager once a chapter is being set
        if (pager.isGone) {
            logcat { "Pager first layout" }
            val pages = chapters.currChapter.pages ?: return
            moveToPage(pages[min(chapters.currChapter.requestedPage, pages.lastIndex)])
            pager.isVisible = true
        }

        pager.addOnPageChangeListener(pagerListener)
        // Manually call onPageChange to update the UI
        onPageChange(pager.currentItem)
    }

    /**
     * Tells this viewer to move to the given [page].
     */
    override fun moveToPage(page: ReaderPage) {
        val position = adapter.joinedItems.indexOfFirst { it.first == page || it.second == page }
        if (position != -1) {
            val currentPosition = pager.currentItem
            pager.setCurrentItem(position, true)
            // manually call onPageChange since ViewPager listener is not triggered in this case
            if (currentPosition == position) {
                onPageChange(position)
            } else {
                // Call this since with double shift onPageChange wont get called (it shouldn't)
                // Instead just update the page count in ui
                val joinedItem = adapter.joinedItems.firstOrNull { it.first == page || it.second == page }
                activity.onPageSelected(
                    joinedItem?.first as? ReaderPage ?: page,
                    joinedItem?.second != null,
                )
            }
        } else {
            logcat { "Page $page not found in adapter" }
        }
    }

    /**
     * Komiho: 分镜卡片内左右滑动统一按分镜切换；当前页分镜到头后才交给原有翻页逻辑。
     * dx<0 左滑按点击右侧处理，dx>0 右滑按点击左侧处理（与 E-Ink 不跟手滑动的方向映射一致）。
     */
    fun handlePanelCardSwipe(dx: Float) {
        when {
            dx < 0f -> moveRight()
            dx > 0f -> moveLeft()
        }
    }

    /**
     * Moves to the next page.
     */
    open fun moveToNext() {
        moveRight()
    }

    /**
     * Komiho: 自动翻页每拍推进一步。分镜阅读开启时优先按分镜向前推进一格，
     * 当前页分镜走完后再交给正常的下一页逻辑，避免自动翻页在分镜模式里原地不动。
     */
    fun autoReadAdvance() {
        val holder = (currentPage as? ReaderPage)?.let(::getPageHolder)
        if (config.panelReading && supportsPanelReading && holder != null) {
            if (holder.stepPanel(forward = true)) return
            if (holder.isPanelDetectionPending()) return
        }
        if (isBusyWithFlip()) return
        moveToNext()
    }

    /**
     * Moves to the previous page.
     */
    open fun moveToPrevious() {
        moveLeft()
    }

    /**
     * Moves to the page at the right.
     */
    protected open fun moveRight() {
        // Komiho: 上一页还没翻完就忽略这次点击。
        // 关掉双击缩放后点击是「抬手即派发」，连点会连着排好几次翻页：动画被不断重定向，
        // 观感是一闪就过去；更要紧的是页面来不及解码 / 增强，状态会落到 skip 或 CPU 回退。
        if (isBusyWithFlip()) return
        val holder = (currentPage as? ReaderPage)?.let(::getPageHolder)
        val panelActive = config.panelReading && supportsPanelReading
        // Komiho: 分镜优先。R2L 下右侧点击是“上一格”，所以 forward 要按阅读方向解释。
        // 必须先于“是否最后一页”判断：最后一页仍然可能还有分镜/整页出场。
        if (holder != null && holder.stepPanel(forward = this !is R2LPagerViewer)) {
            return
        }
        // 检测还没完成时吞掉这一次点击，否则用户刚翻到页就立刻又翻走了。
        if (holder != null && holder.isPanelDetectionPending()) return
        if (pager.currentItem != adapter.count - 1) {
            // 分镜模式不再走“先平移再翻页”，否则检测失败时画面会上下左右乱跑。
            if (!panelActive && holder != null && config.navigateToPan && holder.canPanRight()) {
                holder.panRight()
            } else {
                // Komiho: 真正要换页了 → 喂给连点判定（见 EnhanceBurst）。
                EnhanceBurst.onTurn()
                if (config.pageSlideAnimationsEnabled && pager.isHorizontalPager) {
                    // Komiho: 点击翻页统一由叠加层播放（平移 / 覆盖同一套时长与缓动）。
                    // 交回 ViewPager 的话时长由它的 Scroller 决定，而这个 fork 换不掉 Scroller。
                    pageFlip.startTapFlip(1)
                } else {
                    pager.setCurrentItem(pager.currentItem + 1, config.pageSlideAnimationsEnabled)
                }
            }
        }
    }

    /**
     * Moves to the page at the left.
     */
    protected open fun moveLeft() {
        // Komiho: 同上 —— 上一页还没翻完就忽略这次点击。
        if (isBusyWithFlip()) return
        val holder = (currentPage as? ReaderPage)?.let(::getPageHolder)
        val panelActive = config.panelReading && supportsPanelReading
        // Komiho: R2L 下左侧点击是“下一格”。同样要先于第一页边界判断。
        if (holder != null && holder.stepPanel(forward = this is R2LPagerViewer)) {
            return
        }
        // 同 moveRight：检测在飞时不要把这一下当成翻页。
        if (holder != null && holder.isPanelDetectionPending()) return
        if (pager.currentItem != 0) {
            if (!panelActive && holder != null && config.navigateToPan && holder.canPanLeft()) {
                holder.panLeft()
            } else {
                // Komiho: 同上 —— 真正要换页了。
                EnhanceBurst.onTurn()
                if (config.pageSlideAnimationsEnabled && pager.isHorizontalPager) {
                    // Komiho: 同上。
                    pageFlip.startTapFlip(-1)
                } else {
                    pager.setCurrentItem(pager.currentItem - 1, config.pageSlideAnimationsEnabled)
                }
            }
        }
    }

    /**
     * Moves to the page at the top (or previous).
     */
    protected open fun moveUp() {
        moveToPrevious()
    }

    /**
     * Moves to the page at the bottom (or next).
     */
    protected open fun moveDown() {
        moveToNext()
    }

    /**
     * Resets the adapter in order to recreate all the views. Used when a image configuration is
     * changed.
     */
    private fun refreshAdapter() {
        // Komiho (2026-09-24): 先过指纹门 —— config 里每个 `register()` 订阅时会**首发一次当前值**
        // （`AndroidPreference.changes()` 的 `onStart { emit(…) }`，`distinctUntilChanged` 在赋值之后
        // 挡不住这第一次），刚建好 viewer 时这一批回调不代表设置变了；照着重建会把可见页重新解码 +
        // 增强（请求 memory/disk 双 DISABLED，没有缓存兜底）。指纹相同直接返回。
        val fingerprint = config.imageFingerprint()
        if (fingerprint == lastImageFingerprint) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(KOMIHA_REBUILD_TAG, "skip rebuild: image settings unchanged")
            return
        }
        // Komiho 诊断：重建会把可见页重新解码一遍（很卡），记下指纹前后值才能知道是哪个设置晚到。
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            KOMIHA_REBUILD_TAG,
            "fingerprint changed: old=${lastImageFingerprint} new=$fingerprint",
        )
        lastImageFingerprint = fingerprint

        // 合并连续触发：一串真变更并成一次重建，同时避免 preparedCache 被连续清空（清一次就够）。
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(REFRESH_COALESCE_DELAY_MS)
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(KOMIHA_REBUILD_TAG, "rebuild adapter (coalesced)")
            // Komiho: 重建会换掉所有 holder，先收尾翻书会话（同 setChaptersInternal）。
            pageFlip.end()
            val currentItem = pager.currentItem
            preparedCache.clear() // SY: 图像配置变更（分割/裁剪/背景等）后旧结果全部失效
            panelRepository.clear()
            clearWidePageCache()
            adapter.refresh()
            pager.adapter = adapter
            pager.setCurrentItem(currentItem, false)
        }
    }

    override fun deferImagePropertyRefresh() = config.deferImagePropertyRefresh()

    override fun flushImagePropertyRefresh() = config.flushImagePropertyRefresh()

    /**
     * Called from the containing activity when a key [event] is received. It should return true
     * if the event was handled, false otherwise.
     */
    override fun handleKeyEvent(event: KeyEvent): Boolean {
        val isUp = event.action == KeyEvent.ACTION_UP
        val ctrlPressed = event.metaState.and(KeyEvent.META_CTRL_ON) > 0

        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) moveDown() else moveUp()
                }
            }
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) moveUp() else moveDown()
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isUp) {
                    if (ctrlPressed) moveToNext() else moveRight()
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (isUp) {
                    if (ctrlPressed) moveToPrevious() else moveLeft()
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (isUp) moveDown()
            KeyEvent.KEYCODE_DPAD_UP -> if (isUp) moveUp()
            KeyEvent.KEYCODE_PAGE_DOWN -> if (isUp) moveDown()
            KeyEvent.KEYCODE_PAGE_UP -> if (isUp) moveUp()
            KeyEvent.KEYCODE_MENU -> if (isUp) activity.toggleMenu()
            else -> return false
        }
        return true
    }

    /**
     * Called from the containing activity when a generic motion [event] is received. It should
     * return true if the event was handled, false otherwise.
     */
    override fun handleGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_CLASS_POINTER != 0) {
            when (event.action) {
                MotionEvent.ACTION_SCROLL -> {
                    if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) < 0.0f) {
                        moveDown()
                    } else {
                        moveUp()
                    }
                    return true
                }
            }
        }
        return false
    }

    fun onPageSplit(currentPage: ReaderPage, newPage: InsertPage) {
        activity.runOnUiThread {
            // Komiho: 插入页会重排 joinedItems 并重建 holder，进行中的翻书会话必须收尾
            // （同 setChaptersInternal —— 否则会话会攥着一个即将失效的 View）。
            pageFlip.end()
            // Need to insert on UI thread else images will go blank
            adapter.onPageSplit(currentPage, newPage)
        }
    }

    private fun cleanupPageSplit() {
        pageFlip.end()
        adapter.cleanupPageSplit()
    }

    // SY -->
    fun setChaptersDoubleShift(chapters: ViewerChapters) {
        setChaptersInternal(chapters)
    }

    fun updateShifting(page: ReaderPage? = null) {
        adapter.pageToShift = page ?: adapter.joinedItems.getOrNull(pager.currentItem)?.first as? ReaderPage
    }

    fun splitDoublePages(currentPage: ReaderPage) {
        // Komiho: 拆跨页会重排 joinedItems（holder 全部重建），会话先收尾，理由同上。
        pageFlip.end()
        adapter.splitDoublePages(currentPage)
    }

    fun getShiftedPage(): ReaderPage? = adapter.pageToShift

    /**
     * Komiho (2026-10-14): 诊断用 —— 把「当前实际拼装出的跨页」压成 `first-second@item` 一行。
     *
     * 为什么放在这里：`adapter` 是私有的，外部（`ReaderActivity` 的双页对齐日志）读不到
     * `joinedItems`；而双页配对错位时的实机表现就是「屏幕上显示成了相邻的另一跨」，只有把实际
     * 拼装结果打出来才能一眼判定对齐成功与否。**只读、无副作用、不参与任何逻辑。**
     */
    fun currentSpreadForLog(): String {
        val item = adapter.joinedItems.getOrNull(pager.currentItem)
        val first = (item?.first as? ReaderPage)?.index ?: -1
        val second = (item?.second as? ReaderPage)?.index ?: -1
        return "$first-$second@${pager.currentItem}"
    }
    // SY <--
}

/**
 * Komiho 诊断（临时，排查完可删）：记录预载路径的每一次决策，用来回答
 * 「为什么预载从来没有产出过增强结果」。release 下 logcat() 的 DEBUG 会被
 * XLog 的 WARN 级别吞掉，所以这里直接用 android.util.Log。
 */
private fun prewarmLog(msg: String) = eu.kanade.tachiyomi.diagnostic.DiagLog.d("Waifu2xPrewarm", msg)

/** Komiho 诊断：适配器重建日志（webtoon 侧同名 tag，便于一起 grep）。 */
private const val KOMIHA_REBUILD_TAG = "Waifu2xRebuild"

/** Komiho: 适配器重建的合并窗口 —— 把同一批 register 首发回调并成一次重建。 */
private const val REFRESH_COALESCE_DELAY_MS = 120L

/** Komiho: 宽页居中留白结果的缓存上限（处理后的图片字节，约 24MB）。 */
private const val MAX_WIDE_PAGE_CACHE_BYTES = 24 * 1024 * 1024
