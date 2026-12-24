package com.open115.pad.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.open115.pad.data.media.MediaDao
import com.open115.pad.data.media.WorksSort
import com.open115.pad.data.media.WorksFilter
import com.open115.pad.data.media.facetsOf
import com.open115.pad.data.media.FilterFacets
import com.open115.pad.data.media.CardFacets
import com.open115.pad.data.media.cardFacetsOf
import com.open115.pad.data.media.MovieCard
import com.open115.pad.data.media.MovieDeleteResult
import com.open115.pad.data.media.backgroundSourceOf
import com.open115.pad.data.media.deleteMovie
import com.open115.pad.ui.components.dissolve
import com.open115.pad.ui.theme.AdaptiveBody
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 点演员还是点标签 —— 决定这个页面查哪张表 */
enum class WorksKind { Actor, Tag }

/**
 * 同一个演员 / 同一个标签的**全部作品**（**跨所有媒体库**）。
 *
 * 从详情页点演员或标签进来。列表口径与海报墙一致：只出顶层条目（影片 / 系列卡），
 * 分集归到系列卡里选集 —— 所以这里点一部剧出来的是那张系列卡，不是某一集。
 *
 * 这一页也允许再点进详情页、再从那里点别的演员/标签进来（浮层是叠起来的，
 * 见 MediaLibraryScreen 的浮层栈），所以 [onOpenMovie] 要能把当前列表整份交出去
 * 当播放列表（播完一部自动接下一部，在"同演员的作品"里连续看就是这个意思）。
 */
