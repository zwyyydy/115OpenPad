package com.open115.pad.data

import com.open115.pad.util.AppLog as Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 云下载产物巡检：App 进程存活期间每 2 分钟看一次任务列表，把**标记之后完成**的任务
 * 交给 [GarbageSweeper] 清理产物。
 *
 * 不常驻前台服务（用户确认的取舍）：App 被杀就停，下次打开后接着巡检，延迟最多 2 分钟。
 * 没有规则时连任务列表都不拉 —— 这个功能在没配规则时是零开销。
 */
class OfflineGarbageWatcher(
    private val api: OpenApi,
    private val rules: GarbageRules,
    private val sweeper: GarbageSweeper,
    private val scope: CoroutineScope,
) {

    private var job: Job? = null

    /** 失败重试计数（只在内存里，成功/放弃后清掉；登录态切换可能跨线程清空） */
    private val attempts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            // 先避让一会儿：登录/启动那一波还有扫描、备份、同步在抢频控额度
            delay(START_DELAY_MS)
            while (isActive) {
                runCatching { tick() }
                    .onFailure { Log.w(TAG, "检查云下载产物失败（下轮重试）", it) }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        attempts.clear()
    }

    private suspend fun tick() {
        if (!rules.offlineWatch.value) return
        if (rules.rules.value.isEmpty()) return
        // 只处理最早一条规则**标记之后**完成的任务：标记前的历史任务不翻旧账
        val earliest = rules.earliestAt() ?: return
        val page = parseOfflineTasks(api.offlineTasks(page = 1))
        for (task in page.tasks) {
            if (task.status != 2) continue
            if (task.lastUpdate <= 0) continue
            // lastUpdate 是秒；留 60 秒余量，避免"刚标记、任务同一秒完成"被卡掉
            if (task.lastUpdate * 1000 < earliest - 60_000L) continue
            val key = taskKey(task)
            if (rules.isProcessed(key)) continue
            val n = runCatching { sweeper.sweepOfflineTask(task) }
                .onFailure { Log.w(TAG, "清理云下载任务「${task.name}」失败：${it.message}") }
                .getOrNull()
            if (n != null) {
                rules.markProcessed(key)
                attempts.remove(key)
                if (n > 0) Log.i(TAG, "云下载任务「${task.name}」清理了 $n 个垃圾文件")
            } else {
                val c = (attempts[key] ?: 0) + 1
                attempts[key] = c
                if (c >= MAX_ATTEMPTS) {
                    // 连续失败多半是任务产物不在预期位置（或被删了），别每轮都重试
                    rules.markProcessed(key)
                    attempts.remove(key)
                    Log.w(TAG, "云下载任务「${task.name}」连续失败 $c 次，跳过不再重试")
                }
            }
        }
    }

    private fun taskKey(task: OfflineTask): String =
        task.infoHash.takeIf { it.isNotBlank() } ?: "${task.fileId ?: ""}|${task.name ?: ""}"

    private companion object {
        const val TAG = "Garbage"
        const val START_DELAY_MS = 30_000L
        const val POLL_INTERVAL_MS = 120_000L
        const val MAX_ATTEMPTS = 3
    }
}
