package app.mihonsy.komga.data.cloud115

import android.content.Context
import android.graphics.Bitmap
import app.mihonsy.komga.data.remote.CacheLimits
import app.mihonsy.komga.data.remote.CachingArchiveHandle
import app.mihonsy.komga.data.remote.RemotePageCache
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import eu.kanade.tachiyomi.data.coil.decodeCoverBitmap
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import eu.kanade.tachiyomi.util.lang.compareToNaturalPinyin
import eu.kanade.tachiyomi.util.mobi.MobiExtractor
import eu.kanade.tachiyomi.util.pdf.PdfRenderFallback
import tachiyomi.source.local.io.Format
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import logcat.LogPriority
import mihon.core.common.archive.ArchiveHandle
import mihon.core.common.archive.ArchiveReader
import mihon.core.common.archive.Cloud115LinkGate
import mihon.core.common.archive.Cloud115RandomAccessSource
import mihon.core.common.archive.RemoteZipReader
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat

/**
 * Komiho：115 历史/书签/聚合卡封面 —— 打开章节时「顺便」生成首图封面。
 *
 * 与 [WebDavCoverCache] 同思路（Range 拉尾部中央目录 + 首图条目，通常 < 1MB 流量），
 * 覆盖的形态：
 *  - 压缩包（cbz/zip/rar/7z/tar/cbt/epub）：解析归档取首图；
 *  - PDF：整本落临时文件，渲染第 0 页；
 *  - MOBI/AZW3/AZW：整本落临时文件，libmobi 抽封面/首图；
 *  - 散图目录章节（URL 尾斜杠）：列目录取第一张图片的直接链接。
 *
 * 并发固定串行（1 路、600ms 间隔），不复用 WebDAV 的可调档位 —— 115 的频控比 WebDAV
 * 严格得多，打开目录时若像 WebDAV 那样并发 3~8 路，会与列表请求抢配额直接撞 770004。
 * 缓存键 = 章节 URL 的 sha256；封面图 40~70KB，可存上千张，不做自动 LRU。
 */
object Cloud115CoverCache {

    /** 封面缓存目录名（filesDir 下），public 供设置页统计/清除。 */
    const val DIR = "komiho_cloud115_covers"

    private const val MAX_PX = 450
    private const val JPEG_QUALITY = 80

    /** 失败退避：同章节失败后 10 分钟内不再尝试（授权失效时不至于反复打请求）。 */
    private const val FAIL_RETRY_MS = 10 * 60 * 1000L

    /**
     * 115 封面生成强制串行 + 固定间隔：115 OpenAPI 频控严格（770004），直链并发连接超限会
     * 403，且「列目录 + 换直链 + GET」每一步都吃配额。绝不复用 WebDAV 的可调高并发档位
     * （默认 3、可调到 8）——那会在打开目录时和列表自身请求抢配额，直接把目录打挂。
     */
    private const val COVER_CONCURRENCY = 1
    private const val COVER_INTERVAL_MS = 600L

    private val inFlight = mutableSetOf<String>()
    private val failAt = HashMap<String, Long>()

    private val slotLock = Object()
    private var activeSlots = 0
    private val paceLock = Object()
    private var lastStart = 0L

    /** 封面落盘版本号：成功后 +1，展示侧 collect 它作为重组 key。 */
    val coverTick = MutableStateFlow(0L)

    // SY --> Komiho: 浏览列表的目录代号——切换目录后令上一次目录排队中的封面任务作废，
    // 保证最新目录优先。阅读器「打开章节顺便生成」不传 epoch，不受影响。
    @Volatile
    private var activeEpoch = 0L

    /** 进入新目录时自增，返回当前代号（浏览页 effect 与行共用）。 */
    fun beginDirectory(): Long {
        activeEpoch++
        return activeEpoch
    }

    /** 搜索/无目录切换场景：只取当前代号，不自增。 */
    fun currentEpoch(): Long = activeEpoch
    // SY <--

    fun isCloud115Chapter(chapterUrl: String): Boolean = chapterUrl.startsWith("115://")

