package com.open115.pad.ui.offline

import com.open115.pad.ui.theme.LiquidTopBar

import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.open115.pad.data.BtTask
import com.open115.pad.data.DownloadSubmitter
import com.open115.pad.data.DownloadPrefs
import com.open115.pad.data.DirCache
import com.open115.pad.data.OpenApi
import com.open115.pad.data.OfflineTask
import com.open115.pad.data.PlayerPrefs
import com.open115.pad.data.Uploader
import com.open115.pad.data.envMsg
import com.open115.pad.data.envOk
import com.open115.pad.data.parseOfflineQuota
import com.open115.pad.data.parseOfflineTasks
import com.open115.pad.ui.components.FolderPickerDialog
import com.open115.pad.ui.components.MagnetShotPreview
import com.open115.pad.ui.theme.StatusDot
import com.open115.pad.ui.theme.StatusTone
import com.open115.pad.util.AppLog as Log
import com.open115.pad.util.Format
import com.open115.pad.util.LinkParser
import com.open115.pad.util.Torrent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.open115.pad.ui.components.FadeAlertDialog

/**
 * 云下载任务完成后点击跳转到文件页的目标。
 *
 * [cid] 要打开的目录；[name] 目录显示名（真实层级由文件页列目录的 path[] 补全）；
 * [locate] / [locateFid] 要在目录里指认并滚到的产物：优先按 file_id 认（云端产物被改名也能认出），
 * 没有 id 时退回名称；产物本身就是目录时为 null（直接进入该目录）。
 */
data class CloudJumpTarget(
    val cid: String,
    val name: String,
    val locate: String? = null,
    val locateFid: String? = null,
)

