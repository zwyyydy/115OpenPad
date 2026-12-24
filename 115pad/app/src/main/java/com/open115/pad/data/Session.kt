package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.open115.pad.util.AppLog as Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.sessionDataStore by preferencesDataStore(name = "session")

/**
 * 网页（cookie）会话：`webapi.115.com` 只认浏览器那套 cookie，Bearer 会被拒（990001）。
 *
 * 与开放平台令牌**相互独立**：开放平台令牌管列表/上传/直链等 `proapi` 接口，
 * 这四个 cookie 只管云解压、导出目录树这类网页接口。没有它时 App 照常可用，
 * 只是这两项功能不出现。
 */
data class WebCookies(
    val uid: String,
    val cid: String,
    val seid: String,
    val kid: String,
    /** 绑定的客户端类型（[WebLoginApp.id]）：网页端 / 安卓端 / 苹果端… */
    val app: String = WebLoginApp.WEB.id,
) {
    /** 请求头里用的 Cookie 串（KID 有时网页登录不会下发，空值不发） */
    fun header(): String = buildList {
        if (uid.isNotBlank()) add("UID=$uid")
        if (cid.isNotBlank()) add("CID=$cid")
        if (seid.isNotBlank()) add("SEID=$seid")
        if (kid.isNotBlank()) add("KID=$kid")
    }.joinToString("; ")

    /** 界面上只露头尾：完整 cookie 等于整个网页会话，别让它出现在截图/日志里 */
    val masked: String
        get() = if (uid.length <= 6) "UID ****" else "UID ${uid.take(3)}****${uid.takeLast(2)}"
}

/** 登录会话：token 的存取、内存缓存与自动刷新。 */
class Session(private val context: Context) {

    private val store = context.sessionDataStore
    private val refreshMutex = Mutex()

    /** 由 AppContainer 注入，避免循环依赖 */
    @Volatile
    var refresher: (suspend (String) -> ApiEnvelope<TokenData>?)? = null

    @Volatile
    var cachedAccessToken: String? = null
        private set

    @Volatile
    private var cachedExpiresAt: Long = 0L

    @Volatile
    private var cachedRefreshToken: String? = null

    /**
     * 网页会话的内存缓存。读它的是 OkHttp 的 cookie 拦截器（工作线程），
     * 所以用 @Volatile；写只有 saveWebSession / clearWebSession / logout 三处。
     */
    @Volatile
    private var cachedWebCookies: WebCookies? = null

    /**
     * 被强制登出的原因（终态授权码触发时设置），登录页据此展示提示。
     * 重新登录成功（saveTokens）后清空。
     */
    private val _logoutNotice = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val logoutNotice: kotlinx.coroutines.flow.StateFlow<String?> = _logoutNotice

    val clientIdFlow: Flow<String> = store.data.map { it[KEY_CLIENT_ID] ?: "" }

    /**
     * 登录态。
     *
     * **必须 distinctUntilChanged**：DataStore 的 `data` 是"这个偏好文件任何一处变了就发一次"，
     * 而 `map` 不会去重 —— token 刷新写一次 store，就会把 true 再发一遍。下游是
     * "登录后自动跑一轮增量扫描 + 捡回扫描队列"那种一次性动作（见 App115），
     * 多发一次就多扫一轮（间隔 0 = 不限的库每次都中招）。
     */
    val loggedInFlow: Flow<Boolean> =
        store.data.map { !it[KEY_ACCESS_TOKEN].isNullOrBlank() }.distinctUntilChanged()

    /**
     * 网页会话（cookie）状态。null = 没连。
     *
     * **独立于 [loggedInFlow]**：网页会话掉了不该把主登录也判死（主功能全都还能用），
     * 反之主令牌刷新也不该触发这里重新发一次（下游只拿它决定"增强功能入口显不显示"）。
     */
    val webSessionFlow: Flow<WebCookies?> =
        store.data.map { it.toWebCookies() }.distinctUntilChanged()

    /** 当前网页会话；没有返回 null。 */
    suspend fun currentWebCookies(): WebCookies? {
        cachedWebCookies?.let { return it }
        val cookies = store.data.first().toWebCookies() ?: return null
        cachedWebCookies = cookies
        return cookies
    }

