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
import eu.kanade.tachiyomi.util.EnhanceTimings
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
    private val readerPreferences: ReaderPreferences by injectLazy()

    private val scope = MainScope()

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

    private val panelOverlay = WebtoonPanelOverlayView(activity)
    private var panelModeActive = false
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
    private val panelPages = ArrayList<ReaderPage>()
    private val panelChapterBreaks = HashSet<Int>()
    private var panelPreloadRequestedChapter: ReaderChapter? = null
    private var panelTransitionPage: PanelTransitionPageState? = null
    private var panelSessionId = 0L
    private val panelProfiles = HashMap<Int, WebtoonPanelDetector.PageProfile>()

    /** Komiho (2027-01-01): P1#6 profile 跨会话保留的条件键（页列表身份 + 裁边设置）。 */
    private var panelProfilesPageList: List<ReaderPage>? = null
    private var panelProfilesCropKey: String? = null
    private var panelRangeStart = 0
    private var panelRangeEnd = -1
    private var panels: List<WebtoonPanel> = emptyList()
    private var currentPanelIndex = -1
    private val panelBitmapLock = Any()
    private val panelRawCache = LinkedHashMap<Int, Bitmap>()
    private val panelEnhancedCache = LinkedHashMap<Int, Bitmap>()
    private var panelBitmapCacheOpen = false

    // Komiho (2027-01-02): P3 —— 分镜直接消费 chunk 页的块列表（收编自 holder 的 chunkedStrip），
    // 切片从块裁剪成 owned 小位图：分镜零 NPU、零 137MB 整页拼合。随 startPanelMode 清空。
    private val panelChunkCache =
        java.util.concurrent.ConcurrentHashMap<Int, eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks>()
    private val panelPendingPages = LinkedHashSet<Int>()
    private val panelWantedPages = HashSet<Int>()
    private var panelEnhanceInFlight = -1
    /** Komiho (2027-01-02): worker 世代号 —— 会话关闭/重开时递增，旧 worker 收尾后自行退出。 */
    private var panelWorkerGeneration = 0
    /** Komiho (2027-01-02): 分镜补算在途页（避免退出重进后新旧 worker 对同一页并发重复推理）。 */
    private val panelDecodingPages = HashSet<ReaderPage>()
    private var panelEnhanceJob: Job? = null
    private var panelEnhanceSignal: Channel<Unit>? = null
    private val panelHandoffBitmaps = HashMap<ReaderPage, Bitmap>()
    /** Komiho (2027-01-02): 分镜产出的块列表退出时交接给 holder（同 bitmap handoff 语义）。 */
    private val panelHandoffStrips =
        HashMap<ReaderPage, eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks>()
    /** Komiho (2027-01-01): handoff 位图是否「真增强过」的真值集合（P0#2，替代按偏好猜）。 */
    private val panelHandoffEnhancedPages = HashSet<ReaderPage>()
    /** 仍由 holder 持有的位图：共享给分镜显示，但回收时不能由分镜侧释放。 */
    private val holderSharedBitmaps = HashSet<Bitmap>()
    private val panelEnhanceStatusByPage = HashMap<Int, String>()
    @Volatile
    private var panelTransitionActive = false
    /** 退出分镜时记住的分镜标识与格内滚动，供再次进入时回到同一位置。 */
    private var lastPanelAnchor: PanelAnchorState? = null
    private var pendingPanelScrollY: Float? = null
    private var panelLoadRetries = 0
    private val panelDeferredRecycles = ArrayList<Bitmap>()

    /**
     * Configuration used by this viewer, like allow taps, or crop image borders.
     */
    val config = WebtoonConfig(scope)

    /** Komiho (2027-01-01): P1#4 增强结果缓存（跨 holder 重绑复用，免重解码+重增强）。 */
    val enhancedBitmapCache = WebtoonEnhancedBitmapCache()

    /** Komiho (2027-01-02): P4 —— holder 正常解码/增强结果落地后触发一次常驻结果预算核对。 */
    fun onHolderResultReady() {
        if (panelModeActive) return
        // Komiho (2027-01-02): post 到下一帧，避免在 holder 的 Coil onSuccess 回调栈内同步收缩/清
        // view cache 而把刚回调的这个 holder 回收掉（会丢失刚产出的分块结果并重算）。
        recycler.post {
            if (!panelModeActive) {
                if (chunkShrinkPending) requestChunkViewCacheShrink()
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
            if (!EnhanceTimings.hasInterrupted(page.index)) continue
            targets += holder
        }
        if (targets.isEmpty()) return
        // 给这次补算开放行窗口（与 Pager 停稳补算同口径），否则会被连点判定挡在门外。
        EnhanceBurst.openResumeWindow()
        for (holder in targets) {
            val page = holder.boundPage() ?: continue
            if (!EnhanceTimings.takeInterrupted(page.index)) continue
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
    private val adapter = WebtoonAdapter(this)

    /** Komiho (2027-01-02): P4 —— 当前离线 holder 缓存数（预算压力时可下调，防止整页分块列表滞留）。 */
    private var viewCacheSize = RECYCLER_VIEW_CACHE_SIZE

    /**
     * Komiho (2027-01-02): P4 调整（日志 123754）—— 分块页整页约 230.9MB，且条漫绝大多数时间在
     * 同一页内滚动，跨页回退基本只到相邻页；保留 8 个离屏 holder 会囤积 5~6 页（约 1.3GB）并顶穿
     * 1.5GB 预算，触发清零后回滚页全部重算。分块页只要压到 2 个 holder 即可覆盖同页/邻页回退，
     * 分块页也不再进 ebc（ebc 仅服务 20MB 级单图页）；普通页仍用默认 8。
     */
    private fun desiredViewCacheSize(): Int =
        if (hasChunkPageHolders()) CHUNK_VIEW_CACHE_SIZE else RECYCLER_VIEW_CACHE_SIZE

    private fun hasChunkPageHolders(): Boolean =
        adapter.pageHoldersSnapshot().any { it.isChunkDisplay() }

    /** 任意 holder（含在屏）是否还有在途解码 —— 章节切换/布局改绑期间不收缩 view cache。 */
    private fun hasAnyPendingDecode(): Boolean =
        adapter.pageHoldersSnapshot().any { it.isDecodePending() }

    /**
     * Komiho (2027-01-02): P4 调整二期（日志 133709）—— view cache 只在滚动停稳/分镜退出后收缩，
     * 且绝不在有离屏 in-flight 解码时收缩。此前在首张分块页 onImageLoaded 里立刻 8→2，把仍在下调
     * 的预取 holder（page10）从 detached cache 回收 → Coil 请求取消但 native 推理继续跑完 5.5s →
     * 分镜找不到 holder 又重算 1.5s。与 121022 同属「收缩取消在途解码」一类问题，统一收口到这里。
     */
    private var chunkShrinkPending = false

    /** 最近一次滚动的时刻（含无状态切换的程序化/点按滚动），停稳窗口内不收缩。 */
    private var lastScrollAtMs = 0L

    private val chunkShrinkRunnable = Runnable { requestChunkViewCacheShrink() }

    private fun expandViewCacheSizeForScroll() {
        if (panelModeActive) return
        if (viewCacheSize < RECYCLER_VIEW_CACHE_SIZE) applyViewCacheSize(RECYCLER_VIEW_CACHE_SIZE)
    }

    private fun scheduleChunkViewCacheShrinkIfNeeded() {
        if (panelModeActive) return
        // 手指拖动中不收缩（抬起后由 IDLE 回调接续）；也过滤首次 layout 的 (0,0) dispatch。
        if (recycler.scrollState == RecyclerView.SCROLL_STATE_DRAGGING) return
        if (viewCacheSize <= CHUNK_VIEW_CACHE_SIZE && !chunkShrinkPending) return
        recycler.removeCallbacks(chunkShrinkRunnable)
        recycler.postDelayed(chunkShrinkRunnable, CHUNK_VIEW_CACHE_SETTLE_DELAY_MS)
    }

    private fun requestChunkViewCacheShrink() {
        if (panelModeActive) return
        val target = desiredViewCacheSize()
        if (viewCacheSize <= target) {
            chunkShrinkPending = false
            return
        }
        val now = SystemClock.uptimeMillis()
        val scrollSettling = recycler.scrollState != RecyclerView.SCROLL_STATE_IDLE ||
            now - lastScrollAtMs < CHUNK_VIEW_CACHE_SETTLE_DELAY_MS
        if (scrollSettling || hasAnyPendingDecode()) {
            // 滚动未停稳 / 仍有在途解码时延后（onHolderResultReady / 下次滚动会重试），
            // 并轮询兜底防回调缺失。注意用「全部 holder」而不只是离屏：章节切换/高度变化时
            // 在屏解码中的 holder 可能被 RecyclerView 回收改绑（日志 135905 page2/3）。
            chunkShrinkPending = true
            recycler.removeCallbacks(chunkShrinkRunnable)
            recycler.postDelayed(chunkShrinkRunnable, CHUNK_VIEW_CACHE_RETRY_DELAY_MS)
            return
        }
        chunkShrinkPending = false
        applyViewCacheSize(target)
    }

    private fun applyViewCacheSize(size: Int) {
        val clamped = size.coerceIn(0, RECYCLER_VIEW_CACHE_SIZE)
        if (clamped == viewCacheSize) return
        val old = viewCacheSize
        viewCacheSize = clamped
        recycler.setItemViewCacheSize(clamped)
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "ResultBudget",
            "viewCacheSize $old->$clamped chunk=${hasChunkPageHolders()} " +
                "retained=${estimateRetainedResultBytes()}B budget=${PANEL_RESULT_BUDGET_BYTES}B",
        )
    }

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
                    // Komiho (2027-01-02): view cache 收缩与恢复配合滚动状态 —— 滚动中恢复到 8
                    // （恢复已验证的旧行为）避免章节切换/高度变化时活跃 holder 被回收改绑导致
                    // 重复解码；停稳且无在途解码后再由 requestChunkViewCacheShrink 收缩到目标档。
                    if (!panelModeActive) {
                        if (newState != RecyclerView.SCROLL_STATE_IDLE) {
                            expandViewCacheSizeForScroll()
                        }
                    }
                    // Komiho (2027-01-01): P1#7 —— 滚动停稳后补算被抢占的页（pager maybeReEnhance 的对等物）。
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        scheduleSettleReEnhance()
                        if (!panelModeActive) {
                            // 延后到本次回调/Layout 结束再裁剪 view cache，避免在 RecyclerView 回调内
                            // 同步 setItemViewCacheSize 触发重入；分块收缩同样走带在途解码守卫的入口。
                            recycler.post {
                                if (!panelModeActive) {
                                    requestChunkViewCacheShrink()
                                    enforceResultBudget()
                                }
                            }
                        }
                    }
                }

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    onScrolled()
                    if (dx != 0 || dy != 0) {
                        lastScrollAtMs = SystemClock.uptimeMillis()
                        if (viewCacheSize < RECYCLER_VIEW_CACHE_SIZE) {
                            recycler.post {
                                expandViewCacheSizeForScroll()
                                scheduleChunkViewCacheShrinkIfNeeded()
                            }
                        } else {
                            scheduleChunkViewCacheShrinkIfNeeded()
                        }
                    }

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
        recycler.removeCallbacks(chunkShrinkRunnable)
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

    private fun panelCropBorders(): Boolean =
        (config.imageCropBorders && isContinuous) || (config.continuousCropBorders && !isContinuous)

    private fun panelCropAggressive(): Boolean =
        config.imageCropBordersAggressive && panelCropBorders()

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

    private suspend fun loadPanelProfiles(
        from: Int,
        to: Int,
        cached: Map<Int, WebtoonPanelDetector.PageProfile>,
    ): Map<Int, WebtoonPanelDetector.PageProfile> {
        val result = HashMap<Int, WebtoonPanelDetector.PageProfile>()
        val crop = panelCropBorders()
        val aggressive = panelCropAggressive()
        for (index in from..to) {
            cached[index]?.let {
                result[index] = it
                continue
            }
            val page = panelPages.getOrNull(index) ?: continue
            // Komiho (2027-01-01): P1#6 解码复用 —— 分镜位图缓存里已有该页的软件位图
            // （原图槽/未超分的增强图）时，直接缩成 360 宽预览做检测，省掉 readBytes +
            // 预览解码。HARDWARE 位图读不了像素；位图本身已是 360 宽时 createScaledBitmap
            // 会返回同一对象（不能回收），这两种情况都回退原预览路径。
            val reusedPreview = synchronized(panelBitmapLock) {
                val cand = panelRawCache[index] ?: panelEnhancedCache[index]
                if (cand != null && !cand.isRecycled &&
                    cand.config != Bitmap.Config.HARDWARE &&
                    cand.width != WebtoonPanelDetector.PREVIEW_WIDTH
                ) {
                    runCatching { WebtoonPanelImageLoader.scalePreview(cand) }.getOrNull()
                } else {
                    null
                }
            }
            if (reusedPreview != null) {
                try {
                    result[index] = WebtoonPanelDetector.profileFromBitmap(index, reusedPreview)
                } finally {
                    runCatching { reusedPreview.recycle() }
                }
                continue
            }
            // 分镜检测固定从原图解小预览：不受 NPU/增强像素影响，保证跨页白行判定稳定。
            if (!ensurePageReady(page)) continue
            val preview = WebtoonPanelImageLoader.loadPreview(page, crop, aggressive) ?: continue
            try {
                result[index] = WebtoonPanelDetector.profileFromBitmap(index, preview)
            } finally {
                runCatching { preview.recycle() }
            }
        }
        return result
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

    private data class PanelTransitionPageState(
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

    private fun notifyPanelPageLoaded(panel: WebtoonPanel) {
        panelPages.getOrNull(panel.startPageIndex)?.let { activity.onPageLoaded(it) }
    }

    /**
     * 触发页面加载并等待现有状态流变为 Ready。
     * HttpPageLoader.loadPage() 是永不返回的挂起函数（靠状态流驱动），不能直接 await。
     */
    private suspend fun ensurePageReady(page: ReaderPage): Boolean {
        if (page.status == Page.State.Ready && page.stream != null) return true
        val loader = page.chapter.pageLoader ?: return false
        val loadJob = scope.launch(Dispatchers.IO) {
            runCatching { loader.loadPage(page) }
        }
        return try {
            val result = withTimeoutOrNull(PANEL_PAGE_LOAD_TIMEOUT_MS) {
                page.statusFlow.first { state ->
                    (state == Page.State.Ready && page.stream != null) || state is Page.State.Error
                }
            }
            result == Page.State.Ready && page.stream != null
        } finally {
            loadJob.cancel()
        }
    }

    private suspend fun loadPanelRenderSlices(
        panel: WebtoonPanel,
        cropBorders: Boolean,
        cropAggressive: Boolean,
        pageWidth: Int,
    ): List<WebtoonPanelRenderSlice> {
        val pages = panel.slices.map { it.pageIndex }.distinct()
        // 全分镜同档：全部超分才用超分图，否则统一原图，保证跨页拼接缝两侧画质一致。
        // Komiho (2027-01-02): chunk 页由 buildPanelRenderSlices 直接从块裁剪，不参与整页同档判定。
        val bitmapPages = pages.filter { !panelChunkCache.containsKey(it) }
        val useEnhanced = synchronized(panelBitmapLock) {
            panelBitmapCacheOpen && bitmapPages.all { panelEnhancedCache[it]?.isRecycled == false }
        }
        val bitmaps = HashMap<Int, Bitmap?>()
        for (slice in panel.slices) {
            if (slice.pageIndex in bitmaps) continue
            // Komiho (2027-01-02): P3 —— chunk 页由 buildPanelRenderSlices 直接从块裁剪，不解码。
            if (panelChunkCache.containsKey(slice.pageIndex)) continue
            val cached = synchronized(panelBitmapLock) {
                if (!panelBitmapCacheOpen) null
                else if (useEnhanced) {
                    panelEnhancedCache[slice.pageIndex]?.takeIf { !it.isRecycled }
                } else {
                    panelRawCache[slice.pageIndex]?.takeIf { !it.isRecycled }
                }
            }
            if (cached != null) {
                bitmaps[slice.pageIndex] = cached
                continue
            }
            // 缓存未命中才解全分辨率原图，超分交给后台队列逐页升级
            val page = panelPages.getOrNull(slice.pageIndex)
            if (page == null) {
                bitmaps[slice.pageIndex] = null
                continue
            }
            if (!ensurePageReady(page)) {
                bitmaps[slice.pageIndex] = null
                continue
            }
            val raw = WebtoonPanelImageLoader.loadDisplayPage(page, cropBorders, cropAggressive, pageWidth)
            bitmaps[slice.pageIndex] = raw?.let { storePanelBitmap(panelRawCache, slice.pageIndex, it) }
        }
        currentCoroutineContext().ensureActive()
        return buildPanelRenderSlices(panel, bitmaps)
    }

    private fun buildPanelRenderSlices(
        panel: WebtoonPanel,
        bitmaps: Map<Int, Bitmap?>,
    ): List<WebtoonPanelRenderSlice> {
        val result = ArrayList<WebtoonPanelRenderSlice>()
        var renderedSlices = 0
        val lastIndex = panel.slices.lastIndex
        for ((index, slice) in panel.slices.withIndex()) {
            // Komiho (2027-01-02): P3 —— 块页直接引用 HARDWARE 块本身作为渲染切片（不拷贝、
            // 不拼合、零额外位图分配）：整页高的超大切片在 2x 宽度下会生成上百 MB 的 ARGB 位图，
            // 硬件画布直接拒绝绘制（Canvas: trying to draw too large bitmap），且拷贝本身也卡顿。
            val chunkStrip = panelChunkCache[slice.pageIndex]
            if (chunkStrip != null) {
                val chunks = chunkStrip.chunks
                val rows2x = chunkStrip.chunkRows2x
                val totalH = chunkStrip.totalRows2x
                val fullW = chunks.firstOrNull()?.width ?: 0
                if (fullW > 0 && totalH > 0) {
                    val l = (slice.left * fullW).toInt().coerceIn(0, fullW - 1)
                    val r = (slice.right * fullW).toInt().coerceIn(l + 1, fullW)
                    var t = (slice.top * totalH).toInt().coerceIn(0, totalH - 1)
                    var b = (slice.bottom * totalH).toInt().coerceIn(t + 1, totalH)
                    // Komiho (2027-01-02): 跨页拼缝裁行 —— 块是 HARDWARE 读不了像素，按检测
                    // 阶段预览行标记（profile.blankRows）沿缝向内裁近白行（与 isSeamBlankRow
                    // 的 HARDWARE 回退同口径，坐标按 2x 页高 totalH 映射）。
                    if (lastIndex > 0) {
                        val profile = panelProfiles[slice.pageIndex]
                        if (profile != null && profile.height > 0 && profile.blankRows.isNotEmpty()) {
                            val maxTrim = ((fullW * PANEL_SEAM_TRIM_MAX_PREVIEW_ROWS) /
                                WebtoonPanelDetector.PREVIEW_WIDTH).toInt().coerceAtLeast(1)
                            val isBlankAt = { y: Int ->
                                val py = ((y.toLong() * profile.height) / totalH).toInt()
                                    .coerceIn(0, profile.blankRows.size - 1)
                                profile.blankRows[py]
                            }
                            if (index > 0) {
                                var trimmed = 0
                                while (t < b - 1 && trimmed < maxTrim && isBlankAt(t)) {
                                    t++
                                    trimmed++
                                }
                            }
                            if (index < lastIndex) {
                                var trimmed = 0
                                while (b > t + 1 && trimmed < maxTrim && isBlankAt(b - 1)) {
                                    b--
                                    trimmed++
                                }
                            }
                        }
                    }
                    // 按块拆成相邻渲染切片：overlay 逐片按 srcRect 宽度缩放并纵向累加，等价于
                    // 一条连续的分镜切片，但每片都直接引用 46MB 级的 HARDWARE 块，零拷贝。
                    var emitted = false
                    var cTop = 0
                    for (ci in chunks.indices) {
                        val c = chunks[ci]
                        val cr = rows2x.getOrElse(ci) { c.height }
                        val cEnd = cTop + cr
                        val segS = maxOf(t, cTop)
                        val segE = minOf(b, cEnd)
                        if (segE > segS && !c.isRecycled) {
                            result += WebtoonPanelRenderSlice(
                                bitmap = c,
                                src = android.graphics.RectF(
                                    l.toFloat(),
                                    (segS - cTop).toFloat(),
                                    r.toFloat(),
                                    (segE - cTop).toFloat(),
                                ),
                                owned = false,
                            )
                            emitted = true
                        }
                        cTop = cEnd
                    }
                    if (emitted) renderedSlices++
                }
                continue
            }
            val bitmap = bitmaps[slice.pageIndex] ?: continue
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) continue
            val left = (slice.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val right = (slice.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
            var top = (slice.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            var bottom = (slice.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
            if (lastIndex > 0) {
                // 跨页拼接缝：检测用的是缩略图，边界可能残留半行到几行白边/浅灰页面边，
                // 在整页位图上沿缝向内裁掉这些近白行，避免原图或超分下出现明显拼缝。
                val maxTrim = ((bitmap.width * PANEL_SEAM_TRIM_MAX_PREVIEW_ROWS) /
                    WebtoonPanelDetector.PREVIEW_WIDTH).toInt().coerceAtLeast(1)
                val pixels = IntArray(bitmap.width)
                // Komiho (2027-01-01): HARDWARE 位图读不了像素 —— 用检测阶段预览行标记回退（P1#6）。
                val profile = panelProfiles[slice.pageIndex]
                if (index > 0) {
                    var trimmed = 0
                    while (top < bottom - 1 && trimmed < maxTrim &&
                        isSeamBlankRow(bitmap, profile, top, left, right, pixels)
                    ) {
                        top++
                        trimmed++
                    }
                }
                if (index < lastIndex) {
                    var trimmed = 0
                    while (bottom > top + 1 && trimmed < maxTrim &&
                        isSeamBlankRow(bitmap, profile, bottom - 1, left, right, pixels)
                    ) {
                        bottom--
                        trimmed++
                    }
                }
            }
            val src = android.graphics.RectF(
                left.toFloat(),
                top.toFloat(),
                right.toFloat(),
                bottom.toFloat(),
            )
            if (src.width() > 0f && src.height() > 0f) {
                result += WebtoonPanelRenderSlice(
                    bitmap = bitmap,
                    src = src,
                    owned = false,
                )
                renderedSlices++
            }
        }
        // 跨页分镜必须所有切片齐全才能显示，缺页时宁可等齐也不要只显示其中一页的残片。
        if (renderedSlices != panel.slices.size) return emptyList()
        return result
    }

    /**
     * Komiho (2027-01-01): 缝裁行判定（P1#6 缝裁软件化）：
     *  - 软件位图：保持原像素精判 [isSeamWhiteRow]；
     *  - HARDWARE 位图（超分增强产物）：读不了像素，旧实现 [isSeamWhiteRow] 直接返回 false
     *    导致超分页拼缝白边静默保留。改用检测阶段的预览行空白标记（[PageProfile.blankRows]），
     *    把整页行 y 按比例映射到预览行（y*profile.height/bitmap.height）。
     */
    private fun isSeamBlankRow(
        bitmap: Bitmap,
        profile: WebtoonPanelDetector.PageProfile?,
        y: Int,
        left: Int,
        right: Int,
        pixels: IntArray,
    ): Boolean {
        if (bitmap.config != Bitmap.Config.HARDWARE) {
            return isSeamWhiteRow(bitmap, y, left, right, pixels)
        }
        if (profile == null || profile.height <= 0 || profile.blankRows.isEmpty()) return false
        if (bitmap.height <= 0) return false
        val py = ((y.toLong() * profile.height) / bitmap.height).toInt()
            .coerceIn(0, profile.blankRows.size - 1)
        return profile.blankRows[py]
    }

    private fun isSeamWhiteRow(
        bitmap: Bitmap,
        y: Int,
        left: Int,
        right: Int,
        pixels: IntArray,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            return false
        }
        val width = right - left
        if (width <= 0 || y < 0 || y >= bitmap.height) return false
        bitmap.getPixels(pixels, 0, width, left, y, width, 1)
        var blank = 0
        for (i in 0 until width) {
            val pixel = pixels[i]
            val a = (pixel ushr 24) and 0xFF
            if (a < 128) {
                blank++
                continue
            }
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val isWhite = r >= PANEL_SEAM_WHITE_CHANNEL &&
                g >= PANEL_SEAM_WHITE_CHANNEL &&
                b >= PANEL_SEAM_WHITE_CHANNEL
            val isBlack = r <= PANEL_SEAM_BLACK_CHANNEL &&
                g <= PANEL_SEAM_BLACK_CHANNEL &&
                b <= PANEL_SEAM_BLACK_CHANNEL
            if (isWhite || isBlack) {
                blank++
            }
        }
        return blank.toFloat() / width >= PANEL_SEAM_WHITE_RATIO
    }

    private fun buildPanelRenderFromCache(panel: WebtoonPanel): List<WebtoonPanelRenderSlice>? {
        val pages = panel.slices.map { it.pageIndex }.distinct()
        if (pages.isEmpty()) return null
        // Komiho (2027-01-02): 含块页的分镜切片要拷贝 HARDWARE 块，不能留在主线程同步做 ——
        // 交给 loadPanelRenderSlices 在 IO 线程构建（切格/刷新走异步分支）。
        if (pages.any { panelChunkCache.containsKey(it) }) return null
        val bitmaps = HashMap<Int, Bitmap?>()
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return null
            val crossPage = panel.slices.size > 1
            val allEnhanced = pages.all { panelEnhancedCache[it]?.isRecycled == false }
            // 跨页拼接分镜必须整组同档（全原图或全超分），避免页缝两侧画质不一致；
            // 单页分镜则逐页优先用超分图，部分页超分也能立即显示。
            val useEnhanced = !crossPage || allEnhanced
            for (pageIndex in pages) {
                val bitmap = if (useEnhanced) {
                    panelEnhancedCache[pageIndex]?.takeIf { !it.isRecycled }
                        ?: if (crossPage) null else panelRawCache[pageIndex]?.takeIf { !it.isRecycled }
                } else {
                    panelRawCache[pageIndex]?.takeIf { !it.isRecycled }
                }
                if (bitmap != null) bitmaps[pageIndex] = bitmap
            }
        }
        if (pages.any { it !in bitmaps }) return null
        return buildPanelRenderSlices(panel, bitmaps).takeIf { it.isNotEmpty() }
    }

    private fun shouldUseCoilEnhance(page: ReaderPage, cropAggressive: Boolean): Boolean {
        val einkGrayOn = Injekt.get<UiPreferences>().isEinkGrayscaleActive
        val gammaNeedsDecode = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            readerPreferences.gammaValueOrNull() != null
        val enhanced = readerPreferences.enhancementMode.get() != 0 && !page.skipEnhance
        return enhanced || einkGrayOn || cropAggressive || gammaNeedsDecode
    }

    /**
     * 分镜专用增强解码：与 holder 走同一条 Coil 增强链（同样带 chunkStripSlot），
     * 超长页产出块列表（不拼合 36MP 整页），普通页产出整页增强图。
     */
    private data class PanelEnhancedDecode(
        val bitmap: Bitmap?,
        val chunks: eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks?,
        val enhanced: Boolean,
        val skipped: Boolean,
        val aborted: Boolean,
    )

    private suspend fun decodePanelEnhancedPage(
        page: ReaderPage,
        pageIndex: Int,
        cropBorders: Boolean,
        cropAggressive: Boolean,
        profiles: Map<Int, WebtoonPanelDetector.PageProfile>,
        pageWidth: Int,
    ): PanelEnhancedDecode? {
        val enhanced = readerPreferences.enhancementMode.get() != 0 && !page.skipEnhance
        val source = runCatching {
            val streamFn = page.stream ?: return@runCatching null
            streamFn().use { Buffer().readFrom(it) }
        }.getOrNull() ?: return null
        if (!isStandardImageStream(source)) return null
        val height = panelPageDisplayHeightPx(pageIndex, pageWidth, profiles)
        // Komiho (2027-01-02): 分镜解码同样走分块槽 —— 超长页直接产出块列表，
        // 避免非分块路径的 36MP 收口与 2121x16971（144MB）整页拼合。
        val chunkSlot = ChunkStripSlot()
        // Komiho (2027-01-02): P1#6-⑤ 三路解码合一 —— 请求参数与 holder 的 Coil 分支
        // 统一由 webtoonDecodeRequestBuilder 构建（同一条增强解码链，消除参数漂移）。
        val request = eu.kanade.tachiyomi.data.coil.webtoonDecodeRequestBuilder(
            activity,
            eu.kanade.tachiyomi.data.coil.WebtoonDecodeRequestParams(
                source = source,
                pageIndex = pageIndex,
                enhanced = enhanced,
                originalSizeDisplay = config.originalSize,
                cropBorders = cropBorders,
                cropBordersAggressive = cropAggressive,
                // Komiho (2027-01-01): 诊断标记 —— 日志 from=panel#N，与 holder 来源区分开。
                panelDecode = true,
                size = coil3.size.Size(pageWidth, height),
                // 与 holder 同口径：原始尺寸显示模式不分块（退出交接给 holder 时显示模式一致）。
                chunkSlot = if (config.originalSize) null else chunkSlot,
            ),
        ).build()
        val result = runCatching { activity.imageLoader.execute(request) }.getOrNull()
        val chunks = chunkSlot.chunks?.takeIf { it.chunks.isNotEmpty() }
        chunkSlot.chunks = null
        val bitmap = if (chunks == null) {
            ((result as? SuccessResult)?.image as? BitmapImage)?.bitmap
                ?.takeIf { !it.isRecycled } ?: return null
        } else {
            null
        }
        // Komiho (2027-01-02): P1#6-⑤ —— skip/计时/打断三态统一从
        // consumeWebtoonDecodeOutcome 消费（与 holder 的 Coil 分支同源）。
        val outcome = eu.kanade.tachiyomi.data.coil.consumeWebtoonDecodeOutcome(pageIndex)
        return PanelEnhancedDecode(bitmap, chunks, outcome.enhanced, outcome.skipped, outcome.aborted)
    }

    private fun panelEnhanceStatusEnabled(): Boolean =
        readerPreferences.enhancementMode.get() != 0

    private fun panelEnhanceStatusText(decoded: PanelEnhancedDecode): String {
        val success = decoded.enhanced && !decoded.skipped && !decoded.aborted
        return if (success) "OK" else "SKIP"
    }

    internal fun panelEnhanceStatusForPage(pageIndex: Int): String =
        panelEnhanceStatusByPage[pageIndex] ?: "OK"

    private fun updatePanelEnhanceStatus(panel: WebtoonPanel) {
        val status = if (panelEnhanceStatusEnabled()) {
            val pages = panel.slices.map { it.pageIndex }.distinct()
            val displayedEnhanced = synchronized(panelBitmapLock) {
                panelBitmapCacheOpen &&
                    pages.isNotEmpty() &&
                    // Komiho (2027-01-02): P3 —— chunk 页的块列表已是增强终态，同样算 enhanced。
                    pages.all { panelEnhancedCache.containsKey(it) || panelChunkCache.containsKey(it) }
            }
            if (!displayedEnhanced) {
                // 超分尚未完成的原图占位阶段
                "SKIP"
            } else {
                pages.firstNotNullOfOrNull { panelEnhanceStatusByPage[it] } ?: "OK"
            }
        } else {
            null
        }
        activity.viewModel.setEnhanceStatus(status)
    }

    private fun panelPageWidthPx(): Int {
        val margin = Resources.getSystem().displayMetrics.widthPixels * (config.sidePadding / 100f)
        val recyclerWidth = if (recycler.width > 0) {
            recycler.width
        } else {
            activity.resources.displayMetrics.widthPixels
        }
        return (recyclerWidth - 2f * margin).toInt().coerceAtLeast(1)
    }

    private fun panelPageDisplayHeightPx(
        pageIndex: Int,
        width: Int,
        profiles: Map<Int, WebtoonPanelDetector.PageProfile>,
    ): Int {
        val profile = profiles[pageIndex]
        if (profile != null && profile.height > 0) {
            return (width.toLong() * profile.height / WebtoonPanelDetector.PREVIEW_WIDTH)
                .toInt()
                .coerceAtLeast(1)
        }
        return activity.resources.displayMetrics.heightPixels.coerceAtLeast(1)
    }

    private fun schedulePanelEnhancements(panelIndex: Int) {
        if (!panelModeActive) return
        val panel = panels.getOrNull(panelIndex) ?: return
        val desired = ArrayList<Int>()
        val seen = HashSet<Int>()
        fun addPanelPages(target: WebtoonPanel) {
            for (slice in target.slices) {
                if (seen.add(slice.pageIndex)) desired += slice.pageIndex
            }
        }
        addPanelPages(panel)
        var extraPages = 0
        var nextIndex = panelIndex + 1
        while (nextIndex < panels.size && extraPages < PANEL_ENHANCE_PREFETCH_PAGES) {
            val before = seen.size
            addPanelPages(panels[nextIndex])
            extraPages += seen.size - before
            nextIndex++
        }
        val aggressive = panelCropAggressive()
        val candidates = desired.filter { pageIndex ->
            val page = panelPages.getOrNull(pageIndex)
            page != null && shouldUseCoilEnhance(page, aggressive)
        }
        var shouldSignal = false
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return
            panelWantedPages.clear()
            panelWantedPages.addAll(desired)
            panelPendingPages.clear()
            for (pageIndex in candidates) {
                if (pageIndex == panelEnhanceInFlight) continue
                if (panelEnhancedCache.containsKey(pageIndex)) continue
                panelPendingPages.add(pageIndex)
            }
            shouldSignal = panelPendingPages.isNotEmpty()
        }
        if (shouldSignal) {
            panelEnhanceSignal?.trySend(Unit)
        }
    }

    private suspend fun runPanelEnhanceWorker(signal: Channel<Unit>, generation: Int) {
        while (panelModeActive && generation == panelWorkerGeneration) {
            val pageIndex = synchronized(panelBitmapLock) {
                var found = -1
                while (panelPendingPages.isNotEmpty()) {
                    val candidate = panelPendingPages.first()
                    panelPendingPages.remove(candidate)
                    if (
                        panelBitmapCacheOpen &&
                        candidate in panelWantedPages &&
                        panelEnhancedCache[candidate] == null &&
                        panelEnhanceInFlight != candidate
                    ) {
                        panelEnhanceInFlight = candidate
                        found = candidate
                        break
                    }
                }
                found
            }
            if (pageIndex < 0) {
                try {
                    signal.receive()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    break
                }
                continue
            }
            if (generation != panelWorkerGeneration) break
            try {
                enhancePanelPage(pageIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e)
            } finally {
                synchronized(panelBitmapLock) {
                    if (panelEnhanceInFlight == pageIndex) panelEnhanceInFlight = -1
                }
            }
        }
    }

    /**
     * Komiho (2027-01-02): 分镜按需补算 —— 优先复用已有增强结果（块缓存 / holder 终态 / ebc），
     * holder 正在解码的页等其完成回调收编；确实没有增强结果且无在途 holder 的页，
     * 才用普通 Coil 增强链补算一次（单页单飞，不重复跑 NPU）。
     */
    private suspend fun enhancePanelPage(pageIndex: Int) {
        if (!panelModeActive) return
        if (panelChunkCache.containsKey(pageIndex)) return
        if (synchronized(panelBitmapLock) { panelEnhancedCache[pageIndex]?.isRecycled == false }) return
        val page = panelPages.getOrNull(pageIndex) ?: return
        // 0) 上一会话/收尾 worker 落下的 handoff 结果先收编：退出重进后旧 worker 才完成补算时，
        //    新会话 worker 之前只看 panel 缓存，会忽略 handoff 并把同一页再推理一遍。
        if (adoptPanelHandoffForPage(pageIndex, page)) {
            refreshCurrentPanelAfterEnhance(pageIndex)
            return
        }
        // 1) holder 已有终态就收编；在途解码等回调，不另起推理。
        //    只收编到原图占位不算完成 —— 继续走补算，不能让原图占位把该页卡在未增强状态。
        holderForPage(page)?.let { holder ->
            val adopted = adoptHolderResultForPanel(pageIndex, holder)
            if (adopted && hasEnhancedPanelResult(pageIndex)) {
                refreshCurrentPanelAfterEnhance(pageIndex)
                return
            }
            if (holder.isDecodePending()) return
        }
        // 2) ebc 命中直接收编，避免 holder 回收后再跑一遍 NPU。
        if (adoptEnhancedBitmapCacheForPanel(pageIndex, page)) {
            refreshCurrentPanelAfterEnhance(pageIndex)
            return
        }
        val cropBorders = panelCropBorders()
        val cropAggressive = panelCropAggressive()
        if (!shouldUseCoilEnhance(page, cropAggressive)) return
        val pageWidth = panelPageWidthPx()
        val profiles = HashMap(panelProfiles)
        if (!ensurePageReady(page)) return
        if (!panelModeActive) return
        // ensurePageReady 期间 holder/缓存可能已有结果（或新起在途解码），二次确认后再补算。
        if (panelChunkCache.containsKey(pageIndex)) return
        if (synchronized(panelBitmapLock) { panelEnhancedCache[pageIndex]?.isRecycled == false }) return
        holderForPage(page)?.let { holder ->
            val adopted = adoptHolderResultForPanel(pageIndex, holder)
            if (adopted && hasEnhancedPanelResult(pageIndex)) {
                refreshCurrentPanelAfterEnhance(pageIndex)
                return
            }
            if (holder.isDecodePending()) return
        }
        var decoded: PanelEnhancedDecode? = null
        if (!panelDecodingPages.add(page)) return
        try {
            decoded = withIOContext {
                decodePanelEnhancedPage(page, pageIndex, cropBorders, cropAggressive, profiles, pageWidth)
            }
        } finally {
            panelDecodingPages.remove(page)
        }
        val result = decoded
        if (result == null) {
            // 补算失败/无结果：被 defer 的 holder 立刻放行，走它自己的常规 Coil 路径。
            adapter.pageHoldersSnapshot().filter { it.boundPage() === page }
                .forEach { it.refreshAfterPanelMode(force = true) }
            return
        }
        // decode 期间分镜可能已退出/重进/翻页：按页对象重新定位当前 panelPages 下标，
        // 不再需要（分镜已关或该页不在预取窗口）时转入 handoff，别把刚算完的推理结果丢掉。
        // 注意不能只看「!panelModeActive」——重进后该页可能不在新会话预取窗口里，
        // 而退出瞬间被 defer 的 holder 还在等结果，必须一律走 handoff + 唤醒。
        val currentIndex = panelPages.indexOf(page)
        if (result.chunks != null) {
            // Komiho (2027-01-02): 超长页分镜补算产出的是块列表（走分块槽，无整页拼合）。
            // 分块页不进 ebc（日志 123754：1GiB 只装 ~4 页、命中恒 0）；结果只进 panelChunkCache/
            // handoff，退出分镜后由分块页专用 view cache（2 个离屏 holder）覆盖邻页回退。
            val stillNeeded = currentIndex >= 0 && synchronized(panelBitmapLock) {
                panelBitmapCacheOpen && currentIndex in panelWantedPages
            }
            var handled = false
            if (stillNeeded) {
                var storedStrip: eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks? = null
                synchronized(panelBitmapLock) {
                    if (panelBitmapCacheOpen) {
                        if (panelChunkCache.size > 16) panelChunkCache.clear()
                        panelChunkCache[currentIndex] = result.chunks
                        storedStrip = result.chunks
                    }
                }
                if (storedStrip != null) {
                    if (panelEnhanceStatusEnabled()) {
                        panelEnhanceStatusByPage[currentIndex] = panelEnhanceStatusText(result)
                    }
                    refreshCurrentPanelAfterEnhance(currentIndex)
                    notifyHoldersOfPanelResult(page)
                    handled = true
                }
            }
            if (!handled) {
                salvagePanelDecodeResult(page, result)
            }
            return
        }
        val bitmap = result.bitmap ?: return
        var stored: Bitmap? = null
        try {
            val stillNeeded = currentIndex >= 0 && synchronized(panelBitmapLock) {
                panelBitmapCacheOpen && currentIndex in panelWantedPages
            }
            var handled = false
            if (stillNeeded && panelModeActive) {
                stored = storePanelBitmap(panelEnhancedCache, currentIndex, bitmap)
                if (stored != null) {
                    if (panelEnhanceStatusEnabled()) {
                        panelEnhanceStatusByPage[currentIndex] = panelEnhanceStatusText(result)
                    }
                    // Komiho (2027-01-02): P1#6-⑤ —— 分镜补算单图结果同样写 ebc
                    // （此前只进 panelEnhancedCache，滚出重进会重跑 NPU）。
                    // 口径与 holder onDecodeCompleted 一致：enhanced 且非 aborted 才写
                    //（skipped 是确定性终态，也缓存原图；aborted/失败不写）。
                    if (result.enhanced && !result.aborted) {
                        val (bucketW, bucketH) = panelCacheBucket()
                        enhancedBitmapCache.put(
                            page,
                            bucketW,
                            bucketH,
                            readerPreferences.enhancementCacheKey(),
                            bitmap,
                        )
                    }
                    val keep = synchronized(panelBitmapLock) { panelWantedPages.toSet() }
                    trimPanelBitmapCache(panelEnhancedCache, PANEL_ENHANCED_CACHE_LIMIT, keep)
                    evictRawForEnhancedPages()
                    refreshCurrentPanelAfterEnhance(currentIndex)
                    notifyHoldersOfPanelResult(page)
                    handled = true
                }
            }
            if (!handled) {
                salvagePanelDecodeResult(page, result)
                // handoff 已接管或丢弃该位图，finally 不再回收。
                stored = bitmap
            }
        } finally {
            if (stored == null && !bitmap.isRecycled) {
                runCatching { bitmap.recycle() }
            }
        }
    }

    /** 统一入口：限制 handoff 块列表上限，避免退出后把大量 200MB 级块列表长期挂在 map 里。 */
    private fun putPanelHandoffStrip(page: ReaderPage, strip: eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks) {
        if (!panelHandoffStrips.containsKey(page) && panelHandoffStrips.size >= PANEL_ADOPT_MAX_PAGES) {
            panelHandoffStrips.keys.firstOrNull()?.let { panelHandoffStrips.remove(it) }
        }
        panelHandoffStrips[page] = strip
    }

    /**
     * Komiho (2027-01-02): 分镜补算完成时若已退出分镜，把结果转入 handoff（块列表/整页位图），
     * holder 绑定该页或下次进分镜可直接复用，避免退出/重进把同一页再推理一遍。
     */
    private fun salvagePanelDecodeResult(page: ReaderPage, decoded: PanelEnhancedDecode) {
        val chunks = decoded.chunks
        if (chunks != null) {
            // 分块页不进 ebc（见 enhancePanelPage 注释），只走 handoff 交给 holder/分镜复用。
            putPanelHandoffStrip(page, chunks)
        } else {
            val bitmap = decoded.bitmap
            if (bitmap != null && !bitmap.isRecycled) {
                var handedOff = false
                synchronized(panelBitmapLock) {
                    if (panelHandoffBitmaps.size < PANEL_ADOPT_MAX_PAGES) {
                        panelHandoffBitmaps.remove(page)?.let { old ->
                            if (old !== bitmap) releasePanelBitmap(old)
                        }
                        panelHandoffBitmaps[page] = bitmap
                        if (decoded.enhanced) panelHandoffEnhancedPages += page
                        else panelHandoffEnhancedPages -= page
                        handedOff = true
                    }
                }
                if (handedOff && decoded.enhanced && !decoded.aborted) {
                    // Komiho (2027-01-02): P1#6-⑤ —— 交接出去且未被回收的单图也写 ebc
                    //（handoff bitmap 可能被 holder 回收，ebc 命中可复用）。
                    val (bucketW, bucketH) = panelCacheBucket()
                    enhancedBitmapCache.put(
                        page,
                        bucketW,
                        bucketH,
                        readerPreferences.enhancementCacheKey(),
                        bitmap,
                    )
                }
                if (!handedOff && !bitmap.isRecycled) {
                    runCatching { bitmap.recycle() }
                }
            }
        }
        // 退出分镜瞬间被 defer 的 holder 还在等这一页的结果：落地后立刻刷新它（会取走 handoff 显示）。
        notifyHoldersOfPanelResult(page)
    }

    /**
     * 补算结果落地后唤醒绑定该页的 holder：正常阅读下直接消费 handoff；若分镜又已进入，
     * setImage 会置 panelNeedsRefresh，保证下次退出时一定会重渲染（不依赖该页还在分镜缓存里）。
     */
    private fun notifyHoldersOfPanelResult(page: ReaderPage) {
        val holders = adapter.pageHoldersSnapshot().filter { it.boundPage() === page }
        holders.forEach { it.refreshAfterPanelMode(force = true) }
    }

    /** 分镜补算是否仍在跑该页（退出分镜瞬间 holder 据此让路，避免同一页再起一次推理）。 */
    fun isPanelDecodeInFlight(page: ReaderPage): Boolean = panelDecodingPages.contains(page)

    /** 该页是否有尚未消费的分镜 handoff 结果（块列表或未回收位图）。 */
    fun hasPanelHandoff(page: ReaderPage): Boolean {
        if (panelHandoffStrips.containsKey(page)) return true
        val b = synchronized(panelBitmapLock) { panelHandoffBitmaps[page] }
        return b != null && !b.isRecycled
    }

    private fun holderForPage(page: ReaderPage): WebtoonPageHolder? =
        adapter.pageHoldersSnapshot().firstOrNull { it.boundPage() === page }

    /** 该页是否已有「增强终态」结果（块列表或整页增强位图）；仅原图占位不算。 */
    private fun hasEnhancedPanelResult(pageIndex: Int): Boolean =
        panelChunkCache.containsKey(pageIndex) ||
            synchronized(panelBitmapLock) { panelEnhancedCache[pageIndex]?.isRecycled == false }

    /**
     * Komiho (2027-01-02): 把 handoff 里该页的结果收编进当前分镜会话缓存。
     * 返回 true = 已有增强终态（块列表/增强位图）；仅原图占位时放入原图槽并返回 false 继续补算。
     */
    private fun adoptPanelHandoffForPage(pageIndex: Int, page: ReaderPage): Boolean {
        val open = synchronized(panelBitmapLock) { panelBitmapCacheOpen }
        if (!open) return false
        val strip = panelHandoffStrips.remove(page)
        if (strip != null) {
            synchronized(panelBitmapLock) {
                if (panelBitmapCacheOpen) {
                    if (panelChunkCache.size > 16) panelChunkCache.clear()
                    panelChunkCache[pageIndex] = strip
                }
            }
            if (panelEnhanceStatusEnabled()) panelEnhanceStatusByPage[pageIndex] = "OK"
            return true
        }
        var bitmap: Bitmap? = null
        var enhanced = false
        synchronized(panelBitmapLock) {
            val b = panelHandoffBitmaps.remove(page)
            if (b != null && !b.isRecycled) {
                bitmap = b
                enhanced = page in panelHandoffEnhancedPages
            }
            panelHandoffEnhancedPages.remove(page)
        }
        val bmp = bitmap ?: return false
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return false
            holderSharedBitmaps += bmp
            if (enhanced) {
                panelEnhancedCache[pageIndex] = bmp
            } else if (!panelRawCache.containsKey(pageIndex)) {
                panelRawCache[pageIndex] = bmp
            }
        }
        if (panelEnhanceStatusEnabled()) {
            panelEnhanceStatusByPage[pageIndex] = if (enhanced) "OK" else "SKIP"
        }
        return enhanced
    }

    private fun panelCacheBucket(): Pair<Int, Int> {
        val w = recycler.width.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels
        val h = recycler.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels
        return w to h
    }

    private fun adoptEnhancedBitmapCacheForPanel(pageIndex: Int, page: ReaderPage): Boolean {
        val (viewW, viewH) = panelCacheBucket()
        val fingerprint = readerPreferences.enhancementCacheKey()
        // ebc 仅缓存单图页；分块页不进 ebc（由 view cache/handoff 复用）。
        val cached = enhancedBitmapCache.get(page, viewW, viewH, fingerprint)
            ?.takeIf { !it.isRecycled } ?: return false
        adoptEnhancedBitmapForPanel(pageIndex, cached)
        return true
    }

    private fun adoptEnhancedBitmapForPanel(pageIndex: Int, bitmap: Bitmap) {
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return
            // ebc 不回收位图（靠 GC），标记为共享避免分镜侧显式 recycle。
            holderSharedBitmaps += bitmap
            panelRawCache.remove(pageIndex)?.let { old ->
                if (old !== bitmap) releasePanelBitmap(old)
            }
            panelEnhancedCache.put(pageIndex, bitmap)?.let { old ->
                if (old !== bitmap) releasePanelBitmap(old)
            }
        }
        if (panelEnhanceStatusEnabled()) {
            panelEnhanceStatusByPage[pageIndex] = "OK"
        }
    }

    /**
     * 把 holder 当前持有的终态（chunk 块列表 / 整页位图）收编进分镜缓存。
     * 返回 true 表示缓存有更新，调用方应刷新当前分镜。
     */
    private fun adoptHolderResultForPanel(pageIndex: Int, holder: WebtoonPageHolder): Boolean {
        val page = panelPages.getOrNull(pageIndex) ?: return false
        if (holder.boundPage() !== page) return false
        if (holder.isChunkDisplay()) {
            val strip = holder.panelStrip() ?: return false
            synchronized(panelBitmapLock) {
                if (!panelBitmapCacheOpen) return false
                if (panelChunkCache.size > 16) panelChunkCache.clear()
                panelChunkCache[pageIndex] = strip
            }
            if (panelEnhanceStatusEnabled()) {
                panelEnhanceStatusByPage[pageIndex] = "OK"
            }
            return true
        }
        val bitmap = holder.displayedBitmap() ?: return false
        if (bitmap.isRecycled) return false
        val enhanced = holder.isDisplayingFinalBitmap()
        var adopted = false
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return false
            if (enhanced) {
                holderSharedBitmaps += bitmap
                panelRawCache.remove(pageIndex)?.let { old ->
                    if (old !== bitmap) releasePanelBitmap(old)
                }
                panelEnhancedCache.put(pageIndex, bitmap)?.let { old ->
                    if (old !== bitmap) releasePanelBitmap(old)
                }
                adopted = true
            } else if (!panelEnhancedCache.containsKey(pageIndex) && !panelRawCache.containsKey(pageIndex)) {
                holderSharedBitmaps += bitmap
                panelRawCache[pageIndex] = bitmap
                adopted = true
            }
        }
        if (!adopted) return false
        if (panelEnhanceStatusEnabled()) {
            panelEnhanceStatusByPage[pageIndex] = if (enhanced) "OK" else "SKIP"
        }
        return true
    }

    /**
     * Komiho (2027-01-02): 分镜期间 holder 的在途解码落地 —— 收编进分镜缓存并刷新当前分镜。
     * 由 [WebtoonPageHolder] 的 onDecodeCompleted 在主线程回调。
     */
    fun onHolderDecodeCompletedDuringPanel(page: ReaderPage, holder: WebtoonPageHolder) {
        if (!panelModeActive) return
        val pageIndex = panelPages.indexOf(page)
        if (pageIndex < 0) return
        if (adoptHolderResultForPanel(pageIndex, holder)) {
            refreshCurrentPanelAfterEnhance(pageIndex)
        }
    }

    private fun refreshCurrentPanelAfterEnhance(pageIndex: Int) {
        if (!panelModeActive) return
        if (panelTransitionPage != null) return
        val panel = panels.getOrNull(currentPanelIndex) ?: return
        if (panel.slices.none { it.pageIndex == pageIndex }) return
        if (panel.slices.any { panelChunkCache.containsKey(it.pageIndex) }) {
            // Komiho (2027-01-02): 含块页的切片要从 HARDWARE 块裁出（拷贝不能放主线程），
            // 走异步原地刷新：构建完成后 updatePanel 直接替换画面，保留当前格内滚动位置，
            // 不再走 showWebtoonPanel（那会把 scrollY 重置回格首，表现为增强完成后画面跳回起点）。
            reloadCurrentPanelInPlace(panel, currentPanelIndex)
            return
        }
        val render = buildPanelRenderFromCache(panel) ?: return
        panelOverlay.updatePanel(render)
        updatePanelEnhanceStatus(panel)
        notifyPanelPageLoaded(panel)
        trimPanelCachesForPanel(panel)
    }

    /**
     * Komiho (2027-01-02): 当前分镜原地刷新（增强/收编结果落地后替换切片）。
     * 与切格路径不同：不重置滚动位置、不触发切换动画/加载态，用 [WebtoonPanelOverlayView.updatePanel]。
     */
    private fun reloadCurrentPanelInPlace(panel: WebtoonPanel, index: Int) {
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

    private fun releasePanelBitmap(bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        // ebc 不回收位图（靠 GC），且可能仍引用同一张共享位图：显式回收前必须避开。
        if (enhancedBitmapCache.contains(bitmap)) return
        val deferred = synchronized(panelBitmapLock) {
            // holder 仍在显示的位图只共享引用，回收由 holder 生命周期负责。
            if (bitmap in holderSharedBitmaps) return
            if (panelTransitionActive) {
                panelDeferredRecycles += bitmap
                true
            } else {
                false
            }
        }
        if (!deferred) {
            // Komiho (2027-01-01): P0 保险 —— 回收前核对该位图没有被任何 holder 正在显示。
            // 覆盖「handoff 残留位图被 open 裁剪回收、但某 holder 仍以其为显示对象」的畸形路径；
            // 命中即跳过回收并记 DiagLog（真机分镜进出确认无命中后，这条只是零成本的断言）。
            if (isBitmapDisplayedByAnyHolder(bitmap)) {
                eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                    "PanelBitmapGuard",
                    "release skipped: bitmap still displayed by a holder",
                )
                return
            }
            runCatching { bitmap.recycle() }
        }
    }

    private fun flushPanelDeferredRecycles() {
        val pending = synchronized(panelBitmapLock) {
            val copy = ArrayList(panelDeferredRecycles)
            panelDeferredRecycles.clear()
            copy
        }
        pending.forEach { bitmap ->
            // Komiho (2027-01-01): 与 releasePanelBitmap 同一道保险。
            if (isBitmapDisplayedByAnyHolder(bitmap)) return@forEach
            if (enhancedBitmapCache.contains(bitmap)) return@forEach
            runCatching { bitmap.recycle() }
        }
    }

    /** [bitmap] 是否正被任一已绑定 holder（含 view cache 里的 detached）作为显示位图（身份比较）。 */
    private fun isBitmapDisplayedByAnyHolder(bitmap: Bitmap): Boolean {
        for (holder in adapter.pageHoldersSnapshot()) {
            if (holder.displayedBitmap() === bitmap) return true
        }
        return false
    }

    private fun bitmapBytes(b: Bitmap?): Long =
        if (b == null || b.isRecycled) 0L else b.byteCount.toLong()

    private fun stripBytes(strip: MihonSyEnhancer.StripChunks?): Long =
        strip?.chunks?.sumOf { bitmapBytes(it) } ?: 0L

    /**
     * Komiho (2027-01-02): P4 —— 常驻「增强结果位图」总字节估算（同一张位图多处引用只算一次）：
     * 所有已绑定 holder（含 view cache 离线 holder）显示位图/块列表 + 分镜 raw/enhanced/chunk 缓存
     * + handoff + shared + ebc。
     */
    private fun estimateRetainedResultBytes(): Long {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
        var total = 0L
        fun add(b: Bitmap?) {
            if (b != null && !b.isRecycled && seen.add(b)) total += b.byteCount.toLong()
        }
        fun addStrip(s: MihonSyEnhancer.StripChunks?) {
            s?.chunks?.forEach { add(it) }
        }
        for (holder in adapter.pageHoldersSnapshot()) {
            add(holder.displayedBitmap())
            addStrip(holder.panelStrip())
        }
        synchronized(panelBitmapLock) {
            panelRawCache.values.forEach { add(it) }
            panelEnhancedCache.values.forEach { add(it) }
            panelChunkCache.values.forEach { addStrip(it) }
            panelHandoffBitmaps.values.forEach { add(it) }
            panelHandoffStrips.values.forEach { addStrip(it) }
            holderSharedBitmaps.forEach { add(it) }
        }
        enhancedBitmapCache.forEachBitmap { add(it) }
        return total
    }

    private fun countDetachedResultHolders(): Int {
        val attached = HashSet<WebtoonPageHolder>()
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            (recycler.getChildViewHolder(child) as? WebtoonPageHolder)?.let { attached += it }
        }
        return adapter.pageHoldersSnapshot()
            .count { it !in attached && (it.displayedBitmap() != null || it.isChunkDisplay()) }
    }

    /** 离线 holder 中是否存在仍在解码/增强的页（此时回收 view cache 会取消请求造成同页重复推理）。 */
    private fun hasDetachedPendingDecode(): Boolean {
        val attached = HashSet<WebtoonPageHolder>()
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            (recycler.getChildViewHolder(child) as? WebtoonPageHolder)?.let { attached += it }
        }
        return adapter.pageHoldersSnapshot().any { it !in attached && it.isDecodePending() }
    }

    /**
     * Komiho (2027-01-02): P4 —— 常驻结果位图字节预算（临时值 1.5GB，先测形态再定档）。
     * 预算内直接返回；超出时按「handoff → 分镜缓存（非当前 keep 集）→ 离线 holder（缩 view cache）
     * → ebc」顺序释放引用。当前页/在屏页/当前分镜 keep 集永不淘汰。
     */
    private fun enforceResultBudget() {
        var total = estimateRetainedResultBytes()
        if (total <= PANEL_RESULT_BUDGET_BYTES) {
            maybeRestoreViewCacheSize(total)
            return
        }
        val before = total
        var freedStrip = 0L
        var freedHandoff = 0L
        var freedChunk = 0L
        var freedPanel = 0L
        val keep: Set<Int> = if (panelModeActive) panelKeepPages() else emptySet()
        // 注意：total 是「去重后的位图总字节」，同一张位图常被 holder 与多个缓存同时引用：
        // 删除一个缓存条目必须重新估算 total，不能直接减去条目字节（否则会高估释放量、提前停止淘汰）。
        fun refreshTotal(freedInto: (Long) -> Unit) {
            val prev = total
            val now = estimateRetainedResultBytes()
            val freed = prev - now
            if (freed > 0) freedInto(freed)
            total = now
        }
        // 1) handoff 块列表（非 keep 页先丢引用）
        val stripPages = synchronized(panelBitmapLock) { panelHandoffStrips.keys.toList() }
        for (page in stripPages) {
            if (total <= PANEL_RESULT_BUDGET_BYTES) break
            val idx = panelPages.indexOf(page)
            if (idx in keep) continue
            synchronized(panelBitmapLock) { panelHandoffStrips.remove(page) }
            refreshTotal { freedStrip += it }
        }
        // 2) handoff 整页位图
        val handoffPages = synchronized(panelBitmapLock) { panelHandoffBitmaps.keys.toList() }
        for (page in handoffPages) {
            if (total <= PANEL_RESULT_BUDGET_BYTES) break
            val idx = panelPages.indexOf(page)
            if (idx in keep) continue
            val removed = synchronized(panelBitmapLock) {
                panelHandoffEnhancedPages.remove(page)
                panelHandoffBitmaps.remove(page)
            } ?: continue
            releasePanelBitmap(removed)
            refreshTotal { freedHandoff += it }
        }
        // 3) 分镜块缓存（非 keep）
        val chunkKeys = synchronized(panelBitmapLock) { panelChunkCache.keys.toList() }
        for (key in chunkKeys) {
            if (total <= PANEL_RESULT_BUDGET_BYTES) break
            if (key in keep) continue
            synchronized(panelBitmapLock) { panelChunkCache.remove(key) }
            refreshTotal { freedChunk += it }
        }
        // 4) 分镜整页缓存（非 keep）
        val caches: List<LinkedHashMap<Int, Bitmap>> = listOf(panelEnhancedCache, panelRawCache)
        for (cache in caches) {
            val keys = synchronized(panelBitmapLock) { cache.keys.toList() }
            for (key in keys) {
                if (total <= PANEL_RESULT_BUDGET_BYTES) break
                if (key in keep) continue
                val removed = synchronized(panelBitmapLock) {
                    if (panelBitmapCacheOpen) cache.remove(key) else null
                } ?: continue
                releasePanelBitmap(removed)
                refreshTotal { freedPanel += it }
            }
        }
        val beforeViewCache = viewCacheSize
        // 5) 离线 holder（view cache）：超预算且存在离线 holder 时一次性清空缓存
        //    （RecyclerView 只有 setItemViewCacheSize 一个旋钮；只有把上限设到低于实际缓存数才会
        //    真正回收，逐个递减会出现 8→7→…→0 却直到 0 才释放的无效循环，详见日志 223011）。
        // Komiho (2027-01-02): 日志 121022 教训 —— 正常滚动中把 view cache 清 0 会把仍在解码的
        // 离线 holder 一起回收，Coil 请求被取消但 native 推理不会中止，滚回/重建 holder 后同页
        // 再次解码 → 同页双份 5 段推理堵死 NPU（page 8 累计 13.9s）。现在要求：无在途解码的离线
        // holder；正常阅读仅在滚动停稳时收缩（滚动开始会恢复 8，见 onScrollStateChanged）。
        val canTrimViewCache = !hasDetachedPendingDecode() &&
            (panelModeActive || recycler.scrollState == RecyclerView.SCROLL_STATE_IDLE)
        if (total > PANEL_RESULT_BUDGET_BYTES && viewCacheSize > 0 &&
            canTrimViewCache && countDetachedResultHolders() > 0
        ) {
            applyViewCacheSize(0)
            total = estimateRetainedResultBytes()
        }
        // 6) ebc 兜底裁剪
        val ebcBefore = enhancedBitmapCache.retainedBytes()
        if (total > PANEL_RESULT_BUDGET_BYTES) {
            val excess = total - PANEL_RESULT_BUDGET_BYTES
            val target = (enhancedBitmapCache.retainedBytes() - excess)
                .coerceAtLeast(PANEL_EBC_MIN_BYTES)
            enhancedBitmapCache.trimToBytes(target)
        }
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "ResultBudget",
            "over budget: before=${before}B after=${estimateRetainedResultBytes()}B " +
                "budget=${PANEL_RESULT_BUDGET_BYTES}B keep=${keep.size} " +
                "freedStrip=${freedStrip}B freedHandoff=${freedHandoff}B " +
                "freedChunk=${freedChunk}B freedPanel=${freedPanel}B " +
                "viewCache=$beforeViewCache->$viewCacheSize " +
                "ebc=${ebcBefore}B->${enhancedBitmapCache.retainedBytes()}B panelMode=$panelModeActive",
        )
    }

    private fun maybeRestoreViewCacheSize(total: Long) {
        if (panelModeActive) return
        val targetCache = desiredViewCacheSize()
        if (viewCacheSize >= targetCache) return
        // 留出一张分块页的余量再恢复缓存，否则恢复后下一次分页解码立刻又超限收缩（震荡）。
        if (total + (256L shl 20) <= PANEL_RESULT_BUDGET_BYTES) {
            applyViewCacheSize(targetCache)
        }
    }

    /** Komiho (2027-01-01): 基线测量 —— 分镜位图账本快照 + 进程内存一行快照（全部走 DiagLog）。 */
    private fun logPanelLedgerSnapshot(where: String) {
        val summary = synchronized(panelBitmapLock) {
            fun ledgerBytes(cache: LinkedHashMap<Int, Bitmap>): Long =
                cache.values.sumOf { if (it.isRecycled) 0L else it.byteCount.toLong() }
            fun setBytes(bitmaps: Collection<Bitmap>): Long =
                bitmaps.sumOf { if (it.isRecycled) 0L else it.byteCount.toLong() }
            "raw=${panelRawCache.size}/${ledgerBytes(panelRawCache)}B " +
                "enhanced=${panelEnhancedCache.size}/${ledgerBytes(panelEnhancedCache)}B " +
                "chunk=${panelChunkCache.size}/${panelChunkCache.values.sumOf { stripBytes(it) }}B " +
                "handoff=${panelHandoffBitmaps.size}/${setBytes(panelHandoffBitmaps.values)}B " +
                "handoffStrip=${panelHandoffStrips.size}/${panelHandoffStrips.values.sumOf { stripBytes(it) }}B " +
                "shared=${holderSharedBitmaps.size}/${setBytes(holderSharedBitmaps)}B " +
                "deferred=${panelDeferredRecycles.size}/${setBytes(panelDeferredRecycles)}B"
        } + " " + enhancedBitmapCache.stats() +
            " retained=${estimateRetainedResultBytes()}B budget=${PANEL_RESULT_BUDGET_BYTES}B"
        eu.kanade.tachiyomi.diagnostic.MemoryDiag.snapshot("panel:$where", summary)
    }

    private fun cachedPanelBitmap(cache: LinkedHashMap<Int, Bitmap>, pageIndex: Int): Bitmap? =
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return@synchronized null
            val bitmap = cache.remove(pageIndex) ?: return@synchronized null
            if (bitmap.isRecycled) return@synchronized null
            cache[pageIndex] = bitmap
            bitmap
        }

    private fun storePanelBitmap(
        cache: LinkedHashMap<Int, Bitmap>,
        pageIndex: Int,
        bitmap: Bitmap,
    ): Bitmap? {
        var discard = false
        synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) {
                discard = true
            } else {
                cache.remove(pageIndex)?.let { old ->
                    if (old !== bitmap) releasePanelBitmap(old)
                }
                cache[pageIndex] = bitmap
            }
        }
        if (discard) {
            releasePanelBitmap(bitmap)
            return null
        }
        return bitmap
    }

    private fun trimPanelBitmapCache(
        cache: LinkedHashMap<Int, Bitmap>,
        limit: Int,
        keep: Set<Int>,
    ) {
        val evicted = ArrayList<Bitmap>()
        synchronized(panelBitmapLock) {
            val iterator = cache.entries.iterator()
            while (cache.size > limit && iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key in keep) continue
                iterator.remove()
                evicted += entry.value
            }
        }
        evicted.forEach { releasePanelBitmap(it) }
    }

    /** 当前分镜 + 前后各一个分镜涉及的页；窗口内不淘汰，避免来回翻格反复解码。 */
    private fun panelKeepPages(): Set<Int> {
        val keep = HashSet<Int>()
        for (delta in -1..1) {
            panels.getOrNull(currentPanelIndex + delta)?.let { panel ->
                for (slice in panel.slices) keep += slice.pageIndex
            }
        }
        synchronized(panelBitmapLock) { keep.addAll(panelWantedPages) }
        return keep
    }

    private fun trimPanelCachesForPanel(panel: WebtoonPanel) {
        val keepPages = panelKeepPages()
        trimPanelBitmapCache(panelRawCache, PANEL_RAW_CACHE_LIMIT, keepPages)
        trimPanelBitmapCache(panelEnhancedCache, PANEL_ENHANCED_CACHE_LIMIT, keepPages)
        evictRawForEnhancedPages()
        enforceResultBudget()
    }

    /**
     * 淘汰已有超分图的原图；跨页拼接分镜要等整组页都超分后才淘汰，
     * 否则另一页仍是原图时会破坏页缝两侧的画质一致性。
     */
    private fun evictRawForEnhancedPages() {
        val evicted = ArrayList<Bitmap>()
        synchronized(panelBitmapLock) {
            val iterator = panelRawCache.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val pageIndex = entry.key
                if (panelEnhancedCache[pageIndex]?.isRecycled != false && !panelChunkCache.containsKey(pageIndex)) {
                    continue
                }
                val blocked = panels.any { panel ->
                    panel.slices.size > 1 &&
                        panel.slices.any { it.pageIndex == pageIndex } &&
                        panel.slices.any {
                            panelEnhancedCache[it.pageIndex]?.isRecycled != false &&
                                !panelChunkCache.containsKey(it.pageIndex)
                        }
                }
                if (blocked) continue
                iterator.remove()
                evicted += entry.value
            }
        }
        evicted.forEach { releasePanelBitmap(it) }
    }

    /** 后台预解前后相邻分镜的共享页位图，让前后翻格直接命中缓存、不闪“加载中”。 */
    private fun prewarmAdjacentPanelPages(index: Int) {
        if (!panelModeActive) return
        val targets = buildList {
            panels.getOrNull(index - 1)?.let { addAll(it.slices.map { slice -> slice.pageIndex }) }
            panels.getOrNull(index + 1)?.let { addAll(it.slices.map { slice -> slice.pageIndex }) }
        }.distinct()
        if (targets.isEmpty()) return
        val keep = panelKeepPages()
        val missing = synchronized(panelBitmapLock) {
            if (!panelBitmapCacheOpen) return
            targets.filter {
                !panelChunkCache.containsKey(it) && it !in panelEnhancedCache && it !in panelRawCache
            }
        }
        if (missing.isEmpty()) return
        scope.launch {
            val crop = panelCropBorders()
            val aggressive = panelCropAggressive()
            val pageWidth = panelPageWidthPx()
            for (pageIndex in missing) {
                if (!panelModeActive) break
                currentCoroutineContext().ensureActive()
                val exists = synchronized(panelBitmapLock) {
                    !panelBitmapCacheOpen ||
                        panelChunkCache.containsKey(pageIndex) ||
                        pageIndex in panelEnhancedCache ||
                        pageIndex in panelRawCache
                }
                if (exists) continue
                val page = panelPages.getOrNull(pageIndex) ?: continue
                val bitmap = withIOContext {
                    if (!ensurePageReady(page)) null
                    else WebtoonPanelImageLoader.loadDisplayPage(page, crop, aggressive, pageWidth)
                } ?: continue
                if (storePanelBitmap(panelRawCache, pageIndex, bitmap) == null) continue
                trimPanelBitmapCache(panelRawCache, PANEL_RAW_CACHE_LIMIT, keep)
            }
        }
    }

    private fun openPanelBitmapCache() {
        cancelPanelEnhanceWorker()
        // 退出分镜时交接给 holder、但尚未被取走的位图可直接复用，避免再次进入分镜时重解码。
        // Komiho (2027-01-01): 复用位图按交接真值归槽（P0#2）—— 增强图进超分槽，不再全部
        // 塞进原图槽（旧行为会把已增强页当原图再跑一次 NPU，白白降级画质）。
        val reusable = ArrayList<Triple<Int, Bitmap, Boolean>>()
        val old = ArrayList<Bitmap>()
        synchronized(panelBitmapLock) {
            // Komiho (2027-01-02): 退出时交接的块列表同样可复用（按当前页列表映射位置）。
            val reusableStrips = ArrayList<Pair<Int, eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks>>()
            val stripPageIndexes = HashSet<Int>()
            for ((page, strip) in panelHandoffStrips) {
                val pageIndex = panelPages.indexOf(page)
                if (pageIndex >= 0) {
                    reusableStrips += pageIndex to strip
                    stripPageIndexes += pageIndex
                }
            }
            panelHandoffStrips.clear()
            for ((pageIndex, strip) in reusableStrips) {
                if (panelChunkCache.size > 16) panelChunkCache.clear()
                panelChunkCache[pageIndex] = strip
            }
            for ((page, bitmap) in panelHandoffBitmaps.entries.toList()) {
                val pageIndex = panelPages.indexOf(page)
                // 该页已有块交接（增强终态）时，原图占位位图不再交接，避免重复占内存。
                if (pageIndex >= 0 && !bitmap.isRecycled && pageIndex !in stripPageIndexes) {
                    reusable += Triple(pageIndex, bitmap, page in panelHandoffEnhancedPages)
                } else {
                    releasePanelBitmap(bitmap)
                }
            }
            panelHandoffBitmaps.clear()
            panelHandoffEnhancedPages.clear()
            old += panelRawCache.values
            old += panelEnhancedCache.values
            panelRawCache.clear()
            panelEnhancedCache.clear()
            for ((pageIndex, bitmap, enhanced) in reusable) {
                if (enhanced) panelEnhancedCache[pageIndex] = bitmap
                else panelRawCache[pageIndex] = bitmap
            }
            panelPendingPages.clear()
            panelWantedPages.clear()
            panelEnhanceInFlight = -1
            panelBitmapCacheOpen = true
        }
        old.forEach { releasePanelBitmap(it) }
        trimPanelBitmapCache(panelRawCache, PANEL_RAW_CACHE_LIMIT, emptySet())
        trimPanelBitmapCache(panelEnhancedCache, PANEL_ENHANCED_CACHE_LIMIT, emptySet())
        val signal = Channel<Unit>(Channel.CONFLATED)
        panelEnhanceSignal = signal
        val generation = panelWorkerGeneration
        panelEnhanceJob = scope.launch { runPanelEnhanceWorker(signal, generation) }
    }

    private fun closePanelBitmapCache(handOffEnhanced: Boolean) {
        cancelPanelEnhanceWorker()
        // (pageIndex, bitmap, enhanced) —— Komiho (2027-01-01): 交接带上真值（P0#2）。
        val transfer = ArrayList<Triple<Int, Bitmap, Boolean>>()
        // Komiho (2027-01-02): 块列表交接 —— 分镜补算出的块不带整页图，单独按页交接给 holder。
        val transferStrips = ArrayList<Pair<Int, eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks>>()
        val old = ArrayList<Bitmap>()
        synchronized(panelBitmapLock) {
            panelBitmapCacheOpen = false
            if (handOffEnhanced) {
                for ((pageIndex, strip) in panelChunkCache) {
                    transferStrips += pageIndex to strip
                }
            }
            panelChunkCache.clear()
            panelPendingPages.clear()
            panelWantedPages.clear()
            panelEnhanceInFlight = -1
            val stripPages = transferStrips.mapTo(HashSet()) { it.first }
            val enhancedPages = HashSet<Int>()
            if (handOffEnhanced) {
                for ((pageIndex, bitmap) in panelEnhancedCache) {
                    // 该页已有块交接（增强终态）时不再交接整页位图，避免重复占内存。
                    if (!bitmap.isRecycled && pageIndex !in stripPages) {
                        enhancedPages += pageIndex
                        transfer += Triple(pageIndex, bitmap, true)
                    } else {
                        old += bitmap
                    }
                }
                for ((pageIndex, bitmap) in panelRawCache) {
                    // 该页已有超分图就用超分图；没有超分图时原图也一并交接，避免退出后重新解码。
                    // Komiho (2027-01-02): 但「待增强且当前还没增强结果」的页不要把原图占位
                    // 当作终态交接给 holder —— 否则 holder 会把原图当终态显示，永远不再跑 NPU。
                    val page = panelPages.getOrNull(pageIndex)
                    val rawIsFinal = page != null &&
                        !shouldUseCoilEnhance(page, panelCropAggressive())
                    if (pageIndex !in enhancedPages && pageIndex !in stripPages &&
                        !bitmap.isRecycled && rawIsFinal
                    ) {
                        transfer += Triple(pageIndex, bitmap, false)
                    } else {
                        old += bitmap
                    }
                }
            } else {
                old += panelEnhancedCache.values
                old += panelRawCache.values
            }
            panelEnhancedCache.clear()
            panelRawCache.clear()
        }
        old.forEach { releasePanelBitmap(it) }
        synchronized(panelBitmapLock) {
            if (handOffEnhanced) {
                for ((pageIndex, bitmap, enhanced) in transfer) {
                    val page = panelPages.getOrNull(pageIndex)
                    if (page == null) {
                        releasePanelBitmap(bitmap)
                    } else {
                        if (!panelHandoffBitmaps.containsKey(page) &&
                            panelHandoffBitmaps.size >= PANEL_ADOPT_MAX_PAGES
                        ) {
                            panelHandoffBitmaps.keys.firstOrNull()?.let { victim ->
                                panelHandoffBitmaps.remove(victim)?.let { old ->
                                    releasePanelBitmap(old)
                                }
                                panelHandoffEnhancedPages.remove(victim)
                            }
                        }
                        panelHandoffBitmaps.remove(page)?.let { releasePanelBitmap(it) }
                        panelHandoffBitmaps[page] = bitmap
                        // Komiho (2027-01-01): 真值与位图同生命周期，take 时一并交给 holder。
                        if (enhanced) panelHandoffEnhancedPages += page
                        else panelHandoffEnhancedPages -= page
                    }
                }
            } else {
                val stale = panelHandoffBitmaps.values.toList()
                panelHandoffBitmaps.clear()
                panelHandoffEnhancedPages.clear()
                panelHandoffStrips.clear()
                stale.forEach { releasePanelBitmap(it) }
            }
            if (handOffEnhanced) {
                for ((pageIndex, strip) in transferStrips) {
                    val page = panelPages.getOrNull(pageIndex) ?: continue
                    putPanelHandoffStrip(page, strip)
                }
            }
            holderSharedBitmaps.clear()
        }
    }

    private fun cancelPanelEnhanceWorker() {
        panelWorkerGeneration++
        val signal = panelEnhanceSignal
        panelEnhanceSignal = null
        panelEnhanceJob = null
        // Komiho (2027-01-02): 不取消在途 worker job —— 正在跑的 decode 会继续收尾，结果由
        // enhancePanelPage 收编或转入 handoff；job 收到关闭的 signal / 看到 !panelModeActive 自行退出。
        // 取消 job 会把已经跑完的推理结果丢掉，退出/重进后再对同一页重跑一遍 NPU。
        signal?.close()
    }

    /**
     * Komiho (2027-01-01): 交接位图带上「真增强过」标记（P0#2），holder 据此维护显示来源真值。
     */
    data class PanelHandoffBitmap(val bitmap: Bitmap, val enhanced: Boolean)

    fun takePanelHandoffBitmap(page: ReaderPage): PanelHandoffBitmap? {
        val enhanced = synchronized(panelBitmapLock) { panelHandoffEnhancedPages.remove(page) }
        val bitmap = panelHandoffBitmaps.remove(page) ?: return null
        return bitmap.takeIf { !it.isRecycled }?.let { PanelHandoffBitmap(it, enhanced) }
    }

    /**
     * Komiho (2027-01-02): 取分镜交接的块列表（holder 退出分镜后直接分块显示，不再跑 NPU）。
     * 不在这里移除条目 —— 日志 130410 实证退出分镜布局重绑期间同一页会被多个 holder 先后绑定，
     * 首次取走后再绑定就没有兜底（分块页也不进 ebc），只能重跑 5 段推理。条目改由这些路径清理：
     * 下次进分镜收编（openPanelBitmapCache / adoptPanelHandoffForPage）、预算超限裁剪、成像设置重建
     * 或 destroy。
     */
    fun peekPanelHandoffStrip(page: ReaderPage): eu.kanade.tachiyomi.util.MihonSyEnhancer.StripChunks? =
        panelHandoffStrips[page]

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
                                requestChunkViewCacheShrink()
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
                        requestChunkViewCacheShrink()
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
private val RECYCLER_VIEW_CACHE_SIZE = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) 8 else 4

