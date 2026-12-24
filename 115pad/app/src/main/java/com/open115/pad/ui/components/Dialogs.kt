package com.open115.pad.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.open115.pad.data.FileItem
import com.open115.pad.data.OpenApi
import com.open115.pad.data.listDirPaged
import kotlinx.coroutines.launch

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String = "确定",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    /** 附加内容（勾选项这类）画在说明文字与按钮之间；null = 没有附加 */
    extra: (@Composable () -> Unit)? = null,
) {
    val haptic = rememberHaptic()
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(text)
                extra?.invoke()
            }
        },
        confirmButton = {
            Button(onClick = {
                haptic()
                onConfirm()
            }) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun TextEntryDialog(
    title: String,
    label: String,
    initial: String = "",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    /** 固定后缀（不可编辑）：显示在输入框尾部，输入框里只编辑主体名；空 = 没有后缀 */
    suffix: String = "",
) {
    var value by remember { mutableStateOf(initial) }
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                suffix = if (suffix.isEmpty()) null else {
                    {
                        Text(
                            suffix,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { if (value.isNotBlank()) onConfirm(value.trim()) }, enabled = value.isNotBlank()) {
                Text("确定")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 压缩包解压密码输入框（加密压缩包才弹）。
 *
 * 刻意不回填已记住的密码：记住的那份只用来"带着试一次"，失败就回到这里让用户重输，
 * 把密码显示在输入框里等于把它摊在屏幕上（截图/旁边的人都看得见）。
 *
 * @param wrong true = 上一次给的密码没成（文案改成"密码可能不对"）
 * @param hasRemembered 本机已记住一个密码：给一个「忘掉」出口，否则记住之后就没法撤销了
 * @param onConfirm 密码 + 是否勾了「记住这个密码」
 */
@Composable
fun ArchivePasswordDialog(
    fileName: String,
    wrong: Boolean,
    hasRemembered: Boolean,
    onForget: () -> Unit,
    onConfirm: (password: String, remember: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(false) }
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (wrong) "密码可能不对" else "这个压缩包需要密码") },
        text = {
            Column {
                Text(fileName, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("解压密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { remember = !remember },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = remember, onCheckedChange = { remember = it })
                        Text("记住这个密码", style = MaterialTheme.typography.bodySmall)
                    }
                    // 已经记住一个了 → 给条退路（不然勾过之后只能靠清应用数据）
                    if (hasRemembered) {
                        TextButton(onClick = onForget) { Text("忘掉", style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "密码会发给 115 由它解压（不是本机解密）。记住的密码明文存在本机设置里，" +
                        "以后遇到加密包会自动带上。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (value.isNotBlank()) onConfirm(value, remember) },
                enabled = value.isNotBlank(),
            ) { Text("解压") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 文件夹选择器：浏览 115 目录树并选中一个目标文件夹，用于移动/复制/云下载保存位置。
 *
 * 默认起点是根目录：面包屑只记录本次会话内点进去的路径，没有上级祖先链，
 * 若从"上次选过的目录"直接进入，用户会被困在该目录里无法返回上层
 * （表现为云下载"换不了保存目录/选择目录不生效"）。当前已保存的值由调用方自行展示。
 *
 * @param initialStack 想从某个已知目录起步时给一条**从根开始的完整**面包屑（cid to 名字），
 *   例如云解压直接用文件页当前那串 `ui.stack`。★必须是完整的：只给半截仍然会把人困在里头。
 *   不给 = 根目录。
 * @param extraAction 左下角额外一个动作（label to 回调），例如云解压的"用当前目录"。
 */
@Composable
fun FolderPickerDialog(
    api: OpenApi,
    title: String,
    onDismiss: () -> Unit,
    onPick: (cid: String, name: String) -> Unit,
    initialStack: List<Pair<String, String>>? = null,
    extraAction: Pair<String, () -> Unit>? = null,
) {
    var stack by remember {
        mutableStateOf(
            initialStack
                ?.takeIf { it.isNotEmpty() }
                ?.let { init -> if (init.first().first == "0") init else listOf("0" to "根目录") + init }
                ?: listOf("0" to "根目录"),
        )
    }
    var dirs by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun load(cid: String) {
        scope.launch {
            loading = true
            error = null
            try {
                // 全量翻页后再在客户端挑目录：接口没有"只给目录"的开关，而**少列的目录用户
                // 在选择器里根本点不到** —— 大目录里那一堆文件夹会跟着被截掉
                val page = listDirPaged(api, cid, order = "file_name", asc = 1)
                dirs = page.items.filter { it.isDir }
            } catch (e: Exception) {
                error = e.message
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(stack) { load(stack.last().first) }

    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(stack.size) { i ->
                        Text(
                            stack[i].second + if (i < stack.size - 1) " ›" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (i == stack.size - 1) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable {
                                if (i < stack.size - 1) stack = stack.subList(0, i + 1)
                            },
                        )
                    }
                }
                Box(Modifier.height(360.dp).padding(vertical = 8.dp)) {
                    when {
                        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(error!!, color = MaterialTheme.colorScheme.error)
                        }
                        dirs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("没有子文件夹")
                        }
                        else -> LazyColumn {
                            items(dirs, key = { it.fid ?: it.fn }) { dir ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { stack = stack + ((dir.fid ?: "0") to dir.fn) }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Outlined.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        dir.fn,
                                        modifier = Modifier.padding(start = 12.dp),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onPick(stack.last().first, stack.last().second) }) {
                Text("选择此目录")
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                extraAction?.let { (label, action) ->
                    TextButton(onClick = action) { Text(label) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

/**
 * 「下载到本机」确认框。
 *
 * @param extraLabel 第二个动作的按钮文案（`.torrent` 用"云下载"、压缩包用"云解压"）；null = 不显示
 * @param extraNote 第二行说明：种子在读时的进度、解析出的内容摘要、或失败原因
 * @param extraNoteClick 给了就让 extraNote 那行可点（右侧带 ›）：例如点"解压到：xxx"去改目标目录
 * @param footer 正文最后再追加一块（目前是种子截图预览）；不给就不占地方
 */
@Composable
fun DownloadDialog(
    name: String,
    sizeText: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    extraLabel: String? = null,
    extraEnabled: Boolean = true,
    extraNote: String? = null,
    extraNoteClick: (() -> Unit)? = null,
    onExtra: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name, maxLines = 2) },
        text = {
            Column {
                Text(sizeText)
                extraNote?.let {
                    Spacer(Modifier.height(8.dp))
                    val noteStyle = MaterialTheme.typography.bodySmall
                    val noteColor = MaterialTheme.colorScheme.onSurfaceVariant
                    if (extraNoteClick == null) {
                        Text(it, style = noteStyle, color = noteColor)
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { extraNoteClick() }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(it, style = noteStyle, color = noteColor, modifier = Modifier.weight(1f))
                            Icon(
                                Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = noteColor,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                footer?.let {
                    Spacer(Modifier.height(10.dp))
                    it()
                }
            }
        },
        confirmButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (extraLabel != null) {
                    TextButton(onClick = { onExtra?.invoke() }, enabled = extraEnabled) { Text(extraLabel) }
                    Spacer(Modifier.width(4.dp))
                }
                Button(onClick = onDownload) { Text("下载") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 搜索框（文件页顶部展开用） */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, onSearch: () -> Unit, onClose: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text("搜索文件") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回") }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

/** 宽度参考常量，供侧栏使用 */
val SidePaneWidth = 320.dp
