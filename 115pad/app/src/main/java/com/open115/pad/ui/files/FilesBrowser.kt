package com.open115.pad.ui.files

import com.open115.pad.ui.theme.LiquidTopBar
import com.open115.pad.ui.theme.liquidGlass
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Color

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Splitscreen
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.open115.pad.data.FileItem
import com.open115.pad.data.SearchFilters
import com.open115.pad.data.isArchiveName
import com.open115.pad.ui.components.FileGridCard
import com.open115.pad.ui.components.FileListRow
import com.open115.pad.ui.components.GalleryScrollRequest
import com.open115.pad.ui.components.SearchHistoryRow
import com.open115.pad.ui.components.EmptyState
import com.open115.pad.ui.components.FileListSkeleton
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 列表条目的稳定身份：既是 LazyColumn/Grid 的 item key，也是滚动位置记忆的锚。
 * 两处**必须共用这一份表达式** —— 锚点是拿它回查下标的，写法一旦分叉就再也对不上。
 * （FilesScreen 的分页去重也用它，所以是包内可见而不是文件私有。）
 */
internal fun fileItemKey(item: FileItem): String = (item.fid ?: "") + "#" + item.fn

private val sortOptions = listOf(
    "file_name" to "按名称",
    "file_size" to "按大小",
    "user_utime" to "按修改时间",
)

/**
 * 任务在跑时给按键图标挂一个小红点（与导航栏那几个红点同一套语义：那边还有活在干）。
 *
 * 有红点的是"关掉面板之后任务还在跑"的两个入口（查找重复 / 生成视频预览图）——
 * 整理任务不用它，整理在跑时顶栏下面本来就有进度横幅。
 */
@Composable
private fun BusyBadge(busy: Boolean, content: @Composable () -> Unit) {
    if (busy) BadgedBox(badge = { Badge() }) { content() } else content()
}

/**
 * 「云任务（云解压 / 导出目录树）还在后台跑、但进度弹窗被收起」时，顶栏下方那条细横幅。
 *
 * 与「分类整理中」那条同款：云任务挂在 transferScope 上，收起弹窗只是不看它、任务照跑，
 * 所以必须留一个"还在干"的入口 —— 点这条横幅＝把进度弹窗叫回来。
 */
