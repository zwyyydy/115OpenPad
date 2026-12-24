package com.open115.pad.data

import com.open115.pad.util.AppLog as Log
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * 按规则快照做匹配：纯本地判断，不碰网络。
 *
 * 匹配两条路（任一命中即垃圾）：
 *  - 文件名相同（不区分大小写）；
 *  - 哈希相同（标记时 115 列表给了 sha1 才记得到，没给就只能靠名字）。
 * 目录永远不匹配 —— 清理只删文件，不碰目录结构。
 */
class GarbageMatcher(rules: List<GarbageRule>) {

    private val nameRules: Map<String, GarbageRule> = rules
        .mapNotNull { rule ->
            rule.name.trim().takeIf(String::isNotEmpty)?.lowercase()?.let { it to rule }
        }
        .toMap()

    private val hashRules: Map<String, GarbageRule> = rules
        .mapNotNull { rule ->
            rule.sha1?.trim()?.lowercase()?.takeIf(String::isNotEmpty)?.let { it to rule }
        }
        .toMap()

    val isEmpty: Boolean get() = nameRules.isEmpty() && hashRules.isEmpty()

    /** 命中的是哪条规则（名字优先）；没命中返回 null。撤销时按它认「被哪条规则删的」。 */
    fun matchRule(item: FileItem): GarbageRule? {
        if (item.isDir) return null
        if (item.fn.isNotBlank()) nameRules[item.fn.lowercase()]?.let { return it }
        val sha = item.sha1?.trim()?.lowercase()
        return if (sha.isNullOrEmpty()) null else hashRules[sha]
    }

    fun matches(item: FileItem): Boolean = matchRule(item) != null
}

/**
 * 垃圾文件清扫器：标记规则之后，把"之后新出现"的匹配文件移入回收站。
 *
 * 三个入口：
 *  - [cleanBrowse]：文件页列目录时顺手清理**当前目录直属**文件（老文件不主动全盘扫，看到哪清哪）；
 *  - [sweepDir]：云下载任务产物的目录递归清理；
 *  - [sweepOfflineTask]：识别任务产物是目录还是单文件，交给前两者。
 *
 * 删除一律走 `ufile/delete`（进回收站，不彻底删）。删完通过 [dirRemovals] 广播让文件页
 * 就地移除条目并作废目录缓存 —— 与回收站/云下载删源文件那条路复用同一套机制。
 */
