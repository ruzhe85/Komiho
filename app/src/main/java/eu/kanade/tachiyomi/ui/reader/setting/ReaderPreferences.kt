package eu.kanade.tachiyomi.ui.reader.setting

import android.graphics.Color
import android.graphics.ColorMatrix
import android.os.Build
import androidx.compose.ui.graphics.BlendMode
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerConfig
import eu.kanade.tachiyomi.util.waifu2x.AiUpscaleModel
import eu.kanade.tachiyomi.util.waifu2x.UpscaleModelRegistry
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.core.common.preference.getEnumSet
import tachiyomi.i18n.MR
import tachiyomi.i18n.sy.SYMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReaderPreferences(
    preferenceStore: PreferenceStore,
) {

    // region General

    // SY -->
    val pageTransitionsPager: Preference<Boolean> = preferenceStore.getBoolean("pref_enable_transitions_pager_key", true)

    /**
     * Komiho: 页漫「覆盖翻页」。开启后换页不再是两页一起平移，而是当前页原地不动、
     * 下一页从一侧滑上来把它盖住（见 `PageFlipController`）。默认关 —— 保持原有滑移行为。
     *
     * 从属于 [pageTransitionsPager]（总开关），且 E-Ink 关动画时由
     * `PagerConfig.pageSlideAnimationsEnabled` 一并闸掉，这里不需要重复处理。
     */
    val pageFlipAnimation: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_page_flip_animation",
        false,
    )

    /**
     * Komiho: 点击 / 按键翻一页的**实际时长**（毫秒）。
     *
     * 平移与覆盖都由叠加层播放，所以这一个值同时决定两者。
     * 可选 100 ~ 500（步进 50），默认 500 —— 与「拖动后抬手」的结算时长一致。
     *
     * 目前为了找最佳手感暂时做成可调，定值后可把滑条撤掉、只留这个偏好。
     */
    // Komiho (2026-10-25): 「点击翻页时长」已定为常量 400ms（见 PagerConfig.pageFlipDurationMs），
    // 不再做成可调项 —— 滑条会让人反复怀疑「是不是没调对」，而它与拖动结算同量级即可。
    // 旧的 pref_page_flip_speed 保留在存量数据里但不再读取。

    /**
     * Komiho: 页漫翻页方式。
     *
     * - 0 = 平移（两页并排滑动，最朴素）
     * - 1 = 覆盖（当前页不动，新页压上来）
     * - 2 = 翻书（当前页沿折线卷走，露出下一页）
     *
     * 默认 0；老版本只有「覆盖」开关，见 [PagerConfig] 里的迁移。
     */
    val pageTurnStyle: Preference<Int> = preferenceStore.getInt("pref_page_turn_style", 0)

    /**
     * Komiho: 页漫双击缩放。
     *
     * 关闭后点击翻页没有「等双击判定」这一段 —— 抬手即派发点击，动画立刻启动。
     * 代价是双击不再放大（默认开，保持既有行为）。
     */
    val pagedDoubleTapZoom: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_paged_double_tap_zoom",
        true,
    )

    val pageTransitionsWebtoon: Preference<Boolean> = preferenceStore.getBoolean("pref_enable_transitions_webtoon_key", true)

    // Komiho: 条页点击滚屏的第二套动画（ComicScreen 手感：五次方减速 + 时长按距离算）。
    // 与 pageTransitionsWebtoon 互斥（UI 层保证两个开关互关）；默认关闭，保持 v1 行为不变。
    val pageTransitionsWebtoonV2: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_enable_transitions_webtoon_v2_key",
        false,
    )

    // Komiho: v2 的速度档位 = 每屏基准时长（ms，越小越快）。
    // ComicScreen 反编译得出的基准 300 实测明显偏拖，故做成四档可调。
    val pageTransitionsV2Speed: Preference<Int> = preferenceStore.getInt(
        "pref_page_transitions_v2_speed",
        PAGE_TRANSITIONS_V2_SPEED_DEFAULT,
    )
    // SY <--

    val flashOnPageChange: Preference<Boolean> = preferenceStore.getBoolean("pref_reader_flash", false)

    val flashDurationMillis: Preference<Int> = preferenceStore.getInt("pref_reader_flash_duration", MILLI_CONVERSION)

    val flashPageInterval: Preference<Int> = preferenceStore.getInt("pref_reader_flash_interval", 1)

    val flashColor: Preference<FlashColor> = preferenceStore.getEnum("pref_reader_flash_mode", FlashColor.BLACK)

    val doubleTapAnimSpeed: Preference<Int> = preferenceStore.getInt("pref_double_tap_anim_speed", 500)

    /**
     * Komiho: 阅读器状态行总开关（issue #20 之前是「显示页码」，存储键沿用，
     * 老用户原来的开关值直接生效）。开启后由 [statusItems] 决定显示哪些项及其顺序。
     */
    val showReaderStatusBar: Preference<Boolean> = preferenceStore.getBoolean("pref_show_page_number_key", true)

    /**
     * Komiho (issue #20): 状态行显示项，**逗号分隔的枚举名，列表顺序即显示顺序**
     * （顺序由设置页 chip 的选择先后决定，不是枚举声明顺序）。默认只显示页码。
     */
    val statusItems: Preference<String> =
        preferenceStore.getString("pref_reader_status_items", StatusItem.PAGE_NUMBER.name)

    /**
     * Komiho: 状态行位置（左下 / 居中 / 右下），默认居中。
     * 对整行生效，与具体显示哪几项无关。
     */
    val pageNumberPosition: Preference<PageNumberPosition> =
        preferenceStore.getEnum("pref_page_number_position", PageNumberPosition.CENTER)

    val verticalNavigator: Preference<Set<ReadingMode>> = preferenceStore.getEnumSet(
        "pref_vertical_navigator",
        emptySet(),
    )

    val verticalNavigatorOnLeft: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_vertical_navigator_on_left",
        false,
    )

    val verticalNavigatorHeight: Preference<Int> = preferenceStore.getInt(
        "pref_vertical_navigator_height",
        65,
    )

    val showReadingMode: Preference<Boolean> = preferenceStore.getBoolean("pref_show_reading_mode", true)

    val fullscreen: Preference<Boolean> = preferenceStore.getBoolean("fullscreen", true)

    val drawUnderCutout: Preference<Boolean> = preferenceStore.getBoolean("cutout_short", true)

    val keepScreenOn: Preference<Boolean> = preferenceStore.getBoolean("pref_keep_screen_on_key", false)

    val defaultReadingMode: Preference<Int> = preferenceStore.getInt(
        "pref_default_reading_mode_key",
        ReadingMode.RIGHT_TO_LEFT.flagValue,
    )

    val defaultOrientationType: Preference<Int> = preferenceStore.getInt(
        "pref_default_orientation_type_key",
        ReaderOrientation.FREE.flagValue,
    )

    val webtoonDoubleTapZoomEnabled: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_enable_double_tap_zoom_webtoon",
        true,
    )

    val imageScaleType: Preference<Int> = preferenceStore.getInt("pref_image_scale_type_key", 1)

    val zoomStart: Preference<Int> = preferenceStore.getInt("pref_zoom_start_key", 1)

    val readerTheme: Preference<Int> = preferenceStore.getInt("pref_reader_theme_key", 1)

    /**
     * Komiho: **实际生效**的阅读背景。E-Ink 模式下恒为白。
     *
     * 开关本身会把偏好写成 [ReaderTheme.WHITE]（见 `EinkReaderDefaults`，并备份用户原值），
     * 这里再兜一道：存量数据、或模式在阅读器打开期间被切走，都不会让墨水屏出现黑底/纸纹。
     * 渲染侧一律读这个值，设置项仍然读写 [readerTheme]。
     */
    val effectiveReaderTheme: Int
        get() = if (Injekt.get<UiPreferences>().isEinkModeActive) ReaderTheme.WHITE else readerTheme.get()

    val alwaysShowChapterTransition: Preference<Boolean> = preferenceStore.getBoolean(
        "always_show_chapter_transition",
        true,
    )

    val cropBorders: Preference<Boolean> = preferenceStore.getBoolean("crop_borders", false)

    val navigateToPan: Preference<Boolean> = preferenceStore.getBoolean("navigate_pan", true)

    /**
     * Komiho: 分镜阅读（测试）。
     *
     * 只对左右翻页的 Paged 阅读器生效。开启后点击优先逐格推进，检测失败/不可靠则静默退回
     * 整页阅读；绝不因为检测失败挡住翻页。
     */
    val panelReading: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_panel_reading_test",
        false,
    )

    /** Komiho: 条漫分镜阅读（独立于页漫分镜开关）：按白色间隔切分条漫，逐格阅读。 */
    val webtoonPanelReading: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_webtoon_panel_reading_test",
        false,
    )

    /** Komiho: 条漫分镜阅读的独立动画样式（0=关闭 / 1=平移 / 2=覆盖 / 3=缓出）。 */
    val webtoonPanelAnimation: Preference<Int> = preferenceStore.getInt(
        "pref_webtoon_panel_animation",
        WEBTOON_PANEL_ANIMATION_SLIDE,
    )

    /** Komiho: 分镜排列策略（0 = 自动 / 1 = 普通页漫逐行 / 2 = 四格竖列）。 */
    val panelOrderingMode: Preference<Int> = preferenceStore.getInt(
        "pref_panel_ordering_mode",
        0,
    )

    /** Komiho: 新页分镜预览。开启时进入新页先显示整页分镜框，关闭后直接进入第一个分镜。 */
    val panelPreview: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_panel_preview",
        true,
    )

    /**
     * Komiho: 「自动放大跨页扫描」。
     *
     * 默认关闭（2026-12-01）。跨页扫描只能靠宽高比猜：A4 横单页（1.414）与 A4 双页（1.414）、
     * 3:2 横单页（1.5）与 3:4 双页（1.5）比例完全相同，阈值无法区分，边界附近会把单页横图
     * 二次放大并裁边（"适应屏幕"先完整显示、500ms 后又放大）。功能保留，需要的用户可手动开启；
     * 手动「适应宽度/适应高度」与双击放大始终可用。
     */
    val landscapeZoom: Preference<Boolean> = preferenceStore.getBoolean("landscape_zoom", false)

    val cropBordersWebtoon: Preference<Boolean> = preferenceStore.getBoolean("crop_borders_webtoon", false)

    /**
     * Komiho (2026-10-06): 深度裁剪边缘 —— 全局开关，跟随上面三个裁边开关生效。
     * image-decoder 的裁边按整行/列扫描、容差极低（0.125%），角落一个小水印/页码就足够
     * 让整条边放弃裁切；加强模式把「这条线算有内容」的占比阈值提到 10%（见 fork 的
     * aggressiveFilledRatioLimit），边界穿过水印笔画落到真正的面板边框线上。
     * 变更进 [enhancementCacheKey] 指纹（prepared cache / webtoon 指纹自动失效）。
     */
    val cropBordersAggressive: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_crop_borders_aggressive",
        false,
    )

    val webtoonSidePadding: Preference<Int> = preferenceStore.getInt("webtoon_side_padding", WEBTOON_PADDING_MIN)

    val readerHideThreshold: Preference<ReaderHideThreshold> = preferenceStore.getEnum(
        "reader_hide_threshold",
        ReaderHideThreshold.LOW,
    )

    val folderPerManga: Preference<Boolean> = preferenceStore.getBoolean("create_folder_per_manga", false)

    val skipRead: Preference<Boolean> = preferenceStore.getBoolean("skip_read", false)

    val skipFiltered: Preference<Boolean> = preferenceStore.getBoolean("skip_filtered", true)

    val skipDupe: Preference<Boolean> = preferenceStore.getBoolean("skip_dupe", false)

    val webtoonDisableZoomOut: Preference<Boolean> = preferenceStore.getBoolean("webtoon_disable_zoom_out", false)

    // endregion

    // region Split two-page spread

    val dualPageSplitPaged: Preference<Boolean> = preferenceStore.getBoolean("pref_dual_page_split", false)

    val dualPageInvertPaged: Preference<Boolean> = preferenceStore.getBoolean("pref_dual_page_invert", false)

    val dualPageSplitWebtoon: Preference<Boolean> = preferenceStore.getBoolean("pref_dual_page_split_webtoon", false)

    val dualPageInvertWebtoon: Preference<Boolean> = preferenceStore.getBoolean("pref_dual_page_invert_webtoon", false)

    val dualPageRotateToFit: Preference<Boolean> = preferenceStore.getBoolean("pref_dual_page_rotate", false)

    val dualPageRotateToFitInvert: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_dual_page_rotate_invert",
        false,
    )

    val dualPageRotateToFitWebtoon: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_dual_page_rotate_webtoon",
        false,
    )

    val dualPageRotateToFitInvertWebtoon: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_dual_page_rotate_invert_webtoon",
        false,
    )

    // endregion

    // region Color filter

    val customBrightness: Preference<Boolean> = preferenceStore.getBoolean("pref_custom_brightness_key", false)

    val customBrightnessValue: Preference<Int> = preferenceStore.getInt("custom_brightness_value", 0)

    val colorFilter: Preference<Boolean> = preferenceStore.getBoolean("pref_color_filter_key", false)

    val colorFilterValue: Preference<Int> = preferenceStore.getInt("color_filter_value", 0)

    val colorFilterMode: Preference<Int> = preferenceStore.getInt("color_filter_mode", 0)

    val grayscale: Preference<Boolean> = preferenceStore.getBoolean("pref_grayscale", false)

    val invertedColors: Preference<Boolean> = preferenceStore.getBoolean("pref_inverted_colors", false)

    // SY --> Komiho: 图像调节（亮度 / 对比度 / 伽马）—— 与上面的「屏幕亮度」「色彩滤镜」并列的
    // 三条独立滤镜。亮度/对比度走显示层 ColorMatrix（所有版本可用），伽马走 RuntimeShader
    // （Android 12+），因此只有伽马在低版本置灰。
    val brightnessFilter: Preference<Boolean> = preferenceStore.getBoolean("pref_brightness_filter", false)

    /** 图像亮度，−100…100（0 = 不调整）。 */
    val brightnessFilterValue: Preference<Int> = preferenceStore.getInt("brightness_filter_value", 0)

    val contrastFilter: Preference<Boolean> = preferenceStore.getBoolean("pref_contrast_filter", false)

    /** 图像对比度，−100…100（0 = 不调整，以 128 为轴）。 */
    val contrastFilterValue: Preference<Int> = preferenceStore.getInt("contrast_filter_value", 0)

    val gammaFilter: Preference<Boolean> = preferenceStore.getBoolean("pref_gamma_filter", false)

    /** 伽马，40…250 = 0.40…2.50（100 = 1.00，即不调整）。 */
    val gammaFilterValue: Preference<Int> = preferenceStore.getInt("gamma_filter_value", 100)

    /**
     * Komiho: 当前生效的伽马（未启用或中性返回 null）。
     *
     * 12+ 的显示层 shader 与 12 以下的解码期 LUT 都从这里取值 —— 「是否启用 / 是否中性」
     * 只在这一处判断，避免两套路径各写一遍、日后改了这头忘了那头。
     */
    fun gammaValueOrNull(): Float? {
        if (!gammaFilter.get()) return null
        val raw = gammaFilterValue.get().coerceIn(40, 250)
        return if (raw == 100) null else raw / 100f
    }
    // SY <--

    // endregion

    // region Controls

    val readWithLongTap: Preference<Boolean> = preferenceStore.getBoolean("reader_long_tap", true)

    val readWithVolumeKeys: Preference<Boolean> = preferenceStore.getBoolean("reader_volume_keys", false)

    val readWithVolumeKeysInverted: Preference<Boolean> = preferenceStore.getBoolean(
        "reader_volume_keys_inverted",
        false,
    )

    val navigationModePager: Preference<Int> = preferenceStore.getInt("reader_navigation_mode_pager", 0)

    val navigationModeWebtoon: Preference<Int> = preferenceStore.getInt("reader_navigation_mode_webtoon", 0)

    val pagerNavInverted: Preference<TappingInvertMode> = preferenceStore.getEnum(
        "reader_tapping_inverted",
        TappingInvertMode.NONE,
    )

    val webtoonNavInverted: Preference<TappingInvertMode> = preferenceStore.getEnum(
        "reader_tapping_inverted_webtoon",
        TappingInvertMode.NONE,
    )

    // MihonSY -->
    val webtoonTapScrollDistance: Preference<Int> = preferenceStore.getInt(
        "webtoon_tap_scroll_distance",
        WEBTOON_TAP_SCROLL_DISTANCE_DEFAULT,
    )

    val webtoonTapScrollDuration: Preference<Int> = preferenceStore.getInt(
        "webtoon_tap_scroll_duration",
        WEBTOON_TAP_SCROLL_DURATION_DEFAULT,
    )

    val webtoonOriginalSize: Preference<Boolean> = preferenceStore.getBoolean(
        "webtoon_original_size",
        false,
    )

    // Komiho: webtoon 预取深度（extra layout space 倍数）。1 = 当前行为（约 1 屏），
    // 2/3 = 加大预取、提前解码后续页面，缓解 NPU 增强时的黑屏间隙。默认 1（原版）。
    val webtoonPrefetchDepth: Preference<Int> = preferenceStore.getInt(
        "webtoon_prefetch_depth",
        WEBTOON_PREFETCH_DEPTH_DEFAULT,
    )

    // MihonSY image enhancement -->
    /** 0 = Off, 1 = Anime4K (disabled), 2 = Lanczos3, 3 = Catmull-Rom, 4 = Spline36 (disabled),
     *  5 = AI upscale (Komiho: ncnn + Vulkan, fixed 2x model).
     *  Single selector so the algorithms never conflict. Anime4K/Spline36 are retained
     *  in the index map for backward-compatible stored values but excluded from the build. */
    val enhancementMode: Preference<Int> = preferenceStore.getInt("pref_enhancement_mode", 0)

    // MihonSY: Anime4K disabled — preference retained for stored-value compatibility only.
    // val anime4kMode: Preference<Int> = preferenceStore.getInt("pref_anime4k_mode", 0) // 0 Fast, 1 High, 2 Ultra

    /**
     * CPU 重采样档（增强模式 2 = Lanczos3 / 3 = Catmull-Rom）的倍率：150/200/300。
     *
     * Komiho (2026-10-25): **只服务这两个显式 CPU 档**。GPU / NPU 模型不再降级到 CPU
     * Lanczos（那条兜底已删除），所以它不再参与 AI 模型的失败路径。
     */
    val lanczosScale: Preference<Int> = preferenceStore.getInt("pref_lanczos_scale", 200)

    /**
     * Komiho: tile edge (px) for the AI upscaler — forwarded to the native `tilesize` via
     * `nativeUpdatePerformanceConfig`. Only affects AI upscale (mode 5).
     *
     * 默认 192（2026-10-01 由 128 上调）。**实测成本模型**：单页耗时正比于
     * `ceil(w/t) * ceil(h/t) * (t + 2*prepadding)^2`，也就是「加了 padding 的总像素数」；
     * 每像素成本几乎与 t 无关（0.79~0.98 ns/px，t 越大反而越省）。所以最优 t 完全取决于
     * **图片尺寸除以 t 的余数**，没有任何档位普遍最优。四个内置档在两类真实页面上的总像素：
     *
     * | t   | 1099x1600 | 1445x2048 |
     * |-----|-----------|-----------|
     * | 96  | 2.74M     | 4.74M     |
     * | 128 | 2.56M     | 4.21M     |  ← 原默认：两列都是最差
     * | 192 | **2.43M** | 3.96M     |
     * | 256 | 2.67M     | **3.66M** |
     *
     * 192 在两类页面上都接近最优（1099x1600 命中；1445x2048 只比 256 差 8%），峰值显存也比
     * 256 低，故取作默认。要更准只能按 `w/h` 自动选 t（闭式、零成本），留给后续。
     *
     * 代价：tile 越大，单片中间量按平方涨（`(t + 2*prepadding)` 输入、`t*scale` 输出），
     * 峰值显存随之上升；`MAX_TILE_SIZE = 256` 的上限维持不变。
     */
    val aiTileSize: Preference<Int> = preferenceStore.getInt("pref_ai_tile_size", 192)

    /**
     * Komiho: which AI model the upscaler runs (a built-in [AiUpscaleModel] or a model
     * delivered by an installed plugin APK, see [UpscaleModelRegistry]).
     *
     * Stored as the model's stable string id, not an index — adding or reordering catalogue
     * entries must never remap an existing install's choice. Unknown ids (dropped model,
     * uninstalled plugin) fall back to [AiUpscaleModel.Default].
     */
    val aiModelId: Preference<String> = preferenceStore.getString(
        "pref_ai_model_id",
        AiUpscaleModel.Default.id,
    )

    /**
     * Komiho: 漫画降噪总开关（CPU Guided Filter）。
     * 0=关 1=开启（固定强档 radius/eps=12/64，预平滑后平坦区 a≈0.03 近全平但保线稿）。
     * 对所有增强模式（Lanczos3 / Catmull-Rom / AI）生效；**默认关** —— 先人工对比验证
     * 「降噪 + 超分是否值得」再考虑改默认。
     * （曾用 Fast NLM：3.1MP 实测单页 ~11s，判定不可行已删，见 guided.cpp 头注释。）
     */
    val denoiseLevel: Preference<Int> = preferenceStore.getInt("pref_denoise_level", 0)

    /**
     * Komiho (2026-09-26): 放开 AI 尺寸门控。默认关——r≤1（图已 ≥ 屏幕）的源图跳过 AI；
     * 开启后这类图也跑 AI（扫描质量差、需要 AI 补细节的场景），同时解码/预缩目标从视图
     * 尺寸放宽到 2048 上限，AI 才有真实细节可补。OOM 防护不依赖此开关：enhance() 里的
     * MP 输出门（MihonSyEnhancer.MAX_ENHANCE_OUTPUT_PIXELS = 36MP；AI 固定 2x，即输入面积
     * >9MP 照样 skip）始终生效，除非另开 [aiSegmentLongStrip] 让超长条漫分段增强（上限 64MP）。
     * 变更进 [enhancementCacheKey] 指纹。
     */
    val aiBypassFitGate: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_bypass_fit_gate", false)

    /**
     * Komiho (2026-09-30): AI 面积回缩（防摩尔纹）。AI 2x 输出相对显示区缩比 < 0.85 时，
     * 用高斯核（σ 随强度档走、支撑窗随缩比放大）压回显示带通再交 SSIV。根因：SSIV 对
     * bitmap 源是非瓦片整图双线性缩小、无低通，AI 2x 的高频网点与屏幕像素网格拍频出摩尔纹。
     * 只对 mode 5 生效（含引擎失败回落 Lanczos 的页）；webtoon 原始尺寸模式（1:1 显示）不触发。
     * 变更进 [enhancementCacheKey]。
     *
     * Komiho (2027-01-01): 默认改为开（原为关，真机 A/B 后定案）。关闭路径 = AI 2x 结果
     * 交 SSIV 双线性无低通缩小，网点必然混叠出摩尔纹，属已知缺陷行为，不再作为默认；
     * 回缩核改为线性光计算（见 lanczos3.cpp case 5）后开启路径质量严格占优，剩余代价
     * （线稿轻度柔化）由 AI 2x 预锐化与强度档覆盖。开关保留作低配机逃生舱，不删。
     */
    val aiAreaDownscale: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_area_downscale", true)

    /**
     * Komiho (2026-10-01): 滤波强度档（%）：100=中（σ=0.5，积分窗 ~4.6 源像素 @0.655 缩比）、
     * 150=强（σ=0.75，~7px）。第一版软边 box 窗口仅 ~1.5px，盖不住 AI 2x 后 6~16px 的网点
     * 晶格周期、残留低频云纹（真机 0.655 缩比实测）——换高斯核（σ 随此档走）后由用户按网点
     * 粗细调档：强档灰度均匀但线稿更软。变更进 [enhancementCacheKey]。
     */
    val aiAreaDownscaleStrength: Preference<Int> = preferenceStore.getInt("pref_ai_area_downscale_strength", 100)

    /**
     * Komiho (2026-12-29): 超长条漫分段增强（绕开 36MP 整图输出门）。
     *
     * 默认关。开启后，**仅**当 AI 档（mode 5）、长条条漫（高/宽 > 2.5）、整图 2x 输出
     * 超过 36MP 输出门但不超过 64MP 时，按段喂引擎后拼回并按 36MP 做整图回缩（最终位图
     * 过大超过 Android 硬件 Canvas 单张位图绘制上限会崩溃，见 `MihonSyEnhancer` 的分段
     * 增强分支）；普通页与未超限条漫完全走原路径。只解锁 MP
     * 输出门，不绕过解码侧 fit gate（r≤1 仍需 [aiBypassFitGate]）。变更进 [enhancementCacheKey] 指纹。
     */
    val aiSegmentLongStrip: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_segment_long_strip", false)

    // Komiho (2026-10-03): 每个增强方式各自的「最后一次选择」。
    // 一级列表在**非当前方式**的行上也显示它们（此前只显示占位符「—」），这样「切回去会得到
    // 什么」一眼可见。三者与 enhancementMode / aiModelId 相互独立 —— 切换方式不会抹掉别的
    // 方式的记忆。
    //
    // 旧的 enhancementLastMode（单一档位值）已删除：它被 setEnhancementMode 每次覆盖，本来就
    // 当不了「按方式记忆」；它唯一的作用（恢复 CPU 档位）由下面的 enhancementLastCpuMode 接管。

    /** CPU 上次选的算法：2 = Lanczos3，3 = Catmull-Rom。 */
    val enhancementLastCpuMode: Preference<Int> = preferenceStore.getInt("pref_enhancement_last_cpu_mode", 2)

    /**
     * GPU（Vulkan）上次选的模型 id；空 = 从未按「按后端记忆」记过（2026-10-03 之前的存量
     * 选择只写在 aiModelId 里），界面回落到当前生效的 Vulkan 模型。不能用内置默认 id 当
     * 默认值 —— 那会让存量用户的 GPU 行小字显示成首个模型，与实际生效的已选模型对不上。
     */
    val enhancementLastGpuModelId: Preference<String> = preferenceStore.getString(
        "pref_enhancement_last_gpu_model_id",
        "",
    )

    /** NPU（HTP）上次选的模型 id；空 = 从未选过，界面回落到本机可用列表的第一个。 */
    val enhancementLastNpuModelId: Preference<String> = preferenceStore.getString(
        "pref_enhancement_last_npu_model_id",
        "",
    )

    /** Independent toggle: show the bottom-left enhancement status overlay (elapsed seconds / OK). */
    val showEnhancementStatus: Preference<Boolean> = preferenceStore.getBoolean("pref_show_enhancement_status", false)

    /**
     * Komiho (2026-11-07): QNN/HTP 功耗档 —— 0 = 性能（Burst，即改造前的固定行为）、
     * 1 = 平衡（对应高通 BALANCED 档：NOM_PLUS/NOM_PLUS）。只对骁龙 QNN 路径生效
     * （MTK LiteRT 没有对应接口）。
     *
     * 档位对齐高通的划分：BURST=MAX、SUSTAINED_HIGH/HIGH=TURBO、BALANCED=NOM_PLUS、
     * LOW_BALANCED=NOM、POWER_SAVER=SVS。实测 TURBO 与 MAX 几乎同频（只差 10%），
     * 真正的落差从 NOM_PLUS 开始，所以中间不再单独留档。
     *
     * 不进 [enhancementCacheKey]：它只影响推理速度与发热，不改变任何像素，
     * 加进去会让切档白白丢掉已缓存的增强图。
     */
    val qnnPowerMode: Preference<Int> = preferenceStore.getInt("pref_qnn_power_mode", 0)

    /**
     * Komiho (2026-09-19): fingerprint of every preference that changes the **rendered result**
     * of enhancement.
     *
     * Cached artefacts — the pager's prepared pages and its "this pair is already rendered"
     * guard — used to be validated against [enhancementMode] alone. So switching the AI model,
     * the resampler scale, the AI tile size or border cropping kept the old bitmap on screen
     * until the LRU evicted it (users had to leave the chapter or keep scrolling to see the new
     * setting). Comparing this key instead makes a change take effect on the next page render.
     *
     * Only settings that change the **pixels** belong here: [showEnhancementStatus] and the
     * prefetch-depth knobs must NOT be added, otherwise toggling them would throw away work.
     */
    fun enhancementCacheKey(): String = buildString {
        append(enhancementMode.get())
        append('|').append(lanczosScale.get())
        append('|').append(aiModelId.get())
        append('|').append(aiTileSize.get())
        append('|').append(denoiseLevel.get())
        append('|').append(if (aiBypassFitGate.get()) 1 else 0)
        append('|').append(if (aiAreaDownscale.get()) 1 else 0)
        append('|').append(aiAreaDownscaleStrength.get())
        // Komiho: 超长条漫分段增强会改变像素（绕开 36MP 门），必须进指纹。
        append('|').append(if (aiSegmentLongStrip.get()) 1 else 0)
        append('|').append(cropBorders.get())
        append('|').append(cropBordersWebtoon.get())
        // Komiho: 深度裁剪边缘改变裁切结果（像素），必须进指纹。
        append('|').append(cropBordersAggressive.get())
        // Komiho: E-Ink 灰阶化会改变**像素**，所以必须进指纹 —— 否则改了灰阶设置后，
        // pager 的 prepared pages 与 holder 的「这一对页已渲染」守卫都还认旧设置，
        // 用户得退出重进或一直划动才看到变化（与上面几个 AI 档位是同一个道理）。
        val einkPrefs = Injekt.get<UiPreferences>()
        append('|').append(if (einkPrefs.isEinkGrayscaleActive) 1 else 0)
        append('|').append(einkPrefs.einkGrayLevelsOrDefault())
        append('|').append(if (einkPrefs.einkKeepColorPages.get()) 1 else 0)
        // Komiho: 12 以下的伽马走解码期 LUT，会改变像素 → 必须进指纹；
        // 12+ 由显示层 shader 做，像素不变，不进指纹（否则改伽马会白扔已解码的页）。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            append('|').append(gammaValueOrNull() ?: 1f)
        }
    }
    // MihonSY image enhancement <--
    // MihonSY <--

    val showNavigationOverlayNewUser: Preference<Boolean> = preferenceStore.getBoolean(
        "reader_navigation_overlay_new_user",
        true,
    )

    val showNavigationOverlayOnStart: Preference<Boolean> = preferenceStore.getBoolean(
        "reader_navigation_overlay_on_start",
        false,
    )

    // endregion

    // SY -->

    val readerThreads: Preference<Int> = preferenceStore.getInt("eh_reader_threads", 2)

    val readerInstantRetry: Preference<Boolean> = preferenceStore.getBoolean("eh_reader_instant_retry", true)

    val aggressivePageLoading: Preference<Boolean> = preferenceStore.getBoolean("eh_aggressive_page_loading", false)

    val cacheSize: Preference<String> = preferenceStore.getString("eh_cache_size", "75")

    val autoscrollInterval: Preference<Float> = preferenceStore.getFloat("eh_util_autoscroll_interval", 3f)

    val smoothAutoScroll: Preference<Boolean> = preferenceStore.getBoolean("smooth_auto_scroll", true)

    val preserveReadingPosition: Preference<Boolean> = preferenceStore.getBoolean("eh_preserve_reading_position", false)

    val preloadSize: Preference<Int> = preferenceStore.getInt("eh_preload_size", 10)

    val useAutoWebtoon: Preference<Boolean> = preferenceStore.getBoolean("eh_use_auto_webtoon", true)

    val continuousVerticalTappingByPage: Preference<Boolean> = preferenceStore.getBoolean("continuous_vertical_tapping_by_page", false)

    val cropBordersContinuousVertical: Preference<Boolean> = preferenceStore.getBoolean("crop_borders_continues_vertical", false)

    val readerBottomButtons: Preference<Set<String>> = preferenceStore.getStringSet("reader_bottom_buttons", ReaderBottomButton.BUTTONS_DEFAULTS)

    private val panelReadingButtonAdded: Preference<Boolean> = preferenceStore.getBoolean("pref_panel_reading_button_added", false)
    private val webtoonPanelReadingButtonAdded: Preference<Boolean> =
        preferenceStore.getBoolean("pref_webtoon_panel_reading_button_added", false)

    init {
        // 老版本已保存的自定义底部按钮集合不会自动包含新按钮；一次性补入，之后用户仍可自行关闭。
        if (!panelReadingButtonAdded.get()) {
            val current = readerBottomButtons.get()
            if (ReaderBottomButton.PanelReadingPager.value !in current) {
                readerBottomButtons.set(current + ReaderBottomButton.PanelReadingPager.value)
            }
            panelReadingButtonAdded.set(true)
        }
        if (!webtoonPanelReadingButtonAdded.get()) {
            val current = readerBottomButtons.get()
            if (ReaderBottomButton.PanelReadingWebtoon.value !in current) {
                readerBottomButtons.set(current + ReaderBottomButton.PanelReadingWebtoon.value)
            }
            webtoonPanelReadingButtonAdded.set(true)
        }
    }

    val pageLayout: Preference<Int> = preferenceStore.getInt("page_layout", PagerConfig.PageLayout.AUTOMATIC)

    /**
     * Komiho：分页阅读的「预载页数」= ViewPager 离屏缓冲（当前页**前后各保留几页**）。
     *
     * 默认 [PagerConfig.OffscreenPages.DEFAULT]（1，保守、最省内存）。调大能让连翻 / 跳页更"即出"，
     * 代价是每档约多 2 页**已解码的增强位图**（双页一跨页增强后 4016×2880 ≈ 46MB），以及每页
     * 一次**推测性**的 GPU 推理（引擎只有一个、串行）。稳态阅读（每页停留 > 渲染耗时）看不出差别。
     */
    val pagerOffscreenLimit: Preference<Int> =
        preferenceStore.getInt("pref_pager_offscreen_limit", PagerConfig.OffscreenPages.DEFAULT)

    val invertDoublePages: Preference<Boolean> = preferenceStore.getBoolean("invert_double_pages", false)

    val centerMarginType: Preference<Int> = preferenceStore.getInt("center_margin_type", PagerConfig.CenterMarginType.NONE)

    val archiveReaderMode: Preference<Int> = preferenceStore.getInt("archive_reader_mode", ArchiveReaderMode.LOAD_FROM_FILE)
    // SY <--

    enum class FlashColor {
        BLACK,
        WHITE,
        WHITE_BLACK,
    }

    /** Komiho: 状态行位置（左下 / 居中 / 右下）—— 对页码 / 时间 / 电量整行生效。 */
    enum class PageNumberPosition(val titleRes: StringResource) {
        LEFT(MR.strings.page_number_position_left),
        CENTER(MR.strings.page_number_position_center),
        RIGHT(MR.strings.page_number_position_right),
    }

    /**
     * Komiho: 状态行可显示项。
     *
     * 选中项的**列表顺序**就是显示顺序（从左到右）；枚举声明顺序只用于设置页里
     * 「未选中 chip」的排列。
     */
    enum class StatusItem(val titleRes: StringResource) {
        PAGE_NUMBER(MR.strings.pref_status_item_page),
        BATTERY(MR.strings.pref_status_item_battery),
        CLOCK(MR.strings.pref_status_item_clock),
        ENHANCE_STATUS(MR.strings.pref_status_item_enhance),
    }

    enum class TappingInvertMode(
        val titleRes: StringResource,
        val shouldInvertHorizontal: Boolean = false,
        val shouldInvertVertical: Boolean = false,
    ) {
        NONE(MR.strings.tapping_inverted_none),
        HORIZONTAL(MR.strings.tapping_inverted_horizontal, shouldInvertHorizontal = true),
        VERTICAL(MR.strings.tapping_inverted_vertical, shouldInvertVertical = true),
        BOTH(MR.strings.tapping_inverted_both, shouldInvertHorizontal = true, shouldInvertVertical = true),
    }

    enum class ReaderHideThreshold(val threshold: Int) {
        HIGHEST(5),
        HIGH(13),
        LOW(31),
        LOWEST(47),
    }

    object ArchiveReaderMode {
        const val LOAD_FROM_FILE = 0
        const val LOAD_INTO_MEMORY = 1
        const val CACHE_TO_DISK = 2
    }

    /**
     * Komiho: 阅读器背景档位（`pref_reader_theme_key`）。
     *
     * 羊皮纸/牛皮纸是「纸化」档位而非纯衬底：除容器贴纸纹 drawable 外，
     * 页面还会过一层 [buildPaperMatrix] 纸色滤镜（见 `ReaderActivity.setLayerPaint`），
     * 白场漫画的纸面变为纸色，与容器衬底同色衔接。
     *
     * 档位 4 复用历史值安全：Migration 18（RemoveOldReaderThemeMigration）已把旧值 4
     * 一次性迁移为 3，之后不会再有用户持有旧 4。
     *
     * [AUTOMATIC] 已从设置入口隐藏（底层智能取色逻辑保留），存量用户由 App 启动时的
     * 幂等收敛一次性迁到 [BLACK]；正常流程不会再有人选到它。
     */
    object ReaderTheme {
        const val WHITE = 0
        const val BLACK = 1
        const val GRAY = 2

        /** @suppress 已隐藏：不再出现在设置入口，存量值已收敛到 [BLACK]。 */
        const val AUTOMATIC = 3
        const val PARCHMENT = 4
        const val KRAFT = 5

        /**
         * 纸化档位参数：
         * - [whiteColor]：纸色（白场映射目标，须与纸纹 PNG 均值一致，页面与 letterbox 才能同色衔接）；
         * - [blackColor]：暖深色（黑场映射目标）；
         * - [chromaKeep]：彩度保留系数，彩色像素保留的原始彩度比例。
         */
        data class PaperStyle(val whiteColor: Int, val blackColor: Int, val chromaKeep: Float)

        /** 羊皮纸：纸档推荐默认。纸色 = 纸纹 webp 实测均值，页面与 letterbox 才能同色衔接。 */
        val PARCHMENT_STYLE = PaperStyle(
            whiteColor = Color.rgb(0xF6, 0xE1, 0xBF),
            blackColor = Color.rgb(0x2B, 0x22, 0x18),
            chromaKeep = 0.35f,
        )

        /** 牛皮纸：复古/手绘风。纸色 = 纸纹 webp 实测均值。 */
        val KRAFT_STYLE = PaperStyle(
            whiteColor = Color.rgb(0xD0, 0xAC, 0x82),
            blackColor = Color.rgb(0x34, 0x26, 0x18),
            chromaKeep = 0.35f,
        )

        fun paperStyleOf(theme: Int): PaperStyle? = when (theme) {
            PARCHMENT -> PARCHMENT_STYLE
            KRAFT -> KRAFT_STYLE
            else -> null
        }

        /**
         * 纸色坡道矩阵。页面此后还会乘一层均值 = [PaperStyle.whiteColor] 的纸纹
         * （见 `PaperPageTexture`），所以矩阵按**复合效果**反解：
         *
         * - 白场坡到 255：乘完正好落在纸色，与容器 letterbox 的纸纹衬底同色衔接；
         * - 黑场坡到 255K/T：乘完正好落在 [PaperStyle.blackColor] 墨色；
         * - 中间调乘完正好是 K → T 的理想纸色坡道（坡道与相乘都是线性，可精确反解）；
         * - 彩色像素的彩度保留系数经相乘后仍为 [PaperStyle.chromaKeep]。
         *
         * 其中 T = 纸色（0-255），K = 墨色，`out = ramp × T/255`。
         * Android ColorMatrix 通道取值 0-255、偏移列同量纲。
         */
        fun buildPaperMatrix(style: PaperStyle): ColorMatrix {
            val luminance = floatArrayOf(0.299f, 0.587f, 0.114f)
            val paper = intArrayOf(
                Color.red(style.whiteColor),
                Color.green(style.whiteColor),
                Color.blue(style.whiteColor),
            )
            val ink = intArrayOf(
                Color.red(style.blackColor),
                Color.green(style.blackColor),
                Color.blue(style.blackColor),
            )
            val chromaKeep = style.chromaKeep
            val m = FloatArray(20)
            for (c in 0..2) {
                val ramp = (paper[c] - ink[c] - 255f * chromaKeep) / paper[c]
                val chroma = 255f * chromaKeep / paper[c]
                for (j in 0..2) {
                    m[c * 5 + j] = ramp * luminance[j] + if (j == c) chroma else 0f
                }
                m[c * 5 + 3] = 0f
                m[c * 5 + 4] = 255f * ink[c] / paper[c]
            }
            m[15] = 0f
            m[16] = 0f
            m[17] = 0f
            m[18] = 1f
            m[19] = 0f
            return ColorMatrix(m)
        }
    }

    companion object {
        /** 解析 [statusItems]：容错未知枚举名与重复项，保持写入顺序。 */
        fun parseStatusItems(raw: String): List<StatusItem> =
            raw.split(',')
                .mapNotNull { name -> StatusItem.entries.firstOrNull { it.name == name } }
                .distinct()

        fun encodeStatusItems(items: List<StatusItem>): String = items.joinToString(",") { it.name }

        const val WEBTOON_PADDING_MIN = 0
        const val WEBTOON_PADDING_MAX = 25

        const val MILLI_CONVERSION = 100

        // MihonSY -->
        const val WEBTOON_TAP_SCROLL_DISTANCE_DEFAULT = 1 // 0 = half, 1 = 3/4, 2 = full
        const val WEBTOON_TAP_SCROLL_DURATION_DEFAULT = 250
        const val WEBTOON_TAP_SCROLL_DURATION_MIN = 0
        const val WEBTOON_TAP_SCROLL_DURATION_MAX = 1000

        val WebtoonTapScrollDistance = listOf(
            MR.strings.webtoon_tap_scroll_half,
            MR.strings.webtoon_tap_scroll_three_quarter,
            MR.strings.webtoon_tap_scroll_full,
        )

        val WebtoonTapScrollFractions = floatArrayOf(0.5f, 0.75f, 1.0f)

        // Komiho: webtoon 预取深度档位（倍数）。1 = 当前原版行为，上限 4。
        const val WEBTOON_PREFETCH_DEPTH_MIN = 1
        const val WEBTOON_PREFETCH_DEPTH_MAX = 4
        const val WEBTOON_PREFETCH_DEPTH_DEFAULT = 1
        val WebtoonPrefetchDepth = listOf(
            MR.strings.webtoon_prefetch_1,
            MR.strings.webtoon_prefetch_2,
            MR.strings.webtoon_prefetch_3,
            MR.strings.webtoon_prefetch_4,
        )

        // Komiho 翻页动画 v2 的速度档位：每屏基准时长（ms），越小越快。
        // 实际时长 = (|距离| / 可视高度 + 1) × 该值，因此同一档位下距离越长越慢。
        val PageTransitionsV2Speeds = listOf(50, 100, 150, 200)
        const val PAGE_TRANSITIONS_V2_SPEED_DEFAULT = 100

        // Komiho: 条漫分镜阅读独立动画（平移/覆盖沿用页漫横向，缓出纵向）。
        const val WEBTOON_PANEL_ANIMATION_OFF = 0
        const val WEBTOON_PANEL_ANIMATION_SLIDE = 1
        const val WEBTOON_PANEL_ANIMATION_COVER = 2
        const val WEBTOON_PANEL_ANIMATION_EASE_OUT = 3
        val WebtoonPanelAnimationStyles = listOf(
            MR.strings.pref_webtoon_panel_animation_off,
            MR.strings.pref_webtoon_panel_animation_slide,
            MR.strings.pref_webtoon_panel_animation_cover,
            MR.strings.pref_webtoon_panel_animation_ease_out,
        )

        // MihonSY image enhancement -->
        // index: 0 Off / 1 Anime4K (disabled) / 2 Lanczos3 / 3 Catmull-Rom / 4 Spline36 (disabled)
        //        / 5 AI upscale (Komiho: ncnn + Vulkan, fixed 2x model)
        val EnhancementModes = listOf(
            MR.strings.enhancement_off,
            MR.strings.enhancement_anime4k, // retained for backward-compatible stored values; hidden in UI
            MR.strings.enhancement_lanczos3,
            MR.strings.enhancement_catmull_rom,
            MR.strings.enhancement_spline36, // retained for backward-compatible stored values; hidden in UI
            // Komiho: GPU AI upscale. Scale is baked into the model (2x), so no scale picker.
            MR.strings.enhancement_ai_upscale,
        )

        // MihonSY: Anime4K disabled — quality list no longer referenced anywhere.
        // val Anime4kModes = listOf(
        //     MR.strings.anime4k_mode_fast,
        //     MR.strings.anime4k_mode_high,
        //     MR.strings.anime4k_mode_ultra,
        // )

        val LanczosScaleOptions = listOf(
            150 to MR.strings.lanczos_scale_1_5x,
            200 to MR.strings.lanczos_scale_2x,
            250 to MR.strings.lanczos_scale_2_5x,
            300 to MR.strings.lanczos_scale_3x,
        )

        /**
         * Komiho: AI 滤波强度档（%）：100=中（σ=0.5）、150=强（σ=0.75）。历史键名
         * ai_area_strength_light/medium 保留（老安装无迁移成本），显示文案已改为 中/强。
         * 原第三档 200 已删（真机无必要，线稿过软）。
         */
        val AiAreaDownscaleStrengthOptions = listOf(
            100 to MR.strings.ai_area_strength_light,
            150 to MR.strings.ai_area_strength_medium,
        )

        /**
         * Komiho: AI tile edge options. 默认 192 —— 实测依据（总 padded 像素最小的折中）
         * 见 [ReaderPreferences.aiTileSize] 的 KDoc。256 是内置 `prepadding = 18` 文档标注的
         * 安全上限，故维持为最高档。
         */
        val AiTileSizeOptions = listOf(
            96 to MR.strings.ai_tile_size_96,
            128 to MR.strings.ai_tile_size_128,
            192 to MR.strings.ai_tile_size_192,
            256 to MR.strings.ai_tile_size_256,
        )

        /**
         * Komiho: CPU-side modes as an explicit (flag → label) table for the grouped picker.
         * Flags match the values stored in [enhancementMode]; [EnhancementModes] stays as the
         * full index map so old stored values keep resolving.
         */
        val CpuEnhancementModes = listOf(
            2 to MR.strings.enhancement_lanczos3,
            3 to MR.strings.enhancement_catmull_rom,
        )
        // MihonSY image enhancement <--
        // MihonSY <--

        val TapZones = listOf(
            MR.strings.label_default,
            MR.strings.l_nav,
            MR.strings.kindlish_nav,
            MR.strings.edge_nav,
            MR.strings.right_and_left_nav,
            MR.strings.disabled_nav,
        )

        val PanelOrderingModes = listOf(
            MR.strings.panel_ordering_auto,
            MR.strings.panel_ordering_row,
            MR.strings.panel_ordering_column,
        )

        val ImageScaleType = listOf(
            MR.strings.scale_type_fit_screen,
            MR.strings.scale_type_stretch,
            MR.strings.scale_type_fit_width,
            MR.strings.scale_type_fit_height,
            MR.strings.scale_type_original_size,
            MR.strings.scale_type_smart_fit,
        )

        val ZoomStart = listOf(
            MR.strings.zoom_start_automatic,
            MR.strings.zoom_start_left,
            MR.strings.zoom_start_right,
            MR.strings.zoom_start_center,
        )

        val ColorFilterMode = buildList {
            addAll(
                listOf(
                    MR.strings.label_default to BlendMode.SrcOver,
                    MR.strings.filter_mode_multiply to BlendMode.Modulate,
                    MR.strings.filter_mode_screen to BlendMode.Screen,
                ),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                addAll(
                    listOf(
                        MR.strings.filter_mode_overlay to BlendMode.Overlay,
                        MR.strings.filter_mode_lighten to BlendMode.Lighten,
                        MR.strings.filter_mode_darken to BlendMode.Darken,
                    ),
                )
            }
        }

        // SY -->
        val PageLayouts = listOf(
            SYMR.strings.single_page,
            SYMR.strings.double_pages,
            SYMR.strings.automatic_orientation,
        )

        val CenterMarginTypes = listOf(
            SYMR.strings.center_margin_none,
            SYMR.strings.center_margin_double_page,
            SYMR.strings.center_margin_wide_page,
            SYMR.strings.center_margin_double_and_wide_page,
        )

        val archiveModeTypes = listOf(
            SYMR.strings.archive_mode_load_from_file,
            SYMR.strings.archive_mode_load_into_memory,
            SYMR.strings.archive_mode_cache_to_disk,
        )
        // SY <--
    }
}
