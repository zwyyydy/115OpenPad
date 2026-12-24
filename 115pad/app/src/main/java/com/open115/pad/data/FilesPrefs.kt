package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.filesDataStore by preferencesDataStore(name = "files")

/** 一套文件排序规则：排序字段 + 升/降序 + 文件夹优先 */
data class SortRule(
    val order: String = "file_name",
    val asc: Int = 1,
    val folderFirst: Boolean = true,
)

/** 解析结果：最终生效的规则，以及它来自哪个目录的单独设置（null = 默认规则） */
data class ResolvedSort(
    val rule: SortRule,
    val ownerCid: String?,
)

/**
 * 按目录链解析排序规则：**从当前目录往上找最近的显式设置**（当前目录 > 父目录 > … > 根目录），
 * 整条链上都没设置过才用 [default]。子目录因此默认继承父目录的规则，自己改过就覆盖。
 */
fun resolveDirSort(
    chain: List<String>,
    overrides: Map<String, SortRule>,
    default: SortRule = SortRule(),
): ResolvedSort {
    for (cid in chain.asReversed()) {
        overrides[cid]?.let { return ResolvedSort(it, cid) }
    }
    return ResolvedSort(default, null)
}

/** 目录排序覆盖的持久化编码：`cid|order|asc|folderFirst` */
internal fun encodeSortRule(cid: String, rule: SortRule): String =
    "$cid|${rule.order}|${rule.asc}|${if (rule.folderFirst) 1 else 0}"

/** 解码一条排序覆盖；格式不对/非法值返回 null（坏数据忽略，不让整份设置失效） */
internal fun decodeSortRule(raw: String): Pair<String, SortRule>? {
    val parts = raw.split('|')
    if (parts.size != 4) return null
    val cid = parts[0].takeIf { it.isNotBlank() } ?: return null
    val order = parts[1].takeIf { it.isNotBlank() } ?: return null
    val asc = parts[2].toIntOrNull()?.coerceIn(0, 1) ?: return null
    val folderFirst = when (parts[3]) {
        "1", "true" -> true
        "0", "false" -> false
        else -> return null
    }
    return cid to SortRule(order, asc, folderFirst)
}

/** 文件页状态记忆：排序、视图、筛选 */
class FilesPrefs(private val context: Context) {

    /**
     * 每个目录单独设置的排序规则（cid → 规则）。**没有条目的目录 = 继承父目录 / 默认规则**。
     * 旧版的全局排序在 [migrateSortToRoot] 里迁成根目录（cid "0"）的规则。
     */
    val sortByDir: Flow<Map<String, SortRule>> = context.filesDataStore.data.map { p ->
        p[KEY_SORT_BY_DIR].orEmpty().mapNotNull { decodeSortRule(it) }.toMap()
    }

    /**
     * 视图模式：0=列表 1=小图标 2=大图标。
     * 旧存档是布尔 grid_mode（true=图标），首次读取时迁移成对应的三态值；
     * 一旦写过新键就不再看旧键。
     */
    val viewMode: Flow<Int> = context.filesDataStore.data.map {
        it[KEY_VIEW] ?: if (it[KEY_GRID] == false) 0 else 1
    }
    val typeFilter: Flow<Int> = context.filesDataStore.data.map { it[KEY_TYPE] ?: -1 } // -1 = 全部
    val starOnly: Flow<Boolean> = context.filesDataStore.data.map { it[KEY_STAR] ?: false }

    /** 双面板模式（类 MT 管理器，跨栏快速移动）：记住开关，重启恢复 */
    val dualPane: Flow<Boolean> = context.filesDataStore.data.map { it[KEY_DUAL] ?: false }

    /** 列表里视频行下面那条宽幅预览条（按片长抓的 2~10 帧）。默认开 */
    val videoStrip: Flow<Boolean> = context.filesDataStore.data.map { it[KEY_VIDEO_STRIP] ?: true }

    /** 新入库红点标记（默认关）：列表里给新出现的文件/夹加红点，打开/复制/移动后消失 */
    val newMarkEnabled: Flow<Boolean> = context.filesDataStore.data.map { it[KEY_NEW_MARK] ?: false }
    /**
     * 云解压的目标目录（cid + 目录名）。**空 cid = 没设过**，那时按"解压到当前所在目录"走。
     *
     * 只记 cid + 名字、不记整条面包屑：选择器从**当前所在目录**起步就够了，
     * 没必要为了"上次在哪个目录里点的"在 prefs 里存一份路径快照。
     */
    val unzipToCid: Flow<String> = context.filesDataStore.data.map { it[KEY_UNZIP_CID] ?: "" }
    val unzipToName: Flow<String> = context.filesDataStore.data.map { it[KEY_UNZIP_NAME] ?: "" }

    /**
     * 记住的解压密码（空 = 没记住；加密压缩包用）。
     *
     * ⚠️ 明文存在 DataStore 里，与 115 cookie 同一级别（只需设备可读）。
     * 界面上**永远不要**把它回填到输入框或显示出来，只在"要不要带密码试一次"时用。
     */
    val unzipSecret: Flow<String> = context.filesDataStore.data.map { it[KEY_UNZIP_SECRET] ?: "" }

    /** 视频替换（实验室开关，默认关）：文件页多选栏出现「替换」，把选中的新源换进媒体库对应影片 */
    val videoReplaceEnabled: Flow<Boolean> = context.filesDataStore.data.map { it[KEY_VIDEO_REPLACE] ?: false }

