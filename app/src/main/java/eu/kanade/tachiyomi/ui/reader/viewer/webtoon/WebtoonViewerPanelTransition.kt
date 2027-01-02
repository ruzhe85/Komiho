package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.viewer.calculateChapterGap
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.system.EinkMotion
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

// Komiho (2027-01-02): P3 拆分第八步 —— 分镜切换动画与跨章过渡内容（只搬不改逻辑）。

internal fun WebtoonViewer.applyPendingPanelScrollY() {
        pendingPanelScrollY?.let { scrollY ->
            pendingPanelScrollY = null
            panelOverlay.restoreScrollY(scrollY)
        }
    }

    /** 条漫分镜动画独立于标准条漫：平移/覆盖复用页漫 400ms 缓动，缓出沿用条漫缓出曲线。 */
internal fun WebtoonViewer.panelSwitchAnimationSpec(): Pair<Int, Int> {
        val style = config.webtoonPanelAnimationStyle
        if (style == 0 || EinkMotion.isAnimationOff) return 0 to style
        val duration = if (style == ReaderPreferences.WEBTOON_PANEL_ANIMATION_EASE_OUT) {
            computeEaseOutDuration(panelOverlay.height.coerceAtLeast(1))
        } else {
            PANEL_TURN_DURATION_MS
        }
        return duration to style
    }

internal fun WebtoonViewer.shouldShowPanelChapterTransition(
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

internal fun WebtoonViewer.buildPanelTransitionContent(transition: ChapterTransition): WebtoonPanelTransitionContent {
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

