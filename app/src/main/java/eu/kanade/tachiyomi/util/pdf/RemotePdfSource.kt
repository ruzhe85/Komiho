package eu.kanade.tachiyomi.util.pdf

import android.content.Context
import app.mihonsy.komga.data.cloud115.Cloud115Api
import app.mihonsy.komga.data.cloud115.Cloud115ConnectionStore
import app.mihonsy.komga.data.remote.CacheLimits
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.smb.SmbRandomAccessSource
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import java.io.File
import java.io.IOException
import mihon.core.common.archive.Cloud115RandomAccessSource
import mihon.core.common.archive.RandomAccessSource
import mihon.core.common.archive.RemoteScheme
import mihon.core.common.archive.WebDavRandomAccessSource

/**
 * 由远程章节 url（`webdav://<connId>/...` 或 `smb://<connId>/...`）构造随机访问源。
 *
 * 复刻 [eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader] 里 WebDAV/SMB 源的构建逻辑，
 * 抽成独立函数以便 [PdfPageLoader] 在远程 PDF 首次取页时整本下载——归档走 Range 流式读取，
 * PDF 渲染兜底需本地文件，故 PDF 必须整本落到 cache 后再复用本地解析路径。
 */
internal fun remotePdfSource(remoteUrl: String, context: Context): RandomAccessSource {
    if (RemoteScheme.isCloud115(remoteUrl)) {
        val ref = Cloud115ConnectionStore.parseChapterUrl(remoteUrl)
            ?: throw IOException("115 章节 URL 非法: $remoteUrl")
        val conn = Cloud115ConnectionStore.match(remoteUrl)
            ?: throw IOException("115 连接不存在（可能已删除）: $remoteUrl")
        return Cloud115RandomAccessSource(
            pickCode = ref.pickCode,
            fileName = ref.fileName,
            chapterUrl = remoteUrl,
            fingerprintHint = null,
            userAgent = Cloud115Api.USER_AGENT,
            resolve = { force -> Cloud115Api.downloadBlocking(conn.id, ref.pickCode, force) },
            fallbackCacheDir = File(context.cacheDir, "cloud115_fallback"),
            cacheMaxBytes = CacheLimits.maxBytes(context),
        )
    }
    return if (RemoteScheme.isSmb(remoteUrl)) {
        val target = SmbConnectionStore.resolve(remoteUrl)
            ?: throw IOException("SMB 连接不存在（可能已删除）: $remoteUrl")
        SmbRandomAccessSource(target.conn, target.password, target.relPath)
    } else {
        val credentials = WebDavConnectionStore.credentialsFor(remoteUrl)
        WebDavRandomAccessSource(
            url = WebDavConnectionStore.extractFullUrl(remoteUrl),
            username = credentials?.first?.ifBlank { null },
            password = credentials?.second?.ifBlank { null },
            // 连接级「忽略 HTTPS 证书校验」。
            insecureTls = WebDavConnectionStore.insecureTlsFor(remoteUrl),
            fallbackCacheDir = File(context.cacheDir, "webdav_fallback"),
            cacheMaxBytes = CacheLimits.maxBytes(context),
        )
    }
}
