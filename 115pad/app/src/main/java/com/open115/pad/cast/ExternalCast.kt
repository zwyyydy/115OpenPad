package com.open115.pad.cast

import android.content.Context
import com.open115.pad.util.AppLog as Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 浏览器脚本（油猴/书签）发来的外部投屏请求。
 *
 * 字段都是浏览器侧现成的：`referer` 是页面地址、`cookie` 是 `document.cookie`
 * （httpOnly 的读不到，空就空着）、`ua` 是浏览器的 UA。
 */
@Serializable
internal data class ExternalCastRequest(
    val url: String,
    val title: String = "",
    val referer: String = "",
    val cookie: String = "",
    val ua: String = "",
    /** 脚本猜的类型（可选）：空则按 URL 扩展名猜 */
    val mime: String = "",
    /**
     * 走平板中转（默认 false = 直拉）。
     *
     * 直拉：电视端自己拉，平板不需要保活，但电视必须能访问这个站（没有代理）；
     * 中转：平板补 Referer/Cookie/UA 并走平板的 VPN/代理，电视只连平板 —— 代价是平板要保活。
     * HLS 同样支持中转（平板会改写播放列表）。
     */
    val relay: Boolean = false,
    /**
     * 指定投给哪台电视（名字或 IP 的子串，大小写不敏感；空 = 上次投过的那台）。
     * 家里有多台电视/手机也装了电视端时，用它锁定目标。
     */
    val device: String = "",
)

/** 外部投屏的结果（回给脚本显示） */
internal sealed interface ExternalCastResult {
    data class Ok(val deviceName: String) : ExternalCastResult
    data class Fail(val message: String) : ExternalCastResult
}

/** 网页投屏：把脚本抓到的地址交给上次投过的那台电视 */
internal object ExternalCast {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseJson(body: String): ExternalCastRequest? = runCatching {
        json.decodeFromString(ExternalCastRequest.serializer(), body)
    }.getOrNull()

    fun fromQuery(query: Map<String, String>): ExternalCastRequest? {
        val url = query["url"]?.takeIf { it.isNotBlank() } ?: return null
        return ExternalCastRequest(
            url = url,
            title = query["title"].orEmpty(),
            referer = query["referer"].orEmpty(),
            cookie = query["cookie"].orEmpty(),
            ua = query["ua"].orEmpty(),
            mime = query["mime"].orEmpty(),
            relay = query["relay"] == "1",
            device = query["device"].orEmpty(),
        )
    }

    suspend fun cast(
        context: Context,
        http: OkHttpClient,
        req: ExternalCastRequest,
    ): ExternalCastResult = withContext(Dispatchers.IO) {
        val url = req.url.trim()
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext ExternalCastResult.Fail("只支持 http/https 地址")
        }
        // 只拿路径猜类型/文件名（query 里常是签名，别参与扩展名判断）
        val pathOnly = url.substringBefore('?').substringBefore('#')
        val fileName = pathOnly.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "video"
        val mime = req.mime.takeIf { it.isNotBlank() } ?: castMimeOf(fileName)
        val hls = mime.contains("mpegurl", ignoreCase = true) ||
            pathOnly.substringAfterLast('.', "").equals("m3u8", ignoreCase = true)

        val want = req.device.trim()
        val device = if (want.isEmpty()) {
            pickDevice(context, http)
                ?: return@withContext ExternalCastResult.Fail(
                    "没找到电视：先在 115pad 里投一次屏（记住那台），或打开 115pad 手动投一次",
                )
        } else {
            findDevice(context, http, want)
                ?: return@withContext ExternalCastResult.Fail("没找到名为「$want」的电视（确认它开着、和本机在同一 Wi-Fi）")
        }

        val headers = buildMap {
            req.referer.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            req.cookie.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            req.ua.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        }
        // 全 AV1 的 HLS 电视解不了（只有声音没画面）：同址一般有 H.264 版本，先换过去
        val playUrl = if (hls) upgradeAv1ToH264(http, url, headers) else url
        Log.i(TAG, "网页投屏 ${hostOf(url)} → ${device.name}（${if (hls) "HLS" else "文件"}，relay=${req.relay}）")

