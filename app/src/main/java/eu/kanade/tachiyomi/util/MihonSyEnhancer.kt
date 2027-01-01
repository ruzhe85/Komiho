package eu.kanade.tachiyomi.util

// Komiho: Application is used by the GPU AI upscaler (model asset extraction).
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.waifu2x.UpscaleModelRegistry
import eu.kanade.tachiyomi.util.waifu2x.UpscaleModelSpec
import eu.kanade.tachiyomi.util.waifu2x.Waifu2x
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Image enhancement for Komiho.
 *
 * Two families, selected by [ReaderPreferences.enhancementMode]:
 *  - Lanczos3 / Catmull-Rom (CPU): classic resampling, cheap and fully deterministic.
 *  - AI upscale (GPU): ncnn + Vulkan 2x super-resolution ported from
 *    HaoweiLi97/mihon_img_upscale. Falls back to the original image when this ABI has no
 *    Vulkan build or when inference fails.
 *
 * MihonSY: Anime4K (GPU shaders) remains disabled — its native sources are not compiled
 * into the build, so the Kotlin bindings below stay commented out.
 */
object MihonSyEnhancer {

    // MihonSY: Anime4K disabled.
    // private const val ANIME4K_ASSET_DIR = "anime4k"

    /**
     * 增强结果允许的最大像素总量（ARGB_8888 下 36MP ≈ 144MB）；超出即等比缩小。
     * 推导见 [capOutputSize]：取值刻意高出实测条漫的 2x 输出（31.8MP），
     * 好让「正常的条漫」不受任何影响，只拦 CPU 倍率档那种极端尺寸。
     *
     * Komiho (2026-10-02): 32MP → 36MP。32MP 在 800 宽下等价于「高度 >10000 就整页 skip」，
     * 会让 800×10070 / 800×10082 这类只高出一点点的条漫页（2x = 32.2~32.3MP）白拿不到增强；
     * 而它们比本就已经在跑的 800×9856（31.5MP）大不了多少。36MP 单张 +16MB（144MB），
     * 位图像素走 native 堆、不进 Java 堆上限，8GB 机型余量充足（8MP 输入门 = 800 宽下高 ≤11250）。
     */
    private const val MAX_ENHANCE_OUTPUT_PIXELS = 36_000_000L

    /**
     * Komiho (2026-12-29): 超长条漫分段增强的可处理输出上限（64MP ≈ 256MB ARGB_8888）。
     *
     * 仅当 [ReaderPreferences.aiSegmentLongStrip] 开启、AI 档、长条条漫、整图 2x 输出超过
     * [MAX_ENHANCE_OUTPUT_PIXELS] 但不超过本值时生效（见 [canSegmentLongStrip]）。每段输出
     * 仍 ≤12MP 级（受 [MAX_SEGMENT_INPUT_PIXELS] 约束），灰度/中和等中间缓冲按段分配。
     *
     * ⚠️ 这**不是**最终位图的尺寸上限：Android 硬件加速 Canvas（RecordingCanvas）对单张
     * 软件位图有硬性绘制上限（`max(ro.hwui.max_texture_allocation_size, 默认 100/150MB)`），
     * 实测 Android 17 上 52MP = 200MB 位图在条漫分镜浮层 `drawBitmap` 直接抛
     * `Canvas: trying to draw too large(209715200bytes) bitmap` 崩溃。所以拼接完成后仍由
     * [capOutputSize] 按 [MAX_ENHANCE_OUTPUT_PIXELS]（36MP ≈ 144MB，已由 36MP 条漫页验证
     * 可绘制）做一次整图回缩（条漫线稿/平涂基本无摩尔纹，普通双线性即可），AI 增强仍然生效，
     * 只是最终位图不再是 52MP。普通页与未超限条漫不受影响，仍按 36MP 收口。
     */
    private const val MAX_SEGMENTED_OUTPUT_PIXELS = 64_000_000L

    /**
     * Komiho (2027-01-01): P1#5 分块显示的字节口径（取代「36MP」分段分界）。
     *  - [CHUNK_TRIGGER_BYTES]：2x 输出字节超过此值即走分块路径（不再要求 >36MP）——
     *    实测 960×9333 → 1920×18666 = 143MB 属于 ≤36MP 巨型页，同样需要分块；
     *  - [CHUNK_MAX_BYTES]：单块位图字节上限（10MP ≈ 40MB），保证块高 < 16384
     *    （可拿 HARDWARE 位图）且 ≤ 增强缓存单张准入线。
     */
    private const val CHUNK_TRIGGER_BYTES = 32L shl 20

    private const val CHUNK_MAX_BYTES = 40L shl 20

    /** 分段时每段输入像素预算（3MP → 段输出 ≤12MP ≈ 48MB），决定每段高度与瞬时峰值。 */
    private const val MAX_SEGMENT_INPUT_PIXELS = 3_000_000L

    /** 长条判据（高/宽比），与解码侧 TachiyomiImageDecoder 的 isTallStrip 同口径（>2.5）。 */
    private const val TALL_STRIP_ASPECT = 2.5f

    /**
     * 段间重叠的最小源行数（覆盖 Vulkan prepadding 18 / LiteRT 10，并给插件模型留余量）。
     * Komiho (2027-01-02)：重叠同时充当段间交叉淡化的混合区（上下各 overlap 行），64 太窄
     * 会让权重斜坡过陡、且两端仍残留模型边缘伪影，实测可见结合缝 → 提到 128。
     */
    private const val MIN_SEGMENT_OVERLAP_ROWS = 128

    /**
     * AI 超分档的档位值（ncnn + Vulkan / QNN HTP，固定 2x）。见
     * [ReaderPreferences.enhancementMode]。E-Ink 模式下会被 [effectiveMode] 收敛掉。
     */
    private const val ENHANCE_MODE_AI_UPX2 = 5

    /**
     * 倍率。AI 档（mode 5）由模型固定为 2x；CPU 档（2/3）用 [ReaderPreferences.lanczosScale]。
     * 只用于 [exceedsOutputCap] 的预判，实际缩放仍由各自分支决定。
     */
    private const val AI_UPSCALE_FACTOR = 2f

    /**
     * Komiho: AI 面积回缩触发门。AI 2x 结果相对显示区的缩比 ≥ 此值时不动它 —— 轻度缩小
     * 交给 SSIV 双线性即可（无可感知拍频）；小于此值才用面积核回缩（双线性在 >1.2x 左右
     * 的缩小上开始欠采样，留余量取 0.85）。见 [areaDownscaleToDisplay]。
     */
    private const val AREA_DOWNSCALE_TRIGGER = 0.85f

    /**
     * Komiho: 灰度掩膜的通道发散度阈值（/255）。≤ 此值视为灰度像素（容忍 JPEG 色噪
     * ±2-3）；> 此值视为彩色像素，原样通过模型并保留输出色度。
     */
    private const val GRAY_CHROMA_THRESHOLD = 8

    init {
        System.loadLibrary("mihonsy-enhance")
    }

    /** Serialises enhancement work so the single CPU is not contended. */
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MihonSyEnhancer").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    // MihonSY: Anime4K state removed.
    // @Volatile
    // var isAnime4kInitialized = false
    //     private set

    // MihonSY: the Anime4K mode (0 Fast / 1 High / 2 Ultra) the native renderer was loaded with.
    // @Volatile
    // private var anime4kInitializedMode = -1

    // JNI bindings ------------------------------------------------------------------

    // MihonSY: Anime4K JNI bindings disabled (native side no longer compiled).
    // private external fun nativeInitAnime4K(shaders: Array<String>, names: Array<String>): Boolean
    // private external fun nativeGetMaxTextureSize(): Int
    // private external fun nativeProcessAnime4K(bitmap: Bitmap): Bitmap
    private external fun nativeLanczosProcess(bitmap: Bitmap, scale: Float): Bitmap
    private external fun nativeResample(bitmap: Bitmap, scale: Float, kernel: Int): Bitmap

    /**
     * Komiho: AI 2x 回缩到显式目标尺寸（native kernel id 5 高斯，σ = 0.5×[strength]，
     * 支撑窗 3σ —— 缩比 r 下实际积分窗 ≈ 3σ/r 源像素，覆盖网点晶格周期才能积成均匀灰；
     * 上一版软边 box 的 ~1.5px 窗口在 0.655 缩比下只留云纹，已弃）。目标大于源时 native
     * 侧钳回源尺寸（绝不放大）；任何失败返回入参本身。
     */
    private external fun nativeAreaDownscaleTo(bitmap: Bitmap, dstWidth: Int, dstHeight: Int, strength: Float): Bitmap

    /**
     * Komiho: CPU Guided Filter 漫画降噪（亮度引导强度缩放：只平滑亮度、三通道同乘一因子，
     * 色相守恒永不色偏）。曾用 Fast NLM：真机实测 3.1MP 弱档单页 ~11s，换 O(1) guided filter 实测 ~100-200ms。
     * 成功返回新位图（尺寸不变）；失败返回入参本身。`argb` 必须是 ARGB_8888（调用方先过 [ensureArgb]）。
     */
    private external fun nativeGuidedDenoise(bitmap: Bitmap, eps: Float, radius: Int): Bitmap?

    /** 降噪进程级互斥：guided 虽快（~100ms），但 Coil 解码线程池会多页并发增强，
     *  不加锁会重新出现 NLM 时代「48 线程抢核 + 内存翻倍」的争抢。 */
    private val denoiseLock = Any()

    // Initialisation ----------------------------------------------------------------

