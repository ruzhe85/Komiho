package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.panel.WebtoonPanelDetector

// Komiho (2027-01-02): P3 拆分第六步 —— 预取深度与分镜页范围换算（只搬不改逻辑）。

internal fun WebtoonViewer.applyWebtoonPrefetch() {
        layoutManager.extraLayoutSpace = scrollDistance * config.webtoonPrefetchDepth
    }

    /** 分镜检测窗口按「屏高」跟随预取深度，与 applyWebtoonPrefetch() 同源。 */
internal fun WebtoonViewer.panelPrefetchScreens(): Float {
        val readerHeight = (recycler.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels).coerceAtLeast(1)
        return scrollDistance.toFloat() * config.webtoonPrefetchDepth / readerHeight
    }

    /** 单页约占几屏；未载入 profile 时保守按 1 屏。 */
internal fun WebtoonViewer.pageScreens(index: Int): Float {
        val profile = panelProfiles[index] ?: return 1f
        val readerHeight = (recycler.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels).coerceAtLeast(1)
        val heightPx = panelPageWidthPx().toFloat() * profile.height /
            WebtoonPanelDetector.PREVIEW_WIDTH
        return (heightPx / readerHeight).coerceIn(0.2f, 10f)
    }

    /** 以 [anchor] 为中心按累计页高向两侧扩到 [targetScreens]，返回含 end 的闭区间。 */
internal fun WebtoonViewer.panelRangeByScreens(anchor: Int, targetScreens: Float): Pair<Int, Int> {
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
internal fun WebtoonViewer.extendPanelRangeByScreens(forward: Boolean, targetScreens: Float): Pair<Int, Int> {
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