@Composable
internal fun WebTaskBanner(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.CloudDownload,
            contentDescription = null,
            tint = com.open115.pad.ui.theme.AppColors.AccentDeep,
            modifier = Modifier.size(14.dp),
        )
        Text(
            "$label · 点开查看进度",
            style = MaterialTheme.typography.labelSmall,
            color = com.open115.pad.ui.theme.AppColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
        )
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = com.open115.pad.ui.theme.AppColors.AccentDeep,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 跳转定位时自动翻页找目标的最大页数（每页最多 1150 项，通常一页就命中） */
private const val HIGHLIGHT_LOCATE_MAX_PAGES = 5

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesBrowserPane(    vm: FilesViewModel,
    ui: FilesViewModel.UiState,
    modifier: Modifier = Modifier,
    searchMode: Boolean,
    onSearchToggle: () -> Unit,
    onActivate: (FileItem) -> Unit,
    /** 预览条双击某帧 / 放大浮层「从此处播放」：与 [onActivate] 同一条播放链，只是带起播位置 */
    onActivateAt: (FileItem, Long) -> Unit = { _, _ -> },
    /** 预览条单击某帧：把放大浮层的请求上交根层级渲染（同大图画廊，Dialog 铺不进系统栏） */
    onStripZoom: (com.open115.pad.ui.components.StripZoomRequest) -> Unit = {},
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    /** 打开「自动清理规则」管理页（开关 + 规则列表） */
    onOpenGarbageRules: () -> Unit = {},
    onRename: (FileItem) -> Unit,
    /** 选中 ≥2 项时的批量重命名入口 */
    onBatchRename: () -> Unit,
    /** 全选 / 取消全选当前显示的条目 */
    onSelectAll: () -> Unit,
    onStar: (FileItem) -> Unit,
    /**
     * 刮削元数据（TMDB）：只对**单个目录**或**单个视频文件**可用 ——
     * 选中一个 → 单条刮削对话框；选中多个 → [onScrapeMany] 一次批量。
     */
    onScrape: (FileItem) -> Unit,
    /** 多选里选了多个可刮条目时：一次批量刮削（复核面板逐条核对再写） */
    onScrapeMany: (List<FileItem>) -> Unit,
    /** 投屏：只对**恰好选中一个视频文件**时可点（投屏一次一部片） */
    onCast: (FileItem) -> Unit,
    /** 视频替换（实验室开关）：选中**一个视频文件**后，把它换进媒体库对应影片的目录 */
    onReplace: (FileItem) -> Unit = {},
    /** 置顶 / 取消置顶：传入当前选择集里可置顶的文件夹（可能为空） */
    onPin: (List<FileItem>) -> Unit,
    onDownload: () -> Unit,
    /** 云解压：把多选里的压缩包交给上层（需要网页会话，没连时上层会先弹扫码） */
    onUnzip: (List<FileItem>) -> Unit = {},
    /** 导出当前目录的目录树（需要网页会话） */
    onExportTree: () -> Unit = {},
    onUpload: () -> Unit,
    onUploadFolder: () -> Unit,
    onCreateFolder: () -> Unit,
    /** 新建文本文件：点顶栏按键，弹全屏编辑器（文件名 + 内容），保存由上层走上传 */
    onCreateFile: () -> Unit = {},
    onOpenFilterRules: () -> Unit,
    /** 分类整理：点顶栏按键，弹确认框（确认与否由 FilesScreen 决定） */
    onOrganize: () -> Unit = {},
    /** 查找重复文件：点顶栏按键，把"从当前层开始扫"的请求交给上层，面板渲染在内容区之上 */
    onFindDuplicates: () -> Unit = {},
    /** 生成视频预览图：同上，把"从当前层开始抓帧"的请求交给上层（只读，不动云端） */
    onGeneratePreviews: () -> Unit = {},
    /** 查重任务在跑（面板关掉之后任务照跑，红点是"还在干"的唯一指示） */
    dupBusy: Boolean = false,
    /** 预览图任务在跑：同上 */
    previewBusy: Boolean = false,
    /**
     * 云任务（云解压 / 导出目录树）在后台跑、进度弹窗被收起时的横幅文案（如"云解压：45%"）。
     * null = 不显示；非 null 时顶栏下方挂一条细横幅，点它把弹窗叫回来。
     */
    hiddenWebTask: String? = null,
    /** 点上面那条横幅：重新显示云任务的进度弹窗 */
    onShowWebTask: () -> Unit = {},
    /** 列表里是否显示视频预览条（设置 → 界面可关） */
    showVideoStrip: Boolean = true,
    /** 视频替换的实验室开关：关时多选栏根本没有「替换」键（默认关） */
    videoReplaceEnabled: Boolean = false,
    /** 双面板模式开关：开=内容区换成左右两栏（类 MT 管理器，跨栏快速移动） */
    dualPaneOn: Boolean = false,
    onToggleDualPane: () -> Unit = {},
    /** 分类整理进行中的进度快照；null 或 running=false 时横幅不显示 */
    organizing: com.open115.pad.data.FileOrganizer.Progress? = null,
    /** 横幅上的「例外」（勾选不整理的文件/夹，执行中随时可改）与「停止」 */
    onOrganizeExclusions: () -> Unit = {},
    onStopOrganize: () -> Unit = {},
    /** 拖动到快捷目录的会话；null（窄屏没有侧栏）时拖动整体不启用 */
    quickDirDrag: QuickDirDragHost? = null,
    /** 拖到快捷目录条目上松手：把当前多选移过去 */
    onQuickDirDrop: (cid: String, name: String) -> Unit = { _, _ -> },
) {
    var sortMenuOpen by remember { mutableStateOf(false) }
    // 列表/网格滚动状态在这层就建好：顶栏的排序菜单（切换"文件夹优先"后回顶）和
    // 下方的滚动记忆/恢复都要用（原先只在内容区里声明，顶栏够不着）
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    /** 漏斗的显示规则选择器：无规则目录选一条应用，已有规则可换 */
    var filterPickerOpen by remember { mutableStateOf(false) }
    val filterOn by vm.filterOn.collectAsState()
    val enabledSchemes by vm.enabledSchemes.collectAsState()
    val dirAssignments by vm.dirAssignments.collectAsState()

    // 置顶条目的 fid 集合。搜索模式下不标（那时不重排，标了反而误导）
    val pinnedIds: Set<String> = if (ui.searching) emptySet() else ui.pinnedIds.toSet()

    // 拖到快捷目录时要拿着走的多选快照：每个拖动源共用一份，begin 时交给 host 存档
    val dragSnapshot = ui.items.filter { it.fid in ui.selection }

    // 条目最近浏览时间（播放/看图/读文本三类操作记录）：列表模式给看过的条目补一行
    val viewTimes by vm.viewTimes.collectAsState()
    // 最近搜索：搜索框为空时铺在筛选胶囊下面
    val searchHistory by vm.searchHistoryFlow.collectAsState(initial = emptyList())

    Column(modifier) {
        if (searchMode) {
            SearchBarInline(
                initial = ui.searchQuery,
                inCurrent = ui.searchInCurrent,
                days = ui.searchDays,
                currentDirName = ui.stack.last().name,
                history = searchHistory,
                onSearch = { vm.search(it) },
                onScope = vm::setSearchScope,
                onDays = vm::setSearchDays,
                onClearHistory = { vm.clearSearchHistory() },
                onClose = onSearchToggle,
            )
        } else {
            LiquidTopBar(
                title = {
                    Column {
                        Text(ui.stack.last().name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (ui.count > 0 && !ui.loading) {
                            // 过滤开启时带上方案名，让用户知道当前生效的是哪条显示规则
                            val suffix = ui.activeFilter?.let { " · 显示规则「${it.name}」" } ?: ""
                            Text(
                                "${ui.display.size}/${ui.count} 项$suffix",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (ui.stack.size > 1) {
                        IconButton(onClick = { vm.popDir() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回上级")
                        }
                    }
                },
                actions = {
                    // 顶栏按键按"主次"分三层，宽屏和窄屏用同一套：
                    //   · 主操作：上传做成带文字的实心胶囊，一眼能找到（手机窄屏只留图标）；
                    //   · 高频：过滤 / 搜索 / 排序 / 视图 / 新建 / 刷新，平铺；
                    //   · 低频大动作：分类整理 / 查找重复 / 预览图 / 双面板，一律收进「⋮」。
                    // 以前宽屏把 11 个图标等距排开，扫一眼分不出哪个更重要，也挤掉了标题的位置。
                    // ★ TopAppBar 会把这条量成整屏宽、贴左边摆，会盖住左上角的返回箭头（看着像
                    //   "图标重合"、箭头还点不动）—— 有返回键时左边留出它的位置，滚动只发生在留白右侧。
                    val compactWidth = LocalConfiguration.current.screenWidthDp < 600
                    val backInset = if (compactWidth && ui.stack.size > 1) 48.dp else 0.dp

                    // 高频按键：过滤 / 搜索 / 排序 / 视图 / 新建（文件夹·文本文件）/ 上传 / 刷新
                    val mainActions: @Composable () -> Unit = {
                        // 入口 B：显示规则选择器（漏斗）。
                        // 有已启用的方案 → 弹选择器：本目录没规则就选一条应用，已有规则就换一条；
                        // 一条方案都没有 → 跳转规则配置中心（而不是做成点不动的死按钮）。
                        val hasScheme by vm.hasEnabledScheme.collectAsState()
                        IconButton(
                            onClick = {
                                if (hasScheme) filterPickerOpen = true else onOpenFilterRules()
                            },
                        ) {
                            Icon(
                                Icons.Outlined.FilterAlt,
                                contentDescription = if (hasScheme) "显示规则：选择本目录规则" else "显示规则：去创建规则",
                                tint = when {
                                    // 过滤生效中：主色高亮（开关开 + 当前目录解析出了方案）
                                    hasScheme && filterOn && ui.activeFilter != null ->
                                        MaterialTheme.colorScheme.primary
                                    // 未生效时和同排其他图标同色（原来用 onSurfaceVariant，
                                    // 一屏里只有它偏浅，看着像被禁用）
                                    else -> LocalContentColor.current
                                },
                            )
                        }
                        IconButton(onClick = onSearchToggle) {
                            Icon(Icons.Outlined.Search, contentDescription = "搜索")
                        }
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.Outlined.FilterList, contentDescription = "排序")
                            }
                            DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                                // 点任意规则只写入当前目录（下级默认继承），不改其他目录。
                                sortOptions.forEach { (key, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        leadingIcon = {
                                            if (ui.order == key) {
                                                Icon(Icons.Outlined.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            vm.setSort(key, ui.asc)
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (ui.asc == 1) "改为降序" else "改为升序") },
                                    onClick = {
                                        vm.setSort(ui.order, if (ui.asc == 1) 0 else 1)
                                        sortMenuOpen = false
                                    },
                                )
                                HorizontalDivider()
                                // 文件夹优先：与排序键正交的显示开关（勾选态，点了不关菜单、就地看到变化）。
                                // 顺序整份变了要回顶：LazyColumn 会按条目 key 把"正看着的那条"钉在原位，
                                // 新排到前面的条目落在视口上方，不回顶看起来像没生效
                                DropdownMenuItem(
                                    text = { Text("文件夹优先") },
                                    leadingIcon = {
                                        if (ui.folderFirst) {
                                            Icon(Icons.Outlined.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        vm.setFolderFirst(!ui.folderFirst)
                                        scope.launch {
                                            if (ui.viewMode != 0) gridState.scrollToItem(0)
                                            else listState.scrollToItem(0)
                                        }
                                    },
                                )
                            }
                        }
                        // 视图三态循环：列表 → 小图标 → 大图标。图标显示当前模式
                        IconButton(onClick = { vm.setViewMode((ui.viewMode + 1) % 3) }) {
                            Icon(
                                when (ui.viewMode) {
                                    0 -> Icons.Outlined.ViewList
                                    1 -> Icons.Outlined.GridView
                                    else -> Icons.Outlined.Dashboard
                                },
                                contentDescription = "切换视图（列表 / 小图标 / 大图标）",
                            )
                        }
                        // 新建：文件夹 / 文本文件 二选一，和下面的「上传」同款下拉——
                        // 两个「新建」在顶栏占掉两个图标，合成一个入口后这两种用法都还在
                        var newMenuOpen by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { newMenuOpen = true }) {
                                Icon(Icons.Outlined.CreateNewFolder, contentDescription = "新建")
                            }
                            DropdownMenu(expanded = newMenuOpen, onDismissRequest = { newMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("新建文件夹") },
                                    leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                                    onClick = {
                                        newMenuOpen = false
                                        onCreateFolder()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("新建文本文件") },
                                    leadingIcon = { Icon(Icons.Outlined.NoteAdd, contentDescription = null) },
                                    onClick = {
                                        newMenuOpen = false
                                        onCreateFile()
                                    },
                                )
                            }
                        }
                        // 上传：文件 / 文件夹（SAF 目录树）二选一
                        var uploadMenuOpen by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { uploadMenuOpen = true }) {
                                Icon(Icons.Outlined.Upload, contentDescription = "上传")
                            }
                            DropdownMenu(expanded = uploadMenuOpen, onDismissRequest = { uploadMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("上传文件") },
                                    leadingIcon = { Icon(Icons.Outlined.Upload, contentDescription = null) },
                                    onClick = {
                                        uploadMenuOpen = false
                                        onUpload()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("上传文件夹") },
                                    leadingIcon = { Icon(Icons.Outlined.DriveFileMove, contentDescription = null) },
                                    onClick = {
                                        uploadMenuOpen = false
                                        onUploadFolder()
                                    },
                                )
                            }
                        }
                        IconButton(onClick = { vm.refresh() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                        }
                    }

                    // ⋮ 溢出菜单：低频的大动作。查找重复 / 预览图在跑时按键挂红点
                    // （面板关掉后红点是"还在干"的唯一指示），菜单项里也写明"运行中"。
                    val overflowMenu: @Composable () -> Unit = {
                        var overflowOpen by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                BusyBadge(dupBusy || previewBusy) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                                }
                            }
                            DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("分类整理当前目录") },
                                    leadingIcon = { Icon(Icons.Outlined.Category, contentDescription = null) },
                                    onClick = {
                                        overflowOpen = false
                                        onOrganize()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (dupBusy) "查找重复 · 运行中" else "查找重复") },
                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        overflowOpen = false
                                        onFindDuplicates()
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (previewBusy) "生成视频预览图 · 运行中" else "生成视频预览图")
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Collections, contentDescription = null) },
                                    onClick = {
                                        overflowOpen = false
                                        onGeneratePreviews()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("导出目录树（当前目录）") },
                                    leadingIcon = { Icon(Icons.Outlined.AccountTree, contentDescription = null) },
                                    // 搜索结果不是"当前目录"的内容，导出会让人对不上号
                                    enabled = !ui.searching,
                                    onClick = {
                                        overflowOpen = false
                                        onExportTree()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("自动清理规则") },
                                    leadingIcon = { Icon(Icons.Outlined.Report, contentDescription = null) },
                                    onClick = {
                                        overflowOpen = false
                                        onOpenGarbageRules()
                                    },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (dualPaneOn) "退出双面板" else "双面板模式") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.Splitscreen,
                                            contentDescription = null,
                                            tint = if (dualPaneOn) MaterialTheme.colorScheme.primary
                                            else LocalContentColor.current,
                                        )
                                    },
                                    onClick = {
                                        overflowOpen = false
                                        onToggleDualPane()
                                    },
                                )
                            }
                        }
                    }

                    if (compactWidth) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = backInset),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { mainActions() }
                            overflowMenu()
                        }
                    } else {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            mainActions()
                            overflowMenu()
                        }
                    }
                },
            )

            // 顶栏玻璃自带底部 10dp 呼吸缝，下面直接接进度条/分类胶囊

            // 分页加载进度条：下滑自动加载更多页时，可视化"已加载 / 总数"。
            // 全部加载完（items.size == count）后自动消失；
            // 看的是原始加载量（ui.items），不受高级过滤影响。
            if (ui.count > 0 && ui.items.size < ui.count) {
                LinearProgressIndicator(
                    progress = {
                        (ui.items.size.toFloat() / ui.count.toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
            }

            // 面包屑：像 Windows 资源管理器一样，点任意上级目录即可直接跳转。
            // 末段是当前目录（主色、不可点）；其余为可点的中间目录（带涟漪反馈）。
            // 根目录不画：标题已经写着「全部文件」，再挂一条同样的面包屑等于把同一句话说两遍。
            val pathState = rememberLazyListState()
            LaunchedEffect(ui.stack.size, ui.stack.lastOrNull()?.cid) {
                if (ui.stack.isNotEmpty()) pathState.animateScrollToItem(ui.stack.lastIndex)
            }
            if (ui.stack.size > 1) {
                LazyRow(
                    state = pathState,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(ui.stack) { i, entry ->
                        val isCurrent = i == ui.stack.lastIndex
                        Text(
                            entry.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) com.open115.pad.ui.theme.AppColors.AccentDeep
                            else com.open115.pad.ui.theme.AppColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable(enabled = !isCurrent) { vm.jumpTo(i) }
                                .padding(vertical = 6.dp)
                                .let { m ->
                                    if (i < ui.stack.lastIndex) m.padding(end = 4.dp) else m
                                }
                                .let { m ->
                                    if (i > 0) m.padding(start = 4.dp) else m
                                },
                        )
                        if (i < ui.stack.lastIndex) {
                            Icon(
                                Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(0.dp),
                            )
                        }
                    }
                }
            }

            // 从搜索结果点进来的提示条：目录内容与搜索结果一眼分不清，这条同时告诉用户
            // "这层是从哪儿来的"和"怎么回去" —— 点它、按返回键、按返回箭头都是同一个动作
            // （见 FilesViewModel.backToSearchResults）。只在从结果进来的这一支里出现。
            ui.searchBackQuery?.let { q ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.backToSearchResults() }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = null,
                        tint = com.open115.pad.ui.theme.AppColors.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "来自搜索「$q」",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.open115.pad.ui.theme.AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                    Text(
                        "回到结果",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.open115.pad.ui.theme.AppColors.AccentDeep,
                    )
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = com.open115.pad.ui.theme.AppColors.AccentDeep,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // 云任务被收起后的细横幅：任务还在跑，这里既报进度也是"把弹窗叫回来"的入口
            hiddenWebTask?.let { label -> WebTaskBanner(label, onShowWebTask) }

            // 分类整理进行中的横幅（与"来自搜索"提示条同款样式）：
            // 扫描阶段报"扫了几个目录、见了几个文件"，移动阶段报"移了几个/共几个"。
            // 任务在应用级跑，这里只是它的一面仪表盘 —— 人切走了再回来，横幅照常挂着
            organizing?.takeIf { it.running }?.let { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Category,
                        contentDescription = null,
                        tint = com.open115.pad.ui.theme.AppColors.AccentDeep,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        when (p.phase) {
                            com.open115.pad.data.FileOrganizer.Phase.MOVE ->
                                "分类整理中：已移动 ${p.movedFiles}/${p.totalToMove} 项" +
                                    (if (p.failed > 0) "，失败 ${p.failed}" else "")
                            com.open115.pad.data.FileOrganizer.Phase.CLEANUP ->
                                "分类整理中：正在清理空文件夹…"
                            else ->
                                "分类整理中：已扫描 ${p.scannedDirs} 个目录，发现 ${p.foundFiles} 个文件"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = com.open115.pad.ui.theme.AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                    Text(
                        "例外",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.open115.pad.ui.theme.AppColors.AccentDeep,
                        modifier = Modifier
                            .clickable { onOrganizeExclusions() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Text(
                        "停止",
                        style = MaterialTheme.typography.labelSmall,
                        color = com.open115.pad.ui.theme.AppColors.AccentDeep,
                        modifier = Modifier
                            .clickable { onStopOrganize() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            // 分类筛选：轻量分段胶囊（无粗边框）
            // 和下面的列表收进同一个 1240dp 容器：以前胶囊贴着左边缘、列表居中 960dp，
            // 宽屏上两排从不同的 x 起头，一眼就不齐。
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                LazyRow(
                    modifier = Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(filterTypes.size) { i ->
                        val (label, type) = filterTypes[i]
                        com.open115.pad.ui.theme.AppChip(
                            label = label,
                            selected = ui.typeFilter == type,
                            onClick = { vm.setType(type) },
                        )
                    }
                    item {
                        com.open115.pad.ui.theme.AppChip(
                            label = "星标",
                            selected = ui.starOnly,
                            onClick = { vm.toggleStarOnly() },
                            leading = {
                                Icon(
                                    if (ui.starOnly) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                    contentDescription = null,
                                    tint = if (ui.starOnly) com.open115.pad.ui.theme.AppColors.AccentDeep
                                    else com.open115.pad.ui.theme.AppColors.TextSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                            },
                        )
                    }
                }
            }
        }

        // ---- 列表/网格的滚动状态（必须提升到下面的 when 之外）----
        // ① 建在 when 分支里的话，一旦切到"加载中/空目录/错误"分支状态就被销毁，再回到列表
        //    会从顶部开始（返回上级、刷新、切视图、退出播放/看图回来都可能踩到）；
        // ② 提升后它始终在组合中，rememberSaveable 的存档才会被登记，配置变更/重创建后可恢复；
        // ③ 另外按目录 cid 分别记住滚动位置：从子目录返回上级、或在目录间跳转时回到原处，
        //    而不是继承上一个目录的偏移——子目录内容短时偏移会被夹到 0，返回上级就成了"回弹到顶部"。
        // 位置记的是"第一个可见项的**条目 key** + 偏移"，不是下标。
        // 下标会随列表内容与顺序漂：置顶项会浮到最前、搜索结果不重排、改过滤会换一套列表，
        // 而 LazyColumn 自己又按条目 key 锚定（内容整表替换时它把"人眼刚看到的那一条"
        // 留在原位）—— 实测根目录首行的置顶项一进出搜索就从 index 0 变 index 3，
        // 记下标的话"回到目录"就落在列表中间。按 key 找回它在新列表里的下标才对得上人眼。
        val listScroll = remember { mutableStateMapOf<String, Pair<String?, Int>>() }
        val gridScroll = remember { mutableStateMapOf<String, Pair<String?, Int>>() }
        /** 当前视口第一项的条目 key（列表为空时 null） */
        fun listAnchor(): Pair<String?, Int> =
            (listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String) to
                listState.firstVisibleItemScrollOffset

        fun gridAnchor(): Pair<String?, Int> =
            (gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String) to
                gridState.firstVisibleItemScrollOffset

        /** 条目 key 在列表里的下标；找不到（被删了/换了目录）就回顶部 */
        fun anchorIndex(key: String?): Int {
            if (key == null) return 0
            val i = ui.display.indexOfFirst { fileItemKey(it) == key }
            return if (i < 0) 0 else i
        }

        /** 这一条是不是本次跳转要指认的目标：优先按 file_id，其次按文件名 */
        fun isHighlightTarget(item: FileItem): Boolean =
            (ui.highlightFid != null && item.fid == ui.highlightFid) ||
                (ui.highlight != null && item.fn == ui.highlight)

        /** 条目高亮目标在列表里的下标；没有高亮 / 不在当前列表里 = -1 */
        fun highlightIndex(): Int {
            if (ui.highlight == null && ui.highlightFid == null) return -1
            return ui.display.indexOfFirst { isHighlightTarget(it) }
        }

        /** 这一条是不是"从操作记录 / 云下载跳过来要指认的"；是就给出这次请求的序号，不是 = null */
        fun highlightSeqOf(item: FileItem): Long? =
            if (isHighlightTarget(item)) ui.highlightSeq else null

        // 滚动位置记忆的键 = ui.displayKey（目录 cid；**搜索结果单独一档**，"search:关键词"进键）——
        // 结果列表与来源目录的列表根本不是一回事，共用一份偏移只会互相串位。
        //
        // 为什么不再"键变化那一刻补存旧键的位置"：那一刻 items 可能已经被新目录的数据换掉了
        // （缓存命中的话还是同步换的），存下去的是新列表的锚点，等于把旧位置记坏 ——
        // "从子目录返回上级，有很大概率回不到原位置"的真因正是它（新目录的 display 一到、
        // 待恢复标记已被消费，恢复就再也不会发生了）。改成**实时跟踪**：数据属于哪个视角
        // （displayKey），锚点就记在哪个键下；键变化的瞬间显示的还是旧数据时，旧键的值根本不动。

        // 【恢复】displayKey 变化 = 新视角的数据连同派生列表真的到了：滚回它自己的旧位置。
        // 必须声明在【跟踪】前面：同一帧里先恢复、跟踪效果晚一点才开始写，待恢复的值不会被覆写。
        LaunchedEffect(ui.displayKey) {
            val key = ui.displayKey ?: return@LaunchedEffect
            // "从操作记录跳过来指认某个文件"且目标在列表里：滚动交给下面那个效果，
            // 这里不恢复旧锚点（两者都想动同一个列表，只会互相打架）；
            // 返回上级的闪烁（scrollToHighlight=false）不在此列，照常恢复位置
            if ((ui.highlight != null || ui.highlightFid != null) &&
                ui.scrollToHighlight && highlightIndex() >= 0
            ) return@LaunchedEffect
            // 只恢复当前显示模式那一份；没有记录（首次进这个目录）就从顶部开始
            val saved = if (ui.viewMode != 0) gridScroll[key] else listScroll[key]
            if (saved == null) return@LaunchedEffect
            runCatching {
                if (ui.viewMode != 0) {
                    gridState.scrollToItem(anchorIndex(saved.first), saved.second)
                } else {
                    listState.scrollToItem(anchorIndex(saved.first), saved.second)
                }
            }
        }

        // 【跟踪】边看边记：当前显示模式的锚点实时写进当前 displayKey 名下（另一个模式没在
        // 显示，别去碰它）。恢复那次 scrollToItem 引起的锚点变化也会写回来 —— 写的就是同一位置。
        LaunchedEffect(ui.displayKey, ui.viewMode) {
            val key = ui.displayKey ?: return@LaunchedEffect
            if (ui.viewMode != 0) {
                snapshotFlow { gridAnchor() }.collect { gridScroll[key] = it }
            } else {
                snapshotFlow { listAnchor() }.collect { listScroll[key] = it }
            }
        }

        // 高亮的那一条要**滚进视野**（仅限"要滚动"的指认，见 UiState.scrollToHighlight）：
        // 落在屏幕外的高亮等于没加。同一序号只滚一次（用户之后自己翻页/加载更多都不再动列表）；
        // 目标暂时不在当前列表里（还在分页路上）就不标记，等 display 变化后重试。
        var scrolledSeq by remember { mutableStateOf(-1L) }

        // 跳转目标可能在后面的分页里（云下载保存目录 / 操作记录）：自动继续翻页直到找到它。
        // 上限 HIGHLIGHT_LOCATE_MAX_PAGES 页、出错即停，避免目标已删除/改名时无限请求。
        var locateLoads by remember(ui.highlightSeq) { mutableIntStateOf(0) }
        LaunchedEffect(ui.highlightSeq, ui.display, ui.count, ui.loading, ui.loadingMore, ui.error) {
            if ((ui.highlight == null && ui.highlightFid == null) ||
                !ui.scrollToHighlight || ui.searching
            ) return@LaunchedEffect
            // displayKey 才和 ui.display 同步更新；只比 dataKey 会碰到「items/dataKey 已换目录、
            // display 还是旧目录」的中间帧，拿旧列表匹配会误判目标已出现
            if (ui.displayKey != ui.stack.last().cid) return@LaunchedEffect
            if (highlightIndex() >= 0) return@LaunchedEffect
            if (ui.loading || ui.loadingMore || ui.error != null) return@LaunchedEffect
            if (locateLoads >= HIGHLIGHT_LOCATE_MAX_PAGES) return@LaunchedEffect
            if (ui.items.size >= ui.count) return@LaunchedEffect
            locateLoads++
            vm.loadMore()
        }

        LaunchedEffect(ui.highlightSeq, ui.display, ui.scrollToHighlight) {
            if ((ui.highlight == null && ui.highlightFid == null) ||
                !ui.scrollToHighlight || ui.highlightSeq == scrolledSeq ||
                // displayKey 还是上一个目录（新目录的派生列表尚未到）：此时 display 还是旧目录内容，
                // 不能拿旧列表去匹配目标（file_id 可能恰好是正在打开的那个目录），更不能记 scrolledSeq
                ui.searching || ui.displayKey != ui.stack.last().cid
            ) {
                return@LaunchedEffect
            }
            val i = highlightIndex()
            if (i < 0) return@LaunchedEffect
            try {
                // 用瞬间定位而不是 animateScrollToItem：跳转目标可能在几百项之后，动画途中
                // 列表一旦因缓存刷新/预览图到位而更新，effect 会被取消；取消又被 runCatching
                // 吞掉、或提前记了 scrolledSeq，结果就是停在半路（滚不到目标）。
                if (ui.viewMode != 0) gridState.scrollToItem(i) else listState.scrollToItem(i)
                // 真正定位成功后才记账，防止中途被取消后不再重试
                scrolledSeq = ui.highlightSeq
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // 列表不在组合中（切到空态等）时这次没滚成；下一次 display 变化会再试
            }
        }

        // 【画廊退场联动】瓦片不在屏上时（图片翻出去太多被 LazyList 注销），请列表滚动到
        // 当前这张：列表跟着退场一起动（背景随退场放亮，滚动全程看得见），瓦片重新进入
        // 组合登记 bounds 后，退场飞行才有落点；退出后列表也正好停在浏览到的那张上。
        // ★ 以 ui.display 为 key：闭包里读到的 display 必须是当前数据（state 类实例每帧都换）。
        LaunchedEffect(ui.display) {
            snapshotFlow { GalleryScrollRequest.pending }.collect { req ->
                if (req == null) return@collect
                val (pc, _) = req
                val idx = ui.display.indexOfFirst { it.pc == pc }
                if (idx >= 0) {
                    runCatching {
                        if (ui.viewMode != 0) gridState.animateScrollToItem(idx)
                        else listState.animateScrollToItem(idx)
                    }
                }
                GalleryScrollRequest.consume()
            }
        }

        // 宽屏防拉伸：列表/网格收进 960dp 居中容器（和上方筛选胶囊同宽），手机端自然占满
        Box(Modifier.weight(1f)) {
            com.open115.pad.ui.theme.AdaptiveBody(Modifier.fillMaxSize()) {
            when {
                // 加载：用和真实行同尺寸的骨架，数据一到原地换字，不从转圈图跳一屏
                ui.loading && ui.items.isEmpty() -> FileListSkeleton(8)

                ui.error != null && ui.items.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.CloudOff,
                    title = "加载失败",
                    hint = ui.error,
                    action = {
                        TextButton(onClick = { vm.refresh() }) { Text("重试") }
                    },
                )

                // 目录里有东西但被方案筛光了：明确告诉用户，而不是误报"空文件夹"
                ui.display.isEmpty() && ui.items.isNotEmpty() -> EmptyState(
                    icon = Icons.Outlined.FilterAlt,
                    title = "没有符合「${ui.activeFilter?.name ?: ""}」的文件",
                    hint = "关掉显示规则，或到「文件规则」里放宽条件",
                )

                ui.display.isEmpty() -> if (ui.searching) {
                    EmptyState(
                        icon = Icons.Outlined.Search,
                        title = "没有找到相关文件",
                        hint = "换个关键词，或清空搜索框",
                    )
                } else {
                    EmptyState(
                        icon = Icons.Outlined.FolderOpen,
                        title = "这个文件夹是空的",
                        hint = "可以上传文件，或新建文件夹",
                    )
                }

                ui.viewMode != 0 -> {
                    val gridGap = com.open115.pad.ui.theme.LocalWallpaperGlass.current.gapDp
                        .coerceIn(0, 16).dp
                    LaunchedEffect(gridState, ui.display.size, ui.searchQuery) {
                        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
                            .collect { last ->
                                if (last != null && last >= ui.display.size - 8) vm.loadMore()
                            }
                    }
                    // 大图标模式：格子下限 110 → 170dp，宽屏列数明显变少、图更大
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (ui.viewMode == 2) 170.dp else 110.dp),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(gridGap),
                        horizontalArrangement = Arrangement.spacedBy(gridGap),
                    ) {
                        items(ui.display, key = { fileItemKey(it) }) { item ->
                            QuickDirDragSource(
                                enabled = ui.selectMode,
                                host = quickDirDrag,
                                onDrop = onQuickDirDrop,
                                snapshot = dragSnapshot,
                            ) {
                                FileGridCard(
                                    item = item,
                                    pinned = item.fid in pinnedIds,
                                    selectMode = ui.selectMode,
                                    selected = item.fid in ui.selection,
                                    large = ui.viewMode == 2,
                                    highlightSeq = highlightSeqOf(item),
                                    newMark = ui.newMarkEnabled && !ui.searching && item.fn in ui.newMarks,
                                    onClick = { onActivate(item) },
                                    onLongClick = if (ui.selectMode) null else ({ vm.toggleSelect(item.fid) }),
                                )
                            }
                        }
                    }
                }

                else -> {
                    LaunchedEffect(listState, ui.display.size, ui.searchQuery) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
                            .collect { last ->
                                if (last != null && last >= ui.display.size - 8) vm.loadMore()
                            }
                    }
                    val rowContent: @Composable (com.open115.pad.data.FileItem) -> Unit = { item ->
                        QuickDirDragSource(
                            enabled = ui.selectMode,
                            host = quickDirDrag,
                            onDrop = onQuickDirDrop,
                            snapshot = dragSnapshot,
                        ) {
                            FileListRow(
                                item = item,
                                showVideoStrip = showVideoStrip,
                                pinned = item.fid in pinnedIds,
                                selectMode = ui.selectMode,
                                selected = item.fid in ui.selection,
                                lastViewed = viewTimes["${ui.stack.last().cid}/${item.fn}"] ?: 0L,
                                highlightSeq = highlightSeqOf(item),
                                newMark = ui.newMarkEnabled && !ui.searching && item.fn in ui.newMarks,
                                onClick = { onActivate(item) },
                                onPlayAtProgress = onActivateAt,
                                onZoomOpen = { bounds, index, count, durationSec ->
                                    item.pc?.let { pc ->
                                        onStripZoom(
                                            com.open115.pad.ui.components.StripZoomRequest(
                                                pc = pc,
                                                count = count,
                                                index = index,
                                                durationSec = durationSec,
                                                // 「从此处播放」与双击跳转同一条链
                                                onPlay = { startMs -> onActivateAt(item, startMs) },
                                                label = item.fn,
                                                // 浮层"从这一格长出来"的进出场锚点
                                                originBounds = bounds,
                                            )
                                        )
                                    }
                                },
                                // 多选态长按让位给"拖动"（见 QuickDirDragSource 注释），增删选择走勾选框/点按
                                onLongClick = if (ui.selectMode) null else ({ vm.toggleSelect(item.fid) }),
                            )
                        }
                    }

                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            listItems(ui.display, key = { fileItemKey(it) }) { item ->
                                rowContent(item)
                            }
                            if (ui.loadingMore) {
                                item {
                                    LinearProgressIndicator(
                                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    )
                                }
                            }
                        }
                }
            }
            }
            // 长目录向顶/向底连续滑动后弹出的回顶火箭与到底按钮：盖在列表/网格右下角，不改变列表内边距
            ScrollEdgeJumpButtons(
                itemCount = ui.display.size,
                loadedCount = ui.items.size,
                totalCount = ui.count,
                loadingMore = ui.loadingMore,
                onLoadMore = vm::loadMore,
                viewMode = ui.viewMode,
                displayKey = ui.displayKey,
                listState = listState,
                gridState = gridState,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }

        // 多选操作栏
        AnimatedVisibility(visible = ui.selectMode) {
            val filesSelected = ui.display.count { it.fid in ui.selection && !it.isDir }
            val single = ui.selection.singleOrNull()?.let { id -> ui.items.firstOrNull { it.fid == id } }
            val barShape = RoundedCornerShape(16.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides com.open115.pad.ui.theme.AppColors.TextPrimary) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .liquidGlass(barShape, elevation = 14.dp)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                IconButton(onClick = { vm.clearSelection() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "取消选择")
                }
                Text(
                    "已选 ${ui.selection.size} 项",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(end = 4.dp),
                )
                // 全选/取消全选：批量改名、移动、删除这些常见操作往往要整个目录一起处理，
                // 一个个点太费事。只作用于**当前显示**的条目（与筛选/搜索/置顶保持一致）。
                val displayedIds = ui.display.mapNotNull { it.fid }
                val allSelected = displayedIds.isNotEmpty() && displayedIds.all { it in ui.selection }
                IconButton(onClick = onSelectAll) {
                    Icon(
                        if (allSelected) Icons.Outlined.Deselect else Icons.Outlined.SelectAll,
                        contentDescription = if (allSelected) "取消全选" else "全选",
                    )
                }
                // ★ 右边这一批动作键在手机模式下放不下（7 个 ×48dp，加上左边那组远超屏宽）：
                //   定长的话靠右的「星标/置顶/删除」被裁掉、怎么点都点不到 —— 所以让**这一批**
                //   横向可滑；左边「取消选择 + 已选 N 项 + 全选」钉住不动（多选时最要紧的
                //   就是这个数与出口，不能跟着滑走）。
                //   weight(1f) 分到的是"扣掉左边固定项之后剩下的宽度"：宽屏下内容比它窄，
                //   Arrangement.End 照样把它们贴右边（与改前完全一样），放不下才滑得动。
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 投屏：长按选中**一个视频文件**后可从这儿直接投（不必先进播放页）。
                    // 恰好一个才可用 —— 一次只投一部片，目录/多选没有意义。
                    val castTarget = ui.items.firstOrNull {
                        it.fid in ui.selection && !it.isDir &&
                            (it.isv == 1 || com.open115.pad.data.media.isVideoFileName(it.fn))
                    }
                    IconButton(
                        onClick = { castTarget?.let(onCast) },
                        enabled = castTarget != null && ui.selection.size == 1,
                    ) {
                        Icon(Icons.Outlined.Cast, contentDescription = "投屏")
                    }
                    // 视频替换（实验室开关）：与投屏同一条"恰好一个视频文件"的准入。
                    // 开关关掉时这个键根本不出现 —— 多选栏在手机上是横向可滑的，塞不下的键越少越好。
                    if (videoReplaceEnabled) {
                        val replaceTarget = ui.items.firstOrNull {
                            it.fid in ui.selection && !it.isDir &&
                                (it.isv == 1 || com.open115.pad.data.media.isVideoFileName(it.fn))
                        }
                        IconButton(
                            onClick = { replaceTarget?.let(onReplace) },
                            enabled = replaceTarget != null && ui.selection.size == 1,
                        ) {
                            Icon(Icons.Outlined.SwapHoriz, contentDescription = "替换")
                        }
                    }
                    IconButton(onClick = onDownload, enabled = filesSelected > 0) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = "下载")
                    }
                    // 云解压：只挑选择集里的压缩包（目录/其它文件忽略），一个都没有就禁用
                    val archiveTargets = ui.items.filter {
                        it.fid in ui.selection && !it.isDir && isArchiveName(it.fn)
                    }
                    IconButton(onClick = { onUnzip(archiveTargets) }, enabled = archiveTargets.isNotEmpty()) {
                        Icon(Icons.Outlined.FolderZip, contentDescription = "云解压")
                    }
                    IconButton(onClick = onMove, enabled = !ui.searching) {
                        Icon(Icons.Outlined.DriveFileMove, contentDescription = "移动")
                    }
                    IconButton(onClick = onCopy, enabled = !ui.searching) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "复制")
                    }
                    // 重命名：单选走原来的对话框（快、老习惯不变），多选才进批量面板
                    IconButton(
                        onClick = { if (single != null) onRename(single) else onBatchRename() },
                        enabled = ui.selection.isNotEmpty(),
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = "重命名")
                    }
                    IconButton(onClick = { single?.let(onStar) }, enabled = single != null) {
                        Icon(Icons.Outlined.StarBorder, contentDescription = "星标")
                    }
                    // 刮削元数据（TMDB）：选中的目录/视频里可刮的那些。
                    // 恰好一个 → 单条对话框；多个 → 一次批量（复核面板逐条核对再写）。
                    val scrapeTargets = ui.items.filter {
                        it.fid in ui.selection && (it.isDir || it.isv == 1 || com.open115.pad.data.media.isVideoFileName(it.fn))
                    }
                    IconButton(
                        onClick = { if (scrapeTargets.size == 1) onScrape(scrapeTargets[0]) else onScrapeMany(scrapeTargets) },
                        enabled = scrapeTargets.isNotEmpty(),
                    ) {
                        Icon(Icons.Outlined.AutoFixHigh, contentDescription = "刮削元数据")
                    }
                    // 置顶：只对文件夹有意义，所以选择集里至少有一个文件夹时按钮才可用
                    //（夹在里面的文件会被忽略）。这些文件夹若已全部置顶，按钮转为实心态。
                    val pinTargets = ui.items.filter { it.isDir && it.fid in ui.selection }
                    val allPinned = pinTargets.isNotEmpty() && pinTargets.all { it.fid in ui.pinnedIds }
                    IconButton(onClick = { onPin(pinTargets) }, enabled = pinTargets.isNotEmpty()) {
                        Icon(
                            if (allPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (allPinned) "取消置顶" else "置顶",
                            tint = if (allPinned) com.open115.pad.ui.theme.AppColors.AccentDeep
                            else androidx.compose.material3.LocalContentColor.current,
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Outlined.Delete, contentDescription = "删除")
                    }
                }
                }
                }
            }
        }
    }

    // 漏斗的规则选择器：无规则的目录选一条应用；已有规则时当前项打勾、选别的即更换。
    // 指派只写"目录 → 方案"，不改方案本身的绑定目录（见 FilterPrefs.assignments）。
    if (filterPickerOpen) {
        val currentCid = ui.stack.last().cid
        com.open115.pad.ui.filter.FilterSchemePickerDialog(
            dirName = ui.stack.last().name,
            schemes = enabledSchemes,
            currentSchemeId = ui.resolvedScheme?.id,
            explicitAssignment = dirAssignments[currentCid],
            filterOn = filterOn,
            onToggleFilter = vm::setFilterOn,
            onPick = { id ->
                filterPickerOpen = false
                vm.applySchemeToCurrentDir(id)
            },
            onPickOff = {
                filterPickerOpen = false
                vm.applySchemeToCurrentDir(com.open115.pad.data.FilterRules.ASSIGN_OFF)
            },
            onFollowInherit = {
                filterPickerOpen = false
                vm.clearCurrentDirAssignment()
            },
            onManage = onOpenFilterRules,
            onDismiss = { filterPickerOpen = false },
        )
    }
}