    // MihonSY: Anime4K disabled — init/size helpers removed with the native build.
    // /**
    //  * Loads the Anime4K shaders for [mode] (0 = Fast, 1 = High, 2 = Ultra) and initialises
    //  * the native GLES renderer. Safe to call multiple times (idempotent).
    //  */
    // fun initAnime4K(context: Context, mode: Int): Boolean {
    //     if (isAnime4kInitialized && anime4kInitializedMode == mode) return true
    //
    //     val shaders = mutableListOf<String>()
    //     val names = mutableListOf<String>()
    //
    //     fun addShader(name: String) {
    //         val content = context.assets.open("$ANIME4K_ASSET_DIR/$name")
    //             .bufferedReader()
    //             .use { it.readText() }
    //         shaders.add(content)
    //         names.add(name)
    //     }
    //
    //     return try {
    //         addShader("Anime4K_Clamp_Highlights.glsl")
    //         when (mode) {
    //             0 -> addShader("Anime4K_Restore_CNN_M.glsl") // Fast
    //             1 -> addShader("Anime4K_Restore_CNN_VL.glsl") // High
    //             else -> { // Ultra
    //                 addShader("Anime4K_Restore_CNN_VL.glsl")
    //                 addShader("Anime4K_Upscale_CNN_x2_VL.glsl")
    //             }
    //         }
    //         isAnime4kInitialized = nativeInitAnime4K(shaders.toTypedArray(), names.toTypedArray())
    //         if (isAnime4kInitialized) {
    //             anime4kInitializedMode = mode
    //         } else {
    //             logcat(LogPriority.WARN) { "Anime4K native init failed" }
    //         }
    //         isAnime4kInitialized
    //     } catch (e: Exception) {
    //         logcat(LogPriority.WARN, e) { "Anime4K init failed" }
    //         false
    //     }
    // }
    //
    // /** Anime4K renders through a full-image framebuffer, so it can only handle images that fit the GPU texture limit. */
    // fun anime4kSupportsSize(width: Int, height: Int, mode: Int = 0): Boolean {
    //     val maxTexture = nativeGetMaxTextureSize()
    //     if (maxTexture <= 0) return true
    //     val scale = if (mode >= 2) 2 else 1
    //     return width * scale <= maxTexture && height * scale <= maxTexture
    // }

    // Enhancement entry points -------------------------------------------------------

    /**
     * Runs [block] on the background enhancement thread and posts [onResult] (or [onError])
     * back to the main thread. Used by the reader to avoid blocking the UI.
     *
     * @param onProgress receives the real elapsed time (ms) while [block] runs, about
     *   every 500ms. The overlay uses it to show a stopwatch so the user can observe
     *   how long enhancement actually takes.
     */
    fun submit(
        block: () -> Bitmap?,
        onResult: (Bitmap) -> Unit,
        onError: (Exception) -> Unit = {},
        onProgress: (Long) -> Unit = {},
    ) {
        executor.execute {
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val startMillis = SystemClock.uptimeMillis()
            val ticker = object : Runnable {
                override fun run() {
                    handler.post { onProgress(SystemClock.uptimeMillis() - startMillis) }
                    handler.postDelayed(this, 500)
                }
            }
            handler.postDelayed(ticker, 500)
            try {
                val result = block()
                handler.removeCallbacks(ticker)
                if (result != null) {
                    handler.post { onResult(result) }
                } else {
                    // MihonSY: a null result (enhancement failed/skipped) still needs
                    // to be surfaced so the reader badge can report 跳过.
                    handler.post { onError(NoEnhancementException()) }
                }
            } catch (e: Exception) {
                handler.removeCallbacks(ticker)
                logcat(LogPriority.WARN, e) { "Enhancement failed" }
                handler.post { onError(e) }
            }
        }
    }

    /**
     * Synchronously enhances [input] according to the current reader preferences.
     * Returns the enhanced bitmap, or null when no enhancement applies / fails — including the
     * case where the source is already so large that the scaled result would not survive
     * [capOutputSize], in which case enhancement is skipped outright (see [exceedsOutputCap]).
     *
     * @param input must be an ARGB_8888 bitmap.
     * @param onComplete optional callback invoked with (enhanced != null, elapsedMillis, gpuWaitMillis)
     *   so callers can show a meaningful status (time taken / success).
     *   Komiho：`gpuWaitMillis` = 本次**等原生引擎锁的总时长**（两段之和：`clearAbort` 拿到的那次
     *   + `nativeProcess` 内部再拿一次那次的排队），不属于计算耗时；角标显示「实际计算消耗」时
     *   要把它减掉。见 [Waifu2x.Timing.totalWaitMs]。
     * @param sourceTag Komiho 诊断：请求来源标识（`prewarm#12` / `holder#12`），仅用于日志。
     * @param pageIndex Komiho：本页页号。透传给 [Waifu2x.process]，
     *   让角标按页登记引擎（全局槽会被并发页覆盖，见 [Waifu2x.engineFor]）。-1 = 未知。
     */
    fun enhance(
        input: Bitmap,
        preferences: ReaderPreferences = Injekt.get(),
        onComplete: ((enhanced: Boolean, elapsedMillis: Long, gpuWaitMillis: Long) -> Unit)? = null,
        sourceTag: String = "",
        pageIndex: Int = -1,
    ): Bitmap? {
        val start = SystemClock.uptimeMillis()
        if (input.isRecycled) {
            // Komiho: 什么都没做 —— 角标记成 skip，别落回 engineLabel 的默认值 CPU OK。
            EnhanceTimings.markSkipped(pageIndex)
            onComplete?.invoke(false, SystemClock.uptimeMillis() - start, 0L)
            return null
        }
        // MihonSY: never enhance hardware bitmaps — reading their pixels is unreliable
        // (can produce all-black frames on some devices). Decode-time enhancement runs
        // on software bitmaps, so a HARDWARE input simply skips enhancement.
        if (input.config == Bitmap.Config.HARDWARE) {
            EnhanceTimings.markSkipped(pageIndex)
            onComplete?.invoke(false, SystemClock.uptimeMillis() - start, 0L)
            return null
        }

        // Komiho (2026-10-25): 连点期间整段跳过 —— 包括后面那条 CPU Lanczos 兜底。
        // 连点时翻页间隔只有 0.2~0.3s，而单页推理 0.5~0.8s：这时发起的请求必然被下一次
        // 翻页打断（实测 completed 49 / aborted 118），失败后还会再跑一遍 0.6~1s 的 CPU
        // 兜底去和下一页的推理抢核。跳过只损失一张马上就会被盖掉的图。
        // 登记 markInterrupted 让停稳后的停顿补算能接上（与「被抢占」同一条兜底链路）。
        val isVisiblePage = pageIndex >= 0 && pageIndex == Waifu2x.visiblePageIndex
        if (!EnhanceBurst.allows(isVisiblePage)) {
            EnhanceTimings.markInterrupted(pageIndex)
            onComplete?.invoke(false, SystemClock.uptimeMillis() - start, 0L)
            return null
        }

        // Single selector: 0 = Off, 2 = Lanczos3, 3 = Catmull-Rom.
        // (MihonSY: Anime4K (1) and Spline36 (4) are disabled and excluded from the build.)
        val mode = effectiveMode(preferences)

        // Komiho (2026-09-23): 拦「注定白做」的增强。输入已经大到 × scale 之后必然超过
        // [MAX_ENHANCE_OUTPUT_PIXELS]，输出就会被 [capOutputSize] 缩回来 —— 先超分再缩，
        // 不但白烧算力（实测单页 2.5~6s，串行排队时单页总耗可达 15s），最后那次非整数重采样
        // 还会抹细节：实测 1600×20164 → AI 2x = 3200×40328 (129MP) → 缩到 1593×20082，
        // **比源宽 1600 还窄**。这类输入（本地已超分好的大图正是典型）直接不增强。
        // Komiho (2026-12-29): 超长条漫分段增强 —— 整图输出超 36MP 但开关开、长条且 ≤64MP
        // 时改走分段路径；其余超限情况保持原样整页 skip。
        val segmentLongStrip = mode == ENHANCE_MODE_AI_UPX2 &&
            outputPixelsFor(input, mode, preferences) * 4.0 > CHUNK_TRIGGER_BYTES &&
            canSegmentLongStrip(input, preferences)
        if (mode != 0 && exceedsOutputCap(input, mode, preferences) && !segmentLongStrip) {
            logcat(LogPriority.WARN) {
                val inPx = input.width.toLong() * input.height.toLong()
                val scale = scaleFor(mode, preferences)
                "Enhancement skipped: ${input.width}x${input.height} (${inPx / 1_000_000}MP) " +
                    "x$scale -> ${(inPx * scale * scale / 1_000_000).toLong()}MP " +
                    "exceeds the ${MAX_ENHANCE_OUTPUT_PIXELS / 1_000_000}MP output cap"
            }
            onComplete?.invoke(false, SystemClock.uptimeMillis() - start, 0L)
            // Komiho: 这一页没有引擎参与，角标要显示 skip 而不是 CPU OK。
            EnhanceTimings.markSkipped(pageIndex)
            return null
        }

        // Komiho: GPU 档单独收集耗时拆分 —— 角标要显示「剔除等锁」的实际计算消耗。
        val gpuTiming = if (mode == 5) Waifu2x.Timing() else null

        // Komiho: CPU Guided Filter 漫画降噪（默认关），与增强算法解耦 —— 只要增强模式
        // 非零（Lanczos3 / Catmull-Rom / AI 皆然）就先去噪再增强；mode 0（关增强）保持零处理。
        // 落点在解码采样之后、各增强分支之前：满足「进入增强前输入更干净」的本质目的
        // （解码采样不可避免），且 guided filter 代价与窗口无关，采样后尺寸
        // （~1-3MP）单页仅 ~100-200ms（Fast NLM 方案同尺寸实测 11s，已弃）。
        var src = input
        val denoiseLevel = preferences.denoiseLevel.get()
        if (denoiseLevel != 0) {
            src = denoiseForAi(src, denoiseLevel, sourceTag)
        }

        // Komiho (2026-10-01): AI 灰度掩膜 —— 电子漫画网点经 HTP 管线后通道发散，表现为网点
        // 边缘的彩色色块。推理前把「近灰度像素」钳位为中性（R=G=B=亮度），推理后把这些像素
        // 的输出色度中和掉；彩色像素（含彩色漫画整页、页内彩色插图）原样通过，零影响。
        // 掩膜随结果在 [neutralizeChroma] 消费。
        // ⚠️ 只对 QNN/HTP 建 —— Vulkan 从未出现色块，且原生 postproc 已整页强制中性，
        // 在 Vulkan 上这一步是纯开销（判据与依据见 [needsGrayMask]）。
        var grayMask: Pair<ByteArray, Int>? = null
        // Komiho: 分段路径在每段内部做段级钳位/掩膜，这里不做整图版本（否则 52MB 临时数组白开）。
        if (mode == 5 && !segmentLongStrip && needsGrayMask(preferences)) {
            val clamped = clampGrayForAi(src)
            src = clamped.first
            grayMask = clamped.second
        }

        val result = when (mode) {
            // Komiho: 降噪独立档——mode 0 只做降噪不增强（降噪已在上方完成，src 即结果）。
            0 -> src
            // MihonSY: Anime4K branch disabled — native side no longer compiled.
            // 1 -> {
            //     val a4kMode = preferences.anime4kMode.get()
            //     val latch = java.util.concurrent.CountDownLatch(1)
            //     var a4kResult: Bitmap? = null
            //     var a4kError: Exception? = null
            //     executor.execute {
            //         try {
            //             val argb = ensureArgb(input)
            //             if (argb != null &&
            //                 initAnime4K(Injekt.get<Application>(), a4kMode) &&
            //                 anime4kSupportsSize(argb.width, argb.height, a4kMode)
            //             ) {
            //                 a4kResult = nativeProcessAnime4K(argb).takeUnless { it === argb }
            //             }
            //         } catch (e: Exception) {
            //             a4kError = e
            //         } finally {
            //             latch.countDown()
            //         }
            //     }
            //     try { latch.await() } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
            //     if (a4kError != null) { logcat(LogPriority.WARN, a4kError) { "Anime4K enhancement failed" } }
            //     a4kResult
            // }

            // MihonSY: CPU resamplers — Lanczos3 (2), Catmull-Rom (3).
            // (Spline36 (4) disabled; kernel id: 0 = Lanczos3, 1 = Catmull-Rom,
            //  3 = Mitchell-Netravali（GPU/AI 路线降采样用）native side.)
            in 2..3 -> {
                val scale = preferences.lanczosScale.get() / 100f
                val argb = ensureArgb(src) ?: run {
                    onComplete?.invoke(false, SystemClock.uptimeMillis() - start, 0L)
                    return null
                }
                if (scale > 1f) {
                    when (mode) {
                        3 -> nativeResample(argb, scale, 1)
                        // MihonSY: Spline36 (4) disabled.
                        // 4 -> nativeResample(argb, scale, 2)
                        else -> nativeLanczosProcess(argb, scale)
                    }.takeUnless { it === argb }
                } else {
                    null
                }
            }

            // Komiho: GPU AI upscale (ncnn + Vulkan). Scale is fixed by the model (2x).
            5 -> {
                if (segmentLongStrip) {
                    enhanceSegmentedStrip(src, preferences, sourceTag, gpuTiming, pageIndex)
                } else {
                    enhanceWithGpu(src, preferences, sourceTag, gpuTiming, pageIndex)
                }
            }

            else -> null
        }
        if (result == null && segmentLongStrip) {
            // 分段失败/被抢占：登记可重试（原图保留），与 enhanceWithGpu 失败路径同口径。
            EnhanceTimings.markInterrupted(pageIndex)
        }
        // 降噪产物只被本次增强消费（下游返回的都是新位图，见 enhanceWithGpu / 重采样），
        // 及时回收，避免大图滞留到 GC。仅当 src 是新位图（≠ input）且不是最终返回对象时回收。
        // 掩膜在 src 回收前消费：输出色度中和按 src 尺寸缩放掩膜坐标。
        if (grayMask != null && result != null && result !== src) {
            neutralizeChroma(result, grayMask.first, grayMask.second)
        }
        if (src !== input && (result == null || result !== src)) src.recycle()
        // 只在结果确实是新对象时才缩（避免误 recycle 调用方仍在用的 input）。
        // 分段路径拼出的 >36MP 位图同样要按 36MP 收口：再大就超过 Android 硬件 Canvas 的
        // 单张位图绘制上限（见 MAX_SEGMENTED_OUTPUT_PIXELS 注释）。条漫是线稿/平涂，
        // 回缩比例也温和（~0.83x），普通双线性即可，不需要反摩尔纹的 Gaussian 核。
        val capped = if (result != null && result !== input) {
            capOutputSize(result, MAX_ENHANCE_OUTPUT_PIXELS)
        } else {
            result
        }
        onComplete?.invoke(
            capped != null && capped !== input,
            SystemClock.uptimeMillis() - start,
            // Komiho: 传「等锁总时长」而不是单纯的 waitMs —— process() 里其实是两次拿 g_lock，
            // nativeProcess 内部那次排队会被算进 procMs（实测某页 wait=2413 却 proc=4913，
            // 原生自报只跑了 2449）。角标要剔除的是两段之和，见 Waifu2x.Timing.totalWaitMs()。
            gpuTiming?.totalWaitMs() ?: 0L,
        )
        return capped
    }

