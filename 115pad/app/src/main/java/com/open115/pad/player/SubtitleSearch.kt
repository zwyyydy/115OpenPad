package com.open115.pad.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.open115.pad.appContainer
import com.open115.pad.data.OpenApi
import com.open115.pad.data.Uploader
import com.open115.pad.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import com.open115.pad.ui.components.FadeAlertDialog

data class XunleiSub(
    val name: String,
    val languages: List<String>,
    val durationMs: Long,
    val url: String,
    val ext: String,
)

private val xunleiJson = Json { ignoreUnknownKeys = true; isLenient = true }

private const val XUNLEI_UA =
    "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) thunder/11.1.12.1692 Chrome/83.0.4103.122 XWEB/2311"

fun searchXunleiSubtitles(client: OkHttpClient, keyword: String): List<XunleiSub> {
    val url = "http://api-shoulei-ssl.xunlei.com/oracle/subtitle?name=" +
        URLEncoder.encode(keyword, "UTF-8")
    val request = okhttp3.Request.Builder()
        .url(url)
        .header("User-Agent", XUNLEI_UA)
        .build()
    val body = client.newCall(request).execute().use { resp ->
        resp.body?.string() ?: error("迅雷接口无响应")
    }
    val root = xunleiJson.parseToJsonElement(body) as? JsonObject ?: error("迅雷接口响应异常")
    val code = (root["code"] as? JsonPrimitive)?.content
    if (code != "0") error("迅雷接口返回码 $code")
    val arr = root["data"] as? JsonArray ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        val langs = (o["languages"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }
            ?: emptyList()
        val url = s("url") ?: return@mapNotNull null
        XunleiSub(
            name = s("name") ?: "未命名",
            languages = langs,
            durationMs = s("duration")?.toLongOrNull() ?: 0L,
            url = url,
            ext = (s("ext") ?: "srt").removePrefix("."),
        )
    }
}

fun downloadSubtitleBytes(client: OkHttpClient, url: String): ByteArray =
    client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", XUNLEI_UA).build())
        .execute().use { resp ->
            if (!resp.isSuccessful) error("字幕下载失败 HTTP ${resp.code}")
            resp.body?.bytes() ?: error("字幕内容为空")
        }

fun mimeForSubtitleExt(ext: String): String = when (ext.lowercase()) {
    "srt" -> "application/x-subrip"
    "vtt" -> "text/vtt"
    "ssa", "ass" -> "text/x-ssa"
    else -> "application/x-subrip"
}

/** 本机字幕文件的体积上限：字幕都是文本，几十 MB 已经是异常值（挡在按整串文本处理之前） */
const val MAX_LOCAL_SUBTITLE_BYTES = 32L * 1024 * 1024

/**
 * 猜字幕格式后缀。SAF 选出来的文件常常没有可信后缀（DISPLAY_NAME 缺失、或 provider
 * 给个占位名），名认不出来时按内容嗅探——反正都是文本，扫一遍不贵。
 */
fun guessSubtitleExt(name: String, bytes: ByteArray): String {
    val byName = name.substringAfterLast('.', "").lowercase()
    if (byName in SUBTITLE_EXTS) return byName
    val head = headText(bytes)
    return when {
        head.contains("WEBVTT") -> "vtt"
        head.contains("[Script Info]") || head.contains("Dialogue:") -> "ass"
        else -> "srt"
    }
}

private val SUBTITLE_EXTS = setOf("srt", "vtt", "ass", "ssa")

/**
 * 内容里是否找得到时间轴标记（srt/vtt 的 `-->`、ass 的 Dialogue、MicroDVD 的 `{起}{止}`）。
 * 只扫开头：标记一定在最前面，误选进来的大文件不必整串解码。
 */
fun looksLikeSubtitle(bytes: ByteArray): Boolean {
    val text = headText(bytes)
    return text.contains("-->") ||
        text.contains("WEBVTT") ||
        text.contains("[Script Info]") ||
        text.contains("Dialogue:") ||
        Regex("\\{\\d+\\}\\{\\d+\\}").containsMatchIn(text)
}

/** 按 UTF-8 解出开头一小段（截断到多字节字符中间也只是末尾多一个替换符，不影响找标记） */
private fun headText(bytes: ByteArray, limit: Int = 64 * 1024): String =
    String(bytes, 0, minOf(bytes.size, limit), Charsets.UTF_8)

