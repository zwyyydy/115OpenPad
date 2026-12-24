package com.open115.pad.data

import java.io.File

/**
 * 本地视频预览缓存，两块内容：
 *
 * - **封面**：`cache/images/vpreview/vp_<pick_code 哈希>.jpg`，一张，长边 640、约 40KB
 *   —— 列表左侧小方块 / 网格卡 / 去重面板的缩略图用它；
 * - **预览条**：`cache/images/vstrip/vs_<pick_code 哈希>_<序号>_<起始毫秒>.jpg`，2~10 张（按片长，
 *   见 [stripFrameCount]），长边 320、约 10~15KB —— 列表里视频行下面那条宽幅横排图用它。
 *   文件名里的起始毫秒是选帧 v2 落盘的**实际分片起始时间**（显示时间戳 / 双击起播 / 放大补帧都按它）；
 *   旧缓存没有这一段（`vs_<hash>_<序号>.jpg`），仍能读，只是时间按旧比例公式兜底。
 *
 * 与已有图片缓存（`huge_img` / `media_img`）**同一套约定**：按 pick_code 命名、挂在
 * `cacheDir/images` 下、占用/上限/清理都走 companion 方法。显示时零请求、纯本地读。
 *
 * 键是**视频的 pick_code**（不是图片的），文件页列表项里现成就有。
 *
 * **上限与淘汰**：上限来自设置页（[PreviewPrefs.maxMb]，注入成 [maxBytes]），
 * **每次写入后自己检查一遍**——到顶就把最久没看的清掉（封面与预览条一起算）。
 * 让 store 自己管（而不是要求各处调用方记得剪）是因为写入点有三个：播放器开播、
 * 文件页批量生成、长按截图设为预览图 —— 少一处就是"上限形同虚设"。
 */