    /**
     * Komiho (2026-10-16): 可见页被抢占后的**追加**重试次数（不含首次尝试）。
     * 2 次 ≈ 最多多花 1~2s（单次推理实测 0.35~0.6s，QNN/HTP），用户已明确接受这个等待。
     */
    private const val VISIBLE_RETRY_LIMIT = 2

    /**
     * Komiho (2026-10-16): 可见页重试的**总时间窗**（ms）——从第一次尝试算起，超了就保持原图。
     * 兜住「引擎反复被抢」这种极端情况，绝不为一张图无限等下去。
     */
    private const val VISIBLE_RETRY_WINDOW_MS = 6_000L

    /** Komiho (2026-10-16): 重试前的退避（ms）——让被打断的那次推理先真正退出 `g_lock`。 */
    private const val VISIBLE_RETRY_BACKOFF_MS = 60L

    /**
     * Komiho: 降噪输入像素量护栏。超大图（已超分页/长条漫全高图）跑降噪收益存疑且耗时
     * 随像素量线性增长，直接跳过（解码管线的采样已把常规页压到 1~3MP；
     * 6MP 是长条漫按宽度采样后的常见上限）。
     */
    private const val MAX_DENOISE_INPUT_PIXELS = 6_000_000L

    /**
     * Komiho: 漫画降噪前处理（Guided Filter，亮度引导强度缩放）。任何失败都静默回落原图
     * （或其 ARGB 副本），绝不阻断出图。对所有增强模式（Lanczos3 / Catmull-Rom / AI）生效。
     *
     * 开启即固定强档：radius=12, eps=64（eps 越大平滑越强，255 域）。统计引导 = 预平滑亮度 gI，
     * a = var(gI)/(var(gI)+eps)，平坦区 var(gI) ≈ σ²/49（7×7 box，σ²≈100 → ≈2），噪声残留 = a·噪声。
     * 耗时用 eu.kanade.tachiyomi.diagnostic.DiagLog 而非项目 logcat()：release 构建下 XLog 级别是 WARN，
     * logcat() 的 DEBUG/INFO 会被整条吞掉（与 Waifu2x.process 同款口径）；DiagLog 同时写
     * android.util.Log 与进程内缓冲，所以 logcat 与「导出诊断日志」都能拿到。
     * 角标的「解码+增强」总耗时天然包含降噪（denoise 在 enhance() 内部跑），
     * 这里另拆出 denoiseMs 单项供评估。
     */
    private fun denoiseForAi(input: Bitmap, level: Int, sourceTag: String): Bitmap {
        if (input.width.toLong() * input.height.toLong() > MAX_DENOISE_INPUT_PIXELS) {
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "Waifu2xTiming",
                "denoise=skipped(level=$level, ${input.width}x${input.height} exceeds cap) from=${sourceTag.ifEmpty { "?" }}",
            )
            return input
        }
        // 开启即用强档：radius=12, eps=64（预平滑后平坦区 a≈0.03，近全平但保线稿）。
        // level 仅 0/1，调用点已在 denoiseLevel!=0 时拦截，进入此处恒为 1。
        val radius = 12
        val eps = 64f
        val argb = ensureArgb(input) ?: return input
        val start = SystemClock.uptimeMillis()
        // 进程级互斥：多页并发增强时串行化降噪（见 [denoiseLock] 注释）。
        val out = synchronized(denoiseLock) {
            try {
                nativeGuidedDenoise(argb, eps, radius)
            } catch (t: Throwable) {
                logcat(LogPriority.WARN, t) { "Guided denoise failed; using original" }
                null
            }
        }
        val ms = SystemClock.uptimeMillis() - start
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "Waifu2xTiming",
            "denoise=${ms}ms level=$level r=$radius eps=$eps " +
                "src=${input.width}x${input.height} from=${sourceTag.ifEmpty { "?" }}",
        )
        return if (out != null && out !== argb) {
            // 降噪成功：ARGB 中间副本（若拷过）已无消费者，立刻回收。
            if (argb !== input) argb.recycle()
            out
        } else {
            // 失败：用（可能拷贝过的）原图继续，降噪跳过。
            argb
        }
    }

    /**
     * 实际生效的档位。E-Ink 模式下把 AI 档（mode 5）收敛到 CPU 档。
     *
     * 理由有两条，第二条比性能更重要：
     * 1. 市面墨水屏的 SoC 跑不动 Vulkan 推理，实测 GPU 档 1~3s/页，而 native 的
     *    Lanczos3 1.5x 约 0.3~0.6s/页 —— 在这类设备上 CPU 反而快 3~5 倍，还省电。
     * 2. AI 2x 超分补出的高频网点，会被墨水屏的 16 级量化放大成脏点与摩尔纹，
     *    再叠上粗像素网格后**画质上是负收益**。KCC 这个行业事实标准完全不做超分。
     *
     * 收敛到 [ReaderPreferences.enhancementLastCpuMode]（用户上次用的 CPU 档），
     * **不改偏好本身** —— 关掉 E-Ink 模式后档位还是原来那个，不需要"还原"。
     */
    private fun effectiveMode(preferences: ReaderPreferences): Int {
        val mode = preferences.enhancementMode.get()
        if (mode != ENHANCE_MODE_AI_UPX2) return mode
        if (!Injekt.get<UiPreferences>().isEinkModeActive) return mode
        val cpu = preferences.enhancementLastCpuMode.get()
        return if (cpu in 2..3) cpu else 2
    }

    /** 当前档位实际会用到的放大倍率（AI 档固定见 [AI_UPSCALE_FACTOR]，CPU 档取偏好）。 */
    private fun scaleFor(mode: Int, preferences: ReaderPreferences): Float =
        if (mode == 5) AI_UPSCALE_FACTOR else preferences.lanczosScale.get() / 100f

    /**
     * [input] 经当前档位放大后，像素总量是否会超过 [MAX_ENHANCE_OUTPUT_PIXELS]。
     *
     * 超过就说明 [capOutputSize] 必然把结果缩回来：这次增强拿不到标称倍率，只白白多出
     * 一次非整数重采样。调用方据此整页跳过（见 [enhance]）。
     */
    private fun exceedsOutputCap(input: Bitmap, mode: Int, preferences: ReaderPreferences): Boolean {
        val scale = scaleFor(mode, preferences)
        if (scale <= 1f) return false
        return outputPixelsFor(input, mode, preferences) > MAX_ENHANCE_OUTPUT_PIXELS.toDouble()
    }

    /** [input] 经当前档位放大后的整图输出像素总量（用于 MP 门与分段上限判定）。 */
    private fun outputPixelsFor(input: Bitmap, mode: Int, preferences: ReaderPreferences): Double {
        val scale = scaleFor(mode, preferences)
        return input.width.toDouble() * input.height.toDouble() * scale * scale
    }

    /**
     * Komiho (2026-12-29): 是否对这张图启用「超长条漫分段增强」路径。
     *
     * 条件全部满足才 true（任一不满足都回落到原有的整页 skip，行为与老版本一致）：
     *  - AI 档（mode 5）——CPU 重采样档不参与；
     *  - [ReaderPreferences.aiSegmentLongStrip] 开；
     *  - 长条条漫（高/宽 > [TALL_STRIP_ASPECT]），普通页/页漫不走；
     *  - 按模型实际 scale 计算的整图输出 ≤ [MAX_SEGMENTED_OUTPUT_PIXELS]（64MP）。
     *
     * 只在「2x 输出字节 > CHUNK_TRIGGER_BYTES」时被调用（P1#5 字节口径）；≤ 触发线的图
     * 走原路径。本判断也不接触 fit gate（那是解码侧 `skipAi` 的事）。
     */
    private fun canSegmentLongStrip(
        input: Bitmap,
        preferences: ReaderPreferences,
    ): Boolean {
        if (!preferences.aiSegmentLongStrip.get()) return false
        if (input.width <= 0 || input.height <= 0) return false
        if (input.height.toFloat() / input.width.toFloat() <= TALL_STRIP_ASPECT) return false
        // 插件模型可能声明 scale=3（LiteRT 支持）：用实际 scale 算输出面积，避免按 2x 低估后
        // 分配出超出 64MP 预算的最终位图。
        val scale = resolveAiModel(preferences).scale
        if (scale <= 1) return false
        val pixels = input.width.toDouble() * input.height.toDouble() * scale * scale
        return pixels <= MAX_SEGMENTED_OUTPUT_PIXELS.toDouble()
    }

    /**
     * 增强结果的**像素总量**上限（内存护栏）。
     *
     * 为什么不按单边：单边上限会误伤条漫。实测条漫 800×9927 经 2x 得 1600×19854，高度
     * 19854 一旦按 GL 纹理边长 16384 收口，就被缩成 1320×16384——宽度掉到显示宽度
     * （1440）以下还要再放大，而且是在 AI **之后**做 0.825 的非整数重采样，细节明显变糊
     * （用户实测反馈）。像素总量才对应真正的内存开销（ARGB_8888 = 4B/px）。
     *
     * [MAX_ENHANCE_OUTPUT_PIXELS] 取 36MP ≈ 144MB（2026-10-02 由 32MP 上调，理由见常量注释）：
     *  - 实测条漫 2x = 31.8MP → **不触发**，画质不受影响；
     *  - 普通页（输入 ≤2048 → 2x ≤4096 ≈ 16.8MP）→ 永不触发；
     *  - 800×10082 这类条漫页 2x = 32.3MP：32MP 时代被整页 skip，36MP 后正常增强；
     *  - CPU 倍率档在同类条漫上会得到 2400×29781 ≈ 71MP / **286MB**，会被缩到 36MP/144MB
     *    —— 那才是真正需要拦住的极端情况。
     */
    private fun capOutputSize(
        bitmap: Bitmap?,
        maxPixels: Long = MAX_ENHANCE_OUTPUT_PIXELS,
    ): Bitmap? {
        if (bitmap == null || bitmap.isRecycled) return bitmap
        val pixels = bitmap.width.toLong() * bitmap.height.toLong()
        if (pixels <= maxPixels) return bitmap
        val factor = sqrt(maxPixels.toDouble() / pixels.toDouble()).toFloat()
        val width = maxOf(1, (bitmap.width * factor).roundToInt())
        val height = maxOf(1, (bitmap.height * factor).roundToInt())
        // 触发即记录：这是真正需要人工关注的极端情况，不能静默。
        logcat(LogPriority.WARN) {
            "Enhancement output cap: ${bitmap.width}x${bitmap.height} " +
                "(${pixels / 1_000_000}MP) -> ${width}x$height (cap=${maxPixels / 1_000_000}MP)"
        }
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
                scaled
            } else {
                bitmap
            }
        } catch (e: Throwable) {
            // 缩不下来就用原尺寸（宁可大也不要丢结果）。
            logcat(LogPriority.WARN, e) { "Enhancement output cap failed; keeping full size" }
            bitmap
        }
    }

    /**
     * Komiho (2026-10-01): 本次 AI 增强实际会使用的模型（含插件模型解析）。
     *
     * 单独抽出来是因为 [enhance] 在**推理之前**就要知道引擎类型 —— 灰度掩膜建不建取决于这
     * 一页会跑 Vulkan 还是 QNN（见 [needsGrayMask]），而这件事不能等 [Waifu2x.lastEngine]，
     * 那个值要推理结束才写。「一次扫描」的语义仍由 [UpscaleModelRegistry.ensureScanned] 保证。
     */
    private fun resolveAiModel(preferences: ReaderPreferences): UpscaleModelSpec {
        val app = Injekt.get<Application>()
        UpscaleModelRegistry.ensureScanned(app)
        return UpscaleModelRegistry.findById(preferences.aiModelId.get())
    }

    /**
     * Komiho (2026-10-01): 本次 AI 增强是否需要 Kotlin 侧的灰度掩膜。
     *
     * **只有 QNN/HTP（NPU）需要**。HTP 管线的 NHWC 包装与 I/O 量化会让灰度网点的边缘产生
     * 通道发散（彩色色块），**与权重精度无关** —— npu 的 fp16 与 int8 模型都需要（已确认）。
     *
     * **Vulkan 不需要**：实测从未出现色块（已确认）；而且原生 fused postproc 本来就会在
     * 检测到灰度输入时整页强制中性输出（`waifu2x.cpp` 的 is_grayscale 判定 →
     * postproc `constants[15]`），Kotlin 这套在 Vulkan 上只是双重冗余 —— 白白付出每页两次
     * 整图 getPixels/setPixels 加一块 47MB（pager）／109MB（条漫）的 IntArray。
     * 反过来说 QNN 侧**没有任何**原生灰度兜底（`qnn_backend.cpp` 里没有相关逻辑），
     * 所以掩膜在那里是唯一保障。
     *
     * 判据取**偏好**而非 [Waifu2x.lastEngine]：后者要等推理结束才写，而输入钳位必须在推理
     * **之前**完成。回落方向是安全的 —— QNN 初始化失败会静默回落 Vulkan，此时仍建掩膜只是
     * 白做一次；反方向（偏好 Vulkan 却跑了 QNN）不可能发生。
     */
    private fun needsGrayMask(preferences: ReaderPreferences): Boolean =
        resolveAiModel(preferences).backend == UpscaleModelSpec.Backend.QNN_HTP

    /**
     * Komiho (2026-12-29): 超长条漫分段增强。
     *
     * 触发条件见 [canSegmentLongStrip]。把源图按行切成若干段（段间重叠取
     * max([MIN_SEGMENT_OVERLAP_ROWS], 2×模型 padding)），每段独立走
     * clampGrayForAi（段级）→ [enhanceWithGpu] → neutralizeChroma（段级）。相邻两段的输出
     * 在缝合区（±overlap 行）按线性权重交叉淡化后交付，取代原先的硬切 —— 硬切时两段各自的
     * 模型边缘伪影正好暴露在交界处，实测有可见结合缝。段级中间缓冲（灰度/中和数组、段输出
     * 位图）把峰值压到与现有 36MP 整图路径同量级，而不是整图 52MP/64MP 直接跑。
     *
     * 防接缝/色差的一致性约束：
     *  - 所有段锁定同一引擎（[Waifu2x.engineFor] 中途变化即丢弃整张结果回原图）；
     *  - 重叠 ≥ 模型感受野两倍，且交叉淡化区两端各自保有完整 overlap 行的模型上下文；
     *  - 任一段失败/被抢占都回收半成品并返回 null（调用方保持原图），绝不返回半增强结果；
     *  - 面积回缩、capOutputSize 等整图后处理留给调用方在拼接完成后统一做（最终位图会按
     *    36MP 收口：超过 Android 硬件 Canvas 单张位图绘制上限的 200MB 位图会直接崩溃）。
     */
    private fun enhanceSegmentedStripBands(
        input: Bitmap,
        preferences: ReaderPreferences,
        sourceTag: String,
        timing: Waifu2x.Timing?,
        pageIndex: Int,
        // Komiho (2027-01-02): 每次交付一个水平条带（raw、源起始 2x 行、页内目标起始 2x 行、
        // 2x 行数）。目标行 = 源行 × outScale；条带自上而下、无缝不重叠地覆盖整页 2x 高度。
        sink: (raw: Bitmap, srcTop2x: Int, dstTop2x: Int, rows2x: Int) -> Unit,
    ): Boolean {
        val width = input.width
        val height = input.height
        val model = resolveAiModel(preferences)
        val outScale = model.scale.coerceAtLeast(1)
        val outWidth = width * outScale
        val outHeight = height * outScale
        val modelPadding = model.padding
        val overlap = maxOf(MIN_SEGMENT_OVERLAP_ROWS, modelPadding * 2)
        val segBudgetH = maxOf(1, (MAX_SEGMENT_INPUT_PIXELS / width).toInt())
        if (segBudgetH <= 2 * overlap + 1) {
            // 模型 padding 大到装不下「保留区 + 两侧重叠」，宁可放弃增强也不能牺牲接缝。
            logcat(LogPriority.WARN) {
                "Segmented strip: segment budget $segBudgetH too small for overlap $overlap"
            }
            return false
        }
        // 中段输入高度 = keptH + 2×overlap，必须 ≤ segBudgetH。
        val maxKeptH = segBudgetH - 2 * overlap
        val plannedSegments = maxOf(1, (height + maxKeptH - 1) / maxKeptH)
        val keptH = (height + plannedSegments - 1) / plannedSegments
        val needGrayMask = needsGrayMask(preferences)
        val copyPaint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
            isDither = false
        }
        val startMs = SystemClock.uptimeMillis()
        // Komiho (2027-01-02): 上一段在缝合区 ±overlap 的输出（2x），供当前段交叉淡化。
        var pendingTail: Bitmap? = null
        var engine: Waifu2x.EngineKind? = null
        var waitSum = 0L
        var procSum = 0L
        var pureSum = 0L
        var pureValid = true
        var retryLossSum = 0L
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "Waifu2xSegment",
            "begin page=$pageIndex ${width}x$height -> ${outWidth}x$outHeight " +
                "segments=$plannedSegments keptH=$keptH overlap=$overlap pad=$modelPadding " +
                "grayMask=$needGrayMask from=${sourceTag.ifEmpty { "?" }}",
        )
        try {
            var keepStart = 0
            var segIndex = 0
            while (keepStart < height) {
                val keepEnd = minOf(height, keepStart + keptH)
                val inStart = maxOf(0, keepStart - overlap)
                val inEnd = minOf(height, keepEnd + overlap)
                val inH = inEnd - inStart
                val segStartMs = SystemClock.uptimeMillis()
                var segSrc: Bitmap? = null
                var segOut: Bitmap? = null
                var segInputRef: Bitmap? = null
                try {
                    val created = try {
                        Bitmap.createBitmap(width, inH, Bitmap.Config.ARGB_8888)
                    } catch (t: Throwable) {
                        logcat(LogPriority.WARN, t) {
                            "Segmented strip: segment bitmap allocation failed"
                        }
                        null
                    }
                    if (created == null) {
                        eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                            "Waifu2xSegment",
                            "page=$pageIndex abort reason=alloc-seg index=$segIndex",
                        )
                        return false
                    }
                    segInputRef = created
                    Canvas(created).drawBitmap(
                        input,
                        Rect(0, inStart, width, inEnd),
                        Rect(0, 0, width, inH),
                        copyPaint,
                    )
                    var source: Bitmap = created
                    segSrc = created
                    var mask: ByteArray? = null
                    var maskWidth = width
                    if (needGrayMask) {
                        val clamped = clampGrayForAi(created)
                        source = clamped.first
                        segSrc = source
                        clamped.second?.let {
                            mask = it.first
                            maskWidth = it.second
                        }
                    }
                    val segTiming = Waifu2x.Timing()
                    val raw = enhanceWithGpu(
                        input = source,
                        preferences = preferences,
                        sourceTag = "$sourceTag-seg${segIndex + 1}/$plannedSegments",
                        timing = segTiming,
                        pageIndex = pageIndex,
                    )
                    if (raw == null || raw.isRecycled) {
                        eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                            "Waifu2xSegment",
                            "page=$pageIndex abort reason=infer-null index=$segIndex/$plannedSegments " +
                                "rows=[$keepStart,$keepEnd) aborted=${Waifu2x.wasAborted(pageIndex)}",
                        )
                        return false
                    }
                    segOut = raw
                    val segEngine = Waifu2x.engineFor(pageIndex)
                    if (engine == null) {
                        engine = segEngine
                    } else if (engine != segEngine) {
                        eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                            "Waifu2xSegment",
                            "page=$pageIndex abort reason=engine-switch $engine->$segEngine " +
                                "index=$segIndex",
                        )
                        return false
                    }
                    if (segTiming.waitMs >= 0) waitSum += segTiming.waitMs
                    if (segTiming.procMs >= 0) procSum += segTiming.procMs
                    if (segTiming.nativeInferenceMs >= 0) {
                        pureSum += segTiming.nativeInferenceMs
                    } else {
                        pureValid = false
                    }
                    retryLossSum += segTiming.retryLossMs
                    mask?.let { neutralizeChroma(raw, it, maskWidth) }
                    // Komiho (2027-01-02): 段间交叉淡化 —— 上一段在缝合区 [seam-overlap, seam+overlap)
                    // 的输出（pendingTail）与当前段同区输出按线性权重混合（上一段权重 1→0），
                    // 混合后的条带一次性交付；区两端各自保有完整 overlap 行的模型上下文。
                    val seam = keepStart
                    if (segIndex > 0) {
                        val pt = pendingTail
                        if (pt != null) {
                            val zoneStart = maxOf(0, seam - overlap)
                            val zoneEnd = minOf(height, seam + overlap)
                            val zoneRows2x = (zoneEnd - zoneStart) * outScale
                            if (zoneRows2x > 0 && pt.height == zoneRows2x) {
                                val blended = Bitmap.createBitmap(outWidth, zoneRows2x, Bitmap.Config.ARGB_8888)
                                val bc = Canvas(blended)
                                bc.drawBitmap(pt, 0f, 0f, copyPaint)
                                val curTop2x = (zoneStart - inStart) * outScale
                                val ramp = zoneRows2x - 1
                                for (r in 0 until zoneRows2x) {
                                    copyPaint.alpha = if (ramp <= 0) 255 else ((r * 255f) / ramp).roundToInt().coerceIn(0, 255)
                                    bc.drawBitmap(
                                        raw,
                                        Rect(0, curTop2x + r, outWidth, curTop2x + r + 1),
                                        Rect(0, r, outWidth, r + 1),
                                        copyPaint,
                                    )
                                }
                                copyPaint.alpha = 255
                                sink(blended, 0, zoneStart * outScale, zoneRows2x)
                                blended.recycle()
                                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                                    "Waifu2xSegment",
                                    "page=$pageIndex seg=${segIndex + 1}/$plannedSegments " +
                                        "blend zone=[$zoneStart,$zoneEnd) rows2x=$zoneRows2x",
                                )
                            }
                            pt.recycle()
                            pendingTail = null
                        }
                    }
                    // 缝合区之下、下一段缝合区之上的保留区按页内绝对坐标交付。
                    val deliverStart = if (segIndex == 0) keepStart else minOf(height, seam + overlap)
                    val deliverEnd = if (keepEnd < height) maxOf(deliverStart, keepEnd - overlap) else keepEnd
                    if (deliverEnd > deliverStart) {
                        sink(
                            raw,
                            (deliverStart - inStart) * outScale,
                            deliverStart * outScale,
                            (deliverEnd - deliverStart) * outScale,
                        )
                    }
                    // 为下一道缝合留出 ±overlap 的输出条（本段 raw 在 finally 回收，先拷出）。
                    if (keepEnd < height) {
                        val zStart = maxOf(0, keepEnd - overlap)
                        val zEnd = minOf(height, keepEnd + overlap)
                        val zRows2x = (zEnd - zStart) * outScale
                        val tailTop2x = (zStart - inStart) * outScale
                        val tail = Bitmap.createBitmap(outWidth, zRows2x, Bitmap.Config.ARGB_8888)
                        Canvas(tail).drawBitmap(
                            raw,
                            Rect(0, tailTop2x, outWidth, tailTop2x + zRows2x),
                            Rect(0, 0, outWidth, zRows2x),
                            copyPaint,
                        )
                        pendingTail?.recycle()
                        pendingTail = tail
                    }
                    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                        "Waifu2xSegment",
                        "page=$pageIndex seg=${segIndex + 1}/$plannedSegments " +
                            "keep=[$keepStart,$keepEnd) in=[$inStart,$inEnd) " +
                            "engine=$segEngine ms=${SystemClock.uptimeMillis() - segStartMs}",
                    )
                } finally {
                    if (segOut != null && segOut !== segSrc && segOut !== segInputRef) segOut.recycle()
                    if (segSrc != null && segSrc !== segInputRef) segSrc.recycle()
                    if (segInputRef != null) segInputRef.recycle()
                }
                segIndex++
                keepStart = keepEnd
            }
            timing?.let {
                it.waitMs = waitSum
                it.procMs = procSum
                it.nativeInferenceMs = if (pureValid) pureSum else -1L
                it.retryLossMs = retryLossSum
            }
            eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                "Waifu2xSegment",
                "done page=$pageIndex segments=$segIndex engine=$engine " +
                    "totalMs=${SystemClock.uptimeMillis() - startMs} out=${outWidth}x$outHeight",
            )
            return true
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Segmented strip failed; keeping original" }
            eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                "Waifu2xSegment",
                "page=$pageIndex abort reason=exception ${t.javaClass.simpleName}",
            )
            return false
        } finally {
            pendingTail?.recycle()
            pendingTail = null
        }
    }

    /**
     * Komiho (2027-01-01): P1#5 分段增强的分块产出。
     * chunks 自上而下排列、宽度一致；chunkRows2x[i] = chunks[i] 的「拥有」2x 行数（不含
     * 上下文行）；totalRows2x = Σ chunkRows2x。Komiho (2027-01-02)：chunks[i] 的位图在其
     * 拥有区上下各带 ctx 行重采样上下文（底部恒为 ctx，页尾为末行复制；见
     * [enhanceSegmentedStripToChunks]），高度 = padTop + chunkRows2x[i] + ctx，拥有区从
     * padTop = min(ctx, 拥有区起点) 行开始。
     * P1 阶段由 [composeStripChunks] 拼回单图走现有显示链路；P2 起显示层直接消费块列表
     * （见 docs/webtoon-chunked-display-plan.md）。
     */
    data class StripChunks(
        val chunks: List<Bitmap>,
        val chunkRows2x: List<Int>,
        val totalRows2x: Int,
    )

    /**
     * Komiho (2027-01-01): P1#5 分段「分块产出」开关（拼合校验期 debug 用）。
     * true = 分块产出 + 拼合校验；false = 旧的单图拼接路径（一键回退）。
     */
    @Volatile
    private var segmentedChunkMode = true

    /** debug-only：异常时一键回退旧单图拼接路径。 */
    fun debugSetSegmentedChunkMode(enabled: Boolean) {
        segmentedChunkMode = enabled
    }

    /**
     * P1#5 分段增强入口：按 [segmentedChunkMode] 选择「分块产出 + 拼合校验」或旧单图拼接。
     * 对外签名/失败语义不变（null = 失败/被抢占，调用方 markInterrupted 并保留原图）。
     */
    private fun enhanceSegmentedStrip(
        input: Bitmap,
        preferences: ReaderPreferences,
        sourceTag: String,
        timing: Waifu2x.Timing?,
        pageIndex: Int,
    ): Bitmap? {
        if (!segmentedChunkMode) {
            return enhanceSegmentedStripLegacy(input, preferences, sourceTag, timing, pageIndex)
        }
        val strip = enhanceSegmentedStripToChunks(input, preferences, sourceTag, timing, pageIndex)
            ?: return null
        // P1 拼合校验：按旧路径同一 cap 口径（MAX_ENHANCE_OUTPUT_PIXELS）拼回单图。
        // 显示层 P2 起直接消费 StripChunks，本函数的拼合即退出历史舞台。
        return composeStripChunks(strip, MAX_ENHANCE_OUTPUT_PIXELS)
    }

    /**
     * Komiho (2027-01-02): P1#5-P2 显示层入口 —— 满足分块门控的超长页直接产出块列表
     * （不拼合、不做 36MP 收口，保留 2x 分辨率）。返回 null = 不满足门控（调用方走普通
     * enhance 路径）或失败/被抢占（调用方 markInterrupted 并保留原图）。
     */
    fun enhanceStripChunks(
        input: Bitmap,
        preferences: ReaderPreferences = Injekt.get(),
        sourceTag: String = "",
        timing: Waifu2x.Timing? = null,
        pageIndex: Int = -1,
    ): StripChunks? {
        val mode = effectiveMode(preferences)
        val segmentLongStrip = mode == ENHANCE_MODE_AI_UPX2 &&
            outputPixelsFor(input, mode, preferences) * 4.0 > CHUNK_TRIGGER_BYTES &&
            canSegmentLongStrip(input, preferences)
        if (!segmentLongStrip) return null
        // 与 enhance() 同款降噪预处理（默认关），保证分块产出与整图路径的输入一致。
        var src = input
        val denoiseLevel = preferences.denoiseLevel.get()
        if (denoiseLevel != 0) {
            src = denoiseForAi(src, denoiseLevel, sourceTag)
        }
        val chunks = enhanceSegmentedStripToChunks(src, preferences, sourceTag, timing, pageIndex)
        if (src !== input) src.recycle()
        return chunks
    }

    /** 旧路径（P1#5 回退开关）：逐段拷进一张 2x 整图，行为与改造前逐位一致。 */
    private fun enhanceSegmentedStripLegacy(
        input: Bitmap,
        preferences: ReaderPreferences,
        sourceTag: String,
        timing: Waifu2x.Timing?,
        pageIndex: Int,
    ): Bitmap? {
        val outScale = resolveAiModel(preferences).scale.coerceAtLeast(1)
        val copyPaint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
            isDither = false
        }
        val outputBitmap = try {
            Bitmap.createBitmap(
                input.width * outScale,
                input.height * outScale,
                Bitmap.Config.ARGB_8888,
            )
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) {
                "Segmented strip: final bitmap allocation failed " +
                    "(${input.width * outScale}x${input.height * outScale})"
            }
            eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                "Waifu2xSegment",
                "page=$pageIndex abort reason=alloc-final",
            )
            return null
        }
        val ok = enhanceSegmentedStripBands(input, preferences, sourceTag, timing, pageIndex) { raw, srcTop2x, dstTop2x, rows2x ->
            Canvas(outputBitmap).drawBitmap(
                raw,
                Rect(0, srcTop2x, input.width * outScale, srcTop2x + rows2x),
                Rect(0, dstTop2x, input.width * outScale, dstTop2x + rows2x),
                copyPaint,
            )
        }
        if (!ok) {
            runCatching { outputBitmap.recycle() }
            return null
        }
        return outputBitmap
    }

    /**
     * P1#5 分块产出（流式切块 + 上下文行）。Komiho (2027-01-02) 重写：
     *
     * 旧实现按 sink 交付边界逐段切块（混合区是独立交付 → 每道段缝合两侧各多一个块边界），
     * 且 compose 对每块用各自的整数 dst 高度独立重采样 —— 块交界处采样相位跳变（本地比例
     * ≠ 全局 factor）与块位图边缘钳位叠加，在每道段缝合 ±overlap 处留下横缝（用户实测
     * 「结合缝仍在原位置」）。现在：
     *  - 分块只看全局字节上限 [CHUNK_MAX_BYTES]：按「虚拟整图（2x 流）」顺序累计拥有行数，
     *    每块拥有行数 ≤ maxChunkRows2x，与 sink 交付/段缝合位置解耦（blend 区落在块内部）；
     *  - 每个块位图上下各多带 [ctx] 行相邻输出作为重采样上下文（[ctx] 由 compose 的
     *    回缩因子推导，保证任何 dst 行的采样核完全落在块内），compose 才能用全局浮点映射
     *    逐像素复现「整图单次回缩」；最后一块的底部上下文也补齐到 [ctx] 行（页尾用末行复制
     *    填充），保证 compose 的映射矩形底边严格盖过 dstH —— 否则最后一行只有 0.57 行重叠，
     *    会得到 alpha≈0.57 的半透明行（页底一条暗线）；
     *  - 拥有行数记在 [StripChunks.chunkRows2x]（不含上下文行），[StripChunks.chunks] 的
     *    位图高度 = padTop + owned + ctx。
     */
    private fun enhanceSegmentedStripToChunks(
        input: Bitmap,
        preferences: ReaderPreferences,
        sourceTag: String,
        timing: Waifu2x.Timing?,
        pageIndex: Int,
    ): StripChunks? {
        val outScale = resolveAiModel(preferences).scale.coerceAtLeast(1)
        val outWidth = input.width * outScale
        val total2x = input.height * outScale
        val maxChunkRows2x = ((CHUNK_MAX_BYTES / 4) / outWidth).toInt().coerceAtLeast(1)
        val chunks = ArrayList<Bitmap>()
        val rows = ArrayList<Int>()
        val copyPaint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
            isDither = false
        }
        val pixels2x = outWidth.toDouble() * total2x.toDouble()
        val factor = if (pixels2x > MAX_ENHANCE_OUTPUT_PIXELS) {
            sqrt(MAX_ENHANCE_OUTPUT_PIXELS / pixels2x).toFloat()
        } else {
            1f
        }
        // 上下文行数：双线性半核在块内的最大外扩 ≈ 0.5/factor + 0.5 行，向上取整再留 1 行余量。
        // 与 [composeStripChunks] 同一公式，两边必须一致。
        val ctx = maxOf(2, ceil(0.5 / factor).toInt() + 1)

        // 流式切块状态（跨 sink 交付保持）
        var streamPos = 0 // 已进入流的 2x 行数
        var curPiece: Bitmap? = null // 正在收集拥有区的新块
        var curFillRow = 0
        var curOwnedLeft = 0
        var curOwned = 0
        var curPadBottom = 0
        var prevPiece: Bitmap? = null // 已收满拥有区、等待回填底部上下文的上一块
        var prevFillRow = 0
        var prevNeed = 0
        val carry = IntArray(ctx * outWidth) // 流末尾 ctx 行（下一块的顶部上下文）
        var carryLen = 0

        fun ensureCurPiece() {
            if (curPiece != null || streamPos >= total2x) return
            val owned = minOf(maxChunkRows2x, total2x - streamPos)
            val padTop = minOf(ctx, streamPos)
            // Komiho (2027-01-02): 最后一块的底部上下文也恒为 ctx 行（页尾不足部分在收尾时用
            // 末行复制填充）。compose 的映射矩形底边 = (拥有区终点 + padBottom)×factor，
            // 必须严格盖过 dstH 才能让每个 dst 行被 Skia 判定为「完全覆盖」；若页尾 padBottom=0，
            // 底边 = total2x×factor ≈ 16970.57 < dstH=16971，最后一行只有 0.57 行重叠 → alpha≈0.57
            // 半透明行（浅色画面上是一条横贯全宽的暗线，即「页底结合缝」；旧路径
            // createScaledBitmap 的映射矩形恰好等于目标尺寸，没有这个缺陷）。非末块维持
            // min(ctx, 剩余行)，保证底部上下文总有后续真实行可填。
            val end = streamPos + owned
            val padBottom = if (end >= total2x) ctx else minOf(ctx, total2x - end)
            val bmp = Bitmap.createBitmap(outWidth, padTop + owned + padBottom, Bitmap.Config.ARGB_8888)
            if (padTop > 0) {
                bmp.setPixels(carry, (carryLen - padTop) * outWidth, outWidth, 0, 0, outWidth, padTop)
            }
            curPiece = bmp
            curFillRow = padTop
            curOwnedLeft = owned
            curOwned = owned
            curPadBottom = padBottom
        }

        fun closeCurPieceIfDone() {
            val bmp = curPiece ?: return
            if (curOwnedLeft != 0) return
            chunks += bmp
            rows += curOwned
            if (curPadBottom > 0) {
                prevPiece = bmp
                prevFillRow = curFillRow
                prevNeed = curPadBottom
            } else {
                prevPiece = null
                prevNeed = 0
            }
            curPiece = null
            curFillRow = 0
            curOwnedLeft = 0
        }

        val ok = enhanceSegmentedStripBands(input, preferences, sourceTag, timing, pageIndex) { raw, srcTop2x, _, rows2x ->
            var srcOff = srcTop2x
            var left = rows2x
            while (left > 0) {
                ensureCurPiece()
                var step = left
                if (curPiece != null) step = minOf(step, curOwnedLeft)
                if (prevPiece != null) step = minOf(step, prevNeed)
                if (step <= 0) break
                // 同一批流行：既回填上一块的底部上下文，也进当前块的拥有区
                val pp = prevPiece
                if (pp != null) {
                    Canvas(pp).drawBitmap(
                        raw,
                        Rect(0, srcOff, outWidth, srcOff + step),
                        Rect(0, prevFillRow, outWidth, prevFillRow + step),
                        copyPaint,
                    )
                    prevFillRow += step
                    prevNeed -= step
                    if (prevNeed == 0) prevPiece = null
                }
                val cp = curPiece
                if (cp != null) {
                    Canvas(cp).drawBitmap(
                        raw,
                        Rect(0, srcOff, outWidth, srcOff + step),
                        Rect(0, curFillRow, outWidth, curFillRow + step),
                        copyPaint,
                    )
                    curFillRow += step
                    curOwnedLeft -= step
                    closeCurPieceIfDone()
                }
                // 更新流末尾 carry（顶部上下文）
                val k = minOf(ctx, step)
                if (k == ctx) {
                    raw.getPixels(carry, 0, outWidth, 0, srcOff + step - k, outWidth, k)
                    carryLen = ctx
                } else {
                    val keep = minOf(ctx - k, carryLen)
                    if (keep > 0) {
                        System.arraycopy(carry, (carryLen - keep) * outWidth, carry, 0, keep * outWidth)
                    }
                    raw.getPixels(carry, keep * outWidth, outWidth, 0, srcOff + step - k, outWidth, k)
                    carryLen = keep + k
                }
                srcOff += step
                left -= step
                streamPos += step
            }
        }
        if (!ok) {
            chunks.forEach { runCatching { it.recycle() } }
            curPiece?.let { bmp -> if (!chunks.contains(bmp)) runCatching { bmp.recycle() } }
            return null
        }
        // 页尾：最后一块的底部上下文没有后续流行（见 ensureCurPiece 注释），用末行复制填满。
        val tailPiece = prevPiece
        if (tailPiece != null && prevNeed > 0) {
            val lastRow = prevFillRow - 1
            val rowBuf = IntArray(outWidth)
            tailPiece.getPixels(rowBuf, 0, outWidth, 0, lastRow, outWidth, 1)
            for (r in prevFillRow until prevFillRow + prevNeed) {
                tailPiece.setPixels(rowBuf, 0, outWidth, 0, r, outWidth, 1)
            }
        }
        return StripChunks(chunks, rows, rows.sum())
    }

    /**
     * Komiho (2027-01-01): P1#5 拼合校验 —— 把分块按 2x 行数垂直拼回单图，并按
     * [MAX_ENHANCE_OUTPUT_PIXELS] 收口（与旧路径 [capOutputSize] 同公式，尺寸逐位一致）。
     * 块在绘制后立即回收（P1 阶段块无任何消费者）；P2 起显示层直接消费块列表，本函数退役。
     *
     * Komiho (2027-01-02): 改为「全局映射 + 块内上下文」绘制 —— 每块用浮点 [Matrix]
     * （dstY = 流行 × factor）定位并 clipRect 到自己的 dst 行段，不再按各自整数 dst 高度
     * 独立拉伸；块上下自带的上下文行（见 [enhanceSegmentedStripToChunks]）保证任何 dst 行
     * 的采样核完全落在块内 → 结果与「整图单次回缩」逐像素等价，块交界不再有横缝。
     */
    private fun composeStripChunks(strip: StripChunks, maxPixels: Long): Bitmap? {
        val chunk0 = strip.chunks.firstOrNull() ?: return null
        val width = chunk0.width
        val totalH = strip.chunkRows2x.sum()
        if (totalH <= 0 || strip.chunks.size != strip.chunkRows2x.size) return null
        val pixels = width.toLong() * totalH.toLong()
        val factor = if (pixels > maxPixels) {
            sqrt(maxPixels.toDouble() / pixels.toDouble()).toFloat()
        } else {
            1f
        }
        val dstW = maxOf(1, (width * factor).roundToInt())
        var dstH = maxOf(1, (totalH * factor).roundToInt())
        // 两个维度各自四舍五入后乘积可能比 maxPixels 多出少量像素 → 外层 capOutputSize 会再触发
        // 一次几乎无用的整图重采样并多打一条 WARN。这里先把高度减到 product ≤ maxPixels，
        // 保证外层 cap 恒为 no-op（与旧路径「一次收口」语义一致）。
        while (dstW.toLong() * dstH.toLong() > maxPixels && dstH > 1) {
            dstH--
        }
        if (pixels > maxPixels) {
            logcat(LogPriority.WARN) {
                "Enhancement output cap: ${width}x$totalH (${pixels / 1_000_000}MP) " +
                    "-> ${dstW}x$dstH (cap=${maxPixels / 1_000_000}MP)"
            }
        }
        val out = try {
            Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Strip chunks compose failed (${dstW}x$dstH)" }
            eu.kanade.tachiyomi.diagnostic.DiagLog.w(
                "Waifu2xSegment",
                "page compose abort reason=alloc-final ${dstW}x$dstH",
            )
            return null
        }
        // 上下文行数与产出侧同公式（[enhanceSegmentedStripToChunks]），必须一致
        val ctx = maxOf(2, ceil(0.5 / factor).toInt() + 1)
        val paint = Paint().apply { isFilterBitmap = true }
        val canvas = Canvas(out)
        val matrix = Matrix()
        var ownerStart = 0
        try {
            for ((i, chunk) in strip.chunks.withIndex()) {
                val owned = strip.chunkRows2x[i]
                val padTop = minOf(ctx, ownerStart)
                val dTop = minOf(dstH, (ownerStart * factor).roundToInt())
                val dBottom = minOf(dstH, ((ownerStart + owned) * factor).roundToInt())
                if (dBottom > dTop) {
                    // 块内第 0 行 = 流行 (ownerStart - padTop)；全局映射 dstY = 流行 × factor。
                    // X 用 dstW/width 精确铺满（等价旧 capOutputSize 的横向映射），避免
                    // round(width×factor) 向上取整时最右列只被部分覆盖出半透明竖线。
                    matrix.setScale(dstW / width.toFloat(), factor)
                    matrix.postTranslate(0f, (ownerStart - padTop) * factor)
                    canvas.save()
                    canvas.clipRect(0, dTop, dstW, dBottom)
                    canvas.concat(matrix)
                    canvas.drawBitmap(chunk, 0f, 0f, paint)
                    canvas.restore()
                }
                ownerStart += owned
                if (!chunk.isRecycled) chunk.recycle()
            }
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Strip chunks compose draw failed" }
            return null
        }
        eu.kanade.tachiyomi.diagnostic.DiagLog.d(
            "Waifu2xSegment",
            "compose chunks=${strip.chunks.size} rows2x=${strip.totalRows2x} " +
                "out=${out.width}x${out.height} factor=$factor ctx=$ctx",
        )
        return out
    }

    /**
     * Komiho: GPU AI upscale branch — used when [ReaderPreferences.enhancementMode] is 5.
     *
     * The bundled ncnn model is a fixed 2x network, so [ReaderPreferences.lanczosScale] does
     * not choose the AI output size. When this ABI has no Vulkan build (or inference fails)
     * we fall back to the CPU Lanczos3 resampler at the configured scale, so the page is
     * still enlarged instead of silently staying at its original size.
     */
    private fun enhanceWithGpu(
        input: Bitmap,
        preferences: ReaderPreferences,
        sourceTag: String = "",
        timing: Waifu2x.Timing? = null,
        pageIndex: Int = -1,
    ): Bitmap? {
        if (Waifu2x.isSupported) {
            // Komiho: model and tile geometry are user preferences. Both are pushed before
            // the pass and applied lazily — only a real change reaches the native side
            // (the model rebuilds the engine, the tile size takes the engine lock).
            // 2026-09-19 模型插件化: the persisted id may belong to a plugin model package,
            // so resolve through the registry (which lazily scans plugin APKs once per
            // process) instead of the built-in enum alone — 解析见 [resolveAiModel]，
            // [enhance] 也要用它（灰度掩膜判定），所以不在这里重复一份。
            val app = Injekt.get<Application>()
            Waifu2x.setModel(resolveAiModel(preferences))
            // Komiho（跨 HTP 试验期）：不接 onQnnFallback —— 回写偏好会把用户选的 NPU
            // 条目改成 Default，导致「换台机器重试同一个模型」这件事做不了。失败只留日志
            // （Waifu2x 的 `NPU UNAVAILABLE` WARN 带 on-chip arch），当页仍回落 Vulkan 出图。
            // 回落现在是**可见**的：角标读 Waifu2x.lastEngine，QNN 没跑成就会显示 GPU OK。
            Waifu2x.setTileSize(preferences.aiTileSize.get())

            // Komiho (2026-10-16): 可见页宁可等也不降级。issue #8 的要求原话是「可见页保证 NPU
            // 超分，不回退 CPU；如果 NPU 来不及，短暂等待或黑屏可以接受；预取页可以跳过或取消」。
            // 所以「被打断」按两类分别处理：
            //  - 本页是**当前可见页** → 有界重试（每轮重算可见性：用户翻走就立刻停，不形成重试风暴）；
            //  - 其它页（预取、已被翻走） → 保持原解码图，既不重试也不跑 CPU 兜底（原逻辑）。
            // 可见页重试用尽后同样**保持原图、不回退 CPU**（严格按用户选择），角标如实显示跳过。
            var retry = 0
            val retryDeadline = SystemClock.uptimeMillis() + VISIBLE_RETRY_WINDOW_MS
            while (true) {
                val attemptStart = SystemClock.uptimeMillis()
                Waifu2x.process(
                    app,
                    input,
                    id = pageIndex,
                    tag = sourceTag,
                    timing = timing,
                )?.let { upscaled ->
                    // Komiho (2026-09-30): AI 2x 结果默认直接交 SSIV 缩放显示（2026-09-26 定稿）。
                    // 可选开关 [ReaderPreferences.aiAreaDownscale] 开启后，由解码器按视图尺寸
                    // 走 [areaDownscaleToDisplay] 面积回缩 —— SSIV 对 bitmap 源是整图双线性缩小、
                    // 无低通，AI 2x 的高频网点会拍频出摩尔纹（回缩在解码器做，因为它持有视图尺寸）。
                    return upscaled
                }
                val attemptMs = SystemClock.uptimeMillis() - attemptStart
                if (!Waifu2x.wasAborted(pageIndex)) break
                // Komiho (2026-10-16): 当场把「本页被抢占过」登记到应用层 —— 原生那个打断记录
                // （单槽）会被下一次推理清掉，几百毫秒后停顿补算再来查必然为 false（issue #8：
                // 兜底因此从未生效）。登记后：这份降级结果会被判为「可重试」而不进预处理缓存，
                // 角标如实显示跳过，停顿时 holder 还能补算一次。
                EnhanceTimings.markInterrupted(pageIndex)
                if (pageIndex < 0 || pageIndex != Waifu2x.visiblePageIndex) {
                    // Komiho (2026-10-01): 被抢占的**非可见页**不跑 CPU 兜底 —— 那一整幅重采样要占住
                    // CPU 0.5~1 秒（还会和别的页的增强抢核），而这一页之所以被打断，正是因为可见页
                    // 已经换人；它的原始解码图本来就在屏幕上，AI 结果稍后重算时自然会再来。
                    // 返回 null 等于「保持原始解码图」。
                    logcat(LogPriority.DEBUG) { "AI upscale preempted; keeping original decode" }
                    return null
                }
                // 这次尝试产出的图不会被用上 ⇒ 记成重试损失，角标据此剔除（见 Timing.retryLossMs）。
                timing?.let { it.retryLossMs += attemptMs }
                if (retry >= VISIBLE_RETRY_LIMIT || SystemClock.uptimeMillis() >= retryDeadline) {
                    logcat(LogPriority.WARN) {
                        "AI upscale still preempted on visible page $pageIndex after " +
                            "${retry + 1} attempt(s); keeping original decode"
                    }
                    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                        "Waifu2xEnsure",
                        "page=$pageIndex give-up retry=$retry reason=preempted keep=original",
                    )
                    return null
                }
                retry++
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "Waifu2xEnsure",
                    "page=$pageIndex retry=$retry reason=preempted tag=${sourceTag.ifEmpty { "?" }}",
                )
                // 退避一下：被打断的那次推理是在 tile 边界返回的，让它先真正退出 g_lock，
                // 否则新请求会又一次排在它后面（甚至又被同一条打断盯上）。
                try {
                    Thread.sleep(VISIBLE_RETRY_BACKOFF_MS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            logcat(LogPriority.WARN) { "AI upscale produced no result; kept original (engine produced no result)" }
        } else {
            logcat(LogPriority.WARN) { "AI upscale unavailable for this ABI; kept original" }
        }

        // Komiho (2026-10-25): GPU / NPU 模型下**没有 CPU 兜底** —— 没结果就保持原图。
        // 三条理由：
        //  1. CPU Lanczos 占 0.6~1s，会和下一页的推理抢核；失败后跑兜底只会把连锁放大；
        //  2. 返回一张非空位图会被上层当成「已增强」，那一页从此不再补算（就是 CPU OK 卡死）；
        //  3. 设备能力不足（无 Vulkan / 无 HTP）应当由模型列表按能力隐藏
        //     （见 [Waifu2x.isModelSupported]），不该用兜底把它掩盖成「看起来在跑」。
        // 这里登记「可重试」→ 停稳后由 `PagerPageHolder.maybeReEnhance` 补算。
        // CPU 重采样档（mode 2/3）是用户显式选择的另一条分支，不经过这里。
        EnhanceTimings.markInterrupted(pageIndex)
        return null
    }

    /**
     * Komiho: AI 面积回缩 —— AI 2x 输出相对显示尺寸的缩比 < [AREA_DOWNSCALE_TRIGGER] 时，
     * 用高斯核（σ = 0.5×[strength]，支撑窗 3σ 随缩比放大）压回显示带通再交 SSIV。
     *
     * 摩尔纹根因：SSIV 对 bitmap 源走非瓦片路径，`FilterBitmap` 双线性整图缩小没有低通
     * （每屏幕像素仅 2×2 tap），AI 2x 的高频网点与屏幕像素网格拍频。第一版软边 box 的
     * 积分窗只有 ~1/缩比 个源像素，盖不住 AI 2x 后 6~16px 的网点晶格周期，0.655 缩比
     * 实测残留低频云纹 —— 高斯的窗口随 [strength] 放大才能把晶格积成均匀灰（轻/中/强
     * ≈ 4.6/7/9px 窗口）；滚降平滑无振铃，线稿由 AI 2x 预先锐化、适度模糊可接受。
     *
     * 契约：不回收入参；返回新位图或入参本身。长条（[isTallStrip]）只按宽度算 fit
     * （与解码侧 fitRatio 同口径，高度是滚动维度）；视图尺寸未知（<=0 / 未布局 /
     * Int.MAX_VALUE）时原样返回。任何失败都原样返回，绝不阻断出图。
     */
    fun areaDownscaleToDisplay(
        bitmap: Bitmap,
        viewWidth: Int,
        viewHeight: Int,
        isTallStrip: Boolean,
        strength: Float = 1f,
    ): Bitmap {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return bitmap
        if (viewWidth <= 0 || viewWidth == Int.MAX_VALUE) return bitmap
        if (!isTallStrip && (viewHeight <= 0 || viewHeight == Int.MAX_VALUE)) return bitmap

        val fit = if (isTallStrip) {
            viewWidth / bitmap.width.toFloat()
        } else {
            min(
                viewWidth / bitmap.width.toFloat(),
                viewHeight / bitmap.height.toFloat(),
            )
        }
        if (fit <= 0f || fit >= AREA_DOWNSCALE_TRIGGER) return bitmap

        val targetW = maxOf(1, (bitmap.width * fit).roundToInt()).coerceAtMost(bitmap.width)
        val targetH = maxOf(1, (bitmap.height * fit).roundToInt()).coerceAtMost(bitmap.height)
        if (targetW == bitmap.width && targetH == bitmap.height) return bitmap

        // native 只读输入像素（输出是它自建的位图），无需 mutable —— 与 [ensureArgb] 的
        // 可变要求不同，避免为一次降采样做整图拷贝。AI/重采样输出恒为 ARGB_8888，
        // copy 路径纯防御。
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            try {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } catch (t: Throwable) {
                null
            }
        } ?: return bitmap

        val out: Bitmap? = try {
            nativeAreaDownscaleTo(argb, targetW, targetH, strength.coerceIn(0.5f, 3f)).takeIf { it !== argb }
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Area downscale failed; keeping full size" }
            null
        }
        // 中间副本（若有）无消费者即回收；入参所有权归调用方。
        if (argb !== bitmap) argb.recycle()
        return out ?: bitmap
    }

    /**
     * Komiho (2026-10-01): AI 灰度掩膜（治电子漫画网点色块）。扫描 [src]，把通道发散度
     * ≤ [GRAY_CHROMA_THRESHOLD] 的像素钳位为中性（R=G=B=亮度），并返回灰度掩膜
     * (ByteArray, srcWidth) 供 [neutralizeChroma] 在推理输出上消费。彩色像素原样保留、
     * 掩膜记 0 —— 彩色漫画整页掩膜近似空集，行为与无掩膜完全一致。
     *
     * 原理：色块来自模型对各通道的独立卷积在灰度输入上产生通道发散；输入钳位 + 输出
     * 中和后灰度像素的色度被钳死在中性，色块从根上不可能产生。
     * 返回 (位图, (掩膜, 宽))：位图可能是入参本身（已可变 ARGB）也可能是副本；
     * 失败/无需处理返回入参本身且第二元为 null 掩膜（调用方按 null 跳过中和）。
     */
    private fun clampGrayForAi(src: Bitmap): Pair<Bitmap, Pair<ByteArray, Int>?> {
        if (src.isRecycled || src.width <= 0 || src.height <= 0) return src to null
        val argb = if (src.config == Bitmap.Config.ARGB_8888 && src.isMutable) {
            src
        } else {
            try {
                src.copy(Bitmap.Config.ARGB_8888, true) ?: return src to null
            } catch (t: Throwable) {
                return src to null
            }
        }
        val w = argb.width
        val h = argb.height
        val pixels = IntArray(w * h)
        argb.getPixels(pixels, 0, w, 0, 0, w, h)
        val mask = ByteArray(w * h)
        var grayCount = 0
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val divergence = maxOf(
                kotlin.math.abs(r - g),
                kotlin.math.abs(g - b),
                kotlin.math.abs(r - b),
            )
            if (divergence <= GRAY_CHROMA_THRESHOLD) {
                val y = (r * 299 + g * 587 + b * 114) / 1000
                pixels[i] = (0xFF shl 24) or (y shl 16) or (y shl 8) or y
                mask[i] = 1
                grayCount++
            }
        }
        if (grayCount == 0) {
            // 整页彩色：钳位无效果，掩膜也不必建。
            if (argb !== src) {
                src.recycle()
            }
            return src to null
        }
        argb.setPixels(pixels, 0, w, 0, 0, w, h)
        logcat(LogPriority.DEBUG) {
            "Gray mask: ${grayCount * 100 / (w * h)}% gray (${w}x$h)"
        }
        return argb to (mask to w)
    }

    /**
     * Komiho: 推理输出中和 —— 掩膜标记的灰度像素（按 [srcWidth] 缩放到输出坐标）把
     * 输出色度中和为输出亮度。任何失败静默跳过（绝不阻断出图）。
     */
    private fun neutralizeChroma(result: Bitmap, mask: ByteArray, srcWidth: Int) {
        if (result.isRecycled || result.config != Bitmap.Config.ARGB_8888 || !result.isMutable) {
            return
        }
        val scale = result.width / srcWidth
        if (scale <= 0) return
        try {
            val w = result.width
            val h = result.height
            val pixels = IntArray(w * h)
            result.getPixels(pixels, 0, w, 0, 0, w, h)
            for (y in 0 until h) {
                val srcRow = (y / scale) * srcWidth
                var idx = y * w
                for (x in 0 until w) {
                    if (mask[srcRow + x / scale].toInt() == 1) {
                        val p = pixels[idx]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        val y8 = (r * 299 + g * 587 + b * 114) / 1000
                        pixels[idx] = (p and 0xFF000000.toInt()) or (y8 shl 16) or (y8 shl 8) or y8
                    }
                    idx++
                }
            }
            result.setPixels(pixels, 0, w, 0, 0, w, h)
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Chroma neutralize failed; keeping output" }
        }
    }

    /** Returns [input] if it is already a mutable ARGB_8888 bitmap, otherwise a copy. */
    private fun ensureArgb(input: Bitmap): Bitmap? {
        if (input.config == Bitmap.Config.ARGB_8888 && input.isMutable) {
            return input
        }
        // MihonSY fix: RGB_565 sources (Coil's memory-saving default) have no alpha
        // channel and Bitmap.copy()/Canvas conversion may fill alpha with 0, making
        // the Lanczos3 alpha-weighted resampler output fully transparent (black).
        // Copy to ARGB_8888 and force the alpha channel opaque.
        val copied = input.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        if (input.config != Bitmap.Config.ARGB_8888) {
            copied.setHasAlpha(false)
        }
        return copied
    }
}

/**
 * MihonSY: thrown when enhancement produced no bitmap (failed or skipped), so the
 * submit() flow can surface a non-success outcome to the reader badge.
 */
class NoEnhancementException : Exception("Enhancement produced no result")
