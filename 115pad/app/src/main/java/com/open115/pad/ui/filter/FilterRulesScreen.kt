package com.open115.pad.ui.filter

import com.open115.pad.ui.theme.LiquidTopBar
import com.open115.pad.ui.theme.AppSwitch
import com.open115.pad.ui.theme.LocalWallpaperGlass
import com.open115.pad.ui.theme.WallpaperGlassStyle
import com.open115.pad.ui.theme.liquidBackdrop
import com.open115.pad.ui.theme.liquidGlass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.open115.pad.AppContainer
import com.open115.pad.data.FileItem
import com.open115.pad.data.FilterPrefs
import com.open115.pad.data.FilterRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import androidx.compose.ui.draw.clip
import com.open115.pad.ui.components.FadeAlertDialog

/**
 * 过滤方案管理 VM：方案的增删改查直写 DataStore（整存整取 JSON 列表）。
 */
class FilterRulesViewModel(private val prefs: FilterPrefs) : ViewModel() {

    private val _schemes = MutableStateFlow(emptyList<FilterRules.FilterScheme>())
    val schemes = _schemes.asStateFlow()

    init {
        viewModelScope.launch { prefs.schemes.collect { _schemes.value = it } }
    }

    private fun persist(next: List<FilterRules.FilterScheme>) {
        _schemes.value = next
        viewModelScope.launch { prefs.setSchemes(next) }
    }

    fun upsert(scheme: FilterRules.FilterScheme) = persist(
        _schemes.value.filterNot { it.id == scheme.id } + scheme,
    )

    fun remove(id: String) = persist(_schemes.value.filterNot { it.id == id })

    fun setEnabled(id: String, enabled: Boolean) = persist(
        _schemes.value.map { if (it.id == id) it.copy(enabled = enabled) else it },
    )
}

