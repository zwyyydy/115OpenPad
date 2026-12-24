package com.open115.pad.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 移动端友好的标签编辑器：当前标签一排可点删的 chip + 「+ 添加」。
 *
 * 为什么不是逗号分隔文本框：手机上"从一串逗号里删掉中间一个"要做光标手术，没法用。
 * 这里删 = 点 chip 上的 ×，加 = 点「+ 添加」展开输入行，输入时下方出**点选建议**
 * （[suggestions] 按输入过滤，点一下就进），提交按分隔符切分 —— 粘 "4K，HDR"
 * 一次也进两条。分隔符与手动编辑表单的 [com.open115.pad.ui.media.splitManualList]
 * 同一套（，, / 、; ；换行），保证 chip 往返写回逗号串不碎。
 *
 * 现有 chip 点击 = 移除（沿用视频替换弹窗"点 chip 删"的交互）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagChipEditor(
    tags: List<String>,
    onChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    /** 字段名（如「类型」）：画在 chip 行上方的小标签，与表单文本框的 label 对齐 */
    label: String? = null,
    enabled: Boolean = true,
    /** 点选建议池（调用方排好序：预制标签在前、常用标签在后）；空 = 只能手输 */
    suggestions: List<String> = emptyList(),
) {
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }

    /** 提交输入：按分隔符切分、去重（不分大小写）后整体回调；空输入 = 收起输入行 */
    fun commit() {
        val parts = text.split(',', '，', '/', '、', ';', '；', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val additions = parts.filter { p -> tags.none { it.equals(p, true) } }
        if (additions.isNotEmpty()) onChange(tags + additions)
        text = ""
        adding = false
    }

    Column(modifier = modifier) {
        if (label != null) {
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { t ->
                InputChip(
                    selected = false,
                    onClick = { onChange(tags.filter { it != t }) },
                    enabled = enabled,
                    label = { Text(t) },
                    trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "移除") },
                )
            }
            if (enabled && !adding) {
                InputChip(selected = false, onClick = { adding = true }, label = { Text("+ 添加") })
            }
        }
        if (enabled && adding) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                enabled = enabled,
                placeholder = { Text("新标签（可逗号分隔多个）", fontSize = 12.sp) },
                trailingIcon = {
                    IconButton(onClick = { commit() }) {
                        Icon(Icons.Outlined.Check, contentDescription = "完成")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            val matches = suggestionMatches(tags, suggestions, text)
            if (matches.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    matches.forEach { s ->
                        SuggestionChip(
                            onClick = {
                                onChange(tags + s)
                                // 清掉过滤词接着点下一个；点击期间保持输入行展开
                                text = ""
                            },
                            label = { Text(s, fontSize = 13.sp) },
                        )
                    }
                }
            }
        }
    }
}

/** 建议过滤：不在已选里（不分大小写）、命中输入词（空输入 = 全部按池子顺序取前 12 个） */
private fun suggestionMatches(selected: List<String>, pool: List<String>, input: String): List<String> {
    val q = input.trim()
    val has = selected.map { it.lowercase() }.toSet()
    return pool.asSequence()
        .filter { it.lowercase() !in has }
        .filter { q.isEmpty() || it.contains(q, ignoreCase = true) }
        .take(12)
        .toList()
}
