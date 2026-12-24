package com.open115.pad.data

import com.open115.pad.util.AppLog as Log
import kotlinx.serialization.json.JsonObject

/**
 * 撤销垃圾规则：删掉规则，并把回收站里**同名**的文件还原。
 *
 * 不记录"每条规则删过哪些文件"：有些文件可能已经被彻底删除，记了也对不上；
 * 撤销时直接按规则名（就是标记时选中的文件名）去回收站找同名条目，能还原多少还原多少。
 * 回收站条目没有 sha1，所以哈希规则也只能按名字还原。
 */
class GarbageRestore(
    private val api: OpenApi,
    private val rules: GarbageRules,
    /** 还原后作废目录列表缓存：文件页下次进入会重新请求，而不是先显示"还原前"的旧列表 */
    private val invalidateDirCache: (String) -> Unit = {},
) {

    /** 撤销一条规则并把回收站里的同名文件还原，返回给用户看的提示语 */
    suspend fun undoRule(ruleName: String): String {
        // 先撤规则：后面拉回收站/还原期间，规则不会继续删同名文件
        rules.removeRule(ruleName)
        val all = try {
            listRecycle()
        } catch (e: Exception) {
            Log.w(TAG, "撤销「$ruleName」：读取回收站失败", e)
            return "已撤销「$ruleName」，但读取回收站失败：${e.message ?: "网络异常"}"
        }
        val matches = all.filter { it.name.equals(ruleName, ignoreCase = true) }
        if (matches.isEmpty()) return "已撤销「$ruleName」，回收站里没有同名文件"

        var restored = 0
        matches.chunked(50).forEach { batch ->
            val resp = runCatching {
                api.recycleRevert(batch.joinToString(",") { it.id })
            }.onFailure { Log.w(TAG, "撤销「$ruleName」：还原请求失败", it) }.getOrNull()
            if (resp != null && resp.envOk()) {
                restored += batch.size
                batch.mapNotNull { it.cid }.toSet().forEach { cid ->
                    runCatching { invalidateDirCache(cid) }
                }
            } else {
                Log.w(TAG, "撤销「$ruleName」：rb/revert 被拒绝（${resp?.envMsg() ?: "网络异常"}）")
            }
        }

        val failed = matches.size - restored
        return buildString {
            append("已撤销「$ruleName」")
            if (restored > 0) append("，已从回收站还原 $restored 个同名文件") else append("，还原失败")
            if (failed > 0) append("；$failed 个还原失败，可到回收站手动还原")
        }
    }

    /** 拉全回收站列表（上限 [MAX_RECYCLE_SCAN] 条，防止超大回收站把一次撤销拖死） */
    private suspend fun listRecycle(): List<RecycleItem> {
        val out = mutableListOf<RecycleItem>()
        var offset = 0
        while (offset < MAX_RECYCLE_SCAN) {
            val root = api.recycleList(limit = 200, offset = offset)
            if (!root.envOk()) throw IllegalStateException(root.envMsg() ?: "回收站列表失败")
            val items = parseRecycleList(root.envData() ?: JsonObject(emptyMap()))
            out += items
            if (items.size < 200) break
            offset += items.size
        }
        return out
    }

    private companion object {
        const val TAG = "Garbage"
        const val MAX_RECYCLE_SCAN = 5000
    }
}
