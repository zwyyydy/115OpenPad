package com.open115.pad.data

import com.open115.pad.util.APP_USER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * 网页扫码登录可绑定的客户端类型。
 *
 * 不同平台换回来的 cookie 是各自独立的会话：**登录一个会踢掉同平台原有的登录**。
 * 云解压/导出目录树走 `webapi.115.com`，默认选「网页端」最匹配；
 * `web` 偶尔会撞 115 的「IP 登录异常」风控，那种情况下可以换安卓/苹果端再试。
 *
 * id 取值与 115 网页端 `login/qrcode` 接口一致（用户提供的 Python 工具实测可用）。
 */
enum class WebLoginApp(val id: String, val label: String) {
    WEB("web", "网页端"),
    ANDROID("android", "安卓端"),
    IOS("ios", "苹果端"),
    LINUX("linux", "Linux"),
    MAC("mac", "macOS"),
    WINDOWS("windows", "Windows"),
    TV("tv", "电视端"),
    ALIPAY_MINI("alipaymini", "支付宝"),
    WECHAT_MINI("wechatmini", "微信"),
    QANDROID("qandroid", "管理端");

    companion object {
        /** 手动粘贴 cookie：不是真实客户端，只用于界面上的来源标注 */
        const val MANUAL = "manual"

        fun fromId(id: String?): WebLoginApp =
            entries.firstOrNull { it.id == id } ?: WEB

        fun labelOf(id: String?): String =
            if (id == MANUAL) "手动填写" else fromId(id).label
    }
}

/**
 * 115 **网页端**扫码登录，只为拿到 `webapi.115.com` 认的那四个 cookie
 * （UID / CID / SEID / KID）。
 *
 * 与 [AuthApi] 的开放平台扫码是两回事：
 *  - 开放平台二维码在 115 App 里是"授权某个应用"，换回来的是 access/refresh token；
 *  - 这里是"登录网页端"，扫码后返回的是浏览器会话 cookie。
 *
 * 三步（顺序与网页登录一致）：
 *  1. `GET  /api/1.0/web/1.0/token/` → uid/time/sign/qrcode（二维码本身始终按 web 平台生成）
 *  2. `GET  /get/status/` 轮询 → status 0 未扫 / 1 已扫 / 2 已确认 / -1 过期 / -2 取消
 *  3. `POST passportapi.115.com/app/1.0/{app}/1.0/login/qrcode/`（form `app` + `account`）
 *     → `data.cookie`；[app] 决定把这次扫码绑定到哪个客户端（见 [WebLoginApp]）
 *
 * 注意：`app=web` 是最容易被判"IP 登录异常"的设备类型（官方风控），
 * 真机上遇到时换网络/VPN、换客户端类型，或次日再试，与 App 侧代码无关。
 */