class OfflineViewModel(
    val api: OpenApi,
    /** 云下载保存位置持久化：设置一次，后续提交都落到这里 */
    private val downloadPrefs: DownloadPrefs? = null,
    /** 目录列表缓存：删任务且删了源文件后把保存位置目录的缓存作废，文件页不再显示已删产物 */
    private val dirCache: DirCache? = null,
    /** 目录内容变更广播（见 [com.open115.pad.App115.dirRemovals]），未注入则只作废缓存 */
    private val dirRemovals: MutableSharedFlow<Map<String, Set<String>>>? = null,
    /** 提交入口（与剪贴板/外部唤起共用同一套语义与错误提示） */
    private val submitter: DownloadSubmitter? = null,
    /** 磁力搜索源（MCP）配置：开关/端点/Token 都在实验室 */
    private val playerPrefs: PlayerPrefs? = null,
    /** 磁力搜索用的 HTTP 客户端（不带 115 限速的那个） */
    val okHttpClient: OkHttpClient? = null,
) : ViewModel() {

    data class UiState(
        val tasks: List<OfflineTask> = emptyList(),
        val quotaTotal: Int? = null,
        val quotaSurplus: Int? = null,
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val error: String? = null,
        val page: Int = 1,
        val pageCount: Int = 1,
        val total: Long = 0,
        val filter: Int? = null, // null 全部；0 分配中 1 下载中 2 已完成 -1 失败
        val query: String = "", // 本地搜索：任务名 / 链接 / info_hash
    )

    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()

    /** 同一时刻只允许一个静默合并刷新：手动刷新与自动轮询不会叠成一堆在途请求 */
    private val mergeMutex = Mutex()

    init {
        refresh()
    }

    /**
     * 云下载页可见时由界面驱动自动轮询（见 OfflineBody 的 repeatOnLifecycle）。
     *
     * 只在页面处于前台可见时运行，切走/退后台协程随生命周期取消，不再后台空转；
     * 每次请求结束后再延时，失败指数退避，不会像固定 5 秒循环那样在慢网下叠请求。
     */
    suspend fun autoRefreshLoop() {
        var interval = POLL_INTERVAL_MS
        while (true) {
            delay(interval)
            val hasActive = _ui.value.tasks.any { it.status == 0 || it.status == 1 }
            if (!hasActive || _ui.value.loading) {
                interval = POLL_INTERVAL_MS
                continue
            }
            interval = if (mergeRefreshNow()) {
                POLL_INTERVAL_MS
            } else {
                (interval * 2).coerceAtMost(POLL_MAX_BACKOFF_MS)
            }
        }
    }

    fun refresh(silent: Boolean = false) {
        if (silent && _ui.value.page > 1) {
            mergeRefresh()
            return
        }
        loadPage(1, replace = true)
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.page >= s.pageCount) return
        loadPage(s.page + 1, replace = false)
    }

    fun setFilter(f: Int?) = _ui.update { it.copy(filter = f) }

    /** 只刷第一页并把已知任务按 info_hash 合并，保持已加载页不被重置 */
    private fun mergeRefresh() {
        viewModelScope.launch { mergeRefreshNow() }
    }

    /** 串行执行一次静默刷新；返回是否成功（供自动轮询做失败退避） */
    private suspend fun mergeRefreshNow(): Boolean = mergeMutex.withLock {
        try {
            val p = parseOfflineTasks(api.offlineTasks(page = 1))
            _ui.update { s ->
                val byHash = p.tasks.associateBy { it.infoHash }
                val merged = s.tasks.map { t -> byHash[t.infoHash] ?: t }
                // 服务端有、本地没有的（例如刚从剪贴板/外部唤起提交的任务）
                // 要补进列表——只做 map 替换会把新任务整个丢掉，跳过来也看不到。
                val known = merged.mapTo(HashSet()) { it.infoHash }
                val fresh = p.tasks.filter { it.infoHash !in known }
                s.copy(tasks = fresh + merged, error = null)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 轮询失败此前完全静默：断网/频控时界面停在旧数据无提示、排障也无痕迹。
            // 只记日志不打扰界面；error 状态留给用户主动刷新路径（loadPageSync）。
            Log.w("Offline", "离线任务轮询刷新失败", e)
            false
        }
    }

    private fun loadPage(page: Int, replace: Boolean) = viewModelScope.launch { loadPageSync(page, replace) }

    private suspend fun loadPageSync(page: Int, replace: Boolean) {
        _ui.update { if (replace) it.copy(loading = true, error = null) else it.copy(loadingMore = true) }
        try {
            val p = parseOfflineTasks(api.offlineTasks(page = page))
            val quota = if (replace) {
                runCatching { parseOfflineQuota(api.offlineQuota()) }.getOrNull()
            } else null
            _ui.update {
                it.copy(
                    tasks = if (replace) p.tasks else it.tasks + p.tasks,
                    page = page,
                    pageCount = p.pageCount ?: 1,
                    total = p.count?.toLong() ?: 0L,
                    quotaTotal = quota?.count ?: it.quotaTotal,
                    quotaSurplus = quota?.surplus ?: it.quotaSurplus,
                    error = null,
                )
            }
        } catch (e: Exception) {
            _ui.update { it.copy(error = e.message ?: e.toString()) }
        } finally {
            _ui.update { it.copy(loading = false, loadingMore = false) }
        }
    }

    /**
     * 本地搜索（任务名 / 链接 / info_hash）。离线任务没有服务端搜索接口，而列表是分页的，
     * 只搜"已加载部分"会漏掉没翻到的任务 —— 所以搜索时把剩余分页拉全：任务总量受配额
     * 限制（几百级），翻完代价可控；Mutex 防连续输入触发并发拉页，guard 防异常接口无限翻。
     */
    fun setSearch(q: String) {
        _ui.update { it.copy(query = q) }
        if (q.isBlank()) return
        viewModelScope.launch {
            searchLoadMutex.withLock {
                var guard = 0
                while (guard++ < 100 && _ui.value.page < _ui.value.pageCount) {
                    loadPageSync(_ui.value.page + 1, replace = false)
                }
            }
        }
    }

    private val searchLoadMutex = Mutex()

    // ---- 保存位置持久化：设置一次，后续提交都落到这里 ----
    val saveLocation: kotlinx.coroutines.flow.StateFlow<DownloadPrefs.SaveLocation> =
        (downloadPrefs?.saveLocation ?: MutableStateFlow(DownloadPrefs.SaveLocation("0", "根目录")))
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                DownloadPrefs.SaveLocation("0", "根目录"),
            )

    fun rememberSaveLocation(cid: String, name: String) {
        viewModelScope.launch { downloadPrefs?.setSaveLocation(DownloadPrefs.SaveLocation(cid, name)) }
    }

    // ---- 磁力搜索源（MCP）：配置在实验室；开关开着且 Token 非空时云下载页才出搜索入口 ----

    val magnetEndpoint: StateFlow<String> =
        (playerPrefs?.labMagnetEndpoint ?: MutableStateFlow("")).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), "",
        )

    val magnetToken: StateFlow<String> =
        (playerPrefs?.labMagnetToken ?: MutableStateFlow("")).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), "",
        )

    val magnetReady: StateFlow<Boolean> =
        combine(
            playerPrefs?.labMagnetEnabled ?: flowOf(false),
            playerPrefs?.labMagnetToken ?: flowOf(""),
        ) { on, token ->
            com.open115.pad.util.AppLog.d("MAGDBG", "combine: enabled=$on tokenLen=${token.length} prefs=$playerPrefs")
            on && token.isNotBlank()
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // ---- 磁力预览（第三方预览服务）：与搜索开关独立，也不需要 Token ----

    val magnetPreviewEnabled: StateFlow<Boolean> =
        (playerPrefs?.labMagnetPreviewEnabled ?: MutableStateFlow(false)).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), false,
        )

    val magnetPreviewEndpoint: StateFlow<String> =
        (playerPrefs?.labMagnetPreviewEndpoint ?: MutableStateFlow("")).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), "",
        )

    suspend fun addUrls(urls: String, wpPathId: String): String? {
        // 与剪贴板识别、外部唤起的提交共用同一套实现与错误提示
        val err = if (submitter != null) {
            submitter.submit(api, urls, wpPathId)
        } else {
            // 防御分支：未注入提交器时直接调接口（正常装配不会走到）
            try {
                val resp = api.offlineAddUrls(urls, wpPathId)
                if (resp.envOk()) null else resp.envMsg() ?: "添加任务失败"
            } catch (e: Exception) {
                "网络错误：${e.message}"
            }
        }
        if (err == null) refresh(silent = true)
        return err
    }

    /**
     * 删除成功后的乐观收尾：立刻把任务从列表里拿掉（之前只做静默刷新 —— 翻过页后
     * mergeRefresh 只做替换与新增、从不清本地已删项，任务会一直挂在列表上），
     * 勾了删源文件时再把保存位置目录的缓存作废并广播给文件页。
     */
    private fun removeTaskLocally(infoHash: String, delSourceFile: Boolean) {
        val task = _ui.value.tasks.firstOrNull { it.infoHash == infoHash } ?: return
        _ui.update { s -> s.copy(tasks = s.tasks.filter { it.infoHash != infoHash }) }
        if (!delSourceFile) return
        // 被删的产物在保存位置目录下，名字就是任务名；file_id 是产物本身（BT 任务=目录），
        // 也一并作废 —— 用户可能正停在产物目录里
        val changes = mutableMapOf<String, MutableSet<String>>()
        task.wpPathId?.takeIf { it.isNotBlank() }?.let { cid ->
            task.name?.let { changes.getOrPut(cid) { mutableSetOf() }.add(it) }
        }
        task.fileId?.takeIf { it.isNotBlank() && it != "0" }?.let { changes.putIfAbsent(it, mutableSetOf()) }
        if (changes.isNotEmpty()) {
            dirCache?.let { c -> changes.keys.forEach(c::invalidateDir) }
            dirRemovals?.tryEmit(changes)
        }
    }

    suspend fun delete(infoHash: String, delSourceFile: Boolean): String? = try {
        val resp = api.offlineDelete(infoHash, if (delSourceFile) 1 else 0)
        if (resp.envOk()) {
            removeTaskLocally(infoHash, delSourceFile)
            refresh(silent = true)
            null
        } else {
            resp.envMsg() ?: "删除任务失败"
        }
    } catch (e: Exception) {
        "网络错误：${e.message}"
    }

    /**
     * 批量删除：逐个调 del_task（轻接口，条间 150ms 防频控），返回 (成功, 失败) 条数。
     * 每删成功一条就乐观移除一条（界面上即时消失），收尾再做**全量**刷新（replace）
     * 而不是静默合并 —— 合并只对第一页生效，跨页已删的任务清不掉。
     */
    suspend fun deleteBatch(infoHashes: List<String>, delSourceFile: Boolean): Pair<Int, Int> {
        var ok = 0
        var failed = 0
        for (h in infoHashes) {
            try {
                val resp = api.offlineDelete(h, if (delSourceFile) 1 else 0)
                if (resp.envOk()) {
                    ok++
                    removeTaskLocally(h, delSourceFile)
                } else failed++
            } catch (_: Exception) {
                failed++
            }
            delay(150)
        }
        refresh()
        return ok to failed
    }

    /**
     * 清空任务。flag 见 [OpenApi.offlineClear]：0 已完成 / 1 全部 / 2 失败 / 3 进行中，
     * 4/5 = 对应的"并删除已下载文件"。
     *
     * 成功后走**全量刷新**（replace）而不是合并：清空会一次拿掉跨页的条目，
     * mergeRefresh 只换第一页，列表里会留下已经不存在的任务。
     */
    suspend fun clearTasks(flag: Int): String? = try {
        val resp = api.offlineClear(flag)
        if (resp.envOk()) {
            refresh()
            null
        } else {
            resp.envMsg() ?: "清空任务失败"
        }
    } catch (e: Exception) {
        "网络错误：${e.message}"
    }

    /**
     * 跳转目标探测（只有已完成任务有产物可跳）：
     * 优先打开**保存位置目录**（产物所在的目录），并把产物 file_id / 任务名带上，
     * 由文件页在列表里指认、滚到对应文件/文件夹 —— 语义是「打开所在目录」，
     * 不是直接钻进产物文件夹（那样看不到它在目录里的位置）。
     * 缺保存位置的老任务才退回：file_id 本身是目录就直接打开它。
     */
    suspend fun resolveJumpTarget(task: OfflineTask): CloudJumpTarget? {
        if (task.status != 2) return null
        val fid = task.fileId?.takeIf { it.isNotBlank() && it != "0" }
        val save = task.wpPathId?.takeIf { it.isNotBlank() }
        if (save != null) {
            return CloudJumpTarget(
                cid = save,
                name = "云下载保存位置",
                locate = task.name?.takeIf { n -> n.isNotBlank() },
                locateFid = fid,
            )
        }
        if (fid != null) {
            try {
                val resp = api.files(cid = fid, limit = 1)
                if (resp.envOk()) return CloudJumpTarget(fid, task.name ?: "云下载目录")
            } catch (_: Exception) {
                // 列不出且没有保存位置，只能放弃
            }
        }
        return null
    }

    companion object {
        /** 页面可见且有进行中任务时的轮询间隔 */
        private const val POLL_INTERVAL_MS = 5_000L

        /** 连续失败后的最长退避：别在限速/断网时继续每 5 秒打一次 */
        private const val POLL_MAX_BACKOFF_MS = 30_000L
    }
}