    /** 覆盖式保存网页会话（重新扫码会换一套 CID/SEID，也可能换成另一个客户端类型）。 */
    suspend fun saveWebSession(
        uid: String,
        cid: String,
        seid: String,
        kid: String,
        app: String = WebLoginApp.WEB.id,
    ) {
        val cookies = WebCookies(uid.trim(), cid.trim(), seid.trim(), kid.trim(), app.trim())
        cachedWebCookies = cookies
        store.edit {
            it[KEY_WEB_UID] = cookies.uid
            it[KEY_WEB_CID] = cookies.cid
            it[KEY_WEB_SEID] = cookies.seid
            it[KEY_WEB_KID] = cookies.kid
            it[KEY_WEB_APP] = cookies.app
            it[KEY_WEB_SAVED_AT] = System.currentTimeMillis()
        }
    }

    /** 记住用户选的客户端类型：下次打开扫码框还停在这个选项上（即使这次没扫成功）。 */
    suspend fun saveWebApp(app: String) {
        store.edit { it[KEY_WEB_APP] = app.trim() }
    }

    /** 上次选的客户端类型；没存过就是网页端。 */
    suspend fun currentWebApp(): String =
        store.data.first()[KEY_WEB_APP]?.takeIf { it.isNotBlank() } ?: WebLoginApp.WEB.id

    /** 断开网页会话（只清 cookie，不影响开放平台令牌）。 */
    suspend fun clearWebSession() {
        cachedWebCookies = null
        store.edit {
            it.remove(KEY_WEB_UID)
            it.remove(KEY_WEB_CID)
            it.remove(KEY_WEB_SEID)
            it.remove(KEY_WEB_KID)
            it.remove(KEY_WEB_SAVED_AT)
            // 保留 KEY_WEB_APP：断开后再次扫码，用户上次选的平台还在
        }
    }

    suspend fun currentClientId(): String = clientIdFlow.first()

    suspend fun currentAccessToken(): String? {
        cachedAccessToken?.let { token ->
            if (System.currentTimeMillis() < cachedExpiresAt - EXPIRE_MARGIN_MS) return token
            return refreshBlocking()
        }
        val access = store.data.first()[KEY_ACCESS_TOKEN]
        if (access.isNullOrBlank()) return null
        cachedAccessToken = access
        cachedExpiresAt = store.data.first()[KEY_EXPIRES_AT] ?: 0L
        cachedRefreshToken = store.data.first()[KEY_REFRESH_TOKEN]
        if (System.currentTimeMillis() < cachedExpiresAt - EXPIRE_MARGIN_MS) return access
        return refreshBlocking()
    }

    /** 401 或即将过期时刷新；并发下只允许一次真实请求。 */
    suspend fun refreshBlocking(): String? = refreshMutex.withLock {
        cachedAccessToken?.let {
            if (System.currentTimeMillis() < cachedExpiresAt - 60_000) return it
        }
        val refreshToken = cachedRefreshToken ?: store.data.first()[KEY_REFRESH_TOKEN]
        if (refreshToken.isNullOrBlank()) return null
        val resp = try {
            refresher?.invoke(refreshToken)
        } catch (e: Exception) {
            // App115 的 refresher 内部自吞异常，这里几乎不会走到；兜住未来实现抛出的情况
            Log.w("Session", "token 刷新调用异常", e)
            null
        } ?: return null
        val token = resp.data
        if (!resp.ok) {
            // 文档 §05：refresh_token 类错误是终态或会演进成终态——
            // 继续用旧值重试会被服务端标记为永久失效（40140137）。
            // 这里清除会话踢回登录页，并停止后续所有重试。
            if (resp.code != null && isTerminalRefreshCode(resp.code!!)) {
                logout(
                    when (resp.code) {
                        40140137 -> "授权已永久失效，请重新扫码登录"
                        40140116 -> "授权已在别处解除，请重新扫码登录"
                        40140119 -> "授权已过期，请重新扫码登录"
                        else -> "授权校验失败，请重新扫码登录"
                    },
                )
            }
            return null
        }
        if (token?.access_token.isNullOrBlank()) return null
        saveTokens(
            access = token!!.access_token!!,
            refresh = token.refresh_token ?: refreshToken,
            expiresIn = token.expires_in,
        )
        return cachedAccessToken
    }

