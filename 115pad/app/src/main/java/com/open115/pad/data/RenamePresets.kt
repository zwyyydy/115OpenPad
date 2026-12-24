package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.open115.pad.ui.files.RenameConfig
import com.open115.pad.ui.files.brief
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.renamePresetsDataStore by preferencesDataStore(name = "rename_presets")

/** 规则上限。规则是手动建的，几十条绰绰有余；超了淘汰最久没用过的 */
private const val MAX_PRESETS = 60

/**
 * 一条**可复用的重命名规则**（= 面板里那套配置存下来的快照）。
 *
 * 与 [RenameTask] 的区别：任务记的是"这一次要对哪些文件做什么"（fid → 新名字），
 * 规则记的是"怎么算新名字"（模式 + 参数）。同一套规则可以套到任意目录、任意批次上。
 *
 * [aiTemplateId] 单独存：AI 模板选择器在面板里是独立状态（[RenameConfig] 里没有它）。
 * [config] 的 [RenameConfig.manualByFid] 是逐文件数据，保存时已被清空且不入库（见 @Transient）。
 */
@Serializable
data class RenamePreset(
    val id: Long,
    val name: String,
    val config: RenameConfig,
    /** AI 模式用的提示词模板 id（其它模式为空） */
    val aiTemplateId: String = "",
    val createdAt: Long = 0L,
    /** 最近套用时间：列表按它倒序，常用的浮在前面 */
    val usedAt: Long = 0L,
) {
    /** 一行摘要（模式 + 关键参数），让用户不用展开就知道这条规则干什么 */
    val brief: String get() = config.brief()
}

/**
 * 批量重命名规则库的持久化。
 *
 * 读侧是内存 StateFlow、写侧落 DataStore —— 与 [RenameQueue] 同一套做法：
 * 面板要即时反映"刚存完的规则"，走 DataStore 流每次都要等一次磁盘往返。
 *
 * 规则数量是个位数量级，整表序列化成一个字符串存单个 key，比逐字段拆 key 简单可靠。
 */
class RenamePresets(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val lock = Mutex()
    private var loaded = false

    private val _list = MutableStateFlow<List<RenamePreset>>(emptyList())

    /** 按最近使用倒序（没用过的按创建时间），UI 直接照这个顺序铺 chips */
    val list: StateFlow<List<RenamePreset>> = _list.asStateFlow()

    fun snapshot(): List<RenamePreset> = _list.value

    /** 面板进入时先调它：内存表在进程刚起来时是空的 */
    suspend fun ensureLoaded() = lock.withLock { load() }

    /**
     * 保存成规则，返回规则 id。
     *
     * **同名（忽略首尾空白/大小写）视为更新**：用户直觉是"我把这条规则改了"，
     * 而不是列表里多出一条几乎一样的。想并存就换个名字。
     */
    suspend fun save(name: String, config: RenameConfig, aiTemplateId: String = ""): Long {
        val clean = name.trim().ifEmpty { "未命名规则" }.take(40)
        var id = 0L
        mutate { cur ->
            val now = System.currentTimeMillis()
            val same = cur.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            if (same != null) {
                id = same.id
                cur.map {
                    if (it.id == same.id) {
                        it.copy(name = clean, config = config, aiTemplateId = aiTemplateId, usedAt = now)
                    } else it
                }
            } else {
                id = maxOf((cur.maxOfOrNull { p -> p.id } ?: 0L) + 1, now)
                trim(
                    cur + RenamePreset(
                        id = id,
                        name = clean,
                        config = config,
                        aiTemplateId = aiTemplateId,
                        createdAt = now,
                        usedAt = now,
                    ),
                )
            }
        }
        return id
    }

    /** 覆盖某条规则的配置（面板里的「更新规则」） */
    suspend fun update(id: Long, config: RenameConfig, aiTemplateId: String) = mutate { cur ->
        cur.map { if (it.id == id) it.copy(config = config, aiTemplateId = aiTemplateId) else it }
    }

    suspend fun rename(id: Long, name: String) = mutate { cur ->
        val clean = name.trim().ifEmpty { "未命名规则" }.take(40)
        cur.map { if (it.id == id) it.copy(name = clean) else it }
    }

    suspend fun remove(id: Long) = mutate { cur -> cur.filterNot { it.id == id } }

    /** 记一次套用：只动 usedAt，用来排序 */
    suspend fun touch(id: Long) = mutate { cur ->
        val now = System.currentTimeMillis()
        cur.map { if (it.id == id) it.copy(usedAt = now) else it }
    }

    /**
     * 超出上限时丢最久没用的。规则是用户手写的，不做"未使用保护"——
     * 60 条还轮不到的那条，留着也只是列表噪音。
     */
    private fun trim(list: List<RenamePreset>): List<RenamePreset> {
        if (list.size <= MAX_PRESETS) return list
        return list.sortedByDescending { maxOf(it.usedAt, it.createdAt) }.take(MAX_PRESETS)
    }

    private suspend fun load() {
        if (!loaded) {
            _list.value = read()
            loaded = true
        }
    }

    /** 读改写全程持锁：不持锁的话「首次加载」和「刚存的一条」会互相覆盖 */
    private suspend fun mutate(block: (List<RenamePreset>) -> List<RenamePreset>) = lock.withLock {
        load()
        val next = block(_list.value)
        _list.value = next
        context.renamePresetsDataStore.edit { it[KEY_PRESETS] = json.encodeToString(next) }
    }

    private suspend fun read(): List<RenamePreset> = runCatching {
        val raw = context.renamePresetsDataStore.data.first()[KEY_PRESETS]
        raw?.let { json.decodeFromString<List<RenamePreset>>(it) } ?: emptyList()
    }.getOrDefault(emptyList())

    private companion object {
        val KEY_PRESETS = stringPreferencesKey("rename_presets")
    }
}