private fun statusLabel(status: Int): String = when (status) {
    -1 -> "下载失败"; 0 -> "分配中"; 1 -> "下载中"; 2 -> "已完成"; else -> "状态 $status"
}

private val filterOptions: List<Pair<String, Int?>> = listOf(
    "全部" to null,
    "下载中" to 1,
    "已完成" to 2,
    "失败" to -1,
    "分配中" to 0,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineScreen(
    vm: OfflineViewModel,
    expanded: Boolean,
    snackbarHostState: SnackbarHostState,
    /** 点击已完成任务 → 跳到产物/保存位置目录；未接线（无法跳转）时为 null */
    onJump: ((CloudJumpTarget) -> Unit)? = null,
) {
    var showAdd by remember { mutableStateOf(false) }
    var showMagnetSearch by remember { mutableStateOf(false) }
    val magnetReady by vm.magnetReady.collectAsState()
    com.open115.pad.util.AppLog.d("MAGDBG", "OfflineScreen: magnetReady=$magnetReady")
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = { Text("云下载") },
                actions = {
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("添加任务") },
            )
        },
    ) { padding ->
        OfflineBody(
            vm, snackbarHostState, Modifier.padding(padding), embedded = false,
            showAdd = showAdd, onAddDismiss = { showAdd = false }, onJump = onJump,
            showMagnetSearch = showMagnetSearch, onMagnetDismiss = { showMagnetSearch = false },
            onMagnetOpen = { showAdd = false; showMagnetSearch = true },
            magnetReady = magnetReady,
        )
    }
}

