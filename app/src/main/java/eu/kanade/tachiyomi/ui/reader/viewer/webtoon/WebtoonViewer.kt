package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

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
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanel
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelDetector
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelImageLoader
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.NavigationRegion
import eu.kanade.tachiyomi.util.system.EinkMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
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
    private var panelDetectJob: Job? = null
    private var panelLoadJob: Job? = null
    private var panelExtending = false
    private var panelPages: List<ReaderPage> = emptyList()
    private val panelProfiles = HashMap<Int, WebtoonPanelDetector.PageProfile>()
    private var panelRangeStart = 0
    private var panelRangeEnd = -1
    private var panels: List<WebtoonPanel> = emptyList()
    private var currentPanelIndex = -1
    private var panelRenderBitmaps: List<Bitmap> = emptyList()

    /**
     * Configuration used by this viewer, like allow taps, or crop image borders.
     */
    val config = WebtoonConfig(scope)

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
     * user's prefetch depth (1 = original ~1-screen behaviour, up to 3 screens).
     * Larger depth pre-binds more pages so NPU enhancement finishes before they
     * scroll into view, eliminating the black flash on arrival.
     */
    private fun applyWebtoonPrefetch() {
        layoutManager.extraLayoutSpace = scrollDistance * config.webtoonPrefetchDepth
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
        panelOverlay.onExit = { exitPanelModeFromOverlay() }
        panelOverlay.onTap = { x, y -> handlePanelOverlayTap(x, y) }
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
    }

    // region Komiho: 条漫分镜模式

    private fun panelCropBorders(): Boolean =
        (config.imageCropBorders && isContinuous) || (config.continuousCropBorders && !isContinuous)

    private fun panelCropAggressive(): Boolean =
        config.imageCropBordersAggressive && panelCropBorders()

    private fun setPanelReadingEnabled(enabled: Boolean) {
        if (enabled == panelModeActive) return
        if (!enabled) {
            val target = panels.getOrNull(currentPanelIndex)?.startPageIndex?.let { panelPages.getOrNull(it) }
            stopPanelMode()
            if (target != null) {
                currentPage = target
                moveToPage(target)
            }
            return
        }
        val pages = (currentPage as? ReaderPage)?.chapter?.pages
            ?: adapter.items.filterIsInstance<ReaderPage>().firstOrNull()?.chapter?.pages
            ?: return
        val currentIndex = (currentPage as? ReaderPage)?.let { pages.indexOf(it) }?.takeIf { it >= 0 } ?: 0
        startPanelMode(pages, currentIndex)
    }

    private fun startPanelMode(pages: List<ReaderPage>, currentIndex: Int) {
        panelPages = pages
        panelProfiles.clear()
        panels = emptyList()
        currentPanelIndex = -1
        panelExtending = false
        panelModeActive = true
        frame.interactEnabled = false
        recycler.suppressLayout(true)
        recyclePanelBitmaps()
        panelOverlay.showLoading()
        panelRangeStart = max(0, currentIndex - 1)
        panelRangeEnd = min(pages.lastIndex, currentIndex + 2)
        panelDetectJob?.cancel()
        panelLoadJob?.cancel()
        panelDetectJob = scope.launch {
            val cached = HashMap(panelProfiles)
            val loaded = withIOContext { loadPanelProfiles(panelRangeStart, panelRangeEnd, cached) }
            withUIContext {
                if (!panelModeActive) return@withUIContext
                panelProfiles.putAll(loaded)
                panels = WebtoonPanelDetector.detect(panelProfiles.values.toList())
                if (panels.isEmpty()) {
                    stopPanelMode()
                    readerPreferences.webtoonPanelReading.set(false)
                    return@withUIContext
                }
                val target = panels.indexOfFirst { panel ->
                    panel.slices.any { it.pageIndex == currentIndex }
                }.coerceAtLeast(0)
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
            // 优先复用 holder 已超分/已显示的内存位图，不再重复解码原图。
            val enhanced = awaitDisplayedBitmap(page)
            if (enhanced != null) {
                val preview = WebtoonPanelImageLoader.scalePreview(enhanced)
                if (preview != null) {
                    try {
                        result[index] = WebtoonPanelDetector.profileFromBitmap(index, preview)
                    } finally {
                        if (preview !== enhanced) runCatching { preview.recycle() }
                    }
                    continue
                }
            }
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

    private fun showWebtoonPanel(index: Int) {
        if (!panelModeActive || index !in panels.indices) return
        currentPanelIndex = index
        val panel = panels[index]
        val startPageIndex = panel.startPageIndex
        panelPages.getOrNull(startPageIndex)?.let { startPage ->
            currentPage = startPage
            activity.onPageSelected(startPage)
        }
        panelLoadJob?.cancel()
        panelOverlay.showLoading()
        recyclePanelBitmaps()
        val crop = panelCropBorders()
        val aggressive = panelCropAggressive()
        panelLoadJob = scope.launch {
            var render: List<WebtoonPanelRenderSlice> = emptyList()
            var adopted = false
            try {
                render = withIOContext { loadPanelRenderSlices(panel, crop, aggressive) }
                withUIContext {
                    if (!panelModeActive || currentPanelIndex != index) return@withUIContext
                    if (render.isEmpty()) {
                        panelOverlay.showLoading()
                        return@withUIContext
                    }
                    panelRenderBitmaps = render.filter { it.owned }.map { it.bitmap }
                    panelOverlay.showPanel(render)
                    adopted = true
                }
            } finally {
                if (!adopted) {
                    render.forEach { slice ->
                        if (slice.owned) runCatching { slice.bitmap.recycle() }
                    }
                }
            }
        }
    }

    private fun pageHolder(page: ReaderPage): WebtoonPageHolder? {
        val position = adapter.items.indexOf(page)
        if (position < 0) return null
        return recycler.findViewHolderForAdapterPosition(position) as? WebtoonPageHolder
    }

    /**
     * 等待 holder 产出最终显示位图（开启超分时为超分后的图）。
     * 已在内存立即返回；无 holder 或未开超分返回 null，由调用方走原图兜底。
     */
    private suspend fun currentDisplayedBitmap(page: ReaderPage): Bitmap? =
        withContext(Dispatchers.Main) { pageHolder(page)?.displayedBitmap() }

    private suspend fun awaitDisplayedBitmap(page: ReaderPage): Bitmap? {
        currentDisplayedBitmap(page)?.let { return it }
        if (readerPreferences.enhancementMode.get() == 0) return null
        if (withContext(Dispatchers.Main) { pageHolder(page) } == null) return null
        return withTimeoutOrNull(PANEL_PAGE_LOAD_TIMEOUT_MS) {
            while (panelModeActive) {
                currentDisplayedBitmap(page)?.let { return@withTimeoutOrNull it }
                if (page.status is Page.State.Error) return@withTimeoutOrNull null
                delay(40)
            }
            null
        }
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
    ): List<WebtoonPanelRenderSlice> {
        val bitmaps = HashMap<Int, Bitmap?>()
        val owned = HashMap<Int, Boolean>()
        for (slice in panel.slices) {
            if (slice.pageIndex in bitmaps) continue
            val page = panelPages.getOrNull(slice.pageIndex)
            if (page == null) {
                bitmaps[slice.pageIndex] = null
                continue
            }
            val enhanced = awaitDisplayedBitmap(page)
            if (enhanced != null && !enhanced.isRecycled) {
                bitmaps[slice.pageIndex] = enhanced
                owned[slice.pageIndex] = false
                continue
            }
            if (!ensurePageReady(page)) {
                bitmaps[slice.pageIndex] = null
                continue
            }
            val raw = WebtoonPanelImageLoader.loadDisplayPage(page, cropBorders, cropAggressive)
            bitmaps[slice.pageIndex] = raw
            owned[slice.pageIndex] = true
        }
        val result = ArrayList<WebtoonPanelRenderSlice>()
        for (slice in panel.slices) {
            val bitmap = bitmaps[slice.pageIndex] ?: continue
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) continue
            val src = android.graphics.RectF(
                slice.left * bitmap.width,
                slice.top * bitmap.height,
                slice.right * bitmap.width,
                slice.bottom * bitmap.height,
            )
            if (src.width() > 0f && src.height() > 0f) {
                result += WebtoonPanelRenderSlice(
                    bitmap = bitmap,
                    src = src,
                    owned = owned[slice.pageIndex] ?: true,
                )
            }
        }
        // 未使用的临时位图回收；复用自 holder 的超分位图不能回收。
        val used = result.map { it.bitmap }.toSet()
        bitmaps.forEach { (pageIndex, bitmap) ->
            if (bitmap != null && bitmap !in used && owned[pageIndex] == true) {
                runCatching { bitmap.recycle() }
            }
        }
        return result
    }

    private fun recyclePanelBitmaps() {
        panelRenderBitmaps.forEach { runCatching { it.recycle() } }
        panelRenderBitmaps = emptyList()
    }

    private fun stopPanelMode() {
        panelModeActive = false
        panelExtending = false
        frame.interactEnabled = true
        recycler.suppressLayout(false)
        panelDetectJob?.cancel()
        panelDetectJob = null
        panelLoadJob?.cancel()
        panelLoadJob = null
        panelOverlay.hide()
        recyclePanelBitmaps()
        panels = emptyList()
        panelProfiles.clear()
        currentPanelIndex = -1
    }

    private fun exitPanelModeFromOverlay() {
        val target = panels.getOrNull(currentPanelIndex)?.startPageIndex?.let { panelPages.getOrNull(it) }
        stopPanelMode()
        if (target != null) {
            currentPage = target
            moveToPage(target)
        }
        readerPreferences.webtoonPanelReading.set(false)
    }

    private fun handlePanelOverlayTap(x: Float, y: Float) {
        if (!panelModeActive) return
        val w = panelOverlay.width.coerceAtLeast(1)
        val h = panelOverlay.height.coerceAtLeast(1)
        when (config.navigator.getAction(PointF(x / w, y / h))) {
            NavigationRegion.MENU -> activity.toggleMenu()
            NavigationRegion.NEXT, NavigationRegion.RIGHT -> nextWebtoonPanel()
            NavigationRegion.PREV, NavigationRegion.LEFT -> prevWebtoonPanel()
        }
    }

    private fun nextWebtoonPanel() {
        if (!panelModeActive || panelExtending) return
        if (currentPanelIndex in 0 until panels.lastIndex) {
            showWebtoonPanel(currentPanelIndex + 1)
            return
        }
        if (panelRangeEnd < panelPages.lastIndex) extendPanelRange(forward = true)
    }

    private fun prevWebtoonPanel() {
        if (!panelModeActive || panelExtending) return
        if (currentPanelIndex > 0) {
            showWebtoonPanel(currentPanelIndex - 1)
            return
        }
        if (panelRangeStart > 0) extendPanelRange(forward = false)
    }

    private fun extendPanelRange(forward: Boolean) {
        if (panelExtending || panelPages.isEmpty()) return
        val newStart = if (forward) panelRangeStart else max(0, panelRangeStart - 2)
        val newEnd = if (forward) min(panelPages.lastIndex, panelRangeEnd + 2) else panelRangeEnd
        if (newStart == panelRangeStart && newEnd == panelRangeEnd) return
        val oldFirst = panels.getOrNull(currentPanelIndex)?.slices?.firstOrNull()
        val oldCurrentIndex = currentPanelIndex
        panelExtending = true
        panelDetectJob?.cancel()
        panelDetectJob = scope.launch {
            try {
                val cached = HashMap(panelProfiles)
                val loaded = withIOContext { loadPanelProfiles(newStart, newEnd, cached) }
                withUIContext {
                    if (!panelModeActive) return@withUIContext
                    panelProfiles.putAll(loaded)
                    panelRangeStart = newStart
                    panelRangeEnd = newEnd
                    panels = WebtoonPanelDetector.detect(panelProfiles.values.toList())
                    val matched = if (oldFirst != null) {
                        panels.indexOfFirst { panel ->
                            val first = panel.slices.firstOrNull()
                            first != null &&
                                first.pageIndex == oldFirst.pageIndex &&
                                kotlin.math.abs(first.top - oldFirst.top) < 0.002f
                        }
                    } else {
                        -1
                    }
                    val base = if (matched >= 0) matched else oldCurrentIndex.coerceIn(0, panels.lastIndex.coerceAtLeast(0))
                    val target = if (forward) base + 1 else base - 1
                    if (target in panels.indices) {
                        showWebtoonPanel(target)
                    } else if (base in panels.indices) {
                        currentPanelIndex = base
                    }
                }
            } finally {
                withUIContext { panelExtending = false }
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
                is ChapterTransition -> onTransitionSelected(item)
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
                    if (!config.volumeKeysInverted) scrollDown() else scrollUp()
                }
            }
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) scrollUp() else scrollDown()
                }
            }
            KeyEvent.KEYCODE_MENU -> if (isUp) activity.toggleMenu()

            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_PAGE_UP,
            -> if (isUp) scrollUp()

            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_PAGE_DOWN,
            -> if (isUp) scrollDown()
            else -> return false
        }
        return true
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

/** 条漫分镜按需加载相邻页的等待上限，避免网络/解码异常时永远停在“检测分镜”。 */
private const val PANEL_PAGE_LOAD_TIMEOUT_MS = 15_000L
