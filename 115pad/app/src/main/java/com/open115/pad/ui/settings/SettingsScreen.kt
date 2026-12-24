package com.open115.pad.ui.settings

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import com.open115.pad.data.media.scrape.AiPromptTemplate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.SubcomposeAsyncImage
import com.open115.pad.AppContainer
import com.open115.pad.data.DoubleTapAction
import com.open115.pad.data.FileItem
import com.open115.pad.data.ImageUrlResolver
import com.open115.pad.data.OpenApi
import com.open115.pad.data.BackupKind
import com.open115.pad.data.BackupManager
import com.open115.pad.data.BackupPrefs
import com.open115.pad.data.BackupProgress
import com.open115.pad.data.StartPage
import com.open115.pad.data.ThemeMode
import com.open115.pad.data.UserInfo
import com.open115.pad.data.media.PadSync
import com.open115.pad.data.media.ActorAvatarSource
import com.open115.pad.ui.components.ConfirmDialog
import com.open115.pad.ui.components.FadeIn
import com.open115.pad.ui.components.FolderPickerDialog
import com.open115.pad.ui.components.TextEntryDialog
import com.open115.pad.ui.theme.AppChip
import com.open115.pad.ui.theme.AppColors
import com.open115.pad.ui.theme.AppSlider
import com.open115.pad.ui.theme.SectionHeader
import com.open115.pad.ui.theme.AppSwitch
import com.open115.pad.ui.theme.AppRadius
import com.open115.pad.ui.theme.liquidGlass
import com.open115.pad.ui.theme.LiquidTopBar
import com.open115.pad.util.AppLog
import com.open115.pad.util.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.open115.pad.ui.components.FadeAlertDialog

// 探活（AppRoot 启动）也会写入，故放开为 internal
internal object UserInfoCache {
    var data: UserInfo? = null
    var at: Long = 0
    fun take(): UserInfo? = data?.takeIf { System.currentTimeMillis() - at < 5 * 60 * 1000 }
    fun put(v: UserInfo) {
        data = v
        at = System.currentTimeMillis()
    }
}