/**
 * 手机模式「传输中心」的内嵌形态：没有自己的顶栏（标题/刷新由宿主页面提供），
 * 「添加任务」FAB 悬浮在右下角。列表底部留出 FAB 高度，避免盖住"已加载 x/y"。
 */
@Composable
fun OfflineEmbedded(
    vm: OfflineViewModel,
    snackbarHostState: SnackbarHostState,
    onJump: ((CloudJumpTarget) -> Unit)? = null,
) {
    var showAdd by remember { mutableStateOf(false) }
    var showMagnetSearch by remember { mutableStateOf(false) }
    val magnetReady by vm.magnetReady.collectAsState()
    Box(Modifier.fillMaxSize()) {
        OfflineBody(
            vm, snackbarHostState, Modifier.fillMaxSize(), embedded = true,
            showAdd = showAdd, onAddDismiss = { showAdd = false }, onJump = onJump,
            showMagnetSearch = showMagnetSearch, onMagnetDismiss = { showMagnetSearch = false },
            onMagnetOpen = { showAdd = false; showMagnetSearch = true },
            magnetReady = magnetReady,
        )
        ExtendedFloatingActionButton(
            onClick = { showAdd = true },
            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
            text = { Text("添加任务") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}

@Composable
private fun OfflineBody(
    vm: OfflineViewModel,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    embedded: Boolean,
    showAdd: Boolean,
    onAddDismiss: () -> Unit,
    onJump: ((CloudJumpTarget) -> Unit)? = null,
    showMagnetSearch: Boolean = false,
    onMagnetDismiss: () -> Unit = {},
    /** 「添加任务」对话框里的磁力搜索入口（磁力源就绪才非空） */
    onMagnetOpen: (() -> Unit)? = null,
    magnetReady: Boolean = false,
) {
    val ui by vm.ui.collectAsState()
    // 手机宽度：任务卡收成紧凑版（两行标题、去掉已完成任务的进度占位），列表同屏多露几项
    val compact = LocalConfiguration.current.screenWidthDp < 600
    // 自动轮询跟随"页面可见"生命周期：切走 Tab / 退后台即取消，回来重新开始；
    // 不把循环放在 ViewModel init 里，否则 ViewModel 活着就会一直每 5 秒打接口。
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(vm, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            vm.autoRefreshLoop()
        }
    }
    val saveLocation by vm.saveLocation.collectAsState()
    // 「添加任务」里选完种子的画面预览：与磁力搜索浮层共用同一份配置
    val magnetPreviewEnabled by vm.magnetPreviewEnabled.collectAsState()
    val magnetPreviewEndpoint by vm.magnetPreviewEndpoint.collectAsState()
    val scope = rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<OfflineTask?>(null) }
    var showClear by remember { mutableStateOf(false) }

    // ---- 多选批量删除：长按卡片进入选择态，全选只作用于当前筛选出的列表 ----
    val selected = remember { mutableStateListOf<String>() } // infoHash
    val selectMode = selected.isNotEmpty()
    var batchDelete by remember { mutableStateOf(false) }
    BackHandler(enabled = selectMode) { selected.clear() }

    // 每次进入本页拉一次第一页：外部唤起/剪贴板刚提交的任务要能立刻看到，
    // 否则已存在的 ViewModel 只有在"有进行中任务"时才会轮询合并。
    LaunchedEffect(Unit) { vm.refresh(silent = true) }

    val shown = ui.tasks
        .filter { ui.filter == null || it.status == ui.filter }
        .filter {
            val q = ui.query.trim()
            q.isBlank() ||
                it.name?.contains(q, ignoreCase = true) == true ||
                it.url?.contains(q, ignoreCase = true) == true ||
                it.infoHash.contains(q, ignoreCase = true)
        }
    val allShownSelected = shown.isNotEmpty() && shown.all { it.infoHash in selected }

    fun notify(msg: String?) {
        if (msg != null) scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    Box(modifier) {
        Column(
            Modifier.fillMaxSize().then(
                // 内嵌时给右下角 FAB 让位
                if (embedded) Modifier.padding(bottom = 72.dp) else Modifier
            ),
        ) {
            if (ui.quotaTotal != null) {
                // 配额微胶囊：横向进度指示（已用/总量）替代纯文字
                val total = ui.quotaTotal ?: 0
                val surplus = ui.quotaSurplus ?: 0
                val usedFrac = if (total > 0) ((total - surplus).toFloat() / total).coerceIn(0f, 1f) else 0f
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.open115.pad.ui.theme.StatusBadge(
                        "配额 已用 ${total - surplus} / 共 $total",
                        com.open115.pad.ui.theme.AppColors.BlueBg,
                        com.open115.pad.ui.theme.AppColors.BlueFg,
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(com.open115.pad.ui.theme.AppColors.Divider),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(usedFrac)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(com.open115.pad.ui.theme.AppColors.Accent),
                        )
                    }
                }
            }

            // 多选操作栏：全选作用于当前筛选出的列表（含跨页已加载部分）
            if (selectMode) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已选 ${selected.size} 项",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        if (allShownSelected) selected.clear()
                        else shown.forEach { if (it.infoHash !in selected) selected.add(it.infoHash) }
                    }) { Text(if (allShownSelected) "全不选" else "全选") }
                    TextButton(onClick = { selected.clear() }) { Text("取消") }
                    Button(onClick = { batchDelete = true }, enabled = selected.isNotEmpty()) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("删除")
                    }
                }
            }

            // 搜索：本地过滤（任务名/链接/hash），输入时 VM 自动把剩余分页拉全。
            // 行尾挂「磁力搜索」入口——★必须放在内容区：顶栏（y<100）触摸不响应
            // （实测整片死区，放大镜/刷新都点不动），入口放顶栏等于摆设。
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = { vm.setSearch(it) },
                    placeholder = { Text("搜索任务名 / 链接 / hash") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (ui.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setSearch("") }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清空搜索")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
                        .heightIn(min = 48.dp),
                )
                if (magnetReady) {
                    TextButton(
                        onClick = { onMagnetOpen?.invoke() },
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text("磁力搜索") }
                }
                if (ui.tasks.isNotEmpty()) {
                    // 清空也放内容区：顶栏在这页是触摸死区（见上面的说明）
                    TextButton(onClick = { showClear = true }) { Text("清空") }
                    Spacer(Modifier.width(8.dp))
                }
            }

            // 状态筛选：iOS 分段控件（轨道+滑块）替换轻量胶囊
            com.open115.pad.ui.theme.AppSegmented(
                options = filterOptions.map { it.first },
                selected = filterOptions.indexOfFirst { it.second == ui.filter }.coerceAtLeast(0),
                onSelect = { i -> vm.setFilter(filterOptions[i].second) },
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .widthIn(max = 440.dp)
                    .fillMaxWidth(),
            )

            Box(Modifier.weight(1f)) {
                when {
                    ui.loading && ui.tasks.isEmpty() -> Box(
                        Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }

                    ui.error != null && ui.tasks.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(ui.error!!, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { vm.refresh() }) { Text("重试") }
                    }

                    shown.isEmpty() -> Box(
                        Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Outlined.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                when {
                                    ui.query.isNotBlank() -> "没有匹配「${ui.query.trim()}」的任务"
                                    ui.filter == null -> "暂无云下载任务"
                                    else -> "该状态下暂无任务"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    else -> {
                        // 宽屏自适应双列卡片（手机单列），底部加载指示独立于网格
                        Column(Modifier.fillMaxSize()) {
                            com.open115.pad.ui.theme.AdaptiveCardGrid(
                                items = shown,
                                key = { it.infoHash },
                                modifier = Modifier.weight(1f),
                                contentPadding = if (compact) PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                else PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                spacing = if (compact) 8.dp else 12.dp,
                                onLoadMore = { vm.loadMore() },
                            ) { task ->
                                TaskCard(
                                    task = task,
                                    compact = compact,
                                    selectMode = selectMode,
                                    selected = task.infoHash in selected,
                                    onToggleSelect = {
                                        if (task.infoHash in selected) selected.remove(task.infoHash)
                                        else selected.add(task.infoHash)
                                    },
                                    onEnterSelect = {
                                        if (task.infoHash !in selected) selected.add(task.infoHash)
                                    },
                                    onJump = {
                                        scope.launch {
                                            val target = vm.resolveJumpTarget(task)
                                            if (target != null) onJump?.invoke(target)
                                            else notify("该任务没有可跳转的目录")
                                        }
                                    },
                                    onDelete = { deleteTarget = task },
                                )
                            }
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (ui.loadingMore) {
                                    CircularProgressIndicator(Modifier.height(24.dp))
                                    Spacer(Modifier.height(6.dp))
                                }
                                Text(
                                    "已加载 ${ui.tasks.size} / 共 ${ui.total} 项",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddTaskDialog(
            api = vm.api,
            initial = saveLocation,
            onDismiss = onAddDismiss,
            // 选择目录即落盘：这里就写回持久化，不必等任务真的提交过
            onPickLocation = { cid, name -> vm.rememberSaveLocation(cid, name) },
            onConfirm = { urls, cid, name ->
                onAddDismiss()
                // 兜底再写一次：用户没动过"选择"时保存的仍是同一个值，重复写无副作用
                vm.rememberSaveLocation(cid, name)
                scope.launch { notify(vm.addUrls(urls, cid)) }
            },
            onMagnetSearch = onMagnetOpen,
            previewEnabled = magnetPreviewEnabled,
            previewEndpoint = magnetPreviewEndpoint,
            http = vm.okHttpClient,
            onBtSubmitted = { summary ->
                onAddDismiss()
                notify(summary)
            },
        )
    }
    // ★ 浮层必须在 `if (showAdd)` **之外**：入口点击是「关掉添加任务、开磁力搜索」
    // （showAdd=false; showMagnetSearch=true），嵌在 showAdd 里的话浮层永远不组合——
    // 用户实测的「点搜索没反应、再点添加任务才出现」就是这个嵌套造成的
    if (showMagnetSearch) {
        MagnetSearchOverlay(vm = vm, onDismiss = onMagnetDismiss)
    }
    deleteTarget?.let { task ->
        var deleteSource by remember(task.infoHash) { mutableStateOf(false) }
        FadeAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除任务") },
            text = {
                Column {
                    Text("确定删除「${task.name ?: task.infoHash}」？")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteSource, onCheckedChange = { deleteSource = it })
                        Text("同时删除已下载的文件", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val del = deleteSource
                    deleteTarget = null
                    scope.launch { notify(vm.delete(task.infoHash, del)) }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
    if (batchDelete) {
        var deleteSource by remember { mutableStateOf(false) }
        FadeAlertDialog(
            onDismissRequest = { batchDelete = false },
            title = { Text("删除 ${selected.size} 个任务") },
            text = {
                Column {
                    Text("确定删除选中的 ${selected.size} 个云下载任务？")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteSource, onCheckedChange = { deleteSource = it })
                        Text("同时删除已下载的文件", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val hashes = selected.toList()
                    val del = deleteSource
                    batchDelete = false
                    selected.clear()
                    scope.launch {
                        val (ok, failed) = vm.deleteBatch(hashes, del)
                        notify(
                            if (failed == 0) "已删除 $ok 个任务"
                            else "已删除 $ok 个任务，$failed 个失败",
                        )
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { batchDelete = false }) { Text("取消") } },
        )
    }
    if (showClear) {
        ClearTasksDialog(
            onDismiss = { showClear = false },
            onConfirm = { flag, label ->
                showClear = false
                selected.clear()
                scope.launch { notify(vm.clearTasks(flag) ?: "已$label") }
            },
        )
    }
}

/**
 * 清空任务的范围选择。
 *
 * 接口只有 6 种 flag，其中"并删除已下载文件"只提供 4（已完成）/5（全部）两种组合，
 * 所以勾上删除文件时把"失败/进行中"两个选项禁用 —— 与其提交一个语义对不上的 flag，
 * 不如在界面上说清楚。
 */
@Composable
private fun ClearTasksDialog(
    onDismiss: () -> Unit,
    onConfirm: (flag: Int, label: String) -> Unit,
) {
    var flag by remember { mutableStateOf(0) }
    var deleteSource by remember { mutableStateOf(false) }
    val options = listOf(
        0 to "已完成任务",
        2 to "失败任务",
        3 to "进行中任务",
        1 to "全部任务",
    )
    // 勾上"删除文件"后只剩 0/1 合法；停在 2/3 时自动落到"已完成"
    LaunchedEffect(deleteSource) {
        if (deleteSource && flag != 0 && flag != 1) flag = 0
    }
    val label = options.first { it.first == flag }.second

    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("清空云下载任务") },
        text = {
            Column {
                options.forEach { (value, text) ->
                    val enabled = !deleteSource || value == 0 || value == 1
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled) { flag = value }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = flag == value,
                            onClick = { if (enabled) flag = value },
                            enabled = enabled,
                        )
                        Text(
                            text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (enabled) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = deleteSource, onCheckedChange = { deleteSource = it })
                    Text("同时删除已下载的文件", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "清空不可撤销；勾选删除文件后，任务产物也会一起删掉。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            val realFlag = if (deleteSource) (if (flag == 0) 4 else 5) else flag
            Button(onClick = { onConfirm(realFlag, "清空$label") }) { Text("清空") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun TaskCard(
    task: OfflineTask,
    compact: Boolean = false,
    selectMode: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onEnterSelect: () -> Unit,
    onJump: () -> Unit,
    onDelete: () -> Unit,
) {
    val C = com.open115.pad.ui.theme.AppColors
    val title = task.name ?: task.url ?: task.infoHash
    // 类型识别：磁力链 / 压缩包 / 视频 / 普通（按名称后缀或 url 协议）
    val isMagnet = task.url?.startsWith("magnet:") == true || title.startsWith("magnet:")
    val isArchive = listOf("zip", "rar", "7z", "tar", "gz").any {
        title.substringAfterLast('.', "").lowercase() == it
    }
    val isVideo = listOf("mp4", "mkv", "avi", "mov", "wmv", "ts", "webm", "m4v", "rmvb").any {
        title.substringAfterLast('.', "").lowercase() == it
    }

    // 选中描边画在卡片外圈（Box 层），盖住卡片自带的灰边，选中/取消不糊边
    Box(
        Modifier.then(
            if (selected) Modifier.border(2.dp, C.Accent, com.open115.pad.ui.theme.CardShape)
            else Modifier
        ),
    ) {
        com.open115.pad.ui.theme.AppCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = if (compact) 12.dp else 16.dp,
            verticalSpacing = if (compact) 6.dp else 10.dp,
            onClick = {
                when {
                    selectMode -> onToggleSelect()
                    task.status == 2 -> onJump() // 未完成任务点了没动作，状态徽章已说明原因
                }
            },
            onLongClick = onEnterSelect,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectMode) {
                    Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
                    Spacer(Modifier.width(2.dp))
                }
                when {
                    isMagnet -> com.open115.pad.ui.theme.KindBadge(title, false, Modifier.size(36.dp))
                    isArchive -> com.open115.pad.ui.theme.KindBadge(
                        if (title.contains('.')) title else "x.zip", false, Modifier.size(36.dp),
                    )
                    isVideo -> com.open115.pad.ui.theme.KindBadge(
                        if (title.contains('.')) title else "x.mp4", false, Modifier.size(36.dp),
                    )
                    else -> com.open115.pad.ui.theme.KindBadge(
                        if (title.contains('.')) title else "x.bin", false, Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = C.TextPrimary,
                        maxLines = if (compact) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    // 状态 + 大小 + 时间压成一行：圆点表达状态、其余走灰字，
                    // 不再让"下载中 / 2.1 GB / 2026-10-20"三枚胶囊并排成一条色带。
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(statusLabel(task.status), toneOf(task.status))
                        Spacer(Modifier.width(4.dp))
                        val meta = buildList {
                            if (task.size > 0) add(Format.size(task.size))
                            if (task.addTime > 0) add(Format.dateTime(task.addTime))
                        }
                        if (meta.isNotEmpty()) {
                            Text(
                                "· " + meta.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = C.TextTertiary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                // 单入口 ⋮：打开所在目录 / 删除。两个常驻图标并排时，卡片右缘比左边的
                // 标题还热闹；收进菜单后一眼只剩一个控件。
                if (!selectMode) {
                    var actionsOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { actionsOpen = true }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = "任务操作",
                                tint = C.TextTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                            if (task.status == 2) {
                                DropdownMenuItem(
                                    text = { Text("打开所在目录") },
                                    leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                                    onClick = {
                                        actionsOpen = false
                                        onJump()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("删除任务") },
                                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                                onClick = {
                                    actionsOpen = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }

            // 进度区：桌面固定 20dp 保持两列等高；手机只有进行中任务才占位，
            // 已完成 / 失败卡片直接收掉这块空白
            val active = task.status == 1 || task.status == 0
            if (active || !compact) {
                Box(
                    Modifier.fillMaxWidth().height(if (compact) 14.dp else 20.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (active) {
                        val p = Format.percent(task.percentDone) / 100f
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(1.5.dp))
                                    .background(C.Divider),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(p.coerceIn(0f, 1f))
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(1.5.dp))
                                        .background(if (task.status == 1) C.Accent else C.AmberFg),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                Format.percentText(task.percentDone),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = C.TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 状态 → 圆点语义：只有进行中/失败给彩色文字，已完成只留一个绿点 */
private fun toneOf(status: Int): StatusTone = when (status) {
    1 -> StatusTone.Info
    2 -> StatusTone.Success
    -1 -> StatusTone.Error
    0 -> StatusTone.Warning
    else -> StatusTone.Neutral
}

@Composable
private fun AddTaskDialog(
    api: OpenApi,
    initial: DownloadPrefs.SaveLocation,
    onDismiss: () -> Unit,
    onPickLocation: (cid: String, name: String) -> Unit,
    onConfirm: (urls: String, wpPathId: String, wpName: String) -> Unit,
    /** 磁力搜索入口（磁力源就绪才非空）：关掉本对话框、打开搜索 */
    onMagnetSearch: (() -> Unit)? = null,
    /** 选完种子后的画面预览（第三方，实验室可关）：开关或 http 缺失就不显示 */
    previewEnabled: Boolean = false,
    previewEndpoint: String = "",
    http: OkHttpClient? = null,
    /** 按文件勾选并提交成功：上层负责关掉对话框、提示结果 */
    onBtSubmitted: (summary: String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var urls by remember { mutableStateOf("") }
    var targetCid by remember { mutableStateOf(initial.cid) }
    var targetName by remember { mutableStateOf(initial.name) }
    var picking by remember { mutableStateOf(false) }
    var torrent by remember { mutableStateOf<Torrent.TorrentInfo?>(null) }
    var torrentBusy by remember { mutableStateOf(false) }
    var torrentError by remember { mutableStateOf<String?>(null) }
    // ---- BT 按文件勾选：本地种子 → 上传 → 云端解析 → 勾选 → add_task_bt ----
    var torrentBytes by remember { mutableStateOf<ByteArray?>(null) }
    var torrentFileName by remember { mutableStateOf("") }
    var btBusy by remember { mutableStateOf(false) }
    var btError by remember { mutableStateOf<String?>(null) }
    var btParsed by remember { mutableStateOf<BtTask.Parsed?>(null) }
    var btSha1 by remember { mutableStateOf("") }
    var btPickCode by remember { mutableStateOf("") }
    var btSavePath by remember { mutableStateOf("") }

    // 粘贴文本里常夹着说明文字，服务端按行拆了也不认 —— 先在本地扫一遍。
    // 放在弹窗 lambda 之外：text 区要展示识别结果、confirm 区要用它提交，两边共用同一份。
    val cleanedLinks = remember(urls) { LinkParser.extractForSubmit(urls) }
    val cleanedText = remember(cleanedLinks) { cleanedLinks.joinToString("\n") }
    val hasCleaned = cleanedLinks.isNotEmpty() && cleanedText != urls.trim()

    // 选择 .torrent 文件 → 本地解析出 info_hash → 生成磁力链填入链接框
    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            torrentBusy = true
            torrentError = null
            btError = null
            btParsed = null
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalArgumentException("无法读取所选文件")
                    }
                    val displayName = withContext(Dispatchers.IO) {
                        context.contentResolver.query(
                            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
                        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    }?.takeIf { it.isNotBlank() }
                        ?: "torrent-${System.currentTimeMillis()}.torrent"
                    val info = Torrent.parse(bytes)
                    torrent = info
                    torrentBytes = bytes
                    torrentFileName = displayName
                    urls = Torrent.buildMagnet(info)
                } catch (e: Exception) {
                    torrent = null
                    torrentBytes = null
                    torrentError = e.message ?: "种子解析失败"
                } finally {
                    torrentBusy = false
                }
            }
        }
    }

    FadeAlertDialog(
        // 上传/解析/提交期间不许关：关了协程还在跑，成功后会对着已经消失的弹窗报结果
        onDismissRequest = { if (!btBusy) onDismiss() },
        title = { Text("添加云下载任务") },
        text = {
            // 粘几百条链接时内容会远超弹窗高度上限（FadeAlertDialog 已限 88% 屏高），
            // 这里给内容区滚动 + 输入框限高（内部滚），否则下方按钮会被顶出屏幕。
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = urls,
                    onValueChange = { urls = it },
                    label = { Text("链接（每行一个）") },
                    placeholder = { Text("HTTP(S)、FTP、磁力链、电驴") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                // 识别出的链接 3 条以内列在下面，点「应用」写回输入框；再多只显示数量。
                // 提交时哪怕用户没点，也直接用识别结果（有识别结果才用，没识别到保留原文）。
                if (cleanedLinks.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "识别到 ${cleanedLinks.size} 条链接",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                if (hasCleaned) {
                                    TextButton(onClick = { urls = cleanedText }) { Text("应用") }
                                }
                            }
                            // 3 条以内逐条预览；再多就只留上面那行的数量提示，不再列链接。
                            // 多条磁力 hash 长得都一样，列 3 条 + "等共 N 条"没有信息量，
                            // 还把下面的按钮往下顶。
                            if (cleanedLinks.size <= 3) {
                                cleanedLinks.forEach { link ->
                                    Text(
                                        link,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // ★ 按钮一行、说明另起一行整宽放：三个元素挤一行时，窄屏（手机）的说明会被
                //    压成 3~4 字一列的"竖排"（用户截图报过）。平板宽屏也适用，高度多一行而已。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = { torrentPicker.launch(arrayOf("*/*")) },
                        enabled = !torrentBusy,
                    ) {
                        Text(if (torrentBusy) "解析中…" else "选择种子文件")
                    }
                    onMagnetSearch?.let {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = it, enabled = !torrentBusy) { Text("磁力搜索") }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "选 .torrent 可勾选文件，或转磁力链整包下载",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                torrent?.let { t ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "已解析：${t.name ?: "未命名"} · ${Format.size(t.totalSize)} · ${t.fileCount} 个文件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // 按文件勾选：种子先传到云盘（接口要按 pick_code + SHA1 校验归属），
                    // 再让云端解析出文件清单。整包提交仍可用下面的「添加」（磁力链）。
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = {
                                val bytes = torrentBytes
                                if (bytes != null) {
                                    val fileName = torrentFileName.ifBlank {
                                        "torrent-${System.currentTimeMillis()}.torrent"
                                    }
                                    val cid = targetCid
                                    btBusy = true
                                    btError = null
                                    scope.launch {
                                        try {
                                            val sha1 = BtTask.sha1Hex(bytes)
                                            val uploaded = Uploader.uploadSmall(
                                                api, fileName, bytes, target = "U_1_$cid",
                                            )
                                            val parsed = BtTask.parseOnCloud(api, uploaded.pickCode, sha1)
                                            btSha1 = sha1
                                            btPickCode = uploaded.pickCode
                                            btSavePath = BtTask.savePathFor(parsed.name)
                                            btParsed = parsed
                                        } catch (e: Exception) {
                                            btError = e.message ?: "准备种子失败"
                                        } finally {
                                            btBusy = false
                                        }
                                    }
                                }
                            },
                            enabled = !btBusy && !torrentBusy && torrentBytes != null,
                        ) { Text(if (btBusy) "准备中…" else "按文件选择…") }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "种子会先存到保存位置",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (btParsed == null) {
                        btError?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    // 选完种子顺手给几张画面（第三方预览，实验室可关）——本地解析给的是"多大/几个文件"，
                    // 这里补的是"长什么样"，推之前能对一眼
                    val client = http
                    if (previewEnabled && client != null) {
                        Spacer(Modifier.height(6.dp))
                        MagnetShotPreview(
                            magnet = Torrent.buildMagnet(t),
                            enabled = true,
                            endpoint = previewEndpoint,
                            http = client,
                        )
                    }
                }
                torrentError?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "保存位置：$targetName",
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = { picking = true }) { Text("选择") }
                }
                Text(
                    "选定即记住，之后手动添加、剪贴板识别、外部 App 唤起的云下载都默认存到这里",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    // 没点「应用」也用识别结果提交（识别不到才退回原文），避免说明文字一起发给服务端
                    val toSubmit = if (cleanedLinks.isNotEmpty()) cleanedText else urls.trim()
                    onConfirm(toSubmit, targetCid, targetName)
                },
                enabled = urls.isNotBlank() && !torrentBusy && !btBusy,
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !btBusy) { Text("取消") } },
    )

    if (picking) {
        FolderPickerDialog(
            api = api,
            title = "选择保存位置",
            onDismiss = { picking = false },
            // 选择器固定从根目录进入（面包屑没有祖先链，从上次位置直接进入会困死在该目录），
            // 当前已保存位置由上方"保存位置：xxx"文案展示，不动"选择"就沿用该值
            onPick = { cid, name ->
                targetCid = cid
                targetName = name
                // 立即持久化：用户只"指定目录"、不立刻提交任务时也要记住
                onPickLocation(cid, name)
                picking = false
            },
        )
    }

    // 云端解析完 → 在「添加任务」上面再压一层勾选面板；取消则退回添加任务，不丢已选目录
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
                        api = api,
                        parsed = parsed,
                        selection = selection,
                        savePath = btSavePath,
                        wpPathId = targetCid,
                        torrentSha1 = btSha1,
                        pickCode = btPickCode,
                    )
                    btBusy = false
                    if (err == null) {
                        btParsed = null
                        onBtSubmitted(
                            "已提交云下载：${parsed.name} · ${selection.size} 个文件 · " +
                                Format.size(parsed.selectedSize(selection)),
                        )
                    } else {
                        btError = err
                    }
                }
            },
        )
    }
}