/**
 * 文件规则页：两块互不干扰的规则。
 *  - 显示规则（非破坏性）：只隐藏列表条目，方案列表支持启用/编辑/删除；
 *  - 自动清理（破坏性）：入口进 [GarbageRulesManager]，命中后移入回收站。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterRulesScreen(container: AppContainer) {
    val vm: FilterRulesViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        initializer = { FilterRulesViewModel(container.filterPrefs) },
    )
    val schemes by vm.schemes.collectAsState()
    var editing by remember { mutableStateOf<FilterRules.FilterScheme?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<FilterRules.FilterScheme?>(null) }
    // 自动清理规则管理页（查看 / 撤销标记，撤销时从回收站还原）
    var showGarbageRules by remember { mutableStateOf(false) }
    val garbageRules by container.garbageRules.rules.collectAsState()
    val C = com.open115.pad.ui.theme.AppColors

    // 编辑器/规则管理都是全屏覆盖：返回键先退回方案列表，而不是退出应用
    androidx.activity.compose.BackHandler(enabled = editing != null || isNew || showGarbageRules) {
        when {
            showGarbageRules -> showGarbageRules = false
            else -> {
                editing = null
                isNew = false
            }
        }
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            LiquidTopBar(title = { Text("文件规则") })
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                "方案规则可选「只隐藏」或「自动删除」：隐藏只改列表可见性、不动云端文件；" +
                    "自动删除把会被它隐藏的文件移入回收站（可还原）——禁止全局、必须绑定目录、保存时二次确认。" +
                    "自动清理（标记规则）在页面下方。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(4.dp))

            // ---- 分组一：显示规则（非破坏性，只影响列表）。新建入口就放在这一组的标题行
            // （原先吊在右下角的 FAB：离它管的那组规则一屏之隔，还得给底部的自动清理卡让位）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp),
            ) {
                Text(
                    "显示规则",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                com.open115.pad.ui.theme.StatusBadge("隐藏 / 自动删除 可选", C.GreenBg, C.GreenFg)
                Spacer(Modifier.weight(1f))
                com.open115.pad.ui.theme.AppChip(
                    label = "新建规则",
                    selected = false,
                    onClick = { isNew = true },
                    leading = {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = null,
                            Modifier.size(16.dp),
                            tint = C.AccentDeep,
                        )
                    },
                )
            }
            Text(
                "方案按列表顺序解析；同一目录命中多个方案时取靠前的。子目录未单独绑定时就近继承父级方案。" +
                    "「自动删除」方案不在文件页漏斗里出现，进入绑定目录（含子目录）时自动执行。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )

            if (schemes.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        "还没有方案规则\n点右上方「新建规则」加一条（可选只隐藏或自动删除），再绑定生效目录",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                // 宽屏自适应双列卡片网格（minSize 380dp：手机 1 列、平板 2 列），内容居中防拉伸
                com.open115.pad.ui.theme.AdaptiveCardGrid(
                    items = schemes,
                    key = { it.id },
                    modifier = Modifier.weight(1f),
                ) { scheme ->
                    SchemeCard(
                        scheme = scheme,
                        onToggle = { vm.setEnabled(scheme.id, !scheme.enabled) },
                        onEdit = {
                            isNew = false
                            editing = scheme
                        },
                        onDelete = { deleteTarget = scheme },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // ---- 分组二：自动清理（破坏性，命中后进回收站）——固定在这一页的最下 ----
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
            ) {
                Text(
                    "自动清理",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                com.open115.pad.ui.theme.StatusBadge("会移入回收站", C.RedBg, C.RedFg)
            }
            // 入口：查看已标记的规则；撤销时把这条规则清理过的文件从回收站还原
            com.open115.pad.ui.theme.AppCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clickable { showGarbageRules = true },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(C.RedBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Report,
                            contentDescription = null,
                            tint = C.RedFg,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "自动清理规则",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "${garbageRules.size} 条规则 · 命中后移入回收站，可撤销",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    // 编辑器 = 全屏覆盖层，渲染在外层 Scaffold 之外（否则其顶栏会被外层顶栏盖住，保存按钮点不到）。
    // editing 非空 = 编辑已有方案；isNew = 新建。两态互斥，保存/返回时一并清零。
    if (editing != null || isNew) {
        SchemeEditor(
            initial = editing ?: FilterRules.FilterScheme(
                id = UUID.randomUUID().toString(),
                name = "",
            ),
            isNew = isNew,
            api = container.openApi,
            onSave = { scheme ->
                vm.upsert(scheme)
                editing = null
                isNew = false
            },
            onBack = {
                editing = null
                isNew = false
            },
        )
    }

    if (showGarbageRules) {
        GarbageRulesManager(container) { showGarbageRules = false }
    }

    deleteTarget?.let { target ->
        FadeAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除显示规则") },
            text = { Text("确定删除「${target.name.ifBlank { "未命名规则" }}」？只删规则，不会动云端文件。") },
            confirmButton = {
                Button(onClick = {
                    vm.remove(target.id)
                    deleteTarget = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SchemeCard(
    scheme: FilterRules.FilterScheme,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val C = com.open115.pad.ui.theme.AppColors
    com.open115.pad.ui.theme.AppCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        // 顶部：规则彩色微图标 + 名称加粗 + 圆润开关
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(C.AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = C.AccentDeep,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                scheme.name.ifBlank { "未命名规则" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AppSwitch(checked = scheme.enabled, onCheckedChange = { onToggle() })
        }

        // 中部：配置状态彩色徽章行（窄屏自动换行）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // 先声明后果：隐藏类只藏不删；删除类红色徽章明确后果
            if (scheme.mode == FilterRules.SchemeMode.DELETE) {
                com.open115.pad.ui.theme.StatusBadge("自动删除", C.RedBg, C.RedFg)
                if (scheme.scope == FilterRules.Scope.DIRS) {
                    com.open115.pad.ui.theme.StatusBadge("含子目录", C.PurpleBg, C.PurpleFg)
                }
            } else {
                com.open115.pad.ui.theme.StatusBadge("只隐藏", C.GreenBg, C.GreenFg)
            }
            if (scheme.scope == FilterRules.Scope.GLOBAL) {
                com.open115.pad.ui.theme.StatusBadge("全局生效", C.BlueBg, C.BlueFg)
            } else {
                com.open115.pad.ui.theme.StatusBadge("绑定 ${scheme.dirs.size} 个目录", C.PurpleBg, C.PurpleFg)
            }
            com.open115.pad.ui.theme.StatusBadge(
                if (scheme.group.mode == FilterRules.Combinator.ALL) "AND 逻辑" else "OR 逻辑",
                C.SlateBg, C.SlateFg,
            )
            com.open115.pad.ui.theme.StatusBadge(
                "${countConditions(scheme.group)} 个条件",
                C.GreenBg, C.GreenFg,
            )
            com.open115.pad.ui.theme.StatusBadge(
                when (scheme.group.action) {
                    FilterRules.FilterAction.KEEP_MATCHED -> "显示命中项"
                    FilterRules.FilterAction.EXCLUDE_MATCHED -> "隐藏命中项"
                },
                C.AmberBg, C.AmberFg,
            )
        }

        // 底部：右对齐的 [编辑]（浅灰底）与 [删除]（淡红底）
        Row(
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextButton(
                onClick = onEdit,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = C.GraySoft,
                    contentColor = C.TextPrimary,
                ),
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = null, Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("编辑", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = onDelete,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = C.RedBg,
                    contentColor = C.RedFg,
                ),
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null, Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("删除", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** 递归统计条件树中的叶子条件数 */
private fun countConditions(group: FilterRules.RuleGroup): Int = FilterRules.countConditions(group)

