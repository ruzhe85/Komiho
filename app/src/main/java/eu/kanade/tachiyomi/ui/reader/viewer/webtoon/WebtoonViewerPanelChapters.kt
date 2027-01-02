package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage

// Komiho (2027-01-02): P3 拆分第五步 —— 分镜跨章续页/预加载（只搬不改逻辑）。

internal fun WebtoonViewer.panelNextChapterAfter(lastChapter: ReaderChapter): ReaderChapter? {
        val chapters = activity.viewModel.state.value.viewerChapters ?: return null
        val candidate = when {
            chapters.currChapter === lastChapter -> chapters.nextChapter
            chapters.prevChapter === lastChapter -> chapters.currChapter
            else -> chapters.nextChapter
        }
        return candidate?.takeIf { it !== lastChapter }
    }

internal fun WebtoonViewer.appendPanelChapter(chapterPages: List<ReaderPage>, allowPrefetch: Boolean): Boolean {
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

internal fun WebtoonViewer.appendLoadedNextPanelChapters(allowPrefetch: Boolean) {
        if (!panelModeActive || panelPages.isEmpty()) return
        val lastChapter = panelPages.last().chapter
        val next = panelNextChapterAfter(lastChapter) ?: return
        if (panelPages.any { it.chapter === next }) return
        val pages = next.pages ?: return
        appendPanelChapter(pages, allowPrefetch)
    }

    /** 接近当前已加载章节末尾时预加载下一话，实现分镜模式下的无缝续章。 */
internal fun WebtoonViewer.maybePreloadNextPanelChapter() {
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