    suspend fun saveClientId(clientId: String) {
        store.edit { it[KEY_CLIENT_ID] = clientId.trim() }
    }

    suspend fun saveTokens(access: String, refresh: String, expiresIn: Long) {
        val expiresAt = System.currentTimeMillis() + expiresIn * 1000
        cachedAccessToken = access
        cachedExpiresAt = expiresAt
        cachedRefreshToken = refresh
        _logoutNotice.value = null // 重新登录成功，清掉上次的登出提示
        store.edit {
            it[KEY_ACCESS_TOKEN] = access
            it[KEY_REFRESH_TOKEN] = refresh
            it[KEY_EXPIRES_AT] = expiresAt
        }
    }

    suspend fun logout(reason: String? = null) {
        _logoutNotice.value = reason
        cachedAccessToken = null
        cachedExpiresAt = 0L
        cachedRefreshToken = null
        // 网页会话也一起清：它比 OAuth 令牌权限大得多（等于整个网页登录态），
        // 用户点了"退出登录"就不该还留着一份能直接操作网盘的 cookie
        cachedWebCookies = null
        store.edit {
            it.remove(KEY_ACCESS_TOKEN)
            it.remove(KEY_REFRESH_TOKEN)
            it.remove(KEY_EXPIRES_AT)
            it.remove(KEY_WEB_UID)
            it.remove(KEY_WEB_CID)
            it.remove(KEY_WEB_SEID)
            it.remove(KEY_WEB_KID)
            it.remove(KEY_WEB_SAVED_AT)
        }
    }

    private fun androidx.datastore.preferences.core.Preferences.toWebCookies(): WebCookies? {
        val uid = this[KEY_WEB_UID]
        val cid = this[KEY_WEB_CID]
        val seid = this[KEY_WEB_SEID]
        // KID 不是所有网页登录都会下发；三个必需的齐了就算连着，KID 有就带上
        if (uid.isNullOrBlank() || cid.isNullOrBlank() || seid.isNullOrBlank()) return null
        return WebCookies(
            uid = uid,
            cid = cid,
            seid = seid,
            kid = this[KEY_WEB_KID].orEmpty(),
            app = this[KEY_WEB_APP]?.takeIf { it.isNotBlank() } ?: WebLoginApp.WEB.id,
        )
    }

    private companion object {
        val KEY_CLIENT_ID = stringPreferencesKey("client_id")
        val KEY_ACCESS_TOKEN = stringPreferencesKey("access_token")
        val KEY_REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val KEY_EXPIRES_AT = longPreferencesKey("expires_at")

        // 网页会话（webapi.115.com）。保存时间只用于界面显示"连接于…"
        val KEY_WEB_UID = stringPreferencesKey("web_uid")
        val KEY_WEB_CID = stringPreferencesKey("web_cid")
        val KEY_WEB_SEID = stringPreferencesKey("web_seid")
        val KEY_WEB_KID = stringPreferencesKey("web_kid")
        val KEY_WEB_APP = stringPreferencesKey("web_app")
        val KEY_WEB_SAVED_AT = longPreferencesKey("web_saved_at")
        const val EXPIRE_MARGIN_MS = 5 * 60 * 1000L

        /**
         * 文档 §05：这些 refresh_token 错误是终态或会演进成终态——
         * 继续用旧值重试会被服务端标记为永久失效（40140137）。
         */
        val TERMINAL_REFRESH_CODES = setOf(40140116, 40140119, 40140120, 40140137)

        fun isTerminalRefreshCode(code: Int): Boolean = code in TERMINAL_REFRESH_CODES
    }
}

/**
 * 115 自家域（含 CDN 家族）：只有这些 host 才配带上 115 的 Bearer。
 *
 * 全局 OkHttpClient 被复用到第三方链路（Coil 加载 gfriends 头像、弹幕源、迅雷字幕搜索），
 * 早先"除 passportapi 外一律加头"会把 115 token 发给这些站 —— 凭证外泄。改成白名单：
 * 非 115 host 一律不加 Authorization。passportapi 是登录接口（那时还没有 token），一并排除。
 * 域名族与 [com.open115.pad.util.LinkParser] 的 TRUSTED_FILE_HOSTS 对齐。
 */
