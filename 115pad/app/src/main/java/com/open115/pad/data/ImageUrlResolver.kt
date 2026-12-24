package com.open115.pad.data

import com.open115.pad.util.AppLog as Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * 图片直链解析：三级降级链 + downurl 防频控缓存。
 *
 * ① 首选直读：列表自带的 uo（原图）有效就直接用，零额外请求
 * ② 兜底解析：uo 为空 → POST /open/ufile/downurl（表单 pick_code）
 *    注意返回是特殊的 map：data.<fid>.url.url 才是直链，
 *    且 url 字段有时是对象、有时直接就是字符串（两种都要兼容）
 * ③ 最后回退：解析失败退回 thumb —— 宁可糊，也不要白屏
 *
 * downurl 是最容易触发 115 频控的接口之一，所以：
 * - 解析结果放 LRU（上限 128 条），签名有效期内同一文件绝不重复调用
 * - 同一文件的并发解析合并成一次，后到者直接等先到者的结果
 */
class ImageUrlResolver(
    private val api: OpenApi,
    /** 大图分块解码需要先把原图字节拉到本地，统一走带鉴权链的客户端 */
    private val client: OkHttpClient,
    /**
     * 媒体库海报/背景图缓存的上限（字节）与总开关，由容器从设置里读。
     * 做成 lambda 而不是构造时取一次值：设置改完要**立刻生效**，不能等重启。
     */
    private val mediaCacheMaxBytes: () -> Long = { MEDIA_CACHE_MAX_BYTES },
    private val mediaCacheEnabled: () -> Boolean = { true },
    /**
     * 兜底海报手动裁剪的规格（可选）。传 null 时一律按默认"右半张 2:3"裁 ——
     * 单元测试/纯解析场景不需要 Context，也就不需要这个存储。
     */
    private val cropStore: PosterCropStore? = null,
) {

    private data class Entry(val at: Long, val url: String)

    /** 等待中的解析：owner=true 表示由自己发起请求，false 表示等别人的结果 */
    private class PendingSlot {
        var owner = false
        val deferred = CompletableDeferred<String?>()
    }

    private val lock = Mutex()

    /**
     * 落盘并发：同一张图的不同 URL 必须串行（见 fetchBytesToCache 的注释），
     * 但**不同图之间不该互相等** —— 早先是一把全局锁，快速滑动时第 20 张要等前 19 张下完，
     * 而 115 的接口还有 300ms 全局间隔，一屏图能排到十几秒。现在按 key 加锁 + 限量并发。
     */
    private val keyLocks = ConcurrentHashMap<String, Mutex>()
    private val fetchSemaphore = Semaphore(DOWNLOAD_CONCURRENCY)

    /**
     * media_img 目录名快照：`cachedAmong` 被首页按"每个库一次"调用时，不必每个库都列一遍目录。
     * 目录 mtime 变了（预取/下载新增或淘汰了海报）就重新列；只是命中后顶文件 mtime 不会改目录 mtime。
     */
    private data class MediaDirNames(val dir: File, val mtime: Long, val names: Set<String>)
    private val mediaDirNamesLock = Any()
    private var mediaDirNames: MediaDirNames? = null

    private fun mediaDirNamesOf(dir: File): Set<String> {
        val mtime = dir.lastModified()
        if (mtime != 0L) {
            synchronized(mediaDirNamesLock) {
                mediaDirNames?.let { snap ->
                    if (snap.dir == dir && snap.mtime == mtime) return snap.names
                }
            }
        }
        val names = runCatching { dir.list() }.getOrNull()?.toHashSet() ?: emptySet()
        synchronized(mediaDirNamesLock) {
            mediaDirNames = MediaDirNames(dir, mtime, names)
        }
        return names
    }

    /**
     * 淘汰节流：按目录（media_img / huge_img）记新增字节，攒够阈值才列目录算总账。
     * 同一时刻只允许一次目录淘汰，避免批量下载时多个协程各自把整个目录列一遍。
     */
    private val sweepLock = Any()
    private val sweepGates = ConcurrentHashMap<String, CacheSweepGate>()

    /**
     * pickCode → 已落盘的本地文件路径（**进程内同步缓存**）。
     *
     * 意义不在省一次 stat，而在**让 UI 在第一帧就拿到 model**：海报墙/作品页的卡片是
     * "滚动时组合、滚回来重新组合"的，以前每次重新组合都要挂起一个协程去查文件，
     * 于是哪怕图就在磁盘上、Coil 内存里也有位图，回来的那几帧仍然是空白 ——
     * 这是"已经加载过的图，回去还要再加载一遍"最直接的原因。
     */
    private val posterPaths = ConcurrentHashMap<String, String>()

    /** 等这张图"有结论"的界面：预取/别的卡片解析完时 complete，叫醒它们 */
    private val readySignals = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    /** mtime 顶格的节流表（pickCode → 上次碰的时间），见 [touchLater] */
    private val touchedAt = ConcurrentHashMap<String, Long>()
    private val touchScope = kotlinx.coroutines.CoroutineScope(
        Dispatchers.IO + kotlinx.coroutines.SupervisorJob(),
    )

    private val lru = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
            size > MAX_ENTRIES
    }
    private val inFlight = HashMap<String, PendingSlot>()

    /**
     * 解析可直接交给图片加载器的原图地址。
     * 永不抛异常：失败时退回缩略图（宁糊勿白屏）。
     */
    suspend fun resolveOrigin(item: ImageMediaItem): String? {
        // ① 列表自带的原图直链：零成本，优先
        item.originUrl?.takeIf { it.isNotBlank() }?.let { return it }

        val key = item.pickCode ?: return item.thumbnailUrl
        // ② downurl 解析（缓存 + 并发合并），失败 ③ 回退缩略图
        return resolveFromDownUrl(key) ?: item.thumbnailUrl
    }

    /**
     * 严格版解析（失败抛异常，带服务端 message）。
     * 给"下载到本机"这类需要明确报错的场景用。
     */
    suspend fun downloadUrl(pickCode: String): String {
        val url = parseDownUrl(pickCode)
        cache(pickCode, url)
        return url
    }

    /**
     * 批量解析直链（文档 §25：pick_code 支持逗号分隔多个）。
     * 用于画廊翻页时预取相邻图片：把多次 downurl 合成一次，降低频控压力。
     * 结果写入 LRU；失败的条目静默跳过（预取失败不影响展示路径，resolveOrigin 会兜底）。
     */
    suspend fun prefetch(pickCodes: List<String>) {
        val missing = lock.withLock {
            pickCodes.filter { it.isNotBlank() }.distinct().filter { code ->
                lru[code]?.let { now() - it.at < SIGN_TTL_MS } != true
            }
        }
        if (missing.isEmpty()) return
        runCatching {
            val root = api.downUrl(missing.joinToString(","))
            val data = root.envData() ?: return
            for ((_, entry) in data) {
                val o = entry as? JsonObject ?: continue
                val pc = (o["pick_code"] as? JsonPrimitive)?.content ?: continue
                val el = o["url"]
                val url = when (el) {
                    is JsonObject -> (el["url"] as? JsonPrimitive)?.content
                    is JsonPrimitive -> el.content
                    else -> null
                } ?: continue
                cache(pc, url)
            }
        }
    }

    private suspend fun resolveFromDownUrl(key: String): String? {
        val slot = lock.withLock {
            lru[key]?.let { e ->
                if (now() - e.at < SIGN_TTL_MS) return e.url
                lru.remove(key) // 签名过期：当成没有
            }
            inFlight.getOrPut(key) {
                PendingSlot().also { it.owner = true }
            }
        }
        // 不是发起者：等先到的那次解析结束，绝不再发一次请求
        if (!slot.owner) return slot.deferred.await()

        var url: String? = null
        try {
            url = try {
                parseDownUrl(key)
            } catch (e: CancellationException) {
                // 取消必须继续向上传：否则调用方以为"解析完了但没结果"，而且会掩盖取消语义
                throw e
            } catch (e: Throwable) {
                null
            }
            return url
        } finally {
            // 无论成功、失败还是被取消，都要把 inFlight 槽位摘掉并叫醒等待者：
            // 否则这个 key 之后所有解析都会挂在永远不完成的 deferred 上（海报永久空白）。
            // 清理本身不能被取消打断，且要放在 NonCancellable 里避开"锁争用 + 已取消"的抛出。
            withContext(NonCancellable) {
                lock.withLock {
                    url?.let { lru[key] = Entry(now(), it) }
                    inFlight.remove(key)
                }
                slot.deferred.complete(url)
            }
        }
    }

    private suspend fun parseDownUrl(pickCode: String): String {
        val root = api.downUrl(pickCode)
        val data = root.envData() ?: error(root.envMsg() ?: "获取下载地址失败")
        val entry = data.values.firstOrNull() as? JsonObject ?: error("下载地址响应格式异常")
        val el = entry["url"]
        return when (el) {
            is JsonObject -> (el["url"] as? JsonPrimitive)?.content
            is JsonPrimitive -> el.content
            else -> null
        } ?: error("未获取到下载地址")
    }

    private suspend fun cache(pickCode: String, url: String) {
        lock.withLock { lru[pickCode] = Entry(now(), url) }
    }

    /**
     * 把某个 URL 的内容下载到缓存目录（超大图分块解码需要本地文件）。
     * 走的是与 API 相同的 OkHttpClient，鉴权 / 401 重试链一致。
     *
     * [stableKey] 必须是**与 URL 签名无关**的稳定标识（用 pick_code / fid，别用 URL）：
     * 115 的原图直链带签名、每次列表响应都会变，早先用 `url.hashCode()` 命名文件，
     * 于是同一张图每重新解析一次就被当成新文件重下一遍——实测攒了 5 份字节数完全相同的
     * 文件、白占 103MB。换成稳定 key 后同一张图永远命中同一份缓存。
     */
    suspend fun fetchToCache(stableKey: String, url: String, cacheDir: File): File =
        fetchBytesToCache(stableKey, url, cacheDir, HUGE_DIR, HUGE_CACHE_MAX_BYTES)

    /**
     * 海报/背景图落盘（媒体库专用目录与容量）。
     * 与 fetchToCache 同一套"稳定 key + 先写临时再改名"的规则，只是目录分开：
     * 海报是常看常新的（海报墙每次进库都加载），和"超大图偶尔回看"分开计量互不挤占。
     */
    suspend fun fetchPosterToCache(stableKey: String, url: String, cacheDir: File): File =
        fetchBytesToCache(stableKey, url, cacheDir, MEDIA_DIR, mediaCacheMaxBytes())

    /**
     * 媒体库图片（海报/背景）的统一加载入口，返回可直接交给图片加载器的 model。
     *
     * ★★ **先查本地字节，命中就返回本地路径，连直链都不解析。**
     * 顺序反了会白打接口：早先是先 resolveOrigin 再 fetchPosterToCache，而直链 LRU
     * 只在内存、冷启动必 miss —— 于是字节明明已经躺在磁盘上，每次冷启动进海报墙
     * 还是要为**每一张**图打一次 downurl（滚一遍 200 部片 = 200 次，每次冷启动重来）。
     * downurl 是 115 最容易触发频控的接口，这是媒体库侧最大的一处浪费。
     *
     * 返回三态：
     *  - 命中 / 下载成功 → 本地文件路径（Coil 读本地文件，零网络）
     *  - 没缓存且落盘失败 → 直链（让 Coil 自己去取，宁慢勿白屏）
     *  - 连直链都拿不到 → null（调用方留占位底）
     *
     * 缓存关掉时**既不读本地也不落盘**，直接给直链，交给 Coil 自己的缓存去管。
     */
    suspend fun posterFor(pickCode: String?, cacheDir: File): Any? {
        if (pickCode.isNullOrBlank()) return null
        // ① 进程内已知路径：同步返回，连线程都不切（滚回来/从详情页退回的首帧就靠它）
        posterPathNow(pickCode, cacheDir)?.let { return it }
        val model = try {
            resolvePoster(pickCode, cacheDir)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 卡片滚出视口被取消了：**不要**叫醒等待者 —— 新一轮预取会接着做，
            // 提前放行只会让每张卡各打一次接口，把批量解析又拆散了
            throw e
        } catch (e: Throwable) {
            // 真失败也要放行：卡片该显示占位，而不是一直挂在 awaitReady 上
            markReady(pickCode)
            throw e
        }
        markReady(pickCode)
        return model
    }

    private suspend fun resolvePoster(pickCode: String, cacheDir: File): Any? {
        val enabled = mediaCacheEnabled()
        if (enabled) {
            cachedPoster(pickCode, cacheDir)?.let { file ->
                rememberPosterPath(pickCode, file.absolutePath)
                return file.absolutePath
            }
        }
        val direct = resolveFromDownUrl(pickCode) ?: return null
        if (!enabled) return direct
        val file = runCatching { fetchPosterToCache(pickCode, direct, cacheDir) }.getOrNull()
        return if (file != null) {
            rememberPosterPath(pickCode, file.absolutePath)
            file.absolutePath
        } else {
            direct
        }
    }

    /**
     * 这张海报**现在**能不能直接显示（同步、无挂起、一次 stat）。
     *
     * 给网格卡片首帧用：返回非 null 就立刻组 AsyncImage，不用先挂起查文件 ——
     * 这正是"已加载的图回去还要再加载一遍"的修法。
     *
     * ★ 进程内没解析过 ≠ 磁盘上没有：落盘文件名就是 pickCode 的哈希（[targetOf]，确定性），
     *   所以直接拼出来 stat 一次就知道。**冷启动后第一次滑动也就能把已有海报立刻铺出来**，
     *   不用等"预取/解析"跑一轮（那种做法会让甩动时整屏空白，比原来更糟）。
     *   文件被 LRU 淘汰/清缓存删掉时 stat 返回 0，顺手把死路径摘掉，下次走正常解析。
     */
    fun posterPathNow(pickCode: String?, cacheDir: File): String? {
        if (pickCode.isNullOrBlank()) return null
        posterPaths[pickCode]?.let { cached ->
            if (File(cached).length() > 0L) {
                touchLater(pickCode, cached)
                return cached
            }
            posterPaths.remove(pickCode, cached)
        }
        if (!mediaCacheEnabled()) return null
        val file = targetOf(File(cacheDir, MEDIA_DIR), pickCode)
        // length() 对不存在的文件也返回 0：一次系统调用就够，不必 exists() + length()
        if (file.length() <= 0L) return null
        posterPaths[pickCode] = file.absolutePath
        touchLater(pickCode, file.absolutePath)
        return file.absolutePath
    }

    /**
     * 把 mtime 顶到现在（LRU 的"最久未用"靠它判断），但**不在调用线程上做**：
     * 走内存缓存的命中路径以前是每次读都 setLastModified，现在命中频率高得多（每秒几十次），
     * 同步写元数据会变成翻页卡顿的来源。这里按文件 10 分钟最多碰一次。
     */
    private fun touchLater(pickCode: String, path: String) {
        val now = now()
        val last = touchedAt[pickCode] ?: 0L
        if (now - last < TOUCH_INTERVAL_MS) return
        touchedAt[pickCode] = now
        touchScope.launch { runCatching { File(path).setLastModified(now) } }
    }

    private fun rememberPosterPath(pickCode: String, path: String) {
        posterPaths[pickCode] = path
    }

    /** 海报落盘缓存开着吗（关掉时一切走 Coil 自己的缓存，预取也没有意义） */
    fun isPosterCacheEnabled(): Boolean = mediaCacheEnabled()

    /**
     * 等这张图解析出结论（成功落盘，或确定失败）。
     *
     * 给"由页面统一喂图"的网格用：卡片不再各自去打接口，而是等页面批量预取的结果 ——
     * 一张卡一次 downurl 的话，一屏 20 张就是 20 次请求（115 全局间隔 300ms，等于 6 秒排队）。
     */
    suspend fun awaitReady(pickCode: String?, cacheDir: File) {
        if (pickCode.isNullOrBlank() || posterPathNow(pickCode, cacheDir) != null) return
        readySignals.computeIfAbsent(pickCode) { CompletableDeferred() }.await()
    }

    private fun markReady(pickCode: String) {
        readySignals.remove(pickCode)?.complete(Unit)
    }

    /**
     * 预热一批海报（网格视口用）：**一次请求批量解析直链**，再限量并发落盘。
     *
     * 与逐张 [posterFor] 的差别都在"请求次数"上：
     *  - 直链解析走 [prefetch]，一次 downurl 带几十个 pick_code（文档 §25 支持逗号分隔）——
     *    整屏只占一个限速槽位，而不是几十个；
     *  - 落盘字节走的是 CDN（Coil 那个不限速的 client），并发 [DOWNLOAD_CONCURRENCY] 张；
     *  - 顺序按传入顺序（视口从上到下），最先看到的那几张最先落地。
     *
     * [shouldPause] 在每批开始前问一次：用户又开始快速滑动了就立刻收手，
     * 别让已经滑过去的那一屏继续占带宽（真正可见的那些等滑停再补）。
     */
    suspend fun warmPosters(
        pickCodes: List<String>,
        cacheDir: File,
        shouldPause: () -> Boolean = { false },
    ) {
        if (pickCodes.isEmpty() || !mediaCacheEnabled()) return
        val need = pickCodes.asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .filter { posterPathNow(it, cacheDir) == null }
            .take(WARM_MAX)
            .toList()
        if (need.isEmpty()) return
        for (chunk in need.chunked(DOWNURL_CHUNK)) {
            if (shouldPause()) return
            // 批量解析：失败/缺的条目由 posterFor 自己兜（宁可多一次请求，也别一直空着）
            prefetch(chunk)
            if (shouldPause()) return
            coroutineScope {
                for (code in chunk) {
                    launch {
                        // 已经开始甩动了：这一批里还没轮到的就别下了（也不叫醒等待者，
                        // 滑停后新一轮预取会重新排它）
                        if (shouldPause()) return@launch
                        try {
                            posterFor(code, cacheDir)
                        } catch (e: CancellationException) {
                            // 这一轮视口预取被新一轮取消：不要叫醒等待者，否则每张卡会各自去打接口，
                            // 把"由页面统一批量喂图"拆散（posterFor 的取消语义同此）
                            throw e
                        } catch (_: Throwable) {
                            // 真失败要叫醒：卡片该显示占位，不能一直挂在 awaitReady 上
                        }
                        markReady(code)
                    }
                }
            }
        }
    }

    /** 清掉进程内的路径缓存（清空海报缓存/换账号时调用，否则会拿着刚删掉的路径去显示） */
    fun invalidateResolvedPaths() {
        posterPaths.clear()
        readySignals.clear()
    }

    /**
     * 这张图是不是已经落在本地了。
     *
     * 给扫描期"预取海报"用：命中就不必去解析直链，也就**不必占一次限速等待** ——
     * 分集继承系列海报时，一季 36 集查的是同一张图，每集白等 500ms 就是 18 秒。
     * 顺带把 mtime 顶一下（同 [cachedPoster]）。
     */
    suspend fun hasCachedPoster(pickCode: String?, cacheDir: File): Boolean {
        if (pickCode.isNullOrBlank() || !mediaCacheEnabled()) return false
        return cachedPoster(pickCode, cacheDir) != null
    }

    /**
     * 只查本地缓存的海报（**绝不解析直链、绝不下载**），命中给文件路径、没命中给 null。
     *
     * 给"零请求"的界面用 —— 媒体库列表页的拼贴卡：它一页要同时铺几个库的几十张图，
     * 每张都走 [posterFor] 的话，未命中的那些就是一次直链解析（115 API）+ 一次下载；
     * 列表页不该背这个开销。所以这里宁缺毋滥：没缓存的槽位显示占位块，
     * 海报会在扫描预取 / 海报墙浏览时自然落盘，下次进来就有了。
     */
    suspend fun cachedPosterIfPresent(pickCode: String?, cacheDir: File): Any? {
        if (pickCode.isNullOrBlank() || !mediaCacheEnabled()) return null
        return cachedPoster(pickCode, cacheDir)?.absolutePath
    }

    /**
     * 从一批 pick_code 里挑出**已经在本地**的那些（保序，最多 [limit] 个），返回能直接交给
     * 图片加载器的本地路径。
     *
     * 与逐个调 [cachedPosterIfPresent] 的差别只在"怎么判断在不在本地"：那边每个 pick_code
     * 一次 stat，这边是把缓存目录**列一遍**、再拿每个 pick_code 的哈希去比对文件名。
     * 给"库列表页铺背景图 / 铺封面条"用 —— 它的候选是一个库的几千条 fanart，
     * 逐个 stat 是几千次系统调用；而且探测顺序一旦不巧（缓存里的那几张排在后面）就等于白探，
     * 随手取前 N 个更是必然漏。这里对全量候选都只是一次集合查找。
     *
     * `img_<hashCode>.bin` 是缓存文件命名规则的**唯一来源**（[targetOf]），所以比对就是查这个文件名。
     *
     * ★ 只读本地，**绝不解析直链、绝不下载**（同 [cachedPosterIfPresent]）；命中会把 mtime
     *   顶一下，免得常看的那几张被 LRU 当成最旧的先淘汰。
     */
    suspend fun cachedAmong(pickCodes: List<String>, cacheDir: File, limit: Int = 1): List<String> {
        if (pickCodes.isEmpty() || limit <= 0 || !mediaCacheEnabled()) return emptyList()
        val dir = File(cacheDir, MEDIA_DIR)
        return withContext(Dispatchers.IO) {
            // 同一代预取里所有库共用这份目录快照：只 stat 一次目录，不再每个库 list 一遍
            val names = mediaDirNamesOf(dir)
            if (names.isEmpty()) return@withContext emptyList()
            val hits = ArrayList<String>(limit)
            // 去重：同一个 pick_code 重复出现时不能把同一张海报铺两次
            val seen = HashSet<String>()
            for (code in pickCodes) {
                if (code.isBlank() || !seen.add(code)) continue
                val file = targetOf(dir, code)
                if (file.name !in names) continue
                // 空文件当作没缓存（落盘中途被杀会留下 0 字节的临时文件）
                if (file.length() <= 0L) continue
                file.setLastModified(System.currentTimeMillis())
                hits.add(file.absolutePath)
                if (hits.size >= limit) break
            }
            hits
        }
    }

    // ---------------- 没海报的片：拿背景图裁一张出来 ----------------
    //
    // 背景图（fanart）是 16:9 横图、海报是竖图。取背景图的**右半部分**就得到一张 0.89
    // 的竖图（详情页的排版本来就把左边压暗给文字让位，主体基本都在右半边），
    // 直接当海报用比"空白底 + 一个图标"强得多。
    //
    // 时机是刻意的：**裁切只在详情页里做**（那时背景图的字节已经在手上/正在取），
    // 扫描期一张图都不下、也不额外打接口；海报墙只查"裁好的文件在不在"（纯文件判断，
    // 零请求），所以墙上的兜底海报会在你**看过那部片的详情页之后**才出现。

    /**
     * 兜底海报（由背景图裁出来的那种）的**版本号**：每裁出一张就 +1。
     *
     * 为什么要它：海报墙的卡片是"先渲染、后打开详情页"的 —— 卡片那次判断
     * （[croppedPosterIfCached] 返回 null = 还没裁过）会被记住，从详情页返回时
     * 组合**不会重跑**（key 没变），于是墙上的卡片永远停在占位图标。
     * UI 把这个版本号收进 produceState 的 key，裁好一张就自动重查一遍。
     *
     * 代价是每次裁图会让墙上的卡片重跑一次取图逻辑，但那时都是本地文件判断（零请求）。
     */
    private val _derivedPosterVersion = MutableStateFlow(0)
    val derivedPosterVersion: StateFlow<Int> = _derivedPosterVersion

    /**
     * 已经裁好的兜底海报（**只查本地，绝不下载**）。给海报墙用：没有就返回 null，
     * 卡片照旧显示占位图标。
     */
    suspend fun croppedPosterIfCached(backgroundPickCode: String?, cacheDir: File): Any? {
        if (backgroundPickCode.isNullOrBlank() || !mediaCacheEnabled()) return null
        val rev = cropStore?.get(backgroundPickCode)?.rev ?: 0
        return cachedDerivedFile(File(cacheDir, MEDIA_DIR), backgroundPickCode, rev)
    }

    private suspend fun cachedDerivedFile(dir: File, code: String, rev: Int): Any? {
        val file = derivedPosterFile(dir, code, rev)
        return withContext(Dispatchers.IO) {
            if (!file.exists() || file.length() <= 0L) return@withContext null
            // 同 cachedPoster：命中要顶 mtime，否则常看的兜底海报会被当成最旧的先淘汰
            file.setLastModified(System.currentTimeMillis())
            file.absolutePath
        }
    }

    /** 兜底海报当前的裁剪规格（null = 默认右半张 2:3） */
    suspend fun posterCrop(backgroundPickCode: String?): PosterCropRect? =
        backgroundPickCode?.takeIf { it.isNotBlank() }?.let { cropStore?.get(it)?.rect }

    /**
     * 确保有兜底海报：背景图字节不在本地就先按正常链路取回来（[posterFor]），
     * 再按**当前裁剪规格**（没有就是默认右半张 2:3）裁一块落盘。
     * **已经在本地就纯文件判断**，不会重复裁、也不会重复下。
     *
     * 裁失败（图太大解不动、缓存关掉只能拿到直链、源图损坏）一律返回 null ——
     * 兜底海报是锦上添花，不该让详情页因此报错。
     */
    suspend fun ensureCroppedPoster(backgroundPickCode: String?, cacheDir: File): Any? {
        if (backgroundPickCode.isNullOrBlank()) return null
        val entry = cropStore?.get(backgroundPickCode)
        val rev = entry?.rev ?: 0
        val dir = File(cacheDir, MEDIA_DIR)
        cachedDerivedFile(dir, backgroundPickCode, rev)?.let { return it }
        if (!mediaCacheEnabled()) return null
        val srcPath = posterFor(backgroundPickCode, cacheDir) as? String ?: return null
        val target = derivedPosterFile(dir, backgroundPickCode, rev)
        val made = withContext(Dispatchers.IO) {
            runCatching {
                if (target.exists() && target.length() > 0L) return@runCatching target.absolutePath
                cropTo(File(srcPath), target, entry?.rect)
                target.absolutePath
            }.onFailure { Log.w(TAG, "背景图裁海报失败 pickCode=$backgroundPickCode: ${it.message}") }
                .getOrNull()
        }
        // 新裁出来的：告诉 UI 一声，好让海报墙那批"已经渲染过、判定为没有兜底海报"的卡片重查
        if (made != null) _derivedPosterVersion.value += 1
        return made
    }

    /**
     * 保存手动裁剪：写规格 → 版本 +1 → 删旧文件 → 按新规格重裁。null = 恢复默认。
     *
     * 版本号让落盘文件名变化：Coil 按路径缓存，覆盖同一个文件的话会继续显示旧构图。
     */
    suspend fun savePosterCrop(
        backgroundPickCode: String,
        rect: PosterCropRect?,
        cacheDir: File,
    ): Boolean {
        if (backgroundPickCode.isBlank() || cropStore == null) return false
        if (!mediaCacheEnabled()) return false
        val oldRev = cropStore.get(backgroundPickCode)?.rev ?: 0
        cropStore.put(backgroundPickCode, rect)
        val dir = File(cacheDir, MEDIA_DIR)
        withContext(Dispatchers.IO) {
            // 旧版本文件不会再被读到；顺手删掉，不占缓存额度
            derivedPosterFile(dir, backgroundPickCode, oldRev).delete()
            if (oldRev != 0) derivedPosterFile(dir, backgroundPickCode, 0).delete()
        }
        return ensureCroppedPoster(backgroundPickCode, cacheDir) != null
    }

    /**
     * 按规格裁一块并落盘（先写临时文件再改名，同 [fetchBytesToCache]：
     * 中途被杀不会留下半个文件被当成有效海报）。
     *
     * 解码时按 inSampleSize 把宽度压到 [CROP_MAX_SRC_WIDTH] 以内：4K 背景图整张解出来是
     * 33MB 内存，而海报显示宽度最多几百像素，没必要。
     */
    private fun cropTo(src: File, target: File, spec: PosterCropRect?) {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(src.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("背景图解不出尺寸")
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= CROP_MAX_SRC_WIDTH) sample *= 2

        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val full = android.graphics.BitmapFactory.decodeFile(src.absolutePath, opts) ?: error("背景图解码失败")
        // 没手动调过 → 默认右半张 2:3（与旧版在 2:3 海报框里实际显示的区域一致）
        val rect = (spec ?: defaultPosterCrop(full.width, full.height)).clamped()
        val x = (rect.left * full.width).roundToInt().coerceIn(0, full.width - 1)
        val y = (rect.top * full.height).roundToInt().coerceIn(0, full.height - 1)
        val w = (rect.width * full.width).roundToInt().coerceIn(1, full.width - x)
        val h = (rect.height * full.height).roundToInt().coerceIn(1, full.height - y)
        val cropped = android.graphics.Bitmap.createBitmap(full, x, y, w, h)
        try {
            // 临时名带纳秒后缀：同一个 pickCode 并发裁两次（快速进出详情页）时不会往
            // 同一个临时文件里交错写。谁最后改名成功谁算数，内容一样。
            val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
            tmp.outputStream().use { out ->
                @Suppress("DEPRECATION")
                cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, CROP_JPEG_QUALITY, out)
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            cropped.recycle()
            full.recycle()
        }
    }

    /**
     * 兜底海报的落盘文件：键是**背景图的 pickCode**（不是影片的 key）。
     * 这样背景图换了（重刮）就是另一个文件，旧的自然被 LRU 淘汰 —— 不会拿着一张过期截图当海报。
     *
     * 手动裁剪过的带 `|r<版本>` 后缀：版本一变路径就变，Coil 才会真的重新解码。
     * rev=0 沿用旧命名，老用户的兜底海报不用重裁一遍。
     */
    private fun derivedPosterFile(dir: File, backgroundPickCode: String, rev: Int): File =
        targetOf(
            dir,
            if (rev <= 0) "$DERIVED_PREFIX$backgroundPickCode"
            else "$DERIVED_PREFIX$backgroundPickCode|r$rev",
        )

    /**
     * 已落盘的海报文件；命中时把 mtime 顶到现在。**调用方负责判缓存开关**。
     *
     * 顶 mtime 不能省：pruneCache 的"最久未用"就是靠它判断的，而走了本方法的调用方
     * **不会再经过 fetchBytesToCache 的复用分支** —— 不在这里顶，常看的海报反而会被
     * 当成最旧的先淘汰掉。
     */
    private suspend fun cachedPoster(pickCode: String, cacheDir: File): File? = withContext(Dispatchers.IO) {
        val target = targetOf(File(cacheDir, MEDIA_DIR), pickCode)
        if (!target.exists() || target.length() <= 0L) return@withContext null
        target.setLastModified(System.currentTimeMillis())
        target
    }

    /** 落盘目标文件：命名规则的**唯一来源**，cachedPoster 与 fetchBytesToCache 必须一致 */
    private fun targetOf(dir: File, stableKey: String): File =
        File(dir, "img_${stableKey.hashCode()}.bin")

    /**
     * 按当前上限立刻淘汰海报目录。
     *
     * pruneCache 平时只在写入后跑，所以设置里把上限调小时必须显式调一次 ——
     * 否则占用会一直超着，直到用户下次下载一张新海报才降下来。
     */
    suspend fun sweepPosterCache(cacheDir: File) = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, MEDIA_DIR)
        val maxBytes = mediaCacheMaxBytes()
        synchronized(sweepLock) {
            pruneCache(dir, maxBytes)
            gateFor(MEDIA_DIR).markSwept()
        }
    }

    /**
     * 删掉这些 pick_code 对应的落盘图片（删库/删片时清缓存）。
     *
     * 两个目录一起清：`MEDIA_DIR`（海报/背景/缩略图，以及由背景图裁出的兜底海报）和
     * `HUGE_DIR`（画廊里点开看过的**原图**）。两者键都是 pickCode（见 [fetchToCache]），
     * 只清前者的话原图会一直留着当垃圾（少则几十 MB），只能等上限淘汰。
     *
     * 只删文件、不动直链 LRU：那里面只是字符串、且 20 分钟就过期，留着不影响正确性。
     * 文件名走 [targetOf]，和 cachedPoster/fetchBytesToCache 共用同一份命名规则 ——
     * 这里各写一遍的话，哪天命名规则改了就会静默删不掉。
     */
    suspend fun evictPosterCache(pickCodes: Collection<String>, cacheDir: File) = withContext(Dispatchers.IO) {
        val mediaDir = File(cacheDir, MEDIA_DIR)
        val hugeDir = File(cacheDir, HUGE_DIR)
        pickCodes.filter { it.isNotBlank() }.distinct().forEach { pc ->
            // 内存里那份路径也要一起摘掉：留着的话，UI 会用"刚被删掉的路径"去加载
            posterPaths.remove(pc)
            targetOf(mediaDir, pc).delete()
            // 由这张背景图裁出来的兜底海报也一起删（键是背景图 pickCode；手动裁剪过会带版本号）
            val rev = cropStore?.get(pc)?.rev ?: 0
            derivedPosterFile(mediaDir, pc, rev).delete()
            if (rev != 0) derivedPosterFile(mediaDir, pc, 0).delete()
            // 同一张图在画廊里看过的原图（huge_img），键同为 pickCode
            targetOf(hugeDir, pc).delete()
        }
    }

    private fun gateFor(dirName: String): CacheSweepGate =
        sweepGates.computeIfAbsent(dirName) { CacheSweepGate() }

    /**
     * 写入后的淘汰检查：只有累计新增字节到阈值（或本目录进程内还没扫过）才真正列目录。
     * 扫描放在 `sweepLock` 里串行，避免批量下载时多个协程同时扫同一目录。
     */
    private fun maybePruneCache(dirName: String, dir: File, maxBytes: Long, addedBytes: Long) {
        synchronized(sweepLock) {
            val gate = gateFor(dirName)
            if (!gate.recordWrite(addedBytes, maxBytes)) return
            pruneCache(dir, maxBytes)
            gate.markSwept()
        }
    }

    private suspend fun fetchBytesToCache(stableKey: String, url: String, cacheDir: File, dirName: String, maxBytes: Long): File =
        // 同一张图的不同 URL 指向同一个文件（稳定 key），所以**按 key** 串行化，避免并发交错写。
        // ☠ 不能再用一把全局锁：快速滑动时第 20 张会被前 19 张的下完卡住。
        // 另外整体限流（而不是完全不限）—— 一屏几十张同时下，CDN 那头也扛不住。
        withKeyLock(stableKey) {
            fetchSemaphore.withPermit {
                withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, dirName).apply { mkdirs() }
                    val target = targetOf(dir, stableKey)
                    val writtenBytes: Long
                    if (target.exists() && target.length() > 0L) {
                        // 复用时把 mtime 顶到现在：pruneCache 的"最久未用"就是靠它判断的
                        target.setLastModified(System.currentTimeMillis())
                        writtenBytes = 0L
                    } else {
                        val tmp = File(dir, "${target.name}.tmp")
                        // ★ 可取消：卡片滚出视口后这个协程会被取消，必须让 HTTP 也真的停下来，
                        //   否则一次快速滑动会留下几十个"没人要但还在下"的请求
                        downloadTo(tmp, url)
                        // 先写临时文件再改名：下载中途被杀不会留下"半个文件"被当成有效缓存。
                        // 那种坏文件永远不会被重下（exists() && length>0 就复用），这张图会永久打不开。
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        writtenBytes = target.length()
                    }
                    // 不再每次写入都列目录：累计到阈值（或进程内第一次写入）才全量淘汰
                    maybePruneCache(dirName, dir, maxBytes, writtenBytes)
                    target
                }
            }
        }

    private suspend fun <T> withKeyLock(key: String, block: suspend () -> T): T {
        // 锁按 key 建、用完不删：key 总量就是缓存里的图片数（几千），一个空 Mutex 几十字节。
        // 用 computeIfAbsent 而不是 getOrPut：后者对 ConcurrentHashMap 不是原子操作，
        // 同一张图的两个协程同时进来可能各建一把锁，然后同时往一个文件里写
        val mutex = keyLocks.computeIfAbsent(key) { Mutex() }
        return mutex.withLock { block() }
    }

    /**
     * 把 URL 的字节写进 [tmp]（可取消）。
     *
     * 用 OkHttp 的 enqueue 而不是 execute：execute 是阻塞调用，协程被取消（卡片滚出视口）
     * 它也不知道，会把整张图下完才放手 —— 快速滑动时这些"没人要的下载"正好堵住后面的。
     */
    private suspend fun downloadTo(tmp: File, url: String) {
        val call = client.newCall(Request.Builder().url(url).build())
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                cont.invokeOnCancellation { runCatching { call.cancel() } }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(c: okhttp3.Call, e: IOException) {
                        if (cont.isActive) cont.resumeWith(Result.failure(e))
                    }

                    override fun onResponse(c: okhttp3.Call, response: okhttp3.Response) {
                        response.use { resp ->
                            if (!resp.isSuccessful) {
                                if (cont.isActive) cont.resumeWith(Result.failure(IOException("HTTP ${resp.code}")))
                                return
                            }
                            runCatching {
                                val body = resp.body ?: throw IOException("空响应")
                                body.byteStream().use { input ->
                                    tmp.outputStream().use { output -> input.copyTo(output) }
                                }
                            }.onSuccess {
                                // 写完了才发现已经被取消：协程不会再来改名，把临时文件清掉，
                                // 否则 media_img 里会攒下一堆永远用不上的 .tmp
                                if (cont.isActive) cont.resume(Unit) else tmp.delete()
                            }.onFailure { e ->
                                if (cont.isActive) cont.resumeWith(Result.failure(e))
                            }
                        }
                    }
                })
            }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    companion object {
        private const val TAG = "ImageUrlResolver"

        /** LRU 上限：一次浏览相册通常几十张，128 足够且内存开销可忽略（只是字符串） */
        private const val MAX_ENTRIES = 128

        /** 直链签名有效期按 30 分钟算，留 10 分钟余量避免拿到临期链接 */
        private const val SIGN_TTL_MS = 20L * 60 * 1000

        /** 预取一次带多少个 pick_code（downurl 支持逗号分隔）：URL/表单长度与"一次解析一整屏"的折中 */
        private const val DOWNURL_CHUNK = 40

        /** 一次视口预取最多处理多少张（再往后滑会重新触发，不必一把吃完） */
        private const val WARM_MAX = 80

        /** 海报字节的并发下载数：再多就只是和 CDN 互相排队，还容易把内存打满 */
        private const val DOWNLOAD_CONCURRENCY = 3

        /** 命中落盘缓存时顶 mtime 的最小间隔（LRU 靠它判"最久未用"，不必每次读都写元数据） */
        private const val TOUCH_INTERVAL_MS = 10L * 60 * 1000

        /** 兜底海报的键前缀：和普通图共用命名规则，但要能一眼看出它是"裁出来的" */
        private const val DERIVED_PREFIX = "poster-from-fanart|"

        /** 裁兜底海报时把源图宽度压到这个值以内再解码（4K 整张解出来 33MB，海报用不上） */
        private const val CROP_MAX_SRC_WIDTH = 1920

        /** 兜底海报的 JPEG 质量：它是从压缩过的背景图上二次编码，给高一点少掉点画质 */
        private const val CROP_JPEG_QUALITY = 90

        /** 大图落盘目录名 */
        private const val HUGE_DIR = "huge_img"

        /** 海报/背景图落盘目录名（媒体库：进库即加载，常看常新） */
        const val MEDIA_DIR = "media_img"

        /**
         * 海报落盘目录的体积上限：竖版海报一张多则 1-2MB，500 张海报也就几百 MB。
         * 超了按"最久未用"淘汰，与 huge_img 同一套规则。
         */
        const val MEDIA_CACHE_MAX_BYTES = 500L * 1024 * 1024

        /**
         * 大图落盘目录的体积上限，超了就按"最久未用"淘汰旧文件。
         * 该目录只放 >10MB 的超大图，200MB 大约十来张——够回看，又不至于把用户空间吃光。
         * （改造前没有任何清理，一周就攒到 103MB，而且其中大部分是同一张图的重复副本。）
         */
        const val HUGE_CACHE_MAX_BYTES = 200L * 1024 * 1024

        /** 大图落盘目录：fetchToCache 与设置页的"清除大图缓存"共用同一份定义 */
        fun hugeCacheDir(cacheDir: File): File = File(cacheDir, HUGE_DIR)

        fun hugeCacheSizeBytes(cacheDir: File): Long =
            hugeCacheDir(cacheDir).listFiles()?.sumOf { it.length() } ?: 0L

        /** 清空大图落盘目录。删不掉的文件会留在原地，调用方重新读一次 size 即可发现 */
        fun clearHugeCache(cacheDir: File) {
            hugeCacheDir(cacheDir).listFiles()?.forEach { it.delete() }
        }

        /** 海报落盘目录：媒体页与设置页（若加"清海报缓存"）共用同一份定义 */
        fun mediaCacheDir(cacheDir: File): File = File(cacheDir, MEDIA_DIR)

        fun mediaCacheSizeBytes(cacheDir: File): Long =
            mediaCacheDir(cacheDir).listFiles()?.sumOf { it.length() } ?: 0L

        /** 清空海报落盘目录（设置页清理入口用；下次进海报墙会重新解析+下载） */
        fun clearMediaCache(cacheDir: File) {
            mediaCacheDir(cacheDir).listFiles()?.forEach { it.delete() }
        }

        /** 按"最久未用"把目录压回上限以内（mtime 兼作最近使用时间，由 fetchBytesToCache 维护） */
        private fun pruneCache(dir: File, maxBytes: Long) {
            // ≤0 = 不限制（设置里的"不限制"挡镜像成 0 传到这里），不判的话第一张海报就会被删光
            if (maxBytes <= 0) return
            runCatching {
                val files = dir.listFiles()?.filter { it.isFile } ?: return
                var total = files.sumOf { it.length() }
                if (total <= maxBytes) return
                for (f in files.sortedBy { it.lastModified() }) {
                    if (total <= maxBytes) break
                    val len = f.length()
                    if (f.delete()) total -= len
                }
            }.onFailure { com.open115.pad.util.AppLog.w(TAG, "海报缓存 LRU 淘汰失败（缓存可能一直超出上限）", it) }
        }
    }
}