        val err = CastSession.start(
            context = context,
            http = http,
            device = device,
            sourceUrl = playUrl,
            fileName = fileName,
            title = req.title.ifBlank { fileName },
            pickCode = "",
            startMs = 0,
            headers = headers,
            // HLS 也走中转：中转会把播放列表里的子资源地址全部改写成本机地址
            forceRelay = req.relay,
            hls = hls,
        )
        if (err != null) ExternalCastResult.Fail(err) else ExternalCastResult.Ok(device.name)
    }

    /**
     * 把全 AV1 的 HLS 地址换成同址的 H.264 版本（`…_TPL_.av1.mp4.m3u8` → `…_TPL_.h264.mp4.m3u8`）。
     *
     * 为什么：电视/投影的解码器基本只有 AVC/HEVC，没有 AV1 —— 投过去只有声音没有画面，
     * 中转也救不了（编码是内容本身的）。这类站同一条流通常也编码了 H.264，地址只差
     * `av1`/`h264` 这一段，分片地址在播放列表内部，换了主列表就全跟着变。
     *
     * 换出来的地址要能取到、且是播放列表、且里面不再有 av1 分片，才采用；否则保持原样。
     */
    private fun upgradeAv1ToH264(http: OkHttpClient, url: String, headers: Map<String, String>): String {
        val q = url.indexOf('?')
        val path = if (q >= 0) url.substring(0, q) else url
        val query = if (q >= 0) url.substring(q) else ""
        if (!path.endsWith(".m3u8", ignoreCase = true)) return url
        if (!path.contains("av1", ignoreCase = true)) return url
        val swapped = path.replace("av1", "h264", ignoreCase = true) + query
        if (swapped == url) return url
        val body = fetchSmall(http, swapped, headers) ?: return url
        if (!body.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")) return url
        // 换出来的列表里还带 av1 分片，说明这不是 H.264 版（或站里只有 AV1），别用
        if (body.contains(".av1.", ignoreCase = true)) return url
        Log.i(TAG, "AV1 源换成 H.264 版：${hostOf(swapped)}")
        return swapped
    }

    /** 取一小段文本（播放列表）；超时/太大/出错都返回 null */
    private fun fetchSmall(http: OkHttpClient, url: String, headers: Map<String, String>): String? {
        val builder = Request.Builder().url(url)
        for ((k, v) in headers) {
            if (v.isBlank()) continue
            runCatching { builder.header(k, v) }
        }
        val client = http.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
        return runCatching {
            client.newCall(builder.get().build()).execute().use { resp ->
                val body = resp.body
                if (!resp.isSuccessful || body == null) return@use null
                if (body.contentLength() > MAX_PLAYLIST_BYTES) return@use null
                body.string().takeIf { it.length <= MAX_PLAYLIST_BYTES }
            }
        }.getOrNull()
    }

    /**
     * 投给谁：优先上次投过的电视（零扫描）；没有就快速发现一台。
     *
     * 电视端（PadTv）优先于 DLNA：网页投屏要带 Referer/Cookie 这类头，电视端能直接吃；
     * DLNA 走中转也能吃（HLS 也支持）。家里只有一台电视时这个选择没问题；
     * 有多台时用"先在 115pad 投一次"来锁定目标。
     */
    private suspend fun pickDevice(context: Context, http: OkHttpClient): CastDevice? =
        CastHistory.last(context)
            ?: runCatching { discoverPadTvHosts(timeoutMs = 1_500) }
                .getOrDefault(emptyList()).firstOrNull()
            ?: runCatching { discoverCastDevices(context, http, timeoutMs = 2_500) }
                .getOrDefault(emptyList()).firstOrNull()

    /**
     * 按名字 / IP 找一台指定的电视（请求里带了 `device` 时用）。
     *
     * 先看历史那台（不用扫描），再扫 PadTv 与 DLNA；名字取**包含**匹配、大小写不敏感，
     * 这样脚本里填 "客厅电视" 或 "192.0.2.86" 都能命中。
     */
    private suspend fun findDevice(context: Context, http: OkHttpClient, query: String): CastDevice? {
        val q = query.lowercase()
        fun CastDevice.hit(): Boolean {
            if (name.lowercase().contains(q)) return true
            val host = runCatching { java.net.URI(avTransportUrl).host }.getOrNull() ?: return false
            return host.contains(q)
        }
        CastHistory.last(context)?.takeIf { it.hit() }?.let { return it }
        runCatching { discoverPadTvHosts(timeoutMs = 1_500) }.getOrDefault(emptyList())
            .firstOrNull { it.hit() }?.let { return it }
        return runCatching { discoverCastDevices(context, http, timeoutMs = 2_500) }
            .getOrDefault(emptyList()).firstOrNull { it.hit() }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull() ?: "?"

    private const val TAG = "ExtCast"

    /** 播放列表最大读这么多（主列表/媒体列表都是几 KB；超大的是异常响应） */
    private const val MAX_PLAYLIST_BYTES = 256 * 1024
}