internal fun is115Host(host: String): Boolean {
    val h = host.lowercase()
    if (h.startsWith("passportapi")) return false
    return h == "115.com" || h.endsWith(".115.com") ||
        h.endsWith(".115cdn.com") || h.endsWith(".115cdn.net") || h.endsWith(".anxia.com")
}

class AuthInterceptor(private val session: Session) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val req = chain.request()
        // 只给 115 自家域带 Bearer；第三方（头像 CDN / 弹幕 / 字幕）一律不加
        val token = if (is115Host(req.url.host)) kotlinx.coroutines.runBlocking { session.currentAccessToken() } else null
        val newReq = if (token.isNullOrBlank()) req
        else req.newBuilder().header("Authorization", "Bearer $token").build()
        return chain.proceed(newReq)
    }
}

class WebCookieInterceptor(private val session: Session) : okhttp3.Interceptor {
    /**
     * 只给网页接口那个专用 client 挂（见 App115.webApiClient）——
     * 这里不做 host 判断，但**绝不能**把它加到全局 [AuthInterceptor] 那条链上：
     * 那会把整个网页会话发给 Coil 加载的第三方头像站。
     */
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val req = chain.request()
        // 调用方显式给的 Cookie 优先（手动填写时先拿一段临时 cookie 探活）
        if (!req.header("Cookie").isNullOrBlank()) return chain.proceed(req)
        val cookies = kotlinx.coroutines.runBlocking { session.currentWebCookies() }
            ?: return chain.proceed(req)
        return chain.proceed(
            req.newBuilder()
                .header("Cookie", cookies.header())
                .header("Referer", "https://115.com/")
                .build(),
        )
    }
}

class TokenAuthenticator(private val session: Session) : okhttp3.Authenticator {
    override fun authenticate(route: okhttp3.Route?, response: okhttp3.Response): okhttp3.Request? {
        // 只为 115 自家域做 401 刷新重试；第三方 401（密码错/限流）不该动我们的令牌
        if (!is115Host(response.request.url.host)) return null
        if (responseCount(response) >= 2) return null
        val token = kotlinx.coroutines.runBlocking { session.refreshBlocking() } ?: return null
        return response.request.newBuilder()
            .header("Authorization", "Bearer $token")
            .build()
    }

    private fun responseCount(response: okhttp3.Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}

/**
 * 115 的"token 失效"不走 HTTP 401，而是 HTTP 200 + body 里 code=40140125，
 * OkHttp Authenticator 感知不到。这里全局拦截：识别后自动刷新令牌并重放请求。
 * 必须注册在 AuthInterceptor 之前，重放时会再次经过它拿到新 token。
 *
 * 文档 §05 补充：
 * - 40140126 = access_token 与授权记录不匹配：禁止用原 token 重试，
 *   刷新后重放（重放会重新走 AuthInterceptor 拿到新 token）
 * - 40140116/19/20/37（refresh_token 终态/准终态）：不再刷新重试，
 *   直接清会话踢回登录页——继续重试只会被服务端标记为永久失效
 */
class Logical401Interceptor(private val session: Session) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val response = chain.proceed(request)
        // 40140xxx 是 115 的"HTTP 200 + body 带码"语义，只对 115 自家域解析；
        // 第三方正文碰巧含这串数字会把人误踢下线（配合 AuthInterceptor 的白名单，
        // 非 115 请求现在本来就不带 Authorization 了，这里是双保险）
        if (!is115Host(request.url.host)) return response
        if (request.header("Authorization").isNullOrBlank()) return response
        val peeked = runCatching { response.peekBody(65536).string() }.getOrNull() ?: return response

        // refresh_token 终态：清会话踢回登录页，原样返回（调用方会拿到失败并自行提示）
        if (TERMINAL_BODY_REGEX.containsMatchIn(peeked)) {
            kotlinx.coroutines.runBlocking {
                session.logout("授权已失效，请重新扫码登录")
            }
            return response
        }

        // access_token 类失效：刷新后重放一次
        if (!peeked.contains("40140125") && !peeked.contains("40140126")) return response
        val refreshed = kotlinx.coroutines.runBlocking { session.refreshBlocking() } ?: return response
        response.close()
        return chain.proceed(request)
    }

    private companion object {
        val TERMINAL_BODY_REGEX = Regex("40140116|40140119|40140120|40140137")
    }
}