// Komiho (2027-01-02): P4 调整（日志 123754）—— 分块页整页约 230.9MB，覆回退只需相邻页；
// 8 个离屏 holder 会被分块页囤到 ~1.85GB 而顶穿 1.5GB 预算。分块页统一压到 2。
private const val CHUNK_VIEW_CACHE_SIZE = 2

// 滚动/手势停下后延迟这么久再收缩分块页 view cache，等布局与预取解码先落定。
private const val CHUNK_VIEW_CACHE_SETTLE_DELAY_MS = 250L

// 有离屏在途解码时延后重试收缩的轮询间隔（通常由 onHolderResultReady 提前触发）。
private const val CHUNK_VIEW_CACHE_RETRY_DELAY_MS = 500L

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
private const val PANEL_PAGE_LOAD_TIMEOUT_MS = 15_000L
/** 分镜缺页导致无法绘制时的重试次数与间隔。 */
private const val PANEL_LOAD_MAX_RETRIES = 3
private const val PANEL_LOAD_RETRY_DELAY_MS = 400L

/** 分镜模式内复用的超分页缓存数：每页位图在超分后就地替换原图，只占一份内存。 */
private const val PANEL_ENHANCED_CACHE_LIMIT = 3

/** Komiho (2027-01-02): P4 —— 常驻增强结果位图字节总预算（临时值 1.5GB，先测形态再定档）。 */
private const val PANEL_RESULT_BUDGET_BYTES = 1536L shl 20

