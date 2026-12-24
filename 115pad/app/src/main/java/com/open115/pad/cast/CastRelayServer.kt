package com.open115.pad.cast

import com.open115.pad.util.AppLog as Log
import com.open115.pad.util.APP_USER_AGENT
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

private const val TAG = "CastRelay"

/**
 * 本机投屏中转：把上游地址（115 直链 / 网页视频）以局域网 HTTP 地址转给电视。
 *
 * 为什么必须有这一层：115 的直链与申请时的 UA 绑定（见 `APP_USER_AGENT`），电视用自己的
 * UA 去拉会被 CDN 判 403；网页视频则还可能带 Referer/Cookie、要走平板的 VPN。中转在平板侧
 * 把这些补上，再以普通 HTTP 的形式喂给电视。
 *
 * **HLS 模式**（[start] 的 `hls = true`）：HLS 不是"一个文件"，是 m3u8 + 分片/密钥/init 段。
 * 只转 m3u8 的话里面的地址仍指向原站，电视照样拉不到。所以这一层会把播放列表里**所有 URI**
 * （变体 m3u8、分片、`#EXT-X-KEY`、`#EXT-X-MAP`、`#EXT-X-MEDIA`、LL-HLS 的 PART 等）重写成
 * 中转地址；电视来取每个子资源时，平板再带着同样的头/走同样的网络（VPN）回源。
 *
 * 协议侧的硬要求：
 * - **Range/206**：电视拖进度、以及很多盒子边下边播都靠它；不回 206 会被当成不能 seek。
 * - **Content-Length**：能拿到就报，拿不到就 `Connection: close` 让电视读到断开为止。
 * - **Accept-Encoding: identity**：开 gzip 会把字节范围语义打乱（OkHttp 还会自动解压，
 *   Content-Length 就对不上了）。
 * - 多个并发连接：电视经常同时开 2~4 条（探测 + 播放），每条都独立回源。
 *
 * 只把 token 路径暴露出去（`/<token>/…`），局域网里的其它设备扫不到有效地址。
 */
internal class CastRelayServer(private val http: OkHttpClient) {

    private data class Session(
        val sourceUrl: String,
        val mime: String,
        val token: String,
        /** 回源要补的请求头（网页投屏的 Referer/Cookie/浏览器 UA；115 投屏为空） */
        val headers: Map<String, String> = emptyMap(),
        /** 上游是 HLS 播放列表：根路径要返回"改写过的 m3u8" */
        val hls: Boolean = false,
        /**
         * 非空 = **本机文件**：不回源，直接从 [LocalSource] 读字节。
         * 电视拿不到平板上的文件，所以本地投屏也必须经过本机中转这一层。
         */
        val localSource: LocalSource? = null,
    )

