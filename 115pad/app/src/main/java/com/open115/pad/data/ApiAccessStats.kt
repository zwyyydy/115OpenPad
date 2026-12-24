package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.apiAccessStatsDataStore by preferencesDataStore(name = "api_access_stats")

/** 某一类接口在三个时间窗内的调用次数 */
@Serializable
data class ApiWindowCounts(val m1: Int, val m30: Int, val m60: Int)

/** 命中「当前已达访问上限」时留下的现场 */
@Serializable
data class ApiLimitSnapshot(
    val at: Long,
    /** 是哪一类接口返回的上限提示 */
    val trigger: String,
    /** 服务端原文（截断，避免把整份响应写进去） */
    val message: String,
    /** 触发那一刻各接口的窗口计数 */
    val counts: Map<String, ApiWindowCounts>,
)

/**
 * 115 API 访问统计（实验室）。
 *
 * 只统计 proapi.115.com 的 `/open/` 路径调用：日常操作的限速 client 与媒体库扫描的
 * 不限速 client 都会挂 [ApiAccessStatsInterceptor]，但 auth / qrcode / 图片 CDN
 * 这些域名不吃这套频控，直接忽略。
 *
 * 时间窗是**滚动**的：只保留最近 60 分钟的时间戳，1/30/60 分钟都从同一份事件里现算，
 * 不做三份独立计数器（那样一跨窗口边界就会对不上）。
 */
