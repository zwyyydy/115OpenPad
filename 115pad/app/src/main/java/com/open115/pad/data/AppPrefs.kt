package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val Context.appDataStore by preferencesDataStore(name = "app")

/**
 * 程序启动后落在哪一页（设置 → 界面显示 → 「启动首页」）。
 *
 * [route] 就是 AppRoot 导航图里的路由名 —— 这里是**唯一**的对应关系来源，
 * AppRoot 别再硬编码 "files"/"media"。
 */
enum class StartPage(val route: String) {
    FILES("files"),
    MEDIA("media"),
    ;

    companion object {
        /**
         * 存的是枚举**名字**不是序号：以后调整枚举顺序/加页面不会把老设置串味
         * （与作品排序 WorksSort 同一套做法）。
         */
        fun fromName(name: String?): StartPage = entries.firstOrNull { it.name == name } ?: FILES
    }
}

/** 外观模式（设置 → 界面显示 → 「外观」）：明亮 / 黑暗 / 跟随系统。媒体库恒暗不受影响 */
enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM,
    ;

    companion object {
        /** 默认明亮：与历版观感一致，黑暗由用户显式开启（SYSTEM 也可能一上来就翻暗） */
        fun fromName(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: LIGHT
    }
}

/**
 * 应用级偏好：目前只有「启动首页」。
 *
 * 单独一个 DataStore 而不是塞进 FilesPrefs —— 它不是文件页的状态（早先误存过
 * 「文件页的记忆」类字段的教训：文件页清筛选不该影响启动行为），
 * 与 player/download/media 几套偏好也是各存各的。
 */
class AppPrefs(private val context: Context) {

    val startPage: Flow<StartPage> = context.appDataStore.data.map { StartPage.fromName(it[KEY_START_PAGE]) }

    suspend fun setStartPage(page: StartPage) = context.appDataStore.edit { it[KEY_START_PAGE] = page.name }

    val themeMode: Flow<ThemeMode> = context.appDataStore.data.map { ThemeMode.fromName(it[KEY_THEME]) }

    suspend fun setThemeMode(mode: ThemeMode) = context.appDataStore.edit { it[KEY_THEME] = mode.name }

    // ---- 壁纸（仅明亮模式显示；URI 来自 SAF，需持久化读权限） ----
    val wallpaperUri: Flow<String?> = context.appDataStore.data.map { it[KEY_WALLPAPER] }

    /**
     * 壁纸的"这一版"标记（毫秒时间戳），每次设/换壁纸都变。
     *
     * 为什么必须有它：裁切结果永远写到**同两个文件**（`wallpaper_land.jpg` / `wallpaper_port.jpg`），
     * 所以换壁纸时 [wallpaperUri] 的值**一模一样** —— 光看它，Compose 认为状态没变、不重组，
     * 而 Coil 的缓存键又只认文件路径：两下一凑，换完壁纸画面上还是旧图，
     * 只有旋转屏幕（切到另一个方向的那份文件）才会重新解码（真机实测到的 bug）。
     * 把它带进 ImageRequest 的缓存键 + 让 UI 观察它，换图才能立刻生效。
     */
    val wallpaperStamp: Flow<Long> = context.appDataStore.data.map { it[KEY_WALLPAPER_STAMP] ?: 0L }

    val wallpaperMask: Flow<Float> = context.appDataStore.data.map { (it[KEY_WALLPAPER_MASK] ?: 45) / 100f }
    val wallpaperBlur: Flow<Float> = context.appDataStore.data.map { (it[KEY_WALLPAPER_BLUR] ?: 30) / 100f }

    suspend fun setWallpaper(uri: String?) = context.appDataStore.edit {
        if (uri == null) it.remove(KEY_WALLPAPER) else it[KEY_WALLPAPER] = uri
        // 与 uri 同一次写入：观察者要么看到"旧 uri + 旧标记"，要么"新 uri + 新标记"
        it[KEY_WALLPAPER_STAMP] = System.currentTimeMillis()
    }

    suspend fun setWallpaperMask(v: Float) = context.appDataStore.edit {
        it[KEY_WALLPAPER_MASK] = (v.coerceIn(0f, 1f) * 100).roundToInt()
    }

    suspend fun setWallpaperBlur(v: Float) = context.appDataStore.edit {
        it[KEY_WALLPAPER_BLUR] = (v.coerceIn(0f, 1f) * 100).roundToInt()
    }

    // ---- 壁纸玻璃卡（列表行）参数：卡片透明度与行间缝隙可在设置里调；圆角统一走标准 ----
    val glassCardAlpha: Flow<Float> = context.appDataStore.data.map { (it[KEY_GLASS_ALPHA] ?: 78) / 100f }
    val glassGapDp: Flow<Int> = context.appDataStore.data.map { it[KEY_GLASS_GAP] ?: 8 }

    suspend fun setGlassCardAlpha(v: Float) = context.appDataStore.edit {
        it[KEY_GLASS_ALPHA] = (v.coerceIn(0f, 1f) * 100).roundToInt()
    }

