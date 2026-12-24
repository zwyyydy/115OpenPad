package com.open115.pad.ui.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import com.open115.pad.data.media.FilterFacets
import com.open115.pad.data.media.FilterMode
import com.open115.pad.data.media.MAX_ACTOR_CHOICES
import com.open115.pad.data.media.MAX_KIND_CHOICES
import com.open115.pad.data.media.WorksFilter

/**
 * 列表的筛选按钮（表头用）：勾了几项就在图标上显示数字。
 *
 * 只画按钮，弹窗由外面按 [onOpen] 打开 —— 表头那一行不该由这里决定弹窗挂在哪。
 *
 * [tint] 给深色表头用（如作品页整行图标都是白色）：不传就用主题的 [LocalContentColor]，
 * 与旁边没指定 tint 的图标（随机播放/排序/返回）**严格同色**。之前默认态写的是
 * `Color.Unspecified`，那会把矢量图标自带的黑色原样画出来，深色背景上几乎看不见。
 */
@Composable
internal fun FilterButton(filter: WorksFilter, tint: Color? = null, onOpen: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onOpen) {
            Icon(
                Icons.Outlined.FilterList,
                contentDescription = if (filter.isEmpty) "筛选" else "筛选（已选 ${filter.selectedCount} 项）",
                // 勾了选项仍用 primary 高亮（配合旁边的数字），那是状态提示、不是配色问题
                tint = if (!filter.isEmpty) MaterialTheme.colorScheme.primary
                else tint ?: LocalContentColor.current,
            )
        }
        if (!filter.isEmpty) {
            Text(
                "${filter.selectedCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
        }
    }
}

/**
 * 筛选弹窗：年份 / 演员 / 类型·标签 三组，**横向滑动切换**（顶部标签页跟着走）。
 *
 * - 弹窗用系统默认宽度（约 560dp）：之前试过"三列并排"，要撑到屏宽 92% 才放得下
 *   长选项（比如带副标题的长片名），太宽了；这里改成一次只显示一组、左右滑切换，宽度就回到正常。
 * - **点一下就生效**（不做"确定/取消"）：筛选是本地过滤，没有网络代价，即时反馈比两步确认顺手；
 *   想回退点「清除」。
 * - 顶部「条件关系」切 与 / 或 / 非，只控制三个**维度之间**怎么组合；同一维度内多选恒为"或"。
 * - 选项是"这个页面里实际有的"（外面用 [com.open115.pad.data.media.facetsOf] 现算好后传进来），
 *   所以勾了必有结果，也不会出现空选项。某组一个选项都没有时那个标签页不出现。
 */
