package com.open115.pad.ui.media

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.open115.pad.data.SearchHistory
import com.open115.pad.data.media.backgroundSourceOf
import com.open115.pad.data.media.WorksSort
import com.open115.pad.data.media.MediaDao
import com.open115.pad.data.media.PinyinText
import com.open115.pad.data.media.SEARCH_PAGE_SIZE
import com.open115.pad.data.media.MediaLibraryEntity
import com.open115.pad.data.media.MediaMigrator
import com.open115.pad.data.media.WorksFilter
import com.open115.pad.data.media.facetsOf
import com.open115.pad.data.media.CardFacets
import com.open115.pad.data.media.cardFacetsOf
import com.open115.pad.data.media.MovieCard
import com.open115.pad.data.media.MovieDeleteResult
import com.open115.pad.data.media.deleteMovie
import com.open115.pad.ui.theme.AdaptiveBody
import com.open115.pad.ui.theme.cachedTone
import com.open115.pad.ui.theme.computeTone
import com.open115.pad.ui.theme.rememberToneColor
import com.open115.pad.ui.components.EmptyState
import com.open115.pad.ui.components.SearchHistoryRow
import com.open115.pad.ui.components.PosterGridSkeleton
import com.open115.pad.ui.components.ToneAwareAsyncImage
import com.open115.pad.ui.components.pressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 背景轮播节奏：20 秒换一张。再快晃眼，再慢看不出在换 */
private const val BACKDROP_ROTATE_MS = 20_000L

/**
 * 一次会话里最多轮几张背景。
 *
 * 每张没缓存过的 fanart 都要一次 downurl + 一次下载，而这是**无人值守**在换的：
 * 一个 200 部的库全轮一遍就是 200 次解析、几十 MB —— 用户只是把墙开着没动。
 * 所以每次进墙**随机取一段**来轮：既有"每次进来看到的不一样"，又把一次会话的额外请求
 * 钉在 20 次以内。第二轮回来时图已经在落盘缓存里，零请求。
 */
private const val BACKDROP_MAX = 20

/**
 * 海报墙：一个媒体库的海报网格。
 *
 * 海报/背景图只有 pick_code，加载时要经 ImageUrlResolver 走 downurl 换直链
 * （115 不给固定图床地址），解析结果有 LRU 缓存，翻页回来不会重复请求。
 */