/** 用户信息卡片：文件页侧栏与设置页共用 */
@Composable
fun UserInfoCard(modifier: Modifier = Modifier, api: OpenApi? = null, full: Boolean = false) {
    val resolvedApi = api ?: androidx.compose.ui.platform.LocalContext.current.let { ctx ->
        (ctx.applicationContext as com.open115.pad.App115).container.openApi
    }
    var info by remember { mutableStateOf(UserInfoCache.data) }
    var loading by remember { mutableStateOf(UserInfoCache.take() == null) }

    LaunchedEffect(Unit) {
        if (UserInfoCache.take() != null) {
            info = UserInfoCache.take()
        } else {
            loading = true
            runCatching { com.open115.pad.data.parseUserInfo(resolvedApi.userInfo()) }
                .onSuccess { u ->
                    UserInfoCache.put(u)
                    info = u
                }
            loading = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(16.dp), elevation = 8.dp),
    ) {
        when {
            loading && info == null -> Box(
                Modifier.fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(Modifier.size(24.dp)) }

            info != null -> {
                val u = info!!
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SubcomposeAsyncImage(
                            model = u.avatar,
                            contentDescription = null,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(24.dp)),
                            loading = {},
                            error = {},
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(u.userName ?: "", style = MaterialTheme.typography.titleMedium)
                            Text(
                                u.vip?.levelName ?: "普通用户",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val total = u.space?.total?.size ?: 0
                    val used = u.space?.used?.size ?: 0
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = { (used.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "已用 ${u.space?.used?.sizeFormat ?: "?"} / ${u.space?.total?.sizeFormat ?: "?"}" +
                                (if (full) "（剩余 ${u.space?.remain?.sizeFormat ?: "?"}）" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            else -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("无法加载用户信息", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * 设置页：分类导航 + 列表驱动的条目渲染（见 [SettingsModel]）。
 *
 * 布局按宽度分两套，共用同一份数据与同一套行渲染：
 *  - 平板（≥600dp）：左侧分类栏 + 右侧内容栏同屏。原来是一个 960dp 单列铺 29 个条目 ——
 *    在 1489dp 宽的平板上左右各空 200dp，而开关画在列的右端，标签与控件隔了约 900dp，
 *    眼睛要在屏幕两端来回跳。收进两栏后每行宽度降到 ~640dp，标签和控件重新挨在一起。
 *  - 手机（<600dp）：分类列表 → 点进二级页（返回键回列表），不再是一条无限长的滚动条。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val compact = LocalConfiguration.current.screenWidthDp < 600

    var selected by rememberSaveable { mutableStateOf(SettingsCategory.PLAYER) }
    /** 手机模式下是否已点进某个分类。平板两栏同屏，不需要这个状态 */
    var phoneOpened by rememberSaveable { mutableStateOf(false) }
    var showEditAppId by remember { mutableStateOf(false) }
    var showWebSession by remember { mutableStateOf(false) }
    var showEditDanmuApi by remember { mutableStateOf(false) }
    /** 非 null = 正在选"要恢复哪个版本的备份" */
    var restorePickerKind by remember { mutableStateOf<BackupKind?>(null) }
    var clientId by remember { mutableStateOf("") }

    /** 网页会话（云解压/目录树）：独立于开放平台令牌 */
    val webCookies by container.session.webSessionFlow.collectAsState(initial = null)

    val speedBoost by container.playerPrefs.speedBoost.collectAsState(initial = 2.5f)
    val seekSeconds by container.playerPrefs.seekSeconds.collectAsState(initial = 10)
    val dtLeft by container.playerPrefs.doubleTapLeftAction.collectAsState(initial = DoubleTapAction.REWIND)
    val dtMiddle by container.playerPrefs.doubleTapMiddleAction.collectAsState(initial = DoubleTapAction.PLAY_PAUSE)
    val dtRight by container.playerPrefs.doubleTapRightAction.collectAsState(initial = DoubleTapAction.FORWARD)
    val miniProgress by container.playerPrefs.alwaysShowMiniProgress.collectAsState(initial = true)
    val rememberBrightness by container.playerPrefs.rememberBrightness.collectAsState(initial = true)
    val playerCacheEnabled by container.playerPrefs.cacheEnabled.collectAsState(initial = true)
    val playerCacheMaxMb by container.playerPrefs.cacheMaxMb.collectAsState(initial = 2048)
    val playerPrefetchEnabled by container.playerPrefs.prefetchEnabled.collectAsState(initial = true)
        val previewCacheMaxMb by container.previewPrefs.maxMb
        .collectAsState(initial = com.open115.pad.data.PreviewPrefs.DEFAULT_MAX_MB)
    val showClock by container.playerPrefs.showClock.collectAsState(initial = true)
    val showBattery by container.playerPrefs.showBattery.collectAsState(initial = true)
    val showNetSpeed by container.playerPrefs.showNetSpeed.collectAsState(initial = true)
    val showSpecBadge by container.playerPrefs.showSpecBadge.collectAsState(initial = true)
    /** 列表里的视频预览条开关（文件页那套缓存照旧，只是显示与否） */
    val videoStrip by container.filesPrefs.videoStrip.collectAsState(initial = true)
    val newMarkEnabled by container.filesPrefs.newMarkEnabled.collectAsState(initial = false)
    val subtitleTextSize by container.playerPrefs.subtitleTextSize.collectAsState(initial = 18f)
    val subtitleBottomPercent by container.playerPrefs.subtitleBottomPercent.collectAsState(initial = 0)
    val softwareDecode by container.playerPrefs.softwareDecode.collectAsState(initial = false)
    val labFilterEnabled by container.playerPrefs.labFilterEnabled.collectAsState(initial = false)
    val labVideoReplaceEnabled by container.filesPrefs.videoReplaceEnabled.collectAsState(initial = false)
    val labVideoReplaceTags by container.filesPrefs.videoReplaceTags.collectAsState(initial = "")
    // 弹幕只留总开关与源地址；观感参数（显示区域/密度/字号/不透明度/速度/缓存/屏蔽词）
    // 全在播放器的弹幕面板里调（设置页不再重复一份 —— 之前 8 行双份维护是排版乱的大头）
    val labDanmuEnabled by container.playerPrefs.labDanmuEnabled.collectAsState(initial = false)
    val labDanmuApi by container.playerPrefs.labDanmuApi.collectAsState(initial = "")
    // API 访问统计（实验室）：tick 每秒跳一次，让摘要随滚动窗口更新，但不会每请求重组整页
    val apiStatsEnabled by container.appPrefs.apiAccessStatsEnabled.collectAsState(initial = false)
    val apiStatsTick by container.apiAccessStats.tick.collectAsState(initial = 0L)
    val apiSnapshots by container.apiAccessStats.snapshots.collectAsState(initial = emptyList())
    val apiStatsSummary = remember(apiStatsEnabled, apiStatsTick) {
        if (apiStatsEnabled) container.apiAccessStats.summaryText()
        else "开关关闭时不记录；打开后按接口类型统计 1/30/60 分钟调用次数。"
    }
    val apiStatsSnapshot = remember(apiStatsEnabled, apiSnapshots) {
        container.apiAccessStats.snapshotListText()
    }
    val autoSubmitClipboard by container.downloadPrefs.autoSubmitClipboardDownload
        .collectAsState(initial = false)
    val startPage by container.appPrefs.startPage.collectAsState(initial = StartPage.FILES)
    val themeMode by container.appPrefs.themeMode.collectAsState(initial = ThemeMode.LIGHT)
    val wallpaperUri by container.appPrefs.wallpaperUri.collectAsState(initial = null as String?)
    val wallpaperMask by container.appPrefs.wallpaperMask.collectAsState(initial = 0.45f)
    val wallpaperBlur by container.appPrefs.wallpaperBlur.collectAsState(initial = 0.3f)
    val glassCardAlpha by container.appPrefs.glassCardAlpha.collectAsState(initial = 0.78f)
    val glassGapDp by container.appPrefs.glassGapDp.collectAsState(initial = 8)
    val mediaCacheEnabled by container.mediaPrefs.cacheEnabled.collectAsState(initial = true)
    val mediaCacheMaxMb by container.mediaPrefs.cacheMaxMb
        .collectAsState(initial = com.open115.pad.data.media.MediaPrefs.DEFAULT_MAX_MB)

    // ---- 流水线同步（服务器刮削完把结果搬进媒体库，见 PadSync）----
    val padEnabled by container.mediaPrefs.padSyncEnabled.collectAsState(initial = true)
    val padDirName by container.mediaPrefs.padSignalName.collectAsState(initial = "")
    val padPollMinutes by container.mediaPrefs.padPollMinutes.collectAsState(initial = 10)
    val padLastAt by container.mediaPrefs.padLastAt.collectAsState(initial = 0L)
    // ---- 演员头像源（实验室）----
    val avatarSourceEnabled by container.mediaPrefs.avatarSourceEnabled.collectAsState(initial = false)
    val avatarSourceUrl by container.mediaPrefs.avatarSourceUrl.collectAsState(initial = ActorAvatarSource.DEFAULT_BASE)
    val avatarIndexCount by container.mediaPrefs.avatarIndexCount.collectAsState(initial = 0)
    val avatarIndexAt by container.mediaPrefs.avatarIndexAt.collectAsState(initial = 0L)
    val avatarCoverageHit by container.mediaPrefs.avatarCoverageHit.collectAsState(initial = 0)
    val avatarCoverageTotal by container.mediaPrefs.avatarCoverageTotal.collectAsState(initial = 0)
    var avatarRefreshing by remember { mutableStateOf(false) }
    var avatarError by remember { mutableStateOf("") }
    // ---- 元数据刮削（TMDB）----
    val tmdbApiBase by container.mediaPrefs.scrapeTmdbApiBase
        .collectAsState(initial = com.open115.pad.data.media.MediaPrefs.DEFAULT_TMDB_API_BASE)
    val tmdbImageBase by container.mediaPrefs.scrapeTmdbImageBase
        .collectAsState(initial = com.open115.pad.data.media.MediaPrefs.DEFAULT_TMDB_IMAGE_BASE)
    val tmdbApiKey by container.mediaPrefs.scrapeTmdbApiKey.collectAsState(initial = "")
    val tmdbProxy by container.mediaPrefs.scrapeProxy.collectAsState(initial = "")
    // 剧照张数上限（0 = 不限制，源给多少存多少）
    val scrapeStillsMax by container.mediaPrefs.scrapeStillsMax.collectAsState(
        initial = com.open115.pad.data.media.MediaPrefs.DEFAULT_SCRAPE_STILLS_MAX,
    )
    // 搜完 5 秒无操作自动刮第一条（默认关）
    val scrapeAutoFirst by container.mediaPrefs.scrapeAutoFirst.collectAsState(initial = false)
    // ---- AI 检索词（可选）----
    val aiEndpoint by container.mediaPrefs.aiEndpoint.collectAsState(initial = "")
    val aiApiKey by container.mediaPrefs.aiApiKey.collectAsState(initial = "")
    val aiModel by container.mediaPrefs.aiModel.collectAsState(initial = "")
    val aiCustomTemplates by container.mediaPrefs.aiCustomTemplates.collectAsState(initial = emptyList())
    val aiScrapeTpl by container.mediaPrefs.aiScrapeTemplate.collectAsState(
        initial = com.open115.pad.data.media.scrape.AiPromptTemplates.SCRAPE_QUERY,
    )
    val aiRenameTpl by container.mediaPrefs.aiRenameTemplate.collectAsState(
        initial = com.open115.pad.data.media.scrape.AiPromptTemplates.RENAME_CLEAN,
    )
    val aiTemplateOptions = remember(aiCustomTemplates) {
        com.open115.pad.data.media.scrape.AiPromptTemplates.all(aiCustomTemplates).map { it.name to it.id }
    }
    var showAiTemplates by remember { mutableStateOf(false) }

    // ---- 元数据源(插件)：TMDB + HTTP 服务源 + 用户 JS 源（App 内建 + 扫描目录 .js）----
    val jsSources by container.mediaPrefs.jsSources.collectAsState(initial = emptyList())
    val selectedSourceId by container.mediaPrefs.selectedSourceId.collectAsState(initial = "tmdb")
    val jsSourcesDir by container.mediaPrefs.jsSourcesDir.collectAsState(initial = "")
    val metatubeUrl by container.mediaPrefs.metatubeUrl.collectAsState(initial = "")
    val metatubeToken by container.mediaPrefs.metatubeToken.collectAsState(initial = "")
    var showSourceManager by remember { mutableStateOf(false) }
    // ---- 诊断日志：开关来自 DataStore；占用在进页时算一次，清空后重算 ----
    val logToFile by container.appPrefs.logToFile.collectAsState(initial = true)
    var logStats by remember { mutableStateOf(AppLog.stats()) }
    val jsDirPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            scope.launch { container.mediaPrefs.setJsSourcesDir(uri.toString()) }
        }
    }
    // 当前源可选项：TMDB + HTTP 服务源（配了地址才有）+ 已启用 JS 源（编辑器里的）+ 目录扫描的（这里只列编辑器源，扫描的进管理器看）
    val sourceOptions = remember(jsSources, metatubeUrl) {
        buildList {
            add("TMDB（内置）" to "tmdb")
            if (metatubeUrl.isNotBlank()) add("HTTP 服务源" to "metatube")
            jsSources.filter { it.enabled }.forEach { add(it.name to it.id) }
        }
    }

    /**
     * 拉头像索引 + 建本地紧凑索引 + 算覆盖率。
     *
     * ★ 用 container.okHttpClient（**不带 115 限速那个**）：限速拦截器是给 115 接口用的，
     *   第三方 CDN 不该被它拖慢，更不该去占 115 的节流额度。
     */
    fun refreshAvatarIndex() {
        if (avatarRefreshing) return
        avatarRefreshing = true
        avatarError = ""
        scope.launch {
            runCatching {
                ActorAvatarSource.refresh(
                    client = container.okHttpClient,
                    base = avatarSourceUrl.ifBlank { ActorAvatarSource.DEFAULT_BASE },
                    filesDir = context.filesDir,
                    libraryNames = container.mediaDatabase.mediaDao().allActorNames(),
                )
            }.onSuccess { res ->
                container.mediaPrefs.setAvatarIndex(res.count, System.currentTimeMillis(), res.hit, res.total)
                android.widget.Toast.makeText(
                    context,
                    "索引 ${res.count} 条，本库 ${res.hit}/${res.total} 个演员能对上",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }.onFailure {
                avatarError = "更新失败：${it.message ?: it.javaClass.simpleName}"
                android.widget.Toast.makeText(context, avatarError, android.widget.Toast.LENGTH_LONG).show()
            }
            avatarRefreshing = false
        }
    }
    val padNote by container.mediaPrefs.padLastNote.collectAsState(initial = "")
    var showPadPickDir by remember { mutableStateOf(false) }
    /** 「手动同步文件」对话框（挑一份信号、比对、按需排同步） */
    var showManualSync by remember { mutableStateOf(false) }
    /** 手动同步在跑（「立即同步」那行顺便当进度提示用） */
    var padSyncing by remember { mutableStateOf(false) }

    /**
     * 落盘缓存的占用（-1 = 还在算）。
     * 清理后只 bump [cacheUsageKey] 重算，**不直接置 0** —— 个别文件删不掉时要如实显示出来。
     */
    var cacheUsageKey by remember { mutableIntStateOf(0) }
    var usage by remember { mutableStateOf(CacheUsage()) }
    LaunchedEffect(cacheUsageKey) {
        // 全部读盘、算大小都在 IO 上：海报/预览目录几万文件时，这几个 listFiles+sum 在主线程
        // 会让进设置页、清完缓存那一刻卡住
        usage = withContext(Dispatchers.IO) {
            CacheUsage(
                mediaTextBytes = container.mediaCache.sizeBytes(),
                mediaPosterBytes = ImageUrlResolver.mediaCacheSizeBytes(container.cacheDir),
                hugeBytes = ImageUrlResolver.hugeCacheSizeBytes(context.cacheDir),
                previewBytes = container.videoPreviews.sizeBytes(),
                imageBytes = coilCacheBytes(context),
                videoBytes = com.open115.pad.player.PlayerCache.sizeBytes(context),
            )
        }
    }
    LaunchedEffect(Unit) { clientId = container.session.currentClientId() }

    // ---- 后台任务（防止被杀）----
    val keepAlive by container.appPrefs.keepAlive.collectAsState(initial = false)
    val apiRateMs by container.appPrefs.apiRateIntervalMs
        .collectAsState(initial = com.open115.pad.data.AppPrefs.DEFAULT_API_RATE_MS)
    /**
     * 电池优化白名单**在系统那边**，不是本应用的状态：进页面读一次，回到前台再读一次
     * （用户很可能刚去系统设置里加完就切回来）。
     */
    var batteryWhitelisted by remember { mutableStateOf(com.open115.pad.data.BatteryOptimization.isWhitelisted(context)) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                batteryWhitelisted = com.open115.pad.data.BatteryOptimization.isWhitelisted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    /** 打开开关时排队的"下一步"：通知权限框关掉之后才去要电池优化白名单（两个系统框叠一起会互相顶掉） */
    var requestBatteryAfterPermission by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // 允许与否都无所谓：常驻通知看不见不影响服务本身（我们要的是"进程别被杀"）
        if (requestBatteryAfterPermission) {
            requestBatteryAfterPermission = false
            com.open115.pad.data.BatteryOptimization.request(context)
        }
    }

    val mp = com.open115.pad.data.media.MediaPrefs

    // 壁纸选图 → 裁切流程：选图本身不落盘，进裁切器横竖各裁一次，
    // 裁完的两份结果存应用私有目录（WallpaperCropFlow 内），不再依赖外部 provider 授权
    var cropUri by remember { mutableStateOf<String?>(null) }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cropUri = uri.toString()
    }

    // ---- 磁力搜索（MCP，云下载配套）----
    val labMagnetEnabled by container.playerPrefs.labMagnetEnabled.collectAsState(initial = false)
    val labMagnetEndpoint by container.playerPrefs.labMagnetEndpoint.collectAsState(
        initial = com.open115.pad.data.PlayerPrefs.MAGNET_ENDPOINT_DEFAULT,
    )
    val labMagnetToken by container.playerPrefs.labMagnetToken.collectAsState(initial = "")
    // 预览走的是另一个第三方（默认 whatslink.info），与搜索源/Token 相互独立
    val labMagnetPreviewEnabled by container.playerPrefs.labMagnetPreviewEnabled.collectAsState(initial = true)
    val labMagnetPreviewEndpoint by container.playerPrefs.labMagnetPreviewEndpoint.collectAsState(
        initial = com.open115.pad.data.PlayerPrefs.MAGNET_PREVIEW_ENDPOINT_DEFAULT,
    )
    var magnetTestNote by remember { mutableStateOf("") }
    var magnetTesting by remember { mutableStateOf(false) }
    fun testMagnet() {
        if (magnetTesting) return
        magnetTesting = true
        magnetTestNote = "测试中…"
        scope.launch {
            try {
                magnetTestNote = com.open115.pad.data.mcp.MagnetSearchClient(
                    endpoint = labMagnetEndpoint.ifBlank { com.open115.pad.data.PlayerPrefs.MAGNET_ENDPOINT_DEFAULT },
                    token = labMagnetToken.trim(),
                    http = container.okHttpClient,
                ).test()
            } catch (e: Exception) {
                magnetTestNote = "连接失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                magnetTesting = false
            }
        }
    }

    val sections = listOf(
        playerSection(
            speedBoost = speedBoost,
            seekSeconds = seekSeconds,
            dtLeft = dtLeft,
            dtMiddle = dtMiddle,
            dtRight = dtRight,
            miniProgress = miniProgress,
            rememberBrightness = rememberBrightness,
            softwareDecode = softwareDecode,
            subtitleTextSize = subtitleTextSize,
            subtitleBottomPercent = subtitleBottomPercent,
            onSpeedBoost = { v -> scope.launch { container.playerPrefs.setSpeedBoost((v / 0.5f).roundToInt() * 0.5f) } },
            onSeekSeconds = { sec -> scope.launch { container.playerPrefs.setSeekSeconds(sec) } },
            onDtLeft = { a -> scope.launch { container.playerPrefs.setDoubleTapLeftAction(a) } },
            onDtMiddle = { a -> scope.launch { container.playerPrefs.setDoubleTapMiddleAction(a) } },
            onDtRight = { a -> scope.launch { container.playerPrefs.setDoubleTapRightAction(a) } },
            onMiniProgress = { v -> scope.launch { container.playerPrefs.setAlwaysShowMiniProgress(v) } },
            onRememberBrightness = { v -> scope.launch { container.playerPrefs.setRememberBrightness(v) } },
            onSoftwareDecode = { v -> scope.launch { container.playerPrefs.setSoftwareDecode(v) } },
            onSubtitleTextSize = { v -> scope.launch { container.playerPrefs.setSubtitleTextSize((v / 2).roundToInt() * 2f) } },
            onSubtitleBottomPercent = { v -> scope.launch { container.playerPrefs.setSubtitleBottomPercent((v / 5).roundToInt() * 5) } },
            showClock = showClock,
            showBattery = showBattery,
            showNetSpeed = showNetSpeed,
            showSpecBadge = showSpecBadge,
            onShowClock = { v -> scope.launch { container.playerPrefs.setShowClock(v) } },
            onShowBattery = { v -> scope.launch { container.playerPrefs.setShowBattery(v) } },
            onShowNetSpeed = { v -> scope.launch { container.playerPrefs.setShowNetSpeed(v) } },
            onShowSpecBadge = { v -> scope.launch { container.playerPrefs.setShowSpecBadge(v) } },
        ),
        uiSection(
            themeMode = themeMode,
            onThemeMode = { m -> scope.launch { container.appPrefs.setThemeMode(m) } },
            wallpaperUri = wallpaperUri,
            wallpaperMask = wallpaperMask,
            wallpaperBlur = wallpaperBlur,
            glassCardAlpha = glassCardAlpha,
            glassGapDp = glassGapDp,
            onPickWallpaper = { wallpaperPicker.launch(arrayOf("image/*")) },
            onClearWallpaper = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { java.io.File(context.filesDir, "wallpaper").deleteRecursively() }
                    }
                    container.appPrefs.setWallpaper(null)
                }
            },
            onWallpaperMask = { v -> scope.launch { container.appPrefs.setWallpaperMask(v) } },
            onWallpaperBlur = { v -> scope.launch { container.appPrefs.setWallpaperBlur(v) } },
            onGlassCardAlpha = { v -> scope.launch { container.appPrefs.setGlassCardAlpha(v) } },
            onGlassGapDp = { v -> scope.launch { container.appPrefs.setGlassGapDp(v) } },
            startPage = startPage,
            onStartPage = { p -> scope.launch { container.appPrefs.setStartPage(p) } },
            videoStrip = videoStrip,
            onVideoStrip = { v -> scope.launch { container.filesPrefs.setVideoStrip(v) } },
            newMarkEnabled = newMarkEnabled,
            onNewMarkEnabled = { v -> scope.launch { container.filesPrefs.setNewMarkEnabled(v) } },
        ),
        downloadSection(
            autoSubmitClipboard = autoSubmitClipboard,
            onAutoSubmitClipboard = { v -> scope.launch { container.downloadPrefs.setAutoSubmitClipboardDownload(v) } },
        ),
        taskSection(
            keepAlive = keepAlive,
            batteryWhitelisted = batteryWhitelisted,
            apiRateMs = apiRateMs,
            onApiRate = { ms -> scope.launch { container.appPrefs.setApiRateIntervalMs(ms) } },
            onKeepAlive = { v ->
                scope.launch { container.appPrefs.setKeepAlive(v) }
                // 打开时顺手把两件"系统侧"的事要下来：通知权限（不然常驻通知看不见）与
                // 电池优化白名单（不然国产 ROM 照样杀）。关掉时什么都不做 —— 已经给过的
                // 权限不该由我们撤销，白名单用户自己会去系统里改。
                if (!v) return@taskSection
                val needNotify = android.os.Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.POST_NOTIFICATIONS,
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                val needBattery = !com.open115.pad.data.BatteryOptimization.isWhitelisted(context)
                if (needNotify) {
                    requestBatteryAfterPermission = needBattery
                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } else if (needBattery) {
                    com.open115.pad.data.BatteryOptimization.request(context)
                }
            },
            onRequestBattery = { com.open115.pad.data.BatteryOptimization.request(context) },
        ),
        storageSection(
            playerCacheEnabled = playerCacheEnabled,
            playerCacheMaxMb = playerCacheMaxMb,
            playerPrefetchEnabled = playerPrefetchEnabled,
            previewCacheMaxMb = previewCacheMaxMb,
            mediaCacheEnabled = mediaCacheEnabled,
            mediaCacheMaxMb = mediaCacheMaxMb,
            unlimitedPos = mp.MAX_MAX_MB + mp.STEP_MB,
            usage = usage,
            onPlayerCacheEnabled = { v -> scope.launch { container.playerPrefs.setCacheEnabled(v) } },
            onPlayerCacheMaxMb = { mb -> scope.launch { container.playerPrefs.setCacheMaxMb(mb) } },
            onPlayerPrefetchEnabled = { v -> scope.launch { container.playerPrefs.setPrefetchEnabled(v) } },
            onClearPlayerCache = {
                scope.launch {
                    // 同步删（IO 线程）：删完再重算占用，否则会显示成"还没删掉"的旧值
                    withContext(Dispatchers.IO) { com.open115.pad.player.PlayerCache.clear(context) }
                    cacheUsageKey++
                }
            },
            onMediaCacheEnabled = { v -> scope.launch { container.mediaPrefs.setCacheEnabled(v) } },
            onMediaCacheMaxMb = { mb -> scope.launch { container.mediaPrefs.setCacheMaxMb(mb) } },
            onClearMedia = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        container.mediaCache.clear()
                        ImageUrlResolver.clearMediaCache(container.cacheDir)
                        // 内存里那份"pickCode → 路径"同步失效：文件刚删，留着会让界面
                        // 拿死路径去加载（Coil 报错、卡片停在占位色）
                        container.imageUrlResolver.invalidateResolvedPaths()
                    }
                    cacheUsageKey++
                }
            },
            onClearHuge = {
                scope.launch {
                    withContext(Dispatchers.IO) { ImageUrlResolver.clearHugeCache(context.cacheDir) }
                    cacheUsageKey++
                }
            },
            onPreviewCacheMaxMb = { v -> scope.launch { container.previewPrefs.setMaxMb(v) } },
            onClearPreview = {
                scope.launch {
                    withContext(Dispatchers.IO) { container.videoPreviews.clear() }
                    cacheUsageKey++
                }
            },
            onClearImage = {
                scope.launch {
                    clearCoilCache(context)
                    cacheUsageKey++
                }
            },
        ),
        pipelineSection(
            enabled = padEnabled,
            dirName = padDirName,
            pollMinutes = padPollMinutes,
            lastAt = padLastAt,
            note = if (padSyncing) "同步中…" else padNote,
            onEnabled = { v -> scope.launch { container.mediaPrefs.setPadSyncEnabled(v) } },
            onPollMinutes = { m -> scope.launch { container.mediaPrefs.setPadPollMinutes(m) } },
            onPickDir = { showPadPickDir = true },
            onManualSync = { showManualSync = true },
            onSyncNow = {
                if (!padSyncing) {
                    padSyncing = true
                    scope.launch {
                        container.padSync.syncNow()
                        padSyncing = false
                    }
                }
            },
        ),
        backupSection(
            backup = container.backupManager,
            backupPrefs = container.backupPrefs,
            scope = scope,
            // 备份/恢复跑在这个 scope 而不是页面的 rememberCoroutineScope：打包媒体库是
            // 分钟级的活，切页/返回把设置页销毁时协程会被连坐砍掉（临时 zip 一起报废）。
            // transferScope 与上传同源，页面没了照样跑完
            backgroundScope = container.transferScope,
            onPickRestore = { kind -> restorePickerKind = kind },
        ),
        labSection(
            labFilterEnabled = labFilterEnabled,
            onLabFilterEnabled = { v -> scope.launch { container.playerPrefs.setLabFilterEnabled(v) } },
            labVideoReplaceEnabled = labVideoReplaceEnabled,
            onLabVideoReplaceEnabled = { v -> scope.launch { container.filesPrefs.setVideoReplaceEnabled(v) } },
            videoReplaceTags = labVideoReplaceTags,
            onVideoReplaceTags = { v -> scope.launch { container.filesPrefs.setVideoReplaceTags(v) } },
            labDanmuEnabled = labDanmuEnabled,
            labDanmuApi = labDanmuApi,
            onLabDanmuEnabled = { v -> scope.launch { container.playerPrefs.setLabDanmuEnabled(v) } },
            onEditDanmuApi = { showEditDanmuApi = true },
            apiStatsEnabled = apiStatsEnabled,
            onApiStatsEnabled = { v -> scope.launch { container.appPrefs.setApiAccessStatsEnabled(v) } },
            apiStatsSummary = apiStatsSummary,
            apiStatsSnapshot = apiStatsSnapshot,
            onClearApiStats = { container.apiAccessStats.clear() },
            avatarSourceEnabled = avatarSourceEnabled,
            avatarSourceUrl = avatarSourceUrl,
            avatarIndexNote = when {
                avatarRefreshing -> "正在下载并建索引…"
                avatarError.isNotBlank() -> avatarError
                avatarIndexCount > 0 -> "索引 $avatarIndexCount 条 · 更新于 ${Format.ago(avatarIndexAt)}"
                else -> "还没下载（约十几 MB，只在你点这里时下）"
            },
            avatarCoverageNote = if (avatarCoverageTotal > 0) {
                "本库 $avatarCoverageHit/$avatarCoverageTotal 个演员能对上（对不上的保持首字母圆底）"
            } else {
                ""
            },
            onAvatarSourceEnabled = { v -> scope.launch { container.mediaPrefs.setAvatarSourceEnabled(v) } },
            onAvatarSourceUrl = { v -> scope.launch { container.mediaPrefs.setAvatarSourceUrl(v) } },
            onRefreshAvatarIndex = { refreshAvatarIndex() },
            tmdbApiBase = tmdbApiBase,
            tmdbImageBase = tmdbImageBase,
            tmdbApiKey = tmdbApiKey,
            tmdbProxy = tmdbProxy,
            onTmdbApiBase = { v -> scope.launch { container.mediaPrefs.setScrapeTmdbApiBase(v) } },
            onTmdbImageBase = { v -> scope.launch { container.mediaPrefs.setScrapeTmdbImageBase(v) } },
            onTmdbApiKey = { v -> scope.launch { container.mediaPrefs.setScrapeTmdbApiKey(v) } },
            onTmdbProxy = { v -> scope.launch { container.mediaPrefs.setScrapeProxy(v) } },
            metatubeUrl = metatubeUrl,
            metatubeToken = metatubeToken,
            onMetatubeUrl = { v -> scope.launch { container.mediaPrefs.setMetatubeUrl(v) } },
            onMetatubeToken = { v -> scope.launch { container.mediaPrefs.setMetatubeToken(v) } },
            scrapeStillsMax = scrapeStillsMax,
            onScrapeStillsMax = { v -> scope.launch { container.mediaPrefs.setScrapeStillsMax(v) } },
            scrapeAutoFirst = scrapeAutoFirst,
            onScrapeAutoFirst = { v -> scope.launch { container.mediaPrefs.setScrapeAutoFirst(v) } },
            aiEndpoint = aiEndpoint,
            aiApiKey = aiApiKey,
            aiModel = aiModel,
            aiTemplateOptions = aiTemplateOptions,
            aiScrapeTpl = aiScrapeTpl,
            aiRenameTpl = aiRenameTpl,
            onAiEndpoint = { v -> scope.launch { container.mediaPrefs.setAiEndpoint(v) } },
            onAiApiKey = { v -> scope.launch { container.mediaPrefs.setAiApiKey(v) } },
            onAiModel = { v -> scope.launch { container.mediaPrefs.setAiModel(v) } },
            onAiScrapeTpl = { v -> scope.launch { container.mediaPrefs.setAiScrapeTemplate(v) } },
            onAiRenameTpl = { v -> scope.launch { container.mediaPrefs.setAiRenameTemplate(v) } },
            onManageTemplates = { showAiTemplates = true },
            sourceOptions = sourceOptions,
            selectedSourceId = selectedSourceId,
            jsDirLabel = if (jsSourcesDir.isBlank()) "未设置（点选一个本地文件夹）" else "已设置：${jsSourcesDir.substringAfterLast('/').ifBlank { jsSourcesDir }}",
            onSetSource = { v -> scope.launch { container.mediaPrefs.setSelectedSourceId(v) } },
            onManageSources = { showSourceManager = true },
            onPickJsDir = { jsDirPicker.launch(null) },
            labMagnetEnabled = labMagnetEnabled,
            labMagnetEndpoint = labMagnetEndpoint,
            labMagnetToken = labMagnetToken,
            magnetTestNote = magnetTestNote,
            labMagnetPreviewEnabled = labMagnetPreviewEnabled,
            labMagnetPreviewEndpoint = labMagnetPreviewEndpoint,
            onLabMagnetEnabled = { v -> scope.launch { container.playerPrefs.setLabMagnetEnabled(v) } },
            onLabMagnetEndpoint = { v -> scope.launch { container.playerPrefs.setLabMagnetEndpoint(v) } },
            onLabMagnetToken = { v -> scope.launch { container.playerPrefs.setLabMagnetToken(v) } },
            onLabMagnetPreviewEnabled = { v -> scope.launch { container.playerPrefs.setLabMagnetPreviewEnabled(v) } },
            onLabMagnetPreviewEndpoint = { v -> scope.launch { container.playerPrefs.setLabMagnetPreviewEndpoint(v) } },
            onTestMagnet = { testMagnet() },
        ),
        diagSection(
            logEnabled = logToFile,
            logStats = logStats,
            onLogEnabled = { v ->
                // 立即生效（写文件的闸门），再落库供下次启动
                AppLog.setEnabled(v)
                scope.launch { container.appPrefs.setLogToFile(v) }
            },
            onExport = {
                scope.launch {
                    val zip = AppLog.exportZip(context)
                    if (zip == null) {
                        Toast.makeText(context, "还没有可导出的日志", Toast.LENGTH_SHORT).show()
                    } else {
                        runCatching {
                            val uri = FileProvider.getUriForFile(
                                context, "${context.packageName}.fileprovider", zip,
                            )
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/zip"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, "115 OpenPad 日志")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(
                                Intent.createChooser(send, "导出日志")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.onFailure {
                            Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onClear = {
                AppLog.clear(context)
                logStats = AppLog.stats()
                Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show()
            },
        ),
        accountSection(
            clientId = clientId,
            onEditAppId = { showEditAppId = true },
            webConnected = webCookies != null,
            webUid = webCookies?.masked ?: "",
            webApp = webCookies?.app ?: com.open115.pad.data.WebLoginApp.WEB.id,
            onManageWeb = { showWebSession = true },
            onLogout = { scope.launch { container.session.logout() } },
        ),
        aboutSection(
            version = com.open115.pad.BuildConfig.VERSION_NAME,
            onOpenDocs = { uri.openUri("https://www.yuque.com/115yun/open") },
        ),
    )
    val current = sections.first { it.category == selected }

    Column(Modifier.fillMaxSize()) {
        LiquidTopBar(
        title = { Text("设置") },
    )
        when {
            // 手机：分类列表页（账号信息已移入「账号」分类页）
            compact && !phoneOpened -> Column(Modifier.fillMaxSize()) {
                CategoryList(
                    selected = null,
                    compact = true,
                    onSelect = { selected = it; phoneOpened = true },
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                )
            }

            // 手机：某个分类的二级页
            compact -> Column(Modifier.fillMaxSize()) {
                BackHandler { phoneOpened = false }
                PaneHeader(current.category.label) { phoneOpened = false }
                key(current.category) {
                    FadeIn(Modifier.fillMaxSize()) {
                        // 右侧补 12dp：内容卡只缩左不缩右（平板要与账号卡右缘齐平），
                        // 手机上不能因此贴到屏幕边
                        SettingsPane(
                            current,
                            showTitle = false,
                            compact = true,
                            modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                        )
                    }
                }
            }

            // 平板：左分类 + 右内容，整页收进 920dp 居中，不让行被拉到屏幕两端
            else -> Column(
                Modifier
                    .fillMaxHeight()
                    .widthIn(max = 920.dp)
                    .align(Alignment.CenterHorizontally),
            ) {
                Row(Modifier.fillMaxSize()) {
                    // 一级菜单 + 分割线包在同一个 IntrinsicSize.Min 行里：
                    // ① 分割线与菜单卡**等高** —— 菜单卡现在贴内容高度，旧实现里线会拖到
                    //    卡底以下悬空一截（用户截图圈过）；
                    // ② 线在 240dp 菜单卡与右栏之间的余量里**水平居中**（左右各 6dp），
                    //    不再贴着菜单卡的边缘。
                    // IntrinsicSize.Min 取内容高度并受窗口约束：条目少时线随卡变短，
                    // 条目放不下时菜单卡照常滚动、线撑满可视高度，两种形态都对。
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        CategoryList(
                            selected = selected,
                            compact = false,
                            onSelect = { selected = it },
                            modifier = Modifier.width(240.dp),
                        )
                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight().padding(start = 6.dp, end = 6.dp),
                            color = AppColors.Divider,
                        )
                    }
                    key(current.category) {
                        FadeIn(Modifier.weight(1f).fillMaxHeight()) {
                            SettingsPane(current, showTitle = true, compact = false, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }

    if (showEditAppId) {
        TextEntryDialog(
            title = "修改 AppID",
            label = "AppID (client_id)",
            initial = clientId,
            onConfirm = { newId ->
                showEditAppId = false
                scope.launch { container.session.saveClientId(newId) }
            },
            onDismiss = { showEditAppId = false },
        )
    }

    if (showWebSession) {
        com.open115.pad.ui.components.WebSessionDialog(
            container = container,
            onDismiss = { showWebSession = false },
        )
    }

    if (showEditDanmuApi) {
        TextEntryDialog(
            title = "弹幕源地址",
            label = "兼容弹弹play 协议的 HTTP 地址",
            initial = labDanmuApi,
            onConfirm = { newUrl ->
                showEditDanmuApi = false
                scope.launch { container.playerPrefs.setLabDanmuApi(newUrl) }
            },
            onDismiss = { showEditDanmuApi = false },
        )
    }

    if (showAiTemplates) {
        AiTemplatesDialog(
            templates = com.open115.pad.data.media.scrape.AiPromptTemplates.all(aiCustomTemplates),
            onDismiss = { showAiTemplates = false },
            onCreate = { name, prompt -> scope.launch { container.mediaPrefs.addAiTemplate(name, prompt) } },
            onUpdate = { id, name, prompt -> scope.launch { container.mediaPrefs.updateAiTemplate(id, name, prompt) } },
            onDelete = { id -> scope.launch { container.mediaPrefs.deleteAiTemplate(id) } },
        )
    }

    if (showSourceManager) {
        ScrapeSourceManagerDialog(
            sources = jsSources,
            onDismiss = { showSourceManager = false },
            onCreate = { name, code -> scope.launch { container.mediaPrefs.addJsSource(name, code) } },
            onUpdate = { id, name, code -> scope.launch { container.mediaPrefs.updateJsSource(id, name, code) } },
            onDelete = { id -> scope.launch { container.mediaPrefs.deleteJsSource(id) } },
            onToggle = { id, on -> scope.launch { container.mediaPrefs.setJsSourceEnabled(id, on) } },
        )
    }

    if (showPadPickDir) {
        FolderPickerDialog(
            api = container.openApi,
            title = "选择信号目录（${PadSync.SIGNAL_DIR_NAME}）",
            onDismiss = { showPadPickDir = false },
            onPick = { cid, name ->
                showPadPickDir = false
                scope.launch { container.mediaPrefs.setPadSignalDir(cid, name) }
            },
        )
    }

    if (showManualSync) {
        // 手动同步：挑一份信号文件 → 跟库比对 → 按需排同步（见 ManualSignalSyncDialog）
        ManualSignalSyncDialog(
            padSync = container.padSync,
            onDismiss = { showManualSync = false },
            onDone = { report ->
                showManualSync = false
                // 与头像索引那条一样用 Toast：设置页没有自己的 SnackbarHost
                android.widget.Toast.makeText(context, report.note, android.widget.Toast.LENGTH_LONG).show()
            },
        )
    }

    restorePickerKind?.let { kind ->
        // 恢复备份：先选版本（列表从云端现拉），选定后整包下载 + 解压回插，
        // 进度通过 BackupManager.progress 回到设置页的「恢复」行
        BackupRestorePickerDialog(
            backup = container.backupManager,
            kind = kind,
            onDismiss = { restorePickerKind = null },
            onPick = { file ->
                restorePickerKind = null
                // 恢复是长活（下载整包 + 解压 + 回插），一律交给 transferScope：页面没了也跑完。
                // ⚠️ 收尾的 Toast 必须切回主线程：transferScope 跑在 Default 线程池上，
                //    没有 Looper 的线程调 Toast.makeText 直接 NPE（实测整包恢复完崩在收尾）。
                container.transferScope.launch {
                    val r = container.backupManager.restore(kind, file)
                    when (r) {
                        is BackupManager.RestoreResult.Ok -> {
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(context, r.message, android.widget.Toast.LENGTH_LONG).show()
                            }
                            if (r.needsRestart) {
                                // 配置/操作记录是 DataStore 文件覆盖：进程内存里还是旧值，
                                // 不重启的话内存里的旧值随时会把刚恢复的文件盖回去
                                delay(1200)
                                Runtime.getRuntime().exit(0)
                            }
                        }
                        is BackupManager.RestoreResult.Failed -> withContext(Dispatchers.Main) {
                            android.widget.Toast.makeText(context, r.message, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
        )
    }

    // 裁切流程浮层：横竖各裁一次，全部完成才落壁纸偏好。
    // 必须放在主布局**之后**发射：它不是 Dialog、跟主布局是同一个容器 Box 里的兄弟节点，
    // Box 按组合顺序绘制——放在前面会被整页设置内容压在底下（ WallpaperCropFlow 的 BackHandler
    // 也靠后组合才抢得到返回键）
    cropUri?.let { picked ->
        com.open115.pad.ui.theme.WallpaperCropFlow(
            uri = picked,
            onFinished = {
                scope.launch {
                    container.appPrefs.setWallpaper(com.open115.pad.ui.theme.wallpaperBasePath(context))
                }
                cropUri = null
            },
            onCancelled = { cropUri = null },
        )
    }
}

// ---------------- 分类导航 ----------------

/**
 * 分类列表。平板是左侧固定栏（[compact] = false，只显示图标 + 名称），
 * 手机是整页列表（多一行说明和一个右箭头，因为点进去是一次真正的跳转）。
 */
@Composable
private fun CategoryList(
    selected: SettingsCategory?,
    compact: Boolean,
    onSelect: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 一级菜单跟右侧内容组同款卡底：壁纸模式（透明壁纸）下裸列表浮在壁纸上，
    // 右侧卡片不透明度调高后两边反差极大，菜单看着像没画完 —— 垫上同参数的玻璃卡
    // （不透明度跟随「卡片不透明度」），非壁纸模式则与右侧分组卡同为 Card 白底。
    //
    // 结构：外层滚动视口 + 内层贴内容的卡 —— 卡片高度跟随条目数，不再为了撑满整列
    // 在最后一条下面拖出一大段空白（用户报过）；条目超出视口时照常滚动。
    Column(modifier.verticalScroll(rememberScrollState())) {
        Column(
            Modifier
                .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            SettingsCategory.entries.forEachIndexed { i, c ->
                // 行间细分隔线，与右侧内容组的内嵌列表一致；内缩到与行文字起点对齐
                // （容器 8 + 行内 12 + 图标 20 + 间距 12 = 52，去掉容器 8 → 44）
                if (i > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 44.dp),
                        color = AppColors.Divider,
                    )
                }
                val active = c == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) AppColors.AccentSoft else Color.Transparent)
                        .clickable { onSelect(c) }
                        .padding(horizontal = 12.dp, vertical = if (compact) 12.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        c.icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (active) AppColors.AccentDeep else AppColors.TextSecondary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            c.label,
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) AppColors.AccentDeep else AppColors.TextPrimary,
                        )
                        if (compact) {
                            Text(
                                c.blurb,
                                fontSize = 12.sp,
                                color = AppColors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (compact) {
                        Icon(
                            Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = AppColors.TextTertiary,
                        )
                    }
                }
            }
        }
    }
}

/** 手机二级页的顶栏：返回箭头 + 分类名（返回键与箭头同效） */
@Composable
private fun PaneHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onBack)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "返回",
            modifier = Modifier.size(20.dp),
            tint = AppColors.TextSecondary,
        )
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

// ---------------- 内容栏 ----------------

@Composable
private fun SettingsPane(
    section: SettingsSection,
    showTitle: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        Column(
            Modifier
                // 不设 640dp 上限：栏位宽时内容列到不了容器右缘，与上方账号卡的右边缘
                // 错开一截（容器上限 920dp 兜着，行宽不会失控）
                .fillMaxWidth()
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                // 视口顶部圆角：滚动时分组卡从顶边滑出、被视口切成直角很难看
                // （用户报"二级菜单最上部分改圆角"）；给视口裁出与卡片同款的圆角，
                // 卡片贴着圆角边缘滑过。未滚动时与卡片自身圆角重合，无额外变化。
                .clip(RoundedCornerShape(topStart = AppRadius.md, topEnd = AppRadius.md))
                .padding(bottom = 24.dp),
        ) {
            if (showTitle) {
                Text(
                    section.category.label,
                    style = MaterialTheme.typography.titleMedium,
                    // 28 = 卡片左缩进 12 + 卡内行内容 16：标题文字与卡内第一行文字对齐
                    modifier = Modifier.padding(start = 28.dp, top = 10.dp, end = 16.dp),
                )
            }
            Text(
                section.category.blurb,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
                modifier = Modifier.padding(start = 28.dp, top = 4.dp, bottom = 4.dp, end = 16.dp),
            )
            // 账号信息卡收进「账号」分类页：进菜单才展示，不再常驻设置首页顶部
            if (section.category == SettingsCategory.ACCOUNT) {
                UserInfoCard(
                    Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                    full = true,
                )
            }
            // iOS 分组内嵌列表（Inset Grouped）：一组一张 12dp 圆角卡，行间内缩分隔线。
            // 行本身仍是无底 ItemShell——容器给底色、行只负责内容，分隔线内缩 16dp 与文字对齐。
            // 壁纸激活时卡底跟 AppCard 同款玻璃化（不透明度跟随"卡片不透明度"设置）。
            // 只缩左不缩右：右边缘要与上方账号卡齐平（左缩进给分隔线留的呼吸位）。
            section.groups.forEach { g ->
                g.label?.let { SectionHeader(it) }
                Column(
                    Modifier
                        .padding(start = 12.dp)
                        .liquidGlass(RoundedCornerShape(16.dp), elevation = 6.dp),
                ) {
                    g.items.forEachIndexed { i, item ->
                        if (i > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                color = AppColors.Divider,
                            )
                        }
                        SettingItemRow(item, compact)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingItemRow(item: SettingItem, compact: Boolean) {
    when (item) {
        is SwitchItem -> SwitchRow(item)
        is SliderItem -> SliderRow(item)
        is ChoiceItem<*> -> ChoiceRow(item, compact)
        is ActionItem -> ActionRow(item)
        is TextItem -> TextRow(item)
        is InfoItem -> ItemShell(item)
    }
}

/**
 * 文本行：整行可点，点开弹输入框改。
 *
 * 值**单独占一行**（用 [ItemShell] 的内容槽，在说明下方），不挤在标题右边 ——
 * 地址类设置动辄几十个字符，放右边只会剩下一个看不出区别的前缀。
 * 留空 = 用默认值（见 ActorAvatarSource.DEFAULT_BASE），所以不需要"恢复默认"按钮。
 */
@Composable
private fun TextRow(item: TextItem) {
    var editing by remember(item.id) { mutableStateOf(false) }
    var draft by remember(item.id) { mutableStateOf(item.value) }
    ItemShell(
        item = item,
        onClick = {
            draft = item.value
            editing = true
        },
        trailing = {
            Icon(
                Icons.Outlined.Edit,
                contentDescription = "修改",
                tint = AppColors.TextTertiary,
                modifier = Modifier.size(18.dp),
            )
        },
    ) {
        Text(
            item.value.ifBlank { item.placeholder.ifBlank { "未设置" } },
            fontSize = 12.sp,
            color = if (item.value.isBlank()) AppColors.TextTertiary else AppColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (editing) {
        FadeAlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(item.title) },
            text = {
                Column {
                    Text(item.subtitle, fontSize = 13.sp, color = AppColors.TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text(item.placeholder.ifBlank { "填地址" }) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    item.onChange(draft.trim())
                    editing = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
        )
    }
}

/**
 * 行外壳：标题（+ 可选小字）+ 一行短说明（+ 可选 ⓘ 展开的长解释）+ 右侧控件 + 说明下方的内容槽。
 * 五种行共用，保证行高、留白、折叠行为完全一致。
 *
 * 说明默认只占一行（[SettingItem.detail] 非空时截断）—— 原来最长的几条换两行还带括号，
 * 一屏只看得到三四项，这是"乱"的最直接来源。
 */
@Composable
private fun ItemShell(
    item: SettingItem,
    titleColor: Color = AppColors.TextPrimary,
    /** 标题后的小字（滑块的当前值） */
    titleTrailing: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
                    if (titleTrailing != null) {
                        Text(
                            titleTrailing,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.Accent,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                if (item.subtitle.isNotEmpty() || item.detail != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.subtitle.isNotEmpty()) {
                            Text(
                                item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextSecondary,
                                maxLines = if (item.detail != null && !expanded) 1 else Int.MAX_VALUE,
                                overflow = TextOverflow.Ellipsis,
                                // fill = false：说明短的时候 ⓘ 紧跟在文字后面，不会被推到行尾
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (item.detail != null) DetailToggle(expanded) { expanded = !expanded }
                    }
                }
            }
            trailing?.invoke()
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(150)) + expandVertically(tween(150)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
        ) {
            item.detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextTertiary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        extra?.invoke()
    }
}

/** 长解释的展开开关。放在说明文字后面而不是行尾，读的时候视线不用横跨整行 */
@Composable
private fun DetailToggle(expanded: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier
            .padding(start = 4.dp)
            .size(26.dp)
            .clip(CircleShape)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.Info,
            contentDescription = if (expanded) "收起说明" else "详细说明",
            modifier = Modifier.size(16.dp),
            tint = AppColors.TextTertiary,
        )
    }
}

@Composable
private fun SwitchRow(item: SwitchItem) {
    ItemShell(
        item,
        // 整行可点也能切：不必瞄准右边那个开关（原来只有开关本身响应）
        onClick = { item.onChange(!item.checked) },
        trailing = { AppSwitch(checked = item.checked, onCheckedChange = item.onChange) },
    )
}

@Composable
private fun SliderRow(item: SliderItem) {
    ItemShell(
        item,
        titleTrailing = item.valueText,
        extra = {
            AppSlider(
                value = item.value,
                onValueChange = item.onChange,
                valueRange = item.range,
                steps = item.steps,
                valueText = item.valueText,
            )
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(item: ChoiceItem<*>, compact: Boolean) {
    // onClick 必须显式传：AppChip 最后一个参数是 leading 的 composable 槽，
    // 尾随 lambda 会被绑到那里去（onClick 反而报"没传值"）
    val chips: @Composable () -> Unit = {
        item.options.forEach { (label, value) ->
            AppChip(
                label = label,
                selected = value == item.selected,
                onClick = { item.onSelectAny(value) },
            )
        }
    }
    if (compact) {
        // 手机竖屏：胶囊排到标题下方、自动换行。
        // 别塞进右侧 trailing —— 一排胶囊一旦宽过窄屏，就会把标题列压成 0 宽，
        // 文字逐字换行撑出整屏空白，右端选项还会被裁掉。
        ItemShell(
            item,
            extra = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { chips() }
            },
        )
    } else {
        ItemShell(
            item,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { chips() }
            },
        )
    }
}

/** 泛型擦除后 onSelect 收不到具体类型，这里统一转成 Any 再交回去（选项来自同一份列表，类型是安全的） */
@Suppress("UNCHECKED_CAST")
private fun ChoiceItem<*>.onSelectAny(value: Any?) {
    (this as ChoiceItem<Any?>).onSelect(value)
}

@Composable
private fun ActionRow(item: ActionItem) {
    var asking by remember(item.id) { mutableStateOf(false) }
    Column {
        ItemShell(
            item,
            titleColor = if (item.danger) AppColors.RedFg else AppColors.TextPrimary,
            onClick = { if (item.confirm != null) asking = true else item.onClick() },
            // 动作行给个右箭头：否则它和只读信息行长得一模一样，看不出哪个能点
            trailing = {
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.TextTertiary,
                )
            },
        )
        item.progress?.let { p ->
            LinearProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                    .height(3.dp),
            )
        }
    }
    val confirm = item.confirm
    if (asking && confirm != null) {
        ConfirmDialog(
            title = item.title,
            text = confirm,
            confirmText = item.confirmText,
            onConfirm = {
                asking = false
                item.onClick()
            },
            onDismiss = { asking = false },
        )
    }
}

// ---------------- 各分类的条目声明 ----------------

private fun playerSection(
    speedBoost: Float,
    seekSeconds: Int,
    dtLeft: DoubleTapAction,
    dtMiddle: DoubleTapAction,
    dtRight: DoubleTapAction,
    miniProgress: Boolean,
    rememberBrightness: Boolean,
    softwareDecode: Boolean,
    subtitleTextSize: Float,
    subtitleBottomPercent: Int,
    onSpeedBoost: (Float) -> Unit,
    onSeekSeconds: (Int) -> Unit,
    onDtLeft: (DoubleTapAction) -> Unit,
    onDtMiddle: (DoubleTapAction) -> Unit,
    onDtRight: (DoubleTapAction) -> Unit,
    onMiniProgress: (Boolean) -> Unit,
    onRememberBrightness: (Boolean) -> Unit,
    onSoftwareDecode: (Boolean) -> Unit,
    onSubtitleTextSize: (Float) -> Unit,
    onSubtitleBottomPercent: (Float) -> Unit,
    showClock: Boolean,
    showBattery: Boolean,
    showNetSpeed: Boolean,
    showSpecBadge: Boolean,
    onShowClock: (Boolean) -> Unit,
    onShowBattery: (Boolean) -> Unit,
    onShowNetSpeed: (Boolean) -> Unit,
    onShowSpecBadge: (Boolean) -> Unit,
): SettingsSection = section(SettingsCategory.PLAYER) {
    group("播放")
    switch(
        id = "software_decode",
        title = "软件解码",
        subtitle = "花屏、黑屏或起播失败时开启，重进播放器生效",
        detail = "默认硬解，更省电；开启后改用 CPU 软解，必要时自动回退硬解。",
        checked = softwareDecode,
        onChange = onSoftwareDecode,
    )
    switch(
        id = "mini_progress",
        title = "常驻迷你进度条",
        subtitle = "控制栏隐藏时，底部保留细进度条",
        checked = miniProgress,
        onChange = onMiniProgress,
    )
    switch(
        id = "remember_brightness",
        title = "记忆上次播放亮度",
        subtitle = "记住上次播放亮度，下次直接沿用",
        detail = "关闭后每次使用系统亮度。",
        checked = rememberBrightness,
        onChange = onRememberBrightness,
    )

    group("手势")
    slider(
        id = "speed_boost",
        title = "长按倍速",
        valueText = String.format(java.util.Locale.CHINA, "x%.1f", speedBoost),
        value = speedBoost,
        range = 1.5f..4f,
        steps = 4,
        subtitle = "长按画面倍速播放，松手恢复",
        onChange = onSpeedBoost,
    )
    // 4 档离散值：滑块走的是下标，回调里再映射回秒数
    val seekOptions = listOf(5, 10, 15, 30)
    val seekIndex = seekOptions.indexOf(seekSeconds).coerceAtLeast(0).toFloat()
    slider(
        id = "seek_seconds",
        title = "双击快进 / 快退步长",
        valueText = "${seekSeconds} 秒",
        value = seekIndex,
        range = 0f..3f,
        steps = 2,
        subtitle = "双击快退 / 快进跳转的秒数",
        onChange = { v -> onSeekSeconds(seekOptions[v.toInt().coerceIn(0, seekOptions.lastIndex)]) },
    )
    // 三区动作各自可配：选项文案把当前步长带出来，改上面的滑块这里跟着变
    val dtOptions = listOf(
        "快退 ${seekSeconds} 秒" to DoubleTapAction.REWIND,
        "快进 ${seekSeconds} 秒" to DoubleTapAction.FORWARD,
        "播放 / 暂停" to DoubleTapAction.PLAY_PAUSE,
        "无操作" to DoubleTapAction.NONE,
    )
    choice(
        id = "doubletap_left",
        title = "双击左区",
        subtitle = "左侧区域双击",
        options = dtOptions,
        selected = dtLeft,
        onSelect = onDtLeft,
    )
    choice(
        id = "doubletap_middle",
        title = "双击中区",
        subtitle = "中间区域双击",
        options = dtOptions,
        selected = dtMiddle,
        onSelect = onDtMiddle,
    )
    choice(
        id = "doubletap_right",
        title = "双击右区",
        subtitle = "右侧区域双击",
        options = dtOptions,
        selected = dtRight,
        onSelect = onDtRight,
    )

    group("外挂字幕")
    slider(
        id = "subtitle_size",
        title = "字号",
        valueText = "%d sp".format(subtitleTextSize.roundToInt()),
        value = subtitleTextSize,
        range = 12f..50f,
        steps = 19,
        onChange = onSubtitleTextSize,
    )
    slider(
        id = "subtitle_pos",
        title = "位置",
        valueText = if (subtitleBottomPercent <= 0) "贴底（默认）" else "上移 ${subtitleBottomPercent}%",
        value = subtitleBottomPercent.toFloat(),
        range = 0f..50f,
        steps = 9,
        subtitle = "底部内容遮挡时上移字幕",
        onChange = onSubtitleBottomPercent,
    )

    // 从「界面」分区搬进来的：这四项描述的是播放器全屏时的右上角状态栏，
    // 放在界面设置里用户找不到（原位置在界面组的尾部，与播放器相隔一整页）
    group("全屏播放时右上角")
    switch("hud_clock", "显示实时时间", "显示系统时间", checked = showClock, onChange = onShowClock)
    switch("hud_battery", "显示电池电量", "显示电池图标与电量", checked = showBattery, onChange = onShowBattery)
    switch("hud_netspeed", "显示实时网速", "显示当前缓冲速度", checked = showNetSpeed, onChange = onShowNetSpeed)
    switch("hud_spec", "显示规格标签", "显示分辨率、HDR、帧率与编码", checked = showSpecBadge, onChange = onShowSpecBadge)
}

private fun uiSection(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    wallpaperUri: String?,
    wallpaperMask: Float,
    wallpaperBlur: Float,
    glassCardAlpha: Float,
    glassGapDp: Int,
    onPickWallpaper: () -> Unit,
    onClearWallpaper: () -> Unit,
    onWallpaperMask: (Float) -> Unit,
    onWallpaperBlur: (Float) -> Unit,
    onGlassCardAlpha: (Float) -> Unit,
    onGlassGapDp: (Int) -> Unit,
    startPage: StartPage,
    onStartPage: (StartPage) -> Unit,
    videoStrip: Boolean,
    onVideoStrip: (Boolean) -> Unit,
    newMarkEnabled: Boolean,
    onNewMarkEnabled: (Boolean) -> Unit,
): SettingsSection = section(SettingsCategory.UI) {
    choice(
        id = "theme",
        title = "外观",
        subtitle = "明亮 / 黑暗 / 跟随系统",
        detail = "仅影响文件、传输、设置等页面；媒体库与播放器始终为深色。",
        options = listOf("明亮" to ThemeMode.LIGHT, "黑暗" to ThemeMode.DARK, "跟随系统" to ThemeMode.SYSTEM),
        selected = themeMode,
        onSelect = onThemeMode,
    )

    choice(
        id = "start_page",
        title = "启动首页",
        subtitle = "启动后默认显示的页面（下次启动生效）",
        options = listOf("文件" to StartPage.FILES, "媒体库" to StartPage.MEDIA),
        selected = startPage,
        onSelect = onStartPage,
    )

    switch(
        id = "video_strip",
        title = "列表里显示视频预览条",
        subtitle = "视频行下方显示 2~10 帧预览（可横滑）",
        detail = "每帧约 376KB 流量；关闭后不再显示，已缓存的帧仍可在「存储与缓存」中清理。",
        checked = videoStrip,
        onChange = onVideoStrip,
    )
    switch(
        id = "new_mark",
        title = "新入库红点标记",
        subtitle = "新出现的条目显示红点，打开或操作后消失",
        detail = "只标开启后新出现的条目；文件夹不重复标内部文件。",
        checked = newMarkEnabled,
        onChange = onNewMarkEnabled,
    )

    group("壁纸（仅明亮模式显示）")
    action(
        id = "wallpaper_pick",
        title = "选择壁纸图片",
        subtitle = if (wallpaperUri != null) "已设置，点按更换" else "从设备选取一张图片",
        onClick = onPickWallpaper,
    )
    if (wallpaperUri != null) {
        action(
            id = "wallpaper_clear",
            title = "恢复默认背景",
            subtitle = "移除壁纸，回到纯色背景",
            danger = true,
            confirm = "确定移除壁纸？",
        ) { onClearWallpaper() }
        slider(
            id = "wallpaper_mask",
            title = "遮罩强度",
            valueText = "${(wallpaperMask * 100).roundToInt()}%",
            value = wallpaperMask,
            range = 0f..1f,
            // 三根百分比滑块一律 10% 一格（steps = 间隔数，9 → 0/10/…/100 共 11 档）。
            // 早先这两根是 10（每格 9.09%，显示成 9%、18%…），跟「卡片不透明度」对不齐
            steps = 9,
            subtitle = "白色遮罩越强，文字越清楚",
            onChange = onWallpaperMask,
        )
        slider(
            id = "wallpaper_blur",
            title = "模糊强度",
            valueText = "${(wallpaperBlur * 100).roundToInt()}%",
            value = wallpaperBlur,
            range = 0f..1f,
            steps = 9,
            subtitle = "越高越朦胧",
            onChange = onWallpaperBlur,
        )
        slider(
            id = "glass_card_alpha",
            title = "卡片不透明度",
            valueText = "${(glassCardAlpha * 100).roundToInt()}%",
            value = glassCardAlpha,
            range = 0f..1f,
            steps = 9,
            subtitle = "玻璃卡底色不透明度，越低越通透",
            onChange = onGlassCardAlpha,
        )
        slider(
            id = "glass_gap",
            title = "行间缝隙",
            valueText = "$glassGapDp dp",
            value = glassGapDp.toFloat(),
            range = 0f..16f,
            steps = 7,
            subtitle = "卡片之间的间距（列表与网格均生效）",
            onChange = { onGlassGapDp(it.roundToInt()) },
        )
    }
}

private fun downloadSection(
    autoSubmitClipboard: Boolean,
    onAutoSubmitClipboard: (Boolean) -> Unit,
): SettingsSection = section(SettingsCategory.DOWNLOAD) {
    switch(
        id = "clipboard_auto",
        title = "剪贴板链接自动提交",
        subtitle = "复制下载链接后，切回应用自动提交",
        detail = "关闭后提交前会确认；支持磁力、电驴、直链与网盘分享。",
        checked = autoSubmitClipboard,
        onChange = onAutoSubmitClipboard,
    )
    info(
        id = "external_intent",
        title = "外部唤起下载",
        subtitle = "支持 mypad://、pan115://、magnet:、ed2k: 与系统分享",
        detail = "外部唤起会直接提交，不再确认。",
    )
}

/**
 * 后台任务：任务进行时防止被杀。
 *
 * 两行分工：开关管"要不要挂前台服务"（[KeepAliveService]），动作行管系统侧的电池优化白名单
 * —— 后者是国产 ROM 的第二层保底，用户可能只想加白名单、不想看常驻通知，所以分成两行而不是
 * 一个开关包办。副标题会显示白名单当前状态（在系统里改的，进页面/回前台时重读）。
 */
private fun taskSection(
    keepAlive: Boolean,
    batteryWhitelisted: Boolean,
    apiRateMs: Long,
    onKeepAlive: (Boolean) -> Unit,
    onRequestBattery: () -> Unit,
    onApiRate: (Long) -> Unit,
): SettingsSection = section(SettingsCategory.TASK) {
    group("请求限速（防 115 频控）")
    choice(
        id = "api_rate",
        title = "全局请求间隔",
        subtitle = if (apiRateMs <= 0) {
            "已关闭：不限制请求频率"
        } else {
            "相邻请求至少间隔 ${apiRateMs}ms"
        },
        detail = "限制文件、搜索、改名、删除等日常接口请求，连点或批量操作时自动拉平。" +
            "图片、视频、上传分片以及媒体库扫描和分类整理不受影响。",
        options = com.open115.pad.data.AppPrefs.API_RATE_OPTIONS,
        selected = apiRateMs,
        onSelect = onApiRate,
    )
    group("保持运行")
    switch(
        id = "keep_alive",
        title = "任务进行时防止被杀",
        subtitle = if (keepAlive) {
            "已开启：有任务时显示常驻通知"
        } else {
            "已关闭：后台任务可能被系统中断"
        },
        detail = "扫描、上传、重命名等本机任务在后台或锁屏时可能被中断。" +
            "开启后任务期间启用前台服务，并显示常驻通知；任务结束自动消失。系统下载与 115 云下载不受影响。",
        checked = keepAlive,
        onChange = onKeepAlive,
    )
    action(
        id = "battery_whitelist",
        title = "电池优化白名单",
        subtitle = if (batteryWhitelisted) {
            "已在白名单"
        } else {
            "未加入，点此前往系统设置"
        },
        detail = "部分系统的省电策略会额外杀后台，加入白名单可减少误杀。" +
            "自启动、后台弹出界面等权限仍需在系统设置中手动开启。",
        onClick = onRequestBattery,
    )
    info(
        id = "keep_alive_note",
        title = "从最近任务里划掉应用，任务仍会停止",
        subtitle = "只能靠系统自启动 / 后台白名单兜底",
    )
}

/**
 * 备份分类：四类数据（配置 / 媒体库数据 / 文件操作记录 / 媒体库记录）各自
 * 开关 + 间隔 + 立即备份 + 选版本恢复。数据来源与实现见 data/BackupManager.kt。
 *
 * 结果提示用 Toast：设置页没有 snackbar 宿主，而 lastAt 更新会自动把各行副标题刷成
 * "上次：刚刚" —— 成功走行内反馈，失败/需要重启的动作用 Toast 兜底。
 */
@Composable
private fun backupSection(
    backup: BackupManager,
    backupPrefs: BackupPrefs,
    scope: CoroutineScope,
    /** 比页面活得久的 scope（transferScope）：备份/恢复不随本页销毁被砍 */
    backgroundScope: CoroutineScope,
    /** 打开"选择备份版本"弹层：版本列表与恢复动作在页面层（那里才有 Toast/重启收尾） */
    onPickRestore: (BackupKind) -> Unit,
): SettingsSection {
    val context = LocalContext.current
    // 备份进度是 BackupManager 里的 StateFlow：谁启动的、跑了多久都记在那边，
    // 手动备份切页再回来时这里照样能接上（协程本身在 backgroundScope 里跑）
    val bp by backup.progress.collectAsState()

    val configState by backupPrefs.state(BackupKind.CONFIG).collectAsState(BackupPrefs.KindState(false, 24, 0))
    val oplogState by backupPrefs.state(BackupKind.OPLOG).collectAsState(BackupPrefs.KindState(false, 24, 0))
    val mediaState by backupPrefs.state(BackupKind.MEDIA).collectAsState(BackupPrefs.KindState(false, 0, 0))
    val states = mapOf(
        BackupKind.CONFIG to configState,
        BackupKind.OPLOG to oplogState,
        BackupKind.MEDIA to mediaState,
    )

    fun toast(text: String) {
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
    }

    // 从本地导入：一个 launcher 管三类（循环内别直接 remember —— 位置记忆化会串），
    // 触发时先记下是哪个 kind，选完回来按它恢复
    var importKind by remember { mutableStateOf<BackupKind?>(null) }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val kind = importKind
        importKind = null
        if (uri != null && kind != null && !bp.running) {
            backgroundScope.launch {
                val r = backup.restoreLocal(kind, uri)
                withContext(Dispatchers.Main) {
                    toast("「${kind.label}」$r")
                    if (r is BackupManager.RestoreResult.Ok && r.needsRestart) {
                        // 配置/操作记录是 DataStore 文件覆盖：进程内存里还是旧值，不重启的话
                        // 内存里的旧值随时会把刚恢复的文件盖回去 —— 与云端恢复同一收尾
                        delay(1200)
                        Runtime.getRuntime().exit(0)
                    }
                }
            }
        }
    }

    // 各类导出包的预估大小（源字节和）：组合期拉一次，够导出行的副标题用
    val estimates = remember { mutableStateMapOf<BackupKind, Long>() }
    LaunchedEffect(Unit) {
        for (k in BackupKind.entries) {
            estimates[k] = backup.estimateSize(k)
        }
    }

    return section(SettingsCategory.BACKUP) {
        info(
            id = "backup_dir",
            title = "备份目录",
            subtitle = "云端「115Pad备份」目录，每类保留最近 ${BackupManager.KEEP} 份",
        )
        for (kind in BackupKind.entries) {
            val st = states.getValue(kind)
            val backingUp = bp.running && bp.kind == kind && bp.mode == BackupProgress.Mode.Backup
            val restoringNow = bp.running && bp.kind == kind && bp.mode == BackupProgress.Mode.Restore
            group(kind.label)
            switch(
                id = "backup_auto_${kind.key}",
                title = "自动备份",
                subtitle = "按下方间隔自动备份",
                checked = st.enabled,
                onChange = { v -> scope.launch { backupPrefs.setEnabled(kind, v) } },
            )
            choice(
                id = "backup_interval_${kind.key}",
                title = "自动备份间隔",
                subtitle = if (st.lastAt > 0) "上次备份：" + Format.ago(st.lastAt) else "尚未备份过",
                // 媒体库含几百 MB 图片缓存，默认"仅手动"（一般只在换机/恢复时用）
                options = if (kind == BackupKind.MEDIA) {
                    listOf("仅手动" to 0, "12 小时" to 12, "24 小时" to 24, "3 天" to 72, "7 天" to 168)
                } else {
                    listOf("12 小时" to 12, "24 小时" to 24, "3 天" to 72, "7 天" to 168)
                },
                selected = st.intervalHours,
                onSelect = { v -> scope.launch { backupPrefs.setIntervalHours(kind, v) } },
            )
            action(
                id = "backup_now_${kind.key}",
                title = "立即备份${kind.label}",
                subtitle = when {
                    backingUp -> "正在备份… ${bp.phaseLabel}" + if (bp.percent > 0) " ${bp.percent}%" else ""
                    st.lastAt > 0 -> "上次：" + Format.ago(st.lastAt)
                    else -> "从未备份"
                },
                // 打包按字节、上传按分片，都折成了 0..1 的行内进度条（备份正在别的页面跑也能看到）
                progress = if (backingUp) bp.percent / 100f else null,
                onClick = {
                    // ★ 发到 backgroundScope：本页销毁（切页/返回）不会连坐协程；
                    //   真正的一次一个由 BackupManager 里的锁兜着（自动备份同时到点也不会撞上）
                    if (!bp.running) {
                        backgroundScope.launch {
                            val r = backup.backup(kind)
                            // Toast 必须回主线程：backgroundScope 在 Default 线程池上，没 Looper（实测会 NPE）
                            withContext(Dispatchers.Main) { toast("「${kind.label}」$r") }
                        }
                    }
                },
            )
            action(
                id = "backup_restore_${kind.key}",
                title = "恢复${kind.label}",
                subtitle = when {
                    restoringNow -> "正在恢复… ${bp.phaseLabel}" + if (bp.percent > 0) " ${bp.percent}%" else ""
                    else -> "选择要恢复的版本" + when (kind) {
                        BackupKind.CONFIG, BackupKind.OPLOG -> "（完成后需重启）"
                        BackupKind.MEDIA -> "（覆盖库数据，图片合并）"
                        else -> ""
                    }
                },
                // 下载按字节、解压/回插按读取进度，都和备份一样折成行内进度条
                progress = if (restoringNow) bp.percent / 100f else null,
                onClick = { onPickRestore(kind) },
            )
            val est = estimates[kind] ?: 0L
            val exporting = bp.running && bp.kind == kind && bp.mode == BackupProgress.Mode.Export
            action(
                id = "backup_export_${kind.key}",
                title = "导出${kind.label}到本地",
                subtitle = when {
                    exporting -> "正在导出… ${bp.phaseLabel}" + if (bp.percent > 0) " ${bp.percent}%" else ""
                    est > 0L -> "保存到 Download/115OpenPad/（约 ${Format.size(est)}）"
                    else -> "保存到 Download/115OpenPad/"
                },
                // 导出与备份共用同一条进度流（Mode.Export），行内进度条同样折 0..1
                progress = if (exporting) bp.percent / 100f else null,
                onClick = {
                    if (!bp.running) {
                        backgroundScope.launch {
                            val r = backup.exportLocal(kind)
                            // Toast 必须回主线程：backgroundScope 在 Default 线程池上，没 Looper（见「立即备份」行）
                            withContext(Dispatchers.Main) { toast("「${kind.label}」$r") }
                        }
                    }
                },
            )
            action(
                id = "backup_import_${kind.key}",
                title = "从本地导入${kind.label}",
                subtitle = when {
                    // 本地导入与云端恢复共用 Mode.Restore：两行的进度条会同时亮（同一条流，两行都认）
                    restoringNow -> "正在导入… ${bp.phaseLabel}" + if (bp.percent > 0) " ${bp.percent}%" else ""
                    else -> "从本机 zip 恢复" + when (kind) {
                        BackupKind.CONFIG, BackupKind.OPLOG -> "（完成后需重启）"
                        BackupKind.MEDIA -> "（覆盖库数据，图片合并）"
                        else -> ""
                    }
                },
                progress = if (restoringNow) bp.percent / 100f else null,
                onClick = {
                    importKind = kind
                    importPicker.launch(arrayOf("application/zip"))
                },
            )
        }
    }
}

/** 「动态」挡位在滑块上的位置：就是 PlayerCache.CACHE_DYNAMIC（4096 + 一格 128） */
private const val DYN_POS = com.open115.pad.player.PlayerCache.CACHE_DYNAMIC

private fun storageSection(
    playerCacheEnabled: Boolean,
    playerCacheMaxMb: Int,
    playerPrefetchEnabled: Boolean,
    previewCacheMaxMb: Int,
    mediaCacheEnabled: Boolean,
    mediaCacheMaxMb: Long,
    unlimitedPos: Long,
    usage: CacheUsage,
    onPlayerCacheEnabled: (Boolean) -> Unit,
    onPlayerCacheMaxMb: (Int) -> Unit,
    onPlayerPrefetchEnabled: (Boolean) -> Unit,
    /** 清空播放缓存（播放器下载的视频分片） */
    onClearPlayerCache: () -> Unit,
    onMediaCacheEnabled: (Boolean) -> Unit,
    onMediaCacheMaxMb: (Long) -> Unit,
    onClearMedia: () -> Unit,
    onClearHuge: () -> Unit,
    /** 预览图缓存上限（MB）改了就存，调小会立刻淘汰一次 */
    onPreviewCacheMaxMb: (Int) -> Unit,
    /** 清空视频预览图缓存（文件页视频缩略图用的那套） */
    onClearPreview: () -> Unit,
    onClearImage: () -> Unit,
): SettingsSection {
    val mp = com.open115.pad.data.media.MediaPrefs
    val pp = com.open115.pad.data.PreviewPrefs
    return section(SettingsCategory.STORAGE) {
        group("播放")
        switch(
            id = "player_cache",
            title = "播放缓存",
            subtitle = "缓存看过的视频分片，回看或重进直接读取",
            detail = "超过上限自动淘汰最久未用的分片；退出登录会清空。",
            checked = playerCacheEnabled,
            onChange = onPlayerCacheEnabled,
        )
        slider(
            id = "player_cache_max",
            title = "缓存上限",
            // 最右端点是「动态」挡（内部存 4224 = PlayerCache.CACHE_DYNAMIC）：上限交给这部片自己算
            valueText = if (playerCacheMaxMb == com.open115.pad.player.PlayerCache.CACHE_DYNAMIC) {
                "动态（片长的 5%）"
            } else {
                "$playerCacheMaxMb MB"
            },
            value = (if (playerCacheMaxMb == com.open115.pad.player.PlayerCache.CACHE_DYNAMIC) {
                DYN_POS
            } else {
                playerCacheMaxMb
            }).toFloat(),
            range = 128f..DYN_POS.toFloat(),
            // 128MB 一格；末位是「动态」挡（比 4096 多一格）
            steps = (DYN_POS - 128) / 128 - 1,
            subtitle = "播放缓存上限，建议不低于 512MB（4K 单块约 25~50MB）",
            detail = "「动态」按片长的 5% 计算，短片按整片缓存。缓存满后按当前进度滚动，保留最近 2 分钟便于回退。",
            onChange = { v ->
                val mb = (v / 128).toInt() * 128
                onPlayerCacheMaxMb(
                    if (mb >= DYN_POS) com.open115.pad.player.PlayerCache.CACHE_DYNAMIC else mb,
                )
            },
        )
        switch(
            id = "player_prefetch",
            title = "预下载",
            subtitle = "播放时向后预下载，进度条淡蓝段显示已缓存范围",
            detail = "缓存占用上面设定的空间，不使用内存；回看或重进无需重新下载。" +
                "缓存满后按进度滚动，保留最近 2 分钟；蜂窝网络下不预下载。",
            checked = playerPrefetchEnabled,
            onChange = onPlayerPrefetchEnabled,
        )
        action(
            id = "player_clear",
            title = "清空播放缓存",
            subtitle = if (usage.ready) "已下载的视频分片，当前 ${fmtBytes(usage.videoBytes)}" else "计算中…",
            detail = "只包含云端片源的已下载分片；清空后回看需重新下载。",
            confirm = "清空已缓存的视频分片？回看时需重新下载。",
            onClick = onClearPlayerCache,
        )

        group("媒体库")
        switch(
            id = "media_cache",
            title = "媒体库缓存",
            subtitle = "缓存海报与 .nfo，减少接口调用",
            detail = "关闭后不再读写磁盘缓存，已有缓存不会被删除。",
            checked = mediaCacheEnabled,
            onChange = onMediaCacheEnabled,
        )
        // 最右端点是「不限制」挡（内部存 0），行程比 MAX_MAX_MB 多一步
        slider(
            id = "media_cache_max",
            title = "缓存上限",
            valueText = if (mediaCacheMaxMb == mp.UNLIMITED_MB) "不限制" else "$mediaCacheMaxMb MB",
            value = (if (mediaCacheMaxMb == mp.UNLIMITED_MB) unlimitedPos else mediaCacheMaxMb).toFloat(),
            range = mp.MIN_MAX_MB.toFloat()..unlimitedPos.toFloat(),
            // Slider 的 steps 是"两端点之间的刻度数"，所以要减 1
            steps = mediaCacheSliderSteps(),
            subtitle = "上限用于海报，简介另占 5%",
            onChange = { v ->
                val mb = (v / mp.STEP_MB).toInt().toLong() * mp.STEP_MB
                onMediaCacheMaxMb(if (mb >= unlimitedPos) mp.UNLIMITED_MB else mb)
            },
        )
        action(
            id = "media_clear",
            title = "清空媒体库缓存",
            subtitle = if (usage.ready) {
                "海报 ${fmtBytes(usage.mediaPosterBytes)} · 简介 ${fmtBytes(usage.mediaTextBytes)}"
            } else "计算中…",
            confirm = "清空已缓存的海报与简介？下次将重新下载。",
            onClick = onClearMedia,
        )

        group("图片")
        // 上限滑块放在「清除」上面：先设上限（自动淘汰最久没看的），不够再手动清空。
        // 滑块只走 STEP_MB 的整数倍，所以 onChange 里先取整再存（跟播放缓存上限同一套）
        slider(
            id = "preview_cache_max",
            title = "预览缓存上限",
            valueText = "$previewCacheMaxMb MB",
            value = previewCacheMaxMb.toFloat(),
            range = pp.MIN_MAX_MB.toFloat()..pp.MAX_MAX_MB.toFloat(),
            steps = (pp.MAX_MAX_MB - pp.MIN_MAX_MB) / pp.STEP_MB - 1,
            subtitle = "超出后淘汰最久未用的封面与预览帧",
            detail = "调小上限会立即淘汰一次；命中缓存可减少重新抓帧的流量。",
            onChange = { v -> onPreviewCacheMaxMb((v / pp.STEP_MB).toInt() * pp.STEP_MB) },
        )
        action(
            id = "preview_clear",
            title = "清除视频预览缓存",
            subtitle = if (usage.ready) "列表缩略图 + 预览条，当前 ${fmtBytes(usage.previewBytes)}" else "计算中…",
            detail = "包含视频封面与 2~10 帧预览条，抓取时每帧约 376KB 流量；清空后下次打开列表会重新抓取。",
            confirm = "清空已缓存的视频预览图？再看列表会重新抓取。",
            onClick = onClearPreview,
        )
        action(
            id = "huge_clear",
            title = "清除超大图缓存",
            subtitle = if (usage.ready) "超过 10MB 的原图，当前 ${fmtBytes(usage.hugeBytes)}" else "计算中…",
            detail = "超过 200MB 自动淘汰最久未用的原图。",
            confirm = "清空已落盘的超大图？下次打开会重新下载。",
            onClick = onClearHuge,
        )
        action(
            id = "image_clear",
            title = "清除图片缓存",
            subtitle = if (usage.ready) "画廊原图与缩略图，当前 ${fmtBytes(usage.imageBytes)}" else "计算中…",
            detail = "最多占用 250MB，超出自动淘汰最久未用的图片。",
            confirm = "清空已缓存的画廊图片？下次浏览会重新下载。",
            onClick = onClearImage,
        )
    }
}

/**
 * 流水线同步：服务器（刮削流水线）每轮刮完会往 115 里写一份「本次变了哪些目录」的信号文件，
 * 这里只是开关与观察窗口 —— 真正干活的是 [PadSync]，它按间隔在后台轮询。
 */
private fun pipelineSection(
    enabled: Boolean,
    dirName: String,
    pollMinutes: Int,
    lastAt: Long,
    note: String,
    onEnabled: (Boolean) -> Unit,
    onPollMinutes: (Int) -> Unit,
    onPickDir: () -> Unit,
    onManualSync: () -> Unit,
    onSyncNow: () -> Unit,
): SettingsSection = section(SettingsCategory.PIPELINE) {
    group("流水线同步")
    switch(
        id = "pad_enabled",
        title = "自动同步",
        subtitle = if (enabled) "每 $pollMinutes 分钟检查一次" else "已关闭",
        detail = "服务器每轮刮削后会写入变动清单，只重扫其中的目录。无新信号时每轮仅一次列目录请求。",
        checked = enabled,
        onChange = onEnabled,
    )
    choice(
        id = "pad_poll_minutes",
        title = "轮询间隔",
        subtitle = "信号写入后最迟多久处理",
        options = listOf("5 分钟" to 5, "10 分钟" to 10, "30 分钟" to 30, "1 小时" to 60),
        selected = pollMinutes,
        onSelect = onPollMinutes,
    )
    action(
        id = "pad_dir",
        title = "信号目录",
        subtitle = dirName.ifBlank { "自动查找（媒体库根或上一级）" },
        detail = "默认在媒体库根或上一级查找 ${PadSync.SIGNAL_DIR_NAME}；放在别处时手动选择该目录。",
        onClick = onPickDir,
    )
    action(
        id = "pad_sync_now",
        title = "立即同步",
        subtitle = note.ifBlank { "还没同步过" },
        detail = "立即读取一次信号，把变动目录加入扫描队列；不等下一轮轮询。",
        onClick = onSyncNow,
    )
    action(
        id = "pad_manual_sync",
        title = "手动同步文件…",
        subtitle = "选择信号文件，比对后按需同步",
        detail = "自动同步失败或想指定某轮结果时使用；会标出已同步 / 未同步的目录，可只同步未同步项。不推进轮询进度。",
        onClick = onManualSync,
    )
    info(
        id = "pad_last",
        title = "上次同步",
        subtitle = Format.ago(lastAt),
        detail = "最近一次成功同步的时间。",
    )
    info(
        id = "pad_signal_format",
        title = "信号文件格式",
        subtitle = "自己搭流水线看这里",
        detail = "JSON 文件名用时间戳（如 20260928-103138.json）：\n" +
            "{\n" +
            "  \"dirs\": [\"/媒体库根/子目录/abc-123 示例演员\"],\n" +
            "  \"gone\": [\"/媒体库根/abc-123\"]\n" +
            "}\n" +
            "· dirs：需重扫的影片目录（必须位于媒体库根下；重刮老片也要写入）\n" +
            "· gone：已移走或删除的目录，可省略\n" +
            "· 只处理未读过的新文件，不要修改已写入的文件\n" +
            "· 可选字段 codes / actors 仅用于日志排查",
    )
}

private fun labSection(
    labFilterEnabled: Boolean,
    onLabFilterEnabled: (Boolean) -> Unit,
    labDanmuEnabled: Boolean,
    labDanmuApi: String,
    onLabDanmuEnabled: (Boolean) -> Unit,
    onEditDanmuApi: () -> Unit,
    /** 实验室：API 访问统计开关与两块只读读数 */
    apiStatsEnabled: Boolean,
    onApiStatsEnabled: (Boolean) -> Unit,
    apiStatsSummary: String,
    apiStatsSnapshot: String,
    onClearApiStats: () -> Unit,
    avatarSourceEnabled: Boolean,
    avatarSourceUrl: String,
    /** 动作行的副标题：索引状态 / 出错信息 */
    avatarIndexNote: String,
    /** 覆盖率一句话（空 = 还没算过） */
    avatarCoverageNote: String,
    onAvatarSourceEnabled: (Boolean) -> Unit,
    onAvatarSourceUrl: (String) -> Unit,
    onRefreshAvatarIndex: () -> Unit,
    /** 元数据刮削（TMDB）：地址与 key 全都不写死，用户自填（国内要填自建反代或代理） */
    tmdbApiBase: String,
    tmdbImageBase: String,
    tmdbApiKey: String,
    /** 刮削专用代理地址（空 = 直连）；TMDB 直连不通时填自己的代理 */
    tmdbProxy: String,
    onTmdbApiBase: (String) -> Unit,
    onTmdbImageBase: (String) -> Unit,
    onTmdbApiKey: (String) -> Unit,
    onTmdbProxy: (String) -> Unit,
    /** HTTP 服务源：服务基址 + token（都空 = 不启用） */
    metatubeUrl: String,
    metatubeToken: String,
    onMetatubeUrl: (String) -> Unit,
    onMetatubeToken: (String) -> Unit,
    /** 刮削写回的剧照张数上限（0 = 不限制） */
    scrapeStillsMax: Int,
    onScrapeStillsMax: (Int) -> Unit,
    /** 单片刮削「搜完 5 秒无操作自动刮第一条」开关（默认关） */
    scrapeAutoFirst: Boolean,
    onScrapeAutoFirst: (Boolean) -> Unit,
    /** AI 检索词（可选）：OpenAI 兼容端点/key/模型；模板库 + 各场景默认模板 */
    aiEndpoint: String,
    aiApiKey: String,
    aiModel: String,
    aiTemplateOptions: List<Pair<String, String>>,
    aiScrapeTpl: String,
    aiRenameTpl: String,
    onAiEndpoint: (String) -> Unit,
    onAiApiKey: (String) -> Unit,
    onAiModel: (String) -> Unit,
    onAiScrapeTpl: (String) -> Unit,
    onAiRenameTpl: (String) -> Unit,
    onManageTemplates: () -> Unit,
    /** 元数据源(插件) */
    sourceOptions: List<Pair<String, String>>,
    selectedSourceId: String,
    jsDirLabel: String,
    onSetSource: (String) -> Unit,
    onManageSources: () -> Unit,
    onPickJsDir: () -> Unit,
    /** 磁力搜索（MCP）：云下载页的搜索入口，端点+Token 在实验室配 */
    labMagnetEnabled: Boolean,
    labMagnetEndpoint: String,
    labMagnetToken: String,
    /** 「测试连接」的当前状态一句话（空 = 没测过） */
    magnetTestNote: String,
    /** 磁力预览（另一个第三方服务，与搜索源独立） */
    labMagnetPreviewEnabled: Boolean,
    labMagnetPreviewEndpoint: String,
    onLabMagnetEnabled: (Boolean) -> Unit,
    onLabMagnetEndpoint: (String) -> Unit,
    onLabMagnetToken: (String) -> Unit,
    onLabMagnetPreviewEnabled: (Boolean) -> Unit,
    onLabMagnetPreviewEndpoint: (String) -> Unit,
    /** 视频替换（FilesPrefs）：文件页多选栏的「替换」键，把新源换进媒体库对应影片 */
    labVideoReplaceEnabled: Boolean,
    onLabVideoReplaceEnabled: (Boolean) -> Unit,
    /** 替换时写入 nfo 的自定义标签（逗号/顿号/换行分隔） */
    videoReplaceTags: String,
    onVideoReplaceTags: (String) -> Unit,
    onTestMagnet: () -> Unit,
): SettingsSection = section(SettingsCategory.LAB) {
    labPlayerItems(
        labFilterEnabled = labFilterEnabled,
        onLabFilterEnabled = onLabFilterEnabled,
        labDanmuEnabled = labDanmuEnabled,
        onLabDanmuEnabled = onLabDanmuEnabled,
        labDanmuApi = labDanmuApi,
        onEditDanmuApi = onEditDanmuApi,
    )
    labApiStatsItems(
        apiStatsEnabled = apiStatsEnabled,
        onApiStatsEnabled = onApiStatsEnabled,
        apiStatsSummary = apiStatsSummary,
        apiStatsSnapshot = apiStatsSnapshot,
        onClearApiStats = onClearApiStats,
    )
    labScrapeSourceItems(
        sourceOptions = sourceOptions,
        selectedSourceId = selectedSourceId,
        tmdbApiKey = tmdbApiKey,
        tmdbApiBase = tmdbApiBase,
        tmdbImageBase = tmdbImageBase,
        metatubeUrl = metatubeUrl,
        metatubeToken = metatubeToken,
        jsDirLabel = jsDirLabel,
        onSetSource = onSetSource,
        onTmdbApiKey = onTmdbApiKey,
        onTmdbApiBase = onTmdbApiBase,
        onTmdbImageBase = onTmdbImageBase,
        onMetatubeUrl = onMetatubeUrl,
        onMetatubeToken = onMetatubeToken,
        onManageSources = onManageSources,
        onPickJsDir = onPickJsDir,
    )
    labScrapeBehaviorItems(
        scrapeStillsMax = scrapeStillsMax,
        onScrapeStillsMax = onScrapeStillsMax,
        scrapeAutoFirst = scrapeAutoFirst,
        onScrapeAutoFirst = onScrapeAutoFirst,
    )
    labProxyItems(
        tmdbProxy = tmdbProxy,
        onTmdbProxy = onTmdbProxy,
    )
    labAiItems(
        aiEndpoint = aiEndpoint,
        aiApiKey = aiApiKey,
        aiModel = aiModel,
        aiTemplateOptions = aiTemplateOptions,
        aiScrapeTpl = aiScrapeTpl,
        aiRenameTpl = aiRenameTpl,
        onAiEndpoint = onAiEndpoint,
        onAiApiKey = onAiApiKey,
        onAiModel = onAiModel,
        onAiScrapeTpl = onAiScrapeTpl,
        onAiRenameTpl = onAiRenameTpl,
        onManageTemplates = onManageTemplates,
    )
    labAvatarItems(
        avatarSourceEnabled = avatarSourceEnabled,
        avatarSourceUrl = avatarSourceUrl,
        avatarIndexNote = avatarIndexNote,
        avatarCoverageNote = avatarCoverageNote,
        onAvatarSourceEnabled = onAvatarSourceEnabled,
        onAvatarSourceUrl = onAvatarSourceUrl,
        onRefreshAvatarIndex = onRefreshAvatarIndex,
    )
    labVideoReplaceItems(
        labVideoReplaceEnabled = labVideoReplaceEnabled,
        onLabVideoReplaceEnabled = onLabVideoReplaceEnabled,
        videoReplaceTags = videoReplaceTags,
        onVideoReplaceTags = onVideoReplaceTags,
    )
    labMagnetItems(
        labMagnetEnabled = labMagnetEnabled,
        labMagnetEndpoint = labMagnetEndpoint,
        labMagnetToken = labMagnetToken,
        magnetTestNote = magnetTestNote,
        labMagnetPreviewEnabled = labMagnetPreviewEnabled,
        labMagnetPreviewEndpoint = labMagnetPreviewEndpoint,
        onLabMagnetEnabled = onLabMagnetEnabled,
        onLabMagnetEndpoint = onLabMagnetEndpoint,
        onLabMagnetToken = onLabMagnetToken,
        onLabMagnetPreviewEnabled = onLabMagnetPreviewEnabled,
        onLabMagnetPreviewEndpoint = onLabMagnetPreviewEndpoint,
        onTestMagnet = onTestMagnet,
    )
}

// ---------------- 实验室分组函数（按功能域排：播放器 → 刮削链 → AI → 头像 → 文件页 → 云下载） ----------------
//
// 之前的乱源：顶部 10 行（滤镜+弹幕全套）没有小标题；弹幕 8 行观感参数与播放器弹幕面板完全重复
// （面板本来就是"看着画面调"设计的，设置页那份是纯冗余）；文件页的视频替换插在播放器与媒体库功能
// 中间；代理藏在「刮削行为」里却还被网页外链播放、浏览器插件共用。
// 现在每个域一个 labXxxItems 扩展函数（内容只是从原来平铺里原样搬来的），labSection 只负责排顺序
// —— 以后加实验室功能 = 新建一个域函数插进上面清单，不再往一个大函数里继续堆。

private fun SettingsSectionBuilder.labPlayerItems(
    labFilterEnabled: Boolean,
    onLabFilterEnabled: (Boolean) -> Unit,
    labDanmuEnabled: Boolean,
    onLabDanmuEnabled: (Boolean) -> Unit,
    labDanmuApi: String,
    onEditDanmuApi: () -> Unit,
) {
    group("播放器增强")
    switch(
        id = "video_filter",
        title = "视频滤镜",
        subtitle = "播放器增加滤镜按钮，含预设与 7 项参数",
        detail = "4K 高码率下会增加少量耗电；选「原图」或关闭后零额外开销。VR 模式下不生效。",
        checked = labFilterEnabled,
        onChange = onLabFilterEnabled,
    )
    switch(
        id = "danmu",
        title = "弹幕",
        subtitle = "播放器增加弹幕按钮，观感参数在面板内调整",
        detail = "从兼容弹弹play 的源拉取并缓存；按文件名集号匹配，匹配不到则无弹幕。接口有频控，同一集不会短时间重复请求。",
        checked = labDanmuEnabled,
        onChange = onLabDanmuEnabled,
    )
    action(
        id = "danmu_api",
        title = "弹幕源地址",
        subtitle = labDanmuApi.ifBlank { "未设置（需填写弹幕源）" },
        detail = "兼容弹弹play 协议的 HTTP 地址；在播放器弹幕面板修改后会清空当前条目缓存并重新匹配。",
        onClick = onEditDanmuApi,
    )
}

/** 实验室：115 API 访问统计（频控规则未知，先留现场再分析） */
private fun SettingsSectionBuilder.labApiStatsItems(
    apiStatsEnabled: Boolean,
    onApiStatsEnabled: (Boolean) -> Unit,
    apiStatsSummary: String,
    apiStatsSnapshot: String,
    onClearApiStats: () -> Unit,
) {
    group("API 访问统计")
    switch(
        id = "api_access_stats",
        title = "记录 115 API 访问次数",
        subtitle = "统计各接口滚动访问次数，触发上限时留样",
        detail = "记录 /open/* 请求（auth 与图片 CDN 除外）；触发上限时保存窗口计数与服务端返回，最多 500 条。",
        checked = apiStatsEnabled,
        onChange = onApiStatsEnabled,
    )
    info(
        id = "api_stats_live",
        title = "实时计数",
        subtitle = apiStatsSummary,
    )
    info(
        id = "api_stats_limit",
        title = "上限现场（全部）",
        subtitle = apiStatsSnapshot,
    )
    action(
        id = "api_stats_clear",
        title = "清空访问统计",
        subtitle = "清空计数与上限记录，不影响接口请求",
        onClick = onClearApiStats,
    )
}

private fun SettingsSectionBuilder.labScrapeSourceItems(
    sourceOptions: List<Pair<String, String>>,
    selectedSourceId: String,
    tmdbApiKey: String,
    tmdbApiBase: String,
    tmdbImageBase: String,
    metatubeUrl: String,
    metatubeToken: String,
    jsDirLabel: String,
    onSetSource: (String) -> Unit,
    onTmdbApiKey: (String) -> Unit,
    onTmdbApiBase: (String) -> Unit,
    onTmdbImageBase: (String) -> Unit,
    onMetatubeUrl: (String) -> Unit,
    onMetatubeToken: (String) -> Unit,
    onManageSources: () -> Unit,
    onPickJsDir: () -> Unit,
) {
    group("元数据源")
    info(
        id = "source_how",
        title = "怎么用",
        subtitle = "选择当前源并在下方配置，支持媒体库批量刮与详情页单条刮",
        detail = "TMDB：内置，需自备 Key，国内通常要反代或代理；HTTP 服务源：适合番号检索，由自建服务处理；" +
            "JS 源：用脚本扩展，写法见内置示例。",
    )
    choice(
        id = "source_current",
        title = "当前源",
        subtitle = "刮削与批量操作使用的源",
        options = sourceOptions,
        selected = selectedSourceId,
        onSelect = onSetSource,
    )
    text(
        id = "scrape_tmdb_key",
        title = "TMDB API Key",
        subtitle = "自备 TMDB Key，支持 v3 Key 或 v4 JWT",
        value = tmdbApiKey,
        placeholder = "填写 TMDB API Key",
        onChange = onTmdbApiKey,
    )
    text(
        id = "scrape_tmdb_api",
        title = "TMDB 接口地址",
        subtitle = "自建反代地址，需支持 {基址}/3/search/movie；留空用官方地址",
        value = tmdbApiBase,
        placeholder = com.open115.pad.data.media.MediaPrefs.DEFAULT_TMDB_API_BASE,
        onChange = onTmdbApiBase,
    )
    text(
        id = "scrape_tmdb_image",
        title = "TMDB 图片地址",
        subtitle = "海报与缩略图基址，通常与接口地址同域",
        value = tmdbImageBase,
        placeholder = com.open115.pad.data.media.MediaPrefs.DEFAULT_TMDB_IMAGE_BASE,
        onChange = onTmdbImageBase,
    )
    text(
        id = "metatube_url",
        title = "HTTP 服务源地址",
        subtitle = "自建服务地址，如 http://192.168.x.x:8090；留空不启用",
        detail = "刮削与代理由服务端处理；配置后在「当前源」中选择它。",
        value = metatubeUrl,
        placeholder = "http://host:8090（留空 = 不启用）",
        onChange = onMetatubeUrl,
    )
    text(
        id = "metatube_token",
        title = "服务源 Token（可选）",
        subtitle = "与服务端 -token 一致；未启用鉴权则留空",
        value = metatubeToken,
        placeholder = "留空 = 不带鉴权",
        onChange = onMetatubeToken,
    )
    action(
        id = "source_manage",
        title = "管理 JS 源",
        subtitle = "新建、编辑或删除 JS 源",
        onClick = onManageSources,
    )
    action(
        id = "source_dir",
        title = "扫描目录（.js）",
        subtitle = jsDirLabel,
        detail = "目录内每个 .js 文件视为一个源；修改后重进本页刷新。",
        onClick = onPickJsDir,
    )
}

private fun SettingsSectionBuilder.labScrapeBehaviorItems(
    scrapeStillsMax: Int,
    onScrapeStillsMax: (Int) -> Unit,
    scrapeAutoFirst: Boolean,
    onScrapeAutoFirst: (Boolean) -> Unit,
) {
    group("刮削行为")
    info(
        id = "scrape_tmdb_how",
        title = "写回行为",
        subtitle = "写入 nfo 与海报到影片目录，完成后自动重扫",
        detail = "默认只补空，已有 nfo 会跳过；详情页手动刮可覆盖。",
    )
    // 右端点是「不限制」挡（内部存 0）：源给多少存多少
    slider(
        id = "scrape_stills_max",
        title = "剧照数量上限",
        valueText = if (scrapeStillsMax == 0) "不限制" else "$scrapeStillsMax 张",
        value = if (scrapeStillsMax <= 0) 32f else scrapeStillsMax.toFloat(),
        range = 2f..32f,
        // 只走偶数档（2~30），最右端 32 = 不限制；steps 是两端点之间的刻度数
        steps = 14,
        subtitle = "写回 extrafanart 的剧照张数，按热度取图",
        detail = "「不限制」会保存源提供的全部剧照；仅影响刮削写回，不影响已有剧照。",
        onChange = { v ->
            val n = (v / 2f).toInt() * 2
            onScrapeStillsMax(if (n >= 32) 0 else n)
        },
    )
    switch(
        id = "scrape_auto_first",
        title = "搜完自动刮第一条",
        subtitle = "搜索 5 秒无操作后自动写入第一条（默认关）",
        detail = "仅在对话框打开时计时；手动选择候选或关闭对话框后不会自动写入。",
        checked = scrapeAutoFirst,
        onChange = onScrapeAutoFirst,
    )
}

private fun SettingsSectionBuilder.labProxyItems(
    tmdbProxy: String,
    onTmdbProxy: (String) -> Unit,
) {
    group("网络代理")
    text(
        id = "scrape_proxy",
        title = "代理地址",
        subtitle = "刮削、JS 源与网页外链播放共用",
        detail = "支持 HTTP / SOCKS5 代理，如 192.168.x.x:20171 或 socks5://host:1080。" +
            "115 请求不受影响，局域网服务源自动直连。",
        value = tmdbProxy,
        placeholder = "host:port / socks5://host:port（留空 = 直连）",
        onChange = onTmdbProxy,
    )
}

private fun SettingsSectionBuilder.labAiItems(
    aiEndpoint: String,
    aiApiKey: String,
    aiModel: String,
    aiTemplateOptions: List<Pair<String, String>>,
    aiScrapeTpl: String,
    aiRenameTpl: String,
    onAiEndpoint: (String) -> Unit,
    onAiApiKey: (String) -> Unit,
    onAiModel: (String) -> Unit,
    onAiScrapeTpl: (String) -> Unit,
    onAiRenameTpl: (String) -> Unit,
    onManageTemplates: () -> Unit,
) {
    group("AI 检索词 / 重命名（可选）")
    info(
        id = "scrape_ai_how",
        title = "怎么用",
        subtitle = "用大模型优化刮削检索词与批量重命名",
        detail = "填好地址、Key 与模型后，单片刮削显示「AI 优化」，批量重命名显示「AI 重命名」。只处理文本，改名前需确认。",
    )
    text(
        id = "ai_endpoint",
        title = "服务地址",
        subtitle = "OpenAI 兼容地址，如 https://api.openai.com/v1",
        value = aiEndpoint,
        placeholder = "https://api.openai.com/v1（留空 = 不启用）",
        onChange = onAiEndpoint,
    )
    text(
        id = "ai_key",
        title = "API Key",
        subtitle = "API 密钥",
        value = aiApiKey,
        placeholder = "sk-…",
        onChange = onAiApiKey,
    )
    text(
        id = "ai_model",
        title = "模型",
        subtitle = "如 gpt-4o-mini / deepseek-chat（三项齐全才启用）",
        value = aiModel,
        placeholder = "gpt-4o-mini",
        onChange = onAiModel,
    )
    choice(
        id = "ai_scrape_tpl",
        title = "刮削 · 默认模板",
        subtitle = "「AI 优化」默认提示词",
        options = aiTemplateOptions,
        selected = aiScrapeTpl,
        onSelect = onAiScrapeTpl,
    )
    choice(
        id = "ai_rename_tpl",
        title = "重命名 · 默认模板",
        subtitle = "「AI 重命名」默认提示词",
        options = aiTemplateOptions,
        selected = aiRenameTpl,
        onSelect = onAiRenameTpl,
    )
    action(
        id = "ai_templates",
        title = "提示词模板",
        subtitle = "查看内置模板，管理自定义模板",
        onClick = onManageTemplates,
    )
}

private fun SettingsSectionBuilder.labAvatarItems(
    avatarSourceEnabled: Boolean,
    avatarSourceUrl: String,
    avatarIndexNote: String,
    avatarCoverageNote: String,
    onAvatarSourceEnabled: (Boolean) -> Unit,
    onAvatarSourceUrl: (String) -> Unit,
    onRefreshAvatarIndex: () -> Unit,
) {
    group("演员头像")
    switch(
        id = "avatar_source",
        title = "演员头像补全",
        subtitle = "为没有本地头像的演员按名字补全头像",
        detail = "更新索引时联网一次，之后按名字本地查询；头像加载后落盘缓存。" +
            "名字匹配不上时保留首字母头像；仓库以日文原名为主，中文译名可能无法匹配。",
        checked = avatarSourceEnabled,
        onChange = onAvatarSourceEnabled,
    )
    text(
        id = "avatar_source_url",
        title = "头像源地址",
        subtitle = "留空用默认镜像；更换后需重新更新索引",
        value = avatarSourceUrl,
        placeholder = ActorAvatarSource.DEFAULT_BASE,
        onChange = onAvatarSourceUrl,
    )
    action(
        id = "avatar_source_refresh",
        title = "更新头像索引",
        subtitle = avatarIndexNote,
        detail = "仅在点击时下载索引；扫描与详情页不会自动联网。",
        onClick = onRefreshAvatarIndex,
    )
    if (avatarCoverageNote.isNotBlank()) {
        info(id = "avatar_source_coverage", title = "本库覆盖情况", subtitle = avatarCoverageNote)
    }
}

private fun SettingsSectionBuilder.labVideoReplaceItems(
    labVideoReplaceEnabled: Boolean,
    onLabVideoReplaceEnabled: (Boolean) -> Unit,
    videoReplaceTags: String,
    onVideoReplaceTags: (String) -> Unit,
) {
    group("文件页")
    switch(
        id = "video_replace",
        title = "视频替换",
        subtitle = "文件页多选栏增加「替换」，将选中视频换入媒体库影片",
        detail = "按文件名匹配目标影片；原片移入回收站，新源移动到原片目录并沿用原片名（保留新源后缀）。替换后自动重扫该目录。",
        checked = labVideoReplaceEnabled,
        onChange = onLabVideoReplaceEnabled,
    )
    text(
        id = "video_replace_tags",
        title = "替换时写入 nfo 的标签",
        subtitle = "逗号、顿号或换行分隔；与自动画质标签一起写入 nfo",
        value = videoReplaceTags,
        placeholder = "如：高码率、自藏精选",
        onChange = onVideoReplaceTags,
    )
}

private fun SettingsSectionBuilder.labMagnetItems(
    labMagnetEnabled: Boolean,
    labMagnetEndpoint: String,
    labMagnetToken: String,
    magnetTestNote: String,
    labMagnetPreviewEnabled: Boolean,
    labMagnetPreviewEndpoint: String,
    onLabMagnetEnabled: (Boolean) -> Unit,
    onLabMagnetEndpoint: (String) -> Unit,
    onLabMagnetToken: (String) -> Unit,
    onLabMagnetPreviewEnabled: (Boolean) -> Unit,
    onLabMagnetPreviewEndpoint: (String) -> Unit,
    onTestMagnet: () -> Unit,
) {
    group("磁力搜索（云下载配套）")
    switch(
        id = "magnet_enabled",
        title = "启用磁力搜索",
        subtitle = "云下载页增加磁力搜索，可查看文件并推送离线下载",
        checked = labMagnetEnabled,
        onChange = onLabMagnetEnabled,
    )
    text(
        id = "magnet_endpoint",
        title = "MCP 端点",
        subtitle = "MCP Streamable HTTP 地址，默认使用公开端点",
        value = labMagnetEndpoint,
        placeholder = com.open115.pad.data.PlayerPrefs.MAGNET_ENDPOINT_DEFAULT,
        onChange = onLabMagnetEndpoint,
    )
    text(
        id = "magnet_token",
        title = "MCP Token",
        subtitle = "在服务网站 /mcp 页生成，明文仅显示一次",
        detail = "未鉴权会返回 401；更换后立即生效。",
        value = labMagnetToken,
        placeholder = "网站 /mcp 页生成的专用 Token",
        onChange = onLabMagnetToken,
    )
    action(
        id = "magnet_test",
        title = "测试连接",
        subtitle = if (magnetTestNote.isBlank()) "握手并列出该源提供的工具" else magnetTestNote,
        onClick = onTestMagnet,
    )
    switch(
        id = "magnet_preview_enabled",
        title = "磁力预览（视频截图）",
        subtitle = "磁力详情页显示视频截图与摘要",
        detail = "截图由第三方服务生成（默认 whatslink.info），详情查看时会把磁力链发给该服务；不含视频的种子可能无图。关闭后不发请求。",
        checked = labMagnetPreviewEnabled,
        onChange = onLabMagnetPreviewEnabled,
    )
    text(
        id = "magnet_preview_endpoint",
        title = "预览服务地址",
        subtitle = "默认 whatslink.info，仅填域名，路径固定",
        value = labMagnetPreviewEndpoint,
        placeholder = com.open115.pad.data.PlayerPrefs.MAGNET_PREVIEW_ENDPOINT_DEFAULT,
        onChange = onLabMagnetPreviewEndpoint,
    )
    info(
        id = "magnet_how",
        title = "说明",
        subtitle = "搜索该站聚合索引，非全网实时；第三方服务不保证可用性",
        detail = "流程：云下载页 → 磁力搜索 → 查看文件结构 → 推送 115 离线下载。资源内容请自行确认合规。",
    )
}

private fun accountSection(
    clientId: String,
    onEditAppId: () -> Unit,
    webConnected: Boolean,
    webUid: String,
    webApp: String,
    onManageWeb: () -> Unit,
    onLogout: () -> Unit,
): SettingsSection = section(SettingsCategory.ACCOUNT) {
    action(
        id = "app_id",
        title = "AppID (client_id)",
        subtitle = clientId.ifBlank { "未设置" },
        detail = "115 开放平台应用 ID，用于授权登录。",
        onClick = onEditAppId,
    )
    action(
        id = "web_session",
        title = "网页会话（云解压 / 目录树）",
        subtitle = if (webConnected) {
            "已连接 · $webUid · ${com.open115.pad.data.WebLoginApp.labelOf(webApp)}"
        } else {
            "未连接"
        },
        detail = "云解压和目录树依赖网页 cookie，与开放平台授权相互独立。扫码连接；不连接不影响其他功能。",
        onClick = onManageWeb,
    )
    // 退出登录是整页最不可逆的操作，所以：放在账号分类最底、红色标题、点了先确认
    action(
        id = "logout",
        title = "退出登录",
        subtitle = "清除本机保存的授权令牌",
        detail = "清除授权令牌、网页会话及本机缓存，需要重新扫码授权。",
        danger = true,
        confirm = "清除授权令牌、网页会话与本机缓存？需要重新扫码授权。",
        confirmText = "退出",
        onClick = onLogout,
    )
}

/**
 * 诊断：运行日志与崩溃记录。
 *
 * 日志只落本机文件（`files/logs`），写入前脱敏令牌；开关关掉后连崩溃文件也不写。
 * 导出走系统分享面板，用户自己决定发给谁 —— App 不上传任何日志。
 */
private fun diagSection(
    logEnabled: Boolean,
    logStats: AppLog.Stats,
    onLogEnabled: (Boolean) -> Unit,
    onExport: () -> Unit,
    onClear: () -> Unit,
): SettingsSection = section(SettingsCategory.DIAG) {
    group("运行日志")
    switch(
        id = "log_to_file",
        title = "写入日志文件",
        subtitle = "保存崩溃与运行日志，最多 8MB / 7 天",
        detail = "仅保存在本机，写入前自动脱敏令牌；不会自动上传。关闭后不再记录崩溃日志。",
        checked = logEnabled,
        onChange = onLogEnabled,
    )
    info(
        id = "log_usage",
        title = "当前占用",
        subtitle = if (logStats.files == 0) {
            "暂无日志"
        } else {
            "${logStats.files} 个文件 · ${Format.size(logStats.bytes)}"
        },
    )
    action(
        id = "log_export",
        title = "导出日志",
        subtitle = "打包成 zip，通过系统分享发送",
        detail = "包含运行日志与崩溃记录，反馈问题时附加。",
        onClick = onExport,
    )
    action(
        id = "log_clear",
        title = "清空日志",
        subtitle = "删除本机全部运行日志与崩溃记录",
        detail = "仅删除诊断日志，不影响缓存、媒体库与账号信息。",
        danger = true,
        confirm = "删除全部运行日志与崩溃记录？不影响其他数据。",
        confirmText = "清空",
        onClick = onClear,
    )
}

private fun aboutSection(version: String, onOpenDocs: () -> Unit): SettingsSection =
    section(SettingsCategory.ABOUT) {
        info(
            id = "version",
            title = "115 OpenPad v$version",
            subtitle = "基于 115 开放平台 API，为大屏与平板优化",
        )
        action(
            id = "docs",
            title = "开放平台文档",
            subtitle = "yuque.com/115yun/open",
            onClick = onOpenDocs,
        )
        info(
            id = "disclaimer",
            title = "说明",
            subtitle = "仅供个人学习交流使用，请遵守《115生活开放平台开发者协议》",
            detail = "BT 原生任务暂未实现；4K / 原画需 115 会员；接口有限流，操作过快可能被暂时限制。",
        )
    }

// ---------------- 缓存占用 ----------------

/**
 * 落盘缓存的占用快照。某一项为 -1 表示还在算。
 *
 * 播放缓存（[videoBytes]）也在报：它的 key 按内容标识稳定化之后跨会话可复用，
 * 占用是有意义的量（见 PlayerCache）。
 */
private data class CacheUsage(
    val mediaTextBytes: Long = -1,
    val mediaPosterBytes: Long = -1,
    val hugeBytes: Long = -1,
    val imageBytes: Long = -1,
    /** 视频预览图缓存（文件页视频缩略图） */
    val previewBytes: Long = -1,
    /** 播放缓存（播放器已下载的视频分片） */
    val videoBytes: Long = -1,
) {
    val ready: Boolean get() = mediaTextBytes >= 0 && mediaPosterBytes >= 0 && hugeBytes >= 0 &&
        imageBytes >= 0 && previewBytes >= 0 && videoBytes >= 0
}

/** Coil 自己的图片磁盘缓存（画廊原图/缩略图落在这里，见 ImageGalleryDialog 的 diskKeyOf） */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
private fun coilCacheBytes(context: Context): Long =
    coil.Coil.imageLoader(context).diskCache?.size ?: 0L

/**
 * 清空 Coil 的图片缓存。磁盘清理是阻塞 IO；内存缓存里是已解码位图，按 Coil 的约定放主线程清。
 * 与登出时走的是同一套（见 App115）。
 */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
private suspend fun clearCoilCache(context: Context) {
    withContext(Dispatchers.IO) { coil.Coil.imageLoader(context).diskCache?.clear() }
    withContext(Dispatchers.Main) { coil.Coil.imageLoader(context).memoryCache?.clear() }
}

/** 媒体库缓存上限滑块的刻度数：steps 是"两端点之间的刻度数"所以要减 1；最右端点是「不限制」挡 */
private fun mediaCacheSliderSteps(): Int {
    val mp = com.open115.pad.data.media.MediaPrefs
    return ((mp.MAX_MAX_MB + mp.STEP_MB - mp.MIN_MAX_MB) / mp.STEP_MB).toInt() - 1
}

/**
 * 占用显示：不足 1MB 用 KB、不足 10MB 保留一位小数。
 *
 * 不能一律整数 MB —— 媒体库缓存起步只有几十 KB（简介是文本），整数截断会显示成
 * "0 MB"，看起来像没缓存住；而海报动辄几百 MB，也不需要小数。
 */
private fun fmtBytes(bytes: Long): String {
    val kb = bytes / 1024.0
    return when {
        kb < 1024 -> "%.0f KB".format(kb)
        kb < 10 * 1024 -> "%.1f MB".format(kb / 1024)
        else -> "%.0f MB".format(kb / 1024)
    }
}

/** 模板编辑态：id=null 表示新建 */
private data class TplEdit(val id: String?, val name: String, val prompt: String)

/**
 * 提示词模板管理：列出内置（只读，可"以此新建"改个副本）+ 自定义（编辑/删除），底部"新建模板"。
 * 点条目进入编辑页（名称 + 提示词两个框），保存回写。
 */
@Composable
private fun AiTemplatesDialog(
    templates: List<AiPromptTemplate>,
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit,
    onUpdate: (String, String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<TplEdit?>(null) }
    Dialog(onDismissRequest = { if (editing == null) onDismiss() else editing = null }) {
        // 弹窗实底：壁纸模式下 surface 半透明会把下面的设置项透进来
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                val ed = editing
                if (ed == null) {
                    Text("提示词模板", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("内置模板只读、可另存为自定义；自定义可改可删", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    templates.forEach { t ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(t.name + if (t.builtin) "（内置）" else "", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                t.prompt, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { editing = TplEdit(if (t.builtin) null else t.id, t.name, t.prompt) }) {
                                    Text(if (t.builtin) "以此新建" else "编辑")
                                }
                                if (!t.builtin) {
                                    TextButton(onClick = { onDelete(t.id) }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { editing = TplEdit(null, "", "") }, modifier = Modifier.fillMaxWidth()) { Text("新建模板") }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
                } else {
                    var name by remember(ed.id) { mutableStateOf(ed.name) }
                    var prompt by remember(ed.id) { mutableStateOf(ed.prompt) }
                    Text(if (ed.id == null) "新建模板" else "编辑模板", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, label = { Text("模板名称") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = prompt, onValueChange = { prompt = it }, label = { Text("系统提示词") },
                        minLines = 6, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { editing = null }) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            enabled = name.isNotBlank() && prompt.isNotBlank(),
                            onClick = {
                                if (ed.id == null) onCreate(name, prompt) else onUpdate(ed.id, name, prompt)
                                editing = null
                            },
                        ) { Text("保存") }
                    }
                }
            }
        }
    }
}

/** 新建 JS 源时预填的示例：演示 SOURCE 契约 + http 用法（一个走公开 JSON API 的最小源） */
private const val SAMPLE_JS_SOURCE = """
// 一个 JS 源 = 定义全局 SOURCE 对象。宿主注入 http.get/post、log；返回对象/数组即可（会自动转 JSON）。
// 字段名与内置 TMDB 源一致：search 回 [{id,title,year,...}]，fetch 回 {title,plot,genres,actors:[{name,role}],posterUrl,fanartUrl,tmdbId}。
SOURCE = {
  id: 'demo',
  name: '示例源',
  search: function (query, kind) {
    // query = {title, year, kind}
    var r = http.get('https://example.com/api/search?q=' + encodeURIComponent(query.title));
    if (r.status !== 200) return [];
    var data = JSON.parse(r.body);
    return data.map(function (x) {
      return { id: x.imdb_id, title: x.Title, year: parseInt(x.Year) || null,
               posterUrl: x.Poster && x.Poster !== 'N/A' ? x.Poster : null };
    });
  },
  fetch: function (id) {
    var r = http.get('https://example.com/api/title?id=' + encodeURIComponent(id));
    if (r.status !== 200) throw new Error('未找到');
    var x = JSON.parse(r.body);
    return {
      title: x.Title, year: parseInt(x.Year) || null, plot: x.Plot,
      rating: parseFloat(x.imdbRating) || null,
      genres: (x.Genre || '').split(',').map(function (s) { return s.trim(); }).filter(Boolean),
      actors: (x.Actors || '').split(',').map(function (s) { return { name: s.trim() }; }).filter(function (a) { return a.name; }),
      posterUrl: x.Poster && x.Poster !== 'N/A' ? x.Poster : null,
      imdbId: x.imdbID,
    };
  },
};
"""

/** JS 源管理：列出编辑器里建的源（启用/编辑/删除），底部"新建源"进编辑器（预填示例）。 */
@Composable
private fun ScrapeSourceManagerDialog(
    sources: List<com.open115.pad.data.media.scrape.JsSource>,
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit,
    onUpdate: (String, String, String) -> Unit,
    onDelete: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    var editing by remember { mutableStateOf<Triple<String?, String, String>?>(null) }
    Dialog(onDismissRequest = { if (editing == null) onDismiss() else editing = null }) {
        // 弹窗实底：同上（壁纸模式）
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                val ed = editing
                if (ed == null) {
                    Text("JS 源", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("扫描目录里的 .js 会自动作为额外源加载，这里管理的是 App 内建的。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    if (sources.isEmpty()) Text("还没有源，点下面「新建源」。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    sources.forEach { s ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(if (s.enabled) "已启用" else "已停用", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            AppSwitch(checked = s.enabled, onCheckedChange = { onToggle(s.id, it) })
                            TextButton(onClick = { editing = Triple(s.id, s.name, s.code) }) { Text("编辑") }
                            TextButton(onClick = { onDelete(s.id) }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { editing = Triple(null, "我的源", SAMPLE_JS_SOURCE) }, modifier = Modifier.fillMaxWidth()) { Text("新建源") }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
                } else {
                    var name by remember(ed.first) { mutableStateOf(ed.second) }
                    var code by remember(ed.first) { mutableStateOf(ed.third) }
                    Text(if (ed.first == null) "新建 JS 源" else "编辑源", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("源名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = code, onValueChange = { code = it }, label = { Text("JS 代码（定义 SOURCE 对象）") },
                        minLines = 12, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { editing = null }) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            enabled = name.isNotBlank() && code.isNotBlank(),
                            onClick = {
                                val eid = ed.first
                                if (eid == null) onCreate(name, code) else onUpdate(eid, name, code)
                                editing = null
                            },
                        ) { Text("保存") }
                    }
                }
            }
        }
    }
}

/**
 * 恢复备份的版本选择弹层：列出云端的该 kind 备份（新→旧），选一份恢复。
 * 列表现拉（[BackupManager.listBackups]），打开时先显示加载态。
 */
@Composable
private fun BackupRestorePickerDialog(
    backup: BackupManager,
    kind: BackupKind,
    onDismiss: () -> Unit,
    onPick: (FileItem) -> Unit,
) {
    var loading by remember(kind) { mutableStateOf(true) }
    var list by remember(kind) { mutableStateOf<List<FileItem>>(emptyList()) }
    var error by remember(kind) { mutableStateOf<String?>(null) }
    var selected by remember(kind) { mutableStateOf<FileItem?>(null) }

    LaunchedEffect(kind) {
        loading = true
        error = null
        runCatching { backup.listBackups(kind) }
            .onSuccess {
                list = it
                selected = it.firstOrNull()
            }
            .onFailure { error = it.message ?: it.toString() }
        loading = false
    }

    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("恢复${kind.label}") },
        text = {
            Column {
                Text(
                    when (kind) {
                        BackupKind.MEDIA ->
                            "覆盖本机库数据与记录，图片合并（不清现有图片），恢复后立即生效。"
                        else -> "覆盖本机数据，恢复后需重启 App 生效。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    when {
                        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(error!!, color = MaterialTheme.colorScheme.error)
                        }
                        list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("云端还没有这类的备份")
                        }
                        else -> LazyColumn {
                            items(list, key = { it.fid ?: it.fn }) { f ->
                                val isSel = selected?.fid == f.fid
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { selected = f }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = isSel, onClick = { selected = f })
                                    Column(Modifier.padding(start = 8.dp)) {
                                        Text(
                                            backupStampLabel(f.fn) +
                                                if (f.fid == list.firstOrNull()?.fid) " · 最新" else "",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            Format.size(f.fs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { selected?.let(onPick) }, enabled = selected != null && !loading) {
                Text("恢复所选")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** `pad_config_20261024-013005.zip` → `2026-10-24 01:30:05`；解析失败原样返回文件名 */
private fun backupStampLabel(fn: String): String {
    val m = Regex("_(\\d{8})-(\\d{6})\\.zip$").find(fn) ?: return fn
    val d = m.groupValues[1]
    val t = m.groupValues[2]
    return "${d.substring(0, 4)}-${d.substring(4, 6)}-${d.substring(6, 8)} " +
        "${t.substring(0, 2)}:${t.substring(2, 4)}:${t.substring(4, 6)}"
}
