package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.graphics.Bitmap

// Komiho (2027-01-02): P3 拆分第七步 —— 进出分镜时 holder 收编/恢复（只搬不改逻辑）。

internal fun WebtoonViewer.pauseHoldersForPanelMode() {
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
internal fun WebtoonViewer.collectVisibleHolderBitmapsForExit() {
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

internal fun WebtoonViewer.refreshVisibleHoldersAfterPanelMode() {
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i) ?: continue
            val holder = recycler.getChildViewHolder(child) as? WebtoonPageHolder ?: continue
            val page = holder.boundPage()
            val hasHandoff = page != null &&
                (panelHandoffBitmaps.containsKey(page) || panelHandoffStrips.containsKey(page))
            holder.refreshAfterPanelMode(force = hasHandoff)
        }
    }

