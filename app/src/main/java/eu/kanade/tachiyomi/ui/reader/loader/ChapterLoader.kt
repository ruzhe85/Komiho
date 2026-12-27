package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.io.IOException
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import app.mihonsy.komga.data.cloud115.Cloud115Api
import app.mihonsy.komga.data.cloud115.Cloud115ConnectionStore
import app.mihonsy.komga.data.cloud115.Cloud115CoverCache
import app.mihonsy.komga.data.download.KomgaDownloadStore
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import app.mihonsy.komga.data.remote.CacheLimits
import app.mihonsy.komga.data.remote.CachingArchiveHandle
import app.mihonsy.komga.data.remote.RemotePageCache
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.smb.SmbCoverCache
import app.mihonsy.komga.data.smb.SmbRandomAccessSource
import app.mihonsy.komga.source.KomgaSource
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import logcat.LogPriority
import mihon.core.common.archive.ArchiveHandle
import mihon.core.common.archive.ArchiveReader
import mihon.core.common.archive.Cloud115AuthFailure
import mihon.core.common.archive.Cloud115RandomAccessSource
import mihon.core.common.archive.RemoteFallbackDeclined
import mihon.core.common.archive.RemoteScheme
import mihon.core.common.archive.RemoteZipReader
import mihon.core.common.archive.WebDavRandomAccessSource
import mihon.core.common.archive.indexedArchiveHandle
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.Format

/**
 * Loader used to retrieve the [PageLoader] for a given chapter.
 */