class ApiAccessStats(
    private val context: Context,
    appPrefs: AppPrefs,
    private val scope: CoroutineScope,
) {
    private val dataStore = context.apiAccessStatsDataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    /** 每类接口最近 60 分钟的请求时间戳 */
    private val events = mutableMapOf<String, MutableList<Long>>()

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** 每秒递增一次：界面靠它重组读数（请求本身可能很密，不按请求发状态） */
    private val _tick = MutableStateFlow(0L)
    val tick: StateFlow<Long> = _tick.asStateFlow()

    private val _snapshots = MutableStateFlow<List<ApiLimitSnapshot>>(emptyList())
    val snapshots: StateFlow<List<ApiLimitSnapshot>> = _snapshots.asStateFlow()

    init {
        appPrefs.apiAccessStatsEnabled
            .onEach { _enabled.value = it }
            .launchIn(scope)

        scope.launch(Dispatchers.IO) {
            runCatching {
                dataStore.data.first()[KEY_SNAPSHOTS]
                    ?.let { json.decodeFromString<List<ApiLimitSnapshot>>(it) }
                    ?.let { _snapshots.value = it.take(MAX_SNAPSHOTS) }
            }
            while (true) {
                delay(1000)
                // 关着的时候连清理都不做，只保留一个空转的秒表（打开后最多 1 秒就开始有读数）
                if (!_enabled.value) continue
                synchronized(lock) { pruneLocked(System.currentTimeMillis()) }
                _tick.value += 1
            }
        }
    }

    /** 记一次调用；开关关时这里是零成本的直接返回 */
    fun record(type: String) {
        if (!_enabled.value) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            events.getOrPut(type) { ArrayList() }.add(now)
            if (events.size > MAX_TYPES) {
                // 类型暴增说明映射规则漏了，保住有数据的前 MAX_TYPES 类即可
                val keep = events.entries.sortedByDescending { it.value.size }.take(MAX_TYPES)
                events.clear()
                keep.forEach { events[it.key] = it.value }
            }
            // 不在每次请求里清理：清理是 O(事件数)，放到每秒一次的 tick 里做。
            // 这样开着统计时，请求路径上只剩"往 list 末尾 add 一个 Long"。
        }
    }

    /**
     * 命中上限：把当前窗口计数连同触发接口、服务端原文存下来。
     * **不去重**：每一次「当前已达访问上限」都单独留一条，连续命中也要能看出当时的计数曲线。
     */
    fun captureLimit(type: String, body: String) {
        if (!_enabled.value) return
        val now = System.currentTimeMillis()
        val counts = synchronized(lock) { countsNowLocked(now) }
        val msg = body.trim().take(200)
        synchronized(lock) {
            _snapshots.value = (listOf(
                ApiLimitSnapshot(at = now, trigger = type, message = msg, counts = counts)
            ) + _snapshots.value).take(MAX_SNAPSHOTS)
        }
        scope.launch(Dispatchers.IO) {
            runCatching { dataStore.edit { it[KEY_SNAPSHOTS] = json.encodeToString(_snapshots.value) } }
        }
    }

    /** 清空统计与历史快照（设置页的「清空」按钮） */
    fun clear() {
        synchronized(lock) { events.clear() }
        _snapshots.value = emptyList()
        scope.launch(Dispatchers.IO) {
            runCatching { dataStore.edit { it.remove(KEY_SNAPSHOTS) } }
        }
    }

    /** 实时摘要：按 60 分钟次数降序，最多 8 类 */
    fun summaryText(): String {
        val now = System.currentTimeMillis()
        val rows = synchronized(lock) { countsNowLocked(now) }
            .toList()
            .filter { it.second.m60 > 0 }
            .sortedByDescending { it.second.m60 }
            .take(8)
        if (rows.isEmpty()) return "还没有记录。打开开关后，115 接口的每次调用都会计入。"
        return rows.joinToString("\n") { (type, c) ->
            "$type  1m ${c.m1} / 30m ${c.m30} / 60m ${c.m60}"
        }
    }

    /**
     * 所有上限现场的可读文本：每次命中都单独一条，带时间、触发接口和当时的三窗计数。
     * 全部记录已持久化；这里只限制单屏展示条数，避免设置页被几百行撑爆。
     */
    fun snapshotListText(maxRows: Int = 20): String {
        val list = _snapshots.value
        if (list.isEmpty()) {
            return "暂未捕获「当前已达访问上限」。命中后会自动记录当时的分类计数。"
        }
        val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
        val shown = list.take(maxRows)
        return buildString {
            append("共 ${list.size} 次触发，全部已持久化；最近 ${shown.size} 次：")
            append("\n（每条格式：时间 · 接口 · 各类型 1m/30m/60m）")
            shown.forEach { s ->
                val rows = s.counts.toList().filter { it.second.m60 > 0 }
                    .sortedByDescending { it.second.m60 }.take(6)
                    .joinToString("；") { (type, c) -> "$type ${c.m1}/${c.m30}/${c.m60}" }
                append("\n${fmt.format(Date(s.at))} · ${s.trigger} · $rows")
            }
            if (list.size > shown.size) {
                append("\n……更早的 ${list.size - shown.size} 次仍在存档中")
            }
        }
    }

    /** 调用方持有锁时调用；时间戳只追加不重排，用二分找窗口起点，避免每次从头 count */
    private fun countsNowLocked(now: Long): Map<String, ApiWindowCounts> =
        events.mapValues { (_, ts) ->
            ApiWindowCounts(
                m1 = countAfter(ts, now - 60_000L),
                m30 = countAfter(ts, now - 30 * 60_000L),
                m60 = countAfter(ts, now - 60 * 60_000L),
            )
        }

    private fun countAfter(ts: List<Long>, cutoff: Long): Int {
        var lo = 0
        var hi = ts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (ts[mid] > cutoff) hi = mid else lo = mid + 1
        }
        return ts.size - lo
    }

    private fun pruneLocked(now: Long) {
        val cutoff = now - 60 * 60_000L
        events.values.forEach { it.removeAll { t -> t < cutoff } }
        events.entries.removeIf { it.value.isEmpty() }
    }

    companion object {
        private const val MAX_TYPES = 64
        /** 上限现场保留条数：每次触发都存，500 条足够攒出规律，又不至于把 DataStore 撑爆 */
        private const val MAX_SNAPSHOTS = 500
        private val KEY_SNAPSHOTS = stringPreferencesKey("limit_snapshots")

        /** 把 URL 归一成接口类型；非 proapi/open 路径返回 null（不统计） */
        fun typeOf(url: HttpUrl): String? {
            if (url.host != "proapi.115.com") return null
            val path = url.encodedPath
            if (!path.startsWith("/open/")) return null
            return when (path) {
                "/open/ufile/files" -> "列目录"
                "/open/ufile/search" -> "搜索"
                "/open/ufile/downurl" -> "下载直链"
                "/open/video/play" -> "播放地址"
                "/open/video/subtitle" -> "字幕"
                "/open/video/history" -> "播放记录"
                "/open/user/info" -> "用户信息"
                "/open/folder/add", "/open/ufile/update", "/open/ufile/move",
                "/open/ufile/copy", "/open/ufile/delete" -> "文件写操作"
                "/open/rb/list", "/open/rb/revert", "/open/rb/del" -> "回收站"
                else -> when {
                    path.startsWith("/open/offline/") -> "离线任务"
                    path.startsWith("/open/upload/") -> "上传"
                    else -> path.removePrefix("/open/")
                }
            }
        }
    }
}

/**
 * 挂在 API 用的 OkHttp client 上：请求前计数，响应后看是不是撞了上限。
 * peekBody 不消费原 body，Retrofit / RawParsers 照常读到完整响应。
 */
class ApiAccessStatsInterceptor(private val stats: ApiAccessStats) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val type = stats.enabled.value.let { on -> if (on) ApiAccessStats.typeOf(request.url) else null }
        if (type == null) return chain.proceed(request)

        stats.record(type)
        val response = chain.proceed(request)
        runCatching {
            val body = response.peekBody(64 * 1024).string()
            if (body.contains("当前已达访问上限") || body.contains("访问上限")) {
                stats.captureLimit(type, body)
            }
        }
        return response
    }
}
