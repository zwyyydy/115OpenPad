package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.garbageDataStore by preferencesDataStore(name = "garbage")

/**
 * 一条"广告垃圾文件"规则。
 *
 * [name] 是标记时的完整文件名（含扩展名），匹配时不区分大小写；
 * [sha1] 是标记时 115 列表响应里带的哈希（可能没有），有它就能跨文件名识别同一份内容。
 * [at] 是标记时间（毫秒）：云下载 watcher 只处理这之后完成的任务，避免把历史任务翻出来重扫。
 * [hits] 是**删除成功**的累计命中次数：淘汰时命中低的先走（见 [addRules] 的裁剪）。
 */
@Serializable
data class GarbageRule(
    val name: String,
    val sha1: String? = null,
    val at: Long = 0L,
    val hits: Int = 0,
)

/**
 * 垃圾文件规则的本地存储（DataStore `"garbage"`）。
 *
 * 单独一个 DataStore 而不是塞进 Room：规则是纯配置，量也小（上限 [MAX_RULES] 条），
 * 放这里能直接进 CONFIG 云端备份（见 BackupManager 的白名单），也不牵动媒体库的 DB 版本。
 *
 * 规则/开关在内存里各留一份 StateFlow 快照：浏览目录时的匹配只读快照，
 * 规则为空时零 IO、零请求。
 */
class GarbageRules(private val context: Context, scope: CoroutineScope) {

    private val _rules = MutableStateFlow<List<GarbageRule>>(emptyList())
    val rules: StateFlow<List<GarbageRule>> = _rules.asStateFlow()

    /** 浏览目录时自动清理（默认开） */
    private val _browseClean = MutableStateFlow(true)
    val browseClean: StateFlow<Boolean> = _browseClean.asStateFlow()

    /** 云下载任务完成后自动清理（默认开） */
    private val _offlineWatch = MutableStateFlow(true)
    val offlineWatch: StateFlow<Boolean> = _offlineWatch.asStateFlow()

    private val _processed = MutableStateFlow<Set<String>>(emptySet())

    init {
        scope.launch {
            context.garbageDataStore.data.collect { p ->
                _rules.value = decodeList(p[KEY_RULES])
                _browseClean.value = p[KEY_BROWSE_CLEAN] ?: true
                _offlineWatch.value = p[KEY_OFFLINE_WATCH] ?: true
                _processed.value = decodeList<String>(p[KEY_PROCESSED]).toSet()
            }
        }
    }

    /** 最早一条规则的时间（毫秒）；没有规则返回 null */
    fun earliestAt(): Long? = _rules.value.filter { it.at > 0 }.minOfOrNull { it.at }

    /** 这条云下载任务是否已经处理过（持久化，进程重启后不重复扫） */
    fun isProcessed(key: String): Boolean = key in _processed.value

    /**
     * 批量添加规则。同名（不区分大小写）视为同一规则：更新时间，这次带了哈希就补上。
     * 返回**新增**的条数（重复标记的只更新，不计入）。
     */
    suspend fun addRules(items: List<GarbageRule>): Int {
        if (items.isEmpty()) return 0
        var added = 0
        context.garbageDataStore.edit { p ->
            val old = decodeList<GarbageRule>(p[KEY_RULES]).toMutableList()
            // 名字 → 下标：批量标记时不再对每条都全表 indexOfFirst（旧实现是 O(N×M)）
            val indexByName = HashMap<String, Int>(old.size * 2)
            old.forEachIndexed { i, rule -> indexByName[rule.name.lowercase()] = i }
            for (item in items) {
                val name = item.name.trim()
                if (name.isEmpty()) continue
                val key = name.lowercase()
                val idx = indexByName[key]
                if (idx != null) {
                    old[idx] = old[idx].copy(sha1 = item.sha1 ?: old[idx].sha1, at = item.at)
                } else {
                    indexByName[key] = old.size
                    old += item.copy(name = name)
                    added++
                }
            }
            // 只有超过上限时才排序裁剪：**命中低的先走、同命中里时间久的先走**
            // （compareBy(hits, at) 升序取队尾保留）—— 反复清得到的老广告命中高，不该被
            // "只按时间"把最常命中的规则先忘掉。命中数见 [addHits]，删除成功才 +1。
            val kept = if (old.size > MAX_RULES) {
                old.sortWith(compareBy({ it.hits }, { it.at }))
                old.subList(old.size - MAX_RULES, old.size).toList()
            } else {
                old
            }
            p[KEY_RULES] = Json.encodeToString(kept)
        }
        return added
    }

    suspend fun removeRule(name: String) = context.garbageDataStore.edit { p ->
        val kept = decodeList<GarbageRule>(p[KEY_RULES]).filterNot { it.name.equals(name, ignoreCase = true) }
        p[KEY_RULES] = Json.encodeToString(kept)
    }

    /**
     * 给规则累计命中次数（删除成功时调用，见 GarbageSweeper）。
     * [names] 允许重复：一条规则一次清掉 N 个文件就 +N。
     * 规则可能已被删/被裁，对不上的静默忽略；没有任何变化就不重写存储。
     */
    suspend fun addHits(names: List<String>) {
        if (names.isEmpty()) return
        val counts = HashMap<String, Int>(names.size * 2)
        names.forEach { n -> if (n.isNotBlank()) counts.merge(n.lowercase(), 1, Int::plus) }
        if (counts.isEmpty()) return
        context.garbageDataStore.edit { p ->
            val old = decodeList<GarbageRule>(p[KEY_RULES])
            if (old.isEmpty()) return@edit
            var changed = false
            val updated = old.map { rule ->
                val c = counts[rule.name.lowercase()]
                if (c == null) rule else {
                    changed = true
                    rule.copy(hits = rule.hits + c)
                }
            }
            if (changed) p[KEY_RULES] = Json.encodeToString(updated)
        }
    }

    suspend fun clearRules() = context.garbageDataStore.edit { it[KEY_RULES] = "[]" }

    suspend fun setBrowseClean(on: Boolean) = context.garbageDataStore.edit { it[KEY_BROWSE_CLEAN] = on }

    suspend fun setOfflineWatch(on: Boolean) = context.garbageDataStore.edit { it[KEY_OFFLINE_WATCH] = on }

    /** 记下一条已处理的云下载任务（[MAX_PROCESSED] 条封顶，最旧的先丢） */
    suspend fun markProcessed(key: String) = context.garbageDataStore.edit { p ->
        val list = decodeList<String>(p[KEY_PROCESSED]).toMutableList()
        if (key !in list) list += key
        p[KEY_PROCESSED] = Json.encodeToString(list.takeLast(MAX_PROCESSED))
    }

    private inline fun <reified T> decodeList(raw: String?): List<T> =
        raw?.let { runCatching { Json.decodeFromString<List<T>>(it) }.getOrNull() } ?: emptyList()

    private companion object {
        const val MAX_RULES = 10_000
        const val MAX_PROCESSED = 500
        val KEY_RULES = stringPreferencesKey("rules")
        val KEY_BROWSE_CLEAN = booleanPreferencesKey("browse_clean")
        val KEY_OFFLINE_WATCH = booleanPreferencesKey("offline_watch")
        val KEY_PROCESSED = stringPreferencesKey("processed_tasks")
    }
}