@Composable
fun PosterWallScreen(
    library: MediaLibraryEntity,
    dao: MediaDao,
    /** 外部刷新信号（详情页删完会把它 +1）：墙在详情浮层下面没被销毁，只靠自己删时加的 tick 不够 */
    refreshKey: Int = 0,
    /** 本页删完通知外面 —— 外面再加 refreshKey，避免两处各存一份状态 */
    onChanged: () -> Unit = {},
    onBack: () -> Unit,
    onOpenMovie: (MovieCard, List<MovieCard>, Int) -> Unit,
    /** 海报的共享元素修饰：由外层把当前转场 scope 包好传进来（墙自己没有 scope） */
    posterShared: (@Composable (MovieCard) -> Modifier)? = null,
    /**
     * 刚点开、现在要退回的那张卡（mediaKey）：退回时把网格挪一点，让它完整露出来。
     * 卡片被顶边裁掉时，飞回来的海报只能停在半截卡上（"海报在最上面、显示不全"）。
     */
    focusMediaKey: String? = null,
    /** 每次"从详情退回墙"都会 +1：墙本身不销毁，靠它触发一次"把目标卡挪进视野" */
    returnTick: Int = 0,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = (context.applicationContext as com.open115.pad.App115).container
    val snackbarHostState = remember { SnackbarHostState() }
    var deleteTarget by remember { mutableStateOf<MovieCard?>(null) }
    /**
     * 多选（勾的是 mediaKey）。长按一张进选择态、再点别的加减，与文件页同一套手势。
     *
     * 为什么把"长按删除"改成"长按进多选"：批量迁移必须有选择态，而一张卡上放不下两套长按语义。
     * 删除没有消失 —— 选择态工具条上还留着（只勾了一部时给），另外详情页里一直有。
     */
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 打开迁移对话框的入参（null = 没开）
    var migrateKeys by remember { mutableStateOf<List<String>?>(null) }
    /** 批量删除确认框里要删几部（0 = 没开） */
    var batchDeleteCount by remember { mutableStateOf(0) }
    // 手机（窄屏）排版：顶栏一行放不下「标题列 + 3 个图标 + 搜索框」，把搜索框换到第二行；
    // 海报网格从 2 列调到 3 列。平板（>=600dp）保持原样
    val compact = LocalConfiguration.current.screenWidthDp < 600

    // 多根库：任一路径匹配即纳入（byLibraryPaths 支持 5 根，更多时逐根查询合并去重）
    // 排序方式（表头那个菜单选的）：与作品页共用同一个设置（存 MediaPrefs）
    val sort by container.mediaPrefs.worksSort.collectAsState(initial = WorksSort.DEFAULT)
    var sortMenu by remember { mutableStateOf(false) }
    // 第一次数据到齐前显示骨架：空列表既可能是"还没查完"也可能是"这个库真的空"
    var loaded by remember(library.id) { mutableStateOf(false) }
    val all by produceState(initialValue = emptyList(), library.rootPaths, refreshKey, sort) {
        val paths = library.rootPaths
        value = if (paths.size <= 5) {
            val p = paths + List(5 - paths.size) { "" }
            dao.byLibraryPaths(p[0], p[1], p[2], p[3], p[4], sort = sort.sql).first()
        } else {
            paths.flatMap { dao.byLibraryPath(it, sort = sort.sql).first() }
                .distinctBy { it.mediaKey }
                .let { list -> sortListInMemory(list, sort) }
        }
        loaded = true
    }
    // 背景轮播用的图：本库顶层条目的 fanart（就是详情页那张背景图）
    val backdrops by produceState(initialValue = emptyList<String>(), library.rootPaths, refreshKey) {
        val paths = library.rootPaths
        value = if (paths.size <= 5) {
            val p = paths + List(5 - paths.size) { "" }
            dao.backdropsInPaths(p[0], p[1], p[2], p[3], p[4])
        } else {
            paths.flatMap { dao.backdropsInPath(it) }
        }
    }

    // ---- 新入库红点：整库落地对比基线（设置「新入库红点标记」开才动）----
    // 新出现的 mediaKey 标红；红点在详情打开后消除（详情页自己 clearMovie）。
    val newMarkEnabled by container.filesPrefs.newMarkEnabled.collectAsState(initial = false)
    val mediaNew by container.newMarkStore.mediaNew.collectAsState(initial = emptySet())
    LaunchedEffect(all, newMarkEnabled) {
        if (newMarkEnabled && all.isNotEmpty()) {
            container.newMarkStore.syncWall(library.id, all.map { it.mediaKey })
        }
    }
    // 随机顺序 + 取一段（见 BACKDROP_MAX）；进一次墙洗一次牌
    val rotation = remember(backdrops) { backdrops.distinct().shuffled().take(BACKDROP_MAX) }
    var backdropIndex by remember(rotation) { mutableStateOf(0) }
    LaunchedEffect(rotation) {
        if (rotation.size <= 1) return@LaunchedEffect
        while (true) {
            delay(BACKDROP_ROTATE_MS)
            backdropIndex = (backdropIndex + 1) % rotation.size
        }
    }

    var query by remember { mutableStateOf("") }
    /**
     * 搜索结果 = **全局**：片名 / 拼音 / 首字母 / 演员 / 标签，跨所有媒体库（见 dao.searchAll）。
     *
     * 早先是"在本库内搜片名"（结果再按本库的 mediaKey 收敛）—— 演员和标签搜不到，
     * 别的库里的同演员作品也搜不到。现在搜出来的就是全库的，卡片、海报、点进去都一样。
     */
    // 分页：先要 60 条，滚到底再加一页（不再一次拉全库）
    var searchLimit by remember(query) { mutableIntStateOf(SEARCH_PAGE_SIZE) }
    val hits by produceState<List<MovieCard>?>(initialValue = null, query, all, sort, searchLimit) {
        if (query.isBlank()) {
            value = null
            return@produceState
        }
        // 只有第一页防抖；翻页是用户已经滚到底的明确动作，不该再等
        if (searchLimit == SEARCH_PAGE_SIZE) delay(250)
        value = dao.searchAll(
            keyword = query.trim(),
            pinyin = PinyinText.normalizeQuery(query),
            isCode = PinyinText.isCodeLike(query),
            limit = searchLimit,
            offset = 0,
            sort = sort.sql,
        )
    }
    // 历史：输入停 900ms 落一条（merge 会顶掉"庆"→"庆余"这种中间态）
    val searchHistory by container.searchHistory.media.collectAsState(initial = emptyList())
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isNotBlank()) {
            delay(900)
            container.searchHistory.add(SearchHistory.Scope.MEDIA, q)
        }
    }
    val searching = !hits.isNullOrEmpty() || query.isNotBlank()
    // 筛选（年份/类型·标签/演员，多选）：选项从"这个库实际有的"现算，纯本地过滤
    var filter by remember { mutableStateOf(WorksFilter()) }
    var filterDialog by remember { mutableStateOf(false) }
    // 标签与演员都在关联表里，MovieCard 上没有 —— 一次查完整批建映射（不是每部片查一次）。
    // ★ 只在**真要用**的时候查：筛选对话框打开着，或者已经有生效的筛选条件。
    //   全库几千条影片的标签/演员是几千行、还要在内存里逐行拼集合，每次进墙都算一遍
    //   就是开场几百毫秒的卡顿（GC 也跟着涨），而绝大多数时候用户根本不点筛选。
    val needFacets = filterDialog || !filter.isEmpty
    val extraOfKey by produceState<Map<String, CardFacets>>(emptyMap(), all, hits, needFacets) {
        if (!needFacets) {
            value = emptyMap()
            return@produceState
        }
        val keys = (all.map { it.mediaKey } + hits.orEmpty().map { it.mediaKey }).distinct()
        value = cardFacetsOf(dao, keys)
    }
    fun extraOf(card: MovieCard): CardFacets = extraOfKey[card.mediaKey] ?: CardFacets.Empty
    val facets = remember(all, extraOfKey, needFacets) {
        if (needFacets) {
            facetsOf(all) { extraOf(it) }
        } else {
            com.open115.pad.data.media.FilterFacets(emptyList(), emptyList(), emptyList())
        }
    }

    // remember 住：不然每次重组（20 秒背景轮播那一下也算）都重算过滤、产生新 List 实例，
    // 下游网格的 equals 全部失效跟着重排。deps 是过滤真正依赖的四样。
    val list = remember(hits, all, filter, extraOfKey) {
        (hits ?: all).let { base ->
            if (filter.isEmpty) base else base.filter { filter.matches(it, extraOf(it)) }
        }
    }

    // 结果网格滚到底 → 再要一页。用**过滤后**的 list.size 判断（搜索态下网格铺的是 list）：
    // total >= limit 才说明服务端可能还有下一页。
    val searchGridState = rememberLazyGridState()
    LaunchedEffect(searchGridState, query, sort) {
        snapshotFlow {
            val last = searchGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            Triple(last, list.size, searchLimit)
        }.collect { (last, total, limit) ->
            if (query.isNotBlank() && total > 0 && total >= limit && last >= total - 8) {
                searchLimit += SEARCH_PAGE_SIZE
            }
        }
    }

    // 退回时把点开的那张卡完整挪进视野（共享元素的目标就是它）：只露半截时海报会停在半截处
    val focusIndex = remember(list, focusMediaKey) {
        focusMediaKey?.let { key -> list.indexOfFirst { it.mediaKey == key } }?.takeIf { it >= 0 }
    }
    LaunchedEffect(focusIndex, list.size, returnTick) {
        val i = focusIndex ?: return@LaunchedEffect
        // 等网格排出第一帧：浮层重建后这一帧才有几何信息
        snapshotFlow { searchGridState.layoutInfo.visibleItemsInfo.size }.first { it > 0 }
        val info = searchGridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
        if (info == null) {
            searchGridState.scrollToItem(i)
        } else if (info.offset.y < 0) {
            searchGridState.scrollBy(info.offset.y.toFloat())
        }
    }

    // 系统返回键 = 逐层退：先退多选、再有搜索词清搜索、否则退回媒体库列表
    androidx.activity.compose.BackHandler(enabled = query.isNotBlank()) { query = "" }
    androidx.activity.compose.BackHandler(enabled = query.isBlank()) { onBack() }
    // 注册在最后 = 优先级最高：多选着的时候返回键先退多选
    androidx.activity.compose.BackHandler(enabled = selection.isNotEmpty()) { selection = emptySet() }

    // 底色仍是**不透明**的：这两级"页"是浮在媒体库列表页之上的浮层，没有底色会把下层透出来
    // （轮播图没加载出来、或者这个库一张 fanart 都没有时，就只剩这层底色）
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // ① 背景轮播：铺满整个窗口。
        // ☠ 必须在 AdaptiveBody **之外** —— 它的内层是 960dp 居中容器，背景放进去会被框成中间一条，
        //    左右各留一条死黑（详情页踩过同一个坑，见 MediaDetailScreen 的注释）
        //
        // ★ 图 + 下沿渐隐 + 压暗渐变一起烘焙成一张不透明位图（见 BakedBackdrop）：
        //   分层画法要 3~4 个整屏混合 pass，一帧预算（16.7ms）里光背景就吃掉一小半。
        Crossfade(
            targetState = rotation.getOrNull(backdropIndex),
            animationSpec = tween(1600),
            label = "wallBackdrop",
        ) { pickCode ->
            BakedBackdrop(
                pickCode = pickCode,
                baseColor = MaterialTheme.colorScheme.background,
                overlay = WallBackdropDim,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AdaptiveBody(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // 顶部工作栏：返回键 + 标题弹性占位 + 搜索框收拢右上
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (query.isBlank()) library.name else "全局搜索「$query」",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (query.isBlank()) {
                                "${library.rootPath} · ${list.size} 部 · ${sort.label}" +
                                    if (filter.isEmpty) "" else " · 已筛选 ${filter.selectedCount} 项"
                            } else {
                                // 明说跨库：搜出来的结果不限于当前这个库
                                "片名 / 拼音 / 演员 / 标签 · 已加载 ${list.size} 部 · 全部媒体库"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            // ☠ 必须限一行：窄屏下标题列只剩 ~200dp，这行副标题（二十来字）
                            // 不限行就会逐字换行撑成几十行，整个顶栏被顶到屏幕中部、
                            // 网格跟着掉下去（手机上实测到的排版事故）
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilterButton(filter) { filterDialog = true }
                    // 随机播放：从当前可见的卡片（已套搜索与筛选）里随机挑一部直接开播
                    IconButton(onClick = {
                        scope.launch { playRandomMovie(context, dao, list, snackbarHostState) }
                    }) {
                        Icon(Icons.Outlined.Shuffle, contentDescription = "随机播放")
                    }
                    // 排序菜单：与作品页同一个设置，选完立刻重排（sort 进了 produceState 的 key）
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.Outlined.Sort, contentDescription = "排序方式")
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            WorksSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    leadingIcon = {
                                        if (option == sort) {
                                            Icon(Icons.Outlined.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        sortMenu = false
                                        scope.launch { container.mediaPrefs.setWorksSort(option) }
                                    },
                                )
                            }
                        }
                    }
                    // 毛玻璃搜索框：背后是背景轮播那张图（模糊副本 + 半透明白边）。
                    // 窄屏放这一行的末尾会把图标挤出去，改到下面独立一行（见 compact 分支）
                    if (!compact) {
                        FrostedSearchField(
                            value = query,
                            onValueChange = { query = it },
                            backdrop = rotation.getOrNull(backdropIndex),
                            modifier = Modifier
                                .widthIn(min = 200.dp, max = 360.dp)
                                .padding(end = 8.dp),
                        )
                    }
                }
                // 手机：搜索框独占第二行（整行宽度，输入时也比一行里的半截胶囊好用）
                if (compact) {
                    FrostedSearchField(
                        value = query,
                        onValueChange = { query = it },
                        backdrop = rotation.getOrNull(backdropIndex),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }

                // 搜索框为空时铺最近搜索（输入中让位给结果）
                if (query.isBlank()) {
                    SearchHistoryRow(
                        history = searchHistory,
                        onPick = { query = it },
                        onClear = { scope.launch { container.searchHistory.clear(SearchHistory.Scope.MEDIA) } },
                    )
                }

                // 多选工具条：长按一张卡进来，与文件页同一套语义（全选 / 取消 / 动作）
                if (selection.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { selection = emptySet() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "取消选择")
                        }
                        Text("已选 ${selection.size} 部", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { selection = list.map { it.mediaKey }.toSet() }) { Text("全选") }
                        TextButton(onClick = { migrateKeys = selection.toList() }) { Text("迁移") }
                        // 删除：勾一部走原来的单部流程（保留它那条"旧数据没存 fid"的专门提示），
                        // 勾多部走批量确认框 → 应用级任务（逐条、可停、结果汇总）
                        TextButton(onClick = {
                            if (selection.size == 1) {
                                list.firstOrNull { it.mediaKey in selection }?.let { deleteTarget = it }
                            } else {
                                batchDeleteCount = selection.size
                            }
                        }) { Text("删除") }
                    }
                }

                // 迁移 / 批量删除的进度：都跑在应用级任务上（不随页面生灭），这里只是看它 + 能停
                val migrateProgress by container.mediaMigrator.progress.collectAsState()
                if (migrateProgress.running) {
                    BatchProgressCard(
                        title = "正在迁移到「${migrateProgress.targetName}」",
                        current = migrateProgress.currentTitle,
                        done = migrateProgress.done,
                        total = migrateProgress.total,
                        counters = listOfNotNull(
                            "已搬 ${migrateProgress.moved}",
                            if (migrateProgress.skipped > 0) "跳过 ${migrateProgress.skipped}" else null,
                            if (migrateProgress.failed > 0) "失败 ${migrateProgress.failed}" else null,
                        ),
                        notes = migrateProgress.notes,
                        onStop = { container.mediaMigrator.stop() },
                    )
                }
                // 一次批量结束：报一句 + 刷新（迁走的那几部已经不在这个库里了）。
                // 汇总是"一次性消费"的，免得换个库再进墙又弹一遍同一句话
                LaunchedEffect(migrateProgress.finishedAt) {
                    val summary = container.mediaMigrator.takeSummary()
                    if (summary != null) {
                        onChanged()
                        snackbarHostState.showSnackbar(summary)
                    }
                }

                val deleteProgress by container.mediaBatchDeleter.progress.collectAsState()
                if (deleteProgress.running) {
                    BatchProgressCard(
                        title = when {
                            deleteProgress.alsoPurgeRecycle -> "正在彻底删除"
                            deleteProgress.alsoCloud -> "正在删除"
                            else -> "正在从媒体库移除"
                        },
                        current = deleteProgress.currentTitle,
                        done = deleteProgress.done,
                        total = deleteProgress.total,
                        counters = listOfNotNull(
                            "已删 ${deleteProgress.deleted}",
                            if (deleteProgress.failed > 0) "失败 ${deleteProgress.failed}" else null,
                        ),
                        notes = deleteProgress.notes,
                        onStop = { container.mediaBatchDeleter.stop() },
                    )
                }
                LaunchedEffect(deleteProgress.finishedAt) {
                    val summary = container.mediaBatchDeleter.takeSummary()
                    if (summary != null) {
                        selection = emptySet()
                        onChanged()
                        snackbarHostState.showSnackbar(summary)
                    }
                }

                // 勾选的片被搬走/删掉了就把它从选择集里摘掉（否则工具条上会挂着"已选 3 部"却一张都没亮）
                LaunchedEffect(list) {
                    val alive = list.map { it.mediaKey }.toSet()
                    if (selection.any { it !in alive }) {
                        selection = selection.filter { it in alive }.toSet()
                    }
                }

                when {
                    !loaded -> PosterGridSkeleton(compact)
                    list.isEmpty() -> if (query.isBlank()) {
                        EmptyState(
                            icon = Icons.Outlined.Movie,
                            title = "这个库还没有影片",
                            hint = "回列表点扫描，或先给这个库绑定云盘目录",
                        )
                    } else {
                        EmptyState(
                            icon = Icons.Outlined.Search,
                            title = "没有匹配「$query」的影片",
                            hint = "换个片名、拼音、演员或标签试试",
                        )
                    }
                    else -> {
                    // 全屏自适应网格：手机 3 列（minSize 调小）/ 平板 4~5 列 / 2K/4K 大屏 6~8 列，
                    // 列宽由系统按 minSize 均分铺满，横向拉伸只等比放大或增列，不留死白
                    // 外层 PosterFeedProvider：海报按视口批量预取（见 PosterFeed 的说明）
                    PosterFeedProvider(gridState = searchGridState, cards = list) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = if (compact) 110.dp else 130.dp),
                            state = searchGridState,
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(list, key = { it.mediaKey }) { card ->
                                PosterCard(
                                    card = card,
                                    selected = card.mediaKey in selection,
                                    // 新入库红点：扫描/上传新进来的影片，打开详情后消点
                                    newMark = newMarkEnabled && card.mediaKey in mediaNew,
                                    onClick = {
                                        if (selection.isEmpty()) {
                                            onOpenMovie(card, list, list.indexOf(card))
                                        } else {
                                            selection = if (card.mediaKey in selection) {
                                                selection - card.mediaKey
                                            } else {
                                                selection + card.mediaKey
                                            }
                                        }
                                    },
                                    onLongClick = { selection = selection + card.mediaKey },
                                    posterModifier = posterShared?.invoke(card) ?: Modifier,
                                )
                            }
                        }
                    }
                }
                }
            }
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }

    if (filterDialog) {
        WorksFilterDialog(
            facets = facets,
            filter = filter,
            onChange = { filter = it },
            onDismiss = { filterDialog = false },
        )
    }

    deleteTarget?.let { target ->
        MovieDeleteDialog(
            name = target.title,
            // 只有系列卡才点明"连同名下的 N 集"：卡片的 isEpisodeLike 在系列卡上是 false，
            // 而它的分集要靠查询才知道数量，这里先按"是不是分集"粗略区分
            episodeCount = 0,
            onDismiss = { deleteTarget = null },
            onDelete = { mode ->
                deleteTarget = null
                scope.launch {
                    val r = deleteMovie(
                        api = container.openApi,
                        dao = dao,
                        mediaCache = container.mediaCache,
                        imageUrlResolver = container.imageUrlResolver,
                        cacheDir = container.cacheDir,
                        mediaKey = target.mediaKey,
                        alsoCloud = mode != MovieDeleteMode.LibraryOnly,
                        alsoPurgeRecycle = mode == MovieDeleteMode.Purge,
                        videoPreviews = container.videoPreviews,
                    )
                    when (r) {
                        MovieDeleteResult.Ok -> onChanged()
                        is MovieDeleteResult.CloudFailed -> snackbarHostState.showSnackbar(r.message)
                        MovieDeleteResult.NoCloudId -> snackbarHostState.showSnackbar(
                            "这条索引是升级前的旧数据，没存云盘文件 id；重扫一次这个库再删（云端文件一个没动）",
                        )
                    }
                }
            },
        )
    }

    migrateKeys?.let { keys ->
        MovieMigrateDialog(
            mediaKeys = keys,
            title = if (keys.size == 1) {
                list.firstOrNull { it.mediaKey == keys[0] }?.title ?: library.name
            } else {
                "已选 ${keys.size} 部"
            },
            dao = dao,
            // 取消只是关掉对话框：选择集留着，用户可以改主意再点一次「迁移…」
            onDismiss = { migrateKeys = null },
            // 单部就地跑完（批量走进度卡那条路，不会回调到这里）：搬走的那部已经不在这个库里了，
            // 这里必须跟着刷一次 —— 不刷的话它还挂在这面墙上（用户报的"迁完了界面没动"）
            onMigrated = {
                migrateKeys = null
                selection = emptySet()
                onChanged()
            },
        )
    }

    if (batchDeleteCount > 0) {
        MovieBatchDeleteDialog(
            count = batchDeleteCount,
            onDismiss = { batchDeleteCount = 0 },
            onDelete = { mode ->
                batchDeleteCount = 0
                // 交给应用级任务：逐条删、可停、结果汇总（选择集先留着，进度卡上看得见在删哪些）
                container.mediaBatchDeleter.start(
                    selection.toList(),
                    alsoCloud = mode != MovieDeleteMode.LibraryOnly,
                    alsoPurgeRecycle = mode == MovieDeleteMode.Purge,
                )
            },
        )
    }
}

