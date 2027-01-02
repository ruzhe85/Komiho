package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.animation.ValueAnimator
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.app.ActivityCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.WebtoonLayoutManager
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.SuccessResult
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.data.coil.ChunkStripSlot
import eu.kanade.tachiyomi.data.coil.cropBorders
import eu.kanade.tachiyomi.data.coil.cropBordersAggressive
import eu.kanade.tachiyomi.data.coil.customDecoder
import eu.kanade.tachiyomi.data.coil.enhanced
import eu.kanade.tachiyomi.data.coil.originalSizeDisplay
import eu.kanade.tachiyomi.data.coil.pageIndex
import eu.kanade.tachiyomi.data.coil.panelDecode
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanel
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelDetector
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelImageLoader
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelSlice
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.NavigationRegion
import eu.kanade.tachiyomi.ui.reader.viewer.calculateChapterGap
import eu.kanade.tachiyomi.ui.reader.viewer.isStandardImageStream
import eu.kanade.tachiyomi.util.EnhanceBurst
import eu.kanade.tachiyomi.util.MihonSyEnhancer
import eu.kanade.tachiyomi.util.system.EinkMotion
import eu.kanade.tachiyomi.util.waifu2x.Waifu2x
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okio.Buffer
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import logcat.LogPriority
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration

/**
 * Implementation of a [Viewer] to display pages with a [RecyclerView].
 */
