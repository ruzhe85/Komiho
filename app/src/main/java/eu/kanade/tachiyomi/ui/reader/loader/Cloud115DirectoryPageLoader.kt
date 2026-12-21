package eu.kanade.tachiyomi.ui.reader.loader

import app.mihonsy.komga.data.cloud115.Cloud115Api
import eu.kanade.tachiyomi.diagnostic.DiagLog
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.lang.compareToNaturalPinyin
import eu.kanade.tachiyomi.util.lang.readAllBytesCompact
import java.io.IOException
import mihon.core.common.archive.Cloud115LinkGate
import mihon.core.common.archive.Cloud115RandomAccessSource

// SY --> Komiho: 115 散图目录章节 —— 与 Smb/WebDavDirectoryPageLoader 同构：
// 目录内没有归档、直接是图片时，点目录内图片 = 把所在目录当一章打开，图片按自然序成页。
//
// 与归档加载器的差异：每页是一张独立文件，没有 zip 中央目录；取页走
// Cloud115Api.downloadBlocking(pickCode) 现取直链 + 一次 GET（复用共用 OkHttpClient）。
// 115 直链有时效且与 UA 绑定，403/断流时 force 重取一次再试（与 Cloud115RandomAccessSource
// 的口径一致）。目录列举在 getPages()（suspend、IO 上下文）一次完成，每页懒拉取，不整本下载。
internal class Cloud115DirectoryPageLoader(
    private val connId: String,
    /** 目录 cid（115 目录 id，`dirCid`）。 */
    private val dirCid: String,
) : PageLoader() {

    override var isLocal: Boolean = false

    override suspend fun getPages(): List<ReaderPage> {
        val images = Cloud115Api.listBlocking(connId, dirCid)
            .entries
            .filter { it.isImage }
            .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
        if (images.isEmpty()) throw IOException("115 目录内没有图片：$dirCid")
        return images.mapIndexed { i, entry ->
            ReaderPage(i).apply {
                // issue #17：列举里已有大小，留给缩略图做分配前的准入判断。
                sourceSize = entry.size
                // 缩略图直通字节，避免从 stream 再复制一份整页（峰值 1 倍而非 2 倍）。
                rawBytes = { fetchBytes(entry.pickCode, entry.name) }
                stream = { fetchBytes(entry.pickCode, entry.name).inputStream() }
                status = Page.State.Ready
            }
        }
    }

    override suspend fun loadPage(page: ReaderPage) {
        check(!isRecycled)
    }

    /** 取直链 + GET 单张图片。115 的 403 是风控（不是普通直链过期），重取只会再撞风控，故直接失败。 */
    private fun fetchBytes(pickCode: String, name: String): ByteArray {
        check(!isRecycled) { "页面读取时章节已被回收（翻页/换章竞态）——重载即恢复" }
        // 用缓存里的直链（downloadBlocking 内部已带 5 分钟缓存与节流）；不 force、不重试。
        val resolved = Cloud115Api.downloadBlocking(connId, pickCode)
        val builder = okhttp3.Request.Builder().url(resolved.url)
        resolved.headers.forEach { (k, v) -> builder.header(k, v) }
        builder.header("User-Agent", Cloud115Api.USER_AGENT)
        // 过全局单连接闸门：115 直链同刻只允许 1 连接，阅读器并发预取多页必须串行。
        return Cloud115LinkGate.withConnection {
            Cloud115RandomAccessSource.sharedHttpClient().newCall(builder.build()).execute().use { r ->
                // 115 的 403/401 = 风控/访问上限：重取直链无意义且会加重风控，直接报可读错误。
                if (r.code == 403 || r.code == 401) {
                    throw IOException("115 触发风控（HTTP ${r.code}），请稍后再试：$name")
                }
                if (!r.isSuccessful) throw IOException("115 图片下载失败 HTTP ${r.code}: $name")
                val body = r.body ?: throw IOException("115 图片响应为空：$name")
                val bytes = body.byteStream().use { it.readAllBytesCompact(body.contentLength()) }
                check(bytes.isNotEmpty()) { "115 图片读取为空：$name" }
                if (bytes.size >= LARGE_PAGE_THRESHOLD) {
                    DiagLog.d("Cloud115PageRead", "page=${bytes.size}B compact-read name=$name")
                }
                bytes
            }
        }
    }

    private companion object {
        const val LARGE_PAGE_THRESHOLD = 8 * 1024 * 1024
    }
}
// SY <--
