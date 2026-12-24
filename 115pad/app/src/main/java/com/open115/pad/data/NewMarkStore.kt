package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

private val Context.newMarkDataStore by preferencesDataStore(name = "newmark")

/**
 * 新入库红点标记的状态存储（设置「新入库红点标记」开才参与工作）。
 *
 * 两份数据，都以**目录 cid** 为单位：
 *  - snapshot：上次列目录时见到的 文件名→upt 基线（JSON 存 DataStore）——
 *    下一次列目录时不在基线里的（新出现/upt 变了）就是"新入库"；
 *  - marks：当前还亮着红点的文件名集合（内存 StateFlow + DataStore 持久，跨会话有效）。
 *
 * 规则（对齐用户要求）：
 *  - 打开 / 复制 / 移动 后消点（删除/移走条目随列表同步自然消失）；
 *  - 文件夹只标文件夹本身：新文件夹内部第一次列出就当作基线，不逐个标；
 *  - 默认关闭：关闭时不做任何对比与写入，已亮的红点不展示也不清除。
 */
class NewMarkStore(private val context: Context, private val scope: CoroutineScope) {

    private val dataStore = context.newMarkDataStore
    private val json = Json { ignoreUnknownKeys = true }

    /** cid → 当前亮红点的文件名集合（内存镜像，DataStore 持久） */
    private val _marks = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val marks: StateFlow<Map<String, Set<String>>> = _marks.asStateFlow()

    /** 媒体库：当前亮红点的 mediaKey 集合（海报墙卡片/详情联动） */
    private val _mediaNew = MutableStateFlow<Set<String>>(emptySet())
    val mediaNew: StateFlow<Set<String>> = _mediaNew.asStateFlow()

    init {
        // 冷启动恢复：扫描所有 newmark_marks_* 键（快照不必恢复进内存，用的时候现读）
        scope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = dataStore.data.first()
                val restored = mutableMapOf<String, Set<String>>()
                for ((key, value) in prefs.asMap()) {
                    if (!key.name.startsWith(PREFIX_MARKS)) continue
                    runCatching {
                        restored[key.name.removePrefix(PREFIX_MARKS)] =
                            json.decodeFromString<List<String>>(value as String).toSet()
                    }
                }
                _marks.value = restored
                // 媒体库红点集一并恢复
                prefs[KEY_MEDIA_NEW]?.let { raw ->
                    runCatching { _mediaNew.value = json.decodeFromString<Set<String>>(raw) }
                }
            }
        }
    }

    /** 某目录当前亮红点的文件名集合 */
    fun marksFor(cid: String): Set<String> = _marks.value[cid] ?: emptySet()

    /**
     * 目录列表落地时对比：不在基线里的条目标红并入 marks，然后以本次列表更新基线。
     * [computeArrivals] = false（分页追加/缓存回填）只更新基线不标新——
     * 翻页本来就是把一直在那里的内容翻出来，不算"新入库"。
     */
    suspend fun syncDir(cid: String, items: List<FileItem>, computeArrivals: Boolean) {
        if (items.isEmpty()) return
        val current = items.associate { it.fn to it.upt }
        val snap = readSnapshot(cid)

        if (computeArrivals && snap.isNotEmpty()) {
            val arrivals = current.filter { (fn, upt) -> snap[fn] != upt }.keys
            if (arrivals.isNotEmpty()) {
                setMarks(cid, marksFor(cid) + arrivals)
            }
        }
        writeSnapshot(cid, current)
        // 清掉已经不在列表里的红点（被移走/删除的条目）
        val pruned = marksFor(cid).intersect(current.keys)
        setMarks(cid, pruned)
    }

    /** 打开/复制/移动后消点 */
    suspend fun clear(cid: String, fn: String) {
        setMarks(cid, marksFor(cid) - fn)
    }

    /**
     * 媒体库：海报墙整库落地。首次 = 基线（已有影片不标，对齐"开关打开后已存在的不标"）；
     * 之后新出现的 mediaKey 标红（扫描/上传新入库的影片）。红点在详情打开后消除（[clearMovie]）。
     */
    suspend fun syncWall(libId: Long, keys: List<String>) {
        if (keys.isEmpty()) return
        val seen = readSet(KEY_MEDIA_SEEN)
        val baselineKey = baselineKey(libId)
        val baselined = dataStore.data.first()[baselineKey] == true
        if (!baselined) {
            writeSet(KEY_MEDIA_SEEN, seen + keys.toSet())
            dataStore.edit { it[baselineKey] = true }
            return
        }
        val arrivals = keys.filter { it !in seen }
        if (arrivals.isNotEmpty()) {
            writeSet(KEY_MEDIA_SEEN, seen + arrivals.toSet())
            val newSet = readSet(KEY_MEDIA_NEW) + arrivals.toSet()
            writeSet(KEY_MEDIA_NEW, newSet)
            _mediaNew.value = newSet
        } else {
            _mediaNew.value = readSet(KEY_MEDIA_NEW)
        }
    }

    /** 媒体库：其他表面（首页横排/搜索/作品页）见过的键并入 seen（不标新），返回当前红点集 */
    suspend fun syncSeen(keys: List<String>): Set<String> {
        if (keys.isEmpty()) return mediaNew.value
        val seen = readSet(KEY_MEDIA_SEEN)
        writeSet(KEY_MEDIA_SEEN, seen + keys.toSet())
        return mediaNew.value
    }

    /** 媒体库：打开详情后消点（开关关时集合本来就空，等于空操作） */
    suspend fun clearMovie(key: String) {
        if (key !in mediaNew.value) return
        val newSet = mediaNew.value - key
        writeSet(KEY_MEDIA_NEW, newSet)
        _mediaNew.value = newSet
    }

    private suspend fun readSet(key: Preferences.Key<String>): Set<String> =
        runCatching {
            dataStore.data.first()[key]
                ?.let { json.decodeFromString<Set<String>>(it) }
                ?: emptySet()
        }.getOrDefault(emptySet())

    private suspend fun writeSet(key: Preferences.Key<String>, set: Set<String>) {
        dataStore.edit { it[key] = json.encodeToString(set.toList()) }
    }

    private fun setMarks(cid: String, set: Set<String>) {
        _marks.value = _marks.value + (cid to set)
        scope.launch(Dispatchers.IO) {
            dataStore.edit { it[stringPreferencesKey(PREFIX_MARKS + cid)] = json.encodeToString(set.toList()) }
        }
    }

    private suspend fun readSnapshot(cid: String): Map<String, Long> =
        runCatching {
            val raw = dataStore.data.first()[stringPreferencesKey(PREFIX_SNAP + cid)]
                ?: return emptyMap()
            json.decodeFromString<Map<String, Long>>(raw)
        }.getOrDefault(emptyMap())

    private suspend fun writeSnapshot(cid: String, map: Map<String, Long>) {
        // 上限兜底：超长目录只记最新的 2000 条（按 upt 降序），防止 DataStore 无限膨胀
        val capped = map.entries.sortedByDescending { it.value }.take(2000).associate { it.toPair() }
        dataStore.edit {
            it[stringPreferencesKey(PREFIX_SNAP + cid)] = json.encodeToString(capped)
        }
    }

    private companion object {
        const val PREFIX_SNAP = "newmark_snap_"
        const val PREFIX_MARKS = "newmark_marks_"
        val KEY_MEDIA_SEEN = stringPreferencesKey("media_seen")
        val KEY_MEDIA_NEW = stringPreferencesKey("media_new")
        fun baselineKey(libId: Long) = booleanPreferencesKey("media_baseline_$libId")
    }
}