class WebtoonViewer(
    val activity: ReaderActivity,
    val isContinuous: Boolean = true,
    private val tapByPage: Boolean = false,
) : Viewer {

    val downloadManager: DownloadManager by injectLazy()
    internal val readerPreferences: ReaderPreferences by injectLazy()

    internal val scope = MainScope()

    /** Komiho: 合并中的适配器重建任务（见 [refreshAdapter]），null = 没有待办。 */
    private var refreshJob: Job? = null

    /**
     * Komiho: 上一次「真正重建」时的成像指纹（见 `ViewerConfig.imageFingerprint()`）。
     * 构造时先按当前偏好记下基线，随后 config 里各 register 的首发回调就会因指纹相同而被跳过。
     */
    private var lastImageFingerprint: String? = null

    /**
     * Recycler view used by this viewer.
     */
    val recycler = WebtoonRecyclerView(activity)

    /**
     * Frame containing the recycler view.
     */
    private val frame = WebtoonFrame(activity)

    internal val panelOverlay = WebtoonPanelOverlayView(activity)
    // Komiho (2027-01-02): P3 拆分 —— 下列账本相关成员放宽为 internal，
    // 供 WebtoonViewerLedger.kt 的扩展函数（estimate/enforce/logPanelLedgerSnapshot）访问。
    internal var panelModeActive = false
    val isPanelModeActive: Boolean
        get() = panelModeActive
    /** Komiho (2027-01-02): 自动进入分镜等待布局就绪的协程（避免开机抢跑拿不到视口锚点）。 */
    private var panelEnterJob: Job? = null
    private var panelDetectJob: Job? = null
    private var panelExtendJob: Job? = null
    private var panelLoadJob: Job? = null
    /** Komiho (2027-01-02): 当前格原地刷新（增强结果落地替换切片，不重置滚动）。 */
    private var panelRefreshJob: Job? = null
    private var panelExtending = false
    private var pendingPanelStep = 0
    internal val panelPages = ArrayList<ReaderPage>()
    private val panelChapterBreaks = HashSet<Int>()
    private var panelPreloadRequestedChapter: ReaderChapter? = null
    internal var panelTransitionPage: PanelTransitionPageState? = null
    private var panelSessionId = 0L
    internal val panelProfiles = HashMap<Int, WebtoonPanelDetector.PageProfile>()

    /** Komiho (2027-01-01): P1#6 profile 跨会话保留的条件键（页列表身份 + 裁边设置）。 */
    private var panelProfilesPageList: List<ReaderPage>? = null
    private var panelProfilesCropKey: String? = null
    private var panelRangeStart = 0
    private var panelRangeEnd = -1
    internal var panels: List<WebtoonPanel> = emptyList()
    internal var currentPanelIndex = -1
    internal val panelBitmapLock = Any()
    internal val panelRawCache = LinkedHashMap<Int, Bitmap>()
    internal val panelEnhancedCache = LinkedHashMap<Int, Bitmap>()
    internal var panelBitmapCacheOpen = false

    // Komiho (2027-01-02): P3 —— 分镜直接消费 chunk 页的块列表（收编自 holder 的 chunkedStrip），
    // 切片从块裁剪成 owned 小位图：分镜零 NPU、零 137MB 整页拼合。随 startPanelMode 清空。
    internal val panelChunkCache =
        java.util.concurrent.ConcurrentHashMap<Int, eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks>()
    internal val panelPendingPages = LinkedHashSet<Int>()
    internal val panelWantedPages = HashSet<Int>()
    internal var panelEnhanceInFlight = -1
    /** Komiho (2027-01-02): worker 世代号 —— 会话关闭/重开时递增，旧 worker 收尾后自行退出。 */
    internal var panelWorkerGeneration = 0
    /** Komiho (2027-01-02): 分镜补算在途页（避免退出重进后新旧 worker 对同一页并发重复推理）。 */
    internal val panelDecodingPages = HashSet<ReaderPage>()
    internal var panelEnhanceJob: Job? = null
    internal var panelEnhanceSignal: Channel<Unit>? = null
    internal val panelHandoffBitmaps = HashMap<ReaderPage, Bitmap>()
    /** Komiho (2027-01-02): 分镜产出的块列表退出时交接给 holder（同 bitmap handoff 语义）。 */
    internal val panelHandoffStrips =
        HashMap<ReaderPage, eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks>()
    /** Komiho (2027-01-01): handoff 位图是否「真增强过」的真值集合（P0#2，替代按偏好猜）。 */
    internal val panelHandoffEnhancedPages = HashSet<ReaderPage>()
    /** 仍由 holder 持有的位图：共享给分镜显示，但回收时不能由分镜侧释放。 */
    internal val holderSharedBitmaps = HashSet<Bitmap>()
    internal val panelEnhanceStatusByPage = HashMap<Int, String>()
    @Volatile
    internal var panelTransitionActive = false
    /** 退出分镜时记住的分镜标识与格内滚动，供再次进入时回到同一位置。 */
    private var lastPanelAnchor: PanelAnchorState? = null
    private var pendingPanelScrollY: Float? = null
    private var panelLoadRetries = 0
    internal val panelDeferredRecycles = ArrayList<Bitmap>()

    /**
     * Configuration used by this viewer, like allow taps, or crop image borders.
     */
    val config = WebtoonConfig(scope)

    /** Komiho (2027-01-01): P1#4 增强结果缓存（跨 holder 重绑复用，免重解码+重增强）。 */
    val enhancedBitmapCache = WebtoonEnhancedBitmapCache()

    /** Komiho (2027-01-02): P4 —— holder 正常解码/增强结果落地后触发一次常驻结果预算核对。 */
    fun onHolderResultReady() {
        if (panelModeActive) return
        // Komiho (2027-01-02): post 到下一帧，避免在 holder 的 Coil onSuccess 回调栈内同步释放
        // 把刚回调的这个 holder 连同刚产出的结果一起回收掉。
        recycler.post {
            if (!panelModeActive) {
                enforceResultBudget()
            }
        }
    }

    /** Komiho (2027-01-01): P1#7 —— 停稳补算的延迟重排句柄（连点窗口内重试）。 */
    private val settleReEnhanceRunnable = Runnable { performSettleReEnhance() }

    /**
     * Komiho (2027-01-01): P1#7 —— 滚动停稳后补算被抢占的页（对齐 Pager 的 maybeReEnhance）。
     * 条漫此前没有这层兜底：被抢占的页停在原图，只能等重绑/回滚重进才重算。
     */
    private fun scheduleSettleReEnhance() {
        if (panelModeActive) return
        recycler.removeCallbacks(settleReEnhanceRunnable)
        if (EnhanceBurst.isBursting) {
            recycler.postDelayed(settleReEnhanceRunnable, SETTLE_REENHANCE_DELAY_MS)
            return
        }
        performSettleReEnhance()
    }

    private fun performSettleReEnhance() {
        if (panelModeActive) return
        val preferences = readerPreferences
        if (preferences.enhancementMode.get() == 0 && preferences.denoiseLevel.get() == 0) return
        if (EnhanceBurst.isBursting) {
            recycler.postDelayed(settleReEnhanceRunnable, SETTLE_REENHANCE_DELAY_MS)
            return
        }
        val targets = ArrayList<WebtoonPageHolder>()
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            val holder = recycler.getChildViewHolder(child) as? WebtoonPageHolder ?: continue
            val page = holder.boundPage() ?: continue
            if (page.skipEnhance) continue
            if (holder.isDisplayingFinalBitmap()) continue
            if (!page.enhanceMeta.hasInterrupted()) continue
            targets += holder
        }
        if (targets.isEmpty()) return
        // 给这次补算开放行窗口（与 Pager 停稳补算同口径），否则会被连点判定挡在门外。
        EnhanceBurst.openResumeWindow()
        for (holder in targets) {
            val page = holder.boundPage() ?: continue
            if (!page.enhanceMeta.takeInterrupted()) continue
            // 放行已渲染守卫 → 重跑一次解码 + 增强（源走缓存 Buffer，零网络）。
            holder.refreshAfterPanelMode(force = true)
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "Waifu2xReEnhance",
                "page=${page.index} reason=settle-webtoon",
            )
        }
    }

    /**
     * Distance to scroll when the user taps on one side of the recycler view.
     */
    private var scrollDistance = computeTapScrollDistance()

    /**
     * MihonSY: computes the tap-scroll distance from the configured fraction.
     *
     * The "full screen" preset matches ComicScreen's behavior: scroll one screen
     * height minus a small peek margin, so a little of the next page peeks at the
     * bottom edge and every tap visually "changes one screen". Half/3/4 presets
     * keep their plain fraction-of-screen distance.
     */
    private fun computeTapScrollDistance(): Int {
        // MihonSY fix: use the ACTUAL reader container height, not the physical
        // screen. displayMetrics.heightPixels is the whole display — on tablets
        // (and with system bars / gesture hints / app bars) the visible reader
        // area is much smaller, so "one screen" scrolled only ~1/3. recycler.height
        // is the real laid-out height; fall back to screen height before layout.
        val heightPx = if (recycler.height > 0) recycler.height else activity.resources.displayMetrics.heightPixels
        val fraction = config.tapScrollDistanceFraction
        if (fraction >= 1.0f) {
            // One full screen minus a peek margin (23dp, like ComicScreen's
            // set_menu_pagekey_offset default) so the next page peeks at the bottom.
            val marginPx = (TAP_SCROLL_PEEK_MARGIN_DP * activity.resources.displayMetrics.density).toInt()
            return (heightPx - marginPx).coerceAtLeast(1)
        }
        return (heightPx * fraction).toInt()
    }

    /**
     * Komiho: apply the webtoon prefetch depth to the layout manager's extra
     * layout space. extraLayoutSpace = one tap-scroll distance multiplied by the
     * user's prefetch depth (1 = original ~1-screen behaviour, up to 4 screens).
     * Larger depth pre-binds more pages so NPU enhancement finishes before they
     * scroll into view, eliminating the black flash on arrival.
     */
    private fun applyWebtoonPrefetch() {
        layoutManager.extraLayoutSpace = scrollDistance * config.webtoonPrefetchDepth
    }

    /** 分镜检测窗口按「屏高」跟随预取深度，与 applyWebtoonPrefetch() 同源。 */
    private fun panelPrefetchScreens(): Float {
        val readerHeight = (recycler.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels).coerceAtLeast(1)
        return scrollDistance.toFloat() * config.webtoonPrefetchDepth / readerHeight
    }

    /** 单页约占几屏；未载入 profile 时保守按 1 屏。 */
    private fun pageScreens(index: Int): Float {
        val profile = panelProfiles[index] ?: return 1f
        val readerHeight = (recycler.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels).coerceAtLeast(1)
        val heightPx = panelPageWidthPx().toFloat() * profile.height /
            WebtoonPanelDetector.PREVIEW_WIDTH
        return (heightPx / readerHeight).coerceIn(0.2f, 10f)
    }

    /** 以 [anchor] 为中心按累计页高向两侧扩到 [targetScreens]，返回含 end 的闭区间。 */
    private fun panelRangeByScreens(anchor: Int, targetScreens: Float): Pair<Int, Int> {
        val last = panelPages.lastIndex.coerceAtLeast(0)
        val center = anchor.coerceIn(0, last)
        var start = center
        var back = 0f
        while (start > 0 && back < targetScreens) {
            start--
            back += pageScreens(start)
        }
        var end = center
        var forward = 0f
        while (end < last && forward < targetScreens) {
            end++
            forward += pageScreens(end)
        }
        return start to end
    }

    /** 从现有窗口边缘继续按累计页高扩展 [targetScreens]。 */
    private fun extendPanelRangeByScreens(forward: Boolean, targetScreens: Float): Pair<Int, Int> {
        val last = panelPages.lastIndex.coerceAtLeast(0)
        var start = panelRangeStart
        var end = panelRangeEnd
        if (forward) {
            var acc = 0f
            while (end < last && acc < targetScreens) {
                end++
                acc += pageScreens(end)
            }
        } else {
            var acc = 0f
            while (start > 0 && acc < targetScreens) {
                start--
                acc += pageScreens(start)
            }
        }
        return start to end
    }

    /**
     * MihonSY: animator driving the tap-scroll. A ValueAnimator that steps the
     * recycler by a fixed per-frame delta gives a perfectly constant-speed scroll
     * (like ComicScreen) and avoids the janky ViewFlinger/OverScroller path of
     * RecyclerView.smoothScrollBy. A new tap cancels the previous animation.
     */
    private var scrollAnimator: ValueAnimator? = null

    // Komiho: 即时翻页的双击回滚——第一击翻页前记录第一可见项位置，第二击按下
    // （onDoubleTap → recycler.doubleTapUndo）时恢复到该位置再放大，观感即
    // 「直接放大」而不是先滚一屏。MENU 区点击不记录（见 tapListener）。
    private var flipRollback: (() -> Unit)? = null
    private var flipRollbackAt = 0L

    /**
     * Layout manager of the recycler view.
     */
    private val layoutManager = WebtoonLayoutManager(activity, scrollDistance * config.webtoonPrefetchDepth)

    /**
     * Adapter of the recycler view.
     */
    internal val adapter = WebtoonAdapter(this)

    // Komiho (2027-01-02): 日志 143945 —— 固定 5 槽离屏 view cache（见 RECYCLER_VIEW_CACHE_SIZE）。
    // 取消「滚动扩 8 / 停稳缩 2」的自动切换：8↔2 抖动本身不停把刚算好的 230.9MB 分块页
    // 从 cache 踢掉再重算（一章 18 页解了 34 次），且缩 2 装不下预取窗口。恒定档位，不再动态调。

    /**
     * Currently active item. It can be a chapter page or a chapter transition.
     */
    /* [EXH] private */
    var currentPage: Any? = null

    private val threshold: Int =
        Injekt.get<ReaderPreferences>()
            .readerHideThreshold
            .get()
            .threshold

    init {
        recycler.setItemViewCacheSize(RECYCLER_VIEW_CACHE_SIZE)
        recycler.isVisible = false // Don't let the recycler layout yet
        recycler.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        recycler.isFocusable = false
        recycler.itemAnimator = null
        recycler.layoutManager = layoutManager
        recycler.adapter = adapter
        recycler.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                // Komiho (2026-10-01): 手指拖动期间让原生推理让位（见 Waifu2x.setUiBusy）。
                // 条漫只认 DRAGGING（手指真在动）：SETTLING 的惯性滚动也占位会把增强饿死
                // —— 单页推理是 8 秒级，而连续滚动时惯性期很长。
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    eu.kanade.tachiyomi.util.waifu2x.Waifu2x.setUiBusy(
                        newState == RecyclerView.SCROLL_STATE_DRAGGING,
                    )
                    // Komiho (2027-01-01): P1#7 —— 滚动停稳后补算被抢占的页（pager maybeReEnhance 的对等物）。
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        scheduleSettleReEnhance()
                        if (!panelModeActive) {
                            recycler.post {
                                if (!panelModeActive) {
                                    enforceResultBudget()
                                }
                            }
                        }
                    }
                }

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    onScrolled()

                    if ((dy > threshold || dy < -threshold) && activity.viewModel.state.value.menuVisible) {
                        activity.hideMenu()
                    }

                    if (dy < 0) {
                        val firstIndex = layoutManager.findFirstVisibleItemPosition()
                        val firstItem = adapter.items.getOrNull(firstIndex)
                        if (firstItem is ChapterTransition.Prev && firstItem.to != null) {
                            activity.requestPreloadChapter(firstItem.to)
                        }
                    }

                    val lastIndex = layoutManager.findLastEndVisibleItemPosition()
                    val lastItem = adapter.items.getOrNull(lastIndex)
                    if (lastItem is ChapterTransition.Next && lastItem.to == null) {
                        activity.showMenu()
                    }
                }
            },
        )
        recycler.tapListener = { event ->
            val viewPosition = IntArray(2)
            recycler.getLocationOnScreen(viewPosition)
            val viewPositionRelativeToWindow = IntArray(2)
            recycler.getLocationInWindow(viewPositionRelativeToWindow)
            val pos = PointF(
                (event.rawX - viewPosition[0] + viewPositionRelativeToWindow[0]) / recycler.width,
                (event.rawY - viewPosition[1] + viewPositionRelativeToWindow[1]) / recycler.originalHeight,
            )
            when (config.navigator.getAction(pos)) {
                NavigationRegion.MENU -> activity.toggleMenu()
                NavigationRegion.NEXT, NavigationRegion.RIGHT -> {
                    markFlipForRollback()
                    scrollDown()
                }
                NavigationRegion.PREV, NavigationRegion.LEFT -> {
                    markFlipForRollback()
                    scrollUp()
                }
            }
        }
        // Komiho: 双击缩放时撤销第一击的即时翻页——取消翻页动画并把列表瞬间
        // 恢复到翻页前位置，随后 ACTION_UP 的 onDoubleTapConfirmed 正常放大。
        recycler.doubleTapUndo = f@{
            val rollback = flipRollback
            flipRollback = null
            // 只回滚双击窗口内刚发生的翻页；陈旧快照（间隔过久、三击连按）直接丢弃
            if (rollback == null || SystemClock.uptimeMillis() - flipRollbackAt > DOUBLE_TAP_ROLLBACK_WINDOW_MS) {
                return@f
            }
            scrollAnimator?.cancel()
            rollback()
        }
        recycler.longTapListener = f@{ event ->
            if (activity.viewModel.state.value.menuVisible || config.longTapEnabled) {
                val child = recycler.findChildViewUnder(event.x, event.y)
                if (child != null) {
                    val position = recycler.getChildAdapterPosition(child)
                    val item = adapter.items.getOrNull(position)
                    if (item is ReaderPage) {
                        activity.onPageLongTap(item)
                        return@f true
                    }
                }
            }
            false
        }

        config.imagePropertyChangedListener = {
            panelOverlay.sidePaddingFraction = config.sidePadding / 100f
            config.onImagePropertyChanged()
        }
        config.bindRefreshAdapter { refreshAdapter() }

        // 基线：此刻适配器就是按这些设置建的，所以紧接着的首发回调不该触发重建。
        lastImageFingerprint = config.imageFingerprint()

        config.themeChangedListener = {
            ActivityCompat.recreate(activity)
        }

        config.doubleTapZoomChangedListener = {
            frame.doubleTapZoom = it
        }

        config.zoomPropertyChangedListener = {
            frame.zoomOutDisabled = it
        }

        config.navigationModeChangedListener = {
            val showOnStart = config.navigationOverlayOnStart || config.forceNavigationOverlay
            activity.binding.navigationOverlay.setNavigation(config.navigator, showOnStart)
        }

        // MihonSY: keep tap-scroll distance and animation speed in sync with settings
        config.tapScrollChangedListener = {
            scrollDistance = computeTapScrollDistance()
            applyWebtoonPrefetch()
        }

        // Komiho: prefetch depth changed in settings -> recompute extra layout space now
        config.prefetchChangedListener = {
            applyWebtoonPrefetch()
        }

        frame.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        frame.addView(recycler)
        panelOverlay.backgroundColorProvider = {
            val theme = readerPreferences.readerTheme.get()
            if (ReaderPreferences.ReaderTheme.paperStyleOf(theme) != null) {
                Color.WHITE
            } else {
                when (theme) {
                    ReaderPreferences.ReaderTheme.BLACK -> Color.BLACK
                    ReaderPreferences.ReaderTheme.GRAY -> Color.rgb(0x20, 0x21, 0x25)
                    else -> Color.WHITE
                }
            }
        }
        panelOverlay.sidePaddingFraction = readerPreferences.webtoonSidePadding.get() / 100f
        panelOverlay.onTap = { x, y -> handlePanelOverlayTap(x, y) }
        panelOverlay.onHorizontalSwipe = { forward ->
            if (forward) nextWebtoonPanel() else prevWebtoonPanel()
        }
        panelOverlay.onTransitionFinished = {
            panelTransitionActive = false
            flushPanelDeferredRecycles()
        }
        frame.addView(panelOverlay, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        readerPreferences.webtoonPanelReading.changes()
            .distinctUntilChanged()
            .onEach { enabled -> setPanelReadingEnabled(enabled) }
            .launchIn(scope)

        // MihonSY fix: recompute the tap-scroll distance once the reader is actually
        // laid out — recycler.height is the real visible height (correct on tablets,
        // where the physical screen height is much larger than the reader area).
        // Settings changes also trigger this via tapScrollChangedListener below.
        recycler.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val newDistance = computeTapScrollDistance()
            if (newDistance != scrollDistance) {
                scrollDistance = newDistance
                applyWebtoonPrefetch()
            }
        }
    }

    private fun checkAllowPreload(page: ReaderPage?): Boolean {
        // Page is transition page - preload allowed
        page ?: return true

        // Initial opening - preload allowed
        currentPage ?: return true

        val nextItem = adapter.items.getOrNull(adapter.items.size - 1)
        val nextChapter = (nextItem as? ChapterTransition.Next)?.to ?: (nextItem as? ReaderPage)?.chapter

        // Allow preload for
        // 1. Going between pages of same chapter
        // 2. Next chapter page
        return when (page.chapter) {
            (currentPage as? ReaderPage)?.chapter -> true
            nextChapter -> true
            else -> false
        }
    }

    /**
     * Returns the view this viewer uses.
     */
    override fun getView(): View {
        return frame
    }

    /**
     * Destroys this viewer. Called when leaving the reader or swapping viewers.
     */
    override fun destroy() {
        scrollAnimator?.cancel()
        stopPanelMode()
        super.destroy()
        scope.cancel()
        releaseAllBitmapsOnDestroy()
    }

    /**
     * Komiho (2027-01-02): P4 —— 退出阅读器时显式回收本会话全部增强/分块位图。
     * 此前依赖 GC 释放 HARDWARE 位图（ebc 1GB + cachedBitmap 不再由 SSIV recycle），多次开关阅读器
     * 后图形内存滞留（日志 225219 实证 pss 从 1GB 逐会话爬到 3.23GB，而当前账本仅 1.16GB）。
     */
    private fun releaseAllBitmapsOnDestroy() {
        val bitmaps = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
        fun add(b: Bitmap?) {
            if (b != null && !b.isRecycled) bitmaps.add(b)
        }
        fun addStrip(s: MihonSyEnhancer.StripChunks?) {
            s?.chunks?.forEach { add(it) }
        }
        val holders = adapter.pageHoldersSnapshot()
        for (holder in holders) {
            add(holder.displayedBitmap())
            addStrip(holder.panelStrip())
        }
        for (b in enhancedBitmapCache.drainAllBitmaps()) add(b)
        synchronized(panelBitmapLock) {
            panelRawCache.values.forEach { add(it) }
            panelEnhancedCache.values.forEach { add(it) }
            panelChunkCache.values.forEach { addStrip(it) }
            panelHandoffBitmaps.values.forEach { add(it) }
            panelHandoffStrips.values.forEach { addStrip(it) }
            holderSharedBitmaps.forEach { add(it) }
            panelDeferredRecycles.forEach { add(it) }
            panelRawCache.clear()
            panelEnhancedCache.clear()
            panelChunkCache.clear()
            panelHandoffBitmaps.clear()
            panelHandoffStrips.clear()
            panelHandoffEnhancedPages.clear()
            holderSharedBitmaps.clear()
            panelDeferredRecycles.clear()
        }
        // 先清 holder/view 引用（SSIV 为 cached 源，不会回收位图），再统一 recycle。
        holders.forEach { it.recycle() }
        var bytes = 0L
        var count = 0
        for (b in bitmaps) {
            if (b.isRecycled) continue
            bytes += b.byteCount.toLong()
            if (runCatching { b.recycle() }.isSuccess) count++
        }
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "WebtoonRelease",
            "destroy recycled bitmaps=$count bytes=${bytes}B",
        )
    }

    // region Komiho: 条漫分镜模式


    private fun panelNextChapterAfter(lastChapter: ReaderChapter): ReaderChapter? {
        val chapters = activity.viewModel.state.value.viewerChapters ?: return null
        val candidate = when {
            chapters.currChapter === lastChapter -> chapters.nextChapter
            chapters.prevChapter === lastChapter -> chapters.currChapter
            else -> chapters.nextChapter
        }
        return candidate?.takeIf { it !== lastChapter }
    }

    private fun appendPanelChapter(chapterPages: List<ReaderPage>, allowPrefetch: Boolean): Boolean {
        if (chapterPages.isEmpty() || panelPages.isEmpty()) return false
        val chapter = chapterPages.first().chapter
        if (panelPages.any { it.chapter === chapter }) return false
        panelChapterBreaks += panelPages.size
        panelPages.addAll(chapterPages)
        if (panelPreloadRequestedChapter === chapter) panelPreloadRequestedChapter = null
        if (allowPrefetch && panelModeActive) {
            maybePrefetchPanelRange()
        }
        return true
    }

    private fun appendLoadedNextPanelChapters(allowPrefetch: Boolean) {
        if (!panelModeActive || panelPages.isEmpty()) return
        val lastChapter = panelPages.last().chapter
        val next = panelNextChapterAfter(lastChapter) ?: return
        if (panelPages.any { it.chapter === next }) return
        val pages = next.pages ?: return
        appendPanelChapter(pages, allowPrefetch)
    }

    /** 接近当前已加载章节末尾时预加载下一话，实现分镜模式下的无缝续章。 */
    private fun maybePreloadNextPanelChapter() {
        if (!panelModeActive || panelPages.isEmpty()) return
        val lastChapter = panelPages.last().chapter
        val next = panelNextChapterAfter(lastChapter) ?: return
        if (panelPages.any { it.chapter === next }) return
        next.pages?.let { pages ->
            appendPanelChapter(pages, allowPrefetch = true)
            return
        }
        val panel = panels.getOrNull(currentPanelIndex) ?: return
        val lastSlicePage = panel.slices.lastOrNull()?.pageIndex ?: return
        val chapterEndIndex = panelPages.indexOfLast { it.chapter === lastChapter }
        val nearEnd = lastSlicePage >= chapterEndIndex - 1 ||
            panelRangeEnd >= chapterEndIndex - 1
        if (!nearEnd) return
        if (panelPreloadRequestedChapter === next) return
        panelPreloadRequestedChapter = next
        activity.requestPreloadChapter(next)
    }

    private data class ViewportPageAnchor(
        val page: ReaderPage,
        /** 视口中心在当前页内的归一化纵向位置（0..1）。 */
        val fraction: Float,
    )

    /** 取普通条漫当前视口中心落在哪一页、以及页内位置，供进入分镜时定位到正在看的分镜。 */
    private fun currentViewportAnchor(): ViewportPageAnchor? {
        if (recycler.height <= 0) return null
        val centerY = recycler.paddingTop + recycler.height / 2
        val firstPos = layoutManager.findFirstVisibleItemPosition()
        val lastPos = layoutManager.findLastVisibleItemPosition()
        if (firstPos == RecyclerView.NO_POSITION || lastPos == RecyclerView.NO_POSITION) return null
        var fallback: ViewportPageAnchor? = null
        for (pos in firstPos..lastPos) {
            val item = adapter.items.getOrNull(pos) as? ReaderPage ?: continue
            val child = layoutManager.findViewByPosition(pos) ?: continue
            if (child.height <= 0) continue
            val local = (centerY - child.top).toFloat() / child.height
            val anchor = ViewportPageAnchor(item, local.coerceIn(0f, 1f))
            if (local in 0f..1f) return anchor
            if (fallback == null && local >= 0f) fallback = anchor
        }
        return fallback
    }

    private fun setPanelReadingEnabled(enabled: Boolean, forceEnter: Boolean = false) {
        if (!enabled) {
            panelEnterJob?.cancel()
            panelEnterJob = null
            if (!panelModeActive) return
            val anchor = panelExitAnchor()
            panels.getOrNull(currentPanelIndex)?.let { panel ->
                panelPages.getOrNull(panel.startPageIndex)?.let { page ->
                    lastPanelAnchor = PanelAnchorState(
                        page = page,
                        top = panel.slices.firstOrNull()?.top ?: 0f,
                        scrollY = panelOverlay.panelScrollY,
                    )
                }
            }
            stopPanelMode(handOffEnhanced = true)
            restorePanelExitAnchor(anchor)
            return
        }
        if (panelModeActive) return
        // Komiho (2027-01-02): 布局未就绪不抢跑 —— 开机自动进入分镜（偏好重放 / setChapters）
        // 会早于页面布局，currentViewportAnchor() 返回 null 退化到首项/旧页 → 进入位置不对；
        // 还会在页面尚未绑定 holder 时启动分镜。等拿到真实视口锚点后再进入（带上限兜底）。
        if (!forceEnter && !isPanelEnterLayoutReady()) {
            scheduleDeferredPanelEnter()
            return
        }
        panelEnterJob?.cancel()
        panelEnterJob = null
        val viewportAnchor = currentViewportAnchor()
        val anchorPage = viewportAnchor?.page as? ReaderPage
            ?: (currentPage as? ReaderPage)
            ?: adapter.items.filterIsInstance<ReaderPage>().firstOrNull()
            ?: return
        val pages = anchorPage.chapter.pages ?: return
        val currentIndex = pages.indexOf(anchorPage).takeIf { it >= 0 } ?: 0
        val startFraction = if (viewportAnchor?.page === anchorPage) viewportAnchor.fraction else 0f
        val restoreAnchor = lastPanelAnchor?.takeIf { it.page in pages }
        startPanelMode(pages, currentIndex, startFraction, restoreAnchor)
    }

    /**
     * 进入分镜前的就绪判定：布局完成、视口能定位到真实页，且该页的 holder 已有可见内容
     * （imgSet 已落地）。只看布局不看图片的话，开机时页高还是占位高度、位置也会偏。
     */
    private fun isPanelEnterLayoutReady(): Boolean {
        if (recycler.isLayoutRequested || recycler.childCount == 0) return false
        val anchor = currentViewportAnchor() ?: return false
        val holder = holderForPage(anchor.page) ?: return false
        return holder.isChunkDisplay() || holder.displayedBitmap() != null
    }

    private fun scheduleDeferredPanelEnter() {
        if (panelEnterJob?.isActive == true || panelModeActive) return
        if (!readerPreferences.webtoonPanelReading.get()) return
        panelEnterJob = scope.launch {
            val deadline = SystemClock.uptimeMillis() + PANEL_ENTER_WAIT_TIMEOUT_MS
            while (true) {
                delay(PANEL_ENTER_WAIT_DELAY_MS)
                if (panelModeActive || !readerPreferences.webtoonPanelReading.get()) return@launch
                if (isPanelEnterLayoutReady() || SystemClock.uptimeMillis() >= deadline) {
                    // 先断句柄再进入：避免 setPanelReadingEnabled 里 cancel 到自己。
                    panelEnterJob = null
                    setPanelReadingEnabled(true, forceEnter = true)
                    return@launch
                }
            }
        }
    }

    private fun startPanelMode(
        pages: List<ReaderPage>,
        currentIndex: Int,
        startFraction: Float = 0f,
        restoreAnchor: PanelAnchorState? = null,
    ) {
        panelPages.clear()
        panelChunkCache.clear()
        panelPages.addAll(pages)
        panelChapterBreaks.clear()
        panelPreloadRequestedChapter = null
        panelTransitionPage = null
        panelEnhanceStatusByPage.clear()
        activity.viewModel.setEnhanceStatus(null)
        // Komiho (2027-01-01): P1#6 解码复用 —— profile 跨分镜会话保留（退出不再清空），
        // 只有页列表或裁边设置变了才失效：避免每次进分镜都重新读字节 + 解码预览图做检测。
        val profileCropKey = "${panelCropBorders()}/${panelCropAggressive()}"
        if (panelProfilesPageList !== pages || panelProfilesCropKey != profileCropKey) {
            panelProfiles.clear()
            panelProfilesPageList = pages
            panelProfilesCropKey = profileCropKey
        }
        panels = emptyList()
        currentPanelIndex = -1
        panelExtending = false
        pendingPanelStep = 0
        panelModeActive = true
        activity.viewModel.setPanelModeActive(true)
        frame.interactEnabled = false
        recycler.suppressLayout(true)
        openPanelBitmapCache()
        pauseHoldersForPanelMode()
        // Komiho (2027-01-01): 基线测量 —— 进入分镜时的位图账本与进程内存快照。
        logPanelLedgerSnapshot("enter")
        panelOverlay.showLoading()
        appendLoadedNextPanelChapters(allowPrefetch = false)
        panelRangeStart = max(0, currentIndex - 1)
        panelRangeEnd = min(panelPages.lastIndex, currentIndex + 2)
        panelDetectJob?.cancel()
        panelExtendJob?.cancel()
        panelExtendJob = null
        panelLoadJob?.cancel()
        panelRefreshJob?.cancel()
        panelRefreshJob = null
        val sessionId = ++panelSessionId
        panelDetectJob = scope.launch {
            val cached = HashMap(panelProfiles)
            val loaded = withIOContext { loadPanelProfiles(panelRangeStart, panelRangeEnd, cached) }
            withUIContext {
                if (!panelModeActive || sessionId != panelSessionId) return@withUIContext
                panelProfiles.putAll(loaded)
                // 已有页高信息后，按预取深度对应的屏数重新收紧/扩展检测窗口。
                val (desiredStart, desiredEnd) = panelRangeByScreens(currentIndex, panelPrefetchScreens())
                if (desiredStart != panelRangeStart || desiredEnd != panelRangeEnd) {
                    val extra = withIOContext {
                        loadPanelProfiles(desiredStart, desiredEnd, HashMap(panelProfiles))
                    }
                    if (!panelModeActive || sessionId != panelSessionId) return@withUIContext
                    panelProfiles.putAll(extra)
                    panelRangeStart = desiredStart
                    panelRangeEnd = desiredEnd
                }
                panelProfiles.keys.removeAll { it < panelRangeStart || it > panelRangeEnd }
                panels = WebtoonPanelDetector.detect(
                    panelProfiles.values.toList(),
                    chapterBreakBeforePages = panelChapterBreaks,
                )
                if (panels.isEmpty()) {
                    stopPanelMode()
                    restorePanelExitAnchor(null)
                    readerPreferences.webtoonPanelReading.set(false)
                    return@withUIContext
                }
                val restoredIndex = restoreAnchor?.let { anchor ->
                    val anchorPageIndex = pages.indexOf(anchor.page)
                    panels.indexOfFirst { panel ->
                        panel.startPageIndex == anchorPageIndex &&
                            kotlin.math.abs((panel.slices.firstOrNull()?.top ?: 0f) - anchor.top) < 0.002f
                    }.takeIf { it >= 0 }
                }
                pendingPanelScrollY = if (restoredIndex != null) restoreAnchor?.scrollY else null
                val target = restoredIndex ?: findPanelTargetAt(currentIndex, startFraction)
                showWebtoonPanel(target)
            }
        }
    }

    /** 按进入分镜时视口中心所在的页内纵向位置，选中最接近/覆盖该位置的分镜。 */
    private fun findPanelTargetAt(pageIndex: Int, fraction: Float): Int {
        val eps = 0.005f
        var nextBelow = -1
        var lastOnPage = -1
        for ((index, panel) in panels.withIndex()) {
            val slice = panel.slices.firstOrNull { it.pageIndex == pageIndex } ?: continue
            lastOnPage = index
            if (fraction >= slice.top - eps && fraction <= slice.bottom + eps) return index
            if (nextBelow < 0 && slice.top >= fraction - eps) nextBelow = index
        }
        if (nextBelow >= 0) return nextBelow
        if (lastOnPage >= 0) return lastOnPage
        return panels.indexOfFirst { panel ->
            panel.slices.any { it.pageIndex == pageIndex }
        }.takeIf { it >= 0 } ?: panels.indexOfFirst { it.startPageIndex >= pageIndex }.coerceAtLeast(0)
    }

    internal data class PanelTransitionPageState(
        val beforeIndex: Int,
        val afterIndex: Int,
        val transition: ChapterTransition,
    )

    private fun showWebtoonPanel(index: Int, allowChapterTransition: Boolean = true) {
        if (!panelModeActive || index !in panels.indices) return
        if (panelTransitionPage != null && allowChapterTransition) return
        val previousPanelIndex = currentPanelIndex
        if (index != previousPanelIndex) panelLoadRetries = 0
        if (allowChapterTransition && previousPanelIndex in panels.indices && index != previousPanelIndex) {
            val oldChapter = panelPages.getOrNull(panels[previousPanelIndex].startPageIndex)?.chapter
            val newChapter = panelPages.getOrNull(panels[index].startPageIndex)?.chapter
            if (oldChapter != null && newChapter != null && oldChapter !== newChapter) {
                val forward = index > previousPanelIndex
                if (shouldShowPanelChapterTransition(oldChapter, newChapter, forward)) {
                    val transition = if (forward) {
                        ChapterTransition.Next(oldChapter, newChapter)
                    } else {
                        ChapterTransition.Prev(oldChapter, newChapter)
                    }
                    panelTransitionPage = PanelTransitionPageState(
                        beforeIndex = if (forward) previousPanelIndex else index,
                        afterIndex = if (forward) index else previousPanelIndex,
                        transition = transition,
                    )
                    panelOverlay.showTransition(buildPanelTransitionContent(transition))
                    activity.viewModel.setEnhanceStatus(null)
                    return
                }
            }
        }
        panelTransitionPage = null
        currentPanelIndex = index
        val panel = panels[index]
        val startPageIndex = panel.startPageIndex
        panelPages.getOrNull(startPageIndex)?.let { startPage ->
            currentPage = startPage
            // Komiho (2027-01-02): 跨页分镜的进度应推进到该分镜覆盖的最后一页。此前只报
            // startPageIndex：跨页分镜（末格跨页）会少 1-2 页，18 页读到尾仍记 16/18、永远
            // 到不了 100%。仅当尾页与起始页同章节时推进（跨章节分镜沿章节断点拆分）。
            val progressPage = panelPages.getOrNull(panel.endPageIndex)
                ?.takeIf { it.chapter === startPage.chapter }
                ?: startPage
            activity.onPageSelected(progressPage)
        }
        panelLoadJob?.cancel()
        // Komiho (2027-01-02): 分镜切换动画参数提到分支外 —— 含块页的分镜（分块长页）走异步
        // 渲染分支，此前异步完成时 showPanel(finalRender) 没传 direction/duration，导致所有
        // 分块页分镜切换没有滑动/覆盖动画（P3 分块渲染异步化后一直如此）。
        val direction = when {
            previousPanelIndex < 0 -> 0
            index > previousPanelIndex -> 1
            index < previousPanelIndex -> -1
            else -> 0
        }
        val (animDuration, animStyle) = panelSwitchAnimationSpec()
        val durationMs = if (direction != 0) animDuration else 0
        // 缓存命中时同步显示，避免每次切格都闪「检测分镜…」或黑屏。
        val cached = buildPanelRenderFromCache(panel)
        if (cached != null) {
            panelTransitionActive = panelOverlay.showPanel(
                cached,
                direction = direction,
                durationMs = durationMs,
                style = animStyle,
            )
            applyPendingPanelScrollY()
            panelLoadRetries = 0
            updatePanelEnhanceStatus(panel)
            notifyPanelPageLoaded(panel)
            // Komiho (2027-01-01): 先 schedule 再 trim —— schedule 把当前格+预取页写进
            // panelWantedPages，随后 trim 的 keep 集包含它们，避免「刚收编的页被 trim 裁掉 →
            // schedule 立刻排进 pending → worker 重算」的裁剪-重算回路（基线日志实证：
            // 22 页 39 次推理，17 次重复，约 2/3 发生在分镜会话内）。
            schedulePanelEnhancements(index)
            trimPanelCachesForPanel(panel)
            prewarmAdjacentPanelPages(index)
            maybePrefetchPanelRange()
            return
        }
        // 已有分镜画面时保留上一格，避免每次缓存未命中都清屏黑一下。
        if (!panelOverlay.hasDisplayContent) {
            panelOverlay.showLoading()
        }
        val crop = panelCropBorders()
        val aggressive = panelCropAggressive()
        val pageWidth = panelPageWidthPx()
        schedulePanelEnhancements(index)
        panelLoadJob = scope.launch {
            val render = withIOContext {
                loadPanelRenderSlices(panel, crop, aggressive, pageWidth)
            }
            withUIContext {
                if (!panelModeActive || currentPanelIndex != index) return@withUIContext
                if (render.isEmpty()) {
                    val cached = buildPanelRenderFromCache(panel)
                    if (cached != null) {
                        panelTransitionActive = panelOverlay.showPanel(
                            cached,
                            direction = direction,
                            durationMs = durationMs,
                            style = animStyle,
                        )
                        updatePanelEnhanceStatus(panel)
                        notifyPanelPageLoaded(panel)
                        trimPanelCachesForPanel(panel)
                    } else if (!panelOverlay.hasDisplayContent) {
                        panelOverlay.showLoading()
                    }
                    // 跨页分镜缺页时稍后重试，避免停在空白/残片。
                    if (panelModeActive && currentPanelIndex == index &&
                        panelLoadRetries < PANEL_LOAD_MAX_RETRIES
                    ) {
                        panelLoadRetries++
                        scope.launch {
                            delay(PANEL_LOAD_RETRY_DELAY_MS)
                            if (panelModeActive && currentPanelIndex == index) {
                                showWebtoonPanel(index, allowChapterTransition = false)
                            }
                        }
                    }
                    return@withUIContext
                }
                // 原图解码期间后台超分可能已经完成，显示前再取一次缓存里的最新结果。
                val finalRender = buildPanelRenderFromCache(panel) ?: render
                panelTransitionActive = panelOverlay.showPanel(
                    finalRender,
                    direction = direction,
                    durationMs = durationMs,
                    style = animStyle,
                )
                applyPendingPanelScrollY()
                panelLoadRetries = 0
                updatePanelEnhanceStatus(panel)
                notifyPanelPageLoaded(panel)
                trimPanelCachesForPanel(panel)
                prewarmAdjacentPanelPages(index)
            }
        }
        maybePrefetchPanelRange()
    }

    private fun applyPendingPanelScrollY() {
        pendingPanelScrollY?.let { scrollY ->
            pendingPanelScrollY = null
            panelOverlay.restoreScrollY(scrollY)
        }
    }

    /** 条漫分镜动画独立于标准条漫：平移/覆盖复用页漫 400ms 缓动，缓出沿用条漫缓出曲线。 */
    private fun panelSwitchAnimationSpec(): Pair<Int, Int> {
        val style = config.webtoonPanelAnimationStyle
        if (style == 0 || EinkMotion.isAnimationOff) return 0 to style
        val duration = if (style == ReaderPreferences.WEBTOON_PANEL_ANIMATION_EASE_OUT) {
            computeEaseOutDuration(panelOverlay.height.coerceAtLeast(1))
        } else {
            PANEL_TURN_DURATION_MS
        }
        return duration to style
    }

    private fun shouldShowPanelChapterTransition(
        oldChapter: ReaderChapter,
        newChapter: ReaderChapter,
        forward: Boolean,
    ): Boolean {
        if (config.alwaysShowChapterTransition) return true
        val gap = if (forward) {
            calculateChapterGap(newChapter, oldChapter)
        } else {
            calculateChapterGap(oldChapter, newChapter)
        }
        return gap > 0
    }

    private fun buildPanelTransitionContent(transition: ChapterTransition): WebtoonPanelTransitionContent {
        val from = transition.from
        val to = transition.to
        val noNext = activity.stringResource(MR.strings.transition_no_next)
        val noPrevious = activity.stringResource(MR.strings.transition_no_previous)
        return when (transition) {
            is ChapterTransition.Next -> WebtoonPanelTransitionContent(
                topHeader = activity.stringResource(MR.strings.transition_finished),
                topTitle = from.chapter.name,
                topScanlator = from.chapter.scanlator,
                bottomHeader = activity.stringResource(MR.strings.transition_next),
                bottomTitle = to?.chapter?.name ?: noNext,
                bottomScanlator = to?.chapter?.scanlator,
            )
            is ChapterTransition.Prev -> WebtoonPanelTransitionContent(
                topHeader = activity.stringResource(MR.strings.transition_previous),
                topTitle = to?.chapter?.name ?: noPrevious,
                topScanlator = to?.chapter?.scanlator,
                bottomHeader = activity.stringResource(MR.strings.transition_current),
                bottomTitle = from.chapter.name,
                bottomScanlator = from.chapter.scanlator,
            )
        }
    }

    internal fun notifyPanelPageLoaded(panel: WebtoonPanel) {
        panelPages.getOrNull(panel.startPageIndex)?.let { activity.onPageLoaded(it) }
    }

    /**
     * 触发页面加载并等待现有状态流变为 Ready。
     * HttpPageLoader.loadPage() 是永不返回的挂起函数（靠状态流驱动），不能直接 await。
     */
    /**
     * 分镜专用增强解码：与 holder 走同一条 Coil 增强链（同样带 chunkStripSlot），
     * 超长页产出块列表（不拼合 36MP 整页），普通页产出整页增强图。
     */
    internal data class PanelEnhancedDecode(
        val bitmap: Bitmap?,
        val chunks: eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks?,
        val enhanced: Boolean,
        val skipped: Boolean,
        val aborted: Boolean,
    )


    /**
     * Komiho (2027-01-02): 当前分镜原地刷新（增强/收编结果落地后替换切片）。
     * 与切格路径不同：不重置滚动位置、不触发切换动画/加载态，用 [WebtoonPanelOverlayView.updatePanel]。
     */
    internal fun reloadCurrentPanelInPlace(panel: WebtoonPanel, index: Int) {
        val crop = panelCropBorders()
        val aggressive = panelCropAggressive()
        val pageWidth = panelPageWidthPx()
        panelRefreshJob?.cancel()
        panelRefreshJob = scope.launch {
            val render = withIOContext {
                loadPanelRenderSlices(panel, crop, aggressive, pageWidth)
            }
            withUIContext {
                if (!panelModeActive || currentPanelIndex != index) return@withUIContext
                if (render.isEmpty()) return@withUIContext
                panelOverlay.updatePanel(render)
                updatePanelEnhanceStatus(panel)
                notifyPanelPageLoaded(panel)
                trimPanelCachesForPanel(panel)
            }
        }
    }


    /**
     * Komiho (2027-01-01): 交接位图带上「真增强过」标记（P0#2），holder 据此维护显示来源真值。
     */
    data class PanelHandoffBitmap(val bitmap: Bitmap, val enhanced: Boolean)

    private fun pauseHoldersForPanelMode() {
        // Komiho (2027-01-01): 收编范围从「挂载子 view」扩到 adapter 登记的全部已绑定 holder
        // （含 view cache 里 detached 的）—— 它们手里的现成增强位图以前不会被收编，进入分镜
        // 后在 cache 里查无此页，worker 只能重算（基线日志实证 page 12 曾因 holder 滑出屏幕
        // 在 13:02:14 被重算）。detached holder 同样要 suspend，避免在途 Coil 请求抢占分镜。
        // 收编上限 [PANEL_ADOPT_MAX_PAGES] 张（挂载优先）：detached 最多 8 个，全收编最坏
        // ~13 张 × 22.5MB ≈ 290MB 会把进场瞬时峰值抬高；8 张与进入后 keep 集量级一致。
        val attached = ArrayList<WebtoonPageHolder>()
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            (recycler.getChildViewHolder(child) as? WebtoonPageHolder)?.let { attached += it }
        }
        val attachedSet = attached.toHashSet()
        val holders = attached + adapter.pageHoldersSnapshot().filter { it !in attachedSet }
        var filed = 0
        for (holder in holders) {
            val page = holder.boundPage()
            // Komiho (2027-01-02): 分镜缓存键一律是「在 panelPages 里的位置」（= 检测/切片
            // 用的 pageIndex），多话追加时 page.index 会从 0 重排，不能用它当键。
            val pageIndex = page?.let { panelPages.indexOf(it) } ?: -1
            // Komiho (2027-01-02): 进入分镜不取消 holder 在途解码 —— 取消会让同一页在分镜里
            // 重跑一遍 NPU。仍在解码的页等其完成回调 onHolderDecodeCompletedDuringPanel 收编。
            if (holder.isChunkDisplay()) {
                val strip = holder.panelStrip()
                if (pageIndex >= 0 && strip != null) {
                    synchronized(panelBitmapLock) {
                        if (panelChunkCache.size > 16) panelChunkCache.clear()
                        panelChunkCache[pageIndex] = strip
                    }
                    if (panelEnhanceStatusEnabled()) panelEnhanceStatusByPage[pageIndex] = "OK"
                }
                continue
            }
            val bitmap = holder.displayedBitmap()
            if (pageIndex < 0 || bitmap == null) continue
            if (filed >= PANEL_ADOPT_MAX_PAGES) continue
            filed++
            // 直接复用 holder 已解码/已增强的位图：同一页只留一份内存，不再重新解码。
            // Komiho (2027-01-01): P0#2 —— 「是否终态图」改用 holder 显示位图的真实来源
            // （Coil 成功回调 / 分镜交接 / PDF 增强），不再按偏好猜。AI 失败保持原图的页
            // 以前会被误标进超分槽，导致状态误报、真原图被 evictRawForEnhancedPages 淘汰。
            val enhanced = holder.isDisplayingFinalBitmap()
            synchronized(panelBitmapLock) {
                holderSharedBitmaps += bitmap
                val target = if (enhanced) panelEnhancedCache else panelRawCache
                target.put(pageIndex, bitmap)?.let { old ->
                    if (old !== bitmap) releasePanelBitmap(old)
                }
            }
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "PanelBitmapGuard",
                "adopt page=${page?.index ?: pageIndex} enhanced=$enhanced ${bitmap.width}x${bitmap.height}",
            )
        }
    }

    /** 退出分镜前补齐当前在屏页的位图，避免位置恢复后新露出的页再跑一次 NPU。 */
    private fun collectVisibleHolderBitmapsForExit() {
        // Komiho (2027-01-01): 退出补齐只扫挂载子 view（在屏页）—— detached 位图不拉进 handoff，
        // 避免退出瞬间 handoff 膨胀（最多可到十余张 × 22.5MB）。进门收编另有上限。
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            val holder = recycler.getChildViewHolder(child) as? WebtoonPageHolder ?: continue
            // Komiho (2027-01-02): P1#5-P2 —— 分块显示的页不进退出补齐（同收编跳过）。
            if (holder.isChunkDisplay()) continue
            val page = holder.boundPage() ?: continue
            // Komiho (2027-01-02): 与 pauseHoldersForPanelMode 同键 —— panelPages 内位置。
            val pageIndex = panelPages.indexOf(page)
            if (pageIndex < 0) continue
            val bitmap = holder.displayedBitmap()?.takeIf { !it.isRecycled } ?: continue
            // Komiho (2027-01-01): 与 pauseHoldersForPanelMode 同口径 —— 用显示位图的真实来源
            // 决定进超分槽还是原图槽（P0#2），增强图不再被误存进原图槽。
            val enhanced = holder.isDisplayingFinalBitmap()
            synchronized(panelBitmapLock) {
                holderSharedBitmaps += bitmap
                if (enhanced) {
                    panelRawCache.remove(pageIndex)?.let { stale ->
                        if (stale !== bitmap) releasePanelBitmap(stale)
                    }
                    // 缓存镜像 holder 当前显示图：覆盖旧值时回收被换下的那张（身份相同则跳过）。
                    panelEnhancedCache.put(pageIndex, bitmap)?.let { old ->
                        if (old !== bitmap) releasePanelBitmap(old)
                    }
                } else if (!panelEnhancedCache.containsKey(pageIndex)) {
                    panelRawCache.put(pageIndex, bitmap)?.let { old ->
                        if (old !== bitmap) releasePanelBitmap(old)
                    }
                }
            }
        }
    }

    private fun refreshVisibleHoldersAfterPanelMode() {
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            val holder = recycler.getChildViewHolder(child) as? WebtoonPageHolder ?: continue
            val page = holder.boundPage()
            val hasHandoff = page != null &&
                (panelHandoffBitmaps.containsKey(page) || panelHandoffStrips.containsKey(page))
            holder.refreshAfterPanelMode(force = hasHandoff)
        }
    }

    private data class PanelExitAnchor(
        val page: ReaderPage,
        val topFraction: Float,
        /** 分镜内容顶端（首切片顶边）退出时在屏幕上的 y：居中时为正，高格滚动时为负数。 */
        val contentScreenTop: Float,
        val fallbackOffset: Int,
    )

    private data class PanelAnchorState(
        val page: ReaderPage,
        val top: Float,
        val scrollY: Float,
    )

    /** 仅当 ViewHolder 当前绑定的确实是目标页时才采用其真实高度，避免 adapter 变化后取到旧页高度。 */
    private fun exactBoundPageHeight(page: ReaderPage): Int? {
        val position = adapter.items.indexOf(page)
        if (position < 0) return null
        val child = layoutManager.findViewByPosition(position) ?: return null
        val holder = recycler.getChildViewHolder(child) as? WebtoonPageHolder ?: return null
        if (holder.boundPage() !== page) return null
        return child.height.takeIf { it > 0 }
    }

    /** 退出分镜时让长图落在「当前分镜画面位置不变」的对应位置（含垂直居中与格内滚动）。 */
    private fun panelExitAnchor(): PanelExitAnchor? {
        val panel = panels.getOrNull(currentPanelIndex) ?: return null
        val slice = panel.slices.firstOrNull() ?: return null
        val pageIndex = slice.pageIndex
        val page = panelPages.getOrNull(pageIndex) ?: return null
        val top = slice.top.coerceIn(0f, 1f)
        val profile = panelProfiles[pageIndex]
        val exactHeight = exactBoundPageHeight(page)
        val pageHeight = exactHeight?.toFloat() ?: if (profile != null && profile.height > 0) {
            panelPageWidthPx().toFloat() * profile.height /
                WebtoonPanelDetector.PREVIEW_WIDTH
        } else {
            0f
        }
        // 分镜内容顶端实际落在屏幕的哪一行（矮格居中 → 正；高格滚动 → -scrollY）。
        val contentTop = if (panelOverlay.panelContentHeight > 0f) {
            panelOverlay.panelContentTop
        } else {
            0f
        }
        // 长图里首切片顶边 = 该页顶边 + top * 页高；让这个内容点对齐到屏幕的 contentTop。
        val offset = if (pageHeight > 0f) {
            (contentTop - top * pageHeight).toInt()
        } else {
            contentTop.toInt()
        }
        return PanelExitAnchor(page, top, contentTop, offset)
    }

    private fun restorePanelExitAnchor(anchor: PanelExitAnchor?) {
        if (anchor != null) {
            val page = anchor.page
            val position = adapter.items.indexOf(page)
            if (position != -1) {
                currentPage = page
                activity.onPageSelected(page)
                scrollAnimator?.cancel()
                recycler.stopScroll()
                layoutManager.scrollToPositionWithOffset(position, anchor.fallbackOffset)
                val applyAnchor = {
                    val pos = adapter.items.indexOf(page)
                    // Komiho (2027-01-02): 不校验 currentPage —— 跨页分镜退出后屏幕里同时露出下一页，
                    // RecyclerView 滚动回调会把 currentPage 更新成下一页，之前据此跳过对齐会导致
                    // 跨页分镜退出位置不准（同页分镜才偶尔未触发）。
                    if (pos != -1 && !panelModeActive) {
                        val height = exactBoundPageHeight(page)
                        val offset = if (height != null) {
                            (anchor.contentScreenTop - anchor.topFraction * height).toInt()
                        } else {
                            anchor.fallbackOffset
                        }
                        layoutManager.scrollToPositionWithOffset(pos, offset)
                    }
                }
                // 分镜模式期间 holder 被暂停/换图，布局完成后按实际页高再对齐当前分镜位置。
                recycler.post {
                    if (!panelModeActive) {
                        refreshVisibleHoldersAfterPanelMode()
                        // Komiho (2027-01-02): P4 —— 退出后延迟核对预算：先让 holder 协程消费掉
                        // 需要的 handoff（立即 enforce 可能抢在异步 setImage 前把 handoff 删掉，
                        // 导致退出瞬间被 defer 的页重跑 NPU）。
                        recycler.postDelayed({
                            if (!panelModeActive) {
                                enforceResultBudget()
                            }
                        }, 500L)
                        applyAnchor()
                        // Komiho (2027-01-02): holder 的重新渲染是协程异步落地改页高的 ——
                        // 原实现只在下一帧校正一次，异步 setImage 之后页高再变就永远不纠了。
                        // 改为短窗口内逐帧重对齐（页高稳定后 applyAnchor 成为幂等空转，窗口结束自停）。
                        val deadline = android.os.SystemClock.uptimeMillis() + 800L
                        val tick = object : Runnable {
                            override fun run() {
                                if (panelModeActive || recycler.scrollState == RecyclerView.SCROLL_STATE_DRAGGING) {
                                    return
                                }
                                applyAnchor()
                                if (android.os.SystemClock.uptimeMillis() < deadline) {
                                    recycler.postDelayed(this, 64L)
                                }
                            }
                        }
                        recycler.postDelayed(tick, 64L)
                    }
                }
            }
        } else {
            recycler.post {
                refreshVisibleHoldersAfterPanelMode()
                recycler.postDelayed({
                    if (!panelModeActive) {
                        enforceResultBudget()
                    }
                }, 500L)
            }
        }
    }

    private fun stopPanelMode(handOffEnhanced: Boolean = false) {
        panelModeActive = false
        panelExtending = false
        pendingPanelStep = 0
        panelPreloadRequestedChapter = null
        panelChapterBreaks.clear()
        panelTransitionPage = null
        activity.viewModel.setPanelModeActive(false)
        frame.interactEnabled = true
        recycler.suppressLayout(false)
        panelDetectJob?.cancel()
        panelDetectJob = null
        panelExtendJob?.cancel()
        panelExtendJob = null
        panelLoadJob?.cancel()
        panelLoadJob = null
        panelRefreshJob?.cancel()
        panelRefreshJob = null
        panelOverlay.hide()
        if (handOffEnhanced) collectVisibleHolderBitmapsForExit()
        closePanelBitmapCache(handOffEnhanced)
        // Komiho (2027-01-01): 基线测量 —— 退出分镜时的位图账本与进程内存快照。
        logPanelLedgerSnapshot("exit handOff=$handOffEnhanced")
        panels = emptyList()
        // Komiho (2027-01-01): P1#6 —— panelProfiles 不在退出时清空，留作下次进分镜的缓存
        // （失效条件见 startPanelMode 的页列表/裁边键）。
        currentPanelIndex = -1
    }

    private fun handlePanelOverlayTap(x: Float, y: Float) {
        if (!panelModeActive) return
        val w = panelOverlay.width.coerceAtLeast(1)
        val h = panelOverlay.height.coerceAtLeast(1)
        when (config.navigator.getAction(PointF(x / w, y / h))) {
            NavigationRegion.MENU -> activity.toggleMenu()
            NavigationRegion.NEXT, NavigationRegion.RIGHT -> stepPanelOrScroll(down = true)
            NavigationRegion.PREV, NavigationRegion.LEFT -> stepPanelOrScroll(down = false)
        }
    }

    /**
     * 分镜模式下的统一步进：长分镜先滚动一屏，滚到底/顶后再切下一格/上一格；
     * 过渡页没有可滚动内容，直接切分镜。点击导航区、音量键/方向键、自动翻页共用。
     */
    private fun stepPanelOrScroll(down: Boolean) {
        if (!scrollCurrentPanel(down = down)) {
            if (down) nextWebtoonPanel() else prevWebtoonPanel()
        }
    }

    private fun scrollCurrentPanel(down: Boolean): Boolean {
        val step = computeTapScrollDistance().coerceAtLeast(1)
        val style = config.webtoonPanelAnimationStyle
        val animated = style != 0 && !EinkMotion.isAnimationOff
        val duration = if (!animated) {
            0
        } else if (style == ReaderPreferences.WEBTOON_PANEL_ANIMATION_EASE_OUT) {
            computeEaseOutDuration(if (down) step else -step)
        } else {
            PANEL_TURN_DURATION_MS
        }
        return panelOverlay.scrollPage(
            down = down,
            stepPx = step.toFloat(),
            durationMs = duration,
            style = style,
        )
    }

    private fun nextWebtoonPanel() {
        if (!panelModeActive) return
        panelTransitionPage?.let { state ->
            panelTransitionPage = null
            showWebtoonPanel(state.afterIndex, allowChapterTransition = false)
            return
        }
        if (panelExtending) {
            pendingPanelStep = 1
            return
        }
        if (currentPanelIndex in 0 until panels.lastIndex) {
            showWebtoonPanel(currentPanelIndex + 1)
            return
        }
        if (panelRangeEnd < panelPages.lastIndex) extendPanelRange(forward = true, advance = true)
    }

    private fun prevWebtoonPanel() {
        if (!panelModeActive) return
        panelTransitionPage?.let { state ->
            panelTransitionPage = null
            showWebtoonPanel(state.beforeIndex, allowChapterTransition = false)
            return
        }
        if (panelExtending) {
            pendingPanelStep = -1
            return
        }
        if (currentPanelIndex > 0) {
            showWebtoonPanel(currentPanelIndex - 1)
            return
        }
        if (panelRangeStart > 0) extendPanelRange(forward = false, advance = true)
    }

    /**
     * 分镜范围边缘的分镜可能还没看到相邻页而被误判成独立的半页：
     * 在接近范围首尾时按预取深度对应的屏数提前扩展，保证翻到边界前已合并成完整分镜。
     */
    private fun maybePrefetchPanelRange() {
        if (!panelModeActive || panelExtending || panels.isEmpty()) return
        maybePreloadNextPanelChapter()
        val edgePanels = 1.coerceAtLeast(panels.size / 4)
        val forwardNeeded = panelRangeEnd < panelPages.lastIndex &&
            currentPanelIndex >= panels.lastIndex - edgePanels
        val backwardNeeded = panelRangeStart > 0 && currentPanelIndex <= edgePanels - 1
        when {
            forwardNeeded -> extendPanelRange(forward = true, advance = false)
            backwardNeeded -> extendPanelRange(forward = false, advance = false)
        }
    }

    private fun findPanelIndexContaining(panelList: List<WebtoonPanel>, oldSlice: WebtoonPanelSlice?): Int {
        if (oldSlice == null) return -1
        return panelList.indexOfFirst { panel ->
            panel.slices.any { slice ->
                slice.pageIndex == oldSlice.pageIndex && (
                    kotlin.math.abs(slice.top - oldSlice.top) < 0.002f ||
                        kotlin.math.abs(slice.bottom - oldSlice.bottom) < 0.002f
                    )
            }
        }
    }

    private fun extendPanelRange(forward: Boolean, advance: Boolean) {
        if (panelExtending || panelPages.isEmpty()) return
        val (newStart, newEnd) = extendPanelRangeByScreens(forward, panelPrefetchScreens())
        if (newStart == panelRangeStart && newEnd == panelRangeEnd) return
        val oldPanel = panels.getOrNull(currentPanelIndex)
        val oldFirst = oldPanel?.slices?.firstOrNull()
        val oldCurrentIndex = currentPanelIndex
        panelExtending = true
        panelExtendJob?.cancel()
        panelExtendJob = scope.launch {
            val selfJob = currentCoroutineContext()[Job]
            try {
                val cached = HashMap(panelProfiles)
                val loaded = withIOContext { loadPanelProfiles(newStart, newEnd, cached) }
                withUIContext {
                    if (!panelModeActive) return@withUIContext
                    panelProfiles.putAll(loaded)
                    panelRangeStart = newStart
                    panelRangeEnd = newEnd
                    panelProfiles.keys.removeAll { it < newStart || it > newEnd }
                    panels = WebtoonPanelDetector.detect(
                        panelProfiles.values.toList(),
                        chapterBreakBeforePages = panelChapterBreaks,
                    )
                    val matched = findPanelIndexContaining(panels, oldFirst)
                    val base = if (matched >= 0) {
                        matched
                    } else {
                        oldCurrentIndex.coerceIn(0, panels.lastIndex.coerceAtLeast(0))
                    }
                    val merged = matched >= 0 && oldPanel != null && panels[matched] != oldPanel
                    if (advance) {
                        if (merged) {
                            // 边界分镜跨页合并变长了：停留在完整的合并分镜上，而不是跳过它。
                            showWebtoonPanel(base)
                        } else {
                            val target = if (forward) base + 1 else base - 1
                            if (target in panels.indices) {
                                showWebtoonPanel(target)
                            } else if (base in panels.indices) {
                                currentPanelIndex = base
                            }
                        }
                    } else if (base in panels.indices) {
                        currentPanelIndex = base
                        if (merged) {
                            showWebtoonPanel(base)
                        }
                    }
                }
            } finally {
                withUIContext {
                    if (panelExtendJob === selfJob) panelExtendJob = null
                    panelExtending = false
                    if (!panelModeActive) {
                        pendingPanelStep = 0
                    } else {
                        val step = pendingPanelStep
                        pendingPanelStep = 0
                        when {
                            step > 0 -> nextWebtoonPanel()
                            step < 0 -> prevWebtoonPanel()
                            else -> maybePrefetchPanelRange()
                        }
                    }
                }
            }
        }
    }
    // endregion

    /**
     * Called from the RecyclerView listener when a [page] is marked as active. It notifies the
     * activity of the change and requests the preload of the next chapter if this is the last page.
     */
    private fun onPageSelected(page: ReaderPage, allowPreload: Boolean) {
        val pages = page.chapter.pages ?: return
        logcat { "onPageSelected: ${page.number}/${pages.size}" }
        activity.onPageSelected(page)
        // 普通条漫模式下把当前页的精简超分状态同步到状态栏。
        val position = adapter.items.indexOf(page)
        val holder = if (position >= 0) {
            recycler.findViewHolderForAdapterPosition(position) as? WebtoonPageHolder
        } else {
            null
        }
        if (holder != null) {
            holder.notifyEnhanceStatus()
        } else {
            recycler.post {
                if (!panelModeActive && currentPage === page) {
                    val currentPosition = adapter.items.indexOf(page)
                    val currentHolder = if (currentPosition >= 0) {
                        recycler.findViewHolderForAdapterPosition(currentPosition) as? WebtoonPageHolder
                    } else {
                        null
                    }
                    if (currentHolder != null) {
                        currentHolder.notifyEnhanceStatus()
                    } else {
                        activity.viewModel.setEnhanceStatus(null)
                    }
                }
            }
        }

        // Preload next chapter once we're within the last 5 pages of the current chapter
        val inPreloadRange = pages.size - page.number < 5
        if (inPreloadRange && allowPreload && page.chapter == adapter.currentChapter) {
            logcat { "Request preload next chapter because we're at page ${page.number} of ${pages.size}" }
            val nextItem = adapter.items.getOrNull(adapter.items.size - 1)
            val transitionChapter = (nextItem as? ChapterTransition.Next)?.to ?: (nextItem as?ReaderPage)?.chapter
            if (transitionChapter != null) {
                logcat { "Requesting to preload chapter ${transitionChapter.chapter.chapter_number}" }
                activity.requestPreloadChapter(transitionChapter)
            }
        }
    }

    /**
     * Called from the RecyclerView listener when a [transition] is marked as active. It request the
     * preload of the destination chapter of the transition.
     */
    private fun onTransitionSelected(transition: ChapterTransition) {
        logcat { "onTransitionSelected: $transition" }
        val toChapter = transition.to
        if (toChapter != null) {
            logcat { "Request preload destination chapter because we're on the transition" }
            activity.requestPreloadChapter(toChapter)
        }
    }

    /**
     * Tells this viewer to set the given [chapters] as active.
     */
    override fun setChapters(chapters: ViewerChapters) {
        val forceTransition = config.alwaysShowChapterTransition || currentPage is ChapterTransition
        adapter.setChapters(chapters, forceTransition)

        if (recycler.isGone) {
            logcat { "Recycler first layout" }
            val pages = chapters.currChapter.pages ?: return
            moveToPage(pages[min(chapters.currChapter.requestedPage, pages.lastIndex)])
            recycler.isVisible = true
        }
        if (panelModeActive) {
            appendLoadedNextPanelChapters(allowPrefetch = true)
            val page = currentPage as? ReaderPage
            if (page != null && activity.viewModel.chapterOpening.value) {
                activity.onPageLoaded(page)
            }
            return
        }
        if (readerPreferences.webtoonPanelReading.get() && !panelModeActive) {
            recycler.post {
                if (!panelModeActive && readerPreferences.webtoonPanelReading.get()) {
                    setPanelReadingEnabled(true)
                }
            }
        }
    }

    /**
     * Tells this viewer to move to the given [page].
     */
    override fun moveToPage(page: ReaderPage) {
        if (panelModeActive) {
            // 菜单里的上一话/下一话、进度跳转等最终都会走 moveToPage；
            // 分镜模式下此时要重新以目标页所在章节开启分镜会话，而不是继续停留在旧章节。
            val pages = page.chapter.pages
            if (pages != null && pages.isNotEmpty()) {
                val index = pages.indexOf(page).takeIf { it >= 0 } ?: 0
                stopPanelMode(handOffEnhanced = false)
                startPanelMode(pages, index, 0f)
            }
            return
        }
        val position = adapter.items.indexOf(page)
        if (position != -1) {
            layoutManager.scrollToPositionWithOffset(position, 0)
            if (layoutManager.findLastEndVisibleItemPosition() == -1) {
                onScrolled(pos = position)
            }
        } else {
            logcat { "Page $page not found in adapter" }
        }
    }

    fun onScrolled(pos: Int? = null) {
        if (panelModeActive) return
        val position = pos ?: layoutManager.findLastEndVisibleItemPosition()
        val item = adapter.items.getOrNull(position)
        val allowPreload = checkAllowPreload(item as? ReaderPage)
        if (item != null && currentPage != item) {
            currentPage = item
            when (item) {
                is ReaderPage -> onPageSelected(item, allowPreload)
                is ChapterTransition -> {
                    activity.viewModel.setEnhanceStatus(null)
                    onTransitionSelected(item)
                }
            }
        }
    }

    private var lastAnimatedValue: Int = 0

    /**
     * MihonSY: performs a tap-scroll of [totalDistance] pixels with a constant
     * (linear) speed over [durationMillis]. Each animation frame scrolls the
     * recycler by an equal delta, which is what makes the motion feel smooth
     * and uniform instead of chunky. A previously running animation is
     * cancelled first so rapid taps never fight each other.
     *
     * @param totalDistance signed scroll distance in pixels (negative = scroll up)
     * @param durationMillis animation duration; <= 0 means jump instantly
     * @param easeOut true = 翻页动画 v2：三次方减速曲线（起步快、尾段短）
     */
    private fun animateScrollBy(totalDistance: Int, durationMillis: Int, easeOut: Boolean = false) {
        // Cancel any running animation first so rapid taps never overlap.
        scrollAnimator?.cancel()
        if (durationMillis <= 0 || totalDistance == 0) {
            recycler.scrollBy(0, totalDistance)
            return
        }

        val animator = ValueAnimator.ofInt(0, totalDistance).apply {
            this.duration = durationMillis.toLong()
            interpolator = if (easeOut) EASE_OUT_CUBIC else LinearInterpolator()

            addUpdateListener {
                val animated = it.animatedValue as Int
                // Scroll by the difference since the last frame: v1（线性）得到恒定
                // 每帧位移；v2 由插值器给出五次方减速的每帧位移（先快后慢）。
                val delta = animated - lastAnimatedValue
                lastAnimatedValue = animated
                if (delta != 0) {
                    recycler.scrollBy(0, delta)
                }
            }

            doOnEnd {
                lastAnimatedValue = 0
                // Only clear the field if we're still the active animator; a
                // newer animation may have replaced us after cancel().
                if (scrollAnimator === this) {
                    scrollAnimator = null
                }
            }
        }
        lastAnimatedValue = 0
        scrollAnimator = animator
        animator.start()
    }

    /**
     * Komiho 翻页动画 v2：时长按滚动距离算——
     * duration = (|距离| / 可视高度 + 1) × 速度档位（50/100/150/200ms），封顶 2000ms。
     * 以默认 100ms 档为例：整屏（屏高 − 23dp peek）约 197ms、3/4 屏约 175ms、
     * 半屏约 150ms。距离越长越慢，档位越小越快。
     */
    private fun computeEaseOutDuration(totalDistance: Int): Int {
        val heightPx = if (recycler.height > 0) {
            recycler.height
        } else {
            activity.resources.displayMetrics.heightPixels
        }.coerceAtLeast(1)
        val screens = kotlin.math.abs(totalDistance).toFloat() / heightPx
        return ((screens + 1f) * config.pageTransitionsV2SpeedMs)
            .toLong()
            .coerceAtMost(EASE_OUT_DURATION_MAX_MS)
            .toInt()
    }

    /**
     * Komiho: 翻页前记录第一可见项位置及偏移，供双击缩放时回滚（见 doubleTapUndo）。
     */
    private fun markFlipForRollback() {
        val position = layoutManager.findFirstVisibleItemPosition()
        if (position < 0) return
        val offset = layoutManager.findViewByPosition(position)?.top ?: 0
        flipRollback = {
            recycler.stopScroll()
            layoutManager.scrollToPositionWithOffset(position, offset)
        }
        flipRollbackAt = SystemClock.uptimeMillis()
    }

    /**
     * Scrolls up by [scrollDistance].
     */
    private fun scrollUp() {
        // Komiho: v1（匀速，固定时长）/ v2（五次方减速，时长按距离算）互斥，v2 优先。
        // E-Ink 下 config.scrollAnimationEnabled 为 false → 直接走 scrollBy 瞬时滚动。
        val useV2 = config.usePageTransitionsV2
        if (config.scrollAnimationEnabled) {
            val duration = if (useV2) computeEaseOutDuration(-scrollDistance) else config.tapScrollDurationMillis
            animateScrollBy(-scrollDistance, duration, easeOut = useV2)
        } else {
            recycler.scrollBy(0, -scrollDistance)
        }
    }

    /**
     * Komiho: 自动翻页每拍推进一步。
     * 条漫分镜模式下忽略「平滑自动翻页」选项，始终按分镜阅读节奏推进：
     * 长分镜先向下滚动一屏，短分镜/到底后切换下一格，过渡页则直接进入下一话。
     */
    fun autoReadAdvance(interval: Duration) {
        if (panelModeActive) {
            stepPanelOrScroll(down = true)
            return
        }
        if (readerPreferences.smoothAutoScroll.get()) {
            linearScroll(interval)
        } else {
            scrollDown()
        }
    }

    /**
     * Scrolls one screen over a period of time
     */
    fun linearScroll(duration: Duration) {
        // Komiho: E-Ink 关动画 → 直接跳一屏，不跑 animateScrollBy（连续小步重绘会叠残影）。
        if (EinkMotion.isAnimationOff) {
            recycler.scrollBy(0, activity.resources.displayMetrics.heightPixels)
            return
        }
        animateScrollBy(
            activity.resources.displayMetrics.heightPixels,
            duration.inWholeMilliseconds.toInt(),
        )
    }

    /**
     * Scrolls down by [scrollDistance].
     */
    /* [EXH] private */
    fun scrollDown() {
        // SY -->
        if (!isContinuous && tapByPage) {
            val currentPage = currentPage
            if (currentPage is ReaderPage) {
                val position = adapter.items.indexOf(currentPage)
                val nextItem = adapter.items.getOrNull(position + 1)
                if (nextItem is ReaderPage) {
                    // v2 同样走平滑滚动（这条路径是整页对齐，曲线由系统 smooth scroll 决定）
                    if (config.scrollAnimationEnabled) {
                        recycler.smoothScrollToPosition(position + 1)
                    } else {
                        recycler.scrollToPosition(position + 1)
                    }
                    return
                }
            }
        }
        scrollDownBy()
    }

    private fun scrollDownBy() {
        // SY <--
        val useV2 = config.usePageTransitionsV2
        if (config.scrollAnimationEnabled) {
            val duration = if (useV2) computeEaseOutDuration(scrollDistance) else config.tapScrollDurationMillis
            animateScrollBy(scrollDistance, duration, easeOut = useV2)
        } else {
            recycler.scrollBy(0, scrollDistance)
        }
    }

    /**
     * Called from the containing activity when a key [event] is received. It should return true
     * if the event was handled, false otherwise.
     */
    override fun handleKeyEvent(event: KeyEvent): Boolean {
        val isUp = event.action == KeyEvent.ACTION_UP

        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) stepDown() else stepUp()
                }
            }
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) stepUp() else stepDown()
                }
            }
            KeyEvent.KEYCODE_MENU -> if (isUp) activity.toggleMenu()

            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_PAGE_UP,
            -> if (isUp) stepUp()

            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_PAGE_DOWN,
            -> if (isUp) stepDown()
            else -> return false
        }
        return true
    }

    /** 音量键/方向键：分镜模式驱动分镜，普通条漫仍滚底层 recycler。 */
    private fun stepDown() {
        if (panelModeActive) stepPanelOrScroll(down = true) else scrollDown()
    }

    private fun stepUp() {
        if (panelModeActive) stepPanelOrScroll(down = false) else scrollUp()
    }

    /**
     * Called from the containing activity when a generic motion [event] is received. It should
     * return true if the event was handled, false otherwise.
     */
    override fun handleGenericMotionEvent(event: MotionEvent): Boolean {
        return false
    }

    /**
     * Notifies adapter of changes around the current page to trigger a relayout in the recycler.
     * Used when an image configuration is changed.
     */
    private fun refreshAdapter() {
        // Komiho (2026-09-24): 只有「成像设置真的变了」才重建。config 里每个 `register()` 在订阅时
        // 都会**首发一次当前值**（`AndroidPreference.changes()` 的 `onStart { emit(…) }`），
        // `distinctUntilChanged` 在赋值之后、挡不住这第一次 —— viewer 刚建好时十几个 register 各发
        // 一次，全部打到这个回调上。而每次重建都会销毁所有可见 holder、让它们**重跑解码 + 增强**
        // （请求 memory/disk 双 DISABLED，没有缓存兜底），于是刚打开一本书就会把可见页渲染两遍。
        // 指纹把「首发噪音」与「用户真改了设置」区分开；指纹相同直接跳过。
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

        // 合并连续触发：一串真变更并成一次重建（理由同上，代价与上面一致）。
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(REFRESH_COALESCE_DELAY_MS)
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(KOMIHA_REBUILD_TAG, "rebuild adapter (coalesced)")
            rebuildAdapter()
        }
    }

    /** 真正重建适配器：销毁并重建所有可见 holder，按最新图像设置重解码。 */
    private fun rebuildAdapter() {
        // Komiho (2027-01-02): 成像设置变化后旧分镜交接结果不再适用（裁边/倍率可能已变），
        // 清掉引用；否则重绑 holder 时会显示旧设置下的分块/整页结果。
        synchronized(panelBitmapLock) {
            panelHandoffStrips.clear()
            panelHandoffBitmaps.clear()
            panelHandoffEnhancedPages.clear()
        }
        // 强制重建适配器（与 pager 的 pager.adapter = adapter 同款）：销毁并重建所有可见
        // WebtoonPageHolder，重新走加载链并按最新增强设置重解码，保证切换增强实时生效。
        // 重设 adapter 会清空滚动位置，故先记下首可见项与像素偏移，重建后再还原，避免跳页。
        val lm = layoutManager as? LinearLayoutManager
        val firstPos = lm?.findFirstVisibleItemPosition() ?: 0
        val firstView = if (firstPos >= 0) lm?.findViewByPosition(firstPos) else null
        val offset = firstView?.let { it.top - recycler.paddingTop } ?: 0
            recycler.adapter = adapter
        if (firstPos >= 0) {
            lm?.scrollToPositionWithOffset(firstPos, offset)
        }
    }

    override fun deferImagePropertyRefresh() = config.deferImagePropertyRefresh()

    override fun flushImagePropertyRefresh() = config.flushImagePropertyRefresh()
}