class ChapterLoader(
    private val context: Context,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
    private val manga: Manga,
    private val source: Source,
    // SY -->
    private val readerPrefs: ReaderPreferences,
    // SY --> Komiho: 非流化缓存（远程整本下载）进度回调（值域 0f..1f），挂接到 ViewModel 进度通道。
    private val onCacheProgress: (Float) -> Unit = {},
    // SY <--
) {

    /**
     * Assigns the chapter's page loader and loads the its pages. Returns immediately if the chapter
     * is already loaded.
     */
    suspend fun loadChapter(chapter: ReaderChapter /* SY --> */, page: Int? = null/* SY <-- */) {
        if (chapterIsReady(chapter)) {
            // SY --> Komiho: 已加载则跳过——也记一条，避免「打开了却没 Loading pages」的困惑。
            logcat { "Chapter already loaded, skip reload: ${chapter.chapter.name} url=${chapter.chapter.url}" }
            // SY <--
            return
        }

        chapter.state = ReaderChapter.State.Loading
        withIOContext {
            // Komiho (2026-10-04): 计时起点。判断「打开了却什么都没发生」时，只有起始行、
            // 没有完成行 = 死在加载里；两行都有 = 死在更后面的渲染/解码。
            val startedAt = SystemClock.elapsedRealtime()
            // SY --> Komiho: 补章节 URL（含扩展名，如 .epub/.cbz）与加载器类型，便于在导出诊断
            // 日志里按文件名/格式检索（章节名不带扩展名，按 "epub" 搜不到）。
            logcat { "Loading pages for ${chapter.chapter.name} url=${chapter.chapter.url}" }
            // SY <--
            try {
                val loader = getPageLoader(chapter)
                chapter.pageLoader = loader
                // SY --> Komiho: 记录实际选用的 PageLoader（EpubPageLoader / PdfPageLoader / 归档 / 散图目录）。
                logcat { "PageLoader=${loader::class.simpleName} for ${chapter.chapter.name} url=${chapter.chapter.url}" }
                // SY <--
                // SY --> Komiho: 把非流化缓存进度回调挂到加载器，供远程整本下载（PDF / WebDAV 回退）上报。
                loader.progressReporter = { frac -> onCacheProgress(frac) }
                // SY <--

                val pages = loader.getPages()
                    .onEach { it.chapter = chapter }

                if (pages.isEmpty()) {
                    throw Exception(context.stringResource(MR.strings.page_list_empty_error))
                }
                chapter.archiveFolders = loader.archiveFolders

                // If the chapter is partially read, set the starting page to the last the user read
                // otherwise use the requested page.
                if (!chapter.chapter.read /* --> EH */ ||
                    readerPrefs
                        .preserveReadingPosition
                        .get() ||
                    page != null // <-- EH
                ) {
                    chapter.requestedPage = /* SY --> */ page ?: /* SY <-- */ chapter.chapter.last_page_read
                }

                chapter.state = ReaderChapter.State.Loaded(pages)
                // Komiho (2026-10-04): 完成行（页数 + 耗时 + 起始页）—— 与上面的
                // "Loading pages for" 配对。日志里只有起始行 = 加载中途进程没了。
                logcat {
                    "页列表加载完成: ${pages.size} 页, 耗时=${SystemClock.elapsedRealtime() - startedAt}ms, " +
                        "requestedPage=${chapter.requestedPage}, loader=${loader::class.simpleName}"
                }
            } catch (e: Throwable) {
                chapter.state = ReaderChapter.State.Error(e)
                logcat(priority = LogPriority.ERROR, throwable = e) {
                    "页列表加载失败(耗时=${SystemClock.elapsedRealtime() - startedAt}ms): " +
                        "${chapter.chapter.name} url=${chapter.chapter.url}"
                }
                throw e
            }
        }
    }

    /**
     * Checks [chapter] to be loaded based on present pages and loader in addition to state.
     */
    private fun chapterIsReady(chapter: ReaderChapter): Boolean {
        return chapter.state is ReaderChapter.State.Loaded && chapter.pageLoader != null
    }

    /**
     * Returns the page loader to use for this [chapter].
     */
    private fun getPageLoader(chapter: ReaderChapter): PageLoader {
        val dbChapter = chapter.chapter
        val isDownloaded = downloadManager.isChapterDownloaded(
            dbChapter.name,
            dbChapter.scanlator,
            dbChapter.url,
            /* SY --> */ manga.ogTitle, /* SY <-- */
            manga.source,
            skipCache = true,
        )
        return when {
            isDownloaded -> DownloadPageLoader(
                chapter,
                manga,
                source,
                downloadManager,
                downloadProvider,
            )
            source is LocalSource -> source.getFormat(chapter.chapter).let { format ->
                when (format) {
                    is Format.Directory -> DirectoryPageLoader(format.file)
                    // SY --> issue #15: 本地 zip/cbz 走中央目录索引（O(1) 取页），其余格式回落 libarchive。
                    is Format.Archive -> ArchivePageLoader(format.file.indexedArchiveHandle(context))
                    // SY <--
                    // issue #15: EPUB 也是 zip，按名查条目走中央目录索引（O(1)），失败自动回落 libarchive。
                    is Format.Epub -> EpubPageLoader(format.file.indexedArchiveHandle(context), context)
                    // SY --> Komiho: 本地 PDF（彩色扫描漫画常见）—— 自写提取内嵌图 + 系统渲染兜底。
                    is Format.Pdf -> PdfPageLoader(format.file, context)
                    // SY --> Komiho: 本地 MOBI/AZW3/AZW —— libmobi 纯抽图（文字书报无图片，同 EPUB）。
                    is Format.Mobi -> MobiPageLoader(format.file, context)
                    // SY --> Komiho Phase3/Phase7: 远程 PDF（WebDAV/SMB）—— 整本落缓存后复用本地解析。
                    is Format.RemotePdf -> {
                        // SY --> Komiho Phase7: 打开远程 PDF 时顺便生成历史/书签封面（SMB/WebDAV 各自缓存）。
                        if (RemoteScheme.isSmb(format.remoteUrl)) {
                            SmbCoverCache.generateAsync(context, format.remoteUrl)
                        } else if (RemoteScheme.isCloud115(format.remoteUrl)) {
                            Cloud115CoverCache.generateAsync(context, format.remoteUrl)
                        } else {
                            WebDavCoverCache.generateAsync(context, format.remoteUrl)
                        }
                        // SY <--
                        PdfPageLoader(format.remoteUrl, context)
                    }
                    // SY <--
                    // SY --> Komiho: 远程 MOBI/AZW3/AZW（WebDAV/SMB）—— 同远程 PDF：整本落缓存 + 顺便生成封面。
                    is Format.RemoteMobi -> {
                        if (RemoteScheme.isSmb(format.remoteUrl)) {
                            SmbCoverCache.generateAsync(context, format.remoteUrl)
                        } else if (RemoteScheme.isCloud115(format.remoteUrl)) {
                            Cloud115CoverCache.generateAsync(context, format.remoteUrl)
                        } else {
                            WebDavCoverCache.generateAsync(context, format.remoteUrl)
                        }
                        MobiPageLoader(format.remoteUrl, context)
                    }
                    // SY <--
                    // SY --> Komiho Phase3/Phase7: 远程随机访问（WebDAV=HTTP Range，SMB=原生 offset 读）
                    // SY: SMB 且 URL 以 / 结尾 = 散图目录章节（点目录内图片打开）。
                    is Format.RemoteArchive -> when {
                        smbIsDirectoryChapter(format.remoteUrl) -> smbDirectoryLoader(format.remoteUrl)
                        webDavIsDirectoryChapter(format.remoteUrl) -> webDavDirectoryLoader(format.remoteUrl)
                        // Komiho: 115 散图目录章节（URL 尾斜杠）——整目录图片成页，不按归档读。
                        Cloud115ConnectionStore.isDirectoryChapterUrl(format.remoteUrl) ->
                            cloud115DirectoryLoader(format.remoteUrl)
                        // Komiho: 远程 .epub 也必须走 EPUB 解析（按 OPF/spine 抽图片），
                        // 否则会被当普通 zip 读、按条目顺序显示一堆 html/css。
                        isRemoteEpubChapter(format.remoteUrl) -> EpubPageLoader(remoteArchiveHandle(format.remoteUrl), context)
                        else -> ArchivePageLoader(remoteArchiveHandle(format.remoteUrl))
                    }
                    // SY <--
                }
            }
            // SY --> KomihoV2: 整本 CBZ 已下载时本地优先
            // Komga 下载以整本 CBZ 落盘（非 Mihon 的按章目录），因此
            // downloadManager.isChapterDownloaded 检测不到。此处显式查
            // KomgaDownloadStore：有本地 CBZ 则走 ArchivePageLoader 直接读
            // 本地 zip（复用既有的互斥锁解码管线），否则回退远程 HttpPageLoader。
            // 必须放在 HttpSource 分支之前，因为 KomgaSource 继承自 HttpSource。
            source is KomgaSource -> {
                val bookId = dbChapter.url.removePrefix(KomgaSource.BOOK_URL_PREFIX)
                val cbzPath = KomgaDownloadStore(context).getPath(bookId)
                if (cbzPath != null && File(cbzPath).exists()) {
                    ArchivePageLoader(
                        UniFile.fromFile(File(cbzPath))!!.indexedArchiveHandle(context.applicationContext),
                    )
                } else {
                    HttpPageLoader(chapter, source)
                }
            }
            // SY <--
            source is HttpSource -> HttpPageLoader(chapter, source)
            source is StubSource -> error(context.stringResource(MR.strings.source_not_installed, source.toString()))
            else -> error(context.stringResource(MR.strings.loader_not_implemented_error))
        }
    }

    // SY --> Komiho Phase4: 由 `webdav:` 章节 url 构造远程随机访问源。
    // 凭据按章节 URL 双格式解析（D2.A）：新格式 `webdav://<connId>/<URL>` 按 connId 精确取，
    // 旧格式 `webdav:<URL>` 回落 baseUrl 最长前缀匹配的连接（历史章节不改 DB）。
    // 服务器不支持 Range 时整本缓存回退目录 cacheDir/webdav_fallback；
    // 磁盘上限取「设置-存储 → 缓存上限（MB）」（CacheLimits）：用户没设时回落默认 1GB，超限 LRU 淘汰。
    private fun webDavSource(remoteUrl: String): WebDavRandomAccessSource {
        val credentials = WebDavConnectionStore.credentialsFor(remoteUrl)
        return WebDavRandomAccessSource(
            url = WebDavConnectionStore.extractFullUrl(remoteUrl),
            username = credentials?.first?.ifBlank { null },
            password = credentials?.second?.ifBlank { null },
            // 连接级「忽略 HTTPS 证书校验」（自签名证书服务器，用户显式开启）。
            insecureTls = WebDavConnectionStore.insecureTlsFor(remoteUrl),
            fallbackCacheDir = File(context.cacheDir, "webdav_fallback"),
            cacheMaxBytes = CacheLimits.maxBytes(context),
            // SY --> Komiho: 把整本下载（rar/7z 强制回退 / 非 Range 回退）进度回传上层进度通道。
            onProgress = onCacheProgress,
            // SY <--
        )
    }

    // SY --> Komiho Phase7: 散图目录章节——URL 约定 `smb://<connId>/<dirRel>/`（尾斜杠）。
    private fun smbIsDirectoryChapter(remoteUrl: String): Boolean =
        remoteUrl.startsWith("smb://") && remoteUrl.endsWith("/")

    private fun smbDirectoryLoader(remoteUrl: String): SmbDirectoryPageLoader {
        val target = SmbConnectionStore.resolve(remoteUrl)
            ?: throw IOException("SMB 连接不存在（可能已删除）: $remoteUrl")
        val dirRel = SmbConnectionStore.extractRelPath(remoteUrl).trim('/')
        // SY: 打开散图目录章节时「顺便」生成历史/书签封面（缺缓存才拉，失败静默）。
        SmbCoverCache.generateAsync(context, remoteUrl)
        return SmbDirectoryPageLoader(target.conn, target.password, dirRel)
    }
    // SY <--

    // SY --> Komiho Phase7: WebDAV 散图目录章节——URL 约定 `webdav://<connId>/<dirUrl>/`（尾斜杠）。
    private fun webDavIsDirectoryChapter(remoteUrl: String): Boolean =
        remoteUrl.startsWith("webdav:") && remoteUrl.endsWith("/")

    private fun webDavDirectoryLoader(remoteUrl: String): WebDavDirectoryPageLoader {
        // 连接匹配走 store：connId 精确优先，失配按 baseUrl 兜底（兼容合并后嵌旧 id 的历史）。
        val conn = WebDavConnectionStore.match(remoteUrl)
            ?: throw IOException("WebDAV 连接不存在（可能已删除）: $remoteUrl")
        val dirUrl = WebDavConnectionStore.extractFullUrl(remoteUrl)
            .let { if (it.endsWith('/')) it else "$it/" }
        // SY: 打开散图目录章节时「顺便」生成历史/书签封面（缺缓存才拉，失败静默）。
        WebDavCoverCache.generateAsync(context, remoteUrl)
        return WebDavDirectoryPageLoader(conn, dirUrl)
    }
    // SY <--

    // SY --> Komiho: 115 散图目录章节（`115://<owner>/<dirCid>/`）——连接匹配同归档，
    // 目录 cid 由 store 解析；打开时顺便生成封面（缺缓存才拉，失败静默）。
    private fun cloud115DirectoryLoader(remoteUrl: String): Cloud115DirectoryPageLoader {
        val ref = Cloud115ConnectionStore.parseDirectoryChapterUrl(remoteUrl)
            ?: throw IOException("115 目录章节 URL 非法: $remoteUrl")
        val conn = Cloud115ConnectionStore.match(remoteUrl)
            ?: throw IOException("115 连接不存在（可能已删除）: $remoteUrl")
        Cloud115CoverCache.generateAsync(context, remoteUrl)
        return Cloud115DirectoryPageLoader(conn.id, ref.dirCid)
    }
    // SY <--

    // Komiho: 远程 URL 是否指向 EPUB。散图目录章节以 `/` 结尾，不会命中这里。
    private fun isRemoteEpubChapter(remoteUrl: String): Boolean =
        remoteUrl.substringBefore('?').lowercase().endsWith(".epub")

    // SY --> Komiho Phase7: 远程归档按 URL 方案分派（webdav: / smb:// / 115://）。
    private fun remoteArchiveHandle(remoteUrl: String): ArchiveHandle =
        when {
            RemoteScheme.isSmb(remoteUrl) -> smbArchiveHandle(remoteUrl)
            RemoteScheme.isCloud115(remoteUrl) -> cloud115ArchiveHandle(remoteUrl)
            else -> webDavArchiveHandle(remoteUrl)
        }

    // SY --> Komiho Phase7: 由 `smb://<connId>/<relPath>` 章节 url 构造 SMB 随机访问源。
    // 与 WebDAV 的差异：SMB 原生支持按偏移读，无 Range 探测、无 rar/7z 整本缓存回退；
    // 代价是会话有状态——由 SmbSessionManager 池化 + 断线重连（读写失败作废会话）。
    // 页缓存与 WebDAV 共用同一个 RemotePageCache（键为 smb 定位串 + 指纹，天然不冲突）。
    private fun smbArchiveHandle(remoteUrl: String): ArchiveHandle {
        val target = SmbConnectionStore.resolve(remoteUrl)
            ?: throw IOException("SMB 连接不存在（可能已删除）: $remoteUrl")
        // SY --> Komiho Phase7: 打开章节时「顺便」生成历史/书签封面（缺缓存才拉，失败静默）。
        SmbCoverCache.generateAsync(context, remoteUrl)
        // SY <--
        val source = SmbRandomAccessSource(target.conn, target.password, target.relPath)
        val delegate: ArchiveHandle = try {
            RemoteZipReader(source)
        } catch (e: RemoteFallbackDeclined) {
            // 用户刚取消了「整本缓存」：直接失败。回落到 libarchive 只会再探测一次、
            // 再弹一次确认框（用户反馈「要取消两次」就是这么来的）。
            runCatching { source.close() }
            throw e
        } catch (e: Cloud115AuthFailure) {
            // 授权类失败（令牌失效 / 刷新被拒）：回落没有意义 —— 它会再打一次刷新接口，
            // 既不可能成功，还会撞上 115 的 40140117「刷新过于频繁」。
            runCatching { source.close() }
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "RemoteZipReader 解析失败，回落 libarchive 路径: ${e.message}" }
            ArchiveReader(source)
        }
        return CachingArchiveHandle(
            delegate = delegate,
            cache = RemotePageCache(
                root = File(context.cacheDir, "remote_pages"),
                maxBytes = CacheLimits.maxBytes(context),
            ),
            metaKey = {
                source.remoteFingerprint?.let { fp -> "${source.normalizedUrl}|$fp" }
            },
        )
    }
    // SY <--

    // SY --> Komiho Phase3（方案 A+C）：远程 ZIP 走纯 Kotlin 中央目录直读（每页流量=条目本身，
    // 跳页 O(1)），彻底绕开 libarchive 逐条目迭代 × 256KB 放大（曾致每页流量 ≥ 整个文件）。
    // 加密（ZipCrypto / WinZip AES）内建解密，密码复用 CbzCrypto 全局密码，走既有弹窗流程。
    // 构造期解析失败（非 ZIP / 不支持的压缩方法等）→ 回落 libarchive 回调路径，行为不回退。
    private fun webDavArchiveHandle(remoteUrl: String): ArchiveHandle {
        val source = webDavSource(remoteUrl)
        // SY --> Komiho Phase4: 顺便生成历史/书签封面——缓存缺失时后台拉首图落盘
        // （独立连接、失败静默、成功后历史/书签行零请求显示，见 WebDavCoverCache）。
        WebDavCoverCache.generateAsync(context, remoteUrl)
        // SY <--
        val delegate: ArchiveHandle = try {
            RemoteZipReader(source)
        } catch (e: RemoteFallbackDeclined) {
            // 用户刚取消了「整本缓存」：直接失败。回落到 libarchive 只会再探测一次、
            // 再弹一次确认框（用户反馈「要取消两次」就是这么来的）。
            runCatching { source.close() }
            throw e
        } catch (e: Cloud115AuthFailure) {
            // 授权类失败（令牌失效 / 刷新被拒）：回落没有意义 —— 它会再打一次刷新接口，
            // 既不可能成功，还会撞上 115 的 40140117「刷新过于频繁」。
            runCatching { source.close() }
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "RemoteZipReader 解析失败，回落 libarchive 路径: ${e.message}" }
            ArchiveReader(source)
        }
        // SY --> Komiho Phase5: 页级磁盘缓存装饰器——回翻/重开章节零网络；
        // rar/7z 强制整本回退时 source.remoteFingerprint 指向整本文件，页缓存自动停用。
        return CachingArchiveHandle(
            delegate = delegate,
            cache = RemotePageCache(
                root = File(context.cacheDir, "remote_pages"),
                maxBytes = CacheLimits.maxBytes(context),
            ),
            metaKey = {
                source.remoteFingerprint?.let { fp -> "${source.normalizedUrl}|$fp" }
            },
        )
        // SY <--
    }
    // SY <--

    // Komiho: 115 原生来源（开放平台 OpenAPI）—— `115://<connId>/<parentCid>/<pickCode>/<fileName>`。
    // 与 WebDAV 的差异只有「地址怎么来」：115 直链有时效且与 UA 绑定，所以这里不解析 URL，
    // 而是把 pickCode 交给 source，在真正读数据前现取直链（403/断流时重取）。
    // 页缓存与 WebDAV/SMB 共用 RemotePageCache：键 = 115 定位串 + 指纹，天然不冲突。
    private fun cloud115ArchiveHandle(remoteUrl: String): ArchiveHandle {
        val ref = Cloud115ConnectionStore.parseChapterUrl(remoteUrl)
            ?: throw IOException("115 章节 URL 非法: $remoteUrl")
        val conn = Cloud115ConnectionStore.match(remoteUrl)
            ?: throw IOException("115 连接不存在（可能已删除）: $remoteUrl")
        // 顺便生成历史/书签封面（缓存缺失时后台拉首图落盘，失败静默）。
        Cloud115CoverCache.generateAsync(context, remoteUrl)
        val source = Cloud115RandomAccessSource(
            pickCode = ref.pickCode,
            fileName = ref.fileName,
            chapterUrl = remoteUrl,
            // 章节 URL 不带 sha1；首次探测后写入 "size:"，同一文件后续会话可命中页缓存。
            fingerprintHint = null,
            userAgent = Cloud115Api.USER_AGENT,
            resolve = { force -> Cloud115Api.downloadBlocking(conn.id, ref.pickCode, force) },
            fallbackCacheDir = File(context.cacheDir, "cloud115_fallback"),
            cacheMaxBytes = CacheLimits.maxBytes(context),
            onProgress = onCacheProgress,
        )
        val delegate: ArchiveHandle = try {
            RemoteZipReader(source)
        } catch (e: RemoteFallbackDeclined) {
            // 用户刚取消了「整本缓存」：直接失败。回落到 libarchive 只会再探测一次、
            // 再弹一次确认框（用户反馈「要取消两次」就是这么来的）。
            runCatching { source.close() }
            throw e
        } catch (e: Cloud115AuthFailure) {
            // 授权类失败（令牌失效 / 刷新被拒）：回落没有意义 —— 它会再打一次刷新接口，
            // 既不可能成功，还会撞上 115 的 40140117「刷新过于频繁」。
            runCatching { source.close() }
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "RemoteZipReader 解析失败，回落 libarchive 路径: ${e.message}" }
            ArchiveReader(source)
        }
        return CachingArchiveHandle(
            delegate = delegate,
            cache = RemotePageCache(
                root = File(context.cacheDir, "remote_pages"),
                maxBytes = CacheLimits.maxBytes(context),
            ),
            metaKey = {
                source.remoteFingerprint?.let { fp -> "${source.normalizedUrl}|$fp" }
            },
        )
    }
}