    /** 封面缓存文件（不保证存在）。 */
    private fun coverFile(context: Context, chapterUrl: String): File? {
        if (!isCloud115Chapter(chapterUrl)) return null
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        return File(dir, "v1-" + sha256(chapterUrl) + ".jpg")
    }

    /** 只读缓存、不触发生成（历史/书签/聚合卡用）。 */
    fun coverCachedOnly(context: Context, chapterUrl: String): File? =
        coverFile(context, chapterUrl)?.takeIf { it.isFile && it.length() > 0 }

    /** 展示用封面（115 浏览列表用）：命中直接返回，缺失则排队后台生成。
     *  延迟 1.2 秒再入队——打开目录时先把配额让给列表自身的 listBlocking，
     *  否则可见行同时触发封面生成，会与列表请求抢配额撞 770004。 */
    fun coverForDisplay(context: Context, chapterUrl: String, enabled: Boolean): File? {
        if (!enabled) return null
        val file = coverCachedOnly(context, chapterUrl)
        if (file != null) return file
        generateAsync(context, chapterUrl, startDelayMs = 1200L, epoch = activeEpoch)
        return null
    }

    /**
     * 异步生成封面。阅读器路径默认延迟 3 秒（避开与阅读线程同时整本缓存/取链的竞态），
     * 列表补拉传 0。延迟在并发槽位外睡，不占槽位。
     *
     * @param epoch 浏览列表的目录代号；非空时执行前若已切走目录则作废（最新目录优先）。
     *              阅读器路径不传，不受列表切换影响。
     */
    fun generateAsync(context: Context, chapterUrl: String, startDelayMs: Long = 3000L, epoch: Long? = null) {
        if (!isCloud115Chapter(chapterUrl)) return
        val target = coverFile(context, chapterUrl) ?: return
        if (target.isFile && target.length() > 0) return
        synchronized(failAt) {
            val f = failAt[chapterUrl]
            if (f != null && android.os.SystemClock.elapsedRealtime() - f < FAIL_RETRY_MS) return
        }
        synchronized(inFlight) { if (!inFlight.add(chapterUrl)) return }

        // 固定串行（见 COVER_CONCURRENCY 注释）：不读 WebDAV 档位，避免打开目录时并发打爆 115。
        val concurrency = COVER_CONCURRENCY
        val app = context.applicationContext
        val myEpoch = epoch
        thread(name = "cloud115-cover", isDaemon = true) {
            if (startDelayMs > 0) Thread.sleep(startDelayMs)
            synchronized(slotLock) {
                while (activeSlots >= concurrency) slotLock.wait()
                activeSlots++
            }
            try {
                // 切走目录后，上一次目录排队中的任务作废，把节奏让给最新目录。
                if (myEpoch != null && myEpoch != activeEpoch) return@thread
                synchronized(paceLock) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val wait = COVER_INTERVAL_MS - (now - lastStart)
                    if (wait > 0) Thread.sleep(wait)
                    lastStart = android.os.SystemClock.elapsedRealtime()
                }
                runCatching { generate(app, chapterUrl, target) }
                    .onFailure {
                        synchronized(failAt) { failAt[chapterUrl] = android.os.SystemClock.elapsedRealtime() }
                        logcat(LogPriority.INFO) { "[Cloud115Cover] 封面生成失败：${it.message}" }
                    }
            } finally {
                synchronized(inFlight) { inFlight.remove(chapterUrl) }
                synchronized(slotLock) {
                    activeSlots--
                    slotLock.notifyAll()
                }
            }
        }
    }

    private fun generate(context: Context, chapterUrl: String, target: File) {
        val conn = Cloud115ConnectionStore.match(chapterUrl)
            ?: throw IllegalStateException("115 连接不存在（可能已删除）: $chapterUrl")
        // Komiho: 散图目录章节（URL 尾斜杠）——取目录内第一张图片当封面，走单文件直链，
        // 不进归档解析。与阅读器 Cloud115DirectoryPageLoader 同判据（isImage + 自然序）。
        val dir = Cloud115ConnectionStore.parseDirectoryChapterUrl(chapterUrl)
        if (dir != null) {
            val entries = Cloud115Api.listBlocking(conn.id, dir.dirCid).entries
            val first = entries
                .filter { it.isImage }
                .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                .firstOrNull()
            if (first == null) {
                // 目录内没有散图：回落到目录内第一个归档/书的封面（与 WebDAV/SMB 同口径）。
                val firstArchive = entries
                    .filter { it.isArchive }
                    .sortedWith { a, b -> a.name.compareToCaseInsensitiveNaturalOrder(b.name) }
                    .firstOrNull() ?: return
                val archiveUrl = Cloud115ConnectionStore.toChapterUrl(
                    dir.ownerId,
                    firstArchive.parentCid.ifBlank { dir.dirCid },
                    firstArchive.pickCode,
                    firstArchive.name,
                )
                generate(context, archiveUrl, target)
                return
            }
            val resolved = Cloud115Api.downloadBlocking(conn.id, first.pickCode)
            val builder = okhttp3.Request.Builder().url(resolved.url)
            resolved.headers.forEach { (k, v) -> builder.header(k, v) }
            builder.header("User-Agent", Cloud115Api.USER_AGENT)
            // 与阅读器共用全局单连接闸门：封面 GET 不能和翻页 GET 并发（115 只允许 1 连接）。
            val raw = Cloud115LinkGate.withConnection {
                Cloud115RandomAccessSource.sharedHttpClient().newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@withConnection null
                    resp.body?.byteStream()?.use { it.readBytes() }
                }
            } ?: return
            val bmp = decodeCoverBitmap("cloud115 dir cover", MAX_PX) { java.io.ByteArrayInputStream(raw) } ?: return
            writeCover(bmp, target)
            return
        }
        val ref = Cloud115ConnectionStore.parseChapterUrl(chapterUrl)
            ?: throw IllegalStateException("115 章节 URL 非法: $chapterUrl")
        // Komiho: PDF 章节封面 —— 整本落临时文件，渲染第 0 页（与 WebDAV/SMB 同口径）。
        val ext = ref.fileName.substringAfterLast('.', "").lowercase()
        if (ext == "pdf") {
            generateFromPdf(context, conn, ref, chapterUrl, target)
            return
        }
        // Komiho: MOBI/AZW3/AZW 章节封面 —— 整本落临时文件，libmobi 抽封面/首图。
        if (ext in Format.MOBI_EXTENSIONS) {
            generateFromMobi(context, conn, ref, chapterUrl, target)
            return
        }
        // 独立 source（不复用阅读器句柄，避免生命周期竞争）；与阅读器共用 fallback 目录，
        // rar/7z 整本缓存通常可直接命中已有文件。
        Cloud115RandomAccessSource(
            pickCode = ref.pickCode,
            fileName = ref.fileName,
            chapterUrl = chapterUrl,
            fingerprintHint = null,
            userAgent = Cloud115Api.USER_AGENT,
            resolve = { force -> Cloud115Api.downloadBlocking(conn.id, ref.pickCode, force) },
            fallbackCacheDir = File(context.cacheDir, "cloud115_fallback"),
            cacheMaxBytes = CacheLimits.maxBytes(context),
        ).use { source ->
            val delegate: ArchiveHandle = try {
                RemoteZipReader(source)
            } catch (e: Exception) {
                ArchiveReader(source)
            }
            val handle: ArchiveHandle = CachingArchiveHandle(
                delegate = delegate,
                cache = RemotePageCache(
                    root = File(context.cacheDir, "remote_pages"),
                    maxBytes = CacheLimits.maxBytes(context),
                ),
                metaKey = {
                    source.remoteFingerprint?.let { fp -> "${source.normalizedUrl}|$fp" }
                },
            )
            handle.use { h ->
                // 加密包无密码时首图读不出来，直接放弃（阅读器会弹密码框，输对后下次自然生成）。
                if (h.encrypted && h.wrongPassword != false) return
                val firstName = runCatching {
                    h.useEntries { seq ->
                        seq.filter { it.isFile && ImageUtil.isImage(it.name) }
                            .sortedWith { f1, f2 -> f1.name.compareToCaseInsensitiveNaturalOrder(f2.name) }
                            .firstOrNull()?.name
                    }
                }.getOrNull() ?: return
                val raw = runCatching {
                    h.getInputStream(firstName)?.use { it.readBytes() }
                }.getOrNull() ?: return
                val bmp = decodeCoverBitmap("cloud115 cover", MAX_PX) { ByteArrayInputStream(raw) } ?: return
                writeCover(bmp, target)
            }
        }
    }

    /** 整本下载 115 文件到本地临时文件（PDF/MOBI 封面需要完整文件；与 WebDAV/SMB 同口径）。 */
    private fun downloadWhole(
        context: Context,
        conn: Cloud115Connection,
        ref: Cloud115ConnectionStore.ChapterRef,
        chapterUrl: String,
        out: File,
    ): Boolean = runCatching {
        if (!out.exists() || out.length() == 0L) {
            Cloud115RandomAccessSource(
                pickCode = ref.pickCode,
                fileName = ref.fileName,
                chapterUrl = chapterUrl,
                fingerprintHint = null,
                userAgent = Cloud115Api.USER_AGENT,
                resolve = { force -> Cloud115Api.downloadBlocking(conn.id, ref.pickCode, force) },
                fallbackCacheDir = File(context.cacheDir, "cloud115_fallback"),
                cacheMaxBytes = CacheLimits.maxBytes(context),
            ).use { s ->
                val len = s.size
                FileOutputStream(out).use { fos ->
                    var offset = 0L
                    while (offset < len) {
                        val buf = s.read(offset, minOf(1 shl 20, (len - offset).toInt()))
                        if (buf.isEmpty()) break
                        fos.write(buf)
                        offset += buf.size
                    }
                }
            }
        }
        out.exists() && out.length() > 0L
    }.getOrDefault(false)

    /** PDF 章节封面：整本落临时文件，渲染第 0 页。 */
    private fun generateFromPdf(
        context: Context,
        conn: Cloud115Connection,
        ref: Cloud115ConnectionStore.ChapterRef,
        chapterUrl: String,
        target: File,
    ) {
        val dir = File(context.cacheDir, "komiho_cloud115_pdf_cover").apply { mkdirs() }
        val tmp = File(dir, sha256(chapterUrl) + ".pdf")
        if (!downloadWhole(context, conn, ref, chapterUrl, tmp)) return
        val bmp = PdfRenderFallback.renderPageBitmap(tmp.absolutePath, 0, MAX_PX) ?: return
        writeCover(bmp, target)
    }

    /** MOBI/AZW3/AZW 章节封面：整本落临时文件，libmobi 抽封面/首图。 */
    private fun generateFromMobi(
        context: Context,
        conn: Cloud115Connection,
        ref: Cloud115ConnectionStore.ChapterRef,
        chapterUrl: String,
        target: File,
    ) {
        val dir = File(context.cacheDir, "komiho_cloud115_mobi_cover").apply { mkdirs() }
        val tmp = File(dir, sha256(chapterUrl) + ".mobi")
        if (!downloadWhole(context, conn, ref, chapterUrl, tmp)) return
        val book = runCatching {
            MobiExtractor.extractImages(tmp, File(dir, "pages_" + sha256(chapterUrl)))
        }.getOrNull() ?: return
        val img = book.coverFile ?: book.imageFiles.firstOrNull() ?: return
        val bmp = decodeCoverBitmap("cloud115 mobi cover", MAX_PX) { ByteArrayInputStream(img.readBytes()) } ?: return
        writeCover(bmp, target)
    }

    private fun writeCover(bmp: Bitmap, target: File) {
        runCatching {
            val tmp = File(target.parentFile, target.nameWithoutExtension + ".tmp")
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                tmp.writeBytes(out.toByteArray())
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            coverTick.value = coverTick.value + 1
        }
        bmp.recycle()
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