// Double the cache size to reduce rebinds/recycles incurred by the extra layout space on scroll direction changes
//
// Komiho (2026-11-07): 4 → 8。条漫的增强结果**只存在于各自的 holder view 里** ——
// ReaderPageImageView 的 Coil 请求是 memory/disk 双 DISABLED（刻意不留缓存），
// 所以一旦 view 被回收（recycle() 会清掉 renderedPage 等「已渲染」标记），滚回来重绑
// 就是一次完整解码 + AI 增强（单页 160–600ms，日志里表现为同页反复 QNN HTP）。
// 多留几屏的 view 就能让 setImage() 的 already-rendered 守卫直接命中，跳过重算；
// 代价是几个离屏页的位图内存（原先这些位图本来也没有第二份副本可复用）。
//
// Komiho (2027-01-02): 日志 143945 —— 固定 5（O 以下 4）。之前按滚动/停稳在 8↔2 间自动
// 切换，日志证明每次缩 2 都会丢掉刚算好的 230.9MB 分块页并在翻到时重算（18 页一章解 34 次）、
// 预取页被反复回收改绑。现恒定 5：5×230.9MB≈1.15GB + 在屏/预取 3~4 页(0.7~0.9GB) 落在
// 2GiB 预算内（PANEL_RESULT_BUDGET_BYTES），不再随滚动/停稳/预算改动 view cache。
internal val RECYCLER_VIEW_CACHE_SIZE = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) 5 else 4