class GarbageSweeper(
    private val api: OpenApi,
    val rules: GarbageRules,
    private val dirRemovals: MutableSharedFlow<Map<String, Set<String>>>,
    private val opLog: OpLog? = null,
    /** 删除后作废目录列表缓存：文件页没开着时广播没人收，不主动作废会让下次进目录先看到已删条目 */
    private val invalidateDirCache: (String) -> Unit = {},
    /** 删了文件后作废该目录的媒体库扫描状态：115 的目录 upt 不随删除变，不作废会一直跳过重扫 */
    private val invalidateScanState: suspend (String) -> Unit = {},
) {

    /**
     * 最近尝试删过的 fid → 时间。115 的删除是异步生效的：删完立刻重新列目录/读缓存
     * 还会看到它，不去重就会对同一条目反复发删除请求。
     */
    private val recent = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) = size > 5000
    }
    private val recentLock = Any()

    /**
     * 规则快照 → 预编译匹配器。规则没变就复用：以前每次列目录/清扫都会重建两张
     * 哈希表，规则上千条时纯属白做；StateFlow 每次发新 List 实例才会失效。
     */
    private var cachedMatcher: GarbageMatcher? = null
    private var cachedRules: List<GarbageRule>? = null

    @Synchronized
    private fun matcher(): GarbageMatcher {
        val snapshot = rules.rules.value
        val cached = cachedMatcher
        if (cached != null && cachedRules === snapshot) return cached
        return GarbageMatcher(snapshot).also {
            cachedRules = snapshot
            cachedMatcher = it
        }
    }

    /**
     * 规则非空且开了"浏览时自动清理"才需要检查。
     *
     * 这里**只判空**，不构建匹配器：本方法在 ViewModel 的 Main 协程里调用，
     * 真到上万条规则时，为了判断"有没有规则"而建两张哈希表会造成可感知的掉帧。
     */
    fun browseCleanEnabled(): Boolean =
        rules.browseClean.value && rules.rules.value.isNotEmpty()

    /** 文件页浏览清理：只处理本次列目录拿到的直属文件 */
    suspend fun cleanBrowse(
        items: List<FileItem>,
        parentCid: String,
        parentName: String? = null,
    ): Int {
        if (items.isEmpty() || parentCid.isBlank() || !rules.browseClean.value) return 0
        val m = matcher()
        if (m.isEmpty) return 0
        val victims = items.mapNotNull { item ->
            val fid = item.fid
            if (item.isDir || fid.isNullOrBlank() || isRecent(fid)) return@mapNotNull null
            m.matchRule(item)?.let { item to it }
        }
        if (victims.isEmpty()) return 0
        return deleteBatch(parentCid, parentName, victims)
    }

    /** 递归清理一个目录（云下载产物）。深度/条目都有上限，防止异常目录结构把任务拖死。 */
    suspend fun sweepDir(rootCid: String, rootName: String? = null): Int {
        if (rootCid.isBlank()) return 0
        val m = matcher()
        if (m.isEmpty) return 0
        var total = 0
        var seen = 0
        val queue = ArrayDeque<Pair<DirRef, Int>>()
        queue += DirRef(rootCid, rootName) to 0
        while (queue.isNotEmpty()) {
            if (seen >= MAX_ENTRIES) {
                Log.w(TAG, "目录条目超过 $MAX_ENTRIES，本次只清理已走过的部分")
                break
            }
            val (dir, depth) = queue.removeFirst()
            val all = listAll(dir.cid)
            if (all == null) {
                // 根目录都列不出来 = 这次清扫没完成，抛给 watcher 计数重试（别当成"没匹配"）
                if (depth == 0) throw IllegalStateException("列产物目录失败：${dir.cid}")
                continue
            }
            val items = all
            seen += items.size
            val victims = items.mapNotNull { item ->
                val fid = item.fid
                if (item.isDir || fid.isNullOrBlank() || isRecent(fid)) return@mapNotNull null
                m.matchRule(item)?.let { item to it }
            }
            if (victims.isNotEmpty()) total += deleteBatch(dir.cid, dir.name, victims)
            if (depth < MAX_DEPTH) {
                items.asSequence()
                    .filter { it.isDir }
                    .mapNotNull { d -> d.fid?.takeIf(String::isNotBlank)?.let { DirRef(it, d.fn) } }
                    .forEach { queue += it to depth + 1 }
            }
        }
        return total
    }

    /**
     * 清理一个已完成云下载任务的产物。
     * BT/多文件任务的 `file_id` 就是产物目录，递归扫；
     * 单文件任务的 `file_id` 是文件本身，回退到保存位置目录按 fid（或任务名）认那一条。
     */
    suspend fun sweepOfflineTask(task: OfflineTask): Int {
        if (matcher().isEmpty) return 0
        val fid = task.fileId?.takeIf(String::isNotBlank)
        if (fid != null) {
            // 先当目录试一次：列得出来就是 BT/多文件任务的产物目录。
            // 请求本身失败时让异常冒出去（watcher 计数重试），不能当成"单文件任务"蒙混过去。
            val probe = api.files(cid = fid, limit = 1)
            if (probe.envOk()) return sweepDir(fid, task.name)
        }
        val parent = task.wpPathId?.takeIf { it.isNotBlank() && it != "0" } ?: "0"
        val items = listAll(parent) ?: throw IllegalStateException("列保存位置目录失败：$parent")
        val target = items.firstOrNull { it.fid != null && it.fid == fid }
            ?: items.firstOrNull {
                !it.isDir && task.name != null && it.fn.equals(task.name, ignoreCase = true)
            }
            ?: return 0
        if (target.isDir) return 0
        val rule = matcher().matchRule(target) ?: return 0
        return deleteBatch(parent, null, listOf(target to rule))
    }

    /** 列完一个目录的所有条目（115 的 limit 硬上限 1150，超过要按 offset 翻页） */
    private suspend fun listAll(cid: String): List<FileItem>? {
        val out = mutableListOf<FileItem>()
        var offset = 0
        repeat(MAX_PAGES_PER_DIR) {
            val root = runCatching { api.files(cid = cid, limit = PAGE_LIMIT, offset = offset) }.getOrNull()
                ?: return null
            if (!root.envOk()) return null
            val page = runCatching { parseFilesResponse(root) }.getOrNull() ?: return null
            out += page.items
            if (page.items.isEmpty() || page.items.size < PAGE_LIMIT || out.size.toLong() >= page.count) return out
            offset += page.items.size
        }
        return out
    }

    /**
     * 浏览管线第一步：**删除类方案**（FilterScheme 条件树）命中的文件移入回收站。
     *
     * 与 [cleanBrowse]（标记规则）共用同一套删除收尾：recent LRU 防重复请求、
     * dirRemovals 就地移除、OpLog、目录缓存与媒体库 scan_state 作废。
     * 差别只在命中来源——条件树（正则/大小/类型）不是精确匹配，没有 per-rule 命中
     * 计数（addHits 是标记规则的淘汰信号）；[label] 进 OpLog 原因字段，指认删除来源。
     */
    suspend fun deleteBatchByFilter(
        parentCid: String,
        parentName: String?,
        victims: List<FileItem>,
        label: String,
    ): Int {
        if (victims.isEmpty() || parentCid.isBlank()) return 0
        val ids = victims.mapNotNull { it.fid?.takeIf(String::isNotBlank) }.distinct()
        if (ids.isEmpty()) return 0
        remember(ids)
        val resp = runCatching {
            api.deleteFiles(ids.joinToString(","), parentId = parentCid)
        }.onFailure { Log.w(TAG, "删除规则批量删除失败（${ids.size} 项，目录 $parentCid）", it) }.getOrNull() ?: return 0
        if (!resp.envOk()) {
            Log.w(TAG, "删除规则删除被拒：${resp.envMsg() ?: "未知错误"}（${ids.size} 项，目录 $parentCid）")
            return 0
        }
        val names = victims.map { it.fn }.toHashSet()
        // 用 tryEmit：清扫是后台流程，不能因为没人在收广播就挂住
        dirRemovals.tryEmit(mapOf(parentCid to names))
        // 文件页没开着时上面的广播没人收，缓存必须自己作废
        runCatching { invalidateDirCache(parentCid) }
        // 操作记录只是历史展示，写失败不能影响已经完成的删除
        runCatching {
            opLog?.log(
                OpType.DELETE,
                if (victims.size == 1) victims[0].fn else "${victims[0].fn} 等 ${victims.size} 项",
                label,
                parentCid,
                parentName,
            )
        }
        runCatching { invalidateScanState(parentCid) }
        Log.i(TAG, "删除规则已清理 ${ids.size} 个文件（目录 $parentCid，$label）")
        return ids.size
    }

    /** 标记规则的删除落点：泛化批次之上补一笔 per-rule 命中计数（删除成功才算，淘汰用） */
    private suspend fun deleteBatch(
        parentCid: String,
        parentName: String?,
        victims: List<Pair<FileItem, GarbageRule>>,
    ): Int {
        val n = deleteBatchByFilter(parentCid, parentName, victims.map { it.first }, label = "垃圾文件自动清理")
        if (n > 0) {
            // 命中计数：**删除成功才算**（淘汰策略按"命中低且时间久"挑牺牲者，见 GarbageRules.addRules）。
            // 一次清掉 N 个文件 = 对应规则 +N。写失败不影响已完成的删除。
            runCatching { rules.addHits(victims.map { it.second.name }) }
        }
        return n
    }

    private fun isRecent(fid: String): Boolean = synchronized(recentLock) {
        val at = recent[fid] ?: return false
        if (System.currentTimeMillis() - at <= RECENT_TTL_MS) return true
        recent.remove(fid)
        false
    }

    private fun remember(ids: List<String>) = synchronized(recentLock) {
        val now = System.currentTimeMillis()
        ids.forEach { recent[it] = now }
    }

    private data class DirRef(val cid: String, val name: String?)

    private companion object {
        const val TAG = "Garbage"
        const val PAGE_LIMIT = 1150
        const val MAX_PAGES_PER_DIR = 20
        const val MAX_DEPTH = 6
        const val MAX_ENTRIES = 3000
        const val RECENT_TTL_MS = 10 * 60 * 1000L
    }
}