@Composable
fun MediaWorksScreen(
    kind: WorksKind,
    name: String,
    dao: MediaDao,
    /** 外部刷新信号（详情页删完会把它 +1）。浮层栈只渲染栈顶：详情盖上来时这一页实例已被销毁，
     *  退回是全新组合，靠初值 + 重查把画面接回来 */
    refreshKey: Int = 0,
    /** 这一页自己长按删掉一部之后通知外面（外面 +refreshKey，三处浮层一起刷新） */
    onChanged: () -> Unit = {},
    /** 最近一次加载的结果（外面缓存的）：退回重建时当首帧初值——本页是纯黑底、
     *  背景图也取自 cards，空着起步叠上详情页的淡出就是肉眼可见的闪黑 */
    initialCards: List<MovieCard> = emptyList(),
    /** 查完交出去让外面缓存，下次退回重建有首帧数据 */
    onCardsLoaded: (List<MovieCard>) -> Unit = {},
    onBack: () -> Unit,
    onOpenMovie: (MovieCard, List<MovieCard>, Int) -> Unit,
    /** 海报的共享元素修饰：由外层把当前转场 scope 包好传进来（这一页自己没有 scope） */
    posterShared: (@Composable (MovieCard) -> Modifier)? = null,
    /** 退回重建时的网格位置（外层按浮层 id 保存）：点开的那张海报要还在视野里，退回才飞得回去 */
    initialGridIndex: Int = 0,
    initialGridScrollOffset: Int = 0,
    /** 离开时把网格位置交给外层保存 */
    onGridSave: (index: Int, offset: Int) -> Unit = { _, _ -> },
    /**
     * 刚从这里点开、现在要退回的那张卡（mediaKey）。
     *
     * 退回时把它的位置校一下：卡片被网格顶边裁掉一截时（用户把列表停在半格上），
     * 海报飞回来也只能落在**半截卡片**上 —— 看着就是"海报在最上面、显示不全"。
     * 这里把网格往下挪一点，让那张卡完整露出来。
     */
    focusMediaKey: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState(initialGridIndex, initialGridScrollOffset)
    // 详情盖上来时这一页会销毁：离开时记住滚到哪，退回重建接上
    DisposableEffect(Unit) {
        onDispose { onGridSave(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }
    }
    val container = (context.applicationContext as com.open115.pad.App115).container
    val snackbarHostState = remember { SnackbarHostState() }
    // 手机（窄屏）：顶栏副标题限一行、海报网格 3 列；平板保持原样
    val compact = LocalConfiguration.current.screenWidthDp < 600
    // 排序方式（表头那个菜单选的）：存设置里，跨页面/重启都记得
    val sort by container.mediaPrefs.worksSort.collectAsState(initial = WorksSort.DEFAULT)
    // 首帧用的种子只认**第一次**进来的那份缓存：onCardsLoaded 会把结果写回外面，
    // 外面再作为新参数传下来 —— 如果拿它当 produceState 的 key，进页面会白查两遍库。
    val seed = remember { initialCards }
    val cards by produceState<List<MovieCard>>(seed, kind, name, refreshKey, sort) {
        value = when (kind) {
            WorksKind.Actor -> dao.byActor(name, sort.sql)
            WorksKind.Tag -> dao.byTag(name, sort.sql)
        }
        onCardsLoaded(value)
    }
    var deleteTarget by remember { mutableStateOf<MovieCard?>(null) }
    var sortMenu by remember { mutableStateOf(false) }

    // 筛选（年份/类型·标签/演员，多选）：选项从"这一页实际有的"现算，纯本地过滤
    var filter by remember { mutableStateOf(WorksFilter()) }
    var filterDialog by remember { mutableStateOf(false) }
    // 标签与演员都在关联表里，MovieCard 上没有 —— 一次查完整批建映射（不是每部片查一次）。
    // ★ 只在**真要用**的时候查：筛选对话框打开着，或已经有生效的筛选条件。
    //   一个演员上千部作品就是几千行关联记录、还要在内存里逐部拼集合 ——
    //   每次进页面都算一遍就是开场卡顿，而绝大多数时候用户根本不点筛选。
    val needFacets = filterDialog || !filter.isEmpty
    val extraOfKey by produceState<Map<String, CardFacets>>(emptyMap(), cards, needFacets) {
        if (!needFacets) {
            value = emptyMap()
            return@produceState
        }
        value = cardFacetsOf(dao, cards.map { it.mediaKey })
    }
    fun extraOf(card: MovieCard): CardFacets = extraOfKey[card.mediaKey] ?: CardFacets.Empty
    val facets = remember(cards, extraOfKey, needFacets) {
        if (needFacets) facetsOf(cards) { extraOf(it) } else FilterFacets(emptyList(), emptyList(), emptyList())
    }
    val visible = remember(cards, filter, extraOfKey) {
        if (filter.isEmpty) cards else cards.filter { filter.matches(it, extraOf(it)) }
    }

    // 退回时把点开的那张卡完整挪进视野（共享元素的目标就是它）：
    // 它被顶边裁掉时海报只能停在半截处；整张不在视野里就直接滚过去。
    // 只在"从这一页点开再退回"时触发（focusMediaKey 由外层在点开时记下）。
    val focusIndex = remember(visible, focusMediaKey) {
        focusMediaKey?.let { key -> visible.indexOfFirst { it.mediaKey == key } }?.takeIf { it >= 0 }
    }
    LaunchedEffect(focusIndex, visible.size) {
        val i = focusIndex ?: return@LaunchedEffect
        // 等网格排出第一帧：浮层是被重建的，这一帧之后才有几何信息可用
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.size }.first { it > 0 }
        val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
        if (info == null) {
            gridState.scrollToItem(i)
        } else if (info.offset.y < 0) {
            // 只露了一部分：往下挪正好那么多就够了（不整页跳）
            gridState.scrollBy(info.offset.y.toFloat())
        }
    }

    androidx.activity.compose.BackHandler { onBack() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Black,
    ) { padding ->
        // 底色不透明：这是浮在媒体库列表页之上的浮层，没有底色会把下层透出来
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            // 背景铺满整屏（同海报墙）：拿第一部作品的背景图垫底，页面不至于是纯色一片。
            // ☠ 必须在 AdaptiveBody **之外**，否则会被它的 960dp 居中容器框成中间一条。
            // ★ 图 + 渐隐 + 压暗一起烘焙成一张不透明位图（见 BakedBackdrop）：
            //   分层画是 3~4 个整屏混合 pass，滚动时一帧的预算全被它吃掉。
            val backdrop = cards.firstOrNull()
                ?.let { backgroundSourceOf(it.fanartPickCode, it.extraFanartPickCodes) }
            BakedBackdrop(
                pickCode = backdrop,
                baseColor = MaterialTheme.colorScheme.background,
                overlay = WorksBackdropDim,
                modifier = Modifier.fillMaxSize(),
            )

            AdaptiveBody(modifier = Modifier.fillMaxSize().padding(padding)) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                        }
                        Column(Modifier.padding(start = 4.dp).weight(1f)) {
                            Text(
                                name,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                // "全部媒体库"是刻意的：点进来的结果不限于当前这个库
                                (if (kind == WorksKind.Actor) "演员" else "标签") +
                                    " · ${visible.size} 部作品 · 全部媒体库 · ${sort.label}" +
                                    if (filter.isEmpty) "" else " · 已筛选 ${filter.selectedCount} 项",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f),
                                // 同海报墙：不限行会在窄屏逐字换行，把顶栏撑成几十行高
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // 表头整行图标都是白色，筛选键传同色（不传会拿到主题默认色，深底上看不清）
                        FilterButton(filter, tint = Color.White) { filterDialog = true }
                        // 随机播放：从当前可见的作品（已套筛选）里随机挑一部直接开播
                        IconButton(onClick = {
                            scope.launch { playRandomMovie(context, dao, visible, snackbarHostState) }
                        }) {
                            Icon(
                                Icons.Outlined.Shuffle,
                                contentDescription = "随机播放",
                                tint = Color.White,
                            )
                        }
                        // 排序菜单：选完立刻重查（sort 进了 produceState 的 key）
                        Box {
                            IconButton(onClick = { sortMenu = true }) {
                                Icon(
                                    Icons.Outlined.Sort,
                                    contentDescription = "排序方式",
                                    tint = Color.White,
                                )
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
                    }

                    if (visible.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                if (filter.isEmpty) {
                                    "没有找到${if (kind == WorksKind.Actor) "这个演员" else "这个标签"}的其他作品"
                                } else {
                                    "当前筛选条件下没有作品（勾了 ${filter.selectedCount} 项）"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    } else {
                        // 外层 PosterFeedProvider：海报按视口批量预取，卡片只等结果
                        // （快速滑动期间不发请求；滚回看过的区域零等待，见 PosterFeed）
                        PosterFeedProvider(gridState = gridState, cards = visible) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = if (compact) 110.dp else 130.dp),
                                state = gridState,
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(visible, key = { _, card -> card.mediaKey }) { index, card ->
                                    PosterCard(
                                        card = card,
                                        onClick = { onOpenMovie(card, visible, index) },
                                        onLongClick = { deleteTarget = card },
                                        posterModifier = posterShared?.invoke(card) ?: Modifier,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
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
}
