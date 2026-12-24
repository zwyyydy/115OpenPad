package com.open115.pad.ui.filter

import com.open115.pad.ui.theme.LiquidTopBar
import com.open115.pad.ui.theme.LocalWallpaperGlass
import com.open115.pad.ui.theme.WallpaperGlassStyle
import com.open115.pad.ui.theme.liquidBackdrop

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.open115.pad.AppContainer
import com.open115.pad.data.GarbageRule
import com.open115.pad.ui.components.FadeAlertDialog
import com.open115.pad.ui.theme.AppSwitch
import com.open115.pad.ui.theme.StatusBadge
import kotlinx.coroutines.launch

/**
 * 自动清理规则管理页（从「文件规则」页的入口进入，全屏覆盖）。
 *
 * 看已标记的规则、撤销标记。撤销 = 删规则 + 把这条规则清理过的文件从回收站还原
 * （见 GarbageRestore）。这里也放了两个自动清理开关，规则和开关都在同一个 DataStore，
 * 随 CONFIG 备份一起走。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GarbageRulesManager(container: AppContainer, onBack: () -> Unit) {
    val C = com.open115.pad.ui.theme.AppColors
    // 打开期间把液体背景铺到左侧导航栏下面，保持整屏一体
    DisposableEffect(Unit) {
        com.open115.pad.ui.theme.OverlayBackdropState.enter()
        onDispose { com.open115.pad.ui.theme.OverlayBackdropState.exit() }
    }
    val rules by container.garbageRules.rules.collectAsState()
    val browseClean by container.garbageRules.browseClean.collectAsState()
    val offlineWatch by container.garbageRules.offlineWatch.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    var undoTarget by remember { mutableStateOf<GarbageRule?>(null) }
    var working by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    // 规则搜索：垃圾规则会随标记不断累积，翻找费劲；按文件名 / 哈希过滤
    var query by remember { mutableStateOf("") }
    // 排序：按时间（标记时间）或按命中次数（清掉文件的累计数）；方向可切（升/降序）。
    // 默认降序 = 最新标记在前 / 清得最多的在前。只影响展示，存储顺序与淘汰裁剪不受影响。
    var sortByHits by rememberSaveable { mutableStateOf(false) }
    var sortAsc by rememberSaveable { mutableStateOf(false) }
    // 分页展示：规则上万时全量组合既没必要也拖慢列表 —— 每页 200 条，滚到接近尾部
    // 自动续页；搜索词/排序变了从头来（重置回第一页）。
    var limit by remember { mutableIntStateOf(RULES_PAGE) }
    // 空格分词、每个词都要命中（文件名或哈希），多词 = 收窄
    val shown = remember(rules, query, sortByHits, sortAsc) {
        val tokens = query.trim().split(' ').filter { it.isNotEmpty() }
        val base = if (tokens.isEmpty()) {
            rules
        } else {
            rules.filter { r ->
                tokens.all { t ->
                    r.name.contains(t, ignoreCase = true) ||
                        (!r.sha1.isNullOrBlank() && r.sha1!!.contains(t, ignoreCase = true))
                }
            }
        }
        when {
            sortByHits && sortAsc -> base.sortedBy { it.hits }
            sortByHits -> base.sortedByDescending { it.hits }
            sortAsc -> base.sortedBy { it.at }
            else -> base.sortedByDescending { it.at }
        }
    }
    val paged = remember(shown, limit) { shown.take(limit) }

    // 筛选/排序变了就回第一页，别停在上一页的深度里
    LaunchedEffect(query, sortByHits, sortAsc) { limit = RULES_PAGE }

    // 滚动续页：最后可见项接近已加载的尾部时自动追加一页（收集读 limit 委托 = 活值）
    val listState = rememberLazyListState()
    LaunchedEffect(listState, shown.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (last >= limit - 10 && limit < shown.size) {
                    limit = (limit + RULES_PAGE).coerceAtMost(shown.size)
                }
            }
    }

    // 全屏覆盖层：先用不透明液体背景盖住下面的方案列表，Scaffold 保持透明，
    // 顶栏圆角胶囊才能露出来（实底矩形会把胶囊四周填平）
    // 覆盖层底色取调色板实底：LocalWallpaperGlass 置 false 后 C.BgSolid 会退化成半透明
    val opaqueBg = if (com.open115.pad.ui.theme.LocalAppPalette.current === com.open115.pad.ui.theme.DarkAppPalette) {
        com.open115.pad.ui.theme.DarkAppPalette.bg
    } else {
        com.open115.pad.ui.theme.LightAppPalette.bg
    }
    CompositionLocalProvider(
        LocalWallpaperGlass provides WallpaperGlassStyle(
            active = false,
            cardAlpha = 1f,
            gapDp = 8,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            // 壁纸模式下 palette.bg 会被调成半透明，先铺实底再叠光晕，保证盖住底层列表
            Box(
                Modifier
                    .fillMaxSize()
                    .background(opaqueBg)
                    .liquidBackdrop(),
            )
            Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            topBar = {
                LiquidTopBar(
                    title = { Text("自动清理规则") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                )
            },
        ) { padding ->
            LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "命中的文件会被移入回收站（不是彻底删除）；撤销规则时会按名字还原回收站里的同名文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item {
                com.open115.pad.ui.theme.AppCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "浏览时自动清理",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "列目录看到同名/同哈希的老文件，就地移入回收站",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AppSwitch(checked = browseClean, onCheckedChange = {
                            scope.launch { container.garbageRules.setBrowseClean(it) }
                        })
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "云下载完成后自动清理",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "每 2 分钟检查一次；没有规则时不发请求",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AppSwitch(checked = offlineWatch, onCheckedChange = {
                            scope.launch { container.garbageRules.setOfflineWatch(it) }
                        })
                    }
                }
            }

            // 搜索框：规则一多翻找费劲，按文件名 / 哈希过滤（样式对齐云下载页的搜索框）
            if (rules.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜索规则（文件名 / 哈希）") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清空搜索")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 排序切换：时间/命中次数 + 升降序方向。只在有规则时有意义。
            if (rules.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = !sortByHits,
                            onClick = { sortByHits = false },
                            label = { Text("按时间") },
                        )
                        FilterChip(
                            selected = sortByHits,
                            onClick = { sortByHits = true },
                            label = { Text("按命中次数") },
                        )
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { sortAsc = !sortAsc }) {
                            Icon(
                                if (sortAsc) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                                contentDescription = if (sortAsc) {
                                    "当前升序，点按改为降序"
                                } else {
                                    "当前降序，点按改为升序"
                                },
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    if (query.isBlank()) "共 ${rules.size} 条规则 · 撤销时按名字还原回收站里的同名文件"
                    else "共 ${rules.size} 条规则 · 匹配 ${shown.size} 条",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (rules.isEmpty()) {
                item {
                    Text(
                        "还没有规则。\n在文件页勾选文件 → 删除 → 勾选「标记为垃圾」，之后同名/同哈希文件会自动移入回收站。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (shown.isEmpty()) {
                item {
                    Text(
                        "没有匹配「${query.trim()}」的规则",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(paged, key = { it.name.lowercase() }) { rule ->
                    com.open115.pad.ui.theme.AppCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    rule.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    // 后果先写清楚：这条规则会删文件、而且全盘生效
                                    StatusBadge("移入回收站", C.RedBg, C.RedFg)
                                    StatusBadge("全盘生效", C.BlueBg, C.BlueFg)
                                    StatusBadge(
                                        if (rule.sha1.isNullOrBlank()) "仅文件名" else "同名或同哈希",
                                        C.SlateBg,
                                        C.SlateFg,
                                    )
                                    // 累计清掉过多少个文件（删除成功才计，见 GarbageRule.hits）。
                                    // 淘汰按"命中低且时间久"挑牺牲者，把它亮出来才好判断哪条该手动撤；
                                    // 0 次的不显示——"清过 0 次"是噪音，没删过东西的规则没有信息量。
                                    if (rule.hits > 0) {
                                        StatusBadge("清过 ${rule.hits} 次", C.AmberBg, C.AmberFg)
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = { undoTarget = rule },
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = C.RedFg),
                            ) {
                                Text("撤销", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // 分页尾巴：还有没显示完的，提示继续下滑自动加载
                if (paged.size < shown.size) {
                    item(key = "more-hint") {
                        Text(
                            "已显示前 ${paged.size} 条，共 ${shown.size} 条 · 继续下滑自动加载",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // 清空是全量操作：搜索态下列出的是子集，此时不显示，避免"看着几条、删的是全部"
                if (query.isBlank()) {
                    item {
                        TextButton(
                            onClick = {
                                if (!confirmClear) {
                                    confirmClear = true
                                } else {
                                    confirmClear = false
                                    scope.launch {
                                        container.garbageRules.clearRules()
                                        Toast.makeText(context, "已清空全部自动清理规则", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (confirmClear) "再点一次：清空全部规则（不还原已清理的文件）" else "清空全部规则",
                                color = C.RedFg,
                            )
                        }
                    }
                }
            }
        }
        }
        }
    }

    undoTarget?.let { target ->
        FadeAlertDialog(
            onDismissRequest = { if (!working) undoTarget = null },
            title = { Text("撤销标记") },
            text = {
                Text("撤销「${target.name}」后，不会再按它自动清理；回收站里所有同名文件会被还原。")
            },
            confirmButton = {
                Button(
                    enabled = !working,
                    onClick = {
                        working = true
                        scope.launch {
                            val msg = container.garbageRestore.undoRule(target.name)
                            working = false
                            undoTarget = null
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text(if (working) "处理中…" else "撤销并还原") }
            },
            dismissButton = {
                TextButton(enabled = !working, onClick = { undoTarget = null }) { Text("取消") }
            },
        )
    }
}

/** 规则列表分页展示的每页条数（滚到接近尾部自动续页，见 GarbageRulesManager） */
private const val RULES_PAGE = 200