class VideoPreviewStore(
    private val root: File,
    /** 上限字节数（0 = 不限）。默认 [DEFAULT_MAX_BYTES]，运行时由设置页改 */
    private val maxBytes: () -> Long = { DEFAULT_MAX_BYTES },
) {

    /**
     * **全量失效**信号：缓存被整体动过（清空 / 超限淘汰）时 +1。
     *
     * 它不代表"某一张图写好了"——那是 [touched] 的职责。早先每次 `put()` 都往这里 +1，
     * 而文件页列表每一行都在 collect 它，于是批量生成 100 部片的预览 = 列表被唤醒 100 轮、
     * 每轮几十行各重启一次"查本地预览"的 IO 协程（绝大多数行的图根本没变）。
     * 现在只有"说不清是哪一张"的整体操作才走这里，频率极低。
     */
    private val _version = kotlinx.coroutines.flow.MutableStateFlow(0)
    val version: kotlinx.coroutines.flow.StateFlow<Int> = _version

    /** 淘汰节流：每写一张封面/预览条都累计字节，攒够阈值才真正列目录算总账 */
    private val pruneLock = Any()
    private val sweepGate = CacheSweepGate()

    /** 预览条索引的写锁：写入时只更新本 pick_code 那一条，不重建整个目录扫描 */
    private val stripUpdateLock = Any()

    /**
     * **精确失效**信号：某部片（pick_code 哈希）的封面/预览条刚被写入或删除。
     *
     * 消费方按自己的哈希过滤，只让真正受影响的那一行重算（见 Items.Thumb / VideoStrip）。
     * buffer 满时丢最旧的：丢掉的条目最坏只是"这一行暂时显示旧预览"，
     * 滚出屏幕再滚回来会重新组合、直接读到最新状态，不会留下长期错误。
     */
    private val _touched = kotlinx.coroutines.flow.MutableSharedFlow<Int>(
        extraBufferCapacity = 64,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    val touched: kotlinx.coroutines.flow.SharedFlow<Int> = _touched

    /** 通知"这一部片的预览变了"。空 pick_code 直接忽略（它本来也存不进缓存） */
    private fun notifyTouched(pickCode: String) {
        if (pickCode.isNotBlank()) _touched.tryEmit(pickCode.hashCode())
    }

    /**
     * pick_code 哈希 → 预览条各序号的文件（允许中间有空位）。
     *
     * 每帧记文件名与分片起始毫秒（旧缓存为 null）。**必须 O(1) 查到**（列表每行都要问帧数/时间）：
     * 启动后列一次预览条目录、从文件名解出序号与毫秒，之后只在写入时失效重算。
     */
    private class StripEntry(val name: String, val startMs: Long?)

    @Volatile
    // volatile 是必须的：stripMap() 会从 IO 线程重建（VideoStrip 把 stripCount 挪出了主线程），
    // map 整体构建完才发布，volatile 保证发布后的可见性
    private var stripIndex: Map<Int, List<StripEntry?>>? = null

    /** 封面缓存目录（设置页算占用/清理共用同一份定义） */
    fun dir(): File = File(root, COVER_DIR)

    /** 预览条缓存目录 */
    fun stripDir(): File = File(root, STRIP_DIR)

    /**
     * 这个 pick_code 的封面文件（**不保证存在**）。
     *
     * 命名与 [ImageUrlResolver] 的 `img_<hash>.bin` 同规则：`String.hashCode()` 是规范固定的，
     * 跨进程/跨版本稳定。
     */
    fun fileFor(pickCode: String): File = File(dir(), "vp_${pickCode.hashCode()}.jpg")

    /**
     * 预览条第 [index] 张（index 从 0 起，**不保证存在**）。
     *
     * v2 的文件名带起始毫秒，必须查内存索引；索引里没有这个序号时退回旧命名
     * `vs_<hash>_<index>.jpg`（空位/越界时它本来也不存在）。
     */
    fun stripFileFor(pickCode: String, index: Int): File {
        val hash = pickCode.hashCode()
        val entry = stripMap()[hash]?.getOrNull(index)
        return File(stripDir(), entry?.name ?: "vs_${hash}_$index.jpg")
    }

    /** 已缓存封面？显示路径每次都会问（一个目录最多几百次 stat，可忽略） */
    fun has(pickCode: String): Boolean = fileFor(pickCode).let { it.isFile && it.length() > 0L }

    /** 预览条有几张（0 = 没有）。只查内存索引，不列目录 */
    fun stripCount(pickCode: String): Int = stripMap()[pickCode.hashCode()]?.size ?: 0

    /** 这一帧的实际分片起始毫秒（v2 才有；旧缓存返回 null，由调用方按比例兜底） */
    fun stripStartMs(pickCode: String, index: Int): Long? =
        stripMap()[pickCode.hashCode()]?.getOrNull(index)?.startMs

    /**
     * 这批预览条是不是**选帧 v2** 写出来的（每张都带实际起始毫秒）。
     *
     * 旧版 v1 缓存返回 false：批量生成与播放自动补帧据此重抓一遍（文件名里带毫秒本身就是版本标记，
     * 不需要另存版本号）。只有一帧的极短视频也算完整——选不出更多帧不代表失败。
     */
    fun isStripV2(pickCode: String): Boolean {
        val existing = stripMap()[pickCode.hashCode()]?.filterNotNull().orEmpty()
        return existing.isNotEmpty() && existing.all { it.startMs != null }
    }

    /**
     * 放大浮层补高清帧要的取样比例：v2 按落盘的实际起始毫秒算（+1ms 避开分片边界的浮点误差），
     * 旧缓存或片长未知时退回 v1 的比例公式。
     */
    fun stripFractionFor(pickCode: String, index: Int, count: Int, durationSec: Long): Double {
        val startMs = stripStartMs(pickCode, index)
        if (startMs != null && durationSec > 0) {
            return ((startMs + 1.0) / (durationSec * 1000.0)).coerceIn(0.0, 1.0)
        }
        return stripFrameFraction(index, count, durationSec)
    }

    /**
     * 这个 pick_code 的预览条**本机文件**（按序号排，已存在的才给）。
     *
     * 给"库里没有剧照的片"当剧照用（详情页兜底，见 MediaDetailScreen）：抓来的帧本来只在
     * 文件页当横排缩略图，这里让它顶替缺失的剧照。张数以内存索引为准，缺号跳过。
     */
    fun stripFiles(pickCode: String): List<File> =
        (0 until stripCount(pickCode))
            .map { stripFileFor(pickCode, it) }
            .filter { it.isFile && it.length() > 0L }

    /** 写一张封面（覆盖旧的，并刷新 mtime 供 Coil 判新旧 + LRU 淘汰）。写完顺手看一遍上限 */
    fun put(pickCode: String, bytes: ByteArray): File? {
        val d = dir()
        if (!d.exists() && !d.mkdirs()) return null
        val f = fileFor(pickCode)
        return try {
            f.writeBytes(bytes)
            f.setLastModified(System.currentTimeMillis())
            notifyTouched(pickCode)
            maybePrune(bytes.size.toLong())
            f
        } catch (e: Exception) {
            com.open115.pad.util.AppLog.w("VideoPreviewStore", "写预览封面失败 $pickCode（磁盘满/权限？）", e)
            null
        }
    }

    /**
     * 写一组预览条（覆盖旧的），返回实际写成功的张数。
     *
     * [startsMs] 与 [frames] 一一对应：非空时文件名写成 `vs_<hash>_<i>_<startMs>.jpg`（选帧 v2，
     * 同时充当版本标记）；不传/null 时退回旧命名（单测与旧调用）。
     *
     * **旧文件必须删干净**：本轮没写成的旧张（旧命名、上一轮的毫秒命名、多出来的尾巴、
     * null 空位上的残留）一律删掉，否则索引会把新旧命名当成两组帧，出现重复/错位。
     * 写入失败的那一格同样删旧文件（与旧实现同口径：避免"旧的还在、新的没写成"更乱）。
     */
    fun putStrip(pickCode: String, frames: List<ByteArray?>, startsMs: List<Long?>? = null): Int {
        val d = stripDir()
        if (!d.exists() && !d.mkdirs()) return 0
        val hash = pickCode.hashCode()
        val names = frames.indices.map { i -> stripFileName(hash, i, startsMs?.getOrNull(i)) }
        val writtenNames = HashSet<String>()
        var writtenBytes = 0L
        frames.forEachIndexed { i, bytes ->
            if (bytes == null || bytes.isEmpty()) return@forEachIndexed
            val f = File(d, names[i])
            val ok = try {
                f.writeBytes(bytes)
                f.setLastModified(System.currentTimeMillis())
                true
            } catch (e: Exception) {
                com.open115.pad.util.AppLog.w("VideoPreviewStore", "写预览条失败 $pickCode#$i（磁盘满/权限？）", e)
                false
            }
            if (ok) {
                writtenNames += names[i]
                writtenBytes += bytes.size.toLong()
            }
        }
        // 只清这个 pick_code 的旧文件：从内存索引取旧文件名逐个删，不再每次 listFiles 整个目录。
        // 索引是只增改本 key 的快照（写时复制），下一次 stripCount/显示路径能立刻读到新帧数。
        // 锁顺序固定为 pruneLock → stripUpdateLock（prune 失效索引时也按这个顺序）。
        synchronized(pruneLock) {
            synchronized(stripUpdateLock) {
                val current = stripMap()
                current[hash]?.forEach { entry ->
                    if (entry != null && entry.name !in writtenNames) File(d, entry.name).delete()
                }
                val updated = if (writtenNames.isEmpty()) {
                    null
                } else {
                    val maxIdx = names.indices.maxOfOrNull { i -> if (names[i] in writtenNames) i else -1 } ?: -1
                    if (maxIdx < 0) {
                        null
                    } else {
                        MutableList<StripEntry?>(maxIdx + 1) { i ->
                            val name = names[i]
                            if (name in writtenNames) StripEntry(name, startsMs?.getOrNull(i)) else null
                        }
                    }
                }
                val next = HashMap(current)
                if (updated == null) next.remove(hash) else next[hash] = updated
                stripIndex = next
            }
        }
        if (writtenNames.isNotEmpty()) {
            notifyTouched(pickCode)
            maybePrune(writtenBytes)
        }
        return writtenNames.size
    }

    /** 预览条文件名：v2 带实际起始毫秒，旧格式不带 */
    private fun stripFileName(hash: Int, index: Int, startMs: Long?): String =
        if (startMs != null) "vs_${hash}_${index}_$startMs.jpg" else "vs_${hash}_$index.jpg"

    /** 封面 + 预览条的总占用 */
    fun sizeBytes(): Long =
        (dir().listFiles()?.sumOf { it.length() } ?: 0L) + (stripDir().listFiles()?.sumOf { it.length() } ?: 0L)

    /** 清空（设置页入口）。删不掉的留在原地，调用方重读 size 即可发现 */
    fun clear() {
        synchronized(pruneLock) {
            dir().listFiles()?.forEach { it.delete() }
            stripDir().listFiles()?.forEach { it.delete() }
            invalidateStripIndexLocked()
            _version.value++
            sweepGate.reset()
        }
    }

    /** 调用方必须持有 [pruneLock] */
    private fun invalidateStripIndexLocked() {
        synchronized(stripUpdateLock) { stripIndex = null }
    }

    /**
     * 删掉这些 pick_code 的预览（封面 + 它那组预览条一起），返回删掉的文件数。
     *
     * 用在**云端文件被删掉**的每个入口：媒体库「彻底删除」（含批量、整库删库）、回收站
     * 「彻底删除 / 清空」、文件页删除（文件与目录）、查重面板去重、播放队列删条目 ——
     * 那些 pick_code 再也没人引用，留着只是占地方（每部片 40KB 封面 + 2~10 帧预览条）。
     *
     * **「只删本机索引」（云端文件还在）不要调**：文件还在，预览下次直接能用。
     *
     * 已知取舍：这些删除把文件扔进的是**网盘回收站**，从回收站还原回来时预览已经没了、
     * 要重新抓帧（每帧约 376KB 流量）。各处删除入口口径统一如此，不按"可还原"再留一份。
     *
     * 按文件名认哈希而不是按内存索引：索引只记"有几张"，文件被别处删过/索引还没建好时
     * 会漏删；这里列两个目录（每批一次，不是每个 pc 一次）逐个比对。
     */
    fun deleteFor(pickCodes: Collection<String>): Int = synchronized(pruneLock) {
        val hashes = pickCodes.filter { it.isNotBlank() }.map { it.hashCode() }.toSet()
        if (hashes.isEmpty()) return@synchronized 0
        var removed = 0
        for (d in listOf(dir(), stripDir())) {
            d.listFiles()?.forEach { f ->
                val h = hashOf(f.name) ?: return@forEach
                if (h in hashes && f.delete()) removed++
            }
        }
        if (removed > 0) {
            invalidateStripIndexLocked()
            // 精确通知：只有这些片的那一行需要把预览撤掉
            pickCodes.forEach { notifyTouched(it) }
        }
        return@synchronized removed
    }

    /**
     * 按"最久没看"淘汰：**超上限就从最旧的一部片开始整组删，删到上限的 [PRUNE_TARGET_RATIO]**。
     *
     * 为什么**整组**删（封面 + 那部片的预览条一起走）而不是按文件删：逐文件删会把一条预览条
     * 删出洞 —— 帧数索引还报着"有 8 张"，列表里就是 8 个格里几个空框。整组删才对应
     * "这部片的预览彻底没了"，下次翻到它会重新抓。
     *
     * 一组的"新旧"取组内**最新**的 mtime：封面在列表里天天被看到（显示路径会 [touch]），
     * 取最旧的那个会把常看的片误判成最旧、优先清掉。
     *
     * 留 10% 余量（与媒体库缓存 MediaCache.sweep 同一套做法）而不是刚好删到上限：不然
     * 每写一张图就立刻又超、又全量列一次目录。
     *
     * 上限 ≤ 0 视为"不限制"（与本项目其它地方对 0 的约定一致），不是"删光"。
     * 写入路径已自动调用；这里保持 public 供"上限调小后立刻生效"用。
     */
    fun prune() {
        synchronized(pruneLock) {
            pruneLocked()
            sweepGate.markSwept()
        }
    }

    /** 写入后的轻量检查：只有累计新增字节到阈值（或进程内第一次写入）才真正扫目录 */
    private fun maybePrune(addedBytes: Long) {
        synchronized(pruneLock) {
            if (sweepGate.recordWrite(addedBytes, maxBytes())) pruneLocked()
        }
    }

    /** 调用方必须持有 [pruneLock] */
    private fun pruneLocked() {
        val limit = maxBytes()
        if (limit <= 0) return
        val files = (dir().listFiles()?.toList() ?: emptyList()) + (stripDir().listFiles()?.toList() ?: emptyList())
        var total = files.sumOf { it.length() }
        if (total <= limit) return
        val target = limit * PRUNE_TARGET_RATIO / 100
        // 按 pick_code 哈希成组（封面与预览条共用一套命名，见 fileFor/stripFileFor）
        val groups = files.groupBy { hashOf(it.name) }
        var removed = 0
        for (group in groups.entries.sortedBy { (_, fs) -> fs.maxOf { it.lastModified() } }) {
            if (total <= target) break
            for (f in group.value) {
                val len = f.length()
                if (f.delete()) {
                    total -= len
                    removed++
                }
            }
            invalidateStripIndexLocked()
        }
        if (removed > 0) {
            _version.value++
            com.open115.pad.util.AppLog.i(
                "VPreview",
                "预览缓存淘汰 $removed 个文件，剩 ${total / 1024} KB / 上限 ${limit / 1024} KB",
            )
        }
    }

    /** 标记被看过（LRU 用；显示路径命中时顺手一调） */
    fun touch(pickCode: String) {
        runCatching { fileFor(pickCode).setLastModified(System.currentTimeMillis()) }
    }

    /**
     * 从文件名取 pick_code 哈希（淘汰时按它把"一部片的封面 + 预览条"归成一组）。
     *
     * 命名：`vp_<hash>.jpg` / `vs_<hash>_<i>.jpg`（旧）/ `vs_<hash>_<i>_<startMs>.jpg`（v2）。
     * 取不出来的（不该存在）归到 null，单独成一组、算最旧，先被清掉。
     */
    private fun hashOf(name: String): Int? = when {
        name.startsWith("vp_") && name.endsWith(".jpg") ->
            name.removePrefix("vp_").removeSuffix(".jpg").toIntOrNull()

        else -> STRIP_FILE.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** 列一次预览条目录把索引建起来（列表里每行都要问帧数与起始毫秒，不能每次都 listFiles） */
    private fun stripMap(): Map<Int, List<StripEntry?>> {
        stripIndex?.let { return it }
        // 双重检查 + 与写入共用 stripUpdateLock：索引为 null 时 UI 与写线程同时重建，
        // 晚发布的旧快照不能把刚写进去的新帧覆盖掉（Java 监视器可重入，putStrip 内调用安全）。
        synchronized(stripUpdateLock) {
            stripIndex?.let { return it }
            val byHash = HashMap<Int, HashMap<Int, StripEntry>>()
            stripDir().listFiles()?.forEach { f ->
                val m = STRIP_FILE.matchEntire(f.name) ?: return@forEach
                val hash = m.groupValues[1].toIntOrNull() ?: return@forEach
                val idx = m.groupValues[2].toIntOrNull() ?: return@forEach
                val startMs = m.groupValues[3].takeIf { it.isNotEmpty() }?.toLongOrNull()
                byHash.getOrPut(hash) { HashMap() }[idx] = StripEntry(f.name, startMs)
            }
            val built = HashMap<Int, List<StripEntry?>>(byHash.size)
            for ((hash, byIdx) in byHash) {
                val maxIdx = byIdx.keys.max()
                val list = ArrayList<StripEntry?>(maxIdx + 1)
                for (i in 0..maxIdx) list += byIdx[i]
                built[hash] = list
            }
            stripIndex = built
            return built
        }
    }

    companion object {
        /** 封面缓存目录名 */
        private const val COVER_DIR = "vpreview"

        /** 预览条目录名 */
        private const val STRIP_DIR = "vstrip"

        /**
         * 预览条文件名的两套格式：旧 `vs_<hash>_<idx>.jpg` 与 v2 `vs_<hash>_<idx>_<startMs>.jpg`。
         * group1 哈希（可为负）、group2 序号、group3 起始毫秒（旧命名没有）。
         */
        private val STRIP_FILE = Regex("""^vs_(-?\d+)_(\d+)(?:_(\d+))?\.jpg$""")

        /** 默认上限（封面 + 预览条一起算）：一张封面约 40KB、一帧预览条约 12KB，512MB 够整库 */
        const val DEFAULT_MAX_BYTES = 512L * 1024 * 1024

        /** 淘汰目标＝上限的这个百分比（留余量，别每写一张就再列一次目录） */
        private const val PRUNE_TARGET_RATIO = 90
    }
}