class WebLogin(
    private val client: OkHttpClient,
    private val json: Json,
) {

    data class Qr(
        val uid: String,
        val time: String,
        val sign: String,
        /** 二维码内容（通常是 `https://115.com/scan/dg-...`） */
        val qrcode: String,
    )

    class LoginException(message: String) : Exception(message)

    suspend fun token(): Qr {
        val root = get("https://qrcodeapi.115.com/api/1.0/web/1.0/token/")
        ensureOk(root)
        val data = root["data"] as? JsonObject ?: throw LoginException("没有拿到二维码")
        val uid = data["uid"].webStr().orEmpty()
        val qrcode = data["qrcode"].webStr().orEmpty()
        if (uid.isBlank() || qrcode.isBlank()) {
            throw LoginException(root["message"].webStr() ?: "没有拿到二维码")
        }
        return Qr(
            uid = uid,
            time = data["time"].webStr().orEmpty(),
            sign = data["sign"].webStr().orEmpty(),
            qrcode = qrcode,
        )
    }

    /** 返回原始 status（0/1/2），-1 过期、-2 取消由调用方决定怎么提示。 */
    suspend fun status(qr: Qr): Int {
        val url = "https://qrcodeapi.115.com/get/status/".toHttpUrl().newBuilder()
            .addQueryParameter("uid", qr.uid)
            .addQueryParameter("time", qr.time)
            .addQueryParameter("sign", qr.sign)
            .build()
        val root = execute(Request.Builder().url(url).get().build())
        ensureOk(root)
        return (root["data"] as? JsonObject)?.get("status").webInt() ?: 0
    }

    /**
     * 扫码确认后换取 cookies。
     *
     * @param app 绑定到哪个客户端（[WebLoginApp.id]）。二维码本身不区分平台，
     *   是这一步的 `app` 决定会话归属；换客户端的副作用是踢掉该平台原有的登录。
     */
    suspend fun result(uid: String, app: String = WebLoginApp.WEB.id): WebCookies {
        val (root, cookies) = executeWithCookies(
            Request.Builder()
                .url("https://passportapi.115.com/app/1.0/$app/1.0/login/qrcode/")
                .post(
                    FormBody.Builder()
                        .add("app", app)
                        .add("account", uid)
                        .build(),
                )
                .build(),
        )
        ensureOk(root)

        // 首选响应体里的 data.cookie（网页端/各 SDK 都是这个形态）
        val data = root["data"] as? JsonObject
        val merged = mutableMapOf<String, String>()
        when (val c = data?.get("cookie")) {
            is JsonObject -> c.forEach { (k, v) -> v.webStr()?.let { merged[k.uppercase()] = it } }
            is kotlinx.serialization.json.JsonPrimitive -> parseCookieString(c.content, merged)
            else -> Unit
        }
        // 有的版本把四个键直接摊在 data 里
        listOf("UID", "CID", "SEID", "KID").forEach { key ->
            data?.get(key).webStr()?.takeIf { it.isNotBlank() }?.let { merged.putIfAbsent(key, it) }
            data?.get(key.lowercase()).webStr()?.takeIf { it.isNotBlank() }?.let { merged.putIfAbsent(key, it) }
        }
        // 兜底：从 Set-Cookie 头里抠
        cookies.forEach { (k, v) -> merged.putIfAbsent(k.uppercase(), v) }

        val uidV = merged["UID"].orEmpty()
        val cidV = merged["CID"].orEmpty()
        val seidV = merged["SEID"].orEmpty()
        val kidV = merged["KID"].orEmpty()
        // KID 并非每次网页登录都下发（它只用于部分加密参数），有就带、没有不影响这三个接口
        if (uidV.isBlank() || cidV.isBlank() || seidV.isBlank()) {
            throw LoginException(root["message"].webStr() ?: "扫码成功，但没有拿到完整的网页会话 cookie")
        }
        return WebCookies(uid = uidV, cid = cidV, seid = seidV, kid = kidV, app = app)
    }

    // ---------------- 底层 ----------------

    private suspend fun get(url: String): JsonObject =
        execute(Request.Builder().url(url.toHttpUrl()).get().build())

    private suspend fun execute(request: Request): JsonObject = executeWithCookies(request).first

    private suspend fun executeWithCookies(request: Request): Pair<JsonObject, Map<String, String>> {
        val authed = request.newBuilder()
            .header("User-Agent", APP_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", "https://115.com/")
            .build()
        val (text, cookies) = try {
            withContext(Dispatchers.IO) {
                client.newCall(authed).execute().use { resp: Response ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body?.string().orEmpty() to resp.headers.values("Set-Cookie")
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LoginException("网络错误：${e.message}")
        }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw LoginException("接口返回了无法识别的内容")
        val jar = mutableMapOf<String, String>()
        cookies.forEach { parseCookieString(it, jar) }
        return root to jar
    }

    /**
     * 解析**手动粘贴**的 cookie（扫码之外的入口）。
     *
     * 常见来源的格式都认：
     *  - 浏览器 Cookie 头：`UID=...; CID=...; SEID=...; KID=...`
     *  - urlencode：`UID=...&CID=...`
     *  - 每行一个 `KEY=VALUE`（从开发者工具或其它工具抄下来）
     *  - JSON：`{"UID":...,"CID":...}`，也认外面再包一层 `{"cookie":{...}}`
     *
     * 至少要有 UID / CID / SEID（KID 可缺）；解析不出来返回 null。
     */
    fun parseCookieText(raw: String, app: String = WebLoginApp.MANUAL): WebCookies? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val merged = mutableMapOf<String, String>()
        if (text.startsWith("{")) {
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: return null
            fun read(o: JsonObject) {
                o.forEach { (k, v) ->
                    v.webStr()?.takeIf { it.isNotBlank() }
                        ?.let { merged[k.trim().uppercase()] = it.trim().trim('"') }
                }
            }
            read(root)
            // 有些工具导出的是 {"cookie":{"UID":...}}
            (root["cookie"] as? JsonObject)?.let(::read)
        } else {
            parseCookieString(text, merged)
        }
        val uid = merged["UID"].orEmpty()
        val cid = merged["CID"].orEmpty()
        val seid = merged["SEID"].orEmpty()
        if (uid.isBlank() || cid.isBlank() || seid.isBlank()) return null
        return WebCookies(
            uid = uid,
            cid = cid,
            seid = seid,
            kid = merged["KID"].orEmpty(),
            app = app,
        )
    }

    private fun ensureOk(root: JsonObject) {
        val state = root["state"].webBool() ?: (root["code"].webInt() == 0)
        if (!state) {
            val msg = root["message"].webStr() ?: root["error"].webStr()
            throw LoginException(msg ?: "网页登录失败（错误码 ${root["code"].webInt() ?: 0}）")
        }
    }

    /** 解析 `A=1; B=2`（Set-Cookie 头还带 Path/Expires，只取键值）、`A=1&B=2` 或每行一个 */
    private fun parseCookieString(raw: String, out: MutableMap<String, String>) {
        raw.split(';', '&', '\n', '\r').forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            val key = part.substring(0, idx).trim().uppercase()
            val value = part.substring(idx + 1).trim().trim('"')
            if (key in setOf("UID", "CID", "SEID", "KID") && value.isNotEmpty()) out[key] = value
        }
    }
}