// MihonSY: bottom peek margin (dp) left un-scrolled for the "full screen" tap-scroll
// preset, mirroring ComicScreen's set_menu_pagekey_offset default (23dp). A sliver of
// the next page stays visible so each tap feels like one full screen changed.
private const val TAP_SCROLL_PEEK_MARGIN_DP = 23f

/** Komiho 诊断：适配器重建日志（pager 侧同名 tag，便于一起 grep）。 */
private const val KOMIHA_REBUILD_TAG = "Waifu2xRebuild"

/** Komiho: 适配器重建的合并窗口 —— 把同一批 register 首发回调并成一次重建。 */
private const val REFRESH_COALESCE_DELAY_MS = 120L

// Komiho 翻页动画 v2 的曲线：三次方减速 (t-1)^3 + 1（等价于 1-(1-t)^3）。
// ComicScreen / RecyclerView 默认用的是五次方（(t-1)^5+1），但五次方在 50% 时间就
// 走完 97% 路程，后半程几乎看不见移动却在耗时间，主观很拖。三次方 50% 时间走完
// 87.5%，尾巴短得多，点起来更脆快，同时保留"快起慢停"的减速手感。
private val EASE_OUT_CUBIC = Interpolator { t ->
    val f = t - 1
    f * f * f + 1f
}

