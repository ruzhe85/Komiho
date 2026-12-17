package eu.kanade.tachiyomi.ui.reader.panel

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import eu.kanade.tachiyomi.data.coil.TachiyomiImageDecoder
import eu.kanade.tachiyomi.diagnostic.DiagLog
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerPreparedPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.decoder.ImageDecoder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/**
 * Komiho: 分镜检测的异步入口。
 *
 * 这里刻意不把分镜结果塞进 [PagerPreparedPage]：
 * - 位图预处理缓存只有 3 项，分镜元数据很小，生命周期完全不同；
 * - 页面增强/缩放变化不应该让分镜框失效；
 * - 检测失败、模型加载失败都必须能独立退化，不影响页面显示。
 */
class PanelRepository(private val context: Context) {

    data class Key(
        val page: ReaderPage,
        val extraPage: ReaderPage?,
        val rightToLeft: Boolean,
        val spread: Boolean,
        val invertDoublePages: Boolean,
        val orderingMode: PanelOrderingMode = PanelOrderingMode.AUTO,
        val viewportHeightWidth: Float = 0f,
        val transformKey: String,
        val modelVersion: Int = MODEL_VERSION,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val detectMutex = Mutex()
    private val cache = LruCache<Key, PanelPage>(CACHE_SIZE)
    /** 无分镜/不可靠结果的短时负缓存，避免同一页反复跑 TFLite。 */
    private val unusableCache = LruCache<Key, Long>(CACHE_SIZE)
    private val inFlight = LinkedHashMap<Key, InFlight>()
    private val generation = AtomicInteger(0)

    private var visibleKey: Key? = null
    private var detector: TflitePanelDetector? = null
    private var detectorLoadAttempts = 0

    private data class InFlight(
        val deferred: Deferred<PanelPage>,
        val prewarm: Boolean,
    )

    fun cached(key: Key): PanelPage? = synchronized(lock) {
        cache.get(key)?.let { return it }
        val failedAt = unusableCache.get(key) ?: return null
        if (SystemClock.uptimeMillis() - failedAt <= NEGATIVE_CACHE_MS) {
            PanelPage.fullPage()
        } else {
            unusableCache.remove(key)
            null
        }
    }

    fun request(
        key: Key,
        prepared: PagerPreparedPage,
        cropBorders: Boolean,
        cropBordersAggressive: Boolean,
        prewarm: Boolean = false,
        visible: Boolean = false,
    ): Deferred<PanelPage> {
        if (visible) synchronized(lock) { visibleKey = key }
        cached(key)?.let { return CompletableDeferred(it) }

        synchronized(lock) {
            inFlight[key]?.let {
                // 预热请求被可见页接管后，不能再按“预热”优先级淘汰。
                if (visible && it.prewarm) {
                    inFlight[key] = it.copy(prewarm = false)
                }
                return it.deferred
            }
            // 预热不能把当前页检测挤出去；队列满时直接放弃预热。
            if (prewarm && inFlight.size >= MAX_IN_FLIGHT - 1) {
                return CompletableDeferred(PanelPage.fullPage())
            }
            // 快速翻页时限制在飞数量。Deferred 闭包会持有 prepared（含整页 Bitmap），
            // 无界排队会让旧页在后台一直占内存。优先淘汰预热，其次淘汰非可见页，
            // 绝不为了塞新请求而取消当前可见页。
            while (inFlight.size >= MAX_IN_FLIGHT) {
                val victim = inFlight.entries
                    .firstOrNull { it.value.prewarm && it.key != visibleKey }?.key
                    ?: inFlight.entries.firstOrNull { it.key != visibleKey }?.key
                    ?: break
                val removed = inFlight.remove(victim) ?: break
                removed.deferred.cancel()
            }
            val requestGeneration = generation.get()
            val deferred = scope.async(start = CoroutineStart.LAZY) {
                val result = try {
                    detect(
                        prepared = prepared,
                        rightToLeft = key.rightToLeft,
                        spread = key.spread,
                        invertDoublePages = key.invertDoublePages,
                        orderingMode = key.orderingMode,
                        viewportHeightWidth = key.viewportHeightWidth,
                        cropBorders = cropBorders,
                        cropBordersAggressive = cropBordersAggressive,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    DiagLog.e(TAG, "panel detection crashed; fall back to full page", error)
                    PanelPage.fullPage()
                }
                synchronized(lock) {
                    // clear()/close()/章节切换后，即使原生推理无法中断，也不能把旧结果写回。
                    // 失败/整页兜底不缓存：一次瞬时 OOM 不能让这一页本次会话永远不再检测。
                    if (generation.get() == requestGeneration && result.isUsable) {
                        cache.put(key, result)
                        unusableCache.remove(key)
                    } else if (generation.get() == requestGeneration && !result.isUsable) {
                        unusableCache.put(key, SystemClock.uptimeMillis())
                        DiagLog.d(TAG, "negative-cache unusable result page=${key.page.index}")
                    }
                }
                result
            }
            inFlight[key] = InFlight(deferred, prewarm)
            deferred.invokeOnCompletion {
                synchronized(lock) {
                    if (inFlight[key]?.deferred === deferred) inFlight.remove(key)
                }
            }
            deferred.start()
            return deferred
        }
    }

    private suspend fun detect(
        prepared: PagerPreparedPage,
        rightToLeft: Boolean,
        spread: Boolean,
        invertDoublePages: Boolean,
        orderingMode: PanelOrderingMode,
        viewportHeightWidth: Float,
        cropBorders: Boolean,
        cropBordersAggressive: Boolean,
    ): PanelPage = detectMutex.withLock {
        val activeDetector = ensureDetector()
        if (activeDetector == null) {
            return@withLock PanelPage.fullPage()
        }

        val bitmap = decodePreview(prepared, cropBorders, cropBordersAggressive)
        if (bitmap == null) {
            DiagLog.w(TAG, "preview decode failed; fall back to full page")
            return@withLock PanelPage.fullPage()
        }

        try {
            activeDetector.detect(
                bitmap,
                rightToLeft,
                spread,
                invertDoublePages,
                orderingMode,
                viewportHeightWidth,
            )
        } finally {
            if (bitmap !== prepared.decodedBitmap) {
                runCatching { bitmap.recycle() }
            }
        }
    }

    private suspend fun ensureDetector(): TflitePanelDetector? {
        detector?.let { return it }
        if (detectorLoadAttempts >= MAX_DETECTOR_LOAD_ATTEMPTS) return null
        detectorLoadAttempts++
        detector = TflitePanelDetector.tryCreate(context)
        return detector
    }

    /**
     * 预览图必须尽量和真正显示的图保持同一套几何：
     * - 有增强预解码位图时直接用它（裁边已经完成）；
     * - 否则从最终 source 解码，并把裁边参数一起传给 fork 的 ImageDecoder；
     * - 绝不从 ReaderPage.stream 原图解码，否则拆页/双页/旋转后坐标会对不上。
     */
    private fun decodePreview(
        prepared: PagerPreparedPage,
        cropBorders: Boolean,
        cropBordersAggressive: Boolean,
    ): Bitmap? {
        prepared.decodedBitmap?.takeIf { !it.isRecycled }?.let { return it }
        if (prepared.isAnimated) return null
        if (prepared.source.buffer.size <= 0L) return null

        return runCatching {
            // peek() 是只读视图，不能关闭它，否则 prepared.source 后续显示会拿到已关闭的流。
            val source = prepared.source.peek()
            val decoder = ImageDecoder.newInstance(
                source.inputStream(),
                cropBorders,
                cropBorders && cropBordersAggressive,
                TachiyomiImageDecoder.displayProfile,
            ) ?: return@runCatching null

            try {
                if (decoder.width <= 0 || decoder.height <= 0) return@runCatching null
                var sampleSize = 1
                while (max(decoder.width, decoder.height) / sampleSize > PREVIEW_MAX_EDGE) {
                    sampleSize *= 2
                }
                decoder.decode(sampleSize = sampleSize)
            } finally {
                runCatching { decoder.recycle() }
            }
        }.getOrElse { error ->
            DiagLog.e(TAG, "preview decode failed", error)
            null
        }
    }

    /**
     * 章节/适配器结构变化：只让旧结果失效，不打断当前可见页正在跑的检测。
     * 旧结果因 generation 变化不会写回缓存，可见页仍能拿到这次结果。
     */
    fun invalidateCache() {
        synchronized(lock) {
            generation.incrementAndGet()
            cache.evictAll()
            unusableCache.evictAll()
            // 章节结构变化后旧 Key 不再代表当前可见页，释放它对 ReaderPage 的强引用。
            visibleKey = null
        }
    }

    /** 图像几何变化：旧结果和正在进行中的请求都不可再使用。 */
    fun clear() {
        val pending = synchronized(lock) {
            generation.incrementAndGet()
            visibleKey = null
            val values = inFlight.values.map { it.deferred }
            inFlight.clear()
            cache.evictAll()
            unusableCache.evictAll()
            values
        }
        pending.forEach { it.cancel() }
    }

    fun close() {
        val (closingDetector, pending) = synchronized(lock) {
            generation.incrementAndGet()
            visibleKey = null
            val current = detector
            detector = null
            cache.evictAll()
            unusableCache.evictAll()
            val values = inFlight.values.map { it.deferred }
            inFlight.clear()
            current to values
        }
        pending.forEach { it.cancel() }
        scope.cancel()
        if (closingDetector != null) {
            // 不能和正在跑的 interpreter.run 并发 close；等检测锁释放后再关。
            // 这个 scope 只跑这一个收尾任务，不 cancel 自己，避免二次 close 把关闭任务掐掉。
            cleanupScope.launch {
                detectMutex.withLock { closingDetector.close() }
            }
        }
    }

    companion object {
        private const val TAG = "KomihoPanel"
        private const val CACHE_SIZE = 16
        private const val MAX_IN_FLIGHT = 3
        private const val MAX_DETECTOR_LOAD_ATTEMPTS = 2
        private const val PREVIEW_MAX_EDGE = 1280
        private const val NEGATIVE_CACHE_MS = 3_000L
        private const val MODEL_VERSION = 1
    }
}