    private data class RelayRequest(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
    )

    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "cast-relay").apply { isDaemon = true }
    }
    private val sockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap())

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var session: Session? = null

    /** 中转根地址（`http://局域网IP:端口`）：HLS 改写播放列表时拼子资源地址用 */
    @Volatile
    private var relayBase = ""

    /**
     * 每个上游 host 选定的回源通道（网页投屏才自动切换；115 投屏始终直连）。
     *
     * 为什么要按 host 记：播放列表和分片经常不在一个域名上（一个是接口站、一个是 CDN），
     * 直连能拿到列表、却拿不到分片时，只按"根地址"选一次通道会在每个分片上都 502。
     * 通道值带的是**调过超时**的 client（见 [tuned]），直连/代理各自一份。
     */
    private val channelByHost = ConcurrentHashMap<String, OkHttpClient>()
    private val channelLocks = ConcurrentHashMap<String, Any>()

    /** HLS 子资源：id ↔ 上游 URL（id 短、只在本会话有效，免得 URL 里的签名/中文进路径） */
    private val hlsUrlById = ConcurrentHashMap<String, String>()
    private val hlsIdByUrl = ConcurrentHashMap<String, String>()
    private var hlsSeq = 0

    /**
     * 启动中转并返回电视可访问的地址。
     *
     * @param hls 上游是 HLS 播放列表：根地址返回改写后的 m3u8（子资源再按需回源）
     * @param localSource **本机文件**：非空时 [sourceUrl] 不参与，所有请求由它直接读
     *   （支持 Range/206，电视能正常拖进度）
     * @throws IllegalStateException 本机没有局域网 IPv4（没连 Wi-Fi）
     */
    @Synchronized
    fun start(
        sourceUrl: String,
        fileName: String,
        mime: String,
        /** 回源要补的请求头（网页投屏：Referer/Cookie/浏览器 UA）；115 投屏不传 */
        headers: Map<String, String> = emptyMap(),
        hls: Boolean = false,
        localSource: LocalSource? = null,
    ): String {
        stop()
        val ip = lanIpv4() ?: error("本机没有局域网地址，请先连接 Wi-Fi")
        val token = ByteArray(8).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        val ss = ServerSocket(0, 16, InetAddress.getByName("0.0.0.0"))
        serverSocket = ss
        session = Session(sourceUrl, mime, token, headers, hls, localSource)
        relayBase = "http://$ip:${ss.localPort}"
        hlsUrlById.clear()
        hlsIdByUrl.clear()
        hlsSeq = 0
        running = true
        channelByHost.clear()
        executor.execute { acceptLoop(ss) }
        // 网页投屏（带 Referer/Cookie 之类的头）先确认能不能回源：
        // 直连不通就自动找本机代理；都不通则直接报错，别让电视吃一个 502。
        // 本地文件没有"回源"这回事，跳过这一步（探了必然失败）。
        if (headers.isNotEmpty() && localSource == null) {
            val probe = primeUpstream(session!!)
            if (probe is UpstreamProbe.Failed) {
                stop()
                error(probe.message)
            }
            if (probe is UpstreamProbe.Rejected) {
                stop()
                error(
                    "站点拒绝了平板的访问（HTTP ${probe.code}，${hostOf(sourceUrl)}）" +
                        "：Cookie/Referer 可能没取全，或这个地址只能在原浏览器里看",
                )
            }
        }
        // HLS 的根地址要像播放列表（电视/部分播放器按后缀判断；MIME 我们是显式给的，双保险）
        val name = if (hls && !fileName.endsWith(".m3u8", ignoreCase = true)) "playlist.m3u8" else fileName
        val url = "$relayBase/$token/${pathEncode(name)}"
        Log.i(TAG, if (hls) "中转（HLS）已启动: $url" else "中转已启动: $url")
        return url
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        session = null
        relayBase = ""
        channelByHost.clear()
        hlsUrlById.clear()
        hlsIdByUrl.clear()
        // 关掉在传的 socket：电视侧立即断流，也让回源请求跟着结束。
        // 不能先 toList() 再关：sockets 是 ConcurrentHashMap 的 keySet，边迭代边有
        // accept/收尾线程 remove 时，KeyIterator 的 hasNext/next 可能对不上而抛
        // NoSuchElementException（单测里偶发复现）。直接在集合自己的 forEach 里关，
        // 它是弱一致遍历，不会因为并发增删抛异常。
        sockets.forEach { s -> runCatching { s.close() } }
        sockets.clear()
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running) {
            val socket = try {
                ss.accept()
            } catch (e: IOException) {
                if (running) Log.w(TAG, "accept 失败: ${e.message}")
                break
            }
            sockets.add(socket)
            executor.execute {
                try {
                    handle(socket)
                } catch (e: IOException) {
                    // 电视主动断开是常态（拖进度会连开连断），不值得刷日志
                    Log.d(TAG, "连接结束: ${e.message}")
                } catch (e: Exception) {
                    Log.w(TAG, "处理请求失败: ${e.message}")
                } finally {
                    sockets.remove(socket)
                    runCatching { socket.close() }
                }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 15_000
        val input = BufferedInputStream(socket.getInputStream())
        val req = readRequest(input) ?: return
        val s = session ?: return
        val path = req.target.substringBefore('?').trim()
        val rest = path.trimStart('/')
        val token = rest.substringBefore('/')
        if (token != s.token) {
            writeHead(socket, "404 Not Found", listOf("Content-Length" to "0", "Connection" to "close"))
            return
        }
        val sub = rest.substringAfter('/', "")
        if (req.method.uppercase() == "OPTIONS") {
            // CORS 预检：浏览器侧的播放器拉 BYTERANGE 分片会带 Range 头，先发 OPTIONS 探一下。
            // 全放行 —— 能连到这个端口本身就说明在本机上（或局域网里）。
            writeHead(
                socket,
                "200 OK",
                listOf(
                    "Access-Control-Allow-Origin" to "*",
                    "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS",
                    "Access-Control-Allow-Headers" to (req.headers["access-control-request-headers"] ?: "*"),
                    "Access-Control-Max-Age" to "86400",
                    "Content-Length" to "0",
                    "Connection" to "close",
                ),
            )
            return
        }
        if (sub.startsWith("hls/")) {
            val upstream = hlsUrlById[sub.removePrefix("hls/")]
            if (upstream == null) {
                writeHead(socket, "404 Not Found", listOf("Content-Length" to "0", "Connection" to "close"))
                return
            }
            when (req.method.uppercase()) {
                "GET" -> serveHlsResource(socket, req, upstream, s)
                "HEAD" -> serveHlsResource(socket, req, upstream, s)
                else -> methodNotAllowed(socket)
            }
            return
        }
        // 根路径：本地文件直接读盘，HLS 返回改写后的播放列表，其余走回源透传
        when (req.method.uppercase()) {
            "GET", "HEAD" -> {
                if (s.localSource != null) {
                    serveLocal(socket, req, s)
                } else if (s.hls) {
                    serveHlsPlaylist(socket, s.sourceUrl, s, head = req.method.equals("HEAD", true))
                } else if (req.method.equals("HEAD", true)) {
                    serveHead(socket, s)
                } else {
                    serveGet(socket, req, s)
                }
            }
            else -> methodNotAllowed(socket)
        }
    }

    private fun methodNotAllowed(socket: Socket) {
        writeHead(
            socket,
            "405 Method Not Allowed",
            listOf("Allow" to "GET, HEAD", "Content-Length" to "0", "Connection" to "close"),
        )
    }

    // ---------------- 普通文件（单 URL 透传） ----------------

    private fun serveGet(socket: Socket, req: RelayRequest, s: Session) {
        val range = parseByteRange(req.headers["range"])
        val resp = try {
            fetchUpstream(s, s.sourceUrl) { upstreamRequest(s.sourceUrl, s.headers, range = range) }
        } catch (e: Exception) {
            Log.w(TAG, "回源失败（${e.javaClass.simpleName}: ${e.message}）")
            writeHead(socket, "502 Bad Gateway", listOf("Content-Length" to "0", "Connection" to "close"))
            return
        }
        resp.use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "回源失败 HTTP ${resp.code}（range=${req.headers["range"]}）")
                writeHead(
                    socket,
                    "502 Bad Gateway",
                    listOf("Content-Length" to "0", "Connection" to "close"),
                )
                return
            }
            val body = resp.body
            val length = body?.contentLength() ?: -1L
            val headers = ArrayList<Pair<String, String>>()
            // 网页投屏的地址常常没有扩展名：回源响应里的 Content-Type 比猜的准，优先用它
            headers.add("Content-Type" to upstreamContentType(resp.header("Content-Type"), s.mime))
            headers.add("Accept-Ranges" to "bytes")
            // 严格的 DLNA 渲染器（老索尼/部分盒子）会要求这个头才肯按流播，
            // 对普通 HTTP 客户端无副作用
            headers.add("transferMode.dlna.org" to "Streaming")
            val contentRange = resp.header("Content-Range")
            if (contentRange != null) headers.add("Content-Range" to contentRange)
            if (length >= 0) headers.add("Content-Length" to length.toString())
            headers.add("Connection" to "close")
            val status = if (resp.code == 206 && contentRange != null) "206 Partial Content" else "200 OK"
            writeHead(socket, status, headers)
            Log.d(
                TAG,
                "GET ${if (range != null) "range=${req.headers["range"]}" else "full"} " +
                    "→ $status len=$length",
            )
            val stream = body?.byteStream() ?: return
            streamToSocket(socket, stream)
        }
    }

    /** HEAD：电视在播放前常问一次总长度。用 0-0 的回源请求把 total 从 Content-Range 里取出来 */
    private fun serveHead(socket: Socket, s: Session) {
        val resp = runCatching {
            fetchUpstream(s, s.sourceUrl) { upstreamRequest(s.sourceUrl, s.headers, head = true) }
        }.getOrNull()
        if (resp == null) {
            writeHead(socket, "502 Bad Gateway", listOf("Content-Length" to "0", "Connection" to "close"))
            return
        }
        resp.use {
            val total = contentRangeTotal(it.header("Content-Range"))
                ?: it.body?.contentLength()?.takeIf { len -> len > 0 }
            val headers = ArrayList<Pair<String, String>>()
            headers.add("Content-Type" to upstreamContentType(it.header("Content-Type"), s.mime))
            headers.add("Accept-Ranges" to "bytes")
            headers.add("transferMode.dlna.org" to "Streaming")
            if (total != null) headers.add("Content-Length" to total.toString())
            headers.add("Connection" to "close")
            writeHead(socket, "200 OK", headers)
            Log.d(TAG, "HEAD → total=$total")
        }
    }

    // ---------------- 本机文件（content:// / file://） ----------------

    /**
     * 本地文件的 GET/HEAD。
     *
     * 与回源分支的差别只有"字节从哪来"：这里按 [ByteRange] 从 [LocalSource] 直接 seek 读，
     * 头部语义（Accept-Ranges / Content-Range / 206 / transferMode）与 [serveGet] 保持一致 ——
     * 电视那侧分不出差别，拖进度条照样能用。
     *
     * 长度拿不到（pipe 型 provider，`statSize == -1`）时降级成 `200 + Connection: close` 整传：
     * 能放，但不能拖。
     */
    private fun serveLocal(socket: Socket, req: RelayRequest, s: Session) {
        val src = s.localSource ?: return
        val head = req.method.equals("HEAD", true)
        val total = runCatching { src.length() }.getOrDefault(-1L)

        if (total <= 0L) {
            val stream = runCatching { src.openAt(0L) }.getOrNull()
            if (stream == null) {
                Log.w(TAG, "本地源打不开（长度未知）")
                writeHead(socket, "404 Not Found", listOf("Content-Length" to "0", "Connection" to "close"))
                return
            }
            writeHead(
                socket,
                "200 OK",
                listOf(
                    "Content-Type" to s.mime,
                    "Accept-Ranges" to "none",
                    "transferMode.dlna.org" to "Streaming",
                    "Connection" to "close",
                ),
            )
            if (head) {
                runCatching { stream.close() }
                return
            }
            stream.use { streamToSocket(socket, it) }
            return
        }

        val range = parseByteRange(req.headers["range"])
        val start: Long
        val end: Long
        if (range != null) {
            start = range.start.coerceIn(0L, total - 1)
            end = (range.end ?: (total - 1)).coerceIn(start, total - 1)
        } else {
            start = 0L
            end = total - 1
        }
        val length = end - start + 1
        val headers = ArrayList<Pair<String, String>>()
        headers.add("Content-Type" to s.mime)
        headers.add("Accept-Ranges" to "bytes")
        headers.add("transferMode.dlna.org" to "Streaming")
        headers.add("Content-Length" to length.toString())
        if (range != null) headers.add("Content-Range" to "bytes $start-$end/$total")
        headers.add("Connection" to "close")
        writeHead(socket, if (range != null) "206 Partial Content" else "200 OK", headers)
        Log.d(TAG, "本地 ${if (range != null) "range=$start-$end" else "full"} total=$total")
        if (head) return

        val stream = runCatching { src.openAt(start) }.getOrNull()
        if (stream == null) {
            Log.w(TAG, "本地源读取失败 @$start")
            return
        }
        stream.use { streamToSocketLimited(socket, it, length) }
    }

    /** 只搬 [limit] 字节（Range 分支要按 Content-Length 收尾，不能读到流结束） */
    private fun streamToSocketLimited(socket: Socket, stream: InputStream, limit: Long) {
        val out = socket.getOutputStream()
        val buf = ByteArray(64 * 1024)
        var remaining = limit
        while (running && remaining > 0L) {
            val want = minOf(buf.size.toLong(), remaining).toInt()
            val n = try {
                stream.read(buf, 0, want)
            } catch (e: IOException) {
                Log.d(TAG, "本地读取中断: ${e.message}")
                break
            }
            if (n < 0) break
            out.write(buf, 0, n)
            out.flush()
            remaining -= n
        }
        runCatching { socket.shutdownOutput() }
    }

    // ---------------- HLS ----------------

    /**
     * 取一个 HLS 子资源（分片/密钥/init 段），或者一个**嵌套**播放列表。
     *
     * 播放列表（URL 以 .m3u8 结尾、或回源类型是 mpegurl）要整段读下来改写后再发；
     * 其余字节流原样透传（Range 也透传）。
     */
    private fun serveHlsResource(socket: Socket, req: RelayRequest, upstream: String, s: Session) {
        if (isPlaylistUrl(upstream)) {
            serveHlsPlaylist(socket, upstream, s, head = req.method.equals("HEAD", true))
            return
        }
        val range = parseByteRange(req.headers["range"])
        val resp = try {
            fetchUpstream(s, upstream) {
                upstreamRequest(upstream, s.headers, range = range, head = req.method.equals("HEAD", true))
            }
        } catch (e: Exception) {
            Log.w(TAG, "HLS 子资源回源失败 ${hostOf(upstream)}（${e.javaClass.simpleName}: ${e.message}）")
            writeHead(socket, "502 Bad Gateway", listOf("Content-Length" to "0", "Connection" to "close"))
            return
        }
        resp.use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "HLS 子资源回源失败 HTTP ${resp.code} ${hostOf(upstream)}")
                writeHead(socket, "502 Bad Gateway", listOf("Content-Length" to "0", "Connection" to "close"))
                return
            }
            val ctype = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
            if (ctype.contains("mpegurl", ignoreCase = true)) {
                // 后缀不像播放列表、但类型是：整段读下来改写
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                // ★ 相对 URI 要按**重定向后的最终地址**解析：CDN 常把列表跳到别的目录，
                //   按原始地址拼出来的分片地址会 404（电视侧看到的就是 502）
                servePlaylistBytes(socket, bytes, resp.request.url.toString(), req.method.equals("HEAD", true))
                return
            }
            if (req.method.equals("HEAD", true)) {
                // 子资源的 HEAD：用 0-0 回源拿总长度（body 只有 1 字节，不能拿它当 Content-Length）
                val total = contentRangeTotal(resp.header("Content-Range"))
                    ?: resp.body?.contentLength()?.takeIf { len -> len > 1 }
                val h = ArrayList<Pair<String, String>>()
                h.add("Content-Type" to ctype.ifBlank { contentTypeForSegment(upstream) })
                h.add("Accept-Ranges" to "bytes")
                if (total != null) h.add("Content-Length" to total.toString())
                h.add("Connection" to "close")
                writeHead(socket, "200 OK", h)
                return
            }
            val body = resp.body
            val length = body?.contentLength() ?: -1L
            val headers = ArrayList<Pair<String, String>>()
            headers.add("Content-Type" to ctype.ifBlank { contentTypeForSegment(upstream) })
            headers.add("Accept-Ranges" to "bytes")
            headers.add("transferMode.dlna.org" to "Streaming")
            val contentRange = resp.header("Content-Range")
            if (contentRange != null) headers.add("Content-Range" to contentRange)
            if (length >= 0) headers.add("Content-Length" to length.toString())
            headers.add("Connection" to "close")
            val status = if (resp.code == 206 && contentRange != null) "206 Partial Content" else "200 OK"
            writeHead(socket, status, headers)
            val stream = body?.byteStream() ?: return
            streamToSocket(socket, stream)
        }
    }

    /** 拉取一个 m3u8、改写后发给电视（根路径与嵌套播放列表共用） */
    private fun serveHlsPlaylist(socket: Socket, url: String, s: Session, head: Boolean) {
        val resp = try {
            fetchUpstream(s, url) { upstreamRequest(url, s.headers) }
        } catch (e: Exception) {
            Log.w(TAG, "HLS 播放列表回源失败 ${hostOf(url)}（${e.javaClass.simpleName}: ${e.message}）")
            writeHead(socket, "502 Bad Gateway", listOf("Content-Length" to "0", "Connection" to "close"))
            return
        }
        if (!resp.isSuccessful) {
            Log.w(TAG, "HLS 播放列表回源失败 ${hostOf(url)}（HTTP ${resp.code}）")
            resp.close()
            writeHead(socket, "502 Bad Gateway", listOf("Content-Length" to "0", "Connection" to "close"))
            return
        }
        resp.use {
            val bytes = it.body?.bytes() ?: ByteArray(0)
            // ★ 相对 URI 按重定向后的最终地址解析（跳转过的站按原地址拼会 404 → 电视 502）
            servePlaylistBytes(socket, bytes, it.request.url.toString(), head)
        }
    }

    /**
     * 播放列表改写：把里面的**每一个 URI** 换成中转地址。
     *
     * 覆盖：普通 URI 行（变体/分片）、`#EXT-X-KEY` / `#EXT-X-MAP` / `#EXT-X-MEDIA` /
     * `#EXT-X-I-FRAME-STREAM-INF` / `#EXT-X-SESSION-KEY` / LL-HLS 的 `#EXT-X-PART` /
     * `#EXT-X-PRELOAD-HINT` / `#EXT-X-RENDITION-REPORT` 里的 `URI="..."`。
     * 其他标签原样保留（`#EXT-X-BYTERANGE` 留给电视自己发 Range，我们透传）。
     */
    private fun servePlaylistBytes(socket: Socket, bytes: ByteArray, url: String, head: Boolean) {
        val text = String(bytes, Charsets.UTF_8)
        val isPlaylist = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")
        val outBytes: ByteArray
        val ctype: String
        if (isPlaylist) {
            outBytes = rewritePlaylist(text, url).toByteArray(Charsets.UTF_8)
            ctype = "application/vnd.apple.mpegurl"
        } else {
            // 说好的播放列表却回了别的东西：原样给电视（比 502 好）
            outBytes = bytes
            ctype = "application/octet-stream"
        }
        val headers = ArrayList<Pair<String, String>>()
        headers.add("Content-Type" to ctype)
        headers.add("Content-Length" to outBytes.size.toString())
        headers.add("Cache-Control" to "no-store")
        headers.add("Connection" to "close")
        writeHead(socket, "200 OK", headers)
        Log.d(TAG, "HLS playlist ${hostOf(url)} → ${outBytes.size}B（${if (isPlaylist) "已改写" else "非播放列表"}）")
        if (head) return
        runCatching { socket.getOutputStream().write(outBytes) }
        runCatching { socket.getOutputStream().flush() }
    }

    private fun rewritePlaylist(text: String, playlistUrl: String): String {
        val out = StringBuilder(text.length + 256)
        val lines = text.split(Regex("\\r?\\n"))
        for (line in lines) {
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> out.append(line)
                trimmed.startsWith("#") -> out.append(rewriteTagUris(line, playlistUrl))
                else -> {
                    val abs = resolveUrl(playlistUrl, trimmed)
                    out.append(if (abs != null) relayUrlFor(abs) else line)
                }
            }
            out.append('\n')
        }
        return out.toString()
    }

    /** 标签里的 URI="..."（密钥 / init 段 / 备用音轨 / LL-HLS 的 PART 等） */
    private fun rewriteTagUris(line: String, playlistUrl: String): String {
        if (line.indexOf("URI=", ignoreCase = true) < 0) return line
        return URI_ATTR.replace(line) { m ->
            val raw = m.groupValues[1]
            val abs = resolveUrl(playlistUrl, raw)
            if (abs != null) "URI=\"${relayUrlFor(abs)}\"" else m.value
        }
    }

    private fun resolveUrl(base: String, ref: String): String? {
        if (ref.isBlank()) return null
        val lower = ref.lowercase()
        // data:/skd:/urn: 这些不是能转发的网络资源（DRM 的密钥句柄等），原样留着
        if (lower.startsWith("data:") || lower.startsWith("skd:") || lower.startsWith("urn:")) return null
        val b = base.toHttpUrlOrNull() ?: return null
        val resolved = b.resolve(ref) ?: return null
        return resolved.toString().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private sealed interface UpstreamProbe {
        object Ok : UpstreamProbe

        /** 站点拒绝了（4xx）：通道没问题，换代理也没用 */
        data class Rejected(val code: Int) : UpstreamProbe
        data class Failed(val message: String) : UpstreamProbe
    }

    /**
     * 起播前的回源探测（只对网页投屏）：
     * - 2xx：通道可用，按 host 记住，之后的分片也用它；
     * - 4xx：通道是通的，是站点不让看。HLS（以及 401/403/404/410）直接报错，
     *   免得电视端只看到一个 502；其余（例如某些服务端挑 Range）放行，让真请求碰运气；
     * - 连不上 / 5xx：换下一条通道。
     */
    private fun primeUpstream(s: Session): UpstreamProbe {
        val host = hostOf(s.sourceUrl)
        for ((label, client) in channelClients()) {
            val probe = client.newBuilder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .callTimeout(5, TimeUnit.SECONDS)
                .build()
            val resp = try {
                probe.newCall(
                    if (s.hls) {
                        upstreamRequest(s.sourceUrl, s.headers)
                    } else {
                        upstreamRequest(s.sourceUrl, s.headers, range = ByteRange(0, 0))
                    }
                ).execute()
            } catch (e: Exception) {
                Log.d(TAG, "回源探测：$label 不通（${e.javaClass.simpleName}: ${e.message}）")
                continue
            }
            resp.use {
                if (it.isSuccessful) {
                    channelByHost[host] = tuned(client)
                    Log.i(TAG, "回源通道（$host）：$label")
                    return UpstreamProbe.Ok
                }
                if (it.code !in 500..599) {
                    channelByHost[host] = tuned(client)
                    Log.w(TAG, "回源通道（$host）：$label 被拒 HTTP ${it.code}")
                    if (s.hls || it.code in FATAL_STATUS) return UpstreamProbe.Rejected(it.code)
                    return UpstreamProbe.Ok
                }
                Log.d(TAG, "回源探测：$label 返回 HTTP ${it.code}，换通道")
            }
        }
        Log.w(TAG, "回源探测：直连和本机代理都失败（$host）")
        return UpstreamProbe.Failed(
            "平板连不上这个视频源（$host）：VPN 分应用代理里把 115pad 加进去，或开 VPN 的本机 HTTP/SOCKS 端口",
        )
    }

    /**
     * 一次回源：同一 host 选过通道就直接用；新 host 先直连，连不上再试本机代理。
     *
     * 按 host 记的原因：播放列表和分片经常不在一个域名上，只按根地址选一次通道时，
     * "列表能拿、分片拿不到"会让每个分片都 502。
     *
     * 返回的响应可能是 4xx/5xx（说明通道是通的），由调用方按 502 处理并打日志。
     */
    private fun fetchUpstream(s: Session, url: String, build: () -> Request): Response {
        val host = hostOf(url)
        channelByHost[host]?.let { return it.newCall(build()).execute() }
        // 115 投屏（没有额外头）不切通道：直链与 UA 绑定，绕代理反而可能被 CDN 拒
        if (s.headers.isEmpty()) return http.newCall(build()).execute()
        val lock = channelLocks.computeIfAbsent(host) { Any() }
        synchronized(lock) {
            channelByHost[host]?.let { return it.newCall(build()).execute() }
            var lastError: Exception? = null
            var lastCode = 0
            for ((label, client) in channelClients()) {
                val tunedClient = tuned(client)
                val resp = try {
                    tunedClient.newCall(build()).execute()
                } catch (e: Exception) {
                    lastError = e
                    continue
                }
                lastCode = resp.code
                if (resp.isSuccessful || resp.code !in 500..599) {
                    channelByHost[host] = tunedClient
                    Log.i(
                        TAG,
                        "回源通道（$host）：$label${if (resp.isSuccessful) "" else "（HTTP ${resp.code}）"}",
                    )
                    return resp
                }
                resp.close() // 5xx：可能是按地区/线路封的，换通道再试
            }
            throw lastError ?: IOException("回源失败 HTTP $lastCode（$host）")
        }
    }

    /** 直连 + 本机常见代理端口（HTTP 优先：CONNECT 由代理端解析域名，SOCKS 兜底） */
    private fun channelClients(): List<Pair<String, OkHttpClient>> = buildList {
        add("直连" to http)
        for ((type, port) in PROXY_CANDIDATES) {
            add(
                "本机代理 127.0.0.1:$port" to http.newBuilder()
                    .proxy(Proxy(type, InetSocketAddress("127.0.0.1", port)))
                    .build()
            )
        }
    }

    /** 真正拉流用的超时：连接短一点（被墙的站别干等 15 秒），读保持 30 秒（分片大小不定） */
    private fun tuned(client: OkHttpClient): OkHttpClient =
        client.newBuilder().connectTimeout(3, TimeUnit.SECONDS).build()

    /** 上游 URL → 中转短 id（同一 URL 用同一个 id：直播列表刷新时电视端的缓存/去重才稳定） */
    private fun relayUrlFor(upstream: String): String {
        val token = session?.token ?: return upstream
        hlsIdByUrl[upstream]?.let { return "$relayBase/$token/hls/$it" }
        synchronized(hlsIdByUrl) {
            hlsIdByUrl[upstream]?.let { return "$relayBase/$token/hls/$it" }
            // 直播跑很久时条目会很多；给个宽松上限，超了从头清（极端情况的代价是少数在途分片 404）
            if (hlsIdByUrl.size > 50000) {
                hlsUrlById.clear()
                hlsIdByUrl.clear()
                hlsSeq = 0
            }
            val id = (++hlsSeq).toString(16)
            hlsIdByUrl[upstream] = id
            hlsUrlById[id] = upstream
            return "$relayBase/$token/hls/$id"
        }
    }

    private fun isPlaylistUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || path.contains(".m3u8")
    }

    private fun contentTypeForSegment(url: String): String {
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        return when (ext) {
            "ts" -> "video/mp2t"
            "m4s", "mp4", "m4v" -> "video/mp4"
            "aac" -> "audio/aac"
            "m4a" -> "audio/mp4"
            "vtt" -> "text/vtt"
            else -> "application/octet-stream"
        }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull() ?: "?"

    private fun streamToSocket(socket: Socket, stream: InputStream) {
        val out = socket.getOutputStream()
        val buf = ByteArray(64 * 1024)
        while (running) {
            val n = try {
                stream.read(buf)
            } catch (e: IOException) {
                Log.d(TAG, "回源中断: ${e.message}")
                break
            }
            if (n < 0) break
            out.write(buf, 0, n)
            out.flush()
        }
        runCatching { socket.shutdownOutput() }
    }

    // ---------------- 公共 ----------------

    /**
     * 回源请求：先铺调用方给的头（网页投屏的 Referer/Cookie/浏览器 UA），再强制回源的硬约束。
     *
     * - `Range` / `Accept-Encoding` / `Host` / `Connection` 不让调用方覆盖：它们由中转自己按
     *   电视这次的请求算，覆盖了会破坏 206 语义；
     * - 没给 UA 时退回 115 的 [APP_USER_AGENT]（115 投屏那条路的既有行为）；
     * - `Accept-Encoding: identity` 是硬要求（开 gzip 会让 Content-Length 对不上）。
     */
    private fun upstreamRequest(
        url: String,
        extra: Map<String, String>,
        range: ByteRange? = null,
        head: Boolean = false,
    ): Request {
        val builder = Request.Builder().url(url)
        for ((rawKey, value) in extra) {
            val key = rawKey.trim()
            if (key.isEmpty() || value.isBlank()) continue
            if (key.equals("Range", true) || key.equals("Accept-Encoding", true) ||
                key.equals("Host", true) || key.equals("Connection", true)
            ) {
                continue
            }
            runCatching { builder.header(key, value) }
        }
        if (extra.keys.none { it.equals("User-Agent", true) }) {
            builder.header("User-Agent", APP_USER_AGENT)
        }
        if (extra.keys.none { it.equals("Accept", true) }) {
            builder.header("Accept", "*/*")
        }
        if (extra.keys.none { it.equals("Accept-Language", true) }) {
            builder.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        }
        builder.header("Accept-Encoding", "identity")
        when {
            head -> builder.header("Range", "bytes=0-0")
            range != null -> builder.header("Range", "bytes=${range.start}-${range.end ?: ""}")
        }
        return builder.get().build()
    }

    /** 回源的内容类型可信就用它（只认音视频/播放列表），否则退回 [fallback] */
    private fun upstreamContentType(header: String?, fallback: String): String {
        val type = header?.substringBefore(';')?.trim().orEmpty()
        if (type.isEmpty()) return fallback
        val lower = type.lowercase()
        return if (lower.startsWith("video/") || lower.startsWith("audio/") || lower.contains("mpegurl")) {
            type
        } else {
            fallback
        }
    }

    private fun writeHead(socket: Socket, status: String, headers: List<Pair<String, String>>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
        // CORS 放行：浏览器侧的播放器（HLS/分片）会按跨域规则先探 OPTIONS。
        // 中转绑 0.0.0.0 是给电视在局域网里拉流用的，能连上端口本身就已经在局域网内。
        sb.append("Access-Control-Allow-Origin: *\r\n")
        for ((k, v) in headers) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        socket.getOutputStream().write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        socket.getOutputStream().flush()
    }

    private fun readRequest(input: InputStream): RelayRequest? {
        // 只读到空行为止；请求头限长，防止局域网里有人发超大报文。
        // 两种换行都认：标准客户端是 CRLF，个别盒子/机顶盒发纯 LF。
        val head = StringBuilder()
        while (head.length < 16 * 1024) {
            val b = input.read()
            if (b < 0) return null
            head.append(b.toChar())
            if (head.endsWith("\r\n\r\n") || head.endsWith("\n\n")) break
        }
        val lines = head.toString().split("\r\n", "\n").filter { it.isNotEmpty() }
        val first = lines.firstOrNull() ?: return null
        val parts = first.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        return RelayRequest(parts[0].uppercase(), parts[1], headers)
    }

    private companion object {
        /** `URI="..."`：只在一行里出现一次（HLS 标签的 URI 属性没有嵌套引号） */
        val URI_ATTR = Regex("URI=\"([^\"]*)\"", RegexOption.IGNORE_CASE)

        /**
         * 本机 VPN 客户端常见的代理端口（只连 127.0.0.1，不会跑到局域网里去）。
         * HTTP 优先：CONNECT 由代理端解析域名，被墙的站也能连；SOCKS 兜底（本地 DNS 可能失败）。
         */
        val PROXY_CANDIDATES = listOf(
            Proxy.Type.HTTP to 10809,   // v2rayN / v2rayNG 的 HTTP 端口
            Proxy.Type.HTTP to 7890,    // Clash
            Proxy.Type.SOCKS to 10808,  // v2rayNG 的 SOCKS 端口
        )

        /** 这几种状态码换通道也没用（站点鉴权/资源不存在），直接告诉用户 */
        val FATAL_STATUS = setOf(401, 403, 404, 410)
    }
}

/**
 * 本机的局域网 IPv4。
 *
 * 优先 wlan/eth：开着 VPN（tun0）时它也有地址，但电视到不了 tun；
 * 拿 tun 的地址当投屏 URL 是"搜得到电视、电视却拉不动"的典型成因。
 */
internal fun lanIpv4(): String? {
    val interfaces = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
    }.getOrDefault(emptyList())
    val candidates = ArrayList<Pair<String, String>>()
    for (ni in interfaces) {
        if (!runCatching { ni.isUp && !ni.isLoopback }.getOrDefault(false)) continue
        val name = ni.name.lowercase()
        for (addr in Collections.list(ni.inetAddresses)) {
            if (addr is Inet4Address && addr.isSiteLocalAddress) {
                addr.hostAddress?.let { candidates.add(name to it) }
            }
        }
    }
    fun preferred(name: String) =
        name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap") || name.startsWith("en")
    return (
        candidates.firstOrNull { preferred(it.first) }
            ?: candidates.firstOrNull { !it.first.startsWith("tun") && !it.first.startsWith("ppp") }
            ?: candidates.firstOrNull()
        )?.second
}
