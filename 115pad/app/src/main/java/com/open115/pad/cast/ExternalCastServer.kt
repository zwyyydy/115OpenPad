package com.open115.pad.cast

import android.content.Context
import com.open115.pad.util.AppLog as Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * 本机投屏接口：浏览器里的油猴脚本/书签脚本把"网页视频地址"交给 115pad。
 *
 * 只绑 **127.0.0.1**（局域网里访问不到），HTTP/1.1、一动一关，够脚本用就行。
 *
 * 端点：
 * - `GET  /ping` → `{"ok":true,"app":"115pad"}`（脚本判断 App 在不在）
 * - `POST /cast`（`Content-Type: application/json`）→ [ExternalCastRequest]
 * - `GET  /cast?url=…&referer=…&title=…&relay=1`（书签脚本用；返回 JSON 或小 HTML 页）
 *
 * 为什么不用 intent 唤起 App：脚本投完屏可以继续浏览，不被切走；App 不在前台时本接口
 * 依然能干活（进程活着就行，投屏成功后 CastService 会挂通知）。
 *
 * 安全：只开回环；POST 必须是 JSON（网页表单那种简单请求会被拒，避免随便一个网页就能触发投屏），
 * 且不返回 CORS 头（网页读不到响应）。请求内容（可能带 Cookie）不进日志。
 */
internal object ExternalCastServer {
    const val PORT = 47891

    private const val TAG = "ExtCast"
    private const val MAX_BODY = 256 * 1024
    private const val MAX_HEAD = 16 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    @Volatile
    private var started = false

    fun start(context: Context, http: OkHttpClient) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            val server = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT))
                }
            }.onFailure {
                Log.w(TAG, "本机投屏接口起不来（端口 $PORT 被占用？）: ${it.message}")
            }.getOrNull() ?: return@launch
            Log.i(TAG, "本机投屏接口已就绪: http://127.0.0.1:$PORT")
            while (true) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                scope.launch {
                    runCatching { handle(app, http, socket) }
                        .onFailure { Log.d(TAG, "请求处理结束: ${it.message}") }
                    runCatching { socket.close() }
                }
            }
        }
    }

    // ---------------- HTTP ----------------

    private class HttpReq(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: String,
    )

    @Serializable
    private data class Reply(
        val ok: Boolean,
        val device: String? = null,
        val error: String? = null,
    )

    private suspend fun handle(context: Context, http: OkHttpClient, socket: Socket) {
        socket.soTimeout = 15_000
        val req = readRequest(BufferedInputStream(socket.getInputStream())) ?: run {
            respond(socket, 400, "application/json", """{"ok":false,"error":"bad request"}""")
            return
        }
        when {
            req.method == "GET" && req.path == "/ping" -> {
                respond(socket, 200, "application/json", """{"ok":true,"app":"115pad"}""")
            }

            req.method == "POST" && req.path == "/cast" -> {
                // 必须 JSON：网页表单的简单请求（text/plain/form）一律拒掉，减少"随便一个网页就能投屏"
                val type = req.headers["content-type"].orEmpty()
                if (!type.startsWith("application/json", ignoreCase = true)) {
                    respond(
                        socket, 415, "application/json",
                        """{"ok":false,"error":"Content-Type 必须是 application/json"}""",
                    )
                    return
                }
                val parsed = ExternalCast.parseJson(req.body)
                if (parsed == null || parsed.url.isBlank()) {
                    respond(socket, 400, "application/json", """{"ok":false,"error":"url 为空或格式不对"}""")
                    return
                }
                respondResult(socket, ExternalCast.cast(context, http, parsed), html = false)
            }

            req.method == "GET" && req.path == "/cast" -> {
                val parsed = ExternalCast.fromQuery(req.query)
                if (parsed == null || parsed.url.isBlank()) {
                    respond(socket, 400, "application/json", """{"ok":false,"error":"url 为空或格式不对"}""")
                    return
                }
                val html = req.headers["accept"].orEmpty().contains("text/html", ignoreCase = true)
                respondResult(socket, ExternalCast.cast(context, http, parsed), html = html)
            }

            else -> respond(socket, 404, "application/json", """{"ok":false,"error":"not found"}""")
        }
    }

    private fun respondResult(socket: Socket, result: ExternalCastResult, html: Boolean) {
        when (result) {
            is ExternalCastResult.Ok -> {
                Log.i(TAG, "网页投屏成功 → ${result.deviceName}")
                if (html) {
                    respond(
                        socket, 200, "text/html; charset=utf-8",
                        """<meta charset="utf-8"><body style="font-family:sans-serif;background:#111;color:#eee">""" +
                            "<h3>已投屏到 ${escapeHtml(result.deviceName)}</h3>" +
                            "<p>可以返回继续浏览；停止投屏在通知栏或 115pad 的投屏界面。</p></body>",
                    )
                } else {
                    respond(socket, 200, "application/json", json.encodeToString(Reply.serializer(), Reply(ok = true, device = result.deviceName)))
                }
            }

            is ExternalCastResult.Fail -> {
                Log.i(TAG, "网页投屏失败: ${result.message}")
                if (html) {
                    respond(
                        socket, 200, "text/html; charset=utf-8",
                        """<meta charset="utf-8"><body style="font-family:sans-serif;background:#111;color:#eee">""" +
                            "<h3>投屏失败</h3><p>${escapeHtml(result.message)}</p></body>",
                    )
                } else {
                    respond(socket, 200, "application/json", json.encodeToString(Reply.serializer(), Reply(ok = false, error = result.message)))
                }
            }
        }
    }

    private fun readRequest(input: InputStream): HttpReq? {
        val head = StringBuilder()
        var last4 = 0
        while (head.length < MAX_HEAD) {
            val b = input.read()
            if (b < 0) return null
            head.append(b.toChar())
            // "\\r\\n\\r\\n" 的滚动判据
            last4 = ((last4 shl 8) or (b and 0xFF)) and 0xFFFFFFFF.toInt()
            if (last4 == 0x0D0A0D0A) break
        }
        if (head.isEmpty() || head.length >= MAX_HEAD) return null
        val lines = head.toString().split("\r\n")
        val requestLine = lines.firstOrNull().orEmpty().split(' ')
        if (requestLine.size < 2) return null
        val method = requestLine[0].uppercase()
        val target = requestLine[1]

        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length > MAX_BODY) return null
        val body = if (length > 0) {
            val bytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(bytes, read, length - read)
                if (n < 0) break
                read += n
            }
            String(bytes, 0, read, Charsets.UTF_8)
        } else {
            ""
        }
        return HttpReq(
            method = method,
            path = target.substringBefore('?'),
            query = parseQuery(target.substringAfter('?', "")),
            headers = headers,
            body = body,
        )
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val out = HashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isBlank()) continue
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            runCatching {
                out[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            }
        }
        return out
    }

    private fun respond(socket: Socket, code: Int, contentType: String, body: String) {
        val reason = when (code) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            415 -> "Unsupported Media Type"
            else -> "OK"
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.ISO_8859_1))
            write(bytes)
            flush()
        }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