// ---------------- 方案编辑器（条件树 + 生效范围） ----------------

private const val MAX_TREE_DEPTH = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SchemeEditor(
    initial: FilterRules.FilterScheme,
    isNew: Boolean,
    api: com.open115.pad.data.OpenApi,
    onSave: (FilterRules.FilterScheme) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by remember { mutableStateOf(initial.name) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var mode by remember { mutableStateOf(initial.mode) }
    var group by remember { mutableStateOf(initial.group) }
    var scope by remember { mutableStateOf(initial.scope) }
    var dirs by remember { mutableStateOf(initial.dirs) }
    var pickerOpen by remember { mutableStateOf(false) }
    /** 保存「自动删除」方案前的二次确认（deletionIssues 已通过才弹） */
    var confirmDelete by remember { mutableStateOf(false) }

    // 打开期间通知根布局把液体背景铺到左侧导航栏下面
    DisposableEffect(Unit) {
        com.open115.pad.ui.theme.OverlayBackdropState.enter()
        onDispose { com.open115.pad.ui.theme.OverlayBackdropState.exit() }
    }

    /** 当前编辑态组装成方案：保存与二次确认共用同一份，弹窗里看到的 = 实际保存的 */
    fun buildScheme(): FilterRules.FilterScheme = initial.copy(
        name = name.trim(),
        enabled = enabled,
        group = group,
        scope = scope,
        dirs = dirs,
        mode = mode,
    )

    // 编辑器是覆盖在方案列表上的全屏层：整层先用不透明的液体背景盖住底层列表，
    // 再把 Scaffold 设为透明。否则顶栏四周会被 Scaffold 的实底矩形填成一片白，
    // 圆角胶囊顶栏浮不出来，和左侧圆角导航栏看着像两套东西。
    // 覆盖层底色要取调色板的实底：不能取 BgSolid —— 它依赖 LocalWallpaperGlass.active，
    // 下面为了让玻璃在覆盖层里走常规白色填充会把它置 false，此时 BgSolid 会退化成半透明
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
            // 壁纸模式下 palette.bg 会被调成半透明，必须先铺一层实底再叠光晕，
            // 否则覆盖层会把底下的方案列表透出来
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
                    title = { Text(if (isNew) "新建规则" else "编辑规则") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        val candidate = buildScheme()
                        val issues = FilterRules.deletionIssues(candidate)
                        TextButton(
                            onClick = {
                                if (mode == FilterRules.SchemeMode.DELETE) confirmDelete = true
                                else onSave(buildScheme())
                            },
                            enabled = name.isNotBlank() && issues.isEmpty(),
                        ) { Text("保存") }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp)
                    .padding(14.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppSwitch(checked = enabled, onCheckedChange = { enabled = it })
                    Spacer(Modifier.width(8.dp))
                    Text("启用该规则", style = MaterialTheme.typography.bodyMedium)
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "动作",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                // ★ 动作二选一：隐藏（默认，老方案反序列化自动落 HIDE）或自动删除（受控：绑目录+二次确认）
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { mode = FilterRules.SchemeMode.HIDE },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = mode == FilterRules.SchemeMode.HIDE,
                            onClick = { mode = FilterRules.SchemeMode.HIDE },
                        )
                        Text("只隐藏（不动云端文件）")
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            mode = FilterRules.SchemeMode.DELETE
                            // 删除面必须显式落目录：选删除时把全局 scope 掰到目录绑定
                            if (scope == FilterRules.Scope.GLOBAL) scope = FilterRules.Scope.DIRS
                        },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = mode == FilterRules.SchemeMode.DELETE,
                            onClick = {
                                mode = FilterRules.SchemeMode.DELETE
                                // 删除面必须显式落目录：选删除时把全局 scope 掰到目录绑定
                                if (scope == FilterRules.Scope.GLOBAL) scope = FilterRules.Scope.DIRS
                            },
                        )
                        Text("自动删除（条件命中的文件移入回收站）")
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            // 条件树
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("条件树", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(
                    "可嵌套 ${MAX_TREE_DEPTH} 层",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))

            GroupEditor(
                group = group,
                depth = 1,
                onChange = { group = it },
                hideAction = mode == FilterRules.SchemeMode.DELETE,
            )

            Spacer(Modifier.height(14.dp))
            // 生效范围
            Column(
                Modifier
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp)
                    .padding(14.dp),
            ) {
                Text(
                    "生效范围",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = mode != FilterRules.SchemeMode.DELETE) {
                            scope = FilterRules.Scope.GLOBAL
                        },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = scope == FilterRules.Scope.GLOBAL,
                            onClick = { scope = FilterRules.Scope.GLOBAL },
                            // 自动删除规则禁止全局：整个网盘都是删除面，绝不自动放行
                            enabled = mode != FilterRules.SchemeMode.DELETE,
                        )
                        Text(
                            if (mode == FilterRules.SchemeMode.DELETE) "全局默认（自动删除规则不可用）"
                            else "全局默认（未单独绑定的目录都走它）",
                            color = if (mode == FilterRules.SchemeMode.DELETE) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { scope = FilterRules.Scope.DIRS },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = scope == FilterRules.Scope.DIRS,
                            onClick = { scope = FilterRules.Scope.DIRS },
                        )
                        Text("绑定到指定目录（子目录就近继承）")
                    }
                }
                // 自动删除的保存闸门提示：绑定目录必填（deletionIssues 拦保存）
                if (mode == FilterRules.SchemeMode.DELETE && dirs.isEmpty()) {
                    Text(
                        "自动删除规则必须绑定至少一个目录（禁止全局），否则无法保存",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    )
                }

                if (scope == FilterRules.Scope.DIRS) {
                    Spacer(Modifier.height(8.dp))
                    // 已绑定目录：芯片 + ✕
                    if (dirs.isEmpty()) {
                        Text(
                            "还没绑定目录，点下面按钮可视化选择",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(dirs) { _, dir ->
                            Row(
                                Modifier
                                    .liquidGlass(RoundedCornerShape(12.dp), elevation = 2.dp)
                                    .padding(start = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Text(
                                        dir.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        dir.fullPath,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                IconButton(onClick = { dirs = dirs.filterNot { it.cid == dir.cid } }) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "移除 ${dir.name}",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    com.open115.pad.ui.theme.AppChip(
                        label = "添加目录",
                        selected = false,
                        onClick = { pickerOpen = true },
                        leading = {
                            Icon(
                                Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            // 样例测试：输文件名实时看这条方案对它的判定（隐藏/删除方案都可用）
            SampleTestBox(group, mode)
        }
        }
        }
    }

    if (pickerOpen) {
        DirMultiPickerDialog(
            api = api,
            onDismiss = { pickerOpen = false },
            onConfirm = { picked ->
                // 合并去重（同一 cid 只保留一条，保留新选择的 fullPath）
                dirs = (dirs + picked).distinctBy { it.cid }
                pickerOpen = false
            },
        )
    }

    if (confirmDelete) {
        val c = buildScheme()
        FadeAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确认启用自动删除") },
            text = {
                Column {
                    Text("规则「${c.name}」保存后，进入绑定目录（含子目录）时，条件命中的文件（样例测试里显示「会被删除」的）将自动移入回收站。")
                    Spacer(Modifier.height(8.dp))
                    Text("· 仅对绑定的目录及其子目录生效（禁止全局）")
                    Text("· 条件描述的是垃圾：命中即删，顶层「保留/排除」不参与判定")
                    Text("· 删除 = 移入回收站，可在操作记录或回收站还原")
                    Text("· 不确定就先用底部「样例测试」验证条件")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onSave(c)
                }) { Text("确认启用") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

/** 体积条件的输入单位（仅输入辅助，存储恒为字节） */
private enum class SizeUnit(val label: String, val factor: Long) {
    B("B", 1), KB("KB", 1024), MB("MB", 1024 * 1024),
}

/** 数值回显：整值去小数点，小数保留两位并去尾零（1.50 → 1.5） */
private fun sizeText(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString()
    else "%.2f".format(v).trimEnd('0').trimEnd('.')

/**
 * 体积条件输入：数值框 + **单位轮换 chip（B → KB → MB）**。
 *
 * 为什么必须能选 B：广告文件普遍只有几 B～几十 KB，旧 UI 只有 MB 一档（0.00001MB 根本输不进去），
 * 而且 SIZE_LT 的旧判据还把 0 字节排除在"小于 N"之外——广告清理场景两头堵死。
 * 单位只是输入辅助，[FilterRules.RuleCondition.bytes] 恒存字节；编辑既有条件时按值自适应挑初始单位。
 */
@Composable
private fun SizeConditionRow(condition: FilterRules.RuleCondition, onChange: (FilterRules.RuleCondition) -> Unit) {
    // 初始单位按既有值自适应（整 KB/整 MB 用大单位，零头值用 B）；新条件默认 MB
    var unit by remember {
        mutableStateOf(
            when {
                condition.bytes > 0 && condition.bytes % (1024 * 1024) == 0L -> SizeUnit.MB
                condition.bytes > 0 && condition.bytes % 1024 == 0L -> SizeUnit.KB
                condition.bytes > 0 -> SizeUnit.B
                else -> SizeUnit.MB
            },
        )
    }
    // ★ 文本不能用 condition.bytes 当 remember key：打字每敲一位 bytes 就变、文本会被回显逻辑顶掉
    var text by remember { mutableStateOf(if (condition.bytes <= 0) "" else sizeText(condition.bytes.toDouble() / unit.factor)) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                text = raw
                val v = raw.toDoubleOrNull()
                onChange(
                    condition.copy(
                        bytes = if (v == null || v <= 0) 0L else (v * unit.factor).toLong().coerceAtLeast(1L),
                    ),
                )
            },
            label = { Text("大小") },
            singleLine = true,
            modifier = Modifier.width(140.dp),
        )
        Spacer(Modifier.width(6.dp))
        // 单位轮换 B → KB → MB：切单位时按当前字节值换算显示文本（存储恒为字节，不变）
        com.open115.pad.ui.theme.AppChip(
            label = unit.label,
            selected = true,
            onClick = {
                val next = when (unit) {
                    SizeUnit.B -> SizeUnit.KB
                    SizeUnit.KB -> SizeUnit.MB
                    SizeUnit.MB -> SizeUnit.B
                }
                unit = next
                text = if (condition.bytes <= 0) "" else sizeText(condition.bytes.toDouble() / next.factor)
            },
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "低于/超过该值时命中；「大小小于」含 0 字节文件",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 编辑器底部的样例测试：每行一个文件名，实时显示这条方案对它的判定。
 * 删除方案用 [FilterRules.isGarbageHit]（命中即删）、隐藏方案用 [FilterRules.evaluate]，与实际执行完全一致。
 */
@Composable
private fun SampleTestBox(group: FilterRules.RuleGroup, mode: FilterRules.SchemeMode) {
    var text by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Tune, contentDescription = null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "样例测试",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "每行一个文件名 · 实时判定",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("文件名") },
            placeholder = { Text("例如：xxxx.com@abc-123.mp4") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 8.dp)) {
                lines.forEach { line ->
                    // 伪 FileItem：只带文件名与扩展名（TYPE_IS 靠 ico 后缀推断，见 FilterRules.guessType）
                    val file = FileItem(
                        fn = line,
                        fc = 1,
                        ico = line.substringAfterLast('.', "").takeIf { it.isNotBlank() },
                    )
                    // 删除方案按"命中即删"判据给样例结论，与浏览管线的实际执行完全一致
                    val hit = mode == FilterRules.SchemeMode.DELETE && FilterRules.isGarbageHit(file, group)
                    val pass = if (mode == FilterRules.SchemeMode.DELETE) !hit else FilterRules.evaluate(file, group)
                    val C = com.open115.pad.ui.theme.AppColors
                    Text(
                        when {
                            mode == FilterRules.SchemeMode.DELETE && !pass -> "✗ 会被删除"
                            mode == FilterRules.SchemeMode.DELETE -> "✓ 保留"
                            !pass -> "✗ 被隐藏"
                            else -> "✓ 显示"
                        },
                        color = if (pass) C.GreenFg else C.RedFg,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (group.hasSizeCondition()) {
                    Text(
                        "样例未模拟体积（按 0 字节参与判定）：体积条件对实际文件的判定以真实大小为准",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** 条件树里有没有体积类条件（样例测试框的提示用：伪样例固定 0 字节，体积判定仅供参考） */
private fun FilterRules.RuleGroup.hasSizeCondition(): Boolean =
    conditions.any { it.kind == FilterRules.ConditionKind.SIZE_GT || it.kind == FilterRules.ConditionKind.SIZE_LT } ||
        groups.any { it.hasSizeCondition() }

/**
 * 递归条件组编辑器：模式(AND/OR) + 动作(保留/排除) + 条件行 + 子组。
 * depth 限制嵌套层数，避免 UI 无限套娃。
 */
@Composable
private fun GroupEditor(
    group: FilterRules.RuleGroup,
    depth: Int,
    onChange: (FilterRules.RuleGroup) -> Unit,
    /** 自动删除方案的顶层组：条件命中即删，"保留/排除"动作不参与判定 → 不显示选择，改显提示 */
    hideAction: Boolean = false,
) {
    val shape = RoundedCornerShape(if (depth == 1) 16.dp else 12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = shape,
                elevation = if (depth == 1) 4.dp else 2.dp,
                tint = if (depth > 1) MaterialTheme.colorScheme.primary.copy(alpha = 0.04f) else null,
            )
            .padding(if (depth == 1) 12.dp else 8.dp),
    ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                com.open115.pad.ui.theme.AppChip(
                    label = "且 (AND)",
                    selected = group.mode == FilterRules.Combinator.ALL,
                    onClick = { onChange(group.copy(mode = FilterRules.Combinator.ALL)) },
                )
                com.open115.pad.ui.theme.AppChip(
                    label = "或 (OR)",
                    selected = group.mode == FilterRules.Combinator.ANY,
                    onClick = { onChange(group.copy(mode = FilterRules.Combinator.ANY)) },
                )
                Spacer(Modifier.width(4.dp))
                if (hideAction) {
                    Text(
                        "自动删除：条件命中即删",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    com.open115.pad.ui.theme.AppChip(
                        label = "保留",
                        selected = group.action == FilterRules.FilterAction.KEEP_MATCHED,
                        onClick = { onChange(group.copy(action = FilterRules.FilterAction.KEEP_MATCHED)) },
                    )
                    com.open115.pad.ui.theme.AppChip(
                        label = "排除",
                        selected = group.action == FilterRules.FilterAction.EXCLUDE_MATCHED,
                        onClick = { onChange(group.copy(action = FilterRules.FilterAction.EXCLUDE_MATCHED)) },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            group.conditions.forEachIndexed { i, cond ->
                ConditionRow(
                    condition = cond,
                    onChange = { next ->
                        onChange(group.copy(conditions = group.conditions.toMutableList().apply { set(i, next) }))
                    },
                    onRemove = { onChange(group.copy(conditions = group.conditions.filterIndexed { idx, _ -> idx != i })) },
                )
            }

            // 子组（递归）
            group.groups.forEachIndexed { gi, sub ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "子组 ${gi + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { onChange(group.copy(groups = group.groups.filterIndexed { idx, _ -> idx != gi })) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "删除子组", Modifier.size(16.dp))
                    }
                }
                GroupEditor(
                    group = sub,
                    depth = depth + 1,
                    onChange = { next ->
                        onChange(group.copy(groups = group.groups.toMutableList().apply { set(gi, next) }))
                    },
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                com.open115.pad.ui.theme.AppChip(
                    label = "添加条件",
                    selected = false,
                    onClick = {
                        onChange(
                            group.copy(
                                conditions = group.conditions + FilterRules.RuleCondition(
                                    kind = FilterRules.ConditionKind.NAME_CONTAINS,
                                ),
                            ),
                        )
                    },
                )
                if (depth < MAX_TREE_DEPTH) {
                    com.open115.pad.ui.theme.AppChip(
                        label = "添加子组",
                        selected = false,
                        onClick = { onChange(group.copy(groups = group.groups + FilterRules.RuleGroup())) },
                    )
                }
            }
    }
}

/** 单个条件行：种类下拉 + 参数输入（按种类切换） */
@Composable
private fun ConditionRow(
    condition: FilterRules.RuleCondition,
    onChange: (FilterRules.RuleCondition) -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val kind = condition.kind

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                com.open115.pad.ui.theme.AppChip(
                    label = kind.label,
                    selected = true,
                    onClick = { menuOpen = true },
                )
                androidx.compose.material3.DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    FilterRules.ConditionKind.entries.forEach { k ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(k.label) },
                            onClick = {
                                onChange(condition.copy(kind = k))
                                menuOpen = false
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRemove) {
                Icon(Icons.Outlined.Delete, contentDescription = "删除条件", Modifier.size(18.dp))
            }
        }

        when {
            kind.needsText -> OutlinedTextField(
                value = condition.text,
                onValueChange = { onChange(condition.copy(text = it)) },
                label = { Text(if (kind == FilterRules.ConditionKind.NAME_REGEX) "正则表达式" else "关键词") },
                singleLine = true,
                isError = kind == FilterRules.ConditionKind.NAME_REGEX && condition.text.isNotBlank() &&
                    runCatching { Regex(condition.text) }.isFailure,
                modifier = Modifier.fillMaxWidth(),
            )

            kind.needsSize -> SizeConditionRow(condition, onChange)

            kind.needsType -> LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(FilterRules.TYPE_LABELS) { _, (value, label) ->
                    com.open115.pad.ui.theme.AppChip(
                        label = label,
                        selected = condition.bytes.toInt() == value,
                        onClick = { onChange(condition.copy(bytes = value.toLong())) },
                    )
                }
            }
        }

        if (kind.needsText && kind != FilterRules.ConditionKind.NAME_REGEX) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(
                    checked = condition.ignoreCase,
                    onCheckedChange = { onChange(condition.copy(ignoreCase = it)) },
                )
                Text("忽略大小写", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