    /** 替换时写入 nfo 的自定义标签（逗号/顿号/换行分隔，与文件名自动派生的画质标签叠加） */
    val videoReplaceTags: Flow<String> = context.filesDataStore.data.map { it[KEY_VIDEO_REPLACE_TAGS] ?: "" }

    /**
     * 旧版所有目录共用一套排序（KEY_ORDER / KEY_ASC / KEY_FOLDER_FIRST）。
     * 首次升级后把它迁成根目录（cid "0"）的排序规则：根目录保留用户原来的选择，所有子目录默认继承；
     * KEY_SORT_BY_DIR 一旦写过（哪怕是空集合）就不再迁移，避免用户清空设置后又被旧值顶回来。
     */
    suspend fun migrateSortToRoot() = context.filesDataStore.edit { p ->
        if (KEY_SORT_BY_DIR in p) return@edit
        val rule = SortRule(
            order = p[KEY_ORDER] ?: "file_name",
            asc = (p[KEY_ASC] ?: 1).coerceIn(0, 1),
            folderFirst = p[KEY_FOLDER_FIRST] ?: true,
        )
        // 旧值就是默认规则时不写根覆盖：菜单里显示「默认排序」，也少一条无意义的持久化
        p[KEY_SORT_BY_DIR] = if (rule == SortRule()) emptySet() else setOf(encodeSortRule(ROOT_CID, rule))
    }

    /** 给某个目录写入单独排序规则（该目录及未覆盖的下级目录生效） */
    suspend fun setSortRule(cid: String, rule: SortRule) = context.filesDataStore.edit { p ->
        val cur = p[KEY_SORT_BY_DIR].orEmpty()
        p[KEY_SORT_BY_DIR] = (cur.filterNot { it.substringBefore('|') == cid } + encodeSortRule(cid, rule)).toSet()
    }

    suspend fun setViewMode(v: Int) = context.filesDataStore.edit { it[KEY_VIEW] = v }
    suspend fun setTypeFilter(v: Int?) = context.filesDataStore.edit { it[KEY_TYPE] = v ?: -1 }
    suspend fun setStarOnly(v: Boolean) = context.filesDataStore.edit { it[KEY_STAR] = v }
    suspend fun setDualPane(v: Boolean) = context.filesDataStore.edit { it[KEY_DUAL] = v }
    suspend fun setVideoStrip(v: Boolean) = context.filesDataStore.edit { it[KEY_VIDEO_STRIP] = v }
    suspend fun setNewMarkEnabled(v: Boolean) = context.filesDataStore.edit { it[KEY_NEW_MARK] = v }
    suspend fun setVideoReplaceEnabled(v: Boolean) = context.filesDataStore.edit { it[KEY_VIDEO_REPLACE] = v }
    suspend fun setVideoReplaceTags(v: String) = context.filesDataStore.edit { it[KEY_VIDEO_REPLACE_TAGS] = v }

    /** 设定云解压的目标目录（以后每次云解压都用它，直到改或清） */
    suspend fun setUnzipTarget(cid: String, name: String) = context.filesDataStore.edit {
        it[KEY_UNZIP_CID] = cid
        it[KEY_UNZIP_NAME] = name
    }

    /** 清掉固定目标：回到"解压到当前所在目录" */
    suspend fun clearUnzipTarget() = context.filesDataStore.edit {
        it.remove(KEY_UNZIP_CID)
        it.remove(KEY_UNZIP_NAME)
    }

    /** 记住解压密码（弹窗里勾了「记住这个密码」才调） */
    suspend fun setUnzipSecret(v: String) = context.filesDataStore.edit { it[KEY_UNZIP_SECRET] = v }

    /** 忘掉记住的解压密码 */
    suspend fun clearUnzipSecret() = context.filesDataStore.edit { it.remove(KEY_UNZIP_SECRET) }

    private companion object {
        const val ROOT_CID = "0"
        val KEY_SORT_BY_DIR = stringSetPreferencesKey("sort_by_dir")
        // 旧版全局排序键：只在首次迁移时读取，不再写入
        val KEY_ORDER = stringPreferencesKey("order")
        val KEY_ASC = intPreferencesKey("asc")
        val KEY_GRID = booleanPreferencesKey("grid_mode") // 旧键：只为迁移读取，不再写入
        val KEY_VIEW = intPreferencesKey("view_mode")
        val KEY_TYPE = intPreferencesKey("type_filter")
        val KEY_STAR = booleanPreferencesKey("star_only")
        val KEY_FOLDER_FIRST = booleanPreferencesKey("folder_first")
        val KEY_DUAL = booleanPreferencesKey("dual_pane")
        val KEY_VIDEO_STRIP = booleanPreferencesKey("video_strip")
        val KEY_NEW_MARK = booleanPreferencesKey("new_mark_enabled")
        val KEY_VIDEO_REPLACE = booleanPreferencesKey("video_replace_enabled")
        val KEY_VIDEO_REPLACE_TAGS = stringPreferencesKey("video_replace_tags")
        val KEY_UNZIP_CID = stringPreferencesKey("unzip_to_cid")
        val KEY_UNZIP_NAME = stringPreferencesKey("unzip_to_name")
        val KEY_UNZIP_SECRET = stringPreferencesKey("unzip_secret")
    }
}
