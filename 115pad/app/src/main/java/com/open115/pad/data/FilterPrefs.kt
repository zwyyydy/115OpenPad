package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.filterDataStore by preferencesDataStore(name = "filter")

/**
 * 过滤方案持久化 + 文件页右上角的总开关 + 目录 → 方案的快捷指派。
 *
 * 方案整体序列化成一个 JSON 字符串存 DataStore：
 * 方案数量是"个位数到几十个"量级，整存整取比逐字段拆 key 简单可靠得多。
 * 目录指派（漏斗里"本目录用哪条规则"）单独一个 key，不修改方案本身的绑定目录。
 */
class FilterPrefs(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    /** 全部方案（列表顺序即优先级：同目录命中多个时取靠前的） */
    val schemes: Flow<List<FilterRules.FilterScheme>> = context.filterDataStore.data.map { p ->
        p[KEY_SCHEMES]?.let { raw ->
            runCatching { json.decodeFromString<List<FilterRules.FilterScheme>>(raw) }.getOrNull()
        } ?: emptyList()
    }

    /** 文件页右上角的过滤总开关（跨重启保留） */
    val toggle: Flow<Boolean> = context.filterDataStore.data.map { it[KEY_ENABLED] ?: true }

    /**
     * 目录 → 方案的快捷指派：key = 目录 cid，value = 方案 id 或 [FilterRules.ASSIGN_OFF]。
     *
     * 与方案自带的 `dirs` 是两层：这层是文件页漏斗里"本目录用哪条规则"的选择，
     * 不修改方案本身；删掉一条指派就回到就近继承。子目录未单独指派时按目录链继承。
     */
    val assignments: Flow<Map<String, String>> = context.filterDataStore.data.map { p ->
        decodeAssignments(p[KEY_ASSIGNMENTS])
    }

    suspend fun setSchemes(list: List<FilterRules.FilterScheme>) =
        context.filterDataStore.edit { p ->
            p[KEY_SCHEMES] = json.encodeToString(list)
            // 方案删掉后，指向它的目录指派已经没有意义；顺手剪掉，避免配置越攒越大。
            // 停用（enabled=false）的方案保留指派：重新启用时那个目录还能接着用。
            // ★ 改成「自动删除」的方案也要剪：指派（漏斗）只属于显示规则，删除面
            //   必须显式落在规则页的目录绑定上——残留指派会让人以为漏斗还能管它。
            val ids = list.mapTo(HashSet()) { it.id }
            val deleteIds = list.filter { it.mode == FilterRules.SchemeMode.DELETE }.mapTo(HashSet()) { it.id }
            val old = decodeAssignments(p[KEY_ASSIGNMENTS])
            val kept = old.filterValues { it == FilterRules.ASSIGN_OFF || (it in ids && it !in deleteIds) }
            if (kept.size != old.size) p[KEY_ASSIGNMENTS] = json.encodeToString(kept)
        }

    suspend fun setToggle(v: Boolean) =
        context.filterDataStore.edit { it[KEY_ENABLED] = v }

    /** 把方案指派给一个目录；[schemeId] 传 [FilterRules.ASSIGN_OFF] 表示该目录不应用。 */
    suspend fun assignDir(cid: String, schemeId: String) = context.filterDataStore.edit { p ->
        val map = decodeAssignments(p[KEY_ASSIGNMENTS]).toMutableMap()
        map[cid] = schemeId
        p[KEY_ASSIGNMENTS] = json.encodeToString(map)
    }

    /** 取消一个目录的指派，恢复"就近继承父级 / 全局默认"。 */
    suspend fun clearDirAssignment(cid: String) = context.filterDataStore.edit { p ->
        val map = decodeAssignments(p[KEY_ASSIGNMENTS]).filterKeys { it != cid }
        p[KEY_ASSIGNMENTS] = json.encodeToString(map)
    }

    private fun decodeAssignments(raw: String?): Map<String, String> =
        raw?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }
            ?: emptyMap()

    private companion object {
        val KEY_SCHEMES = stringPreferencesKey("schemes_json")
        val KEY_ENABLED = booleanPreferencesKey("enabled")
        val KEY_ASSIGNMENTS = stringPreferencesKey("dir_assignments_json")
    }
}