/** P4 —— 预算收紧时 ebc 保留的保底字节（保证最近页仍可命中）。 */
private const val PANEL_EBC_MIN_BYTES = 64L shl 20
/** 分镜模式内共享页位图缓存数：直接复用 holder 已解码位图，避免重复解码与重复占用。 */
private const val PANEL_RAW_CACHE_LIMIT = 3

/** Komiho (2027-01-01): 进门收编上限（挂载优先），防 detached holder 位图把进场峰值拉爆。 */
private const val PANEL_ADOPT_MAX_PAGES = 8

/** Komiho (2027-01-01): 停稳补算在连点窗口内的重排间隔（ms，与 Pager 停稳补算同量级）。 */
private const val SETTLE_REENHANCE_DELAY_MS = 150L
/** 分镜模式向后预取超分的页数。 */
private const val PANEL_ENHANCE_PREFETCH_PAGES = 3

/** Komiho (2027-01-02): 自动进入分镜等待页面就绪（首张 imgSet 落地）的上限与轮询间隔。 */
private const val PANEL_ENTER_WAIT_TIMEOUT_MS = 15_000L
private const val PANEL_ENTER_WAIT_DELAY_MS = 32L
/** 条漫分镜「平移 / 覆盖」切换动画时长，与页漫点击翻页一致。 */
private const val PANEL_TURN_DURATION_MS = 400
/** 跨页拼接缝处清理空白残边的通道阈值（浅色/深色背景都支持）。 */
private const val PANEL_SEAM_WHITE_CHANNEL = 200
private const val PANEL_SEAM_BLACK_CHANNEL = 55
/** 跨页拼接缝处空白行的像素占比阈值（必须几乎整行无墨迹，避免误裁气泡/线稿稀疏像素行）。 */
private const val PANEL_SEAM_WHITE_RATIO = 0.999f
/** 跨页拼接缝每条边最多向内裁掉的预览图行数，防止误裁主体内容。 */
private const val PANEL_SEAM_TRIM_MAX_PREVIEW_ROWS = 3