// v2 时长上限：无论距离多长都不超过 2000ms。
// 每屏基准时长由「翻页动画 v2 速度」设置项决定（50/100/150/200），默认 100。
private const val EASE_OUT_DURATION_MAX_MS = 2000L

// Komiho: 双击回滚窗口——GestureDetector 的双击判定窗口是 DOUBLE_TAP_TIMEOUT
// （300ms），双击的第二击按下必然落在此窗口内；取 350ms 留余量，超过即视为
// 陈旧快照丢弃（如间隔较久的后续双击，不再回滚第一次的翻页）。
private const val DOUBLE_TAP_ROLLBACK_WINDOW_MS = 350L

/** 条漫分镜按需加载相邻页的等待上限，避免网络/解码异常时永远停在“加载中”。 */
internal const val PANEL_PAGE_LOAD_TIMEOUT_MS = 15_000L
/** 分镜缺页导致无法绘制时的重试次数与间隔。 */
private const val PANEL_LOAD_MAX_RETRIES = 3
private const val PANEL_LOAD_RETRY_DELAY_MS = 400L

/** 分镜模式内复用的超分页缓存数：每页位图在超分后就地替换原图，只占一份内存。 */
internal const val PANEL_ENHANCED_CACHE_LIMIT = 3

// Komiho (2027-01-02): P3 拆分 —— PANEL_RESULT_BUDGET_BYTES / PANEL_EBC_MIN_BYTES 已移到
// WebtoonViewerLedger.kt（与字节账本/预算扩展函数同文件）。

