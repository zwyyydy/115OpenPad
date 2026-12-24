package com.open115.pad.ui.files

import com.open115.pad.ui.theme.AppSwitch
import com.open115.pad.util.AppLog as Log
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import com.open115.pad.ui.components.pressScale
import com.open115.pad.ui.theme.liquidGlass
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.exp
import kotlin.math.roundToInt
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.open115.pad.appContainer
import com.open115.pad.data.DirCache
import com.open115.pad.data.purgeRecycleEntries
import com.open115.pad.data.BtTask
import com.open115.pad.data.CloudTorrent
import com.open115.pad.data.FileItem
import com.open115.pad.data.FilesPrefs
import com.open115.pad.data.SortRule
import com.open115.pad.data.resolveDirSort
import com.open115.pad.data.LIST_PAGE_SIZE
import com.open115.pad.data.JsonObject
import com.open115.pad.data.JsonPrimitive
import com.open115.pad.data.ImageMediaItem
import com.open115.pad.data.FilterPrefs
import com.open115.pad.data.FilterRules
import com.open115.pad.data.ImageUrlResolver
import com.open115.pad.data.OpenApi
import com.open115.pad.data.OpEntry
import com.open115.pad.data.OpLog
import com.open115.pad.data.OpType
import com.open115.pad.data.PinnedFolder
import com.open115.pad.data.PinnedPrefs
import com.open115.pad.data.PathNode
import com.open115.pad.data.PlaylistEntry
import com.open115.pad.data.RecycleItem
import com.open115.pad.data.SearchFilters
import com.open115.pad.data.Uploader
import com.open115.pad.data.WebTools
import com.open115.pad.data.VideoPreviewStore
import com.open115.pad.cast.CastPickerOverlay
import com.open115.pad.cast.startCastFrom
import com.open115.pad.player.PlayerCache
import com.open115.pad.data.resumeUploadRecord
import com.open115.pad.data.uploadFolder
import com.open115.pad.data.parseFilesResponse
import com.open115.pad.data.parseRecycleList
import com.open115.pad.data.parseSearchResponse
import com.open115.pad.data.media.scrape.ScrapePlan
import com.open115.pad.data.media.fileBasePrefix
import androidx.compose.material3.OutlinedTextField
import com.open115.pad.data.media.ChangedDir
import com.open115.pad.data.media.CloudEdits
import com.open115.pad.data.media.syncAfterCloudEdits
import com.open115.pad.data.media.scrape.MetadataScraper
import com.open115.pad.data.envData
import com.open115.pad.data.envMsg
import com.open115.pad.data.envOk
import com.open115.pad.data.toImageMediaItem
import com.open115.pad.data.isTextFile
import com.open115.pad.data.isArchiveName
import com.open115.pad.mainUiVisible
import com.open115.pad.ui.components.ArchivePasswordDialog
import com.open115.pad.ui.components.ConfirmDialog
import com.open115.pad.ui.components.DownloadDialog
import com.open115.pad.ui.components.FolderPickerDialog
import com.open115.pad.ui.components.GalleryOriginBounds
import com.open115.pad.ui.components.ImageGalleryDialog
import com.open115.pad.ui.components.MagnetShotPreview
import com.open115.pad.ui.components.SidePaneWidth
import com.open115.pad.ui.components.TextEntryDialog
import com.open115.pad.ui.components.TextFileEditorDialog
import com.open115.pad.ui.components.WebSessionDialog
import com.open115.pad.ui.components.isAudioItem
import com.open115.pad.ui.components.isImageItem
import com.open115.pad.ui.offline.BtFileSelectDialog
import com.open115.pad.ui.offline.CloudJumpTarget
import com.open115.pad.ui.media.MediaScrapeDialog
import com.open115.pad.ui.media.ScrapeBatchPanel
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.open115.pad.ui.settings.UserInfoCard
import com.open115.pad.util.Downloader
import com.open115.pad.util.Format
import com.open115.pad.util.Torrent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.open115.pad.ui.components.FadeAlertDialog
import com.open115.pad.ui.components.FadeDialog
import okhttp3.OkHttpClient

/**
 * 按 [fileItemKey] 去重，保留第一份。
 *
 * 为什么需要：分页与缓存刷新都是「新一页 + 已有条目」拼出来的。两次请求之间目录里
 * 有增删（新文件插到前面、中间删了一个）时，后一页会从错位的位置开始、把已经拿到的
 * 条目再返回一次；缓存过期刷新的接缝同理。重复条目的 key 撞上 LazyColumn 会直接崩
 * 页面（实测：点进这样的目录、打开「整理例外」都必崩）。拼完立刻去重，列表与缓存
 * 一起干净。
 */
private fun List<FileItem>.distinctByFileKey(): List<FileItem> {
    if (size < 2) return this
    val seen = HashSet<String>(size)
    return filter { seen.add(fileItemKey(it)) }
}

