package app.mihonsy.komga.ui

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.content.res.Configuration
import coil3.ImageLoader
import android.content.Context
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
// SY --> Komiho: 本地封面（走 Coil，自带 filesDir/komiho_local_covers 缓存，与 Komga 缓存隔离）
import eu.kanade.tachiyomi.data.coil.LocalCoverData
import eu.kanade.tachiyomi.data.coil.SmbCoverData
// SY <--
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
// SY --> Komiho: 来源仪表盘
import android.text.format.DateUtils
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material3.CardDefaults
import app.mihonsy.komga.source.KomgaSource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
// SY <--
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.ChromeReaderMode
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import eu.kanade.presentation.components.TabbedDialog
import eu.kanade.tachiyomi.util.system.EinkMotion
import eu.kanade.tachiyomi.util.system.EinkReaderDefaults
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.CombinedCircularProgressIndicator
import tachiyomi.presentation.core.components.SliderItem
import tachiyomi.presentation.core.components.SortItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import tachiyomi.presentation.core.components.material.NavigationBar
import androidx.compose.material3.NavigationBarItem
// SY --> Komiho: 平板导航 rail（图标 + 文字，左/右可选，见 navBarPosition）。
import androidx.compose.material3.NavigationRailItem
// SY <--
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import app.mihonsy.komga.data.DashboardPreferences
import app.mihonsy.komga.data.StartupPreferences
import app.mihonsy.komga.data.KomgaApiClient
import app.mihonsy.komga.data.KomgaDbBridge
import app.mihonsy.komga.data.KomgaConnection
import app.mihonsy.komga.data.KomgaPreferences
import app.mihonsy.komga.data.SourceVisibilityStore
// SY --> Komiho: KomgaConnection.displayName()（名称空则回落 host），来源列表按连接展开时用。
import app.mihonsy.komga.data.displayName
// SY <--
import app.mihonsy.komga.data.cloud115.Cloud115Api
import app.mihonsy.komga.data.cloud115.Cloud115Connection
import app.mihonsy.komga.data.cloud115.Cloud115ConnectionStore
import app.mihonsy.komga.data.cloud115.Cloud115CoverCache
import app.mihonsy.komga.data.cloud115.Cloud115Entry
import app.mihonsy.komga.data.download.KomgaDownloadStore
import mihon.core.common.archive.RemoteFallbackGate
// SY --> Komiho Phase7: SMB 来源接入。
import app.mihonsy.komga.data.smb.SmbBrowse
import app.mihonsy.komga.data.smb.SmbConnection
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.smb.SmbCoverCache
// SY --> Komiho Phase7: 散图扩展名表（internal，data 层共用）。
import app.mihonsy.komga.data.smb.SMB_IMAGE_EXTS
// SY <--
import app.mihonsy.komga.data.smb.SmbEntry
import app.mihonsy.komga.data.smb.SmbSessionManager
// SY <--
import app.mihonsy.komga.data.webdav.ChapterPageCountMemo
import app.mihonsy.komga.data.webdav.WebDavConnection
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.backup.KomihoBackup
import app.mihonsy.komga.data.backup.KomihoSync
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.util.Log
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.core.common.preference.PreferenceStore
// SY --> Komiho Phase7: 散图扩展名表（internal，data 层共用）。
import app.mihonsy.komga.data.webdav.WEBDAV_IMAGE_EXTS
// SY <--
import app.mihonsy.komga.data.webdav.WebDavCredentialCrypto
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import app.mihonsy.komga.data.webdav.WebDavEntry
import app.mihonsy.komga.data.webdav.WebDavPropfind
import java.io.File
import app.mihonsy.komga.data.model.BookDto
import app.mihonsy.komga.data.model.CollectionDto
import app.mihonsy.komga.data.model.LibraryDto
import app.mihonsy.komga.data.model.ReadingListDto
import app.mihonsy.komga.data.model.SeriesDto
import app.mihonsy.komga.data.model.AuthorDto
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.presentation.more.settings.screen.SettingsReaderScreen
import eu.kanade.tachiyomi.R
import eu.kanade.presentation.more.settings.screen.about.WhatsNewDialog
import eu.kanade.presentation.more.settings.widget.AppThemeModePreferenceWidget
import eu.kanade.presentation.more.settings.widget.AppThemePreferenceWidget
import eu.kanade.presentation.more.settings.widget.PreferenceGroupHeader
import eu.kanade.presentation.more.settings.widget.SwitchPreferenceWidget
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.domain.ui.model.AppTheme
// SY --> Komiho: E-Ink 模式（应用级设置入口）
import eu.kanade.domain.ui.UiPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
// SY <--
// SY --> Komiho: 导出诊断日志
import eu.kanade.tachiyomi.diagnostic.DiagnosticLogBuffer
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import eu.kanade.tachiyomi.util.pdf.PdfRenderFallback
import eu.kanade.tachiyomi.util.storage.FileIdentity
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.toShareIntent
// SY <--
import eu.kanade.presentation.util.LocalBackPress
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource as composeStringResource
import app.mihonsy.komga.applyAppLanguageToPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import uy.kohesive.injekt.api.get
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Backup
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.presentation.more.NewUpdateScreen
import tachiyomi.domain.release.model.Release
import tachiyomi.domain.release.interactor.GetApplicationRelease
// SY --> Komiho P0: 本地浏览（文件管理器语义，非 Mihon 图源）
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.SettingsKomihoBackupScreen
import eu.kanade.presentation.more.settings.PreferenceScreen
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.source.local.io.Archive
import tachiyomi.source.local.io.Format
import tachiyomi.source.local.io.LocalSourceFileSystem
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.source.local.LocalSource
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.model.BookmarkItem
import tachiyomi.domain.chapter.service.ChapterNumbering
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.chapter.repository.BookmarkRepository
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.model.LocalHistoryItem
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.interactor.GetManga
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import androidx.compose.material.icons.filled.Description
import uy.kohesive.injekt.Injekt
import com.hippo.unifile.UniFile
import tachiyomi.core.common.storage.displayablePath
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.storage.nameWithoutExtension
import eu.kanade.tachiyomi.util.lang.compareToNaturalPinyin
// SY --> Komiho 本地浏览器：显示模式 + 排序 + 封面
import androidx.compose.ui.text.style.TextAlign
import mihon.core.common.archive.archiveReader
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
// SY <--

// 划动选择命中检测已移除（长按圈选废弃）。


/**
 * Komiho M3: main activity with bottom navigation.
 *
 * 5 tabs mirroring Komga Web semantics:
 *   Home       — latest series / overview
 *   Library    — library chips + series grid (previous KomgaHome content)
 *   Readlists  — GET /api/v1/readlists
 *   Search     — GET /api/v1/series?search=
 *   Settings   — server connection settings + basic info
 *
 * All data is fetched live from the Komga server (Komga is the single
 * source of truth; nothing is cached locally).
 */
class KomgaMainActivity : KomgaBaseActivity() {
    // Incremented on every onResume so the tabs reload data when returning
    // from the reader (read progress / unread counts change while reading).
    private val refreshSignal = MutableStateFlow(0)
    // Filter passed from the Series detail page (tap a tag/author → jump here
    // and filter the Library by it, Komga WebUI parity). Emitted both on the
    // initial onCreate and on subsequent onNewIntent (CLEAR_TOP+SINGLE_TOP
    // reuses this instance, so onCreate won't run again).
    private val filterSignal = MutableStateFlow<Pair<String, String>?>(null)
    // Komiho: 二级页面（系列 / 收藏 / 阅读列表 / section 全列表）点 rail 上的 tab 时，
    // 用 CLEAR_TOP + SINGLE_TOP 复用本实例并带上目标 tab；首次进入走 onCreate、
    // 复用实例走 onNewIntent，两处都要消费。
    private val tabSignal = MutableStateFlow<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = intent?.getStringExtra("filterType")
        val v = intent?.getStringExtra("filterValue")
        if (!t.isNullOrBlank() && !v.isNullOrBlank()) filterSignal.value = t to v
        intent?.getIntExtra(EXTRA_TAB, -1)?.takeIf { it >= 0 }?.let { tabSignal.value = it }
        setContent { KomihoTheme { KomgaMainScreen(refreshSignal, filterSignal, tabSignal) } }

        // SY --> Komiho: WebDAV 同步触发条件——「应用启动时」；并注册「回到前台」触发（含息屏亮屏解锁）。
        KomihoSync.autoSync(applicationContext, KomihoSync.TRIGGER_APP_START)
        KomihoSync.registerForegroundTrigger(applicationContext)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        this.intent = intent
        val t = intent.getStringExtra("filterType")
        val v = intent.getStringExtra("filterValue")
        if (!t.isNullOrBlank() && !v.isNullOrBlank()) filterSignal.value = t to v
        intent.getIntExtra(EXTRA_TAB, -1).takeIf { it >= 0 }?.let { tabSignal.value = it }
    }

    override fun onResume() {
        super.onResume()
        refreshSignal.update { it + 1 }
    }
}

/**
 * Komiho Phase4: 内容来源。由顶栏标题位的来源切换按钮（[SourceSwitchButton]）选择，
 * 决定底部导航与内容区。
 *
 * 分两类：
 *  - Komga：库/系列语义，底部导航为 Home / Library / Lists / Downloads / Settings
 *  - 文件型来源：文件夹浏览语义，底部导航为 Browse / History / Bookmarks / Settings
 *
 * 文件型来源（本地、WebDAV、SMB）**共用** Browse tab，因此底部导航
 * 的数量恒定，不会随来源增加而膨胀成 8 个 tab。
 */
// SY --> Komiho Phase4: 来源条目（全局首页顶栏切换，数据驱动）。本地是唯一内置来源、固定置顶；
// Komga 需已添加服务器连接才出现；WebDAV / SMB 每条连接一个条目。
// （internal：AddSourceFlow.kt 的 sourceIcon 共用。）
internal enum class SourceKind {
    Komga,
    WebDav,
    Smb,
    Cloud115,
    Local,
    ;

    val isFileSource: Boolean get() = this != Komga
}

internal data class SourceEntry(val id: String, val kind: SourceKind, val name: String)

// SY --> Komiho: Komga 与 WebDAV / SMB 同构——「一条连接 = 一条独立来源」，
// 条目 id = 前缀 + connId；该前缀同时就是 SourceVisibilityStore 里连接级显隐开关的
// key 前缀，天然复用同一份可见性数据。
internal const val SOURCE_ID_KOMGA_PREFIX = SourceVisibilityStore.ID_KOMGA_CONN_PREFIX
/**
 * 旧版「单一 Komga 来源」条目 id（"komga"）。**仅用于存量迁移**：升级前可能已写进
 * browseSourceId / sourceOrder，读到它时映射为激活连接的 `komga:<connId>`。
 */
internal const val SOURCE_ID_KOMGA_LEGACY = SourceVisibilityStore.ID_KOMGA
// SY <--
internal const val SOURCE_ID_LOCAL = SourceVisibilityStore.ID_LOCAL
internal const val SOURCE_ID_WEBDAV_PREFIX = SourceVisibilityStore.ID_WEBDAV_PREFIX
// SY --> Komiho Phase7: SMB 来源条目 id 前缀（章节 url 是 `smb://<connId>/...`，来源 id 是
// `smb:<connId>`——单冒号，避免与章节 url 的 scheme 混淆）。
internal const val SOURCE_ID_SMB_PREFIX = SourceVisibilityStore.ID_SMB_PREFIX
// SY <--
// Komiho: 115 来源条目 id 前缀（章节 url 是 `115://<connId>/...`，来源 id 是 `115:<connId>`）。
internal const val SOURCE_ID_CLOUD115_PREFIX = SourceVisibilityStore.ID_CLOUD115_PREFIX

/**
 * Komiho: 冷启动落点（「开始」区设置）诊断 TAG。
 * 用 android.util.Log 而非 logcat()：release 包里 logcat() 的 DEBUG/INFO 会被 XLog 掐掉
 * （App.kt#setupExhLogging 非 DEBUG 时把级别设为 WARN），排查这种「静默不生效」只能靠它。
 */
private const val KOMGA_STARTUP_TAG = "KomgaStartup"

/**
 * Komga `/api/v1/series` 的单页条数。库网格、检索等「要取全量」的地方按此逐页拉取——
 * 只请求第 0 页会在大库（> 200 部）上被静默截断。
 */
private const val SERIES_PAGE_SIZE = 200

/**
 * 来源菜单排序：本地是唯一内置来源、固定置顶；Komga / WebDAV / SMB 统一为
 * 「**一条连接 = 一条独立来源**」，同级按名称升序。未「添加」的来源不显示。
 *
 * 单一权威点——顶栏来源菜单、来源管理页、聚合页卡片读同一份列表，
 * 用户的拖拽排序（[SourceVisibilityStore.sourceOrder]）在这里统一生效。
 */
internal fun buildSourceEntries(komgaConns: List<KomgaConnection>, localName: String): List<SourceEntry> {
    val entries = mutableListOf(
        SourceEntry(SOURCE_ID_LOCAL, SourceKind.Local, localName),
    )
    // Komga：每连接一条（id = komga:<connId>），与 WebDAV / SMB 完全同构。
    // id 兜底：saveConnection 恒写 UUID，但历史数据若为空串则回落 baseUrl，
    // 避免多条连接塌成同一个 id。
    komgaConns
        .sortedBy { it.displayName().lowercase() }
        .forEach {
            entries.add(
                SourceEntry(SOURCE_ID_KOMGA_PREFIX + it.id.ifBlank { it.baseUrl }, SourceKind.Komga, it.displayName()),
            )
        }
    WebDavConnectionStore.all()
        .sortedBy { it.displayName().lowercase() }
        .forEach { entries.add(SourceEntry(SOURCE_ID_WEBDAV_PREFIX + it.id, SourceKind.WebDav, it.displayName())) }
    // SY --> Komiho Phase7: SMB 每条连接一个条目（排在 WebDAV 之后，同级按名称升序）。
    SmbConnectionStore.all()
        .sortedBy { it.displayName().lowercase() }
        .forEach { entries.add(SourceEntry(SOURCE_ID_SMB_PREFIX + it.id, SourceKind.Smb, it.displayName())) }
    // SY <--
    // Komiho: 115 原生来源每条连接一个条目（排在 SMB 之后，同级按名称升序）。
    Cloud115ConnectionStore.all()
        .sortedBy { it.displayName().lowercase() }
        .forEach { entries.add(SourceEntry(SOURCE_ID_CLOUD115_PREFIX + it.id, SourceKind.Cloud115, it.displayName())) }
    // 用户自定义顺序：已记录的 id 按记录序前置，未记录的新源按固定规则追加其后。
    // 单一权威点——顶栏来源菜单与「最近阅读」卡片读同一份，排序同步生效。
    val order = SourceVisibilityStore.sourceOrder()
    if (order.isEmpty()) return entries
    val rank = order.withIndex().associate { it.value to it.index }
    // 存量兜底：旧版把整个 Komga 记成一条 "komga"，升级后条目 id 变成
    // "komga:<connId>"，直接查 rank 会落空而掉到末尾——这里让它继承旧记录的位次
    // （多条 Komga 同 rank，稳定排序保持其相对顺序）。
    fun rankOf(id: String): Int = rank[id]
        ?: if (id.startsWith(SOURCE_ID_KOMGA_PREFIX)) {
            rank[SOURCE_ID_KOMGA_LEGACY] ?: Int.MAX_VALUE
        } else {
            Int.MAX_VALUE
        }
    return entries.sortedBy { rankOf(it.id) }
}

/**
 * 聚合页是否展示该来源卡片——管理页「显示」开关为开才显示（[SourceVisibilityStore]）。
 * 一条来源 id 恰好就是一个开关 id：本地 "local"、Komga "komga:<connId>"、
 * WebDAV "webdav:<connId>"、SMB "smb:<connId>"，故无需再按来源类型分支。
 *
 * 注意：只过滤聚合页卡片，**不动**顶栏来源菜单——隐藏的来源仍可在菜单里切过去。
 */
private fun SourceEntry.visibleOnDashboard(): Boolean = SourceVisibilityStore.isVisible(id)

internal enum class MainTab(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    /** 仅在 Komga 来源下出现（库/系列语义）。 */
    val komgaOnly: Boolean = false,
    /** 仅在文件型来源下出现（浏览语义）。 */
    val fileOnly: Boolean = false,
) {
    // SY --> Komiho: 来源仪表盘（方案 B 启动首页）——固定第一位、全来源可见，不参与
    // 「来源首个内容 tab」的选取（selectSource / openSourceFromDashboard 均跳过它）。
    // Phase7: SMB 落地，解除 hiddenForNow 屏蔽，仪表盘正式启用。
    Sources(R.string.tab_sources, Icons.Filled.Dashboard),
    // SY <--（下方各 tab 维持原语义）
    Home(R.string.tab_home, Icons.Filled.Home, komgaOnly = true),
    Library(R.string.tab_library, Icons.Filled.Book, komgaOnly = true),
    // SY: 下载已并入 Lists（列表 tab 内的第一个分段），不再单独占一个底部 tab。
    Lists(R.string.tab_lists, Icons.AutoMirrored.Filled.List, komgaOnly = true),
    // 本地文件浏览器：仅文件型来源可见（Komga 来源下不显示，避免库/系列语义混入本地文件夹浏览）。
    // SMB / WebDAV 落地后各自独立成 tab，或在此下扩展。
    Browse(R.string.tab_browse, Icons.Filled.Folder, fileOnly = true),
    // SY --> Komiho: 本地模式历史 / 书签 tab（fileOnly，仅文件型来源下出现）。
    History(R.string.tab_history, Icons.Filled.History, fileOnly = true),
    Bookmarks(R.string.tab_bookmarks, Icons.Filled.Bookmark, fileOnly = true),
    // SY <--
    Settings(R.string.tab_settings, Icons.Filled.Settings),
    ;

    fun visibleFor(isFileSource: Boolean): Boolean = when {
        komgaOnly -> !isFileSource
        fileOnly -> isFileSource
        else -> true
    }

    @Composable
    fun labelText(): String = composeStringResource(labelRes)
}

@Composable
private fun KomgaMainScreen(
    refreshSignal: MutableStateFlow<Int>,
    filterSignal: MutableStateFlow<Pair<String, String>?>,
    tabSignal: MutableStateFlow<Int?>,
) {
    val context = LocalContext.current
    val prefs = remember { KomgaPreferences(context.applicationContext) }
    // SY: KomgaApiClient 的定义已下移到「当前来源」确定之后——Komga 现为
    // 「一条连接 = 一条独立来源」，client 必须随来源 id 重建（见下方 `val client`）。

    // SY --> Komiho P0: 本地浏览所需状态。
    // 用户所选文件夹**即**漫画根目录（不再有 local 子目录这一层）；目录未选择时
    // 展示空态并引导用户用 SAF 选择器授权（复用 Mihon 现成的 storageLocationPicker，
    // 它已处理 takePersistableUriPermission 与写入偏好）。
    val localSourceFs = remember { Injekt.get<LocalSourceFileSystem>() }
    val storagePreferences = remember { Injekt.get<StoragePreferences>() }
    val scope = rememberCoroutineScope()
    // 所选文件夹即漫画根目录：写入独立的 localSourceRoot 偏好（不再走
    // StorageManager 的 <base>/local，否则用户得先把漫画搬进 local/ 才能看）。
    val pickLocalFolder = SettingsDataScreen.storageLocationPicker(storagePreferences.localSourceRoot)
    // SY --> Komiho: 真实路径模式——持有 MANAGE_EXTERNAL_STORAGE 时用 UniFile.fromFile
    // 走真实文件系统（列表/封面/CBZ 阅读全走 File，快且避开 SAF 的 OEM 坑）；
    // 规则统一收口在 LocalSourceFileSystem.getBaseDirectory()（浏览根与打开/阅读锚点同源，
    // 曾因两处基准不一致导致授权后全部「找不到文件」），这里只做委托。
    fun computeLocalDir(): UniFile? {
        return localSourceFs.getBaseDirectory()
    }
    var localDir by remember { mutableStateOf(computeLocalDir()) }
    // 授权状态翻转（去系统设置授予/撤销 MANAGE_EXTERNAL_STORAGE 后返回）→ 重新计算根目录，
    // LocalFileBrowser 的 base 随之变化、stack 重置，自动刷新到根目录（修「点授权必须重启」）。
    var permTick by remember { mutableStateOf(0) }
    var lastPermState by remember {
        mutableStateOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager())
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
                if (now != lastPermState) {
                    lastPermState = now
                    permTick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        storagePreferences.localSourceRoot.changes().collect { localDir = computeLocalDir() }
    }
    // 存储卷根（内部存储 / SD 卡）切换：只改「卷」，不改深层目录，切换后回到新卷的根。
    LaunchedEffect(Unit) {
        storagePreferences.localBrowseRootPath.changes().collect { localDir = computeLocalDir() }
    }
    LaunchedEffect(permTick) { localDir = computeLocalDir() }

    // Komiho (2026-09-19): in-app update prompt state. Four plain strings instead of
    // holding a `Release` so the dialog survives rotation (Release is not Parcelable),
    // and the pending update is not lost when the coroutine that found it has finished.
    var pendingVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingNotes by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingReleaseLink by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDownloadLink by rememberSaveable { mutableStateOf<String?>(null) }
    fun showUpdate(release: Release) {
        pendingVersion = release.version
        pendingNotes = release.info
        pendingReleaseLink = release.releaseLink
        pendingDownloadLink = release.getDownloadLink()
    }
    fun dismissUpdate() {
        pendingVersion = null
        pendingNotes = null
        pendingReleaseLink = null
        pendingDownloadLink = null
    }

    // Komiho (2026-09-19): cold-start update check. Not forced — GetApplicationRelease
    // throttles to one real request every 3 days. The result used to be surfaced only
    // as a system notification, and Komiho never requests POST_NOTIFICATIONS, so on
    // Android 13+ it was silently dropped and users saw nothing at all.
    LaunchedEffect(Unit) {
        runCatching { AppUpdateChecker().checkForUpdate(context, forceCheck = false) }
            .onSuccess { result ->
                if (result is GetApplicationRelease.Result.NewUpdate) {
                    showUpdate(result.release)
                }
            }
    }

    if (pendingVersion != null) {
        UpdateAvailableDialog(
            version = pendingVersion!!,
            notes = pendingNotes!!,
            releaseLink = pendingReleaseLink!!,
            downloadLink = pendingDownloadLink!!,
            onDismiss = ::dismissUpdate,
        )
    }

    // Filter coming from the Series detail page (tap tag/genre/author → filter Library).
    // Driven reactively by filterSignal so taps arriving via onNewIntent (when this
    // Activity instance is reused) actually apply. (Previously captured once with
    // remember{} and never updated → opening a tag/author showed the whole library.)
    val activeLibraryFilter by filterSignal.collectAsState()
    val libraryFilterType = activeLibraryFilter?.first
    val libraryFilterValue = activeLibraryFilter?.second

    // Tab state is preserved across configuration changes by the Activity's
    // configChanges flag (orientation). rememberSaveable additionally keeps
    // the current tab across activity.recreate() — theme/language switches
    // in Settings would otherwise bounce back to the Home tab.
    // SY: 启动默认落在「来源」仪表盘（方案 B）；后续由 rememberSaveable 记忆用户所在 tab。
    // SY: 默认落 Komga=主页 / 文件型=浏览（首个可见 tab；Sources 仪表盘暂时屏蔽，兜底
    // LaunchedEffect(visibleTabs) 会把旧记忆值纠正到首个可见 tab）。
    // SY --> Komiho: 初始 tab 按有无 Komga 连接落点——无连接不能从 Home 起步（Home 首帧
    // 组合即取 client），落 Browse（本地内置兜底）；LaunchedEffect 修正仍在，双保险。
    var currentTab by rememberSaveable {
        mutableIntStateOf(if (prefs.hasConnection()) MainTab.Home.ordinal else MainTab.Browse.ordinal)
    }

    // SY --> Komiho: 历史/书签「打开文件位置」→ 应用内跳转。navRequest 状态在此声明；
    // 跳转函数 openLocationInApp 定义在 selectSource 之后（局部函数不能前向引用）：
    // 本地条目 → 本地浏览 navRequest（相对当前根的路径）；WebDAV 条目 → 对应连接浏览
    // 的 navRequest（目录 URL）。
    var localBrowseNavRequest by remember { mutableStateOf<String?>(null) }
    var webdavBrowseNavRequest by remember { mutableStateOf<String?>(null) }
    // SY --> Komiho Phase7: SMB 浏览的「打开文件位置」跳转请求（共享内相对路径）。
    var smbBrowseNavRequest by remember { mutableStateOf<String?>(null) }
    // SY <--
    // Komiho: 115 浏览的「打开文件位置」跳转请求（目标目录 cid）。
    var cloud115BrowseNavRequest by remember { mutableStateOf<String?>(null) }

    // SY --> Komiho: 首次需要选择本地目录时，若尚未授予 MANAGE_EXTERNAL_STORAGE，
    // 先弹授权提示对话框，而不是直接静默走 SAF；用户选「使用 SAF」才维持原流程。
    // 已授权时 SAF 选目录已无意义（浏览根恒为内部存储、localSourceRoot 被忽略）：改为切到
    // 浏览 tab 并提示全盘可达，杜绝「选了却变根目录」。
    // （声明在 currentTab 之后：局部函数不能前向引用。）
    var showManageAccessDialog by remember { mutableStateOf(false) }
    fun requestLocalFolder() {
        val authorized =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
        if (authorized) {
            currentTab = MainTab.Browse.ordinal
            Toast.makeText(
                context,
                context.getString(R.string.perm_granted_toast),
                Toast.LENGTH_LONG,
            ).show()
        } else {
            showManageAccessDialog = true
        }
    }
    // SY <--

    // SY --> Komiho Phase4: 全局来源切换（数据驱动）。本地固定内置置顶，Komga 已连接才出现，
    // WebDAV 每连接一条；切换后底部导航变化（Komga 5 项 / 文件型 4 项），currentTab 必须
    // 重置为该来源第一个可见 tab。选中来源持久化到 browseSourceId，重启回到上次来源；
    // 连接被删等失效场景回落本地（唯一必然存在的来源）。
    var sourceVersion by remember { mutableIntStateOf(0) }
    // Komga 是否已添加（有服务器连接）。onResume（refreshTick）时复查，覆盖从
    // KomgaConnectActivity 添加完连接返回的场景。
    var komgaConnected by remember { mutableStateOf(prefs.hasConnection()) }
    val localName = composeStringResource(R.string.source_local)
    // Komga 每连接一条来源（与 WebDAV / SMB 同构）；连接增删后由 sourceVersion++ 触发重算。
    val komgaConns = remember(sourceVersion, komgaConnected) { prefs.connections() }
    val sourceEntries = remember(sourceVersion, komgaConns, localName) {
        buildSourceEntries(komgaConns, localName)
    }
    // SY: 聚合页只展示「显示」开关为开的来源（管理页关闭后 sourceVersion++ 触发重算）。
    val dashboardEntries = remember(sourceEntries) {
        sourceEntries.filter { it.visibleOnDashboard() }
    }
    // 来源 id 迁移：旧版单一 Komga 来源（"komga"）→ 激活连接的 "komga:<connId>"；
    // 空值则默认落到 Komga 激活连接（已有连接时）或本地。
    var currentSourceId by remember {
        val stored = storagePreferences.browseSourceId.get()
        val restored = when {
            stored == SOURCE_ID_KOMGA_LEGACY ->
                if (prefs.hasConnection()) SOURCE_ID_KOMGA_PREFIX + prefs.connection().id else SOURCE_ID_LOCAL
            stored.isNotBlank() -> stored
            prefs.hasConnection() -> SOURCE_ID_KOMGA_PREFIX + prefs.connection().id
            else -> SOURCE_ID_LOCAL
        }
        mutableStateOf(restored)
    }
    // 迁移结果落盘一次，避免每次启动重复判断（写失败也无害）。
    LaunchedEffect(Unit) {
        if (storagePreferences.browseSourceId.get() != currentSourceId) {
            storagePreferences.browseSourceId.set(currentSourceId)
        }
    }
    // SY --> Komiho: 懒构造客户端，**随当前来源重建**——Komga 现为「一条连接 = 一条来源」，
    // 切换 Komga 来源即切换服务器连接，Home / Library 等必须跟着换 client。
    // 欢迎页「开始使用」/ 仅 WebDAV / 仅本地进入主界面时，无条件构造会在 init 的
    // require(baseUrl)（「服务器地址不能为空」）直接崩溃。b3ec421 首版懒构造仍被首帧组合
    // 触碰（currentTab 记忆值 Home 先于 tab 修正 LaunchedEffect 组合 HomeTab），翻车于此。
    // 三层兜底：①初始 tab 按有无连接落点；②无连接时 Komga 专属 tab 重定向本地浏览
    // （见 safeTab）；③此处构造永不抛——无连接用占位连接，请求自然失败，绝不在组合期 throw。
    val client: KomgaApiClient by remember(currentSourceId, sourceVersion) {
        lazy {
            val conn = prefs.connection()
            KomgaApiClient(
                if (conn.baseUrl.isNotBlank()) {
                    conn
                } else {
                    KomgaConnection(baseUrl = "http://127.0.0.1:1")
                },
            )
        }
    }
    // SY <--
    val currentSourceEntry = sourceEntries.firstOrNull { it.id == currentSourceId } ?: sourceEntries.first()
    val currentIsFileSource = currentSourceEntry.kind.isFileSource
    val visibleTabs = remember(currentIsFileSource) {
        MainTab.entries.filter { it.visibleFor(currentIsFileSource) }
    }
    // Komiho: 冷启动落点（设置入口：来源管理 → 启动）。
    // startupApplied 用 rememberSaveable：只有**真正冷启动**（savedInstanceState 为空）才会是 false；
    // 配置变更（横竖屏/主题）与从最近任务返回都会带着它回来，从而不会重新应用设置。
    var startupApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(visibleTabs, sourceEntries) {
        if (startupApplied || visibleTabs.isEmpty()) return@LaunchedEffect
        startupApplied = true
        val startupBehavior = StartupPreferences.behavior()
        android.util.Log.i(
            KOMGA_STARTUP_TAG,
            "cold start: behavior=$startupBehavior fileSource=$currentIsFileSource " +
                "tabs=${visibleTabs.map { it.name }} src=${currentSourceId}",
        )
        when (startupBehavior) {
            // 最近页
            StartupPreferences.Behavior.RECENT ->
                currentTab = MainTab.Sources.ordinal
            // 上次来源：跳过「最近」，落到该来源的内容首页（Komga = 主页 / 文件源 = 目录）。
            // 目录路径由 Browse 页自身从 localBrowseLastPath / webdavBrowseLastPaths 恢复。
            StartupPreferences.Behavior.LAST_SOURCE ->
                currentTab = visibleTabs.firstOrNull { it != MainTab.Sources }?.ordinal
                    ?: MainTab.Sources.ordinal
            // 继续阅读：先落「最近」作为安全落点，随后由下方续读 effect（key=Unit + snapshotFlow
            // 等本状态置位）打开阅读器。
            StartupPreferences.Behavior.CONTINUE_READING ->
                currentTab = MainTab.Sources.ordinal
        }
    }
    // 恢复/切换后兜底：当前 tab 若不在可见集合内（如来源切换/连接被删），回落到第一个可见 tab。
    LaunchedEffect(visibleTabs) {
        if (visibleTabs.none { it.ordinal == currentTab }) {
            currentTab = visibleTabs.first().ordinal
        }
    }
    // Komiho: 二级页面 rail 点 tab 跳过来的目标 tab（不可见则忽略），消费后清空。
    // 注意必须 collectAsState：StateFlow.value 的写入不会触发组合，直接读 .value 会让
    // 「主界面存活时从二级页 rail 跳 tab」永远失效（只有冷启动先赋值才碰巧可用）。
    val tabTarget by tabSignal.collectAsState()
    LaunchedEffect(tabTarget, visibleTabs) {
        val target = tabTarget ?: return@LaunchedEffect
        if (visibleTabs.any { it.ordinal == target }) {
            currentTab = target
            tabSignal.value = null
        }
    }
    // Komiho: SMB 会话预热 —— 进入「目录」tab 时在后台把各 SMB 连接的会话（未配置共享时
    // 连共享枚举）先建好，把首次浏览的建连成本提前做掉（NAS 慢时这段能有十几秒）。
    // 失败静默：真正访问时会自己重连，不影响功能。
    LaunchedEffect(currentTab, sourceVersion) {
        if (currentTab != MainTab.Browse.ordinal) return@LaunchedEffect
        val conns = withContext(Dispatchers.IO) { SmbConnectionStore.all() }
        conns.forEach { c ->
            val pw = withContext(Dispatchers.IO) { WebDavCredentialCrypto.decryptStored(c.passEnc) }
            withContext(Dispatchers.IO) { SmbSessionManager.prewarm(c, pw) }
        }
    }
    // 注：不在此处重置 searchOpen ——下方 LaunchedEffect(currentTab) 已负责，
    // 且切换来源必定改变 currentTab（两类来源的首个可见 tab 不同）。
    /**
     * Komga 来源切换时同步激活对应的服务器连接——Home / Library 等页面都读
     * [KomgaPreferences.connection]。必须在改 currentSourceId **之前**调用，
     * 这样下方 `remember(currentSourceId, ...)` 重建 client 时已指向新连接。
     */
    fun activateKomgaConnection(entry: SourceEntry) {
        if (entry.kind != SourceKind.Komga) return
        val connId = entry.id.removePrefix(SOURCE_ID_KOMGA_PREFIX)
        if (connId.isNotBlank() && connId != prefs.activeConnectionId) {
            prefs.setActiveConnection(connId)
        }
    }

    fun selectSource(entry: SourceEntry) {
        if (entry.id == currentSourceId) return
        activateKomgaConnection(entry)
        currentSourceId = entry.id
        storagePreferences.browseSourceId.set(entry.id)
        // SY: 跳过 Sources 仪表盘——「首个可见 tab」指来源的内容首页（Komga=Home / 文件型=浏览）。
        currentTab = MainTab.entries.first { it != MainTab.Sources && it.visibleFor(entry.kind.isFileSource) }.ordinal
    }

    // SY --> Komiho: 来源仪表盘点卡——无论该来源是否已是当前来源，都切换并落到其内容首页
    //（Komga=Home / 文件型=浏览）。与 selectSource 的区别：同源不早退（仪表盘上点当前来源
    // 的卡片，预期也是「进去」而不是没反应）。
    fun openSourceFromDashboard(entry: SourceEntry) {
        activateKomgaConnection(entry)
        currentSourceId = entry.id
        storagePreferences.browseSourceId.set(entry.id)
        currentTab = MainTab.entries.first { it != MainTab.Sources && it.visibleFor(entry.kind.isFileSource) }.ordinal
    }
    // SY <--

    // SY --> Komiho: 历史/书签「打开文件位置」应用内跳转（按条目所属来源路由）：
    // 本地条目 → 切到本地来源 + 浏览 tab 定位所在目录；
    // WebDAV 条目 → 切到对应连接来源 + 浏览 tab 定位所在目录（此前 WebDAV 来源下点任何
    // 条目都只会落在当前 WebDAV 浏览页，等于跳根目录）；
    // SMB 条目 → 同 WebDAV，定位目标为共享内相对路径。
    // Komiho (2026-10-01)：历史 tab 续读 / 仪表盘续读 / 启动续读也复用此路由 —— 进阅读器前
    // 先把浏览位置定到书所在目录，退出阅读器后落在书籍目录而不是根/上次目录。
    // 注意声明位置在启动续读 effect 之前（local fun 不可前向引用）。
    fun openLocationInApp(chapterUrl: String) {
        if (chapterUrl.startsWith("webdav:")) {
            // 新格式 connId 精确 / 旧格式 baseUrl 最长前缀；connId 失配时按 baseUrl 兜底 ——
            // 同步合并会保留本机连接 id，备份侧旧 id 的存量历史只能靠 baseUrl 找回。
            val conn = WebDavConnectionStore.match(chapterUrl) ?: return
            // 定位目标 = 文件所在目录的完整 URL，由 WebDavBrowsePane 从 baseUrl 逐段重建路径栈。
            webdavBrowseNavRequest = WebDavConnectionStore.extractFullUrl(chapterUrl).substringBeforeLast('/')
            selectSource(SourceEntry(SOURCE_ID_WEBDAV_PREFIX + conn.id, SourceKind.WebDav, conn.displayName()))
        } else if (chapterUrl.startsWith("smb://")) {
            // SY --> Komiho Phase7: SMB 条目 → 对应连接浏览 tab 定位所在目录。
            // 章节 url = smb://<connId>/<relPath>；定位目标 = 文件所在目录的共享内相对路径。
            // 连接匹配同 WebDAV：connId 优先，失配按 relPath 与连接起始目录兜底。
            val conn = SmbConnectionStore.matchConnection(chapterUrl) ?: return
            smbBrowseNavRequest = SmbConnectionStore.extractRelPath(chapterUrl).substringBeforeLast('/')
            selectSource(SourceEntry(SOURCE_ID_SMB_PREFIX + conn.id, SourceKind.Smb, conn.displayName()))
            // SY <--
        } else if (chapterUrl.startsWith("115://")) {
            // Komiho: 115 条目 → 对应连接浏览 tab 定位到父目录。
            // 归档章节 URL 带 parentCid；散图目录章节 URL 的 dirCid 就是目录本身，定位到它。
            val conn = Cloud115ConnectionStore.match(chapterUrl) ?: return
            cloud115BrowseNavRequest =
                Cloud115ConnectionStore.parseDirectoryChapterUrl(chapterUrl)?.dirCid
                    ?: Cloud115ConnectionStore.parseChapterUrl(chapterUrl)?.parentCid
            selectSource(SourceEntry(SOURCE_ID_CLOUD115_PREFIX + conn.id, SourceKind.Cloud115, conn.displayName()))
        } else {
            // chapterUrl 已是真实绝对路径；LocalFileBrowser 的 navRequest 按「相对当前根的路径」消费，
            // 这里转成相对段（不在当前根下时退化为原值，落到根目录）。
            localBrowseNavRequest = localSourceFs.relativeFromBase(chapterUrl) ?: chapterUrl
            selectSource(SourceEntry(SOURCE_ID_LOCAL, SourceKind.Local, localName))
        }
        // selectSource 已把 tab 重置为该来源首个可见 tab（文件型即浏览）；同源早退时兜底直切。
        currentTab = MainTab.Browse.ordinal
    }
    // SY <--

    /**
     * Komiho: 由章节 url 反推所属来源 id（「继续阅读」启动模式用）。
     * 用 chapterUrl 前缀判断、而非 manga.source —— 本地 / WebDAV / SMB 三者共用 LocalSource.ID，
     * 只有 url 前缀能区分（与聚合页的分桶逻辑同口径）。
     */
    fun sourceIdForChapterUrl(url: String): String? = when {
        url.startsWith(KomgaSource.BOOK_URL_PREFIX) ||
            url.startsWith(KomgaSource.SERIES_URL_PREFIX) -> {
            // Komga 历史不带 connId：沿用上次来源（它也是 Komga 时），否则用当前激活连接。
            val stored = storagePreferences.browseSourceId.get()
            if (stored.startsWith(SOURCE_ID_KOMGA_PREFIX)) {
                stored
            } else {
                SOURCE_ID_KOMGA_PREFIX + prefs.connection().id
            }
        }
        // 连接匹配交给 store（connId 精确 → 路径/baseUrl 兜底），URL 里的旧 connId 不再直接当 id 用。
        url.startsWith("smb://") ->
            SmbConnectionStore.matchConnection(url)?.let { SOURCE_ID_SMB_PREFIX + it.id }
        url.startsWith("webdav://") ->
            WebDavConnectionStore.match(url)?.let { SOURCE_ID_WEBDAV_PREFIX + it.id }
        url.startsWith("115://") ->
            Cloud115ConnectionStore.match(url)?.let { SOURCE_ID_CLOUD115_PREFIX + it.id }
        // 旧格式 webdav:<URL>（Phase3 遗留）：无法从 url 反查连接，放弃（回落到「最近」页）。
        url.startsWith("webdav:") -> null
        else -> SOURCE_ID_LOCAL
    }

    // Komiho: 「继续阅读」启动模式 —— 冷启动直接打开上次在读的那本书（带上次页码）。
    // startupResumeDone 同样用 rememberSaveable，保证横竖屏 / 从后台返回时不会又跳一次阅读器。
    // 任何一步取不到（无历史 / 来源已删 / 书已被移除）都安静停在「最近」页，不阻断启动。
    var startupResumeDone by rememberSaveable { mutableStateOf(false) }
    // ⚠️ 这里**不能**写成 `LaunchedEffect(startupApplied)`：那是个确定性竞态 ——
    // 上方 effect 把 startupApplied 置 true 时，本协程（第一个实例）已经把 startupResumeDone
    // 置为 true、正挂起在 DB 查询上，于是被「key 变化 → 重启」取消，续读永远做不完；
    // 重启后的新实例又看到 done=true 直接 return ⇒ 每次冷启动都静默回落到「最近」页。
    // 改成 key=Unit（不重启）+ snapshotFlow 等状态置位，语义等价且无竞态。
    LaunchedEffect(Unit) {
        snapshotFlow { startupApplied }.first { it }
        if (startupResumeDone) {
            android.util.Log.i(KOMGA_STARTUP_TAG, "resume skip: done=true")
            return@LaunchedEffect
        }
        val resumeBehavior = StartupPreferences.behavior()
        if (resumeBehavior != StartupPreferences.Behavior.CONTINUE_READING) {
            android.util.Log.i(KOMGA_STARTUP_TAG, "resume skip: behavior=$resumeBehavior")
            return@LaunchedEffect
        }
        startupResumeDone = true
        val repo = Injekt.get<HistoryRepository>()
        // 两个来源分开 runCatching：一个查询失败不会把另一条历史一起废掉（原来合在一个块里）。
        val komgaHistory = runCatching {
            withContext(Dispatchers.IO) { repo.getHistoryBySourceDetailed(KomgaSource.ID).first() }
        }.onFailure {
            android.util.Log.w(KOMGA_STARTUP_TAG, "history(komga) failed: $it")
        }.getOrDefault(emptyList())
        val localHistory = runCatching {
            withContext(Dispatchers.IO) { repo.getHistoryBySourceDetailed(LocalSource.ID).first() }
        }.onFailure {
            android.util.Log.w(KOMGA_STARTUP_TAG, "history(local) failed: $it")
        }.getOrDefault(emptyList())
        val items = komgaHistory + localHistory
        android.util.Log.i(
            KOMGA_STARTUP_TAG,
            "history komga=${komgaHistory.size} local=${localHistory.size}",
        )
        val last = items.maxByOrNull { it.readAt?.time ?: 0L }
        if (last == null) {
            android.util.Log.i(KOMGA_STARTUP_TAG, "bail: 没有任何历史记录")
            return@LaunchedEffect
        }
        android.util.Log.i(
            KOMGA_STARTUP_TAG,
            "last: title='${last.mangaTitle}' chapter='${last.chapterName}' " +
                "url='${last.chapterUrl}' page=${last.lastPageRead} readAt=${last.readAt}",
        )
        val derivedSourceId = sourceIdForChapterUrl(last.chapterUrl)
        val entry = derivedSourceId?.let { id -> sourceEntries.firstOrNull { it.id == id } }
        if (entry == null) {
            android.util.Log.i(
                KOMGA_STARTUP_TAG,
                "bail: 反查不到来源 derived=$derivedSourceId " +
                    "available=${sourceEntries.map { it.id }}",
            )
            return@LaunchedEffect
        }
        android.util.Log.i(
            KOMGA_STARTUP_TAG,
            "opening source=${entry.id} manga=${last.mangaId} chapter=${last.chapterId} " +
                "page=${last.lastPageRead}",
        )
        // Komiho (2026-10-01): 文件型来源顺手把浏览位置定到书所在目录 —— 退出阅读器后
        // 落在书籍目录而不是根/上次目录（与历史 tab「打开文件位置」同一路由）。
        if (entry.kind == SourceKind.Komga) {
            openSourceFromDashboard(entry)
        } else {
            openLocationInApp(last.chapterUrl)
        }
        context.startActivity(
            ReaderActivity.newIntent(context, last.mangaId, last.chapterId, last.lastPageRead.toInt()),
        )
    }

    // SY --> Komiho: 历史/书签「打开文件位置」应用内跳转（按条目所属来源路由）——
    // 实现已上移至 openSourceFromDashboard 之后（启动续读 effect 需要前向复用）。

    // 「来源管理」全屏流程（AddSourceFlow：类型选择 → 各类型表单页）。
    var showAddSource by remember { mutableStateOf(false) }
    // SY <--

    // Refresh counter: bumped by tab re-tap and by Activity onResume (returning
    // from the reader). Passed to tabs to trigger data reload.
    val refreshTick by refreshSignal.collectAsState()
    // Komiho: 书架（系列网格/列表）滚动位置挂在主界面级 —— LibraryTab 会在刷新、切 tab 时
    // 离开组合，状态放 tab 内就跟着丢，返回书架总是回到顶部。
    val libraryShelfListState = rememberLazyListState()
    val libraryShelfGridState = rememberLazyGridState()
    // Komiho: Home tab 的滚动状态同样挂在主界面级，避免切 tab / 重组时丢失。
    val homeListState = rememberLazyListState()
    // Komga 连接状态跟随 onResume 复查（从 KomgaConnectActivity 添加完返回时生效）。
    LaunchedEffect(refreshTick) { komgaConnected = prefs.hasConnection() }
    // M3.12: search collapsed to an icon in the title row; expands the field.
    var searchOpen by remember { mutableStateOf(false) }

    // U3+: shelf display mode lives in the top-level so the TopAppBar toggle
    // can drive every page (KomgaMainScreen's tabs + child activities that
    // also read prefs.libraryDisplayMode).
    var displayMode by remember { mutableStateOf(LibraryDisplayMode.fromPref(prefs.libraryDisplayMode)) }
    // Library shelf sort + read-status filter lifted here so the single
    // toolbar "display options" button can drive them in one composite menu.
    var librarySortMode by remember { mutableStateOf(LibrarySort.fromPref(prefs.librarySort)) }
    var libraryReadFilter by remember { mutableStateOf(ReadFilter.All) }
    var shelfMenuOpen by remember { mutableStateOf(false) }
    // Home tab display options (layout / columns / per-section limit / display mode).
    var homeMenuOpen by remember { mutableStateOf(false) }
    var homeLayout by remember { mutableStateOf(prefs.homeSectionLayout) }
    var homeGridColumns by remember { mutableStateOf(prefs.homeGridColumns) }
    var homeSectionLimit by remember { mutableStateOf(prefs.homeSectionLimit) }
    var homeDisplayMode by remember { mutableStateOf(prefs.homeDisplayMode) }
    // Bumped whenever any home option changes so HomeTab re-reads prefs and refreshes.
    var homeRefresh by remember { mutableStateOf(0) }
    // Library tab also gets per-orientation column counts (read-only from
    // prefs; the old columns slider was folded into the toolbar menu).
    val configuration = LocalConfiguration.current
    val isLandscape = remember(configuration) {
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }
    var portraitColumns by remember { mutableStateOf(prefs.libraryPortraitColumns) }
    var landscapeColumns by remember { mutableStateOf(prefs.libraryLandscapeColumns) }
    val columns = if (isLandscape) landscapeColumns else portraitColumns

    // Library selection — owned at the top level. 切库改由顶栏下方的横向标签条
    // (LibraryTabsRow) 承担：点标签即切换，选择写回 prefs 以记住最后访问的库。
    var libraries by remember { mutableStateOf<List<LibraryDto>>(emptyList()) }
    var selectedLibraryId by remember { mutableStateOf<String?>(null) }

    // Komga 现为可选来源（未添加不显示）：不再强制跳转连接页，未连接时停在本地浏览；
    // 添加完 Komga 连接返回（komgaConnected 翻转）后补拉一次库列表。
    // Komiho: key 里必须带上 refreshTick —— Activity onResume（含从后台切回 app）与
    // tab 重按都会 bump 它。此前只挂 komgaConnected，于是服务端改了库 / 新增了库之后，
    // 回到 app 看到的仍是首次进入时的快照，必须杀进程重进才会更新。
    LaunchedEffect(komgaConnected, refreshTick) {
        if (prefs.hasConnection()) {
            runCatching { client.getLibraries() }
                .onSuccess { libs ->
                    libraries = libs
                    // SY: 默认进「最后一次访问的库」——本会话已选过则保留（含旋转后重跑本
                    // effect 的恢复），否则取偏好里记住的库；记住的库若在服务器上已被删除
                    // 或尚未记忆，才回落第一个库。
                    val remembered = prefs.lastLibraryId.takeIf { id ->
                        id.isNotBlank() && libs.any { lib -> lib.id == id }
                    }
                    selectedLibraryId = selectedLibraryId
                        ?.takeIf { id -> libs.any { lib -> lib.id == id } }
                        ?: remembered
                        ?: libs.firstOrNull()?.id
                }
        }
    }
    // A filter handed in from the Series detail page means "open Library filtered".
    // Driven by filterSignal so both the initial onCreate and subsequent
    // onNewIntent (CLEAR_TOP+SINGLE_TOP reuses this instance) are covered. The
    // actual filter values are already derived reactively from filterSignal above;
    // here we just jump to the Library tab when a filter arrives.
    val filterPair by filterSignal.collectAsState()
    LaunchedEffect(filterPair) {
        if (!filterPair?.first.isNullOrBlank() && !filterPair?.second.isNullOrBlank()) {
            // SY --> Komiho P0: 过滤数据来自 Komga 系列页，先切回 Komga 来源；
            // 否则若当前停在文件型来源，会跳到一个被隐藏的 Library tab。
            // Komga 现为「每连接一条来源」，切到激活连接那一条。
            if (prefs.hasConnection()) {
                selectSource(SourceEntry(SOURCE_ID_KOMGA_PREFIX + prefs.connection().id, SourceKind.Komga, ""))
            }
            // SY <--
            currentTab = MainTab.Library.ordinal
        }
    }
    // Close the search field when switching tabs (it is not shown on Settings).
    LaunchedEffect(currentTab) {
        searchOpen = false
    }

    // 统一返回手势处理：KomgaMainActivity 通常是 task 根 Activity，内部 4 个 tab +
    // 选库/搜索/菜单态都靠本地状态切换（无返回栈），必须拦截返回手势
    // 避免退出程序。但当本实例是被 Series 详情页调起（点 tag/作者 → 过滤库）时，
    // 它不是 task 根——Series 页在它下面，此时绝不能拦截本地 UI 态以外的返回，
    // 只拦截搜索框/菜单等本地 UI 态，其余交还系统 → 返回手势回 Series 页。
    // 选库现为顶栏下方的库标签条（LibraryTabsRow），不再有「选库对话框/抽屉」态，
    // 因此 Library tab 上按返回直接回 Home（与 Lists/Downloads 一致）。
    // 优先级（仅根实例）：搜索框/菜单打开→关闭；非 Home tab→回 Home；
    // Home 根→交还系统默认（退出程序）。
    val isRootActivity = (context as? android.app.Activity)?.isTaskRoot ?: true
    // Library selection now lives in the top-bar dropdown, so the only
    // "back" affordance needed is: close search/menu, or (root only) drop a
    // non-Home tab back to Home. A selected library no longer traps back.
    // SY --> Komiho P0: 返回目标改为「当前来源的第一个可见 tab」。
    // 文件型来源下 Home 是隐藏 tab，硬编码 Home 会让返回键在浏览页失效。
    // 来源管理流程（AddSourceFlow）打开时由它自己的 BackHandler 接管返回键，这里让位。
    val firstTabOrdinal = visibleTabs.first().ordinal
    // SY <--
    val interceptBack = !showAddSource && (searchOpen || shelfMenuOpen ||
        (isRootActivity && currentTab != firstTabOrdinal))
    BackHandler(enabled = interceptBack) {
        when {
            searchOpen -> searchOpen = false
            shelfMenuOpen -> shelfMenuOpen = false
            currentTab != firstTabOrdinal -> currentTab = firstTabOrdinal
        }
    }

    // SY --> Komiho: 历史 tab「清除历史」dialog 开关（按钮挂在 TopAppBar，状态提到本层）。
    var localHistoryClearOpen by remember { mutableStateOf(false) }

    // SY --> Komiho: 导航栏位置（设置 → 外观 可改，默认「自动」）。
    // AUTO = 按屏幕最小宽度自动：≥ 600dp（真平板）用左侧 rail，否则底部栏。
    // 显式选 LEFT / RIGHT 时不受屏宽限制——小屏（手机）也用 rail。这里把 AUTO 解析成
    // 「有效位置」，下游只认 LEFT / RIGHT / BOTTOM 三个值。
    val navBarPosition = prefs.navBarPosition.let {
        if (it == "AUTO" || it.isBlank()) {
            if (LocalConfiguration.current.smallestScreenWidthDp >= 600) "LEFT" else "BOTTOM"
        } else {
            it
        }
    }
    // SY: 来源管理全屏流程（AddSourceFlow 在 Scaffold 内容区内铺满）也显示 rail——
    // 它与各 tab 同窗口渲染，rail 列天然并存；此前显式排除导致来源管理无 rail。
    val useNavRail = navBarPosition != "BOTTOM"
    /** 底部栏与 rail 共用的 tab 点击逻辑：重复点当前 tab = 刷新（选库已改标签条，无需再开抽屉）。 */
    fun onNavTabClick(tab: MainTab) {
        if (currentTab == tab.ordinal) {
            refreshSignal.update { it + 1 }
        } else {
            currentTab = tab.ordinal
        }
    }
    // SY <--


    // SY: 来源管理（AddSourceFlow）是铺满内容区的 overlay，rail 点击若只切 tab，
    // 画面仍被 overlay 盖住而「无反应」。与设置子页 rail 同一套先关后跳：
    // 点 rail 先按 onDismiss 语义关闭来源管理，再执行 tab 跳转。
    fun closeAddSourceFlow() {
        showAddSource = false
        sourceVersion++
        komgaConnected = prefs.hasConnection()
        // 用关闭后的最新来源列表校验（sourceEntries 还是旧快照）。
        if (buildSourceEntries(prefs.connections(), "").none { it.id == currentSourceId }) {
            selectSource(SourceEntry(SOURCE_ID_LOCAL, SourceKind.Local, localName))
        }
    }
    fun onRailTabClick(tab: MainTab) {
        if (showAddSource) closeAddSourceFlow()
        onNavTabClick(tab)
    }

    // SY --> Komiho: 平板导航 rail 与 Scaffold 平级并排，rail 占满整屏高度（顶栏只盖内容区）。
    // 旧做法把 rail 塞在 Scaffold 内容区里，顶栏全宽时最左的标题（☰ + 名称）正好压在
    // rail 那一列上方，看上去像 rail 的标题；改为并排后 rail 上下贯通、标题回到内容区。
    // 注：Scaffold 保持原缩进（只是多包一层 Row），让 diff 最小、风险最低。
    Row(modifier = Modifier.fillMaxSize()) {
        if (useNavRail && navBarPosition == "LEFT") {
            KomgaNavRail(tabs = visibleTabs, selectedOrdinal = currentTab, onTabClick = { onRailTabClick(it) })
        }
    Scaffold(
        modifier = Modifier.weight(1f),
        topBar = {
            // 来源管理流程（AddSourceFlow）为全屏 overlay：打开时隐藏顶栏/底栏，
            // 避免 overlay 只盖住内容区而顶栏来源按钮仍可点。
            if (!showAddSource) {
                val currentTabEnum = MainTab.entries[currentTab]
            TopAppBar(
                title = {
                    when {
                        // Library tab：标题位只当页面名（库名不再占标题位），切库交给
                        // 标题行下方的横向标签条（LibraryTabsRow），手机/平板一致。
                        // 设置页与来源无关，显示页名。
                        currentTabEnum == MainTab.Settings -> Text(MainTab.entries[currentTab].labelText())
                        // 来源切换（含「来源管理」入口）：Komga 首页 = Home tab，
                        // 文件型来源（本地/WebDAV/SMB）首页 = Browse tab（无 Home tab）。
                        // 其余 tab 标题位 = 页名。
                        currentTabEnum == MainTab.Home || currentTabEnum == MainTab.Browse -> SourceSwitchButton(
                            current = currentSourceEntry,
                            entries = sourceEntries,
                            onSelect = ::selectSource,
                            onAddSource = { showAddSource = true },
                        )
                        else -> Text(MainTab.entries[currentTab].labelText())
                    }
                },
                actions = {
                    // Single "display options" button on the Library shelf:
                    // opens one composite menu (display mode · sort · filter),
                    // replacing the old separate filter funnel + display dialog.
                    if (currentTabEnum == MainTab.Library) {
                        Box {
                            IconButton(onClick = { shelfMenuOpen = true }) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = composeStringResource(R.string.cd_display_options),
                                )
                            }
                            ShelfOptionsMenu(
                                expanded = shelfMenuOpen,
                                onDismiss = { shelfMenuOpen = false },
                                displayMode = displayMode,
                                onDisplayModeChange = {
                                    displayMode = it
                                    prefs.libraryDisplayMode = it.prefValue
                                },
                                columns = columns,
                                onColumnChange = { newColumns ->
                                    if (isLandscape) {
                                        landscapeColumns = newColumns
                                        prefs.libraryLandscapeColumns = newColumns
                                    } else {
                                        portraitColumns = newColumns
                                        prefs.libraryPortraitColumns = newColumns
                                    }
                                },
                                sortOptions = LibrarySortBy.entries.map {
                                    SortOptionUi(it.labelText(), it.prefKey, it.defaultDescending)
                                },
                                currentSortKey = librarySortMode.sortBy.prefKey,
                                sortDescending = librarySortMode.descending,
                                onSortChange = { key, desc ->
                                    val by = LibrarySortBy.entries.find { it.prefKey == key } ?: LibrarySortBy.Name
                                    val next = LibrarySort(by, desc)
                                    librarySortMode = next
                                    prefs.librarySort = next.toPref()
                                },
                                readFilter = libraryReadFilter,
                                onReadFilterChange = { libraryReadFilter = it },
                            )
                        }
                    }
                    if (currentTabEnum == MainTab.Home) {
                        Box {
                            IconButton(onClick = { homeMenuOpen = true }) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = composeStringResource(R.string.home_display_options),
                                )
                            }
                            HomeOptionsMenu(
                                expanded = homeMenuOpen,
                                onDismiss = { homeMenuOpen = false },
                                layout = homeLayout,
                                onLayoutChange = {
                                    homeLayout = it
                                    prefs.homeSectionLayout = it
                                    homeRefresh++
                                },
                                columns = homeGridColumns,
                                onColumnsChange = {
                                    homeGridColumns = it
                                    prefs.homeGridColumns = it
                                    homeRefresh++
                                },
                                displayMode = homeDisplayMode,
                                onDisplayModeChange = {
                                    homeDisplayMode = it
                                    prefs.homeDisplayMode = it
                                    homeRefresh++
                                },
                                sectionLimit = homeSectionLimit,
                                onSectionLimitChange = {
                                    homeSectionLimit = it
                                    prefs.homeSectionLimit = it
                                    homeRefresh++
                                },
                            )
                        }
                    }
                    // SY --> Komiho Phase4: 搜索是 Komga 语义，文件型来源（本地/WebDAV/SMB）下不显示。
                    // SY: 聚合页（最近阅读）同样不显示——它是跨来源概览，要搜该进对应来源的库里搜。
                    if (!currentIsFileSource &&
                        currentTabEnum != MainTab.Settings &&
                        currentTabEnum != MainTab.Sources
                    ) {
                        androidx.compose.material3.IconButton(onClick = { searchOpen = !searchOpen }) {
                            Icon(
                                imageVector = if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = if (searchOpen) composeStringResource(R.string.cd_close_search) else composeStringResource(R.string.cd_search),
                            )
                        }
                    }
                    // SY: 来源管理入口——原底部「+ 来源管理」卡改为顶栏图标（仅聚合页出现）。
                    if (currentTabEnum == MainTab.Sources) {
                        androidx.compose.material3.IconButton(onClick = { showAddSource = true }) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = composeStringResource(R.string.source_add),
                            )
                        }
                    }
                    // 本地来源：提供「更改目录」入口（否则选错目录后无法在 Komiho 内改回）。
                    // 仅 Browse tab：历史/书签/设置等 tab 与目录无关，挂上去只会误导。
                    if (currentSourceEntry.kind == SourceKind.Local && currentTabEnum == MainTab.Browse) {
                        androidx.compose.material3.IconButton(onClick = { requestLocalFolder() }) {
                            Icon(
                                imageVector = Icons.Filled.FolderOpen,
                                contentDescription = composeStringResource(R.string.local_change_folder),
                            )
                        }
                    }
                    // 历史 tab（本地/WebDAV/SMB 共用存储与展示）：顶栏删除图标 = 清除历史
                    //（按时间范围批量删除，无文字）。历史 tab 为 fileOnly，Komga 来源下不存在。
                    if (currentTabEnum == MainTab.History) {
                        androidx.compose.material3.IconButton(onClick = { localHistoryClearOpen = true }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = composeStringResource(R.string.local_history_clear),
                            )
                        }
                    }
                    // SY <--
                },
            )
            }
        },
        bottomBar = {
            // Icon-only tabs: a compact bar — the default 80dp NavigationBar
            // leaves large empty areas above/below the icons.
            // SY: height = 图标区高度（不含系统导航栏 inset）；栏总高 = inset + 60dp，
            // 手势导航与三大明珠下图标区都恒定 60dp，不被系统导航栏挤压。
            // SY: 平板且选了左/右 rail 时不再渲染底部栏（导航交给 KomgaNavRail）。
            if (!showAddSource && !useNavRail) {
                NavigationBar(height = 60.dp) {
                    // SY --> Komiho P0: 只渲染当前来源下可见的 tab。
                    visibleTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab.ordinal,
                            onClick = { onNavTabClick(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.labelText()) },
                            label = null,
                        )
                    }
                    // SY <--
                }
            }
        },
    ) { padding ->
        // SY --> Komiho: rail 已提到 Scaffold 外层并排（见上方），此处只剩原来的内容 Column。
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            // SY --> Komiho Phase4: 旧来源切换 chip 已移除——来源切换升级为顶栏标题位的
            // 「来源按钮 + 下拉菜单」（SourceSwitchButton），设置页除外。
            // SY <--
            // Search field expands below the title row when the icon is tapped.
            if (searchOpen) {
                EmbeddedSearch(
                    client,
                    displayMode = displayMode,
                    columns = columns,
                    libraryScope = if (currentTab == MainTab.Library.ordinal) selectedLibraryId else null,
                ) { seriesId ->
                    context.startActivity(Intent(context, KomgaSeriesActivity::class.java).putExtra("seriesId", seriesId))
                }
            }
            Box(Modifier.fillMaxSize()) {
                // SY --> Komiho: 兜底重定向——无 Komga 连接（如进程恢复的陈旧记忆 tab /
                // 极端路径）时，Komga 专属 tab（komgaOnly）一律渲染为本地浏览，
                // 绝不触碰 client；有连接时行为不变。
                val safeTab = MainTab.entries[currentTab]
                    .takeIf { prefs.hasConnection() || !it.komgaOnly }
                    ?: MainTab.Browse
                when (safeTab) {
                    // SY --> Komiho: 来源仪表盘（方案 B 启动首页）。
                    MainTab.Sources -> SourceDashboardPane(
                        entries = dashboardEntries,
                        refreshTick = refreshTick,
                        onOpenSource = ::openSourceFromDashboard,
                        onResumeReading = { entry, mangaId, chapterId, page, chapterUrl ->
                            // Komiho (2026-10-01): 文件型来源先把浏览位置定到书所在目录（退出
                            // 阅读器后落在书籍目录）；Komga 保持切源落内容首页。
                            if (entry.kind == SourceKind.Komga) {
                                openSourceFromDashboard(entry)
                            } else {
                                openLocationInApp(chapterUrl)
                            }
                            context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId, page))
                        },
                        onOpenLocation = { openLocationInApp(it) },
                    )
                    // SY <--
                    MainTab.Home -> HomeTab(
                        client = client,
                        refreshTick = refreshTick,
                        homeRefresh = homeRefresh,
                        listState = homeListState,
                    ) { seriesId ->
                        context.startActivity(Intent(context, KomgaSeriesActivity::class.java).putExtra("seriesId", seriesId))
                    }
                    MainTab.Library -> Column(Modifier.fillMaxSize()) {
                        // 跨库筛选（点 tag/作者/类型进入）时结果不含 library_id，
                        // 此时不显示库标签条，避免「选了库却无效」的误解。
                        if (libraryFilterType.isNullOrBlank()) {
                            LibraryTabsRow(
                                libraries = libraries,
                                selectedLibraryId = selectedLibraryId,
                                onSelect = { id ->
                                    selectedLibraryId = id
                                    // SY: 记住本次选择，下次进入 Library 直接落在这个库。
                                    prefs.lastLibraryId = id
                                },
                            )
                        }
                        LibraryTab(
                            modifier = Modifier.weight(1f),
                            client = client,
                            selectedLibraryId = selectedLibraryId,
                            displayMode = displayMode,
                            columns = columns,
                            refreshTick = refreshTick,
                            sort = librarySortMode,
                            onSortModeChange = { librarySortMode = it },
                            onDataChanged = { refreshSignal.update { it + 1 } },
                            readFilter = libraryReadFilter,
                            onReadFilterChange = { libraryReadFilter = it },
                            filterType = libraryFilterType,
                            filterValue = libraryFilterValue,
                            onFilterClear = {
                                // 根实例（正常库页）：清除筛选、停留库页。
                                // 非根实例（被 Series 详情页调起的过滤层）：✕ 等同关闭该层，回到系列页。
                                val act = context as? android.app.Activity
                                if (act != null && !act.isTaskRoot) {
                                    act.finish()
                                } else {
                                    filterSignal.value = null
                                }
                            },
                            listState = libraryShelfListState,
                            gridState = libraryShelfGridState,
                        ) { seriesId ->
                            context.startActivity(Intent(context, KomgaSeriesActivity::class.java).putExtra("seriesId", seriesId))
                        }
                    }
                    MainTab.Lists -> ListsTab(
                        client,
                        onReadlistClick = { rlId, rlName ->
                            context.startActivity(
                                Intent(context, KomgaReadlistActivity::class.java)
                                    .putExtra("readlistId", rlId)
                                    .putExtra("readlistName", rlName),
                            )
                        },
                        onCollectionClick = { cId, cName ->
                            context.startActivity(
                                Intent(context, KomgaCollectionActivity::class.java)
                                    .putExtra("collectionId", cId)
                                    .putExtra("collectionName", cName),
                            )
                        },
                        // SY: 下载分段的点书回调（原 Downloads tab 的回调，原样搬过来）。
                        onBookClick = { bookId ->
                            runCatching { KomgaReaderLauncher.open(context, client, bookId) }
                                .onFailure {
                                    android.widget.Toast.makeText(
                                        context, context.getString(R.string.open_reader_failed, it.message), android.widget.Toast.LENGTH_LONG,
                                    ).show()
                                }
                        },
                    )
                    // SY --> Komiho Phase4: 浏览 tab 按当前来源分派（本地 / WebDAV；SMB 落地后接入）。
                    MainTab.Browse -> when (currentSourceEntry.kind) {
                        SourceKind.Local -> LocalSourceTab(
                            localDir = localDir,
                            onPickFolder = { requestLocalFolder() },
                            onSelectRoot = { storagePreferences.localBrowseRootPath.set(it) },
                            navRequest = localBrowseNavRequest,
                            onNavConsumed = { localBrowseNavRequest = null },
                        )

                        SourceKind.WebDav -> {
                            // runBlocking 读 DataStore 较重，按（选中来源, 来源版本）记忆，不随滚动重组反复读。
                            val conn = remember(currentSourceId, sourceVersion) {
                                WebDavConnectionStore.all()
                                    .firstOrNull { it.id == currentSourceId.removePrefix(SOURCE_ID_WEBDAV_PREFIX) }
                            }
                            if (conn == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        composeStringResource(R.string.source_webdav_missing),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                WebDavBrowsePane(
                                    conn = conn,
                                    onOpenFile = { fileUrl ->
                                        scope.launch { openWebDavTestFile(context, storagePreferences, conn, fileUrl) }
                                    },
                                    // SY: 历史/书签「打开文件位置」跳转请求（目录 URL）。
                                    navRequest = webdavBrowseNavRequest,
                                    onNavConsumed = { webdavBrowseNavRequest = null },
                                )
                            }
                        }

                        // SY --> Komiho Phase7: SMB 浏览（镜像 WebDAV 分支；路径栈/记忆键由
                        // SmbBrowsePane 内部按 `smb:` 前缀隔离）。
                        SourceKind.Smb -> {
                            val conn = remember(currentSourceId, sourceVersion) {
                                SmbConnectionStore.all()
                                    .firstOrNull { it.id == currentSourceId.removePrefix(SOURCE_ID_SMB_PREFIX) }
                            }
                            if (conn == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        composeStringResource(R.string.source_smb_missing),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                SmbBrowsePane(
                                    conn = conn,
                                    onOpenFile = { relPath ->
                                        scope.launch {
                                            openSmbFile(
                                                context,
                                                conn,
                                                WebDavCredentialCrypto.decryptStored(conn.passEnc),
                                                relPath,
                                            )
                                        }
                                    },
                                    navRequest = smbBrowseNavRequest,
                                    onNavConsumed = { smbBrowseNavRequest = null },
                                )
                            }
                        }
                        // SY <--

                        // Komiho: 115 原生来源浏览（OpenAPI 直连，结构镜像 SMB 分支）。
                        SourceKind.Cloud115 -> {
                            val conn = remember(currentSourceId, sourceVersion) {
                                Cloud115ConnectionStore.all()
                                    .firstOrNull { it.id == currentSourceId.removePrefix(SOURCE_ID_CLOUD115_PREFIX) }
                            }
                            if (conn == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        composeStringResource(R.string.source_cloud115_missing),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                Cloud115BrowsePane(
                                    conn = conn,
                                    onOpenFile = { entry, dirLabel ->
                                        scope.launch { openCloud115File(context, conn, entry, dirLabel) }
                                    },
                                    navRequest = cloud115BrowseNavRequest,
                                    onNavConsumed = { cloud115BrowseNavRequest = null },
                                )
                            }
                        }

                        // Komga 不会出现（Browse 仅文件型来源可见）。
                        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(composeStringResource(R.string.source_unsupported), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // SY --> Komiho: 本地模式历史 / 书签 tab。
                    MainTab.History -> HistoryTabLocal(
                        refreshTick = refreshTick,
                        onOpenLocation = { openLocationInApp(it) },
                        clearOpen = localHistoryClearOpen,
                        onClearOpenChange = { localHistoryClearOpen = it },
                    )
                    MainTab.Bookmarks -> BookmarksTabLocal(
                        refreshTick = refreshTick,
                        onOpenLocation = { openLocationInApp(it) },
                    )
                    // SY <--
                    MainTab.Settings -> SettingsTab(
                        context,
                        onOpenSourceManagement = { showAddSource = true },
                        // SY: 分类子页 Dialog 内复刻 rail 所需的导航状态。
                        visibleTabs = visibleTabs,
                        currentOrdinal = currentTab,
                        useNavRail = useNavRail,
                        navBarPosition = navBarPosition,
                        onNavTabClick = { onNavTabClick(it) },
                        // Komiho: 关于页的检查更新结果回调到本屏统一弹窗。
                        onUpdateAvailable = ::showUpdate,
                    )
                }
                // SY --> Komiho Phase4: 「来源管理」全屏流程（类型选择 / 表单 / 删除确认全在内）。
                // 关闭后重建来源菜单（sourceVersion++）、复查 Komga 连接状态；
                // 当前选中的来源被删等失效场景回落本地。
                if (showAddSource) {
                    AddSourceFlow(
                        prefs = prefs,
                        manageTick = permTick,
                        localDir = localDir,
                        onPickLocalFolder = { pickLocalFolder.launch(null) },
                        onManageAccess = { launchManageAllFilesAccess(context) },
                        onDismiss = {
                            // SY: 关闭逻辑收敛到 closeAddSourceFlow（rail 点击复用同一份）。
                            closeAddSourceFlow()
                        },
                    )
                }
                // SY <--
                // SY --> Komiho: 首次选目录授权提示（未授予 MANAGE_EXTERNAL_STORAGE 时先弹，
                // 用户选「使用 SAF」才继续原 SAF 选目录流程，行为不退化）。
                if (showManageAccessDialog) {
                    AlertDialog(
                        onDismissRequest = { showManageAccessDialog = false },
                        title = { Text(composeStringResource(R.string.perm_dialog_title)) },
                        text = {
                            Text(
                                composeStringResource(R.string.perm_dialog_body),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showManageAccessDialog = false
                                    launchManageAllFilesAccess(context)
                                },
                            ) { Text(composeStringResource(R.string.perm_grant)) }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showManageAccessDialog = false
                                    pickLocalFolder.launch(null)
                                },
                            ) { Text(composeStringResource(R.string.perm_use_saf)) }
                        },
                    )
                }
                // SY <--
            }
        }
    }
        if (useNavRail && navBarPosition == "RIGHT") {
            KomgaNavRail(tabs = visibleTabs, selectedOrdinal = currentTab, onTabClick = { onRailTabClick(it) })
        }
    }

    // 选库已改为顶栏下方的库标签条（见 LibraryTabsRow），
    // 不再使用 AlertDialog，返回键也不再被困在「选库」态。

    // SY --> Komiho: 升级后首次进入自动弹一次更新日志（对齐 Mihon / MihonSY 行为）。
    // Komiho 的启动页是 KomgaLauncherActivity → KomgaMainActivity，走不到 Mihon
    // MainActivity 里那套 didMigration 判断，故在此按 versionCode 自行补上。
    // 全新安装（seen == 0）只记录不弹，避免新用户一进来就被更新日志挡住。
    var showChangelogDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val seen = prefs.lastSeenVersionCode
        if (seen != BuildConfig.VERSION_CODE) {
            prefs.lastSeenVersionCode = BuildConfig.VERSION_CODE
            if (seen != 0) showChangelogDialog = true
        }
    }
    if (showChangelogDialog) {
        WhatsNewDialog(onDismissRequest = { showChangelogDialog = false })
    }
    // SY <--
}

// ---------- Home tab ----------

@Composable
private fun HomeTab(
    client: KomgaApiClient,
    refreshTick: Int,
    homeRefresh: Int,
    // Komiho: 滚动状态由主界面持有，避免切 tab / 重组时丢失。
    listState: LazyListState = rememberLazyListState(),
    onSeriesClick: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { KomgaPreferences(context.applicationContext) }
    // Read display options directly from prefs every recomposition so changes made
    // in the toolbar "显示" menu take effect immediately (no manual refresh needed).
    val homeLayout = prefs.homeSectionLayout
    val homeGridColumns = prefs.homeGridColumns
    val homeSectionLimit = prefs.homeSectionLimit
    val homeDisplayMode = prefs.homeDisplayMode
    val itemLimit = homeSectionLimit

    // Continue reading = Komga's /books/ondeck (book-level, matches web UI).
    var inProgress by remember { mutableStateOf<List<BookDto>>(emptyList()) }
    var recentSeries by remember { mutableStateOf<List<SeriesDto>>(emptyList()) }
    var addedSeries by remember { mutableStateOf<List<SeriesDto>>(emptyList()) }
    var addedBooks by remember { mutableStateOf<List<BookDto>>(emptyList()) }
    var readBooks by remember { mutableStateOf<List<BookDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun loadAll() {
        loading = true
        runCatching {
            // 继续阅读 (Keep Reading, web dashboard): in-progress books sorted by
            // read progress timestamp — NOT /books/ondeck (that is the web's
            // "On Deck / 导航" which the user does not want).
            val p = client.getBooks(
                readStatus = "IN_PROGRESS",
                sort = "readProgress.readDate,desc",
                size = itemLimit,
            ).content
            // 最近更新系列 (Recently Updated Series): official /series/updated.
            val u = client.getUpdatedSeries(size = itemLimit)
            val a = client.getSeries(sort = "createdDate,desc", size = itemLimit).content
            val ab = client.getBooks(sort = "createdDate,desc", size = itemLimit).content
            // 最近阅读书籍 (Recently Read Books): finished books by read date.
            val rb = client.getBooks(
                readStatus = "READ",
                sort = "readProgress.readDate,desc",
                size = itemLimit,
            ).content
            HomeData(p, u, a, ab, rb)
        }.onSuccess {
            inProgress = it.inProgress
            recentSeries = it.recentSeries
            addedSeries = it.addedSeries
            addedBooks = it.addedBooks
            readBooks = it.readBooks
            error = null
        }.onFailure {
            error = context.getString(R.string.load_failed, it.message)
        }
        loading = false
    }

    LaunchedEffect(Unit, refreshTick, homeRefresh) { loadAll() }

    // Komiho: 从系列详情返回时 onResume 会触发 refreshTick++ 重载；若此时把列表换成
    // 进度圈，LazyColumn 会离开组合并回到顶部。仅首次加载（尚无数据）显示进度圈，
    // 后续刷新保留已有内容，滚动位置自然保持。
    val hasData = inProgress.isNotEmpty() || recentSeries.isNotEmpty() || addedSeries.isNotEmpty() ||
        addedBooks.isNotEmpty() || readBooks.isNotEmpty()
    val showFullLoading = loading && !hasData

    // Search is hosted at the screen level (title-row icon), not per tab.
    Box(Modifier.fillMaxSize()) {
        when {
            showFullLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
            }
                error != null && !hasData -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error ?: "", color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { scope.launch { loadAll() } }) { Text(composeStringResource(R.string.retry)) }
                    }
                }
                !hasData -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(composeStringResource(R.string.no_series))
                }
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // M3.18: render sections in the user-configured order,
                    // skipping hidden ones (those not in homeSectionOrder).
                    val order = prefs.homeSectionOrder
                        .split(',')
                        .mapNotNull { name -> runCatching { HomeSection.valueOf(name) }.getOrNull() }
                    val data = HomeData(inProgress, recentSeries, addedSeries, addedBooks, readBooks)

                    // Quick layout toggle removed from body — now lives in the toolbar options menu.
                    order.forEach { section ->
                        when (section) {
                            HomeSection.ContinueReading -> {
                                if (data.inProgress.isNotEmpty()) {
                                    item {
                                        HomeSectionHeader(section.labelText(), onClick = {
                                            context.startActivity(
                                                Intent(context, KomgaSectionListActivity::class.java)
                                                    .putExtra("section", section.name),
                                            )
                                        })
                                    }
                                    item {
                                        // Continue-reading books open the reader directly.
                                        HomeContinueReadingRow(client, data.inProgress, layout = homeLayout, columns = homeGridColumns, mode = homeDisplayMode) { bookId, bookName ->
                                            scope.launch {
                                                runCatching { KomgaReaderLauncher.open(context, client, bookId) }
                                                    .onFailure {
                                                        android.widget.Toast.makeText(
                                                            context, context.getString(R.string.open_reader_failed, it.message), android.widget.Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                            }
                                        }
                                    }
                                }
                            }
                            HomeSection.RecentlyAddedBooks -> {
                                if (data.addedBooks.isNotEmpty()) {
                                    item {
                                        HomeSectionHeader(section.labelText(), onClick = {
                                            context.startActivity(
                                                Intent(context, KomgaSectionListActivity::class.java)
                                                    .putExtra("section", section.name),
                                            )
                                        })
                                    }
                                    item {
                                        HomeBookRow(client, data.addedBooks, layout = homeLayout, columns = homeGridColumns, mode = homeDisplayMode) { bookId, bookName ->
                                            scope.launch {
                                                runCatching { KomgaReaderLauncher.open(context, client, bookId) }
                                                    .onFailure {
                                                        android.widget.Toast.makeText(
                                                            context, context.getString(R.string.open_reader_failed, it.message), android.widget.Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                            }
                                        }
                                    }
                                }
                            }
                            HomeSection.RecentlyAddedSeries -> {
                                if (data.addedSeries.isNotEmpty()) {
                                    item {
                                        HomeSectionHeader(section.labelText(), onClick = {
                                            context.startActivity(
                                                Intent(context, KomgaSectionListActivity::class.java)
                                                    .putExtra("section", section.name),
                                            )
                                        })
                                    }
                                    item {
                                        HomeSeriesRow(client, data.addedSeries, showProgress = false, layout = homeLayout, columns = homeGridColumns, mode = homeDisplayMode) { onSeriesClick(it) }
                                    }
                                }
                            }
                            HomeSection.RecentlyUpdatedSeries -> {
                                if (data.recentSeries.isNotEmpty()) {
                                    item {
                                        HomeSectionHeader(section.labelText(), onClick = {
                                            context.startActivity(
                                                Intent(context, KomgaSectionListActivity::class.java)
                                                    .putExtra("section", section.name),
                                            )
                                        })
                                    }
                                    item {
                                        HomeSeriesRow(client, data.recentSeries, showProgress = false, layout = homeLayout, columns = homeGridColumns, mode = homeDisplayMode) { onSeriesClick(it) }
                                    }
                                }
                            }
                            HomeSection.RecentlyReadBooks -> {
                                if (data.readBooks.isNotEmpty()) {
                                    item {
                                        HomeSectionHeader(section.labelText(), onClick = {
                                            context.startActivity(
                                                Intent(context, KomgaSectionListActivity::class.java)
                                                    .putExtra("section", section.name),
                                            )
                                        })
                                    }
                                    item {
                                        HomeBookRow(client,  data.readBooks, layout = homeLayout, columns = homeGridColumns, mode = homeDisplayMode) { bookId, bookName ->
                                            scope.launch {
                                                runCatching { KomgaReaderLauncher.open(context, client, bookId) }
                                                    .onFailure {
                                                        android.widget.Toast.makeText(
                                                            context, context.getString(R.string.open_reader_failed, it.message), android.widget.Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
}

/** Bundle of the five Home sections loaded in one pass. */
private data class HomeData(
    val inProgress: List<BookDto>,
    val recentSeries: List<SeriesDto>,
    val addedSeries: List<SeriesDto>,
    val addedBooks: List<BookDto>,
    val readBooks: List<BookDto>,
)
/**
 * Home tab sections. Also used by KomgaSectionListActivity ("全部" full lists).
 * The display type tells the list activity whether to show series or books.
 */
enum class HomeSection(@StringRes val labelRes: Int, val isSeries: Boolean) {
    // Continue reading = Komga's /books/ondeck (book-level, same as the web UI),
    // NOT series?read_status=IN_PROGRESS — the two never matched each other.
    ContinueReading(R.string.home_section_continue, false),
    RecentlyAddedBooks(R.string.home_section_added_books, false),
    RecentlyAddedSeries(R.string.home_section_added_series, true),
    RecentlyUpdatedSeries(R.string.home_section_updated_series, true),
    RecentlyReadBooks(R.string.home_section_read_books, false),
    ;

    @Composable
    fun labelText(): String = composeStringResource(labelRes)
}

/** Horizontal scrollable row of book covers (used on the Home tab). */
@Composable
private fun HomeBookRow(
    client: KomgaApiClient,
    books: List<BookDto>,
    layout: String = "CAROUSEL",
    columns: Int = 0,
    mode: String = "COMFORTABLE_GRID",
    onBookClick: (String,  String) -> Unit,
) {
    when (mode) {
        "LIST" -> HomeListColumn {
            books.forEach { b ->
                HomeBookListItem(client, b, onClick = { onBookClick(b.id, KomgaTitles.book(b)) })
            }
        }
        else -> {
            val cardModifier = if (mode == "COMPACT_GRID") Modifier.width(80.dp) else Modifier.width(100.dp)
            if (layout == "GRID") {
                GridWrap(
                    columns = columns,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    minCellWidth = if (mode == "COMPACT_GRID") 80.dp else 100.dp,
                ) { cellModifier ->
                    books.forEach { b ->
                        HomeBookCard(client, b, cellModifier, compact = mode == "COMPACT_GRID", onClick = { onBookClick(b.id, KomgaTitles.book(b)) })
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(books.size) { i ->
                        val b = books[i]
                        HomeBookCard(client, b, cardModifier, compact = mode == "COMPACT_GRID", onClick = { onBookClick(b.id, KomgaTitles.book(b)) })
                    }
                }
            }
        }
    }
}

/**
 * Flexible grid wrapper for Home sections.
 * - [columns] >= 1: fixed number of equal-width columns computed from available width.
 * - [columns] <= 0 (auto): adaptive column count derived from [minCellWidth]
 *   (equivalent to GridCells.Adaptive), so phones land at a sensible ~3-4 columns
 *   instead of collapsing to a single full-width column.
 * No nested scrolling — safe inside a LazyColumn.
 */
@Composable
private fun GridWrap(
    columns: Int,
    modifier: Modifier = Modifier,
    minCellWidth: Dp = 100.dp,
    content: @Composable (cellModifier: Modifier) -> Unit,
) {
    val gap = 12.dp
    BoxWithConstraints(modifier = modifier) {
        val resolvedColumns = if (columns <= 0) {
            max(1, ((maxWidth + gap) / (minCellWidth + gap)).toInt())
        } else {
            columns
        }
        // 用整数像素精确划分，避免浮点 cellWidth 在大列数宽屏下累积误差
        // 导致每行右侧留空。roundToPx/toDp 在部分 Compose 版本不是
        // BoxWithConstraintsScope 的可用扩展，这里改用 Density 比例手工换算
        // （Dp.value / Dp(Float) / LocalDensity.density 均为稳定公开 API）。
        val density = LocalDensity.current.density
        val gapPx = (gap.value * density).roundToInt()
        val cellPx = ((maxWidth.value * density).roundToInt() - gapPx * (resolvedColumns - 1)) / resolvedColumns
        val cellWidth = Dp(cellPx / density)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
            maxItemsInEachRow = resolvedColumns,
        ) {
            content(Modifier.width(cellWidth))
        }
    }
}

@Composable
private fun HomeBookCard(client: KomgaApiClient, b: BookDto, modifier: Modifier = Modifier.width(100.dp), compact: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clickable { onClick() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
        ) {
            KomgaCover(
                client = client,
                url = client.bookThumbnailUrl(b.id),
                modifier = Modifier.fillMaxSize(),
            )
            // Compact grid: overlay 书名 + 章节名 inside the cover.
            if (compact) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                                startY = 0f,
                                endY = 48f,
                            ),
                        )
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                ) {
                    Column {
                        b.seriesTitle?.let {
                            Text(
                                text = it,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = KomgaTitles.book(b),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (!compact) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = KomgaTitles.book(b),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            b.seriesTitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** LIST-mode item: horizontal row with a small thumbnail + title/subtitle. */
@Composable
private fun HomeBookListItem(client: KomgaApiClient, b: BookDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .aspectRatio(3f / 4f),
        ) {
            KomgaCover(
                client = client,
                url = client.bookThumbnailUrl(b.id),
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = KomgaTitles.book(b),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            b.seriesTitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Horizontal row of continue-reading books with a thin progress bar. */
@Composable
private fun HomeContinueReadingRow(
    client: KomgaApiClient,
    books: List<BookDto>,
    layout: String = "CAROUSEL",
    columns: Int = 0,
    mode: String = "COMFORTABLE_GRID",
    onBookClick: (String, String) -> Unit,
) {
    when (mode) {
        "LIST" -> HomeListColumn {
            books.forEach { b ->
                HomeContinueReadingListItem(client, b, onClick = { onBookClick(b.id, KomgaTitles.book(b)) })
            }
        }
        else -> {
            val cardModifier = if (mode == "COMPACT_GRID") Modifier.width(80.dp) else Modifier.width(100.dp)
            if (layout == "GRID") {
                GridWrap(
                    columns = columns,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    minCellWidth = if (mode == "COMPACT_GRID") 80.dp else 100.dp,
                ) { cellModifier ->
                    books.forEach { b ->
                        HomeContinueReadingCard(client, b, cellModifier, compact = mode == "COMPACT_GRID", onClick = { onBookClick(b.id, KomgaTitles.book(b)) })
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(books.size) { i ->
                        val b = books[i]
                        HomeContinueReadingCard(client, b, cardModifier, compact = mode == "COMPACT_GRID", onClick = { onBookClick(b.id, KomgaTitles.book(b)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeContinueReadingCard(client: KomgaApiClient, b: BookDto, modifier: Modifier = Modifier.width(100.dp), compact: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clickable { onClick() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
        ) {
            KomgaCover(
                client = client,
                url = client.bookThumbnailUrl(b.id),
                modifier = Modifier.fillMaxSize(),
            )
            // Compact grid: overlay 书名 + 章节名 inside the cover.
            if (compact) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                                startY = 0f,
                                endY = 48f,
                            ),
                        )
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                ) {
                    Column {
                        b.seriesTitle?.let {
                            Text(
                                text = it,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = KomgaTitles.book(b),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        val rp = b.readProgress
        if (rp != null && b.media.pagesCount > 0) {
            LinearProgressIndicator(
                drawStopIndicator = {},
                progress = { (rp.page.toFloat() / b.media.pagesCount).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 3.dp)
                    .height(3.dp),
            )
        }
        if (!compact) {
            Text(
                text = KomgaTitles.book(b),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            b.seriesTitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** LIST-mode item for continue-reading (thumbnail + title + thin progress). */
@Composable
private fun HomeContinueReadingListItem(client: KomgaApiClient, b: BookDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .aspectRatio(3f / 4f),
        ) {
            KomgaCover(
                client = client,
                url = client.bookThumbnailUrl(b.id),
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            b.seriesTitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = KomgaTitles.book(b),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val rp = b.readProgress
            if (rp != null && b.media.pagesCount > 0) {
                LinearProgressIndicator(
                    drawStopIndicator = {},
                    progress = { (rp.page.toFloat() / b.media.pagesCount).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(3.dp),
                )
            }
        }
    }
}

/** Vertical list container for LIST display mode (safe inside LazyColumn). */
@Composable
private fun HomeListColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        content()
    }
}

@Composable
private fun HomeSectionHeader(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = composeStringResource(R.string.section_all),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(onClick = onClick),
        )
    }
}

/** Horizontal scrollable row of series covers (used on the Home tab). */
@Composable
private fun HomeSeriesRow(
    client: KomgaApiClient,
    series: List<SeriesDto>,
    showProgress: Boolean,
    layout:  String = "CAROUSEL",
    columns: Int = 0,
    mode: String = "COMFORTABLE_GRID",
    onSeriesClick: (String) -> Unit,
) {
    when (mode) {
        "LIST" -> HomeListColumn {
            series.forEach { s ->
                HomeSeriesListItem(client, s, showProgress, onClick = { onSeriesClick(s.id) })
            }
        }
        else -> {
            val cardModifier = if (mode == "COMPACT_GRID") Modifier.width(80.dp) else Modifier.width(100.dp)
            if (layout == "GRID") {
                GridWrap(
                    columns = columns,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    minCellWidth = if (mode == "COMPACT_GRID") 80.dp else 100.dp,
                ) { cellModifier ->
                    series.forEach { s ->
                        HomeSeriesCard(client, s, showProgress, cellModifier, compact = mode == "COMPACT_GRID", onClick = { onSeriesClick(s.id) })
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(series.size) { i ->
                        val s = series[i]
                        HomeSeriesCard(client, s, showProgress, cardModifier, compact = mode == "COMPACT_GRID", onClick = { onSeriesClick(s.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSeriesCard(
    client: KomgaApiClient,
    s: SeriesDto,
    showProgress: Boolean,
    modifier: Modifier = Modifier.width(100.dp),
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clickable { onClick() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
        ) {
            KomgaCover(
                client = client,
                url = client.seriesThumbnailUrl(s.id),
                modifier = Modifier.fillMaxSize(),
            )
            // Compact grid: overlay 书名 inside the cover.
            if (compact) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                                startY = 0f,
                                endY = 48f,
                            ),
                        )
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = KomgaTitles.series(s),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!compact) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = KomgaTitles.series(s),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showProgress && s.booksCount > 0) {
                // Thin progress bar: read / total.
                val fraction = (s.booksReadCount.toFloat() / s.booksCount).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    drawStopIndicator = {},
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
    }
}

/** LIST-mode item for a series (thumbnail + title + progress). */
@Composable
private fun HomeSeriesListItem(
    client: KomgaApiClient,
    s: SeriesDto,
    showProgress: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .aspectRatio(3f / 4f),
        ) {
            KomgaCover(
                client = client,
                url = client.seriesThumbnailUrl(s.id),
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = KomgaTitles.series(s),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showProgress && s.booksCount > 0) {
                val fraction = (s.booksReadCount.toFloat() / s.booksCount).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    drawStopIndicator = {},
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(3.dp),
                )
            }
        }
    }
}

// ---------- Library tab ----------

// ---------- 平板导航 rail ----------

/**
 * 主界面导航 rail（平板：最小宽度 ≥ 600dp 且「导航栏位置」选了左/右侧时使用）。
 *
 * 图标 + 文字标签，条目数随当前来源动态增减（传入的 [tabs] 就是 visibleTabs）。
 * 与底部 NavigationBar 共用同一份 [onTabClick]，点按行为完全一致。
 * 位置：与 Scaffold 平级并排（左/右），占满整屏高度 —— 顶栏只盖内容区，不与 rail 同列。
 * 条目组垂直居中；因贯穿全屏高度，自行用 windowInsetsPadding 避让系统栏。
 */
@Composable
internal fun KomgaNavRail(
    tabs: List<MainTab>,
    selectedOrdinal: Int,
    onTabClick: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 用 Surface + Column，而不是直接 material3.NavigationRail：后者的条目固定从顶部
    // 往下排列（Arrangement.Top），没法让整组居中。这里 spacedBy 的 alignment 参数
    // 指定的就是「整组」的对齐方式，与 MihonSY 的 center-aligned rail 同一做法。
    // 参考 MihonSY：Surface 加 tonalElevation = 3.dp，让 rail 与内容区（同为 surface）
    // 在色调 / 阴影上形成明显区分；图标 28dp、文字 13sp 比默认稍大，更易点按。
    Surface(
        modifier = modifier.fillMaxHeight(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                // rail 现在贯穿全屏高度，需自己避让状态栏/手势条（外层 Scaffold 的内边距
                // 只作用于内容区，管不到这里）。
                .windowInsetsPadding(WindowInsets.systemBars)
                .widthIn(min = 88.dp)
                .selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, alignment = Alignment.CenterVertically),
        ) {
            tabs.forEach { tab ->
                NavigationRailItem(
                    selected = selectedOrdinal == tab.ordinal,
                    onClick = { onTabClick(tab) },
                    icon = {
                        Icon(
                            tab.icon,
                            contentDescription = tab.labelText(),
                            modifier = Modifier.size(28.dp),
                        )
                    },
                    label = {
                        Text(
                            text = tab.labelText(),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

// ---------- Library tabs (方案 D) ----------
// 顶栏只当页面标题（不再把库名塞进标题位 + ▾/☰）；切库改为标题行下方的横向标签条，
// 手机与平板同一形态（不再有 modal 抽屉 / 常驻侧栏）。
// 只做「滑标签条」：左右拖是为看到更多标签，点击才切库；不做「滑内容切库」。

/**
 * 库标签条。单库（或还没拉到库列表）时整体不占位——此时标签条没有意义。
 * 选中的库由 [KomgaPreferences.lastLibraryId] 记住（调用方负责写回）。
 */
@Composable
private fun LibraryTabsRow(
    libraries: List<LibraryDto>,
    selectedLibraryId: String?,
    onSelect: (String) -> Unit,
) {
    if (libraries.size <= 1) return

    val listState = rememberLazyListState()
    // 选中项自动滚进视野：库多时切库、或恢复「最后访问的库」都能看到当前标签。
    LaunchedEffect(selectedLibraryId, libraries.size) {
        val index = libraries.indexOfFirst { it.id == selectedLibraryId }
        if (index >= 0) listState.animateScrollToItem(index)
    }

    Column(Modifier.fillMaxWidth()) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(libraries, key = { it.id }) { lib ->
                val selected = lib.id == selectedLibraryId
                Column(
                    modifier = Modifier
                        .clickable { onSelect(lib.id) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = lib.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    // 下划线指示器：只有选中项显示；未选中用等高 Spacer 占位，保证行高一致。
                    if (selected) {
                        Box(
                            Modifier
                                .width(24.dp)
                                .height(2.dp)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    } else {
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
}

@Composable
private fun LibraryTab(
    modifier: Modifier = Modifier,
    client: KomgaApiClient,
    selectedLibraryId: String?,
    displayMode: LibraryDisplayMode,
    columns: Int,
    refreshTick: Int,
    sort: LibrarySort,
    onSortModeChange: (LibrarySort) -> Unit,
    // 批量操作（标记已读/未读）改的是服务端状态，书架行又显示已读数量，
    // 所以操作成功后必须让宿主重载一次，否则数字不动、看起来像没生效。
    onDataChanged: () -> Unit = {},
    readFilter: ReadFilter,
    onReadFilterChange: (ReadFilter) -> Unit,
    filterType: String? = null,
    filterValue: String? = null,
    onFilterClear: () -> Unit = {},
    // Komiho: 滚动位置由主界面持有 —— 本 tab 会在切 tab / 刷新时离开组合，状态放这里就丢。
    listState: LazyListState = rememberLazyListState(),
    gridState: LazyGridState = rememberLazyGridState(),
    onSeriesClick: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { KomgaPreferences(context.applicationContext) }
    var series by remember { mutableStateOf<List<SeriesDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    // ── Mihon-style series multi-select ──
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showReadlistPicker by remember { mutableStateOf(false) }
    var showCollectionPicker by remember { mutableStateOf(false) }

    // 独立的选择模式状态：长按 item 进入选择时置 true，点取消(X)才置 false。
    // 不再用 selectedIds.isNotEmpty() 推导，否则全选后反选=空集会误退选择栏。
    var selectionMode by remember { mutableStateOf(false) }
    val inSelection = selectionMode
    val selectedSeries = remember(selectedIds,  series) { series.filter { it.id in selectedIds } }

    val setSeriesSelect: (String, Boolean) -> Unit = { id, value ->
        selectedIds = if (value) selectedIds + id else selectedIds - id
    }
    val toggleSeriesSelect: (String) -> Unit = { id -> setSeriesSelect(id, id !in selectedIds) }
    val exitSeriesSelection: () -> Unit = { selectionMode = false; selectedIds = emptySet() }

    // 选择状态下拦截系统返回手势：退出选择而不是退出程序
    BackHandler(inSelection) { exitSeriesSelection() }

    // 切库 / 换 tag-author-genre 筛选 / 换已读筛选后，整批 series 被换掉，旧的选中 id
    // 已经没有对应行。留着不清空会出现「顶栏已选 5 项、实际 0 项可操作」，
    // 点标记已读还会空转后弹成功提示（假成功），所以这里直接退出多选。
    LaunchedEffect(selectedLibraryId, readFilter, filterType, filterValue) {
        if (selectionMode) exitSeriesSelection()
    }

    fun markSeriesBatch(completed: Boolean) {
        // 用与界面一致的交集（series ∩ selectedIds），不用裸 selectedIds：
        // 万一还有残留的旧 id，也不能把列表里看不见的系列改掉。
        val snapshot = selectedSeries.map { it.id }
        if (snapshot.isEmpty()) {
            // 空快照不发任何请求，否则 forEach 空转却弹「已标记已读」= 假成功。
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.selection_stale_hint),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            exitSeriesSelection()
            return
        }
        scope.launch {
            runCatching {
                snapshot.forEach { sid ->
                    if (completed) client.markSeriesRead(sid) else client.markSeriesUnread(sid)
                }
            }.onSuccess {
                android.widget.Toast.makeText(
                    context,
                    context.getString(if (completed) R.string.marked_series_read else R.string.marked_series_unread),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                exitSeriesSelection()
                onDataChanged()
            }.onFailure {
                android.widget.Toast.makeText(context, context.getString(R.string.operation_failed, it.message), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    // sortMode / readFilter (filter) are owned by the top-level toolbar menu
    // (ShelfOptionsMenu); this tab just renders from them.

    suspend fun reload() {
        // A tag/genre/author filter is cross-library: we intentionally omit library_id
        // so Komga searches across ALL libraries (Komga WebUI / Komelia parity). When no
        // filter is active we scope to the selected library as before.
        val isCrossLibraryFilter = !filterType.isNullOrBlank()
        if (selectedLibraryId == null && !isCrossLibraryFilter) {
            // No library chosen yet — the top-bar dropdown is the picker now.
            loading = false
            series = emptyList()
            return
        }
        loading = true
        runCatching {
            // SY: /api/v1/series 是分页接口 —— 以前只请求第 0 页（size = 200），库里的系列
            // 超过 200 部时网格就被截断；而库侧栏/抽屉里的数量用的是 totalElements（真总数），
            // 于是出现「计数 415、实际只有 200」的落差。这里按页拉全，与「加入阅读列表」
            // （SeriesReadlistPickerDialog.createAndAdd）的取全口径一致。
            // 循环条件同时看 totalPages 与 totalElements：服务器若没回 totalPages 也能靠
            // 已取条数收敛；两者都存在时也不会多打一次空请求。
            val all = mutableListOf<SeriesDto>()
            var page = 0
            while (true) {
                val resp = client.getSeries(
                    libraryId = if (isCrossLibraryFilter) null else selectedLibraryId,
                    readStatus = readFilter.komgaValue,
                    tag = if (filterType == "tag") listOf(filterValue ?: "") else null,
                    genre = if (filterType == "genre") listOf(filterValue ?: "") else null,
                    author = if (filterType == "author") listOf(filterValue ?: "") else null,
                    sort = sort.komgaSort,
                    page = page,
                    size = SERIES_PAGE_SIZE,
                )
                all += resp.content
                page++
                if (resp.content.isEmpty() ||
                    (page >= resp.totalPages && all.size >= resp.totalElements)
                ) {
                    break
                }
            }
            all
        }
            .onSuccess { series = it; error = null }
            .onFailure { error = context.getString(R.string.load_series_failed, it.message) }
        loading = false
    }

    LaunchedEffect(selectedLibraryId, readFilter, sort, refreshTick, filterType, filterValue) { reload() }

    // Komiho: 与 HomeTab 同理，从系列详情返回触发的刷新不卸载列表，保住书架滚动位置。
    val showFullLoading = loading && series.isEmpty()

    // Series-level date-read sort uses the Komga series property `readDate` (not the book-level
    // `readProgress.readDate`, which the series endpoint does not recognise and silently ignores).
    val sortedSeries = series

    Column(modifier = modifier.fillMaxSize()) {
        // ── Active tag/genre/author filter chip (from Series detail page tap) ──
        if (!filterType.isNullOrBlank() && !filterValue.isNullOrBlank()) {
            val labelRes = when (filterType) {
                "author" -> R.string.filter_author_active
                "genre" -> R.string.filter_genre_active
                else -> R.string.filter_tag_active
            }
            // author filter value is "name,role"; show only the name in the chip.
            val displayValue = if (filterType == "author") filterValue.substringBefore(",") else filterValue
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = composeStringResource(labelRes, displayValue),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onFilterClear, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = composeStringResource(R.string.clear))
                    }
                }
            }
        }
        // ── Mihon-style selection top bar: 取消 / 已选 N 项 / 全选 ──
        if (inSelection) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = exitSeriesSelection) {
                        Icon(Icons.Filled.Close, contentDescription = composeStringResource(R.string.cancel))
                    }
                    Text(
                        // 用交集大小而不是 selectedIds.size：显示的数字必须等于批量操作
                        // 实际会碰到的条目数，否则会出现「已选 5 项却改不动任何一项」。
                        composeStringResource(R.string.selected_count, selectedSeries.size),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { selectedIds = series.map { it.id }.toSet() }) {
                        Icon(Icons.Filled.SelectAll, contentDescription = composeStringResource(R.string.select_all))
                    }
                    IconButton(onClick = { selectedIds = series.map { it.id }.toSet() - selectedIds }) {
                        Icon(Icons.Outlined.FlipToBack, contentDescription = composeStringResource(R.string.select_inverse))
                    }
                }
            }
        }

        // Search + filter/sort/display live in the toolbar (Tune button →
        // ShelfOptionsMenu); the shelf body just renders the results.
        val shelfModifier = if (inSelection) Modifier.weight(1f) else Modifier.fillMaxSize()
        when {
            showFullLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
            }
            error != null && series.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { scope.launch { reload() } }) { Text(composeStringResource(R.string.retry)) }
                }
            }
            selectedLibraryId == null && filterType.isNullOrBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(composeStringResource(R.string.select_library_hint))
            }
            series.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(composeStringResource(R.string.no_series_in_library))
            }
            else -> if (displayMode == LibraryDisplayMode.List) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    modifier = shelfModifier
                ) {
                    items(sortedSeries, key = { it.id }) { s ->
                        LibrarySeriesListRow(
                            client,
                            s,
                            onClick = { if (inSelection) toggleSeriesSelect(s.id) else onSeriesClick(s.id) },
                            onLongClick = { selectionMode = true; toggleSeriesSelect(s.id) },
                            selected = s.id in selectedIds,
                        )
                    }
                }
            } else {
                // M3.20: the display mode drives BOTH the auto column density
                // (Adaptive min size) AND the grid spacing. This way 紧凑网格 /
                // 松散网格 always has a visible effect — even when the user pins
                // a fixed column count via the slider (columns > 0, where the
                // Adaptive min size is ignored and the two modes would otherwise
                // render identically).
                val isCompact = displayMode == LibraryDisplayMode.CompactGrid
                // 松散网格用 128.dp：手机窄屏（~360dp）至少 2 列；168.dp 在窄屏只够 1 列（"1 行 1 本书"）。
                val adaptiveMin = if (isCompact) 96.dp else 128.dp
                val hSpace = if (isCompact) 4.dp else 8.dp
                val vSpace = if (isCompact) 6.dp else 12.dp
                val cells = if (columns > 0) {
                    GridCells.Fixed(columns)
                } else {
                    GridCells.Adaptive(minSize = adaptiveMin)
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = cells,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(hSpace),
                    verticalArrangement = Arrangement.spacedBy(vSpace),
                    modifier = shelfModifier
                ) {
                    items(sortedSeries, key = { it.id }) { s ->
                        LibrarySeriesCard(
                            client,
                            s,
                            onClick = { if (inSelection) toggleSeriesSelect(s.id) else onSeriesClick(s.id) },
                            onLongClick = { selectionMode = true; toggleSeriesSelect(s.id) },
                            selected = s.id in selectedIds,
                            titleInside = isCompact,
                        )
                    }
                }
            }
        }

        // ── Mihon-style selection bottom bar: 收藏 / 阅读列表 / 已读 / 未读 ──
        if (inSelection) {
            val selectedIdsSnapshot = selectedSeries.map { it.id }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 不再叠 navigationBars padding：本栏在 Scaffold 内容区内，底部已由
                        // 底栏（总高含系统导航栏 inset）顶开；再叠会留出等于导航栏高度的空白带。
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SelectionActionItem(
                        icon = Icons.Outlined.Bookmark,
                        label = composeStringResource(R.string.add_to_collection),
                        onClick = { showCollectionPicker = true },
                    )
                    SelectionActionItem(
                        icon = Icons.Outlined.BookmarkAdd,
                        label = composeStringResource(R.string.add_to_readlist),
                        onClick = { showReadlistPicker = true },
                    )
                    SelectionActionItem(
                        icon = Icons.Outlined.DoneAll,
                        label = composeStringResource(R.string.mark_read),
                        onClick = { markSeriesBatch(true) },
                    )
                    SelectionActionItem(
                        icon = Icons.Outlined.RemoveDone,
                        label = composeStringResource(R.string.mark_unread),
                        onClick = { markSeriesBatch(false) },
                    )
                }
            }
        }
    }

    if (showReadlistPicker) {
        SeriesReadlistPickerDialog(
            client = client,
            seriesIds = selectedSeries.map { it.id },
            onDismiss = { showReadlistPicker = false },
            onAdded = { showReadlistPicker = false; exitSeriesSelection() },
        )
    }
    if (showCollectionPicker) {
        SeriesCollectionPickerDialog(
            client = client,
            seriesIds = selectedSeries.map { it.id },
            onDismiss = { showCollectionPicker = false },
            onAdded = { showCollectionPicker = false; exitSeriesSelection() },
        )
    }
}

/** Sortable fields on the library shelf, aligned with Komga WebUI. */
private enum class LibrarySortBy(
    @StringRes val labelRes: Int,
    val prefKey: String,
    val komgaField: String?,
    val defaultDescending: Boolean,
) {
    Name(R.string.sort_name, "name", "name", false),
    DateAdded(R.string.sort_date_added, "dateAdded", "createdDate", true),
    DateUpdated(R.string.sort_date_updated, "dateUpdated", "lastModifiedDate", true),
    DateRead(R.string.sort_date_read, "lastread", "readDate", true);

    @Composable
    fun labelText(): String = composeStringResource(labelRes)
}

/** Current sort selection: field + direction. */
@Immutable
private data class LibrarySort(
    val sortBy: LibrarySortBy,
    val descending: Boolean,
) {
    val komgaSort: String?
        get() = sortBy.komgaField?.let { "$it,${if (descending) "desc" else "asc"}" }

    fun toPref(): String = "${sortBy.prefKey},${if (descending) "desc" else "asc"}"

    companion object {
        fun fromPref(v: String): LibrarySort {
            val parts = v.split(",")
            val key = parts.getOrNull(0).orEmpty()
            val dir = parts.getOrNull(1).orEmpty()
            val descending = dir.equals("desc", ignoreCase = true)
            // Backward compatibility with old pref values.
            val by = when (key.lowercase()) {
                "title" -> LibrarySortBy.Name
                "lastmodified" -> LibrarySortBy.DateUpdated
                "lastread", "dateread" -> LibrarySortBy.DateRead
                else -> LibrarySortBy.entries.find { it.prefKey == key } ?: LibrarySortBy.Name
            }
            return LibrarySort(by, descending)
        }
    }
}

/** M3.20: library display modes, mirroring Mihon's LibraryDisplayMode. */
enum class LibraryDisplayMode(@StringRes val labelRes: Int, val prefValue: String) {
    CompactGrid(R.string.display_compact_grid, "COMPACT_GRID"),
    ComfortableGrid(R.string.display_comfortable_grid, "COMFORTABLE_GRID"),
    List(R.string.display_list, "LIST");

    @Composable
    fun labelText(): String = composeStringResource(labelRes)

    companion object {
        fun fromPref(v: String): LibraryDisplayMode =
            entries.find { it.prefValue == v } ?: CompactGrid
    }
}

/**
 * M3.20: display settings dialog — display mode chips + columns slider
 * (0 = auto). Portrait/landscape column counts are stored separately,
 * like Mihon's portraitColumns / landscapeColumns.
 * (DisplaySettingsDialog now lives in ShelfComponents.kt and is shared.)
 */

/** One row for shelf list mode — cover thumbnail + title + read state. */
@Composable
fun LibrarySeriesListRow(
    client: KomgaApiClient,
    series: SeriesDto,
    onClick: () -> Unit,
    selected: Boolean = false,
    onLongClick: () -> Unit = {},
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
        border = BorderStroke(2.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KomgaCover(
                client = client,
                url = client.seriesThumbnailUrl(series.id),
                modifier = Modifier.width(48.dp).height(64.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(KomgaTitles.series(series), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                Text(
                    text = composeStringResource(R.string.series_books_summary, series.booksCount, series.booksReadCount, series.booksUnreadCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * M3: two-column library card per the UI spec — cover on top, name and a
 * read-state label (未读 N / 已读 x% / 已读完) below.
 */
/**
 * M3.11: compact shelf card in the style of Mihon's library grid —
 * cover on top, unread count pill on the cover (top-left), title below
 * the cover with up to two lines.
 */
@Composable
fun LibrarySeriesCard(
    client: KomgaApiClient,
    series: SeriesDto,
    onClick: () -> Unit,
    selected: Boolean = false,
    onLongClick: () -> Unit = {},
    titleInside: Boolean = false,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
        border = BorderStroke(2.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f),
            ) {
                KomgaCover(
                    client = client,
                    url = client.seriesThumbnailUrl(series.id),
                    modifier = Modifier.fillMaxSize(),
                )
                // Mihon-style selection check overlay.
                if (selected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                }
                // Unread count pill — mihon-style overlay on the cover.
                if (series.booksUnreadCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                    ) {
                        Text(
                            text = series.booksUnreadCount.toString(),
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                // Compact grid overlays the title on the cover bottom (like
                // Mihon's library grid); comfortable grid shows it below.
                if (titleInside) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                                ),
                            )
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = KomgaTitles.series(series),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (!titleInside) {
                Text(
                    text = KomgaTitles.series(series),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * Mihon-style "add series to readlist" dialog (series-level equivalent of
 * BookShelf's ReadlistPickerDialog). Supports picking an existing readlist
 * or typing a new name to create one.
 */
@Composable
private fun SeriesReadlistPickerDialog(
    client: KomgaApiClient,
    seriesIds: List<String>,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var readlists by remember { mutableStateOf<List<ReadingListDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        runCatching { client.getReadlists() }
            .onSuccess { readlists = it }
            .onFailure { error = it.message }
        loading = false
    }

    val filtered = remember(readlists, query) {
        if (query.isBlank()) readlists
        else readlists.filter { it.name.contains(query, ignoreCase = true) }
    }

    fun addToReadlist(readlistId: String) {
        scope.launch {
            runCatching { client.addSeriesToReadlist(readlistId, seriesIds) }
                .onSuccess {
                    android.widget.Toast.makeText(context, context.getString(R.string.added_to_readlist), android.widget.Toast.LENGTH_SHORT).show()
                    onAdded()
                }
                .onFailure {
                    android.widget.Toast.makeText(context, context.getString(R.string.add_failed, it.message), android.widget.Toast.LENGTH_LONG).show()
                }
        }
    }

    fun createAndAdd() {
        val name = query.trim()
        if (name.isBlank()) return
        scope.launch {
            runCatching {
                // Komga 禁止创建空阅读列表（bookIds 必须 ≥1），故先把所选系列
                // 展开成书，用完整 bookIds 一次性建表（含分页，覆盖大系列）。
                val allBookIds = mutableListOf<String>()
                for (sid in seriesIds) {
                    var page = 0
                    do {
                        val resp = client.getSeriesBooks(sid, page = page, size = 200)
                        allBookIds += resp.content.map { it.id }
                        page++
                    } while (resp.content.isNotEmpty() && page * resp.size < resp.totalElements)
                }
                if (allBookIds.isEmpty()) {
                    throw KomgaException(context.getString(R.string.no_books_to_add))
                }
                client.createReadlist(name, allBookIds)
            }.onSuccess {
                android.widget.Toast.makeText(context, context.getString(R.string.created_and_added), android.widget.Toast.LENGTH_SHORT).show()
                onAdded()
            }.onFailure {
                android.widget.Toast.makeText(context, context.getString(R.string.create_failed, it.message), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(composeStringResource(R.string.add_to_readlist_title)) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(composeStringResource(R.string.search_or_create_readlist)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = ::createAndAdd, enabled = query.isNotBlank()) {
                        Text(composeStringResource(R.string.create))
                    }
                }
                Spacer(Modifier.height(8.dp))
                when {
                    loading -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                        CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    }
                    error != null -> Text(error ?: context.getString(R.string.load_failed_short), color = MaterialTheme.colorScheme.error)
                    filtered.isEmpty() -> Text(
                        if (query.isBlank()) composeStringResource(R.string.no_readlists) else composeStringResource(R.string.no_match_create_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    else -> Column {
                        filtered.forEach { rl ->
                            TextButton(
                                onClick = { addToReadlist(rl.id) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(rl.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(composeStringResource(R.string.cancel)) } },
    )
}

/**
 * Mihon-style "add series to collection" dialog. Supports picking an existing
 * collection or typing a new name to create one (createCollection attaches the
 * selected seriesIds in one call).
 */
@Composable
private fun SeriesCollectionPickerDialog(
    client: KomgaApiClient,
    seriesIds: List<String>,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var collections by remember { mutableStateOf<List<CollectionDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        runCatching { client.getCollections() }
            .onSuccess { collections = it }
            .onFailure { error = it.message }
        loading = false
    }

    val filtered = remember(collections, query) {
        if (query.isBlank()) collections
        else collections.filter { it.name.contains(query, ignoreCase = true) }
    }

    fun addToCollection(collectionId: String) {
        scope.launch {
            runCatching { client.addSeriesToCollection(collectionId, seriesIds) }
                .onSuccess {
                    android.widget.Toast.makeText(context, context.getString(R.string.added_to_collection), android.widget.Toast.LENGTH_SHORT).show()
                    onAdded()
                }
                .onFailure {
                    android.widget.Toast.makeText(context, context.getString(R.string.add_failed, it.message), android.widget.Toast.LENGTH_LONG).show()
                }
        }
    }

    fun createAndAdd() {
        val name = query.trim()
        if (name.isBlank()) return
        scope.launch {
            runCatching { client.createCollection(name, seriesIds) }
                .onSuccess {
                    android.widget.Toast.makeText(context, context.getString(R.string.created_and_added), android.widget.Toast.LENGTH_SHORT).show()
                    onAdded()
                }
                .onFailure {
                    android.widget.Toast.makeText(context, context.getString(R.string.create_failed, it.message), android.widget.Toast.LENGTH_LONG).show()
                }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(composeStringResource(R.string.add_to_collection_title)) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(composeStringResource(R.string.search_or_create_collection)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = ::createAndAdd, enabled = query.isNotBlank()) {
                        Text(composeStringResource(R.string.create))
                    }
                }
                Spacer(Modifier.height(8.dp))
                when {
                    loading -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                        CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    }
                    error != null -> Text(error ?: context.getString(R.string.load_failed_short), color = MaterialTheme.colorScheme.error)
                    filtered.isEmpty() -> Text(
                        if (query.isBlank()) composeStringResource(R.string.no_collections) else composeStringResource(R.string.no_match_create_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    else -> Column {
                        filtered.forEach { c ->
                            TextButton(
                                onClick = { addToCollection(c.id) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(composeStringResource(R.string.cancel)) } },
    )
}

// ---------- Lists tab (readlists + collections) ----------

/** 待删除项的描述，用于确认弹窗。 */
private data class DeleteTarget(
    val kind: String, // "readlist" 或 "collection"
    val id: String,
    val name: String,
)

/** Lists tab: shows both reading lists and collections (收藏). */
@Composable
private fun ListsTab(
    client: KomgaApiClient,
    onReadlistClick: (String, String) -> Unit,
    onCollectionClick: (String, String) -> Unit,
    onBookClick: suspend (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var readlists by remember { mutableStateOf<List<ReadingListDto>>(emptyList()) }
    var collections by remember { mutableStateOf<List<CollectionDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    // 删除确认弹窗状态：待删除项的类型与 id/名称
    var pendingDelete by remember { mutableStateOf<DeleteTarget?>(null) }
    // SY: 三段合一——0 下载 / 1 收藏 / 2 阅读列表（顺序按使用频率）。跨配置变更记住所选段。
    var segment by rememberSaveable { mutableIntStateOf(0) }

    fun load() {
        loading = true
        error = null
        scope.launch {
            runCatching {
                // Komga 的 ReadListDto 只有 bookIds（无 booksCount），本数 = bookIds.size。
                // 列表端点已带 bookIds，只有为空时才逐条拉详情兜底（老版本/精简响应），
                // 避免每个阅读列表都多打一次详情请求。
                readlists = client.getReadlists().map { list ->
                    if (list.bookIds.isNotEmpty()) {
                        list
                    } else {
                        runCatching { client.getReadlist(list.id) }.getOrNull()?.let { detail ->
                            list.copy(bookIds = detail.bookIds)
                        } ?: list
                    }
                }
                // 收藏统计用 seriesIds.size；列表端点已返回，但同样用详情兜底保证准确。
                collections = client.getCollections().map { col ->
                    runCatching { client.getCollection(col.id) }.getOrNull()?.let { detail ->
                        if (detail.seriesIds.isNotEmpty()) col.copy(seriesIds = detail.seriesIds) else col
                    } ?: col
                }
            }.onFailure {
                error = context.getString(R.string.load_failed, it.message)
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize()) {
        // SY: 顶部三分段切换；下载段整体复用 DownloadsTab（自带空态、删除与打开）。
        TabRow(selectedTabIndex = segment) {
            Tab(
                selected = segment == 0,
                onClick = { segment = 0 },
                text = { Text(composeStringResource(R.string.tab_downloads), maxLines = 1) },
            )
            Tab(
                selected = segment == 1,
                onClick = { segment = 1 },
                text = { Text(composeStringResource(R.string.section_collections), maxLines = 1) },
            )
            Tab(
                selected = segment == 2,
                onClick = { segment = 2 },
                text = { Text(composeStringResource(R.string.section_readlists), maxLines = 1) },
            )
        }
        if (segment == 0) {
            DownloadsTab(client = client, onBookClick = onBookClick)
        } else {
            Box(Modifier.fillMaxSize()) {
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    }
                    error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(error ?: "", color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            TextButton(onClick = { load() }) { Text(composeStringResource(R.string.retry)) }
                        }
                    }
                    segment == 1 && collections.isEmpty() ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(composeStringResource(R.string.no_collections))
                        }
                    segment == 2 && readlists.isEmpty() ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(composeStringResource(R.string.no_readlists))
                        }
                    else -> LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        // SY: 分段后由顶部 tab 表明是哪一类，段内不再重复标题。
                        if (segment == 2) {
                            items(readlists) { rl ->
                                var menuOpen by remember { mutableStateOf(false) }
                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { onReadlistClick(rl.id, rl.name) },
                                                onLongClick = { menuOpen = true },
                                            ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val firstBookId = rl.bookIds.firstOrNull()
                                            if (firstBookId != null) {
                                                KomgaCover(
                                                    client = client,
                                                    url = client.bookThumbnailUrl(firstBookId),
                                                    modifier = Modifier.width(42.dp).height(56.dp),
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .width(42.dp)
                                                        .height(56.dp)
                                                        .background(
                                                            MaterialTheme.colorScheme.surfaceContainerHighest,
                                                            RoundedCornerShape(6.dp),
                                                        ),
                                                )
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(rl.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = composeStringResource(R.string.books_count, rl.booksCount),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                text = "›",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(composeStringResource(R.string.delete)) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                menuOpen = false
                                                pendingDelete = DeleteTarget("readlist", rl.id, rl.name)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (segment == 1) {
                            items(collections) { c ->
                                var menuOpen by remember { mutableStateOf(false) }
                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { onCollectionClick(c.id, c.name) },
                                                onLongClick = { menuOpen = true },
                                            ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val firstSeriesId = c.seriesIds.firstOrNull()
                                            if (firstSeriesId != null) {
                                                KomgaCover(
                                                    client = client,
                                                    url = client.seriesThumbnailUrl(firstSeriesId),
                                                    modifier = Modifier.width(42.dp).height(56.dp),
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .width(42.dp)
                                                        .height(56.dp)
                                                        .background(
                                                            MaterialTheme.colorScheme.surfaceContainerHighest,
                                                            RoundedCornerShape(6.dp),
                                                        ),
                                                )
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(c.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = composeStringResource(R.string.series_in_collection, c.seriesIds.size),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                text = "›",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(composeStringResource(R.string.delete)) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                menuOpen = false
                                                pendingDelete = DeleteTarget("collection", c.id, c.name)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    // 删除确认弹窗
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(composeStringResource(R.string.confirm_delete_title)) },
            text = {
                Text(
                    composeStringResource(
                        R.string.confirm_delete_message,
                        if (target.kind == "readlist") {
                            composeStringResource(R.string.section_readlists)
                        } else {
                            composeStringResource(R.string.section_collections)
                        },
                        target.name,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val t = target
                        pendingDelete = null
                        scope.launch {
                            runCatching {
                                if (t.kind == "readlist") client.deleteReadlist(t.id)
                                else client.deleteCollection(t.id)
                            }.onFailure {
                                error = context.getString(R.string.delete_failed, it.message)
                            }
                            load()
                        }
                    },
                ) { Text(composeStringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(composeStringResource(R.string.cancel))
                }
            },
        )
    }
}

// ---------- Search tab ----------

/**
 * M3.9: reusable search box embedded at the top of Home / Library / Lists tabs.
 * Typing a query searches series across all libraries (GET /series?search=);
 * when the query is blank the composable renders nothing (the tab shows its
 * normal content). While a search is active, results replace the tab body.
 *
 * Komiho: auto-search on a short debounce (300 ms) after the user stops
 * typing, so they don't need to tap the search button. The manual button is
 * kept for users who want to trigger the search immediately.
 */
@Composable
private fun EmbeddedSearch(
    client: KomgaApiClient,
    modifier: Modifier = Modifier,
    displayMode: LibraryDisplayMode,
    columns: Int,
    libraryScope: String? = null,
    onSeriesClick: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SeriesDto>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // ── Komelia-style filter panel state (Tags / Authors) ──
    var selTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var selAuthors by remember { mutableStateOf<List<AuthorDto>>(emptyList()) }
    var allTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var allAuthors by remember { mutableStateOf<List<AuthorDto>>(emptyList()) }
    var tagsOpen by remember { mutableStateOf(false) }
    var authorsOpen by remember { mutableStateOf(false) }

    fun authorValue(a: AuthorDto): String = if (a.role.isNullOrBlank()) a.name else "${a.name},${a.role}"

    suspend fun runSearch(q: String) {
        searching = true
        error = null
        runCatching {
            client.getSeries(
                search = q.ifBlank { null },
                tag = selTags.ifEmpty { null },
                author = selAuthors.map { authorValue(it) }.ifEmpty { null },
                size = 100,
            ).content
        }
            .onSuccess { results = it }
            .onFailure { error = context.getString(R.string.search_failed, it.message) }
        searching = false
    }

    val hasFilter = selTags.isNotEmpty() || selAuthors.isNotEmpty()

    // Re-run search when the query or any filter selection changes (debounced 300 ms).
    LaunchedEffect(query, selTags, selAuthors) {
        if (query.isBlank() && !hasFilter) {
            results = emptyList()
            searching = false
            error = null
        } else {
            kotlinx.coroutines.delay(300)
            if (query.isNotBlank() || hasFilter) runSearch(query)
        }
    }

    // Dropdown caches must follow the active library scope: when the user switches
    // between Home (all libraries) and a selected library tab, re-fetch the tag/author
    // lists so they reflect the correct scope.
    LaunchedEffect(libraryScope) {
        allTags = emptyList()
        allAuthors = emptyList()
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(composeStringResource(R.string.search_series_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { scope.launch { if (query.isNotBlank() || hasFilter) runSearch(query) } },
                enabled = (query.isNotBlank() || hasFilter) && !searching,
            ) { Text(composeStringResource(R.string.search_action)) }
        }

        // ── Filter buttons row (Komelia parity): Tags / Genres / Authors ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box {
                FilterChip(
                    selected = tagsOpen,
                    onClick = {
                        tagsOpen = true
                        if (allTags.isEmpty()) {
                            scope.launch { allTags = runCatching { client.getSeriesTags(libraryScope) }.getOrDefault(emptyList()) }
                        }
                    },
                    label = { Text(composeStringResource(R.string.filter_tags) + if (selTags.isNotEmpty()) " (${selTags.size})" else "") },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                )
                DropdownMenu(expanded = tagsOpen, onDismissRequest = { tagsOpen = false }) {
                    if (allTags.isEmpty()) {
                        DropdownMenuItem(text = { Text(composeStringResource(R.string.no_match_results)) }, onClick = { tagsOpen = false })
                    }
                    allTags.forEach { t ->
                        val checked = selTags.contains(t)
                        DropdownMenuItem(
                            text = { Text(t) },
                            trailingIcon = { if (checked) Icon(Icons.Filled.Check, contentDescription = null) },
                            onClick = { selTags = if (checked) selTags - t else selTags + t },
                        )
                    }
                }
            }

            Box {
                FilterChip(
                    selected = authorsOpen,
                    onClick = {
                        authorsOpen = true
                        if (allAuthors.isEmpty()) {
                            scope.launch { allAuthors = runCatching { client.getSeriesAuthors(libraryScope) }.getOrDefault(emptyList()) }
                        }
                    },
                    label = { Text(composeStringResource(R.string.filter_authors) + if (selAuthors.isNotEmpty()) " (${selAuthors.size})" else "") },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                )
                DropdownMenu(expanded = authorsOpen, onDismissRequest = { authorsOpen = false }) {
                    if (allAuthors.isEmpty()) {
                        DropdownMenuItem(text = { Text(composeStringResource(R.string.no_match_results)) }, onClick = { authorsOpen = false })
                    }
                    allAuthors.forEach { a ->
                        val checked = selAuthors.contains(a)
                        DropdownMenuItem(
                            text = { Text(if (a.role.isNullOrBlank()) a.name else "${a.name} (${a.role})") },
                            trailingIcon = { if (checked) Icon(Icons.Filled.Check, contentDescription = null) },
                            onClick = { selAuthors = if (checked) selAuthors - a else selAuthors + a },
                        )
                    }
                }
            }
        }

        // ── Selected filter chips (removable) ──
        if (hasFilter) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                selTags.forEach { t ->
                    FilterChip(
                        selected = true,
                        onClick = { selTags = selTags - t },
                        label = { Text(t) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = composeStringResource(R.string.clear)) },
                    )
                }
                selAuthors.forEach { a ->
                    FilterChip(
                        selected = true,
                        onClick = { selAuthors = selAuthors - a },
                        label = { Text(if (a.role.isNullOrBlank()) a.name else "${a.name} (${a.role})") },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = composeStringResource(R.string.clear)) },
                    )
                }
                TextButton(onClick = {
                    selTags = emptyList(); selAuthors = emptyList()
                }) { Text(composeStringResource(R.string.filter_clear)) }
            }
        }

        when {
            searching -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
            }
            error != null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Text(error ?: "", color = MaterialTheme.colorScheme.error)
            }
            (query.isNotBlank() || hasFilter) && results.isEmpty() -> Box(
                Modifier.fillMaxWidth().height(120.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(composeStringResource(R.string.no_match_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            query.isNotBlank() || hasFilter -> if (displayMode == LibraryDisplayMode.List) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(results, key = { it.id }) { s ->
                        LibrarySeriesListRow(
                            client,
                            s,
                            onClick = { onSeriesClick(s.id) },
                        )
                    }
                }
            } else {
                // 与库 tab 完全一致的显示模式：compact/comfortable 间距 + 自适应或固定列数
                val isCompact = displayMode == LibraryDisplayMode.CompactGrid
                // 松散网格用 128.dp：手机窄屏至少 2 列（168.dp 窄屏只够 1 列）。
                val adaptiveMin = if (isCompact) 96.dp else 128.dp
                val hSpace = if (isCompact) 4.dp else 8.dp
                val vSpace = if (isCompact) 6.dp else 12.dp
                val cells = if (columns > 0) {
                    GridCells.Fixed(columns)
                } else {
                    GridCells.Adaptive(minSize = adaptiveMin)
                }
                LazyVerticalGrid(
                    columns = cells,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(hSpace),
                    verticalArrangement = Arrangement.spacedBy(vSpace),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(results, key = { it.id }) { s ->
                        LibrarySeriesCard(
                            client,
                            s,
                            onClick = { onSeriesClick(s.id) },
                            titleInside = isCompact,
                        )
                    }
                }
            }
        }
    }
}

// ---------- Settings tab ----------

@Composable
private fun SettingsTab(
    context: android.content.Context,
    onOpenSourceManagement: () -> Unit,
    // SY: 分类子页（全屏 Dialog）内复刻 rail 所需的导航状态，与主布局 rail 同源。
    visibleTabs: List<MainTab>,
    currentOrdinal: Int,
    useNavRail: Boolean,
    navBarPosition: String,
    onNavTabClick: (MainTab) -> Unit,
    // Komiho: 关于页「检查更新」发现新版本时回调，弹窗由上层统一呈现。
    onUpdateAvailable: (Release) -> Unit,
) {
    val prefs = remember { KomgaPreferences(context.applicationContext) }
    var showAppearance by remember { mutableStateOf(false) }
    var showHome by remember { mutableStateOf(false) }
    var showHomePage by remember { mutableStateOf(false) }
    var showReaderSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showLocalStorage by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    // SY --> Komiho: 高级子页（阅读器进度气泡缩略图等开关）
    var showAdvanced by remember { mutableStateOf(false) }
    // SY <--

    // SY: 「预览图」设置项改为「清除预览图」整行点击弹确认框（取消上限滑块）。
    // 实时统计 komga_covers 磁盘池占用，作为「已使用：XXMB」小字。
    val previewCacheDir = java.io.File(context.cacheDir, "komga_covers")
    fun previewCacheSizeBytes(): Long {
        if (!previewCacheDir.exists()) return 0L
        return previewCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
    var previewUsedBytes by remember { mutableStateOf(previewCacheSizeBytes()) }
    var showClearPreview by remember { mutableStateOf(false) }

    // SY: 分类子页内的 rail —— 与主布局同款 KomgaNavRail；点击其它 tab 先关掉全部
    // 设置子页（Dialog 层层叠着，只关当前层会被上层挡住），再执行跳转。
    fun closeAllSubPages() {
        showAppearance = false
        showHome = false
        showHomePage = false
        showReaderSettings = false
        showAbout = false
        showLocalStorage = false
        showBackup = false
        // SY --> Komiho
        showAdvanced = false
        // SY <--
        showClearPreview = false
    }
    val settingsRail: (@Composable () -> Unit)? = if (useNavRail) ({
        KomgaNavRail(
            tabs = visibleTabs,
            selectedOrdinal = currentOrdinal,
            onTabClick = { tab ->
                closeAllSubPages()
                onNavTabClick(tab)
            },
        )
    }) else null
    val railOnRight = navBarPosition == "RIGHT"

    // MihonSY 风格：分类行列表，点击进入子页面（不再平铺展开全部选项）。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        TextPreferenceWidget(
            title = composeStringResource(R.string.settings_appearance),
            icon = Icons.Outlined.Palette,
            onPreferenceClick = { showAppearance = true },
        )
        TextPreferenceWidget(
            title = composeStringResource(R.string.settings_home),
            icon = Icons.Filled.Home,
            onPreferenceClick = { showHome = true },
        )
        TextPreferenceWidget(
            title = composeStringResource(R.string.settings_reading),
            icon = Icons.AutoMirrored.Outlined.ChromeReaderMode,
            onPreferenceClick = { showReaderSettings = true },
        )
        TextPreferenceWidget(
            title = composeStringResource(R.string.source_add),
            icon = Icons.Filled.Folder,
            onPreferenceClick = onOpenSourceManagement,
        )
        TextPreferenceWidget(
            title = composeStringResource(R.string.storage_title),
            icon = Icons.Outlined.Storage,
            onPreferenceClick = { showLocalStorage = true },
        )
        // SY --> Komiho：备份与恢复（自写轻量 JSON：来源列表 / 个性化 / 本地历史 / 书签 / 收藏分类）
        TextPreferenceWidget(
            title = stringResource(MR.strings.label_backup),
            icon = Icons.Outlined.Backup,
            onPreferenceClick = { showBackup = true },
        )
        // SY <--
        // SY --> Komiho: 高级子页入口（点击进入子页看具体开关，不再平铺）
        TextPreferenceWidget(
            title = composeStringResource(R.string.settings_advanced),
            icon = Icons.Filled.Tune,
            onPreferenceClick = { showAdvanced = true },
        )
        // SY <--
        TextPreferenceWidget(
            title = composeStringResource(R.string.settings_about),
            icon = Icons.Outlined.Info,
            onPreferenceClick = { showAbout = true },
        )
    }

    if (showAppearance) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showAppearance = false },
            title = composeStringResource(R.string.settings_appearance),
        ) { padding -> KomgaAppearanceSettings(Modifier.padding(padding), context) }
    }
    if (showHome) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showHome = false },
            title = composeStringResource(R.string.settings_home),
        ) { padding ->
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                item {
                    TextPreferenceWidget(
                        title = composeStringResource(R.string.settings_home_page),
                        subtitle = composeStringResource(R.string.settings_home_page_summary),
                        icon = Icons.Filled.Home,
                        onPreferenceClick = { showHomePage = true },
                    )
                }
                // Komiho (2026-11-04): 「显示系列标题 / 书籍标题」开关 —— 放在最末（清除预览图之后）。
                item {
                    TextPreferenceWidget(
                        title = composeStringResource(R.string.settings_preview_images),
                        subtitle = composeStringResource(R.string.storage_cache_usage) + formatCacheSize(previewUsedBytes),
                        icon = Icons.Filled.Delete,
                        onPreferenceClick = { showClearPreview = true },
                    )
                }
                item {
                    val titlePrefs = remember { KomgaPreferences(context.applicationContext) }
                    var showTitles by remember { mutableStateOf(titlePrefs.showTitles) }
                    SwitchPreferenceWidget(
                        // 文案跟随状态：开 = 显示系列/书籍标题，关 = 显示原始文件夹/文件名。
                        title = composeStringResource(
                            if (showTitles) {
                                R.string.settings_show_titles
                            } else {
                                R.string.settings_show_original_names
                            },
                        ),
                        checked = showTitles,
                        onCheckedChanged = { enabled ->
                            showTitles = enabled
                            // 写偏好 + 刷新进程内缓存，回到书架立即生效。
                            KomgaTitles.update(context, enabled)
                        },
                    )
                }
            }
        }
    }
    if (showHomePage) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showHomePage = false },
            title = composeStringResource(R.string.settings_home_page),
        ) { padding -> KomgaHomeSectionsSettings(Modifier.padding(padding), context) }
    }
    if (showAbout) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showAbout = false },
            title = composeStringResource(R.string.about),
        ) { padding -> KomgaAbout(Modifier.padding(padding), context, onUpdateAvailable) }
    }
    if (showLocalStorage) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showLocalStorage = false },
            title = composeStringResource(R.string.storage_title),
        ) { padding -> KomgaLocalStorageSettings(Modifier.padding(padding), context) }
    }
    if (showBackup) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showBackup = false },
            title = stringResource(MR.strings.label_backup),
        ) { padding -> KomgaBackupSettings(Modifier.padding(padding)) }
    }
    // SY --> Komiho: 高级子页。开关用本地镜像状态——直接读 SharedPreferences 不会触发重组，
    // 会出现「点击不动、退出重进才刷新」的问题。
    if (showAdvanced) {
        SettingsCategoryDialog(
            rail = settingsRail,
            railOnRight = railOnRight,
            onDismiss = { showAdvanced = false },
            title = composeStringResource(R.string.settings_advanced),
        ) { padding ->
            val scope = rememberCoroutineScope()
            var bubbleEnabled by remember { mutableStateOf(prefs.readerProgressBubbleEnabled) }
            Column(Modifier.padding(padding).fillMaxSize()) {
                SwitchPreferenceWidget(
                    title = composeStringResource(R.string.reader_progress_bubble),
                    subtitle = null,
                    checked = bubbleEnabled,
                    onCheckedChanged = {
                        bubbleEnabled = it
                        prefs.readerProgressBubbleEnabled = it
                    },
                )
                // SY --> Komiho: WebDAV 封面拉取并发档位（1-8，默认 3，防网盘风控）。
                // 无图标；当前值显示在标题右侧（类开关位置），点击弹窗单选。
                // 注意：本档位**只影响拉取速度**——封面可见性在浏览器选项菜单的「显示封面」开关
                // （与本地/SMB 同语义，见 StoragePreferences.webdavBrowseShowCover）。
                var webdavCoverConcurrency by remember {
                    mutableIntStateOf(WebDavCoverCache.coverConcurrency())
                }
                val webdavCoverPrefs = remember { Injekt.get<PreferenceStore>() }
                var showCoverConcurrencyDialog by remember { mutableStateOf(false) }
                TextPreferenceWidget(
                    title = composeStringResource(R.string.webdav_cover_concurrency),
                    subtitle = composeStringResource(R.string.webdav_cover_concurrency_summary),
                    widget = {
                        Text(
                            text = webdavCoverConcurrency.toString(),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onPreferenceClick = { showCoverConcurrencyDialog = true },
                )
                if (showCoverConcurrencyDialog) {
                    AlertDialog(
                        onDismissRequest = { showCoverConcurrencyDialog = false },
                        title = { Text(composeStringResource(R.string.webdav_cover_concurrency)) },
                        text = {
                            Column {
                                Text(
                                    text = composeStringResource(R.string.webdav_cover_concurrency_summary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                                (1..8).forEach { option ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                webdavCoverConcurrency = option
                                                webdavCoverPrefs
                                                    .getInt(WebDavCoverCache.KEY_COVER_CONCURRENCY, 3)
                                                    .set(option)
                                                showCoverConcurrencyDialog = false
                                            }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = option == webdavCoverConcurrency,
                                            onClick = null,
                                        )
                                        Text(
                                            text = option.toString(),
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.padding(start = 16.dp),
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showCoverConcurrencyDialog = false }) {
                                Text(stringResource(MR.strings.action_cancel))
                            }
                        },
                    )
                }
                // SY <--
                // SY --> Komiho: 导出诊断日志——把落盘的诊断缓冲（含崩溃自动重启前的上一会话）导出为 txt 供分析
                TextPreferenceWidget(
                    title = composeStringResource(R.string.settings_export_diagnostic_logs),
                    onPreferenceClick = {
                        scope.launch(Dispatchers.IO) {
                            val uri = runCatching {
                                // Komiho (2026-10-01): 合并原生日志环 —— 原生日志（Waifu2xNative /
                                // Waifu2xJNI）只进系统 logcat，进程内缓冲读不到它；鸿蒙这类设备装不了
                                // adb，导出文件是唯一能看到批次调度与纯耗时的地方。三方都按 epoch
                                // 毫秒排序合并，所以「Gray mask → 原生调度 → pure=」能对齐。
                                val logs = DiagnosticLogBuffer.getLogsMerged(
                                    eu.kanade.tachiyomi.util.waifu2x.Waifu2x.nativeLogs(),
                                )
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                                    .format(java.util.Date())
                                val file = context.createFileInCacheDir("komiho_debug_$stamp.txt")
                                val header = buildString {
                                    append("Komiho diagnostic log\n")
                                    append("Exported at: ${java.util.Date()}\n")
                                    append("App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE}, ${BuildConfig.VERSION_CODE})\n")
                                    append("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
                                    append("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n")
                                    // Komiho (2026-10-04): 导出瞬间的内存状态。判断「是否被系统内存回收」
                                    // 先看这里的 total（机型物理内存）；死亡瞬间的 pss/rss 见日志里的
                                    // ProcessExit 行。
                                    val memInfo = ActivityManager.MemoryInfo()
                                    (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                                        ?.getMemoryInfo(memInfo)
                                    append(
                                        "Memory: total=${memInfo.totalMem / 1048576}MB, " +
                                            "avail=${memInfo.availMem / 1048576}MB, " +
                                            "lowMemory=${memInfo.lowMemory}, " +
                                            "threshold=${memInfo.threshold / 1048576}MB\n",
                                    )
                                    // Komiho (2026-11-06): 落盘缓冲是 8MB 环形，会跨多次会话累积。
                                    // 这里直接标出时间跨度与体积 —— 否则要确认「这段日志从哪天开始」
                                    // 得翻到第一行看时间戳（30 天没写满时，开头可能是几周前的）。
                                    val lineCount = logs.lineSequence().count()
                                    val firstTs = logs.lineSequence().firstOrNull()?.take(23)
                                    val lastTs = logs.lineSequence().lastOrNull()?.take(23)
                                    val spanMs = runCatching {
                                        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                                        (parser.parse(lastTs!!).time - parser.parse(firstTs!!).time)
                                    }.getOrDefault(-1L)
                                    val spanText = when {
                                        spanMs < 0 -> null
                                        spanMs < 60_000 -> "${spanMs / 1000}s"
                                        spanMs < 3_600_000 -> "${spanMs / 60_000}min"
                                        spanMs < 86_400_000 ->
                                            "${spanMs / 3_600_000}h${(spanMs % 3_600_000) / 60_000}min"
                                        else -> "${spanMs / 86_400_000}d${(spanMs % 86_400_000) / 3_600_000}h"
                                    }
                                    append(
                                        "Log span: ${firstTs ?: "?"} ~ ${lastTs ?: "?"}" +
                                            (if (spanText != null) " ($spanText)" else "") +
                                            ", ~${logs.length / 1024}KB, $lineCount lines\n\n",
                                    )
                                }
                                file.writeText(header + logs)
                                file.getUriCompat(context)
                            }.onFailure { e ->
                                android.util.Log.e("DiagnosticLog", "导出诊断日志失败", e)
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        context.applicationContext,
                                        context.getString(R.string.settings_export_diagnostic_logs_failed),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                                return@launch
                            }.getOrThrow()
                            withContext(Dispatchers.Main) {
                                context.startActivity(uri.toShareIntent(context, "text/plain"))
                            }
                        }
                    },
                )
                // Komiho (2026-11-06): 与导出一组 —— 落盘缓冲是 8MB 环形、跨会话累积。
                // 排查完清一次，下次导出的就只剩本次会话，不用人工从旧 dump 里挑。
                TextPreferenceWidget(
                    title = composeStringResource(R.string.settings_clear_diagnostic_logs),
                    subtitle = composeStringResource(R.string.settings_clear_diagnostic_logs_summary),
                    onPreferenceClick = {
                        eu.kanade.tachiyomi.diagnostic.DiagnosticLogBuffer.clear()
                        Toast.makeText(
                            context.applicationContext,
                            context.getString(R.string.settings_clear_diagnostic_logs_done),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
                // SY <--
            }
        }
    }
    // SY <--
    // SY: 「清除预览图」确认对话框（komga_covers 磁盘池）。架构与存储设置的远程/封面缓存一致。
    if (showClearPreview) {
        AlertDialog(
            onDismissRequest = { showClearPreview = false },
            title = { Text(composeStringResource(R.string.settings_preview_images)) },
            text = { Text(composeStringResource(R.string.storage_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearPreview = false
                    runCatching {
                        coil3.ImageLoader(context.applicationContext).diskCache?.clear()
                        previewCacheDir.deleteRecursively()
                    }
                    previewUsedBytes = 0L
                    Toast.makeText(
                        context.applicationContext,
                        context.getString(R.string.settings_cover_cache_cleared),
                        Toast.LENGTH_SHORT,
                    ).show()
                }) { Text(composeStringResource(R.string.storage_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearPreview = false }) {
                    Text(composeStringResource(R.string.storage_cancel))
                }
            },
        )
    }
    if (showReaderSettings) {
        Dialog(
            onDismissRequest = { showReaderSettings = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            // SY: 阅读设置子页同样复刻 rail（与 SettingsCategoryDialog 同口径）。
            CompositionLocalProvider(LocalBackPress provides { showReaderSettings = false }) {
                Surface(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) {
                        if (settingsRail != null && !railOnRight) settingsRail()
                        Box(Modifier.weight(1f)) {
                            Navigator(SettingsReaderScreen)
                        }
                        if (settingsRail != null && railOnRight) settingsRail()
                    }
                }
            }
        }
    }
}

/** 通用分类子页面容器：全屏对话框 + 顶栏返回键（MihonSY 子页面风格）。
 *  SY: 分类子页是独立 Dialog 窗口，会盖住主窗口的 rail——在此窗口内复刻同一份 rail
 *  （位置/选中态与主布局一致），子页内点 rail 其它 tab 先关子页再跳转，导航不中断。 */
@Composable
private fun SettingsCategoryDialog(
    onDismiss: () -> Unit,
    title: String,
    rail: (@Composable () -> Unit)? = null,
    railOnRight: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                if (rail != null && !railOnRight) rail()
                Scaffold(
                    modifier = Modifier.weight(1f),
                    topBar = {
                        TopAppBar(
                            title = { Text(title) },
                            navigationIcon = {
                                IconButton(onClick = onDismiss) {
                                    Icon(Icons.Filled.ArrowBack, contentDescription = null)
                                }
                            },
                        )
                    },
                    content = content,
                )
                if (rail != null && railOnRight) rail()
            }
        }
    }
}

/** 跳转到「所有文件访问权限」设置页。
 *  关键修复：用 BuildConfig.APPLICATION_ID 拼 package Uri，避免 context.packageName 在某些 Context 包装下为空
 *  导致 dat=package: 为空、系统找不到对应 Activity 而抛 ActivityNotFoundException 崩溃（一加/Android16 实测）。
 *  若设备（部分 OEM）无该 Action 的 Activity，则兜底跳应用详情页；整体 try/catch 防崩。 */
internal fun launchManageAllFilesAccess(context: android.content.Context) {
    val pkg = BuildConfig.APPLICATION_ID
    // 不能用 resolveActivity 预判：API 30+ 包可见性过滤查不到系统设置组件，会误判走兜底页。
    // startActivity 隐式跳转不受该过滤限制，直接按优先级逐个尝试即可。
    val intents = listOf(
        // 直达本应用的「所有文件访问」开关页
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:$pkg")
        },
        // 部分 ROM 无上一 Action，退到所有应用的授权列表页
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        // 最后兜底：应用详情页
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$pkg")
        },
    )
    for (intent in intents) {
        try {
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
}

// SY --> Komiho：备份与恢复子页。导出/导入/密码对话框的逻辑都在
// SettingsKomihoBackupScreen.getPreferences() 里，这里只按 Komga 设置子页的风格渲染
// —— 注意备份入口必须挂在本文件的设置页，Mihon 遗留的 SettingsMainScreen 在 Komiho 中不可达。
@Composable
private fun KomgaBackupSettings(modifier: Modifier = Modifier) {
    // 用通用 PreferenceScreen 渲染：支持分组头 + Text/EditText/Switch 等全部偏好类型。
    // 之前只手写渲染 TextPreference，导致同步开关、同步连接的输入框全部不显示。
    PreferenceScreen(
        items = SettingsKomihoBackupScreen.getPreferences(),
        modifier = modifier.fillMaxSize(),
    )
}

// SY <--

/** 存储设置：所有文件访问权限（MANAGE_EXTERNAL_STORAGE）授权入口。
 *  仅此页是 Komga 用户可达的授权入口（Mihon 的"数据存储"页在 Komga 模式下不暴露）。
 *  Phase4-② 的「上限滑条 200MB~4GB」已撤掉，改为「缓存上限（MB）」自定义输入 + 启动时总量兜底
 *  （见 CacheAutoTrim / CacheLimits）：滑条只能按 200MB 档位走，且只在写入时按目录生效，
 *  用户要的「总量超了就清最旧的」它给不了。 */
@Composable
private fun KomgaLocalStorageSettings(modifier: Modifier, context: android.content.Context) {
    val webdavCacheDir = remember { File(context.cacheDir, "webdav_fallback") }
    // Komiho: 115 整本回退缓存（rar/7z、非 Range 回退），统计与清除与 webdav_fallback 同口径。
    val cloud115CacheDir = remember { File(context.cacheDir, "cloud115_fallback") }
    // SY --> Komiho Phase5/Phase7: 页级缓存目录（WebDAV/SMB 共用 remote_pages）并入
    // usage 统计与清除。旧 webdav_pages 目录已废弃移除。
    val remotePageCacheDir = remember { File(context.cacheDir, "remote_pages") }
    // SY --> Komiho: 远程/本地 PDF 整本缓存（PdfPageLoader 的 pdf_* / pdf_local_*），
    // 此前统计与清除都漏了这个目录，导致远程缓存占用显示远小于实际。
    val remotePdfCacheDir = remember { File(context.cacheDir, "remote_pdf") }
    // SY <--
    // SY <--
    // SY: 本地/SMB/WebDAV 三套封面缓存（filesDir 各自隔离，可直接删目录重建）。
    // 注：Komga 封面缓存是 Coil 磁盘池（cacheDir/komga_covers），**独立存在**——由 Komga
    // 自己的「书库 → 预览图」上限设置管理，不与这三套合并统计/清除。
    val coverCacheDirs = remember {
        listOf(
            File(context.filesDir, eu.kanade.tachiyomi.data.coil.LocalCoverFetcher.DIR),
            File(context.filesDir, SmbCoverCache.DIR),
            File(context.filesDir, WebDavCoverCache.DIR),
            File(context.filesDir, Cloud115CoverCache.DIR),
        )
    }
    var coverUsageBytes by remember { mutableStateOf(0L) }
    var usageBytes by remember { mutableStateOf(0L) }
    var usageTick by remember { mutableStateOf(0) }
    var showRemoteConfirm by remember { mutableStateOf(false) }
    var showCoverConfirm by remember { mutableStateOf(false) }
    // Komiho (2026-11-04): 缓存自定义上限（MB，0 = 不限制）。启动时由 CacheAutoTrim 兜底清理。
    val komgaPrefs = remember { KomgaPreferences(context.applicationContext) }
    var cacheLimitMb by remember { mutableStateOf(komgaPrefs.cacheLimitMb) }
    var showCacheLimitDialog by remember { mutableStateOf(false) }
    var cacheLimitInput by remember { mutableStateOf("") }
    // Komiho: 远程大文件整本缓存确认阈值（MB，0 = 不询问；WebDAV / 115 用，SMB 不涉及）。
    var remoteConfirmMb by remember { mutableStateOf(komgaPrefs.remoteFallbackConfirmMb) }
    var showRemoteConfirmDialog by remember { mutableStateOf(false) }
    var remoteConfirmInput by remember { mutableStateOf("") }
    LaunchedEffect(usageTick) {
        usageBytes = withContext(Dispatchers.IO) {
            val fallbackBytes = webdavCacheDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("webdav_") && !it.name.endsWith(".part") }
                ?.sumOf { it.length() }
                ?: 0L
            // Komiho: 115 整本回退缓存（cloud115_*.cbz 等）
            val cloud115Bytes = cloud115CacheDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") }
                ?.sumOf { it.length() }
                ?: 0L
            // SY --> Komiho Phase5/Phase7: 页缓存（每书一目录）计入占用
            val pageBytes = remotePageCacheDir.listFiles()?.toList().orEmpty()
                .filter { it.isDirectory }
                .flatMap { it.listFiles()?.toList() ?: emptyList() }
                .sumOf { it.length() }
            // SY <-- // SY --> Komiho: PDF 整本缓存计入占用（.part 为下载中临时文件，不计）
            val pdfBytes = remotePdfCacheDir.listFiles()?.toList().orEmpty()
                .filter { it.isFile && !it.name.endsWith(".part") }
                .sumOf { it.length() }
            // SY <--
            // SY: 封面缓存三套目录（本地/SMB/WebDAV，各含子目录）总占用。
            coverUsageBytes = coverCacheDirs.sumOf { dir -> dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            fallbackBytes + cloud115Bytes + pageBytes + pdfBytes
        }
    }
    val scope = rememberCoroutineScope()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        TextPreferenceWidget(
            title = composeStringResource(R.string.storage_all_files_access),
            onPreferenceClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    launchManageAllFilesAccess(context)
                }
            },
        )

        // SY --> Komiho Phase4-②: 远程缓存（WebDAV/SMB 页缓存 + rar/7z 整本回退）清除入口。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showRemoteConfirm = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    composeStringResource(R.string.storage_webdav_cache),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    composeStringResource(R.string.storage_cache_usage) + formatCacheSize(usageBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // SY <--
        // Komiho (2026-11-04): 缓存自定义上限 —— 启动时总量超限就按最旧优先清理。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    cacheLimitInput = cacheLimitMb.toString()
                    showCacheLimitDialog = true
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    composeStringResource(R.string.storage_cache_limit_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    if (cacheLimitMb <= 0) {
                        composeStringResource(R.string.storage_cache_limit_unlimited)
                    } else {
                        "$cacheLimitMb MB · " + composeStringResource(R.string.storage_cache_limit_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Komiho: 远程大文件整本缓存确认阈值（WebDAV / 115 的 rar、7z 等必须整本下载的格式）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    remoteConfirmInput = remoteConfirmMb.toString()
                    showRemoteConfirmDialog = true
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    composeStringResource(R.string.storage_remote_confirm_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    if (remoteConfirmMb <= 0) {
                        composeStringResource(R.string.storage_cache_limit_unlimited)
                    } else {
                        "$remoteConfirmMb MB · " + composeStringResource(R.string.storage_remote_confirm_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // SY: 封面缓存（本地 / SMB / WebDAV 三套 filesDir 缓存）清除入口。
        // Komga 的 Coil 磁盘池不在此列——它独立存在，归「书库 → 预览图」管理。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showCoverConfirm = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    composeStringResource(R.string.storage_cover_cache),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    composeStringResource(R.string.storage_cache_usage) + formatCacheSize(coverUsageBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // SY -->
    }
    if (showRemoteConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoteConfirm = false },
            title = { Text(composeStringResource(R.string.storage_webdav_cache)) },
            text = { Text(composeStringResource(R.string.storage_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showRemoteConfirm = false
                    scope.launch {
                        val freed = withContext(Dispatchers.IO) {
                            val fallbackTotal = webdavCacheDir.listFiles()?.sumOf { it.length() } ?: 0L
                            webdavCacheDir.listFiles()?.forEach { it.delete() }
                            // SY --> Komiho Phase5/Phase7: 清除范围含页缓存目录
                            val pageTotal = remotePageCacheDir.let { dir ->
                                val bytes = dir.listFiles()?.sumOf { it.length() } ?: 0L
                                dir.deleteRecursively()
                                bytes
                            }
                            // SY <--
                            // SY --> Komiho: 清除范围含 PDF 整本缓存
                            val pdfTotal = remotePdfCacheDir.let { dir ->
                                val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                                dir.deleteRecursively()
                                bytes
                            }
                            // SY <--
                            // Komiho: 清除范围含 115 整本回退缓存
                            val cloud115Total = cloud115CacheDir.let { dir ->
                                val bytes = dir.listFiles()?.sumOf { it.length() } ?: 0L
                                dir.listFiles()?.forEach { it.delete() }
                                bytes
                            }
                            fallbackTotal + cloud115Total + pageTotal + pdfTotal
                        }
                        usageTick++
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.storage_cache_cleared, formatCacheSize(freed)),
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }) { Text(composeStringResource(R.string.storage_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoteConfirm = false }) { Text(composeStringResource(R.string.storage_cancel)) }
            },
        )
    }
    if (showRemoteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRemoteConfirmDialog = false },
            title = { Text(composeStringResource(R.string.storage_remote_confirm_title)) },
            text = {
                Column {
                    Text(
                        composeStringResource(R.string.storage_remote_confirm_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = remoteConfirmInput,
                        onValueChange = { input -> remoteConfirmInput = input.filter { it.isDigit() }.take(7) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("MB") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = remoteConfirmInput.toIntOrNull()?.coerceIn(0, 102_400) ?: 0
                    komgaPrefs.remoteFallbackConfirmMb = value
                    remoteConfirmMb = value
                    // 立刻生效（gate 是进程内单例，不必重启）。
                    RemoteFallbackGate.thresholdBytes = value.toLong() * 1024L * 1024L
                    showRemoteConfirmDialog = false
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.storage_cache_limit_saved, value),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }) { Text(composeStringResource(R.string.storage_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoteConfirmDialog = false }) {
                    Text(composeStringResource(R.string.storage_cancel))
                }
            },
        )
    }
    if (showCacheLimitDialog) {
        AlertDialog(
            onDismissRequest = { showCacheLimitDialog = false },
            title = { Text(composeStringResource(R.string.storage_cache_limit_title)) },
            text = {
                Column {
                    Text(
                        composeStringResource(R.string.storage_cache_limit_desc),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = cacheLimitInput,
                        onValueChange = { input -> cacheLimitInput = input.filter { it.isDigit() }.take(7) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(composeStringResource(R.string.storage_cache_limit_input)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // 空输入 / 0 都等于「不限制」；上限 1TB，防止误填成天文数字。
                    val value = cacheLimitInput.toIntOrNull()?.coerceIn(0, 1_048_576) ?: 0
                    komgaPrefs.cacheLimitMb = value
                    cacheLimitMb = value
                    showCacheLimitDialog = false
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.storage_cache_limit_saved, value),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }) { Text(composeStringResource(R.string.storage_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showCacheLimitDialog = false }) {
                    Text(composeStringResource(R.string.storage_cancel))
                }
            },
        )
    }
    if (showCoverConfirm) {
        AlertDialog(
            onDismissRequest = { showCoverConfirm = false },
            title = { Text(composeStringResource(R.string.storage_cover_cache)) },
            text = { Text(composeStringResource(R.string.storage_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showCoverConfirm = false
                    scope.launch {
                        val freed = withContext(Dispatchers.IO) {
                            // 只清本地/SMB/WebDAV 三套 filesDir 缓存；Komga 的 Coil 磁盘池
                            // （komga_covers）不动，归 Komga「书库 → 预览图」独立管理。
                            // 顺带清 Coil 内存缓存，让界面上已解码的缩略图立即重新拉取。
                            runCatching {
                                coil3.SingletonImageLoader.get(context.applicationContext).memoryCache?.clear()
                            }
                            coverCacheDirs.sumOf { dir ->
                                val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                                dir.deleteRecursively()
                                dir.mkdirs()
                                bytes
                            }
                        }
                        usageTick++
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.storage_cache_cleared, formatCacheSize(freed)),
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }) { Text(composeStringResource(R.string.storage_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showCoverConfirm = false }) { Text(composeStringResource(R.string.storage_cancel)) }
            },
        )
    }
}

/** 缓存大小人类可读格式（GB 两位小数 / MB 一位小数）。 */
private fun formatCacheSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format("%.2f GB", bytes / 1073741824.0)
    bytes >= 1L shl 20 -> String.format("%.1f MB", bytes / 1048576.0)
    bytes >= 1L shl 10 -> String.format("%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun KomgaAppearanceSettings(modifier: Modifier, context: android.content.Context) {
    val prefs = remember { KomgaPreferences(context.applicationContext) }
    val activity = context as? android.app.Activity
    val themeModeEnum = runCatching { ThemeMode.valueOf(prefs.themeMode) }
        .getOrDefault(ThemeMode.SYSTEM)
    val appThemeEnum = runCatching { AppTheme.valueOf(prefs.appTheme) }
        .getOrDefault(AppTheme.DEFAULT)
    // U4: selected skin is held in state so the checkmark appears instantly on
    // click (the widget's internal `ActivityCompat.recreate` is a no-op inside a
    // Dialog, so we drive the actual theme apply via `activity?.recreate()`).
    var appThemeSel by remember { mutableStateOf(appThemeEnum) }
    var amoledSel by remember { mutableStateOf(prefs.themeDarkAmoled) }
    var showAppLanguage by remember { mutableStateOf(false) }
    // SY --> Komiho: 平板导航栏位置（底部/左侧/右侧）选择对话框开关。
    var showNavBarPos by remember { mutableStateOf(false) }
    // SY <--

    // SY --> Komiho: E-Ink 模式。应用级设置，不在阅读器设置里。
    // 皮肤那部分在开启时一次性切到 AppTheme.EINK_PURE（见下方 item）。
    val uiPrefs = remember { Injekt.get<UiPreferences>() }
    var einkModeSel by remember { mutableStateOf(uiPrefs.einkMode.get()) }
    var einkDisableAnimSel by remember { mutableStateOf(uiPrefs.einkDisableAnimation.get()) }
    var einkGrayRenderSel by remember { mutableStateOf(uiPrefs.einkRenderGrayscale.get()) }
    var einkKeepColorSel by remember { mutableStateOf(uiPrefs.einkKeepColorPages.get()) }
    var einkLevelsSel by remember { mutableStateOf(uiPrefs.einkGrayLevelsOrDefault()) }
    var showEinkLevels by remember { mutableStateOf(false) }

    val currentLangLabel = when (prefs.appLanguage) {
        "zh-CN" -> composeStringResource(R.string.lang_zh_cn)
        "zh-TW" -> composeStringResource(R.string.lang_zh_tw)
        "en" -> composeStringResource(R.string.lang_en)
        else -> composeStringResource(R.string.lang_default)
    }

    LazyColumn(modifier.fillMaxSize()) {
        item { PreferenceGroupHeader(composeStringResource(R.string.settings_group_theme)) }
        item {
            AppThemeModePreferenceWidget(
                value = themeModeEnum,
                onItemClick = {
                    prefs.themeMode = it.name
                    activity?.recreate()
                },
                // Komiho: E-Ink 模式下只留浅色（反射式屏在环境光下白底最清楚），
                // 深色与「跟随系统」置灰不可点。
                allowedModes = if (einkModeSel) setOf(ThemeMode.LIGHT) else null,
            )
        }
        item {
            AppThemePreferenceWidget(
                value = appThemeSel,
                amoled = amoledSel,
                onItemClick = {
                    prefs.appTheme = it.name
                    appThemeSel = it
                    activity?.recreate()
                },
                // Komiho: E-Ink 模式下只显示 e-ink 皮肤，其余主题在墨水屏上
                // 都带连续灰或彩色，量化后不可读。
                allowedThemes = if (einkModeSel) listOf(AppTheme.EINK_PURE) else null,
            )
        }
        // SY --> Komiho: E-Ink 模式下隐藏 AMOLED 项。反射式墨水屏没有 OLED 的省电优势，
        // AMOLED 纯黑反而更像"脏灰"；这里只是在 UI 上藏起来，**不写它的值**，所以关掉
        // 模式后用户原来的设置原样还在。
        if (!einkModeSel) {
            item {
                TextPreferenceWidget(
                    title = composeStringResource(R.string.settings_amoled),
                    widget = {
                        Switch(
                            checked = amoledSel,
                            onCheckedChange = {
                                amoledSel = it
                                prefs.themeDarkAmoled = it
                                activity?.recreate()
                            },
                        )
                    },
                )
            }
        }
        // SY <--
        // SY --> Komiho: E-Ink 模式。放在主题分组末尾。
        item {
            SwitchPreferenceWidget(
                title = composeStringResource(R.string.settings_eink_mode),
                subtitle = composeStringResource(R.string.settings_eink_mode_summary),
                checked = einkModeSel,
                onCheckedChanged = { enabled ->
                    einkModeSel = enabled
                    uiPrefs.einkMode.set(enabled)
                    // Komiho: 已在 e-ink 皮肤上就不再改写（模式只是「顺便切皮肤」，
                    // 不覆盖用户的显式选择）。
                    if (enabled && appThemeSel != AppTheme.EINK_PURE) {
                        prefs.appTheme = AppTheme.EINK_PURE.name
                        appThemeSel = AppTheme.EINK_PURE
                    }
                    // Komiho: 明暗模式同样由 EinkReaderDefaults 收敛（E-Ink 生效即浅色、
                    // 关闭时还原），下面那句 sync() 会处理，这里不重复写值。
                    // Komiho (2026-10-04): 阅读器的白底 / 无翻页动画由 E-Ink 开关负责调好
                    // （用户原值已备份，关闭 E-Ink 时还原）。必须在 recreate 之前落库，
                    // 否则重组后设置项读到的还是旧值，会出现「显示开着、实际不生效」的错位。
                    EinkReaderDefaults.sync()
                    // Komiho (2026-10-14): 关闭时上面那句 sync() 会把皮肤还原成开启前的那套
                    // （没有快照的存量用户回落默认皮肤）。这里同步勾选状态 —— 皮肤列表读的是
                    // 局部 appThemeSel，recreate 只让新皮肤生效、不会自己修正这个状态。
                    if (!enabled) {
                        appThemeSel = runCatching { AppTheme.valueOf(prefs.appTheme) }
                            .getOrDefault(AppTheme.DEFAULT)
                    }
                    // AMOLED 项在开启时隐藏（见上），关掉模式后用户的原值还在。
                    activity?.recreate()
                },
            )
        }
        if (einkModeSel) {
            item {
                SwitchPreferenceWidget(
                    title = composeStringResource(R.string.settings_eink_disable_animation),
                    subtitle = composeStringResource(R.string.settings_eink_disable_animation_summary),
                    checked = einkDisableAnimSel,
                    onCheckedChanged = {
                        einkDisableAnimSel = it
                        uiPrefs.einkDisableAnimation.set(it)
                        // Komiho (2026-10-04): 子项一变，阅读器那几项「翻页动画」的收敛/还原
                        // 口径也跟着变（见 EinkReaderDefaults）。
                        EinkReaderDefaults.sync()
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = composeStringResource(R.string.settings_eink_render_grayscale),
                    subtitle = composeStringResource(R.string.settings_eink_render_grayscale_summary),
                    checked = einkGrayRenderSel,
                    onCheckedChanged = {
                        einkGrayRenderSel = it
                        uiPrefs.einkRenderGrayscale.set(it)
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = composeStringResource(R.string.settings_eink_keep_color_pages),
                    subtitle = composeStringResource(R.string.settings_eink_keep_color_pages_summary),
                    checked = einkKeepColorSel,
                    onCheckedChanged = {
                        einkKeepColorSel = it
                        uiPrefs.einkKeepColorPages.set(it)
                    },
                )
            }
            item {
                TextPreferenceWidget(
                    title = composeStringResource(R.string.settings_eink_gray_levels),
                    subtitle = "$einkLevelsSel",
                    onPreferenceClick = { showEinkLevels = true },
                )
            }
        }
        // SY <--
        item { PreferenceGroupHeader(composeStringResource(R.string.settings_group_display)) }
        item {
            TextPreferenceWidget(
                title = composeStringResource(R.string.settings_app_language),
                subtitle = currentLangLabel,
                onPreferenceClick = { showAppLanguage = true },
            )
        }
        // SY --> Komiho: 导航栏位置（自动 / 底部 / 左侧 / 右侧）。
        item {
            TextPreferenceWidget(
                title = composeStringResource(R.string.settings_nav_bar_position),
                subtitle = when (prefs.navBarPosition) {
                    "BOTTOM" -> composeStringResource(R.string.nav_pos_bottom)
                    "LEFT" -> composeStringResource(R.string.nav_pos_left)
                    "RIGHT" -> composeStringResource(R.string.nav_pos_right)
                    // AUTO（及历史空值）显示为「自动」。
                    else -> composeStringResource(R.string.nav_pos_auto)
                },
                onPreferenceClick = { showNavBarPos = true },
            )
        }
        // SY <--
    }

    if (showAppLanguage) {
        val langOptions = listOf(
            "" to composeStringResource(R.string.lang_default),
            "zh-CN" to composeStringResource(R.string.lang_zh_cn),
            "zh-TW" to composeStringResource(R.string.lang_zh_tw),
            "en" to composeStringResource(R.string.lang_en),
        )
        AlertDialog(
            onDismissRequest = { showAppLanguage = false },
            title = { Text(composeStringResource(R.string.settings_app_language)) },
            text = {
                Column {
                    langOptions.forEach { (tag, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    prefs.appLanguage = tag
                                    // Komiho: 无条件对齐平台 per-app locale（不再只在「值变了」时才调）。
                                    // 偏好与平台值可能早已分叉（旧版本写入的偏好、或从没点过语言项），
                                    // 这时就算点的是当前项，也要把平台值补上——否则阅读器
                                    // （AppCompatActivity）会一直回退系统语言。
                                    context.applyAppLanguageToPlatform()
                                    showAppLanguage = false
                                    activity?.recreate()
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, modifier = Modifier.weight(1f))
                            if (prefs.appLanguage == tag) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }

    // SY --> Komiho: 导航栏位置选择（自动 / 底部 / 左侧 / 右侧）。改完 recreate 一次让主界面
    // 立即切换（与主题切换同款做法，低频操作可接受）。
    if (showNavBarPos) {
        val navPosOptions = listOf(
            "AUTO" to composeStringResource(R.string.nav_pos_auto),
            "BOTTOM" to composeStringResource(R.string.nav_pos_bottom),
            "LEFT" to composeStringResource(R.string.nav_pos_left),
            "RIGHT" to composeStringResource(R.string.nav_pos_right),
        )
        AlertDialog(
            onDismissRequest = { showNavBarPos = false },
            title = { Text(composeStringResource(R.string.settings_nav_bar_position)) },
            text = {
                Column {
                    navPosOptions.forEach { (value, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (prefs.navBarPosition != value) {
                                        prefs.navBarPosition = value
                                        activity?.recreate()
                                    }
                                    showNavBarPos = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, modifier = Modifier.weight(1f))
                            if (prefs.navBarPosition == value) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
    // SY <--

    // SY --> Komiho: 灰阶级数。16 是主流墨水屏的真实级数 —— KCC 的 Palette16 步长就是 17
    // （0x00,0x11,…,0xFF），KoReader 移植文档亦实测「小于 0x11 的值都显示为纯黑」。
    if (showEinkLevels) {
        AlertDialog(
            onDismissRequest = { showEinkLevels = false },
            title = { Text(composeStringResource(R.string.settings_eink_gray_levels)) },
            text = {
                Column {
                    UiPreferences.EINK_GRAY_LEVELS.forEach { level ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    einkLevelsSel = level
                                    uiPrefs.einkGrayLevels.set(level)
                                    showEinkLevels = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("$level", modifier = Modifier.weight(1f))
                            if (einkLevelsSel == level) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
    // SY <--

}

private const val HOME_SECTION_DIVIDER = "__HOME_SECTION_DIVIDER__"

/**
 * 书库 → 主页 → 区块调整。
 * 单列表：活动区块在上方，隐藏分界线以下为已隐藏（划线置灰）。
 * 拖拽跨过分界线即切换显示/隐藏；活动区内、隐藏区内可各自排序。
 */
@Composable
private fun KomgaHomeSectionsSettings(modifier: Modifier, context: android.content.Context) {
    val prefs = remember { KomgaPreferences(context.applicationContext) }

    // 全序列表（String）：活动区 + 分隔线 + 隐藏区。分隔线位置即活动区/隐藏区分界。
    // orderedAll 是唯一真相来源，初始化一次；拖拽只改它，再回写 prefs。
    val orderedAll = remember {
        val vis = prefs.homeSectionOrder.split(',')
            .mapNotNull { name -> runCatching { HomeSection.valueOf(name) }.getOrNull()?.name }
        val hid = HomeSection.entries.filter { it.name !in vis }.map { it.name }
        (vis + listOf(HOME_SECTION_DIVIDER) + hid).toMutableStateList()
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromKey = from.key.toString()
        val toKey = to.key.toString()
        if (fromKey == HOME_SECTION_DIVIDER) return@rememberReorderableLazyListState
        val fromIndex = orderedAll.indexOf(fromKey)
        var toIndex = orderedAll.indexOf(toKey)
        if (fromIndex == -1 || toIndex == -1) return@rememberReorderableLazyListState
        // 落点在分隔线本身：拖到分界线视作进入隐藏区开头。
        if (toKey == HOME_SECTION_DIVIDER) toIndex += 1
        val moved = orderedAll.removeAt(fromIndex)
        val insertAt = if (toIndex > fromIndex) toIndex - 1 else toIndex
        orderedAll.add(insertAt, moved)
        // 分隔线之前的项视作活动区，持久化为 homeSectionOrder。
        val dividerIdx = orderedAll.indexOf(HOME_SECTION_DIVIDER)
        val active = orderedAll.subList(0, dividerIdx).filter { it != HOME_SECTION_DIVIDER }
        prefs.homeSectionOrder = active.joinToString(",")
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = lazyListState,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            // 顶标题：标准设置页标题字号（titleMedium），与顶部标题同一格，左缩 16dp。
            Text(
                text = composeStringResource(R.string.settings_block_adjust),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
        items(orderedAll, key = { it }) { key ->
            if (key == HOME_SECTION_DIVIDER) {
                // 分隔线本身也用 ReorderableItem 包裹，保证拖拽落点连续；
                // 无拖拽手柄，仅作视觉分界与“隐藏区”标识。左缩比标题再 2 格（48dp）。
                ReorderableItem(reorderableState, key) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 48.dp)) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Text(
                            text = composeStringResource(R.string.settings_hidden),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            } else {
                val section = HomeSection.valueOf(key)
                val isHidden = orderedAll.indexOf(key) > orderedAll.indexOf(HOME_SECTION_DIVIDER)
                ReorderableItem(reorderableState, key) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = section.labelText(),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            textDecoration = null,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Outlined.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.draggableHandle(),
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun HomeLayoutChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clickable { onClick() },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/**
 * Home tab display options menu (toolbar). Controls layout (CAROUSEL/GRID),
 * the number of items per row in GRID mode, and the per-section item cap.
 */
@Composable
private fun HomeOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    layout: String,
    onLayoutChange: (String) -> Unit,
    displayMode: String,
    onDisplayModeChange: (String) -> Unit,
    columns: Int,
    onColumnsChange: (Int) -> Unit,
    sectionLimit: Int,
    onSectionLimitChange: (Int) -> Unit,
) {
    if (!expanded) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(composeStringResource(R.string.home_display_options)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = composeStringResource(R.string.display_mode),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LibraryDisplayMode.entries.forEach { m ->
                        HomeLayoutChip(
                            label = composeStringResource(m.labelRes),
                            selected = displayMode == m.prefValue,
                            onClick = { onDisplayModeChange(m.prefValue) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = composeStringResource(R.string.home_layout),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HomeLayoutChip(
                        label = composeStringResource(R.string.home_layout_carousel),
                        selected = layout == "CAROUSEL",
                        onClick = { onLayoutChange("CAROUSEL") },
                    )
                    HomeLayoutChip(
                        label = composeStringResource(R.string.home_layout_grid),
                        selected = layout == "GRID",
                        onClick = { onLayoutChange("GRID") },
                    )
                }
                Spacer(Modifier.height(12.dp))
                SliderItem(
                    value = columns,
                    valueRange = 0..10,
                    label = composeStringResource(R.string.home_columns),
                    valueString = if (columns > 0) columns.toString() else composeStringResource(R.string.home_columns_auto),
                    onChange = onColumnsChange,
                )
                SliderItem(
                    value = sectionLimit,
                    valueRange = 1..50,
                    label = composeStringResource(R.string.home_section_limit_title),
                    valueString = sectionLimit.toString(),
                    onChange = onSectionLimitChange,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(composeStringResource(R.string.done)) }
        },
    )
}

/** 从服务器地址里取 host 作为连接默认名（与 KomgaConnectActivity 同逻辑）。 */
private fun hostOf(url: String): String {
    return runCatching {
        val u = java.net.URI(url)
        u.host.takeIf { it.isNotBlank() } ?: url
    }.getOrDefault(url)
}

/**
 * Komiho: 「问题建议反馈」的两个渠道（关于页点进去后二选一）。
 *
 * - GitHub：新建 issue 页，`?template=` 自动选中 `.github/ISSUE_TEMPLATE/report_issue.yml`
 *   并套用模板里声明的 `labels: [bug]`；适合能登录 GitHub、希望跟踪进度的用户。
 * - 腾讯问卷：免登录收集表，字段与 GitHub 模板一致（见 `docs/bug-report-survey.md`），
 *   适合不方便注册 GitHub 的用户。
 */
private const val KOMIHA_FEEDBACK_GITHUB_URL =
    "https://github.com/ruzhe85/Komiho/issues/new?template=report_issue.yml"

private const val KOMIHA_FEEDBACK_SURVEY_URL = "https://wj.qq.com/s2/28205488/fiyd/"

@Composable
private fun KomgaAbout(
    modifier: Modifier,
    context: android.content.Context,
    onUpdateAvailable: (Release) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var showChangelog by remember { mutableStateOf(false) }
    // Komiho: 问题建议反馈的渠道选择弹窗（GitHub / 腾讯问卷）。
    var showFeedbackDialog by remember { mutableStateOf(false) }

    // SY --> Komiho: 用真实 APP 启动图标。不能用 painterResource(R.mipmap.ic_launcher)——
    // API 26+ 会解析到 mipmap-anydpi-v26 的自适应图标 XML（AdaptiveIconDrawable），
    // Compose painterResource 只支持 VectorDrawable/位图，直接抛 IllegalArgumentException
    // （与 OnboardingActivity 同口径，那里已踩过 3483ad2）。改为运行时取 PackageManager
    // 的启动图标，非位图离屏绘制成 Bitmap 再显示，任何 ROM 都稳。
    val appIcon = remember {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        if (drawable is android.graphics.drawable.BitmapDrawable) {
            drawable.bitmap
        } else {
            val size = maxOf(drawable.intrinsicWidth, drawable.intrinsicHeight).takeIf { it > 0 } ?: 192
            val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(android.graphics.Canvas(bmp))
            bmp
        }
    }
    // SY <--

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // Komiho: 左右各缩进两格（16→32dp）——原先 16dp 时列表行与分割线两端顶死，
            // 与上方居中的品牌区不成比例（用户反馈「左右顶格」）。
            .padding(horizontal = 32.dp, vertical = 16.dp),
    ) {
        // ── 品牌区：应用图标 + 名称 + 版本 + 一句描述（居中）──
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                bitmap = appIcon.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(text = "Komiho", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = composeStringResource(
                    R.string.about_version,
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = composeStringResource(R.string.about_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(20.dp))

        // ── 操作项：与设置页其它条目同构的列表行（不再是整宽按钮）──
        // Komiho: 去掉条目间的分割线——只有三项，且线会横贯内容两端显得顶格（用户要求）。
        AboutActionRow(
            title = composeStringResource(R.string.about_changelog),
            onClick = { showChangelog = true },
        )
        AboutActionRow(
            title = composeStringResource(R.string.about_check_update),
            enabled = !checking,
            onClick = {
                checking = true
                scope.launch {
                    // Komiho: 检查结果一律走应用内弹窗/Toast，不再只发通知。
                    try {
                        when (val result = AppUpdateChecker().checkForUpdate(context, forceCheck = true)) {
                            is GetApplicationRelease.Result.NewUpdate -> onUpdateAvailable(result.release)
                            is GetApplicationRelease.Result.NoNewUpdate -> {
                                Toast.makeText(context, context.getString(R.string.about_up_to_date), Toast.LENGTH_SHORT).show()
                            }
                            is GetApplicationRelease.Result.OsTooOld -> {
                                Toast.makeText(context, context.getString(R.string.about_os_too_old), Toast.LENGTH_SHORT).show()
                            }
                        }
                    } catch (e: Exception) {
                        Toast.makeText(
                            context,
                            e.message ?: context.getString(R.string.update_check_failed),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } finally {
                        checking = false
                    }
                }
            },
            trailing = {
                if (checking) {
                    if (EinkMotion.isAnimationOff) {
                        CircularProgressIndicator(
                            progress = { 0.25f },
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            },
        )
        // Komiho: 问题建议反馈 —— 点开后二选一（GitHub issue 模板 / 腾讯问卷·免登录），
        // 两个渠道的字段一致，地址见 [KOMIHA_FEEDBACK_GITHUB_URL] / [KOMIHA_FEEDBACK_SURVEY_URL]。
        AboutActionRow(
            title = composeStringResource(R.string.about_feedback),
            onClick = { showFeedbackDialog = true },
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            },
        )
        AboutActionRow(
            title = composeStringResource(R.string.about_source_code),
            onClick = { context.openInBrowser("https://github.com/ruzhe85/Komiho") },
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            },
        )

        Spacer(Modifier.height(24.dp))
        Text(
            text = composeStringResource(R.string.about_copyright_body),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (showChangelog) {
        WhatsNewDialog(onDismissRequest = { showChangelog = false })
    }

    // Komiho: 反馈渠道二选一。样式对齐设置页其它「列表选择」弹窗（无按钮：点条目即选，点外部取消）。
    if (showFeedbackDialog) {
        val channels = listOf(
            Triple(R.string.feedback_github, R.string.feedback_github_summary, KOMIHA_FEEDBACK_GITHUB_URL),
            Triple(R.string.feedback_tencent, R.string.feedback_tencent_summary, KOMIHA_FEEDBACK_SURVEY_URL),
        )
        AlertDialog(
            onDismissRequest = { showFeedbackDialog = false },
            title = { Text(composeStringResource(R.string.feedback_dialog_title)) },
            text = {
                Column {
                    channels.forEach { (titleRes, summaryRes, url) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showFeedbackDialog = false
                                    context.openInBrowser(url)
                                }
                                .padding(vertical = 12.dp),
                        ) {
                            Text(
                                text = composeStringResource(titleRes),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = composeStringResource(summaryRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
}

/**
 * 「关于」页的一行操作项：标题在左，尾部指示（箭头 / 图标 / 进度圈）在右。
 * 与设置页其它列表条目视觉同构，替代此前的整宽 OutlinedButton。
 * 未提供 [trailing] 时默认给一个右箭头。
 */
@Composable
private fun AboutActionRow(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * 有可用更新时的应用内弹窗。
 *
 * Komiho (2026-09-19)：原先 AppUpdateChecker 只通过 AppUpdateNotifier 发系统通知，
 * 而 Komiho 从未申请 POST_NOTIFICATIONS ⇒ Android 13+ 上通知被无声丢弃，用户点了
 * 「检查更新」什么反馈都没有。这里改为应用内弹窗，完全不依赖通知权限。
 */
@Composable
private fun UpdateAvailableDialog(
    version: String,
    notes: String,
    releaseLink: String,
    downloadLink: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val changelog = remember(notes) {
        notes.replace("""---(\R|.)*Checksums(\R|.)*""".toRegex(), "")
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            NewUpdateScreen(
                versionName = version,
                changelogInfo = changelog,
                onOpenInBrowser = { context.openInBrowser(releaseLink) },
                onRejectUpdate = onDismiss,
                onAcceptUpdate = {
                    // Komiho: 直接用浏览器拉 APK 直链——AppUpdateDownloadJob 的进度与
                    // 安装提示全走通知，在没有通知权限的机器上等于不可见。
                    context.openInBrowser(downloadLink)
                    onDismiss()
                },
            )
        }
    }
}

// ---------- Local source tab (P0) ----------

/**
 * 全局来源切换按钮（顶栏标题位）：`图标 来源名 ▾`，下拉菜单列出全部来源条目
 * （类型图标 + 名称 + 类型副标题；当前项图标主色 + 名称加重，无尾部标记），
 * 底部「来源管理」打开全屏管理流程（[AddSourceFlow]，见 AddSourceFlow.kt）。
 * 排序与可见性由 [buildSourceEntries] 决定（未添加的来源不显示）。
 */
@Composable
private fun SourceSwitchButton(
    current: SourceEntry,
    entries: List<SourceEntry>,
    onSelect: (SourceEntry) -> Unit,
    onAddSource: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(MaterialTheme.shapes.medium)
                .clickable { open = true }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = sourceIcon(current.kind),
                contentDescription = null,
                // SY: 24dp 配平 titleLarge——其他 tab 顶栏标题都是默认 titleLarge，此前 titleMedium 小了 1 号。
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = current.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = composeStringResource(R.string.source_switch_cd))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
        ) {
            entries.forEach { entry ->
                val selected = entry.id == current.id
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = sourceIcon(entry.kind),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                // SY: 方案C——当前项图标主色 + 名称加重，无尾部标记（✓ 已弃用，反色仅限编辑表单）。
                                tint = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Medium else null,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onSelect(entry)
                    },
                )
            }
        }
    }
}

/**
 * Komiho P0（重做）：本地浏览 tab —— **文件管理器语义，不是图源**。
 *
 * 用户所选文件夹即根目录，规则如下：
 *  - 点目录        → 下钻
 *  - 点归档/epub   → 作为「一本」直接开读
 *  - 当前目录有图片 → 顶部出现「阅读此目录（N 张）」按钮
 *
 * 目录层级与「什么算一本」由本浏览器决定；点开即把条目**扔给现成的
 * reader** 读：按 LocalSource 的约定建一条不进书架（favorite=false）的临时
 * Manga+Chapter（url = 相对根目录的路径），启动 [ReaderActivity]。reader 的本地
 * 加载管线（DirectoryPageLoader / ArchivePageLoader / EpubPageLoader）自动按
 * chapter.url 定位文件，Lanczos 等增强随 reader 自带，无需另接。
 */
@Composable
private fun LocalSourceTab(
    localDir: UniFile?,
    onPickFolder: () -> Unit,
    onSelectRoot: (String) -> Unit,
    navRequest: String?,
    onNavConsumed: () -> Unit,
) {
    if (localDir == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = composeStringResource(R.string.local_no_folder),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = composeStringResource(R.string.local_folder_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onPickFolder) {
                Text(composeStringResource(R.string.local_pick_folder))
            }
        }
        return
    }

    // 目录已就绪：进入自研文件管理器（UI 参考 Material Files 的列表设计）。
    LocalFileBrowser(
        base = localDir,
        onSelectRoot = onSelectRoot,
        navRequest = navRequest,
        onNavConsumed = onNavConsumed,
    )
}

/** 本地文件浏览器可排序字段（名称 / 修改时间 / 大小）。复用书架 SortItem 的样式。 */
private enum class LocalFileSortBy(
    @StringRes val labelRes: Int,
    val prefKey: String,
    val defaultDescending: Boolean,
) {
    Name(R.string.sort_name, "name", false),
    DateModified(R.string.sort_date_updated, "date", true),
    Size(R.string.local_sort_size, "size", true);

    @Composable
    fun labelText(): String = composeStringResource(labelRes)
}

/** 本地文件浏览器当前排序：字段 + 方向。目录恒置顶（文件管理器常规行为）。 */
@Immutable
private data class LocalFileSort(
    val sortBy: LocalFileSortBy,
    val descending: Boolean,
) {
    fun toPref(): String = "${sortBy.prefKey},${if (descending) "desc" else "asc"}"

    companion object {
        fun fromPref(v: String): LocalFileSort {
            val parts = v.split(",")
            val key = parts.getOrNull(0).orEmpty()
            val descending = parts.getOrNull(1).equals("desc", ignoreCase = true)
            val by = LocalFileSortBy.entries.find { it.prefKey == key } ?: LocalFileSortBy.Name
            return LocalFileSort(by, descending)
        }
    }
}

/** 目录恒置顶，再按所选字段/方向排序。 */
/**
 * 本地浏览器一个条目的内存缓存元数据：进入目录时一次性从 SAF 游标取全（名称/类型/大小/修改时间），
 * 之后排序、图标、归档/图片判断全走内存，避免每比较/每渲染都触发 SAF 跨进程查询导致卡顿。
 */
private data class LocalEntry(
    val uni: UniFile,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
) {
    val isArchive: Boolean = !isDirectory &&
        name.substringAfterLast('.', "").lowercase() in LOCAL_ARCHIVE_EXTS
    val isImage: Boolean = ImageUtil.isImage(name)
}

/** 与 Archive.isSupported 对齐的归档扩展名（含 epub，因阅读器也支持；pdf/mobi 系非归档但同属可打开白名单）。 */
private val LOCAL_ARCHIVE_EXTS = setOf("zip", "cbz", "rar", "cbr", "7z", "cb7", "tar", "cbt", "epub", "pdf", "mobi", "azw3", "azw")

/**
 * Komiho: 从远程（WebDAV/SMB）文件 URL/路径里取文件名，用于自然序比较与章节号兜底
 * —— 服务器返回的顺序不保证，章节顺序必须自己按文件名定。
 */
private fun siblingName(raw: String): String {
    val tail = raw.substringAfterLast('/')
    return runCatching { java.net.URLDecoder.decode(tail, "UTF-8") }.getOrDefault(tail)
}

/**
 * Komiho: 章节已存在时把章节号纠正为按自然序算出的值。
 *
 * 只插入不纠正的话，老库里那些「解析丢了季标记」的旧编号（s1_01/s2_01 都是 1.0）会一直保持错序
 * —— 光改代码不生效。纠正在值不同时才写，所以是幂等的。
 */
private suspend fun syncChapterNumber(
    chapterRepo: ChapterRepository,
    url: String,
    mangaId: Long,
    chapterNumber: Double,
) {
    val existing = chapterRepo.getChapterByUrlAndMangaId(url, mangaId) ?: return
    if (existing.chapterNumber != chapterNumber) {
        chapterRepo.update(ChapterUpdate(id = existing.id, chapterNumber = chapterNumber))
    }
}

// SY --> Komiho: 旧版把 pdf 误判为散图目录，章节名被错置成父文件夹名；打开时纠正回文件名。
private suspend fun syncChapterName(
    chapterRepo: ChapterRepository,
    url: String,
    mangaId: Long,
    name: String,
) {
    val existing = chapterRepo.getChapterByUrlAndMangaId(url, mangaId) ?: return
    if (existing.name != name) {
        chapterRepo.update(ChapterUpdate(id = existing.id, name = name))
    }
}

private fun localEntryComparator(sort: LocalFileSort): Comparator<LocalEntry> {
    val dirFirst = compareBy<LocalEntry> { !it.isDirectory }
    val field: Comparator<LocalEntry> = when (sort.sortBy) {
        // SY: 名称改自然排序（Chapter2 < Chapter10），与 Komga 书列表 / 阅读器页序同一口径。
        LocalFileSortBy.Name -> Comparator<LocalEntry> { a, b -> a.name.compareToNaturalPinyin(b.name) }
        LocalFileSortBy.DateModified -> compareBy { it.lastModified }
        LocalFileSortBy.Size -> compareBy { if (it.isDirectory) 0L else it.size }
    }
    // 方向只作用于字段，不能把 dirFirst 一起 reverse（否则目录会沉底）。
    return if (sort.descending) dirFirst.then(field.reversed()) else dirFirst.then(field)
}

/**
 * 一次性用 DocumentsContract 子文档游标把整目录的 名称/类型/大小/修改时间 全部取回（1 次 IPC），
 * 构建带缓存元数据的 [LocalEntry]；之后排序/图标/判断归档全走内存，零 SAF。
 * 失败（如 URI 形态异常）则回退到 UniFile.listFiles()（慢但稳，不崩溃）。
 */
private fun listLocalEntries(
    context: android.content.Context,
    base: UniFile,
    current: UniFile,
    atRoot: Boolean,
): List<LocalEntry> = runCatching {
    val treeUri = base.uri
    val docId = if (atRoot) {
        DocumentsContract.getTreeDocumentId(treeUri)
    } else {
        DocumentsContract.getDocumentId(current.uri)
    }
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    )
    val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
        ?: return@runCatching fallbackList(current)
    cursor.use { c ->
        val idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
        val modIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        buildList {
            while (c.moveToNext()) {
                val childDocId = c.getString(idIdx) ?: continue
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                val name = c.getString(nameIdx) ?: ""
                val mime = c.getString(mimeIdx) ?: ""
                val size = if (c.isNull(sizeIdx)) 0L else c.getLong(sizeIdx)
                val lastMod = if (c.isNull(modIdx)) 0L else c.getLong(modIdx)
                val uni = UniFile.fromUri(context, childUri) ?: continue
                add(
                    LocalEntry(
                        uni = uni,
                        name = name,
                        isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        size = size,
                        lastModified = lastMod,
                    ),
                )
            }
        }
    }
}.getOrElse { fallbackList(current) }

/** 回退路径：逐个 UniFile 取元数据（会触发 SAF，慢，但保证可用）。 */
private fun fallbackList(current: UniFile): List<LocalEntry> =
    current.listFiles().orEmpty().map { f ->
        LocalEntry(
            uni = f,
            name = f.name.orEmpty(),
            isDirectory = f.isDirectory,
            size = f.length(),
            lastModified = f.lastModified(),
        )
    }

/**
 * Komiho: 递归搜索——从根目录起**广度优先**遍历整棵子树，命中项通过 [sink] 即时回传（不等到全部
 * 扫完），收集名称包含 [query]（不区分大小写）的条目（目录 + 归档 + 图片，与浏览过滤口径一致）。
 * 供「搜索下级目录」开关开启时使用。
 * - [collected] 共享计数器，达 [maxResults] 即提前终止，避免超大目录无限扫描。
 * - 单目录列举失败（权限/断线）仅跳过该层，不中断整棵扫描。
 * - BFS 命中项按「近层优先」流式出现，体感更快。
 */
private const val RECURSIVE_MAX_RESULTS = 500

private suspend fun searchLocalRecursive(
    context: android.content.Context,
    base: UniFile,
    rootDir: UniFile,
    hasAllFilesAccess: Boolean,
    query: String,
    sink: suspend (LocalEntry) -> Unit,
    collected: AtomicInteger,
    maxResults: Int = RECURSIVE_MAX_RESULTS,
) {
    val queue: ArrayDeque<Pair<UniFile, Int>> = ArrayDeque()
    queue.addLast(rootDir to 0)
    while (queue.isNotEmpty()) {
        if (collected.get() >= maxResults) return
        val (dir, d) = queue.removeFirst()
        if (d > 20) continue
        val direct = runCatching {
            withContext(Dispatchers.IO) {
                if (hasAllFilesAccess) fallbackList(dir) else listLocalEntries(context, base, dir, false)
            }
        }.getOrDefault(emptyList())
        val dirs = mutableListOf<UniFile>()
        for (e in direct) {
            if (e.name.contains(query, ignoreCase = true)) {
                sink(e)
                if (collected.incrementAndGet() >= maxResults) return
            }
            if (e.isDirectory) dirs.add(e.uni)
        }
        for (dd in dirs) queue.addLast(dd to d + 1)
    }
}

/** 从浏览根 [base] 与递归命中的条目 [uni] 反推其相对路径段，供点击后跳转到该条目所在位置。 */
private fun localRelSegments(base: UniFile, uni: UniFile, hasAllFilesAccess: Boolean): List<String>? =
    runCatching {
        if (hasAllFilesAccess) {
            val basePath = File(base.uri.path ?: return@runCatching null).canonicalPath
            val childPath = File(uni.uri.path ?: return@runCatching null).canonicalPath
            val rel = childPath.removePrefix(basePath).trim('/')
            if (rel.isBlank()) emptyList() else rel.split('/')
        } else {
            val baseDoc = DocumentsContract.getTreeDocumentId(base.uri)
            val childDoc = DocumentsContract.getDocumentId(uni.uri)
            val rel = childDoc.removePrefix(baseDoc).trim('/')
            if (rel.isBlank()) emptyList() else rel.split('/')
        }
    }.getOrNull()

/** SMB 递归搜索（[rootRelPath] 为共享内相对路径），BFS 流式收集名称匹配项。 */
private suspend fun searchSmbRecursive(
    conn: SmbConnection,
    password: String,
    rootRelPath: String,
    query: String,
    sink: suspend (SmbEntry) -> Unit,
    collected: AtomicInteger,
    maxResults: Int = RECURSIVE_MAX_RESULTS,
) {
    val queue: ArrayDeque<Pair<String, Int>> = ArrayDeque()
    queue.addLast(rootRelPath to 0)
    while (queue.isNotEmpty()) {
        if (collected.get() >= maxResults) return
        val (relPath, d) = queue.removeFirst()
        if (d > 20) continue
        val direct = runCatching { SmbBrowse.list(conn, password, relPath) }.getOrDefault(emptyList())
        val dirs = mutableListOf<String>()
        for (e in direct) {
            if (e.name.contains(query, ignoreCase = true)) {
                sink(e)
                if (collected.incrementAndGet() >= maxResults) return
            }
            if (e.isDir) dirs.add(e.path)
        }
        for (dd in dirs) queue.addLast(dd to d + 1)
    }
}

/** WebDAV 递归搜索（[rootUrl] 为目录完整 URL），BFS 流式收集名称匹配项。 */
private suspend fun searchWebDavRecursive(
    conn: WebDavConnection,
    rootUrl: String,
    query: String,
    sink: suspend (WebDavEntry) -> Unit,
    collected: AtomicInteger,
    maxResults: Int = RECURSIVE_MAX_RESULTS,
) {
    val queue: ArrayDeque<Pair<String, Int>> = ArrayDeque()
    queue.addLast(rootUrl to 0)
    while (queue.isNotEmpty()) {
        if (collected.get() >= maxResults) return
        val (url, d) = queue.removeFirst()
        if (d > 20) continue
        val direct = runCatching { WebDavPropfind.list(conn, url) }.getOrDefault(emptyList())
        val dirs = mutableListOf<String>()
        for (e in direct) {
            if (e.name.contains(query, ignoreCase = true)) {
                sink(e)
                if (collected.incrementAndGet() >= maxResults) return
            }
            if (e.isDir) dirs.add(e.url)
        }
        for (dd in dirs) queue.addLast(dd to d + 1)
    }
}

private fun UniFile.isLocalArchive(): Boolean =
    !isDirectory && (Archive.isSupported(this) || extension.equals("epub", true))

// SY --> Komiho: 本地可独立打开的「书」：归档/epub/pdf/mobi 系都按单文件章节处理（章节名取文件名）。
// 注意与 LocalEntry.isArchive（LOCAL_ARCHIVE_EXTS 含 pdf/mobi 系）对齐——openLocalFile 内部若只用
// isLocalArchive() 会漏掉 pdf/mobi，使其误入散图目录分支、章节名被错置成父文件夹名。
private fun UniFile.isLocalBook(): Boolean =
    !isDirectory &&
        (
            Archive.isSupported(this) || extension.equals("epub", true) ||
                extension.equals("pdf", true) || extension?.lowercase() in Format.MOBI_EXTENSIONS
        )

private fun fileIcon(entry: LocalEntry): ImageVector =
    fileKindIcon(entry.isDirectory, entry.isArchive, entry.isImage)

@Composable
private fun fileTint(entry: LocalEntry): Color =
    fileKindTint(entry.isDirectory, entry.isArchive)

/** 按文件类型取图标：目录/归档/图片/其他。本地与 WebDAV 列表共用同一套图标语义。 */
private fun fileKindIcon(isDirectory: Boolean, isArchive: Boolean, isImage: Boolean = false): ImageVector = when {
    isDirectory -> Icons.Filled.Folder
    isArchive -> Icons.Filled.Book
    isImage -> Icons.Filled.Image
    else -> Icons.Filled.Description
}

@Composable
private fun fileKindTint(isDirectory: Boolean, isArchive: Boolean): Color {
    val isPlain = !isDirectory && !isArchive
    return if (isPlain) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.primary
    }
}

/** 文件管理器主体：面包屑 + 目录下钻 + 点击即读。UI 参考 Material Files 的列表设计。
 *  显示模式（列表/网格）与排序（名称/修改时间/大小，含方向）复用 Komga 书架成熟的
 *  [LibraryDisplayMode] + [SortItem]；选择记 [StoragePreferences] 持久化。
 *  点击图片/归档/目录分别在 reader 中整目录加载（reader 自动载入同目录全部图片），不另设「阅读此目录」按钮。 */

/** 存储卷根的显示名：内部存储 →「内部存储」，其余（SD 卡）→「SD 卡（卷名）」。 */
@Composable
private fun storageRootLabel(rootPath: String): String {
    val internal = composeStringResource(R.string.internal_storage)
    if (rootPath.isBlank()) return internal
    val canonical = runCatching { File(rootPath).canonicalPath }.getOrNull() ?: rootPath
    val primary = runCatching { Environment.getExternalStorageDirectory().canonicalPath }.getOrNull()
    return if (primary != null && canonical == primary) {
        internal
    } else {
        composeStringResource(R.string.sd_card_volume, rootPath.trimEnd('/').substringAfterLast('/'))
    }
}

/**
 * Komiho (2026-11-06): 由 SAF 文档 URI 推出其**父目录**的 document URI。
 *
 * `DocumentsContract.moveDocument` 需要源文件的父文档 URI。浏览页通常只认 `current`
 * （当前目录），但递归搜索的命中项来自任意子目录 —— 一律传 `current.uri` 会让移动
 * 失败或挪错位置。document id 是路径式的（`primary:dirA/dirB`），去掉最后一段即父级。
 */
private fun safParentDocumentUri(uri: Uri): Uri? {
    val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
    val parentDocId = docId.substringBeforeLast('/', "")
    if (parentDocId.isEmpty()) return null
    return runCatching { DocumentsContract.buildDocumentUriUsingTree(uri, parentDocId) }.getOrNull()
}

/**
 * Komiho: 本地浏览页每个目录各自的滚动位置（key = 卷 URI + 相对路径栈）。
 *
 * 进程内静态缓存而不是 remember：进子目录再按返回、从阅读器回来、甚至 Activity 被重建，
 * 都能停回原来的位置；key 里带卷 URI，多存储卷之间不会串位。
 */
private val localBrowseScrollMemory = mutableMapOf<String, Pair<Int, Int>>()

/**
 * Komiho: 远程（WebDAV / SMB）浏览页每个目录各自的滚动位置。
 *
 * key = "webdav:<connId>|<目录URL>" / "smb:<connId>|<目录相对路径>"，与本地浏览的记忆互不干扰；
 * 同样是进程内静态缓存，用来扛「列目录 loading 换页 / 从阅读器返回 / Activity 重建」。
 */
private val remoteBrowseScrollMemory = mutableMapOf<String, Pair<Int, Int>>()

@Composable
private fun LocalFileBrowser(
    base: UniFile,
    onSelectRoot: (String) -> Unit,
    navRequest: String?,
    onNavConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Injekt.get<StoragePreferences>() }
    val fs = remember { Injekt.get<LocalSourceFileSystem>() }

    // 显示模式 / 排序 / 封面：从偏好读取并持久化（与书架一致，记设置）。
    var displayMode by remember { mutableStateOf(LibraryDisplayMode.fromPref(prefs.localBrowseDisplayMode.get())) }
    var sort by remember { mutableStateOf(LocalFileSort.fromPref(prefs.localBrowseSort.get())) }
    var showCover by remember { mutableStateOf(prefs.localBrowseShowCover.get()) }
    var columnCount by remember { mutableStateOf(prefs.localBrowseColumns.get()) }
    var showOptions by remember { mutableStateOf(false) }
    // SY --> Komiho: 文件浏览器顶部搜索（范围 = 当前目录，便于在数百子目录中快速定位）。
    var searchQuery by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var searchRecursive by remember { mutableStateOf(false) }
    val searchResults = remember { mutableStateListOf<LocalEntry>() }
    var searchScanning by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    // SY <--

    // SY --> Komiho: 真实路径模式标记（持有 MANAGE_EXTERNAL_STORAGE 时列目录走 UniFile 直读）。
    val hasAllFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
    // 存储卷根列表（内部存储 + SD 卡…）：仅全权限模式下列得出；多于 1 个时面包屑根旁出现切换箭头。
    val storageRoots = remember(hasAllFilesAccess) {
        if (hasAllFilesAccess) fs.getStorageRoots() else emptyList()
    }
    var rootMenuOpen by remember { mutableStateOf(false) }
    // 当前卷的真实路径（file:// URI 的 path，统一取 canonical 以便与卷列表比较；SAF 模式用不到）。
    val currentRootPath by remember(base, hasAllFilesAccess) {
        val raw = if (hasAllFilesAccess) base.uri.path ?: "" else ""
        val resolved = if (raw.isBlank()) "" else runCatching { File(raw).canonicalPath }.getOrDefault(raw)
        mutableStateOf(resolved)
    }
    // SY <--

    // 相对路径栈：栈底为空串代表根目录，下钻时追加段名。每个条目的相对路径 =
    // (stack + 自身段名) 用 "/" 连接；chapter.url 就存这个相对路径，
    // 阅读时由 tree-backed 的 base.findFile(相对路径) 重建，散图目录才能正常列图。
    // 全权限模式下 base 恒为内部存储根，面包屑显示 内部存储/…/目标 的完整路径，
    // 点任意一段即可切换目录；全权限模式下进浏览 tab 默认恢复到上次访问目录（见下方 restoreStackForBase）。
    var stack by remember(base) { mutableStateOf<List<String>>(emptyList()) }
    val current = remember(base, stack) {
        if (stack.isEmpty()) base
        else stack.fold(base) { dir, seg -> dir.findFile(seg) ?: base }
    }

    // Komiho: 滚动状态提到浏览器级 —— 列目录时会短暂 loading，列表会离开组合，状态若建在
    // 下面的分支里就随位置一起丢掉（返回上级 / 从阅读器回来都从最上面开始）。
    val browseListState = rememberLazyListState()
    val browseGridState = rememberLazyGridState()
    val scrollKey = remember(base, stack) { "${base.uri}|${stack.joinToString("/")}" }

    // Komiho (2026-11-19): 当前视口位置（列表 / 网格统一取值）。
    // 「离开目录」与「原地刷新」都必须先把它记进 localBrowseScrollMemory，否则加载结束后的
    // 恢复逻辑拿不到记忆值会退回 (0,0) —— 表现就是删除/改名/移动后列表跳回第一行。
    fun currentBrowsePosition(): Pair<Int, Int> = if (displayMode == LibraryDisplayMode.List) {
        browseListState.firstVisibleItemIndex to browseListState.firstVisibleItemScrollOffset
    } else {
        browseGridState.firstVisibleItemIndex to browseGridState.firstVisibleItemScrollOffset
    }

    // Komiho (2026-11-19): 上一次「已加载完成」的目录键与排序。用来区分三种重列：
    // - 键变了 = 换目录 → 不能把旧目录的位置写到新键上，交给恢复逻辑用新目录自己的记忆；
    // - 键没变、排序没变 = 原地刷新（删除/改名/移动/新建文件夹，都是 refreshTick++）→ 必须保住视口；
    // - 键没变、排序变了 = 旧下标已无意义（条目重排）→ 清掉记忆，让列表回到顶部。
    var loadedScrollKey by remember { mutableStateOf<String?>(null) }
    var loadedSort by remember { mutableStateOf(sort) }

    // SY --> Komiho: 全权限模式「记住上次访问路径」——除首次启用（localBrowseLastPath 为空
    // → 落在根目录），默认恢复到最后一次访问的目录；若上次路径在别的存储卷，自动切到那卷。
    // 仅在 base（卷）变化时触发：用户手动下钻/面包屑跳层只改 stack，不重跑，避免与导航打架。
    fun restoreStackForBase() {
        if (!hasAllFilesAccess) { stack = emptyList(); return }
        val last = prefs.localBrowseLastPath.get()
        if (last.isBlank()) { stack = emptyList(); return } // 首次启用 → 根
        val baseRp = fs.realPathOf(base) ?: return
        val canonical = runCatching { File(last).canonicalPath }.getOrNull() ?: return
        val underCurrent = canonical.startsWith(baseRp) &&
            (canonical.length == baseRp.length || canonical[baseRp.length] == '/')
        if (underCurrent) {
            val rel = canonical.removePrefix(baseRp).trim('/')
            stack = rel.split('/').filter { it.isNotBlank() }
        } else {
            // 不在当前卷：切到 lastPath 所属卷（localBrowseRootPath 变→父层重算 base→本块重跑→落正确目录）。
            val target = storageRoots.firstOrNull { root ->
                val rc = runCatching { File(root).canonicalPath }.getOrNull() ?: return@firstOrNull false
                canonical.startsWith(rc) && (canonical.length == rc.length || canonical[rc.length] == '/')
            }
            if (target != null && target != baseRp) onSelectRoot(target)
            stack = emptyList()
        }
    }
    LaunchedEffect(base) { restoreStackForBase() }
    // SY <--

    // SY --> Komiho: 统一导航入口——改栈并（全权限模式）记最后一次访问目录的完整路径，
    // 供下次进浏览 tab 恢复。手动下钻/面包屑/返回键/打开文件位置都走这里。
    fun navigateTo(newStack: List<String>) {
        if (newStack != stack) {
            // 离开当前目录前记下滚动位置，返回这一级时恢复（见下方 LaunchedEffect）。
            localBrowseScrollMemory[scrollKey] = currentBrowsePosition()
        }
        stack = newStack
        if (hasAllFilesAccess) {
            val dir = newStack.fold(base) { d, seg -> d.findFile(seg) ?: d }
            fs.realPathOf(dir)?.let { prefs.localBrowseLastPath.set(it) }
        }
    }
    // SY <--

    var entries by remember { mutableStateOf<List<LocalEntry>>(emptyList()) }
    // Komiho (2026-11-07): 进度改成**订阅** chapters 表 —— 阅读器写进度的瞬间列表就刷新。
    // 早先是「ON_RESUME 里立即重查」，而写入是异步的，退出那一瞬读到的还是旧值
    //（表现为「第一次退出只有进入章有进度，再退一次才全有」）；delay(600) 只是在猜时间。
    val progressLifecycle = LocalLifecycleOwner.current.lifecycle
    // Komiho (2026-11-06): 归档/PDF 的阅读进度（62/166）。散图目录、图片、目录不显示。
    val fileProgress by produceState<Map<String, tachiyomi.domain.chapter.model.ChapterProgress>>(
        initialValue = emptyMap(),
        key1 = entries,
    ) {
        // size/mtime 来自列目录结果；url 要 realPathOf（File.canonicalPath，碰文件系统），一起放 IO。
        val queries = withContext(Dispatchers.IO) {
            entries.filter { !it.isDirectory && it.isArchive }.map {
                FileProgressQuery(it.name, it.size, it.lastModified, fs.realPathOf(it.uni) ?: "")
            }
        }
        if (queries.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        val keyToName = HashMap<String, String>(queries.size)
        val urlToName = HashMap<String, String>(queries.size)
        for (q in queries) {
            FileIdentity.of(q.size, q.mtime)?.let { key ->
                if (!keyToName.containsKey(key)) keyToName[key] = q.name
            }
            if (q.chapterUrl.isNotBlank()) urlToName[q.chapterUrl] = q.name
        }
        // 只在 STARTED 期间订阅：后台时阅读器每翻一页都会写进度，列表没必要跟着查库。
        progressLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Injekt.get<ChapterRepository>()
                .getChapterProgressFlow(keyToName.keys.toList(), urlToName.keys.toList())
                .collect { rows -> value = mapProgressRows(rows, keyToName, urlToName) }
        }
    }
    val progressReadLabel = composeStringResource(R.string.book_status_read)
    var loading by remember { mutableStateOf(true) }

    // Komiho (2026-11-06): 长按多选（照 Komga 书架那套）。
    // 标识用 URI 而不是条目名：递归搜索的命中项来自子目录，靠名字回查
    // current.findFile(name) 可能命中当前目录的**同名**文件，从而删错/移错。这里直接
    // 记住 LocalEntry（含真实 UniFile），后续操作作用于被选中的那个文件本身。
    var selectionMode by remember { mutableStateOf(false) }
    var selectedEntries by remember { mutableStateOf<Map<String, LocalEntry>>(emptyMap()) }
    // 打开删除/重命名/移动对话框时冻结一份操作对象：确认框里列的名字必须就是真正
    // 会被操作的那些文件，不能等用户点「确定」时再回头读 selectedEntries（若期间选中
    // 集合被清空，就会出现「删除 0 项」这类空操作）。
    var operationTargets by remember { mutableStateOf<List<LocalEntry>>(emptyList()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameTargetName by remember { mutableStateOf("") }
    var renameNewName by remember { mutableStateOf("") }
    var showMoveDialog by remember { mutableStateOf(false) }
    var movePickStack by remember { mutableStateOf<List<String>>(emptyList()) }
    var movePickDirs by remember { mutableStateOf<List<UniFile>>(emptyList()) }

    // 选中集合的唯一入口。取消掉最后一项时自动退出多选 —— 否则顶栏停在「已选 0 项」、
    // 底栏三格全灰，必须手动点 × 才能出来。
    fun toggleSelected(entry: LocalEntry) {
        val key = entry.uni.uri.toString()
        val next = if (selectedEntries.containsKey(key)) selectedEntries - key else selectedEntries + (key to entry)
        selectedEntries = next
        if (next.isEmpty()) selectionMode = false
    }
    fun exitFileSelection() {
        selectionMode = false
        selectedEntries = emptyMap()
    }
    // 列目录：仿 Material Files，用 DocumentsContract 子文档游标一次性把整目录元数据取全
    // （1 次 IPC），之后排序/图标/归档判断全走内存，杜绝每比较都触发 SAF 跨进程查询的卡顿。
    // 失败（URI 形态异常等）自动回退到 UniFile.listFiles()，不崩溃。
    // Komiho (2026-11-06): 文件操作第一步 —— 新建文件夹（顶部 +）。refreshTick 用于操作成功后强制重列。
    var refreshTick by remember { mutableIntStateOf(0) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    val fileOpScope = rememberCoroutineScope()
    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("新建文件夹") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("文件夹名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        showNewFolderDialog = false
                        if (name.isNotEmpty()) {
                            fileOpScope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        // 全盘权限走真实路径（mkdirs）；纯 SAF 走 UniFile.createDirectory。
                                        if (hasAllFilesAccess) {
                                            val dir = fs.realPathOf(current)
                                            dir != null && File(dir, name).mkdirs()
                                        } else {
                                            current.createDirectory(name) != null
                                        }
                                    }.getOrDefault(false)
                                }
                                Toast.makeText(
                                    context,
                                    if (ok) "已创建文件夹「$name」" else "创建失败：无写入权限或同名已存在",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                if (ok) refreshTick++
                            }
                        }
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("取消") }
            },
        )
    }
    // Komiho (2026-11-06): 批量删除确认 —— 列出前 3 个名字，避免误删。
    if (showDeleteConfirm) {
        val deleteTargets = operationTargets
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除 ${deleteTargets.size} 项") },
            text = {
                Text(
                    deleteTargets.take(3).joinToString("\n") { it.name } +
                        if (deleteTargets.size > 3) "\n…" else "",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        fileOpScope.launch {
                            val (failed, clearedHistory) = withContext(Dispatchers.IO) {
                                val deletedPaths = mutableListOf<String>()
                                val failed = deleteTargets.filterNot { entry ->
                                    // 路径要在删除**前**取：文件删掉后部分 UniFile 实现已无法反推。
                                    val path = fs.realPathOf(entry.uni)
                                    val ok = runCatching {
                                        if (hasAllFilesAccess) {
                                            path?.let { File(it).deleteRecursively() } ?: false
                                        } else {
                                            entry.uni.delete()
                                        }
                                    }.getOrDefault(false)
                                    if (ok && path != null) deletedPaths.add(path)
                                    ok
                                }
                                // 书签/历史 tab 会缓存 chapterUrl → UniFile；删完必须失效，
                                // 否则「文件已删除」判定可能命中删除前的旧对象。
                                if (deletedPaths.isNotEmpty()) fileResolveCache.clear()
                                // 只清真正删掉的文件：失败项还在磁盘上，历史必须保留。
                                failed to clearLocalHistoryForPaths(deletedPaths)
                            }
                            exitFileSelection()
                            Toast.makeText(
                                context,
                                if (failed.isEmpty()) {
                                    "已删除 ${deleteTargets.size} 项" +
                                        (if (clearedHistory > 0) "，清理历史 $clearedHistory 条" else "")
                                } else {
                                    "删除完成，失败 ${failed.size} 项（只读或无写入权限）"
                                },
                                Toast.LENGTH_SHORT,
                            ).show()
                            refreshTick++
                        }
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }
    // Komiho (2026-11-06): 重命名（仅单选）。全盘模式 File.renameTo；SAF 用 DocumentsContract。
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("重命名") },
            text = {
                OutlinedTextField(
                    value = renameNewName,
                    onValueChange = { renameNewName = it },
                    label = { Text("新名称（含扩展名）") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameNewName.isNotBlank() && renameNewName.trim() != renameTargetName,
                    onClick = {
                        // 直接用打开对话框时冻结的 UniFile，不再按名字回当前目录找
                        //（递归搜索结果可能来自子目录，同名会改错文件）。
                        val target = operationTargets.firstOrNull()
                        val newName = renameNewName.trim()
                        showRenameDialog = false
                        if (target != null) {
                            fileOpScope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        if (hasAllFilesAccess) {
                                            val src = fs.realPathOf(target.uni) ?: return@runCatching false
                                            val dest = File(File(src).parentFile, newName)
                                            if (dest.exists()) return@runCatching false
                                            File(src).renameTo(dest)
                                        } else {
                                            android.provider.DocumentsContract.renameDocument(
                                                context.contentResolver,
                                                target.uni.uri,
                                                newName,
                                            ) != null
                                        }
                                    }.getOrDefault(false)
                                }
                                Toast.makeText(
                                    context,
                                    if (ok) "已重命名为「$newName」" else "重命名失败：同名已存在或无写入权限",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                if (ok) {
                                    exitFileSelection()
                                    refreshTick++
                                }
                            }
                        }
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("取消") }
            },
        )
    }
    // Komiho (2026-11-06): 移动 —— 目录选择器（只列目录，从当前来源根开始）。
    // 目标不能是源自身或子目录；同名不覆盖。全盘模式 renameTo（跨卷回退复制+删源），
    // SAF 模式走 DocumentsContract.moveDocument（API 24+）。
    if (showMoveDialog) {
        val pickDir = remember(movePickStack) {
            movePickStack.fold(base) { d, seg -> d.findFile(seg) ?: d }
        }
        LaunchedEffect(pickDir) {
            movePickDirs = withContext(Dispatchers.IO) {
                runCatching {
                    pickDir.listFiles()
                        ?.filter { it.isDirectory }
                        ?.sortedBy { it.name ?: "" }
                        .orEmpty()
                }.getOrDefault(emptyList())
            }
        }
        val invalidTarget = operationTargets.any { entry ->
            val s = fs.realPathOf(entry.uni) ?: entry.uni.uri.toString()
            val d = fs.realPathOf(pickDir) ?: pickDir.uri.toString()
            d == s || d.startsWith("$s/")
        }
        AlertDialog(
            onDismissRequest = { showMoveDialog = false },
            title = { Text("移动到…") },
            text = {
                Column {
                    Text(
                        "/" + (listOf(base.name ?: "") + movePickStack)
                            .filter { it.isNotBlank() }
                            .joinToString("/"),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                    if (movePickStack.isNotEmpty()) {
                        TextButton(onClick = { movePickStack = movePickStack.dropLast(1) }) {
                            Text(".. 上级")
                        }
                    }
                    if (invalidTarget) {
                        Text(
                            "不能移动到自身或子目录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(movePickDirs, key = { it.uri.toString() }) { d ->
                            TextButton(onClick = { d.name?.let { movePickStack = movePickStack + it } }) {
                                Text(d.name ?: "", maxLines = 1)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !invalidTarget,
                    onClick = {
                        val sources = operationTargets
                        val dest = pickDir
                        showMoveDialog = false
                        fileOpScope.launch {
                            val failed = withContext(Dispatchers.IO) {
                                sources.filterNot { entry ->
                                    runCatching {
                                        if (hasAllFilesAccess) {
                                            val srcPath = fs.realPathOf(entry.uni) ?: return@runCatching false
                                            val destPath = fs.realPathOf(dest) ?: return@runCatching false
                                            val out = File(destPath, entry.name)
                                            // 目标就是源所在目录（用户选了当前目录）：视为无需移动，
                                            // 否则下面 exists 会把「源自己」判成同名冲突。
                                            if (out.absolutePath == File(srcPath).absolutePath) {
                                                return@runCatching true
                                            }
                                            if (out.exists()) return@runCatching false
                                            if (File(srcPath).renameTo(out)) {
                                                true
                                            } else {
                                                // 跨卷：先复制成功再删源，失败时源不受影响。
                                                entry.uni.openInputStream().use { input ->
                                                    out.outputStream().use { input.copyTo(it) }
                                                }
                                                File(srcPath).deleteRecursively()
                                            }
                                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                            // 源可能不在当前目录（递归搜索命中项），父文档 URI 必须按
                                            // 它自己的 URI 推，不能一律传 current.uri。
                                            val parentUri = safParentDocumentUri(entry.uni.uri) ?: current.uri
                                            android.provider.DocumentsContract.moveDocument(
                                                context.contentResolver,
                                                entry.uni.uri,
                                                parentUri,
                                                dest.uri,
                                            ) != null
                                        } else {
                                            false
                                        }
                                    }.getOrDefault(false)
                                }
                            }
                            exitFileSelection()
                            Toast.makeText(
                                context,
                                if (failed.isEmpty()) {
                                    "已移动 ${sources.size} 项"
                                } else {
                                    "移动完成，失败 ${failed.size} 项（同名/无权限/复制失败）"
                                },
                                Toast.LENGTH_SHORT,
                            ).show()
                            refreshTick++
                        }
                    },
                ) { Text("移到这里") }
            },
            dismissButton = { TextButton(onClick = { showMoveDialog = false }) { Text("取消") } },
        )
    }

    LaunchedEffect(current, sort, refreshTick) {
        // Komiho (2026-11-19): 原地刷新（删除 / 改名 / 移动 / 新建文件夹）前先把当前视口记下来。
        // 下面的恢复 effect 取的是 localBrowseScrollMemory，而它原来只在「离开目录」时写入，
        // 原地刷新时通常为空 → 恢复成 (0,0) → 列表跳回第一行（用户反馈的「删除后回到首行」）。
        // 换目录时不记：scrollKey 已经变了，写进去会污染新目录的记忆。
        if (loadedScrollKey == scrollKey) {
            if (loadedSort == sort) {
                localBrowseScrollMemory[scrollKey] = currentBrowsePosition()
            } else {
                // 排序变了：条目顺序全变，旧下标指向别的文件，清掉记忆回到顶部。
                localBrowseScrollMemory.remove(scrollKey)
            }
        }
        loading = true
        val list = withContext(Dispatchers.IO) {
            // 真实路径模式：base.uri 是 file:// 而非 SAF tree URI，走 DocumentsContract
            // 必定抛异常再回退，白白多一次失败 IPC；直接列 UniFile 元数据。
            val raw = if (hasAllFilesAccess) {
                fallbackList(current)
            } else {
                listLocalEntries(context, base, current, stack.isEmpty())
            }
            raw.sortedWith(localEntryComparator(sort))
        }
        entries = list
        loading = false
        // 本次目录已加载完成：之后再对同一个目录重列（refreshTick 变化）就算「原地刷新」。
        loadedScrollKey = scrollKey
        loadedSort = sort
    }

    // Komiho: 目录加载完成后恢复该目录上次的滚动位置。必须等 loading 结束 —— 空列表上
    // scrollToItem 不会生效，滚了也白滚。
    LaunchedEffect(scrollKey, loading, displayMode) {
        if (loading) return@LaunchedEffect
        // 没有记忆（第一次进这个目录）= 回到顶部；两个状态对象跨目录复用，不显式归零会
        // 停在上一个目录的索引上。
        val index = localBrowseScrollMemory[scrollKey]?.first ?: 0
        val offset = localBrowseScrollMemory[scrollKey]?.second ?: 0
        if (displayMode == LibraryDisplayMode.List) {
            browseListState.scrollToItem(index, offset)
        } else {
            browseGridState.scrollToItem(index, offset)
        }
    }

    // SY --> Komiho: 「搜索下级目录」开启时，按关键词 BFS 递归遍历当前目录整棵子树，命中项流式回传。
    // 防抖 300ms（连续输入不立即重扫）；命中项边扫边显（近层优先）；上限 RECURSIVE_MAX_RESULTS。
    // 输入变化即重启（旧 job 被取消），退出搜索或关掉递归则清空结果。
    // refreshTick 也进 key：在递归结果里删/改名/移动成功后必须重扫，否则已删条目
    // 还留在搜索列表上（点它才失败）。
    LaunchedEffect(searchActive, searchRecursive, searchQuery, refreshTick) {
        if (searchActive && searchRecursive && searchQuery.isNotBlank()) {
            delay(300)
            if (!(searchActive && searchRecursive && searchQuery.isNotBlank())) return@LaunchedEffect
            searchResults.clear()
            searchScanning = true
            try {
                val collected = AtomicInteger(0)
                val sink: suspend (LocalEntry) -> Unit = { e ->
                    withContext(Dispatchers.Main.immediate) { searchResults.add(e) }
                }
                withContext(Dispatchers.IO) {
                    searchLocalRecursive(context, base, current, hasAllFilesAccess, searchQuery, sink, collected)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "[Local搜索] 递归扫描中断: ${e.message}" }
            } finally {
                searchScanning = false
            }
        } else {
            searchResults.clear()
            searchScanning = false
        }
    }
    // SY <--

    // 封面改为网格格子「可见时懒加载」（见 LocalFileGridItem）：进入目录不再批量预取全部
    // 封面，避免点目录/滚动突发卡顿；列表模式仅在开启「显示封面」时按需解码（替代 icon）。

    // 返回键回上一层；已在根目录时不拦截，交还外层（回 Home）。
    BackHandler(enabled = stack.isNotEmpty()) {
        navigateTo(stack.dropLast(1))
    }
    // Komiho (2026-11-06): 多选态优先吃返回键（先退出多选，再谈返回上级）。
    // 注册在上一行之后 —— OnBackPressedDispatcher 后注册的先回调。
    BackHandler(enabled = selectionMode) { exitFileSelection() }
    // Komiho (2026-11-06): 切换目录（面包屑/上级/跳转）一律退出多选，避免选中状态带到新目录。
    LaunchedEffect(current) { exitFileSelection() }

    // SY --> Komiho: 历史/书签「打开文件位置」应用内跳转：navRequest 为文件的相对路径，
    // 定位到其所在目录（父目录栈）；目录不存在时 fold 兜底回落根目录。消费后置空。
    // Komiho (2026-10-01): 按段计算父目录 —— 文件直接位于浏览根时（navRequest 无 '/'),
    // 旧写法 substringBeforeLast('/') 会返回文件名本身，把文件当目录导航进去（空目录，
    // 还要多退一次）；dropLast(1) 对所有形态（多级/单段/尾部斜杠）都正确。
    LaunchedEffect(navRequest) {
        if (navRequest != null) {
            navigateTo(navRequest.trimEnd('/').split('/').filter { it.isNotBlank() }.dropLast(1))
            onNavConsumed()
        }
    }
    // SY <--

    // 统一点击行为：目录→下钻；归档/epub→直接读该文件；图片→读所在目录
    //（目录 = 一卷，reader 自动载入同目录全部图片），并从**点开的那张图**开始。
    val onItemOpen: (LocalEntry) -> Unit = { entry ->
        when {
            entry.isDirectory -> navigateTo(stack + entry.name)
            entry.isArchive -> scope.launch {
                openLocalFile(context, entry.uni, (stack + entry.name).joinToString("/"))
            }
            entry.isImage -> scope.launch {
                openLocalFile(context, current, stack.joinToString("/"), entry.name)
            }
        }
    }
    val isItemClickable: (LocalEntry) -> Boolean =
        { it.isDirectory || it.isArchive || it.isImage }

    // SY --> Komiho: 递归搜索结果点击：目录→跳进该子目录；归档→直接打开；图片→跳到所在目录。
    // 命中项按真实相对路径定位（不再是「当前目录的子项」），点完即退出搜索回到目标位置。
    val onSearchItemOpen: (LocalEntry) -> Unit = { e ->
        val segs = localRelSegments(base, e.uni, hasAllFilesAccess)
        when {
            e.isDirectory -> segs?.let { navigateTo(it) }
            e.isArchive -> scope.launch {
                openLocalFile(context, e.uni, segs?.joinToString("/").orEmpty())
            }
            else -> segs?.dropLast(1)?.let { navigateTo(it) }
        }
        searchActive = false
        searchQuery = ""
        searchRecursive = false
    }

    // 只显示「可读文件（图片）+ 压缩包 + 目录」：其余文件（txt/apk/pdf 等）对漫画阅读器无意义，
    // 直接过滤掉，避免列表塞满不可读条目。目录始终保留以便下钻导航。
    // SY --> Komiho: 顶部搜索激活时，在当前目录范围内按名称（不区分大小写）进一步过滤。
    val visibleEntries = entries
        .filter { it.isDirectory || it.isArchive || it.isImage }
        .let { list ->
            if (searchQuery.isBlank()) list
            else list.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
    // SY <--

    // SY --> Komiho: 递归搜索开启且有关键词时，列表改为展示递归命中结果；否则维持当前目录视图。
    val showRecursive = searchActive && searchRecursive && searchQuery.isNotBlank()
    val displayList = if (showRecursive) searchResults else visibleEntries
    val onOpenItem: (LocalEntry) -> Unit =
        if (showRecursive) {
            onSearchItemOpen
        } else { e ->
            onItemOpen(e)
            if (searchActive) {
                searchActive = false
                searchQuery = ""
                searchRecursive = false
            }
        }
    // SY <--

    // 多选底栏叠在内容之上：内容仍是一个 Column（多选时给它让出底栏实测高度，
    // 否则最后一行会被底栏永久盖住），底栏不参与 Column 排布。
    // 高度实测而不是写死 64dp：系统字体放大后「图标 + 文案」会超过 64dp，
    // 固定留白就会让底栏压住列表（或把文案裁掉）。
    var selectionBarHeight by remember { mutableStateOf(FileSelectionBarHeight) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .then(if (selectionMode) Modifier.padding(bottom = selectionBarHeight) else Modifier),
    ) {
        // SY --> Komiho: 多选优先于搜索框 —— 长按递归结果进入多选时，顶栏必须显示
        // 「已选 N 项」，不能还挂着搜索框让人误以为没进入多选。
        if (selectionMode) {
            // 多选态顶栏：退出 + 已选 N 项 + 全选/反选（照 Komga 书架那套）。
            // 动作全下放到底栏 —— 挤在面包屑右边既看不清也点不准（原来三个 TextButton
            // 像附属小字）；全选/反选属于「选择范围」操作，留在顶栏。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { exitFileSelection() }) {
                    Icon(Icons.Filled.Close, contentDescription = "退出多选")
                }
                Text(
                    text = "已选 ${selectedEntries.size} 项",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { selectedEntries = displayList.associateBy { it.uni.uri.toString() } }) {
                    Icon(Icons.Filled.SelectAll, contentDescription = composeStringResource(R.string.select_all))
                }
                IconButton(onClick = {
                    // 反选 = 当前可见全集 - 已选。直接赋值而不走 toggleSelected：全选后
                    // 反选会得到空集，此时不能自动退出多选，否则用户没法继续重新选。
                    val current = selectedEntries
                    selectedEntries = displayList
                        .filterNot { current.containsKey(it.uni.uri.toString()) }
                        .associateBy { it.uni.uri.toString() }
                }) {
                    Icon(Icons.Outlined.FlipToBack, contentDescription = composeStringResource(R.string.select_inverse))
                }
            }
        } else if (searchActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = composeStringResource(R.string.cd_close_search),
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocus),
                    placeholder = { Text(composeStringResource(R.string.search_current_dir_hint)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = composeStringResource(R.string.cd_close_search),
                                )
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = searchRecursive,
                    onCheckedChange = { searchRecursive = it },
                )
                Text(
                    text = composeStringResource(R.string.search_subdir),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable(onClick = { searchRecursive = !searchRecursive }),
                )
            }
            LaunchedEffect(searchActive) { if (searchActive) searchFocus.requestFocus() }
        } else {
        // 顶栏：面包屑（可点跳层）+ 显示选项 Tune 按钮。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 面包屑根：全权限模式下 base 是卷根（内部存储 name 会是 "0"），
                // 显示完整真实路径（如 /storage/emulated/0）；多于一个卷时可下拉切换。
                // SY: 面包屑要的是「X/XX/XXX」紧凑结构 —— TextButton 默认左右 12dp 内边距会在
                // 每层之间撑出空隙，这里清零；"/" 分隔符也不加 padding，紧贴前后文字。
                // SY -->
                TextButton(
                    onClick = { navigateTo(emptyList()) },
                    contentPadding = PaddingValues(horizontal = 0.dp),
                ) {
                    Text(
                        text = if (hasAllFilesAccess) {
                            currentRootPath.ifBlank { storageRootLabel(currentRootPath) }
                        } else {
                            base.name.orEmpty().ifBlank { composeStringResource(R.string.local_root_label) }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
                if (storageRoots.size > 1) {
                    Box {
                        IconButton(onClick = { rootMenuOpen = true }) {
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = composeStringResource(R.string.storage_switch_cd),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = rootMenuOpen,
                            onDismissRequest = { rootMenuOpen = false },
                        ) {
                            storageRoots.forEach { path ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = storageRootLabel(path),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    },
                                    onClick = {
                                        rootMenuOpen = false
                                        if (path == currentRootPath) {
                                            navigateTo(emptyList())
                                        } else {
                                            // 手动切卷：记卷根为 lastPath，避免恢复逻辑又跳回旧卷。
                                            onSelectRoot(path)
                                            if (hasAllFilesAccess) prefs.localBrowseLastPath.set(path)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                stack.forEachIndexed { index, seg ->
                    Text(
                        text = "/",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { navigateTo(stack.take(index + 1)) },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(
                            text = seg,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                }
            }
            // Komiho (2026-11-06): 新建文件夹 —— 放在搜索左侧，不依赖选中项，空目录也能用。
            IconButton(onClick = { newFolderName = ""; showNewFolderDialog = true }) {
                Icon(
                    imageVector = Icons.Filled.CreateNewFolder,
                    contentDescription = "新建文件夹",
                )
            }
            IconButton(onClick = { searchActive = true }) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = composeStringResource(R.string.cd_search),
                )
            }
            IconButton(onClick = { showOptions = true }) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = composeStringResource(R.string.display_mode_header),
                )
            }
        }
        // SY <--

        }

        // 递归搜索进行中：顶部细进度条（不遮挡已流式出现的命中项）。
        if (showRecursive && searchScanning) {
            if (EinkMotion.isAnimationOff) {
                LinearProgressIndicator(progress = { 0.25f }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // 列目录内容。
        when {
            // 递归搜索进行中：优先于 loading 展示，避免误显「正在连接」。
            showRecursive && searchScanning && displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = composeStringResource(R.string.searching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff) }
            displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = composeStringResource(if (showRecursive) R.string.no_match_results else R.string.local_empty_dir),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            displayMode == LibraryDisplayMode.List -> {
                LazyColumn(state = browseListState, modifier = Modifier.fillMaxSize()) {
                    items(displayList, key = { it.uni.uri.toString() }) { file ->
                        FileRow(
                            entry = file,
                            showCover = showCover,
                            clickable = selectionMode || isItemClickable(file),
                            progressText = listProgressLabel(fileProgress[file.name], progressReadLabel),
                            selected = selectedEntries.containsKey(file.uni.uri.toString()),
                            onLongClick = {
                                selectionMode = true
                                toggleSelected(file)
                            },
                            onOpen = {
                                if (selectionMode) toggleSelected(file) else onOpenItem(file)
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            else -> {
                // 与 Komga 书架同口径：紧凑网格 96dp / 4 / 6 且标题叠在封面内，
                // 宽松网格 128dp / 8 / 12 且标题在封面下方。
                val isCompact = displayMode == LibraryDisplayMode.CompactGrid
                val adaptiveMin = if (isCompact) 96.dp else 128.dp
                val hSpace = if (isCompact) 4.dp else 8.dp
                val vSpace = if (isCompact) 6.dp else 12.dp
                val cells = if (columnCount > 0) GridCells.Fixed(columnCount) else GridCells.Adaptive(minSize = adaptiveMin)
                LazyVerticalGrid(
                    state = browseGridState,
                    columns = cells,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(hSpace),
                    verticalArrangement = Arrangement.spacedBy(vSpace),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(displayList, key = { it.uni.uri.toString() }) { file ->
                        LocalFileGridItem(
                            entry = file,
                            showCover = showCover,
                            titleInside = isCompact,
                            clickable = selectionMode || isItemClickable(file),
                            progressText = gridProgressLabel(fileProgress[file.name], progressReadLabel),
                            selected = selectedEntries.containsKey(file.uni.uri.toString()),
                            onLongClick = {
                                selectionMode = true
                                toggleSelected(file)
                            },
                            onClick = {
                                if (selectionMode) toggleSelected(file) else onOpenItem(file)
                            },
                        )
                    }
                }
            }
        }
    }

        // 底部操作栏：重命名（仅单选可用）/ 移动 / 删除。
        if (selectionMode) {
            FileSelectionBar(
                selectedCount = selectedEntries.size,
                onRename = {
                    val targets = selectedEntries.values.toList()
                    operationTargets = targets
                    renameTargetName = targets.firstOrNull()?.name.orEmpty()
                    renameNewName = renameTargetName
                    showRenameDialog = true
                },
                onMove = {
                    operationTargets = selectedEntries.values.toList()
                    movePickStack = emptyList()
                    showMoveDialog = true
                },
                onDelete = {
                    operationTargets = selectedEntries.values.toList()
                    showDeleteConfirm = true
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { selectionBarHeight = with(density) { it.height.toDp() } },
            )
        }
    }

    LocalBrowseOptionsMenu(
        expanded = showOptions,
        onDismiss = { showOptions = false },
        displayMode = displayMode,
        onDisplayModeChange = { displayMode = it; prefs.localBrowseDisplayMode.set(it.prefValue) },
        showCover = showCover,
        onShowCoverChange = { showCover = it; prefs.localBrowseShowCover.set(it) },
        columnCount = columnCount,
        onColumnChange = { columnCount = it; prefs.localBrowseColumns.set(it) },
        sort = sort,
        onSortModeChange = { sort = it; prefs.localBrowseSort.set(it.toPref()) },
    )
}

/**
 * Komiho (2026-11-06): 删除本地文件/目录后，同步清掉指向它们的历史记录。
 *
 * 历史 tab 取的是 history×chapters×mangas 视图中 `last_read > 0` 的行，文件路径在
 * `chapters.url`。沿用项目「删除单条历史」的口径 [HistoryRepository.resetHistory]（软删），
 * 不动 chapter/manga —— 阅读进度列与 content_key 复用逻辑都不受牵连。
 * 新格式 chapter.url 是真实绝对路径，旧版是相对浏览根的路径，两种都要能命中。
 */
private suspend fun clearLocalHistoryForPaths(paths: List<String>): Int {
    if (paths.isEmpty()) return 0
    val fs = Injekt.get<LocalSourceFileSystem>()
    val historyRepo = Injekt.get<HistoryRepository>()
    // 不用 runCatching：它会连协程取消一起吞掉，取消后还会继续往 DB 里写。
    val items = try {
        historyRepo.getHistoryBySourceDetailed(LocalSource.ID).first()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }
    // 相对浏览根的路径，用于兼容旧版相对 chapter.url；纯字符串换算，不查文件系统。
    val relPaths = paths.mapNotNull { fs.relativeFromBase(it) }
    val staleIds = items.filter { item ->
        val url = item.chapterUrl
        // WebDAV / SMB 共用 LocalSource.ID，且 URL 可能是 webdav:xxx/path 这种不带 // 的
        // 形态，统一用 isRemoteChapterUrl 判，不能只靠 contains("://")。
        if (isRemoteChapterUrl(url)) return@filter false
        // 删目录时要连带清掉其下所有章节（chapter.url 可能是目录本身，也可能是子文件）。
        paths.any { p -> url == p || url.startsWith("$p/") } ||
            (!url.startsWith('/') && relPaths.any { rel -> url == rel || url.startsWith("$rel/") })
    }.map { it.id }
    staleIds.forEach { historyRepo.resetHistory(it) }
    return staleIds.size
}

/**
 * Komiho (2026-11-06): 文件浏览器多选底栏的**最小**高度。
 *
 * 系统字体放大时「图标 + 文案」会把它撑高，所以调用方不能按这个常量写死留白，
 * 而是用 `onSizeChanged` 实测底栏高度给列表让位，否则最后一行会被压住。
 */
private val FileSelectionBarHeight = 64.dp

/**
 * Komiho (2026-11-06): 文件浏览器多选底栏 —— 视觉照抄 Komga 书架多选底栏
 * （surfaceContainerHigh + 均分三格「图标 + 文案」），但组件独立复制一份，
 * 避免后续给文件浏览器加动作时连带改到书架那套 [SelectionActionItem]。
 */
@Composable
private fun FileSelectionBar(
    selectedCount: Int,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = FileSelectionBarHeight)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileSelectionAction(
                icon = Icons.Filled.DriveFileRenameOutline,
                label = "重命名",
                enabled = selectedCount == 1,
                onClick = onRename,
            )
            FileSelectionAction(
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                label = "移动",
                enabled = selectedCount > 0,
                onClick = onMove,
            )
            FileSelectionAction(
                icon = Icons.Filled.Delete,
                label = "删除",
                enabled = selectedCount > 0,
                onClick = onDelete,
            )
        }
    }
}

/** 底栏单格：图标 + 文案；禁用态只降透明度（灰掉但不改尺寸，三格宽度不跳动）。 */
@Composable
private fun RowScope.FileSelectionAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .weight(1f)
            .combinedClickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp)
            .alpha(if (enabled) 1f else 0.38f),
    ) {
        Icon(icon, contentDescription = label)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** 文件/目录一行（列表模式）。可点性由调用方按「目录/归档/图片」决定。
 *  开启「显示封面」时，左侧 icon 改为封面缩略图（走 Coil 全局缓存，取不到回落 icon）。 */
@Composable
private fun FileRow(
    entry: LocalEntry,
    showCover: Boolean,
    clickable: Boolean,
    progressText: String? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onOpen: () -> Unit,
) {
    FileListRow(
        name = entry.name,
        clickable = clickable,
        progressText = progressText,
        selected = selected,
        onLongClick = onLongClick,
        onOpen = onOpen,
    ) {
        LocalCoverThumb(
            entry = entry,
            showCover = showCover,
            modifier = Modifier.size(width = 40.dp, height = 56.dp),
            iconSize = 24.dp,
        )
    }
}

/** 列表条目行骨架：本地浏览与 WebDAV 浏览共用同一「列表模式」视觉——
 *  左侧图标/封面槽 + 单行名称（省略号）+ 右侧进度（「62/166 37%」/「已读」）；
 *  底部分隔线由调用方在行后追加。
 *  [selected] 进入多选时的选中底色（照抄 Komga 书架行的 primaryContainer 0.35 透明度）
 *  + 2dp 主色描边 + 行尾实心勾：只有底色/描边时在深色主题、电子墨水屏上
 *  仍然不够直观，补一个明确的「打勾」标记。 */
@Composable
private fun FileListRow(
    name: String,
    clickable: Boolean,
    progressText: String? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onOpen: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            Color.Transparent
        },
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (clickable) {
                    Modifier.combinedClickable(onClick = onOpen, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(Modifier.width(12.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (progressText != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * Komiho (2026-11-07): 文件浏览器进度查询的一项 —— 显示名 + 文件身份（size/mtime）+ 章节 URL。
 * size/mtime 用于 content_key 通道（文件移动/改名后仍有效）；chapterUrl 用于兜底通道。
 */
private data class FileProgressQuery(
    val name: String,
    val size: Long,
    val mtime: Long,
    val chapterUrl: String,
)

/**
 * Komiho (2026-11-07): 把订阅到的进度记录映射回「条目名 → 进度」。
 *
 * 两条通道混在同一批 rows 里（SQL 用 `content_key IN … OR url IN …` 一次查出）：
 * 1. content_key（size+mtime）—— 文件移动/改名后仍然有效，优先；
 * 2. 章节 URL —— 兜底。从历史 / 书签进入阅读不会经过「打开文件」入口，这些章节的
 *    content_key 可能一直是空的，只认 key 会让列表显示不出进度。
 */
private fun mapProgressRows(
    rows: List<tachiyomi.domain.chapter.model.ChapterProgress>,
    keyToName: Map<String, String>,
    urlToName: Map<String, String>,
): Map<String, tachiyomi.domain.chapter.model.ChapterProgress> {
    val out = HashMap<String, tachiyomi.domain.chapter.model.ChapterProgress>(rows.size)
    var keyHitCount = 0
    for (row in rows) {
        val name = row.contentKey?.let { keyToName[it] } ?: continue
        if (name !in out) {
            out[name] = row
            keyHitCount++
        }
    }
    for (row in rows) {
        val name = row.url?.let { urlToName[it] } ?: continue
        // SQL 已按 last_modified_at DESC 排序：同一 URL 多条时先到先得。
        if (name !in out) out[name] = row
    }
    // 分开记两路命中数：反馈「某些卷没进度」时，一眼能看出是 url 通道没对上
    // （urlHit=0，可能是旧版相对路径的章节）还是 DB 里根本没有记录。
    eu.kanade.tachiyomi.diagnostic.DiagLog.d(
        "FileProgress",
        "rows=${rows.size} hit=${out.size} keyHit=$keyHitCount urlHit=${out.size - keyHitCount}",
    )
    return out
}

/** 列表模式标签：「62/166 37%」；已读给「已读」；未读/页数未知返回 null（不占位）。 */
private fun listProgressLabel(p: tachiyomi.domain.chapter.model.ChapterProgress?, readLabel: String): String? {
    if (p == null || p.totalPages <= 0) return null
    val total = p.totalPages.toLong()
    val page = (p.lastPageRead + 1).coerceIn(1L, total)
    // 「已读」只在真的停在末页时显示：读完的文件重新翻回中间，应该看到新页码而不是继续显示「已读」。
    if (p.read && page >= total) return readLabel
    if (page <= 1L) return null
    val percent = (page * 100 / total).coerceIn(1L, 99L)
    return "$page/${p.totalPages} $percent%"
}

/** 网格模式标签：「37%」/「已读」；未读/页数未知返回 null（不画胶囊）。 */
private fun gridProgressLabel(p: tachiyomi.domain.chapter.model.ChapterProgress?, readLabel: String): String? {
    if (p == null || p.totalPages <= 0) return null
    val total = p.totalPages.toLong()
    val page = (p.lastPageRead + 1).coerceIn(1L, total)
    // 同列表：只在末页才算「已读」，重读到中间就显示新的百分比。
    if (p.read && page >= total) return readLabel
    if (page <= 1L) return null
    return "${(page * 100 / total).coerceIn(1L, 99L)}%"
}

/** Komiho (2026-11-06): 网格封面左上角的进度胶囊（与 Komga 书籍卡片同观感）。 */
@Composable
private fun GridProgressBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        maxLines = 1,
        modifier = modifier
            .padding(6.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Komiho (2026-11-07): 目录封面的外圈形状 —— **单层圆角矩形**。
 *
 * 早先用「主体 + 左上标签」两条子路径拼文件夹形，`border` 描边会把两条子路径的边界
 * 都画出来（外面一圈框、左上角再套一个小框），很怪，所以只保留单圈外框。
 * 文件夹与文件的区别只靠这一圈主色，尺寸完全一致。
 */
private val FolderCoverShape = RoundedCornerShape(6.dp)

/**
 * Komiho (2026-11-06): 目录封面 —— 缩略图铺满，外圈描一圈主色当标识。
 * 取不到封面时由调用方回落到普通文件夹图标（不带任何装饰）。
 */
@Composable
private fun FolderCoverFrame(content: @Composable () -> Unit) {
    // 尺寸与文件封面**完全一致**（铺满整个槽），只在外圈描一圈主色：靠颜色区分
    // 「这是文件夹」，而不是靠缩小 / 换成横向图标（那样在竖槽里会和文件明显不一样大）。
    Box(modifier = Modifier.fillMaxSize().clip(FolderCoverShape)) {
        content()
        // 描边单独画在上层，避免被内容盖住。形状是单圈圆角矩形 —— 只描一条外框。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(2.dp, MaterialTheme.colorScheme.primary, FolderCoverShape),
        )
    }
}

/**
 * Komiho (2026-11-06): 紧凑网格的标题叠层 —— 照 Komga LibrarySeriesCard 的 titleInside：
 * 封面底部一条「透明 → 黑 0.7」渐变，白字最多两行。本地 / WebDAV / SMB 网格共用，
 * 调用处传 `Modifier.align(Alignment.BottomCenter).fillMaxWidth()`。
 */
@Composable
private fun GridTitleInside(name: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .zIndex(1f)
            .background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))),
            )
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        Text(
            text = name,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 本地条目封面/图标统一渲染：showCover 开时显示封面缩略图（Coil + 全局 DiskCache），
 *  加载中或取不到封面时回落到文件图标。列表与网格共用，保证两种模式封面行为一致。 */
@Composable
private fun LocalCoverThumb(
    entry: LocalEntry,
    showCover: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp,
) {
    if (showCover) {
        val context = LocalContext.current
        val painter = rememberAsyncImagePainter(
            ImageRequest.Builder(context)
                .data(LocalCoverData(entry.uni, entry.lastModified))
                .build(),
        )
        val state by painter.state.collectAsState()
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            if (state is AsyncImagePainter.State.Success) {
                val image: @Composable () -> Unit = {
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // 目录：缩略图装进文件夹轮廓（传统文件管理器观感）；文件：铺满整个槽。
                if (entry.isDirectory) FolderCoverFrame { image() } else image()
            } else {
                // 加载中 / 取不到封面：只显示普通图标，不套任何装饰。
                LocalCoverFallback(entry, iconSize)
            }
        }
    } else {
        // 关掉封面时也占同样大的槽：否则列表的 leading 会从 40×56 缩成图标本身，
        // 行高跟着变，「有封面 / 没封面」两种状态看起来是两套列表。
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            LocalCoverFallback(entry, iconSize)
        }
    }
}

/** 本地条目回落图标（目录/归档/单图/CBZ 取不到封面，或列表未开封面时显示）。 */
@Composable
private fun LocalCoverFallback(entry: LocalEntry, iconSize: Dp) {
    Icon(
        fileIcon(entry),
        contentDescription = null,
        tint = fileTint(entry),
        modifier = Modifier.size(iconSize),
    )
}

/**
 * Komiho (2026-11-06): 网格选中态的打勾遮罩 —— 照 Komga 书架卡片那套
 * （primary 0.55 半透明盖住封面 + 中央 onPrimary 实心勾）。两种网格格子共用，
 * 保证「有封面 / 无封面」两种形态的选中反馈完全一致。
 */
@Composable
private fun FileSelectionCheckOverlay() {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

/** 无封面网格格子骨架：图标居中的 0.7 比例槽 + 两行居中名称。
 *  本地网格未开封面时与 WebDAV 网格共用（封面形态仅本地有，见 [LocalFileGridItem]）。 */
@Composable
private fun FileGridCell(
    name: String,
    icon: ImageVector,
    iconTint: Color,
    iconSize: Dp,
    clickable: Boolean,
    progressText: String? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .then(
                if (selected) {
                    // 底色 + 2dp 主色描边：网格里格子小、封面杂色多，只靠底色分不清选中与否。
                    Modifier
                        .background(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            RoundedCornerShape(8.dp),
                        )
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                },
            )
            .then(
                if (clickable) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            )
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.7f),
            contentAlignment = Alignment.Center,
        ) {
            if (progressText == null) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
            } else {
                // 无封面时进度紧贴图标下方，作为「图标的一条附注」整体居中；
                // 原来钉在格子左上角，和居中的图标之间隔着一大块空白，看起来像飘出去了。
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (selected) FileSelectionCheckOverlay()
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 网格模式一个格子：封面（开启且已懒加载到）直接显示，否则图标 + 名称。
 *  封面仅在格子挂载（即可见）时解码，离屏自动取消；命中内存缓存即时显示，
 *  因此进入目录/滚动都不会突发解码；列表模式走 [FileRow] + [LocalCoverThumb]（同样复用 Coil 缓存）。
 *  全部展示字段来自 [LocalEntry] 缓存，渲染期零 SAF 调用。 */
@Composable
private fun LocalFileGridItem(
    entry: LocalEntry,
    showCover: Boolean,
    clickable: Boolean,
    progressText: String? = null,
    selected: Boolean = false,
    /** 紧凑网格：标题叠在封面底部（照 Komga LibrarySeriesCard），宽松网格仍显示在封面下方。 */
    titleInside: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    // Komiho (2026-11-06): 网格图标统一 56dp（本地/WebDAV/SMB 同档位）。
    // 此前图片类单图用 40dp，三源不一致；且「显示封面 / 不显示封面」两条分支共用这个值，
    // 保证切换开关时回落图标不跳尺寸。
    val iconSize = 56.dp

    // 未开封面：整体交给共用骨架 [FileGridCell]（自带点击/内边距，clickable=false 避免双重点击）。
    if (!showCover) {
        FileGridCell(
            name = entry.name,
            icon = fileIcon(entry),
            iconTint = fileTint(entry),
            iconSize = iconSize,
            clickable = clickable,
            progressText = progressText,
            selected = selected,
            onLongClick = onLongClick,
            onClick = onClick,
        )
        return
    }

    Column(
        modifier = Modifier
            .then(
                if (selected) {
                    // 底色 + 2dp 主色描边：网格里格子小、封面杂色多，只靠底色分不清选中与否。
                    Modifier
                        .background(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            RoundedCornerShape(8.dp),
                        )
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                },
            )
            .then(
                if (clickable) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            )
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // SY --> Komiho: 本地封面自带 filesDir/komiho_local_covers 缓存（与 Komga 缓存隔离）。
        // 缓存键含 lastModified，文件换封面后自动失效；取不到封面则退回文件图标。
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.7f),
            contentAlignment = Alignment.Center,
        ) {
            if (progressText != null) {
                // zIndex：保证胶囊画在封面之上（Box 内后者优先，封面在胶囊之后组合时会被盖住）。
                GridProgressBadge(progressText, Modifier.align(Alignment.TopStart).zIndex(1f))
            }
            val painter = rememberAsyncImagePainter(
                ImageRequest.Builder(context)
                    .data(LocalCoverData(entry.uni, entry.lastModified))
                    .build(),
            )
            val coverState by painter.state.collectAsState()
            if (coverState is AsyncImagePainter.State.Success) {
                val image: @Composable () -> Unit = {
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // 目录：缩略图装进文件夹轮廓（传统文件管理器观感）；文件：铺满整个槽。
                if (entry.isDirectory) FolderCoverFrame { image() } else image()
            } else {
                // 加载中 / 取不到封面：只显示普通图标，不套任何装饰。
                Icon(
                    fileIcon(entry),
                    contentDescription = null,
                    tint = fileTint(entry),
                    modifier = Modifier.size(iconSize),
                )
            }
            // 进度胶囊带 zIndex(1f)，仍会画在这层遮罩之上。
            if (selected) FileSelectionCheckOverlay()
            if (titleInside) {
                // 紧凑网格：标题叠在封面底部（渐变蒙层 + 白字，与 Komga 一致）。
                GridTitleInside(entry.name, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
        }
        // SY <--
        if (!titleInside) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 本地浏览器显示选项：排序 + 显示模式 + 封面开关 + 每行列数。
 * 复用书架成熟的 [SortItem] / [LibraryDisplayMode] / [SliderItem] / [TabbedDialog]，
 * 选择落地 [StoragePreferences]（即用户要求的「可持久化的设置项」）。
 */
@Composable
private fun LocalBrowseOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    displayMode: LibraryDisplayMode,
    onDisplayModeChange: (LibraryDisplayMode) -> Unit,
    showCover: Boolean,
    onShowCoverChange: (Boolean) -> Unit,
    columnCount: Int,
    onColumnChange: (Int) -> Unit,
    sort: LocalFileSort,
    onSortModeChange: (LocalFileSort) -> Unit,
    showCoverEnabled: Boolean = true,
) {
    if (!expanded) return
    val tabTitles = listOf(
        composeStringResource(R.string.sort_header),
        composeStringResource(R.string.display_mode_header),
    )
    TabbedDialog(onDismissRequest = onDismiss, tabTitles = tabTitles) { page ->
        Column(
            modifier = Modifier
                .padding(vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            when (page) {
                0 -> LocalFileSortBy.entries.forEach { m ->
                    SortItem(
                        label = m.labelText(),
                        sortDescending = if (sort.sortBy == m) sort.descending else null,
                        onClick = {
                            onSortModeChange(
                                if (sort.sortBy == m) sort.copy(descending = !sort.descending)
                                else LocalFileSort(m, m.defaultDescending),
                            )
                        },
                    )
                }
                1 -> {
                    Text(
                        text = "模式",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                    // FlowRow 而不是 Row：三档 chip 在英文 locale 下一行放不下（Comfortable grid
                    // 很长），Row 会把最后一个挤出屏幕。
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 与 Komga 书架同三档：列表 / 紧凑网格 / 宽松网格。
                        // 此前只留了「列表 + 紧凑网格」两项，而且网格样式一律按宽松画
                        //（标题在封面下方），等于紧凑网格这个模式根本没实现。
                        LibraryDisplayMode.entries.forEach { m ->
                            FilterChip(
                                selected = displayMode == m,
                                onClick = { onDisplayModeChange(m) },
                                label = { Text(m.labelText()) },
                            )
                        }
                    }
                    // WebDAV 浏览传 showCoverEnabled=false 隐藏封面开关（防服务器风控）。
                    if (showCoverEnabled) {
                        CheckboxItem(
                            label = composeStringResource(R.string.local_browse_cover),
                            checked = showCover,
                            onClick = { onShowCoverChange(!showCover) },
                        )
                    }
                    if (displayMode != LibraryDisplayMode.List) {
                        Spacer(Modifier.height(8.dp))
                        SliderItem(
                            value = columnCount,
                            valueRange = 0..10,
                            label = composeStringResource(R.string.pref_library_columns),
                            valueString = if (columnCount > 0) {
                                columnCount.toString()
                            } else {
                                composeStringResource(R.string.label_auto)
                            },
                            onChange = onColumnChange,
                        )
                    }
                }
            }
        }
    }
}

// SY --> Komiho: 本地封面的解码与缓存已迁入 LocalCoverFetcher（自带 filesDir 缓存，
// 与 Komga 缓存隔离）；这里不再保留手写解码和进程内 bitmap 缓存。
// SY <--

/**
 * 打开一个本地条目（目录/归档/epub）为「一本」：按 LocalSource 约定建一条
 * 不进书架（favorite=false）的临时 Manga+Chapter。manga.url / chapter.url 统一为
 * 真实绝对路径（canonical），使 SAF 与全权限（MANAGE）两种模式对同一物理文件得到相同标识，
 * 书签/历史即可互认。再启动现有 [ReaderActivity]，reader 本地管线按 chapter.url 定位文件并解码，
 * Lanczos 等增强随 reader 自带。失败时在 UI 提示原因。
 */
private suspend fun openLocalFile(
    context: android.content.Context,
    file: UniFile,
    relPath: String,
    // Komiho: 散图目录里被点开的那张图片名。有值时阅读器直接定位到该图，
    // 不再从目录第 1 页开始（用户反馈：点 79 却从 01 开始读）。
    startImageName: String? = null,
) {
    // SY --> Komiho: 诊断——本地打开入口日志（与 [openWebDavTestFile]/[openSmbFile] 同口径）。
    eu.kanade.tachiyomi.diagnostic.DiagLog.i(
        "LocalOpen",
        "打开文件 relPath=$relPath uri=${file.uri} startImage=$startImageName",
    )
    // SY <--
    try {
        val (mangaId, chapterId, initialPage) = withContext(Dispatchers.IO) {
            val fs = Injekt.get<LocalSourceFileSystem>()
            // 真实绝对路径（canonical）：同一物理文件在 SAF 与全权限（MANAGE）两种模式下路径一致，
            // 作为 manga.url / chapter.url 即可让书签/历史跨模式互认。
            val canonicalFile = fs.realPathOf(file)
                ?: throw Exception(context.getString(R.string.file_not_found, relPath))
            val isArchive = file.isLocalBook()
            // 系列目录口径统一为「条目所在的那一级容器」：归档/epub 取该文件的父目录；
            // 散图目录取**自身的父目录** —— 当前目录即一卷，父目录下的兄弟目录是其它卷，
            // 这样读完当前卷才能自动续到下一卷（issue #2：「阅读文件夹中的图片时也能跳转到下一文件夹」）。
            // 父目录解析不到（例如散图就在浏览根）时退回自身，保持原行为。
            val seriesDir = if (isArchive) {
                canonicalFile.substringBeforeLast('/')
            } else {
                canonicalFile.substringBeforeLast('/', "")
                    .takeIf { it.isNotBlank() && fs.resolveUnderBase(it) != null }
                    ?: canonicalFile
            }
            // manga.url = 系列目录的真实绝对路径（全局唯一，且跨模式稳定）。
            val mangaUrl = seriesDir
            val seriesTitle = seriesDir.substringAfterLast('/').ifEmpty { file.name.orEmpty() }
            // 标题取「系列（父目录）名」而非具体卷名：同系列复用同一 manga 时，阅读器左上角稳定显示系列名。
            val title = seriesTitle
            // 当前系列目录的 UniFile（扫描兄弟章节用）；解析失败即文件不在当前根下。
            val bookDirUni = fs.resolveUnderBase(seriesDir)
                ?: throw Exception(context.getString(R.string.series_dir_not_found, seriesDir))
            // 散图：被点开那张图在「目录内自然序图片列表」中的下标 → 阅读器初始页。
            // 判据与排序必须和 DirectoryPageLoader 完全一致（isImage + 自然序），否则会错页。
            val startPage = if (!isArchive && startImageName != null) {
                fs.resolveUnderBase(canonicalFile)
                    ?.listFiles()
                    ?.filter { !it.isDirectory && ImageUtil.isImage(it.name) { it.openInputStream() } }
                    ?.sortedWith { a, b ->
                        a.name.orEmpty().compareToNaturalPinyin(b.name.orEmpty())
                    }
                    ?.indexOfFirst { it.name == startImageName }
                    ?.takeIf { it >= 0 }
            } else {
                null
            }
            val mangaRepo = Injekt.get<MangaRepository>()
            val chapterRepo = Injekt.get<ChapterRepository>()
            val manga = mangaRepo.getMangaByUrlAndSourceId(mangaUrl, LocalSource.ID)
                ?: mangaRepo.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = LocalSource.ID,
                            url = mangaUrl,
                            ogTitle = title,
                            favorite = false,
                            chapterFlags = Manga.CHAPTER_SORTING_NUMBER,
                        ),
                    ),
                ).first()
            // 修正旧数据：早期版本把归档名写入了标题，复用同一 manga 时不再回写，
            // 这里若发现不一致直接更新，保证左上角始终显示系列（父目录）名。
            if (manga.ogTitle != title) {
                mangaRepo.update(MangaUpdate(id = manga.id!!, title = title))
            }
            // Komiho (2026-11-06): 文件身份（归档/PDF 才有；散图目录不支持进度显示）。
            // 先按 content_key 找「同一个文件」的旧记录：改名/移动后 url 变、key 不变，
            // 复用旧 chapter 才能把进度与历史带过来 —— 否则会新建一条进度为 0 的，
            // 列表读旧记录、阅读写新记录，同 key 两条数据各说各话。
            val contentKey = if (file.isLocalBook()) {
                FileIdentity.of(file.length(), file.lastModified())
            } else {
                null
            }
            eu.kanade.tachiyomi.diagnostic.DiagLog.i(
                "LocalOpen",
                "身份 size=${file.length()} mtime=${file.lastModified()} key=$contentKey",
            )
            if (contentKey != null) {
                val existing = runCatching { chapterRepo.getChapterByContentKey(contentKey) }.getOrNull()
                if (existing != null && (existing.url != canonicalFile || existing.mangaId != manga.id!!)) {
                    // 新路径下若已经有一条**别的**记录（复制出来的副本、或此前扫过同一路径），
                    // 就不要把旧记录改指过来 —— 否则历史/书签里的老条目会跳到这个副本上。
                    val taken = runCatching {
                        chapterRepo.getChapterByUrlAndMangaId(canonicalFile, manga.id!!)
                    }.getOrNull()
                    if (taken == null || taken.id == existing.id) {
                        chapterRepo.update(
                            ChapterUpdate(id = existing.id, mangaId = manga.id, url = canonicalFile),
                        )
                        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
                            "LocalOpen",
                            "按文件身份复用章节 id=${existing.id} from=${existing.url} key=$contentKey",
                        )
                    }
                }
            }
            val chapter = if (file.isLocalBook()) {
                // 归档/epub：把同目录所有归档/epub 都建成章节（去重），使阅读器能自动加载下一章。
                // 章节 url 用真实绝对路径（与 manga.url 同源），翻完当前卷自动续到下一卷。
                val archiveSiblings = bookDirUni.listFiles().orEmpty().toList()
                    .filter { it.isLocalBook() }
                    .sortedWith { a, b ->
                        a.name.orEmpty().compareToNaturalPinyin(b.name.orEmpty())
                    }
                // Komiho: 章节号按自然序兜底 —— s1_01/s2_01 会被 ChapterRecognition 抹掉季标记撞成
                // 同一个 1.0，按编号排序会把「下一章」变乱（见 ChapterNumbering）。
                val archiveNumbers = ChapterNumbering.assign(
                    archiveSiblings.map { it.name.orEmpty() },
                    seriesTitle,
                )
                archiveSiblings.forEachIndexed { idx, sib ->
                    val url = fs.realPathOf(sib) ?: "$seriesDir/${sib.name}"
                    // Komiho (2026-11-07): 建章节时就写文件身份（content_key）。
                    // 续卷是阅读器内部切章，不会再回到这里；而文件浏览器的进度是**按
                    // content_key 批量查**的 —— 以前只给「当前打开的那一卷」补 key，
                    // 于是从第 1 卷顺序看到第 5 卷后，列表里只有第 1 卷显示进度。
                    val sibKey = FileIdentity.of(sib.length(), sib.lastModified())
                    val existing = chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!)
                    if (existing == null) {
                        chapterRepo.addAll(
                            listOf(
                                Chapter.create().copy(
                                    mangaId = manga.id!!,
                                    url = url,
                                    name = sib.nameWithoutExtension ?: sib.name.orEmpty(),
                                    chapterNumber = archiveNumbers[idx],
                                    dateUpload = sib.lastModified(),
                                    contentKey = sibKey,
                                ),
                            ),
                        )
                    } else {
                        // 已存在：把旧编号纠正过来，否则老库里的错序会一直保留
                        syncChapterNumber(chapterRepo, url, manga.id!!, archiveNumbers[idx])
                        // 已存在：旧版曾把 pdf 当散图目录、章节名错置成父文件夹名，纠正回文件名
                        syncChapterName(chapterRepo, url, manga.id!!, sib.nameWithoutExtension ?: sib.name.orEmpty())
                        // 老数据补 key：升级前建的章节 content_key 为空，顺序续读同样看不到进度。
                        if (sibKey != null && existing.contentKey != sibKey) {
                            existing.id?.let { chapterRepo.updateChapterContentKey(it, sibKey) }
                        }
                    }
                }
                chapterRepo.getChapterByUrlAndMangaId(canonicalFile, manga.id!!)
                    ?: error(context.getString(R.string.chapter_not_written, canonicalFile))
            } else {
                // 散图目录：把系列目录（= 当前目录的父目录）下所有子目录（卷）都建成章节，
                // 使翻完当前卷自动续到下一卷（issue #2）；章节 url 用真实绝对路径。
                // 当前打开的目录本身就是其中一章，正常无需保底。
                val dirSiblings = bookDirUni.listFiles().orEmpty().toList()
                    .filter { it.isDirectory }
                    .sortedWith { a, b ->
                        a.name.orEmpty().compareToNaturalPinyin(b.name.orEmpty())
                    }
                val dirNumbers = ChapterNumbering.assign(
                    dirSiblings.map { it.name.orEmpty() },
                    seriesTitle,
                )
                dirSiblings.forEachIndexed { idx, sib ->
                    val url = fs.realPathOf(sib) ?: "$seriesDir/${sib.name}"
                    if (chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!) == null) {
                        chapterRepo.addAll(
                            listOf(
                                Chapter.create().copy(
                                    mangaId = manga.id!!,
                                    url = url,
                                    name = sib.nameWithoutExtension ?: sib.name.orEmpty(),
                                    chapterNumber = dirNumbers[idx],
                                    dateUpload = sib.lastModified(),
                                ),
                            ),
                        )
                    } else {
                        // 已存在：把旧编号纠正过来，否则老库里的错序会一直保留
                        syncChapterNumber(chapterRepo, url, manga.id!!, dirNumbers[idx])
                    }
                }
                // 保底：当前目录若未被兄弟扫描覆盖（如无子目录的叶子散图目录），
                // 仍保留为单章节，避免读不了当前图。
                chapterRepo.getChapterByUrlAndMangaId(canonicalFile, manga.id!!)
                    ?: chapterRepo.addAll(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id!!,
                                url = canonicalFile,
                                name = title,
                                chapterNumber = 1.0,
                            ),
                        ),
                    ).first()
            }
            // Komiho (2026-11-06): 归档/PDF 的 startPage 恒为 null，这里兜底成章节自身进度 ——
            // 否则 ChapterLoader 会因「已读章节」跳过 last_page_read（要求
            // !read || preserveReadingPosition || page != null），从文件入口进来就从第 1 页开始，
            // 而历史入口因为显式传了 lastPageRead 才正常。`page != null` 同时让该守卫放行。
            // 新建的章节也要补上身份，否则下次打开还是查不到（老库渐进补齐）。
            if (contentKey != null && chapter.contentKey != contentKey) {
                chapterRepo.updateChapterContentKey(chapter.id!!, contentKey)
            }
            Triple(manga.id!!, chapter.id!!.toLong(), startPage ?: chapter.lastPageRead.toInt())
        }
        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "LocalOpen",
            "启动阅读器 manga=$mangaId chapter=$chapterId page=$initialPage",
        )
        context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId, initialPage))
    } catch (e: Throwable) {
        eu.kanade.tachiyomi.diagnostic.DiagLog.e("LocalOpen", "打开文件失败 relPath=$relPath", e)
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.open_failed, e.message),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}


// SY: WebDAV 目录的 href 普遍带尾斜杠（如 /dav/Comics/），resolveHref 原样保留 →
// 直接 substringAfterLast('/') 会取到空串，恢复出来的面包屑按钮「无文字但能点」（URL 仍有效）。
// 面包屑显示名统一走这里：先去掉尾斜杠再取末段、再 URL 解码，都取不到才回退完整路径。
// SY -->
private fun webDavCrumbName(url: String): String {
    val trimmed = url.trimEnd('/')
    val raw = trimmed.substringAfterLast('/')
    val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrNull()
    return decoded?.takeIf { it.isNotBlank() } ?: raw.takeIf { it.isNotBlank() } ?: trimmed
}
// SY <--

/** 进入 WebDAV 目录时预生成封面的条目上限（约一两屏）。目录封面每张都要一次 PROPFIND
 *  （见 WebDavCoverCache.generateFromDirectory）+ 首图 GET；对整个大目录（几百项）全量入队
 *  会以 400ms/张的节奏持续数分钟占满连接、拖慢其它加载。其余条目随滚动到可见时由行触发。 */
private const val WEBDAV_COVER_PREFETCH_LIMIT = 12

/** 进入 115 目录时预生成封面的条目上限。115 频控严格（770004），封面串行 600ms/张，
 * 数量太多会与列表请求抢配额，故取小值（约 2~3 秒），其余随滚动可见触发。 */
private const val CLOUD115_COVER_PREFETCH_LIMIT = 4

/** WebDAV 浏览页（Phase4 全局首页形态）：挂在 Browse tab 下，连接由顶栏来源按钮决定。
 *  UI 与本地文件浏览器同一套「列表模式」：面包屑（可点快速跳层）+ 列表/紧凑网格 +
 *  排序/显示选项（Tune）。显示模式/排序/列数为独立偏好（webdav_browse_*），不与本地浏览互串；
 *  为防 WebDAV 服务器风控：不提供封面缩略图，也不提供手输 URL 入口。 */
@Composable
private fun WebDavBrowsePane(
    conn: WebDavConnection,
    onOpenFile: (fileUrl: String) -> Unit,
    // SY: 历史/书签「打开文件位置」跳转请求（目标目录的完整 URL，须在当前连接 baseUrl 之下）。
    navRequest: String? = null,
    onNavConsumed: () -> Unit = {},
) {
    val prefs = remember { Injekt.get<StoragePreferences>() }
    val dirBrowseFailed = composeStringResource(R.string.dir_browse_failed)

    // 显示模式 / 排序 / 列数：独立于本地浏览的偏好键持久化（用户要求「仅限当前模块」）。
    var displayMode by remember { mutableStateOf(LibraryDisplayMode.fromPref(prefs.webdavBrowseDisplayMode.get())) }
    var sort by remember { mutableStateOf(LocalFileSort.fromPref(prefs.webdavBrowseSort.get())) }
    var columnCount by remember { mutableStateOf(prefs.webdavBrowseColumns.get()) }
    // SY --> Komiho (2026-10-13, issue #7): 「显示封面」开关回到选项菜单（与本地/SMB 同语义）——
    // 一个布尔同时管归档封面与文件夹封面（目录内第一个归档的首图，见
    // WebDavCoverCache.generateFromDirectory）；关则全部回落默认图标，浏览器侧不发请求。
    // 「封面拉取并发数」（设置-高级）只影响速度，不再承担可见性职责。
    var showCover by remember { mutableStateOf(prefs.webdavBrowseShowCover.get()) }
    // SY <--
    var showOptions by remember { mutableStateOf(false) }
    // SY --> Komiho: 文件浏览器顶部搜索（范围 = 当前目录，便于在数百子目录中快速定位）。
    var searchQuery by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var searchRecursive by remember { mutableStateOf(false) }
    val searchResults = remember { mutableStateListOf<WebDavEntry>() }
    var searchScanning by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    // SY <--

    // 面包屑栈：(显示名, 目录 URL)，首元素恒为根（连接名 / host）。与本地浏览的 stack 同构，
    // 但存 URL 而非段名——WebDAV 路径带 % 编码，按段名重拼会有编码往返问题。
    val rootLabel = remember(conn.id) {
        conn.name.ifBlank {
            runCatching { java.net.URI(conn.baseUrl).host }.getOrNull() ?: "WebDAV"
        }
    }
    var trail by remember(conn.id) {
        // SY: 恢复该连接最后访问的目录（切来源/切 tab/重启后不重置到根目录）。
        // 只存 URL 栈（显示名从 URL 尾段解码重建）；不匹配当前连接 baseUrl 的记录丢弃。
        val savedUrls = prefs.webdavBrowseLastPaths.get()
            .lines()
            .firstOrNull { it.substringBefore(' ') == conn.id }
            ?.substringAfter(' ', "")
            ?.split('\u001F')
            ?.filter { it.startsWith(conn.baseUrl) && it.length > conn.baseUrl.length }
            .orEmpty()
        mutableStateOf(
            listOf(rootLabel to conn.baseUrl) + savedUrls.map { url -> webDavCrumbName(url) to url },
        )
    }
    val dirUrl = trail.last().second

    // Komiho: 滚动状态提到面板级 + 按目录记忆 —— 列目录会先 loading，列表离开组合，状态
    // 建在下面分支里就会连同位置一起丢掉（返回上级 / 从阅读器回来都从最上面开始）。
    val browseListState = rememberLazyListState()
    val browseGridState = rememberLazyGridState()
    val scrollKey = remember(conn.id, dirUrl) { "webdav:${conn.id}|$dirUrl" }

    fun rememberScrollPosition() {
        remoteBrowseScrollMemory[scrollKey] = if (displayMode == LibraryDisplayMode.List) {
            browseListState.firstVisibleItemIndex to browseListState.firstVisibleItemScrollOffset
        } else {
            browseGridState.firstVisibleItemIndex to browseGridState.firstVisibleItemScrollOffset
        }
    }

    /** 目录跳转统一入口：离开当前目录前先记下滚动位置。 */
    fun navigateTo(newTrail: List<Pair<String, String>>) {
        if (newTrail != trail) rememberScrollPosition()
        trail = newTrail
    }

    // SY: 历史/书签「打开文件位置」跳转消费——从 baseUrl 逐段重建路径栈定位到目标目录。
    // 目标不在当前连接之下（理论不会发生，路由层已按连接选择来源）时忽略；目录已被移走时
    // PROPFIND 报错，面包屑可跳回。
    LaunchedEffect(navRequest) {
        val target = navRequest ?: return@LaunchedEffect
        onNavConsumed()
        if (!target.startsWith(conn.baseUrl)) return@LaunchedEffect
        var acc = conn.baseUrl.trimEnd('/')
        val urls = target.removePrefix(conn.baseUrl).trim('/').split('/')
            .filter { it.isNotBlank() }
            .map { seg -> acc = "$acc/$seg"; acc }
        navigateTo(listOf(rootLabel to conn.baseUrl) + urls.map { url -> webDavCrumbName(url) to url })
    }

    // SY: 目录变化即记忆（按连接一行存储，其余连接记录保留）。
    LaunchedEffect(trail) {
        val saved = trail.drop(1).joinToString("\u001F") { it.second }
        prefs.webdavBrowseLastPaths.set(
            prefs.webdavBrowseLastPaths.get()
                .lines()
                .filter { it.isNotBlank() && it.substringBefore(' ') != conn.id }
                .plus(if (saved.isEmpty()) null else "${conn.id} $saved")
                .filterNotNull()
                .joinToString("\n"),
        )
    }
    // SY <--

    var entries by remember { mutableStateOf<List<WebDavEntry>>(emptyList()) }
    // Komiho (2026-11-07): 订阅 chapters 表刷新进度（见 LocalFileBrowser 同名注释）。
    val progressLifecycle = LocalLifecycleOwner.current.lifecycle
    // Komiho (2026-11-06): 归档/PDF 的阅读进度（62/166）。散图目录、图片、目录不显示。
    // WebDAV 的 size/mtime 来自 PROPFIND，零额外请求。
    val fileProgress by produceState<Map<String, tachiyomi.domain.chapter.model.ChapterProgress>>(
        initialValue = emptyMap(),
        key1 = entries,
    ) {
        val queries = entries.filter { !it.isDir && it.isArchive }.map {
            FileProgressQuery(
                name = it.name,
                size = it.size,
                mtime = it.lastModified,
                // 与 openWebDavTestFile 写入的章节 url 同源（webdav://connId/<完整 URL>）。
                chapterUrl = WebDavConnectionStore.toChapterUrl(conn.id, it.url),
            )
        }
        if (queries.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        val keyToName = HashMap<String, String>(queries.size)
        val urlToName = HashMap<String, String>(queries.size)
        for (q in queries) {
            FileIdentity.of(q.size, q.mtime)?.let { key ->
                if (!keyToName.containsKey(key)) keyToName[key] = q.name
            }
            if (q.chapterUrl.isNotBlank()) urlToName[q.chapterUrl] = q.name
        }
        progressLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Injekt.get<ChapterRepository>()
                .getChapterProgressFlow(keyToName.keys.toList(), urlToName.keys.toList())
                .collect { rows -> value = mapProgressRows(rows, keyToName, urlToName) }
        }
    }
    val progressReadLabel = composeStringResource(R.string.book_status_read)
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    // 目录变化（下钻/面包屑跳层/返回）或重试时自动重载。
    LaunchedEffect(dirUrl, retryTick) {
        loading = true
        errorText = null
        try {
            entries = WebDavPropfind.list(conn, dirUrl)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // SY: 目录被 navRequest 重切时 LaunchedEffect 会取消当前 job，propind 改用 await() 后
            // 这里会收到 CancellationException；不算错误，不显示，直接抛回。
            throw e
        } catch (e: Throwable) {
            errorText = e.message ?: dirBrowseFailed
        }
        loading = false
    }

    // Komiho: 目录加载完成后再恢复该目录上次的滚动位置（空列表上 scrollToItem 不生效）。
    LaunchedEffect(scrollKey, loading, displayMode) {
        if (loading) return@LaunchedEffect
        val saved = remoteBrowseScrollMemory[scrollKey]
        val index = saved?.first ?: 0
        val offset = saved?.second ?: 0
        if (displayMode == LibraryDisplayMode.List) {
            browseListState.scrollToItem(index, offset)
        } else {
            browseGridState.scrollToItem(index, offset)
        }
    }

    // SY --> Komiho: 「搜索下级目录」开启时，BFS 递归遍历当前目录子树，命中项流式回传。防抖 300ms。
    LaunchedEffect(searchActive, searchRecursive, searchQuery) {
        if (searchActive && searchRecursive && searchQuery.isNotBlank()) {
            delay(300)
            if (!(searchActive && searchRecursive && searchQuery.isNotBlank())) return@LaunchedEffect
            searchResults.clear()
            searchScanning = true
            try {
                val collected = AtomicInteger(0)
                val sink: suspend (WebDavEntry) -> Unit = { e ->
                    withContext(Dispatchers.Main.immediate) { searchResults.add(e) }
                }
                withContext(Dispatchers.IO) {
                    searchWebDavRecursive(conn, dirUrl, searchQuery, sink, collected)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "[WebDav搜索] 递归扫描中断: ${e.message}" }
            } finally {
                searchScanning = false
            }
        } else {
            searchResults.clear()
            searchScanning = false
        }
    }
    // SY <--

    // 返回键回上一层；已在根目录时不拦截（交还外层）。
    BackHandler(enabled = trail.size > 1) {
        navigateTo(trail.dropLast(1))
    }

    // 统一点击行为：目录 → 压栈下钻；归档 → 打开（同目录归档自动建为章节续读）。
    val onItemOpen: (WebDavEntry) -> Unit = { e ->
        if (e.isDir) navigateTo(trail + (e.name to e.url)) else onOpenFile(e.url)
    }

    // SY --> Komiho: 递归搜索结果点击：目录→跳进该子目录；归档/图片→直接打开（按真实 URL 定位）。
    val onSearchItemOpen: (WebDavEntry) -> Unit = { e ->
        if (e.isDir) {
            var acc = conn.baseUrl.trimEnd('/')
            val urls = e.url.removePrefix(conn.baseUrl).trim('/').split('/')
                .filter { it.isNotBlank() }
                .map { seg -> acc = "$acc/$seg"; acc }
            navigateTo(listOf(rootLabel to conn.baseUrl) + urls.map { url -> webDavCrumbName(url) to url })
        } else {
            onOpenFile(e.url)
        }
        searchActive = false
        searchQuery = ""
        searchRecursive = false
    }

    // 只显示目录 + 可读归档（与本地浏览「过滤不可读文件」口径一致），排序走本地同款排序器。
    // SY --> Komiho: 顶部搜索激活时，在当前目录范围内按名称（不区分大小写）进一步过滤。
    val visible = remember(entries, sort, searchQuery) {
        entries
            .filter { it.isDir || it.isArchive || it.isImage }
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
            .sortedWith(webDavEntryComparator(sort))
    }
    // SY <--

    // SY --> Komiho: 递归搜索开启且有关键词时，列表改为展示递归命中结果；否则维持当前目录视图。
    val showRecursive = searchActive && searchRecursive && searchQuery.isNotBlank()
    val displayList = if (showRecursive) searchResults else visible
    // SY --> Komiho: 进入目录即对当前目录的 目录/归档 条目启动封面生成——不再只依赖逐行可见时才触发
    // （用户反馈「进目录没启动封面生成」）。是否发请求由「显示封面」开关决定（关则整个 effect 直接
    // 返回，浏览器侧零请求）；并发上限/最小间隔由「封面拉取并发」档位与限流队列决定（打开章节的
    // 生成不受开关影响）；递归搜索结果不预生成。
    val coverContext = LocalContext.current
    // 进入目录先自增「目录代号」——remember 在本次组合中先于 LazyColumn 子项执行，保证行组合
    // （coverForDisplay）拿到的就是新代号；于是上一目录尚未执行的任务作废（最新目录优先）。
    val dirEpoch = remember(displayList, showRecursive) {
        if (showRecursive) WebDavCoverCache.currentEpoch() else WebDavCoverCache.beginDirectory()
    }
    LaunchedEffect(displayList, showRecursive, dirEpoch, showCover) {
        if (showRecursive || !showCover) return@LaunchedEffect
        // 只预生成前 [WEBDAV_COVER_PREFETCH_LIMIT] 个 目录/归档 条目（约一两屏），避免对
        // 整个大目录全量入队把连接占满（目录封面每张一次 PROPFIND + 首图 GET）。其余条目
        // 随滚动到可见时由行自身触发（WebDavCoverThumb → coverForDisplay）。
        var enqueued = 0
        for (e in displayList) {
            if (enqueued >= WEBDAV_COVER_PREFETCH_LIMIT) break
            if (e.isDir || e.isArchive) {
                val base = if (e.isDir) e.url.trimEnd('/') else e.url
                val chapterUrl = WebDavConnectionStore.toChapterUrl(conn.id, base) + if (e.isDir) "/" else ""
                WebDavCoverCache.generateAsync(coverContext, chapterUrl, startDelayMs = 0L, epoch = dirEpoch)
                enqueued++
            }
        }
    }
    // SY <--
    val onOpenItem: (WebDavEntry) -> Unit =
        if (showRecursive) {
            onSearchItemOpen
        } else { e ->
            onItemOpen(e)
            if (searchActive) {
                searchActive = false
                searchQuery = ""
                searchRecursive = false
            }
        }
    // SY <--

    Column(Modifier.fillMaxSize()) {
        // SY --> Komiho: 顶部搜索激活时显示搜索框（范围=当前目录），否则显示面包屑 + 搜索/Tune 按钮。
        if (searchActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = composeStringResource(R.string.cd_close_search),
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocus),
                    placeholder = { Text(composeStringResource(R.string.search_current_dir_hint)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = composeStringResource(R.string.cd_close_search),
                                )
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = searchRecursive,
                    onCheckedChange = { searchRecursive = it },
                )
                Text(
                    text = composeStringResource(R.string.search_subdir),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable(onClick = { searchRecursive = !searchRecursive }),
                )
            }
            LaunchedEffect(searchActive) { if (searchActive) searchFocus.requestFocus() }
        } else {
        // 顶栏：面包屑（可点跳层）+ 显示选项 Tune 按钮（与本地浏览一致）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trail.forEachIndexed { index, (name, _) ->
                    if (index > 0) {
                        Text(
                            text = "/",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // SY: 同本地浏览——面包屑要「X/XX/XXX」紧凑结构，清掉 TextButton 默认内边距。
                    TextButton(
                        onClick = { navigateTo(trail.take(index + 1)) },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                }
            }
            IconButton(onClick = { searchActive = true }) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = composeStringResource(R.string.cd_search),
                )
            }
            IconButton(onClick = { showOptions = true }) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = composeStringResource(R.string.display_mode_header),
                )
            }
        }
        // SY <--

        }

        // 列目录内容（空目录提示已按要求去掉：非加载、无错误且无条目时留白）。
        // 递归搜索进行中：顶部细进度条（不遮挡已流式出现的命中项）。
        if (showRecursive && searchScanning) {
            if (EinkMotion.isAnimationOff) {
                LinearProgressIndicator(progress = { 0.25f }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        when {
            // 递归搜索进行中：优先于 loading 展示，避免误显「正在连接」。
            showRecursive && searchScanning && displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = composeStringResource(R.string.searching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff) }
            errorText != null -> Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    composeStringResource(R.string.load_failed, errorText.orEmpty()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { retryTick++ }) { Text(composeStringResource(R.string.retry)) }
            }
            displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (showRecursive) {
                    Text(
                        text = composeStringResource(R.string.no_match_results),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            displayMode == LibraryDisplayMode.List -> {
                LazyColumn(state = browseListState, modifier = Modifier.fillMaxSize()) {
                    items(displayList, key = { it.url }) { e ->
                        WebDavFileRow(
                        conn = conn,
                        entry = e,
                        showCover = showCover,
                        progressText = listProgressLabel(fileProgress[e.name], progressReadLabel),
                        onOpen = { onOpenItem(e) },
                    )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            else -> {
                // 与本地/ Komga 书架同口径：紧凑 96dp / 4 / 6（标题叠封面内），宽松 128dp / 8 / 12。
                val isCompact = displayMode == LibraryDisplayMode.CompactGrid
                val adaptiveMin = if (isCompact) 96.dp else 128.dp
                val hSpace = if (isCompact) 4.dp else 8.dp
                val vSpace = if (isCompact) 6.dp else 12.dp
                val cells = if (columnCount > 0) GridCells.Fixed(columnCount) else GridCells.Adaptive(minSize = adaptiveMin)
                LazyVerticalGrid(
                    state = browseGridState,
                    columns = cells,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(hSpace),
                    verticalArrangement = Arrangement.spacedBy(vSpace),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(displayList, key = { it.url }) { e ->
                        WebDavGridItem(
                        conn = conn,
                        entry = e,
                        showCover = showCover,
                        titleInside = isCompact,
                        progressText = gridProgressLabel(fileProgress[e.name], progressReadLabel),
                        onClick = { onOpenItem(e) },
                    )
                    }
                }
            }
        }
    }

    LocalBrowseOptionsMenu(
        expanded = showOptions,
        onDismiss = { showOptions = false },
        displayMode = displayMode,
        onDisplayModeChange = { displayMode = it; prefs.webdavBrowseDisplayMode.set(it.prefValue) },
        showCover = showCover,
        onShowCoverChange = { showCover = it; prefs.webdavBrowseShowCover.set(it) },
        showCoverEnabled = true,
        columnCount = columnCount,
        onColumnChange = { columnCount = it; prefs.webdavBrowseColumns.set(it) },
        sort = sort,
        onSortModeChange = { sort = it; prefs.webdavBrowseSort.set(it.toPref()) },
    )
}

/** WebDAV 列表模式一行：与本地 [FileRow] 共用 [FileListRow] 骨架与图标语义；showCover 开时显示封面。 */
@Composable
private fun WebDavFileRow(
    conn: WebDavConnection,
    entry: WebDavEntry,
    showCover: Boolean,
    progressText: String? = null,
    onOpen: () -> Unit,
) {
    FileListRow(name = entry.name, clickable = true, progressText = progressText, onOpen = onOpen) {
        WebDavCoverThumb(
            conn = conn,
            entry = entry,
            showCover = showCover,
            modifier = Modifier.size(width = 40.dp, height = 56.dp),
            iconSize = 24.dp,
        )
    }
}

/** WebDAV 网格模式一格：未开封面与本地网格未开形态一致（图标居中 + 两行名称）；开封面形态同本地网格。 */
@Composable
private fun WebDavGridItem(
    conn: WebDavConnection,
    entry: WebDavEntry,
    showCover: Boolean,
    progressText: String? = null,
    /** 紧凑网格：标题叠在封面底部（照 Komga LibrarySeriesCard）。 */
    titleInside: Boolean = false,
    onClick: () -> Unit,
) {
    if (!showCover) {
        FileGridCell(
            name = entry.name,
            icon = fileKindIcon(entry.isDir, entry.isArchive, entry.isImage),
            iconTint = fileKindTint(entry.isDir, entry.isArchive),
            iconSize = 56.dp,
            clickable = true,
            progressText = progressText,
            onClick = onClick,
        )
        return
    }
    val iconSize = 56.dp
    Column(
        modifier = Modifier.clickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.7f),
            contentAlignment = Alignment.Center,
        ) {
            WebDavCoverThumb(
                conn = conn,
                entry = entry,
                showCover = true,
                modifier = Modifier.fillMaxSize(),
                iconSize = iconSize,
            )
            if (progressText != null) {
                // zIndex：保证胶囊画在封面之上（Box 内后者优先，封面在胶囊之后组合时会被盖住）。
                GridProgressBadge(progressText, Modifier.align(Alignment.TopStart).zIndex(1f))
            }
            if (titleInside) {
                GridTitleInside(entry.name, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
        }
        if (!titleInside) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** WebDAV 条目封面渲染：仅归档/目录取封面（单图回落图标，避免逐图 GET）。
 *  封面复用 WebDavCoverCache 缓存（键 = 章节 URL，与阅读器打开同键，历史/浏览互通）；
 *  「显示封面」开关关时 coverForDisplay 恒 null，仅显示图标不发请求；目录条目走
 *  「散图优先 → 目录内第一个归档首图」回落（issue #7）。
 *  coverTick 为重组 key：列表补拉落盘完成即上屏。 */
@Composable
private fun WebDavCoverThumb(
    conn: WebDavConnection,
    entry: WebDavEntry,
    showCover: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp,
) {
    val icon: @Composable () -> Unit = {
        Icon(
            fileKindIcon(entry.isDir, entry.isArchive, entry.isImage),
            contentDescription = null,
            tint = fileKindTint(entry.isDir, entry.isArchive),
            modifier = Modifier.size(iconSize),
        )
    }
    // 所有回落路径都包进同一个尺寸的槽：列表的 leading 必须与「有封面」时一样宽，
    // 否则关封面/取不到封面时行高会跳，看起来像两套列表。
    val fallbackBox: @Composable () -> Unit = {
        Box(modifier = modifier, contentAlignment = Alignment.Center) { icon() }
    }
    if (!showCover || !(entry.isArchive || entry.isDir)) {
        fallbackBox()
        return
    }
    val context = LocalContext.current
    val coverTick by WebDavCoverCache.coverTick.collectAsState()
    val chapterUrl = remember(entry.url, entry.isDir) {
        // 目录章节以尾斜杠标识；先剥掉 PROPFIND href 可能自带的尾斜杠再补一个，避免「//」。
        val base = if (entry.isDir) entry.url.trimEnd('/') else entry.url
        WebDavConnectionStore.toChapterUrl(conn.id, base) + if (entry.isDir) "/" else ""
    }
    val cover = remember(chapterUrl, coverTick) {
        // 展示用封面：命中缓存直接显示；缺失时按「当前目录代号」入队生成（过期任务作废）。
        // 归档与目录条目都由同一个「显示封面」开关控制（本地/SMB 同语义）。
        WebDavCoverCache.coverForDisplay(context, chapterUrl, showCover)
    }
    if (cover == null) {
        fallbackBox()
        return
    }
    val painter = rememberAsyncImagePainter(ImageRequest.Builder(context).data(cover).build())
    val state by painter.state.collectAsState()
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (state is AsyncImagePainter.State.Success) {
            val image: @Composable () -> Unit = {
                Image(
                    painter = painter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // 目录：缩略图装进文件夹轮廓；文件：铺满整个槽。
            if (entry.isDir) FolderCoverFrame { image() } else image()
        } else {
            // 加载中 / 取不到封面：只显示普通图标，不套任何装饰。
            icon()
        }
    }
}

/** WebDAV 条目排序：目录恒置顶，再按所选字段/方向（与本地浏览同一套 [LocalFileSort]/[LocalFileSortBy]）。 */
private fun webDavEntryComparator(sort: LocalFileSort): Comparator<WebDavEntry> {
    val dirFirst = compareBy<WebDavEntry> { !it.isDir }
    val field: Comparator<WebDavEntry> = when (sort.sortBy) {
        // SY: 名称改自然排序（Chapter2 < Chapter10），与 Komga 书列表 / 阅读器页序同一口径。
        LocalFileSortBy.Name -> Comparator<WebDavEntry> { a, b -> a.name.compareToNaturalPinyin(b.name) }
        LocalFileSortBy.DateModified -> compareBy { it.lastModified }
        LocalFileSortBy.Size -> compareBy { if (it.isDir) 0L else it.size }
    }
    return if (sort.descending) dirFirst.then(field.reversed()) else dirFirst.then(field)
}

/** 章节 URL → 来源显示名（历史/书签共用存储，靠前缀区分）。
 *  SY: 远程条目显示**来源名称**（WebDAV 连接名，如「QNAP」）而非硬编码协议名；
 *  找不到连接（已删除 / 旧数据）才回落协议名。连接列表由调用方一次性快照传入——
 *  WebDavConnectionStore.all() 要读偏好 + JSON 解析，逐行调用太重。 */
@Composable
private fun chapterSourceLabel(
    chapterUrl: String,
    webDavConns: List<WebDavConnection>,
    smbConns: List<SmbConnection> = emptyList(),
    // Komiho: 115 连接快照——**必须传快照**，逐行调 store 会每行读一次 DataStore。
    cloud115Conns: List<Cloud115Connection> = emptyList(),
): String = when {
    // 新格式 connId 精确 / 旧格式 baseUrl 最长前缀（与 store 同规则，URL 里的旧 connId 能兜回来）。
    chapterUrl.startsWith("webdav:") ->
        WebDavConnectionStore.matchIn(webDavConns, chapterUrl)?.displayName() ?: "WebDAV"
    // SY --> Komiho Phase7: SMB 条目显示连接名（connId 精确，失配按起始目录兜底）。
    chapterUrl.startsWith(SmbConnectionStore.CONN_URL_PREFIX) ->
        SmbConnectionStore.matchIn(smbConns, chapterUrl)?.displayName() ?: "SMB"
    // SY <--
    chapterUrl.startsWith("smb:") -> "SMB"
    // Komiho: 115 条目显示连接名（connId 精确匹配，失配回落第一个连接）。
    chapterUrl.startsWith("115://") ->
        Cloud115ConnectionStore.matchIn(cloud115Conns, chapterUrl)?.displayName() ?: "115"
    else -> composeStringResource(R.string.source_local)
}

/** 打开 WebDAV 文件（Phase4-②）：manga = 远程目录（系列），同目录所有 zip/cbz 建成章节
 *  （翻完自动续卷，模式对齐 openLocalFile 的归档分支）。兄弟归档由 PROPFIND 现查，
 *  浏览/手输同一路径；PROPFIND 失败时退化为仅当前文件成章，不影响本次打开。 */
private suspend fun openWebDavTestFile(
    context: android.content.Context,
    prefs: StoragePreferences,
    conn: WebDavConnection,
    rawUrl: String,
) {
    try {
        val httpUrl = WebDavConnectionStore.resolveFileUrl(conn, rawUrl)
        if (!httpUrl.startsWith("http://") && !httpUrl.startsWith("https://")) {
            throw Exception(context.getString(R.string.webdav_url_not_http))
        }
        val fileName = httpUrl.substringAfterLast('/')
        if (fileName.isBlank()) throw Exception(context.getString(R.string.webdav_url_no_filename))
        val decodedName = runCatching { java.net.URLDecoder.decode(fileName, "UTF-8") }.getOrDefault(fileName)
        // SY --> Komiho Phase7: 散图——点图片文件 = 所在目录当漫画（manga.url=当前目录），
        // 章节 URL 尾斜杠标识目录章节（与 SMB 同约定）；归档不变。
        val isImageFile = fileName.substringAfterLast('.', "").lowercase() in WEBDAV_IMAGE_EXTS
        val dirUrl = httpUrl.substringBeforeLast('/') + "/"
        // SY <--
        // manga.url = 系列目录（同一目录下的多个归档 / 多个卷目录同属一个系列）
        val dirBase = dirUrl.trimEnd('/')
        // 散图：当前目录 = 一卷，系列取**其父目录** —— 父目录下的兄弟目录是其它卷，
        // 读完当前卷才能自动续到下一卷（issue #2）。父目录取不到（已在共享根）时退回当前目录。
        val parentBase = dirBase.substringBeforeLast('/', "")
            .takeIf { it.startsWith("http") && it.substringAfter("://", "").contains('/') }
        val mangaUrl = if (isImageFile && parentBase != null) parentBase else dirBase
        val seriesTitle = runCatching {
            java.net.URLDecoder.decode(mangaUrl.substringAfterLast('/'), "UTF-8")
        }.getOrDefault(mangaUrl.substringAfterLast('/')).ifBlank { decodedName }
        val chapterUrl = if (isImageFile) {
            WebDavConnectionStore.toChapterUrl(conn.id, dirUrl)
        } else {
            WebDavConnectionStore.toChapterUrl(conn.id, httpUrl)
        }
        // SY --> Komiho: 诊断——本函数此前无任何日志，失败只弹 Toast，导出诊断日志里看不到，
        // 无法排查「打开 EPUB 闪退回浏览器」这类问题。用 DiagLog 双写 logcat 与导出缓冲。
        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "WebDavOpen",
            "打开文件 raw=$rawUrl fileName=$decodedName isImage=$isImageFile mangaUrl=$mangaUrl chapterUrl=$chapterUrl",
        )
        // SY <--
        prefs.webdavTestUrl.set(httpUrl)
        val (mangaId, chapterId, initialPage) = withContext(Dispatchers.IO) {
            val mangaRepo = Injekt.get<MangaRepository>()
            val chapterRepo = Injekt.get<ChapterRepository>()
            val manga = mangaRepo.getMangaByUrlAndSourceId(mangaUrl, LocalSource.ID)
                ?: mangaRepo.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = LocalSource.ID,
                            url = mangaUrl,
                            ogTitle = seriesTitle,
                            favorite = false,
                            chapterFlags = Manga.CHAPTER_SORTING_NUMBER,
                        ),
                    ),
                ).first()
            // 标题始终显示系列（目录）名：早期版本把归档名写进了标题，这里直接修正
            if (manga.ogTitle != seriesTitle) {
                mangaRepo.update(MangaUpdate(id = manga.id!!, title = seriesTitle))
            }
            // 散图：被点开那张图在「目录内自然序图片列表」中的下标 → 阅读器初始页。
            // 判据与排序必须和 WebDavDirectoryPageLoader 一致（isImage + 自然序），否则会错页。
            // Komiho (2026-11-06): 文件身份（归档才有；散图目录不支持进度显示）。
            // WebDAV 没有单文件 stat，列一次父目录拿 size/mtime —— 只在打开时一次，
            // 列表侧靠 PROPFIND 已有字段，零额外请求。
            val contentKey = if (isImageFile) {
                null
            } else {
                // 从文件列表点开时，列表刚 PROPFIND 过 → 缓存命中，零额外请求；
                // 历史/书签/手输 URL 进来缓存里没有，才回退列一次父目录。
                val meta = WebDavPropfind.cachedEntry(httpUrl)
                    ?: runCatching {
                        WebDavPropfind.list(conn, dirUrl)
                            .firstOrNull { it.url == httpUrl || it.name == decodedName }
                    }.getOrNull()
                meta?.let { FileIdentity.of(it.size, it.lastModified) }
            }
            if (contentKey != null) {
                val existing = runCatching { chapterRepo.getChapterByContentKey(contentKey) }.getOrNull()
                if (existing != null && (existing.url != chapterUrl || existing.mangaId != manga.id!!)) {
                    // 同 Local：新路径已有别的记录时不抢，避免历史条目指错文件。
                    val taken = runCatching {
                        chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!)
                    }.getOrNull()
                    if (taken == null || taken.id == existing.id) {
                        chapterRepo.update(
                            ChapterUpdate(id = existing.id, mangaId = manga.id, url = chapterUrl),
                        )
                        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
                            "WebDavOpen",
                            "按文件身份复用章节 id=${existing.id} from=${existing.url} key=$contentKey",
                        )
                    }
                }
            }
            // 注意：logcat 是 Any 的扩展函数，只在有隐式接收者的作用域（如本 withContext）里可解析，
            // 不能提到函数体顶层，否则 CI 报 Unresolved reference 'logcat'。
            val startPage = if (isImageFile) {
                runCatching {
                    WebDavPropfind.list(conn, dirUrl)
                        .filter { it.isImage }
                        .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                        .indexOfFirst { it.name == decodedName }
                        .takeIf { it >= 0 }
                }.onFailure {
                    logcat(LogPriority.WARN) {
                        "[WebDav] 定位点开图片失败，改从第 1 页开始: ${it.message}"
                    }
                }.getOrNull()
            } else {
                null
            }
            // SY --> Komiho: 散图 —— 系列 = 当前目录的**父目录**，其下所有子目录各成一章
            //（当前目录也在内），读完当前卷自动续到下一个目录章（issue #2）。
            // 归档 = 同目录归档全部成章（原有）。
            if (isImageFile) {
                val siblingDirs = runCatching {
                    WebDavPropfind.list(conn, mangaUrl).filter { it.isDir }
                }.onFailure {
                    logcat(LogPriority.WARN) { "[WebDav] 卷目录扫描失败: ${it.message}" }
                }.getOrDefault(emptyList())
                    .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                // Komiho: 章节号按自然序兜底（s1_01/s2_01 会被抹掉季标记撞成同一个 1.0），见 ChapterNumbering。
                val webDavDirNumbers = ChapterNumbering.assign(siblingDirs.map { it.name }, seriesTitle)
                siblingDirs.forEachIndexed { idx, sib ->
                    val dirHttp = if (sib.url.endsWith('/')) sib.url else "${sib.url}/"
                    val url = WebDavConnectionStore.toChapterUrl(conn.id, dirHttp)
                    if (chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!) == null) {
                        chapterRepo.addAll(
                            listOf(
                                Chapter.create().copy(
                                    mangaId = manga.id!!,
                                    url = url,
                                    name = sib.name,
                                    chapterNumber = webDavDirNumbers[idx],
                                    dateUpload = sib.lastModified.takeIf { it > 0 } ?: 0L,
                                ),
                            ),
                        )
                    } else {
                        // 已存在：把旧编号纠正过来，否则老库里的错序会一直保留
                        syncChapterNumber(chapterRepo, url, manga.id!!, webDavDirNumbers[idx])
                    }
                }
                // 保底：扫描失败 / 当前目录不在列表里（如目录就是 WebDAV 根）→ 仍建当前目录单章，
                // 保证这次点开的图一定读得到。
                if (chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!) == null) {
                    val dirName = runCatching {
                        java.net.URLDecoder.decode(dirBase.substringAfterLast('/'), "UTF-8")
                    }.getOrDefault(dirBase.substringAfterLast('/'))
                    chapterRepo.addAll(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id!!,
                                url = chapterUrl,
                                name = dirName.ifBlank { seriesTitle },
                                chapterNumber = 1.0,
                            ),
                        ),
                    )
                }
                // SY <--
                } else {
            // 同目录归档全部建成章节（去重），顺序 = 文件名自然序（PROPFIND 本身不保证顺序，
            // 这里显式排一次），翻完自动续卷。
            // 保留 WebDavEntry（而不是只留 url）：建章节时要写 content_key，它由
            // size+lastModified 算出；没有这两个字段，顺序续读后除第一卷外都查不到进度。
            val siblings = runCatching {
                WebDavPropfind.list(conn, mangaUrl).filter { it.isArchive }
            }.onFailure {
                logcat(LogPriority.WARN) { "[WebDav] 章节扫描失败，仅打开当前文件: ${it.message}" }
            }.getOrDefault(emptyList())
            // 当前文件可能不在扫描结果里（扫描失败 / 刚上传），补一条带元信息的占位，保证它也在循环内。
            val currentSibling = siblings.firstOrNull { it.url == httpUrl }
                ?: WebDavPropfind.cachedEntry(httpUrl)
                ?: WebDavEntry(name = decodedName, isDir = false, url = httpUrl, size = 0L, lastModified = 0L)
            val orderedSiblings = (siblings.filterNot { it.url == httpUrl } + currentSibling)
                .sortedWith { a, b ->
                    a.name.compareToNaturalPinyin(b.name)
                }
            // Komiho: 章节号按自然序兜底（见 ChapterNumbering）。
            val siblingNumbers = ChapterNumbering.assign(orderedSiblings.map { siblingName(it.url) }, seriesTitle)
            orderedSiblings.forEachIndexed { idx, sib ->
                val url = WebDavConnectionStore.toChapterUrl(conn.id, sib.url)
                // Komiho (2026-11-07): 建章节时就写文件身份 —— 续卷是阅读器内部切章，
                // 不会再经过本函数；以前只给「当前打开的那一卷」补 key，导致顺序看到
                // 第 N 卷后退回文件浏览器，只有第一卷显示进度。
                val sibKey = FileIdentity.of(sib.size, sib.lastModified)
                val existing = chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!)
                if (existing == null) {
                    val name = sib.name.substringBeforeLast('.').ifBlank { sib.name }
                    chapterRepo.addAll(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id!!,
                                url = url,
                                name = name,
                                chapterNumber = siblingNumbers[idx],
                                contentKey = sibKey,
                            ),
                        ),
                    )
                } else {
                    // 已存在：把旧编号纠正过来，否则老库里的错序会一直保留
                    syncChapterNumber(chapterRepo, url, manga.id!!, siblingNumbers[idx])
                    // 老数据补 key：升级前建的章节 content_key 为空，顺序续读同样看不到进度。
                    if (sibKey != null && existing.contentKey != sibKey) {
                        existing.id?.let { chapterRepo.updateChapterContentKey(it, sibKey) }
                    }
                }
            }
            }
            val chapter = chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!)
                ?: error(context.getString(R.string.webdav_chapter_write_failed))
            // Komiho (2026-11-06): 归档/PDF 的 startPage 恒为 null，这里兜底成章节自身进度 ——
            // 否则 ChapterLoader 会因「已读章节」跳过 last_page_read（要求
            // !read || preserveReadingPosition || page != null），从文件入口进来就从第 1 页开始，
            // 而历史入口因为显式传了 lastPageRead 才正常。`page != null` 同时让该守卫放行。
            // 新建的章节也要补上身份，否则下次打开还是查不到（老库渐进补齐）。
            if (contentKey != null && chapter.contentKey != contentKey) {
                chapterRepo.updateChapterContentKey(chapter.id!!, contentKey)
            }
            Triple(manga.id!!, chapter.id!!.toLong(), startPage ?: chapter.lastPageRead.toInt())
        }
        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "WebDavOpen",
            "启动阅读器 manga=$mangaId chapter=$chapterId page=$initialPage",
        )
        context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId, initialPage))
    } catch (e: Throwable) {
        eu.kanade.tachiyomi.diagnostic.DiagLog.e("WebDavOpen", "打开文件失败 raw=$rawUrl", e)
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.open_failed, e.message),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}
// SY <--

/**
 * Komiho: 打开 115 文件 —— 归档 vs 散图两条路：
 *  - 压缩包：manga = 所在目录（系列），同目录压缩包全部建为章节（翻完自动续卷）；
 *  - 散图（点目录内图片）：manga = 父目录（系列），当前目录 + 父目录下兄弟目录各成一章，
 *    URL 以 '/' 结尾标识目录章节（与 [openSmbFile] / [openWebDavTestFile] 同构）。
 *
 * 差异只有「兄弟来自 [Cloud115Api.listBlocking]」：打开时列一次目录，失败只影响续卷，
 * 不影响本次阅读。归档的文件身份用 `size + 修改时间` 走同一套 `content_key`，散图目录不支持。
 */
private suspend fun openCloud115File(
    context: android.content.Context,
    conn: Cloud115Connection,
    entry: Cloud115Entry,
    dirLabel: String,
) {
    try {
        // Komiho: 散图——点图片 = 把所在目录当一章打开。
        if (entry.isImage) {
            openCloud115ImageDir(context, conn, entry, dirLabel)
            return
        }
        val parentCid = entry.parentCid.ifBlank { conn.rootCid }
        // URL 主键用账号级 userId（不是本机 connId）：多设备各自授权时也能对上同一份历史/进度。
        val owner = conn.urlOwnerId()
        // manga.url = 系列目录（同一目录下的多个压缩包同属一个系列）
        val mangaUrl = "115://$owner/$parentCid"
        // dirLabel 为 "…" 表示面包屑里是「按 cid 直接定位、名字未知」的占位（见 Cloud115BrowsePane），
        // 这种时候用文件名兜底，别让书架/历史里出现一堆叫「…」的系列。
        val seriesTitle = dirLabel.takeIf { it.isNotBlank() && it != "…" }
            ?: entry.name.substringBeforeLast('.').ifBlank { entry.name }
        val chapterUrl = Cloud115ConnectionStore.toChapterUrl(owner, parentCid, entry.pickCode, entry.name)
        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "Cloud115Open",
            "打开文件 name=${entry.name} pick=${entry.pickCode} mangaUrl=$mangaUrl chapterUrl=$chapterUrl",
        )
        val (mangaId, chapterId, initialPage) = withContext(Dispatchers.IO) {
            val mangaRepo = Injekt.get<MangaRepository>()
            val chapterRepo = Injekt.get<ChapterRepository>()
            val manga = mangaRepo.getMangaByUrlAndSourceId(mangaUrl, LocalSource.ID)
                ?: mangaRepo.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = LocalSource.ID,
                            url = mangaUrl,
                            ogTitle = seriesTitle,
                            favorite = false,
                            chapterFlags = Manga.CHAPTER_SORTING_NUMBER,
                        ),
                    ),
                ).first()
            if (manga.ogTitle != seriesTitle) {
                mangaRepo.update(MangaUpdate(id = manga.id!!, title = seriesTitle))
            }
            // 同目录压缩包全部成章（排序 = 文件名自然序，翻完自动续卷）。
            val siblings = runCatching { Cloud115Api.listBlocking(conn.id, parentCid).entries }
                .onFailure { logcat(LogPriority.WARN) { "[Cloud115] 章节扫描失败: ${it.message}" } }
                .getOrDefault(emptyList())
                .filter { it.isArchive }
                .let { list -> list.filterNot { it.pickCode == entry.pickCode } + entry }
                .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
            val numbers = ChapterNumbering.assign(
                siblings.map { it.name.substringBeforeLast('.').ifBlank { it.name } },
                seriesTitle,
            )
            siblings.forEachIndexed { idx, sib ->
                val url = Cloud115ConnectionStore.toChapterUrl(
                    owner,
                    sib.parentCid.ifBlank { parentCid },
                    sib.pickCode,
                    sib.name,
                )
                val key = FileIdentity.of(sib.size, sib.lastModified)
                val existing = chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!)
                if (existing == null) {
                    chapterRepo.addAll(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id!!,
                                url = url,
                                name = sib.name.substringBeforeLast('.').ifBlank { sib.name },
                                chapterNumber = numbers[idx],
                                contentKey = key,
                            ),
                        ),
                    )
                } else {
                    syncChapterNumber(chapterRepo, url, manga.id!!, numbers[idx])
                    if (key != null && existing.contentKey != key) {
                        existing.id?.let { chapterRepo.updateChapterContentKey(it, key) }
                    }
                }
            }
            val chapter = chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!)
                ?: error("115 章节写入失败")
            val key = FileIdentity.of(entry.size, entry.lastModified)
            if (key != null && chapter.contentKey != key) {
                chapterRepo.updateChapterContentKey(chapter.id!!, key)
            }
            Triple(manga.id!!, chapter.id!!.toLong(), chapter.lastPageRead.toInt())
        }
        context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId, initialPage))
    } catch (e: Throwable) {
        eu.kanade.tachiyomi.diagnostic.DiagLog.e("Cloud115Open", "打开文件失败 name=${entry.name}", e)
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.open_failed, e.message),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}

/**
 * Komiho: 打开 115 散图目录 —— 点目录内一张图片，把**所在目录**当一章（整目录图片成页）。
 *
 * 系列 = 所在目录的父目录；父目录下的兄弟目录各成一章，读完当前卷自动续到下一卷。
 * 父 cid 由 [Cloud115Api.dirInfoOf] 反查（get_info 的 paths 祖先链，带进程内缓存）；
 * 该接口易撞 770004 限频，失败时降级为「当前目录单章」——本次阅读不受影响。
 * 章节 URL 用尾斜杠目录约定（`115://<owner>/<dirCid>/`），由 ChapterLoader 分派到散图加载器。
 */
private suspend fun openCloud115ImageDir(
    context: android.content.Context,
    conn: Cloud115Connection,
    entry: Cloud115Entry,
    dirLabel: String,
) {
    try {
        val dirCid = Cloud115ConnectionStore.normalizeCid(
            entry.parentCid.ifBlank { conn.rootCid },
        )
        val owner = conn.urlOwnerId()
        val chapterUrl = Cloud115ConnectionStore.toDirectoryChapterUrl(owner, dirCid)

        // 反查父目录（系列）：失败/根目录时降级——manga = 当前目录，只建单章。
        val info = runCatching { Cloud115Api.dirInfoOf(conn.id, dirCid) }.getOrNull()
        val parentCid = info?.parentCid?.takeIf { it.isNotBlank() && it != "0" && it != dirCid }
        val seriesCid = parentCid ?: dirCid
        // manga.url 与归档路径同约定（无尾斜杠）：`115://<owner>/<cid>`，
        // 尾斜杠只用于目录**章节** URL，系列本身不是章节。
        val mangaUrl = "115://$owner/$seriesCid"
        // 系列名取父目录名；反查失败时退回当前目录名（dirLabel），再退回文件名。
        val seriesTitle = info?.name?.takeIf { it.isNotBlank() }
            ?: dirLabel.takeIf { it.isNotBlank() && it != "…" }
            ?: entry.name.substringBeforeLast('.').ifBlank { entry.name }

        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "Cloud115Open",
            "打开散图目录 name=${entry.name} dirCid=$dirCid parentCid=$parentCid " +
                "mangaUrl=$mangaUrl chapterUrl=$chapterUrl",
        )

        val (mangaId, chapterId, initialPage) = withContext(Dispatchers.IO) {
            val mangaRepo = Injekt.get<MangaRepository>()
            val chapterRepo = Injekt.get<ChapterRepository>()
            val manga = mangaRepo.getMangaByUrlAndSourceId(mangaUrl, LocalSource.ID)
                ?: mangaRepo.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = LocalSource.ID,
                            url = mangaUrl,
                            ogTitle = seriesTitle,
                            favorite = false,
                            chapterFlags = Manga.CHAPTER_SORTING_NUMBER,
                        ),
                    ),
                ).first()
            if (manga.ogTitle != seriesTitle) {
                mangaRepo.update(MangaUpdate(id = manga.id!!, title = seriesTitle))
            }

            // 被点开那张图在目录内图片自然序里的下标 → 阅读器初始页。
            // 判据与排序必须和 Cloud115DirectoryPageLoader 一致（isImage + 自然序）。
            val startPage = runCatching {
                Cloud115Api.listBlocking(conn.id, dirCid)
                    .entries
                    .filter { it.isImage }
                    .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                    .indexOfFirst { it.name == entry.name }
                    .takeIf { it >= 0 }
            }.onFailure {
                logcat(LogPriority.WARN) { "[Cloud115] 定位点开图片失败，改从第 1 页开始: ${it.message}" }
            }.getOrNull()

            // 续卷：父目录下的子目录各成一章。父 cid 拿不到时只有当前目录单章（保底见下）。
            if (parentCid != null) {
                val siblingDirs = runCatching {
                    Cloud115Api.listBlocking(conn.id, parentCid).entries.filter { it.isDir }
                }.onFailure {
                    logcat(LogPriority.WARN) { "[Cloud115] 卷目录扫描失败: ${it.message}" }
                }.getOrDefault(emptyList())
                    .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                val dirNumbers = ChapterNumbering.assign(siblingDirs.map { it.name }, seriesTitle)
                siblingDirs.forEachIndexed { idx, sib ->
                    val url = Cloud115ConnectionStore.toDirectoryChapterUrl(
                        owner,
                        sib.fid.ifBlank { sib.parentCid },
                    )
                    if (chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!) == null) {
                        chapterRepo.addAll(
                            listOf(
                                Chapter.create().copy(
                                    mangaId = manga.id!!,
                                    url = url,
                                    name = sib.name,
                                    chapterNumber = dirNumbers[idx],
                                    dateUpload = sib.lastModified.takeIf { it > 0 } ?: 0L,
                                ),
                            ),
                        )
                    } else {
                        syncChapterNumber(chapterRepo, url, manga.id!!, dirNumbers[idx])
                    }
                }
            }
            // 保底：父目录反查失败 / 当前目录不在兄弟列表里 → 仍建当前目录单章，保证读得到。
            if (chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!) == null) {
                val dirName = dirLabel.takeIf { it.isNotBlank() && it != "…" }
                    ?: info?.name?.takeIf { it.isNotBlank() }
                    ?: seriesTitle
                chapterRepo.addAll(
                    listOf(
                        Chapter.create().copy(
                            mangaId = manga.id!!,
                            url = chapterUrl,
                            name = dirName,
                            chapterNumber = 1.0,
                        ),
                    ),
                )
            }
            val chapter = chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!)
                ?: error("115 散图目录章节写入失败")
            Triple(manga.id!!, chapter.id!!.toLong(), startPage ?: chapter.lastPageRead.toInt())
        }
        context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId, initialPage))
    } catch (e: Throwable) {
        eu.kanade.tachiyomi.diagnostic.DiagLog.e("Cloud115Open", "打开散图目录失败 name=${entry.name}", e)
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.open_failed, e.message),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}

// SY --> Komiho Phase7：SMB 浏览页（镜像 WebDavBrowsePane）。
//
// 与 WebDAV 版的差异只在数据源：路径栈存「共享内相对路径」（`/` 分隔，含连接起始目录）
// 而非 URL——SMB 路径没有百分号编码往返问题，按段名重拼是安全的。
// 显示模式/排序/列数**与 WebDAV 共用同一套偏好**（远程浏览体验保持一致，不新开一套键）；
// 「上次访问目录」也复用 webdavBrowseLastPaths 键，行首标识加 `smb:` 前缀与 WebDAV 隔离。
// 同样不提供封面缩略图（避免为列表里每一卷都去开 SMB 会话拉首图）。
@Composable
private fun SmbBrowsePane(
    conn: SmbConnection,
    onOpenFile: (relPath: String) -> Unit,
    // SY: 历史/书签「打开文件位置」跳转请求（目标目录的共享内相对路径）。
    navRequest: String? = null,
    onNavConsumed: () -> Unit = {},
) {
    val prefs = remember { Injekt.get<StoragePreferences>() }
    val dirBrowseFailed = composeStringResource(R.string.dir_browse_failed)
    // 解密一次即可（Keystore 解密有成本，别放进重组热路径）
    val password = remember(conn.id, conn.passEnc) {
        WebDavCredentialCrypto.decryptStored(conn.passEnc)
    }

    var displayMode by remember { mutableStateOf(LibraryDisplayMode.fromPref(prefs.webdavBrowseDisplayMode.get())) }
    var sort by remember { mutableStateOf(LocalFileSort.fromPref(prefs.webdavBrowseSort.get())) }
    var columnCount by remember { mutableStateOf(prefs.webdavBrowseColumns.get()) }
    // SY: 封面开关（默认关——归档首图/单图都要开 SMB 会话拉取，filesDir 缓存兜底）。
    var showCover by remember { mutableStateOf(prefs.smbBrowseShowCover.get()) }
    // Komiho: 首次浏览要建 SMB 会话（NAS 慢时可达十几秒），给出明确反馈，避免无提示白等。
    val smbConnectingMsg = composeStringResource(R.string.smb_connecting)
    var showOptions by remember { mutableStateOf(false) }
    // SY --> Komiho: 文件浏览器顶部搜索（范围 = 当前目录，便于在数百子目录中快速定位）。
    var searchQuery by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var searchRecursive by remember { mutableStateOf(false) }
    val searchResults = remember { mutableStateListOf<SmbEntry>() }
    var searchScanning by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    // SY <--

    val rootLabel = remember(conn.id) { conn.name.ifBlank { conn.host } }
    val rootPath = remember(conn.id) { SmbBrowse.rootPath(conn) }
    // 记忆键：与 WebDAV 共用偏好键，靠 `smb:` 前缀区分（WebDAV 侧按纯 connId 匹配，互不干扰）。
    val memKey = remember(conn.id) { "smb:" + conn.id }
    var trail by remember(conn.id) {
        // 旧版本「历史/书签跳转」重建路径栈时把起始目录拼了两次（COMIC/COMIC/...），已落盘的
        // 记忆可能带这种坏路径——启动时折掉一层，免得升级后第一次进来还是读不到目录。
        val root = rootPath.trim('/')
        fun heal(path: String): String {
            val p = path.trim('/')
            if (root.isEmpty()) return p
            val doubled = "$root/$root"
            return when {
                p == doubled -> root
                p.startsWith("$doubled/") -> root + p.removePrefix(doubled)
                else -> p
            }
        }
        val saved = prefs.webdavBrowseLastPaths.get()
            .lines()
            .firstOrNull { it.substringBefore(' ') == memKey }
            ?.substringAfter(' ', "")
            ?.split('\u001F')
            ?.filter { it.isNotBlank() }
            .orEmpty()
        mutableStateOf(
            listOf(rootLabel to rootPath) + saved.map { path ->
                val healed = heal(path)
                healed.substringAfterLast('/') to healed
            },
        )
    }
    val dirPath = trail.last().second

    // Komiho: 滚动状态提到面板级 + 按目录记忆 —— 列目录会先 loading（SMB 还会建会话），列表
    // 离开组合，状态建在下面分支里就会连同位置一起丢掉。
    val browseListState = rememberLazyListState()
    val browseGridState = rememberLazyGridState()
    val scrollKey = remember(conn.id, dirPath) { "smb:${conn.id}|$dirPath" }

    fun rememberScrollPosition() {
        remoteBrowseScrollMemory[scrollKey] = if (displayMode == LibraryDisplayMode.List) {
            browseListState.firstVisibleItemIndex to browseListState.firstVisibleItemScrollOffset
        } else {
            browseGridState.firstVisibleItemIndex to browseGridState.firstVisibleItemScrollOffset
        }
    }

    /** 目录跳转统一入口：离开当前目录前先记下滚动位置。 */
    fun navigateTo(newTrail: List<Pair<String, String>>) {
        if (newTrail != trail) rememberScrollPosition()
        trail = newTrail
    }

    // SY --> Komiho: 目标路径 → 面包屑栈。目标口径统一为「章节 URL 里的共享内相对路径」，
    // **已含连接起始目录**（见 SmbConnectionStore 的 URL 契约）；逐段重建前必须先剥掉起始
    // 目录，否则会被拼两次（历史跳转后变成 COMIC/COMIC/xx.zip，列表读不到、文件打不开）。
    fun trailFor(target: String): List<Pair<String, String>> {
        val root = rootPath.trim('/')
        val norm = target.trim('/')
        // 目标不在起始目录之下（起始目录被改过 / 连接按路径兜底匹配）：当作共享内绝对路径，
        // 从共享根起重建，比硬拼一遍当前起始目录更可能找得到东西。
        val underRoot = root.isEmpty() || norm == root || norm.startsWith("$root/")
        val rel = if (underRoot) norm.removePrefix(root).trim('/') else norm
        var acc = if (underRoot) root else ""
        val paths = rel.split('/')
            .filter { it.isNotBlank() }
            .map { seg -> acc = if (acc.isEmpty()) seg else "$acc/$seg"; acc }
        return listOf(rootLabel to rootPath) + paths.map { p -> p.substringAfterLast('/') to p }
    }

    // SY: 历史/书签「打开文件位置」跳转消费——按目标路径逐段重建面包屑栈。
    LaunchedEffect(navRequest) {
        val target = navRequest ?: return@LaunchedEffect
        onNavConsumed()
        if (target.isBlank()) return@LaunchedEffect
        navigateTo(trailFor(target))
    }
    // SY <--

    LaunchedEffect(trail) {
        val saved = trail.drop(1).joinToString("\u001F") { it.second }
        prefs.webdavBrowseLastPaths.set(
            prefs.webdavBrowseLastPaths.get()
                .lines()
                .filter { it.isNotBlank() && it.substringBefore(' ') != memKey }
                .plus(if (saved.isEmpty()) null else "$memKey $saved")
                .filterNotNull()
                .joinToString("\n"),
        )
    }

    var entries by remember { mutableStateOf<List<SmbEntry>>(emptyList()) }
    // Komiho (2026-11-07): 订阅 chapters 表刷新进度（见 LocalFileBrowser 同名注释）。
    val progressLifecycle = LocalLifecycleOwner.current.lifecycle
    // Komiho (2026-11-06): 归档/PDF 的阅读进度（62/166）。散图目录、图片、目录不显示。
    // SMB 的 size/mtime 来自列目录结果，零额外请求。
    val fileProgress by produceState<Map<String, tachiyomi.domain.chapter.model.ChapterProgress>>(
        initialValue = emptyMap(),
        key1 = entries,
    ) {
        val queries = entries.filter { !it.isDir && it.isArchive }.map {
            FileProgressQuery(
                name = it.name,
                size = it.size,
                mtime = it.lastModified,
                // 与 openSmbFile 写入的章节 url 同源（smb://connId/<共享内相对路径>）。
                chapterUrl = SmbConnectionStore.toChapterUrl(conn.id, it.path),
            )
        }
        if (queries.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        val keyToName = HashMap<String, String>(queries.size)
        val urlToName = HashMap<String, String>(queries.size)
        for (q in queries) {
            FileIdentity.of(q.size, q.mtime)?.let { key ->
                if (!keyToName.containsKey(key)) keyToName[key] = q.name
            }
            if (q.chapterUrl.isNotBlank()) urlToName[q.chapterUrl] = q.name
        }
        progressLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Injekt.get<ChapterRepository>()
                .getChapterProgressFlow(keyToName.keys.toList(), urlToName.keys.toList())
                .collect { rows -> value = mapProgressRows(rows, keyToName, urlToName) }
        }
    }
    val progressReadLabel = composeStringResource(R.string.book_status_read)
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    // SY: broken pipe 等服务器断连的人话提示（组合期取好，不能放 catch lambda 里）。
    val smbResetMsg = composeStringResource(R.string.smb_conn_reset)

    LaunchedEffect(dirPath, retryTick) {
        loading = true
        errorText = null
        try {
            entries = SmbBrowse.list(conn, password, dirPath)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            errorText = if (smbIsConnectionReset(e)) smbResetMsg else (e.message ?: dirBrowseFailed)
        }
        loading = false
    }

    // Komiho: 目录加载完成后再恢复该目录上次的滚动位置（空列表上 scrollToItem 不生效）。
    LaunchedEffect(scrollKey, loading, displayMode) {
        if (loading) return@LaunchedEffect
        val saved = remoteBrowseScrollMemory[scrollKey]
        val index = saved?.first ?: 0
        val offset = saved?.second ?: 0
        if (displayMode == LibraryDisplayMode.List) {
            browseListState.scrollToItem(index, offset)
        } else {
            browseGridState.scrollToItem(index, offset)
        }
    }

    // SY --> Komiho: 「搜索下级目录」开启时，BFS 递归遍历当前目录子树，命中项流式回传。防抖 300ms。
    LaunchedEffect(searchActive, searchRecursive, searchQuery) {
        if (searchActive && searchRecursive && searchQuery.isNotBlank()) {
            delay(300)
            if (!(searchActive && searchRecursive && searchQuery.isNotBlank())) return@LaunchedEffect
            searchResults.clear()
            searchScanning = true
            try {
                val collected = AtomicInteger(0)
                val sink: suspend (SmbEntry) -> Unit = { e ->
                    withContext(Dispatchers.Main.immediate) { searchResults.add(e) }
                }
                withContext(Dispatchers.IO) {
                    searchSmbRecursive(conn, password, dirPath, searchQuery, sink, collected)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "[Smb搜索] 递归扫描中断: ${e.message}" }
            } finally {
                searchScanning = false
            }
        } else {
            searchResults.clear()
            searchScanning = false
        }
    }
    // SY <--

    BackHandler(enabled = trail.size > 1) {
        navigateTo(trail.dropLast(1))
    }

    val onItemOpen: (SmbEntry) -> Unit = { e ->
        if (e.isDir) navigateTo(trail + (e.name to e.path)) else onOpenFile(e.path)
    }

    // SY --> Komiho: 递归搜索结果点击：目录→跳进该子目录；归档/图片→直接打开（按真实路径定位）。
    // 命中项 path 已含起始目录，面包屑重建同样走 [trailFor]（否则会被拼两次）。
    val onSearchItemOpen: (SmbEntry) -> Unit = { e ->
        if (e.isDir) {
            navigateTo(trailFor(e.path))
        } else {
            onOpenFile(e.path)
        }
        searchActive = false
        searchQuery = ""
        searchRecursive = false
    }

    // SY --> Komiho: 顶部搜索激活时，在当前目录范围内按名称（不区分大小写）进一步过滤。
    val visible = remember(entries, sort, searchQuery) {
        entries
            .filter { it.isDir || it.isArchive || it.isImage }
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
            .sortedWith(smbEntryComparator(sort))
    }
    // SY <--

    // SY --> Komiho: 递归搜索开启且有关键词时，列表改为展示递归命中结果；否则维持当前目录视图。
    val showRecursive = searchActive && searchRecursive && searchQuery.isNotBlank()
    val displayList = if (showRecursive) searchResults else visible
    val onOpenItem: (SmbEntry) -> Unit =
        if (showRecursive) {
            onSearchItemOpen
        } else { e ->
            onItemOpen(e)
            if (searchActive) {
                searchActive = false
                searchQuery = ""
                searchRecursive = false
            }
        }
    // SY <--

    Column(Modifier.fillMaxSize()) {
        // SY --> Komiho: 顶部搜索激活时显示搜索框（范围=当前目录），否则显示面包屑 + 搜索/Tune 按钮。
        if (searchActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = composeStringResource(R.string.cd_close_search),
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocus),
                    placeholder = { Text(composeStringResource(R.string.search_current_dir_hint)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = composeStringResource(R.string.cd_close_search),
                                )
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = searchRecursive,
                    onCheckedChange = { searchRecursive = it },
                )
                Text(
                    text = composeStringResource(R.string.search_subdir),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable(onClick = { searchRecursive = !searchRecursive }),
                )
            }
            LaunchedEffect(searchActive) { if (searchActive) searchFocus.requestFocus() }
        } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trail.forEachIndexed { index, (name, _) ->
                    if (index > 0) {
                        Text(
                            text = "/",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { navigateTo(trail.take(index + 1)) },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(text = name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
            IconButton(onClick = { searchActive = true }) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = composeStringResource(R.string.cd_search),
                )
            }
            IconButton(onClick = { showOptions = true }) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = composeStringResource(R.string.display_mode_header),
                )
            }
        }
        // SY <--

        }

        // 递归搜索进行中：顶部细进度条（不遮挡已流式出现的命中项）。
        if (showRecursive && searchScanning) {
            if (EinkMotion.isAnimationOff) {
                LinearProgressIndicator(progress = { 0.25f }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        when {
            // 递归搜索进行中：优先于 loading 展示，避免与「正在连接 NAS…」混淆。
            showRecursive && searchScanning && displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = composeStringResource(R.string.searching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = smbConnectingMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            errorText != null -> Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    composeStringResource(R.string.load_failed, errorText.orEmpty()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { retryTick++ }) { Text(composeStringResource(R.string.retry)) }
            }
            displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (showRecursive) {
                    Text(
                        text = composeStringResource(R.string.no_match_results),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            displayMode == LibraryDisplayMode.List -> {
                LazyColumn(state = browseListState, modifier = Modifier.fillMaxSize()) {
                    items(displayList, key = { it.path }) { e ->
                        SmbFileRow(
                        conn = conn,
                        entry = e,
                        showCover = showCover,
                        progressText = listProgressLabel(fileProgress[e.name], progressReadLabel),
                        onOpen = { onOpenItem(e) },
                    )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            else -> {
                // 与本地/ Komga 书架同口径：紧凑 96dp / 4 / 6（标题叠封面内），宽松 128dp / 8 / 12。
                val isCompact = displayMode == LibraryDisplayMode.CompactGrid
                val adaptiveMin = if (isCompact) 96.dp else 128.dp
                val hSpace = if (isCompact) 4.dp else 8.dp
                val vSpace = if (isCompact) 6.dp else 12.dp
                val cells = if (columnCount > 0) GridCells.Fixed(columnCount) else GridCells.Adaptive(minSize = adaptiveMin)
                LazyVerticalGrid(
                    state = browseGridState,
                    columns = cells,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(hSpace),
                    verticalArrangement = Arrangement.spacedBy(vSpace),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(displayList, key = { it.path }) { e ->
                        SmbGridItem(
                        conn = conn,
                        entry = e,
                        showCover = showCover,
                        titleInside = isCompact,
                        progressText = gridProgressLabel(fileProgress[e.name], progressReadLabel),
                        onClick = { onOpenItem(e) },
                    )
                    }
                }
            }
        }
    }

    LocalBrowseOptionsMenu(
        expanded = showOptions,
        onDismiss = { showOptions = false },
        displayMode = displayMode,
        onDisplayModeChange = { displayMode = it; prefs.webdavBrowseDisplayMode.set(it.prefValue) },
        showCover = showCover,
        onShowCoverChange = { showCover = it; prefs.smbBrowseShowCover.set(it) },
        showCoverEnabled = true,
        columnCount = columnCount,
        onColumnChange = { columnCount = it; prefs.webdavBrowseColumns.set(it) },
        sort = sort,
        onSortModeChange = { sort = it; prefs.webdavBrowseSort.set(it.toPref()) },
    )
}

private fun smbEntryComparator(sort: LocalFileSort): Comparator<SmbEntry> {
    val dirFirst = compareBy<SmbEntry> { !it.isDir }
    val field: Comparator<SmbEntry> = when (sort.sortBy) {
        // SY: 名称改自然排序（Chapter2 < Chapter10），与 Komga 书列表 / 阅读器页序同一口径。
        LocalFileSortBy.Name -> Comparator<SmbEntry> { a, b -> a.name.compareToNaturalPinyin(b.name) }
        LocalFileSortBy.DateModified -> compareBy { it.lastModified }
        LocalFileSortBy.Size -> compareBy { if (it.isDir) 0L else it.size }
    }
    return if (sort.descending) dirFirst.then(field.reversed()) else dirFirst.then(field)
}

@Composable
private fun SmbFileRow(
    conn: SmbConnection,
    entry: SmbEntry,
    showCover: Boolean,
    progressText: String? = null,
    onOpen: () -> Unit,
) {
    FileListRow(name = entry.name, clickable = true, progressText = progressText, onOpen = onOpen) {
        SmbCoverThumb(
            conn = conn,
            entry = entry,
            showCover = showCover,
            // 与本地/WebDAV 列表同一缩略图尺寸；此前未传尺寸，封面角标需要确定的槽位。
            // 回落图标也统一 24dp（网格仍用 56dp），三源列表观感一致。
            modifier = Modifier.size(width = 40.dp, height = 56.dp),
            iconSize = 24.dp,
        )
    }
}

@Composable
private fun SmbGridItem(
    conn: SmbConnection,
    entry: SmbEntry,
    showCover: Boolean,
    progressText: String? = null,
    /** 紧凑网格：标题叠在封面底部（照 Komga LibrarySeriesCard）。 */
    titleInside: Boolean = false,
    onClick: () -> Unit,
) {
    // 未开封面：整体交给共用骨架 [FileGridCell]（自带点击/内边距，clickable=false 避免双重点击）。
    // SY: 目录也走封面分支（对齐列表行 SmbCoverThumb：散图优先/无散图回落归档首图，失败回落图标）。
    if (!showCover) {
        FileGridCell(
            name = entry.name,
            icon = fileKindIcon(entry.isDir, entry.isArchive, entry.isImage),
            iconTint = fileKindTint(entry.isDir, entry.isArchive),
            // 与本地/WebDAV 网格同档位：所有类型 56dp。
            iconSize = 56.dp,
            clickable = true,
            progressText = progressText,
            onClick = onClick,
        )
        return
    }
    // 封面网格：0.7 比例槽 + 两行居中名称（镜像 LocalFileGridItem）。
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.7f),
            contentAlignment = Alignment.Center,
        ) {
            SmbCoverThumb(conn = conn, entry = entry, showCover = true, modifier = Modifier.fillMaxSize(), iconSize = 56.dp)
            if (progressText != null) {
                // zIndex：保证胶囊画在封面之上（Box 内后者优先，封面在胶囊之后组合时会被盖住）。
                GridProgressBadge(progressText, Modifier.align(Alignment.TopStart).zIndex(1f))
            }
            if (titleInside) {
                GridTitleInside(entry.name, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
        }
        if (!titleInside) {
            // 与本地/WebDAV 网格一致：4dp 间距 + labelSmall。
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// SY --> Komiho Phase7: SMB 条目封面/图标统一渲染（对齐本地 LocalCoverThumb）：
// showCover 开且非目录时用 Coil + SmbCoverFetcher（归档首图/单图，filesDir 缓存隔离），
// 加载中/取不到回落文件图标。列表与网格共用。
@Composable
private fun SmbCoverThumb(
    conn: SmbConnection,
    entry: SmbEntry,
    showCover: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp,
) {
    if (showCover) {
        val context = LocalContext.current
        // SY: 2026-09 对齐本地——目录也显示封面（散图目录 = 目录内第一张图，cover 优先）；
        // 取不到封面/加载中回落 fileKindIcon（目录仍是文件夹图标）。
        val painter = rememberAsyncImagePainter(
            ImageRequest.Builder(context)
                .data(
                    SmbCoverData(
                        conn,
                        entry.path,
                        entry.lastModified,
                        entry.isImage,
                        entry.isDir,
                        entry.isPdf,
                        entry.isMobi,
                    ),
                )
                .build(),
        )
        val state by painter.state.collectAsState()
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            if (state is AsyncImagePainter.State.Success) {
                val image: @Composable () -> Unit = {
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // 目录：缩略图装进文件夹轮廓；文件：铺满整个槽。
                if (entry.isDir) FolderCoverFrame { image() } else image()
            } else {
                // 加载中 / 取不到封面：只显示普通图标，不套任何装饰。
                SmbCoverFallback(entry, iconSize)
            }
        }
    } else {
        // 关掉封面时也占同样大的槽，保证列表行高与「有封面」时一致。
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            SmbCoverFallback(entry, iconSize)
        }
    }
}

/** SMB 条目回落图标（目录/取不到封面/列表未开封面时显示）。 */
@Composable
private fun SmbCoverFallback(entry: SmbEntry, iconSize: Dp) {
    Icon(
        fileKindIcon(entry.isDir, entry.isArchive, entry.isImage),
        contentDescription = null,
        tint = fileKindTint(entry.isDir, entry.isArchive),
        modifier = Modifier.size(iconSize),
    )
}
// SY <--

/** 打开 SMB 归档：manga = 所在目录（系列），同目录归档全部建为章节（翻完自动续卷）。
 *  与 [openWebDavTestFile] 同构，差异只有「兄弟归档来自 [SmbBrowse.list]」。 */
private suspend fun openSmbFile(
    context: android.content.Context,
    conn: SmbConnection,
    password: String,
    relPath: String,
) {
    try {
        val fileName = relPath.substringAfterLast('/')
        if (fileName.isBlank()) throw Exception(context.getString(R.string.smb_path_no_filename))
        val dirRel = relPath.substringBeforeLast('/', "")
        // SY --> Komiho: 散图支持——点图片文件 = 所在目录当一章（URL 尾斜杠标识目录章节），
        // 章节名取目录名；归档仍走「同目录归档全部成章」。
        val isImageFile = fileName.substringAfterLast('.', "").lowercase() in SMB_IMAGE_EXTS
        // SY <--
        // 散图：当前目录 = 一卷，系列取**其父目录** —— 父目录下的兄弟目录是其它卷，
        // 读完当前卷才能自动续到下一卷（issue #2）。父目录为空（已在共享根）时退回当前目录。
        val parentRel = dirRel.substringBeforeLast('/', "")
        val seriesRel = if (isImageFile && parentRel.isNotBlank()) parentRel else dirRel
        // manga.url = 共享内系列目录（同目录的多个归档 / 多个卷目录同属一个系列）
        val mangaUrl = SmbConnectionStore.toChapterUrl(conn.id, seriesRel)
        val seriesTitle = seriesRel.substringAfterLast('/').ifBlank { conn.share }.ifBlank { fileName }
        val chapterUrl = if (isImageFile) {
            SmbConnectionStore.toChapterUrl(conn.id, dirRel) + "/"
        } else {
            SmbConnectionStore.toChapterUrl(conn.id, relPath)
        }
        // SY --> Komiho: 诊断——SMB 打开入口日志（与 [openWebDavTestFile] 同口径）。
        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "SmbOpen",
            "打开文件 relPath=$relPath isImage=$isImageFile mangaUrl=$mangaUrl chapterUrl=$chapterUrl",
        )
        // SY <--
        val (mangaId, chapterId, initialPage) = withContext(Dispatchers.IO) {
            val mangaRepo = Injekt.get<MangaRepository>()
            val chapterRepo = Injekt.get<ChapterRepository>()
            val manga = mangaRepo.getMangaByUrlAndSourceId(mangaUrl, LocalSource.ID)
                ?: mangaRepo.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = LocalSource.ID,
                            url = mangaUrl,
                            ogTitle = seriesTitle,
                            favorite = false,
                            chapterFlags = Manga.CHAPTER_SORTING_NUMBER,
                        ),
                    ),
                ).first()
            if (manga.ogTitle != seriesTitle) {
                mangaRepo.update(MangaUpdate(id = manga.id!!, title = seriesTitle))
            }
            // Komiho (2026-11-06): 文件身份（归档才有；散图目录不支持进度显示）。
            // SMB 没有单文件 stat，列一次当前目录拿 size/mtime —— 只在打开时一次。
            val contentKey = if (isImageFile) {
                null
            } else {
                // 从文件列表点开时刚列过该目录 → 缓存命中，零额外请求；
                // 历史/书签进入时缓存为空，回退列一次。
                val meta = SmbBrowse.cachedEntry(SmbBrowse.join(dirRel, fileName))
                    ?: runCatching {
                        SmbBrowse.list(conn, password, dirRel).firstOrNull { it.name == fileName }
                    }.getOrNull()
                meta?.let { FileIdentity.of(it.size, it.lastModified) }
            }
            if (contentKey != null) {
                val existing = runCatching { chapterRepo.getChapterByContentKey(contentKey) }.getOrNull()
                if (existing != null && (existing.url != chapterUrl || existing.mangaId != manga.id!!)) {
                    // 同 Local：新路径已有别的记录时不抢，避免历史条目指错文件。
                    val taken = runCatching {
                        chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!)
                    }.getOrNull()
                    if (taken == null || taken.id == existing.id) {
                        chapterRepo.update(
                            ChapterUpdate(id = existing.id, mangaId = manga.id, url = chapterUrl),
                        )
                        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
                            "SmbOpen",
                            "按文件身份复用章节 id=${existing.id} from=${existing.url} key=$contentKey",
                        )
                    }
                }
            }
            // 散图：被点开那张图在「目录内自然序图片列表」中的下标 → 阅读器初始页。
            // 判据与排序必须和 SmbDirectoryPageLoader 一致（isImage + 自然序），否则会错页。
            // 注意：logcat 是 Any 的扩展函数，只能在有隐式接收者的作用域里用（见本 withContext）。
            val startPage = if (isImageFile) {
                runCatching {
                    SmbBrowse.list(conn, password, dirRel)
                        .filter { it.isImage }
                        .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                        .indexOfFirst { it.name == fileName }
                        .takeIf { it >= 0 }
                }.onFailure {
                    logcat(LogPriority.WARN) {
                        "[Smb] 定位点开图片失败，改从第 1 页开始: ${it.message}"
                    }
                }.getOrNull()
            } else {
                null
            }
            // SY --> Komiho: 散图 —— 系列 = 当前目录的**父目录**，其下所有子目录各成一章
            //（当前目录也在内），读完当前卷自动续到下一个目录章（issue #2）。
            // 归档 = 同目录归档全部成章。
            if (isImageFile) {
                val siblingDirs = runCatching {
                    SmbBrowse.list(conn, password, seriesRel).filter { it.isDir }
                }.onFailure {
                    logcat(LogPriority.WARN) { "[Smb] 卷目录扫描失败: ${it.message}" }
                }.getOrDefault(emptyList())
                    .sortedWith { a, b -> a.name.compareToNaturalPinyin(b.name) }
                // Komiho: 章节号按自然序兜底（s1_01/s2_01 会被抹掉季标记撞成同一个 1.0），见 ChapterNumbering。
                val smbDirNumbers = ChapterNumbering.assign(siblingDirs.map { it.name }, seriesTitle)
                siblingDirs.forEachIndexed { idx, sib ->
                    val url = SmbConnectionStore.toChapterUrl(conn.id, sib.path) + "/"
                    if (chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!) == null) {
                        chapterRepo.addAll(
                            listOf(
                                Chapter.create().copy(
                                    mangaId = manga.id!!,
                                    url = url,
                                    name = sib.name,
                                    chapterNumber = smbDirNumbers[idx],
                                    dateUpload = sib.lastModified.takeIf { it > 0 } ?: 0L,
                                ),
                            ),
                        )
                    } else {
                        // 已存在：把旧编号纠正过来，否则老库里的错序会一直保留
                        syncChapterNumber(chapterRepo, url, manga.id!!, smbDirNumbers[idx])
                    }
                }
                // 保底：扫描失败 / 当前目录不在列表里（如目录就是共享根）→ 仍建当前目录单章，
                // 保证这次点开的图一定读得到。
                if (chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!) == null) {
                    val dirName = dirRel.substringAfterLast('/').ifBlank { seriesTitle }
                    chapterRepo.addAll(
                        listOf(
                            Chapter.create().copy(
                                mangaId = manga.id!!,
                                url = chapterUrl,
                                name = dirName,
                                chapterNumber = 1.0,
                            ),
                        ),
                    )
                }
                // SY <--
                } else {
                // 保留 SmbEntry（而不是只留 path）：建章节时要写 content_key，它由
                // size+lastModified 算出；没有这两个字段，顺序续读后除第一卷外都查不到进度。
                val siblings = runCatching {
                    SmbBrowse.list(conn, password, dirRel).filter { it.isArchive }
                }.onFailure {
                    logcat(LogPriority.WARN) { "[Smb] 章节扫描失败，仅打开当前文件: ${it.message}" }
                }.getOrDefault(emptyList())
                // 当前文件可能不在扫描结果里（扫描失败 / 刚上传），补一条带元信息的占位。
                val currentSibling = siblings.firstOrNull { it.path == relPath }
                    ?: SmbBrowse.cachedEntry(relPath)
                    ?: SmbEntry(name = fileName, isDir = false, path = relPath, size = 0L, lastModified = 0L)
                // Komiho: 显式按文件名自然序排 —— 原先直接用 SMB 返回的顺序建章节，
                // 服务器顺序变了章节顺序就会变（且自然序下标兜底也没了意义）。
                val orderedSiblings = (siblings.filterNot { it.path == relPath } + currentSibling)
                    .sortedWith { a, b ->
                        a.name.compareToNaturalPinyin(b.name)
                    }
                // Komiho: 章节号按自然序兜底（见 ChapterNumbering）。
                val siblingNumbers = ChapterNumbering.assign(orderedSiblings.map { it.name }, seriesTitle)
                // Komiho (2026-11-07): 诊断「为什么整目录只有第一卷有 content_key」——
                // 若 meta 远小于 total，说明服务器在列目录时没给 size/mtime，
                // 那种情况下只能靠文件浏览器的 URL 通道兜底（进度仍能显示）。
                eu.kanade.tachiyomi.diagnostic.DiagLog.d(
                    "SmbOpen",
                    "siblings=${orderedSiblings.size} " +
                        "meta=${orderedSiblings.count { FileIdentity.of(it.size, it.lastModified) != null }}",
                )
                orderedSiblings.forEachIndexed { idx, sib ->
                    val url = SmbConnectionStore.toChapterUrl(conn.id, sib.path)
                    // Komiho (2026-11-07): 建章节时就写文件身份（见 WebDAV / 本地同款注释）。
                    val sibKey = FileIdentity.of(sib.size, sib.lastModified)
                    val existing = chapterRepo.getChapterByUrlAndMangaId(url, manga.id!!)
                    if (existing == null) {
                        val name = sib.name.substringBeforeLast('.').ifBlank { sib.name }
                        chapterRepo.addAll(
                            listOf(
                                Chapter.create().copy(
                                    mangaId = manga.id!!,
                                    url = url,
                                    name = name,
                                    chapterNumber = siblingNumbers[idx],
                                    contentKey = sibKey,
                                ),
                            ),
                        )
                    } else {
                        // 已存在：把旧编号纠正过来，否则老库里的错序会一直保留
                        syncChapterNumber(chapterRepo, url, manga.id!!, siblingNumbers[idx])
                        // 老数据补 key：升级前建的章节 content_key 为空，顺序续读同样看不到进度。
                        if (sibKey != null && existing.contentKey != sibKey) {
                            existing.id?.let { chapterRepo.updateChapterContentKey(it, sibKey) }
                        }
                    }
                }
            }
            val chapter = chapterRepo.getChapterByUrlAndMangaId(chapterUrl, manga.id!!)
                ?: error(context.getString(R.string.webdav_chapter_write_failed))
            // Komiho (2026-11-06): 归档/PDF 的 startPage 恒为 null，这里兜底成章节自身进度 ——
            // 否则 ChapterLoader 会因「已读章节」跳过 last_page_read（要求
            // !read || preserveReadingPosition || page != null），从文件入口进来就从第 1 页开始，
            // 而历史入口因为显式传了 lastPageRead 才正常。`page != null` 同时让该守卫放行。
            // 新建的章节也要补上身份，否则下次打开还是查不到（老库渐进补齐）。
            if (contentKey != null && chapter.contentKey != contentKey) {
                chapterRepo.updateChapterContentKey(chapter.id!!, contentKey)
            }
            Triple(manga.id!!, chapter.id!!.toLong(), startPage ?: chapter.lastPageRead.toInt())
        }
        eu.kanade.tachiyomi.diagnostic.DiagLog.i(
            "SmbOpen",
            "启动阅读器 manga=$mangaId chapter=$chapterId page=$initialPage",
        )
        context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId, initialPage))
    } catch (e: Throwable) {
        eu.kanade.tachiyomi.diagnostic.DiagLog.e("SmbOpen", "打开文件失败 relPath=$relPath", e)
        // SY: broken pipe 等服务器断连翻成人话，其余原样。
        val msg = if (smbIsConnectionReset(e)) context.getString(R.string.smb_conn_reset) else e.message
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.open_failed, msg),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}
// SY <--

// SY --> Komiho: 本地模式「历史 / 书签」tab（章节级书签，复用现有 history / chapters.bookmark 表）。
// 历史 = 最近阅读（按来源过滤）；书签 = 已加书签的章节。点列表项 → ReaderActivity 续读；
// 书签项长按 → 取消书签。两者都只在「本地来源」下出现（MainTab.fileOnly）。

/** 本地 tab 的空态提示（图标 + 文案，居中）。 */
@Composable
private fun LocalEmptyHint(icon: ImageVector, text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

// ---- 性能缓存：避免滚动时反复 SAF/IPC/开档导致卡顿 ----
private val fileResolveCache = Collections.synchronizedMap(LinkedHashMap<String, UniFile?>(256, 0.75f, true))
private val pageCountCache = Collections.synchronizedMap(LinkedHashMap<String, Int>(1024, 0.75f, true))
private data class FileStat(val size: Long, val modified: Long)
private val fileStatCache = Collections.synchronizedMap(LinkedHashMap<String, FileStat>(1024, 0.75f, true))

/** 从章节 URL 重建真实的 UniFile（带缓存）。新格式为真实绝对路径，直接用
 *  [LocalSourceFileSystem.resolveUnderBase] 映射到当前根；旧版相对路径（不含前导 '/'）
 *  兜底按段下钻，保证升级前已存在的同模式书签/历史仍能打开（跨模式旧条目重开一次即迁移）。 */
private fun resolveLocalFile(chapterUrl: String): UniFile? {
    fileResolveCache[chapterUrl]?.let { return it }
    val fs = Injekt.get<LocalSourceFileSystem>()
    val result = fs.resolveUnderBase(chapterUrl) ?: run {
        if (chapterUrl.startsWith('/')) {
            null
        } else {
            // 兼容旧版相对路径
            val base = fs.getBaseDirectory() ?: return@run null
            var cur = base
            for (seg in chapterUrl.split('/')) {
                if (seg.isBlank()) continue
                cur = cur.findFile(seg) ?: return@run null
            }
            cur
        }
    }
    return result.also { fileResolveCache[chapterUrl] = it }
}

/**
 * Komiho (2026-11-06): 远程章节的 URL 不落在本地文件系统上，不能按「本地文件是否存在」
 * 判定可用性，否则 WebDAV/SMB 书签会被误判成失效。
 */
private fun isRemoteChapterUrl(chapterUrl: String): Boolean =
    chapterUrl.startsWith("webdav:") || chapterUrl.startsWith("smb:") || chapterUrl.contains("://")

/**
 * Komiho (2026-11-06): 判断一个章节对应的文件是否还在。必须在 IO 线程调用。
 * [resolveLocalFile] 有进程内缓存，删掉文件后可能仍返回删除前的 UniFile 对象，
 * 所以一定要再查一次 `exists()`，不能只看解析结果是否为 null。
 */
private fun localChapterFileAvailable(chapterUrl: String): Boolean {
    if (isRemoteChapterUrl(chapterUrl)) return true
    return resolveLocalFile(chapterUrl)?.exists() == true
}

/** 文件元信息（大小/修改时间），带缓存，避免重复 SAF IPC。file 未解析时不缓存（避免陈旧 0）。 */
private fun getFileStat(chapterUrl: String, file: UniFile?): FileStat {
    if (file == null) return FileStat(0, 0)
    fileStatCache[chapterUrl]?.let { return it }
    val s = FileStat(file.length() ?: 0L, file.lastModified() ?: 0L)
    fileStatCache[chapterUrl] = s
    return s
}

/** 格式化文件大小。 */
private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 * 1024 -> "%.2f TB".format(bytes / (1024.0 * 1024 * 1024 * 1024))
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/** 格式化时间戳为 yyyy-MM-dd HH:mm。 */
private fun formatDateTime(timeMs: Long): String {
    if (timeMs <= 0) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timeMs))
}

/** 统计本地章节总页数（目录直接数图片；归档/EPUB 用 ArchiveReader 数图片条目）。结果按 URL 缓存，避免滚动反复开档。file 未解析时不缓存（避免陈旧 0）。 */
private suspend fun countChapterPages(context: Context, url: String, file: UniFile?): Int {
    if (file == null) return 0
    pageCountCache[url]?.let { return it }
    val n = withContext(Dispatchers.IO) {
        runCatching {
            when {
                file.isDirectory -> {
                    file.listFiles()
                        ?.filter { !it.isDirectory && ImageUtil.isImage(it.name) }
                        ?.size ?: 0
                }
                Archive.isSupported(file) || file.extension.equals("epub", true) -> {
                    file.archiveReader(context).use { reader ->
                        reader.useEntries { entries ->
                            entries.count { it.isFile && ImageUtil.isImage(it.name) }
                        }
                    }
                }
                // Komiho (2026-10-01): PDF 一直落在这里返回 0（历史行显示「未知」）——
                // 用系统 PdfRenderer 取页数。SAF 不能拿 filePath 判定（content:// 可能解码出
                // 真实路径但直开 EACCES），按 uri scheme：file:// 才走路径，否则描述符直开。
                file.name?.endsWith("pdf", ignoreCase = true) == true -> {
                    if (file.uri?.scheme == "file" && file.filePath != null) {
                        PdfRenderFallback.getPageCount(file.filePath!!)
                    } else {
                        runCatching {
                            context.contentResolver.openFileDescriptor(file.uri, "r")?.use {
                                PdfRenderFallback.getPageCount(it)
                            } ?: 0
                        }.getOrDefault(0)
                    }
                }
                else -> 0
            }
        }.getOrDefault(0)
    }
    pageCountCache[url] = n
    return n
}

// SY --> Komiho: resolveCoverUri 已移除——它只认目录，归档/EPUB 直接返回 null
//（压缩文件因此一直没有封面）。历史 / 书签 / 浏览 tab 现在统一走 LocalCoverFetcher，
// 目录与归档都能取到首图，且共用 Komga 的缓存池与上限。
// SY <--

// SY --> Komiho: 「打开文件位置」已改为应用内跳转（openLocationInApp → 浏览 tab
// 定位所在目录），不再调起系统文件管理器，原 openFileLocation(ACTION_VIEW 目录) 移除。
// SY <--

/** 本地历史/书签共用条目行：左侧封面、标题（与「⋯」按钮并排）、副标题、大小/日期、进度条。
 *  moreMenu 为右侧「⋯」展开的菜单内容（历史=汇聚+删除；书签=取消书签）。 */
@Composable
private fun LocalFileRow(
    context: Context,
    title: String,
    subtitle: String,
    fileSize: Long,
    dateTime: Long,
    lastPageRead: Long,
    totalPages: Int,
    /** 封面请求体：[LocalCoverData]（本地卷，归档可拆包取首图）或封面 URL 字符串。 */
    coverModel: Any?,
    /** 来源标识（本地/WebDAV/SMB）：历史/书签共用存储，行内以徽章区分。null = 不显示。 */
    sourceBadge: String? = null,
    /** 文件已删除时置灰、行点击失效；「⋯」菜单仍可用（要留删除书签的入口）。 */
    enabled: Boolean = true,
    onClick: () -> Unit,
    moreMenu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val progress = if (totalPages > 0) (lastPageRead + 1).toFloat() / totalPages.toFloat() else 0f
    val progressText = if (totalPages > 0) {
        "${lastPageRead + 1}/$totalPages · ${(progress * 100).roundToInt()}%"
    } else {
        "${lastPageRead + 1}p"
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 封面
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(56.dp, 74.dp),
        ) {
            if (coverModel != null) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context).data(coverModel).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (EinkMotion.isAnimationOff) {
                                CircularProgressIndicator(progress = { 0.25f }, modifier = Modifier.size(20.dp))
                            } else {
                                CircularProgressIndicator(Modifier.size(20.dp))
                            }
                        }
                    },
                    error = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // 标题行：标题 + 来源徽章 + 右侧「⋯」按钮（并排）
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (sourceBadge != null) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = sourceBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            // SY: 来源名称可能很长（连接名，或无名时回退 baseUrl），
                            // 限宽 + 省略号，避免把标题和三点菜单挤出屏幕。
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 96.dp)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Box {
                    // 不用 IconButton：它强制 48dp 最小触摸尺寸，图标居中会让三点右端内缩 12dp，
                    // 与下方进度条右端对不齐。改用定宽 Box + 图标靠右对齐，视觉上与进度条右端齐平。
                    Box(
                        modifier = Modifier
                            .size(width = 32.dp, height = 32.dp)
                            .clickable { menuExpanded = true },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        moreMenu { menuExpanded = false }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            // 元信息行：文件大小（远程/未知时不显示）+ 阅读时间（历史/书签行传入，无记录不显示）
            val metaLine = listOfNotNull(
                formatFileSize(fileSize).takeIf { fileSize > 0 },
                formatDateTime(dateTime).takeIf { dateTime > 0 },
            ).joinToString(" · ")
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                drawStopIndicator = {},
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = progressText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 一本「卷/文件」（chapter）合并后的历史记录：代表项（最近一次阅读）+ 全部阅读会话。
 *  本地模型里 series=manga、volume=chapter，故按 chapterUrl（卷文件路径）聚合，
 *  不能用 mangaId（会把整系列压成一行）。 */
private data class MergedBook(
    val chapterUrl: String,
    val rep: LocalHistoryItem,
    val all: List<LocalHistoryItem>,
)

/** 历史 tab：按卷（chapterUrl）合并的最近阅读；3-dot 菜单提供「汇聚」与「删除记录」。 */
// SY --> Komiho: 来源仪表盘（方案 B 启动首页）。
// 每来源一张卡：卡片头是来源（名称 + 类型 + 进入来源），下面是最近 N 条阅读记录
// （N 为该来源的「最近显示」条数，来源管理眼睛弹窗设置；默认回落全局 3）。每条只给四件事：
// 名称（书名 · 章节）、进度（页码 / 总页数 + 百分比）、最后阅读时间、续读入口。
// 旧版的「读过 X 本」已移除——它数的是历史章节数，口径既不是本也不是章，误导。
//
// 数据来源：本地/WebDAV/SMB 取本地历史库（按 chapterUrl 去重，取最近一次）；
// Komga 优先取服务器「进行中」书籍（readProgress.readDate 倒序，与 Web 面板同口径），
// 不足 N 条再用本地历史补齐。断网/无连接时自然只剩本地记录。
/**
 * Komiho 诊断：聚合页 Komga 卡的取数链路 —— 记录每本书是否被映射、被跳过的原因。
 *
 * 用 android.util.Log 而不是 logcat()：release 下 XLog 的级别是 WARN（App.setupExhLogging），
 * logcat() 的 DEBUG/INFO 会被整条吞掉，而这些信息只在真机排查时用得到。
 */
private const val TAG_KOMGA_DASH = "KomgaDash"

private fun dashLog(msg: String) {
    android.util.Log.d(TAG_KOMGA_DASH, msg)
}

/**
 * 解析 Komga 的 readDate（形如 2026-09-08T15:44:41.123456789Z）为毫秒时间戳，失败返回 0。
 * 只取到秒（尾部小数/时区忽略），不用 java.time 以避免 desugaring 风险。
 */
private fun parseKomgaReadDate(raw: String?): Long {
    if (raw.isNullOrBlank()) return 0L
    return runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).parse(raw)?.time
    }.getOrNull() ?: 0L
}

private data class DashboardRecent(
    /** 续读定位（直接喂给 ReaderActivity，绕过 ChapterLoader 的已读守卫）。 */
    val mangaId: Long,
    val chapterId: Long,
    /** 名称：书名 · 章节/卷名（一行省略）。 */
    val title: String,
    /** 0-based 页码（与 ReaderActivity 的 page 参数同口径）。 */
    val page: Int,
    /** 总页数，0 = 未知（此时只显示「第 N 页」）。 */
    val totalPages: Int,
    /** 最后阅读时间（ms），0 = 未知。 */
    val readAt: Long,
    /** 本地历史记录 id：>0 才能提供「删除记录」（服务器条目没有本地记录）。 */
    val historyId: Long = 0L,
    /** 封面请求体（本地 LocalCoverData / 远程封面缓存文件 / Komga thumbnailUrl），null=占位图标。 */
    val coverModel: Any? = null,
    /** Komiho (2026-10-01): 章节 url —— 续读时路由「打开文件位置」，退出阅读器落在书籍目录。 */
    val chapterUrl: String = "",
)

private data class SourceCardSummary(
    val recents: List<DashboardRecent>,
) {
    val canResume: Boolean get() = recents.isNotEmpty()
}

@Composable
private fun SourceDashboardPane(
    entries: List<SourceEntry>,
    refreshTick: Int,
    onOpenSource: (SourceEntry) -> Unit,
    /** 续读：先把来源/浏览位置切过去（退出阅读器后落在书籍目录），再带页码进阅读器。 */
    onResumeReading: (entry: SourceEntry, mangaId: Long, chapterId: Long, page: Int, chapterUrl: String) -> Unit,
    /** 「打开文件位置」：切到对应来源的浏览页并定位到该文件所在目录（仅文件型来源可用）。 */
    onOpenLocation: (String) -> Unit,
) {
    val context = LocalContext.current
    // SY: 每个来源显示几条最近阅读 —— 已改为按来源独立配置（来源管理眼睛弹窗，0=隐藏），
    // 这里只监听版本号流（任意来源改动时 bump）触发重算；未设置的来源回落旧全局值。
    val dashVersion by remember { DashboardPreferences.versionChanges() }
        .collectAsState(initial = DashboardPreferences.versionValue)
    val scope = rememberCoroutineScope()
    // 行内「删除记录」后重算摘要（produceState 的 key）。
    var deleteTick by remember { mutableIntStateOf(0) }
    // SY: WebDAV 封面档位>0 时摘要构建会触发补拉，落盘 bump 版本号后重算出封面。
    val webdavCoverTick by WebDavCoverCache.coverTick.collectAsState()
    // Komiho: 115 封面的同一套「生成完即上屏」机制。
    val cloud115CoverTick by Cloud115CoverCache.coverTick.collectAsState()
    val summaries by produceState<Map<String, SourceCardSummary>>(
        emptyMap(),
        entries,
        refreshTick,
        dashVersion,
        deleteTick,
        webdavCoverTick,
        cloud115CoverTick,
    ) {
        value = withContext(Dispatchers.IO) {
            class Agg {
                val items = mutableListOf<LocalHistoryItem>()
                var last: LocalHistoryItem? = null
                fun add(item: LocalHistoryItem) {
                    items.add(item)
                    if (last == null || (item.readAt?.time ?: 0L) > (last?.readAt?.time ?: 0L)) last = item
                }
                /** 按卷（chapterUrl）去重取最近一次，再按时间倒序取前 [limit] 条。 */
                fun recents(limit: Int): List<LocalHistoryItem> =
                    items.groupBy { it.chapterUrl }
                        .mapNotNull { (_, recs) -> recs.maxByOrNull { it.readAt?.time ?: 0L } }
                        .sortedByDescending { it.readAt?.time ?: 0L }
                        .take(limit)
            }
            val local = Agg()
            // SY: Komga 同样是「每连接一条来源」，但本地历史统一挂在 KomgaSource.ID 下、
            // url 不带 connId，无法反查是哪条连接读的——故历史先全部归入这个回落池，
            // 只有「激活连接」的卡片会拿它补齐（见下方 komgaCards 的构建）。
            val komgaLocal = Agg()
            val komgaConns = KomgaPreferences(context.applicationContext).connections()
            val webdav = mutableMapOf<String, Agg>()
            // SY --> Komiho Phase7: SMB 摘要分桶（smb://<connId>/<relPath> → smb:<connId>）。
            val smb = mutableMapOf<String, Agg>()
            // SY <--
            // Komiho: 115 摘要分桶（115://<connId>/... → 115:<connId>）。
            val cloud115 = mutableMapOf<String, Agg>()
            val repo = Injekt.get<HistoryRepository>()
            val getManga = Injekt.get<GetManga>()
            val mangaRepo = Injekt.get<MangaRepository>()
            val conns = WebDavConnectionStore.all()
            // 本地/WebDAV：同一来源 ID，按 chapterUrl 前缀归类。
            runCatching { repo.getHistoryBySourceDetailed(LocalSource.ID).first() }.getOrDefault(emptyList()).forEach { item ->
                val url = item.chapterUrl
                when {
                    // 分桶键必须是**当前连接 id**：URL 里可能是合并前的旧 connId，直接用会让
                    // 这批历史落进永不匹配的桶（聚合页/仪表盘看不到）。
                    url.startsWith("smb://") ->
                        SmbConnectionStore.matchConnection(url)?.let {
                            smb.getOrPut(SOURCE_ID_SMB_PREFIX + it.id) { Agg() }.add(item)
                        }
                    url.startsWith("webdav://") ->
                        WebDavConnectionStore.match(url)?.let {
                            webdav.getOrPut("webdav:" + it.id) { Agg() }.add(item)
                        }
                    url.startsWith("115://") ->
                        Cloud115ConnectionStore.match(url)?.let {
                            cloud115.getOrPut(SOURCE_ID_CLOUD115_PREFIX + it.id) { Agg() }.add(item)
                        }
                    url.startsWith("webdav:") -> {
                        // 旧格式 webdav:<URL>（Phase3）：baseUrl 最长前缀匹配连接。
                        val full = WebDavConnectionStore.extractFullUrl(url)
                        conns.filter { full.startsWith(it.baseUrl) }
                            .maxByOrNull { it.baseUrl.length }
                            ?.let { webdav.getOrPut("webdav:" + it.id) { Agg() }.add(item) }
                    }
                    else -> local.add(item)
                }
            }
            // Komga：历史统一挂在 KomgaSource.ID 下（无记录时卡片回落引导语）。
            runCatching { repo.getHistoryBySourceDetailed(KomgaSource.ID).first() }.getOrDefault(emptyList()).forEach { komgaLocal.add(it) }
            // SY: 封面回退链与历史/书签行同口径（本地文件 → WebDAV 缓存 → SMB 缓存）。
            // 注意：Komga 封面不走 coverOf（需挂起解析 Manga + 鉴权 fetcher），单独在下方 suspend 块处理。
            // Komiho (2026-10-02): coverOf 在摘要构建里映射**全量**历史条目，WebDAV 只读缓存
            // （coverCachedOnly）不触发生成——否则会把整份历史灌进限流队列，当前屏幕全排队。
            val coverOf: (LocalHistoryItem?) -> Any? = { item ->
                val url = item?.chapterUrl
                if (url == null ||
                    url.startsWith(KomgaSource.BOOK_URL_PREFIX) ||
                    url.startsWith(KomgaSource.SERIES_URL_PREFIX)
                ) {
                    null
                } else {
                    resolveLocalFile(url)?.let { LocalCoverData(it, runCatching { it.lastModified() }.getOrDefault(0L)) }
                        ?: item.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: WebDavCoverCache.coverCachedOnly(context, url)
                        ?: SmbCoverCache.existingCoverFile(context, url)
                        // Komiho: 115 只读缓存（不在摘要构建里触发生成，避免把整份历史灌进限流队列）。
                        ?: Cloud115CoverCache.coverCachedOnly(context, url)
                }
            }
            // SY: Komga 封面必须走 MangaCoverFetcher（按 source 解析 KomgaSource 带上鉴权头）。
            // 直接传裸 URL 会用默认 network fetcher（无鉴权 → 401 无封面），所以这里解析出 Manga
            // 对象交回渲染层触发该 fetcher，并依赖 ensureManga 写入的 ogThumbnailUrl。
            // 补偿：升级前插入的旧记录 ogThumbnailUrl=null，按连接 baseUrl 即时补全并落库，
            // 这样无需重新打开书，聚合页 Komga 卡片也能立刻出封面。
            var komgaCover: Any? = null
            val komgaLast = komgaLocal.last
            if (komgaLast != null) {
                var manga = runCatching { getManga.await(komgaLast.mangaId) }.getOrNull()
                if (manga != null) {
                    val base = runCatching { KomgaPreferences(context.applicationContext).connection().baseUrl }
                        .getOrNull()?.trimEnd('/')
                    if (manga.thumbnailUrl.isNullOrBlank()) {
                        val seriesId = manga.url.removePrefix(KomgaSource.SERIES_URL_PREFIX)
                        if (!seriesId.isBlank() && !base.isNullOrBlank()) {
                            runCatching {
                                mangaRepo.update(MangaUpdate(id = manga.id, thumbnailUrl = "$base/api/v1/series/$seriesId/thumbnail"))
                            }
                            manga = getManga.await(komgaLast.mangaId) ?: manga
                        }
                    }
                    // Komiho: 离线回落也用「书的封面」而非系列封面。book.id 取自本地历史的
                    // chapterUrl（BOOK_URL_PREFIX + bookId）；base 取不到时回落旧系列封面行为。
                    val bookId = if (komgaLast.chapterUrl.startsWith(KomgaSource.BOOK_URL_PREFIX)) {
                        komgaLast.chapterUrl.removePrefix(KomgaSource.BOOK_URL_PREFIX)
                    } else {
                        ""
                    }
                    komgaCover = if (bookId.isNotBlank() && !base.isNullOrBlank()) {
                        manga.takeIf { !it.thumbnailUrl.isNullOrBlank() }
                            ?.copy(ogThumbnailUrl = "$base/api/v1/books/$bookId/thumbnail")
                    } else {
                        manga.takeIf { !it.thumbnailUrl.isNullOrBlank() }
                    }
                }
            }
            // SY: 历史记录 → 卡片条目。总页数取阅读器回填的内存备忘（未读过则 0，只显示页码）。
            val toRecents: (List<LocalHistoryItem>) -> List<DashboardRecent> = { list ->
                list.map { item ->
                    val mangaTitle = item.mangaTitle.trim()
                    val chapterName = item.chapterName.trim()
                    val title = when {
                        mangaTitle.isEmpty() -> chapterName
                        chapterName.isEmpty() || chapterName == mangaTitle -> mangaTitle
                        else -> "$mangaTitle · $chapterName"
                    }
                    DashboardRecent(
                        mangaId = item.mangaId,
                        chapterId = item.chapterId,
                        title = title,
                        page = item.lastPageRead.toInt(),
                        totalPages = ChapterPageCountMemo.get(item.chapterUrl),
                        readAt = item.readAt?.time ?: 0L,
                        historyId = item.id,
                        coverModel = coverOf(item),
                        chapterUrl = item.chapterUrl,
                    )
                }
            }
            // SY: build 带上该来源的 per-source 条数（0 已被 visibleOnDashboard 过滤，
            // 这里只会拿到 1..7；未设置的来源回落旧全局值）。
            val build: (Agg, Int) -> SourceCardSummary = { agg, limit ->
                SourceCardSummary(toRecents(agg.recents(limit)))
            }
            // Komiho: Komga 卡取 Komga API 的「继续阅读」口径 —— readProgress.readDate 最新的
            // 「进行中」（read_status=IN_PROGRESS）书籍，与 Home 的「继续阅读」及 Komga Web 面板一致。
            // 服务器拿到结果时**只显示服务器结果**，不再掺本地历史补齐（补齐会混入已读完的书，
            // 把「最近阅读」语义带进「继续阅读」口径）。
            // fallback 只在服务器**完全**拿不到结果时兜底（未连接 / 断网 / 映射全失败），
            // 正常联网时它不会被用到 —— 否则卡片会直接变空白。
            // Komga 本地历史行的封面走 coverOf 会拿到 null（Komga url 不进本地封面回退链），
            // 首条补上按 series 解析出的 Komga 封面，与改动前的卡片封面一致。
            // 本地历史回落只给「激活连接」那张卡（本地历史无法区分是哪个连接读的，
            // 若每张卡都塞同一份，两张卡内容会完全一样）。
            val activeKomgaConnId = runCatching {
                KomgaPreferences(context.applicationContext).activeConnectionId
            }.getOrNull().orEmpty()
            val activeKomgaLimit = DashboardPreferences.limitFor(
                SOURCE_ID_KOMGA_PREFIX + activeKomgaConnId,
            ).coerceAtLeast(1)
            val komgaLocalRecents = toRecents(komgaLocal.recents(activeKomgaLimit * 2)).mapIndexed { i, r ->
                if (i == 0 && r.coverModel == null) r.copy(coverModel = komgaCover) else r
            }
            // 每条 Komga 连接一张卡：主体按**该连接**拉服务器「进行中」记录。
            val komgaCards = komgaConns.associate { conn ->
                val key = SOURCE_ID_KOMGA_PREFIX + conn.id.ifBlank { conn.baseUrl }
                val fallback = if (conn.id == activeKomgaConnId) komgaLocalRecents else emptyList()
                val n = DashboardPreferences.limitFor(key).coerceAtLeast(1)
                var card = SourceCardSummary(fallback.take(n))
                runCatching {
                    val client = KomgaApiClient(conn)
                    val books = client.getBooks(
                        readStatus = "IN_PROGRESS",
                        sort = "readProgress.readDate,desc",
                        size = n,
                    ).content
                    // 同一系列只解析一次：ensureChapters 会拉整系列书籍，别为同系列多本书重复拉。
                    val seriesCache = HashMap<String, Triple<String, Manga, List<Chapter>>>()
                    // 解析失败的系列也记下来，避免同系列的多本书反复重试（每次都走一遍网络 + DB）。
                    val failedSeries = HashSet<String>()
                    var skipped = 0
                    val serverRecents = mutableListOf<DashboardRecent>()
                    books.forEach { book ->
                        val seriesId = book.seriesId
                        if (serverRecents.size >= n) return@forEach
                        if (seriesId.isNullOrBlank()) {
                            skipped++
                            dashLog("card $key: book ${book.id} '${book.name}' has no seriesId")
                            return@forEach
                        }
                        // Komiho 逐本隔离：单本失败不再中断整个 forEach。
                        // 原先 seriesCache.getOrPut 抛出的异常会一路冒泡、被最外层 runCatching 吞掉，
                        // 于是 serverRecents 变空、整卡回落本地历史，且全程没有任何日志可查。
                        val entry = runCatching {
                            if (seriesId in failedSeries) error("series $seriesId already failed")
                            seriesCache.getOrPut(seriesId) {
                                val detail = client.getSeriesDetail(seriesId)
                                // 顺带落库阅读方向与标签：已下载的书走离线路径，读取不到 series metadata。
                                val m = KomgaDbBridge.ensureManga(client, seriesId, detail.name, detail.metadata)
                                Triple(detail.name, m, KomgaDbBridge.ensureChapters(client, seriesId, m.id))
                            }
                        }.onFailure {
                            failedSeries += seriesId
                            dashLog(
                                "card $key: series $seriesId resolve failed -> " +
                                    "${it.javaClass.name}: ${it.message}",
                            )
                        }.getOrNull()
                        if (entry == null) {
                            skipped++
                            return@forEach
                        }
                        val (seriesName, manga, chapters) = entry
                        val chapter = chapters.firstOrNull { it.url == KomgaSource.BOOK_URL_PREFIX + book.id }
                        if (chapter == null) {
                            skipped++
                            dashLog(
                                "card $key: book ${book.id} not in ${chapters.size} chapters " +
                                    "of series $seriesId",
                            )
                            return@forEach
                        }
                        val chapterId = chapter.id ?: return@forEach
                        serverRecents += DashboardRecent(
                            mangaId = manga.id,
                            chapterId = chapterId,
                            title = listOf(seriesName, book.name)
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString(" · "),
                            // 服务器页号是 1-based（上报时 pageIndex + 1），回本地要减 1
                            page = ((book.readProgress?.page ?: 1) - 1).coerceAtLeast(0),
                            totalPages = book.media.pagesCount,
                            readAt = parseKomgaReadDate(book.readProgress?.readDate),
                            // Komiho: 最近阅读封面用「书的封面」而非「系列的封面」。
                            // 每本 Komga book 各自有封面，而 manga 存的是 series 缩略图；
                            // 这里只覆盖 ogThumbnailUrl 成该书(book)缩略图，source 仍指向 KomgaSource，
                            // MangaCoverFetcher 便会带鉴权拉该书封面（裸 URL 会 401 无图）。
                            coverModel = manga.takeIf { !it.thumbnailUrl.isNullOrBlank() }
                                ?.copy(ogThumbnailUrl = client.bookThumbnailUrl(book.id)),
                        )
                    }
                    dashLog(
                        "card $key: books=${books.size} mapped=${serverRecents.size} " +
                            "skipped=$skipped fallback=${card.recents.size}",
                    )
                    if (serverRecents.isNotEmpty()) {
                        // 只显示服务器结果，不再掺本地历史补齐（见上方口径说明）。
                        // fallback 保留为 card 的初始值，仅在服务器完全拿不到结果时兜底。
                        card = SourceCardSummary(serverRecents.sortedByDescending { it.readAt }.take(n))
                    }
                }.onFailure {
                    dashLog("card $key: server path threw ${it.javaClass.name}: ${it.message}")
                }
                key to card
            }
            mapOf(SOURCE_ID_LOCAL to build(local, DashboardPreferences.limitFor(SOURCE_ID_LOCAL))) + komgaCards +
                webdav.mapValues { (key, agg) -> build(agg, DashboardPreferences.limitFor(key)) } +
                // SY --> Komiho Phase7: SMB 卡片摘要。
                smb.mapValues { (key, agg) -> build(agg, DashboardPreferences.limitFor(key)) } +
                // Komiho: 115 卡片摘要。
                cloud115.mapValues { (key, agg) -> build(agg, DashboardPreferences.limitFor(key)) }
            // SY <--
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        entries.forEach { entry ->
            val recents = summaries[entry.id]?.recents.orEmpty()
            val typeLabel = when (entry.kind) {
                SourceKind.Komga -> "Komga"
                SourceKind.WebDav -> "WebDAV"
                SourceKind.Smb -> "SMB"
                SourceKind.Cloud115 -> "115"
                SourceKind.Local -> composeStringResource(R.string.source_local)
            }
            // SY: 卡片不再区分「当前来源」底色——启动时当前来源恢复自上次浏览，
            // 单独把一张卡染成主色看起来像「默认选中了最后阅读的那个来源」，观感奇怪。
            // 现在所有卡片统一底色。
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                // 卡片头 = 来源（名称 + 类型 chip）+ 进入来源按钮。整卡不再可点：点行才是续读。
                val enterSourceDesc = composeStringResource(R.string.dashboard_enter_source)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSource(entry) }
                        .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // 本地源名恒为「本地」，再挂一个同名 chip 会变成「本地 本地」，故跳过；
                    // 其余来源一律显示类型 chip —— 否则用户把连接命名成「115」时，卡片头
                    // 只剩一个「115」文本，看不出这是哪类来源。
                    if (entry.kind != SourceKind.Local) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            Text(
                                text = typeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // SY: 右侧按钮恒为「进入来源」（切到该来源的内容首页，保留最后浏览目录记忆）。
                    IconButton(onClick = { onOpenSource(entry) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = enterSourceDesc,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (recents.isEmpty()) {
                    Text(
                        text = when (entry.kind) {
                            SourceKind.Komga -> composeStringResource(R.string.dashboard_komga_hint)
                            else -> composeStringResource(R.string.dashboard_no_history)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    recents.forEachIndexed { index, item ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        DashboardRecentRow(
                            context = context,
                            item = item,
                            onClick = { onResumeReading(entry, item.mangaId, item.chapterId, item.page, item.chapterUrl) },
                            onReadFromStart = { onResumeReading(entry, item.mangaId, item.chapterId, 0, item.chapterUrl) },
                            onDelete = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching { Injekt.get<HistoryRepository>().resetHistory(item.historyId) }
                                    }
                                    deleteTick++
                                }
                            },
                            // historyId > 0 即文件型来源（本地/WebDAV/SMB）；Komga 条目没有本地历史，
                            // 也没有可定位的本地目录，不给这一项。
                            onOpenLocation = if (item.historyId > 0L) {
                                ({ onOpenLocation(item.chapterUrl) })
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
        // SY: 原底部「+ 来源管理」卡已移除，入口改为顶栏图标（见 KomgaMainScreen 的 actions）。
    }
}

/**
 * 聚合页卡片里的「最近阅读」行：封面 + 名称 + 进度条（页码/总页数 · 百分比）+ 最后阅读时间。
 * 点行 = 续读；右侧 ⋯ = 从头阅读 / 删除记录 / 打开文件位置
 *（服务器条目无本地历史、也没有本地目录，只给「从头阅读」）。
 */
@Composable
private fun DashboardRecentRow(
    context: Context,
    item: DashboardRecent,
    onClick: () -> Unit,
    onReadFromStart: () -> Unit,
    onDelete: () -> Unit,
    /** 文件型来源（本地/WebDAV/SMB）才有；null 时不显示「打开文件位置」。 */
    onOpenLocation: (() -> Unit)? = null,
) {
    val total = item.totalPages
    val page = (item.page + 1).coerceAtLeast(1)
    val progress = if (total > 0) (page.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val progressText = if (total > 0) {
        "$page/$total · ${(progress * 100).roundToInt()}%"
    } else {
        composeStringResource(R.string.dashboard_recent_page, page)
    }
    val ago = if (item.readAt > 0) {
        DateUtils.getRelativeTimeSpanString(item.readAt).toString()
    } else {
        null
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(40.dp, 54.dp),
        ) {
            if (item.coverModel != null) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context).data(item.coverModel).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    error = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    // 定宽 Box + 图标靠右：与下方进度条右端对齐（IconButton 的 48dp 会内缩）。
                    Box(
                        modifier = Modifier
                            .size(width = 28.dp, height = 28.dp)
                            .clickable { menuExpanded = true },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(composeStringResource(R.string.dashboard_recent_from_start)) },
                            onClick = {
                                menuExpanded = false
                                onReadFromStart()
                            },
                        )
                        if (item.historyId > 0L) {
                            DropdownMenuItem(
                                text = { Text(composeStringResource(R.string.local_history_delete)) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                        // 打开文件位置：与历史 tab 同口径（应用内切到浏览页并定位所在目录）。
                        val openLocation = onOpenLocation
                        if (openLocation != null) {
                            DropdownMenuItem(
                                text = { Text(composeStringResource(R.string.local_open_file_location)) },
                                onClick = {
                                    menuExpanded = false
                                    openLocation()
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                drawStopIndicator = {},
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ago != null) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = ago,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
// SY <--

@Composable
private fun HistoryTabLocal(
    refreshTick: Int,
    onOpenLocation: (String) -> Unit,
    clearOpen: Boolean,
    onClearOpenChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val historyRepo = remember { Injekt.get<HistoryRepository>() }

    // SY --> Komiho: 阅读器返回后强制重查——阅读器的 last_page_read/last_read 写入是
    // 退读者侧异步落库，返回瞬间首查可能读到旧值；等一拍再查一次，保证进度/时间即时更新。
    // 同时把列表滚回顶部：新记录按时间插在最上面，不回顶的话滚动位置停在原处，
    // 用户要手动下拉才能看到刚更新的一条。
    var resumeTick by remember { mutableIntStateOf(0) }
    var queryTick by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) {
            listState.scrollToItem(0)
            delay(600)
            queryTick++
        }
    }
    // SY <--

    val items by remember(refreshTick, queryTick) {
        historyRepo.getHistoryBySourceDetailed(LocalSource.ID)
    }.collectAsState(emptyList())

    // SY: 来源名称（WebDAV 连接名）快照——WebDavConnectionStore.all() 读偏好 + JSON 解析，
    // 走 IO 线程取一次给整列表用，避免每行重复读盘。
    val webDavConns by produceState(emptyList<WebDavConnection>(), refreshTick, queryTick) {
        value = withContext(Dispatchers.IO) { WebDavConnectionStore.all() }
    }
    // SY --> Komiho Phase7: 来源名称（SMB 连接名）快照，同 webDavConns 口径。
    val smbConns by produceState(emptyList<SmbConnection>(), refreshTick, queryTick) {
        value = withContext(Dispatchers.IO) { SmbConnectionStore.all() }
    }
    // SY <--
    // Komiho: 来源名称（115 连接名）快照，同口径。
    val cloud115Conns by produceState(emptyList<Cloud115Connection>(), refreshTick, queryTick) {
        value = withContext(Dispatchers.IO) { Cloud115ConnectionStore.all() }
    }

    // 按「卷/文件」(chapterUrl) 合并：每卷取最近一次阅读作为代表，保留全部阅读会话供「汇聚」对话框。
    // 注意：本地模型 series=manga、volume=chapter，用 mangaId 聚合会把整系列压成一行，故用 chapterUrl。
    val merged = remember(items) {
        items.groupBy { it.chapterUrl }
            .mapNotNull { (chapterUrl, recs) ->
                val rep = recs.maxByOrNull { it.readAt?.time ?: 0L } ?: return@mapNotNull null
                MergedBook(chapterUrl, rep, recs.sortedByDescending { it.readAt?.time ?: 0L })
            }
            .sortedByDescending { it.rep.readAt?.time ?: 0L }
    }

    if (merged.isEmpty() && items.isEmpty()) {
        LocalEmptyHint(Icons.Filled.History, composeStringResource(R.string.local_history_empty))
        return
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(merged, key = { it.chapterUrl }) { book ->
            val rep = book.rep
            val file by produceState<UniFile?>(initialValue = null, key1 = rep.chapterUrl) {
                value = withContext(Dispatchers.IO) { resolveLocalFile(rep.chapterUrl) }
            }
            val totalPages by produceState(initialValue = 0, key1 = file, key2 = rep.chapterUrl, key3 = queryTick) {
                // 本地文件走磁盘计数；WebDAV 等远程章节无文件，取阅读器回填的内存备忘
                value = file?.let { countChapterPages(context, rep.chapterUrl, it) }
                    ?: ChapterPageCountMemo.get(rep.chapterUrl)
            }
            val stat = remember(rep.chapterUrl, file) { getFileStat(rep.chapterUrl, file) }
            // SY --> Komiho: 封面改走 LocalCoverFetcher（与 Komga 共用缓存池）。
            // 旧的 resolveCoverUri 只认目录，归档/EPUB 一直没封面；现在归档可拆包取首图。
            // WebDAV 章节（无本地文件）→ 读打开时「顺便」生成的封面缓存（无则占位图标，不触发生成）。
            val coverModel: Any? = remember(file, stat.modified, queryTick) {
                file?.let { LocalCoverData(it, stat.modified) }
                    ?: rep.thumbnailUrl?.takeIf { it.isNotBlank() }
                    // SY: WebDAV/SMB 章节（无本地文件）→ 读打开时「顺便」生成的封面缓存（无则占位图标）。
                    ?: WebDavCoverCache.coverCachedOnly(context, rep.chapterUrl)
                    ?: SmbCoverCache.existingCoverFile(context, rep.chapterUrl)
                    // Komiho: 115 章节同口径（只读缓存，不触发生成）。
                    ?: Cloud115CoverCache.coverCachedOnly(context, rep.chapterUrl)
            }
            // SY <--
            // 标题取「卷名」（章节名 / chapterUrl 末段），而非系列名；副标题展示系列名。
            val volumeTitle = rep.chapterName.ifBlank { rep.chapterUrl.trimEnd('/').substringAfterLast('/') }
            val subtitle = rep.mangaTitle

            LocalFileRow(
                context = context,
                title = volumeTitle,
                subtitle = subtitle,
                sourceBadge = chapterSourceLabel(rep.chapterUrl, webDavConns, smbConns, cloud115Conns),
                fileSize = stat.size,
                // 文件修改时间对远程章节无意义，行内改显最后阅读时间
                dateTime = rep.readAt?.time ?: 0L,
                lastPageRead = rep.lastPageRead,
                totalPages = totalPages,
                coverModel = coverModel,
                onClick = {
                    // 直接续读：把历史记录的阅读页码作为 page 传入，绕过 ChapterLoader/ReaderViewModel
                    // 里「已读章节跳过 last_page_read 恢复」的 !read 守卫（图片文件夹整本=1 章，看完即 read=true，
                    // 否则会固定跳回第一页）。page 为 0-based，与 rep.lastPageRead 一致。
                    // Komiho (2026-10-01): 顺手把浏览位置定到书所在目录 —— 退出阅读器后落在
                    // 书籍目录而不是根/上次目录。
                    onOpenLocation(rep.chapterUrl)
                    context.startActivity(ReaderActivity.newIntent(context, rep.mangaId, rep.chapterId, rep.lastPageRead.toInt()))
                },
                moreMenu = { dismiss ->
                    DropdownMenuItem(
                        text = { Text(composeStringResource(R.string.local_read_from_first)) },
                        onClick = {
                            dismiss()
                            // page=0：ChapterLoader 里 requestedPage = page ?: last_page_read，
                            // 传 0 会强制从第 1 页开始，且不删除历史记录。
                            // Komiho (2026-10-01): 与续读同口径，先定位书籍目录。
                            onOpenLocation(rep.chapterUrl)
                            context.startActivity(
                                ReaderActivity.newIntent(context, rep.mangaId, rep.chapterId, 0),
                            )
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(composeStringResource(R.string.local_history_delete)) },
                        onClick = {
                            dismiss()
                            scope.launch {
                                // 只删本卷的全部历史（多次阅读会话），而非整系列。
                                withContext(Dispatchers.IO) {
                                    book.all.forEach { historyRepo.resetHistory(it.id) }
                                }
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(composeStringResource(R.string.local_open_file_location)) },
                        onClick = {
                            dismiss()
                            // 应用内跳转：切到浏览 tab 并定位到本卷所在目录。
                            onOpenLocation(rep.chapterUrl)
                        },
                    )
                },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }

    if (clearOpen) {
        ClearHistoryDialog(
            onDismiss = { onClearOpenChange(false) },
            onConfirm = { range ->
                onClearOpenChange(false)
                scope.launch {
                    withContext(Dispatchers.IO) {
                        if (range == ClearRange.ALL) {
                            historyRepo.deleteAllHistory()
                        } else {
                            // SY: 语义 = 保留最近 [range] 的记录，清除更早的（readAt < cutoff）。
                            // 之前写成 >= cutoff，删的正好是要保留的「最近一段」，选 24 小时前
                            // 会把最近一天的记录全删光（历史本来都很新 → 看着像被全部清空）。
                            // readAt 缺失视为「很早」，一并清除。
                            val cutoff = System.currentTimeMillis() - range.millis
                            items.filter { (it.readAt?.time ?: 0L) < cutoff }
                                .forEach { historyRepo.resetHistory(it.id) }
                        }
                    }
                }
            },
        )
    }
}

/** 清除历史的时间范围（选项语义：清除该时间点**之前**的记录，保留最近一段）。
 *  millis = 从「现在」向前回溯的毫秒数；ALL 表示不限时间（清空全部）。 */
private enum class ClearRange(val millis: Long) {
    DAY(24L * 60 * 60 * 1000),
    THREE_DAYS(3L * 24 * 60 * 60 * 1000),
    WEEK(7L * 24 * 60 * 60 * 1000),
    MONTH(30L * 24 * 60 * 60 * 1000),
    ALL(0L),
}

/** 清除历史对话框：时间范围选项竖排。 */
@Composable
private fun ClearHistoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (ClearRange) -> Unit,
) {
    val options = listOf(
        R.string.local_history_clear_1d to ClearRange.DAY,
        R.string.local_history_clear_3d to ClearRange.THREE_DAYS,
        R.string.local_history_clear_1w to ClearRange.WEEK,
        R.string.local_history_clear_1m to ClearRange.MONTH,
        R.string.local_history_clear_all to ClearRange.ALL,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(composeStringResource(R.string.local_history_clear_range)) },
        text = {
            Column {
                options.forEach { (labelRes, range) ->
                    TextButton(
                        onClick = { onConfirm(range) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Text(
                            text = composeStringResource(labelRes),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(composeStringResource(R.string.local_history_cancel))
            }
        },
    )
}

/** 书签列表进程内缓存：让书签 tab 再次进入时先用上次结果即时上屏、随后后台刷新，避免每次进入都转圈。
 *  仅作 UI 提示；进程死亡即丢，下次进入重新查库（与 [ChapterPageCountMemo] 同风格）。 */
private object BookmarksMemo {
    @Volatile
    var items: List<BookmarkItem>? = null
}

/** 书签 tab：按页书签（一本书可多条），按书聚合一行，展开看多页；点页跳到该页，删除删对应书签。 */
@Composable
private fun BookmarksTabLocal(
    refreshTick: Int,
    onOpenLocation: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bookmarkRepo = remember { Injekt.get<BookmarkRepository>() }
    // 缓存优先：有上次结果就先用它即时上屏（不转圈），随后由 load() 后台刷新。
    var items by remember { mutableStateOf(BookmarksMemo.items) }
    var loading by remember { mutableStateOf(items == null) }
    var expanded by remember { mutableStateOf<Set<Long>>(emptySet()) }

    // SY: 同历史 tab——来源名称（WebDAV 连接名）快照，IO 线程取一次给整列表用。
    val webDavConns by produceState(emptyList<WebDavConnection>(), refreshTick) {
        value = withContext(Dispatchers.IO) { WebDavConnectionStore.all() }
    }
    // SY --> Komiho Phase7: 来源名称（SMB 连接名）快照，同 webDavConns 口径。
    val smbConns by produceState(emptyList<SmbConnection>(), refreshTick) {
        value = withContext(Dispatchers.IO) { SmbConnectionStore.all() }
    }
    // SY <--
    // Komiho: 来源名称（115 连接名）快照，同口径。
    val cloud115Conns by produceState(emptyList<Cloud115Connection>(), refreshTick) {
        value = withContext(Dispatchers.IO) { Cloud115ConnectionStore.all() }
    }

    fun load() {
        scope.launch {
            // 只有"从没加载过"（无缓存）才显示转圈；有缓存时静默刷新，旧列表保持可见。
            if (items == null) loading = true
            val loaded = withContext(Dispatchers.IO) {
                runCatching { bookmarkRepo.getBookmarksBySource(LocalSource.ID) }.getOrNull()
            }
            if (loaded != null) {
                items = loaded
                BookmarksMemo.items = loaded
            }
            loading = false
        }
    }

    // SY --> Komiho: 阅读器返回后强制重载——阅读进度写入是退读者侧异步落库，等一拍再查。
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(refreshTick, resumeTick) {
        if (resumeTick > 0) delay(600)
        load()
    }
    // SY <--

    val list = items
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff) }
        list.isNullOrEmpty() -> LocalEmptyHint(Icons.Filled.Bookmark, composeStringResource(R.string.local_bookmarks_empty))
        else -> {
            val groups = list.groupBy { it.chapterId }.toList()
            LazyColumn(Modifier.fillMaxSize()) {
                items(groups, key = { it.first }) { (chapterId, bms) ->
                    val first = bms.first()
                    val file by produceState<UniFile?>(initialValue = null, key1 = first.chapterUrl) {
                        value = withContext(Dispatchers.IO) { resolveLocalFile(first.chapterUrl) }
                    }
                    // 三态：null=判定中（先按可用来画，避免进 tab 时整列表闪一下灰），
                    // false=文件已删。resumeTick/refreshTick 进 key，删完文件再回来要复查。
                    val fileAvailable by produceState<Boolean?>(
                        initialValue = null,
                        key1 = first.chapterUrl,
                        key2 = resumeTick,
                        key3 = refreshTick,
                    ) {
                        value = withContext(Dispatchers.IO) { localChapterFileAvailable(first.chapterUrl) }
                    }
                    val missing = fileAvailable == false
                    val totalPages by produceState(initialValue = 0, key1 = file, key2 = first.chapterUrl, key3 = resumeTick) {
                        // 本地文件走磁盘计数；WebDAV 等远程章节无文件，取阅读器回填的内存备忘
                        value = file?.let { countChapterPages(context, first.chapterUrl, it) }
                            ?: ChapterPageCountMemo.get(first.chapterUrl)
                    }
                    val stat = remember(first.chapterUrl, file) { getFileStat(first.chapterUrl, file) }
                    // SY --> Komiho: 同上，封面走 LocalCoverFetcher（归档也能拆包取首图）；
                    // WebDAV 章节 → 打开时「顺便」生成的封面缓存（resumeTick 在 remember key 里，
                    // 阅读器回来 ON_RESUME 复查时刚生成的封面即可上屏）。
                    val coverModel: Any? = remember(file, stat.modified, resumeTick) {
                        file?.let { LocalCoverData(it, stat.modified) }
                            ?: first.thumbnailUrl?.takeIf { it.isNotBlank() }
                            // SY: WebDAV/SMB 章节 → 打开时「顺便」生成的封面缓存。
                            ?: WebDavCoverCache.coverCachedOnly(context, first.chapterUrl)
                            ?: SmbCoverCache.existingCoverFile(context, first.chapterUrl)
                            // Komiho: 115 章节同口径。
                            ?: Cloud115CoverCache.coverCachedOnly(context, first.chapterUrl)
                    }
                    // SY <--
                    // 标题取文件名（章节名 / chapterUrl 末段），副标题展示系列名 + 书签数，
                    // 与历史 tab 同口径。本地文件来源的 chapterNumber 是 ChapterNumbering
                    // 按文件名猜出来的，显示「第 X 话」对用户没有意义。
                    val volumeTitle = first.chapterName.ifBlank {
                        first.chapterUrl.trimEnd('/').substringAfterLast('/')
                    }
                    val isExpanded = expanded.contains(chapterId)
                    val firstPage = bms.minOf { it.page }

                    LocalFileRow(
                        context = context,
                        title = volumeTitle,
                        subtitle = composeStringResource(R.string.bookmarks_count_subtitle, first.mangaTitle, bms.size) +
                            (if (missing) " · 文件已删除" else ""),
                        sourceBadge = chapterSourceLabel(first.chapterUrl, webDavConns, smbConns, cloud115Conns),
                        enabled = !missing,
                        fileSize = stat.size,
                        // 文件修改时间对远程章节无意义，行内改显最后阅读时间
                        dateTime = first.lastRead?.time ?: 0L,
                        lastPageRead = firstPage.toLong(),
                        totalPages = totalPages,
                        coverModel = coverModel,
                        onClick = {
                            // 单条书签直接跳转该页；多条才展开列表（避免 1 条还弹列表）
                            if (bms.size == 1) {
                                val bm = bms.first()
                                context.startActivity(ReaderActivity.newIntent(context, bm.mangaId, chapterId, bm.page))
                            } else {
                                expanded = if (isExpanded) expanded - chapterId else expanded + chapterId
                            }
                        },
                        moreMenu = { dismiss ->
                            // 单条书签点击即跳阅读器、永不展开，删除入口只能放这里；
                            // 多条的删除在展开列表内逐条进行。
                            if (bms.size == 1) {
                                DropdownMenuItem(
                                    text = { Text(composeStringResource(R.string.reader_bookmark_remove)) },
                                    onClick = {
                                        dismiss()
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                runCatching { bookmarkRepo.removeBookmark(bms.first().id) }
                                            }
                                            load()
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(composeStringResource(R.string.local_open_file_location)) },
                                onClick = {
                                    dismiss()
                                    // 应用内跳转：切到浏览 tab 并定位到本卷所在目录。
                                    onOpenLocation(first.chapterUrl)
                                },
                            )
                        },
                    )
                    if (isExpanded) {
                        Column {
                            bms.sortedBy { it.page }.forEach { bm ->
                                BookmarkPageRow(
                                    context = context,
                                    page = bm.page,
                                    totalPages = totalPages,
                                    enabled = !missing,
                                    onClick = {
                                        context.startActivity(ReaderActivity.newIntent(context, bm.mangaId, chapterId, bm.page))
                                    },
                                    onRemove = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                runCatching { bookmarkRepo.removeBookmark(bm.id) }
                                            }
                                            load()
                                        }
                                    },
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

/** 书签 tab：展开后单条「第 N 页」书签行。点击跳到该页，右侧删除。 */
@Composable
private fun BookmarkPageRow(
    context: Context,
    page: Int,
    totalPages: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(start = 28.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Bookmark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = composeStringResource(R.string.reader_page_num, page + 1),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (totalPages > 0) {
                Text(
                    text = "${page + 1}/$totalPages",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = composeStringResource(R.string.reader_bookmark_remove),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}
// SY <--

// ---------- Downloads (offline) tab ----------

/**
 * Komiho V2: 离线下载书架。
 *
 * 纯本地、不联网：从 [KomgaDownloadStore] 读已下载 bookId 列表，经本地 DB
 * 反查 chapter（book 名 + mangaId）→ manga（series 名），列出已下载书。
 * 断网时此 tab 照常可用——点书走 KomgaReaderLauncher.open() 的离线优先逻辑。
 *
 * 封面用占位图标（离线无本地缓存封面；CBZ 内页缩略图留待后续）。
 */
private data class DownloadedChapter(
    val bookId: String,
    val bookName: String,
    val sourceOrder: Long, // Komga 系列内 book 顺序，用于组内排序
)

private data class DownloadedSeries(
    val seriesId: String,
    val seriesName: String,
    val coverPath: String = "",
    val totalBooks: Int = 0,
    val chapters: List<DownloadedChapter>,
)

@Composable
private fun DownloadsTab(
    client: KomgaApiClient,
    onBookClick: suspend (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var seriesList by remember { mutableStateOf<List<DownloadedSeries>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    // 默认全部展开（已下载的书一般不多）。
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteSeries by remember { mutableStateOf<DownloadedSeries?>(null) }

    val unknownSeries = composeStringResource(R.string.unknown_series)
    fun load() {
        loading = true
        scope.launch {
            val store = KomgaDownloadStore(context)
            // 纯本地聚合：entry 已带 seriesId/seriesName/bookName/number，离线不依赖 DB 反查。
            val grouped = store.allDownloaded().values.groupBy { it.seriesId.takeIf { id -> id.isNotBlank() } ?: it.seriesName }
            val result = grouped.mapNotNull { (_, entries) ->
                val first = entries.first()
                val seriesId = first.seriesId
                val seriesName = first.seriesName.ifBlank { unknownSeries }
                // 单本下载可能没 series meta（旧数据），用章节数兜底；新下载单本也会存封面。
                val meta = seriesId.takeIf { it.isNotBlank() }?.let { store.getSeriesMeta(it) }
                // 封面来源：系列 meta 优先；单本下载没写 meta 但已存 _covers/<seriesId>.jpg，兜底读之。
                val coverPath = meta?.coverPath?.takeIf { it.isNotBlank() && File(it).exists() }
                    ?: seriesId.takeIf { it.isNotBlank() }?.let {
                        val f = File(context.getExternalFilesDir(null), "komga/_covers/$it.jpg")
                        if (f.exists()) f.absolutePath else ""
                    } ?: ""
                val chapters = entries.map { e ->
                    val bid = e.path.substringAfterLast("/").substringBefore(".cbz").let { p ->
                        // 新文件名 001_<bookId>.cbz，旧文件名 <bookId>.cbz
                        if (p.contains("_")) p.substringAfter("_") else p
                    }
                    DownloadedChapter(
                        bookId = bid,
                        bookName = e.bookName.ifBlank { seriesName },
                        sourceOrder = e.number.toLong(),
                    )
                }.sortedBy { it.sourceOrder }
                DownloadedSeries(
                    seriesId = seriesId,
                    seriesName = seriesName,
                    coverPath = coverPath,
                    totalBooks = meta?.totalBooks ?: chapters.size,
                    chapters = chapters,
                )
            }.sortedBy { it.seriesName }
            seriesList = result
            loading = false
        }
    }

    LaunchedEffect(Unit) { load() }

    // 从阅读器返回（可能删了下载）或重进 tab 时刷新。
    val lifecycleContext = LocalContext.current
    DisposableEffect(lifecycleContext) {
        val owner = lifecycleContext as? LifecycleOwner
        if (owner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) load()
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    // 系列级删除确认框。
    pendingDeleteSeries?.let { s ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSeries = null },
            title = { Text(composeStringResource(R.string.delete_series_title)) },
            text = { Text(composeStringResource(R.string.delete_series_msg, s.seriesName, s.chapters.size)) },
            confirmButton = {
                TextButton(onClick = {
                    val sId = s.seriesId
                    scope.launch {
                        if (sId.isNotBlank()) KomgaDownloadStore(context).deleteSeries(sId)
                        else s.chapters.forEach { KomgaDownloadStore(context).deleteWithFile(it.bookId) }
                        pendingDeleteSeries = null
                        load()
                    }
                }) { Text(composeStringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteSeries = null }) { Text(composeStringResource(R.string.cancel)) } },
        )
    }

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
        }
        seriesList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = composeStringResource(R.string.downloads_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = composeStringResource(R.string.downloads_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(seriesList.size) { si ->
                    val series = seriesList[si]
                    val isExp = expanded.contains(series.seriesId.takeIf { it.isNotBlank() } ?: series.seriesName)
                    // 系列卡片头
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = if (isExp) expanded - (series.seriesId.takeIf { it.isNotBlank() } ?: series.seriesName) else expanded + (series.seriesId.takeIf { it.isNotBlank() } ?: series.seriesName) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 本地封面（离线可用）。
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(44.dp, 58.dp),
                        ) {
                            if (series.coverPath.isNotBlank()) {
                                SubcomposeAsyncImage(
                                    model = ImageRequest.Builder(context).data(File(series.coverPath)).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Book, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(series.seriesName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                composeStringResource(R.string.download_progress, series.chapters.size, series.totalBooks),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = { pendingDeleteSeries = series }) {
                            Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        }
                        Icon(
                            imageVector = if (isExp) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    // 展开后章节列表
                    if (isExp) {
                        series.chapters.forEach { ch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { scope.launch { onBookClick(ch.bookId) } }
                                    .padding(horizontal = 32.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(ch.bookName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Spacer(Modifier.width(8.dp))
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            KomgaDownloadStore(context).deleteWithFile(ch.bookId)
                                            load()
                                        }
                                    },
                                ) {
                                    Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}


// ---------- Shared components ----------

/**
 * M3: read-status filter for the Library tab.
 * Maps to Komga's `read_status` query parameter on GET /series.
 */

@Composable
fun SeriesCard(client: KomgaApiClient, series: SeriesDto, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f),
            ) {
                KomgaCover(
                    client = client,
                    url = client.seriesThumbnailUrl(series.id),
                    modifier = Modifier.fillMaxSize(),
                )
                if (series.booksUnreadCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = composeStringResource(R.string.unread_count, series.booksUnreadCount),
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = KomgaTitles.series(series),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/**
 * Komiho: 115 极简浏览面板（**保底实现，不参与路由**）。
 *
 * 正式入口是 [Cloud115BrowsePane]（面包屑/搜索/排序/显示模式齐全）。这份只保留最朴素的一版：
 * cid 栈 + 列表 + 刷新，用于排查「新面板出问题时到底是不是 UI 组件引起的」——
 * 把 Browse 分支临时指到本函数即可对照，不必改数据层。
 */
@Suppress("unused")
@Composable
private fun Cloud115BrowsePaneMini(
    conn: Cloud115Connection,
    onOpenFile: (Cloud115Entry, String) -> Unit,
    navRequest: String? = null,
    onNavConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    // rootCid 也进 key：用户改了根目录后重新进来，栈要从新根重建（否则停在旧路径）。
    var trail by remember(conn.id, conn.rootCid) {
        mutableStateOf(listOf(conn.rootCid to conn.displayName()))
    }
    var entries by remember(conn.id) { mutableStateOf<List<Cloud115Entry>>(emptyList()) }
    var loading by remember(conn.id) { mutableStateOf(false) }
    var error by remember(conn.id) { mutableStateOf<String?>(null) }
    var reloadTick by remember(conn.id) { mutableIntStateOf(0) }
    val dirBrowseFailed = composeStringResource(R.string.dir_browse_failed)

    val currentCid = trail.lastOrNull()?.first ?: conn.rootCid
    val currentLabel = trail.lastOrNull()?.second ?: conn.displayName()

    // 历史/书签「打开文件位置」：cid 在当前栈里就回退到它，否则直接定位。
    LaunchedEffect(navRequest) {
        val target = navRequest ?: return@LaunchedEffect
        val idx = trail.indexOfFirst { it.first == target }
        // 栈里没有（从历史/书签进入、或刚换了目录）→ 直接按 cid 定位，名字未知先占位。
        // 以前这里直接忽略，表现成「点了打开文件位置却停在根目录」，等于跳转失效。
        trail = if (idx >= 0) trail.take(idx + 1) else trail + (target to "…")
        onNavConsumed()
    }

    LaunchedEffect(currentCid, reloadTick) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { Cloud115Api.listBlocking(conn.id, currentCid) }
        }
        result.onSuccess { page ->
            entries = page.entries.sortedWith(
                compareByDescending<Cloud115Entry> { it.isDir }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )
        }.onFailure { e ->
            // 用资源字符串（与其它 pane 同口径），后接具体原因便于排查。
            error = e.message?.let { "$dirBrowseFailed: $it" } ?: dirBrowseFailed
        }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { if (trail.size > 1) trail = trail.dropLast(1) },
                enabled = trail.size > 1,
            ) {
                Icon(Icons.Filled.ArrowBack, contentDescription = null)
            }
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            if (loading) {
                Text(composeStringResource(R.string.cloud115_loading), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { reloadTick++ }) { Text(composeStringResource(R.string.cloud115_refresh)) }
        }
        error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        if (entries.isEmpty() && !loading && error == null) {
            Box(
                Modifier.fillMaxWidth().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    composeStringResource(R.string.cloud115_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.fid.ifBlank { it.pickCode + it.name } }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            when {
                                entry.isDir -> trail = trail + (entry.fid to entry.name)
                                entry.isArchive || entry.isImage -> onOpenFile(entry, currentLabel)
                                else -> android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.cloud115_unsupported),
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (entry.isDir) Icons.Filled.Folder else Icons.Filled.Description,
                        contentDescription = null,
                        tint = when {
                            entry.isDir -> MaterialTheme.colorScheme.primary
                            entry.isArchive -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    )
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2,
                            color = if (entry.isDir || entry.isArchive) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            },
                        )
                        if (!entry.isDir) {
                            Text(
                                text = android.text.format.Formatter.formatFileSize(context, entry.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (entry.isArchive) {
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Komiho: 115 原生来源的文件浏览器（交互与 SMB / WebDAV 对齐）。
 *
 * 复用同一套外观与偏好（显示模式 / 列数 / 排序都用 `webdavBrowse*` 键，与 SMB 一致）：
 * 面包屑可点回退、目录内搜索（可选递归子目录）、Tune 菜单。
 *
 * 与 SMB 版的三处差异：
 *  1. 目录标识是 cid，无法从 cid 反查名字（反查要多打一次接口，正是 Simple 115 提到的
 *     容易撞 770004 的地方），所以面包屑名字来自「进入时记下的名字」，跳转定位时用占位名；
 *  2. 封面**只读缓存**（打开过的书才有），不在列表里触发生成 —— 115 每个文件都要先换直链，
 *     列表级生成会把取链配额烧光；
 *  3. 非压缩包置灰，点按提示暂不支持。
 */
@Composable
private fun Cloud115BrowsePane(
    conn: Cloud115Connection,
    onOpenFile: (Cloud115Entry, String) -> Unit,
    navRequest: String? = null,
    onNavConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { Injekt.get<StoragePreferences>() }
    val dirBrowseFailed = composeStringResource(R.string.dir_browse_failed)
    val loadingMsg = composeStringResource(R.string.cloud115_loading)
    val readLabel = composeStringResource(R.string.book_status_read)

    var displayMode by remember { mutableStateOf(LibraryDisplayMode.fromPref(prefs.webdavBrowseDisplayMode.get())) }
    var sort by remember { mutableStateOf(LocalFileSort.fromPref(prefs.webdavBrowseSort.get())) }
    var columnCount by remember { mutableStateOf(prefs.webdavBrowseColumns.get()) }
    // 封面开关沿用 SMB 的键（同为「远程来源列表显示首图」语义），默认关。
    var showCover by remember { mutableStateOf(prefs.smbBrowseShowCover.get()) }
    var showOptions by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    val searchResults = remember { mutableStateListOf<Cloud115Entry>() }
    var searchScanning by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchTick by remember { mutableIntStateOf(0) }
    val searchFocus = remember { FocusRequester() }

    // 名字也进 key：连接改名后重新进来，面包屑首项要跟着变（只依赖 id 会一直是旧名）。
    val rootLabel = remember(conn.id, conn.name) { conn.displayName() }
    val memKey = remember(conn.id) { "115:" + conn.id }
    // 面包屑栈：(显示名, cid)。cid 无名字语义，所以记忆里把名字一起存（`cid|name`）。
    var trail by remember(conn.id, conn.rootCid, conn.name) {
        val saved = prefs.webdavBrowseLastPaths.get()
            .lines()
            .firstOrNull { it.substringBefore(' ') == "115:${conn.id}" }
            ?.substringAfter(' ', "")
            ?.split('\u001F')
            ?.filter { it.contains('|') }
            .orEmpty()
        mutableStateOf(
            listOf(rootLabel to conn.rootCid) +
                saved.map { item -> item.substringAfter('|') to item.substringBefore('|') },
        )
    }
    val dirCid = trail.last().second

    val browseListState = rememberLazyListState()
    val browseGridState = rememberLazyGridState()
    val scrollKey = remember(conn.id, dirCid) { "115:${conn.id}|$dirCid" }

    fun rememberScrollPosition() {
        remoteBrowseScrollMemory[scrollKey] = if (displayMode == LibraryDisplayMode.List) {
            browseListState.firstVisibleItemIndex to browseListState.firstVisibleItemScrollOffset
        } else {
            browseGridState.firstVisibleItemIndex to browseGridState.firstVisibleItemScrollOffset
        }
    }

    fun navigateTo(newTrail: List<Pair<String, String>>) {
        if (newTrail != trail) rememberScrollPosition()
        trail = newTrail
    }

    // 历史/书签「打开文件位置」：栈里有就回退，没有就按 cid 直接定位（名字用占位）。
    LaunchedEffect(navRequest) {
        val target = navRequest ?: return@LaunchedEffect
        onNavConsumed()
        if (target.isBlank()) return@LaunchedEffect
        val idx = trail.indexOfFirst { it.second == target }
        navigateTo(if (idx >= 0) trail.take(idx + 1) else trail + ("目录" to target))
    }

    // 记住上次目录（切来源/重启后回到原位置）。
    LaunchedEffect(trail) {
        val saved = trail.drop(1).joinToString("\u001F") { "${it.second}|${it.first}" }
        prefs.webdavBrowseLastPaths.set(
            prefs.webdavBrowseLastPaths.get()
                .lines()
                .filter { it.isNotBlank() && it.substringBefore(' ') != memKey }
                .plus(if (saved.isEmpty()) null else "$memKey $saved")
                .filterNotNull()
                .joinToString("\n"),
        )
    }

    var entries by remember { mutableStateOf<List<Cloud115Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(dirCid, retryTick) {
        loading = true
        errorText = null
        try {
            entries = withContext(Dispatchers.IO) { Cloud115Api.listBlocking(conn.id, dirCid).entries }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            errorText = e.message ?: dirBrowseFailed
        }
        loading = false
    }

    // 恢复上次滚动位置（列表加载完、状态就绪后再滚，否则空列表上 scrollToItem 无效）。
    LaunchedEffect(scrollKey, loading, displayMode) {
        if (loading) return@LaunchedEffect
        val saved = remoteBrowseScrollMemory[scrollKey]
        val index = saved?.first ?: 0
        val offset = saved?.second ?: 0
        if (displayMode == LibraryDisplayMode.List) {
            browseListState.scrollToItem(index, offset)
        } else {
            browseGridState.scrollToItem(index, offset)
        }
    }

    // 归档阅读进度（62/166）：size/mtime 来自列表，零额外请求。
    val progressLifecycle = LocalLifecycleOwner.current.lifecycle
    val fileProgress by produceState<Map<String, tachiyomi.domain.chapter.model.ChapterProgress>>(
        initialValue = emptyMap(),
        key1 = entries,
        key2 = dirCid,
    ) {
        val queries = entries.filter { !it.isDir && it.isArchive }.map {
            FileProgressQuery(
                name = it.name,
                size = it.size,
                mtime = it.lastModified,
                chapterUrl = Cloud115ConnectionStore.toChapterUrl(
                    conn.urlOwnerId(),
                    it.parentCid.ifBlank { dirCid },
                    it.pickCode,
                    it.name,
                ),
            )
        }
        if (queries.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        val keyToName = HashMap<String, String>(queries.size)
        val urlToName = HashMap<String, String>(queries.size)
        for (q in queries) {
            FileIdentity.of(q.size, q.mtime)?.let { key ->
                if (!keyToName.containsKey(key)) keyToName[key] = q.name
            }
            if (q.chapterUrl.isNotBlank()) urlToName[q.chapterUrl] = q.name
        }
        progressLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Injekt.get<ChapterRepository>()
                .getChapterProgressFlow(keyToName.keys.toList(), urlToName.keys.toList())
                .collect { rows -> value = mapProgressRows(rows, keyToName, urlToName) }
        }
    }

    // 搜索走官方接口 `/open/ufile/search`（在**当前目录下递归**搜，cid = 当前目录）。
    // 不做本地扫描：115 的搜索接口就是为这个场景做的，扫目录既慢又容易撞 770004。
    LaunchedEffect(searchActive, searchQuery, searchTick, dirCid) {
        if (searchActive && searchQuery.isNotBlank()) {
            delay(400) // 输入防抖
            if (!(searchActive && searchQuery.isNotBlank())) return@LaunchedEffect
            searchScanning = true
            searchError = null
            searchResults.clear()
            val result = withContext(Dispatchers.IO) {
                runCatching { Cloud115Api.searchBlocking(conn.id, searchQuery, dirCid) }
            }
            result.onSuccess { list -> searchResults.addAll(list) }
                .onFailure { e ->
                    searchError = e.message ?: dirBrowseFailed
                    logcat(LogPriority.WARN) { "[Cloud115搜索] 失败: ${e.message}" }
                }
            searchScanning = false
        } else {
            searchResults.clear()
            searchError = null
            searchScanning = false
        }
    }

    BackHandler(enabled = trail.size > 1) { navigateTo(trail.dropLast(1)) }

    val unsupportedTip = composeStringResource(R.string.cloud115_unsupported)
    val onItemOpen: (Cloud115Entry) -> Unit = { e ->
        when {
            e.isDir -> navigateTo(trail + (e.name to e.fid))
            // Komiho: 散图——点图片也进 openCloud115File，由它分流到目录章节。
            e.isArchive || e.isImage -> onOpenFile(e, trail.last().first)
            else -> android.widget.Toast.makeText(context, unsupportedTip, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val onSearchItemOpen: (Cloud115Entry) -> Unit = { e ->
        when {
            e.isDir -> {
                val idx = trail.indexOfFirst { it.second == e.fid }
                navigateTo(if (idx >= 0) trail.take(idx + 1) else trail + (e.name to e.fid))
            }
            // 递归命中项拿不到所在目录名（115 的 cid 无法反查名字），传空让系列名回落到文件名。
            e.isArchive || e.isImage -> onOpenFile(e, "")
            else -> android.widget.Toast.makeText(context, unsupportedTip, android.widget.Toast.LENGTH_SHORT).show()
        }
        searchActive = false
        searchQuery = ""
    }

    val visible = remember(entries, sort) {
        entries.sortedWith(cloud115EntryComparator(sort))
    }
    // 有关键词 = 搜索模式（结果来自接口，已含子目录）；否则显示当前目录。
    val isSearching = searchActive && searchQuery.isNotBlank()
    // 搜索结果同样按 Tune 里的排序规则展示（接口返回顺序不保证）。
    // 注意**不能**包 remember：searchResults 是 SnapshotStateList，add 只改内容不改引用，
    // 以它为 key 的 remember 永远不失效，列表会停在第一次（通常还是空）的快照上。
    val displayList = if (isSearching) {
        searchResults.sortedWith(cloud115EntryComparator(sort))
    } else {
        visible
    }
    // SY --> Komiho: 进入目录预生成封面（前 N 个归档/目录），受「显示封面」开关管；
    // 搜索结果不预生成（跨目录、条目杂），其余随滚动可见由行自身触发。
    // 切目录自增代号，令上一目录排队中的任务作废（最新目录优先）。
    val coverContext = LocalContext.current
    val dirEpoch = remember(displayList, isSearching) {
        if (isSearching) Cloud115CoverCache.currentEpoch() else Cloud115CoverCache.beginDirectory()
    }
    LaunchedEffect(displayList, isSearching, dirEpoch, showCover) {
        if (isSearching || !showCover) return@LaunchedEffect
        var enqueued = 0
        for (e in displayList) {
            if (enqueued >= CLOUD115_COVER_PREFETCH_LIMIT) break
            if (e.isDir || e.isArchive) {
                val coverUrl = if (e.isDir) {
                    Cloud115ConnectionStore.toDirectoryChapterUrl(conn.urlOwnerId(), e.fid)
                } else {
                    Cloud115ConnectionStore.toChapterUrl(
                        conn.urlOwnerId(),
                        e.parentCid.ifBlank { dirCid },
                        e.pickCode,
                        e.name,
                    )
                }
                Cloud115CoverCache.generateAsync(coverContext, coverUrl, startDelayMs = 0L, epoch = dirEpoch)
                enqueued++
            }
        }
    }
    // SY <--
    val onOpenItem: (Cloud115Entry) -> Unit = if (isSearching) {
        onSearchItemOpen
    } else { e ->
        onItemOpen(e)
        if (searchActive) {
            searchActive = false
            searchQuery = ""
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (searchActive) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = composeStringResource(R.string.cd_close_search),
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                    placeholder = { Text(composeStringResource(R.string.search_current_dir_hint)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchActive = false; searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = composeStringResource(R.string.cd_close_search),
                                )
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            // 接口搜索本身就在当前目录下递归，不需要「搜索下级目录」开关。
            LaunchedEffect(searchActive) { if (searchActive) searchFocus.requestFocus() }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 面包屑：每一级可点回退（与 SMB/WebDAV 同交互）。
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    trail.forEachIndexed { index, (name, _) ->
                        if (index > 0) {
                            Text(
                                text = "/",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { navigateTo(trail.take(index + 1)) },
                            contentPadding = PaddingValues(horizontal = 0.dp),
                        ) {
                            Text(text = name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                }
                IconButton(onClick = { searchActive = true }) {
                    Icon(Icons.Filled.Search, contentDescription = composeStringResource(R.string.cd_search))
                }
                IconButton(onClick = { showOptions = true }) {
                    Icon(Icons.Filled.Tune, contentDescription = composeStringResource(R.string.display_mode_header))
                }
            }
        }

        if (isSearching && searchScanning) {
            if (EinkMotion.isAnimationOff) {
                LinearProgressIndicator(progress = { 0.25f }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        when {
            isSearching && searchScanning && displayList.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = composeStringResource(R.string.searching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CombinedCircularProgressIndicator(progress = { 0f }, reducedMotion = EinkMotion.isAnimationOff)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = loadingMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 搜索失败与目录加载失败分开提示：搜索失败不该显示「目录加载失败」。
            errorText != null || (isSearching && searchError != null) -> Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    composeStringResource(R.string.load_failed, (searchError ?: errorText).orEmpty()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = {
                        if (isSearching && searchError != null) searchTick++ else retryTick++
                    },
                ) {
                    Text(composeStringResource(R.string.retry))
                }
            }
            displayList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (isSearching) {
                        composeStringResource(R.string.no_match_results)
                    } else {
                        composeStringResource(R.string.cloud115_empty)
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            displayMode == LibraryDisplayMode.List -> {
                LazyColumn(state = browseListState, modifier = Modifier.fillMaxSize()) {
                    items(displayList, key = { it.fid.ifBlank { it.pickCode + it.name } }) { e ->
                        Cloud115FileRow(
                            conn = conn,
                            entry = e,
                            // 用条目自己的 pid（与 openCloud115File 生成 chapterUrl 的取值一致），
                            // 这样封面缓存键和章节键严格对齐。
                            parentCid = e.parentCid.ifBlank { dirCid },
                            showCover = showCover,
                            progressText = listProgressLabel(fileProgress[e.name], readLabel),
                            onOpen = { onOpenItem(e) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            else -> {
                val isCompact = displayMode == LibraryDisplayMode.CompactGrid
                val adaptiveMin = if (isCompact) 96.dp else 128.dp
                val hSpace = if (isCompact) 4.dp else 8.dp
                val vSpace = if (isCompact) 6.dp else 12.dp
                val cells = if (columnCount > 0) {
                    GridCells.Fixed(columnCount)
                } else {
                    GridCells.Adaptive(minSize = adaptiveMin)
                }
                LazyVerticalGrid(
                    state = browseGridState,
                    columns = cells,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(hSpace),
                    verticalArrangement = Arrangement.spacedBy(vSpace),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(displayList, key = { it.fid.ifBlank { it.pickCode + it.name } }) { e ->
                        Cloud115GridItem(
                            conn = conn,
                            entry = e,
                            parentCid = e.parentCid.ifBlank { dirCid },
                            showCover = showCover,
                            titleInside = isCompact,
                            progressText = gridProgressLabel(fileProgress[e.name], readLabel),
                            onClick = { onOpenItem(e) },
                        )
                    }
                }
            }
        }
    }

    LocalBrowseOptionsMenu(
        expanded = showOptions,
        onDismiss = { showOptions = false },
        displayMode = displayMode,
        onDisplayModeChange = { displayMode = it; prefs.webdavBrowseDisplayMode.set(it.prefValue) },
        showCover = showCover,
        onShowCoverChange = { showCover = it; prefs.smbBrowseShowCover.set(it) },
        showCoverEnabled = true,
        columnCount = columnCount,
        onColumnChange = { columnCount = it; prefs.webdavBrowseColumns.set(it) },
        sort = sort,
        onSortModeChange = { sort = it; prefs.webdavBrowseSort.set(it.toPref()) },
    )
}

/** 115 条目排序：目录恒置顶，再按所选字段/方向（与本地/WebDAV/SMB 同一套 [LocalFileSort]）。 */
private fun cloud115EntryComparator(sort: LocalFileSort): Comparator<Cloud115Entry> {
    val dirFirst = compareBy<Cloud115Entry> { !it.isDir }
    val field: Comparator<Cloud115Entry> = when (sort.sortBy) {
        LocalFileSortBy.Name -> Comparator<Cloud115Entry> { a, b -> a.name.compareToNaturalPinyin(b.name) }
        LocalFileSortBy.DateModified -> compareBy { it.lastModified }
        LocalFileSortBy.Size -> compareBy { if (it.isDir) 0L else it.size }
    }
    return if (sort.descending) dirFirst.then(field.reversed()) else dirFirst.then(field)
}

@Composable
private fun Cloud115FileRow(
    conn: Cloud115Connection,
    entry: Cloud115Entry,
    parentCid: String,
    showCover: Boolean,
    progressText: String? = null,
    onOpen: () -> Unit,
) {
    FileListRow(name = entry.name, clickable = true, progressText = progressText, onOpen = onOpen) {
        Cloud115CoverThumb(
            conn = conn,
            entry = entry,
            parentCid = parentCid,
            showCover = showCover,
            modifier = Modifier.size(width = 40.dp, height = 56.dp),
            iconSize = 24.dp,
        )
    }
}

@Composable
private fun Cloud115GridItem(
    conn: Cloud115Connection,
    entry: Cloud115Entry,
    parentCid: String,
    showCover: Boolean,
    progressText: String? = null,
    titleInside: Boolean = false,
    onClick: () -> Unit,
) {
    if (!showCover) {
        FileGridCell(
            name = entry.name,
            icon = fileKindIcon(entry.isDir, entry.isArchive, entry.isImage),
            iconTint = fileKindTint(entry.isDir, entry.isArchive),
            iconSize = 56.dp,
            clickable = true,
            progressText = progressText,
            onClick = onClick,
        )
        return
    }
    Column(
        modifier = Modifier.clickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.7f),
            contentAlignment = Alignment.Center,
        ) {
            Cloud115CoverThumb(
                conn = conn,
                entry = entry,
                parentCid = parentCid,
                showCover = true,
                modifier = Modifier.fillMaxSize(),
                iconSize = 56.dp,
            )
            if (progressText != null) {
                GridProgressBadge(progressText, Modifier.align(Alignment.TopStart).zIndex(1f))
            }
            if (titleInside) {
                GridTitleInside(entry.name, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
        }
        if (!titleInside) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 115 条目缩略：归档与目录条目都取封面（散图单文件仍回落图标，避免逐图 GET）。
 *
 * 封面复用 Cloud115CoverCache 缓存（键 = 章节 URL，与阅读器打开同键，历史/浏览互通）：
 *  - 归档：四段文件 URL；
 *  - 目录：`115://<owner>/<dirCid>/` 尾斜杠目录章节 URL（目录的 fid 就是 cid）。
 * 「显示封面」开关关时 coverForDisplay 恒 null，仅显示图标不发请求；
 * 缺失封面按目录代号入队生成（前 12 个由浏览页预取，其余随滚动可见触发）。
 * coverTick 为重组 key：列表补拉落盘完成即上屏。
 */
@Composable
private fun Cloud115CoverThumb(
    conn: Cloud115Connection,
    entry: Cloud115Entry,
    parentCid: String,
    showCover: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp,
) {
    val icon: @Composable () -> Unit = {
        Icon(
            fileKindIcon(entry.isDir, entry.isArchive, entry.isImage),
            contentDescription = null,
            tint = fileKindTint(entry.isDir, entry.isArchive),
            modifier = Modifier.size(iconSize),
        )
    }
    // 回落也用同尺寸槽，关封面/取不到封面时行高不跳。
    val fallbackBox: @Composable () -> Unit = {
        Box(modifier = modifier, contentAlignment = Alignment.Center) { icon() }
    }
    if (!showCover || !(entry.isArchive || entry.isDir)) {
        fallbackBox()
        return
    }
    val context = LocalContext.current
    val coverTick by Cloud115CoverCache.coverTick.collectAsState()
    // 缓存键 = 章节 URL：目录用尾斜杠目录 URL（fid 即 cid），归档用四段文件 URL。
    // 归档名参与 key：115 上改名后（pickCode 不变）封面不会一直指向旧键。
    val chapterUrl = remember(conn.id, conn.userId, parentCid, entry.fid, entry.pickCode, entry.name) {
        if (entry.isDir) {
            Cloud115ConnectionStore.toDirectoryChapterUrl(conn.urlOwnerId(), entry.fid)
        } else {
            Cloud115ConnectionStore.toChapterUrl(
                conn.urlOwnerId(),
                parentCid.ifBlank { "0" },
                entry.pickCode,
                entry.name,
            )
        }
    }
    val cover = remember(chapterUrl, coverTick) {
        Cloud115CoverCache.coverForDisplay(context, chapterUrl, showCover)
    }
    if (cover == null) {
        fallbackBox()
        return
    }
    val painter = rememberAsyncImagePainter(ImageRequest.Builder(context).data(cover).build())
    val state by painter.state.collectAsState()
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (state is AsyncImagePainter.State.Success) {
            val image: @Composable () -> Unit = {
                Image(
                    painter = painter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (entry.isDir) FolderCoverFrame { image() } else image()
        } else {
            icon()
        }
    }
}