/**
 * 字幕编码归一：统一转成 UTF-8。
 * 播放器按 UTF-8 解外挂字幕，国产 srt 常见的 GBK/GB18030 不转会整屏乱码；
 * 带 UTF-16 BOM 的一并转码，这样「时间轴微调」那条按 UTF-8 读写字节的链路也不会读到乱码。
 * 纯 ASCII 与 UTF-8（含 BOM）原样返回。
 */
fun normalizeSubtitleEncoding(bytes: ByteArray): ByteArray {
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
        return String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF").toByteArray(Charsets.UTF_8)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
        return String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF").toByteArray(Charsets.UTF_8)
    }
    if (isStrictUtf8(bytes)) return bytes
    return String(bytes, Charset.forName("GB18030")).toByteArray(Charsets.UTF_8)
}

/** 严格按 UTF-8 试解一遍（不许替换字符），解不动说明不是 UTF-8 文本 */
private fun isStrictUtf8(bytes: ByteArray): Boolean = runCatching {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(java.nio.ByteBuffer.wrap(bytes))
    true
}.getOrDefault(false)

/** SAF 的 uri 经常拿不出文件名，查 DISPLAY_NAME（与上传链路同款做法） */
fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null }
}.getOrNull()

/** 把字幕时间轴整体平移 offsetMs（支持 srt/vtt 的 --> 行和 ass 的 Dialogue 行），负值提前 */
fun shiftSubtitleTimestamps(bytes: ByteArray, offsetMs: Long): ByteArray {
    val text = runCatching { String(bytes, Charsets.UTF_8) }
        .getOrElse { String(bytes, Charsets.ISO_8859_1) }
    // 小时可省：WebVTT 允许 mm:ss.mmm（短于一小时的字幕很常见），
    // 旧正则只认 hh:mm:ss.mmm，这类 vtt 会一行都平移不了 —— 表现为"微调没反应"。
    val tsRegex = Regex("(?:(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})([.,])(\\d{2,3}))")

    fun shiftMatch(m: MatchResult): String {
        val h = m.groupValues[1].takeIf { it.isNotBlank() }?.toLong() ?: 0L
        val mi = m.groupValues[2].toLong()
        val s = m.groupValues[3].toLong()
        val sep = m.groupValues[4][0]
        val fracStr = m.groupValues[5]
        val fracDigits = fracStr.length
        var total = h * 3600000 + mi * 60000 + s * 1000 +
            fracStr.padEnd(3, '0').take(3).toLong()
        total = (total + offsetMs).coerceAtLeast(0)
        val frac = if (fracDigits >= 3) (total % 1000).toString().padStart(3, '0')
        else (total % 1000 / 10).toString().padStart(2, '0')
        return "%02d:%02d:%02d%s%s".format(
            java.util.Locale.US,
            total / 3600000, total % 3600000 / 60000, total % 60000 / 1000, sep, frac,
        )
    }

    val out = text.lineSequence().joinToString("\n") { line ->
        when {
            // srt/vtt 时间轴行
            line.contains("-->") ->
                tsRegex.replace(line) { m -> shiftMatch(m) }
            // ass/ssa 对白行（两段时间轴逗号分隔）
            line.trimStart().startsWith("Dialogue:") ->
                tsRegex.replace(line) { m -> shiftMatch(m) }
            else -> line
        }
    }
    return out.toByteArray()
}

/** 语言标签用于云盘文件命名：优先取接口的 languages，拼接并清理非法字符 */
fun langTagFor(languages: List<String>): String {
    val tag = languages.filter { it.isNotBlank() }
        .joinToString("-") { it.trim() }
        .replace(Regex("[\\\\/:*?\"<>|\\s]"), "")
    return tag.ifBlank { "sub" }.take(40)
}

/**
 * 搜索结果里展示的字幕/影片时长差（字幕时长 − 影片时长），按秒取整。
 * 任一边时长未知（<= 0）返回 null；格式固定为 `+1s` / `-1s` / `+0`。
 */
internal fun subtitleDurationDiffLabel(subtitleDurationMs: Long, videoDurationMs: Long): String? {
    if (subtitleDurationMs <= 0L || videoDurationMs <= 0L) return null
    val delta = kotlin.math.round((subtitleDurationMs - videoDurationMs) / 1000.0).toLong()
    return when {
        delta > 0L -> "+${delta}s"
        delta < 0L -> "${delta}s"
        else -> "+0"
    }
}

/**
 * 在线字幕搜索对话框：迅雷接口搜索，用户自行选择。
 * 点击条目 = 加载进播放器；云朵按钮 = 上传到视频同级目录（命名 视频名.语言.后缀）。
 */