class FilesViewModel(
    val api: OpenApi,
    private val prefs: FilesPrefs? = null,
    /** 图片直链解析（三级降级链 + 防频控缓存），图片查看器与本处"下载到本机"共用 */
    val urlResolver: ImageUrlResolver? = null,
    /** 高级过滤：方案存储 + 右上角总开关（未注入则不过滤） */
    private val filterPrefs: FilterPrefs? = null,
    /** 文件夹置顶（未注入则无置顶能力，列表行为与从前完全一致） */
    private val pinnedPrefs: PinnedPrefs? = null,
    /** 目录列表缓存（未注入则每次都真实请求，行为与从前一致） */
    private val cache: DirCache? = null,
    /** 操作记录（未注入则不记录，行为与从前一致） */
    private val opLog: OpLog? = null,
    /**
     * 改名成功后把**这个目录**在媒体库里的扫描状态作废（未注入则什么都不做）。
     *
     * 115 的目录 `upt` 不随改名变（实测），而媒体库快速扫描靠"父目录看到的 upt 没变"跳过目录 ——
     * 不通知的话，在文件页改完名，那一轮扫描会把这个目录当成"没变"跳过，库里一直挂旧文件名。
     * 走容器注入而不是这里直接拿 DAO：文件页不该认识媒体库那套表（同 urlResolver 的写法）。
     */
    private val invalidateMediaDir: suspend (cid: String) -> Unit = {},
    /**
     * 文件页改动了云端内容（移动 / 复制 / 删除）：通知媒体库收尾（见 `syncAfterCloudEdits`）。
     *
     * 与 [invalidateMediaDir] 同一个道理走容器注入 —— 文件页不该认识媒体库那套表。
     * 三个入口都要发：**移出**（源目录少了几项，库里那几行得清掉）、**移入**（目标目录多出来的片
     * 该入库；文件页只有它的 cid，完整路径由媒体库侧自己认）、**删除**（少掉的片/整个目录）。
     * 库里认不出这些路径就什么都不做。
     */
    private val onCloudEdits: suspend (CloudEdits) -> Unit = {},
    /**
     * 目录栈的存档位（未注入 = 原来的纯内存行为）。
     *
     * 为什么需要它：文件页"在哪一层"只存在这个 ViewModel 里，而播放器是**另一个 Activity** ——
     * 进播放器后 MainActivity 停在后台，一旦被系统回收（进程在后台被杀、任务随后按存档恢复，
     * 或 Activity 被单独回收），ViewModel 就跟着没了，stack 回到默认的根目录，看完退出时
     * 用户就被从原目录里"扔"出来。实测复现路径：在子目录里播视频 → 回桌面让进程被回收 →
     * 从任务栈回到播放器 → 退出，文件页落在根目录。SavedStateHandle 随 Activity 的
     * instance state 一起存档，重建时原样还回来；全新启动（本来就没有存档）仍然是根目录。
     */
    private val savedState: SavedStateHandle? = null,
    /**
     * 外部删除广播（回收站彻底删除/清空、云下载删任务且删源文件时发来，见 App115.dirRemovals）：
     * cid → 被移除条目名集合。收到后把这些目录的 [DirCache] 缓存作废（持久 —— 下次进入
     * 必然真实请求）；**正停在**受影响目录时把条目就地从 items 里拿掉（按名字认，同目录内
     * 名字唯一），不做整页重拉 —— 115 的删除异步生效，立即重拉很可能把"还没删完"的旧状态
     * 写回缓存，等于删了还在。空集合 = 目录内容整体变了，只作废缓存。未注入则忽略。
     */
    private val dirRemovals: Flow<Map<String, Set<String>>>? = null,
    /**
     * 视频预览图缓存（列表里那些缩略图 / 预览条）。
     *
     * 文件页的删除把文件扔进了网盘回收站、云端文件就没了（本地索引也跟着清，见 [onCloudEdits]），
     * 那些视频的预览图再没人引用，跟着一起清 —— 与媒体库「彻底删除」、回收站「彻底删除/清空」
     * 同一条口径（见 [VideoPreviewStore.deleteFor]）。代价是从回收站还原回来要重新抓帧，
     * 那几条路同样如此。未注入则不清，行为与从前一致。
     */
    private val videoPreviews: VideoPreviewStore? = null,
    /** 搜索历史（未注入时搜索照常、只是不记） */
    private val searchHistory: com.open115.pad.data.SearchHistory? = null,
    /** 垃圾文件清扫器（未注入时标记/浏览清理都不出现，行为与从前一致） */
    private val garbageSweeper: com.open115.pad.data.GarbageSweeper? = null,
    /** 新入库红点标记的状态存储（未注入时不做对比/消点，行为与从前一致） */
    private val newMarkStore: com.open115.pad.data.NewMarkStore? = null,
    /** 通用网络客户端（替换时拉 nfo 原文；未注入则跳过 nfo 标签写入） */
    private val okHttp: OkHttpClient? = null,
) : ViewModel() {

    /** 目录栈的一层：目录 cid + 显示名（面包屑与"全部文件"用得上） */
    @Serializable
    data class DirEntry(val cid: String, val name: String)

    data class UiState(
        val stack: List<DirEntry> = listOf(DirEntry(ROOT_CID, ROOT_NAME)),
        val items: List<FileItem> = emptyList(),
        /** 高级过滤后的可见列表（未启用过滤时 == items）。原始 items 永远保留，供刷新/批量操作 */
        val display: List<FileItem> = emptyList(),
        /** 当前生效的过滤方案（含就近继承解析结果）；null = 该目录不执行过滤 */
        val activeFilter: FilterRules.FilterScheme? = null,
        /** 当前目录解析出的方案（不受右上角总开关影响；规则选择器用它标"当前应用"） */
        val resolvedScheme: FilterRules.FilterScheme? = null,
        /** 已置顶文件夹的 fid（有序）；display 里的置顶条目按这个顺序排在最前 */
        val pinnedIds: List<String> = emptyList(),
        val count: Long = 0,
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val error: String? = null,
        val selection: Set<String> = emptySet(),
        /** 视图模式：0=列表 1=小图标 2=大图标 */
        val viewMode: Int = 1,
        val order: String = "file_name",
        val asc: Int = 1,
        /**
         * 文件夹优先：目录永远排在文件前面（两组内部保持当前服务端排序）。
         * 只是显示重排（派生 display 时做），不改变请求参数；搜索态不重排（按相关度）。
         */
        val folderFirst: Boolean = true,
        /**
         * 当前生效的排序规则来自哪个目录的单独设置：
         * null = 默认规则；等于当前目录 cid = 本目录单独设置；其他 cid = 继承上级目录的设置。
         */
        val sortOwnerCid: String? = null,
        /** 新入库红点标记开关（设置里开；关时列表不给任何条目标红点） */
        val newMarkEnabled: Boolean = false,
        /** 当前目录亮红点的文件名集合（新入库且尚未打开/复制/移动的） */
        val newMarks: Set<String> = emptySet(),
        val typeFilter: Int? = null,
        val starOnly: Boolean = false,
        val searching: Boolean = false,
        val searchQuery: String = "",
        /** 搜索范围：true = 只搜当前目录（含子目录），false = 全盘 */
        val searchInCurrent: Boolean = false,
        /** 搜索时间范围：null = 不限；7/30/365 = 最近 N 天（服务端按 gte_day 过滤） */
        val searchDays: Int? = null,
        /**
         * 非空 = 当前这层目录是从**这条搜索**的结果里点进来的（值是那次的关键词）。
         * 界面据此显示"回到结果"条；返回键/返回箭头也是同一个动作（见 [popDir]）。
         */
        val searchBackQuery: String? = null,
        /**
         * 非空 = 从**侧栏操作记录**跳转过来时要指认的那一个文件（值是文件名）。
         *
         * 界面把它当"就是它"的标记：列表里同名那条铺淡蓝底（对齐 Windows 资源管理器选中态）、
         * 并把它滚进视野。文件名在同一个目录里唯一（115 不允许同名），所以按名字认不会认错；
         * 记录已被删除/改名或批量记录（"xxx 等 N 项"）时匹配不上，就是不高亮，不影响跳转本身。
         * 换目录 / 进搜索时清掉 —— 它是跟着"这一次跳转"来的一次性提示。
         */
        val highlight: String? = null,
        /**
         * 与 [highlight] 配套的产物 file_id：云端产物可能被改名（云下载任务名 ≠ 目录里的现名），
         * 按 id 认最准；有 id 时优先按它匹配，name 作为兜底。
         */
        val highlightFid: String? = null,
        /**
         * 每次"带高亮的跳转"都 +1。值本身没有意义，只用来让**同一条记录再点一次**也被当成
         * 一次新请求（不然 highlight 没变，界面收不到通知，点了就像没反应、也不会重新滚回去）。
         */
        val highlightSeq: Long = 0,
        /**
         * highlight 的指认要不要"滚到它"：操作记录跳转 = true（滚过去 + 闪）；
         * 返回上级的闪烁 = false（只闪不滚 —— 回到哪里的位置交给滚动记忆恢复，
         * 两样都想动同一个列表只会互相打架）。
         */
        val scrollToHighlight: Boolean = true,
        /**
         * 当前 items 属于哪个"视角"：目录浏览 = 目录 cid，搜索 = "search:关键词"。
         * 由 load() 在写 items 的**同一次更新**里落下，派生 display 时原样带成 [displayKey]
         * —— 滚动位置的记忆与恢复都以它为键：数据真的换过来了才动手，避免"items 已换、
         * display 还没跟上"的窗口期里拿旧列表判锚点（返回上级回不到原位置的真因）。
         */
        val dataKey: String? = null,
        /** 派生列表（display）此刻属于哪个视角；与 display 在同一次更新里写，永远配套 */
        val displayKey: String? = null,
    ) {
        val selectMode: Boolean get() = selection.isNotEmpty()
    }

    /**
     * 从搜索结果点进某个目录时留下的"回去的路"：搜索前的目录链 + 进入的那一层
     * （[enteredPath]，用来判断用户还在不在这一支里）+ 当时的整份结果集。
     *
     * 为什么要有它：搜索状态在进目录时必须退出（load 靠 searching 区分"列目录"和"搜结果"），
     * 退出后返回键就只会沿目录链退到搜索前所在的那一层 —— 用户是从结果里跳进来的，
     * 想回去的是**那份结果**。把结果整份存下来，返回时原样端回去（零请求，连已翻的页都在），
     * 再按一次返回才真的退出搜索。
     */
    private data class SearchReturn(
        val stack: List<DirEntry>,
        val enteredPath: List<DirEntry>,
        val items: List<FileItem>,
        val count: Long,
        val query: String,
        val typeFilter: Int?,
        val inCurrent: Boolean = false,
        val days: Int? = null,
    )

    private var searchReturn: SearchReturn? = null

    /**
     * 目录 → 单独排序规则。没有条目的目录继承父目录，整条链都没有才用 [defaultSortRule]。
     * ViewModel 内维护内存副本供切目录时**同步**解析（切目录后立刻要按新规则发请求，等不了 DataStore 流）。
     */
    private var sortOverrides: Map<String, SortRule> = emptyMap()
    private val defaultSortRule = SortRule()

    /** 按给定目录链重新解析排序并写回状态；调用方只管改 stack，排序字段统一从这里出 */
    private fun withStoredSort(state: UiState, stack: List<DirEntry> = state.stack): UiState {
        val rs = resolveDirSort(stack.map { it.cid }, sortOverrides, defaultSortRule)
        return state.copy(
            stack = stack,
            order = rs.rule.order,
            asc = rs.rule.asc,
            folderFirst = rs.rule.folderFirst,
            sortOwnerCid = rs.ownerCid,
        )
    }

    /** 高亮请求序号：每次点操作记录自增（用途见 [UiState.highlightSeq]） */
    private var highlightSeq = 0L

    /**
     * 这次列目录回来后要不要把目录栈补成真实祖先链，值是"要补的那个目录 cid"。
     * 由 [openByCid] 立起、[adoptRealPath] 消费（见那里的说明）。
     */
    private var pendingPathAdopt: String? = null

    /** 高亮到期清除的定时器：只留最后一次（后点的记录作废前一次的计时） */
    private var highlightClearJob: Job? = null

    /**
     * 当前正在跑的那次列表加载。切目录/改搜索词/退出搜索时先取消它，避免旧响应覆盖新视角。
     * 代际号兜底：即使旧协程在某个异常被 `runCatching` 吞掉的 await 之后又醒过来，也不能再写 `_ui`。
     */
    private var loadJob: Job? = null
    private var loadGeneration = 0L

    /**
     * "可见列表"重算的输入指纹：其中任一项变化都必须重排。
     * 刻意不含 display 自身——重算结果写回 UiState 后指纹不变，
     * distinctUntilChanged 会吃掉这次回声，不会形成重算死循环。
     */
    private data class RenderKey(
        val items: List<FileItem>,
        val searching: Boolean,
        val filterOn: Boolean,
        val scheme: FilterRules.FilterScheme?,
        val pins: List<String>,
        /** 文件夹优先：开关变化要触发"可见列表"重排 */
        val folderFirst: Boolean,
        /** 数据视角（见 UiState.dataKey）：items 换目录时它一起变，派生结果把 displayKey 带出去 */
        val dataKey: String?,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()

    /** 最近搜索（搜索框下方的 chips 用；未注入时为空） */
    val searchHistoryFlow: kotlinx.coroutines.flow.Flow<List<String>> =
        searchHistory?.files ?: kotlinx.coroutines.flow.flowOf(emptyList())

    /**
     * 一次性提示（Snackbar）：目前用于"浏览时自动清理删掉了 N 条垃圾广告"。
     * 文件删完就从列表消失了，不给一句反馈用户根本不知道后台动过手。
     */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // ---- 高级过滤状态 ----
    private val _schemes = MutableStateFlow(emptyList<FilterRules.FilterScheme>())
    private val _assignments = MutableStateFlow<Map<String, String>>(emptyMap())

    /** 目录 → 方案的快捷指派（漏斗选择器用；key = 目录 cid） */
    val dirAssignments: StateFlow<Map<String, String>> = _assignments.asStateFlow()

    /** 已启用的**隐藏类**方案：漏斗选择器只列这些（删除类不进漏斗——指派是显示概念，删除面必须显式落规则页的目录绑定） */
    val enabledSchemes: StateFlow<List<FilterRules.FilterScheme>> =
        _schemes.map { list -> list.filter { it.enabled && it.mode == FilterRules.SchemeMode.HIDE } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 文件页右上角的过滤总开关（跨重启保留） */
    val filterOn: kotlinx.coroutines.flow.StateFlow<Boolean> =
        (filterPrefs?.toggle ?: kotlinx.coroutines.flow.MutableStateFlow(true))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setFilterOn(v: Boolean) {
        viewModelScope.launch { filterPrefs?.setToggle(v) }
    }

    /**
     * 把一条显示规则指派给当前目录（[schemeId] = FilterRules.ASSIGN_OFF 表示本目录不应用）。
     *
     * 指派只作用于"当前目录及其未单独指派的子目录"，**不改方案本身的绑定目录**；
     * 选中具体方案时顺手打开总开关，否则用户选完看不到任何变化。
     */
    fun applySchemeToCurrentDir(schemeId: String) {
        val dir = _ui.value.stack.lastOrNull() ?: return
        viewModelScope.launch {
            filterPrefs?.assignDir(dir.cid, schemeId)
            if (schemeId != FilterRules.ASSIGN_OFF) filterPrefs?.setToggle(true)
        }
    }

    /** 取消当前目录的显式指派，恢复"就近继承父级 / 全局默认"。 */
    fun clearCurrentDirAssignment() {
        val dir = _ui.value.stack.lastOrNull() ?: return
        viewModelScope.launch { filterPrefs?.clearDirAssignment(dir.cid) }
    }

    /** 是否存在已启用的方案：决定漏斗是"开关"还是"去创建"。避免开关关闭后漏斗变成死按钮 */
    val hasEnabledScheme: kotlinx.coroutines.flow.StateFlow<Boolean> =
        _schemes.map { list -> list.any { it.enabled } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * 条目最近浏览时间（key = "cid/文件名"）：只统计播放 / 看图 / 读文本三类操作。
     * 列表模式里给看过的条目补一行"最近浏览"。操作记录按条数裁剪，旧条目掉了
     * 只是时间行消失，无副作用。
     */
    val viewTimes: kotlinx.coroutines.flow.StateFlow<Map<String, Long>> =
        (opLog?.entries ?: MutableStateFlow(emptyList()))
            .map { list ->
                list.filter {
                    it.type == OpType.VIDEO_PLAY.name ||
                        it.type == OpType.IMAGE_VIEW.name ||
                        it.type == OpType.TEXT_PREVIEW.name
                }.groupBy { "${it.cid}/${it.name}" }
                    .mapValues { (_, v) -> v.maxOf { it.at } }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        // 先把上次的目录栈摆回原位（见 savedState）：必须**同步**做完，不能丢进协程 ——
        // 下面的置顶/过滤/加载都会读 stack，晚一步就会先按根目录请求一轮。
        restoreStack()

        // 目录栈一变就存档：退出播放器回来时（Activity 重建）靠它找回原地
        viewModelScope.launch {
            _ui.map { it.stack }.distinctUntilChanged().collect { saveStack(it) }
        }

        // 外部删除广播：缓存一律作废；正停在受影响目录就把被删条目就地拿掉。
        // 只动 items —— display 由下面的派生链按 items 重算，这里再改一遍会互相覆盖。
        dirRemovals?.let { flow ->
            viewModelScope.launch {
                flow.collect { changes ->
                    if (changes.isEmpty()) return@collect
                    changes.keys.forEach { cid -> cache?.invalidateDir(cid) }
                    val gone = changes[currentCid()]?.takeIf { it.isNotEmpty() } ?: return@collect
                    _ui.update { s ->
                        val removed = s.items.filter { it.fn in gone }
                        s.copy(
                            items = s.items.filter { it.fn !in gone },
                            count = (s.count - removed.size).coerceAtLeast(0),
                            selection = s.selection - removed.mapNotNullTo(HashSet()) { it.fid },
                        )
                    }
                }
            }
        }

        // 先恢复持久化的排序/视图/筛选状态，再加载列表
        viewModelScope.launch {
            prefs?.let { p ->
                // 旧版全局排序迁成根目录（"0"）覆盖：首次升级后各目录默认继承它
                p.migrateSortToRoot()
                sortOverrides = p.sortByDir.first()
                _ui.update { s ->
                    s.copy(
                        viewMode = p.viewMode.first(),
                        typeFilter = p.typeFilter.first().takeIf { t -> t >= 0 },
                        starOnly = p.starOnly.first(),
                    )
                }
                // 排序字段统一按当前目录链解析（withStoredSort 用刚读出的 sortOverrides）
                _ui.update { withStoredSort(it) }
            }
            // ViewModel 重建时（进程还活着）缓存可能还是热的，能省掉一次请求
            loadCurrent()
        }

        // ---- 高级过滤 + 置顶：派生"可见列表" ----
        // items / 目录链 / 方案 / 总开关 / 置顶关系 任一变化都重算；display 与 activeFilter
        // 写回 UiState 后若值未变，StateFlow 会去重，不会形成回环。
        // 过滤计算放 Default 线程，千级列表无感。
        // 未注入 FilterPrefs / PinnedPrefs 时 display == items，UI 行为与从前完全一致。
        viewModelScope.launch { filterPrefs?.schemes?.collect { _schemes.value = it } }
        // 目录 → 方案的快捷指派（漏斗里选的那条）
        viewModelScope.launch { filterPrefs?.assignments?.collect { _assignments.value = it } }

        // 置顶关系（有序 fid）同步进 UiState：既给下面重排用，也给 UI 判断"选中项是否已置顶"
        viewModelScope.launch {
            pinnedPrefs?.pins?.collect { list ->
                _ui.update { it.copy(pinnedIds = list.map { p -> p.fid }) }
            }
        }

        // ---- 新入库红点标记：开关进状态；红点集合随登记表/当前目录联动 ----
        prefs?.let { p ->
            viewModelScope.launch {
                var wasEnabled = false
                p.newMarkEnabled.collect { on ->
                    _ui.update { it.copy(newMarkEnabled = on, newMarks = if (on) it.newMarks else emptySet()) }
                    // 刚打开开关：以当前已显示的列表建基线。否则用户打开开关后新加的文件
                    // 会在第一次列目录时被当成"已存在"写进基线，红点永远不亮。
                    if (on && !wasEnabled) {
                        val s = _ui.value
                        if (s.items.isNotEmpty()) {
                            newMarkStore?.syncDir(s.stack.last().cid, s.items, computeArrivals = false)
                        }
                    }
                    wasEnabled = on
                }
            }
        }
        newMarkStore?.let { store ->
            // 🚨 必须有末端操作符：只 onEach 构造流不 collect，红点集合永远不会进 UiState。
            // 目录切换也重新取一次，否则进新目录还亮着上一个目录的红点。
            combine(
                _ui.map { it.stack.last().cid }.distinctUntilChanged(),
                store.marks,
            ) { cid, all -> all[cid] ?: emptySet() }
                .distinctUntilChanged()
                .onEach { marks -> _ui.update { it.copy(newMarks = marks) } }
                .launchIn(viewModelScope)
        }

        viewModelScope.launch {
            combine(_ui, filterOn, _schemes, _assignments) { ui, on, schemes, assignments ->
                RenderKey(
                    items = ui.items,
                    searching = ui.searching,
                    filterOn = on,
                    pins = ui.pinnedIds,
                    scheme = FilterRules.resolveScheme(
                        // 删除类方案不参与显示解析：显示/漏斗只认隐藏类，删除走浏览管线
                        schemes.filter { it.mode == FilterRules.SchemeMode.HIDE },
                        ui.stack.map { FilterRules.DirRef(it.cid, it.name) },
                        assignments,
                    ),
                    folderFirst = ui.folderFirst,
                    dataKey = ui.dataKey,
                )
            }
                .distinctUntilChanged()
                .collect { k ->
                    val filtered = if (!k.filterOn || k.scheme == null) k.items
                    else withContext(Dispatchers.Default) {
                        k.items.filter { FilterRules.evaluate(it, k.scheme.group) }
                    }
                    // 视频预览图：隐藏 `<视频名>预览图.jpg`、把它的缩略图借给视频条目（见 VideoPreview.kt）。
                    // **搜索态跳过** —— 搜索结果跨目录，同名预览图会配到别的目录的视频上。
                    val withPreviews = if (k.searching) filtered else applyVideoPreviews(filtered)
                    // 文件夹优先：目录全部排到文件前面（两组内部保持服务端排序；稳定分区）。
                    // **搜索态不重排** —— 结果按相关度排，插队会把"最相关"冲掉。
                    // 置顶在分区之后再应用（置顶项都是文件夹，自然压在普通文件夹前面）。
                    val ordered = if (k.folderFirst && !k.searching) {
                        val (dirs, files) = withPreviews.partition { it.isDir }
                        dirs + files
                    } else {
                        withPreviews
                    }
                    _ui.update {
                        it.copy(
                            display = applyPins(ordered, k.pins, k.searching),
                            activeFilter = if (k.filterOn) k.scheme else null,
                            resolvedScheme = k.scheme,
                            displayKey = k.dataKey,
                        )
                    }
                }
        }
    }

    /**
     * 把已置顶的文件夹浮到列表最前，其余条目保持服务端返回的顺序。
     *
     * - 匹配用 fid 而不是名称：改名、移动都不会让置顶失效；
     *   反过来，置顶的文件夹被删掉后自然就从列表里消失，不需要额外清理。
     * - 只认文件夹（[FileItem.isDir]），呼应"指定文件夹置顶"的语义。
     * - 搜索结果不重排：那里是按相关度排的，把置顶项插到最前反而让人看不懂。
     * - 目录里没有置顶项时原样返回同一个 List 实例，避免列表做无谓的重组与重绘。
     */
    private fun applyPins(list: List<FileItem>, pins: List<String>, searching: Boolean): List<FileItem> {
        if (searching || pins.isEmpty() || list.isEmpty()) return list
        val rank = pins.withIndex().associate { (i, fid) -> fid to i }
        // 取置顶优先级；非文件夹、未置顶、无 fid 一律返回 MAX_VALUE（= 不参与置顶）
        fun rankOf(item: FileItem): Int {
            val fid = item.fid ?: return Int.MAX_VALUE
            if (!item.isDir) return Int.MAX_VALUE
            return rank[fid] ?: Int.MAX_VALUE
        }
        val (pinned, rest) = list.partition { rankOf(it) != Int.MAX_VALUE }
        if (pinned.isEmpty()) return list
        return pinned.sortedBy { rankOf(it) } + rest
    }

    /**
     * 强制刷新：**绕过缓存**重新拉第一页。
     * 点刷新按钮、以及所有写操作之后都走它——写完缓存本来就是脏的，重取即顺带更新。
     */
    fun refresh() = load(0, more = false, force = true)

    /**
     * 按当前条件加载第一页，**允许命中缓存**。
     * 切目录 / 返回上级 / 面包屑跳转 / 改排序 / 改筛选 / 进出搜索都走它。
     */
    private fun loadCurrent() = load(0, more = false, force = false)

    fun loadMore() {
        val s = _ui.value
        if (!s.loading && !s.loadingMore && s.items.size < s.count) load(s.items.size, more = true)
    }

    /** 当前条件下的缓存 key；搜索模式与"未注入缓存"都返回 null（即永不读写缓存） */
    private fun cacheKey(s: UiState): String? =
        cache?.key(s.stack.last().cid, s.order, s.asc, s.typeFilter, s.starOnly)

    /** 搜索结果的"视角"键：换筛选条件等于换了一份列表，滚动位置不能串 */
    private fun searchDataKey(s: UiState): String = searchDataKey(
        query = s.searchQuery,
        inCurrent = s.searchInCurrent,
        currentCid = s.stack.last().cid,
        days = s.searchDays,
        typeFilter = s.typeFilter,
    )

    private fun searchDataKey(
        query: String,
        inCurrent: Boolean,
        currentCid: String,
        days: Int?,
        typeFilter: Int?,
    ): String {
        val scope = if (inCurrent) "dir:$currentCid" else "all"
        return "search:$query:$scope:days=${days ?: 0}:type=${typeFilter ?: 0}"
    }

    private fun load(offset: Int, more: Boolean, force: Boolean = false) {
        // 每次加载都是"换了一份视角"，旧请求的晚到结果不能写回新视角；直接取消，省请求也省得
        // 两个请求各自清 loading（旧请求先结束会把新请求的转圈提前关掉）。
        loadJob?.cancel()
        val generation = ++loadGeneration
        loadJob = viewModelScope.launch {
            fun isCurrent(): Boolean = generation == loadGeneration
            // 只读一次快照：缓存 key 与请求参数都取自它，保证两者永远指向同一个目录/同一组条件。
            // （旧实现是在设置 loading 之后再读一次 _ui，中途切目录时两处会错位。）
            val s = _ui.value
            // 搜索模式的 key 随关键词变、结果按相关度排序、时效性也不同，一律不进缓存
            val key = if (s.searching) null else cacheKey(s)

            // 这次请求的"已有条目"基准：
            // - 分页：入口快照 s.items（offset 就是由它算出来的）
            // - 命中过期缓存：缓存里的那一份（**不是** s.items——s 是切目录之前的旧列表）
            // - 全新加载：空
            var servedFromCache = false
            var base: List<FileItem> = if (more) s.items else emptyList()

            // ---- ① 先吃缓存：命中就立刻出列表，用户不用等网络 ----
            if (key != null && !more && !force) {
                val hit = cache?.get(key)
                if (hit != null) {
                    if (!isCurrent()) return@launch
                    // 老缓存是修复前写下的，可能带着重复条目（见 distinctByFileKey），读出来先清一遍
                    base = hit.items.distinctByFileKey()
                    _ui.update {
                        it.copy(items = base, count = hit.count, loading = false, error = null, dataKey = s.stack.last().cid)
                    }
                    rescheduleHighlightIfFound(base, s)
                    // 新入库红点：缓存回填只更新基线（真实请求落地后才算新入库）
                    if (s.newMarkEnabled) {
                        newMarkStore?.syncDir(s.stack.last().cid, base, computeArrivals = false)
                    }
                    if (!isCurrent()) return@launch
                    // 命中缓存也要补路径：否则"60 秒内跳回同一个目录"只有两级，表现时好时坏
                    adoptRealPath(hit.path, fromCache = true)
                    // adoptRealPath 在继承到的排序规则变化时会立刻发起新一次 load，自己已不是当前请求
                    if (!isCurrent()) return@launch
                    // 缓存里的老文件也可能命中后加的垃圾规则：就地清一次（规则为空时零开销）
                    cleanBrowseLater(
                        base,
                        s.stack.last().cid,
                        s.stack.last().name,
                        s.stack.map { FilterRules.DirRef(it.cid, it.name) },
                    )
                    // 还在新鲜期内：连后台请求都省掉——"来回进出一个目录"因此在 TTL 内零请求
                    if (cache?.isFresh(hit) == true) return@launch
                    servedFromCache = true
                }
            }

            if (!isCurrent()) return@launch

            // ---- ② 真实请求 ----
            // 已有缓存兜底时不再显示全屏转圈：列表就在屏幕上，再转圈是倒退。
            // 没有缓存才给 loading（首次进目录 / 改排序 / 搜索要让用户知道在加载）。
            _ui.update {
                when {
                    more -> it.copy(loadingMore = true)
                    servedFromCache -> it.copy(error = null)
                    else -> it.copy(loading = true, error = null)
                }
            }
            try {
                if (s.searching) {
                    // 时间范围必须成对传：实测只给 gte_day 服务端会静默忽略（见 SearchFilters）
                    val days = s.searchDays?.let { SearchFilters.range(it) }
                    val page = parseSearchResponse(
                        api.search(
                            keyword = s.searchQuery,
                            offset = offset,
                            type = s.typeFilter,
                            // 目录范围：只传当前 cid；0/不传 = 全盘
                            cid = if (s.searchInCurrent) s.stack.last().cid else null,
                            gteDay = days?.first,
                            lteDay = days?.second,
                        )
                    )
                    // 搜索同样要验代际：旧关键词的晚到结果不能覆盖新关键词/目录列表
                    if (!isCurrent()) return@launch
                    val mapped = page.data.map { it.toItem() }
                    _ui.update {
                        it.copy(
                            items = if (more) (it.items + mapped).distinctByFileKey() else mapped,
                            count = page.count,
                            // 不同筛选条件下的结果是不同的一份列表，滚动记忆要分开记
                            dataKey = searchDataKey(s),
                        )
                    }
                } else {
                    val page = parseFilesResponse(
                        api.files(
                            cid = s.stack.last().cid,
                            offset = offset,
                            // 带定位的跳转（云下载产物 / 操作记录）一次多取些，目标在几百项之后也不用翻好几页
                            limit = if ((s.highlight != null || s.highlightFid != null) && s.scrollToHighlight) {
                                LIST_PAGE_SIZE
                            } else {
                                200
                            },
                            order = s.order,
                            asc = s.asc,
                            type = s.typeFilter,
                            star = if (s.starOnly) 1 else null,
                        )
                    )
                    // 请求期间用户切走了：这份结果属于旧目录，直接丢掉。
                    // 否则会拿它覆盖当前目录的列表、并写进旧目录的缓存键里（切目录/连点排序都会踩）。
                    if (!isCurrent() || cacheKey(_ui.value) != key) return@launch

                    val next = when {
                        // 拼接处都过一遍去重：两次请求之间目录有增删时，后一页会从错位的位置
                        // 开始、把已有条目再返回一次（见 distinctByFileKey）
                        more -> (base + page.items).distinctByFileKey()
                        // 过期缓存的后台刷新：**只换第一页、保留已加载的后续页**。
                        // 整表替换会把"已滚到第 400 条"的列表打回 200 条、滚动位置当场跳掉——
                        // 那正是缓存要修的问题，不能自己再造一遍。
                        servedFromCache && base.size > page.items.size ->
                            (page.items + base.drop(page.items.size)).distinctByFileKey()
                        else -> page.items
                    }
                    // 合并后没长进 = 这一页全是已加载过的旧条目（目录刚被批量改过、offset 错位）。
                    // 不把 count 收成实际条数的话，loadMore 会反复重取同一段。
                    val exhausted = more && next.size <= base.size
                    _ui.update {
                        it.copy(
                            items = next,
                            count = if (exhausted) next.size.toLong() else page.count,
                            dataKey = s.stack.last().cid,
                        )
                    }
                    rescheduleHighlightIfFound(next, s)
                    // 新入库红点：目录列表落地就对比一次基线（开关开才动；分页只补基线）
                    if (s.newMarkEnabled) {
                        newMarkStore?.syncDir(s.stack.last().cid, next, computeArrivals = !more)
                    }
                    // 写回缓存。分页必须把新页并到已有条目后面，否则下次进目录只剩第一页、
                    // 滚动位置也跟着对不上；缓存与视图共用同一份 next，保证两边永远一致。
                    if (key != null) {
                        cache?.put(
                            key,
                            DirCache.Entry(next, page.count, System.currentTimeMillis(), page.path),
                        )
                    }
                    // 按 cid 跳转的那一次：用响应里的 path[] 把面包屑补成真实层级
                    adoptRealPath(page.path)
                    // adoptRealPath 可能为继承排序规则发起新一次 load；旧请求到此为止
                    if (!isCurrent()) return@launch
                    // 本次列到的条目里若有标记过的垃圾文件，后台移入回收站（删完经 dirRemovals 移除条目）
                    cleanBrowseLater(
                        page.items,
                        s.stack.last().cid,
                        s.stack.last().name,
                        s.stack.map { FilterRules.DirRef(it.cid, it.name) },
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 被新请求取消是正常控制流，不能当网络错误写进 UI，也不能清掉新请求的 loading
                throw e
            } catch (e: Exception) {
                if (isCurrent()) _ui.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                // 只清理本代请求的 loading：旧请求结束得晚，不能把新请求的转圈关掉
                if (isCurrent()) _ui.update { it.copy(loading = false, loadingMore = false) }
            }
        }
    }

    // ---- 下面这一组统一走 loadCurrent()（允许命中缓存）而不是 refresh()（强制重取）：
    // 切目录、改排序筛选都是"换一个视角看数据"，缓存 key 里带了参数，命不中自然会去请求。
    // 只有点刷新按钮和写操作之后才需要强制绕过缓存。

    /**
     * 记/清"回搜索"的路。**状态里的那条提示必须跟着一起动**：两者一旦不同步，
     * 界面上就会出现一条点了没反应的"回到结果"（或该有的提示不出现）。
     */
    private fun setSearchReturn(r: SearchReturn?) {
        searchReturn = r
        _ui.update { it.copy(searchBackQuery = r?.query) }
    }

    /** 当前浏览位置是否还在 [path] 这一支里（含 path 本身）；比 cid 不比名字，父目录改名不影响 */
    private fun onSearchPath(path: List<DirEntry>): Boolean {
        val s = _ui.value.stack
        if (s.size < path.size) return false
        return s.take(path.size).map { it.cid } == path.map { it.cid }
    }

    private fun dropSearchReturnIfOffPath() {
        val r = searchReturn ?: return
        if (!onSearchPath(r.enteredPath)) setSearchReturn(null)
    }

    fun openDir(item: FileItem) {
        val fid = item.fid ?: return
        // 手动进目录：栈是自己一级级压出来的，不需要（也不该）再用 path[] 覆盖
        pendingPathAdopt = null
        val s = _ui.value
        // 进入文件夹 = "打开"：这个文件夹自己的红点消掉（新文件夹内部不再逐个标记）
        viewModelScope.launch { newMarkStore?.clear(s.stack.last().cid, item.fn) }
        if (s.searching) {
            // 从搜索结果点进子目录：先记下"回去的路"（见 [SearchReturn]）。搜索状态本身仍要退出：
            // 否则 load() 里 s.searching 仍为 true，"进入"后加载的还是搜索结果而不是目录内容。
            setSearchReturn(
                SearchReturn(
                    stack = s.stack,
                    enteredPath = s.stack + DirEntry(fid, item.fn),
                    items = s.items,
                    count = s.count,
                    query = s.searchQuery,
                    typeFilter = s.typeFilter,
                    inCurrent = s.searchInCurrent,
                    days = s.searchDays,
                ),
            )
        } else {
            dropSearchReturnIfOffPath()
        }
        _ui.update {
            withStoredSort(
                it.copy(
                    stack = it.stack + DirEntry(fid, item.fn),
                    selection = emptySet(),
                    searching = false,
                    searchQuery = "",
                    // 换了一层，之前"指认某个文件"的高亮不再属于这一屏
                    highlight = null,
                    highlightFid = null,
                ),
            )
        }
        loadCurrent()
    }

    /**
     * 返回上一级。**从搜索结果进来的那一层例外**：先回到搜索结果（见 [backToSearchResults]），
     * 再按一次返回才退出搜索、回到目录浏览。
     */
    fun popDir() {
        if (backToSearchResults()) return
        pendingPathAdopt = null
        val s = _ui.value
        if (s.stack.size > 1) {
            // 返回上级时顺手把"刚出来的那层"闪几下（操作记录跳转的同款特效）：
            // 只提示、不滚动 —— 滚回哪里交给滚动记忆恢复，见 FilesBrowserPane 的跟踪/恢复效果
            highlightSeq++
            scheduleHighlightClear(highlightSeq)
            _ui.update {
                withStoredSort(
                    it.copy(
                        stack = it.stack.dropLast(1),
                        selection = emptySet(),
                        highlight = s.stack.last().name,
                        highlightFid = null,
                        highlightSeq = highlightSeq,
                        scrollToHighlight = false,
                    ),
                )
            }
            // 绕出这一支之后，"回搜索"的路作废：用户已经在别的地方看东西了，
            // 再返回时冒出一份旧结果只会莫名其妙
            dropSearchReturnIfOffPath()
            loadCurrent()
        }
    }

    /**
     * 回到这次搜索的结果页（结果整份端回去，零请求、连已翻的页都在）。
     * 返回 false = 当前没有可回的结果页（不在"从搜索结果进来的那一层"）。
     */
    fun backToSearchResults(): Boolean {
        val r = searchReturn ?: return false
        // 只在"正站在从结果里点进来的那个目录"时成立；更深一层（结果 > A > B）先按普通返回退，
        // 退回到 A 再按才回结果 —— 与浏览器的原路返回一致
        if (_ui.value.stack.size != r.enteredPath.size) return false
        pendingPathAdopt = null
        setSearchReturn(null)
        val restoredKey = searchDataKey(
            query = r.query,
            inCurrent = r.inCurrent,
            currentCid = r.stack.last().cid,
            days = r.days,
            typeFilter = r.typeFilter,
        )
        _ui.update {
            withStoredSort(
                it.copy(
                    stack = r.stack,
                    selection = emptySet(),
                    searching = true,
                    searchQuery = r.query,
                    typeFilter = r.typeFilter,
                    searchInCurrent = r.inCurrent,
                    searchDays = r.days,
                    items = r.items,
                    count = r.count,
                    error = null,
                    highlight = null,
                    highlightFid = null,
                    dataKey = restoredKey,
                ),
            )
        }
        return true
    }

    fun jumpTo(index: Int) {
        // 已在目标层级时直接返回，避免一次无谓的列表刷新
        if (index >= _ui.value.stack.lastIndex) return
        pendingPathAdopt = null
        _ui.update {
            withStoredSort(
                it.copy(stack = it.stack.subList(0, index + 1), selection = emptySet(), highlight = null, highlightFid = null),
            )
        }
        dropSearchReturnIfOffPath()
        loadCurrent()
    }

    /**
     * 从操作记录跳转到任意目录：stack 重置为「全部文件 > 该目录」。
     * 拿不到完整中间路径（cid 无法反查），两级面包屑是最诚实的表达。
     *
     * [highlight] 非空 = 顺带指认这个文件（界面上会高亮它，见 [UiState.highlight]）。
     */
    fun openByCid(
        cid: String,
        name: String,
        highlight: String? = null,
        highlightFid: String? = null,
    ) {
        // 带高亮（点操作记录 / 云下载定位）的跳转每次都算一次新请求：seq 自增，界面据此重新指认并滚过去；
        // 顺手排一个"闪完就收"的定时器 —— 提醒过了就不该继续占着底色
        val hasTarget = highlight != null || highlightFid != null
        if (hasTarget) {
            highlightSeq++
            // 目标可能在本目录后面的分页里：先按定位超时保留高亮，列表真正找到它后再切成闪完即清
            val foundNow = cid == currentCid() && _ui.value.items.any { matchesHighlight(it, highlight, highlightFid) }
            scheduleHighlightClear(
                highlightSeq,
                if (foundNow) HIGHLIGHT_CLEAR_MS else HIGHLIGHT_LOCATE_TIMEOUT_MS,
            )
        } else if (cid == currentCid()) {
            // 没有指认目标、又已经站在这个目录里：与从前一致，什么都不做
            return
        }

        if (cid == currentCid()) {
            // 已经在这个目录里（从侧面点了一条本目录的记录）：不重新加载，只更新"就是它"的标记，
            // 界面据此高亮并滚过去。从前这里直接 return，点了等于没反应 —— 同一个目录点记录是常见动作
            _ui.update {
                it.copy(
                    highlight = highlight,
                    highlightFid = highlightFid,
                    highlightSeq = highlightSeq,
                    scrollToHighlight = true,
                )
            }
            // 顺手把真实路径补上（这次不重新列目录，所以只能吃缓存里那份 path）
            pendingPathAdopt = cid
            cacheKey(_ui.value)?.let { k -> adoptRealPath(cache?.get(k)?.path.orEmpty()) }
            return
        }
        // 先按"两级面包屑"摆好（界面立刻有反应），等列目录的结果回来再用响应里的 path[] 补成真实链
        pendingPathAdopt = cid
        _ui.update {
            withStoredSort(
                it.copy(
                    stack = listOf(DirEntry(ROOT_CID, ROOT_NAME), DirEntry(cid, name)),
                    selection = emptySet(),
                    searching = false,
                    searchQuery = "",
                    highlight = highlight,
                    highlightFid = highlightFid,
                    highlightSeq = highlightSeq,
                    scrollToHighlight = true,
                ),
            )
        }
        // 换了一条完全不同的路：即便 stack 深度凑巧和"从搜索进来的那层"一样，也不能再回那份结果
        setSearchReturn(null)
        loadCurrent()
    }

    /**
     * 把这次列目录响应里的祖先链补到目录栈上（见 [normalizePathChain]）。
     *
     * 只有**按 cid 跳转**才需要它（操作记录 / 快捷目录 / 云下载 / 离线任务，都走 [openByCid]）：
     * 那些入口手里只有一个 cid，反查不到祖先，从前只能硬写两级「全部文件 > 目标」——
     * 面包屑丢层级，而且按返回键会一步弹回根目录。
     *
     * 三道闸，缺一不可：① 只认"这次跳转要补的那个目录"（[pendingPathAdopt]）；
     * ② 用户已经切走了（栈末不是它）就不动；③ 补出来不比现在更长也不动。
     * **栈末一项始终还是同一个目录**，所以 cacheKey / 滚动记忆 / currentCid 全都不受影响。
     */
    private fun adoptRealPath(path: List<PathNode>, fromCache: Boolean = false) {
        val target = pendingPathAdopt ?: return
        // 这份响应没有祖先链（缓存里的老条目、搜索接口）：标记留着，等下一次带 path 的响应
        if (path.isEmpty()) return
        pendingPathAdopt = null
        val cur = _ui.value.stack.last()
        if (cur.cid != target) return
        val chain = normalizePathChain(path, cur.cid, cur.name)
        if (chain.size <= _ui.value.stack.size) return
        val before = _ui.value
        val after = withStoredSort(before, chain)
        _ui.update { after }
        // 日志里带上来源：排查"为什么这次只有两级"时，一眼能看出是走了缓存的旧条目还是真没 path
        Log.i(TAG, "补全目录路径（${if (fromCache) "缓存" else "网络"}）：" + chain.joinToString(" / ") { it.name })
        // 补出来的祖先链里若有人单独设过排序，当前目录继承到的规则会变：列表按新规则重拉
        // （folderFirst 只是显示重排，RenderKey 会自己更新，不需要重拉）
        if (after.order != before.order || after.asc != before.asc) loadCurrent()
    }

    /**
     * 给当前目录设排序规则：写入本目录的单独设置（下级默认继承），不再改全局。
     * 升/降序与文件夹优先同属一套规则，改任一项都按当前生效值一起落盘。
     */
    fun setSort(order: String, asc: Int) {
        val s = _ui.value
        val cid = s.stack.last().cid
        val rule = SortRule(order = order, asc = asc.coerceIn(0, 1), folderFirst = s.folderFirst)
        sortOverrides = sortOverrides + (cid to rule)
        _ui.update { it.copy(order = rule.order, asc = rule.asc, sortOwnerCid = cid) }
        viewModelScope.launch { prefs?.setSortRule(cid, rule) }
        loadCurrent()
    }

    /**
     * 文件夹优先开关：纯显示重排（派生 display 时做），不用重新请求；
     * 同样按目录落成单独规则（下级继承），只写偏好即可。
     */
    fun setFolderFirst(v: Boolean) {
        val s = _ui.value
        val cid = s.stack.last().cid
        val rule = SortRule(order = s.order, asc = s.asc, folderFirst = v)
        sortOverrides = sortOverrides + (cid to rule)
        _ui.update { it.copy(folderFirst = v, sortOwnerCid = cid) }
        viewModelScope.launch { prefs?.setSortRule(cid, rule) }
    }

    fun setType(type: Int?) {
        _ui.update { it.copy(typeFilter = type) }
        persistState()
        loadCurrent()
    }

    fun toggleStarOnly() {
        _ui.update { it.copy(starOnly = !it.starOnly) }
        persistState()
        loadCurrent()
    }

    fun setViewMode(mode: Int) {
        _ui.update { it.copy(viewMode = mode.coerceIn(0, 2)) }
        persistState()
    }

    /** 视图/筛选持久化（排序按目录单独落库，见 setSort / setFolderFirst） */
    private fun persistState() {
        val p = prefs ?: return
        val s = _ui.value
        viewModelScope.launch {
            p.setViewMode(s.viewMode)
            p.setTypeFilter(s.typeFilter)
            p.setStarOnly(s.starOnly)
        }
    }

    fun search(query: String) {
        _ui.update {
            val next = it.copy(
                searching = query.isNotBlank(),
                searchQuery = query.trim(),
                // 搜索结果是内容完全不同的另一份列表，之前"指认某个文件"的高亮留在上面只会认错行；
                // 把关键词清空（回到目录浏览）时保留它
                highlight = if (query.isNotBlank()) null else it.highlight,
                highlightFid = if (query.isNotBlank()) null else it.highlightFid,
            )
            // 清空关键词 = 退出搜索回到目录浏览：排序恢复成当前目录链解析出的规则
            if (!next.searching) withStoredSort(next) else next
        }
        if (query.isNotBlank()) {
            viewModelScope.launch { searchHistory?.add(com.open115.pad.data.SearchHistory.Scope.FILES, query) }
        }
        // 搜索不进缓存（key 为 null），这里用 loadCurrent 只是"不强制重取"，
        // 效果与刷新一致：真的会去请求
        loadCurrent()
    }

    fun clearSearchHistory() {
        viewModelScope.launch { searchHistory?.clear(com.open115.pad.data.SearchHistory.Scope.FILES) }
    }

    fun exitSearch() {
        _ui.update { withStoredSort(it.copy(searching = false, searchQuery = "")) }
        // 这一次搜索到此为止：连带清掉"回结果"的路 —— 用户已经主动退出搜索了，
        // 之后某次返回再冒出一份旧结果只会莫名其妙
        setSearchReturn(null)
        // 退出搜索回到目录浏览：大概率能命中缓存，回来即刻就有内容
        loadCurrent()
    }

    /** 搜索范围：当前目录 / 全盘。搜索中改条件 = 立刻按新条件重搜。 */
    fun setSearchScope(inCurrent: Boolean) {
        if (_ui.value.searchInCurrent == inCurrent) return
        _ui.update { it.copy(searchInCurrent = inCurrent) }
        if (_ui.value.searching) loadCurrent()
    }

    /** 搜索时间范围：null = 不限；7/30/365 天。搜索中改条件 = 立刻重搜。 */
    fun setSearchDays(days: Int?) {
        if (_ui.value.searchDays == days) return
        _ui.update { it.copy(searchDays = days) }
        if (_ui.value.searching) loadCurrent()
    }

    fun toggleSelect(id: String?) {
        if (id == null) return
        _ui.update {
            it.copy(selection = if (id in it.selection) it.selection - id else it.selection + id)
        }
    }

    fun clearSelection() = _ui.update { it.copy(selection = emptySet()) }

    /** 上传目标目录（当前所在目录） */
    fun currentTargetCid(): String = currentCid()

    // ---------- 操作 ----------

    /** 打开/复制/移动后消点：红点立刻消失（持久化在 NewMarkStore，跨会话不再亮） */
    fun clearNewMark(fn: String) {
        if (_ui.value.newMarks.isEmpty()) return
        _ui.update { it.copy(newMarks = it.newMarks - fn) }
        viewModelScope.launch { newMarkStore?.clear(currentCid(), fn) }
    }

    suspend fun addFolder(name: String): String? = runOp {
        val resp = api.addFolder(currentCid(), name)
        val ok = resp.envOk()
        if (ok) refresh()
        ok to (resp.envMsg() ?: "创建失败")
    }

    /**
     * 新建文本文件：内容按 UTF-8 传到当前目录。文本都是 KB 级，直接走小文件上传、
     * 不进传输中心（一闪而就，占一条记录反而吵）；成功回一句带文件名的提示。
     *
     * 没填后缀自动补 .txt；挡掉空名与含路径分隔符的名字。同名 115 会生成「（1）」副本
     * （这是"新建"，不是覆盖，副本语义正合适）。
     */
    suspend fun createTextFile(name: String, content: String): String? {
        val raw = name.trim().let { if (it.endsWith(".")) it.dropLast(1) else it }
        if (raw.isEmpty()) return "文件名不能为空"
        if (raw.contains('/') || raw.contains('\\')) return "文件名不能包含 / 或 \\"
        val finalName = if (raw.substringAfterLast('.', "").isNotBlank()) raw else "$raw.txt"
        return runOp(onSuccess = "已创建：$finalName") {
            val cid = currentCid()
            val r = Uploader.uploadSmall(api, finalName, content.toByteArray(Charsets.UTF_8), target = "U_1_$cid")
            opLog?.log(OpType.UPLOAD, finalName, "新建文本文件", cid, _ui.value.stack.lastOrNull()?.name.orEmpty())
            refresh()
            true to r.fileName
        }
    }

    suspend fun rename(item: FileItem, newName: String): String? = runOp {
        val fid = item.fid ?: return@runOp false to "缺少文件ID"
        val resp = api.updateFile(fid, newName)
        val ok = resp.envOk()
        if (ok) {
            // 改名**不顶 115 的目录 upt**（实测），而媒体库的快速扫描正是靠"父目录看到的 upt 没变"
            // 跳过目录的 —— 不在这里作废该目录的扫描状态，改完名那一轮扫描会当成"没变"跳过，
            // 库里一直挂旧文件名。增量/全量扫描不需要这个（它们每个目录都列），但代价只是一次 UPDATE。
            invalidateMediaDir(currentCid())
            refresh()
        }
        ok to (resp.envMsg() ?: "重命名失败")
    }

    suspend fun toggleStarItem(item: FileItem): String? = runOp {
        val fid = item.fid ?: return@runOp false to "缺少文件ID"
        val resp = api.updateFile(fid, star = if (item.ism == 1) 0 else 1)
        val ok = resp.envOk()
        if (ok) refresh()
        ok to (resp.envMsg() ?: "操作失败")
    }

    /**
     * 置顶 / 取消置顶（只对文件夹有效，选中的非文件夹会被忽略）。
     *
     * 规则：所选文件夹**全部已置顶**时整体取消置顶，否则把还没置顶的补上——
     * 混合选择时"补全"比"反向翻转"更符合直觉，不会把已经置顶的反而取消掉。
     *
     * 返回值直接就是"要展示给用户的文案"：本方法全是本机操作（DataStore，不碰网络），
     * 没有 [runOp] 里那条"网络错误"分支要走，成功与失败都直接给一句话反而更省事。
     */
    suspend fun togglePins(items: List<FileItem>): String {
        val prefs = pinnedPrefs ?: return "置顶功能未初始化"
        val folders = items.filter { it.isDir && it.fid != null }
        if (folders.isEmpty()) return "只有文件夹可以置顶"
        val pinnedNow = _ui.value.pinnedIds.toSet()
        val already = folders.count { it.fid in pinnedNow }
        return try {
            if (already == folders.size) {
                prefs.unpinAll(folders.mapNotNull { it.fid })
                if (folders.size == 1) "已取消置顶「${folders[0].fn}」"
                else "已取消 ${folders.size} 个文件夹的置顶"
            } else {
                val pid = currentCid()
                val now = System.currentTimeMillis()
                var added = 0
                folders.forEach { f ->
                    val fid = f.fid ?: return@forEach
                    if (fid in pinnedNow) return@forEach
                    prefs.pin(PinnedFolder(fid, f.fn, pid, now))
                    added++
                }
                if (folders.size == 1) "已置顶「${folders[0].fn}」，将在本目录内置顶显示"
                else "已置顶 $added 个文件夹"
            }
        } catch (e: Exception) {
            "操作失败：${e.message}"
        }
    }

    /** 选中项的展示名："a.jpg" 或 "a.jpg 等 N 项"；列表里找不到就退化为"N 项" */
    private fun selectionNames(ids: Collection<String>): String {
        val names = _ui.value.items.filter { it.fid in ids }.map { it.fn }
        if (names.isEmpty()) return "${ids.size} 项"
        return if (names.size == 1) names[0] else "${names[0]} 等 ${names.size} 项"
    }

    /**
     * 删除选中的条目。[alsoPurge] = 彻底删除：`ufile/delete` 只是进回收站（开放平台没有
     * "直接删干净"的口子），进站之后再按名字把刚删的那批找出来 `rb/del` 掉（见 [purgeFromRecycle]）。
     */
    suspend fun deleteSelected(
        alsoPurge: Boolean = false,
        /** 同时把选中的文件标记为广告垃圾（之后同名/同哈希文件自动移入回收站） */
        markAsGarbage: Boolean = false,
    ): String? {
        val ids = _ui.value.selection.toList()
        if (ids.isEmpty()) return null
        val fromCid = currentCid()
        val fromName = _ui.value.stack.last().name
        // 删掉的是哪些条目：目录型的要在媒体库里**按路径整棵清**（见 CloudEdits.removedDirPaths）
        val curPath = currentCloudPath()
        val items = _ui.value.items.filter { it.fid in ids }
        // 目录不能当"广告文件"标记，只标记选中的文件
        val markItems = if (markAsGarbage) items.filter { !it.isDir } else emptyList()
        val onSuccess = when {
            markItems.isNotEmpty() -> {
                val base = if (alsoPurge) "已彻底删除 ${ids.size} 项" else "已删除 ${ids.size} 项"
                "$base，并标记 ${markItems.size} 个为垃圾"
            }
            alsoPurge -> "已彻底删除 ${ids.size} 项"
            else -> null
        }
        return runOp(onSuccess = onSuccess) {
            // 先写规则再删：即使删除失败，"以后同名/同哈希自动清理"的意图也保留
            if (markItems.isNotEmpty()) {
                runCatching {
                    garbageSweeper?.rules?.addRules(
                        markItems.map {
                            com.open115.pad.data.GarbageRule(
                                name = it.fn,
                                sha1 = it.sha1?.takeIf(String::isNotBlank),
                                at = System.currentTimeMillis(),
                            )
                        },
                    )
                }
            }
            val resp = api.deleteFiles(ids.joinToString(","), parentId = fromCid)
            val ok = resp.envOk()
            if (ok) {
                if (alsoPurge) purgeFromRecycle(fromCid, items.map { it.fn })
                // 置顶的文件夹被删掉后，置顶记录已无意义——顺手清理，避免记录无限累积
                pinnedPrefs?.unpinAll(ids)
                opLog?.log(OpType.DELETE, selectionNames(ids), if (alsoPurge) "彻底删除" else "移入回收站", fromCid, fromName)
                // 媒体库联动：删掉的东西在索引里得跟着消失（海报墙上不该再挂着它）。
                // 父目录浅扫一遍 = 删的是**文件**时把那部片的行清掉；删的是**目录**时重扫够不着
                // （库里按目录清、而它已经不在了），所以另把目录路径交出去按路径清。
                onCloudEdits(
                    CloudEdits(
                        dirs = listOf(ChangedDir(fromCid, curPath, deep = false)),
                        removedDirPaths = items.filter { it.isDir }
                            .map { listOf(curPath, it.fn).filter(String::isNotBlank).joinToString("/") },
                    ),
                )
                // 预览图缓存跟着删。按被删条目自己的 pick_code 认：非视频的哈希对不上任何缓存、
                // 自然跳过；删的是**目录**时这里认不出里面的视频（要递归列目录，代价不值），
                // 那种情况由媒体库侧按路径清索引时一并清（见 syncAfterCloudEdits）
                val pcs = items.filter { !it.isDir }.mapNotNull { it.pc?.takeIf(String::isNotBlank) }
                if (pcs.isNotEmpty()) {
                    val n = withContext(Dispatchers.IO) { videoPreviews?.deleteFor(pcs) } ?: 0
                    if (n > 0) {
                        com.open115.pad.util.AppLog.i("VPreview", "文件页删除：清掉 ${pcs.size} 个 pick_code 的预览图 $n 个文件")
                    }
                    // 播放缓存：只清直链档（按 pick_code 一份文件一个 key）。转码分片按内容 sha1
                    // 共享，删一个文件清它可能连带抹掉仍在用的副本 → 留给上限淘汰
                    val freed = withContext(Dispatchers.IO) { PlayerCache.purge(pcs) }
                    if (freed > 0) {
                        com.open115.pad.util.AppLog.i("PlayerCacheIO", "文件页删除：清掉播放缓存 ${freed / 1024 / 1024}MB")
                    }
                }
                clearSelection()
                refresh()
            }
            ok to (resp.envMsg() ?: "删除失败")
        }
    }

    /**
     * 列表里出现标记过的垃圾文件时就地清理（后台执行，不拖慢列表显示）。
     *
     * 只处理本次列目录拿到的条目；搜索模式不调用（搜索结果跨目录，删除的 parentId 判定
     * 与误伤面都不是一个量级）。规则为空或「浏览时自动清理」关掉时直接返回，零请求。
     */
    /**
     * 浏览管线「先删后标」（列目录落地 / 缓存回填两个挂钩共用，搜索态不调用）：
     *
     * ① **删除类方案**（FilterScheme 条件树）：`resolveDeleteSchemes` 按目录链解析出
     *    本目录生效的 DELETE 方案（绑定目录含父层继承），命中的文件移入回收站。
     *    删除判据与显示**同一棵条件树**：方案定义"谁该留下"，`evaluate()==false`
     *    的就是"该方案会隐藏的文件"——DELETE 模式下直接删掉它（进回收站可还原）。
     * ② 原有**标记规则**（精确匹配文件名/sha1）`cleanBrowse` 照旧。
     *
     * 两步在同一协程串行：① 删掉的不会再进 ②，也不对同一条目重复发请求；
     * ② 用的剩余列表已经刨掉 ① 的命中，标记规则的"命中徽章/撤销"链路不受影响。
     */
    private fun cleanBrowseLater(
        items: List<FileItem>,
        cid: String,
        name: String?,
        stack: List<FilterRules.DirRef>,
    ) {
        val sweeper = garbageSweeper ?: return
        if (items.isEmpty() || cid.isBlank()) return
        // 主线程零成本闸门：两步都无事可做（标记规则空/关 且 没有启用中的删除方案）就不起协程
        val hasDelete = _schemes.value.any {
            it.enabled && it.mode == FilterRules.SchemeMode.DELETE
        }
        if (!hasDelete && !sweeper.browseCleanEnabled()) return
        viewModelScope.launch(Dispatchers.IO) {
            var rest = items
            // ① 删除类方案：条件树求值在 IO 线程做（方案用 VM 的内存快照 _schemes，不读 DataStore）
            val del = FilterRules.resolveDeleteSchemes(_schemes.value, stack)
            if (del.isNotEmpty()) {
                val victims = rest.filter { item ->
                    !item.isDir && !item.fid.isNullOrBlank() &&
                        del.any { s -> FilterRules.isGarbageHit(item, s.group) }
                }
                if (victims.isNotEmpty()) {
                    val label = "删除规则「" + del.joinToString("」「") { it.name } + "」"
                    val n = runCatching { sweeper.deleteBatchByFilter(cid, name, victims, label) }
                        .onFailure { Log.w("Garbage", "删除规则清理失败（目录 $cid）", it) }
                        .getOrNull() ?: 0
                    // 删掉的是广告/垃圾文件：列表里不会留下任何痕迹，给一句提示让用户知道发生了什么
                    if (n > 0) _messages.tryEmit("$label 已清理 $n 个文件")
                    // ① 的命中从 ② 的输入里刨掉（按 fid 认，防止 115 异步删除窗口期重复请求）
                    val gone = victims.mapNotNull { it.fid }.toHashSet()
                    rest = rest.filter { it.isDir || it.fid == null || it.fid !in gone }
                }
            }
            // ② 标记规则照旧（「浏览时自动清理」开关/规则空的闸门在 sweeper 内部）
            val n2 = runCatching { sweeper.cleanBrowse(rest, cid, name) }
                .onFailure { Log.w("Garbage", "浏览清理失败（目录 $cid）", it) }
                .getOrNull() ?: 0
            if (n2 > 0) _messages.tryEmit("已删除 $n2 条垃圾广告")
        }
    }

    /**
     * 把刚删的一批从回收站里再彻底删掉（「彻底删除」的第二跳，[deleteSelected] 专用）。
     *
     * 匹配走共享助手 [purgeRecycleEntries]：原目录 cid + 删除时间窗（前 2 分钟起）+ 名字精确
     * —— 同目录同名的**旧**回收条目绝不能顺手带走。失败模式是"留在回收站"，安全。
     */
    private suspend fun purgeFromRecycle(cid: String, names: List<String>) {
        val since = System.currentTimeMillis() / 1000 - 120
        purgeRecycleEntries(api, listOf(cid), since, names = names.toSet())
    }

    /**
     * 操作记录里的「删除」一键恢复：去回收站把这条记录删掉的东西找回来（recycleRevert），
     * 成功后作废原目录的列表缓存（下次进入就是真实内容；正停在原目录时由调用方负责刷新）。
     *
     * 匹配规则：单条记录（名字就是文件名）按 原目录 cid + 文件名 精确认；批量记录
     * （"xxx 等 N 项"，其余名字没记）退而按 原目录 cid + 删除时间窗认（记录时刻前 2 分钟起算，
     * 回收站的 dtime 是秒）。找不到就明说，**绝不**把同目录里别的删除捞回来。
     *
     * 返回值 = 要展示给用户的文案。
     */
    suspend fun restoreFromOpLog(op: OpEntry): String {
        val cid = op.cid ?: return "这条记录没有目录信息，无法自动恢复"
        val batch = " 等 " in op.name && op.name.endsWith("项")
        val dtimeFrom = op.at / 1000 - 120
        val matches = mutableListOf<RecycleItem>()
        try {
            var offset = 0
            while (matches.isEmpty() && offset < 2000) {
                val root = api.recycleList(limit = 200, offset = offset)
                if (!root.envOk()) return root.envMsg() ?: "获取回收站列表失败"
                val items = parseRecycleList(root.envData() ?: JsonObject(emptyMap()))
                matches += items.filter {
                    it.cid == cid && (if (batch) it.dtime >= dtimeFrom else it.name == op.name)
                }
                if (items.size < 200) break
                offset += items.size
            }
        } catch (e: Exception) {
            return "网络错误：${e.message}"
        }
        if (matches.isEmpty()) {
            return if (batch) "回收站里没找到这批删除（可能已还原或已彻底删除）"
            else "回收站里没找到「${op.name}」（可能已还原或已彻底删除）"
        }
        return try {
            val resp = api.recycleRevert(matches.joinToString(",") { it.id })
            if (resp.envOk()) {
                cache?.invalidateDir(cid)
                "已恢复 ${matches.size} 项到原目录"
            } else {
                resp.envMsg() ?: "恢复失败"
            }
        } catch (e: Exception) {
            "网络错误：${e.message}"
        }
    }

    suspend fun moveSelected(toCid: String, toName: String): String? {
        val ids = _ui.value.selection.toList()
        if (ids.isEmpty()) return null
        val fromCid = currentCid()
        val fromPath = currentCloudPath()
        // 移动成功后条目从当前目录消失，"少了几项"很容易被忽略，所以明确告知去处
        return runOp(onSuccess = "已移动到「$toName」") {
            val resp = api.moveFiles(ids.joinToString(","), toCid)
            val ok = resp.envOk()
            if (ok) {
                // 跳转去目标目录：文件现在在那
                opLog?.log(OpType.MOVE, selectionNames(ids), "移动到「$toName」", toCid, toName)
                clearSelection()
                // 打开/复制/移动后红点消失：被移动的条目按已处理消点（移入目标目录的
                // 新条目由目标目录的基线机制自己标）
                ids.forEach { fid ->
                    _ui.value.items.firstOrNull { it.fid == fid }?.fn?.let { fn ->
                        newMarkStore?.clear(fromCid, fn)
                    }
                }
                // 目标目录的缓存脏了（多出这几条），但它不在当前视图里，只能显式失效。
                // 先失效再 refresh：万一 toCid 就是当前目录，后面那次重取会把新数据重新写回去。
                cache?.invalidateDir(toCid)
                // 媒体库联动。★ 搬来的**每个目录逐个报**（deep=true：新内容要整棵索引），
                // 目标目录只报**一层**（deep=false：它只是多了几行，列一层就够）——
                // 早先把目标报成 deep=true，目标若是库根/演员目录，一次移动就是整棵子树
                // 全列全重索引，"移一部片进来扫了几百个目录"就是这么来的（真机实测踩到）。
                // 移动不改 fid，选中的目录项 id 就是它们在新位置的 cid；moved=true 是让媒体库侧
                // 别信 scan_state 里的旧路径。目标只有 cid（选择器只给 cid + 名字），
                // 它的完整路径由媒体库侧自己认；认不出来的一侧由媒体库侧跳过。
                val movedDirCids = _ui.value.items
                    .filter { it.isDir && it.fid in ids }
                    .mapNotNull { it.fid }
                onCloudEdits(
                    CloudEdits(
                        dirs = movedDirCids.map { ChangedDir(it, moved = true) } + listOf(
                            ChangedDir(toCid, null, deep = false),
                            ChangedDir(fromCid, fromPath, deep = false),
                        ),
                    ),
                )
                // 当前目录强制重取，顺带把它的缓存刷成最新
                refresh()
            }
            ok to (resp.envMsg() ?: "移动失败")
        }
    }

    /**
     * 列完一个目录：115 一页上限 [LIST_PAGE_SIZE]（1150，传更大也会被静默裁掉），超出按 offset 翻页。
     *
     * 替换流程用它做两件事：
     * - 定位目录里**真实的** nfo（DB 的 nfoPickCode/nfoFid 是某次扫描留下的，可能为空或过期）；
     * - 确认删除/改名已经在云端生效（115 的删除是异步的，接口返回成功不代表列表里已经没了）。
     */
    private suspend fun listAllFiles(cid: String): List<FileItem> {
        val out = ArrayList<FileItem>()
        var offset = 0
        repeat(8) {
            val page = parseFilesResponse(api.files(cid = cid, limit = LIST_PAGE_SIZE, offset = offset))
            out += page.items
            if (page.items.size < LIST_PAGE_SIZE) return out
            offset += page.items.size
        }
        return out
    }

    /**
     * 目标目录里有没有 nfo —— 只作为**诊断/将来用**，不再决定标签区显不显示。
     *
     * 只看 DB 的 nfoPickCode 不够：老库迁移、外部改名后没重扫都会让它为空。
     */
    suspend fun hasNfoInDir(dirCid: String): Boolean = runCatching {
        listAllFiles(dirCid).any {
            !it.isDir && it.fn.endsWith(".nfo", ignoreCase = true) && !isTvLevelNfo(it.fn)
        }
    }.getOrDefault(false)

    /** nfo 写入过程的日志（`adb logcat -s NfoWrite` 能看到每一步到底走到哪） */
    private fun nfoLog(msg: String) {
        com.open115.pad.util.AppLog.i("NfoWrite", msg)
    }

    /** 没写成：打日志并返回给用户看的备注（调用方会拼在成功话术后面） */
    private fun nfoFail(msg: String): String {
        com.open115.pad.util.AppLog.w("NfoWrite", "未写入：$msg")
        return "；$msg"
    }

    /** 等某个名字的 nfo 从目录里消失（115 删除异步）；超时返回 false */
    private suspend fun awaitNfoGone(cid: String, name: String, timeoutMs: Long = 10_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val items = runCatching { listAllFiles(cid) }.getOrNull()
            if (items != null && items.none { !it.isDir && it.fn.equals(name, ignoreCase = true) }) return true
            delay(500)
        }
        return false
    }

    /** 等改名后的 nfo 出现在目录里（fid 对得上；列表没给 fid 时按名字算） */
    private suspend fun awaitNfoNamed(
        cid: String,
        name: String,
        fid: String,
        timeoutMs: Long = 10_000L,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val items = runCatching { listAllFiles(cid) }.getOrNull()
            val hit = items?.any {
                !it.isDir && it.fn.equals(name, ignoreCase = true) && (it.fid == fid || it.fid.isNullOrBlank())
            } == true
            if (hit) return true
            delay(500)
        }
        return false
    }

    /** 剧级 nfo（tvshow/seasonNN/specials）：替换的是单片，这些不该被当成"影片自己的 nfo"写标签 */
    private fun isTvLevelNfo(name: String): Boolean {
        val base = fileBasePrefix(name) ?: name.substringBeforeLast('.')
        return base.equals("tvshow", ignoreCase = true) ||
            base.startsWith("season", ignoreCase = true) ||
            base.equals("specials", ignoreCase = true)
    }

    /**
     * 视频替换的 nfo 标签写入。返回要追加在成功话术后面的备注（空 = 一切正常）。
     *
     * 与刮削写回最大的差别：这里**不能信 DB 快照**。nfoPickCode / nfoFid 是某次扫描留下的，
     * 老库迁移、外部改名、目录里换过 nfo 都会让它过期；而替换是一次性动作，错一次用户看到的
     * 就是「标签没写进去」。所以全程以**当场列目录**为准：
     *
     * ① 定位：pick_code 命中 → file_id 命中 → 原片/新源同前缀 → 目录里唯一那个 nfo；
     * ② 先上传临时名：上传失败就什么都不动，旧 nfo 安然无恙；
     * ③ 删旧 nfo → **等它从列表里消失** → 改名归位 → 再确认新文件真的在。
     *
     * 第 ③ 步的等待是必须的：115 删除异步，删完立刻改名会撞上还没删净的旧文件，115 会把新文件
     * 改成「xxx (1).nfo」—— 前缀对不上视频，重扫时 nfo 簇接不上，表现就是"写了但详情页没变"。
     */
    private suspend fun writeReplaceNfoTags(plan: VideoReplacePlan): String {
        val dirCid = plan.dirCid
        nfoLog(
            "开始 dir=$dirCid tags=${plan.tags} nfoPc=${plan.nfoPickCode} nfoFid=${plan.nfoFid} " +
                "orig=${plan.originalName} new=${plan.newFile.fn}",
        )
        val client = okHttp ?: return nfoFail("缺少网络客户端，nfo 标签未写入")
        val listing = runCatching { listAllFiles(dirCid) }.getOrElse {
            return nfoFail("列目录失败（${it.message}），nfo 标签未写入")
        }
        val nfos = listing.filter { !it.isDir && it.fn.endsWith(".nfo", ignoreCase = true) }
        nfoLog("目录里的 nfo=${nfos.map { "${it.fn}(pc=${it.pc},fid=${it.fid})" }}" + "，共 ${listing.size} 项")
        val stems = listOfNotNull(plan.originalName, plan.newFile.fn)
            .mapNotNull { fileBasePrefix(it) }
            .distinct()
        val nfo = nfos.firstOrNull { it.pc != null && it.pc == plan.nfoPickCode }
            ?: nfos.firstOrNull { it.fid != null && it.fid == plan.nfoFid }
            ?: nfos.firstOrNull { f -> stems.any { it.equals(fileBasePrefix(f.fn), ignoreCase = true) } }
            // 兜底：目录里只有一个"影片自己的 nfo"（tvshow/season 是剧级描述，不算）
            ?: nfos.filter { !isTvLevelNfo(it.fn) }.singleOrNull()
            ?: return nfoFail("目标目录里没有可写的 nfo（目录里只有 ${nfos.size} 个 nfo：${nfos.map { it.fn }}）")
        nfoLog("定位到 nfo=${nfo.fn} pc=${nfo.pc} fid=${nfo.fid}")

        val oldFid = nfo.fid?.takeIf { it.isNotBlank() }
            ?: plan.nfoFid?.takeIf { it.isNotBlank() }
            ?: return nfoFail("拿不到旧 nfo 的文件 id，为避免目录里出现两个 nfo，未写入")
        val pc = nfo.pc?.takeIf { it.isNotBlank() } ?: return nfoFail("nfo 缺少提取码，无法读取")
        val url = getDownloadUrl(pc).getOrNull() ?: return nfoFail("解析 nfo 下载地址失败")
        val xml = runCatching { String(CloudTorrent.readBytes(client, url), Charsets.UTF_8) }
            .getOrElse { return nfoFail("读取 nfo 失败（${it.message}）") }
        val modified = insertNfoTags(xml, plan.tags)
            ?: return nfoFail("nfo 里没有 <movie>/<tvshow>/<episodedetails> 根元素")
        nfoLog("原文 ${xml.length} 字符，改后 ${modified.length}（有变化=${modified != xml}）")
        if (modified == xml) return "" // 标签已是最新，不用重传

        val nfoName = nfo.fn
        val tempName = nfoName.substringBeforeLast('.') + ".repl.nfo"
        // 上一轮失败可能留下同名临时文件：直接再传会变成「(1)」，先清掉（进回收站，可还原）
        listing.filter { !it.isDir && it.fn.equals(tempName, ignoreCase = true) }.forEach { f ->
            f.fid?.takeIf { it.isNotBlank() }?.let { fid ->
                nfoLog("清理残留临时文件 ${f.fn} fid=$fid")
                runCatching { api.deleteFiles(fid, parentId = dirCid) }
            }
        }
        val uploaded = runCatching {
            Uploader.uploadSmall(
                api, tempName, modified.toByteArray(Charsets.UTF_8),
                target = "U_1_$dirCid",
            )
        }.getOrElse { return nfoFail("新 nfo 上传失败（${it.message}）") }
        val newFid = uploaded.fileId.takeIf { it.isNotBlank() }
            ?: return nfoFail("新 nfo 已上传但没拿到文件 id（临时名 $tempName），请手动改名")
        nfoLog("已上传 $tempName fid=$newFid pc=${uploaded.pickCode}")

        // 旧 nfo 进回收站（可还原）。用列表里的真实 fid：DB 的 nfoFid 可能为空/过期
        runCatching { api.deleteFiles(oldFid, parentId = dirCid) }
        if (!awaitNfoGone(dirCid, nfoName)) {
            return nfoFail("旧 nfo 还没从目录里消失，新内容暂存为 $tempName（请稍后手动改名）")
        }
        nfoLog("旧 nfo 已从目录消失")

        if (tempName != nfoName) {
            var renamed = false
            for (attempt in 0..1) {
                val r = runCatching { api.updateFile(newFid, nfoName) }.getOrNull()
                if (r != null && r.envOk()) {
                    renamed = true
                    break
                }
                nfoLog("改名第 ${attempt + 1} 次失败：${r?.toString()?.take(200)}")
                if (attempt == 0) delay(1200)
            }
            if (!renamed) return nfoFail("新 nfo 改名失败（临时名 $tempName），请手动改名")
            if (!awaitNfoNamed(dirCid, nfoName, newFid)) {
                return nfoFail("新 nfo 改名后没在目录里出现（$nfoName），请检查")
            }
            nfoLog("改名完成：$tempName → $nfoName")
        }
        nfoLog("写入成功 tags=${plan.tags}")
        return ""
    }

    /**
     * 视频替换（实验室开关）：把选中的新源文件换进媒体库对应影片的目录。
     *
     * 顺序有意为之：**先移动、再删原片、最后改名** ——
     * ① 移动时新源还叫自己的名字，与目录里任何文件都不重名（115 同名移入会自动变成「（1）」，
     *    改名步骤再把它纠正回来）；
     * ② 删完原片目标名才空出来；
     * ③ 改名把新源改成「原片基础名 + 新源后缀」（115 改名对后缀变更静默忽略，见 BatchRenamePanel）。
     *
     * 不走 [runOp]：成功话术要看执行结果（改名成败 / 无原片模式），而 runOp 的 onSuccess
     * 在 block 开跑前就得定好。错误口径与 runOp 一致（异常转「网络错误：…」，失败返回原因）。
     */
    suspend fun replaceVideo(plan: VideoReplacePlan): String? {
        return try {
            val file = plan.newFile
            val fid = file.fid ?: return "新源文件缺少文件 id，无法替换"
            if (plan.originalFid != null && plan.originalFid == fid) {
                return "选中的就是这部片当前的片源，无需替换"
            }

            // ① 新源不在这部片的目录里 → 先移过去（此时它还叫自己的名字，不会与谁重名）
            if (file.pid != plan.dirCid) {
                val r = api.moveFiles(fid, plan.dirCid)
                if (!r.envOk()) return (r.envMsg() ?: "移动新源失败")
            }

            // ② 原片进回收站（可还原；115 的删除是异步的，回收站里稍等片刻才出现）
            var renameNote = ""
            if (plan.originalFid != null) {
                val r = api.deleteFiles(plan.originalFid, parentId = plan.dirCid)
                if (!r.envOk()) {
                    return if (file.pid != plan.dirCid) {
                        "原片删除失败：${r.envMsg() ?: "接口报错"}。新源已移入目标目录，请手动处理"
                    } else {
                        "原片删除失败：${r.envMsg() ?: "接口报错"}"
                    }
                }
                opLog?.log(OpType.DELETE, plan.originalName ?: "原片", "视频替换·移入回收站", plan.dirCid, plan.dirPath)
            }

            // ③ 智能改名（见 replaceRenameTarget）：身份对齐到原片、画质尾巴保留新源的；
            //    返回 null = 身份一致不改名（画质标记留在文件名里，徽标才对）。
            //    改名失败不回滚 —— 文件已就位，重扫时同目录 nfo 簇与视频簇的孤儿合并还能接上。
            plan.originalName?.let { orig ->
                val targetName = replaceRenameTarget(orig, file.fn)
                if (targetName != null && targetName != file.fn) {
                    val r = api.updateFile(fid, targetName)
                    if (!r.envOk()) renameNote = "；改名失败，新源保持原名"
                }
            }

            // ④ nfo 标签（可选）：定位/上传/删旧/改名全在 writeReplaceNfoTags 里。
            //    ★ 缓存不用手动清：nfo 缓存 key 带 upt（nfo|v<版本>|<pc>|<upt>），上传后 upt 变、
            //      缓存键自然换新；重扫的增量判据（nfoUpt 变了）也会重新下载解析，标签进 DB。
            val tagNote = if (plan.tags.isNotEmpty()) writeReplaceNfoTags(plan) else ""

            // 原片的预览图与播放缓存跟着清（口径同 deleteSelected：非视频的 pc 对不上任何缓存、自然跳过）
            plan.originalPickCode?.takeIf(String::isNotBlank)?.let { pc ->
                withContext(Dispatchers.IO) {
                    videoPreviews?.deleteFor(listOf(pc))
                    PlayerCache.purge(listOf(pc))
                }
            }

            // 列表缓存：目标目录 + 新源原来的目录都脏了；当前目录涉及就立刻重拉
            cache?.invalidateDir(plan.dirCid)
            // 媒体库的快速扫描按目录 upt 剪枝，而 115 的 upt 不随改名变（见 invalidateMediaDir 注释）。
            // nfo 是"删旧 + 上传 + 改名"造出来的，不显式作废的话这一轮扫描会把目录当成"没变"跳过，
            // 详情页/标签检索就一直是旧的 —— 那正是"nfo 写了却没生效"的另一种表现。
            invalidateMediaDir(plan.dirCid)
            file.pid?.takeIf { it.isNotBlank() && it != plan.dirCid }?.let { cache?.invalidateDir(it) }
            val cur = currentCid()
            if (cur == plan.dirCid || cur == file.pid) refresh()

            // 新源红点消点（口径同 moveSelected）
            file.pid?.let { newMarkStore?.clear(it, file.fn) }

            // 媒体库收尾（口径同 moveSelected）：目标目录报一层（新 fid/新名字重新入库），
            // 新源原来的目录也报一层（若它也在库里，少掉的这一行得清掉）。深层归属由媒体库侧自己认。
            onCloudEdits(
                CloudEdits(
                    dirs = buildList {
                        add(ChangedDir(plan.dirCid, plan.dirPath, deep = false))
                        file.pid?.takeIf { it.isNotBlank() && it != plan.dirCid }?.let {
                            add(ChangedDir(it, null, deep = false))
                        }
                    },
                ),
            )

            clearSelection()

            opLog?.log(
                OpType.REPLACE,
                file.fn,
                if (plan.originalFid == null) {
                    "替换《${plan.targetTitle}》：原目录无片源，仅移入新源"
                } else {
                    "替换《${plan.targetTitle}》：原片进回收站，新源就位" +
                        (if (renameNote.isNotEmpty()) "（$renameNote）" else "") +
                        (if (plan.tags.isNotEmpty()) "，nfo 标签 ${plan.tags.joinToString("/")}" else "") +
                        // 失败原因也落进操作记录：提示一闪而过，事后排查要能翻到
                        (if (tagNote.isNotEmpty()) "（nfo 未写入：${tagNote.trimStart('；')}）" else "")
                },
                plan.dirCid,
                plan.dirPath,
            )

            val head = if (plan.originalFid == null) "已把新源移入《${plan.targetTitle}》" else "已替换《${plan.targetTitle}》"
            head + renameNote + tagNote
        } catch (e: Exception) {
            "网络错误：${e.message}"
        }
    }

    suspend fun copySelected(toCid: String, toName: String): String? {
        val ids = _ui.value.selection.toList()
        if (ids.isEmpty()) return null
        val fromCid = currentCid()
        // 复制到别的目录后当前目录看不出任何变化，不给提示就等于"点了没反应"
        return runOp(onSuccess = "已复制到「$toName」") {
            val resp = api.copyFiles(pid = toCid, fileIds = ids.joinToString(","))
            val ok = resp.envOk()
            if (ok) {
                // 跳转去目标目录：副本在那
                opLog?.log(OpType.COPY, selectionNames(ids), "复制到「$toName」", toCid, toName)
                clearSelection()
                // 打开/复制/移动后红点消失：复制完源条目按已处理消点（副本在新目录里
                // 按新入库基线自己标）
                ids.forEach { fid ->
                    _ui.value.items.firstOrNull { it.fid == fid }?.fn?.let { fn ->
                        newMarkStore?.clear(fromCid, fn)
                    }
                }
                cache?.invalidateDir(toCid)
                // 媒体库联动：只有**目标**要重扫（复制不动源目录）。路径同上交给媒体库侧认。
                // ★ 这里只能整个目标 deep=true，与移动不一样：复制出来的条目是**新 fid**，
                //   响应里拿不到，没法按副本逐个报 —— 只好把目标整棵交给扫描（复制用得少，
                //   多扫这一下的代价可接受）
                onCloudEdits(CloudEdits(dirs = listOf(ChangedDir(toCid, null, deep = true))))
                // 复制不动源目录，所以只有"目标就是当前目录"（当场多出副本）时才需要重取；
                // 其余情况这一跳请求是白花的，缓存机制顺手把它省掉
                if (toCid == fromCid) refresh()
            }
            ok to (resp.envMsg() ?: "复制失败")
        }
    }

    /** 直链解析逻辑收敛到 ImageUrlResolver：与图片查看器共用同一份防频控缓存 */
    suspend fun getDownloadUrl(pickCode: String): Result<String> = runCatching {
        val resolver = urlResolver ?: error("下载地址解析器未初始化")
        resolver.downloadUrl(pickCode)
    }

    fun currentCid(): String = _ui.value.stack.last().cid

    /**
     * 当前目录的**云盘路径**（去掉栈首那层"全部文件"）。
     *
     * 库里认路径用（[ChangedDir.path]）：与刮削那条路是同一个拼法 —— 库根的两种写法
     * （`/下载目录` 与 `下载目录`）由 `libraryForPath` 归一化，这里不用管。
     */
    fun currentCloudPath(): String = _ui.value.stack.drop(1).joinToString("/") { it.name }

    /**
     * 批量重命名的目标：已选中项，**按列表显示顺序**返回。
     *
     * 顺序必须取自 [UiState.display] 而不是 selection —— 后者是无序的 `Set<String>`，
     * 拿它当顺序来源的话编号会和预览列表对不上（display 已经过筛选与置顶重排，
     * 正是用户看到的那个顺序）。fid 为空的项无法定位到云端文件，直接排除。
     */
    fun selectedInDisplayOrder(): List<FileItem> {
        val s = _ui.value
        return s.display.filter { it.fid != null && it.fid in s.selection }
    }

    /**
     * 全选 / 取消全选。
     *
     * 只作用于**当前显示**的条目（display 已过筛选与置顶重排，正是用户看到的那些）；
     * 搜索态下 display 就是结果集，所以搜索时全选的是搜索结果。
     * 已经全选时再点一次 = 取消全选，与回收站页的 toggleSelectAll 行为一致。
     */
    fun toggleSelectAll() {
        _ui.update { s ->
            val ids = s.display.mapNotNull { it.fid }.toSet()
            val allSelected = ids.isNotEmpty() && s.selection.containsAll(ids)
            s.copy(selection = if (allSelected) emptySet() else ids)
        }
    }

    /**
     * 执行一次接口操作，把结果翻译成"要不要提示用户、提示什么"（返回 null = 不打扰）。
     *
     * [onSuccess] 是成功时要给的文案，默认 null = **成功静默**。默认静默是有意的：
     * 重命名、星标、删除、新建这些操作完成后列表本身就有变化，再弹一句"操作成功"
     * 纯属噪音。只有**界面上看不出结果**的动作才需要说一声——移动和复制就是：
     * 东西从当前目录消失了，不明确告知的话，用户会以为按钮没点动。
     *
     * 旧实现无条件把成功结果丢成 null，于是 moveSelected / copySelected 里写好的
     * "已移动到「x」"成了死代码、成功后毫无反馈。这个参数就是为修它加的；
     * 其余调用点走默认值，行为与从前逐字一致。
     */
    private inline fun runOp(onSuccess: String? = null, block: () -> Pair<Boolean, String>): String? {
        return try {
            val (ok, msg) = block()
            if (ok) onSuccess else msg
        } catch (e: Exception) {
            "网络错误：${e.message}"
        }
    }

    // ---- 目录栈的存档/还原（退出播放器后回到原目录，见构造参数 savedState） ----

    /** 还原上次的目录栈；没有存档 / 存档就是根目录，都保持默认值不动 */
    private fun restoreStack() {
        val h = savedState ?: return
        val restored = decodeStack(h.get<String>(KEY_STACK)) ?: return
        // "0" 就是默认那一层（全部文件），存了等于没存 —— 顺便挡掉只剩一项的脏存档
        if (restored.last().cid == ROOT_CID) return
        _ui.value = _ui.value.copy(stack = restored)
    }

    private fun saveStack(stack: List<DirEntry>) {
        val h = savedState ?: return
        h[KEY_STACK] = encodeStack(stack)
    }

    /**
     * 高亮闪几下就收。界面那边只闪 1.8 秒左右（见 Items.kt 的 HIGHLIGHT_FLASH_*），
     * 这里稍晚一点把状态清掉：状态留着虽然看不出底色，但这一行被滚出屏幕再滚回来时
     * 组合会重建、动画会重放，等于又闪一遍 —— 用户要的是"提醒一下"，不是反复提醒。
     */
    private fun scheduleHighlightClear(seq: Long, delayMs: Long = HIGHLIGHT_CLEAR_MS) {
        highlightClearJob?.cancel()
        highlightClearJob = viewModelScope.launch {
            delay(delayMs)
            // 这期间又点了别的记录（seq 变了）就不清，新的那次自己带着计时器
            if (_ui.value.highlightSeq == seq) _ui.update { it.copy(highlight = null, highlightFid = null) }
        }
    }

    /** 匹配跳转目标：优先按 file_id，其次按文件名 */
    private fun matchesHighlight(item: FileItem, name: String?, fid: String?): Boolean =
        (fid != null && item.fid == fid) || (name != null && item.fn == name)

    /** 列表里真的出现跳转目标后再按正常节奏（闪完即清）收高亮；找不到则让定位超时兜底 */
    private fun rescheduleHighlightIfFound(items: List<FileItem>, s: UiState) {
        val cur = _ui.value
        if (cur.highlight == null && cur.highlightFid == null) return
        if (cur.highlightSeq != s.highlightSeq) return
        if (items.any { matchesHighlight(it, cur.highlight, cur.highlightFid) }) {
            scheduleHighlightClear(cur.highlightSeq)
        }
    }

    companion object {
        /** 高亮状态清掉的时刻（略晚于界面的 3 下闪烁 ≈1.8s） */
        private const val HIGHLIGHT_CLEAR_MS = 2_200L

        /** 跳转目标还没出现在已加载列表里时的高亮保留时间（等分页加载找到它） */
        private const val HIGHLIGHT_LOCATE_TIMEOUT_MS = 8_000L

        /** 目录栈里"根"那一层：115 的根 cid 就是 "0" */
        internal const val ROOT_CID = "0"
        internal const val ROOT_NAME = "全部文件"

        private const val TAG = "Files"

        /**
         * 把云端列目录响应里的祖先链（`data.path`，见 [com.open115.pad.data.PathNode]）归一化成目录栈。
         *
         * 云端那条链**含不含根、含不含被请求的那个目录自身都不保证**，所以统一补齐，
         * 只保证两件事：首项是「全部文件」那一层、末项是目标目录。
         *
         * 脏数据也算进来：cid 为空的节点丢掉；连续重复的同一层去重（云端偶发把同一层给两遍）。
         * 目标是根的话直接返回只有一层 —— 否则会拼出「全部文件 > 全部文件」。
         */
        internal fun normalizePathChain(
            nodes: List<PathNode>,
            targetCid: String,
            targetName: String,
        ): List<DirEntry> {
            if (targetCid == ROOT_CID) return listOf(DirEntry(ROOT_CID, ROOT_NAME))
            val chain = nodes.mapNotNull { n ->
                n.cid?.takeIf { it.isNotBlank() }?.let { cid -> DirEntry(cid, n.name.ifBlank { cid }) }
            }
            val full = if (chain.lastOrNull()?.cid == targetCid) chain
            else chain + DirEntry(targetCid, targetName)
            val withRoot = if (full.first().cid == ROOT_CID) full
            else listOf(DirEntry(ROOT_CID, ROOT_NAME)) + full
            val out = mutableListOf<DirEntry>()
            for (e in withRoot) {
                if (out.lastOrNull()?.cid == e.cid) continue        // 连续重复层只留一个
                // 根那一层的名字以本应用为准：云端给的是「文件」，而手动导航时这一层显示「全部文件」——
                // 同一个位置两种叫法会让人以为跳转到了别的地方
                out += if (e.cid == ROOT_CID) DirEntry(ROOT_CID, ROOT_NAME) else e
            }
            return out
        }

        /** 目录栈在 SavedStateHandle 里的键 */
        private const val KEY_STACK = "files.dir_stack"

        /**
         * 目录栈存成 JSON 字符串。**刻意不用 ArrayList**：SavedStateHandle 会把值放进 Bundle，
         * 只有基本类型/Parcelable/Serializable 活得过那一趟，集合会被静默丢成 null。
         */
        internal fun encodeStack(stack: List<DirEntry>): String =
            runCatching { Json.encodeToString(ListSerializer(DirEntry.serializer()), stack) }
                .getOrDefault("")

        /** 解不出来（格式变过 / 存档损坏）一律当没有存档，行为退回到根目录，坏存档不会让页面打不开 */
        internal fun decodeStack(raw: String?): List<DirEntry>? = raw
            ?.takeIf { it.isNotBlank() }
            ?.let {
                runCatching { Json.decodeFromString(ListSerializer(DirEntry.serializer()), it) }.getOrNull()
            }
            ?.takeIf { it.isNotEmpty() }
    }
}

val filterTypes: List<Pair<String, Int?>> = listOf(
    "全部" to null,
    "视频" to 4,
    "图片" to 2,
    "音乐" to 3,
    "文档" to 1,
    "压缩包" to 5,
    "应用" to 6,
    "书籍" to 7,
)

/** 网页增强任务（云解压 / 导出目录树）的进度快照：percent < 0 表示还没有百分比 */
private data class WebTaskState(
    val title: String,
    val status: String,
    val percent: Int = -1,
)

/**
 * 等用户回答"这个压缩包的解压密码"。持一个 [CompletableDeferred] 把界面那头接回
 * 正在跑解压的协程（密码是在 transferScope 里用的，界面只是它的输入源）。
 */
private class ArchivePasswordAsk(
    val fileName: String,
    val wrong: Boolean,
    val answer: CompletableDeferred<String?>,
)

@Composable
fun FilesScreen(
    vm: FilesViewModel,
    expanded: Boolean,
    snackbarHostState: SnackbarHostState,
    onPlayVideo: (item: FileItem, playlist: List<PlaylistEntry>, index: Int, opLogCid: String?, opLogPath: String?, startMs: Long) -> Unit,
    /** 预览条单击某帧：放大浮层在根层级渲染（同大图画廊），这里只把请求上交 */
    onStripZoom: (com.open115.pad.ui.components.StripZoomRequest) -> Unit = { _ -> },
    /** 点音频文件：把当前目录里的音频作为一个队列交给简易音乐播放器 */
    onPlayMusic: (tracks: List<com.open115.pad.player.MusicTrack>, index: Int) -> Unit = { _, _ -> },
    onOpenGallery: (items: List<ImageMediaItem>, index: Int, sourcePath: String, originBounds: Rect?) -> Unit,
    onPreviewText: (item: FileItem) -> Unit,
    /** 多选时进批量重命名面板；入参里带上了整个目录的列表，面板可一键扩到全目录 */
    onBatchRename: (BatchRenameRequest) -> Unit,
    /** 查找重复文件：把"从当前层开始扫"的请求交给根层（面板与批量重命名同层渲染） */
    onFindDuplicates: (DupScanRequest) -> Unit = {},
    /** 批量生成视频预览图：与查重同层渲染面板，只读（不动云端） */
    onGeneratePreviews: (PreviewRequest) -> Unit = {},
    onOpenFilterRules: () -> Unit,
    /** 云下载页点任务跳过来的目标：进页即 openByCid（带产物名时滚动定位），然后回调置空 */
    pendingJump: CloudJumpTarget? = null,
    onJumpConsumed: () -> Unit = {},
) {
    val ui by vm.ui.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 跨页跳转（云下载 → 文件）：进页即打开目标目录，有产物名或 file_id 就指认并滚到对应文件/文件夹
    LaunchedEffect(pendingJump) {
        pendingJump?.let { target ->
            vm.openByCid(
                target.cid,
                target.name,
                highlight = target.locate,
                highlightFid = target.locateFid,
            )
            onJumpConsumed()
        }
    }

    var showCreate by remember { mutableStateOf(false) }
    var showCreateFile by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    // 广告垃圾文件：规则管理浮层
    var showGarbageRules by remember { mutableStateOf(false) }
    var moveMode by remember { mutableStateOf<String?>(null) }
    /** 长按选中一个视频文件后从多选栏点「投屏」：先选设备（浮层在下面），选中即投 */
    var castTarget by remember { mutableStateOf<FileItem?>(null) }
    /** 视频替换（实验室开关）：「替换」键选中的新源文件，非空时渲染 VideoReplaceDialog */
    var replaceTarget by remember { mutableStateOf<FileItem?>(null) }
    var downloadTarget by remember { mutableStateOf<FileItem?>(null) }
    // ---- 云盘上的 .torrent：读回种子 → 显示内容 → 转磁力推进云下载 ----
    var torrentInfo by remember { mutableStateOf<Torrent.TorrentInfo?>(null) }
    var torrentBytes by remember { mutableStateOf<ByteArray?>(null) }
    var torrentNote by remember { mutableStateOf<String?>(null) }
    var torrentReading by remember { mutableStateOf(false) }
    var torrentSubmitting by remember { mutableStateOf(false) }
    // ---- BT 按文件勾选（offline/torrent → add_task_bt）----
    var btParsed by remember { mutableStateOf<BtTask.Parsed?>(null) }
    var btBusy by remember { mutableStateOf(false) }
    var btError by remember { mutableStateOf<String?>(null) }
    var btSha1 by remember { mutableStateOf("") }
    var btPickCode by remember { mutableStateOf("") }
    var btSavePath by remember { mutableStateOf("") }
    var btSaveCid by remember { mutableStateOf("0") }
    var btFileName by remember { mutableStateOf("") }
    // 种子画面的第三方预览（实验室「磁力预览」开关控制；关掉就一个请求都不发）
    val shotPreviewEnabled by context.appContainer.playerPrefs.labMagnetPreviewEnabled
        .collectAsState(initial = true)
    val shotPreviewEndpoint by context.appContainer.playerPrefs.labMagnetPreviewEndpoint
        .collectAsState(initial = com.open115.pad.data.PlayerPrefs.MAGNET_PREVIEW_ENDPOINT_DEFAULT)
    // 分类整理：任务挂在应用级 FileOrganizer 上（切页不停、前台服务跟着亮），
    // 这里只负责"弹确认框、发车、攒一句结束语"
    val organizer = context.appContainer.fileOrganizer
    val organizing by organizer.progress.collectAsState()
    val organizeExclusions by organizer.exclusions.collectAsState()
    var showOrganizeConfirm by remember { mutableStateOf(false) }
    // 例外勾选弹层：确认框里（发车前）和横幅上（执行中）共用同一份条目来源 = 当前目录列表
    var showOrganizeExclusions by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(false) }
    var sideCollapsed by rememberSaveable { mutableStateOf(true) }

    // ---- 双面板模式（类 MT 管理器）：内容区换成左右两栏，跨栏一键移动/复制 ----
    // 开关记忆两层：rememberSaveable 管旋转/重建，FilesPrefs 管跨启动恢复
    var dualMode by rememberSaveable { mutableStateOf(false) }
    val appContainer = context.appContainer
    LaunchedEffect(Unit) {
        dualMode = appContainer.filesPrefs.dualPane.first()
    }
    /** 视频行下面的宽幅预览条（设置 → 界面可关）：实时跟随，关掉立即收起 */
    val showVideoStrip by appContainer.filesPrefs.videoStrip.collectAsState(initial = true)
    /** 视频替换（实验室开关）：关时多选栏没有「替换」键 */
    val videoReplaceEnabled by appContainer.filesPrefs.videoReplaceEnabled.collectAsState(initial = false)
    /** 替换时写入 nfo 的自定义标签（设置 → 实验室配置，逗号/顿号/换行分隔） */
    val videoReplaceTagsRaw by appContainer.filesPrefs.videoReplaceTags.collectAsState(initial = "")

    // 顶栏「查找重复 / 生成视频预览图」按键上的"任务在跑"红点：面板关掉之后任务照跑
    // （两个引擎都挂在 transferScope 上），红点是"那边还在干"的唯一指示。
    // 只订阅**布尔的派生流**、不 collect 整个 Progress —— 后者每列一个目录就换一次值，
    // 会让整页（含海报/列表）跟着重组。
    val dupRunning by remember {
        combine(appContainer.duplicateFinder.progress, appContainer.versionFinder.progress) { a, b ->
            a.running || b.running
        }
    }.collectAsState(initial = false)
    val previewRunning by remember { appContainer.previewBuilder.progress.map { it.running } }
        .collectAsState(initial = false)

    // ---- 网页会话（cookie）：云解压 / 导出目录树 ----
    // 独立于主登录态：没连也能用全套主功能，只有这两项会先弹扫码。
    val webCookies by appContainer.session.webSessionFlow.collectAsState(initial = null)
    var showWebSession by remember { mutableStateOf(false) }
    // 点了增强功能但还没连：扫码成功后自动续跑用户刚才那一下
    var pendingWebAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var webTask by remember { mutableStateOf<WebTaskState?>(null) }
    // 点了「隐藏」（或点了弹窗外面）：任务照跑、进度照更新，但弹窗不许再弹回来。
    // 只把 webTask 置空是不够的 —— 进度回调下一拍就又把它赋回来，
    // 于是"隐藏"完没多久弹窗自己冒出来（这正是"隐藏后又弹出来"的成因）。
    var webTaskHidden by remember { mutableStateOf(false) }
    // 收起期间顶栏下方那条细横幅的文案（null=不显示）。点它把弹窗叫回来。
    val hiddenWebTaskLabel = webTask?.takeIf { webTaskHidden }?.let { t ->
        if (t.percent >= 0) "${t.title}：${t.percent}%" else "${t.title}：进行中"
    }

    // ---- 云解压的目标目录（持久化）----
    // 设过一次就一直用它（"解压到：xxx（固定）"），没设过则每次解到当前所在目录。
    val unzipToCid by appContainer.filesPrefs.unzipToCid.collectAsState(initial = "")
    val unzipToName by appContainer.filesPrefs.unzipToName.collectAsState(initial = "")
    /** 选目录的浮层（从"解压到"那行点开；选完即存，下次直接用） */
    var unzipDirPicker by remember { mutableStateOf(false) }
    val unzipTargetDesc = unzipToName.takeIf { unzipToCid.isNotBlank() }
        ?.let { "$it（固定）" }
        ?: "当前目录"
    // 记住的解压密码：只用来"带着试一次"，失败就回来问（不回填输入框，见 ArchivePasswordDialog）
    val unzipSecret by appContainer.filesPrefs.unzipSecret.collectAsState(initial = "")
    /**
     * 正在等用户输入解压密码的压缩包。answer 是界面那头接回 transferScope 协程的通道：
     * 确认给密码、取消给 null、超时也按取消算（免得把后面的解压排一直堵着）。
     */
    var passwordAsk by remember { mutableStateOf<ArchivePasswordAsk?>(null) }

    // 右栏是第二个完整的 FilesViewModel 实例：移动/复制/操作记录/缓存全走同一套。
    // key 区分于主 vm；退出双栏不销毁（挂在导航条目上），再进来两栏还停在原目录
    val vmB: FilesViewModel = viewModel(key = "dualPaneB", initializer = {
        FilesViewModel(
            appContainer.openApi,
            appContainer.filesPrefs,
            appContainer.imageUrlResolver,
            appContainer.filterPrefs,
            appContainer.pinnedPrefs,
            appContainer.dirCache,
            appContainer.opLog,
            newMarkStore = appContainer.newMarkStore,
            invalidateMediaDir = { cid ->
                appContainer.mediaDatabase.mediaDao().invalidateScanState(cid)
            },
            // 文件页的移动/复制/删除 → 媒体库把受影响的目录重扫一遍（同主栏那份）
            onCloudEdits = { edits ->
                syncAfterCloudEdits(
                    dao = appContainer.mediaDatabase.mediaDao(),
                    scanner = appContainer.mediaScanner,
                    api = appContainer.openApi,
                    edits = edits,
                    videoPreviews = appContainer.videoPreviews,
                )
            },
            dirRemovals = appContainer.dirRemovals,
            // 删除的文件：预览图缓存跟着清（同主栏那份）
            videoPreviews = appContainer.videoPreviews,
            // 搜索历史（搜索框下方 chips）
            searchHistory = appContainer.searchHistory,
            // 广告垃圾文件：标记 + 浏览目录时自动清理
            garbageSweeper = appContainer.garbageSweeper,
            okHttp = appContainer.okHttpClient,
        )
    })
    // 右栏的 UI 状态：返回键分级处理在双栏时要拿它判断"活动栏"的层级深度/多选
    val uiB by vmB.ui.collectAsState()
    // 双栏下"最近操作的是哪一栏"：触摸过哪栏（点行/滚动都算），返回键就响应哪栏。
    // 进双栏默认左栏（用户是从主栏进来的），退出再进也回到左栏
    var dualActiveLeft by rememberSaveable { mutableStateOf(true) }
    fun toggleDualPane() {
        dualMode = !dualMode
        scope.launch { appContainer.filesPrefs.setDualPane(dualMode) }
        if (dualMode) {
            dualActiveLeft = true
        } else {
            // 退回单面板：勾选还挂着会带进普通视图的操作条，直接清掉
            vm.clearSelection()
            vmB.clearSelection()
        }
    }

    fun notify(msg: String?) {
        if (msg != null) scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    // 浏览时自动清理掉垃圾广告：删完给一句 Snackbar（主栏/右栏各自的 VM 都收）
    LaunchedEffect(vm) {
        vm.messages.collect { notify(it) }
    }
    LaunchedEffect(vmB) {
        vmB.messages.collect { notify(it) }
    }

    /** 增强功能的前置检查：没连网页会话就先扫码，连上后由对话框回调续跑 */
    fun requireWebSession(then: () -> Unit) {
        if (webCookies != null) {
            then()
        } else {
            pendingWebAction = then
            showWebSession = true
        }
    }

    /**
     * 任务收尾时既发 Snackbar，也在主界面不可见时补一条系统通知 ——
     * 云解压/目录树可能跑很久，用户中途切走时不该悄悄结束。
     */
    fun notifyDone(text: String) {
        notify(text)
        if (!context.mainUiVisible) {
            com.open115.pad.data.TaskDoneNotifier.notifyDone(context, text)
        }
    }

    /**
     * 弹密码框并等用户答复。等的是 transferScope 里那个正在跑解压的协程（密码要交给它用），
     * 界面只是输入源，靠 [ArchivePasswordAsk.answer] 这一根管子接回去。
     *
     * 上限 2 分钟：压缩包是串行解的，一次 unanswered 不能让后面所有包无限期排队。
     * 返回 null = 取消/超时，调用方把这只包算作跳过。
     */
    suspend fun askArchivePassword(fileName: String, wrong: Boolean): String? {
        val answer = CompletableDeferred<String?>()
        val ask = ArchivePasswordAsk(fileName, wrong, answer)
        passwordAsk = ask
        val entered = withTimeoutOrNull(2 * 60_000L) { answer.await() }
        // 用户答复时回调已经清过一遍；这里是超时/界面没了的情况，别把旧问句留着
        if (passwordAsk === ask) passwordAsk = null
        return entered
    }

    /**
     * 云解压选中的压缩包。
     *
     * 115 的"解压到"任务**不可并发**，所以多个包串行提交。
     *
     * 目标目录三级优先：**用户固定下来的目录**（设置页那次选的，一直复用）→ 压缩包自己的父目录
     * （搜索/筛选视图里选中的包可能不在当前目录，解到"当前目录"会让人意外）→ 当前目录。
     *
     * 跑在 [AppContainer.transferScope]：点「隐藏」或临时切页都不该把轮询掐掉
     * （云端任务照跑，但本机不轮询就永远收不到"完成"）。
     */
    fun startUnzip(vmX: FilesViewModel, items: List<FileItem>) {
        val archives = items.filter { !it.isDir && isArchiveName(it.fn) && !it.pc.isNullOrBlank() }
        if (archives.isEmpty()) {
            notify("选中的文件里没有可解压的压缩包")
            return
        }
        requireWebSession {
            appContainer.transferScope.launch {
                // 新一次任务：把上一次的「隐藏」状态清掉，否则第二次解压连弹窗都不出来了
                webTaskHidden = false
                val pinnedCid = unzipToCid.takeIf { it.isNotBlank() }
                val pinnedName = unzipToName.takeIf { pinnedCid != null }
                var ok = 0
                var failed = 0
                var lastError: String? = null
                for (a in archives) {
                    webTask = WebTaskState("云解压", "准备「${a.fn}」…", -1)
                    try {
                        val toPid = pinnedCid
                            ?: a.pid?.takeIf { it.isNotBlank() }
                            ?: vmX.currentCid()
                        // 加密包：读不到内容清单时弹密码框，拿到密码再重试同一只包。
                        // 先用「记住的密码」试一次（有的话），省掉一次往返与一次弹框。
                        var secret = unzipSecret
                        var skipped: String? = null
                        while (true) {
                            try {
                                appContainer.webTools.unzip(a, toPid, secret) { p, msg ->
                                    webTask = WebTaskState("云解压", "${a.fn}：$msg", p)
                                }
                                ok++
                                break
                            } catch (e: WebTools.ArchivePasswordNeeded) {
                                val entered = askArchivePassword(a.fn, e.wrong)
                                if (entered == null) {
                                    skipped = "「${a.fn}」需要密码，已跳过"
                                    break
                                }
                                secret = entered
                            }
                        }
                        if (skipped != null) {
                            failed++
                            lastError = skipped
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                        lastError = e.message
                    }
                }
                webTask = null
                vmX.refresh()
                // 目标目录写进结果里：固定目标可能跟当前目录差很远，不报出来用户会找不到东西
                val destNote = pinnedName?.let { "（到「$it」）" }.orEmpty()
                notifyDone(
                    when {
                        failed == 0 -> "已解压 $ok 个压缩包$destNote"
                        ok == 0 -> "解压失败：${lastError ?: "未知错误"}"
                        else -> "解压完成 $ok 个、失败 $failed 个：${lastError ?: ""}"
                    },
                )
            }
        }
    }

    /** 导出当前目录树：服务端生成 txt → 本机下载 → 落到系统「下载/115OpenPad」 */
    fun startExportTree(vmX: FilesViewModel) {
        val cid = vmX.currentCid()
        val name = vmX.ui.value.stack.last().name
        requireWebSession {
            appContainer.transferScope.launch {
                // 同上：新任务重新显形
                webTaskHidden = false
                webTask = WebTaskState("导出目录树", "提交「$name」…", -1)
                try {
                    val saved = appContainer.webTools.exportTree(cid) { p, msg ->
                        webTask = WebTaskState("导出目录树", "$name：$msg", p)
                    }
                    notifyDone("目录树已保存到「${saved.location}」")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    notifyDone("导出失败：${e.message}")
                } finally {
                    webTask = null
                }
            }
        }
    }

    /**
     * 文件页发起刮削（TMDB）：选中的**目录**（或目录里的一个**视频文件**）交给刮削引擎。
     *
     * 与媒体库那条路的差别：这里没有 DB 行 —— "目录里哪个是正片、有没有 nfo"要**现列一次目录**
     * （见 [MetadataScraper.planFromDirectory]），拿到 [ScrapePlan] 才弹对话框。
     * 目录路径按媒体库的写法拼（去掉栈首那层"全部文件"），库里认得出这个目录就会顺带排重扫。
     */
    var scrapePlan by remember { mutableStateOf<ScrapePlan?>(null) }
    // 选中的目录里混了多部片时的"要刮哪一部"选择器（不再默默拿最大的那个）
    var scrapePick by remember { mutableStateOf<ScrapePick?>(null) }
    // 多选刮削：先弹"改名方式"设置，确认后才开跑
    var scrapeManyItems by remember { mutableStateOf<List<FileItem>?>(null) }
    // 复核面板是否在前台（收起≠取消：任务没跑完就在后台继续）
    var scrapePanelShown by remember { mutableStateOf(false) }
    val aiCustomTemplates by appContainer.mediaPrefs.aiCustomTemplates.collectAsState(initial = emptyList())
    val aiScrapeTplId by appContainer.mediaPrefs.aiScrapeTemplate.collectAsState(
        initial = com.open115.pad.data.media.scrape.AiPromptTemplates.SCRAPE_QUERY,
    )
    val savedRenameMode by appContainer.mediaPrefs.scrapeRenameMode.collectAsState(initial = "ON")
    val selectedSourceId by appContainer.mediaPrefs.selectedSourceId.collectAsState(initial = "tmdb")
    val jsSourcesForPicker by appContainer.mediaPrefs.jsSources.collectAsState(initial = emptyList())
    val scrapeSources = remember(selectedSourceId, jsSourcesForPicker) {
        appContainer.scrapeSourceRegistry.sources().map { it.displayName to it.id }
    }

    fun buildScrapePlan(dirCid: String, dirPath: String, dirName: String, hint: String?) {
        scope.launch {
            runCatching { appContainer.metadataScraper.planFromDirectory(dirCid, dirPath, dirName, hint) }
                .onSuccess { scrapePlan = it }
                .onFailure { notify("刮削准备失败：${it.message}") }
        }
    }

    fun startScrape(item: FileItem) {
        val parentPath = ui.stack.drop(1).joinToString("/") { it.name }
        val dirCid = if (item.isDir) item.fid.orEmpty() else vm.currentCid()
        val dirPath = if (item.isDir) {
            listOf(parentPath, item.fn).filter { it.isNotBlank() }.joinToString("/")
        } else {
            parentPath
        }
        val dirName = if (item.isDir) item.fn else ui.stack.last().name
        // 选的是具体视频：直接按它刮（若和别的片混目录，写回时会自动归位到独立文件夹）
        if (!item.isDir) {
            buildScrapePlan(dirCid, dirPath, dirName, item.fn)
            return
        }
        // 选的是目录：先数里面几部片，多于一个让用户挑
        scope.launch {
            val groups = runCatching { appContainer.metadataScraper.directoryGroups(dirCid) }
                .getOrDefault(emptyList())
            if (groups.size > 1) scrapePick = ScrapePick(dirCid, dirPath, dirName, groups)
            else buildScrapePlan(dirCid, dirPath, dirName, null)
        }
    }

    /**
     * 多选一次刮多部：先弹「改名方式」设置（记住上次），确认后才备 plan、开批量会话。
     * 会话跑在应用级 scope，可关面板后台继续。
     */
    fun startScrapeMany(items: List<FileItem>) {
        if (items.isEmpty()) return
        if (appContainer.metadataScraper.session.value != null) {
            // 已有会话（可能在后台跑）→ 直接把它重新拉回前台
            scrapePanelShown = true
            return
        }
        scrapeManyItems = items
    }

    /**
     * 前置「规范化清单」确认后真正开跑：逐条备 plan，把标题**覆盖成用户定的规范名**
     * （规范名 = 搜索词 = 最终文件名），[renameOn] 时写回顺手按规范名重命名。
     */
    fun launchScrapeMany(items: List<FileItem>, cleanNames: List<String>, renameOn: Boolean, supplement: Boolean) {
        val parentPath = ui.stack.drop(1).joinToString("/") { it.name }
        val curName = ui.stack.last().name
        scope.launch {
            val batchItems = mutableListOf<com.open115.pad.data.media.scrape.MetadataScraper.BatchItem>()
            var skipped = 0
            items.forEachIndexed { i, it ->
                val cid = if (it.isDir) it.fid.orEmpty() else vm.currentCid()
                val path = if (it.isDir) listOf(parentPath, it.fn).filter { s -> s.isNotBlank() }.joinToString("/") else parentPath
                val name = if (it.isDir) it.fn else curName
                val hint = if (it.isDir) null else it.fn
                val clean = cleanNames.getOrNull(i)?.trim().orEmpty()
                runCatching { appContainer.metadataScraper.planFromDirectory(cid, path, name, hint) }
                    .onSuccess { p ->
                        // mediaKey 必须每条唯一（同目录多选会撞复核面板的 LazyColumn key）
                        batchItems.add(
                            com.open115.pad.data.media.scrape.MetadataScraper.BatchItem(
                                mediaKey = "${p.key}#${batchItems.size}",
                                title = clean.ifBlank { p.title },  // 规范名当搜索词
                                year = p.year, videoName = p.videoName, dirCid = p.dirCid, dirPath = p.dirPath,
                                isEpisodeLike = p.isEpisodeLike, kind = p.kind,
                            )
                        )
                    }
                    .onFailure { skipped++ }
            }
            if (batchItems.isEmpty()) { notify("这些条目都没能识别出可刮的影片"); return@launch }
            appContainer.metadataScraper.startBatchFromItems(
                batchItems, curName.ifBlank { "所选条目" }, withStills = false,
                renameToClean = renameOn, supplement = supplement,
            )
            scrapePanelShown = true
            if (skipped > 0) notify("已跳过 $skipped 个无法识别的条目")
        }
    }

    // 拖动多选 → 快捷目录：host 由文件行（手势源）与侧栏条目（落点）共享
    val quickDirDrag = remember { QuickDirDragHost() }
    fun onQuickDirDrop(cid: String, name: String) {
        // 目标就是当前目录：接口会"成功"但其实什么都没动，直接拦下
        if (cid == vm.currentCid()) {
            notify("文件已经在这个目录里了")
            return
        }
        scope.launch { notify(vm.moveSelected(cid, name)) }
    }

    // 重命名任务结束后刷新列表。
    // 刷新**不能**放在面板里：任务归持久化队列管，关面板、切页、杀进程都不停，
    // 用户很可能早就走开了。这里靠"最新的结束时间戳"变化触发，并且只在该任务
    // 正好属于当前目录时才刷 —— 别的目录改了不必白刷一遍。
    val renameTasks by context.appContainer.renameQueue.tasks.collectAsState()
    val lastRenameFinish = renameTasks.maxOfOrNull { it.finishedAt ?: 0L } ?: 0L
    LaunchedEffect(lastRenameFinish) {
        if (lastRenameFinish > 0L &&
            renameTasks.any { it.finishedAt == lastRenameFinish && it.cid == vm.currentCid() }
        ) {
            vm.refresh()
        }
    }

    // 查重删完之后刷新列表：文件被移进回收站了，列表里那几条不该还在。
    // 判据跟重命名那套一样 —— "最新的删除时刻 + 动没动过当前目录"，在别的目录删就不用白刷。
    val dedupe = context.appContainer.duplicateFinder
    val dedupeProgress by dedupe.progress.collectAsState()
    LaunchedEffect(dedupeProgress.lastDeletedAt) {
        if (dedupeProgress.lastDeletedAt > 0L && vm.currentCid() in dedupeProgress.lastDeletedCids) {
            vm.refresh()
        }
    }

    // 从搜索结果点进目录后再返回时，搜索状态是 VM 端回来的（searching 重新为 true）——
    // 这里把搜索栏一并展开，用户看到的就是刚才那份结果（关键词也还在）
    LaunchedEffect(ui.searching) {
        if (ui.searching) searchMode = true
    }

    // 分类整理结束后刷新列表（目录内容变了）。
    // **完成提示不在文件页发** —— AppRoot 统一管三类任务（扫描/重命名/整理）的收尾提示与通知，
    // 那边发一次就够，这里再发会双份。finishedAt 仍是唯一判据：0 = 没有过结果；换新值 = 有一条没处理过。
    // lastOrganizeFinishedAt 挡住"离开文件页再回来"时的重放（rememberSaveable 存档跨重组有效）。
    var lastOrganizeFinishedAt by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(organizing.finishedAt) {
        val fin = organizing.finishedAt
        if (fin == 0L || fin == lastOrganizeFinishedAt) return@LaunchedEffect
        lastOrganizeFinishedAt = fin
        if (organizing.rootCid == vm.currentCid()) vm.refresh()
    }

    // ---- 返回键分级处理（后注册的优先级更高）----
    // 双栏时作用于"最近操作的那一栏"（dualActiveLeft，由各栏的触摸观察回报），单栏就是主栏
    val backVm = if (dualMode && !dualActiveLeft) vmB else vm
    val backUi = if (dualMode && !dualActiveLeft) uiB else ui
    // ① 浏览子目录时：返回上一级；根目录"返无可返"时不拦截，交给系统退出应用
    androidx.activity.compose.BackHandler(enabled = backUi.stack.size > 1) { backVm.popDir() }
    // ② 多选模式下：先退出多选
    androidx.activity.compose.BackHandler(enabled = backUi.selectMode) { backVm.clearSelection() }
    // ③ 搜索栏展开时：先收起搜索（搜索栏只在单面板出现，不随双栏切栏）
    androidx.activity.compose.BackHandler(enabled = searchMode) {
        searchMode = false
        vm.exitSearch()
    }

    // ---- 断点续传：进程重启后恢复中断的大文件上传（每次进程只认领一次）----
    // 记录里落库了 SAF uri + pick_code + oss_upload_id，重启后按 ListParts 跳过
    // 已传分片继续；原文件不可访问（权限失效/被删）则把记录标记为失败。
    // 用户主动暂停的记录（paused=true）不会被 claim，保持暂停等手动继续。
    LaunchedEffect(Unit) {
        val log = context.appContainer.transferLog
        val pending = log.claimPendingUploads()
        if (pending.isEmpty()) return@LaunchedEffect
        notify("发现 ${pending.size} 个未完成上传，恢复中…")
        for (rec in pending) context.appContainer.transferScope.launch {
            runCatching { resumeUploadRecord(context, log, vm.api, rec) }
                .onSuccess { r ->
                    notify("续传完成：" + rec.name + if (r.reused) "（秒传）" else "")
                    vm.refresh()
                }
                .onFailure { e ->
                    if (e !is kotlinx.coroutines.CancellationException) {
                        notify("续传失败：" + rec.name + "（${e.message}）")
                    }
                }
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // 挂应用级 transferScope：切页/换目录不中断上传；暂停与取消由传输中心显式操作
        if (uri != null) context.appContainer.transferScope.launch {
            notify("开始上传…")
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    // 持久化读权限：分片上传中断后重启进程仍能按 uri 打开原文件续传
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    // SAF 不同来源的 uri 形态不同（数字 id / path），文件名以 DISPLAY_NAME 查询为准
                    var name = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "upload.bin"
                    runCatching {
                        context.contentResolver.query(
                            uri,
                            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                            null, null, null,
                        )?.let { c ->
                            if (c.moveToFirst()) {
                                val n = c.getString(0)
                                if (!n.isNullOrBlank()) name = n
                            }
                            c.close()
                        }
                    }
                    val targetCid = vm.currentTargetCid()
                    // 传输中心要能回答"传到哪个目录了"，这里给面包屑全路径最直观
                    val targetPath = ui.stack.joinToString(" / ") { it.name }
                    val smallLimit = Uploader.SMALL_UPLOAD_LIMIT // 超过 32MB 走分片上传（流式不占内存）
                    val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                        ?: error("无法读取所选文件")
                    pfd.use {
                        val size = it.statSize
                        if (size <= smallLimit) {
                            // 小文件：整文件读内存直传（原链路不动）
                            val bytes = context.contentResolver.openInputStream(uri)?.use { s -> s.readBytes() }
                                ?: error("无法读取所选文件")
                            Uploader.uploadSmallLogged(
                                log = context.appContainer.transferLog,
                                api = vm.api,
                                fileName = name,
                                bytes = bytes,
                                targetCid = targetCid,
                                targetName = targetPath,
                                // 落库 uri：暂停后点「继续」/进程重启时要按它重新读文件
                                uri = uri.toString(),
                            )
                        } else {
                            // 大文件：流式分片上传（SHA1 流式算，不占内存，无大小上限）；
                            // uri 落库供进程重启后续传
                            Uploader.uploadLargeLogged(
                                log = context.appContainer.transferLog,
                                api = vm.api,
                                fileName = name,
                                pfd = it,
                                size = size,
                                targetCid = targetCid,
                                targetName = targetPath,
                                uri = uri.toString(),
                            )
                        }
                    }
                }
            }
            result.onSuccess {
                notify("上传成功：" + it.fileName + if (it.reused) "（秒传）" else "")
                context.appContainer.opLog.log(
                    OpType.UPLOAD,
                    it.fileName,
                    "上传到「" + ui.stack.joinToString(" / ") { s -> s.name } + "」" + if (it.reused) "（秒传）" else "",
                    vm.currentTargetCid(),
                    ui.stack.last().name,
                )
                vm.refresh()
            }.onFailure {
                // 暂停/取消走 CancellationException，不算失败
                if (it !is kotlinx.coroutines.CancellationException) notify("上传失败：${it.message}")
            }
        }
    }

    // ---- 文件夹上传（SAF 目录树）：递归建远端目录 + 逐文件走现有上传链路 ----
    // 每个文件是一条独立传输记录（并发排队/断点续传/暂停取消全部复用）；
    // 整个文件夹任务挂在应用级 transferScope，切页不中断。
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) context.appContainer.transferScope.launch {
            notify("文件夹上传已开始，可在传输中心查看进度")
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    // 持久化目录树读权限：子文档 uri 重启后仍可打开（断点续传依赖）
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    uploadFolder(
                        context = context,
                        log = context.appContainer.transferLog,
                        api = vm.api,
                        treeUri = uri,
                        targetCid = vm.currentTargetCid(),
                        targetPath = ui.stack.joinToString(" / ") { s -> s.name },
                    )
                }
            }
            result.onSuccess { s ->
                if (s.failed == 0 && s.dirsFailed == 0) {
                    notify("文件夹上传完成：${s.succeeded} 个文件" + if (s.reused > 0) "（含秒传 ${s.reused}）" else "")
                } else {
                    notify("文件夹上传完成：成功 ${s.succeeded}，失败 ${s.failed}" +
                        (if (s.dirsFailed > 0) "（含 ${s.dirsFailed} 个目录建失败）" else ""))
                }
                context.appContainer.opLog.log(
                    OpType.UPLOAD,
                    "文件夹（${s.succeeded}/${s.files} 个文件）",
                    "上传到「" + ui.stack.joinToString(" / ") { st -> st.name } + "」",
                    vm.currentTargetCid(),
                    ui.stack.last().name,
                )
                vm.refresh()
            }.onFailure {
                // 用户取消/应用退出走 CancellationException，不算失败
                if (it !is kotlinx.coroutines.CancellationException) notify("文件夹上传失败：${it.message}")
            }
        }
    }

    /**
     * 激活一个条目（点文件行/网格卡的本体）。双栏模式两栏各挂一个 [FilesViewModel]，
     * 右栏的条目也要能播放/看图/读文本，所以参数化成 [activateIn]；单面板等价于
     * activateIn(vm, …)。操作记录记的是"该条目所在的那一栏"的目录（vmX 的当前目录）。
     *
     * [startMs] 非零 = 从指定位置起播（预览条双击某帧/放大浮层「从此处播放」），
     * 播放器会跳过续播逻辑直接落到这个位置；0 = 照旧（有观看记录就续播）。
     */
    fun activateIn(vmX: FilesViewModel, item: FileItem, startMs: Long = 0L) {
        val uiX = vmX.ui.value
        if (uiX.selectMode) {
            vmX.toggleSelect(item.fid)
            return
        }
        // 打开文件 = 已处理：红点消失（进文件夹走 openDir 里那一次消点）
        if (!item.isDir) vmX.clearNewMark(item.fn)
        if (item.isDir) {
            // 从搜索结果进入子目录时同步收起搜索栏（搜索状态已在 openDir 里退出）
            if (uiX.searching) searchMode = false
            vmX.openDir(item)
        } else if (item.isv == 1) {
            // 播放列表 = 当前视图里可播放的视频，保持用户看到的顺序（已应用排序与筛选），
            // 以 pick_code 作为身份标识（播放器就是按 pick_code 取流的）。
            // 注意：列表是分页加载的，这里只覆盖已加载部分——切集不会越界，仅范围有限。
            val entries = uiX.items
                .filter { !it.isDir && it.isv == 1 }
                .mapNotNull { f -> f.pc?.let { pc -> PlaylistEntry(pc, f.fn, f.fid) } }
            val index = entries.indexOfFirst { it.pc == item.pc }.coerceAtLeast(0)
            // 记录点在文件页而非 AppRoot：只有这里拿得到"当时所在的目录"，点击记录才能跳回来
            scope.launch {
                context.appContainer.opLog.log(
                    OpType.VIDEO_PLAY,
                    item.fn,
                    if (entries.size > 1) "连播 ${entries.size} 项" else null,
                    vmX.currentTargetCid(),
                    uiX.stack.last().name,
                )
            }
            // cid/path 除了写操作记录，还要带给播放器：播放器内切集时补的记录
            // 用同一对值，文件页「最近浏览」的时间才会跟着切集走
            onPlayVideo(item, entries, index, vmX.currentTargetCid(), uiX.stack.last().name, startMs)
        } else if (isAudioItem(item)) {
            // 音频：当前视图里的音频按列表顺序组成队列，交给简易音乐播放器。
            // 没有 pick_code 的文件退回下载对话框（拿不到直链就播不了）
            val tracks = uiX.items
                .filter { isAudioItem(it) }
                .mapNotNull { f -> f.pc?.let { pc -> com.open115.pad.player.MusicTrack(name = f.fn, pickCode = pc) } }
            val idx = tracks.indexOfFirst { it.pickCode == item.pc }.coerceAtLeast(0)
            if (tracks.isEmpty()) downloadTarget = item else onPlayMusic(tracks, idx)
        } else if (isImageItem(item)) {
            // 传"图片序列 + 索引"给大图画廊，才能左右翻页；同时带上归一化后的元数据
            // 把"图片序列 + 索引"上抛，画廊在应用根层级渲染（才能盖住侧栏）
            val gallery = uiX.items.filter { isImageItem(it) }.map { it.toImageMediaItem() }
            val media = item.toImageMediaItem()
            val idx = gallery.indexOfFirst { it.pickCode == media.pickCode }
            scope.launch {
                context.appContainer.opLog.log(
                    OpType.IMAGE_VIEW,
                    item.fn,
                    if (gallery.size > 1) "共 ${gallery.size} 张" else null,
                    vmX.currentTargetCid(),
                    uiX.stack.last().name,
                )
            }
            // 第三个参数 = 当前目录路径（面包屑写法）：画廊详情面板的"所在目录"用它；
            // 第四个 = 被点瓦片在窗口里的矩形（Items.kt 的 Thumb 按 pick_code 登记的），
            // 画廊飞行进出场"从这一格飞出来"用——没有就退化成普通淡入
            val originBounds = item.pc?.let { GalleryOriginBounds.get(it) }
            onOpenGallery(
                gallery,
                if (idx >= 0) idx else 0,
                uiX.stack.joinToString(" / ") { it.name },
                originBounds,
            )
        } else if (isTextFile(item.fn)) {
            // 文本类（txt/py/md/js…）：直接进预览，内容与分页在应用根层级渲染
            scope.launch {
                context.appContainer.opLog.log(
                    OpType.TEXT_PREVIEW,
                    item.fn,
                    cid = vmX.currentTargetCid(),
                    path = uiX.stack.last().name,
                )
            }
            onPreviewText(item)
        } else {
            downloadTarget = item
        }
    }

    fun onItemActivate(item: FileItem) {
        activateIn(vm, item)
    }

    Row(Modifier.fillMaxSize()) {
        if (expanded) {
            AnimatedVisibility(
                visible = !sideCollapsed,
                enter = expandHorizontally(),
                exit = shrinkHorizontally(),
            ) {
                Column(Modifier.width(SidePaneWidth).fillMaxSize()) {
                    UserInfoCard(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp))
                    FilesSidePane(vm, ui, Modifier.weight(1f), quickDirDrag)
                }
            }
            SidePaneHandle(
                collapsed = sideCollapsed,
                onToggle = { sideCollapsed = !sideCollapsed },
            )
            if (dualMode) {
                DualPaneContent(
                    vmA = vm,
                    vmB = vmB,
                    modifier = Modifier.weight(1f),
                    onExit = { toggleDualPane() },
                    notify = ::notify,
                    onActivate = { v, item -> activateIn(v, item) },
                    onPaneOperate = { dualActiveLeft = it },
                    onUnzip = { fromLeft, items -> startUnzip(if (fromLeft) vm else vmB, items) },
                    onExportTree = { fromLeft -> startExportTree(if (fromLeft) vm else vmB) },
                    // 双栏下同样要给"任务还在跑"的入口（弹窗收起来之后）
                    hiddenWebTask = hiddenWebTaskLabel,
                    onShowWebTask = { webTaskHidden = false },
                )
            } else FilesBrowserPane(
                vm = vm,
                ui = ui,
                modifier = Modifier.weight(1f),
                searchMode = searchMode,
                onSearchToggle = {
                    searchMode = !searchMode
                    if (!searchMode) vm.exitSearch()
                },
                onActivate = ::onItemActivate,
                onActivateAt = { item, ms -> activateIn(vm, item, ms) },
                onStripZoom = onStripZoom,
                onMove = { moveMode = "move" },
                onCopy = { moveMode = "copy" },
                onDelete = { showDeleteConfirm = true },
                onOpenGarbageRules = { showGarbageRules = true },
                onRename = { renameTarget = it },
                onBatchRename = {
                    val targets = vm.selectedInDisplayOrder()
                    if (targets.size >= 2) {
                        onBatchRename(
                            BatchRenameRequest(
                                items = targets,
                                // 整个目录的显示列表：面板里「全选本目录」要用
                                allFiles = ui.display,
                                cid = vm.currentCid(),
                                dirName = ui.stack.last().name,
                            ),
                        )
                    }
                },
                onSelectAll = { vm.toggleSelectAll() },
                // 直接在点击时启动：星标没有"目标要先记下来"的理由，走状态中转反而会自取消
                onStar = { scope.launch { notify(vm.toggleStarItem(it)) } },
                onScrape = { startScrape(it) },
                onScrapeMany = { startScrapeMany(it) },
                onCast = { castTarget = it },
                onReplace = { replaceTarget = it },
                videoReplaceEnabled = videoReplaceEnabled,
                onPin = { scope.launch { notify(vm.togglePins(it)) } },
                onDownload = {
                    val files = ui.items.filter { it.fid in ui.selection && !it.isDir }
                    scope.launch {
                        var queued = 0
                        for (f in files) {
                            val pc = f.pc
                            if (pc.isNullOrBlank()) continue
                            vm.getDownloadUrl(pc).onSuccess { url ->
                                runCatching { Downloader.enqueue(context, url, f.fn) }
                                queued++
                            }
                        }
                        notify(if (queued > 0) "已加入 $queued 个下载任务" else "所选文件均无法下载")
                    }
                },
                onUnzip = { startUnzip(vm, it) },
                onExportTree = { startExportTree(vm) },
                // 云任务被收起后顶栏下方的细横幅 + 点它重新显示弹窗
                hiddenWebTask = hiddenWebTaskLabel,
                onShowWebTask = { webTaskHidden = false },
                onUpload = { uploadPicker.launch(arrayOf("*/*")) },
                onUploadFolder = { folderPicker.launch(null) },
                onOpenFilterRules = onOpenFilterRules,
                onCreateFolder = { showCreate = true },
                onCreateFile = { showCreateFile = true },
                onOrganize = {
                    // 已有整理在跑就不重复发车：横幅就挂在顶栏下面，不会有"点了没反应"的困惑
                    if (organizing.running) notify("已有分类整理任务在进行")
                    else showOrganizeConfirm = true
                },
                organizing = organizing,
                onOrganizeExclusions = { showOrganizeExclusions = true },
                onStopOrganize = { organizer.stop() },
                // 查重从"当前这一层"开始扫；面板在根层渲染（与批量重命名同层）
                onFindDuplicates = {
                    onFindDuplicates(DupScanRequest(vm.currentCid(), ui.stack.last().name))
                },
                onGeneratePreviews = {
                    onGeneratePreviews(PreviewRequest(vm.currentCid(), ui.stack.last().name))
                },
                dupBusy = dupRunning,
                previewBusy = previewRunning,
                showVideoStrip = showVideoStrip,
                quickDirDrag = quickDirDrag,
                onQuickDirDrop = ::onQuickDirDrop,
                dualPaneOn = dualMode,
                onToggleDualPane = { toggleDualPane() },
            )
        } else if (dualMode) {
            DualPaneContent(
                vmA = vm,
                vmB = vmB,
                modifier = Modifier.fillMaxSize(),
                onExit = { toggleDualPane() },
                notify = ::notify,
                onActivate = { v, item -> activateIn(v, item) },
                onPaneOperate = { dualActiveLeft = it },
            )
        } else {
            FilesBrowserPane(
                vm = vm,
                ui = ui,
                modifier = Modifier.fillMaxSize(),
                searchMode = searchMode,
                onSearchToggle = {
                    searchMode = !searchMode
                    if (!searchMode) vm.exitSearch()
                },
                onActivate = ::onItemActivate,
                onActivateAt = { item, ms -> activateIn(vm, item, ms) },
                onStripZoom = onStripZoom,
                onMove = { moveMode = "move" },
                onCopy = { moveMode = "copy" },
                onDelete = { showDeleteConfirm = true },
                onOpenGarbageRules = { showGarbageRules = true },
                onRename = { renameTarget = it },
                onBatchRename = {
                    val targets = vm.selectedInDisplayOrder()
                    if (targets.size >= 2) {
                        onBatchRename(
                            BatchRenameRequest(
                                items = targets,
                                // 整个目录的显示列表：面板里「全选本目录」要用
                                allFiles = ui.display,
                                cid = vm.currentCid(),
                                dirName = ui.stack.last().name,
                            ),
                        )
                    }
                },
                onSelectAll = { vm.toggleSelectAll() },
                // 直接在点击时启动：星标没有"目标要先记下来"的理由，走状态中转反而会自取消
                onStar = { scope.launch { notify(vm.toggleStarItem(it)) } },
                onScrape = { startScrape(it) },
                onScrapeMany = { startScrapeMany(it) },
                onCast = { castTarget = it },
                onReplace = { replaceTarget = it },
                videoReplaceEnabled = videoReplaceEnabled,
                onPin = { scope.launch { notify(vm.togglePins(it)) } },
                onDownload = {
                    val files = ui.items.filter { it.fid in ui.selection && !it.isDir }
                    scope.launch {
                        var queued = 0
                        for (f in files) {
                            val pc = f.pc
                            if (pc.isNullOrBlank()) continue
                            vm.getDownloadUrl(pc).onSuccess { url ->
                                runCatching { Downloader.enqueue(context, url, f.fn) }
                                queued++
                            }
                        }
                        notify(if (queued > 0) "已加入 $queued 个下载任务" else "所选文件均无法下载")
                    }
                },
                onUnzip = { startUnzip(vm, it) },
                onExportTree = { startExportTree(vm) },
                // 云任务被收起后顶栏下方的细横幅 + 点它重新显示弹窗
                hiddenWebTask = hiddenWebTaskLabel,
                onShowWebTask = { webTaskHidden = false },
                onUpload = { uploadPicker.launch(arrayOf("*/*")) },
                onUploadFolder = { folderPicker.launch(null) },
                onOpenFilterRules = onOpenFilterRules,
                onCreateFolder = { showCreate = true },
                onCreateFile = { showCreateFile = true },
                onOrganize = {
                    // 已有整理在跑就不重复发车：横幅就挂在顶栏下面，不会有"点了没反应"的困惑
                    if (organizing.running) notify("已有分类整理任务在进行")
                    else showOrganizeConfirm = true
                },
                organizing = organizing,
                onOrganizeExclusions = { showOrganizeExclusions = true },
                onStopOrganize = { organizer.stop() },
                onFindDuplicates = {
                    onFindDuplicates(DupScanRequest(vm.currentCid(), ui.stack.last().name))
                },
                onGeneratePreviews = {
                    onGeneratePreviews(PreviewRequest(vm.currentCid(), ui.stack.last().name))
                },
                dupBusy = dupRunning,
                previewBusy = previewRunning,
                showVideoStrip = showVideoStrip,
                quickDirDrag = quickDirDrag,
                onQuickDirDrop = ::onQuickDirDrop,
                dualPaneOn = dualMode,
                onToggleDualPane = { toggleDualPane() },
            )
        }
    }

    // 拖动幻影：拾起→跟随→离场的动画编排都收在 QuickDirDragGhost 里，
    // 这里只在"拖动中或离场动画未播完"时把它挂上来
    if (quickDirDrag.active || quickDirDrag.exit != null) {
        QuickDirDragGhost(quickDirDrag)
    }

    // ---------- 对话框 ----------

    if (showCreate) {
        TextEntryDialog("新建文件夹", "文件夹名称", onConfirm = {
            showCreate = false
            scope.launch { notify(vm.addFolder(it)) }
        }, onDismiss = { showCreate = false })
    }
    if (showCreateFile) {
        TextFileEditorDialog(
            title = "新建文本文件",
            initialName = "新建文本文档.txt",
            initialContent = "",
            onDismiss = { showCreateFile = false },
            onSave = { name, content ->
                showCreateFile = false
                scope.launch { notify(vm.createTextFile(name, content)) }
            },
        )
    }
    // ---- 网页会话：扫码/断开 + 增强任务的进度 ----
    if (showWebSession) {
        WebSessionDialog(
            container = appContainer,
            onDismiss = {
                showWebSession = false
                pendingWebAction = null
            },
            onConnected = {
                val action = pendingWebAction
                pendingWebAction = null
                action?.invoke()
            },
        )
    }
    // 弹窗可见性＝有任务 && 没被隐藏。隐藏只影响这一个面板：
    // 任务在 transferScope 里继续跑，进度照写 webTask，完成后照样发 Snackbar/通知。
    val webTaskShown = webTask?.takeIf { !webTaskHidden }
    webTaskShown?.let { task ->
        FadeAlertDialog(
            // 点外面/返回键也当"隐藏"：这个弹窗没有"取消任务"的能力，
            // 关掉它不该把正在跑的任务也丢掉（更不该下一拍又冒出来）
            onDismissRequest = { webTaskHidden = true },
            title = { Text(task.title) },
            text = {
                Column {
                    Text(task.status, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    if (task.percent >= 0) {
                        LinearProgressIndicator(
                            progress = { (task.percent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "任务在 115 服务端执行；点「隐藏」不会中断，完成后会弹提示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { webTaskHidden = true }) { Text("隐藏") } },
        )
    }
    if (showOrganizeConfirm) {
        OrganizeConfirmDialog(
            dirName = ui.stack.last().name,
            exclusionCount = organizeExclusions.size,
            onPickExclusions = { showOrganizeExclusions = true },
            onConfirm = {
                showOrganizeConfirm = false
                organizer.start(vm.currentCid(), ui.stack.joinToString(" / ") { it.name })
                notify("分类整理已开始")
            },
            onDismiss = { showOrganizeConfirm = false },
        )
    }
    if (showOrganizeExclusions) {
        OrganizeExclusionDialog(
            items = ui.items,
            selected = organizeExclusions,
            onConfirm = { picked ->
                showOrganizeExclusions = false
                organizer.setExclusions(picked)
            },
            onDismiss = { showOrganizeExclusions = false },
        )
    }
    renameTarget?.let { target ->
        // 115 重命名接口不支持改后缀：输入框只编辑主体名，后缀作为固定尾巴展示并在提交时拼回
        val (base, ext) = if (target.isDir) target.fn to "" else splitExt(target.fn)
        TextEntryDialog(
            title = "重命名",
            label = "新名称",
            initial = base,
            suffix = ext,
            onConfirm = { input ->
                val newName = withFixedExt(input, ext)
                renameTarget = null
                scope.launch { notify(vm.rename(target, newName)) }
            },
            onDismiss = { renameTarget = null },
        )
    }
    // 批量刮削复核面板：文件页多选发起的会话也走它（全屏覆盖）。
    // 返回/X 只是收起面板——任务没跑完就留它在后台继续（红点跟进度、跑完弹提示）；跑完才清会话。
    val scrapeSession by appContainer.metadataScraper.session.collectAsState()
    if (scrapeSession != null && scrapePanelShown) {
        val closePanel: () -> Unit = {
            if (scrapeSession?.finished == true) appContainer.metadataScraper.closeSession()
            scrapePanelShown = false
        }
        FadeDialog(
            onDismissRequest = closePanel,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                ScrapeBatchPanel(scraper = appContainer.metadataScraper, onClose = closePanel)
            }
        }
    }
    scrapePlan?.let { plan ->
        MediaScrapeDialog(
            plan = plan,
            scraper = appContainer.metadataScraper,
            aiClient = appContainer.aiQueryClient,
            mediaPrefs = appContainer.mediaPrefs,
            registry = appContainer.scrapeSourceRegistry,
            // 实验室「视频替换」的预制标签 + 全库常用标签：手动编辑的类型字段一键点选
            presetTags = videoReplaceTagsRaw.split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() },
            libraryTagProvider = { appContainer.mediaDatabase.mediaDao().tagCloudCounts().map { it.name } },
            onDismiss = { scrapePlan = null },
            onWritten = { _ ->
                scrapePlan = null
                // 云端刚多了 nfo/海报：作废这个目录的缓存并重拉，否则列表里看不到新文件
                appContainer.dirCache.invalidateDir(plan.dirCid)
                vm.refresh()
                notify("已写入云端")
            },
        )
    }
    scrapePick?.let { pick ->
        FadeAlertDialog(
            onDismissRequest = { scrapePick = null },
            title = { Text("这个目录里有多部片") },
            text = {
                Column {
                    Text(
                        "「${pick.dirName}」里有 ${pick.groups.size} 部片，选一部来刮（刮完会自动给它建独立文件夹）：",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    pick.groups.forEach { g ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    scrapePick = null
                                    buildScrapePlan(pick.dirCid, pick.dirPath, pick.dirName, g.videoName)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Text(g.videoName, modifier = Modifier.weight(1f), maxLines = 2)
                            Text(
                                Format.size(g.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { scrapePick = null }) { Text("取消") } },
        )
    }
    scrapeManyItems?.let { items ->
        ScrapeNormalizeDialog(
            items = items,
            aiReady = appContainer.aiQueryClient.configured(),
            initialRenameOn = savedRenameMode == "ON",
            sources = scrapeSources,
            selectedSourceId = selectedSourceId,
            onSetSource = { id -> scope.launch { appContainer.mediaPrefs.setSelectedSourceId(id); appContainer.scrapeSourceRegistry.refresh() } },
            defaultClean = { f ->
                val raw = if (f.isDir) f.fn else com.open115.pad.data.media.fileBasePrefix(f.fn) ?: f.fn
                appContainer.metadataScraper.cleanQueryTitle(raw)
            },
            onAiClean = { name ->
                val prompt = com.open115.pad.data.media.scrape.AiPromptTemplates.all(aiCustomTemplates)
                    .firstOrNull { it.id == aiScrapeTplId }?.prompt ?: ""
                if (prompt.isBlank()) null else appContainer.aiQueryClient.suggest(name, prompt)
            },
            onDismiss = { scrapeManyItems = null },
            onConfirm = { cleanNames, renameOn, supplement ->
                scrapeManyItems = null
                scope.launch { appContainer.mediaPrefs.setScrapeRenameMode(if (renameOn) "ON" else "OFF") }
                launchScrapeMany(items, cleanNames, renameOn, supplement)
            },
        )
    }
    if (showDeleteConfirm) {
        // 勾选状态跟着弹窗走：关掉（确认或取消）就重置，下次打开默认普通删除、不标记
        var deletePurge by remember(showDeleteConfirm) { mutableStateOf(false) }
        var markGarbage by remember(showDeleteConfirm) { mutableStateOf(false) }
        val fileCount = ui.items.count { it.fid in ui.selection && !it.isDir }
        ConfirmDialog(
            title = "删除 ${ui.selection.size} 项",
            text = "文件将被移入回收站，可在回收站中还原。",
            confirmText = if (deletePurge) "彻底删除" else "删除",
            onConfirm = {
                showDeleteConfirm = false
                scope.launch { notify(vm.deleteSelected(deletePurge, markAsGarbage = markGarbage)) }
            },
            onDismiss = { showDeleteConfirm = false },
            extra = {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { deletePurge = !deletePurge }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = deletePurge, onCheckedChange = { deletePurge = it })
                        Text(
                            "同时彻底删除（并清掉回收站里对应的项，不可恢复）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = fileCount > 0) { markGarbage = !markGarbage }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = markGarbage,
                            onCheckedChange = { markGarbage = it },
                            enabled = fileCount > 0,
                        )
                        Text(
                            if (fileCount > 0) {
                                "标记为垃圾（以后同名/同哈希文件会自动移入回收站）"
                            } else {
                                "标记为垃圾（选中的是目录，不能标记）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        )
    }
    if (showGarbageRules) {
        // 规则管理是全屏页，「文件规则」页和这里共用同一份实现。
        // 旧版这里还有一份弹窗副本，开关/文案已经和全屏页漂移，统一入口时删掉。
        androidx.activity.compose.BackHandler { showGarbageRules = false }
        com.open115.pad.ui.filter.GarbageRulesManager(appContainer) { showGarbageRules = false }
    }
    moveMode?.let { mode ->
        FolderPickerDialog(
            api = vm.api,
            title = if (mode == "move") "移动到…" else "复制到…",
            onDismiss = { moveMode = null },
            onPick = { cid, name ->
                moveMode = null
                scope.launch {
                    notify(if (mode == "move") vm.moveSelected(cid, name) else vm.copySelected(cid, name))
                }
            },
        )
    }
    // 文件页直达投屏：设备选择用通用浮层，投的是这个文件的原始直链（与播放页同一条链路）
    castTarget?.let { target ->
        CastPickerOverlay(
            http = context.appContainer.castHttpClient,
            onDismiss = { castTarget = null },
            onPicked = { device ->
                val pc = target.pc
                val name = target.fn
                castTarget = null
                if (pc.isNullOrBlank()) {
                    notify("这个文件没有提取码，无法投屏")
                } else {
                    scope.launch {
                        val err = startCastFrom(
                            context = context,
                            http = context.appContainer.castHttpClient,
                            api = context.appContainer.openApi,
                            device = device,
                            pickCode = pc,
                            title = name,
                        )
                        notify(err ?: "已投屏到 ${device.name} · 平板可退出（控制面板在播放页与通知里）")
                    }
                }
            },
        )
    }
    // 视频替换（实验室开关）：匹配 → 选目标影片 → 执行（移动/删除/改名/媒体库收尾都在 VM 里）
    replaceTarget?.let { target ->
        VideoReplaceDialog(
            file = target,
            dao = appContainer.mediaDatabase.mediaDao(),
            api = appContainer.openApi,
            customTags = videoReplaceTagsRaw
                .split(',', '，', '、', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            onDismiss = { replaceTarget = null },
            onConfirm = { plan ->
                replaceTarget = null
                scope.launch { notify(vm.replaceVideo(plan)) }
            },
        )
    }
    // 加密压缩包：密码输入框（解压那边在等这只包的答复）
    passwordAsk?.let { ask ->
        ArchivePasswordDialog(
            fileName = ask.fileName,
            wrong = ask.wrong,
            hasRemembered = unzipSecret.isNotBlank(),
            onForget = {
                scope.launch { appContainer.filesPrefs.clearUnzipSecret() }
                notify("已忘掉记住的解压密码")
            },
            onConfirm = { pwd, remember ->
                // 勾了「记住」才落盘；不勾就只给这一次用（见 FilesPrefs.unzipSecret 的注释）
                if (remember) scope.launch { appContainer.filesPrefs.setUnzipSecret(pwd) }
                passwordAsk = null
                ask.answer.complete(pwd)
            },
            onDismiss = {
                passwordAsk = null
                ask.answer.complete(null)
            },
        )
    }
    // 云解压的目标目录选择：从**当前所在目录**起步（面包屑整条带过去，随时能退回根目录），
    // 选完就存下来给以后的云解压复用；左下角那个"用当前目录"＝清掉固定目标。
    if (unzipDirPicker) {
        FolderPickerDialog(
            api = vm.api,
            title = "解压到哪个目录",
            initialStack = ui.stack.map { it.cid to it.name },
            extraAction = "用当前目录" to {
                scope.launch { appContainer.filesPrefs.clearUnzipTarget() }
                notify("云解压已改回「解压到当前所在目录」")
                unzipDirPicker = false
            },
            onDismiss = { unzipDirPicker = false },
            onPick = { cid, name ->
                scope.launch { appContainer.filesPrefs.setUnzipTarget(cid, name) }
                notify("云解压目标已设为「$name」")
                unzipDirPicker = false
            },
        )
    }
    // 点开 .torrent 就把种子读回来（几十 KB）：弹窗里先给出"含 N 个文件 · 多大"再让用户决定推不推，
    // 解析结果顺便留给「云下载」按钮提交，避免点一次读两遍。读不到也不挡「下载」。
    val torrentTarget = downloadTarget?.takeIf { it.fn.endsWith(".torrent", ignoreCase = true) }
    LaunchedEffect(torrentTarget?.fid) {
        val target = torrentTarget ?: return@LaunchedEffect
        torrentInfo = null
        torrentBytes = null
        torrentNote = null
        torrentReading = true
        btParsed = null
        btError = null
        val pc = target.pc
        if (pc.isNullOrBlank()) {
            torrentNote = "该文件缺少提取码，读不到种子"
        } else {
            runCatching {
                val bytes = CloudTorrent.readBytes(
                    context.appContainer.okHttpClient,
                    vm.getDownloadUrl(pc).getOrThrow(),
                )
                bytes to Torrent.parse(bytes)
            }.onSuccess { (bytes, info) ->
                torrentBytes = bytes
                torrentInfo = info
            }.onFailure { torrentNote = it.message ?: "读取种子失败" }
        }
        torrentReading = false
    }

    /** 老路径：转磁力链整包提交。云端解析失败时作为兜底入口。 */
    val submitMagnet: (FileItem, Torrent.TorrentInfo) -> Unit = { item, info ->
        val pc = item.pc
        if (!pc.isNullOrBlank() && !torrentSubmitting) {
            torrentSubmitting = true
            torrentNote = null
            scope.launch {
                // 保存位置 = 种子所在的目录，推出来的东西就落在种子旁边
                val cid = vm.currentTargetCid()
                val err = context.appContainer.downloadSubmitter
                    .submit(vm.api, Torrent.buildMagnet(info), cid)
                torrentSubmitting = false
                if (err == null) {
                    val summary = "${info.name ?: item.fn}（${info.fileCount} 个文件 · " +
                        "${Format.size(info.totalSize)}）"
                    downloadTarget = null
                    torrentInfo = null
                    torrentBytes = null
                    context.appContainer.opLog.log(
                        OpType.OFFLINE,
                        item.fn,
                        "转磁力云离线 · ${info.fileCount} 个文件",
                        cid,
                        ui.stack.lastOrNull()?.name.orEmpty(),
                    )
                    notify("已提交云下载：$summary")
                } else {
                    // 提交失败留在弹窗里（snackbar 一闪就没了，这里用户还要改主意）
                    torrentNote = err
                }
            }
        }
    }

    downloadTarget?.let { item ->
        val isTorrent = item.fn.endsWith(".torrent", ignoreCase = true)
        // 压缩包：这个确认框上多给一个「云解压」入口（多选那条操作条里另有批量解压）。
        // 解压目标读持久化设置；点下面那行文字可以去改（也可以清掉恢复成"当前目录"）
        val isArchive = !item.isDir && isArchiveName(item.fn)
        val info = torrentInfo
        DownloadDialog(
            name = item.fn,
            sizeText = "大小：${Format.size(item.fs)}",
            extraLabel = when {
                isTorrent -> if (btBusy) "准备中…" else "云下载"
                isArchive -> "云解压"
                else -> null
            },
            extraEnabled = when {
                isTorrent -> info != null && !torrentReading && !btBusy && !torrentSubmitting
                isArchive -> true
                else -> false
            },
            extraNote = when {
                isTorrent -> when {
                    torrentReading -> "正在读取种子…"
                    btError != null -> btError
                    torrentNote != null -> torrentNote
                    // 推之前先看内容：文件数/总大小直接来自种子，不经过任何第三方
                    info != null -> "含 ${info.fileCount} 个文件 · ${Format.size(info.totalSize)}" +
                        if (info.trackers.isEmpty()) "（种子没带 tracker，只能靠 115 的 DHT 找源）"
                        else "（带 ${info.trackers.size} 个 tracker）"
                    else -> null
                }
                isArchive -> "解压到：$unzipTargetDesc"
                else -> null
            },
            extraNoteClick = if (isArchive) ({ unzipDirPicker = true }) else null,
            onExtra = {
                val pc = item.pc
                if (isArchive) {
                    // 这个"下载到本机"确认框先收起来：解压自己有进度弹窗，叠着两个框只会互相挡
                    downloadTarget = null
                    startUnzip(vm, listOf(item))
                } else if (!pc.isNullOrBlank() && info != null && !btBusy) {
                    val bytes = torrentBytes
                    btBusy = true
                    btError = null
                    scope.launch {
                        try {
                            // 文件列表自带的 sha1 就是种子文件本身的 SHA1；没有就本地算
                            val sha1 = item.sha1?.takeIf { it.length == 40 }
                                ?: bytes?.let { BtTask.sha1Hex(it) }
                                ?: throw IllegalArgumentException("读不到种子 SHA1，请重新打开")
                            val parsed = BtTask.parseOnCloud(vm.api, pc, sha1)
                            // 解析期间用户把下载弹窗关了：这份结果已经没有落点
                            if (downloadTarget?.fid != item.fid) return@launch
                            btSha1 = sha1
                            btPickCode = pc
                            btSavePath = BtTask.savePathFor(parsed.name)
                            btSaveCid = vm.currentTargetCid()
                            btFileName = item.fn
                            btParsed = parsed
                        } catch (e: Exception) {
                            btError = e.message ?: "解析种子失败"
                        } finally {
                            btBusy = false
                        }
                    }
                }
            },
            onDismiss = {
                downloadTarget = null
                torrentInfo = null
                torrentBytes = null
                torrentNote = null
                btParsed = null
                btError = null
            },
            // 本地算出的结构（文件数/大小）+ 第三方的画面，一起构成"推之前先看内容"
            footer = if (isTorrent) {
                {
                    Column {
                        // 云端解析失败（种子被删/校验不一致）时仍能给整包提交一条退路
                        if (btError != null && info != null) {
                            TextButton(onClick = { submitMagnet(item, info) }) {
                                Text("改用磁力链提交（整包下载）")
                            }
                        }
                        MagnetShotPreview(
                            magnet = info?.let { Torrent.buildMagnet(it) },
                            enabled = shotPreviewEnabled,
                            endpoint = shotPreviewEndpoint,
                            http = context.appContainer.okHttpClient,
                        )
                    }
                }
            } else {
                null
            },
            onDownload = {
                downloadTarget = null
                scope.launch {
                    val pc = item.pc
                    if (pc.isNullOrBlank()) {
                        notify("该文件缺少提取码，无法下载")
                    } else {
                        vm.getDownloadUrl(pc)
                            .onSuccess { url ->
                                runCatching { Downloader.enqueue(context, url, item.fn) }
                                context.appContainer.opLog.log(OpType.DOWNLOAD, item.fn, "下载到本机")
                                notify("已加入系统下载队列")
                            }
                            .onFailure { notify(it.message) }
                    }
                }
            },
        )
    }

    // BT 勾选面板压在下载弹窗之上：取消回到下载弹窗，提交成功则两个一起收起
    btParsed?.let { parsed ->
        BtFileSelectDialog(
            parsed = parsed,
            busy = btBusy,
            error = btError,
            onDismiss = {
                if (!btBusy) {
                    btParsed = null
                    btError = null
                }
            },
            onConfirm = { selection ->
                btBusy = true
                btError = null
                scope.launch {
                    val err = BtTask.add(
                        api = vm.api,
                        parsed = parsed,
                        selection = selection,
                        savePath = btSavePath,
                        wpPathId = btSaveCid,
                        torrentSha1 = btSha1,
                        pickCode = btPickCode,
                    )
                    btBusy = false
                    if (err == null) {
                        val summary = "${parsed.name}（${selection.size} 个文件 · " +
                            "${Format.size(parsed.selectedSize(selection))}）"
                        btParsed = null
                        downloadTarget = null
                        torrentInfo = null
                        torrentBytes = null
                        context.appContainer.opLog.log(
                            OpType.OFFLINE,
                            btFileName,
                            "BT 勾选云离线 · ${selection.size}/${parsed.fileCount} 个文件",
                            btSaveCid,
                            ui.stack.lastOrNull()?.name.orEmpty(),
                        )
                        notify("已提交云下载：$summary")
                    } else {
                        btError = err
                    }
                }
            },
        )
    }
}

/**
 * 「分类整理」确认框：说明规则 + 一行「例外」入口（发车前先勾掉不想动的文件/夹）。
 * 不用通用 [ConfirmDialog] 是因为要在这上面放一个可点的例外行。
 */
@Composable
private fun OrganizeConfirmDialog(
    dirName: String,
    /** 已在例外清单里的条目数（可能含其他目录选的，展示用） */
    exclusionCount: Int,
    onPickExclusions: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("分类整理当前目录") },
        text = {
            Column {
                Text(
                    "将递归扫描「$dirName」下的所有文件（含子文件夹里的），按类型移动到本目录下的" +
                        "「视频」「音频」「文本」「应用程序」「图片」「压缩包」六个文件夹，其余进「其他」。",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "· 只搬文件；搬空了的子文件夹会顺手删除（分类文件夹保留）\n" +
                        "· 目标文件夹已存在则直接复用\n" +
                        "· 同名文件 115 会自动改成「xxx（1）」，不会覆盖\n" +
                        "· 文件多时限速执行（防被 ban），可随时停止",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onPickExclusions)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "例外（不整理的文件/文件夹）",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (exclusionCount > 0) "已选 $exclusionCount 项" else "去选择",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text("开始整理") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 例外勾选弹层：列出**当前浏览目录**的条目（就是列表里已加载的那份，零额外请求），
 * 勾中的文件不搬、文件夹整个子树跳过。发车前（确认框进来）与执行中（横幅进来）共用；
 * 集合存放在 FileOrganizer，执行中确认后对还没搬到的文件立即生效。
 */
@Composable
private fun OrganizeExclusionDialog(
    items: List<FileItem>,
    selected: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf(selected) }
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择例外（不整理）") },
        text = {
            Column {
                if (items.isEmpty()) {
                    Text("当前目录没有条目")
                } else {
                    LazyColumn(Modifier.height(320.dp)) {
                        items(items, key = { (it.fid ?: "") + "#" + it.fn }) { item ->
                            val fid = item.fid
                            val checked = fid != null && fid in picked
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = fid != null) {
                                        picked = if (checked) picked - fid!! else picked + fid!!
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Icon(
                                    if (item.isDir) Icons.Outlined.Folder else Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = if (item.isDir) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    item.fn + if (item.isDir) "（整个文件夹）" else "",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "勾选的文件不移动；勾选的文件夹整个跳过（含里面的所有文件）。" +
                        "整理过程中也能打开本弹层随时增删，对还没搬到的文件立即生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(picked) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 侧栏收起/展开把手：贴边的细条，点一下切换 */
@Composable
private fun SidePaneHandle(collapsed: Boolean, onToggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    // 外层保留整列点击热区，但不再画通高灰条：只在垂直中线放一枚液态玻璃小胶囊，
    // 把侧栏折叠入口从「一道割裂的竖条」降为不抢眼的悬浮把手。
    Box(
        Modifier
            .width(20.dp)
            .fillMaxHeight()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .pressScale(interaction, pressedScale = 0.92f)
                .size(width = 16.dp, height = 56.dp)
                .liquidGlass(RoundedCornerShape(12.dp), elevation = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (collapsed) Icons.Outlined.ChevronRight else Icons.Outlined.ChevronLeft,
                contentDescription = if (collapsed) "展开侧栏" else "收起侧栏",
                tint = com.open115.pad.ui.theme.AppColors.TextSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 侧栏操作记录最多展示条数（存储层保留 100 条，这里只渲染最近的） */
private const val SIDE_PANE_OP_COUNT = 30

/**
 * 拖动幻影：Windows 式的缩略卡堆叠（最多 3 张 + 数量角标），动画编排全在这里——
 *
 * - 拾起：从被抓住那行的中心长出来（scale 0.6→1 回弹 + 淡入），不是凭空弹在指尖旁；
 * - 跟随：逐帧指数趋近手指（每帧必走一步），快扫也基本贴住指尖；中心只比指尖高
 *   很小一段（避免完全被手指压住），悬停到目标上再弹大一档。**故意不用** Animatable+collectLatest
 *   按事件重启 spring：指针事件频率常高于帧率，动画帧被反复打断，拖快了幻影会大幅
 *   滞后、停下手指才追上来（"不跟手"的真因）；
 * - 离场：命中 → 飞向目标行中心收缩淡出（"收进去"），落空/取消 → 原地淡出；
 * - 丝滑的另一半在开销：位置/缩放/透明度全走 offset{} / graphicsLayer{} 的延迟读取，
 *   拖动全程只有这一层重布局重绘制，不惊动 FilesScreen 的重组。
 */
/** View 左上角在屏幕坐标系里的位置（用来换算主窗口 root 坐标与 Popup 独立窗口坐标） */
private fun android.view.View.screenOrigin(): Offset {
    val out = IntArray(2)
    getLocationOnScreen(out)
    return Offset(out[0].toFloat(), out[1].toFloat())
}

@Composable
private fun QuickDirDragGhost(host: QuickDirDragHost) {
    val density = LocalDensity.current
    val hostView = LocalView.current
    val hostOriginOnScreen = remember(hostView) { hostView.screenOrigin() }
    // 堆叠卡片的视觉包围盒中心：卡片 52dp，每多一层右下错位 8dp。
    // 按实际层数算 half，单张/两张/三张时幻影中心都落在目标位置，不会随层数偏移。
    val stackCount = host.items.size.coerceIn(1, 3)
    val half = with(density) { (52 + 8 * (stackCount - 1)).dp.toPx() / 2f }
    // 幻影中心只比指尖高 12dp 即可避开手指；之前抬 52dp 再叠加堆叠偏移，
    // 实际中心高出约 60dp（接近一整行），长按拖拽会明显错位到上一行。
    val lift = with(density) { 12.dp.toPx() }
    val haptics = LocalHapticFeedback.current

    // 三个动画量全部手动逐帧驱动（两个 LaunchedEffect 循环），不经过 Animatable：
    // 位置必须每帧都动，跟手程度只由时间常数决定，与指针事件频率彻底解耦
    val posState = remember { mutableStateOf(Offset.Zero) }
    val scaleState = remember { mutableStateOf(0.6f) }
    val alphaState = remember { mutableStateOf(0f) }
    val hoverScale by animateFloatAsState(
        targetValue = if (host.hoverCid != null) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 550f),
        label = "dragGhostHover",
    )
    val borderColor by animateColorAsState(
        targetValue = if (host.hoverCid != null) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline,
        animationSpec = tween(120),
        label = "dragGhostBorder",
    )

    // 拖动中：入场（淡入 + 回弹放大）+ 指数趋近手指。active 一翻 false 整个循环停手，
    // 位置交给离场循环接管
    LaunchedEffect(host.active) {
        if (!host.active) return@LaunchedEffect
        posState.value = host.beginAnchor
        scaleState.value = 0.6f
        alphaState.value = 0f
        var lastNanos = 0L
        var startNanos = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (lastNanos == 0L) {
                lastNanos = now
                startNanos = now
                continue
            }
            val dtMs = ((now - lastNanos) / 1e6f).coerceIn(1f, 100f)
            lastNanos = now
            val sinceStartMs = (now - startNanos) / 1e6f
            alphaState.value = (sinceStartMs / 110f).coerceIn(0f, 1f)
            scaleState.value = 0.6f + 0.4f * EaseOutBack.transform((sinceStartMs / 220f).coerceIn(0f, 1f))
            // τ=10ms：一帧内补掉八成差距，肉眼上就是"钉在手指上"
            val target = Offset(host.position.x, host.position.y - lift)
            val p = posState.value
            val f = 1f - exp(-dtMs / 10f)
            posState.value = Offset(p.x + (target.x - p.x) * f, p.y + (target.y - p.y) * f)
        }
    }
    // 离场：命中 → 减速飞进目标行中心并收缩淡出；落空/取消 → 原地缩小淡散。
    // 播完才 clearExit，浮层（FilesScreen 的 if）随之退出组合
    LaunchedEffect(host.exit) {
        val exit = host.exit ?: return@LaunchedEffect
        val hit = exit.drop && exit.to != null
        val fromPos = posState.value
        val fromScale = scaleState.value
        val targetPos = if (hit) exit.to!! else fromPos
        val targetScale = if (hit) 0.35f else 0.85f
        val durationMs = if (hit) 180f else 140f
        val t0 = withFrameNanos { it }
        while (true) {
            var elapsedMs = 0f
            withFrameNanos { now -> elapsedMs = (now - t0) / 1e6f }
            val t = (elapsedMs / durationMs).coerceIn(0f, 1f)
            val e = FastOutSlowInEasing.transform(t)
            posState.value = Offset(
                fromPos.x + (targetPos.x - fromPos.x) * e,
                fromPos.y + (targetPos.y - fromPos.y) * e,
            )
            scaleState.value = fromScale + (targetScale - fromScale) * e
            alphaState.value = 1f - t
            if (t >= 1f) break
        }
        host.clearExit()
    }
    // 悬停进新目标时轻点一下：落不落得下，指尖有数
    LaunchedEffect(host.hoverCid) {
        if (host.hoverCid != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    Popup(alignment = Alignment.TopStart, properties = PopupProperties(clippingEnabled = false)) {
        // 内容铺满整个窗口、幻影在其中定位：Popup 的可绘制表面只有窗口框那么大，
        // 之前"52dp 小窗 + 内容远远挪出去"会把幻影整个画在表面外裁没
        // （拖得动、落点高亮都正常，就是不见随指的图标）。铺满后手指在哪都能画，
        // offset{} 仍是布局期读取，每帧只重排幻影这一层。
        //
        // ★ Popup 是独立窗口，原点跟着调用处父布局走（本页在左侧导航栏/状态栏之后，
        //   原点不在屏幕左上角）。手势侧给的是主窗口 root 坐标，直接画会整体向右下偏；
        //   这里实时取两个窗口屏幕原点之差，把 root 坐标换算到 Popup 本地坐标。
        val popupView = LocalView.current
        var popupOffset by remember(popupView) { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    popupOffset = popupView.screenOrigin() - hostOriginOnScreen + coords.positionInRoot()
                },
        ) {
            Box(
                Modifier
                    .offset {
                        val p = posState.value - popupOffset
                        IntOffset((p.x - half).roundToInt(), (p.y - half).roundToInt())
                    }
                    .graphicsLayer {
                        this.alpha = alphaState.value
                        scaleX = scaleState.value * hoverScale
                        scaleY = scaleState.value * hoverScale
                    },
            ) {
                val stack = host.items.take(3)
                // 从最底层画起：第一张选中项最后画、落在最上层（Windows 的堆叠手观感）
                stack.reversed().forEachIndexed { idx, item ->
                    val depth = stack.size - 1 - idx
                    Box(
                        Modifier
                            .offset(x = (depth * 8).dp, y = (depth * 8).dp)
                            .size(52.dp)
                            .shadow(6.dp, RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                            .border(2.dp, borderColor, RoundedCornerShape(12.dp))
                            .alpha(if (depth == 0) 0.96f else 0.7f),
                        contentAlignment = Alignment.Center,
                    ) {
                        com.open115.pad.ui.components.Thumb(item, Modifier.size(38.dp))
                    }
                }
                if (host.count > 1) {
                    Text(
                        "${host.count}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 8.dp, y = 8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/** 平板宽屏下的左侧栏：快捷目录 + 用户操作记录 */
@Composable
private fun FilesSidePane(
    vm: FilesViewModel,
    ui: FilesViewModel.UiState,
    modifier: Modifier = Modifier,
    /** 拖动多选的会话：条目在这里注册落点边界，悬停高亮也由它驱动 */
    quickDirDrag: QuickDirDragHost,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ops by context.appContainer.opLog.entries.collectAsState(initial = emptyList())
    val quickDirs by context.appContainer.quickDirs.entries.collectAsState(initial = emptyList())
    /** 点了尾部 ×、等确认移除的快捷目录；非空 = 弹确认框 */
    var removeTarget by remember { mutableStateOf<com.open115.pad.data.QuickDir?>(null) }
    /** 点了删除记录、等确认"是否恢复"的那条操作记录 */
    var restoreTarget by remember { mutableStateOf<OpEntry?>(null) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
        // ── 快捷目录：收藏常用目录，点击直达（跳转与操作记录同款 openByCid）──
        Column(
            Modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp)
                .padding(12.dp),
        ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("快捷目录", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Icon(
                Icons.Outlined.Add,
                contentDescription = "收藏当前目录",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .clickable {
                        val cur = ui.stack.last()
                        scope.launch {
                            if (ui.stack.size <= 1) {
                                Toast.makeText(context, "先进入要收藏的目录，再点 + 收藏", Toast.LENGTH_SHORT).show()
                            } else {
                                val path = ui.stack.drop(1).joinToString("/") { it.name }
                                val ok = context.appContainer.quickDirs.add(cur.cid, cur.name, path)
                                Toast.makeText(
                                    context,
                                    if (ok) "已收藏「${cur.name}」" else "「${cur.name}」已在快捷目录里",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                    .padding(2.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        if (quickDirs.isEmpty()) {
            Text(
                "还没有快捷目录\n进入某个目录后点右上角 + 收藏，之后点击直达",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            quickDirs.forEach { d ->
                // 拖动落点：边界随布局变化重注册（滚动/展开收起都会触发），条目离场时注销
                DisposableEffect(d.cid) {
                    onDispose { quickDirDrag.unregisterTarget(d.cid) }
                }
                val hovered = quickDirDrag.hoverCid == d.cid
                // 高亮渐变而非瞬时开关：拖动扫过一排条目时是"划过"而不是"跳格"
                val hoverBg by animateColorAsState(
                    if (hovered) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    animationSpec = tween(150),
                    label = "quickDirHoverBg",
                )
                val hoverTint by animateColorAsState(
                    if (hovered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(150),
                    label = "quickDirHoverTint",
                )
                Row(
                    Modifier
                        .onGloballyPositioned { quickDirDrag.registerTarget(d.cid, d.name, it.boundsInRoot()) }
                        .fillMaxWidth()
                        .background(hoverBg, RoundedCornerShape(12.dp))
                        .clickable { vm.openByCid(d.cid, d.name) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Folder,
                        contentDescription = "快捷目录",
                        tint = hoverTint,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            d.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // 收藏时的完整路径：同名目录光看名字认不出是哪一个
                        if (!d.path.isNullOrBlank()) {
                            Text(
                                d.path,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // 悬停期间尾部 × 让位给"移入"图标：这一行此刻是落点不是删除键
                    Icon(
                        if (hovered) Icons.AutoMirrored.Outlined.DriveFileMove else Icons.Outlined.Close,
                        contentDescription = if (hovered) "松开移动到此目录" else "移除快捷目录",
                        tint = if (hovered) hoverTint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { removeTarget = d }
                            .padding(2.dp),
                    )
                }
            }
        }
        }
        Spacer(Modifier.height(12.dp))
        // ── 操作记录（原有区块）──
        Column(
            Modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp)
                .padding(12.dp),
        ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("操作记录", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (ops.isNotEmpty()) {
                Text(
                    "清空",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable { scope.launch { context.appContainer.opLog.clear() } }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val recent = ops.asReversed().take(SIDE_PANE_OP_COUNT)
        if (recent.isEmpty()) {
            Text(
                "暂无记录\n复制、移动、删除、上传下载、播放等操作会显示在这里",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            recent.forEach { op ->
                val (icon, verb) = opTypeMeta(op.type)
                // 有目录信息的记录可点击跳转（下载到本机 / 云离线 / 旧数据没有，点击无响应）
                val target = op.cid?.let { c -> c to (op.path ?: op.name) }
                // 删除记录且知道原目录：点击 = 问要不要从回收站恢复（不再走跳转）
                val restorable = op.type == OpType.DELETE.name && op.cid != null
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = target != null) {
                            when {
                                restorable -> restoreTarget = op
                                // 跳过去之后把这条记录说的那个文件高亮出来（列表里铺淡蓝底并滚到它），
                                // 不然落在一个大目录里还得自己找；批量记录的名字是"xxx 等 N 项"，匹配不上就不高亮
                                else -> target?.let { vm.openByCid(it.first, it.second, highlight = op.name) }
                            }
                        }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        icon,
                        contentDescription = verb,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            op.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(verb, op.detail, opRelTime(op.at)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (restorable) {
                        Text(
                            "恢复",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        if (ui.searching) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                val scope = buildString {
                    if (ui.searchInCurrent) append(" · 当前目录")
                    ui.searchDays?.let { append(" · 最近 $it 天") }
                }
                Text(
                    "搜索「${ui.searchQuery}」结果$scope",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        }
    }
    // 移除快捷目录要过一次确认：× 挨着点击跳转的行，误触代价不该是"书签没了"
    removeTarget?.let { target ->
        FadeAlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("移除快捷目录") },
            text = { Text("移除「${target.name}」？只删这条书签，云端目录不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    removeTarget = null
                    scope.launch { context.appContainer.quickDirs.remove(target.cid) }
                }) { Text("移除") }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("取消") }
            },
        )
    }
    // 删除记录的"是否恢复"：确认 → 回收站里找回（还原到原目录）→ 跳过去并高亮。
    // 已经站在原目录时 openByCid 不会重新加载，改用 refresh 把恢复出来的条目刷出来
    restoreTarget?.let { op ->
        val primary = op.name.substringBefore(" 等")
        FadeAlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text("是否恢复？") },
            text = {
                Text(
                    "把「$primary」从回收站恢复到原目录" +
                        (op.path?.let { "「$it」" } ?: "") + "，并跳转过去。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restoreTarget = null
                    scope.launch {
                        val msg = vm.restoreFromOpLog(op)
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        val cid = op.cid ?: return@launch
                        if (msg.startsWith("已恢复")) {
                            if (vm.currentCid() == cid) vm.refresh()
                            else vm.openByCid(cid, op.path ?: op.name, highlight = primary)
                        }
                    }
                }) { Text("恢复") }
            },
            dismissButton = {
                TextButton(onClick = { restoreTarget = null }) { Text("取消") }
            },
        )
    }
}

/** 操作类型 → (图标, 中文动词) */
private fun opTypeMeta(type: String): Pair<ImageVector, String> = when (type) {
    OpType.COPY.name -> Icons.Outlined.FileCopy to "复制"
    OpType.MOVE.name -> Icons.AutoMirrored.Outlined.DriveFileMove to "移动"
    OpType.DELETE.name -> Icons.Outlined.Delete to "删除"
    OpType.RENAME.name -> Icons.Outlined.DriveFileRenameOutline to "重命名"
    OpType.UPLOAD.name -> Icons.Outlined.Upload to "上传"
    OpType.DOWNLOAD.name -> Icons.Outlined.Download to "下载"
    OpType.OFFLINE.name -> Icons.Outlined.CloudDownload to "云离线"
    OpType.TEXT_PREVIEW.name -> Icons.Outlined.Description to "文本预览"
    OpType.IMAGE_VIEW.name -> Icons.Outlined.Image to "图片浏览"
    OpType.VIDEO_PLAY.name -> Icons.Outlined.PlayCircle to "视频播放"
    else -> Icons.Outlined.History to "操作"
}

/** 相对时间：刚刚 / N 分钟前 / N 小时前 / 昨天 / M-d */
private fun opRelTime(at: Long): String {
    val diff = System.currentTimeMillis() - at
    val minute = 60_000L
    return when {
        diff < minute -> "刚刚"
        diff < 60 * minute -> "${diff / minute} 分钟前"
        diff < 24 * 60 * minute -> "${diff / (60 * minute)} 小时前"
        else -> {
            val cal = Calendar.getInstance().apply { timeInMillis = at }
            val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
            if (cal.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
                cal.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR)
            ) "昨天"
                else SimpleDateFormat("M-d", Locale.getDefault()).format(Date(at))
        }
    }
}

/** 「这个目录有多部片」选择器的上下文：选中目录的 cid/path/名 + 按部归组后的候选 */
private data class ScrapePick(
    val dirCid: String,
    val dirPath: String,
    val dirName: String,
    val groups: List<MetadataScraper.DirGroup>,
)

/**
 * 多选刮削前的「规范化清单」：每行 原名 → 可编辑的规范名。
 * 规范名既是拿去 TMDB 搜索的词，也是写回后给文件改的新名（[onConfirm] 回传）。
 * 「AI 规范化全部」用刮削检索词模板把每条原名洗成干净片名；没配 AI 时该按钮隐藏。
 */
@Composable
private fun ScrapeNormalizeDialog(
    items: List<FileItem>,
    aiReady: Boolean,
    initialRenameOn: Boolean,
    sources: List<Pair<String, String>>,
    selectedSourceId: String,
    onSetSource: (String) -> Unit,
    defaultClean: (FileItem) -> String,
    onAiClean: suspend (String) -> String?,
    onDismiss: () -> Unit,
    onConfirm: (List<String>, Boolean, Boolean) -> Unit,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val names = remember(items) { androidx.compose.runtime.mutableStateListOf(*items.map(defaultClean).toTypedArray()) }
    var renameOn by remember { mutableStateOf(initialRenameOn) }
    // 补充模式（默认开）：只补缺失的字段/图片，不覆盖已有内容；也不改文件名
    var supplement by remember { mutableStateOf(true) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiDone by remember { mutableStateOf(0 to items.size) }
    var sourceMenu by remember { mutableStateOf(false) }
    val curSourceName = sources.firstOrNull { it.second == selectedSourceId }?.first ?: selectedSourceId
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("规范化 ${items.size} 个名称") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                // 源切换：多选刮削用哪个源（= 全局当前源），开搜前就定好
                if (sources.size > 1) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("源", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.size(8.dp))
                        Box {
                            Text(curSourceName, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { sourceMenu = true })
                            DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                                sources.forEach { (name, id) ->
                                    DropdownMenuItem(
                                        text = { Text(if (id == selectedSourceId) "✓ $name" else name) },
                                        onClick = { sourceMenu = false; onSetSource(id) },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    "规范名会拿去搜索、也会作为写回后的文件名。可点「AI 规范化」一键洗，或逐条手改。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (aiReady) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Button(
                            enabled = !aiBusy,
                            onClick = {
                                aiBusy = true; aiDone = 0 to items.size
                                scope.launch {
                                    items.forEachIndexed { i, it ->
                                        val cleaned = runCatching { onAiClean(it.fn) }.getOrNull()
                                        if (!cleaned.isNullOrBlank() && i < names.size) names[i] = cleaned
                                        aiDone = (i + 1) to items.size
                                    }
                                    aiBusy = false
                                }
                            },
                        ) { Text(if (aiBusy) "AI 中 ${aiDone.first}/${aiDone.second}" else "AI 规范化全部") }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                items.forEachIndexed { i, it ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(it.fn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        OutlinedTextField(
                            value = names.getOrElse(i) { "" },
                            onValueChange = { if (i < names.size) names[i] = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    AppSwitch(checked = supplement, onCheckedChange = { supplement = it })
                    Spacer(Modifier.size(8.dp))
                    Text("补充模式：只补缺失的字段/图片，不覆盖已有内容", style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    AppSwitch(
                        checked = renameOn && !supplement,
                        onCheckedChange = { renameOn = it },
                        enabled = !supplement,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        if (supplement) "补充模式下不改文件名" else "刮完按规范名重命名文件",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = names.any { it.isNotBlank() } && !aiBusy,
                onClick = { onConfirm(names.toList(), renameOn && !supplement, supplement) },
            ) { Text("开始刮削") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
