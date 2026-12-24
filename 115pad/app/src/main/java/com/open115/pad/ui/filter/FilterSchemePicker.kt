package com.open115.pad.ui.filter

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.open115.pad.data.FilterRules
import com.open115.pad.ui.components.FadeAlertDialog
import com.open115.pad.ui.theme.AppSwitch

/**
 * 文件页漏斗的「显示规则」选择器。
 *
 * 解决两件事：
 *  - 没有规则的目录：列出已启用的方案，选一条即应用到**当前目录**（子目录未单独指派时继承）；
 *  - 已有规则的目录：当前解析出的方案打勾，选别的即"更换"（写一条目录指派覆盖原解析结果）。
 *
 * 指派存在 FilterPrefs 的 `dir_assignments_json`，**不改方案本身的绑定目录**；
 * 「恢复跟随上级」清掉本目录的指派，回到就近继承。
 */
@Composable
fun FilterSchemePickerDialog(
    dirName: String,
    schemes: List<FilterRules.FilterScheme>,
    /** 当前目录解析出的方案（不受总开关影响）；null = 当前没有规则生效 */
    currentSchemeId: String?,
    /** 当前目录的显式指派；null = 没有（跟随继承），ASSIGN_OFF = 显式不应用 */
    explicitAssignment: String?,
    filterOn: Boolean,
    onToggleFilter: (Boolean) -> Unit,
    onPick: (String) -> Unit,
    onPickOff: () -> Unit,
    onFollowInherit: () -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val offSelected = currentSchemeId == null
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("显示规则") },
        text = {
            Column {
                Text(
                    "当前目录：$dirName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onToggleFilter(!filterOn) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("启用显示过滤", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "关掉后列表恢复显示全部文件（规则与指派都保留）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AppSwitch(checked = filterOn, onCheckedChange = onToggleFilter)
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(
                    "选择后只影响本目录及其子目录；子目录可再单独换",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 说清楚"现在这条规则是哪来的"：本目录指定 / 继承上级 · 全局 / 没有
                val currentName = schemes.firstOrNull { it.id == currentSchemeId }?.name
                val explicitName = schemes.firstOrNull { it.id == explicitAssignment }?.name
                val status = when {
                    explicitAssignment == FilterRules.ASSIGN_OFF -> "本目录已指定：不应用"
                    explicitAssignment != null ->
                        "本目录已指定：" + (explicitName ?: "已停用的规则")
                    currentSchemeId != null -> "当前继承上级 / 全局：${currentName ?: ""}"
                    else -> "本目录当前没有生效规则"
                }
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(4.dp))

                if (schemes.isEmpty()) {
                    Text(
                        "没有已启用的显示规则。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(schemes, key = { it.id }) { scheme ->
                            SchemeChoiceRow(
                                name = scheme.name.ifBlank { "未命名规则" },
                                meta = schemeMeta(scheme),
                                selected = !offSelected && scheme.id == currentSchemeId,
                                onClick = { onPick(scheme.id) },
                            )
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                SchemeChoiceRow(
                    name = "不应用",
                    meta = "显示全部文件（本目录及子目录）",
                    selected = offSelected,
                    onClick = onPickOff,
                )

                if (explicitAssignment != null) {
                    TextButton(
                        onClick = onFollowInherit,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("恢复为跟随上级 / 全局")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            TextButton(onClick = {
                onDismiss()
                onManage()
            }) { Text("管理规则") }
        },
    )
}

@Composable
private fun SchemeChoiceRow(
    name: String,
    meta: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 规则卡的选择器副标题：作用范围 + 条件数，足够区分同名/相似规则 */
private fun schemeMeta(scheme: FilterRules.FilterScheme): String {
    val scope = if (scheme.scope == FilterRules.Scope.GLOBAL) {
        if (scheme.dirs.isEmpty()) "全局默认" else "全局默认 + 绑定 ${scheme.dirs.size} 个目录"
    } else {
        "绑定 ${scheme.dirs.size} 个目录"
    }
    return "$scope · ${FilterRules.countConditions(scheme.group)} 个条件"
}