@Composable
private fun SearchBarInline(
    initial: String,
    inCurrent: Boolean,
    days: Int?,
    currentDirName: String,
    history: List<String> = emptyList(),
    onSearch: (String) -> Unit,
    onScope: (Boolean) -> Unit,
    onDays: (Int?) -> Unit,
    onClearHistory: () -> Unit = {},
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, top = 10.dp, end = 10.dp)
                .liquidGlass(RoundedCornerShape(16.dp), elevation = 14.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("搜索文件名…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(text) }),
                trailingIcon = {
                    androidx.compose.material3.IconButton(onClick = { onSearch(text) }) {
                        Icon(Icons.Outlined.Search, contentDescription = "搜索")
                    }
                },
                leadingIcon = {
                    androidx.compose.material3.IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出搜索")
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(10.dp))
        // 范围 / 时间：服务端搜索接口原生支持 cid 与 gte_day，这里只是把它们露出来。
        // 搜索中改任一项都会立刻按新条件重搜（见 FilesViewModel.setSearchScope/setSearchDays）。
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.open115.pad.ui.theme.AppChip(
                label = "全盘",
                selected = !inCurrent,
                onClick = { onScope(false) },
            )
            com.open115.pad.ui.theme.AppChip(
                label = "当前目录",
                selected = inCurrent,
                onClick = { onScope(true) },
            )
            if (inCurrent) {
                Text(
                    currentDirName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            com.open115.pad.ui.theme.AppChip(
                label = "不限",
                selected = days == null,
                onClick = { onDays(null) },
            )
            SearchFilters.DAY_PRESETS.forEach { (d, label) ->
                com.open115.pad.ui.theme.AppChip(
                    label = label,
                    selected = days == d,
                    onClick = { onDays(d) },
                )
            }
        }
        // 输入框为空时给最近搜索：点一条直接再搜一次；有输入就让位给结果
        if (text.isBlank()) {
            SearchHistoryRow(
                history = history,
                onPick = { q ->
                    text = q
                    onSearch(q)
                },
                onClear = onClearHistory,
            )
        }
        Spacer(Modifier.height(6.dp))
    }
}

/**
 * 「长按拖动多选 → 松手移到快捷目录」的会话状态。
 *
 * 手势侧（文件行，见 [QuickDirDragSource]）写入手指位置；侧栏的快捷目录条目把
 * 自己的窗口边界注册进来做命中判定；拖动徽标浮层读 [position] 画跟随。
 *
 * 只在应用窗口内自绘判定，不走系统拖放协议 —— 高亮、落点、命中的口径全部自己说了算，
 * 也省掉 ClipData 的来回打包。
 *
 * 丝滑的两处口径也在这里定：
 * - [position] 只被 snapshotFlow / 命中判定消费，不进任何重组作用域 —— 手指每动一下
 *   不会再把整个 FilesScreen 拖着重组一遍；
 * - [finish]/[cancel] 不直接散场，留下 [exit] 让幻影播完离场动画（飞进目标行 /
 *   原地淡出）再退出组合。
 */
class QuickDirDragHost {
    /** 拖动进行中（浮层与侧栏高亮都看它） */
    var active by mutableStateOf(false)
        private set

    /** 手指在窗口内的位置（root 坐标） */
    var position by mutableStateOf(Offset.Zero)
        private set

    /** 拾起那刻被抓住的行中心（root 坐标）：幻影从行长出来，而不是凭空弹在指尖旁 */
    var beginAnchor by mutableStateOf(Offset.Zero)
        private set

    /** 当前悬停的快捷目录 cid；null = 不在任何条目上 */
    var hoverCid by mutableStateOf<String?>(null)
        private set

    /** begin 时收下的多选快照：离场动画期间列表可能已经清了选择，幻影画快照不动真数据 */
    var items by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var count by mutableStateOf(0)
        private set

    /** 松手后的离场：drop=true 飞向目标行中心收进去，false 原地淡出；播完由浮层回调 [clearExit] */
    class Exit(val to: Offset?, val drop: Boolean)

    var exit by mutableStateOf<Exit?>(null)
        private set

    // cid -> (目录名, 条目边界)。条目布局一变就重注册（onGloballyPositioned）
    private val targets = mutableStateMapOf<String, Pair<String, Rect>>()

    fun registerTarget(cid: String, name: String, bounds: Rect) {
        targets[cid] = name to bounds
    }

    fun unregisterTarget(cid: String) {
        targets.remove(cid)
    }

    fun begin(at: Offset, anchor: Offset, snapshot: List<FileItem>) {
        active = true
        position = at
        beginAnchor = anchor
        items = snapshot
        count = snapshot.size
        hoverCid = null
        exit = null
    }

    fun dragTo(at: Offset) {
        position = at
        // 迟滞：已悬停的条目外扩一圈才算离开，边缘来回蹭时不至于高亮闪烁
        hoverCid = hoverCid
            ?.takeIf { id -> targets[id]?.second?.inflate(12f)?.contains(at) == true }
            ?: targetAt(at)?.first
    }

    /** 结束拖动：落在快捷目录上返回 (cid, 目录名) 并留下降落动画；没命中留散场动画 */
    fun finish(): Pair<String, String>? {
        // 迟滞期间高亮的就是用户眼里的落点，命中以它为准（精确边界反而会"看着亮着却没接住"）
        val hit = hoverCid?.let { id -> targets[id]?.let { id to it.first } } ?: targetAt(position)
        exit = hit?.let { Exit(targets[it.first]?.second?.center, drop = true) } ?: Exit(null, drop = false)
        reset()
        return hit
    }

    fun cancel() {
        // 只有真拖起来过才有幻影要散场；纵向让位给滚动的"未遂拖动"没有浮层
        if (active) {
            exit = Exit(null, drop = false)
            reset()
        }
    }

    fun clearExit() {
        exit = null
    }

    private fun targetAt(p: Offset): Pair<String, String>? =
        targets.entries.firstOrNull { it.value.second.contains(p) }?.let { it.key to it.value.first }

    private fun reset() {
        active = false
        hoverCid = null
    }
}

/**
 * 给文件行 / 网格卡包一层拖动手势。仅多选态（[enabled] = true）启用，两种拎起方式：
 * **长按**（静置到系统长按时长即拎起，之后任意方向跟随）或**横向快扫**（斜距超过
 * 触摸斜距且横向为主，不等长按）；纵向先动的滑动让给列表滚动。拎起后列表不滚，
 * 松手落在快捷目录条目上就把当前多选移过去。非多选态原样放行事件，长按选择不变。
 *
 * ★ 多选态下调用方必须把行的 onLongClick 传 null：combinedClickable 的长按
 *   触发后会 consumeUntilUp 把后续事件全部消费，拖动手势会立刻收到
 *   "事件已被消费"而取消。
 * ★ 全程在 Initial 遍处理：父节点先于子节点的 clickable 看到事件（Main 遍是
 *   子先父后），拎起后连 UP 一起消费，松手才不会误触行的点按。
 */
@Composable
fun QuickDirDragSource(
    enabled: Boolean,
    host: QuickDirDragHost?,
    onDrop: (cid: String, name: String) -> Unit,
    /** 拖起来要拿着走的多选快照：begin 时交给 host 存一份，松手后列表怎么变都不影响幻影 */
    snapshot: List<FileItem> = emptyList(),
    content: @Composable () -> Unit,
) {
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val currentOnDrop by rememberUpdatedState(onDrop)
    val currentSnapshot by rememberUpdatedState(snapshot)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    Box(
        Modifier
            .onGloballyPositioned { coords = it }
            .pointerInput(enabled, host) {
                if (!enabled || host == null) return@pointerInput
                val slop = viewConfiguration.touchSlop
                val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var total = Offset.Zero
                    var dragging = false
                    var cancelled = false

                    // 阶段一（只旁观不消费）：横向先超斜距 → 立即拎起；纵向先超 → 让位滚动；
                    // 两样都没发生、静置到长按时长 → 拎起（标准"长按拖动"手感）
                    var verdict = withTimeoutOrNull(longPressTimeout) {
                        var v = Pickup.None
                        while (v == Pickup.None) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                v = Pickup.Lifted
                            } else {
                                total += change.positionChange()
                                if (total.getDistance() > slop) {
                                    v = if (kotlin.math.abs(total.x) > kotlin.math.abs(total.y)) {
                                        Pickup.Drag
                                    } else {
                                        Pickup.Scroll
                                    }
                                }
                            }
                        }
                        v
                    } ?: Pickup.Timeout
                    if (verdict == Pickup.Timeout) {
                        // 超时瞬间手指可能刚好抬起（up 落在取消窗口里被错过）：看最新事件再定
                        val change = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) verdict = Pickup.Lifted
                    }
                    when (verdict) {
                        Pickup.Drag, Pickup.Timeout -> dragging = true
                        Pickup.Scroll -> cancelled = true
                        else -> {}
                    }

                    if (dragging) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        coords?.let { c ->
                            host.begin(
                                c.localToRoot(down.position + total),
                                // 锚点 = 被抓住那行的中心：幻影从行长出来才有"拎起来"的连续感
                                c.localToRoot(Offset(c.size.width / 2f, c.size.height / 2f)),
                                currentSnapshot,
                            )
                        }
                    }

                    // 阶段二（已拎起）：任意方向跟随，Initial 遍连 UP 一起消费
                    while (dragging) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        total += change.positionChange()
                        change.consume()
                        if (!change.pressed) break
                        coords?.let { host.dragTo(it.localToRoot(down.position + total)) }
                    }

                    if (dragging) {
                        val hit = host.finish()
                        if (hit != null) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnDrop(hit.first, hit.second)
                        }
                    } else if (cancelled) {
                        host.cancel()
                    }
                }
            },
    ) { content() }
}

/** 手势第一阶段的归宿：横向超斜距=拎起、纵向=让位滚动、半路抬手=普通点按、静置到点=长按拎起 */
private enum class Pickup { Drag, Scroll, Lifted, Timeout, None }