@Composable
internal fun SubtitleSearchDialog(
    client: OkHttpClient,
    api: OpenApi,
    initialKeyword: String,
    videoDurationMs: Long = 0L,
    uploadTargetCid: String?,
    uploadBaseName: String,
    onLoad: (SubtitleCfg, ByteArray, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var keyword by remember { mutableStateOf(initialKeyword) }
    var results by remember { mutableStateOf<List<XunleiSub>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busyIndex by remember { mutableStateOf(-1) }
    var status by remember { mutableStateOf<String?>(null) }

    fun doSearch() {
        scope.launch {
            searching = true
            error = null
            try {
                // 按与当前视频时长的接近程度排序：差别越小越靠前（未知时长排最后）
                results = withContext(Dispatchers.IO) {
                    searchXunleiSubtitles(client, keyword.trim())
                        .sortedWith(
                            compareBy(
                                { it.durationMs == 0L },
                                { kotlin.math.abs(it.durationMs - videoDurationMs) },
                            ),
                        )
                }
                if (results?.isEmpty() == true) error = "没有找到相关字幕"
            } catch (e: Exception) {
                error = "搜索失败：${e.message}"
            } finally {
                searching = false
            }
        }
    }

    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("在线字幕") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = { Text("视频名或关键词") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { if (!searching && keyword.isNotBlank()) doSearch() }) {
                        Text(if (searching) "搜索中" else "搜索")
                    }
                }
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                status?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Box(Modifier.height(360.dp).padding(top = 8.dp)) {
                    val list = results
                    when {
                        list == null -> Box(
                            Modifier.fillMaxWidth().height(360.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "输入关键词搜索迅雷字幕库\n点击条目直接加载，云朵按钮传到云盘",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        searching -> Box(
                            Modifier.fillMaxWidth().height(360.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(list) { sub ->
                                val idx = list.indexOf(sub)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = busyIndex < 0) {
                                            busyIndex = idx
                                            scope.launch {
                                                try {
                                                    val bytes = withContext(Dispatchers.IO) {
                                                        downloadSubtitleBytes(client, sub.url)
                                                    }
                                                    val tag = langTagFor(sub.languages)
                                                    onLoad(
                                                        SubtitleCfg(
                                                            url = "",
                                                            mime = mimeForSubtitleExt(sub.ext),
                                                            language = tag,
                                                            title = sub.name,
                                                        ),
                                                        bytes,
                                                        sub.ext,
                                                    )
                                                } catch (e: Exception) {
                                                    error = "加载失败：${e.message}"
                                                } finally {
                                                    busyIndex = -1
                                                }
                                            }
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            sub.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            buildString {
                                                append(sub.languages.joinToString("/").ifBlank { "未知语言" })
                                                if (sub.durationMs > 0) {
                                                    append(" · ")
                                                    append(Format.duration(sub.durationMs / 1000))
                                                    subtitleDurationDiffLabel(sub.durationMs, videoDurationMs)?.let {
                                                        append(" · ")
                                                        append(it)
                                                    }
                                                }
                                                append(" · .")
                                                append(sub.ext)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (uploadTargetCid != null && uploadBaseName.isNotBlank()) {
                                        IconButton(
                                            enabled = busyIndex < 0,
                                            onClick = {
                                                busyIndex = idx
                                                scope.launch {
                                                    try {
                                                        status = "正在下载字幕…"
                                                        val bytes = withContext(Dispatchers.IO) {
                                                            downloadSubtitleBytes(client, sub.url)
                                                        }
                                                        status = "正在上传到云盘…"
                                                        val fileName = "${uploadBaseName}.${langTagFor(sub.languages)}.${sub.ext}"
                                                        val res = withContext(Dispatchers.IO) {
                                                            Uploader.uploadSmallLogged(
                                                                log = context.appContainer.transferLog,
                                                                api = api,
                                                                fileName = fileName,
                                                                bytes = bytes,
                                                                targetCid = uploadTargetCid,
                                                                // 这条链路只有视频的 parentId、拿不到目录名，
                                                                // 就用视频名交代"传到哪儿"（与视频同目录）
                                                                targetName = "「$uploadBaseName」所在目录",
                                                            )
                                                        }
                                                        status = "已上传到云盘：${res.fileName}"
                                                    } catch (e: Exception) {
                                                        status = null
                                                        error = "上传失败：${e.message}"
                                                    } finally {
                                                        busyIndex = -1
                                                    }
                                                }
                                            },
                                        ) {
                                            if (busyIndex == idx) {
                                                CircularProgressIndicator(Modifier.height(18.dp))
                                            } else {
                                                Icon(
                                                    Icons.Outlined.CloudUpload,
                                                    contentDescription = "上传到云盘",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
