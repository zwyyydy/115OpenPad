package com.open115.pad.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.open115.pad.util.APP_USER_AGENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 云解压支持的扩展名（网页端"解压到"支持 zip/rar/7z，其余常见的也一起列上，失败时服务端会回原因） */
private val ARCHIVE_EXTS = setOf(
    "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz", "xz", "txz", "iso",
)

fun isArchiveName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in ARCHIVE_EXTS

/**
 * 网页接口能力的业务层：云解压、导出目录树。
 *
 * 两者都是"提交任务 → 轮询 → 收尾"三步，且任务在 115 服务端跑，
 * 进程被杀不会中断云端任务，但本机轮询会断（重新发起一次即可，115 不允许并发）。
 */
class WebTools(
    private val context: Context,
    private val webApi: WebApi,
    private val urls: ImageUrlResolver,
    private val http: OkHttpClient,
    private val openApi: OpenApi,
) {

    class ToolException(message: String) : Exception(message)

    /**
     * 压缩包要密码、或者给的密码不对 —— 界面据此弹输入框（而不是当普通失败报错）。
     *
     * @param wrong true = 已经给过密码但没成（提示"密码可能不对"，让用户重输）
     */
    class ArchivePasswordNeeded(message: String, val wrong: Boolean) : Exception(message)

    data class Saved(val name: String, val location: String)

    /**
     * 压缩包内容清单：[files]（文件）/ [dirs]（目录）与"读失败时的原始原因"。
     *
     * 读不到内容**不等于**包是空的：加密包也是这样（115 要先用密码跑一次
     * `push_extract` 建索引才列得出内容），所以这里把失败原因原样带回去，
     * 由调用方决定是报错还是去问密码。
     */
    private class Listing(
        val files: List<String>,
        val dirs: List<String>,
        val error: String?,
    ) {
        val isEmpty: Boolean get() = files.isEmpty() && dirs.isEmpty()
    }

    /** 读压缩包根目录的内容清单。分页取全（上限 20 页，防超大包把内存吃光） */
    private suspend fun listEntries(pickCode: String): Listing {
        val files = mutableListOf<String>()
        val dirs = mutableListOf<String>()
        var nextMarker = ""
        var pages = 0
        do {
            val info = webApi.extractInfo(pickCode, nextMarker)
            if (!info.ok) return Listing(files, dirs, info.message ?: "读取压缩包内容失败")
            val data = info.data ?: return Listing(files, dirs, "压缩包内容为空")
            (data["list"] as? JsonArray)?.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val name = o["file_name"].webStr()?.takeIf { it.isNotBlank() } ?: return@forEach
                // file_category 非 0/空 = 文件，否则是目录（与 p115client 的判法一致）
                val isFile = (o["file_category"].webInt() ?: 0) != 0
                if (isFile) files += name else dirs += name
            }
            nextMarker = data["next_marker"].webStr().orEmpty()
            pages++
        } while (nextMarker.isNotBlank() && pages < 20)
        return Listing(files, dirs, null)
    }

    /**
     * 用密码跑一次 `push_extract` 让服务端建索引，然后等"内容列得出来"。
     *
     * 判据刻意不用进度字段：`push_extract` 的返回结构没有公开文档，猜字段会白白卡住；
     * 真正的完成信号就是 `extract_info` 能列出东西。进度只作展示（拿不到就报"准备中"）。
     *
     * @return 成功时给出清单；超时或一直列不出来返回 null
     */
    private suspend fun listWithPassword(
        pickCode: String,
        secret: String,
        onProgress: (Int, String) -> Unit,
    ): Listing? {
        onProgress(-1, "用密码读取压缩包…")
        val push = webApi.pushExtract(pickCode, secret)
        if (!push.ok) {
            throw ArchivePasswordNeeded(push.message ?: "服务端不接受这个密码", wrong = true)
        }
        val deadline = System.currentTimeMillis() + 3 * 60_000L
        var ticks = 0
        while (System.currentTimeMillis() < deadline) {
            delay(2_000)
            ticks++
            val percent = runCatching { webApi.pushExtractProgress(pickCode).int("percent") }
                .getOrNull()
            onProgress(
                percent ?: -1,
                if (percent != null) "服务端解压中 $percent%" else "服务端正在准备压缩包…",
            )
            // 每 10 秒试列一次（比每轮都试省得多：列一次就是一次真请求，115 会限速）
            if ((percent != null && percent >= 100) || ticks % 5 == 0) {
                val listed = listEntries(pickCode)
                if (!listed.isEmpty || listed.error == null) return listed
            }
        }
        return null
    }

    /**
     * 把一个压缩包解到 [toPid]（当前目录）。
     *
     * 未加密的包一步到位：列清单 → `add_extract_file` → 轮询进度。
     * **加密包**先读不到清单，这时才需要 [secret]：115 只认 `push_extract` 收密码，
     * 拿密码让服务端建好索引之后再照原路解压。
     *
     * @param secret 解压密码；空 = 先按未加密试（读不到内容会抛 [ArchivePasswordNeeded]）
     * @param onProgress percent（-1 = 还没拿到百分比）与一行状态文本
     * @return 解压的条目数
     * @throws ArchivePasswordNeeded 需要密码 / 密码不对 —— 界面应弹输入框并重试
     */
    suspend fun unzip(
        item: FileItem,
        toPid: String,
        secret: String = "",
        onProgress: (Int, String) -> Unit = { _, _ -> },
    ): Int {
        val pickCode = item.pc?.takeIf { it.isNotBlank() }
            ?: throw ToolException("「${item.fn}」没有 pick_code，无法云解压")
        if (!isArchiveName(item.fn)) throw ToolException("「${item.fn}」不是压缩包")

        onProgress(-1, "读取压缩包内容…")
        var listing = listEntries(pickCode)
        if (listing.isEmpty) {
            // 读不到内容：多半是加密包（也可能是服务端还没建索引）
            if (secret.isBlank()) {
                val why = listing.error ?: "压缩包内容是空的"
                throw ArchivePasswordNeeded("读不到压缩包内容（$why）", wrong = false)
            }
            listing = listWithPassword(pickCode, secret, onProgress)
                ?: throw ArchivePasswordNeeded("用密码仍然读不到内容", wrong = true)
            if (listing.isEmpty) {
                throw ArchivePasswordNeeded(
                    "用密码仍然读不到内容（${listing.error ?: "内容为空"}）",
                    wrong = true,
                )
            }
        }
        val files = listing.files
        val dirs = listing.dirs

        onProgress(-1, "提交解压任务…")
        val add = webApi.addExtractFile(pickCode, toPid, files.toList(), dirs.toList())
        if (!add.ok) throw ToolException(add.message ?: "提交解压任务失败")
        val extractId = add.str("extract_id")?.takeIf { it.isNotBlank() }
            ?: throw ToolException("提交解压任务失败：没有返回任务 id")

        val deadline = System.currentTimeMillis() + 30 * 60_000L
        var percent = 0
        while (System.currentTimeMillis() < deadline) {
            delay(1_200)
            val progress = webApi.extractProgress(extractId)
            if (!progress.ok) throw ToolException(progress.message ?: "查询解压进度失败")
            percent = progress.int("percent") ?: percent
            onProgress(percent, "解压中 $percent%")
            if (percent >= 100) return files.size + dirs.size
        }
        throw ToolException("解压超时（任务可能仍在服务端继续，稍后刷新目录看看）")
    }

    /**
     * 导出 [cid] 的目录树（**只要字节**：媒体库的「目录树扫描」用，不落下载目录）。
     *
     * 与 [exportTree] 同一条三步链路（`export_dir` 建任务 → 轮询拿 pick_code → 按直链下载）。
     * ★ 云端那份临时 txt **不再删**：115 同一账号同时只允许一个导出任务，而删掉输出文件
     *   会让任务在服务端卡在"处理中"出不来，后续导出全部被拒
     *   （实测：「你的账号有类似任务正在处理，请稍后再试！」连续拒绝）。
     *   旧 txt 由 [cleanupOldTreeExports] 在每次导出前清 24 小时前的。
     * 返回 = txt 字节 与 服务端起的文件名（调用方要自己存盘时用它当名字）。
     *
     * @param onProgress percent（-1 = 不确定）与一行状态文本
     */
    suspend fun exportTreeBytes(
        cid: String,
        onProgress: (Int, String) -> Unit = { _, _ -> },
    ): Pair<ByteArray, String> {
        cleanupOldTreeExports(cid)
        onProgress(-1, "提交导出任务…")
        val start = submitExport(cid, onProgress)
        val exportId = start.str("export_id")?.takeIf { it.isNotBlank() }
            ?: throw ToolException("提交导出任务失败：没有返回任务 id")

        var pickCode = ""
        var fileName = ""
        val deadline = System.currentTimeMillis() + 10 * 60_000L
        while (System.currentTimeMillis() < deadline) {
            delay(1_500)
            val st = webApi.exportDirStatus(exportId)
            if (!st.ok) throw ToolException(st.message ?: "查询导出进度失败")
            pickCode = st.str("pick_code").orEmpty()
            if (pickCode.isNotBlank()) {
                fileName = st.str("file_name").orEmpty()
                break
            }
            val percent = st.int("percent") ?: -1
            onProgress(percent, if (percent >= 0) "服务端生成中 $percent%" else "服务端生成中…")
        }
        if (pickCode.isBlank()) throw ToolException("导出超时，请稍后重试")

        onProgress(-1, "下载目录树文件…")
        val url = runCatching { urls.downloadUrl(pickCode) }.getOrElse {
            throw ToolException("解析目录树文件下载地址失败：${it.message}")
        }
        val bytes = withContext(Dispatchers.IO) {
            http.newCall(
                Request.Builder().url(url).header("User-Agent", APP_USER_AGENT).build(),
            ).execute().use { resp ->
                if (!resp.isSuccessful) throw ToolException("下载目录树失败：HTTP ${resp.code}")
                resp.body?.bytes() ?: ByteArray(0)
            }
        }
        if (bytes.isEmpty()) throw ToolException("下载到的目录树文件是空的")
        if (bytes.size > 32 * 1024 * 1024) throw ToolException("目录树文件超过 32MB，已放弃下载")

        // 诊断：树根深度实测不稳定（同一目录两次导出的树根能差两层），把最基本的样子留在日志里
        runCatching {
            val text = com.open115.pad.data.decodeTreeText(bytes)
            val lines = text?.lineSequence()?.filter { it.isNotBlank() }?.toList().orEmpty()
            com.open115.pad.util.AppLog.i(
                "TreeExport",
                "目录树下载完成：${bytes.size} 字节、${lines.size} 行、首行「${lines.firstOrNull()?.take(80)}」",
            )
        }

        // 云端那份临时 txt 不删（删了任务卡"处理中"，见 exportTreeBytes 的说明），由 cleanupOldTreeExports 兜底
        return bytes to fileName
    }

    /**
     * 提交导出任务，**账号同时只允许一个导出任务在处理**：
     * 上一单没收尾时 POST 会被拒（「你的账号有类似任务正在处理」——实测连续拒绝），
     * 等 20/40 秒再试至多三轮；仍被拒就抛错，调用方退回增量。
     */
    private suspend fun submitExport(cid: String, onProgress: (Int, String) -> Unit): WebApi.Reply {
        var lastMsg = ""
        for (attempt in 1..3) {
            if (attempt > 1) {
                val wait = (attempt - 1) * 20_000L
                onProgress(-1, "上一个导出任务还在收尾，${wait / 1000} 秒后重试…")
                delay(wait)
            }
            val start = webApi.exportDir(fileIds = cid, targetCid = cid, layerLimit = 0)
            if (start.ok) return start
            lastMsg = start.message ?: "提交导出任务失败"
            if (!("类似任务" in lastMsg || "正在处理" in lastMsg)) throw ToolException(lastMsg)
            com.open115.pad.util.AppLog.w("TreeExport", "提交导出被拒（第 $attempt 轮）：$lastMsg")
        }
        throw ToolException("上一个导出任务还没收尾（$lastMsg），稍后再试")
    }

    /**
     * 清掉 24 小时前的目录树 txt。每轮导出都会在库根落一个（不能删新的——
     * 删了任务卡"处理中"，见 [exportTreeBytes] 的说明），不清会越攒越多。
     * 失败静默：这只是清理，不该拦住导出本身。
     */
    private suspend fun cleanupOldTreeExports(cid: String) {
        runCatching {
            val cutoff = System.currentTimeMillis() / 1000 - 24 * 3_600
            val stale = listDirPaged(openApi, cid).items
                .filter { !it.isDir && it.fn.endsWith("_目录树.txt") && it.upt in 1 until cutoff }
                .mapNotNull { it.fid }
            if (stale.isNotEmpty()) {
                openApi.deleteFiles(stale.joinToString(","), parentId = cid)
                com.open115.pad.util.AppLog.i("TreeExport", "清掉 ${stale.size} 个 24 小时前的目录树 txt")
            }
        }
    }

    /**
     * 导出 [cid] 的目录树并存到本机下载目录（用户可见的导出功能）。
     * 核心链路在 [exportTreeBytes]。
     */
    suspend fun exportTree(
        cid: String,
        onProgress: (Int, String) -> Unit = { _, _ -> },
    ): Saved {
        val (bytes, serverName) = exportTreeBytes(cid, onProgress)
        val name = serverName.ifBlank {
            "115目录树_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".txt"
        }
        return saveToDownloads(name, bytes)
    }

    // ---------------- 落盘 ----------------

    /**
     * 写到系统「下载」目录（Android 10+ 走 MediaStore，文件管理器和下载 App 都能看到）；
     * Android 8/9 没有免权限的公共下载目录，退回应用专属外部目录。
     */
    private fun saveToDownloads(name: String, bytes: ByteArray): Saved {
        val safe = name.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "115目录树.txt" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/115OpenPad")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw ToolException("无法在下载目录创建文件")
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw ToolException("无法写入下载目录")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                if (e is CancellationException) throw e
                throw if (e is ToolException) e else ToolException("写入下载目录失败：${e.message}")
            }
            return Saved(safe, "下载/115OpenPad/$safe")
        }

        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw ToolException("外部存储不可用，无法保存目录树")
        val dir = File(base, "115OpenPad")
        if (!dir.isDirectory && !dir.mkdirs()) throw ToolException("无法创建下载目录")
        var target = File(dir, safe)
        var i = 1
        while (target.exists()) {
            val base = safe.substringBeforeLast('.', safe)
            val ext = safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            target = File(dir, "$base($i)$ext")
            i++
        }
        target.writeBytes(bytes)
        return Saved(target.name, target.absolutePath)
    }
}
