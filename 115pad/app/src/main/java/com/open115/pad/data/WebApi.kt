package com.open115.pad.data

import com.open115.pad.util.APP_USER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 115 **网页接口**（`webapi.115.com`）的最小封装。
 *
 * 与 [OpenApi] 的边界：
 *  - OpenApi 走 `proapi.115.com` + Bearer，覆盖列表/上传/直链/回收站等主要功能；
 *  - 这里走 `webapi.115.com` + 浏览器 cookie，只用来补开放平台没有的能力
 *    （云解压、导出目录树）。
 *
 * 网页接口的错误语义与开放平台不同：HTTP 200 里 `state:false` + `errno`，
 * 其中最要紧的是 `990001`（登录超时）—— 收到它就说明 cookie 会话已经作废，
 * 这里直接清掉本机保存的 cookie，调用方只需要提示"重新连接"。
 */
class WebApi(
    private val client: OkHttpClient,
    private val session: Session,
    private val json: Json,
) {

    data class Reply(
        val ok: Boolean,
        val code: Int = 0,
        val message: String? = null,
        val data: JsonObject? = null,
    ) {
        fun str(key: String): String? = data?.get(key).webStr()
        fun int(key: String): Int? = data?.get(key).webInt()
    }

    // ---------------- 云解压 ----------------

    /** 压缩包根目录的内容清单（用来决定 `extract_file[]` / `extract_dir[]` 怎么填）。 */
    suspend fun extractInfo(pickCode: String, nextMarker: String = ""): Reply = request(
        "GET", "/files/extract_info",
        listOf(
            "pick_code" to pickCode,
            "paths" to "文件",
            "page_count" to "999",
            "next_marker" to nextMarker,
            "file_name" to "",
        ),
    )

    /**
     * 把压缩包解到指定目录（`to_pid`）。
     *
     * 115 这个接口不认"空 = 全部"，必须把根目录下的条目逐条列进
     * `extract_file[]`（文件）与 `extract_dir[]`（目录，带不带斜杠都行）。
     * 返回里带 `extract_id`，进度要再轮询 [extractProgress]。
     */
    suspend fun addExtractFile(
        pickCode: String,
        toPid: String,
        files: List<String>,
        dirs: List<String>,
    ): Reply {
        val params = buildList {
            add("pick_code" to pickCode)
            add("paths" to "文件")
            add("to_pid" to toPid)
            files.forEach { add("extract_file[]" to it) }
            dirs.forEach { add("extract_dir[]" to it) }
        }
        return request("POST", "/files/add_extract_file", params)
    }

    /** 解压任务进度：`data.percent` 到 100 即完成。 */
    suspend fun extractProgress(extractId: String): Reply =
        request("GET", "/files/add_extract_file", listOf("extract_id" to extractId))

    /**
     * 推送解压任务（**加密压缩包必须先走这一步**）。
     *
     * 服务端按 pick_code 建内容索引，建完之后 [extractInfo] 才列得出内容。
     * `secret` 就是解压密码 —— **只有这个接口收密码**（[addExtractFile] 没这个参数），
     * 密码由服务端替这个压缩包记住，后面的列清单与解压都不用再传。
     */
    suspend fun pushExtract(pickCode: String, secret: String): Reply =
        request(
            "POST", "/files/push_extract",
            listOf("pick_code" to pickCode, "secret" to secret),
        )

    /**
     * 上面那个索引任务的进度。
     *
     * ⚠️ 它返回什么字段没有公开文档（p115client 也只列了请求参数），所以调用方**别把它当唯一判据**：
     * 拿不到百分比就退回"内容能不能列出来了"。
     */
    suspend fun pushExtractProgress(pickCode: String): Reply =
        request("GET", "/files/push_extract", listOf("pick_code" to pickCode))

    // ---------------- 导出目录树 ----------------

    /**
     * 创建"导出目录树"任务。
     *
     * @param fileIds 逗号分隔的目录 id
     * @param targetCid 导出的 txt 落在哪个目录（网页端是 `U_1_<cid>`，根目录是 `U_1_0`）
     * @param layerLimit 层级深度。★ 实测 1 = **只导一层**（txt 里只有请求目录自己，
     *   连子目录名都没有，48 字节那种）；**0 = 全递归**（网页端导出就是 0/不传）。
     *   早期注释"1 = 全递归"是从网页端导出的深树反推的，错了——目录树扫描因此空转过一轮。
     */
    suspend fun exportDir(fileIds: String, targetCid: String, layerLimit: Int = 0): Reply =
        request(
            "POST", "/files/export_dir",
            listOf(
                "file_ids" to fileIds,
                "target" to "U_1_$targetCid",
                "layer_limit" to layerLimit.toString(),
            ),
        )

    /** 查询导出任务：完成时 `data` 里带 `file_id` / `file_name` / `pick_code`。 */
    suspend fun exportDirStatus(exportId: String): Reply =
        request("GET", "/files/export_dir", listOf("export_id" to exportId))

    /** 轻量探活：能列出根目录就说明 cookie 还有效。 */
    suspend fun ping(): Reply =
        request("GET", "/files", listOf("cid" to "0", "limit" to "1", "show_dir" to "1"))

    /**
     * 用一段**指定** cookie 探活（手动填写用）。
     *
     * 先验证再落库：抄错/过期很常见，直接保存会让界面先闪一下"已连接"再掉线。
     * 这里不经过 [Session]，所以 990001 也不会误清已有的会话。
     */
    suspend fun pingWith(cookieHeader: String): Reply =
        request(
            "GET", "/files",
            listOf("cid" to "0", "limit" to "1", "show_dir" to "1"),
            cookieOverride = cookieHeader,
        )

    // ---------------- 底层 ----------------

    private suspend fun request(
        method: String,
        path: String,
        params: List<Pair<String, String>>,
        cookieOverride: String? = null,
    ): Reply {
        val base = "https://webapi.115.com$path".toHttpUrl()
        val url = if (method == "GET") {
            base.newBuilder().apply { params.forEach { addQueryParameter(it.first, it.second) } }.build()
        } else {
            base
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
        // 手动验证时显式覆盖 cookie（拦截器只补会话里的那份，这里优先）
        if (cookieOverride != null) builder.header("Cookie", cookieOverride)
        if (method == "POST") {
            val form = FormBody.Builder()
            params.forEach { form.add(it.first, it.second) }
            builder.post(form.build())
        }

        val text = try {
            withContext(Dispatchers.IO) {
                client.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return Reply(false, -1, "网络错误：${e.message}")
        }

        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return Reply(
                false,
                -1,
                "接口返回了无法识别的内容（可能需要重新连接网页会话）",
            )
        val state = root["state"].webBool() ?: (root["code"].webInt() == 0)
        val code = root["errno"].webInt() ?: root["errNo"].webInt() ?: root["code"].webInt() ?: 0
        val message = root["error"].webStr() ?: root["message"].webStr()
        if (!state) {
            // 990001 = 登录超时：cookie 已经不能用了，清掉本机这份，界面转成"未连接"。
            // 用临时 cookie 探活时不清：那份还没进 Session，验的是用户手上的串。
            if (code == 990001 && cookieOverride == null) session.clearWebSession()
            val fallback = if (code == 990001) {
                "网页会话已失效，请重新连接"
            } else {
                "请求失败（错误码 $code）"
            }
            return Reply(false, code, message ?: fallback)
        }
        return Reply(true, code, message, root["data"] as? JsonObject)
    }
}

internal fun JsonElement?.webStr(): String? = when (this) {
    is JsonPrimitive -> if (isString) content else content.takeIf { it != "null" }
    else -> null
}

internal fun JsonElement?.webInt(): Int? = when (this) {
    is JsonPrimitive -> content.toIntOrNull() ?: content.toDoubleOrNull()?.toInt()
    else -> null
}

internal fun JsonElement?.webBool(): Boolean? = when (this) {
    is JsonPrimitive -> if (isString) {
        content == "1" || content.equals("true", ignoreCase = true)
    } else {
        content == "1" || content == "true"
    }
    else -> null
}