    suspend fun setGlassGapDp(v: Int) = context.appDataStore.edit { it[KEY_GLASS_GAP] = v.coerceIn(0, 24) }

    // ---- 后台任务：任务进行时防止被杀（设置 → 后台任务） ----

    /**
     * 任务进行时保持进程常驻（默认关）。
     *
     * 打开后：扫描媒体库 / 上传 / 重命名**有任务在跑时**挂一个前台服务 + 常驻通知
     * （见 [KeepAliveService]）；关掉就什么都不做 —— 任务照旧跑，只是切后台/锁屏后
     * 系统可能回收进程把它断在半路。默认关：它要挂一条常驻通知（还得用户同意通知权限），
     * 这种事不能默认替用户答应。
     */
    val keepAlive: Flow<Boolean> = context.appDataStore.data.map { it[KEY_KEEP_ALIVE] ?: false }

    suspend fun setKeepAlive(on: Boolean) = context.appDataStore.edit { it[KEY_KEEP_ALIVE] = on }

    // ---- 防频控：日常操作的全局请求间隔（设置 → 后台任务） ----

    /**
     * 相邻两次 115 资源接口请求的最小间隔（毫秒，0 = 关闭）。
     *
     * 115 对同一个账号有频率限制，密集请求会被临时挡下（"操作频繁"）。媒体库扫描与分类整理
     * 各自有分档限速，但**日常操作**（浏览文件、搜索、打开图/视频、改名、删除……）以前一个
     * 间隔都没有 —— 这一项就是给它们兜底。默认 300ms：只在"距上次请求不足 300ms"时才等，
     * 正常点击基本无感，但连点/一串请求会被拉平。
     *
     * 图片字节、上传分片、视频流不走这条通道（见 RateLimitInterceptor 的说明），不受它影响。
     */
    val apiRateIntervalMs: Flow<Long> = context.appDataStore.data.map {
        val v = it[KEY_API_RATE] ?: DEFAULT_API_RATE_MS
        // 只认选项里的值：存档里出现别的数（旧版本/手改）就当默认，别让限速变成随机行为
        if (v in API_RATE_OPTIONS.map { o -> o.second }) v else DEFAULT_API_RATE_MS
    }

    suspend fun setApiRateIntervalMs(ms: Long) = context.appDataStore.edit { it[KEY_API_RATE] = ms }

    // ---- 诊断日志（设置 → 诊断）----
    /**
     * 是否把日志写到本机文件。默认开：崩溃/异常时才有东西可查；关掉后连崩溃记录也不写。
     * 只影响文件，logcat 不受影响（adb 调试照旧）。
     */
    val logToFile: Flow<Boolean> = context.appDataStore.data.map { it[KEY_LOG_TO_FILE] ?: true }

    suspend fun setLogToFile(on: Boolean) = context.appDataStore.edit { it[KEY_LOG_TO_FILE] = on }

    // ---- 实验室：API 访问统计 ----
    /**
     * 是否统计 115 API 的分类调用次数并捕获「已达访问上限」现场。
     * 默认关：只在排查频控规则时打开，长期开只是多存一点内存里的时间戳。
     */
    val apiAccessStatsEnabled: Flow<Boolean> =
        context.appDataStore.data.map { it[KEY_API_ACCESS_STATS] ?: false }

    suspend fun setApiAccessStatsEnabled(on: Boolean) =
        context.appDataStore.edit { it[KEY_API_ACCESS_STATS] = on }

    companion object {
        /** 「全局请求间隔」的档位（设置页直接渲染这一份） */
        val API_RATE_OPTIONS = listOf(
            "关闭" to 0L,
            "200ms" to 200L,
            "300ms（推荐）" to 300L,
            "500ms" to 500L,
            "800ms" to 800L,
            "1200ms" to 1200L,
        )

        const val DEFAULT_API_RATE_MS = 300L

        private val KEY_START_PAGE = stringPreferencesKey("start_page")
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_WALLPAPER = stringPreferencesKey("wallpaper_uri")
        private val KEY_WALLPAPER_STAMP = longPreferencesKey("wallpaper_stamp")
        private val KEY_WALLPAPER_MASK = intPreferencesKey("wallpaper_mask")
        private val KEY_WALLPAPER_BLUR = intPreferencesKey("wallpaper_blur")
        private val KEY_GLASS_ALPHA = intPreferencesKey("glass_card_alpha")
        private val KEY_GLASS_GAP = intPreferencesKey("glass_gap_dp")
        private val KEY_KEEP_ALIVE = booleanPreferencesKey("keep_alive")
        private val KEY_API_RATE = longPreferencesKey("api_rate_interval_ms")
        private val KEY_LOG_TO_FILE = booleanPreferencesKey("log_to_file")
        private val KEY_API_ACCESS_STATS = booleanPreferencesKey("api_access_stats_enabled")
    }
}
