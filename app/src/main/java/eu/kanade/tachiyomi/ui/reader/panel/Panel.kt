package eu.kanade.tachiyomi.ui.reader.panel

/**
 * Komiho: 一个分镜框。
 *
 * 坐标始终基于**最终显示内容**归一化到 `[0, 1]`。这样：
 * - 页面被旋转、缩放、拆分、合并之后不需要重新换算；
 * - 检测时的预览图分辨率与真正显示的位图分辨率可以不同；
 * - 双页拼接页也能用同一套坐标表达。
 */
data class Panel(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun isValid(): Boolean = width > 0.0001f && height > 0.0001f

    /** 四边等比例外扩，并夹在页面范围内。 */
    fun expand(fraction: Float): Panel {
        if (fraction <= 0f) return this
        val dx = width * fraction
        val dy = height * fraction
        return Panel(
            left = (left - dx).coerceAtLeast(0f),
            top = (top - dy).coerceAtLeast(0f),
            right = (right + dx).coerceAtMost(1f),
            bottom = (bottom + dy).coerceAtMost(1f),
        )
    }

    fun union(other: Panel): Panel = Panel(
        left = minOf(left, other.left),
        top = minOf(top, other.top),
        right = maxOf(right, other.right),
        bottom = maxOf(bottom, other.bottom),
    )

    fun containsCenterOf(other: Panel): Boolean =
        other.centerX in left..right && other.centerY in top..bottom

    fun intersectionArea(other: Panel): Float {
        val w = (minOf(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0f)
        val h = (minOf(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0f)
        return w * h
    }

    fun contains(other: Panel): Boolean =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

    fun containedFraction(inner: Panel): Float {
        if (inner.area <= 0f) return 0f
        return inner.intersectionArea(this) / inner.area
    }

    companion object {
        val FULL_PAGE = Panel(0f, 0f, 1f, 1f)
    }
}

/** 一页最终可导航的分镜结果。 */
data class PanelPage(
    val panels: List<Panel>,
    val pageWidth: Int,
    val pageHeight: Int,
    val reliable: Boolean,
) {
    val isUsable: Boolean get() = reliable && panels.size >= 2 && panels != listOf(Panel.FULL_PAGE)

    companion object {
        fun fullPage(pageWidth: Int = 0, pageHeight: Int = 0): PanelPage = PanelPage(
            panels = listOf(Panel.FULL_PAGE),
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            reliable = false,
        )
    }
}