/** 分镜模式内共享页位图缓存数：直接复用 holder 已解码位图，避免重复解码与重复占用。 */
internal const val PANEL_RAW_CACHE_LIMIT = 3

/** Komiho (2027-01-01): 进门收编上限（挂载优先），防 detached holder 位图把进场峰值拉爆。 */
internal const val PANEL_ADOPT_MAX_PAGES = 8

/**
 * Komiho (2027-01-02): 退出分镜 handoff 上限（块列表 / 整页位图各按此限）。日志 163002 ——
 * 原先与进门收编共用 8：反复进出分镜时 handoff 会跨会话累积到 7~8 页（1.6~1.85GB），叠上
 * view cache 5 页与新解码页把 retained 顶到 2.5GB。4 页 ≈0.92GB 足够覆盖退出瞬间当前格±
 * 邻格复用，超出页回翻时最多补算一次；进门收编仍用 8（那是 holder 已有位图，复用零解码）。
 */
internal const val PANEL_HANDOFF_MAX_PAGES = 4

/** Komiho (2027-01-01): 停稳补算在连点窗口内的重排间隔（ms，与 Pager 停稳补算同量级）。 */
private const val SETTLE_REENHANCE_DELAY_MS = 150L
/** 分镜模式向后预取超分的页数。 */
internal const val PANEL_ENHANCE_PREFETCH_PAGES = 3

/** Komiho (2027-01-02): 自动进入分镜等待页面就绪（首张 imgSet 落地）的上限与轮询间隔。 */
private const val PANEL_ENTER_WAIT_TIMEOUT_MS = 15_000L
private const val PANEL_ENTER_WAIT_DELAY_MS = 32L
/** 条漫分镜「平移 / 覆盖」切换动画时长，与页漫点击翻页一致。 */
private const val PANEL_TURN_DURATION_MS = 400
/** 跨页拼接缝处清理空白残边的通道阈值（浅色/深色背景都支持）。 */
internal const val PANEL_SEAM_WHITE_CHANNEL = 200
internal const val PANEL_SEAM_BLACK_CHANNEL = 55
/** 跨页拼接缝处空白行的像素占比阈值（必须几乎整行无墨迹，避免误裁气泡/线稿稀疏像素行）。 */
internal const val PANEL_SEAM_WHITE_RATIO = 0.999f
/** 跨页拼接缝每条边最多向内裁掉的预览图行数，防止误裁主体内容。 */
internal const val PANEL_SEAM_TRIM_MAX_PREVIEW_ROWS = 3