/**
 * 批量任务的进度卡（迁移与批量删除共用）：正在做什么、做到哪一部、计数、失败原因，外加「停止」。
 *
 * 与媒体库页那张扫描进度卡同一套样子 —— 同一类东西摆在一起得像一个产品。
 * 它读的是**应用级任务**的状态：页面切走任务照跑，回到任何一面墙都能看到同一条进度。
 */
@Composable
private fun BatchProgressCard(
    title: String,
    current: String,
    done: Int,
    total: Int,
    counters: List<String>,
    notes: List<String>,
    onStop: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    current,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onStop) { Text("停止") }
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (total <= 0) 0f else done.toFloat() / total },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                // 拼接里带条件的段一律 listOfNotNull：字符串里的 if 会把后面几段一起吞掉（踩过的坑）
                listOf("$done/$total").plus(counters).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            notes.forEach { note ->
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 海报卡片（自适应规范）：
 * - 宽度继承网格单元格：fillMaxWidth()，严禁硬编码宽高
 * - 高度按 2:3 黄金比例由列宽自动推导：fillMaxWidth().aspectRatio(2f / 3f)
 * - 下置式信息区（标题加粗 + 年份·分类），替代海报上的黑蒙层
 * - 浮动元数据微标：右上 ★ 评分 / 左下画质（4K HDR、1080P…），wrapContentSize 自包覆
 * - 图片加载 Shimmer 骨架占位
 * - 长按弹删除菜单（[onLongClick]）
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    card: MovieCard,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** 多选态下这张卡被勾上了：压一层暗幕 + 左上角一个勾 */
    selected: Boolean = false,
    /** 新入库红点：海报左上角亮红点，打开详情后消掉（新扫描入库的影片标记） */
    newMark: Boolean = false,
    /** 海报区域的额外修饰（共享元素转场从这里飞出去） */
    posterModifier: Modifier = Modifier,
) {
    // 深色海报上水波纹几乎看不见：按压缩放承担「按到了」
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            // 外层 clip 是多余的：海报自己的 Box 已经裁了圆角，文字区不会溢出 ——
            // 每张卡少一个图层节点，滚动时 RenderThread 少一份同步开销
            .pressScale(interaction)
            // 长按：用 combinedClickable 而不是叠加一个 clickable，否则两个手势会互相吃掉
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                },
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .then(posterModifier),
        ) {
            // 新入库红点：海报左上角（右上角是评分胶囊的地盘），打开详情后消掉
            if (newMark) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE53935))
                        .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                )
            }
            // 兜底（浅灰底 + 图标）交给 PosterImage 在**真的没有图**时才画。
            // ☠ 以前是无条件垫在图片下面：网格里十几张卡、屏幕又是 1600×2560，
            //   每帧白填几百万像素（图片完全不透明，这一层永远看不见），
            //   直接把绘制线程推到帧预算边缘（见 PosterImage 的 emptyFallback 说明）
            // cropIfMissing = false：墙上**只认已经裁好的兜底海报**，不在这里下载/现裁。
            // tone = false：网格里不为占位色多解一次码（理由见 PosterImage 的参数说明）
            // shareWithDetail = true：这一张按共享内存键解码，点进详情时首帧直接复用它
            PosterImage(
                posterPickCode = card.posterPickCode,
                backgroundPickCode = backgroundSourceOf(card.fanartPickCode, card.extraFanartPickCodes),
                modifier = Modifier.fillMaxSize(),
                tone = false,
                shareWithDetail = true,
                emptyFallback = { PosterEmptyFallback() },
            )
            // 浮动元数据微标：右上磨砂半透明胶囊 ★ 评分（自包覆，不设固定容器）
            card.rating?.let { rating ->
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                ) {
                    Text(
                        // remember 住：String.format 每次都要建 Formatter，滑动时每帧重算不划算
                        remember(rating) { "★ %.1f".format(rating) },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            // 左下画质微标：从主视频文件名启发式推导
            remember(card.videoName) { qualityBadgeOf(card.videoName) }?.let { q ->
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                ) {
                    Text(
                        q,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            // 多选：压一层暗幕 + 左上角勾（放左边，右上角是评分胶囊的地盘）
            if (selected) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                ) {
                    Icon(
                        Icons.Outlined.Check,
                        contentDescription = "已选中",
                        tint = Color.White,
                        modifier = Modifier.padding(3.dp).size(16.dp),
                    )
                }
            }
        }
        // 下置式信息区：海报图下方相对间距排布，不压黑蒙层
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp, end = 2.dp)) {
            Text(
                // ★ 先截断再交给 Text：`maxLines = 1` 只是"画一行"，排版仍会把整串（
                //   实测有 40+ 个汉字的标题）整条塑形，网格一屏十几张、滑一屏就是几千字节的
                //   塑形工作挤在 UI 线程上。截到 30 字在 130dp 的卡片里怎么都装不满一行，
                //   显示效果与省略号完全一致。
                remember(card.title) { clipped(card.title, TITLE_CLIP) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = remember(card.year, card.genre) {
                clipped(
                    buildString {
                        card.year?.let { append(it) }
                        if (card.genre?.isNotBlank() == true) {
                            if (isNotEmpty()) append(" · ")
                            append(card.genre)
                        }
                    },
                    SUBTITLE_CLIP,
                )
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 卡片上标题/副标题的截断长度：远大于一行能放下的字数，只是别让排版去塑形整串 */
private const val TITLE_CLIP = 30
private const val SUBTITLE_CLIP = 24

private fun clipped(text: String, max: Int): String =
    if (text.length <= max) text else text.take(max) + "…"

/**
 * 网格卡片的兜底：浅灰底 + 影片图标。**只在真的一张图都没有时**才画（见 [PosterImage] 的
 * `emptyFallback`）—— 垫在图片下面的话，图片不透明，那几百万像素就是纯 overdraw。
 */
@Composable
private fun PosterEmptyFallback() {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.Movie,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 画质微标：文件名启发式（4K/2160/HDR/1080/720…），推不出就返回 null 不显示 */
private fun qualityBadgeOf(videoName: String?): String? {
    if (videoName.isNullOrBlank()) return null
    val n = videoName.lowercase()
    val res = when {
        "2160" in n || "4k" in n || "uhd" in n -> "4K"
        "1080" in n -> "1080P"
        "720" in n -> "720P"
        else -> null
    } ?: return null
    val hdr = when {
        "dolby" in n && "vision" in n -> " Dolby Vision"
        "hdr10+" in n || "hdr10plus" in n -> " HDR10+"
        "hdr" in n -> " HDR"
        else -> ""
    }
    return res + hdr
}

/**
 * pick_code → 本地文件 / 直链 → Coil 加载。
 *
 * 命中本地落盘时**不解析直链**（见 [com.open115.pad.data.ImageUrlResolver.posterFor]）：
 * 海报墙全命中时零接口调用。解析失败/无图时留空（卡片底层已有图标兜底），绝不白屏崩溃。
 */
@Composable
fun PickCodeImage(
    pickCode: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    /** 调用方自己在下面垫了图标兜底时传 false：加载中/失败别用不透明占位色把图标盖掉 */
    showPlaceholder: Boolean = true,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as com.open115.pad.App115).container
    val resolver = container.imageUrlResolver
    // 首帧先看进程内已知路径（背景轮播换图时不再空一帧）；没有才挂起去查
    var model by remember(pickCode) { mutableStateOf<Any?>(resolver.posterPathNow(pickCode, container.cacheDir)) }
    LaunchedEffect(pickCode) {
        if (model != null) return@LaunchedEffect
        model = resolver.posterFor(pickCode, container.cacheDir)
    }
    val resolved = model
    if (resolved != null) {
        ToneAwareAsyncImage(resolved, modifier, contentScale, showPlaceholder = showPlaceholder)
    } else {
        Spacer(modifier)
    }
}

/**
 * 网格卡片与详情海报共用的内存缓存键。
 *
 * Coil 的默认内存键**含请求尺寸**：卡片按自己的尺寸解码（这台平板 130dp ≈ 283px 宽），
 * 详情页的海报框大得多（约 594px 宽），第一次进详情必然 miss、要从磁盘重新解一张大图 ——
 * 那几十到几百毫秒里海报位置画的是占位色，叠在共享元素飞行上就是「海报闪一下」。
 * 两边共用这把显式键后，详情首帧直接复用卡片已经解码好的位图（与飞行图同一张），
 * 详情尺寸的高清层解码完成后再从上面淡入（见 [PosterImage] 的 `upgradeFromGrid`）。
 *
 * 键用本地文件路径：落盘名是 pick_code 的哈希（见 ImageUrlResolver 的 targetOf），稳定；
 * 换海报 / 重裁 → 路径变 → 键变，不会命中旧图。缓存关掉时模型是带签名的直链、每次解析都变，
 * 退回用 pick_code 当键（同一张图在两侧仍然对得上）。
 */
internal fun gridPosterMemKey(pickCode: String?, model: Any): String {
    val s = model.toString()
    return if (s.startsWith("http", ignoreCase = true)) "mposter|${pickCode ?: s}" else "mposter|$s"
}

/**
 * 海报（竖图），**没有海报时用背景图裁一张兜底**。
 *
 * 兜底图 = 背景图的右半部分（16:9 取右半边 ≈ 0.89 的竖图）。裁切只在**详情页**里做
 * （那时背景图的字节正在取/已经在本地，见 [com.open115.pad.data.ImageUrlResolver.ensureCroppedPoster]），
 * 所以两种调用方式：
 *  - 详情页传 [cropIfMissing] = true：进页面顺手把兜底海报裁出来（**零额外请求**，
 *    复用背景图那一份字节）
 *  - 海报墙用默认的 false：**只查裁好的文件在不在**（纯文件判断，零请求），
 *    没裁过就还是占位图标 —— 墙上有几十张卡，每张都去下载/现裁一张图是不行的
 */
@Composable
fun PosterImage(
    posterPickCode: String?,
    backgroundPickCode: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    cropIfMissing: Boolean = false,
    /** 加载成功后是否顺手算主色（网格里关掉：一屏几十张，为占位色多解一次码反而更卡） */
    tone: Boolean = true,
    /**
     * 网格卡：按 [gridPosterMemKey] 解码，详情页首帧直接复用这张位图（见该函数注释）。
     * 只有会点进详情的网格（海报墙 / 作品页 / 搜索）传 true；横排小卡、记录页不传。
     */
    shareWithDetail: Boolean = false,
    /**
     * 加载中/失败时是否画主色（或 surfaceVariant）占位。
     * 网格卡保持 true；媒体库首页的横排小卡自己在下面垫了图标兜底，传 false，
     * 否则占位色会先把图标盖成一块暗方块（"海报黑闪一下"）。
     */
    showPlaceholder: Boolean = true,
    /**
     * 详情页：先用网格卡那张已解码位图垫底（零解码、首帧即出图，共享元素飞行那几帧
     * 也是它），详情尺寸的高清层解码完成后再淡入盖上。内存里没有那张网格位图
     * （记录页等非网格入口进来）时退化成单层，直接按详情尺寸解码。
     */
    upgradeFromGrid: Boolean = false,
    /**
     * **真的没有图**时画什么（null = 什么都不画，留空）。
     *
     * 为什么不放在外面垫在图片下面：那张图不透明，垫着就是每帧多填一整张卡的像素。
     * 网格在 1600×2560 的平板上十几张卡 = 每帧几百万像素纯 overdraw，
     * 绘制线程直接被顶到帧预算边缘（实测 release 下绘制 7ms/帧，其中相当一部分是它）。
     */
    emptyFallback: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as com.open115.pad.App115).container
    val resolver = container.imageUrlResolver
    val feed = LocalPosterFeed.current
    // 版本号进 key：详情页刚裁出一张兜底海报时，墙上那些**已经渲染过、判定为"没有"**的卡片
    // 才会重查一遍（否则从详情页返回时组合不会重跑，卡片一直停在占位图标）
    val derivedVersion by resolver.derivedPosterVersion.collectAsState()
    // ★ 第一帧就同步拿"进程内已知的落盘路径"：滚回来 / 从详情页退回时不再空一帧、也不重新解析
    // ★ derivedVersion **不进**这里的 key（只进下面 LaunchedEffect 的 key）：详情页刚裁出兜底海报时
    //   自己就会把版本顶一下，进了 key 就等于"刚拿到图就把 model 重置成 null 再查一遍" ——
    //   图已经画出来了又空一两帧，正是"首次进详情海报闪一下"的另一种走法。
    //   版本变化只该让**还没有图**的卡片重查一次（`model != null` 直接返回那一步）。
    var model by remember(posterPickCode, backgroundPickCode, cropIfMissing) {
        mutableStateOf<Any?>(resolver.posterPathNow(posterPickCode, container.cacheDir))
    }
    LaunchedEffect(posterPickCode, backgroundPickCode, cropIfMissing, derivedVersion) {
        if (model != null) return@LaunchedEffect
        // 网格（海报墙/作品页）：网络由页面按视口统一发（见 PosterFeed），
        // 卡片只等它 —— 快速滑动时不发请求、也不和可见的那几张抢带宽
        if (feed != null && !cropIfMissing && !posterPickCode.isNullOrBlank()) {
            feed.awaitTurn(posterPickCode)
        }
        val poster = posterPickCode?.takeIf { it.isNotBlank() }
            ?.let { resolver.posterFor(it, container.cacheDir) }
        model = poster ?: if (cropIfMissing) {
            resolver.ensureCroppedPoster(backgroundPickCode, container.cacheDir)
        } else {
            resolver.croppedPosterIfCached(backgroundPickCode, container.cacheDir)
        }
    }
    val resolved = model
    if (resolved != null) {
        val sharedKey = remember(resolved) { gridPosterMemKey(posterPickCode ?: backgroundPickCode, resolved) }
        // 详情页：网格那张位图还在内存里吗？在 → 读出它的像素尺寸。
        // ★ 尺寸得按位图的来：Coil 的内存命中校验（AsyncImage 走 INEXACT）只接受
        //   「缓存不比请求小」的复用，反过来（283px 的缓存配 594px 的请求）判失效、
        //   照样重新解码 —— 那就白共享了。
        val gridSize: IntSize? = if (upgradeFromGrid) {
            remember(resolved) {
                runCatching {
                    context.imageLoader.memoryCache?.get(coil.memory.MemoryCache.Key(sharedKey))
                        ?.bitmap?.let { IntSize(it.width, it.height) }
                }.getOrNull()
            }
        } else null
        if (gridSize != null) {
            var hiReady by remember(resolved) { mutableStateOf(false) }
            val hiAlpha by animateFloatAsState(
                targetValue = if (hiReady) 1f else 0f,
                animationSpec = tween(160),
                label = "posterHiRes",
            )
            Box(modifier) {
                // 底层：与网格卡同一张位图（内存命中、零解码）
                ToneAwareAsyncImage(
                    model = resolved,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    showPlaceholder = false,
                    computeTone = false,
                    memoryCacheKey = sharedKey,
                    requestSize = gridSize,
                )
                // 上层：详情尺寸解码，完成后淡入盖住底层（同一张图，只是更清晰）
                ToneAwareAsyncImage(
                    model = resolved,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = hiAlpha },
                    contentScale = contentScale,
                    showPlaceholder = false,
                    computeTone = tone,
                    onSuccess = { hiReady = true },
                )
            }
        } else {
            ToneAwareAsyncImage(
                model = resolved,
                modifier = modifier,
                contentScale = contentScale,
                showPlaceholder = showPlaceholder,
                computeTone = tone,
                memoryCacheKey = if (shareWithDetail || upgradeFromGrid) sharedKey else null,
            )
        }
    } else if (emptyFallback != null) {
        Box(modifier) { emptyFallback() }
    } else {
        Spacer(modifier)
    }
}

/**
 * 把"比它大得多"的内容装进一个固定尺寸的盒子。
 *
 * 子节点按自己的尺寸（这里是整屏）布局、从 (0,0) 开始绘制；盒子只报 [widthPx] × [heightPx]，
 * 于是绘制内容超出盒子的部分落不进这个节点的绘制层 —— 挂在盒子上的 `Modifier.blur`
 * 就只处理盒子这一小块像素，而不是整屏。几何完全不变（子节点仍按整屏坐标对齐）。
 */
@Composable
private fun BlurViewport(
    widthPx: Int,
    heightPx: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, _ ->
        // 给子节点的约束必须是"不限"：它按自己的 size(dp) 定尺寸，我们只决定自己的外框
        val placeable = measurables.firstOrNull()?.measure(Constraints())
        layout(widthPx.coerceAtLeast(0), heightPx.coerceAtLeast(0)) {
            placeable?.place(0, 0)
        }
    }
}

/**
 * 毛玻璃搜索框：半透明胶囊 + 细白边 + **真正的高斯模糊底**。
 *
 * 模糊底的做法：把**背景图整屏再画一份**放进这个胶囊里，按自己相对屏幕的位置反向偏移，
 * 于是它显示出来的那块正好是"身后那张图"，糊掉之后就是毛玻璃。
 * （Compose 没有"模糊身后内容"的 backdrop 滤镜，`Modifier.blur` 模糊的是**自己**，
 *   所以只能把背景复制一份再裁。）
 *
 * 偏移用 `Modifier.offset { }` 的 lambda 版本：位置变化只在布局/绘制阶段生效，不触发重组。
 * API < 31 时 `Modifier.blur` 是空操作 → 退化成"半透明深色胶囊"，依然能用。
 *
 * 用 BasicTextField 而不是 OutlinedTextField：后者的容器/描边颜色是主题给的，
 * 要盖成玻璃得把一整套 colors 都改掉，反而更绕。
 */
@Composable
internal fun FrostedSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    /** 背后那张图（与墙上轮播用同一张，位置才对得上） */
    backdrop: String?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    val screen = LocalConfiguration.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var capsuleSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier
            .height(46.dp)
            .clip(shape)
            // 玻璃边缘的一圈高光：没有它，深色背景上的胶囊边界会糊在一起
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .onGloballyPositioned {
                origin = it.positionInRoot()
                capsuleSize = it.size
            },
        contentAlignment = Alignment.Center,
    ) {
        // ① 模糊的背景副本
        //
        // ★ 容器只有「胶囊 + 一圈模糊边距」这么大，里面塞的却是一张**整屏尺寸**的图
        //   （反向偏移到与真背景重合）。图的绘制内容超出容器的部分被节点边界切掉，
        //   于是 RenderEffect 只需处理 ~800×200px。
        //   早先是把 blur 直接挂在整屏那张图上 —— 每帧对 1600×2560 做 28dp 高斯模糊，
        //   进入海报墙、以及每 20 秒背景轮播的 crossfade 都在付这笔钱，只为显示一个胶囊。
        //   边距取模糊半径：没有它，胶囊边缘会因采样不到外侧而发暗。
        if (backdrop != null && capsuleSize.width > 0) {
            val blurDp = 28.dp
            val pad = with(LocalDensity.current) { blurDp.toPx() }.roundToInt()
            BlurViewport(
                widthPx = capsuleSize.width + pad * 2,
                heightPx = capsuleSize.height + pad * 2,
                modifier = Modifier
                    .offset { IntOffset(-pad, -pad) }
                    .blur(blurDp),
            ) {
                PickCodeImage(
                    pickCode = backdrop,
                    modifier = Modifier
                        .size(screen.screenWidthDp.dp, screen.screenHeightDp.dp)
                        .offset {
                            IntOffset(
                                -origin.x.roundToInt() + pad,
                                -origin.y.roundToInt() + pad,
                            )
                        },
                )
            }
        }
        // ② 压暗 + 提亮：模糊图比周围亮，压一层黑再垫一点白，跟整体色调对得上
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.36f)))
        Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.06f)))

        // ③ 内容
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.75f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            "搜索片名 / 拼音 / 演员 / 标签…",
                            color = Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
            if (value.isNotEmpty()) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "清空搜索",
                    tint = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onValueChange("") },
                )
            }
        }
    }
}

/**
 * 多根库（>5 根）时逐根查询再合并，SQL 里的 ORDER BY 管不到合并后的整体顺序 ——
 * 在内存里按同一套规则重排一次。只在"根数超过 5"这种少见的库上走到。
 *
 * 首映/入库用 SQL 那份一致的规则：没有值的沉底（`nullsLast` 的效果靠比较函数自己给）。
 */
private fun sortListInMemory(list: List<MovieCard>, sort: WorksSort): List<MovieCard> = when (sort) {
    WorksSort.Rating -> list.sortedWith(compareBy(nullsLast(reverseOrder())) { it.rating })
    WorksSort.RatingAsc -> list.sortedWith(compareBy(nullsLast()) { it.rating })
    // 首映/入库没有对应字段可排：保持库内顺序（各根内部已按 SQL 排好，升序降序都一样降级）
    WorksSort.Premiered, WorksSort.PremieredAsc, WorksSort.DateAdded, WorksSort.DateAddedAsc -> list
    WorksSort.Title -> list.sortedBy { it.title }
    WorksSort.TitleDesc -> list.sortedByDescending { it.title }
    WorksSort.Random -> list.shuffled()
}