@Composable
internal fun WorksFilterDialog(
    facets: FilterFacets,
    filter: WorksFilter,
    onChange: (WorksFilter) -> Unit,
    onDismiss: () -> Unit,
    /**
     * 筛选范围说明（如媒体库首页传「全部媒体库」）：让用户一眼知道选项与结果从哪来。
     * 海报墙/作品页是单库或单演员页，范围本来就不言自明，不传就不显示。
     */
    scopeLabel: String? = null,
    /** 选项还在后台整理：先给个转圈，别让用户对着空 tab 以为没有可筛的东西 */
    loading: Boolean = false,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("筛选", style = MaterialTheme.typography.titleMedium)
                    if (!scopeLabel.isNullOrBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "范围：$scopeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    // 演员 / 类型·标签的截断提示都放在各自那一页里（紧挨「展示全部」入口）
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { onChange(WorksFilter()) },
                        enabled = !filter.isEmpty,
                    ) { Text("清除") }
                    TextButton(onClick = onDismiss) { Text("完成") }
                }

                if (loading) {
                    Box(
                        Modifier.fillMaxWidth().height(FACET_PAGE_HEIGHT),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "正在整理筛选选项…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    return@Column
                }

                if (facets.isEmpty) {
                    Text(
                        "这个列表里没有可筛的年份/类型/标签",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    return@Column
                }

                // 勾了多个维度时怎么组合。点一下立刻生效（筛选是本地过滤，没有等待成本）。
                // 只显示"与/或/非"三个字，右侧用一句话把当前语义说清；同维度内恒为"或"，
                // 所以这里说的是维度之间的关系，1 个维度时三种模式结果相同。
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("条件关系", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(10.dp))
                    FilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = filter.mode == mode,
                            onClick = { onChange(filter.copy(mode = mode)) },
                            label = { Text(mode.label()) },
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        filter.mode.hint(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 只给"真有选项"的分组建标签页：某组为空时不该占一个空标签
                val tabs = listOfNotNull(
                    TAB_YEARS.takeIf { facets.years.isNotEmpty() },
                    TAB_ACTORS.takeIf { facets.actors.isNotEmpty() },
                    TAB_KINDS.takeIf { facets.kinds.isNotEmpty() },
                )
                val pager = rememberPagerState { tabs.size }
                val scope = rememberCoroutineScope()
                // 「展示全部」开关：每次打开弹窗都从"只看主要"开始
                var showAllKinds by remember { mutableStateOf(false) }
                var showAllActors by remember { mutableStateOf(false) }

                TabRow(selectedTabIndex = pager.currentPage) {
                    tabs.forEachIndexed { index, label ->
                        Tab(
                            selected = pager.currentPage == index,
                            onClick = { scope.launch { pager.animateScrollToPage(index) } },
                            text = { Text(label) },
                        )
                    }
                }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxWidth().height(FACET_PAGE_HEIGHT),
                ) { page ->
                    when (tabs[page]) {
                        TAB_YEARS -> ChipFlow(
                            options = facets.years.map { it.toString() to it },
                            selected = filter.years,
                            onToggle = { year -> onChange(filter.copy(years = filter.years.toggle(year))) },
                        )

                        TAB_ACTORS -> Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                            if (facets.actorsTruncated) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = { showAllActors = !showAllActors }) {
                                        Text(
                                            if (showAllActors) "收起（只看主要演员）"
                                            else "展示全部 ${facets.actors.size} 位",
                                        )
                                    }
                                }
                            }
                            ChipFlow(
                                options = (
                                    if (showAllActors) facets.actors
                                    else facets.actors.take(MAX_ACTOR_CHOICES)
                                    ).map { it to it },
                                selected = filter.actors,
                                onToggle = { actor -> onChange(filter.copy(actors = filter.actors.toggle(actor))) },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        else -> Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                            // 默认只列出现最多的前 N 个（主要标签）；想找冷门词再点开全量。
                            // 不在数据层截断——勾了展开后才出现的标签依然能正确筛选。
                            if (facets.kindsTruncated) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = { showAllKinds = !showAllKinds }) {
                                        Text(
                                            if (showAllKinds) "收起（只看主要标签）"
                                            else "展示全部 ${facets.kinds.size} 个",
                                        )
                                    }
                                }
                            }
                            ChipFlow(
                                options = (
                                    if (showAllKinds) facets.kinds
                                    else facets.kinds.take(MAX_KIND_CHOICES)
                                    ).map { it to it },
                                selected = filter.kinds,
                                onToggle = { kind -> onChange(filter.copy(kinds = filter.kinds.toggle(kind))) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 一页筛选项：**懒加载网格**（标题由上面的标签页承担）。
 *
 * 早先是 FlowRow + verticalScroll，展开全部标签时会一次性组合出几百上千个 FilterChip，
 * 点「展示全部」那一下又卡回去。换成 LazyVerticalGrid 后只组合视口里那十几行，
 * 全量展开也不掉帧；代价是 chip 等宽、长名字省略号，但完整名字仍能从筛选结果反推。
 */
@Composable
private fun <T> ChipFlow(
    options: List<Pair<String, T>>,
    selected: Set<T>,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(options, key = { it.second.toString() }) { (label, value) ->
            FilterChip(
                selected = value in selected,
                onClick = { onToggle(value) },
                label = {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

/** 筛选页的高度。**固定**：三组长度差着几十倍，wrap 的话滑一页高度就变一次 */
private val FACET_PAGE_HEIGHT: Dp = 300.dp

private const val TAB_YEARS = "年份"
private const val TAB_ACTORS = "演员"
private const val TAB_KINDS = "类型 · 标签"

/** 多选集合取反：勾上/取消一个 */
private fun <T> Set<T>.toggle(value: T): Set<T> =
    if (value in this) this - value else this + value

/** 模式按钮上只放一个字，完整语义放右侧提示行 */
private fun FilterMode.label(): String = when (this) {
    FilterMode.AND -> "与"
    FilterMode.OR -> "或"
    FilterMode.NOT -> "非"
}

private fun FilterMode.hint(): String = when (this) {
    FilterMode.AND -> "所有条件都满足"
    FilterMode.OR -> "满足任一条件"
    FilterMode.NOT -> "排除所有选中条件"
}
