package com.open115.pad.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.open115.pad.AppContainer
import com.open115.pad.data.WebLoginApp
import com.open115.pad.util.qrBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 「网页会话」扫码登录/断开。
 *
 * 这是**增强功能**的独立开关：不连也不影响主功能（列表/播放/上传都走开放平台令牌）。
 * 连上之后云解压和导出目录树才会真的可用。
 *
 * @param onConnected 首次连上时回调（文件页拿它续跑"点了但还没登录"的那个动作）
 */
@Composable
fun WebSessionDialog(
    container: AppContainer,
    onDismiss: () -> Unit,
    onConnected: (() -> Unit)? = null,
) {
    val cookies by container.session.webSessionFlow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var qr by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    // 0 = 扫码，1 = 手动填写 cookie
    var mode by remember { mutableStateOf(0) }
    var manualText by remember { mutableStateOf("") }
    var manualBusy by remember { mutableStateOf(false) }
    // 绑定到哪个客户端：不同平台是各自独立的会话，登录一个会踢掉同平台原有登录
    var selectedApp by remember { mutableStateOf(WebLoginApp.WEB) }
    LaunchedEffect(Unit) {
        selectedApp = WebLoginApp.fromId(container.session.currentWebApp())
    }
    // onConnected 只该触发一次：轮询协程只在"从无到有"时调它
    val notified = remember { AtomicBoolean(false) }

    fun cancelPolling() {
        job?.cancel()
        job = null
        busy = false
        qr = null
        hint = null
    }

    fun start() {
        if (job != null) return
        error = null
        busy = true
        hint = "正在生成二维码…"
        qr = null
        // 整个扫码会话固定用开始时的这个平台：中途改选项不该换掉已扫的码归属
        val app = selectedApp
        job = scope.launch {
            try {
                container.session.saveWebApp(app.id)
                val q = container.webLogin.token()
                qr = qrBitmap(q.qrcode)
                hint = "请用 115 App 扫一扫（绑定${app.label}）"
                repeat(90) {
                    delay(1_200)
                    when (container.webLogin.status(q)) {
                        1 -> hint = "已扫码，请在手机上确认"
                        2 -> {
                            val c = container.webLogin.result(q.uid, app.id)
                            container.session.saveWebSession(c.uid, c.cid, c.seid, c.kid, app.id)
                            qr = null
                            hint = "已连接：${c.masked} · ${app.label}"
                            if (notified.compareAndSet(false, true)) onConnected?.invoke()
                            return@launch
                        }
                        -1 -> {
                            error = "二维码已过期，请重新生成"
                            qr = null
                            return@launch
                        }
                        -2 -> {
                            error = "已在手机上取消登录"
                            qr = null
                            return@launch
                        }
                        else -> Unit
                    }
                }
                error = "等待扫码超时，请重新生成"
                qr = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "连接失败"
                qr = null
            } finally {
                busy = false
                job = null
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { job?.cancel() }
    }

    /**
     * 手动粘贴 cookie：先解析、再拿这段 cookie 探活，成功才落库。
     * 不先存再验是为了避免"界面闪一下已连接又掉线"。
     */
    fun connectManual() {
        if (manualBusy) return
        error = null
        val c = container.webLogin.parseCookieText(manualText, WebLoginApp.MANUAL)
        if (c == null) {
            error = "没解析到 UID / CID / SEID，请检查粘贴内容"
            return
        }
        manualBusy = true
        scope.launch {
            try {
                val ping = container.webApi.pingWith(c.header())
                if (ping.ok) {
                    container.session.saveWebSession(c.uid, c.cid, c.seid, c.kid, WebLoginApp.MANUAL)
                    hint = "已连接：${c.masked} · 手动填写"
                    if (notified.compareAndSet(false, true)) onConnected?.invoke()
                } else {
                    error = if (ping.code == 990001) {
                        "Cookie 无效或已过期，请重新复制"
                    } else {
                        ping.message ?: "Cookie 无效或已过期，请重新复制"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "验证失败"
            } finally {
                manualBusy = false
            }
        }
    }

    FadeAlertDialog(
        onDismissRequest = {
            cancelPolling()
            onDismiss()
        },
        title = { Text("网页会话") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "云解压、导出目录树这些网页接口只认浏览器 cookie：可以扫码登录，" +
                        "也可以直接把 cookie 粘贴进来。它和上面授权登录的令牌互不影响；" +
                        "不连这一项，其它功能照常使用。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                if (cookies != null) {
                    Text(
                        "已连接 · ${cookies!!.masked} · ${WebLoginApp.labelOf(cookies!!.app)}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "网页会话保存在本机，退出登录时会一并清除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == 0,
                            onClick = { if (!busy && !manualBusy) { mode = 0; error = null } },
                            label = { Text("扫码登录") },
                        )
                        FilterChip(
                            selected = mode == 1,
                            onClick = {
                                if (!busy && !manualBusy) {
                                    cancelPolling()
                                    mode = 1
                                    error = null
                                }
                            },
                            label = { Text("手动填写") },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (mode == 0) {
                        // 客户端类型：二维码本身不区分平台，扫码确认后由这里决定会话归属
                        Text(
                            "绑定到（会踢掉同平台的已有登录）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WebLoginApp.entries.forEach { app ->
                                FilterChip(
                                    selected = selectedApp == app,
                                    onClick = { if (!busy) selectedApp = app },
                                    enabled = !busy,
                                    label = { Text(app.label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        qr?.let {
                            Spacer(Modifier.height(8.dp))
                            Image(
                                bitmap = it.asImageBitmap(),
                                contentDescription = "网页登录二维码",
                                modifier = Modifier.size(220.dp).clip(RoundedCornerShape(8.dp)),
                            )
                        }
                        hint?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                        }
                    } else {
                        Text(
                            "从浏览器开发者工具或其它工具复制，至少包含 UID、CID、SEID（KID 可缺）。" +
                                "支持分号/换行分隔的整段 cookie，也支持 JSON。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = manualText,
                            onValueChange = {
                                manualText = it
                                error = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 5,
                            textStyle = MaterialTheme.typography.bodySmall,
                            placeholder = {
                                Text(
                                    "UID=...; CID=...; SEID=...; KID=...",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (cookies != null) {
                TextButton(onClick = {
                    cancelPolling()
                    scope.launch { container.session.clearWebSession() }
                }) {
                    Text("断开连接", color = MaterialTheme.colorScheme.error)
                }
            } else if (mode == 1) {
                TextButton(
                    onClick = { connectManual() },
                    enabled = !manualBusy && manualText.isNotBlank(),
                ) {
                    Text(if (manualBusy) "验证中…" else "连接")
                }
            } else if (busy) {
                TextButton(onClick = { cancelPolling() }) { Text("取消") }
            } else {
                TextButton(onClick = { start() }) { Text("生成二维码") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                cancelPolling()
                onDismiss()
            }) { Text("关闭") }
        },
    )
}
