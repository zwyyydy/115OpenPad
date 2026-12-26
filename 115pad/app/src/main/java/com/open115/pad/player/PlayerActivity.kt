package com.open115.pad.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.PanoramaPhotosphere
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SubtitlesOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.open115.pad.R
import com.open115.pad.AppContainer
import com.open115.pad.appContainer
import com.open115.pad.data.DoubleTapAction
import com.open115.pad.data.JsonArray
import com.open115.pad.data.JsonNull
import com.open115.pad.data.JsonObject
import com.open115.pad.data.JsonPrimitive
import com.open115.pad.data.OpType
import com.open115.pad.data.PlaylistEntry
import com.open115.pad.data.Uploader
import com.open115.pad.data.VideoPlayData
import com.open115.pad.data.envData
import com.open115.pad.data.parseVideoHistoryTime
import com.open115.pad.data.envMsg
import com.open115.pad.data.parseFilesResponse
import com.open115.pad.ui.files.videoPreviewFileName
import com.open115.pad.ui.components.FadePresence
import com.open115.pad.ui.components.VideoHeroHandoff
import com.open115.pad.ui.components.fittedRect
import com.open115.pad.ui.components.heroImageModel
import coil.compose.AsyncImage
import com.open115.pad.data.envOk
import com.open115.pad.data.parseVideoPlayResponse
import com.open115.pad.data.parseFileDownloadUrl
import com.open115.pad.cast.CastDevice
import com.open115.pad.cast.CastHistory
import com.open115.pad.cast.CastSubtitle
import com.open115.pad.cast.CastSession
import com.open115.pad.cast.CastTarget
import com.open115.pad.cast.CastUiState
import com.open115.pad.cast.discoverCastDevices
import com.open115.pad.cast.discoverPadTvHosts
import com.open115.pad.ui.theme.Open115Theme
import com.open115.pad.ui.theme.kindVisualOf
import com.open115.pad.util.APP_USER_AGENT
import com.open115.pad.util.Format
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue

internal data class SubtitleCfg(val url: String, val mime: String, val language: String?, val title: String?)

/** 外挂字幕的来源，用于在字幕菜单里交代"现在挂的是哪一路字幕" */
internal enum class SubOrigin(val label: String) {
    /** 115 官方字幕转成本地副本（时间轴微调会把官方字幕落到本地再平移） */
    OFFICIAL("115 官方字幕"),
    ONLINE("在线搜索字幕"),
    LOCAL("本地字幕"),
}

/** 控制栏字幕图标的四态：关闭用斜线；开了再用角标/颜色区分来源 */
internal enum class SubtitleIconState { OFF, OFFICIAL, EXTERNAL, NONE }

/** 播放模式：顺序（播完下一集，末集停止）/ 单片循环 / 随机（剩余未播条目随机） */
enum class PlayMode(val label: String) {
    SEQUENTIAL("顺序播放"),
    REPEAT_ONE("单片循环"),
    SHUFFLE("随机播放"),
}

/**
 * 「原盘」档位的伪清晰度值。
 * 它不在 `video_url` 列表里，而是单独走 `open/ufile/downurl` 拿下载直链来播
 * （= 115master 的 Ultra 画质）。取值避开 115 真实档位（1~5）与原画（100）。
 */
private const val DEF_ORIGINAL_FILE = 999

/** 续播位置距片尾不足这么多毫秒就认为"已经播完"，从头开始（见 resumePos） */
private const val RESUME_END_MARGIN_MS = 1000L

/** 打开播过的片时，「从头开始」提示停留多久后自动淡出（不点 = 继续续播） */
private const val RESUME_PROMPT_MS = 5_000L

private fun defLabel(def: Int): String = when (def) {
    1 -> "标清"; 2 -> "高清"; 3 -> "超清"; 4 -> "1080P"; 5 -> "4K"
    100 -> "原画"; DEF_ORIGINAL_FILE -> "原盘"; else -> "清晰度 $def"
}

/** 按文件名后缀给直链一个 mime；认不出来的返回 null，交给 ExoPlayer 嗅探容器 */
private fun mimeOfFileName(name: String?): String? = when (name?.substringAfterLast('.', "")?.lowercase()) {
    "mp4", "m4v", "mov" -> "video/mp4"
    "mkv" -> "video/x-matroska"
    "webm" -> "video/webm"
    else -> null
}

// ---- 播放地址自愈参数（403 类错误的"换地址续播"重试预算）----
/** 单轮故障最多换几次地址；用完才降级/报错 */
private const val REFRESH_MAX_ATTEMPTS = 4
/** 递退步长：第 n 次重试前多等 n * step，给上游/CDN 恢复时间，同时避开 115 接口频控 */
private const val REFRESH_BACKOFF_STEP_MS = 1200L
/** 距上次自愈超过此时长，视为"新一轮故障"，重新补满重试预算（长片播放场景） */
private const val REFRESH_NEW_ROUND_GAP_MS = 300_000L

/** 切集节流：连续狂点会让底层解码器反复销毁重建，500ms 内只受理一次 */
private const val EPISODE_SWITCH_THROTTLE_MS = 500L

// ---- 切清晰度的预载参数（切档链路见 PlayerScreen.switchQuality）----

/**
 * 预载到"可以换流"需要攒够的缓冲时长，同时作为预载播放器 LoadControl 的缓冲目标。
 *
 * 刻意不用 ExoPlayer 默认的 50 秒：默认值下预载器要下满 50 秒媒体才停手，而切「原盘」这种
 * 高码率大文件（4K 原盘常见 60~130 Mbps）就是先下几百 MB——50 秒 × 100 Mbps ≈ 625 MB，
 * 慢链路上几分钟都等不到，用户看到的就是"大文件切不过去"。
 * 换流真正需要的只是"新流能起播"：换流后主播放器与预载器共用同一份缓存，
 * 缺的那部分它自己会接着下，不需要预载先备满 50 秒。
 */
private const val PRELOAD_BUFFER_MS = 15_000L

/**
 * 主播放器的**后退缓冲**时长：往回拖这一点距离不用重新加载。
 *
 * ExoPlayer 默认 backBuffer = 0，"播过的就丢"—— 漏看了几句往回拖十几秒，也要重新
 * 从缓存/网络填一遍缓冲，观感就是"重加载"。保留 30 秒既播过的数据在内存里，
 * 这段距离内的回退零等待（`setBackBuffer(.., true)` = 允许从最近关键帧起保留）。
 * 代价是内存占用（1080p 转码流约 10~30MB），换的是"回退像翻书一样"。
 */
private const val BACK_BUFFER_MS = 30_000L

/**
 * seek 之后"填够多少数据才恢复播放"的门槛（毫秒）。
 *
 * 默认 2500ms —— "明明这段已经缓存过、+10 秒还是要顿一下显示缓冲"的直接原因：
 * seek 会重新加载目标分片（HLS 必然如此，哪怕字节命中磁盘缓存），然后**必须**攒够
 * 这个门槛的数据才把播放从 BUFFERING 拉回 READY。降到 1.2 秒：命中缓存时几乎立刻够，
 * 未命中时也少等一半时间；足以防住"刚开播就断"。
 */
private const val BUFFER_FOR_PLAYBACK_MS = 1_200

/** 播放中断流后再恢复的门槛（默认 5000）。3 秒：比默认快，又不至于在慢链路上来回抖 */
private const val BUFFER_FOR_REBUFFER_MS = 3_000

/** 播放中缓冲多久仍没恢复才显示缓冲圈（短抖动不闪） */
private const val REBUFFER_SHOW_DELAY_MS = 400L

/**
 * seek 目标已在本机（内存缓冲或进度条淡蓝的磁盘缓存）时，缓冲圈的显示延迟放宽到 1.5 秒：
 * ExoPlayer 在本地 seek 时也会短暂进 BUFFERING 重新装填/寻关键帧，但不需要等网络，
 * 这种瞬态不该闪圈（否则看起来就是「进度条明明缓存了还转圈」）。
 * 真等超过 1.5 秒仍会照常显示，不会把异常卡顿藏起来。
 */
private const val CACHED_SEEK_REBUFFER_SHOW_DELAY_MS = 1_500L

/** 缓存 seek 提示的有效期上限：正常恢复播放会清零，这里只是防状态残留 */
private const val CACHED_SEEK_HINT_TTL_MS = 2_500L

/**
 * 前向缓冲的**时间上限**（media3 默认 50 秒 → 90 秒）。
 *
 * 为什么加深：+10 秒快进"有时瞬间到、有时要等" —— 分片约 10 秒/6MB，**缓冲条末端那个分片
 * 往往是半成品**（内存队列有、磁盘只写了前半），seek 目标落进它就必须等下载完，
 * 于是出现"缓冲中"。缓冲越深，末端离播放点越远，+10 秒撞上未完成分片的概率越小。
 */
private const val BUFFER_MAX_MS = 90_000

/*
 * 注意：这里**没有**字节上限常量了。原来写死的 192MB 正是 4K 高码率闪退的元凶 ——
 * 它是实打实的 Java 堆字节数组，4K 原盘十几秒就能吃满，详见 [PlayerMemory]
 * 与 [AdaptiveLoadControl]（按堆大小与码率算预算，高码率自动少备几秒）。
 */

/** 预载等待的轮询间隔（同时是进度提示的刷新间隔） */
private const val PRELOAD_POLL_MS = 500L

/**
 * 缓冲位置多久没有任何推进就判这一轮失败（停滞）。
 * 注意这不是"总时长"：大文件起播天然慢，只要缓冲还在推进就一直等下去。
 */
private const val PRELOAD_STALL_MS = 90_000L

/** 单轮等待的兜底上限：防"每 89 秒挪一点点"的僵尸链路把用户无限期卡在等待里 */
private const val PRELOAD_MAX_WAIT_MS = 600_000L

/** 预载最多几轮：第一轮失败后换一份新地址再试一轮（115 的直链与分片地址都带签名） */
private const val PRELOAD_MAX_TRIES = 2

/** 预载器起播/重缓冲阈值，与 ExoPlayer 默认一致（只改了缓冲目标时长，这两项保持默认语义） */
private const val PRELOAD_START_MS = 2_500
private const val PRELOAD_REBUFFER_MS = 5_000

/**
 * 115 CDN 的上游数据源工厂（播放器与预下载各建一份实例，互不共享状态）。
 *
 * ⚠️ 必须用 [APP_USER_AGENT]：115 的下载直链与「申请它时的 UA」绑定（见 Util.kt），
 * 原盘档位拿的是下载直链，UA 不一致会被 CDN 判 403。
 *
 * [prefetch] = true 时用**更短的超时**（10s / 15s）：预下载是后台写入，而 media3 的缓存写入
 * 在整个网络读取期间**握着这部片的缓存锁** —— 连接要是半死（只慢慢滴、不报错），
 * 那把锁就会被占着不放，连播放器要续缓冲都写不进去（实测就是这样卡住的：画面停了、零流量）。
 * 短超时把这个"占锁窗口"封在十几秒内。
 */
private fun upstreamDataSourceFactory(context: Context, prefetch: Boolean = false): DefaultDataSource.Factory =
    DefaultDataSource.Factory(
        context,
        DefaultHttpDataSource.Factory()
            .setUserAgent(APP_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(if (prefetch) 10_000 else 15_000)
            .setReadTimeoutMs(if (prefetch) 15_000 else 30_000),
    )

/**
 * 进度条可拖的 progressive extractor 集：**原盘档的 TS/M2TS 没有索引，默认 extractor 的
 * seek map 只认"从 0 开始"** —— 拖进度条会被弹回去，表现就是"原盘拖不动进度"。
 * 无 cues 的 MKV 同样只认 0。开恒定码率 seek 后媒体3按头尾时间戳估平均码率、按字节偏移
 * 估算位置，任意位置都能拖（估算落位到附近关键帧，高码率原盘误差一般几秒内）。
 * 主播放器/切档预载/本机文件三处工厂共用同一份配置。
 */
private fun seekableExtractors(): DefaultExtractorsFactory =
    DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)

/**
 * 预下载只在"不是蜂窝"的网络上跑：一开就是几个 GB 的自动下载，走流量会出人命。
 *
 * 判断写成"明确是蜂窝才拒绝"：VPN 下的 activeNetwork 是 VPN 自己（看不出底层是什么），
 * 一律放行 —— 用户装了 VPN 时不该莫名其妙不预下载。返回 false 只在确认走蜂窝时。
 */
private fun prefetchNetworkAllowed(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
    val cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    return !cellular
}

/** 一轮预载的结局，决定 switchQuality 下一步（重试／换地址／报错） */
private enum class PreloadOutcome {
    /** 攒够了可换流的缓冲 */
    READY,

    /** 播放器报错（错误本体在 preloadError 里） */
    ERROR,

    /** 直接到片尾：起播点落在新流的片尾（跨档时长差几秒时会出现） */
    ENDED,

    /** 缓冲长时间没有推进 */
    STALL,

    /** 单轮等待到达兜底上限 */
    TIMEOUT,

    /** 被新一轮切换接管（调用方直接退出，不出提示） */
    CANCELLED,
}

/**
 * 预载失败值不值得"换一份新地址再试一轮"。
 *
 * 只有地址／链路类错误值得：115 的播放地址与分片地址都带签名，过期、频控、连接被掐，
 * 重新取一次地址往往就好了。解码、容器解析这类错误换地址没用（原盘常见：HEVC Main10
 * 超出设备能力），重试只会让用户白等一遍。
 * [err] 为 null 表示"停滞／超时"这类合成结局：没有明确的解码错误，按链路问题处理。
 */
private fun worthRetryPreload(err: PlaybackException?): Boolean = when (err?.errorCode) {
    null,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    -> true

    else -> false
}

/** 预载失败的原因，给用户看的一句话——别直接把 errorCodeName 甩出去 */
private fun preloadFailReason(err: PlaybackException?): String {
    if (err == null) return "加载中断"
    return when (err.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "地址已失效"
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "网络连接失败"

        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        -> "设备不支持该档位的编码"

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        -> "封装格式不支持"

        else -> "加载失败（${err.errorCodeName}）"
    }
}

/**
 * 解码能力类错误：这台设备/这条流"解不动"——解码器初始化或查询失败、超能力、解码失败、
 * 音轨初始化失败。换地址、重试都没意义，只能降档。
 *
 * 原盘是重灾区——115 的「原盘」就是原始文件本身，4K HEVC 10bit、AV1、DTS-HD 这类
 * 规格平板上解不动是常态；而 115 的转码档（1~5）恒为 8bit AVC，设备基本都放得动。
 * 「原画」(100) 对高规格片源也常常就是原始文件本身，所以这类错误任何档位都可能踩到。
 */
private fun isCodecFailure(err: PlaybackException): Boolean = when (err.errorCode) {
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    -> true

    else -> false
}

/**
 * 解封装（容器）不支持的错误。可能是文件本身（原盘常见的怪封装），
 * 也可能是外挂字幕把整条媒体准备带崩了——所以只在原盘档拿它当降档依据，
 * 转码档上先交给后面的"无字幕重试"。
 */
private fun isContainerFailure(err: PlaybackException): Boolean = when (err.errorCode) {
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    -> true

    else -> false
}

/**
 * 原盘直链"文件级不可播"的错误：403 之外，404、以及 CDN 返回的不是媒体内容也算。
 * 这些错误值得先换一份新直链（115 每次 downUrl 给的地址可能落到不同 CDN），
 * 换完还是不行才降档。
 */
private fun isDeadOriginalLink(err: PlaybackException): Boolean = when (err.errorCode) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    -> true

    else -> false
}

/**
 * videoPlay 失败是不是"云端转码未就绪"。
 *
 * 115 对**还没生成转码档**的视频会让 `open/video/play` 直接失败（`state=false`），
 * message 形如「本视频正在云端转码中，请耐心等待」。这类片拿不到任何转码档，
 * 但原始文件的下载直链照样能播（投屏链路只调 ufile/downurl），所以调用方按
 * "转码档不可用"退到原盘，而不是整页报错。
 *
 * 判据用宽松匹配：115 的文案换过几次说法，但"转码"这个词一直在。
 */
internal fun isTranscodePendingMessage(msg: String?): Boolean {
    val m = msg?.lowercase() ?: return false
    return m.contains("转码") || m.contains("transcod")
}

/** 失败的那个请求地址（只有 HTTP 类错误带得出 URL），判"是谁挂了"用 */
internal fun failingUrlOf(err: PlaybackException): String? =
    (err.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
        ?.dataSpec?.uri?.toString()

/**
 * 是不是"字幕解析器"报的错。
 *
 * media3 的文案固定是 `SubtitleParser failed.{contentIsMalformed=…, dataType=…}`；
 * 容器/轨道的解析失败不会带这个词（两边 dataType 都是 MEDIA，只能认文案）。
 */
internal fun isSubtitleParserFailure(err: PlaybackException): Boolean =
    (err.cause as? androidx.media3.common.ParserException)
        ?.message?.contains("SubtitleParser") == true

/**
 * 归因：这次播放失败是不是**挂上去的字幕**引起的（而不是视频地址/档位的问题）。
 *
 * 侧挂字幕（115 官方 / 在线搜索 / 本地）与视频共用同一条媒体准备：字幕取不到（404）
 * 或解不了（ASS 当 WebVTT 喂）都会让整条媒体 **准备失败**，报出来的是 IO / 容器类错误。
 * 不区分的话就会"为字幕失效去换视频地址"——换四次、黑屏十几秒，原盘档还一直弹
 * 「原盘地址已刷新」，而换完地址挂的还是同一条坏字幕，纯属空转。
 *
 * 判据两条（[failingUrl] 与 [subtitleParserFailed] 由调用方从错误里取，见上面两个函数）：
 * ① HTTP 失败且失败地址就是某条字幕地址 —— 确定性判据，优先用它（能精确到哪一条，
 *    调用方据此只摘那一路）；
 * ② 没有地址（解析类错误）时才看是不是字幕解析器报的错 —— 这种分不出是哪一条。
 */
internal fun isSubtitleFailure(
    failingUrl: String?,
    subtitleParserFailed: Boolean,
    subtitleUrls: List<String>,
): Boolean = if (failingUrl != null) failingUrl in subtitleUrls else subtitleParserFailed

/**
 * 从当前档往下找"下一档"（严格更低，所以不会来回横跳）。
 *
 * @param deviceSafe 只挑真·转码档（1~5）：能力类失败时用——「原画」(100) 对高规格片源
 *                   常常就是原始文件本身，拿它当降级目标会再踩一次同样的坑
 *                   （加载时的默认档位也是同样的取舍，见 targetDef 那段）。
 *                   直链失效不属于能力问题，这时「原画」反而是画质最高的选择。
 */
private fun nextTierBelow(current: Int, available: List<Int>, deviceSafe: Boolean): Int? {
    val lower = available.filter { it != current && it != DEF_ORIGINAL_FILE && it < current }
    if (lower.isEmpty()) return null
    return if (deviceSafe) lower.filter { it != 100 }.maxOrNull() ?: lower.maxOrNull()
    else lower.maxOrNull()
}

/**
 * 画面中央的瞬时提示（900ms 自动淡出）。
 *
 * compact = 小字：切清晰度这种"后台正在做事"的等待提示，一行小字就够——原来是
 * "大黑框 + 粗进度条"，黑底画面正中被糊住一大块，用户明确嫌丑，进度条已去掉。
 */
private data class ScreenHint(val text: String, val compact: Boolean)

/**
 * 开播时顺手生成本机预览图（封面 + 预览条），已经有了就不重复生成。
 *
 * 为什么不"播放中抓当前帧"：那样只能拿到随机位置的画面，预览条要的是按时间槽覆盖、
 * 又剔除黑场与近似重复的稳定选帧（选帧 v2，见 data/PreviewSelection.kt）；从最小转码档
 * 只拉候选分片头就解出来了，不用把片子播到那个位置。挂在 transferScope 上：退出播放器也让它跑完。
 *
 * [fromFilePage] = 这次播放是不是**文件页**那条链路（见 PlayerScreen 的 recordHistory）。
 * 宽幅预览条按它 + 库里有没有**剧照**两件事决定：
 *  - 文件页：照抓（列表里那条横排就是它）；
 *  - 媒体库：库里**已有剧照**（详情页那排「剧照（N）」）就不抓 —— 同一部片的画面再存一份是重复；
 *    没有剧照的片才抓，抓出来的帧反过来充当这部片的剧照（详情页兜底剧照读的就是它）。
 * 封面不分链路照抓 —— 那是文件页列表的缩略图，与媒体库的图不冲突。
 */
private fun ensurePreviewThumb(
    container: AppContainer,
    pickCode: String,
    durationSec: Long,
    fromFilePage: Boolean,
) {
    if (pickCode.isBlank()) return
    container.transferScope.launch {
        // 查库失败就按"要抓"兜底：抓多一条只是浪费一点流量，不抓会让这部片连一张剧照都没有
        val libraryHasFanart = if (fromFilePage) {
            false
        } else {
            runCatching {
                container.mediaDatabase.mediaDao().hasFanartForVideo(pickCode)
            }.getOrDefault(false)
        }
        val withStrip = fromFilePage || !libraryHasFanart
        val count = if (withStrip) com.open115.pad.data.stripFrameCount(durationSec) else 0
        // 封面和预览条**各查各的**：老数据只有封面、或还是 v1 选帧（没有起始毫秒）都要补。
        // 不要预览条的那条链路里，判定只剩封面（否则"有 v2 预览条的老数据"会每播一次都重抓封面）
        val coverOk = container.videoPreviews.has(pickCode)
        val stripOk = !withStrip || container.videoPreviews.isStripV2(pickCode)
        if (coverOk && stripOk) return@launch
        val set = runCatching { container.videoFrames.grabPreviewSet(pickCode, count) }.getOrNull()
        if (set == null || set.isEmpty) {
            com.open115.pad.util.AppLog.i("VPreview", "自动生成预览失败（多半是没转码档）pc=$pickCode")
            return@launch
        }
        set.cover?.let { container.videoPreviews.put(pickCode, it) }
        // 空列表千万别喂给 putStrip：它会把这一组之外的文件全删掉，等于把别处抓好的预览条清空
        val written = if (withStrip) {
            container.videoPreviews.putStrip(pickCode, set.strip, set.stripStartsMs)
        } else {
            0
        }
        // 上限的淘汰由 store 自己管（写在 put/putStrip 里），这里不再显式 prune
        com.open115.pad.util.AppLog.i(
            "VPreview",
            "自动生成预览 pc=$pickCode 封面=${set.cover?.size ?: 0}B" +
                if (withStrip) {
                    " 预览条=$written/$count 张（" +
                        (if (fromFilePage) "文件页播放" else "库里没有画面素材") + "）"
                } else {
                    " 预览条=按需跳过（库里已有剧照）"
                },
        )
    }
}

class PlayerActivity : ComponentActivity() {

    /**
     * 本次播放的进出场由主界面根层级的瓦片飞行幕接管（见 [EXTRA_TILE_TRANSITION]）：
     * 窗口本身不配进场/退场动画，否则两套缩放动画会叠在一起。
     */
    private var tileTransition = false

    /**
     * API 34+ 用 overrideActivityTransition（overridePendingTransition 已废弃，部分机型上失效）；
     * 更老的版本继续走 overridePendingTransition。语义一致：enterAnim 给进入的 Activity，
     * exitAnim 给退出的 Activity；传 0 = 不配动画。
     */
    private fun applyTransition(open: Boolean, enterAnim: Int, exitAnim: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                if (open) OVERRIDE_TRANSITION_OPEN else OVERRIDE_TRANSITION_CLOSE,
                enterAnim,
                exitAnim,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(enterAnim, exitAnim)
        }
    }

    /**
     * 所有退出路径（返回键 / 顶栏返回 / 播完自动退出等）都会落到这里。瓦片飞行这一路
     * 由主界面飞行幕反向播放退场，播放器窗口直接撤掉：API 34+ 必须在 finish 之前声明，
     * 老版本在 finish 之后 overridePendingTransition 才生效。
     */
    override fun finish() {
        if (tileTransition && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            applyTransition(open = false, enterAnim = 0, exitAnim = 0)
        }
        super.finish()
        if (tileTransition && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            applyTransition(open = false, enterAnim = 0, exitAnim = 0)
        }
    }

    companion object {
        private const val EXTRA_PICK_CODE = "pick_code"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_PLAYLIST = "playlist"
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_SOURCE_URI = "source_uri"
        private const val EXTRA_START_MS = "start_ms"
        private const val EXTRA_RECORD_HISTORY = "record_history"
        private const val EXTRA_OP_LOG_CID = "op_log_cid"
        private const val EXTRA_OP_LOG_PATH = "op_log_path"

        /**
         * true = 进出场过渡由启动方（文件页主界面根层级的飞行幕）接管，本窗口不配动画。
         * 见 [com.open115.pad.ui.components.VideoPlayFlightOverlay]。
         */
        private const val EXTRA_TILE_TRANSITION = "tile_transition"

        /**
         * 起飞瓦片的图源（[com.open115.pad.ui.components.VideoHeroSource]）：
         * 飞行幕与播放页加载海报共用，播放器窗口的第一帧按它画在同一个 16:9 落点上，
         * 接住飞行幕的最后一帧。仅 [EXTRA_TILE_TRANSITION] 那条路会带。
         */
        private const val EXTRA_HERO_PREVIEW = "hero_preview"
        private const val EXTRA_HERO_PREVIEW_MTIME = "hero_preview_mtime"
        private const val EXTRA_HERO_THUMB = "hero_thumb"

        /**
         * 视频所在的云端目录 cid —— 长按「截图」设为预览图时，图上传到这里。
         *
         * 与 [EXTRA_OP_LOG_CID] **分开**：媒体库那条链路也要传它（但不该写文件页的操作记录），
         * 合成一个 extra 会让"要不要记操作记录"的依据变含糊。
         */
        private const val EXTRA_SOURCE_CID = "source_cid"

        /**
         * @param playlist 当前视图的播放列表（可为空：此时上一集/下一集均置灰）。
         *                 经 JSON 字符串传递；条目只含 pick_code 与标题，千集量级也只有百 KB 级。
         * @param index    当前条目在 playlist 中的下标。
         * @param startMs  指定起播位置（毫秒），0 = 沿用该视频自己的观看记录。
         *                 观影历史页点进来时用它 —— 那是**本机记的**进度，
         *                 比云端观看记录新（云端 10 秒才上报一次）。
         * @param recordHistory 是否写「观影历史」。**只有媒体库那条链路传 true**：
         *                 文件页的播放记录在操作记录里，两处各记一份是重复；
         *                 本机文件（传输中心/外部分享）也不记 —— 它们不在媒体库里。
         * @param opLogCid/opLogPath 文件页那路播放才带（其余入口为 null）：播放起点的目录
         *                 cid 与目录名。非空 = 播放器内**切集也要补一条 VIDEO_PLAY 操作记录**
         *                 —— 文件页的「最近浏览」按 `cid/文件名` 取最新记录，入口那条
         *                 只盖第一个视频，切集后的各集靠这两个值在 loadEpisodeAt 里补。
         */
        fun intent(
            context: Context,
            pickCode: String,
            name: String,
            playlist: List<PlaylistEntry> = emptyList(),
            index: Int = 0,
            startMs: Long = 0L,
            recordHistory: Boolean = false,
            opLogCid: String? = null,
            opLogPath: String? = null,
            /** 视频所在目录 cid（见 [EXTRA_SOURCE_CID]）——「截图设为预览图」上传到这里 */
            sourceCid: String? = null,
            /** 进出场过渡交给主界面根层级的瓦片飞行幕（见 [EXTRA_TILE_TRANSITION]） */
            tileTransition: Boolean = false,
            /** 起飞瓦片的图源（见 [EXTRA_HERO_PREVIEW]）：仅 tileTransition 那条路带 */
            heroPreviewPath: String? = null,
            heroPreviewMtime: Long = 0L,
            heroThumbUrl: String? = null,
        ): Intent {
            val json = runCatching {
                Json.encodeToString(ListSerializer(PlaylistEntry.serializer()), playlist)
            }.getOrNull()
            return Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_PICK_CODE, pickCode)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_PLAYLIST, json)
                .putExtra(EXTRA_INDEX, index)
                .putExtra(EXTRA_START_MS, startMs)
                .putExtra(EXTRA_RECORD_HISTORY, recordHistory)
                .putExtra(EXTRA_OP_LOG_CID, opLogCid)
                .putExtra(EXTRA_OP_LOG_PATH, opLogPath)
                .putExtra(EXTRA_SOURCE_CID, sourceCid)
                .putExtra(EXTRA_TILE_TRANSITION, tileTransition)
                .putExtra(EXTRA_HERO_PREVIEW, heroPreviewPath)
                .putExtra(EXTRA_HERO_PREVIEW_MTIME, heroPreviewMtime)
                .putExtra(EXTRA_HERO_THUMB, heroThumbUrl)
        }

        /**
         * 播本地/外部文件（已下载的文件、别的应用分享过来的视频）。
         *
         * ⚠️ 这类源**没有任何 115 接口可用**：播放地址、字幕列表、观看记录全都拿不到，
         * 所以加载链路是整条绕开的，不是把 pick_code 换成 uri 就行。
         * 代价是没有跨设备观看记录（只在本机记续播位置）、没有在线字幕、没有转码清晰度。
         *
         * 不传 mime：播放时让 ExoPlayer 嗅探容器，比外部声明的类型更可靠
         * （DownloadManager 常报 application/octet-stream，MimeTypeMap 又不认 mkv/m2ts）。
         */
        fun localIntent(context: Context, uri: String, name: String, startMs: Long = 0L): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_SOURCE_URI, uri)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_START_MS, startMs)

        /**
         * 取要播的 Uri，两条来源都要认：
         * - **本应用自己发起的显式 Intent**（传输中心点已下载的文件）→ Uri 放在 extra 里，
         *   这种 Intent 没有 action，只看 action 会漏掉，直接 finish 掉什么都没发生
         * - **外部调用** → `ACTION_VIEW` 取 `data`（文件管理器点开、浏览器点视频链接），
         *   `ACTION_SEND` 取 `EXTRA_STREAM`（分享视频走这个）
         *
         * ⚠️ EXTRA_STREAM 必须用 IntentCompat 取：`getParcelableExtra(String)` 在 API 33+ 已废弃。
         */
        private fun Intent.sourceUriOrNull(): String? {
            getStringExtra(EXTRA_SOURCE_URI)?.takeIf { it.isNotBlank() }?.let { return it }
            return when (action) {
                Intent.ACTION_VIEW -> data?.toString()
                Intent.ACTION_SEND ->
                    IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.toString()
                else -> null
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 进场动画期间就得是全屏：藏系统栏如果等 Compose 首帧（下面 PlayerScreen 里的
        // DisposableEffect）才做，窗口动画的前几百毫秒状态栏还挂在画面顶端 —— 动画越慢越显眼。
        // 在 onCreate 里藏，窗口 attach 到 WM 时（首帧之前）生效；Compose 那条继续兜底横竖屏切换。
        // ⚠️ MIUI 实测（小米平板）：窗口 attach 时请求藏系统栏（systemBars 或只藏 statusBars
        // 都一样、主题 windowFullscreen 也一样），系统会丢弃主题里的进场动画（硬切 + 先出黑帧；
        // 退场动画不受影响）。绕过办法是下面的 overridePendingTransition 显式指定动画。
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        // ⚠️ 见上：MIUI 在 attach 期藏栏会丢主题进场动画，显式 override 才稳（全版本可用，
        // API 34+ 走 overrideActivityTransition，见 applyTransition；它只管"打开"这一次过渡，
        // 返回方向由主题的 activityCloseExitAnimation 兜底 —— 退场没有系统栏变化，不会被丢）。
        tileTransition = intent.getBooleanExtra(EXTRA_TILE_TRANSITION, false)
        if (tileTransition) {
            // 文件页的「瓦片飞行」由主界面根层级接管（VideoPlayFlightOverlay），播放器窗口静默进场
            applyTransition(open = true, enterAnim = 0, exitAnim = 0)
        } else {
            applyTransition(open = true, enterAnim = R.anim.player_enter, exitAnim = R.anim.player_exit)
        }
        // 两种来源二选一：云盘（pick_code）或本地/外部（Uri）。都没有才退出 ——
        // 以前只看 pick_code，外部应用传 Uri 进来会被直接 finish 掉。
        val sourceUri = intent.sourceUriOrNull()
        val pickCode = intent.getStringExtra(EXTRA_PICK_CODE)
        val name = intent.getStringExtra(EXTRA_NAME) ?: ""
        if (sourceUri == null && pickCode.isNullOrBlank()) {
            finish()
            return
        }
        // 排障线索：外部 Uri 唤起时打一行（哪个 app 分享进来的、要打开什么）
        com.open115.pad.util.AppLog.i("PlayerLoad", "打开 uri=${sourceUri?.take(120)}")
        val playlist = intent.getStringExtra(EXTRA_PLAYLIST)?.let { raw ->
            runCatching {
                Json.decodeFromString(ListSerializer(PlaylistEntry.serializer()), raw)
            }.getOrNull()
        } ?: emptyList()
        val index = intent.getIntExtra(EXTRA_INDEX, 0)
            .coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
        val startMs = intent.getLongExtra(EXTRA_START_MS, 0L)
        val recordHistory = intent.getBooleanExtra(EXTRA_RECORD_HISTORY, false)
        val opLogCid = intent.getStringExtra(EXTRA_OP_LOG_CID)
        val opLogPath = intent.getStringExtra(EXTRA_OP_LOG_PATH)
        val sourceCid = intent.getStringExtra(EXTRA_SOURCE_CID)
        val heroPreviewPath = intent.getStringExtra(EXTRA_HERO_PREVIEW)
        val heroPreviewMtime = intent.getLongExtra(EXTRA_HERO_PREVIEW_MTIME, 0L)
        val heroThumbUrl = intent.getStringExtra(EXTRA_HERO_THUMB)
        setContent {
            Open115Theme {
                PlayerScreen(
                    container = appContainer,
                    initialPickCode = pickCode.orEmpty(),
                    initialName = name,
                    initialLocalUri = sourceUri,
                    playlist = playlist,
                    initialIndex = index,
                    initialStartMs = startMs,
                    recordHistory = recordHistory,
                    opLogCid = opLogCid,
                    opLogPath = opLogPath,
                    sourceCid = sourceCid,
                    // 飞行幕移交的首帧海报：只在文件页瓦片飞行这条路用（窗口不配动画）
                    heroFromTile = tileTransition && sourceUri == null,
                    heroPreviewPath = heroPreviewPath,
                    heroPreviewMtime = heroPreviewMtime,
                    heroThumbUrl = heroThumbUrl,
                    onBack = { finish() },
                )
            }
        }
    }
}

/**
 * 软解优先的解码器选择器（设置页「软件解码」开启时使用）。
 *
 * 只做**排序**、不做过滤：过滤成"仅软解"在个别编码上会得到空列表（例如某些设备的 AV1
 * 只有硬解），那样是直接起播失败，比花屏更难排查。软解排前面 + 解码器回退兜底，
 * 软解不存在或失败时仍能落回硬解。
 */
private val SOFTWARE_FIRST_DECODER = MediaCodecSelector { mime, secure, tunneling ->
    val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
    val sorted = infos.sortedBy { it.hardwareAccelerated }
    // 候选与最终顺序是排障的关键线索（花屏/黑屏时要能确认到底走的哪个解码器）。
    // 只在解码器初始化时打一行：adb logcat -s PlayerDecode
    com.open115.pad.util.AppLog.d(
        "PlayerDecode",
        "软解优先 $mime 候选=[${infos.joinToString { "${it.name}(hw=${it.hardwareAccelerated})" }}]" +
            " 顺序=[${sorted.joinToString { it.name }}]",
    )
    sorted
}

private data class PlayerPrefValues(
    val cacheEnabled: Boolean,
    val cacheMaxMb: Int,
    /** 预下载：播放时把后面的分片按顺序灌进播放缓存，到片尾为止（满了按进度滚动，见 PlayerPrefetcher） */
    val prefetchEnabled: Boolean,
    val speedBoost: Float,
    val seekSeconds: Int,
    /** 双击左 / 中 / 右区域的动作（设置页「播放器 → 手势」，见 [DoubleTapAction]） */
    val doubleTapLeft: DoubleTapAction,
    val doubleTapMiddle: DoubleTapAction,
    val doubleTapRight: DoubleTapAction,
    val miniProgress: Boolean,
    /** 软解优先（设置页可改，重进播放器生效） */
    val softwareDecode: Boolean,
    // 右上角状态栏四项（设置页「界面显示」分组）
    val showClock: Boolean,
    val showBattery: Boolean,
    val showNetSpeed: Boolean,
    val showSpecBadge: Boolean,
    /** 实验室：视频滤镜开关（设置页「实验室」） */
    val labFilterEnabled: Boolean,
    /** 实验室：滤镜参数串（16 个 float 逗号分隔，见 [FilterParams]） */
    val labFilterParams: String,
    /** 实验室：自定义滤镜模板（JSON 串，见 [CustomFilterPresetsCodec]） */
    val labFilterCustomPresets: String,
    /** 实验室：弹幕总开关（设置页「实验室」） */
    val labDanmuEnabled: Boolean,
    /** 实验室：弹幕源地址（弹幕面板里也能改，改完立刻按新源重匹配） */
    val labDanmuApi: String,
    /** 实验室：弹幕显示区域（屏幕上部高度的百分比） */
    val labDanmuArea: Int,
    /** 实验室：弹幕字号（sp） */
    val labDanmuTextSize: Float,
    /** 实验室：弹幕不透明度（0.3~1） */
    val labDanmuOpacity: Float,
    /** 实验室：弹幕滚动速度倍率（0.5~2） */
    val labDanmuScroll: Float,
    /** 实验室：弹幕屏蔽词原始串 */
    val labDanmuBlocklist: String,
    /** 实验室：弹幕密度（25/50/75/100，按时间轴均匀抽稀） */
    val labDanmuDensity: Int,
    /** 实验室：弹幕缓存时效（天） */
    val labDanmuCacheDays: Int,
) {
    /** 见上面的 cacheMaxMb：动态挡位时给到滑块上限，"按片 5%"由预下载裁 */
    val cacheLimitBytes: Long get() =
        if (cacheMaxMb == PlayerCache.CACHE_DYNAMIC) {
            PlayerCache.DYNAMIC_MAX_MB * 1024 * 1024
        } else {
            cacheMaxMb.coerceAtLeast(1).toLong() * 1024 * 1024
        }
}

/**
 * 播放页的「海报幕」：文件页飞行幕落点的延续 —— 同一图源、同一 16:9 矩形、同一 8dp 圆角
 * （与 [com.open115.pad.ui.components.VideoPlayFlightOverlay] 的落点参数一致）。
 *
 * 加载中与首帧未出时画在加载页/播放器上，播放器窗口的第一帧就是飞行幕的最后一帧，不再
 * 先黑一下再弹一个居中大转圈。图源为 null（瓦片本来就没图）时画与列表瓦片同款的类型角标，
 * 保证"飞的是它、落下的也是它"。小加载徽标由调用方按延迟后的 [showBadge] 控制显隐。
 *
 * [bitmap] 是飞行幕已经解好的位图（[VideoHeroHandoff]）：有就同步画 —— 播放页第一帧不等
 * Coil（全局 crossfade 会先黑一两帧再淡入）；没有才退回 [model] 的异步加载。
 */
@Composable
private fun PlayerHeroPlaceholder(
    model: Any?,
    fileName: String,
    showBadge: Boolean,
    modifier: Modifier = Modifier,
    bitmap: android.graphics.Bitmap? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val rect = fittedRect(16f / 9f, IntSize(constraints.maxWidth, constraints.maxHeight))
        val density = LocalDensity.current
        val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
        // 没有交接位图时的兜底：关掉全局 crossfade，解码完直接上屏，别再淡入一次
        val request = remember(model) {
            (model as? coil.request.ImageRequest)?.newBuilder()?.crossfade(false)?.build() ?: model
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .size(
                    width = with(density) { rect.width.toDp() },
                    height = with(density) { rect.height.toDp() },
                )
                .clip(RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val visual = kindVisualOf(fileName, false)
                Box(Modifier.fillMaxSize().background(visual.bg), contentAlignment = Alignment.Center) {
                    Icon(
                        visual.icon,
                        contentDescription = null,
                        tint = visual.tint,
                        modifier = Modifier.fillMaxSize(0.55f),
                    )
                }
            }
            // 小徽标：海报底沿一枚 40dp 半透明黑圆 + 22dp 转圈，不遮住画面
            AnimatedVisibility(
                visible = showBadge,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/**
 * 播放列表条目的 LazyList 稳定 key（从 [PlayerScreen] 抽成独立顶层函数，兼作单测入口）：
 * 身份取 `fid ?: pc`，同一身份多次出现时按出现序补 `#2`/`#3` 消歧。
 *
 * 注：0.9.0 发布包里这段内联在巨型 [PlayerScreen] 内触发了 D8 高位寄存器压缩 bug
 * （`const v286, 1` 被错误压成 `const/16 v30, 1`，引发 VerifyError 进播放即崩），
 * 抽离独立函数既缩小主方法字节码，也彻底脱离该方法的高寄存器分配区。
 */
internal fun playlistQueueKeys(queue: List<PlaylistEntry>): List<String> {
    val seen = HashMap<String, Int>()
    return List(queue.size) { i ->
        val entry = queue[i]
        val base = entry.fid ?: entry.pc
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        if (n == 1) base else "$base#$n"
    }
}

@Composable
fun PlayerScreen(
    container: AppContainer,
    initialPickCode: String,
    initialName: String,
    playlist: List<PlaylistEntry>,
    initialIndex: Int,
    onBack: () -> Unit,
    /** 本地/外部源（见 [PlayerActivity.localIntent]）。非空时整条云盘链路绕开 */
    initialLocalUri: String? = null,
    /** 指定起播位置（毫秒，0 = 用该视频自己的观看记录）。观影历史页点进来时给 */
    initialStartMs: Long = 0L,
    /**
     * 是否写「观影历史」（见 [PlayerActivity.intent] 的 recordHistory）。
     *
     * 只对**媒体库**那条链路为 true：文件页的播放记录在操作记录里，本机文件不在媒体库里。
     * 注意它是**不可变的入口参数**：切换软/硬解是这个 Activity 内的重建（走 pendingStartMs 那套），
     * 切集也只是换 currentPickCode，都不会重新进 onCreate。
     */
    recordHistory: Boolean = false,
    /**
     * 文件页那路播放才带（媒体库/本机/外部源为 null）：播放起点目录的 cid 与目录名。
     * 非空 = 播放器内**切集也要补写一条 VIDEO_PLAY 操作记录**：文件页列表的
     * 「最近浏览」时间按 `cid/文件名` 取最新记录，入口那条只盖第一个视频，
     * 切集（上下集/列表点播/连播顺延）后的各集靠 [loadEpisodeAt] 里补写。
     */
    opLogCid: String? = null,
    opLogPath: String? = null,
    /** 视频所在目录 cid（见 [EXTRA_SOURCE_CID]）：「截图设为预览图」上传到这里；拿不到则该功能提示不可用 */
    sourceCid: String? = null,
    /** 文件页瓦片飞行进入（见 [PlayerActivity] 的 tile_transition）：首帧海报由飞行幕移交 */
    heroFromTile: Boolean = false,
    /** 首帧海报图源：本机预览图路径 + 修改时间（与飞行幕共用内存键），没有时退回 [heroThumbUrl] */
    heroPreviewPath: String? = null,
    heroPreviewMtime: Long = 0L,
    heroThumbUrl: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    /**
     * 本地/外部源。**不可变**：本地播放没有「切集」概念，播放队列恒为空。
     */
    val localUri = initialLocalUri
    // 当前条目：切集时改这两个状态，下方 LaunchedEffect(itemKey) 会自动整套重载
    var currentPickCode by remember { mutableStateOf(initialPickCode) }
    /**
     * 「按条目记住偏好」的 key：云盘用 pick_code，本地用 uri。
     * 直接拿 currentPickCode 当 key 的话，本地源恒为空串 ⇒ 所有本地片共享一份
     * 手动覆盖状态（VR 模式被一部片改过，下一部也被当成改过）。
     */
    val itemKey = localUri ?: currentPickCode

    // 播放缓存**退出不清**（2026-10-07 改）：key 已按内容标识稳定化（见 PlayerCache），
    // 重进同一部片、往回拖进度都能直接命中，清掉才是浪费。占用由「缓存上限」LRU 兜底，
    // 登出与设置页的「清空播放缓存」负责清。

    var currentIndex by remember { mutableStateOf(initialIndex) }
    var currentName by remember { mutableStateOf(initialName) }
    /**
     * 可变播放队列：列表抽屉里删除条目会改这里（原始参数只在初始化时读一次）。
     * 删除当前播放项的顺延/防闪退逻辑见 deletePlaylistItem。
     */
    var playQueue by remember { mutableStateOf(playlist) }
    /**
     * 播放列表条目的稳定 key：LazyList 按内容身份复用行，删一条不影响其余行的滑动偏移/高亮/动画。
     * 身份用 fid ?: pc；跨库同片进同一队列时两条 pc 会相同（LazyList 重复 key 直接抛异常）
     * → 按出现序补 #2/#3 消歧。队列只会整表替换/删除条目、不会原地改内容，随 playQueue 重算即可。
     */
    val queueKeys = remember(playQueue) { playlistQueueKeys(playQueue) }
    /**
     * 起播位置覆盖值（在下一次重新加载媒体时生效）：
     * - null → 沿用该视频自己的观看记录（首次从文件页进入时行为不变）
     * - 0L   → 切集时强制从头播（需求：切集后进度归零）
     * - 其它 → 就地重建播放器时（切换软/硬解）带回原位置，免得跳回云端观看记录
     * 初值来自 [initialStartMs]：观影历史页点进来时带的是**本机记的**进度
     * （比云端观看记录新 —— 那边 10 秒才上报一次，刚退出时可能还没轮到）。
     * 若希望切集也续播，把 switchEpisode 里的 `pendingStartMs = 0L` 去掉即可。
     */
    var pendingStartMs by remember { mutableStateOf(initialStartMs.takeIf { it > 0L }) }
    /**
     * 重新加载时要保留的清晰度档位（只有"切换软/硬解重建播放器"会用到）。
     * 不带的话重算 targetDef 会退回默认最高档，用户手动选的 1080P / 原盘会被悄悄改掉。
     */
    var pendingKeepDef by remember { mutableStateOf<Int?>(null) }
    var lastEpisodeSwitchAt by remember { mutableStateOf(0L) }
    /** 切清晰度请求序号：预载循环用它判断自己是否被新一轮切换接管（比较 currentDef 不够，旧值≠目标值恒成立） */
    var qualitySwitchTick by remember { mutableStateOf(0) }

    var data by remember { mutableStateOf<VideoPlayData?>(null) }
    var currentDef by remember { mutableStateOf(0) }
    var subtitles by remember { mutableStateOf<List<SubtitleCfg>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    /**
     * 飞行幕移交的首帧海报幕（文件页瓦片飞行进来才有）：从 true 起跑，**首帧真正渲染出来**
     * （onRenderedFirstFrame）才落下 —— 只落一次，切集 / 切清晰度 / 切软硬解重建都不再盖回来
     * （那些时候用户已经在看画面，再盖一张海报反而突兀）。
     */
    var heroCurtain by remember { mutableStateOf(heroFromTile) }
    /** 当前播的还是入口那条（切集后旧海报不能再盖到新片上）且首帧还没出 */
    val heroPosterActive = heroCurtain && heroFromTile && currentPickCode == initialPickCode
    val heroModel = remember(heroFromTile, initialPickCode, heroPreviewPath, heroPreviewMtime, heroThumbUrl) {
        if (!heroFromTile) null
        else heroImageModel(context, initialPickCode, heroPreviewPath, heroPreviewMtime, heroThumbUrl)
    }
    /**
     * 飞行幕已经解好的位图（[VideoHeroHandoff]，同进程直接引用）：有它首帧就同步画，
     * 不等 Coil —— 否则全局 crossfade 会让播放页第一帧先黑再淡入。只认入口这条片子。
     */
    val heroHandoffBitmap = if (heroFromTile && VideoHeroHandoff.pickCode == initialPickCode) {
        VideoHeroHandoff.bitmap
    } else {
        null
    }
    // 海报幕淡出（280ms）期间还要用这张位图：等它彻底退出再放掉交接引用。
    // ⚠️ 不能一首帧就清：清空是快照状态，会触发重组把幕里的海报退回 Coil 异步加载，
    //    淡出中途闪黑（录屏实测 3 帧纯黑 + 半透明海报再淡出）。
    LaunchedEffect(heroPosterActive, heroFromTile) {
        if (heroFromTile && !heroPosterActive) {
            delay(340L)
            VideoHeroHandoff.clear()
        }
    }
    // 播放页退出时把交接引用清掉（淡出结束已清过），别让大图被静态字段一直持有
    DisposableEffect(heroFromTile) {
        onDispose { if (heroFromTile) VideoHeroHandoff.clear() }
    }
    /** 小加载徽标：进播放页 400ms 后还没出首帧才露面（起播快时整段看不到转圈） */
    var heroBadge by remember { mutableStateOf(false) }
    LaunchedEffect(heroFromTile) {
        if (!heroFromTile) return@LaunchedEffect
        delay(400L)
        heroBadge = true
    }
    /** 播放中缓冲（不含首次加载：起播全屏加载由 loading 接管）；短暂抖动不打扰，延迟 400ms 才显示 */
    var rebuffering by remember { mutableStateOf(false) }
    var showBuffering by remember { mutableStateOf(false) }
    /**
     * 最近一次用户 seek 目标已在本机时的时刻（elapsedRealtime），0 = 无/已恢复。
     * 只用于放宽缓冲圈的显示延迟，不影响真正等网络时的提示。
     */
    var cachedSeekAt by remember { mutableStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    /** 「重试」序号：进主加载 effect 的 key，点一次就让整条起播链路重跑 */
    var reloadToken by remember { mutableStateOf(0) }
    /**
     * 这一轮是不是"云端转码未就绪 → 只能按原盘播"的兜底。
     *
     * 兜底时 [data] 恒为 null（没有转码档可挂），但观看进度/续播该照记，
     * 所以进度上报那道 `data != null` 的闸门要放它过（见进度上报的 effect）。
     */
    var originalOnlyFallback by remember { mutableStateOf(false) }
    /**
     * 本会话是否已经为"不可 seek 的原盘档"自动降过档。
     *
     * 不可 seek 的原盘文件（无索引的分片 MP4/TS/MKV）换到 HLS 档就拖得动了；但**原画（100）
     * 有时指向原始文件字节**，切过去同样不可 seek —— 防止在 999↔100 之间打转，只降一次。
     * 切集/重载时在装载 effect 里复位（见 LaunchedEffect(itemKey, player, reloadToken)）。
     */
    var unseekableFellBack by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }
    var audioMenuOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var currentSpeed by remember { mutableStateOf(1f) }
    // -1 = 默认音轨；其余为 multitrack_list 下标，播放地址追加 audio_track=N
    var currentAudio by remember { mutableStateOf(-1) }
    // 字幕加载失败可能导致整个媒体准备失败：失败后自动降级为无字幕重试
    var useSubs by remember { mutableStateOf(true) }
    var controllerVisible by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    // 进度显示三件套（毫秒）：已播 / 总时长 / 已缓冲，两种形态共用。
    //
    // ★ 用 Long 版 State（`mutableStateOf(0L)` 每写一次就装箱一个 Long：4 次/秒 ×3 个）；
    // ★ 并且把 State **对象本身**传下去给进度条（见 InteractiveSeekBar / MiniProgressBar），
    //   而不是传 `positionMs` 的值 —— 值一传，读到它的那个大 Composable（整条控制栏）
    //   就会每 250ms 重组一次；传 State 之后只有真正读值的 Canvas 重绘和那个时间文本重组。
    //   这里保留 `by` 委托，让播放器内部其余读写照旧。
    val positionState = remember { mutableLongStateOf(0L) }
    var positionMs by positionState
    val durationState = remember { mutableLongStateOf(0L) }
    var durationMs by durationState
    val bufferedState = remember { mutableLongStateOf(0L) }
    var bufferedMs by bufferedState
    /**
     * 本机缓存状态：已缓存的时间区间（进度条画淡蓝）与字节数（状态栏"缓存 N MB"）。
     * 与 [bufferedMs]（内存缓冲窗口）是两码事：前者决定"拖回去要不要重新下载"。
     */
    var prefetchState by remember { mutableStateOf(PrefetchState()) }
    // 正在拖拽交互式进度条：期间冻结进度轮询，避免与播放器内部进度互相拉扯
    var isDraggingSeek by remember { mutableStateOf(false) }
    /** 已经对哪个条目提示过"这个文件拖不了"（每条目只提示一次，别每拖一下弹一遍） */
    var seekBlockedFor by remember { mutableStateOf("") }
    // 在线字幕（迅雷搜索加载）与搜索框开关
    var onlineSubs by remember { mutableStateOf<List<SubtitleCfg>>(emptyList()) }
    var onlineSubOriginal by remember { mutableStateOf<ByteArray?>(null) }
    var onlineSubCfg by remember { mutableStateOf<SubtitleCfg?>(null) }
    var onlineSubExt by remember { mutableStateOf("srt") }
    /** [onlineSubs] 非空时表示它来自哪儿（在线搜索 / 本地文件 / 官方字幕转的本地副本） */
    var subOrigin by remember { mutableStateOf(SubOrigin.OFFICIAL) }
    /**
     * 字幕时间轴微调量：**正值 = 字幕提前（更早出现），负值 = 字幕延后**。
     * 与按钮上的 +0.5s / -0.5s 同号；落到字幕文件时取负号传给 [shiftSubtitleTimestamps]
     * （那个函数的参数是"时间戳加多少"，正值 = 延后）。
     */
    var subOffsetMs by remember { mutableStateOf(0L) }
    var showSubSearch by remember { mutableStateOf(false) }
    /** 投屏遥控界面的在线字幕搜索：结果推给电视端加载，与本地 [showSubSearch] 互不相干 */
    var castSubSearchOpen by remember { mutableStateOf(false) }
    var subsEnabled by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var subsMenuOpen by remember { mutableStateOf(false) }
    /**
     * 本次会话是否已显式选过字幕（在线搜索/本地文件/还原官方/微调官方字幕）。
     * 显式选择后重载媒体不再自动恢复缓存字幕，避免把用户"还原官方"的操作顶掉；
     * 切集时复位，让新一集按自己的缓存自动恢复。
     */
    var subChoiceExplicit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    /**
     * 字幕菜单顶部「当前字幕」的文案：交代现在挂的是哪一路字幕。
     * 官方列表挂在 mediaItem 上时才知道有几条/什么语言，外挂那一路看 [onlineSubCfg] 的标题。
     */
    val currentSubDesc: String = when {
        onlineSubs.isNotEmpty() -> subOrigin.label +
            (onlineSubCfg?.title?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
        subtitles.isNotEmpty() -> "115 官方字幕" + run {
            val langs = subtitles.mapNotNull { it.language?.takeIf(String::isNotBlank) }.distinct()
            when {
                langs.isNotEmpty() -> " · " + langs.joinToString("/")
                subtitles.size > 1 -> " · 共 ${subtitles.size} 条"
                else -> ""
            }
        }
        else -> "无（本片没有可用字幕）"
    }

    /**
     * 这个视频上次搜过但没上传云盘的字幕如果在本机缓存里，起播时静默挂回去：
     * 用缓存文件直接当外挂字幕（`file://`），不再搜索/下载；也不修改全局字幕开关，
     * 用户全局关了字幕时照旧不显示。缓存缺失/文件坏掉返回 false，调用方继续走官方字幕。
     */
    suspend fun restoreCachedOnlineSubtitle(pickCode: String): Boolean {
        if (pickCode.isBlank() || onlineSubs.isNotEmpty() || subChoiceExplicit) return false
        val hit = withContext(Dispatchers.IO) { container.subtitleCache.get(pickCode) } ?: return false
        val cfg = SubtitleCfg(
            url = android.net.Uri.fromFile(hit.file).toString(),
            mime = hit.mime,
            language = hit.language,
            title = hit.title,
        )
        onlineSubOriginal = hit.bytes
        onlineSubCfg = cfg
        onlineSubExt = hit.ext
        subOrigin = SubOrigin.ONLINE
        subOffsetMs = 0L
        onlineSubs = listOf(cfg)
        return true
    }

    // 右下角控制排：交互后显示 4 秒自动淡出
    var controlRowVisible by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var controlRowUntil by remember { mutableStateOf(0L) }

    // 手势 HUD / 反馈状态
    var gestureHudSide by remember { mutableStateOf(0) } // 1 亮度(右) -1 音量(左) 0 无
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudProgress by remember { mutableStateOf<Float?>(null) }
    var gestureHudAt by remember { mutableStateOf(0L) }
    var seekPreviewTarget by remember { mutableStateOf<Long?>(null) }
    var seekPreviewDur by remember { mutableStateOf(0L) }
    var seekPreviewDelta by remember { mutableStateOf(0) }
    var seekPreviewBoost by remember { mutableStateOf(false) }

    // ---- 播放模式（顺序/单片循环/随机）与画面旋转 ----
    var playMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(PlayMode.SEQUENTIAL) }
    // 已播完条目的 pick_code 集合：随机模式从"剩余未播"里选
    val playedKeys = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    // 画面旋转角（0/90/180/270，顺时针）
    var videoRotation by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    // STATE_ENDED 信号（listener 内自增，LaunchedEffect 里按模式续播）
    var endedTick by remember { mutableStateOf(0) }
    // 视频帧宽高比来源（onVideoSizeChanged）：旋转后做等比适配用
    var vsVideoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    // 内存快照日志的节流（onRenderedFirstFrame 在每次 seek 后也会重发）
    var lastMemLogAt by remember { mutableStateOf(0L) }
    var dtFx by remember { mutableStateOf<DoubleTapFx?>(null) }
    // 水波纹轮次用自增序号而不是 currentTimeMillis：同一毫秒内的两次（左右两侧同时双击）
    // 会撞成同一个 id，而 DoubleTapFxOverlay 的 remember(fx.id) 会因此复用上一轮的动画
    // （alpha 已归零）→ 第二下水波纹不亮。
    var dtFxSeq by remember { mutableStateOf(0L) }
    fun pulseDoubleTapFx(side: Int, label: String) {
        dtFxSeq += 1L
        dtFx = DoubleTapFx(side, label, dtFxSeq)
    }
    var speedCapsule by remember { mutableStateOf<String?>(null) }
    var controllerHideJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // ---- 屏幕防误触锁 ----
    var screenLocked by remember { mutableStateOf(false) }
    var lockDimmed by remember { mutableStateOf(false) }
    var lockWakeAt by remember { mutableStateOf(0L) }
    // ---- 播放列表抽屉 ----
    var playlistOpen by remember { mutableStateOf(false) }

    // ---- VR 视角（180/360 立体素材实时反投影成平面观看）----
    /**
     * 当前 VR 模式；`null` = 关闭。
     * 关闭时渲染路径完全走原来的 TextureView，一行逻辑都不受影响。
     */
    var vrMode by remember { mutableStateOf<VrMode?>(null) }
    val vrState = remember { VrViewState() }
    /**
     * GL 视图实例。用 AtomicReference 是因为陀螺仪回调来自传感器线程，
     * 而视图的创建/销毁发生在组合里。
     */
    val vrViewRef = remember { java.util.concurrent.atomic.AtomicReference<VrViewportView?>(null) }
    /**
     * "下一帧首帧要做一次视角归位" —— 只有真正的**装载**才置位（onMediaItemTransition 与下面那个
     * 进片 effect），seek 一处都不碰。
     *
     * ★ 为什么需要它：ExoPlayer 在 **seek 之后也会重发 `onRenderedFirstFrame`**（解码器 flush、
     *   渲染器重新出第一帧），早先那里无条件归位视角，于是"拖进度条 / 双击快进"这类赶进度操作
     *   会把用户调好的视角掰回正前方（用户实测报的 bug）。初值 true：冷启动进 VR 时首帧兜一次底。
     */
    val vrCenterPending = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    val vrGyro = remember { VrGyroController(context) }
    var vrGyroOn by remember { mutableStateOf(false) }
    var vrHudText by remember { mutableStateOf<String?>(null) }
    var vrMenuOpen by remember { mutableStateOf(false) }

    // ---- 投屏（DLNA，非 VR）----
    /** 会话状态（Idle / Connecting / Casting）；电视侧进度不在这里，避免每 2 秒重组整页 */
    val castState by CastSession.state.collectAsState()
    val castCasting = castState is CastUiState.Casting
    val castConnecting = castState is CastUiState.Connecting
    var castMenuOpen by remember { mutableStateOf(false) }
    var castDevices by remember { mutableStateOf(emptyList<CastDevice>()) }
    var castScanning by remember { mutableStateOf(false) }
    var castError by remember { mutableStateOf<String?>(null) }
    // 投屏状态与进度由 CastSession 自己轮询（见其 startPolling 注释）：
    // 这里不再挂 effect —— 用户离开播放页后，屏幕上只剩浮标/通知，那时仍然需要有人
    // 去发现"电视端退出了播放"，而播放页的 effect 那时候早就不在了。
    /**
     * 滑杆显示值。必须单独放一份 Compose 状态：`VrViewState` 里的字段是普通变量
     * （故意不走快照系统，免得每帧都触发重组），Slider 是受控组件，
     * 读普通变量的话拖动时滑块根本不会动。
     */
    var vrPanniniUi by remember { androidx.compose.runtime.mutableFloatStateOf(VrViewState.DEFAULT_PANNINI) }
    /**
     * 竖屏 VR 视窗档位（**只在竖屏生效**，横屏恒满屏）。
     * 横屏不给档位：Pannini 已经压在长轴（水平）上，实测 4:3~21:9 最差边缘拉伸
     * 都锁在 1.65~1.70×，长宽比不是瓶颈，收窄只会白丢画面宽度。详见 [VrWindow]。
     */
    var vrWindow by remember { mutableStateOf(VrWindow.FULL) }
    /** 被用户手动改过设置的条目 pick_code：改过就不再让自动识别覆盖 */
    var vrTouchedFor by remember { mutableStateOf<String?>(null) }
    /** 持久化值："" = 自动识别，"off" = 明确关闭，否则是 VrMode.name */
    val vrStoredMode by container.playerPrefs.vrMode.collectAsState(initial = null)
    val vrStoredEye by container.playerPrefs.vrRightEye.collectAsState(initial = false)
    val vrStoredGyro by container.playerPrefs.vrGyro.collectAsState(initial = null)
    /** 边缘畸变抑制强度（Pannini d） */
    val vrStoredPannini by container.playerPrefs.vrPanniniD.collectAsState(initial = null)

    // ---- 双指缩放画面（非 VR）----
    /** 缩放/平移状态：画面框那一层用 graphicsLayer 应用；TextureView 参与 View 变换 */
    val videoZoom = remember { VideoZoomState() }
    /** 只在"是否放大"翻转时触发重组（缩放过程中每帧读 scale 会把整列按钮都重组一遍） */
    val zoomActive by remember { derivedStateOf { videoZoom.isZoomed } }
    // 换片 / 进出 VR / 旋转画面：缩放归位（旋转后继续套旧偏移会歪出画面）
    LaunchedEffect(currentPickCode, vrMode, videoRotation) { videoZoom.resetNow() }

    /** 画面还原：逐帧动画缩回 1 倍（直接 snap 回去在放大 3~4 倍时很生硬） */
    fun resetZoomAnimated() {
        val s0 = videoZoom.scale
        if (s0 <= VideoZoomState.MIN_SCALE + 0.001f) return
        val x0 = videoZoom.panX
        val y0 = videoZoom.panY
        scope.launch {
            androidx.compose.animation.core.animate(
                0f,
                1f,
                animationSpec = tween(280),
            ) { t, _ ->
                videoZoom.set(s0 + (1f - s0) * t, x0 * (1f - t), y0 * (1f - t))
            }
        }
    }
    /** 竖屏 VR 视窗档位名（`VrWindow.name`） */
    val vrStoredWindow by container.playerPrefs.vrWindow.collectAsState(initial = null)
    /** 分辨率能不能猜出 VR 布局（决定 VR 按钮是否出现） */
    val vrGuess = remember(vsVideoSize) {
        VrDetector.guess(vsVideoSize.width, vsVideoSize.height)
    }

    /** 把当前视角推给 GL 线程：只换 uniform，不重建任何东西 */
    fun pushVrParams() {
        vrViewRef.get()?.updateParams(vrState.snapshot())
    }

    // 自动识别 + 手动兜底。
    //
    // ⚠️ 持久化的模式是「**当素材确实是 VR 时**用哪种布局」，不是「所有视频都开 VR」。
    //    早期版本漏了 `guess == null` 这一档，导致用户手动选过一次模式之后，
    //    那个模式被无条件套用到**后面每一条视频**（包括普通 16:9 视频）——
    //    表现就是"播完 VR 片再播普通片，VR 键还在、原手势全失效"。
    //    判定必须前置：分辨率猜不出 VR 布局 ⇒ 一律关闭。
    LaunchedEffect(vsVideoSize, vrStoredMode, itemKey) {
        val stored = vrStoredMode ?: return@LaunchedEffect
        if (vrTouchedFor == itemKey) return@LaunchedEffect
        val guess = VrDetector.guess(vsVideoSize.width, vsVideoSize.height)
        val next = when {
            stored == VR_MODE_OFF -> null
            guess == null -> null
            stored.isEmpty() -> guess
            else -> VrMode.entries.firstOrNull { it.name == stored } ?: guess
        }
        if (next != vrMode) {
            vrMode = next
            next?.let { m ->
                vrState.mode = m
                vrState.resetForNewMode()
                pushVrParams()
            }
        }
    }

    // 取眼 / 畸变抑制偏好随模式生效
    LaunchedEffect(vrMode, vrStoredEye, vrStoredPannini) {
        vrState.rightEye = vrStoredEye
        // 用户在当前这条片子里拖过滑杆就不再回写，否则拖动过程中会被覆盖打断
        if (vrTouchedFor != itemKey) {
            vrStoredPannini?.let {
                vrState.setPannini(it)
                vrPanniniUi = vrState.panniniD
            }
        }
        pushVrParams()
    }

    // 陀螺仪开关与持久化首值同步（只在未手动改过的条目上套用）
    LaunchedEffect(vrStoredGyro, itemKey) {
        val v = vrStoredGyro ?: return@LaunchedEffect
        if (vrTouchedFor != itemKey) vrGyroOn = v
    }

    // 视窗档位是全局偏好：不随条目走，也不存在"拖到一半被回写打断"的问题，
    // 所以直接单向同步即可，不需要 vrTouchedFor 那套保护
    LaunchedEffect(vrStoredWindow) {
        VrWindow.entries.firstOrNull { it.name == vrStoredWindow }?.let { vrWindow = it }
    }

    /**
     * 换片 / 换集时把视角归到「复位」状态（含陀螺仪基准与视场角），
     * 让**进片时的默认状态就等于按一次复位键之后的状态**。
     *
     * 不补这一段的话，同一 VR 模式下切到下一部片时上面那个 effect 不会触发
     * `resetForNewMode`（模式没变），视角会带着上一部片的朝向进来，用户每次都得
     * 先手动按一次复位。部分素材的默认朝向本来就不是用户想看的方向，这一步更省事。
     *
     * 只依赖 (itemKey, vrMode) 两个 key：用户拖视角、捏合缩放都不会触发它。
     */
    LaunchedEffect(itemKey, vrMode) {
        if (vrMode == null) return@LaunchedEffect
        // 视角自己"跳"回正前方时能一眼看出是谁干的：adb logcat -s PlayerVr
        com.open115.pad.util.AppLog.d("PlayerVr", "视角归位 item=$itemKey mode=${vrMode?.name}")
        vrState.resetView()
        vrGyro.recenter()
        pushVrParams()
        // 首帧兜底：这次归位可能早于 GL 视图 / 视频流就绪，让下一帧首帧再归位一次
        vrCenterPending.set(true)
    }

    // 陀螺仪生命周期：只在 VR 模式 + 开关打开 + 设备确实有传感器时才注册。
    // key 用 gyroActive 而不是 (vrGyroOn, vrMode)：后者在「VR180 → 360」这类
    // 仍在 VR 内的模式切换时会重启传感器，而 start() 会把基准清零 ⇒ 视角被强制复位，
    // 用户会觉得"只是换了个投影，怎么朝向也跳了"。
    val gyroActive = vrGyroOn && vrMode != null && vrGyro.available
    DisposableEffect(gyroActive) {
        if (gyroActive) {
            vrGyro.displayRotation =
                (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation
                    ?: android.view.Surface.ROTATION_0
            vrGyro.onRotate = { m ->
                vrState.applyGyro(m)
                // GLSurfaceView.requestRender 是线程安全的，可以直接从传感器线程调，
                // 不用绕主线程队列（陀螺仪 200Hz，绕一圈会明显滞后）
                pushVrParams()
            }
            vrGyro.start()
        }
        onDispose {
            vrGyro.onRotate = null
            vrGyro.stop()
        }
    }

    // 退出播放器时确保传感器不再持有监听
    DisposableEffect(Unit) {
        onDispose {
            vrGyro.stop()
            vrViewRef.set(null)
        }
    }

    /**
     * 抽屉列表的滚动状态：**必须提升到抽屉之外**。
     *
     * 抽屉收起时 AnimatedVisibility 会把内容移出组合，状态若建在抽屉内部，
     * 每次展开都是新实例 → 一律回到顶部（长列表下当前集被甩出视野，正是那个
     * "切集/删除后回弹到 Index 0"的 bug）。放这里再配 rememberSaveable，
     * 收起/展开、列表数据轻微重组都保留滚动偏移。
     */
    val playlistListState = androidx.compose.runtime.saveable.rememberSaveable(
        saver = LazyListState.Saver,
    ) { LazyListState() }

    /**
     * 跟随当前播放项：切集（自动播完续播 / 上下集 / 随机 / 列表点播 / 删前移）或刚展开
     * 抽屉时，把当前项平滑滚到视口正中。
     *
     * 三条防打架 / 防偏差规则：
     * ① 用户正在手动滑动（含松手后的惯性）时先让位——等它停下再跟，最多等 3 秒；
     *    等不到（用户还在翻）就放弃这一次，避免"人正往上翻、程序硬拉回去"。
     * ② 全程用 animateScrollToItem / animateScrollBy 平滑滚动，没有瞬移；
     *    滚动途中用户手指按下，Compose 的输入优先级会直接接管并取消动画。
     * ③ 抽屉刚展开时首帧的视口尺寸还没算准（实测会让目标项偏出一行），所以滚完
     *    按目标项的**实际位置**复核一次，偏差超过半行就用 animateScrollBy 校正；
     *    两轮封顶，避免来回抖动。
     */
    LaunchedEffect(playlistOpen, currentIndex, playQueue.size) {
        if (!playlistOpen || playQueue.isEmpty()) return@LaunchedEffect
        if (playlistListState.isScrollInProgress) {
            val stopped = withTimeoutOrNull(3000) {
                snapshotFlow { playlistListState.isScrollInProgress }.first { !it }
            }
            if (stopped == null) return@LaunchedEffect
        }
        // 抽屉刚出现时列表还没布局：拿不到行高、滚动也会被丢弃，等一帧再算
        if (playlistListState.layoutInfo.visibleItemsInfo.isEmpty()) {
            withTimeoutOrNull(500) {
                snapshotFlow { playlistListState.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
            }
        }
        val target = currentIndex.coerceIn(0, playQueue.lastIndex)
        repeat(2) { pass ->
            val info = playlistListState.layoutInfo
            // 行高取任一可见项（列表行同高）；一屏放得下就没有跟随可言，直接不做
            val itemH = info.visibleItemsInfo.firstOrNull()?.size ?: return@LaunchedEffect
            val viewportH = info.viewportSize.height
            if (itemH <= 0 || info.totalItemsCount * itemH <= viewportH) return@LaunchedEffect
            if (pass == 0) {
                // 先按"行高/视口高"估一个居中偏移滚过去（负值 = 目标项落在视口顶部之下）
                runCatching { playlistListState.animateScrollToItem(target, (itemH - viewportH) / 2) }
            }
            // 复核：目标项中心与视口中心的偏差，超过半行就补一次
            val cur = playlistListState.layoutInfo
            val t = cur.visibleItemsInfo.firstOrNull { it.index == target } ?: return@LaunchedEffect
            val delta = (t.offset + t.size / 2) - cur.viewportSize.height / 2
            if (abs(delta) <= t.size / 2) return@LaunchedEffect
            runCatching { playlistListState.animateScrollBy(delta.toFloat()) }
        }
    }

    // ---- 播放列表删除的轻量提示（替代 snackbar，播放界面无 SnackbarHost）----
    var playerToast by remember { mutableStateOf<String?>(null) }

    fun toast(text: String) {
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    }

    /**
     * 拖动进度前的统一闸门。
     *
     * 为什么需要：无索引的**分段 MP4**（B 站 XCoder / Bento4 封装那类）在 ExoPlayer 里
     * `isCurrentMediaItemSeekable=false` —— 任何 seekTo 都会被它"纠正"回默认位置 0，
     * 用户看到的就是"进度条一拖就从头播"。这里直接拦住并解释一次，别让它真的跳回片头。
     *
     * 转码档（HLS）是按分片索引的，能正常拖；原盘是这种封装时只能从头看。
     */
    fun notifySeekUnsupported() {
        if (seekBlockedFor == itemKey) return
        seekBlockedFor = itemKey
        com.open115.pad.util.AppLog.i("PlayerSeek", "该文件不支持拖动（seekable=false）key=$itemKey")
        toast("这个文件缺少索引，拖不了进度（分段 MP4）；有转码档的话切一档就能拖")
    }

    // 播放地址签名有时效（实测约 30+ 分钟），且 HLS 分片签名过期同样表现为 403。
    // 自愈策略：允许连续换几次地址（带递退间隔），而不是一次不成就放弃——
    // 上游/CDN 抖动往往几秒内自愈，旧逻辑 30 秒冷却会把可恢复的抖动直接变成硬报错。
    var lastAddressRefreshAt by remember { mutableStateOf(0L) }
    var refreshAttempts by remember { mutableStateOf(0) }

    // 播放器参数先读取完再构建播放器，避免播放中途被重建打断
    var pv by remember { mutableStateOf<PlayerPrefValues?>(null) }
    /**
     * 状态栏实时网速的采样计。挂到两个播放器（主 + 切档预载）的上游 DataSource 工厂上，
     * 统计**实际经过网络**的字节；缓存命中不经上游，速率自然归零。
     */
    val hudNetSpeed = remember { NetSpeedMeter() }
    LaunchedEffect(Unit) {
        subsEnabled = container.playerPrefs.subtitlesEnabled.first()
        pv = PlayerPrefValues(
            cacheEnabled = container.playerPrefs.cacheEnabled.first(),
            cacheMaxMb = container.playerPrefs.cacheMaxMb.first(),
            prefetchEnabled = container.playerPrefs.prefetchEnabled.first(),
            speedBoost = container.playerPrefs.speedBoost.first(),
            seekSeconds = container.playerPrefs.seekSeconds.first(),
            doubleTapLeft = container.playerPrefs.doubleTapLeftAction.first(),
            doubleTapMiddle = container.playerPrefs.doubleTapMiddleAction.first(),
            doubleTapRight = container.playerPrefs.doubleTapRightAction.first(),
            miniProgress = container.playerPrefs.alwaysShowMiniProgress.first(),
            softwareDecode = container.playerPrefs.softwareDecode.first(),
            showClock = container.playerPrefs.showClock.first(),
            showBattery = container.playerPrefs.showBattery.first(),
            showNetSpeed = container.playerPrefs.showNetSpeed.first(),
            showSpecBadge = container.playerPrefs.showSpecBadge.first(),
            labFilterEnabled = container.playerPrefs.labFilterEnabled.first(),
            labFilterParams = container.playerPrefs.labFilterParams.first(),
            labFilterCustomPresets = container.playerPrefs.labFilterCustomPresets.first(),
            labDanmuEnabled = container.playerPrefs.labDanmuEnabled.first(),
            labDanmuApi = container.playerPrefs.labDanmuApi.first(),
            labDanmuArea = container.playerPrefs.labDanmuArea.first(),
            labDanmuTextSize = container.playerPrefs.labDanmuTextSize.first(),
            labDanmuOpacity = container.playerPrefs.labDanmuOpacity.first(),
            labDanmuScroll = container.playerPrefs.labDanmuScroll.first(),
            labDanmuBlocklist = container.playerPrefs.labDanmuBlocklist.first(),
            labDanmuDensity = container.playerPrefs.labDanmuDensity.first(),
            labDanmuCacheDays = container.playerPrefs.labDanmuCacheDays.first(),
        )
        // 记忆上次播放亮度：进播放器时把上次手势调好的值套到窗口上。
        // 关着 / 没调过（-1）就什么都不做，跟随系统亮度。
        if (container.playerPrefs.rememberBrightness.first()) {
            val saved = container.playerPrefs.lastBrightness.first()
            if (saved in 0.01f..1f) {
                (context as? Activity)?.window?.let { win ->
                    win.attributes = win.attributes.apply { screenBrightness = saved }
                }
            }
        }
    }
    val prefs = pv
    if (prefs == null) {
        if (heroFromTile) {
            // 读偏好只要几十毫秒，但这也是播放器窗口的第一帧：直接摆出飞行幕刚落到的那张海报，
            // 不先黑一帧再弹转圈
            PlayerHeroPlaceholder(
                model = heroModel,
                fileName = currentName,
                showBadge = heroBadge,
                modifier = Modifier.fillMaxSize(),
                bitmap = heroHandoffBitmap,
            )
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        return
    }

    // ---- 实验室：视频滤镜 ----
    /**
     * 当前滤镜参数。
     *
     * ⚠️ 每次改动都要**换新实例**（copy 后改字段）：参数是普通 data class，原地改字段
     * 不会让读取它的 Compose 重新组合，面板上的滑块也就不会跟着动。
     */
    var filterParams by remember(prefs) {
        mutableStateOf(FilterParams.fromPrefString(prefs.labFilterParams))
    }
    /** 面板开关。与 VR 菜单互斥：两个都挂在控制排顶部，同时开会叠在一起 */
    var filterMenuOpen by remember { mutableStateOf(false) }
    /** 着色器建不起来（驱动异常）时置位 → 退回原渲染路径，只退一次 */
    var filterGlFailed by remember { mutableStateOf(false) }
    /** 已经落盘的参数串：避免重复写（DataStore 每次写都是一次磁盘事务） */
    var filterPersisted by remember(prefs) { mutableStateOf(prefs.labFilterParams) }
    /** GL 视图实例：截图与"播放器重建后补挂输出面"都要用（同 [vrViewRef]） */
    val filterViewRef = remember { java.util.concurrent.atomic.AtomicReference<FilterViewportView?>(null) }

    /**
     * 对比模式（**会话级，不落盘**）：开了滤镜时画面左半原图、右半滤镜，中间一条细白线，
     * 调滑块时两边差异一眼可见。只对滤镜渲染路径有意义 —— 参数是原图（TextureView 路径）
     * 时面板上的对比键是灰的，这里的状态也就无从生效。
     */
    var filterCompare by remember { mutableStateOf(false) }

    /**
     * 自定义滤镜模板：本地状态 + 整表落盘。增删选只发生在这个面板里（没有第二个写入方），
     * 所以像 [filterParams] 一样"启动读一次、改动后自己写回"就够，不需要订阅 Flow。
     */
    var customFilterPresets by remember(prefs) {
        mutableStateOf(CustomFilterPresetsCodec.decode(prefs.labFilterCustomPresets))
    }
    /** 「存模板」的命名弹层 */
    var showFilterSaveDialog by remember { mutableStateOf(false) }

    /**
     * 这次播放走不走滤镜渲染路径。
     *
     * 三个条件缺一不可：设置页开了开关、参数不是原图、当前不在 VR 里。
     * 前两条保证"开了开关但没选风格"的用户零开销（仍走原来的 TextureView 路径）；
     * 第三条是因为 VR 视窗自己就是一套 GL 管线（反投影），两条路径不能同时画同一块画面
     * —— VR 优先，退出 VR 滤镜自然回来。
     */
    val filterActive = prefs.labFilterEnabled && !filterGlFailed &&
        !filterParams.isNeutral() && vrMode == null

    // 滤镜走 GLSurfaceView（SurfaceView 子类），画面对 View 变换不生效：进滤镜前把缩放归位，
    // 免得还原键对着看不见的缩放做动画、退出滤镜时画面又"突然放大"。
    LaunchedEffect(filterActive) { if (filterActive) videoZoom.resetNow() }

    /** 把滤镜参数与画面几何推给 GL 线程：只换 uniform，不重建任何东西 */
    fun pushFilterState() {
        val v = filterViewRef.get() ?: return
        v.updateParams(filterParams)
        v.updateGeometry(vsVideoSize.width, vsVideoSize.height, videoRotation)
        v.updateSplit(if (filterCompare) 0.5f else -1f)
    }

    /** 参数落盘。拖动时每帧都写太浪费，抬手/点预设时写一次就够 */
    fun persistFilterParams() {
        val raw = filterParams.toPrefString()
        if (raw == filterPersisted) return
        filterPersisted = raw
        scope.launch { container.playerPrefs.setLabFilterParams(raw) }
    }

    /** 模板列表落盘：列表很小（上限 20），增删存都整表覆写，不做增量 */
    fun persistCustomFilterPresets() {
        scope.launch {
            container.playerPrefs.setLabFilterCustomPresets(
                CustomFilterPresetsCodec.encode(customFilterPresets),
            )
        }
    }

    /**
     * 旋转角 / 帧尺寸变化时补推一次几何。
     *
     * 不能只靠 `AndroidView` 的 update 块：那里面读状态**不订阅**（它是普通回调不是
     * 组合作用域），漏推的表现就是"点了旋转、画面还是躺着的"。
     */
    LaunchedEffect(filterActive, videoRotation, vsVideoSize, filterCompare) {
        pushFilterState()
    }

    // 进 VR 时收起滤镜面板：VR 里滤镜不生效（画面由 VR 视窗自己画），
    // 面板留在屏幕上只会让人以为"点了没反应"
    LaunchedEffect(vrMode) {
        if (vrMode != null) {
            filterMenuOpen = false
            castMenuOpen = false
        }
    }

    // ---- 实验室：弹幕 ----
    /** 会话内开关（弹幕面板里切换）：总开关在设置页实验室，这里只管"这次看不看" */
    var danmuOn by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    /**
     * 拉到的弹幕**本体**（未过滤）。过滤是纯派生（见 [danmuComments]）——
     * 这样面板里改密度/屏蔽词不必重新拉，立刻就能看到效果。
     */
    var danmuRaw by remember { mutableStateOf<List<DanmuComment>?>(null) }
    val danmuViewRef = remember { java.util.concurrent.atomic.AtomicReference<DanmakuRenderView?>(null) }
    var danmuMenuOpen by remember { mutableStateOf(false) }
    var showDanmuMatch by remember { mutableStateOf(false) }
    var showDanmuBlockEdit by remember { mutableStateOf(false) }
    var showDanmuApiEdit by remember { mutableStateOf(false) }
    /** 弹幕源地址（弹幕面板里可改；改完连本条目的缓存一起作废重拉） */
    var danmuApi by remember(prefs) { mutableStateOf(prefs.labDanmuApi) }
    /** 匹配状态：弹幕面板的状态行显示"当前爬的是哪部/哪集、成没成功" */
    var danmuStatus by remember { mutableStateOf<DanmuStatus>(DanmuStatus.Loading) }

    /**
     * 弹幕可调参数（会话副本）：初值取设置页那份，面板里改立刻上屏、抬手/点选时落盘。
     * 每次改动都**换新实例**（copy 后改字段）：普通 data class 原地改字段不会让读取它的
     * Compose 重新组合，面板上的滑块/胶囊也就不会跟着动（同 FilterParams 那条注释）。
     */
    var danmuTuning by remember(prefs) {
        mutableStateOf(
            DanmuTuning(
                area = prefs.labDanmuArea,
                textSize = prefs.labDanmuTextSize,
                opacity = prefs.labDanmuOpacity,
                scroll = prefs.labDanmuScroll,
                density = prefs.labDanmuDensity,
                blocklist = prefs.labDanmuBlocklist,
                cacheDays = prefs.labDanmuCacheDays,
            ),
        )
    }
    /** 已经落盘的那份：避免重复写（DataStore 每次写都是一次磁盘事务） */
    var danmuPersisted by remember(prefs) { mutableStateOf(danmuTuning) }

    /** 落盘，只写变了的键。拖动中每帧写一次 DataStore 纯属浪费，抬手/点选时调一次 */
    fun persistDanmuTuning() {
        val cur = danmuTuning
        val prev = danmuPersisted
        if (cur == prev) return
        danmuPersisted = cur
        scope.launch {
            if (cur.area != prev.area) container.playerPrefs.setLabDanmuArea(cur.area)
            if (cur.textSize != prev.textSize) container.playerPrefs.setLabDanmuTextSize(cur.textSize)
            if (cur.opacity != prev.opacity) container.playerPrefs.setLabDanmuOpacity(cur.opacity)
            if (cur.scroll != prev.scroll) container.playerPrefs.setLabDanmuScroll(cur.scroll)
            if (cur.density != prev.density) container.playerPrefs.setLabDanmuDensity(cur.density)
            if (cur.blocklist != prev.blocklist) container.playerPrefs.setLabDanmuBlocklist(cur.blocklist)
            if (cur.cacheDays != prev.cacheDays) container.playerPrefs.setLabDanmuCacheDays(cur.cacheDays)
        }
    }

    /**
     * 弹幕过滤：先按屏蔽词丢，再按**密度**抽稀 —— 25% = 每 4 条留 1 条，
     * 按时间轴均匀分布，同样的缓存每次抽到同一条（确定性）。
     * 参数从面板那份（[danmuTuning]）取而不是 prefs：面板里改完要立刻见效。
     */
    fun filterDanmu(list: List<DanmuComment>, blocklist: String, density: Int): List<DanmuComment> {
        val words = DanmuClient.parseBlocklist(blocklist)
        val afterWords = if (words.isEmpty()) list
        else list.filter { c -> words.none { w -> c.text.contains(w, ignoreCase = true) } }
        if (density >= 100) return afterWords
        val keep = (density * 4 / 100).coerceIn(1, 3) // 25→1 / 50→2 / 75→3（每 4 条窗口里留几条）
        return afterWords.filterIndexed { i, _ -> i % 4 < keep }
    }

    /** 上屏用的弹幕（= 本体过滤后）：密度/屏蔽词一改立刻重算，不重新走网络 */
    val danmuComments = remember(danmuRaw, danmuTuning.blocklist, danmuTuning.density) {
        danmuRaw?.let { filterDanmu(it, danmuTuning.blocklist, danmuTuning.density) }
    }

    /** 已设的屏蔽词个数（面板入口上标一下，免得忘了自己屏蔽过什么） */
    val danmuBlockCount = remember(danmuTuning.blocklist) {
        DanmuClient.parseBlocklist(danmuTuning.blocklist).size
    }

    /**
     * 弹幕加载：切集 / 开关变化 / **换源** 时重取。DanmuClient 内部带 Room 缓存
     * （episodeId 永久、弹幕本体按时效、匹配失败负缓存 3 天），命中缓存是零网络即时返回。
     * 弹幕是附属品：拉取失败返回空列表，绝不影响播放。
     *
     * 缓存时效**不进 keys**：面板里拖那个滑块只该影响下一次拉取 ——
     * 进来的话每拖一档就重拉一次（还会被 DanmuClient 的频控反咬）。
     */
    LaunchedEffect(currentPickCode, prefs.labDanmuEnabled, localUri, danmuApi) {
        danmuRaw = null
        danmuStatus = DanmuStatus.Loading
        if (!prefs.labDanmuEnabled || localUri != null || currentPickCode.isBlank()) {
            danmuStatus = DanmuStatus.NotFound
            return@LaunchedEffect
        }
        val result = container.danmuClient.fetchFor(
            currentPickCode, currentName, container.mediaDatabase.mediaDao(), danmuApi,
            cacheDays = danmuTuning.cacheDays,
        )
        danmuRaw = result.comments
        danmuStatus = if (result.matched) {
            DanmuStatus.Matched(result.animeTitle, result.episodeTitle)
        } else {
            DanmuStatus.NotFound
        }
    }

    /** 弹幕渲染路径开着的全部条件：实验室开关 + 会话开关 + 真拉到了 + 云盘源 + 非 VR */
    val danmuActive = prefs.labDanmuEnabled && danmuOn && !danmuComments.isNullOrEmpty() &&
        localUri == null && vrMode == null

    /**
     * 弹幕面板状态行文案（条数是**过滤后**的：改了密度即时反映）。
     *
     * 源地址空着时单列一条：不特判的话这里显示的是「未匹配到弹幕」，
     * 让人以为是没搜到，其实是压根没配源（默认值就是空的）。
     */
    val danmuStatusText = if (danmuApi.isBlank()) {
        "当前：未配置弹幕源 —— 点「弹幕源」填一个兼容弹弹play 协议的地址"
    } else when (val s = danmuStatus) {
        is DanmuStatus.Matched ->
            "当前：${s.animeTitle} · ${s.episodeTitle}（${danmuComments?.size ?: 0} 条）"
        DanmuStatus.Loading -> "当前：正在匹配弹幕…"
        DanmuStatus.NotFound -> "当前：未匹配到弹幕，可手动搜索"
    }

    // 进 VR 时收起弹幕面板：VR 里弹幕根本不显示（播放器按钮也藏了），
    // 面板留在屏幕上只会让人以为"点了没反应"
    LaunchedEffect(vrMode) {
        if (vrMode != null) danmuMenuOpen = false
    }

    /**
     * 贴底的面板开着，两侧圆钮列（截图/锁屏、滤镜/VR/复位）就整体让位：
     * 面板贴底且很高，横屏下正好盖住那两列，留着就是被压在面板底下的"影子按钮"。
     * VR 菜单较矮不在此列（它一直在旁边挂着，也一直是能点的）。
     */
    val sideColumnsHidden = filterMenuOpen || danmuMenuOpen || castMenuOpen

    val player = remember(prefs) {
        // 独立带宽计：状态栏实时网速的数据源（Builder.setBandwidthMeter 注入后全程累计估算）
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context).build()
        // 本地/外部源里的 http(s) 链接（别的 App 分享进来的直链）走 OkHttp：
        // 只有它能按请求设代理（DefaultHttpDataSource 底层是 HttpURLConnection，
        // 代理只能在 JVM 全局设，会连 115 的接口一起走代理）。file:// / content:// 由
        // 下面的 DefaultDataSource 自己处理，根本不会用到这个工厂。
        val httpFactory: androidx.media3.datasource.DataSource.Factory = if (localUri != null) {
            OkHttpDataSource.Factory(container.playHttpClient)
                .setUserAgent(APP_USER_AGENT)
        } else {
            DefaultHttpDataSource.Factory()
                // ⚠️ 必须用 APP_USER_AGENT：115 的下载直链与「申请它时的 UA」绑定（见 Util.kt），
                // 原盘档位拿的是下载直链，这里 UA 不一致会被 CDN 判 403。转码流没这个校验。
                .setUserAgent(APP_USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
        }
        val upstream = DefaultDataSource.Factory(context, httpFactory)
            // 状态栏实时网速的采样点：挂在**上游**工厂 —— 缓存命中不会计入（缓存读数不是网速）
            .setTransferListener(hudNetSpeed)
        // 本机播放连缓存工厂都不建：不挂缓存之外，SimpleCache 也不实例化
        // （get() 会创建 video_cache 目录和 .uid 文件），本机会话零痕迹。
        val mediaFactory = if (prefs.cacheEnabled && localUri == null) {
            DefaultMediaSourceFactory(
                CacheDataSource.Factory()
                    .setCache(PlayerCache.get(context, prefs.cacheLimitBytes))
                    .setUpstreamDataSourceFactory(upstream)
                    // key 工厂见 PlayerCache.cacheKeyFactory()：115 的分片地址剥成内容标识
                    // （跨会话复用），播放列表/字幕/直链保持整条 URL 不变。
                    // ⚠️ 播放列表**不能**剥签名：旧列表被命中会吐出带过期签名的分片地址 → 403。
                    .setCacheKeyFactory(PlayerCache.cacheKeyFactory())
                    // 诊断（debug 级）：命中缓存时补一行，和 key 工厂那行「请求」配对看，
                    // "这次请求是读了缓存还是走了网络"一目了然。
                    .setEventListener(object : CacheDataSource.EventListener {
                        override fun onCachedBytesRead(cacheSizeBytes: Long, bytesRead: Long) {
                            com.open115.pad.util.AppLog.d(
                                "PlayerCacheIO",
                                "命中缓存 ${bytesRead}B（缓存共 ${cacheSizeBytes / 1024 / 1024}MB）",
                            )
                        }

                        override fun onCacheIgnored(reason: Int) {
                            com.open115.pad.util.AppLog.w("PlayerCacheIO", "缓存被忽略 reason=$reason")
                        }
                    })
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
                seekableExtractors(),
            )
        } else {
            DefaultMediaSourceFactory(upstream, seekableExtractors())
        }
        // 解码器：默认走系统默认顺序（硬解优先）；开了「软件解码」把设备自带的软解排到前面。
        // 两种模式都打开解码器回退：首选解码器报错时自动换下一个（硬解不兼容的片源，
        // 默认模式下也能落到软解，不至于直接播不了）。
        // 用 SdrOutputRenderersFactory 而不是 DefaultRenderersFactory：本播放器走 TextureView
        // 自合成画面，HDR 片源必须让解码器先转 SDR，否则会泛白成灰雾（见该文件注释）。
        val renderersFactory = SdrOutputRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .apply { if (prefs.softwareDecode) setMediaCodecSelector(SOFTWARE_FIRST_DECODER) }
        // 主播放器：前向缓冲 90 秒的**时间**上限不变，但字节上限交给 [AdaptiveLoadControl]
        // 按"堆大小 + 片源码率"算（见 PlayerMemory）。写死 192MB 时 4K 原盘会吃满整个堆，
        // ART 抛预分配的 OutOfMemoryError → 进程直接没，表现为"4K 高码率有概率闪退"。
        // 后退缓冲仍是 30 秒的配置值，高码率下由 LoadControl 自动折成几秒，
        // 免得它把预算占满、前向缓冲拿不到字节。
        val loadControl = AdaptiveLoadControl(
            maxBufferMs = BUFFER_MAX_MS.toInt(),
            playbackMs = BUFFER_FOR_PLAYBACK_MS,
            rebufferMs = BUFFER_FOR_REBUFFER_MS,
            backBufferMs = BACK_BUFFER_MS.toInt(),
        )
        ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(mediaFactory)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .build()
    }

    /**
     * 用户主动 seek 的统一入口：先判断目标是否已在本机，再交给播放器。
     * 顺序不能反——seek 之后 player.bufferedPosition 会先被重置到目标附近。
     */
    fun seekToWithCacheHint(target: Long) {
        val local = isSeekCoveredByLocalData(
            targetMs = target,
            durationMs = player.duration.coerceAtLeast(0L),
            bufferedMs = player.bufferedPosition.coerceAtLeast(0L),
            cachedRanges = prefetchState.rangesMs,
        )
        cachedSeekAt = if (local) SystemClock.elapsedRealtime() else 0L
        player.seekTo(target)
    }

    // 进播放器先看一眼堆：图片内存缓存在海报墙那边可能已经吃满（App115 配的是堆的 40%），
    // 播放器这边还要装样本缓冲，余量不足就先让它让位 —— 不清的话，4K 一开播就是
    // "缓存 200MB + 缓冲 100MB + UI" 贴着上限跑，闪退只是时间问题。
    LaunchedEffect(Unit) {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        val max = rt.maxMemory()
        if (max > 0 && used * 100 / max >= 55) {
            PlayerMemory.trimImageCache(context, "进入播放器时堆已用 ${used * 100 / max}%")
        }
    }

    /**
     * 切清晰度期间的预载播放器（非空 = 有切档预载在进行）。
     * 与主播放器同参数（带宽计 / 缓存 / 解码器），它后台把目标档位加载到 READY，
     * 期间主播放器继续播——旧流不黑屏。加载好了就地换流（见 switchQuality）。
     * key 用 prefs：切软/硬解会重建主播放器，预载的参数与主播放器必须同步换。
     */
    val preloadPlayer = remember(prefs) {
        // 与主播放器同一套构建参数（直接复制这段而不是抽函数，抽出去会把
        // prefs 捕获时机搞乱——两处 remember(prefs) 各自独立重建即可）。
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context).build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(APP_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
        val upstream = DefaultDataSource.Factory(context, httpFactory)
            // 切档预载的流量也算进实时网速（与主播放器共用同一个采样计）
            .setTransferListener(hudNetSpeed)
        // 与主播放器同条件：本机播放不建缓存（预载只在云端切档时用到，本地会话本就走不到，
        // 但 get() 建目录的副作用要保持一致）。
        val mediaFactory = if (prefs.cacheEnabled && localUri == null) {
            DefaultMediaSourceFactory(
                CacheDataSource.Factory()
                    .setCache(PlayerCache.get(context, prefs.cacheLimitBytes))
                    .setUpstreamDataSourceFactory(upstream)
                    // key 工厂必须和主播放器一致：预载写进缓存的条目也要是内容标识，
                    // 否则同一分片会被两份不同的 key 各存一遍（浪费空间，且签名那份永远不会再命中）
                    .setCacheKeyFactory(PlayerCache.cacheKeyFactory())
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
                seekableExtractors(),
            )
        } else {
            DefaultMediaSourceFactory(upstream, seekableExtractors())
        }
        val renderersFactory = SdrOutputRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .apply { if (prefs.softwareDecode) setMediaCodecSelector(SOFTWARE_FIRST_DECODER) }
        // 预载只备"够起播"的量就停手，不做 50 秒预缓冲（原因见 PRELOAD_BUFFER_MS）。
        // 时间参数只作用于预载器，主播放器的 90 秒上限不受影响。
        // 字节预算同样走 AdaptiveLoadControl：默认的 13MB 在 4K 原盘上只够 1 秒多，
        // 预载器会一直凑不到"可换流"的时长（旧实现切 4K 容易卡在"正在切换"）。
        val loadControl = AdaptiveLoadControl(
            minBufferMs = PRELOAD_BUFFER_MS.toInt(),
            maxBufferMs = PRELOAD_BUFFER_MS.toInt(),
            playbackMs = PRELOAD_START_MS,
            rebufferMs = PRELOAD_REBUFFER_MS,
            backBufferMs = 0,
        )
        ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setMediaSourceFactory(mediaFactory)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .build()
    }

    /**
     * 预载播放器的最近一次错误。
     * 没有它，等待循环只能看 playbackState——而"出错"和"正常停止"都是 IDLE，
     * 于是失败一律被报成"切换超时"，真正的原因（403／解码不支持／连接被掐）全丢了。
     */
    var preloadError by remember { mutableStateOf<PlaybackException?>(null) }
    DisposableEffect(preloadPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(err: PlaybackException) {
                preloadError = err
            }
        }
        preloadPlayer.addListener(listener)
        onDispose {
            preloadPlayer.removeListener(listener)
            preloadPlayer.release()
        }
    }

    // 手势指示器 / 操作回执
    var indicator by remember { mutableStateOf<ScreenHint?>(null) }
    var indicatorAt by remember { mutableStateOf(0L) }
    val setIndicator: (String) -> Unit = { text ->
        indicator = ScreenHint(text, compact = false)
        indicatorAt = System.currentTimeMillis()
    }
    /** 小字提示（无进度条）：切清晰度这类等待用，见 [ScreenHint] */
    val setHint: (String) -> Unit = { text ->
        indicator = ScreenHint(text, compact = true)
        indicatorAt = System.currentTimeMillis()
    }
    LaunchedEffect(indicator, indicatorAt) {
        if (indicator != null) {
            delay(900)
            indicator = null
        }
    }

    // 亮度手势每帧都回调，停下来 400ms 再落库（DataStore 每次 edit 都是一次事务）。
    // 只记录手势值；开关关着也照记，以后重新打开就能用上最后一次调好的亮度。
    var brightnessToSave by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(brightnessToSave) {
        val v = brightnessToSave ?: return@LaunchedEffect
        delay(400)
        runCatching { container.playerPrefs.setLastBrightness(v) }
    }

    // 续播提示：只在「打开播放器后的第一次起播」弹一次（切集/切清晰度/切软解都不弹）。
    // 起播位置 > 0 时浮出「从头开始」，几秒后自动淡出；不点就保持从上次进度继续。
    var resumePromptMs by remember { mutableStateOf<Long?>(null) }
    var resumePromptArmed by remember { mutableStateOf(true) }
    LaunchedEffect(resumePromptMs) {
        val shown = resumePromptMs ?: return@LaunchedEffect
        delay(RESUME_PROMPT_MS)
        // 期间若被新的一次起播替换（理论上一开只有一次），别把新的提前清掉
        if (resumePromptMs == shown) resumePromptMs = null
    }

    /**
     * 续播位置贴着片尾时直接从头播。
     *
     * 115 的观看历史经常把进度记成"刚好播完"（例如 96.9s 的片子记为 97s），带这种位置
     * 起播/切档会 READY 之后立刻 ENDED → 黑屏，用户感知就是"走原盘会报错"，
     * 其实换任何清晰度都一样。距片尾不足 1 秒就归零。
     *
     * @param durationMs 总时长；未知（0 或负数）时原样返回，避免误伤。
     */
    fun resumePos(pos: Long, durationMs: Long = player.duration): Long =
        if (durationMs > 0 && pos >= durationMs - RESUME_END_MARGIN_MS) 0L else pos.coerceAtLeast(0L)

    /**
     * 取原始文件的下载直链（原盘档位的播放源）。
     * 失败返回 null，调用方负责提示/回退——不抛异常是因为它只影响一个可选档位，
     * 不该把整条起播链路打断。
     */
    suspend fun fetchOriginalUrl(pickCode: String): String? = runCatching {
        parseFileDownloadUrl(container.openApi.downUrl(pickCode))
    }.getOrNull()

    /**
     * @param mime 传 null 表示不声明类型，由 ExoPlayer 嗅探容器。
     *             原盘直链不能套 m3u8——那会让 ExoPlayer 按 HLS 去解析 mp4/mkv，直接失败。
     */
    /**
     * @param cacheKey 直链文件的自定义缓存 key（[PlayerCache.fileKey]）：地址每次进片都换签名，
     *   不给一个稳定 key 的话缓存永远认不回来。转码档（HLS）不用它 —— 分片走 URL 内容标识。
     */
    fun buildMediaItem(url: String, mime: String?, cacheKey: String? = null): MediaItem {
        val cfgs = if (useSubs && subsEnabled) (subtitles + onlineSubs).map { s ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(s.url))
                .setMimeType(s.mime)
                .setLanguage(s.language)
                .setLabel(s.title)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        } else emptyList()
        return MediaItem.Builder()
            .setUri(url)
            .apply { if (mime != null) setMimeType(mime) }
            .apply { if (cacheKey != null) setCustomCacheKey(cacheKey) }
            .setSubtitleConfigurations(cfgs)
            .build()
    }

    /**
     * 某个清晰度档的播放地址（含音轨参数；原盘档位不走这里，它的地址是 downUrl 直链）。
     * 取址与预下载共用同一个函数：预下载必须拉**播放器实际会用的那份** playlist，
     * 否则分片对不上、白下。
     */
    fun tierUrlOf(d: VideoPlayData, def: Int): String? {
        val entry = d.videoUrls.firstOrNull { it.definition == def } ?: return null
        var trackUrl = entry.url
        if (currentAudio >= 0) {
            trackUrl += (if (trackUrl.contains('?')) "&" else "?") + "audio_track=$currentAudio"
        }
        return trackUrl
    }

    suspend fun buildItem(def: Int): Pair<Int, MediaItem>? {
        // 原盘：绕开 115 的转码/切片，直接播原始文件。
        // **不依赖 [data]**：videoPlay 失败（云端转码未就绪）时 data 为 null，
        // 原盘既要在那时起播、也要能在播放中 403 换直链，所以文件名退回 currentName。
        if (def == DEF_ORIGINAL_FILE) {
            val raw = fetchOriginalUrl(currentPickCode) ?: return null
            val name = data?.fileName ?: currentName
            return DEF_ORIGINAL_FILE to
                buildMediaItem(raw, mimeOfFileName(name), PlayerCache.fileKey(currentPickCode))
        }
        val d = data ?: return null
        val trackUrl = tierUrlOf(d, def) ?: return null
        // 原画档有时直接给原始文件地址（不是 m3u8）：同样挂稳定的内容 key，缓存才认得出它
        val cacheKey = if (isDirectFileUrl(trackUrl)) PlayerCache.fileKey(currentPickCode) else null
        // 115 的转码地址没有 .m3u8 后缀，必须显式声明 HLS 类型，
        // 否则 ExoPlayer 会按普通容器解析导致 PARSING_CONTAINER_UNSUPPORTED
        val mime = if (cacheKey != null) mimeOfFileName(d.fileName) else MimeTypes.APPLICATION_M3U8
        return def to buildMediaItem(trackUrl, mime, cacheKey)
    }

    /**
     * 拉 115 官方字幕列表。失败返回空列表——字幕拿不到不该影响播放（起播与「还原官方字幕」共用）。
     *
     * ⚠️ 这个接口是**按目录**给的，不是按文件，解析时必须做两件事，否则会把播放带崩：
     *
     * ① 丢掉占位条目。这个视频自己没有配套字幕时，115 不返回空 list，而是给一条
     *    "空壳"（实测：`sid="___"`、`type`/`title`/`sha1` 全空、url 形如 `.../?type=`）。
     *    它指向一个不存在的转码地址 —— 挂给播放器就是 404 或解析失败，**整条媒体准备
     *    跟着失败**，表面上变成"播放地址坏了"：连换四次地址、黑屏十几秒（在原盘档还一直
     *    弹「原盘地址已刷新」），最后才轮到"关掉字幕重试"。
     * ② 只挑本视频自己那条。同一季目录里的字幕会**整季**都列出来（实测某剧 S01E01 拿回
     *    9 集的 ass），全挂上去等于每集都带着整季的字幕轨道。
     *
     * mime 按 type 给准：ASS/SSA 要 `text/x-ssa`（media3 有 SsaParser），当 WebVTT 喂进去
     * 会 SubtitleParser failed（实测就是这么炸的）；认不出的类型（sub/smi…）播放器解不了，
     * 直接不挂——挂上去只会把播放带崩。
     */
    suspend fun fetchOfficialSubs(): List<SubtitleCfg> = runCatching {
        val sub = container.openApi.videoSubtitles(currentPickCode)
        val list = sub.envData()?.get("list") as? JsonArray ?: return@runCatching emptyList()
        val entries = list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
            val url = s("url") ?: return@mapNotNull null
            val type = s("type")?.lowercase().orEmpty()
            // 占位条目的判据：type 与 sha1 都空（真字幕一定有类型和内容 sha1）
            if (type.isBlank() || s("sha1").isNullOrBlank()) return@mapNotNull null
            val mime = when (type) {
                "srt", "vtt", "ass", "ssa" -> mimeForSubtitleExt(type)
                else -> return@mapNotNull null
            }
            SubtitleCfg(url = url, mime = mime, language = s("language"), title = s("title"))
        }
        // 与本视频同名的（`<片名>.chi.zh-cn.ass` / `<片名>.srt` 这类）优先；
        // 一条都对不上时退回列表第一条——接口是按相关度给的，第一条就是它认的那个。
        // 片名拿不到（外部调用没传 name）时不比名字，同样只取第一条，别把整季都挂上。
        val base = currentName.substringBeforeLast('.').takeIf(String::isNotBlank)
        val matched = base
            ?.let { b -> entries.filter { it.title?.startsWith(b, ignoreCase = true) == true } }
            .orEmpty()
        matched.ifEmpty { entries.take(1) }
    }.getOrDefault(emptyList())

    // 本机文件专用的媒体源工厂：与主播放器同一套上游参数但不挂缓存——文件本来就在
    // 本地，往 video_cache 拷一份纯属浪费 IO（回退进度直接读原文件不比读缓存慢）。
    // 上游参数与 prefs 无关，独立 remember 即可，不随软/硬解重建。
    val noCacheMediaFactory = remember {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(APP_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
        DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context, httpFactory),
            seekableExtractors(),
        )
    }

    /**
     * 用当前档位与字幕设置重建媒体并回到原位置（字幕显隐、换外挂字幕、时间轴微调、
     * 坏字幕降级重试共用）。
     *
     * 本机文件必须走 [noCacheMediaFactory]：那条路的数据源是分开建的，混用会让本地文件
     * 平白多一份缓存拷贝。云盘源且 data 还没到（起播中）时返回 false，调用方自己决定提示。
     * 必须排在 DisposableEffect(player) 之前——下面的播放错误回调要用到它，而局部函数不能前向引用。
     */
    suspend fun rebuildCurrentMedia(): Boolean {
        // 保留原播放态：暂停中加载/微调字幕不该被强制续播（原来的 playWhenReady=true 会这样）
        val wasPlaying = player.playWhenReady
        val pos = resumePos(player.currentPosition)
        val uri = localUri
        if (uri != null) {
            player.setMediaSource(
                noCacheMediaFactory.createMediaSource(buildMediaItem(uri, mimeOfFileName(currentName))),
                pos,
            )
        } else {
            val built = buildItem(currentDef) ?: return false
            player.setMediaItem(built.second, pos)
        }
        player.prepare()
        player.playWhenReady = wasPlaying
        return true
    }

    // ⚠️ key 必须是 player 而不是 Unit：切换软/硬解会换掉整个播放器实例（解码器是
    //    构造期注入 RenderersFactory 的，换不掉只能重建），key 用 Unit 的话新实例
    //    拿不到任何监听、旧实例也永远不会 release。
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                // 播放结束信号：续播决策在 loadEpisodeAt 之后的 LaunchedEffect(endedTick) 里
                // （局部函数必须先声明后使用，listener 这里拿不到 switchEpisode）
                if (state == Player.STATE_ENDED) endedTick++
                // 缓冲态驱动"缓冲中"动效（起播时的 BUFFERING 由 loading 全屏接管）
                if (state == Player.STATE_BUFFERING) {
                    rebuffering = true
                } else {
                    rebuffering = false
                    // 恢复播放/空闲后上一轮 seek 的缓存提示作废，后续网络卡顿仍按 400ms 提示
                    cachedSeekAt = 0L
                }
                // ★ 原盘档"拖不动进度条"的真因兜底（2026-11-20）：某些"原盘"文件其实
                //   是**没有 seek 索引的分片 MP4**（实测 test 目录 1080p测试视频.mp4：
                //   moov 后全是 moof+mdat，无 sidx/mfra；TS/MKV 无索引时同理）——
                //   ExoPlayer 的 SeekMap 只认"从 0 开始"，恒定码率 seek 救不了 fMP4。
                //   检测到不可 seek 就自动换到可 seek 的 HLS 档（原画优先、其次最高转码档）。
                //   防循环：原画有时指向原始文件字节（同样不可 seek），只降一次。
                if (state == Player.STATE_READY &&
                    currentDef == DEF_ORIGINAL_FILE &&
                    localUri == null &&
                    !unseekableFellBack &&
                    player.currentTimeline.windowCount > 0
                ) {
                    val w = Timeline.Window()
                    player.currentTimeline.getWindow(player.currentMediaItemIndex, w)
                    if (!w.isSeekable) {
                        unseekableFellBack = true
                        val defs = data?.videoUrls.orEmpty()
                        // 目标档：原画（100）**且是 HLS** 才优先；原画那条若指向原始文件字节
                        // （isDirectFileUrl），切过去还是不可 seek，跳过它取最高转码档
                        val target = run {
                            val orig = defs.firstOrNull { it.definition == 100 }
                            if (orig != null && !isDirectFileUrl(orig.url)) 100
                            else defs.filter { it.definition in 1..5 }.maxOfOrNull { it.definition }
                        }
                        if (target == null) {
                            toast("该文件没有拖动索引（分片 MP4/无索引容器），原盘档进度条拖不动")
                        } else {
                            com.open115.pad.util.AppLog.w(
                                "PlayerSeek",
                                "原盘档不可 seek（无索引容器），自动切到 ${defLabel(target)} pc=$currentPickCode",
                            )
                            scope.launch {
                                toast("原盘文件没有拖动索引，已切到${defLabel(target)}（进度条可拖动）")
                                val pos = resumePos(player.currentPosition)
                                val built = buildItem(target)
                                if (built != null) {
                                    currentDef = target
                                    player.setMediaItem(built.second, pos)
                                    player.prepare()
                                    player.playWhenReady = true
                                } else {
                                    toast("${defLabel(target)}取址失败，仍按原盘播放（进度条拖不动）")
                                }
                            }
                        }
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                vsVideoSize = videoSize
                // 4K / 1440p 起播：先把图片内存缓存整个让出来。
                // 播放页不展示海报，那份缓存（App115 里配成堆的 40%，8GB 机器上约 200MB）
                // 在播放期间纯属占坑；4K 解码缓冲再压上来，堆就贴着上限跑了 ——
                // 这正是"播 4K 高码率有概率闪退"的临界条件。清空是幂等的，缓存本来就空也就不动。
                if (videoSize.width >= 2560 || videoSize.height >= 1440) {
                    PlayerMemory.trimImageCache(
                        context,
                        "起播 ${videoSize.width}x${videoSize.height}",
                    )
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // 换片 / 换档：下一帧首帧归位一次（seek 不走这里，见 vrCenterPending 的注释）
                vrCenterPending.set(true)
            }

            override fun onRenderedFirstFrame() {
                // 飞行幕移交的海报到此交棒：视频首帧已经在屏上，海报幕淡出（置 false 后不再回来，
                // seek 会重发本回调，切集/切档同理，都不会把海报又盖回去）；
                // 位图引用等淡出结束（上面的 LaunchedEffect）再清，见那里的说明
                if (heroCurtain) heroCurtain = false
                // 播放 VR 视频时，"进片"（首帧真正渲染出来的时刻）默认处于复位视角
                // （正前方 + 默认视场角，陀螺仪基准一并重置），免得用户每次都要先按一次复位键。
                //
                // ★ 只归位**装载后的第一次**首帧（vrCenterPending）：**seek 也会重发这个回调**
                //   （解码器 flush 后渲染器重新出第一帧）—— 无条件归位的话，拖进度条 / 双击快进
                //   就会把用户调好的视角掰回正前方（用户实测报的 bug：赶进度视角就丢）。
                //   置位点只有 onMediaItemTransition 与进片 effect，seek 一处都不碰。
                //
                // 挂在首帧而不是 (itemKey, vrMode) 变化上：VR 模式要等解码出分辨率才
                // 判定/重建 GL 视图，那里归位推参数可能早于 GL 视图与视频流就绪，
                // 首帧时序覆盖所有装载路径（首次进入 / 切集 / 手动开 VR / 切清晰度）。
                // 只在 VR 模式生效，普通模式不受影响。
                com.open115.pad.util.AppLog.d(
                    "PlayerVr",
                    "首帧 vrMode=${vrMode?.name} 等待归位=${vrCenterPending.get()}",
                )
                if (vrMode != null && vrCenterPending.getAndSet(false)) {
                    vrState.resetView()
                    vrGyro.recenter()
                    pushVrParams()
                }
                // 内存快照（节流 10 秒）：4K 高码率下这行是判断"堆满 / native 吃穿"的证据。
                // adb logcat -s PlayerMem
                val now = System.currentTimeMillis()
                if (now - lastMemLogAt > 10_000) {
                    lastMemLogAt = now
                    PlayerMemory.log(
                        "首帧 def=$currentDef",
                        PlayerMemory.formatDesc(player.videoFormat),
                    )
                }
            }

            override fun onPlayerError(err: PlaybackException) {
                val httpFail = err.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                // 原盘直链的"文件级不可播"错误（403/404/返回的不是媒体）同样值得先换一份新直链：
                // 115 每次 downUrl 给的地址可能落到不同 CDN，换一次往往就好了。换完还不行才降档。
                val linkFail = httpFail ||
                    (currentDef == DEF_ORIGINAL_FILE && isDeadOriginalLink(err))
                val subUrls = (subtitles + onlineSubs).map { it.url }
                val badUrl = failingUrlOf(err)
                val subFail = isSubtitleFailure(badUrl, isSubtitleParserFailure(err), subUrls)
                // 排障线索：这一档到底为什么挂的（归因/错误码/重试预算）。
                // adb logcat -s PlayerError
                com.open115.pad.util.AppLog.w(
                    "PlayerError",
                    "code=${err.errorCodeName} def=$currentDef 归因=${if (subFail) "字幕" else "视频/链路"}" +
                        " attempts=$refreshAttempts useSubs=$useSubs" +
                        " official=${subtitles.size} online=${onlineSubs.size}" +
                        " url=${failingUrlOf(err)} cause=${err.cause?.message?.take(120)}",
                )
                // 出错时的内存快照：如果 OOM 发生在解码/缓冲路径，这里能看到当时离上限还有多远
                PlayerMemory.log(
                    "出错 code=${err.errorCodeName}",
                    PlayerMemory.formatDesc(player.videoFormat),
                )
                val now = System.currentTimeMillis()
                // 距上次自愈足够久 → 视为新一轮故障，补满重试预算
                if (now - lastAddressRefreshAt > REFRESH_NEW_ROUND_GAP_MS) refreshAttempts = 0
                if (subFail) {
                    // 坏的是本机缓存/在线字幕：把缓存条目一起摘掉，避免下次播放自动恢复后又失败；
                    // 同时标记"已显式选择"，本轮重建不要再次自动挂回它。
                    if (subOrigin == SubOrigin.ONLINE && onlineSubs.isNotEmpty()) {
                        subChoiceExplicit = true
                        val failedPick = currentPickCode
                        if (failedPick.isNotBlank()) {
                            container.transferScope.launch(Dispatchers.IO) {
                                container.subtitleCache.remove(failedPick)
                            }
                        }
                    }
                    // 字幕把媒体准备带崩了：换地址/降档都救不了（挂上去的还是同一条坏字幕）。
                    // 从这里摘掉坏的那一路重试，别去动视频地址——以前这条排在四轮换地址之后，
                    // 用户要黑屏十几秒、原盘档还一直弹「原盘地址已刷新」才等到它。
                    if (badUrl != null) {
                        // 404：能精确定位是哪一条字幕，只摘它
                        subtitles = subtitles.filterNot { it.url == badUrl }
                        onlineSubs = onlineSubs.filterNot { it.url == badUrl }
                        toast("这条路字幕地址失效，已跳过")
                    } else {
                        // 解析失败：分不出是哪一条（同格式的都会炸），整路关掉。
                        // 两路都清空：只清官方那路的话，用户再打开字幕开关又把坏的外挂挂回去
                        useSubs = false
                        subtitles = emptyList()
                        onlineSubs = emptyList()
                        toast("字幕播放器解不了，已关掉字幕")
                    }
                    scope.launch {
                        if (!rebuildCurrentMedia()) error = "播放失败（${err.errorCodeName}）"
                    }
                    return
                }
                if (linkFail && refreshAttempts < REFRESH_MAX_ATTEMPTS) {
                    // 播放地址/分片签名过期（HTTP 403）→ 换新地址续播。
                    // 带重试预算 + 递退间隔：上游抖动常在几秒内自愈，
                    // 旧逻辑"30 秒内只换一次"会把可恢复的抖动直接变成硬报错。
                    lastAddressRefreshAt = now
                    refreshAttempts += 1
                    val attempt = refreshAttempts
                    scope.launch {
                        try {
                            // 首次立刻重试；之后递退等待，避免打爆 115 频控
                            if (attempt > 1) delay(attempt * REFRESH_BACKOFF_STEP_MS)
                            // 原盘档位的地址不是 videoPlay 给的：直接重取直链（buildItem 内部会再 downUrl 一次），
                            // 拿到带新签名的地址续播。其余档位要刷 videoPlay 才能拿到新的分片地址。
                            if (currentDef != DEF_ORIGINAL_FILE) {
                                val fresh = parseVideoPlayResponse(container.openApi.videoPlay(currentPickCode))
                                data = fresh
                            } else {
                                setIndicator("原盘地址已刷新")
                            }
                            val pos = resumePos(player.currentPosition)
                            val built = buildItem(currentDef)
                            if (built == null) {
                                error = "播放失败（${err.errorCodeName}）：地址刷新后仍不可用"
                                return@launch
                            }
                            player.setMediaItem(built.second, pos)
                            player.prepare()
                            player.playWhenReady = true
                        } catch (e: Exception) {
                            // 取址本身就失败（网络断了等）→ 立刻报错。
                            // 不能静默等下一次 onPlayerError：此时没投递新媒体，播放器停在 IDLE 不会再回调，
                            // 界面会卡住且没有任何提示。
                            error = "播放失败（${err.errorCodeName}）：${e.message ?: "地址刷新失败"}"
                        }
                    }
                    return
                }
                // ---- 这一档播不了 → 自动降一档 ----
                // 两类失败换地址都没意义，退到下一档才是出路（比把用户丢在报错页强）：
                //  ① 解码能力类（解码器/超能力/音轨初始化）：任何档都可能踩到（原盘最多见，
                //     「原画」对高规格片源也常是原始文件本身）→ 任何档都降；
                //  ② 解封装不支持、或原盘直链把换地址预算用完仍 403/404 → 只从原盘降
                //     （转码档的解析失败更可能是外挂字幕带崩的，留给后面的无字幕重试先试）。
                // 目标档取"往下最近的一个转码档"（见 nextTierBelow），且严格更低，
                // 所以不会在档位间来回横跳。
                val codecFail = isCodecFailure(err)
                val containerFail = isContainerFailure(err)
                val fromOriginal = currentDef == DEF_ORIGINAL_FILE
                val linkDead = fromOriginal && linkFail
                if (codecFail || ((containerFail || linkDead) && fromOriginal)) {
                    val next = nextTierBelow(
                        current = currentDef,
                        available = data?.videoUrls?.map { it.definition }.orEmpty(),
                        deviceSafe = codecFail || containerFail,
                    )
                    if (next != null) {
                        val from = currentDef
                        val capability = codecFail || containerFail
                        scope.launch {
                            // 能力不够是"这台设备放不动这一档"→ 把原盘偏好改回去，否则连播的
                            // 每一集都会重复踩同一个坑；直链失效只是这一个文件的地址问题，
                            // 不动用户偏好（下一集该用原盘还用原盘）
                            if (capability && from == DEF_ORIGINAL_FILE) {
                                runCatching { container.playerPrefs.setPreferOriginal(false) }
                            }
                            val pos = resumePos(player.currentPosition)
                            val built = buildItem(next)
                            if (built == null) {
                                error = "播放失败（${err.errorCodeName}）：${defLabel(from)}与${defLabel(next)}均不可用"
                                return@launch
                            }
                            currentDef = next
                            player.setMediaItem(built.second, pos)
                            player.prepare()
                            player.playWhenReady = true
                            setIndicator(
                                if (capability) "设备放不动${defLabel(from)}，已切到${defLabel(next)}"
                                else "原盘地址不可用，已切到${defLabel(next)}",
                            )
                        }
                        return
                    }
                }
                // 预算用完（或非 403 错误）→ 走原有的字幕降级 → 终态报错链路
                // 外挂字幕（在线/本地）也算：挂上去的坏字幕同样会把媒体准备带崩
                if (useSubs && (subtitles.isNotEmpty() || onlineSubs.isNotEmpty())) {
                    useSubs = false
                    toast("字幕把播放带崩了，已关掉字幕重试")
                    scope.launch {
                        // 本机文件也走这条路：原先只认 buildItem，本地片挂坏字幕就只剩报错页
                        if (!rebuildCurrentMedia()) error = "播放失败（${err.errorCodeName}）"
                    }
                } else {
                    val cause = err.cause?.message?.let { " / $it" } ?: ""
                    error = "播放失败（${err.errorCodeName}）：${err.message ?: "未知错误"}$cause"
                }
            }
        }
        player.addListener(listener)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        })
        // 调试日志：adb logcat -s EventLogger 可看完整播放器事件
        player.addAnalyticsListener(EventLogger())
        // 视频输出面：普通路径由 VideoSurface 挂 TextureView（它随 player 一起重挂）；
        // VR / 滤镜路径要在这里补挂——GL 视图不会随播放器重建，它的 onSurfaceReady 也就不会
        // 再触发，不补这一下切完软/硬解画面会一直是黑的。
        if (vrMode != null) {
            vrViewRef.get()?.currentSurface?.let { player.setVideoSurface(it) }
        } else if (filterActive) {
            filterViewRef.get()?.currentSurface?.let { player.setVideoSurface(it) }
        }
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    fun setSubsEnabled(v: Boolean) {
        subsEnabled = v
        scope.launch { container.playerPrefs.setSubtitlesEnabled(v) }
        // 重建媒体应用字幕显隐（记住进度）；本机文件也走这条路（原先只认云盘源，本地片按开关没反应）
        scope.launch { rebuildCurrentMedia() }
    }

    fun pulseControlRow() {
        controlRowUntil = System.currentTimeMillis() + 4000
        controlRowVisible = true
    }

    // ---- 投屏：搜索 / 开始 ----
    /**
     * 搜同一 Wi-Fi 下的投屏目标：DLNA 渲染器（通用通道）与「115 openpad电视端」（免中转通道）
     * 并行搜、合并成一个列表，**电视端排前面**（装了电视端的用户多半就想投它）。
     *
     * 上次投过的那台**优先**：PadTv 直接单播问它、DLNA 直接拉它的设备描述（都是几十~几百毫秒），
     * 找到了就先摆到面板上（[onFound] 边扫边显示），不用等广播窗口收完（用户要的加速）。
     *
     * 扫描期间重入直接忽略（面板上有「重新搜索」）。结果回来时续命一次控制排 ——
     * 否则用户盯着转圈，4 秒到点整排连面板一起淡出。
     */
    fun scanCastDevices() {
        if (castScanning) return
        castScanning = true
        castError = null
        castDevices = emptyList()
        val last = CastHistory.last(context)
        fun addFound(d: CastDevice) {
            scope.launch {
                if (castDevices.none { it.udn == d.udn }) castDevices = castDevices + d
                pulseControlRow()
            }
        }
        scope.launch {
            val list = runCatching {
                coroutineScope {
                    val padTv = async {
                        runCatching {
                            discoverPadTvHosts(
                                preferredHost = CastHistory.hostOf(last),
                                onFound = { d -> addFound(d) },
                            )
                        }.getOrDefault(emptyList())
                    }
                    val dlna = async {
                        runCatching {
                            discoverCastDevices(
                                context = context,
                                http = container.castHttpClient,
                                preferred = last,
                                onFound = { d -> addFound(d) },
                            )
                        }.getOrDefault(emptyList())
                    }
                    padTv.await() + dlna.await()
                }
            }.getOrDefault(emptyList())
            // 扫描期间回调可能已经摆出几台：最终以完整列表为准（按 udn 去重）
            castDevices = list.distinctBy { it.udn }
            castScanning = false
            if (list.isEmpty()) castError = "没找到可投屏设备（电视与本机需在同一 Wi-Fi）"
            pulseControlRow()
        }
    }

    /**
     * 开始投屏。两条通道：
     * - DLNA：取原盘直链 → 起本机中转补 UA → 推给电视（平板要保活，现实约束是老电视没法装我们的 App）；
     * - 115 openpad电视端：原盘直链与 UA 一条指令交给电视、它自己拉流，平板发完就能退。
     *
     * 云端片只投**原始文件**（不走 115 转码）：画质最好、链路最短；
     * 代价是电视得自己解 MKV/HEVC，放不了时会黑屏/报错。转码档留作以后再说。
     *
     * **本机文件**（已下载的文件 / 外部应用分享的视频）也能投：走本机中转，由中转按
     * ContentResolver 读 uri 并按 Range 喂给电视（见 [CastRelayServer.serveLocal]）。
     * 这种源没有 pick_code、没有在线字幕、也没有连播队列，所以那几项一律置空。
     */
    fun startCasting(target: CastDevice) {
        if (castState is CastUiState.Casting || castState is CastUiState.Connecting) return
        if (vrMode != null) {
            toast("VR 模式下不支持投屏")
            return
        }
        val local = localUri
        // content:// / file:// 才是"平板上的文件"；外部应用用 http 打开的网络视频照旧当直链投
        val localFile = local?.takeIf {
            it.startsWith("content://", true) || it.startsWith("file://", true)
        }
        val directUrl = local?.takeIf {
            it.startsWith("http://", true) || it.startsWith("https://", true)
        }
        val pickCode = currentPickCode
        if (localFile == null && directUrl == null && pickCode.isBlank()) {
            toast("没有可投屏的视频")
            return
        }
        castMenuOpen = false
        val wasPlaying = player.isPlaying
        val fromMs = player.currentPosition
        // 先停本地：中转起好到电视出画之间有好几秒，不停会出现"平板和电视一起响"
        player.pause()
        setIndicator("正在连接 ${target.name}…")
        scope.launch {
            // 本地文件与外部直链都没有"要解析的直链"，也没有官方字幕；
            // 云端那条保持"直链与字幕并行取"：字幕慢一拍不该拖住出画，失败也不挡投屏
            val (sourceUrl, castSubs) = when {
                localFile != null -> localFile to emptyList<CastSubtitle>()
                directUrl != null -> directUrl to emptyList<CastSubtitle>()
                else -> coroutineScope {
                    val urlDeferred = async { fetchOriginalUrl(pickCode) }
                    val subsDeferred = async {
                        // 字幕开关跟随播放器当前设置：用户在平板上关了字幕，投到电视也不强行挂
                        if (!subsEnabled) emptyList()
                        else runCatching {
                            fetchOfficialSubs().map { CastSubtitle(it.url, it.mime, it.title) }
                        }.getOrDefault(emptyList())
                    }
                    urlDeferred.await() to subsDeferred.await()
                }
            }
            if (sourceUrl.isNullOrBlank()) {
                toast("取播放地址失败（115 频控或权限），稍后再试")
                if (wasPlaying) player.play()
                return@launch
            }
            val isLocal = localFile != null
            val err = CastSession.start(
                context = context.applicationContext,
                http = container.castHttpClient,
                device = target,
                sourceUrl = sourceUrl,
                fileName = currentName,
                title = data?.fileName ?: currentName,
                pickCode = pickCode,
                startMs = fromMs,
                // 凭据：电视自己取清晰度档 / 直链过期后自愈。只在局域网传，电视端不落盘。
                // 本地文件没有 115 这一层，别把 token 送到电视上。
                token = if (isLocal) null
                else runCatching { container.session.currentAccessToken() }.getOrNull(),
                // 连播队列：把当前切到后面的几集一起交给电视（直链由会话在后台逐条解析）。
                // 本地文件没有"后面的集"，也没有可解析的接口。
                upcoming = if (isLocal) emptyList() else playQueue.drop(currentIndex + 1),
                resolveUrl = if (isLocal) null else { pc -> fetchOriginalUrl(pc) },
                subtitles = castSubs,
                localUri = localFile,
            )
            if (err != null) {
                toast(err)
                castError = err
                if (wasPlaying) player.play()
            } else if (target.target == CastTarget.PadTv) {
                // 电视端直拉：平板这边的使命到此结束，提示用户可以走了
                setIndicator(
                    if (isLocal) "已投屏到 ${target.name} · 平板需保持前台（本机文件要中转）"
                    else "已投屏到 ${target.name} · 平板可以退出",
                )
            } else {
                setIndicator("已投屏到 ${target.name}")
            }
        }
    }

    // ---- 截图（按钮在锁屏键上方，与右侧 VR 键对称）----
    /** 渲染视图引用，由 VideoSurface 组合时透出（见 [FrameRefs] 注释） */
    val frameRefs = remember { FrameRefs() }
    /** 正在等写权限回调的截图请求（只有 API 28 及以下会走到） */
    var pendingShot by remember { mutableStateOf(false) }

    fun deliverShot(bitmap: android.graphics.Bitmap?) {
        if (bitmap == null) {
            toast("截图失败：画面未就绪")
            return
        }
        scope.launch {
            val where = withContext(Dispatchers.IO) { saveScreenshot(context, bitmap) }
            toast(if (where == null) "截图保存失败" else "已保存：$where")
        }
    }

    /**
     * 抓当前画面（含字幕），交给 [deliver]。三条渲染路径分别处理：普通模式是 TextureView
     * （可直接读位图，旋转自己补），VR 与滤镜模式是 GLSurfaceView（只能 PixelCopy，但拷出来
     * 就是所见即所得的画面：反投影/调色与旋转都已经在着色器里做完，字幕整层叠上去即可）。
     *
     * 「存相册」与「设为预览图」共用它 —— 两条路只差结果怎么处置。
     */
    fun captureFrame(deliver: (android.graphics.Bitmap?) -> Unit) {
        // 走 GL 的那两条路径都只能 PixelCopy；滤镜视图的 ref 只在滤镜分支存在时非空
        val gl = when {
            vrMode != null -> vrViewRef.get()
            filterActive -> filterViewRef.get()
            else -> null
        }
        if ((vrMode != null || filterActive) && gl == null) {
            toast("截图失败：画面未就绪")
            return
        }
        scope.launch {
            val bottomPercent = runCatching {
                container.playerPrefs.subtitleBottomPercent.first()
            }.getOrDefault(0)
            if (gl != null) {
                captureSurfaceFrame(gl) { bmp ->
                    deliver(bmp?.let { overlaySubtitle(it, frameRefs.subtitle, bottomPercent) })
                }
            } else {
                deliver(
                    frameRefs.texture?.let {
                        captureTextureFrame(it, videoRotation, frameRefs.subtitle, bottomPercent)
                    },
                )
            }
        }
    }

    /** 抓当前画面存相册（截图键单击） */
    fun takeScreenshot() {
        pulseControlRow()
        captureFrame { bmp -> deliverShot(bmp) }
    }

    /**
     * 抓当前画面存成这个视频的「预览图」、上传到视频所在目录（截图键**长按**）。
     *
     * 115 不给视频缩略图，文件页的视频条目只有类型图标 —— 这张图上传后，列表会把它
     * 当作该视频的缩略图显示、同时把图片本身从列表隐藏（见 ui/files/VideoPreview.kt）。
     * 同名旧图先删再传：115 上传同名会生成「（1）」副本，留着旧图就配不上对了。
     */
    fun takeScreenshotAsPreview() {
        val cid = sourceCid
        if (cid.isNullOrBlank()) {
            toast("这个入口拿不到视频目录，无法设置预览图")
            return
        }
        pulseControlRow()
        captureFrame { bmp ->
            if (bmp == null) {
                toast("截图失败：画面未就绪")
                return@captureFrame
            }
            val name = videoPreviewFileName(currentName)
            scope.launch {
                val bytes = withContext(Dispatchers.IO) { bitmapToJpegBytes(bmp) }
                if (bytes == null) {
                    toast("截图编码失败")
                    return@launch
                }
                // 本届画面同时写进本机预览图缓存：列表里的缩略图优先读本地那张，
                // 不写的话"刚设的预览图"要等云端那张解析回来才显示（甚至被本地旧帧压住）。
                val pc = currentPickCode
                withContext(Dispatchers.IO) {
                    if (pc.isNotBlank()) container.videoPreviews.put(pc, bytes)
                }
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val existing = parseFilesResponse(container.openApi.files(cid = cid, limit = 1000))
                            .items.firstOrNull { !it.isDir && it.fn == name }?.fid
                        if (existing != null) container.openApi.deleteFiles(existing, cid)
                        Uploader.uploadSmallLogged(
                            log = container.transferLog,
                            api = container.openApi,
                            fileName = name,
                            bytes = bytes,
                            targetCid = cid,
                            targetName = null,
                        )
                        true
                    }.getOrElse {
                        com.open115.pad.util.AppLog.w("PlayerShot", "预览图上传失败: ${it.message}")
                        false
                    }
                }
                toast(if (ok) "已设为预览图：$name" else "预览图上传失败")
            }
        }
    }

    // API 28 及以下第一次截图要先申请写权限。拒绝也照样截（落到应用自己的图片目录），
    // 所以回调里不做二次请求、也不提示失败。
    val legacyWritePerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        if (pendingShot) {
            pendingShot = false
            takeScreenshot()
        }
    }

    /**
     * 切换上一集 / 下一集。
     * @param delta -1 = 上一集，+1 = 下一集
     *
     * 边界与防抖：
     * - 越界直接忽略（按钮此时也已置灰，这里再兜一层，防住外部误调）
     * - 500ms 节流：连续狂点会让底层解码器反复销毁重建
     *
     * 切集动作：改 currentPickCode / currentIndex 触发整套重载；期间立即静音并清空进度显示，
     * 会话级状态（自愈重试预算、在线字幕、字幕偏移、音轨选择）回到初始，避免串集；
     * 最后重置控制栏的 4 秒淡出计时（点击即视为活跃交互）。
     */
    /** 切到队列指定下标并整套重置会话状态（上/下一集、列表点播、删除顺延共用）。 */
    fun loadEpisodeAt(index: Int) {
        currentIndex = index
        currentPickCode = playQueue[index].pc
        currentName = playQueue[index].fn

        // 文件页链路：切到的新视频补一条播放记录，文件页「最近浏览」才会跟着更新。
        // 入口那条由 FilesScreen 写（只有它拿得到当时所在目录），这里复用同两个值 ——
        // 文件页的播放列表恒为当前视图里的视频，cid/path 对整条队列都成立。
        // 媒体库链路 opLogCid 为 null 不写：那边记在观影历史里，两处都记是重复。
        if (opLogCid != null) {
            val entry = playQueue[index]
            container.transferScope.launch {
                runCatching {
                    container.opLog.log(
                        OpType.VIDEO_PLAY,
                        entry.fn,
                        if (playQueue.size > 1) "连播 ${playQueue.size} 项" else null,
                        opLogCid,
                        opLogPath,
                    )
                }
            }
        }

        // 需求：切集后进度归零、总时长等待元数据、缓冲中
        pendingStartMs = 0L
        // 切集要按新一集自己的规则重选档位，别把上一集"重建播放器"时留的档位带过来
        pendingKeepDef = null
        positionMs = 0L
        durationMs = 0L
        bufferedMs = 0L
        isDraggingSeek = false
        error = null
        loading = true

        // 会话级状态清零，避免把上一集的痕迹带过来
        refreshAttempts = 0
        lastAddressRefreshAt = 0L
        useSubs = true
        subtitles = emptyList()
        onlineSubs = emptyList()
        onlineSubOriginal = null
        onlineSubCfg = null
        subOrigin = SubOrigin.OFFICIAL
        subOffsetMs = 0L
        // 新一集重新允许按自己的缓存自动恢复上次搜过的字幕
        subChoiceExplicit = false
        subsMenuOpen = false
        // 各集音轨数量不同，沿用旧下标可能拼出无效的 audio_track，回到默认音轨
        currentAudio = -1

        // 立即停掉当前解码，避免取流期间还在放上一集的声音
        player.stop()
        pulseControlRow()
    }

    fun switchEpisode(delta: Int) {
        val next = currentIndex + delta
        if (next !in playQueue.indices) return
        val now = System.currentTimeMillis()
        if (now - lastEpisodeSwitchAt < EPISODE_SWITCH_THROTTLE_MS) return
        lastEpisodeSwitchAt = now
        loadEpisodeAt(next)
    }

    // 播放结束：按播放模式自动续播。
    // 顺序 → 下一集（末集停止）；单片循环 → seek 回 0 重播；随机 → 剩余未播条目随机。
    LaunchedEffect(endedTick) {
        if (endedTick == 0) return@LaunchedEffect
        if (!playedKeys.contains(currentPickCode)) playedKeys.add(currentPickCode)
        when (playMode) {
            PlayMode.REPEAT_ONE -> {
                player.seekTo(0)
                player.play()
            }
            PlayMode.SEQUENTIAL -> {
                if (currentIndex < playQueue.lastIndex) switchEpisode(1)
                else setIndicator("已是最后一集")
            }
            PlayMode.SHUFFLE -> {
                val candidates = playQueue.indices.filter { i ->
                    i != currentIndex && playedKeys.none { it == playQueue[i].pc }
                }
                if (candidates.isEmpty()) setIndicator("随机播放已播完全部")
                else loadEpisodeAt(candidates.random())
            }
        }
    }

    /**
     * 投屏从**界面之外**被停掉时（通知栏「停止投屏」），把本地播放接回电视停下的位置。
     *
     * 播放页自己点「停止投屏」那条路已经接过一次，这里等于第二遍 —— 位置取自同一个
     * [CastSession.lastPositionMs]，重复 seek 到同一处无副作用；少了这段的话，
     * 从通知栏停掉后平板会一直停在暂停态，看起来像"投屏没了、片也没了"。
     */
    var castPickForResume by remember { mutableStateOf("") }
    /** 这一次投的是本机文件时它的 uri（null = 云端片）：本地源没有 pick_code，只能靠它认 */
    var castLocalForResume by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(castState) {
        when (castState) {
            is CastUiState.Casting -> {
                castPickForResume = CastSession.sourcePickCode
                castLocalForResume = CastSession.sourceLocalUri
            }

            is CastUiState.Idle -> {
                val pick = castPickForResume
                val localSrc = castLocalForResume
                castPickForResume = ""
                castLocalForResume = null
                // 电视可能已经自动连播到下一集：那就不再是本地手上这一集，
                // 按旧集接进度会把本地拽到错的片上（换成新的那一集留给连播面板/再投屏）。
                // 本地文件没有"连播"这回事，只看 uri 还是不是当前这部。
                val sameSource = if (localSrc != null) {
                    localSrc == localUri
                } else {
                    val remotePick = CastSession.lastRemotePickCode.ifBlank { pick }
                    // 投的是别的片就别把本地拽过去：用户手上这部没被投过
                    pick.isNotEmpty() && remotePick == currentPickCode
                }
                if (sameSource) {
                    val target = CastSession.lastPositionMs
                    if (target > 0) {
                        val dur = player.duration
                        player.seekTo(
                            if (dur > 0) target.coerceAtMost((dur - 1000).coerceAtLeast(0)) else target,
                        )
                        player.play()
                    }
                }
            }

            else -> Unit
        }
    }

    // 首次进入与切集共用同一条加载链路：itemKey 一变就整套重载。
    // key 用 player 而不是 prefs：播放器实例一换（切换软/硬解）新实例上还没有媒体，
    // 必须重挂一遍，等价于原来的 prefs key。
    LaunchedEffect(itemKey, player, reloadToken) {
        // 每次重载重新判定：上一轮是不是"只能原盘"的兜底不该带到这一轮
        originalOnlyFallback = false
        unseekableFellBack = false
        // ---- 本地/外部源：整条绕开 115 接口 ----
        // 播放地址、字幕列表、观看记录全都要 pick_code，本地文件一个都拿不到，
        // 所以这里直接起播。下面那些由 data 驱动的 UI（清晰度、音轨）靠 data 保持
        // null 自然隐藏，不用另外加开关。
        if (localUri != null) {
            // 重建播放器（切换软/硬解）时带上原位置；否则读本机记录的续播点
            val forcedStart = pendingStartMs
            pendingStartMs = null
            pendingKeepDef = null
            val resumeMs = forcedStart
                ?: runCatching { container.playerPrefs.localResumeOf(localUri) }.getOrDefault(0L)
            val startAt = resumePos(resumeMs)
            // 本次打开只在首播提示；内部重建（切软/硬解）时 armed 早已用完。
            // 带着强制位置进来的（如历史页/预览条跳转）不是"续播"，不弹这个提示
            val promptOnce = resumePromptArmed && forcedStart == null
            resumePromptArmed = false
            runCatching {
                // mime 交给 mimeOfFileName：认得出的给准确值，认不出的给 null 让
                // ExoPlayer 嗅探容器（和「原盘」直链同一条路，mkv/m2ts 都能吃）。
                // 用 setMediaSource 而不是 setMediaItem：后者落到播放器自带的带缓存
                // 工厂上，前者走上面那个不挂缓存的工厂（mime/容器推断规则两者一致）。
                val source = noCacheMediaFactory.createMediaSource(
                    buildMediaItem(localUri, mimeOfFileName(currentName)),
                )
                player.setMediaSource(source, startAt)
                player.prepare()
                // 投屏还活着时（重新进入播放页）绝不起播本地：否则平板和电视同时出声
                player.playWhenReady = !CastSession.isActive()
                if (promptOnce && startAt > 0) resumePromptMs = startAt
            }.onFailure { e ->
                // 最常见的是 Uri 读权限失效（ACTION_VIEW 授的读权限不跨进程死亡，
                // 冷启动恢复后就打不开了）。要提示而不是崩。
                error = "无法读取该文件：${e.message}"
            }
            loading = false
            pulseControlRow()
            return@LaunchedEffect
        }
        // 同一个视频上次搜索加载过、但没上传云盘的字幕：本机缓存命中就直接挂回去，
        // 后面 `onlineSubs.isEmpty()` 不成立，也就不会再取官方字幕/重复搜索下载。
        // 放在 videoPlay 之前顺序读一个很小的索引文件；首次读盘在 IO，通常只有几毫秒。
        restoreCachedOnlineSubtitle(currentPickCode)
        try {
            // videoPlay 的失败要分两类看：网络/鉴权类照旧整页报错；「云端转码未就绪」则是
            // 115 对**没有转码档**的片直接回 state=false（message 形如「本视频正在云端转码中，
            // 请耐心等待」）。这类片一个转码档都拿不到，但**原始文件直链照样能播** ——
            // 投屏链路只调 downUrl、官方 App 也不走这两个转码接口，所以退到原盘，
            // 别把用户丢在报错页（实测入库一周的片仍这个状态，不是"等一会儿就好"）。
            val parsed = runCatching {
                parseVideoPlayResponse(container.openApi.videoPlay(currentPickCode))
            }.getOrElse { e ->
                if (!isTranscodePendingMessage(e.message)) throw e
                com.open115.pad.util.AppLog.w(
                    "PlayerLoad",
                    "videoPlay 云端转码未就绪，退原盘 pc=$currentPickCode msg=${e.message}",
                )
                null
            }
            if (parsed == null) {
                // 原盘兜底：转码档一个都没有，data 保持 null（清晰度/音轨菜单自然隐藏，
                // 与本地源同一种形态）。字幕是另一个接口、按目录给，与转码无关，照常挂。
                data = null
                originalOnlyFallback = true
                if (onlineSubs.isEmpty()) subtitles = fetchOfficialSubs()
                val forcedStart = pendingStartMs
                pendingStartMs = null
                pendingKeepDef = null
                val rawStart = forcedStart ?: runCatching {
                    parseVideoHistoryTime(container.openApi.videoHistoryGet(currentPickCode)) * 1000
                }.getOrNull() ?: 0L
                val startPos = if (forcedStart != null) forcedStart else resumePos(rawStart)
                val promptOnce = resumePromptArmed
                resumePromptArmed = false
                val built = buildItem(DEF_ORIGINAL_FILE)
                    ?: throw RuntimeException("视频还在云端转码，原始文件地址也取不到，请稍后再试")
                currentDef = DEF_ORIGINAL_FILE
                player.setMediaItem(built.second, startPos)
                player.prepare()
                player.playWhenReady = !CastSession.isActive()
                if (promptOnce && startPos > 0 && (forcedStart == null || recordHistory)) {
                    resumePromptMs = startPos
                }
                loading = false
                pulseControlRow()
                toast("云端转码未就绪，已按原盘播放")
                return@LaunchedEffect
            }
            data = parsed
            // 宽幅预览条：文件页播放照抓；媒体库播放只在**库里没有剧照/背景图**时才抓
            // （有的话详情页那排剧照就是"这部片长什么样"，再抓一条是重复）
            ensurePreviewThumb(container, currentPickCode, parsed.playLong, fromFilePage = !recordHistory)
            // 字幕列表（失败不影响播放）。已经手动挂了外挂字幕就别把官方列表重新挂回来——
            // 两份字幕会同时渲染；切软/硬解会重建播放器并重跑这段，所以这个分支是真会走到的
            if (onlineSubs.isEmpty()) subtitles = fetchOfficialSubs()
            // 起播位置：切集时由 pendingStartMs 强制为 0（需求：进度归零）；
            // 否则沿用观看记录续播。无观看记录时接口返回 data:[]，由解析器归一为 0
            val forcedStart = pendingStartMs
            val rawStart = forcedStart ?: runCatching {
                parseVideoHistoryTime(container.openApi.videoHistoryGet(currentPickCode)) * 1000
            }.getOrNull() ?: 0L
            pendingStartMs = null
            // 续播位置贴着片尾时从头播（时长用接口给的 playLong，单位秒）。
            // 切集时的 0 是业务强制值，不走这个逻辑。
            val startPos = if (forcedStart != null) forcedStart
            else resumePos(rawStart, parsed.playLong * 1000)
            // 本次打开只在首播提示；切集/切清晰度/切软解都会消费掉 armed
            val promptOnce = resumePromptArmed
            resumePromptArmed = false

            val d = parsed
            // 重建播放器（切换软/硬解）时保留用户当前看的档位：重算会退回默认最高档
            val keepDef = pendingKeepDef
            pendingKeepDef = null
            // 用户在画质菜单里主动选过「原盘」→ 后续每集都沿用直链。
            // 这里用 flow.first() 直读而不是 collectAsState：后者首帧是默认值 false，
            // 会让"记住的原盘偏好"在第一集失效。
            val targetDef = if (keepDef != null &&
                (keepDef == DEF_ORIGINAL_FILE || d.videoUrls.any { it.definition == keepDef })
            ) {
                keepDef
            } else if (container.playerPrefs.preferOriginal.first() &&
                fetchOriginalUrl(currentPickCode) != null
            ) {
                DEF_ORIGINAL_FILE
            } else {
                d.userDef
                    ?.takeIf { def -> d.videoUrls.any { it.definition == def } }
                    ?: d.videoUrls.filter { it.definition != 100 }.maxOfOrNull { it.definition }
                    ?: d.videoUrls.maxOfOrNull { it.definition }
                    ?: 4
            }
            var built = buildItem(targetDef)
            // 原盘直链这一刻取不到（downUrl 频控/签名异常/无下载权限）→ 直接退到下一档。
            // 注意 targetDef 里的预检已经成功过一次，这里是第二次 downUrl —— 连着两次调用
            // 恰好是最容易被频控打中的姿势，所以这条不是理论上的分支。
            // 旧行为是弹"没有可用的播放地址（部分清晰度需要会员）"——把接口问题说成会员问题，
            // 而且明明转码档能播。
            if (built == null && targetDef == DEF_ORIGINAL_FILE) {
                val next = nextTierBelow(
                    current = DEF_ORIGINAL_FILE,
                    available = d.videoUrls.map { it.definition },
                    deviceSafe = false,
                )
                if (next != null) {
                    built = buildItem(next)
                    // 用 Toast 而不是画面中央的指示器：此刻还在 loading 全屏遮罩里，
                    // 指示器要等遮罩撤掉才可能显示，900ms 自动淡出早就过了
                    if (built != null) toast("原盘地址不可用，已切到${defLabel(next)}")
                }
            }
            if (built == null) {
                error = "没有可用的播放地址（部分清晰度需要会员）"
                loading = false
                return@LaunchedEffect
            }
            val (def, item) = built
            currentDef = def
            player.setMediaItem(item, startPos)
            player.prepare()
            // 同上一处：投屏中重新进入播放页只Prepare不起播，避免"平板电视双声道"
            player.playWhenReady = !CastSession.isActive()
            // 提示只对"按观看记录自动续播"弹：历史页带着位置跳进来不算（用户自己选的），
            // 预览条双击跳转更不算 —— 那时说"已从上次位置继续"就是骗人
            if (promptOnce && startPos > 0 && (forcedStart == null || recordHistory)) {
                resumePromptMs = startPos
            }
            loading = false
            pulseControlRow()
        } catch (e: Exception) {
            error = "网络错误：${e.message}"
            loading = false
        }
    }

    /**
     * 进度轮询（250ms）。拖拽交互式进度条期间整体跳过更新：
     * 此刻进度条显示的是手指位置，若继续写入播放器真实进度，会出现"拖到一半又被拽回去"的抖动。
     * 抬手时由 onSeekFinished 直接把目标位置写入 positionMs，下一轮轮询再与真实进度对齐。
     */
    LaunchedEffect(player) {
        while (true) {
            if (!isDraggingSeek) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                durationMs = player.duration.coerceAtLeast(0L)
                bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
                // 弹幕（实验室）跟随：跳变当 seek、平稳定期校锚，逻辑都在视图内部。
                // ⚠️ 这里**不能**再判 danmuActive：它是组合期的局部值，而本效应只在
                // keys 变化时重启、一直持有**首次组合**那份闭包 —— 那时弹幕还没到、
                // danmuActive 恒为 false，于是校锚永远不跑（续播落点、seek、快进之后
                // 弹幕时间轴一路漂）。视图在才拿得到 ref，判 ref 就够了。
                danmuViewRef.get()?.syncPosition(positionMs)
            }
            delay(250)
        }
    }

    /**
     * 观影历史（本机那份）：**只给媒体库那条播放链路用**（[recordHistory]），
     * 文件页与本机文件都不记 —— 前者在操作记录里已有一份，后者不在媒体库里。
     *
     * 为什么要自己记：115 只有「按 pick_code 查某一条的进度」，**没有"列出看过的片"的接口** ——
     * 媒体库页里那份「观影历史」只能靠本机。
     *
     * 落在 [AppContainer.transferScope] 上，而不是 rememberCoroutineScope：退出播放器时
     * 组合随即被销毁，挂在组合上的协程会被取消，最后一笔进度就丢了。失败只当没记过 ——
     * 历史是附属品，绝不能影响播放。
     */
    fun saveWatchHistory(key: String, label: String, posMs: Long, durMs: Long) {
        if (!recordHistory || key.isBlank()) return
        container.transferScope.launch {
            runCatching {
                container.mediaDatabase.mediaDao().upsertWatchHistory(
                    com.open115.pad.data.media.WatchHistoryEntity(
                        itemKey = key,
                        name = label,
                        positionMs = posMs.coerceAtLeast(0L),
                        durationMs = durMs.coerceAtLeast(0L),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    // 定期上报播放进度
    // 循环条件不能带 data != null：首次组合时 videoPlay 还没回来、data 恒为 null，
    // 循环会在第一轮检查就整个退出，而 keys 不变不会再重启 —— 进入播放器的
    // 第一部片（云端进度 + 本机观影历史）就永远只剩退出时补的那一笔。
    // 改成"这轮没准备好就跳过"，循环本身常驻。
    LaunchedEffect(currentPickCode, prefs) {
        while (isActive) {
            delay(10_000)
            // 门槛是"这一轮有可上报的源"：云端转码未就绪的原盘兜底（data 为 null）同样要记，
            // 否则这类片每次重开都从头开始；本地源没有 pick_code，照旧跳过
            if (data == null && !originalOnlyFallback) continue
            val pos = player.currentPosition / 1000
            if (pos > 0) {
                val ended = player.playbackState == Player.STATE_ENDED
                runCatching { container.openApi.videoHistorySave(currentPickCode, pos, if (ended) 1 else 0) }
            }
            // 媒体库播放才记本机观影历史（与云端上报同一个节奏）。
            // 门槛只有"媒体准备好了"：打开看了几秒的片也该在历史里出现过（退出时还会再补一笔）
            if (durationMs > 0L) {
                saveWatchHistory(currentPickCode, currentName, positionMs, durationMs)
            }
        }
    }

    // 预下载：把当前档位后面的内容按顺序灌进播放缓存，到片尾为止；灌满「缓存上限」后按当前
    // 进度滚动（舍弃进度之前的旧内容继续往前灌，见 PlayerPrefetcher）。
    // 进度条上那层淡蓝就是它 —— ExoPlayer 自己的缓冲窗口按内存算，只有 90 秒，永远不会"预下载到上限"。
    // 挂在 effect 上：退出播放器 / 切档 / 切集 / 切软硬解都会随协程取消；地址过期由计划自己重取。
    LaunchedEffect(itemKey, currentDef, data, pv) {
        prefetchState = PrefetchState()
        val p = pv ?: return@LaunchedEffect
        if (!p.prefetchEnabled || !p.cacheEnabled || localUri != null) return@LaunchedEffect
        val d = data ?: return@LaunchedEffect
        if (d.fileSize <= 0L) {
            com.open115.pad.util.AppLog.i("PlayerPreload", "拿不到文件大小，跳过预下载")
            return@LaunchedEffect
        }
        if (!prefetchNetworkAllowed(context)) {
            com.open115.pad.util.AppLog.i("PlayerPreload", "当前是蜂窝网络，跳过预下载")
            return@LaunchedEffect
        }
        // 原盘与"原画=原始文件"走直链：按字节区间灌；转码档走 HLS：按分片灌
        // ⚠️ currentDef 初值是 0（起播前还没定档），这时 tierUrlOf 会返回 null —— 直接退出等下一次
        //   重跑（currentDef 变了自己会重启这个 effect），别拿 `!!` 去撞它
        val directDef = currentDef == DEF_ORIGINAL_FILE
        val tierUrl = if (directDef) null else tierUrlOf(d, currentDef)
        if (!directDef && tierUrl == null) {
            com.open115.pad.util.AppLog.i("PlayerPreload", "档位还没定或没有地址，等下一轮 def=$currentDef")
            return@LaunchedEffect
        }
        val plan: PrefetchPlan = if (directDef || isDirectFileUrl(tierUrl!!)) {
            val url = if (directDef) fetchOriginalUrl(currentPickCode) else tierUrl
            if (url == null) {
                com.open115.pad.util.AppLog.i("PlayerPreload", "拿不到直链，跳过预下载")
                return@LaunchedEffect
            }
            FilePrefetchPlan(
                pickCode = currentPickCode,
                fileSize = d.fileSize,
                urlProvider = {
                    if (directDef) fetchOriginalUrl(currentPickCode)
                    else tierUrlOf(data ?: return@FilePrefetchPlan null, currentDef)
                },
                initialUrl = url,
            )
        } else {
            val playlist = container.videoFrames.playlistFor(tierUrl) ?: run {
                com.open115.pad.util.AppLog.i("PlayerPreload", "拉不到分片列表，跳过预下载")
                return@LaunchedEffect
            }
            if (playlist.segments.isEmpty()) return@LaunchedEffect
            HlsPrefetchPlan(playlist.segments) { container.videoFrames.playlistFor(tierUrl)?.segments }
        }
        val maxBytes = p.cacheLimitBytes
        // 动态挡位：这部片的目标占用（片长的 5%；≤5 分钟的片不套比例、按整片给到上限）
        val dynamicKeepBytes = if (p.cacheMaxMb == PlayerCache.CACHE_DYNAMIC) {
            PlayerCache.dynamicLimitBytes(d.playLong * 1000L, d.fileSize)
        } else {
            0L
        }
        val cache = PlayerCache.get(context, maxBytes)
        val prefetcher = PlayerPrefetcher(
            cache = cache,
            // 与两个播放器同一套上游参数与 key 工厂（自己 createDataSource，不共用实例）
            dataSourceFactory = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamDataSourceFactory(context, prefetch = true))
                .setCacheKeyFactory(PlayerCache.cacheKeyFactory())
                // BLOCK_ON_CACHE：撞上播放器正在下的那一段时等它写完再读，不重复下载
                .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE or CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
            maxCacheBytes = maxBytes,
            plan = plan,
            dynamicKeepBytes = dynamicKeepBytes,
        )
        launch { prefetcher.state.collect { prefetchState = it } }
        prefetcher.run(player)
    }

    // 本地源的续播位置：没有云端观看记录可用，只能在本机记一份。
    // 不复用上面那条上报链路 —— 它靠 `data != null` 把关（本地源恒为 null，天然跳过），
    // key 也是 pick_code。观影历史不收本机源（不属于媒体库），这里只记续播点。
    LaunchedEffect(localUri) {
        val uri = localUri ?: return@LaunchedEffect
        while (isActive) {
            delay(10_000)
            val pos = player.currentPosition
            if (pos > 0) runCatching { container.playerPrefs.setLocalResume(uri, pos) }
        }
    }

    /** 清晰度显示名：优先用接口返回的映射，缺失时用内置名 */
    fun labelOf(def: Int): String =
        data?.definitionLabels?.get(def)?.takeIf { it.isNotBlank() } ?: defLabel(def)

    /**
     * 预载失败后换一份新地址：原盘档位每次 downUrl 拿到的都是新直链（buildItem 内部就是重新取），
     * 转码档位要先刷一次 videoPlay 才能拿到新的分片地址——与主播放器的 403 自愈是同一套逻辑。
     * 取不到新地址返回 null，调用方直接报错：拿旧地址再试一遍没有意义。
     */
    suspend fun refreshItemAfterPreloadFail(def: Int): MediaItem? {
        if (def != DEF_ORIGINAL_FILE) {
            val fresh = runCatching { parseVideoPlayResponse(container.openApi.videoPlay(currentPickCode)) }
                .getOrNull() ?: return null
            data = fresh
        }
        return runCatching { buildItem(def) }.getOrNull()?.second
    }

    /**
     * 把 [item] 预载到"可换流"，返回这一轮的结局（见 [PreloadOutcome]）。
     *
     * 完成判定：起播点之后已经攒够 [PRELOAD_BUFFER_MS]，或播放器直接进 READY
     * （整段都缓冲完的短素材走这条）。前者是大文件档位的主路径——不必干等 ExoPlayer
     * 把状态机推到 READY，"够起播"就换。
     *
     * 失败判定：播放器报错（[preloadError]，由挂在预载器上的 listener 记下）、缓冲停滞
     * [PRELOAD_STALL_MS]（链路死了但不报错）、单轮到达 [PRELOAD_MAX_WAIT_MS] 兜底。
     * 全程不设固定等待时长：大文件起播天然慢，只要缓冲还在推进就一直等——旧实现
     * （固定 600 次 × 500ms 上限、且一见 IDLE 就判失败）在几十 GB 的原盘上就是这里翻车：
     * 按 500ms 轮询它本该等 5 分钟，但预载器一进 IDLE 就立刻"切换超时"，
     * 真正的原因（地址失效/连接被掐/解码不支持）也一并丢掉。
     *
     * 等待期间每次轮询都刷新指示器：既给进度条，也让提示因为"有更新"而不被 900ms 的
     * 自动淡出清掉——否则长等待期间界面毫无反馈，用户会以为卡死了。
     */
    suspend fun runPreload(
        pre: ExoPlayer,
        item: MediaItem,
        startPos: Long,
        tick: Int,
        def: Int,
        /** 等待提示；字幕无缝重建复用这套等待逻辑时传自己的文案 */
        hint: String? = null,
    ): PreloadOutcome {
        // 动预载器之前先确认这一轮没被接管：从取地址（网络往返）到这里的这段时间里，
        // 用户可能又点了别的档位——那样一动手就把新一轮的预载换成了这个档位的
        if (qualitySwitchTick != tick) return PreloadOutcome.CANCELLED
        preloadError = null
        // 清上一轮残留：stop 会把状态打回 IDLE，所以下面的 IDLE 判定只认"缓冲过之后回落"
        pre.stop()
        pre.setMediaItem(item, startPos)
        pre.prepare()
        val startedAt = System.currentTimeMillis()
        var lastProgressAt = startedAt
        var lastBufferedPos = -1L
        var sawBuffering = false
        while (true) {
            delay(PRELOAD_POLL_MS)
            if (qualitySwitchTick != tick) return PreloadOutcome.CANCELLED
            if (preloadError != null) return PreloadOutcome.ERROR
            when (pre.playbackState) {
                Player.STATE_READY -> return PreloadOutcome.READY
                Player.STATE_ENDED -> return PreloadOutcome.ENDED
                Player.STATE_BUFFERING -> sawBuffering = true
                // 缓冲过又回落 IDLE：预载器被停掉或内部失败，没什么可等的了
                Player.STATE_IDLE -> if (sawBuffering) return PreloadOutcome.ERROR
            }
            // 起播点之后已经攒了多少（缓冲位置没动 = 还没开始出数据）
            val buffered = (pre.bufferedPosition - startPos).coerceAtLeast(0L)
            if (buffered >= PRELOAD_BUFFER_MS) return PreloadOutcome.READY
            val now = System.currentTimeMillis()
            if (pre.bufferedPosition != lastBufferedPos) {
                lastBufferedPos = pre.bufferedPosition
                lastProgressAt = now
            }
            // 每次轮询都刷新提示：既让用户知道还在等，也靠"有更新"躲过 900ms 自动淡出
            //（否则长等待期间界面毫无反馈，用户会以为卡死了）。小字、不出进度条。
            setHint(hint ?: "正在切换 ${labelOf(def)}…")
            if (now - lastProgressAt > PRELOAD_STALL_MS) return PreloadOutcome.STALL
            if (now - startedAt > PRELOAD_MAX_WAIT_MS) return PreloadOutcome.TIMEOUT
        }
    }

    /**
     * 切清晰度：先预载后换流，旧流不停 → 无黑屏。
     *
     * 旧实现是直接 setMediaItem + prepare，主播放器整条重缓冲，画面一黑缓冲新的。
     * 现在把目标档位交给 preloadPlayer 后台加载（与主播放器同缓存，同位置分片
     * 直接命中缓存），加载到"可换流"之前主播放器继续播；对齐好进度后一次 swap：
     * 停旧 → 挂输出面 → seek → play。中间只有一次 flush，黑屏基本感知不到。
     *
     * 大文件（原盘动辄几十 GB、码率上百 Mbps）是这条链路最容易翻车的地方，两条对策：
     * ① 预载只备"够起播"的量就换（[PRELOAD_BUFFER_MS]），不做默认的 50 秒预缓冲；
     * ② 等待按"缓冲还在不在推进"判定（[runPreload]），失败还换一份新地址重试一轮。
     *
     * 并发保护：预载中再点画质 → 先把上一轮预载取消（replace/clear），重新预载。
     */
    fun switchQuality(def: Int) {
        val tick = ++qualitySwitchTick
        scope.launch {
            // 已经在播这个档位就直接返回：放在取地址之前，省掉一次没必要的
            // videoPlay / downUrl 调用（115 对这两个接口有频控，原盘直链尤其金贵）。
            // 顺手停掉可能还在跑的上一轮预载——用户点回当前档位就是"不切了"，
            // 不该让它在后台继续下（tick 上面已自增，那一轮自己会退出，不会再换流）。
            if (def == currentDef) {
                if (qualitySwitchTick == tick) preloadPlayer.stop()
                return@launch
            }
            var pos = resumePos(player.currentPosition)
            val first = buildItem(def)
            if (first == null) {
                // 原盘直链取不到（无下载权限/接口频控/签名异常）时保持当前档位继续播，
                // 只给个瞬时提示——切画质失败不该把正在看的画面打断。
                setIndicator(
                    if (def == DEF_ORIGINAL_FILE) "原盘直链获取失败" else "该清晰度不可用",
                )
                return@launch
            }
            val (d, firstItem) = first
            if (d == currentDef) return@launch
            var item = firstItem

            setHint("正在切换 ${labelOf(d)}…")
            pulseControlRow()

            val pre = preloadPlayer
            val switchStartedAt = System.currentTimeMillis()
            var tries = 0
            var outcome = PreloadOutcome.TIMEOUT
            while (true) {
                outcome = runPreload(pre, item, pos, tick, d)
                if (outcome == PreloadOutcome.READY) break
                // 被新一轮切换接管：什么都不用做（新那轮自己会重设预载器），也别出提示
                if (outcome == PreloadOutcome.CANCELLED) return@launch
                pre.stop()
                // 预载直接到片尾：起播点落在新流的片尾（跨档时长差几秒）——这不是失败，
                // 归零重来一次，且不占下面的重试次数
                if (outcome == PreloadOutcome.ENDED && pos > 0) {
                    pos = 0L
                    continue
                }
                tries++
                if (tries >= PRELOAD_MAX_TRIES || !worthRetryPreload(preloadError)) break
                // 换新地址再试一轮（只有地址/链路类错误值得，见 worthRetryPreload）
                item = refreshItemAfterPreloadFail(d) ?: break
                setHint("正在切换 ${labelOf(d)}…（换新地址重试）")
            }
            if (outcome != PreloadOutcome.READY) {
                // 失败用 Toast 而不是指示器：指示器 900ms 就淡出，这种长句子来不及看。
                // 而且要明确告诉用户"没切成 + 为什么"（旧实现一律只报"切换超时"）
                val why = when (outcome) {
                    PreloadOutcome.STALL, PreloadOutcome.TIMEOUT -> "网络太慢"
                    PreloadOutcome.ENDED -> "档位内容异常"
                    else -> preloadFailReason(preloadError)
                }
                toast("切换 ${labelOf(d)} 失败：$why")
                // 排障线索：adb logcat -s PlayerSwitch（切档耗时/失败原因是这套等待逻辑的唯一实测依据）
                com.open115.pad.util.AppLog.w(
                    "PlayerSwitch",
                    "切档失败 def=$d outcome=$outcome err=${preloadError?.errorCodeName}" +
                        " 耗时=${System.currentTimeMillis() - switchStartedAt}ms",
                )
                pre.stop()
                return@launch
            }

            // 对齐进度后一次换流：进度按新流总时长重校（跨档时长可能差一点）
            // 换流前再确认一次没被接管：预载成功到真正换流之间，用户可能又点了一个档位
            if (qualitySwitchTick != tick) return@launch
            val newPos = pre.duration.takeIf { it > 0 }
                ?.let { resumePos(pre.currentPosition, it) }
                ?: pre.currentPosition
            currentDef = d
            // 记住档位偏好：选了原盘就一直用原盘，选回转码档位则清除
            runCatching { container.playerPrefs.setPreferOriginal(d == DEF_ORIGINAL_FILE) }
            // 停旧流（暂停 + 清媒体，解码器不吐帧）、立刻 seek 到对齐位置起播新流。
            // 用 stop 而不是只 setMediaItem：先停掉旧解码，避免换流瞬间新旧画面交错。
            player.stop()
            player.setMediaItem(item, newPos)
            player.prepare()
            player.setPlaybackSpeed(currentSpeed)
            player.playWhenReady = true
            // 预载器清干净，下次切档再用
            // 预载器清干净，下次切档再用（日志要赶在 stop 之前打：stop 会把缓冲位置清零）
            com.open115.pad.util.AppLog.d(
                "PlayerSwitch",
                "切档完成 def=$d 预载耗时=${System.currentTimeMillis() - switchStartedAt}ms" +
                    " 缓冲=${pre.bufferedPosition - newPos}ms 位置=${newPos}ms",
            )
            pre.stop()
            setHint("已切换到 ${labelOf(d)}")
            pulseControlRow()
        }
    }

    /**
     * 字幕专用无缝重建：把带新字幕的**同一档位**媒体交给 preloadPlayer 后台预载，
     * 攒够起播量后一次 swap —— 主播放器一直播到 swap 前最后一刻，黑帧基本无感。
     *
     * 复用切清晰度那套等待逻辑和并发 tick（后来者接管前面那轮）。失败退回
     * [rebuildCurrentMedia]，保证字幕一定能挂上：预载失败多半是网络抖动，普通重试
     * 反而可能成功，不该因为"想无感"就把字幕吞了。
     */
    suspend fun rebuildSubtitleSeamless(): Boolean {
        val wasPlaying = player.playWhenReady
        val pos = resumePos(player.currentPosition)
        val uri = localUri
        val item: MediaItem
        if (uri != null) {
            item = buildMediaItem(uri, mimeOfFileName(currentName))
        } else {
            item = buildItem(currentDef)?.second ?: return rebuildCurrentMedia()
        }
        val pre = preloadPlayer
        val tick = ++qualitySwitchTick
        val outcome = runPreload(pre, item, pos, tick, currentDef, hint = "正在加载字幕…")
        if (outcome == PreloadOutcome.CANCELLED) return false
        if (outcome != PreloadOutcome.READY) {
            pre.stop()
            return rebuildCurrentMedia()
        }
        if (qualitySwitchTick != tick) return false
        val newPos = pre.duration.takeIf { it > 0 }
            ?.let { resumePos(pre.currentPosition, it) }
            ?: pre.currentPosition
        player.stop()
        if (uri != null) {
            player.setMediaSource(noCacheMediaFactory.createMediaSource(item), newPos)
        } else {
            player.setMediaItem(item, newPos)
        }
        player.prepare()
        player.setPlaybackSpeed(currentSpeed)
        player.playWhenReady = wasPlaying
        pre.stop()
        return true
    }

    /**
     * 软/硬解就地切换。
     *
     * 为什么必须重建播放器：解码器选择器是构造期注入 `RenderersFactory` 的，而 ExoPlayer
     * 换媒体时**默认复用同一个编解码器**（格式没变就不重新选解码器 —— `MediaCodecRenderer`
     * 的 `flushOrReleaseCodec()` 只 flush 不 release），所以只重挂媒体是换不掉解码器的。
     *
     * 重建会重新走一遍加载链路（重新取地址），所以要把当前位置和当前档位显式带上，
     * 否则会跳回云端观看记录的位置、档位也会被重算成默认最高档。
     */
    fun toggleDecode() {
        val target = !prefs.softwareDecode
        // resumePos 顺带处理"刚好停在片尾"的情况（那种位置续播会立刻 ENDED 变黑屏）
        pendingStartMs = resumePos(player.currentPosition)
        if (currentDef != 0) pendingKeepDef = currentDef
        pv = prefs.copy(softwareDecode = target)
        scope.launch { runCatching { container.playerPrefs.setSoftwareDecode(target) } }
        setIndicator(if (target) "已切换软解（CPU）" else "已切换硬解")
        pulseControlRow()
    }

    fun switchAudio(index: Int) {
        scope.launch {
            currentAudio = index
            val pos = resumePos(player.currentPosition)
            val built = buildItem(currentDef) ?: return@launch
            val (_, item) = built
            player.setMediaItem(item, pos)
            player.prepare()
            player.playWhenReady = true
        }
    }

    fun setSpeed(s: Float) {
        currentSpeed = s
        player.setPlaybackSpeed(s)
        setIndicator("倍速 x$s")
    }

    /**
     * 挂一路外挂字幕（在线搜索 / 本地文件共用）：字节落到应用缓存目录后重建媒体，记住进度。
     * [origin] 只用于字幕菜单里交代来源。
     */
    fun loadExternalSub(cfg: SubtitleCfg, bytes: ByteArray, ext: String, origin: SubOrigin) {
        val subExt = ext.ifBlank { "srt" }
        // 只缓存在线搜索字幕（用户需求；本地文件本来就是本机文件）；按当前视频 pick_code 存取
        val cachePickCode = currentPickCode.takeIf { origin == SubOrigin.ONLINE && it.isNotBlank() }
        scope.launch {
            try {
                // 统一转 UTF-8：播放器按 UTF-8 解外挂字幕，GBK 的国产 srt 不转会整屏乱码。
                // ★ 必须在 IO 做：32MB 上限的字幕全量做 UTF-8 严格解码 / GB18030 转码
                //   放在 Main 会直接掉帧，表现就是"加载字幕那一下画面抽"。
                val data = withContext(Dispatchers.IO) { normalizeSubtitleEncoding(bytes) }
                // 在线字幕进 5MB 本地缓存，直接拿缓存文件当外挂轨，下次播放自动恢复；
                // 超过 5MB/写盘失败时退回原来的临时文件，缓存失败不影响加载本身。
                val file = withContext(Dispatchers.IO) {
                    cachePickCode?.let {
                        runCatching { container.subtitleCache.put(it, cfg, data, subExt) }.getOrNull()
                    } ?: run {
                            val dir = java.io.File(context.cacheDir, "online_subs").apply { mkdirs() }
                            java.io.File(dir, "sub_${System.currentTimeMillis()}.$subExt")
                                .apply { writeBytes(data) }
                        }
                }
                onlineSubOriginal = data
                onlineSubCfg = cfg
                onlineSubExt = subExt
                subOrigin = origin
                subOffsetMs = 0
                // 在线字幕本身已写进缓存，重载/重建后自动恢复的就是它，不需要屏蔽自动恢复；
                // 本地字幕（或此前还原过官方）则要屏蔽，避免重载时把缓存里的在线字幕顶回来。
                subChoiceExplicit = origin != SubOrigin.ONLINE
                subsEnabled = true
                scope.launch { container.playerPrefs.setSubtitlesEnabled(true) }
                onlineSubs = listOf(cfg.copy(url = android.net.Uri.fromFile(file).toString()))
                // 官方列表同时挂着会渲染两份字幕，这一路接手（菜单里有「还原 115 官方字幕」退回）
                subtitles = emptyList()
                useSubs = true
                rebuildSubtitleSeamless()
                // 换流时界面会被播放器抢占一瞬，给个回执说明到底挂上了哪一路
                setIndicator(
                    "已加载" + origin.label +
                        (cfg.title?.takeIf { it.isNotBlank() }?.let { "：" + it.take(20) } ?: ""),
                )
            } catch (e: Exception) {
                // 只影响字幕，不该用 error 把整块播放界面换成报错页——视频还在正常播
                toast("字幕加载失败：${e.message}")
            }
        }
    }

    /** 卸掉在线/本地外挂字幕，重新挂回 115 官方字幕（菜单里「还原 115 官方字幕」） */
    fun restoreOfficialSubs() {
        // 用户明确选了官方字幕：本会话后续重建/切软硬解不能再把缓存的外挂字幕自动挂回来
        subChoiceExplicit = true
        scope.launch {
            onlineSubs = emptyList()
            onlineSubOriginal = null
            onlineSubCfg = null
            subOrigin = SubOrigin.OFFICIAL
            subOffsetMs = 0L
            useSubs = true
            subsEnabled = true
            scope.launch { container.playerPrefs.setSubtitlesEnabled(true) }
            val official = if (localUri == null) fetchOfficialSubs() else emptyList()
            subtitles = official
            rebuildSubtitleSeamless()
            toast(if (official.isEmpty()) "已卸下外挂字幕，本片没有官方字幕" else "已还原 115 官方字幕")
        }
    }

    /**
     * 本地字幕：SAF 选文件 → 读字节 → 走与在线字幕同一条外挂链路（来源记作本地字幕）。
     * 定义必须排在 [loadExternalSub] 之后——局部函数不能前向引用。
     */
    val localSubPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        subsMenuOpen = false
        scope.launch {
            try {
                val (raw, name) = withContext(Dispatchers.IO) {
                    val size = runCatching {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
                    }.getOrDefault(-1L)
                    if (size > MAX_LOCAL_SUBTITLE_BYTES) {
                        // 用 throw 而非 error(...)：本函数作用域里的 error 是播放错误的状态变量
                        throw IllegalArgumentException("文件过大（${Format.size(size)}），不像是字幕")
                    }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalArgumentException("无法读取所选文件")
                    bytes to (
                        queryDisplayName(context, uri)
                            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                            ?: "本地字幕"
                        )
                }
                // 编码先归一再看内容：UTF-16 的字幕按 UTF-8 解出来是乱码，会认不出时间轴。
                // 与 loadExternalSub 同理放 IO：大字幕全量转码在主线程会直接掉帧。
                val prepared = withContext(Dispatchers.IO) { normalizeSubtitleEncoding(raw) }
                if (!looksLikeSubtitle(prepared)) {
                    toast("所选文件里没有字幕时间轴，请确认是 .srt/.ass/.vtt")
                    return@launch
                }
                val ext = guessSubtitleExt(name, prepared)
                loadExternalSub(
                    // 文件名的后缀不进标题：菜单里一行就放得下，格式单列也没必要（解析器自己认内容）
                    SubtitleCfg("", mimeForSubtitleExt(ext), null, name.removeSuffix(".$ext")),
                    prepared,
                    ext,
                    SubOrigin.LOCAL,
                )
            } catch (e: Exception) {
                toast("本地字幕加载失败：${e.message}")
            }
        }
    }

    /**
     * 从播放队列删除指定条目（物理删除源文件 → 移入网盘回收站）。
     *
     * 顺延保护：
     * - 删的是当前播放项：自动顺延下一集（最后一集则播前一集）；队列删空 → 停止播放并退出播放器
     * - 删的是非当前项：仅从队列剔除，当前播放不受影响
     * - 接口报错时列表数据根本不会改动（先调接口、成功才改状态），无需额外回滚
     */
    fun deletePlaylistItem(index: Int) {
        val entry = playQueue.getOrNull(index) ?: return
        val fid = entry.fid
        if (fid.isNullOrBlank()) {
            toast("该条目缺少文件 ID，无法删除")
            return
        }
        scope.launch {
            try {
                val resp = container.openApi.deleteFiles(fileIds = fid, parentId = null)
                if (!resp.envOk()) {
                    toast("删除失败：" + (resp.envMsg() ?: "接口返回失败"))
                    return@launch // 失败不改队列，播放不中断
                }
                // 源文件进了网盘回收站：它的预览图缓存（文件页的缩略图 / 预览条）跟着清，
                // 别留成没人引用的垃圾（与文件页删除同一条口径）。清失败不影响删除本身的结论
                if (entry.pc.isNotBlank()) {
                    runCatching {
                        withContext(Dispatchers.IO) { container.videoPreviews.deleteFor(listOf(entry.pc)) }
                    }.onFailure { com.open115.pad.util.AppLog.w("VPreview", "清播放队列删除项的预览图失败：${it.message}") }
                }
                val newList = playQueue.toMutableList().apply { removeAt(index) }
                val wasCurrent = index == currentIndex
                // 播放缓存：删的是**非当前项**才清（直链按 pick_code；转码分片映射不出 sha1，
                // 留给上限淘汰）。当前项不清 —— 播放器可能还在读它，等顺延切集后也没必要专门清。
                if (!wasCurrent && entry.pc.isNotBlank()) {
                    runCatching {
                        withContext(Dispatchers.IO) { PlayerCache.purge(listOf(entry.pc)) }
                    }.onFailure { com.open115.pad.util.AppLog.w("PlayerCacheIO", "清播放队列删除项的播放缓存失败：${it.message}") }
                }
                playQueue = newList
                when {
                    newList.isEmpty() -> {
                        toast("播放列表已空，退出播放")
                        onBack()
                    }
                    wasCurrent -> {
                        // 顺延：优先同一位置（原下一集）；已是最后一集则播前一集
                        loadEpisodeAt(index.coerceAtMost(newList.lastIndex))
                        toast("已移入网盘回收站")
                    }
                    index < currentIndex -> {
                        currentIndex -= 1 // 删除的是当前之前的条目：下标左移保持指向不变
                        toast("已移入网盘回收站")
                    }
                    else -> toast("已移入网盘回收站")
                }
            } catch (e: Exception) {
                toast("删除失败：" + (e.message ?: "网络错误"))
            }
        }
    }

    fun showController() {
        controllerHideJob?.cancel()
        controllerHideJob = scope.launch {
            delay(3000) // 3 秒无操作自动淡出
            }
    }

    fun hideControllerNow() {
        controllerHideJob?.cancel()
    }

    fun setGestureHud(side: Int, text: String, progress: Float?) {
        gestureHudSide = side
        gestureHudText = text
        gestureHudProgress = progress
        gestureHudAt = System.currentTimeMillis()
    }

    fun lockScreen() {
        screenLocked = true
        lockWakeAt = System.currentTimeMillis()
        // 上锁立即隐藏全部覆盖层：控制排、迷你进度条、顶栏（顶栏的显隐由 screenLocked 驱动）
        controlRowVisible = false
        controlRowUntil = 0L
        hideControllerNow()
    }

    fun unlockScreen() {
        screenLocked = false
        lockDimmed = false
        pulseControlRow()
    }


    LaunchedEffect(gestureHudAt) {
        if (gestureHudAt > 0L) {
            delay(900)
            gestureHudSide = 0
            gestureHudText = null
            gestureHudProgress = null
        }
    }

    /**
     * 任一下拉浮层/面板展开时**冻结**控制栏的自动隐藏。
     *
     * 🚨 这就是「字幕时间轴微调失效」的真因（11-21 实测）：下拉菜单挂在控制栏里，
     * 4 秒到点 [controlRowVisible] 变 false，整条控制栏连同菜单一起从组合里移除 ——
     * 用户盯着菜单找按钮，超过 4 秒再点，落点已经变成底下的进度条（实测点一下就跳到
     * 96% 的片尾），体感就是"微调没反应、位置还乱跳"。菜单关掉后再重新给 4 秒。
     */
    val anyMenuOpen = qualityMenuOpen || audioMenuOpen || speedMenuOpen || subsMenuOpen ||
        vrMenuOpen || castMenuOpen || filterMenuOpen || danmuMenuOpen
    var menuWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(anyMenuOpen) {
        if (anyMenuOpen) {
            menuWasOpen = true
            // 0 = 不排队隐藏（既有的倒计时 effect 会在 key 变化时取消掉那次 delay）
            controlRowUntil = 0L
            controlRowVisible = true
        } else if (menuWasOpen) {
            menuWasOpen = false
            pulseControlRow()
        }
    }

    LaunchedEffect(controlRowUntil, anyMenuOpen) {
        // 菜单开着时彻底不排队隐藏：只把 controlRowUntil 清 0 还不够——
        // 上面那个 effect 改状态与旧倒计时 effect 的取消不在同一帧，旧 delay 有可能
        // 恰好在切帧间隙到点，把整排连菜单一起收掉（残留的"点着点着就没了"）。
        if (anyMenuOpen) return@LaunchedEffect
        if (controlRowUntil > 0L) {
            val remain = controlRowUntil - System.currentTimeMillis()
            if (remain > 0) delay(remain)
            if (!anyMenuOpen && System.currentTimeMillis() >= controlRowUntil) {
                controlRowVisible = false
            }
        }
    }

    // ---- 状态栏数据（右上角微型指示）----
    var netSpeedText by remember { mutableStateOf("0 KB/s") }
    var clockText by remember { mutableStateOf("") }
    var batteryPct by remember { mutableStateOf<Int?>(null) }
    var specBadge by remember { mutableStateOf<String?>(null) }

    /**
     * 实测渲染帧率：Format.frameRate 很多流不给 —— 转码 HLS 的 TS 里常拿不到（UNSET），
     * 不少 WEB-DL 的封装也没写全 —— 于是胶囊上的 FPS 段直接消失（用户报"帧数显示失效"）。
     * 这里按"每秒实际渲染出的输出缓冲数"兜底测：播放中每秒对
     * videoDecoderCounters.renderedOutputBufferCount 取一次增量 ≈ 真实渲染帧率。
     * 切档/换解码器时计数器会换实例（计数从零重来），增量变负就丢弃当轮、自动重记。
     */
    var specFps by remember { mutableStateOf(0) }

    // 锁定态 3 秒无操作 → 锁按钮降至 25% 透明度；任意点击唤醒（lockWakeAt 变化即重置）
    LaunchedEffect(screenLocked, lockWakeAt) {
        if (screenLocked) {
            lockDimmed = false
            delay(3000)
            if (screenLocked) lockDimmed = true
        } else {
            lockDimmed = false
        }
    }

    // 实时网速：真实字节计每秒采样（挂在上游工厂，缓存命中不经网络 → 空闲时归零）。
    // 旧实现读 DefaultBandwidthMeter.bitrateEstimate：那个计在 media3 1.4.1 里根本收不到
    // 传输采样（setBandwidthMeter 只影响选轨/缓冲决策，不接自定义 DataSource），估算值
    // 永远停在按国家给的种子值 ≈ 293KB/s（用户报的"卡在 293"就是它），空闲时也不衰减。
    LaunchedEffect(Unit) {
        while (true) {
            val bytesPerSec = hudNetSpeed.bytesPerSec()
            netSpeedText = when {
                bytesPerSec >= 1024L * 1024L ->
                    String.format(java.util.Locale.CHINA, "%.1f MB/s", bytesPerSec / 1024.0 / 1024.0)
                else ->
                    String.format(java.util.Locale.CHINA, "%.0f KB/s", bytesPerSec / 1024.0)
            }
            delay(1000)
        }
    }

    // 时钟（每分钟内 10s 轮询足够）+ 电量（系统粘性广播，无需注册接收器）
    LaunchedEffect(Unit) {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
        val batteryFilter = android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
        while (true) {
            clockText = fmt.format(java.util.Date())
            runCatching {
                val intent = context.registerReceiver(null, batteryFilter)
                val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (level >= 0 && scale > 0) batteryPct = level * 100 / scale
            }
            delay(15_000)
        }
    }

    // 规格胶囊：分辨率 / HDR 传输特性 / 编码。
    // 触发源必须是 vsVideoSize（监听器 onVideoSizeChanged 写入的 Compose 状态）：
    // 早先用 snapshotFlow { player.videoSize } 是错的——Player 的属性不是快照状态，
    // snapshotFlow 求值一次后不会再触发，而首次求值时首帧还没解码（0×0），
    // 于是 specBadge 永远是 null，胶囊整条渲染不出来。
    LaunchedEffect(vsVideoSize, specFps) {
        val vs = vsVideoSize
        if (vs.width <= 0 || vs.height <= 0) {
            specBadge = null
            return@LaunchedEffect
        }
        val vf = player.videoFormat
        val longEdge = maxOf(vs.width, vs.height)
        val res = when {
            longEdge >= 3800 -> "4K"
            longEdge >= 2500 -> "2K"
            longEdge >= 1900 -> "1080P"
            longEdge >= 1200 -> "720P"
            else -> vs.width.toString() + "x" + vs.height
        }
        // media3 1.4.1 的 Format 没有 colorTransfer 字段：HDR 在 colorInfo 里，
        // 编码在 codecs 字符串里（如 hvc1.1.6 / avc1.640033）
        val hdr = when (vf?.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> " HDR10"
            C.COLOR_TRANSFER_HLG -> " HLG"
            else -> ""
        }
        val codecs = (vf?.codecs ?: "").lowercase()
        val codec = when {
            // dvhe / dvh1 = HEVC 承载的杜比视界；dva1 = AVC 承载的（早先只认 dvh1/dva1，
            // 而 WEB-DL 里最常见的是 dvhe，于是 DV 片源被显示成 HEVC）
            "dvh1" in codecs || "dvhe" in codecs || "dva1" in codecs -> "DV"
            "hvc1" in codecs || "hev1" in codecs -> "H265"
            "avc1" in codecs || "avc3" in codecs -> "H264"
            "av01" in codecs -> "AV1"
            else -> ""
        }
        // 帧率：优先用格式自带的 frameRate（MP4/MKV 一般有，23.976→24、29.97→30、
        // 59.94→60，HUD 上大家就这么读）；转码 HLS 常常 UNSET，退回实测渲染帧率
        // （specFps，见下面的每秒测量循环——它到位后本 effect 会因 key 变化重算）。
        // Format.frameRate 是 Float，未知为 NO_VALUE(-1) / 0。
        val vfFps = vf?.frameRate ?: -1f
        val fpsText = when {
            vfFps > 0f -> "${Math.round(vfFps)}FPS"
            specFps > 0 -> "${specFps}FPS"
            else -> ""
        }
        // 排障用（adb logcat -s PlayerColor）：这一档到底是什么 —— 杜比视界的 profile 就在
        // codecs 里（dvh1.05 / dvhe.08），配 colorInfo 就能分清"色彩异常出在源头还是本机链路"。
        com.open115.pad.util.AppLog.i(
            "PlayerColor",
            "视频格式 res=$res def=$currentDef codecs=${vf?.codecs ?: "-"} " +
                "mime=${vf?.sampleMimeType ?: "-"} " +
                "color=${vf?.colorInfo?.let { colorDesc(it) } ?: "无"}",
        )
        specBadge = listOf(res + hdr, fpsText, codec)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    // 实测帧率的每秒采样：见 specFps 的注释。只在播放中取样（暂停/缓冲时重记基线），
    // 1..240 的合理区间过滤切档瞬间计数器换实例造成的负增量/异常跳变。
    LaunchedEffect(player) {
        var last = -1
        while (true) {
            delay(1000)
            val counters = runCatching { player.videoDecoderCounters }.getOrNull()
            if (counters == null || !player.isPlaying) {
                last = -1
                continue
            }
            val now = counters.renderedOutputBufferCount
            val d = now - last
            if (last >= 0 && d in 1..240) {
                val fps = Math.round(d.toFloat())
                if (fps != specFps) specFps = fps
            }
            last = now
        }
    }

    // 缓冲动效的显隐：默认连续缓冲超过 400ms 才出现，避免每次细微卡顿都闪一下；
    // 目标已在本机的 seek 放宽到 1.5 秒（本地重新装填/寻关键帧的瞬态不该闪圈）；
    // 缓冲一结束立刻淡出（LaunchedEffect 换 key 会取消上一次的 delay）
    LaunchedEffect(rebuffering, player, cachedSeekAt) {
        if (rebuffering) {
            val cachedSeek = cachedSeekAt > 0L &&
                SystemClock.elapsedRealtime() - cachedSeekAt < CACHED_SEEK_HINT_TTL_MS
            delay(if (cachedSeek) CACHED_SEEK_REBUFFER_SHOW_DELAY_MS else REBUFFER_SHOW_DELAY_MS)
            showBuffering = true
        } else {
            showBuffering = false
        }
    }

    /** 字幕微调文案：与按钮的 + / - 同号，+ = 提前、- = 延后 */
    fun subOffsetLabel(): String = when {
        subOffsetMs > 0 -> "字幕提前 ${subOffsetMs / 1000.0}s"
        subOffsetMs < 0 -> "字幕延后 ${(-subOffsetMs) / 1000.0}s"
        else -> "时间轴微调"
    }

    /**
     * 字幕时间轴微调：基于原始字节平移时间轴后重建媒体。
     * [deltaMs] 正 = 字幕提前（按钮 +0.5s），负 = 延后。落到字幕文件时取反号，
     * 因为 [shiftSubtitleTimestamps] 的参数是"原时间戳加多少"。
     * 还没有原始字节时（仅挂了 115 官方字幕），先把官方字幕下载到本地作为基准，
     * 之后官方字幕与在线搜索字幕走同一套"本地副本 + 平移"链路。
     */
    fun applySubOffset(deltaMs: Long) {
        scope.launch {
            try {
                if (onlineSubOriginal == null) {
                    // 把官方字幕转成本地副本后，这一路归用户显式选择：后续不自动恢复缓存里的在线字幕
                    subChoiceExplicit = true
                    val first = subtitles.firstOrNull() ?: run {
                        toast("当前没有可微调的字幕")
                        return@launch
                    }
                    val bytes = withContext(Dispatchers.IO) {
                        downloadSubtitleBytes(container.okHttpClient, first.url)
                    }
                    // 编码归一，与在线/本地外挂字幕同一条链路（官方 srt 也可能是 GBK）。
                    // 同上：放 IO，别让首次微调时的大字幕解码卡主线程。
                    onlineSubOriginal = withContext(Dispatchers.IO) {
                        normalizeSubtitleEncoding(bytes)
                    }
                    onlineSubCfg = first
                    onlineSubExt = if (first.mime == "text/vtt") "vtt" else "srt"
                    subOrigin = SubOrigin.OFFICIAL
                    subOffsetMs = 0L
                    // 官方字幕改走本地副本，避免原链接与副本同时挂载显示两份字幕
                    subtitles = emptyList()
                }
                subsEnabled = true
                // 字幕崩溃自愈可能把这一路整体关掉；用户主动点微调就是明确要字幕，这里补回来
                useSubs = true
                scope.launch { container.playerPrefs.setSubtitlesEnabled(true) }
                subOffsetMs = (subOffsetMs + deltaMs).coerceIn(-600000L, 600000L)
                val original = onlineSubOriginal ?: return@launch
                val shifted = withContext(Dispatchers.IO) {
                    // 取反：subOffsetMs 正 = 提前 = 原时间戳减掉这么多
                    shiftSubtitleTimestamps(original, -subOffsetMs)
                }
                val dir = java.io.File(context.cacheDir, "online_subs").apply { mkdirs() }
                val file = java.io.File(dir, "sub_${System.currentTimeMillis()}.${onlineSubExt}")
                withContext(Dispatchers.IO) { file.writeBytes(shifted) }
                onlineSubs = listOf(
                    (onlineSubCfg ?: SubtitleCfg("", mimeForSubtitleExt(onlineSubExt), null, null))
                        .copy(url = android.net.Uri.fromFile(file).toString()),
                )
                rebuildSubtitleSeamless()
                setIndicator(subOffsetLabel())
            } catch (e: Exception) {
                // 同上：调字幕失败不该把播放界面换成报错页
                toast("字幕调整失败：${e.message}")
            }
        }
    }

    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    DisposableEffect(landscape) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            // 横竖屏一致：播放页全沉浸，状态栏+导航栏都藏；
            // 从屏幕边缘上/下滑可临时唤出（半透明覆盖，不挤占布局）
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            val window = (context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 退到后台暂停；顺手把**最终进度**写进观影历史（只有媒体库播放会写）。
    //
    // 为什么还要在这里补一笔：上面那条链路是 10 秒一次，看了 8 分钟直接退出会丢掉最后那几秒，
    // 而那正是"下次从哪儿继续"最在意的位置。用 ON_STOP 而不是 onDestroy：进程被回收时后者不一定触发。
    // 门槛只有"媒体真的准备好了"（时长 > 0）—— 错误页退出不会记一条空记录。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.pause()
                if (durationMs > 0L && localUri == null) {
                    saveWatchHistory(currentPickCode, currentName, positionMs, durationMs)
                }
                // 亮度兜底：调完 400ms 内就退出时，上面的去抖还没来得及落库。
                // 挂在 transferScope 上而不是组合作用域——ON_STOP 之后组合随时可能被拆掉。
                val winBright = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
                if (winBright in 0.01f..1f) {
                    container.transferScope.launch {
                        runCatching { container.playerPrefs.setLastBrightness(winBright) }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    /**
     * 播放器实例的"最新值"句柄：给那些**生命周期长于某个播放器实例**的回调读。
     * 直接捕 `player` 的话，回调里拿到的永远是创建它时那个实例。
     */
    val currentPlayer by rememberUpdatedState(player)

    /**
     * 双击三区配置：三个区域的动作来自设置页（左/中/右各选一个），
     * 快退/快进的步长 = 设置页的"双击快进/快退秒数"。
     * 普通模式与 VR 模式共用同一份：VR 下双击也要能快退/暂停/快进，且行为与普通模式一致。
     */
    val doubleTapConfig = remember(
        prefs.seekSeconds,
        prefs.doubleTapLeft,
        prefs.doubleTapMiddle,
        prefs.doubleTapRight,
    ) {
        DoubleTapConfig(
            leftAction = prefs.doubleTapLeft,
            middleAction = prefs.doubleTapMiddle,
            rightAction = prefs.doubleTapRight,
            leftSeconds = prefs.seekSeconds,
            middleSeconds = prefs.seekSeconds,
            rightSeconds = prefs.seekSeconds,
        )
    }

    @Composable
    fun VideoSurface(modifier: Modifier, onSubSearch: () -> Unit) {
        BoxWithConstraints(modifier) {
            val vsDensity = LocalDensity.current
            val vsW = constraints.maxWidth
            val vsH = constraints.maxHeight
            val rotated = videoRotation % 180 == 90

            // ---- 视频渲染：TextureView（参与 View 变换，graphicsLayer 旋转真实生效；
            //      SurfaceView 的内容由 SurfaceFlinger 合成，旋转不作用）----
            // 帧宽高比（未知按 16:9）。旋转 90/270 时视觉比例是原比例的转置，
            // 等比适配按转置后的容器约束求缩放系数，TextureView 布局尺寸 = 帧尺寸 × s，
            // 保证任何角度下画面等比显示不拉伸。
            val vw = vsVideoSize.width.takeIf { it > 0 } ?: 16
            val vh = vsVideoSize.height.takeIf { it > 0 } ?: 9
            val (fitW, fitH) = if (rotated) vsH to vsW else vsW to vsH
            val scale = minOf(fitW.toFloat() / vw, fitH.toFloat() / vh)
            val surfaceW = vw * scale
            val surfaceH = vh * scale

            val textureView = remember {
                android.view.TextureView(context).apply { isOpaque = true }
            }
            if (vrMode != null) {
                // ---- VR 模式：画面交给 GL 实时反投影 ----
                // ⚠️ GLSurfaceView 是 SurfaceView 子类，内容由 SurfaceFlinger 合成、
                //    不参与 View 变换，所以这条路上既不能靠 graphicsLayer 旋转，
                //    也不需要等比适配——视窗本来就是满屏的。90/270 的旋转改由
                //    着色器承担（VrParams.camRot 里带 roll），反正本来就在重投影。
                AndroidView(
                    factory = { ctx ->
                        VrViewportView(ctx).also { v ->
                            vrViewRef.set(v)
                            // 用 rememberUpdatedState 而不是直接捕 player：播放器实例会被
                            // 重建（切换软/硬解），GL 面重建时（切后台回来等）必须挂到**当时**
                            // 那个实例上，捕旧实例的话画面会一直是黑的。
                            v.onSurfaceReady = { s -> currentPlayer.setVideoSurface(s) }
                        }
                    },
                    update = { v -> v.updateParams(vrState.snapshot()) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!filterActive) {
                DisposableEffect(textureView, player) {
                    player.setVideoTextureView(textureView)
                    onDispose { player.clearVideoTextureView(textureView) }
                }
            }
            // 滤镜模式**不在这里**建视图：GL 视图要摆在"画面尺寸"的那个 Box 里（见下），
            // 由那个 Box 决定它的位置与大小，而不是铺满全屏。
            //
            // 退出滤镜（选回原图 / 关掉实验室开关 / 着色器不可用）：必须把输出面切回
            // TextureView —— GL 视图销毁时它持有的 Surface 一并失效，不切回去画面直接变黑
            // （解码照跑，只是没有输出面了）。key 用布尔而不是参数本身：换 key 时
            // onDispose 拿的是**旧值**，用参数当 key 会让"换预设"也误判成退出滤镜。
            DisposableEffect(filterActive) {
                onDispose {
                    if (filterActive) {
                        filterViewRef.set(null)
                        // 读 currentPlayer 而不是捕 player：播放器可能已经被重建过
                        currentPlayer.clearVideoSurface()
                        currentPlayer.setVideoTextureView(textureView)
                    }
                }
            }
            // 退出 VR：必须把输出面切回 TextureView。GL 视图销毁时它持有的 Surface
            // 一并失效，不切回去画面直接变黑（解码照跑，只是没有输出面了）。
            //
            // ⚠️ key 必须用 `inVr`（布尔），**不能直接用 `vrMode`**：
            //    DisposableEffect 换 key 时会拿**旧值**跑 onDispose。用 vrMode 当 key 的话，
            //    从「VR180 左右」切到「360 左右」这种**仍在 VR 内**的变更也会触发 onDispose，
            //    而旧值非空 ⇒ 它会误判成"要退出 VR"，把输出面切回 TextureView 并清空 vrViewRef。
            //    此时 GL 视图的实例身份没变、AndroidView 的 factory 不会重跑，
            //    `onSurfaceReady` 再也不会触发 ⇒ 视频流断掉、画面冻在最后一帧（表现为"卡死"）。
            //    用布尔当 key，只有真正进出 VR 才会触发。
            val inVr = vrMode != null
            DisposableEffect(inVr) {
                onDispose {
                    if (inVr) {
                        vrViewRef.set(null)
                        // 读 currentPlayer 而不是捕 player：播放器可能已经被重建过
                        // （切换软/硬解），要切的是当前那个实例的输出面
                        currentPlayer.clearVideoSurface()
                        currentPlayer.setVideoTextureView(textureView)
                    }
                }
            }
            // ---- 视频与外挂字幕同组：同尺寸、同 graphicsLayer 旋转——
            //      字幕锚定在画面底部，随画面一起旋转；字号不随视图尺寸缩放 ----
            // 字幕字号 / 垂直位置：设置页可调，实时生效
            val subtitleTextSize by container.playerPrefs.subtitleTextSize
                .collectAsState(initial = 18f)
            val subtitleBottomPercent by container.playerPrefs.subtitleBottomPercent
                .collectAsState(initial = 0)
            val subtitleView = remember {
                androidx.media3.ui.SubtitleView(context).apply {
                    setStyle(
                        CaptionStyleCompat(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            android.graphics.Color.BLACK,
                            null,
                        ),
                    )
                    setApplyEmbeddedStyles(false)
                    // ★ 底部内缩归零：外挂/本地字幕（SRT 转的 cue 不带行位置）默认吃
                    //   media3 的 8% 底部内缩，贴底时字幕悬空在画面底上方一大截
                    //   （「贴底不是真正的贴底」的主因）；115 官方字幕带行位置、
                    //   本来就不吃这个参数，不受影响
                    setBottomPaddingFraction(0f)
                }
            }
            DisposableEffect(subtitleView, player) {
                val cueListener = object : Player.Listener {
                    override fun onCues(cues: List<Cue>) {
                        // ★ 抹掉 cue 自带的行位置：115 官方字幕带 line，会把字幕钉在
                        //   画面底上方（「贴底不是真正的贴底」），且完全无视底部内缩参数。
                        //   行位置清掉后统一按「贴画面底」渲染，垂直位置只由整层
                        //   translationY（设置里的「底部位置」滑块）决定——与字幕格式无关。
                        subtitleView.setCues(
                            cues.map {
                                it.buildUpon().setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).build()
                            },
                        )
                    }
                }
                player.addListener(cueListener)
                onDispose { player.removeListener(cueListener) }
            }
            // 把渲染视图透出给截图用（只透引用，视图实例仍归这里创建/销毁，见 FrameRefs 注释）
            DisposableEffect(textureView, subtitleView) {
                frameRefs.texture = textureView
                frameRefs.subtitle = subtitleView
                onDispose {
                    // 横竖屏切换会换一套视图，只有还指向自己时才清（防旧实例的
                    // onDispose 把新实例登记好的引用清掉）
                    if (frameRefs.texture === textureView) frameRefs.texture = null
                    if (frameRefs.subtitle === subtitleView) frameRefs.subtitle = null
                }
            }
            if (vrMode == null) {
                // 滤镜模式下面板摆的是**旋转后**的尺寸：GLSurfaceView 是 SurfaceView 子类，
                // 内容由 SurfaceFlinger 合成，外层 graphicsLayer 的旋转对它不生效，
                // 旋转改由着色器承担（与 VR 同一条思路）。屏幕上的观感与 TextureView 那条路一致。
                val boxW = if (filterActive && rotated) surfaceH else surfaceW
                val boxH = if (filterActive && rotated) surfaceW else surfaceH
                Box(
                    Modifier
                        .align(Alignment.Center)
                        // 必须用 requiredSize 而非 size：旋转 90/270 时按帧比例算出的布局尺寸是
                        // 转置的（1080×2370 的竖屏片在 2560×1600 屏上要 1167×2560），size() 会被
                        // 父约束直接夹到 1600 高，布局比例随之从 0.46 变成 0.73，TextureView 把画面
                        // 拉伸填满 → 旋转后画面形变。requiredSize 允许子节点超出父约束并居中。
                        .requiredSize(
                            with(vsDensity) { boxW.toDp() },
                            with(vsDensity) { boxH.toDp() },
                        )
                        .onSizeChanged {
                            // 双指平移按**屏幕上看到的**画面尺寸夹范围：画面旋转 90/270 时
                            // Box 的布局尺寸是转置前的，而 translationX/Y 是屏幕方向（不随 rotationZ 转）
                            val visW = if (rotated) it.height else it.width
                            val visH = if (rotated) it.width else it.height
                            videoZoom.updateViewport(Size(visW.toFloat(), visH.toFloat()))
                        }
                        .then(
                            if (filterActive) Modifier
                            else Modifier.graphicsLayer {
                                rotationZ = videoRotation.toFloat()
                                // 双指缩放/拖动：TextureView 参与 View 变换，这里真的生效
                                scaleX = videoZoom.scale
                                scaleY = videoZoom.scale
                                translationX = videoZoom.panX
                                translationY = videoZoom.panY
                            },
                        ),
                ) {
                    if (filterActive) {
                        // ---- 滤镜模式：画面交给 GL 着色器调色 ----
                        AndroidView(
                            factory = { ctx ->
                                FilterViewportView(ctx).also { v ->
                                    filterViewRef.set(v)
                                    // 同 VR：必须挂到**当时**那个播放器实例上（实例会被重建）
                                    v.onSurfaceReady = { s -> currentPlayer.setVideoSurface(s) }
                                    // 着色器建不起来（驱动异常）：置位后 filterActive 变 false，
                                    // 这个视图连同它的输出面在下面的 DisposableEffect 里一起收掉，
                                    // 并自动回到 TextureView 路径 —— 否则用户看到的是"开了滤镜全黑"
                                    v.onGlFailed = {
                                        filterGlFailed = true
                                        toast("滤镜不可用（着色器初始化失败），已回到原画面")
                                    }
                                }
                            },
                            update = { v ->
                                v.updateParams(filterParams)
                                v.updateGeometry(
                                    vsVideoSize.width, vsVideoSize.height, videoRotation,
                                )
                                v.updateSplit(if (filterCompare) 0.5f else -1f)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        AndroidView(factory = { _ -> textureView }, modifier = Modifier.fillMaxSize())
                    }
                    // 弹幕（实验室）：挂在画面之上、字幕之下，高度 = 弹幕面板里
                    // 「显示区域」的比例。View 本身不可点，触摸穿到手势层。
                    if (danmuActive) {
                        DanmakuOverlay(
                            comments = danmuComments,
                            // 直接问播放器，别读 positionMs：那会让弹幕层每 250ms 重组一轮
                            startPosMs = { player.currentPosition.coerceAtLeast(0L) },
                            playing = isPlaying && !rebuffering,
                            speed = currentSpeed,
                            viewRef = danmuViewRef,
                            textSizeSp = danmuTuning.textSize,
                            opacity = danmuTuning.opacity,
                            scrollFactor = danmuTuning.scroll,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(danmuTuning.area / 100f),
                        )
                    }
                    AndroidView(
                        factory = { _ -> subtitleView },
                        update = { sv ->
                            sv.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, subtitleTextSize)
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxSize()
                            // 垂直位置：整幅字幕层随画面高度按百分比上移。不用 SubtitleView 的
                            // bottomPaddingFraction——该参数只在 cue 未自带行位置（Cue.line 为
                            // DIMEN_UNSET）时生效，115 官方字幕带行位置时会被完全忽略（实测拉滑块
                            // 字幕纹丝不动）；整层位移与字幕格式、行位置无关。
                            // 用 boxH 而不是 surfaceH：滤镜模式下盒子是旋转后的尺寸，两者不等
                            .graphicsLayer { translationY = -boxH * subtitleBottomPercent / 100f },
                    )
                }
            } else {
                // VR：视窗满屏，字幕直接贴底叠一层，不参与旋转也不做等比适配
                AndroidView(
                    factory = { _ -> subtitleView },
                    update = { sv ->
                        sv.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, subtitleTextSize)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxSize()
                        .graphicsLayer { translationY = -vsH * subtitleBottomPercent / 100f },
                )
            }
            // 缓冲动效：叠在画面上但**不拦手势**（没有 clickable，事件照旧穿透到手势层），
            // 锁屏时也保留——画面停住时用户最需要知道"是在缓冲还是卡死了"
            androidx.compose.animation.AnimatedVisibility(
                visible = showBuffering,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BufferingPill() }
            }
            // VR 手势层：只在 VR 模式生效，与下面那套普通手势**互斥**（见两边的 enabled 条件）。
            // 互斥掉的是亮度/音量/横滑快进那套——它们和"横拖转视角、捏合调视场角"直接打架；
            // 双击没有位移，两套不冲突，所以在 VR 里**保留**，并且走与普通模式同一份
            // applyDoubleTapZone（左退 / 中暂停 / 右进），行为完全一致。
            if (vrMode != null) {
                VrGestureLayer(
                    modifier = Modifier.fillMaxSize(),
                    // 与普通手势层同样受防误触锁约束：锁定态下拖动/捏合/点击一概不响应
                    // （锁按钮在更上层，仍然可点解锁）
                    enabled = !screenLocked,
                    state = vrState,
                    onViewChanged = { pushVrParams() },
                    onToggleController = {
                        if (controlRowVisible) {
                            controlRowVisible = false
                            controlRowUntil = 0L
                        } else {
                            pulseControlRow()
                        }
                    },
                    onDoubleTap = { xRatio ->
                        applyDoubleTapZone(player, doubleTapConfig, xRatio) { side, label ->
                            // 双击快进/退只出水波纹，不弹控制排——与横滑快进/退保持一致
                            pulseDoubleTapFx(side, label)
                        }
                    },
                    onHud = { vrHudText = it },
                )
            }
            // 手势层：锁定时整体禁用（单击/双击/长按/垂直音量亮度/横向 seek 全部拦截）。
            // **VR 模式下同样整体禁用**：此时画面是实时反投影的视窗，横拖要转视角、
            // 竖拖要抬低头，会和"横滑快进 / 左半屏调亮度 / 右半屏调音量"直接打架——
            // 两套同时生效的结果是拖动时亮度乱跳、进度条跟着乱 seek。
            // （VR 下的双击三区不在这里，由上面的 VrGestureLayer 走同一份实现）
            PlayerGestureOverlay(
                modifier = Modifier.fillMaxSize(),
                enabled = !screenLocked && vrMode == null,
                player = player,
                zoom = videoZoom,
                // 滤镜走 GLSurfaceView（SurfaceView 子类），graphicsLayer 对它不生效：
                // 只把双指手势吃掉，别让单指逻辑误判成快进
                zoomEnabled = !filterActive,
                config = doubleTapConfig,
                longPressSpeed = prefs.speedBoost,
                onSpeedChange = { s -> currentSpeed = s },
                onToggleController = {
                    // 自带控制条已停用：单击切换右下角控制排的显隐
                    if (controlRowVisible) {
                        controlRowVisible = false
                        controlRowUntil = 0L
                    } else {
                        pulseControlRow()
                    }
                },
                onSeekPreview = { target, delta, boosting ->
                    seekPreviewTarget = target
                    seekPreviewDur = player.duration.coerceAtLeast(0L)
                    seekPreviewDelta = delta
                    seekPreviewBoost = boosting
                },
                onSeekCommit = { target ->
                    if (player.isCurrentMediaItemSeekable) {
                        seekToWithCacheHint(target)
                    } else {
                        notifySeekUnsupported()
                    }
                    seekPreviewTarget = null
                },
                onSeekPreviewCancel = { seekPreviewTarget = null },
                onBrightness = { v ->
                    pulseControlRow()
                    setGestureHud(1, "亮度 ${(v * 100).toInt()}%", v)
                    brightnessToSave = v
                },
                onVolume = { cur, max ->
                    pulseControlRow()
                    setGestureHud(-1, "音量 ${cur * 100 / max}%", cur / max.toFloat())
                },
                onSpeedHud = { text ->
                    pulseControlRow()
                    speedCapsule = text
                },
                onDoubleTapFx = { side, label ->
                    // 双击快进/退只出水波纹，不弹控制排：和横滑快进/退一样，
                    // 画面别被底部控制键和进度条挡住（弹控制排还会让进度条变可交互，
                    // 落在底部的下一击会被它吃掉）
                    pulseDoubleTapFx(side, label)
                },
            )
            // ---- 屏幕防误触锁（模块 A）----
            if (screenLocked) {
                // 全屏唤醒层：吞掉一切点击，只负责把锁按钮唤醒到全透明度。
                // 手势层已整体禁用，这里再兜一层，保证锁定态下画面绝对静默。
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { lockWakeAt = System.currentTimeMillis() },
                )
            }
            // 左侧竖排：截图（上）+ 锁屏（下），与右侧「VR / 复位」竖排对称。
            // 锁定态下截图键淡出，但**槽位常驻**：不常驻的话锁键会随它显隐上下跳。
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 18.dp),
            ) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(
                        // 贴底的面板（滤镜/弹幕）开着时让位：面板贴底且很高，横屏下正好盖住这列
                        visible = controlRowVisible && !screenLocked && !sideColumnsHidden,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(200)),
                    ) {
                        CircleIconButton(
                            icon = Icons.Outlined.PhotoCamera,
                            description = "截图",
                            // 长按 = 设为预览图（截当前画面、上传到视频目录，见 takeScreenshotAsPreview）
                            onLongClick = { takeScreenshotAsPreview() },
                            onClick = {
                                // API 28 及以下存公共相册要先拿写权限；拿到/拒绝都继续截
                                if (needsLegacyWritePermission(context)) {
                                    pendingShot = true
                                    legacyWritePerm.launch(
                                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                    )
                                } else {
                                    takeScreenshot()
                                }
                            },
                        )
                    }
                }
                // 与右侧「VR / 复位」同间距，两列竖排视觉上对称
                Spacer(Modifier.height(12.dp))
                androidx.compose.animation.AnimatedVisibility(
                    // 锁定态恒可见（那是唯一的解锁入口）；其余情况在贴底面板打开时让位
                    visible = screenLocked || (controlRowVisible && !sideColumnsHidden),
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(200)),
                ) {
                    Surface(
                        color = Color.Black.copy(
                            alpha = if (screenLocked && lockDimmed) 0.25f else 0.55f,
                        ),
                        shape = CircleShape,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (screenLocked) unlockScreen() else {
                                        lockScreen()
                                        // 锁定 = 要一块干净画面：贴底的面板跟着收起
                                        filterMenuOpen = false
                                        danmuMenuOpen = false
                                        castMenuOpen = false
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (screenLocked) Icons.Filled.Lock else Icons.Outlined.LockOpen,
                                contentDescription = if (screenLocked) "解锁屏幕" else "锁定屏幕",
                                tint = Color.White.copy(
                                    alpha = if (screenLocked && lockDimmed) 0.5f else 1f,
                                ),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            // 右侧竖排：VR 开关（识别到 VR 素材才出现）+ 旋转/复位。
            // VR 模式下这个位置变成「复位视角」：视窗本来就满屏，画面旋转对 VR 没意义，
            // 而陀螺仪无磁力计必然缓慢漂移，恰恰最需要一个快速回正的入口。
            // 贴底的面板开着时整列让位（面板自己带收起键）—— 面板贴底且很高，
            // 横屏下正好盖住这列，留着就是被面板压在下面的"影子按钮"。
            androidx.compose.animation.AnimatedVisibility(
                visible = controlRowVisible && !screenLocked && !sideColumnsHidden,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(end = 18.dp),
                    ) {
                        // 滤镜键（实验室）：只在设置页开了「视频滤镜」时出现，VR 模式下藏起来
                        // —— VR 视窗自己就是一套 GL 管线，滤镜在那条路上不生效，
                        // 留一个点了没反应的按钮比藏起来更糟
                        if (prefs.labFilterEnabled && vrMode == null) {
                            CircleIconButton(
                                icon = Icons.Outlined.PhotoFilter,
                                description = "视频滤镜",
                                color = if (filterActive) VrActiveColor
                                else Color.Black.copy(alpha = 0.55f),
                                onClick = {
                                    filterMenuOpen = !filterMenuOpen
                                    // 三个面板都挂在控制排顶部，同时开就叠在一起了
                                    if (filterMenuOpen) {
                                        vrMenuOpen = false
                                        danmuMenuOpen = false
                                        castMenuOpen = false
                                    }
                                    pulseControlRow()
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        // VR 键**常驻**（不再只在识别到 VR 素材时出现）。
                        // 自动识别必然有猜不到的情况——宽高比 2 既可能是 VR180 左右、
                        // 也可能是 360 单目，还有带黑边/非标裁剪的素材。
                        // 按钮一旦隐藏，手动兜底这条路就断了，用户只能干看着。
                        Surface(
                            color = if (vrMode != null) VrActiveColor
                            else Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        vrMenuOpen = !vrMenuOpen
                                        // 与另两个面板互斥（同挂在控制排顶部）
                                        if (vrMenuOpen) {
                                            filterMenuOpen = false
                                            danmuMenuOpen = false
                                            castMenuOpen = false
                                        }
                                        pulseControlRow()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.PanoramaPhotosphere,
                                    contentDescription = "VR 视角",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        // 间距必须放在两个 Surface **之间**：写在 Surface 里会被它的
                        // Box 直接叠在按钮上（Surface 的内容是叠放而非竖排），两个圆钮
                        // 就贴在一起了——这正是"VR 键和复位键连到一起"的原因。
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (vrMode != null) {
                                            vrState.resetView()
                                            vrGyro.recenter()
                                            pushVrParams()
                                            setIndicator("视角已复位")
                                        } else {
                                            videoRotation = (videoRotation + 90) % 360
                                            setIndicator("画面旋转 ${videoRotation}°")
                                        }
                                        pulseControlRow()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (vrMode != null) Icons.Outlined.MyLocation
                                    else Icons.Outlined.ScreenRotation,
                                    contentDescription = if (vrMode != null) "复位视角" else "画面旋转 90°",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        // 投屏键：非 VR 才出现。投屏中这里不显示 —— 底部控制条已经接管，
                        // 同一时刻也只投一台设备。
                        if (vrMode == null && !castCasting && !castConnecting) {
                            Spacer(Modifier.height(12.dp))
                            CircleIconButton(
                                icon = Icons.Outlined.Cast,
                                description = "投屏",
                                color = if (castMenuOpen) VrActiveColor
                                else Color.Black.copy(alpha = 0.55f),
                                onClick = {
                                    castMenuOpen = !castMenuOpen
                                    if (castMenuOpen) {
                                        vrMenuOpen = false
                                        filterMenuOpen = false
                                        danmuMenuOpen = false
                                        scanCastDevices()
                                    }
                                    pulseControlRow()
                                },
                            )
                        }
                        // 画面还原：双指放大过才出现（单击唤出控制排时跟这一列一起显隐）
                        if (zoomActive && vrMode == null) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                color = Color.Black.copy(alpha = 0.55f),
                                shape = CircleShape,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            resetZoomAnimated()
                                            pulseControlRow()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Outlined.FitScreen,
                                        contentDescription = "画面还原",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 亮度 HUD：手势在左侧，指示条反向显示在右侧
            if (gestureHudSide == 1 && gestureHudText != null) {
                GestureHudSide(
                    icon = Icons.Outlined.LightMode,
                    label = gestureHudText!!,
                    progress = gestureHudProgress ?: 0f,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 40.dp),
                )
            }
            // 音量 HUD：手势在右侧，指示条反向显示在左侧
            if (gestureHudSide == -1 && gestureHudText != null) {
                GestureHudSide(
                    icon = Icons.Outlined.VolumeUp,
                    label = gestureHudText!!,
                    progress = gestureHudProgress ?: 0f,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 40.dp),
                )
            }
            // 双击水波纹 + 步长反馈
            dtFx?.let { fx -> DoubleTapFxOverlay(fx, Modifier.fillMaxSize()) }
            // 长按倍速胶囊（顶部居中）
            speedCapsule?.let { text ->
                SpeedCapsuleHud(
                    text,
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 60.dp),
                )
            }
            // VR 手势提示（顶部居中，比倍速胶囊低一点避免重叠）
            if (vrMode != null) {
                VrHud(
                    vrHudText,
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 108.dp),
                )
            }
            // 进度预览（居中，抬手才真正 seek）
            if (seekPreviewTarget != null) {
                SeekPreviewOverlay(
                    targetMs = seekPreviewTarget!!,
                    durMs = seekPreviewDur,
                    deltaSec = seekPreviewDelta,
                    boosting = seekPreviewBoost,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            // 控制栏：形态 A 交互式进度条 + 按钮排；单击唤出，4 秒无操作整体淡出
            // 投屏时整排让位：本地播放是暂停的，进度条/画质/选集都在操作一个"不发声的播放器"，
            // 底部改由 CastControlBar 接管（播放/暂停发给电视）
            AnimatedVisibility(
                visible = controlRowVisible && !screenLocked && !castCasting && !castConnecting,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    // VR 模式菜单：挂在控制排顶部（贴底居中）。此前它挂在右侧圆钮旁、
                    // 整排横在画面正中，非常突兀；贴底之后与进度条/按钮排同生共死，
                    // 4 秒淡出行为完全一致，也不遮画面中心。
                    AnimatedVisibility(
                        visible = vrMenuOpen,
                        enter = fadeIn(tween(140)) + expandVertically(tween(140)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        VrModeMenu(
                            current = vrMode,
                            onDismiss = { vrMenuOpen = false },
                            autoMode = vrStoredMode.isNullOrEmpty(),
                            rightEye = vrStoredEye,
                            gyroOn = vrGyroOn,
                            gyroAvailable = vrGyro.available,
                            panniniD = vrPanniniUi,
                            windowMode = vrWindow,
                            showWindowOptions = !landscape,
                            onAuto = {
                                // 清掉"用户手动改过"的标记，并把偏好置空 ⇒ 交回自动识别
                                vrTouchedFor = null
                                vrMode = null
                                scope.launch { container.playerPrefs.setVrMode("") }
                                pulseControlRow()
                            },
                            onPannini = { d ->
                                vrTouchedFor = itemKey
                                vrPanniniUi = d
                                vrState.setPannini(d)
                                pushVrParams()
                                // 滑杆拖一下控制排就续命一次，否则拖到一半整排淡出
                                pulseControlRow()
                            },
                            onPanniniCommit = { d ->
                                scope.launch { container.playerPrefs.setVrPanniniD(d) }
                            },
                            onWindow = { w ->
                                vrWindow = w
                                scope.launch { container.playerPrefs.setVrWindow(w.name) }
                                // 视窗尺寸变化会让 GL 面 resize（走 onSurfaceChanged
                                // → requestRender），投影参数不用重推；这里续命只是
                                // 为了让用户点完档位控制排别立刻淡出
                                pulseControlRow()
                            },
                            onPick = { m ->
                                vrTouchedFor = itemKey
                                vrMode = m
                                m?.let { vrState.mode = it }
                                vrState.resetForNewMode()
                                scope.launch { container.playerPrefs.setVrMode(m?.name ?: VR_MODE_OFF) }
                                pushVrParams()
                                pulseControlRow()
                            },
                            onToggleEye = {
                                vrTouchedFor = itemKey
                                val v = !vrStoredEye
                                vrState.rightEye = v
                                scope.launch { container.playerPrefs.setVrRightEye(v) }
                                pushVrParams()
                                pulseControlRow()
                            },
                            onToggleGyro = {
                                vrTouchedFor = itemKey
                                val v = !vrGyroOn
                                vrGyroOn = v
                                vrState.gyroEnabled = v
                                if (v) vrGyro.recenter()
                                scope.launch { container.playerPrefs.setVrGyro(v) }
                                pushVrParams()
                                pulseControlRow()
                            },
                            onRecenter = {
                                vrState.resetView()
                                vrGyro.recenter()
                                pushVrParams()
                                pulseControlRow()
                            },
                            modifier = Modifier,
                        )
                    }
                    // 滤镜面板（实验室）：与 VR 菜单同一个位置、同一套交互 ——
                    // 贴底挂在控制排顶部，跟进度条/按钮排同生共死，4 秒淡出一致。
                    AnimatedVisibility(
                        visible = filterMenuOpen,
                        enter = fadeIn(tween(140)) + expandVertically(tween(140)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        // 命中判定：先比内置预设，没中再比自定义模板 —— 两边参数可能一样
                        //（用户照着内置存了个一模一样的），高亮给先命中的一方就够
                        val builtinPresetIndex = FilterPresets.indexOf(filterParams)
                        val customPresetIndex = if (builtinPresetIndex < 0) {
                            customFilterPresets.indexOfFirst {
                                FilterParams.fromPrefString(it.params) == filterParams
                            }
                        } else -1
                        FilterMenu(
                            params = filterParams,
                            presetIndex = builtinPresetIndex,
                            customPresets = customFilterPresets,
                            selectedCustomIndex = customPresetIndex,
                            canSaveTemplate = !filterParams.isNeutral(),
                            onSaveTemplate = {
                                showFilterSaveDialog = true
                                pulseControlRow()
                            },
                            onPickCustom = { i ->
                                filterParams = FilterParams.fromPrefString(customFilterPresets[i].params)
                                pushFilterState()
                                persistFilterParams()
                                pulseControlRow()
                            },
                            onDeleteCustom = { i ->
                                val removed = customFilterPresets[i]
                                customFilterPresets = customFilterPresets.filterIndexed { idx, _ -> idx != i }
                                persistCustomFilterPresets()
                                toast("已删除模板「${removed.name}」")
                                pulseControlRow()
                            },
                            compareOn = filterCompare,
                            compareAvailable = filterActive,
                            onToggleCompare = {
                                filterCompare = !filterCompare
                                pushFilterState()
                                pulseControlRow()
                            },
                            onDismiss = { filterMenuOpen = false },
                            onPickPreset = { i ->
                                val p = FilterPresets.all[i].params.copy()
                                filterParams = p
                                pushFilterState()
                                persistFilterParams()
                                pulseControlRow()
                            },
                            onParam = { p ->
                                filterParams = p
                                pushFilterState()
                                // 滑杆拖一下控制排就续命一次，否则拖到一半整排淡出
                                pulseControlRow()
                            },
                            // 抬手才落盘：拖动过程中每帧写一次 DataStore 纯属浪费
                            onParamCommit = { persistFilterParams() },
                            modifier = Modifier,
                        )
                    }
                    // 弹幕面板（实验室）：与 VR 菜单/滤镜面板同一个位置、同一套交互 ——
                    // 贴底挂在控制排顶部，跟进度条/按钮排同生共死，4 秒淡出一致。
                    AnimatedVisibility(
                        visible = danmuMenuOpen,
                        enter = fadeIn(tween(140)) + expandVertically(tween(140)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        DanmuMenu(
                            tuning = danmuTuning,
                            statusText = danmuStatusText,
                            displayOn = danmuOn,
                            blockCount = danmuBlockCount,
                            onTuning = { t ->
                                danmuTuning = t
                                // 拖一下滑块/点一下档位控制排就续命一次，否则调一半整排淡出
                                pulseControlRow()
                            },
                            onTuningCommit = { persistDanmuTuning() },
                            onToggleDisplay = {
                                danmuOn = !danmuOn
                                setIndicator(if (danmuOn) "弹幕已开启" else "弹幕已关闭")
                                pulseControlRow()
                            },
                            onRematch = {
                                showDanmuMatch = true
                                pulseControlRow()
                            },
                            onEditBlocklist = {
                                showDanmuBlockEdit = true
                                pulseControlRow()
                            },
                            onEditApi = {
                                showDanmuApiEdit = true
                                pulseControlRow()
                            },
                            onDismiss = { danmuMenuOpen = false },
                            modifier = Modifier,
                        )
                    }
                    // 投屏面板：与 VR/滤镜/弹幕同一个位置、同一套交互
                    AnimatedVisibility(
                        visible = castMenuOpen && !castCasting && !castConnecting,
                        enter = fadeIn(tween(140)) + expandVertically(tween(140)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        CastMenu(
                            devices = castDevices,
                            scanning = castScanning,
                            error = castError,
                            onPick = { d -> startCasting(d) },
                            onRescan = {
                                scanCastDevices()
                                pulseControlRow()
                            },
                            onDismiss = {
                                castMenuOpen = false
                                pulseControlRow()
                            },
                        )
                    }
                    // 状态行（时长 / 当前画质 / 缓存 / 解码方式）：挂在控制排上方。
                    // 原先这行挂在根 Box 的默认 TopStart 位置，横屏下被顶栏和画面盖住、
                    // 实际从来看不到，挪到最容易看见的进度条上方。
                    if ((data?.playLong ?: 0) > 0) {
                        Text(
                            // 各段单独拼接：`"a" + if (x) "b" else "c" + if (y) ...` 会被解析成
                            // else 分支吞掉后半段，多一个条件就会静默丢内容
                            buildString {
                                append("时长 ${Format.duration(data!!.playLong)}")
                                append(" · 当前 ${labelOf(currentDef)}")
                                append(if (prefs.cacheEnabled) " · 缓存开" else " · 缓存关")
                                append(if (prefs.softwareDecode) " · 软解" else " · 硬解")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp),
                        )
                    }
                    InteractiveSeekBar(
                        position = positionState,
                        duration = durationState,
                        buffered = bufferedState,
                        cachedRangesMs = prefetchState.rangesMs,
                        onSeekStart = {
                            // 拖拽期间冻结进度轮询，并暂停 4 秒自动淡出倒计时
                            isDraggingSeek = true
                            controlRowUntil = 0L
                        },
                        onSeekFinished = { target ->
                            // 抬手才提交唯一一次 seekTo，随后重新开始 4 秒倒计时
                            if (!player.isCurrentMediaItemSeekable) {
                                notifySeekUnsupported()
                                isDraggingSeek = false
                                pulseControlRow()
                            } else {
                                seekToWithCacheHint(target)
                                positionMs = target
                                isDraggingSeek = false
                                pulseControlRow()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        // 左：上一集/下一集；右：播放控制群。两组靠 Spacer(weight) 分居两端，共用同一水平基线
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 播放模式切换：顺序(repeat) → 单片循环(repeat_one) → 随机(shuffle)
                                IconButton(onClick = {
                                    playMode = when (playMode) {
                                        PlayMode.SEQUENTIAL -> PlayMode.REPEAT_ONE
                                        PlayMode.REPEAT_ONE -> PlayMode.SHUFFLE
                                        PlayMode.SHUFFLE -> PlayMode.SEQUENTIAL
                                    }
                                    setIndicator(playMode.label)
                                    pulseControlRow()
                                }) {
                                    Icon(
                                        when (playMode) {
                                            PlayMode.SEQUENTIAL -> Icons.Outlined.Repeat
                                            PlayMode.REPEAT_ONE -> Icons.Outlined.RepeatOne
                                            PlayMode.SHUFFLE -> Icons.Outlined.Shuffle
                                        },
                                        contentDescription = "播放模式：${playMode.label}",
                                        tint = if (playMode == PlayMode.SEQUENTIAL) Color.White.copy(alpha = 0.75f)
                                        else Color(0xFFFFC107),
                                    )
                                }
                                EpisodeButton(
                                    icon = Icons.Outlined.SkipPrevious,
                                    description = "上一集",
                                    enabled = playQueue.isNotEmpty() && currentIndex > 0,
                                    onClick = { switchEpisode(-1) },
                                )
                                Spacer(Modifier.width(16.dp))
                                EpisodeButton(
                                    icon = Icons.Outlined.SkipNext,
                                    description = "下一集",
                                    enabled = playQueue.isNotEmpty() && currentIndex < playQueue.lastIndex,
                                    onClick = { switchEpisode(1) },
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(
                            color = Color.Black.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = {
                                    if (player.isPlaying) player.pause() else player.play()
                                }) {
                                    Icon(
                                        if (player.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                        "播放/暂停",
                                        tint = Color.White,
                                    )
                                }
                                // 画质：始终显示（单档片源也让用户知道当前画质，点开可确认档位）
                                if (data != null) {
                                    Box {
                                        TextButton(onClick = { qualityMenuOpen = true }) {
                                            Text(
                                                labelOf(currentDef),
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                        DropdownMenu(expanded = qualityMenuOpen, onDismissRequest = { qualityMenuOpen = false }) {
                                            data?.videoUrls?.forEach { entry ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            labelOf(entry.definition) +
                                                                if (entry.definition == currentDef) " ✓" else "",
                                                        )
                                                    },
                                                    onClick = {
                                                        qualityMenuOpen = false
                                                        switchQuality(entry.definition)
                                                    },
                                                )
                                            }
                                            // 原盘：不走 115 转码，直接用下载直链播原始文件。
                                            // 画质上限最高（保留全部音轨/字幕轨），但没有自适应码率、带宽占用高。
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "原盘" +
                                                            if (currentDef == DEF_ORIGINAL_FILE) " ✓" else "",
                                                    )
                                                },
                                                onClick = {
                                                    qualityMenuOpen = false
                                                    switchQuality(DEF_ORIGINAL_FILE)
                                                },
                                            )
                                        }
                                    }
                                }
                                // 音轨
                                if ((data?.multitrackList?.size ?: 0) > 1) {
                                    Box {
                                        TextButton(onClick = { audioMenuOpen = true }) {
                                            Text(
                                                "音轨",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                        DropdownMenu(expanded = audioMenuOpen, onDismissRequest = { audioMenuOpen = false }) {
                                            DropdownMenuItem(
                                                text = { Text("默认音轨" + if (currentAudio == -1) " ✓" else "") },
                                                onClick = {
                                                    audioMenuOpen = false
                                                    switchAudio(-1)
                                                },
                                            )
                                            data?.multitrackList?.forEachIndexed { i, title ->
                                                DropdownMenuItem(
                                                    text = { Text("音轨${i + 1}：$title" + if (currentAudio == i) " ✓" else "") },
                                                    onClick = {
                                                        audioMenuOpen = false
                                                        switchAudio(i)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                // 字幕图标四态：关(斜线/半透) / 115官方(白) /
                                // 外挂在线(白+蓝点) / 开着但没字幕(灰+感叹号角标)。
                                val subtitleIconState = when {
                                    !subsEnabled -> SubtitleIconState.OFF
                                    !useSubs -> SubtitleIconState.NONE
                                    subtitles.isNotEmpty() ||
                                        (onlineSubs.isNotEmpty() && subOrigin == SubOrigin.OFFICIAL) ->
                                        SubtitleIconState.OFFICIAL
                                    onlineSubs.isNotEmpty() -> SubtitleIconState.EXTERNAL
                                    else -> SubtitleIconState.NONE
                                }
                                @Composable
                                fun SubtitleIcon() {
                                    Box {
                                        when (subtitleIconState) {
                                            SubtitleIconState.OFF -> Icon(
                                                Icons.Outlined.SubtitlesOff,
                                                "字幕已关闭",
                                                tint = Color.White.copy(alpha = 0.55f),
                                            )
                                            SubtitleIconState.OFFICIAL -> Icon(
                                                Icons.Outlined.Subtitles,
                                                "115 官方字幕",
                                                tint = Color.White,
                                            )
                                            SubtitleIconState.EXTERNAL -> {
                                                Icon(
                                                    Icons.Outlined.Subtitles,
                                                    "在线/外挂字幕",
                                                    tint = Color.White,
                                                )
                                                // 右上角蓝点 = 不是 115 原生那一路
                                                Box(
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(8.dp)
                                                        .background(Color(0xFF4FC3F7), CircleShape),
                                                )
                                            }
                                            SubtitleIconState.NONE -> {
                                                Icon(
                                                    Icons.Outlined.Subtitles,
                                                    "字幕已开启但没有字幕文件",
                                                    tint = Color.White.copy(alpha = 0.55f),
                                                )
                                                // 右下角感叹号 = 开关开着，只是没内容可显示
                                                Box(
                                                    Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .size(11.dp)
                                                        .background(Color(0xFFFF8A65), CircleShape),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        "!",
                                                        color = Color.Black,
                                                        fontSize = 8.sp,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                // 字幕：当前来源 / 加载本地字幕 / 搜索在线字幕 / 显示开关 / 时间轴微调
                                Box {
                                    IconButton(onClick = {
                                        subsMenuOpen = true
                                        // 打开前先续命一次：万一上一轮倒计时正卡在切帧间隙，
                                        // 这里立刻把控制排点亮，避免菜单刚弹出就被旧定时器带走。
                                        pulseControlRow()
                                    }) {
                                        SubtitleIcon()
                                    }
                                    DropdownMenu(expanded = subsMenuOpen, onDismissRequest = { subsMenuOpen = false }) {
                                        // 当前挂在播放器上的是哪一路字幕（纯信息行，不做成菜单项：
                                        // 它没动作，做成可点项反而让人以为能点）
                                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                            Text(
                                                "当前字幕",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                currentSubDesc + if (subsEnabled) "" else "（显示已关闭）",
                                                style = MaterialTheme.typography.bodyMedium,
                                                // 文案在第一次点 ±0.5s 后会从「115 官方字幕」变成
                                                // 「本地字幕副本 · 长文件名」。不锁一行的话文案换行会把
                                                // 整个贴底菜单顶高，±0.5s 的落点同样会漂。
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("加载本地字幕…") },
                                            onClick = {
                                                subsMenuOpen = false
                                                // 不过滤 mime：不少文件管理器把 .srt/.ass 报成
                                                // application/octet-stream，过滤了会直接选不中
                                                localSubPicker.launch(arrayOf("*/*"))
                                            },
                                        )
                                        // 在线字幕搜索是按 pick_code 去 115 搜的，本地源没有这个身份，
                                        // 留着点了必然失败，干脆不显示（显示开关仍然保留）
                                        if (localUri == null) {
                                            DropdownMenuItem(
                                                text = { Text("搜索在线字幕…") },
                                                onClick = {
                                                    subsMenuOpen = false
                                                    onSubSearch()
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(if (subsEnabled) "显示字幕 ✓" else "显示字幕（关）") },
                                            onClick = {
                                                subsMenuOpen = false
                                                setSubsEnabled(!subsEnabled)
                                            },
                                        )
                                        // 🚨 这一行必须常驻（无外挂时灰显）：点第一次 ±0.5s 会把官方字幕
                                        // 转成"外挂本地副本"，onlineSubs 从空变非空。若这时才插入这一行，
                                        // 贴底锚定的菜单会瞬间长高一行、把 ±0.5s 顶走，连续点第二下就点空/点错
                                        // —— 这正是上次"归零行常驻"之后仍然「微调失效」的残留原因。
                                        DropdownMenuItem(
                                            text = { Text("卸下外挂字幕，还原 115 官方") },
                                            onClick = {
                                                subsMenuOpen = false
                                                restoreOfficialSubs()
                                            },
                                            enabled = onlineSubs.isNotEmpty(),
                                        )
                                        HorizontalDivider()
                                        // 时间轴微调：整行点击不关闭菜单，方便连续点按 ±0.5s 找准对齐点。
                                        // 这一行的宽度/位置必须恒定：菜单底部对齐锚点，增删行或加宽都会让
                                        // ±0.5s 挪位置，连续点第二下就会点空/点到别的项（11-21 实测踩到）。
                                        DropdownMenuItem(
                                            text = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        subOffsetLabel(),
                                                        // 固定宽度：文案从「时间轴微调」变「字幕提前 10.0s」
                                                        // 时菜单不能跟着变宽，否则贴底锚点下 ±0.5s 会横移。
                                                        modifier = Modifier.width(120.dp),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Spacer(Modifier.weight(1f))
                                                    TextButton(onClick = { applySubOffset(-500L) }) {
                                                        Text("-0.5s")
                                                    }
                                                    TextButton(onClick = { applySubOffset(+500L) }) {
                                                        Text("+0.5s")
                                                    }
                                                }
                                            },
                                            onClick = {},
                                            enabled = onlineSubOriginal != null || subtitles.isNotEmpty(),
                                        )
                                        // 「归零」常驻（无偏移时灰显）：只改 enabled、不增删这一行，
                                        // 这样菜单高度恒定，上面那一行的位置就不会在点击后跳动。
                                        DropdownMenuItem(
                                            text = { Text("偏移归零") },
                                            onClick = { applySubOffset(-subOffsetMs) },
                                            enabled = subOffsetMs != 0L,
                                        )
                                    }
                                }
                                // 弹幕（实验室）：点开贴底的弹幕面板 —— 显示开关、重新匹配、
                                // 显示区域/密度/字号/不透明度/速度/屏蔽词/缓存时效/源地址都在里面，
                                // 不必退出播放去设置页。只有云盘源 + 非 VR + 实验室开了才出现
                                if (prefs.labDanmuEnabled && localUri == null && vrMode == null) {
                                    IconButton(onClick = {
                                        danmuMenuOpen = !danmuMenuOpen
                                        // 三个面板都挂在控制排顶部，同时开就叠在一起了
                                        if (danmuMenuOpen) {
                                            filterMenuOpen = false
                                            vrMenuOpen = false
                                            castMenuOpen = false
                                        }
                                        pulseControlRow()
                                    }) {
                                        Icon(
                                            Icons.Outlined.Forum,
                                            "弹幕设置",
                                            tint = if (danmuOn) Color(0xFFFFC107)
                                            else Color.White.copy(alpha = 0.7f),
                                        )
                                    }
                                }
                                // 倍速
                                Box {
                                    TextButton(onClick = { speedMenuOpen = true }) {
                                        Text(
                                            "倍速" + if (currentSpeed == 1f) "" else " x$currentSpeed",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                    DropdownMenu(expanded = speedMenuOpen, onDismissRequest = { speedMenuOpen = false }) {
                                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f).forEach { s ->
                                            DropdownMenuItem(
                                                text = { Text("x$s" + if (currentSpeed == s) " ✓" else "") },
                                                onClick = {
                                                    speedMenuOpen = false
                                                    setSpeed(s)
                                                },
                                            )
                                        }
                                    }
                                }
                                // 软/硬解就地切换（右下角最末位）：个别片源硬解会花屏、黑屏或
                                // 直接起播失败，切软解绕过；切回来同理。切换会重建播放器，
                                // 续播位置与当前档位保持不变（见 toggleDecode）。
                                TextButton(onClick = { toggleDecode() }) {
                                    Text(
                                        if (prefs.softwareDecode) "软解" else "硬解",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 投屏中的界面搬到主 Box 最末尾（整屏遥控层），这里不再有底部条
            // 形态 B：常驻底部迷你进度条。控制栏隐藏时淡入，与形态 A 互斥，不会同时出现两条进度
            AnimatedVisibility(
                visible = prefs.miniProgress && !controlRowVisible && !screenLocked &&
                    !castCasting && !castConnecting,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                MiniProgressBar(
                    position = positionState,
                    duration = durationState,
                    buffered = bufferedState,
                    cachedRangesMs = prefetchState.rangesMs,
                )
            }

            // 瞬时提示：compact 是小字（切清晰度等待），其余是动作回执
            FadePresence(indicator, modifier = Modifier.align(Alignment.Center)) { hint ->
                val compact = hint.compact
                Surface(
                    shape = RoundedCornerShape(if (compact) 8.dp else 10.dp),
                    color = Color.Black.copy(alpha = if (compact) 0.55f else 0.65f),
                ) {
                    Text(
                        hint.text,
                        color = if (compact) Color.White.copy(alpha = 0.92f) else Color.White,
                        style = if (compact) MaterialTheme.typography.labelMedium
                        else MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(
                            horizontal = if (compact) 12.dp else 18.dp,
                            vertical = if (compact) 6.dp else 12.dp,
                        ),
                    )
                }
            }
        }
    }

    /**
     * 投屏遥控层 + 配套的返回拦截 / 遥控字幕搜索。
     *
     * ★ 必须能在 loading 闸门之前调用：「投屏中」浮标与通知都是 `remoteIntent()` 新建本页，
     *   而 loading 要等整条**本地播放**链路（videoPlay → 字幕 → 历史 → downUrl → prepare）
     *   跑完才置 false，实测几秒；可那些结果投屏态根本不会被播放（见
     *   `player.playWhenReady = !CastSession.isActive()`）。遥控界面只依赖 CastSession 的
     *   进程级状态，组合时立即可读，没有任何理由等本地加载 —— 这是"点遥控器先转圈"的真因。
     *
     * 同一函数在两处调用：闸门之前（投屏态只出遥控层）和主 Box 末尾（正常态盖住画面）。
     */
    @Composable
    fun castRemoteLayer() {
        AnimatedVisibility(
            visible = castCasting || castConnecting,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
        ) {
            CastRemoteScreen(
                deviceName = when (val s = castState) {
                    is CastUiState.Casting -> s.device.name
                    is CastUiState.Connecting -> s.device.name
                    else -> ""
                },
                title = data?.fileName ?: currentName,
                playing = (castState as? CastUiState.Casting)?.playing ?: false,
                connecting = castConnecting,
                // 画质/解码/字幕这些"扩展"要电视端拿 pick_code 自己去 115 取：本地文件
                // 没有 pick_code（见 startCasting），面板上就别摆出注定失败的那几个键
                supportsExtras = CastSession.device?.target == CastTarget.PadTv &&
                    currentPickCode.isNotEmpty(),
                // 本地投屏时电视端要等中转喂够元数据才报得出时长，那之前进度条会禁用 ——
                // 这个文件的时长本地播放器早就解析好了，先拿它兜底，进度就能拖
                fallbackDurationMs = if (localUri != null) durationMs else 0L,
                // 面板上的「退/进」跟随设置里的双击步长，同一个手势在本地与投屏上结果一致
                seekStepMs = prefs.seekSeconds * 1000L,
                onTogglePlay = {
                    val s = castState
                    if (s is CastUiState.Casting) {
                        scope.launch { CastSession.setPlaying(!s.playing) }
                    }
                },
                onStop = {
                    scope.launch {
                        val srcPick = CastSession.sourcePickCode
                        val srcLocal = CastSession.sourceLocalUri
                        val pos = CastSession.stopAndPosition(context.applicationContext)
                        // 还在同一部片上才把本地接回电视的进度；换过片就别乱跳。
                        // 本地源没有 pick_code —— 用 uri 认（见 CastSession.sourceLocalUri）
                        val sameSource = if (srcLocal != null) {
                            srcLocal == localUri
                        } else {
                            srcPick.isNotEmpty() && srcPick == currentPickCode
                        }
                        if (sameSource) {
                            val target = pos ?: CastSession.lastPositionMs
                            if (target > 0) {
                                val dur = player.duration
                                if (dur > 0) {
                                    player.seekTo(target.coerceAtMost((dur - 1000).coerceAtLeast(0)))
                                } else {
                                    player.seekTo(target)
                                }
                            }
                            player.play()
                        }
                        toast("已停止投屏")
                    }
                },
                onSeek = { ms -> scope.launch { CastSession.seekTo(ms) } },
                onSpeed = { s -> scope.launch { CastSession.setSpeed(s) } },
                onVolumeDown = { scope.launch { CastSession.volumeDown() } },
                onVolumeUp = { scope.launch { CastSession.volumeUp() } },
                // 解码方式与播放器：改的是电视端的播放行为（软解能救硬解花屏的片；
                // "电视自带播放器"是内置播放器放不了时的兜底，代价是遥控会失效）
                onDecode = { m -> scope.launch { CastSession.setDecode(m) } },
                onPlayer = { m -> scope.launch { CastSession.setPlayer(m) } },
                // 画质与字幕：与电视端画质面板/字幕键同一条路径；搜索字幕由这里代下载后推给电视
                onQuality = { def -> scope.launch { CastSession.setQuality(def) } },
                onSubtitle = { on -> scope.launch { CastSession.setSubtitle(on) } },
                onSearchSubtitle = { castSubSearchOpen = true },
            )
        }
        // 投屏中按返回：先交代一句"投屏没停"，再退出——通知栏里有回到遥控器的入口
        BackHandler(enabled = castCasting || castConnecting) {
            toast("投屏继续；通知栏里可回到遥控器")
            onBack()
        }
        // 遥控界面的在线字幕搜索：结果下载后不走本地挂载，base64 推给电视端落盘加载
        if (castSubSearchOpen) {
            SubtitleSearchDialog(
                client = container.okHttpClient,
                api = container.openApi,
                videoDurationMs = durationMs,
                initialKeyword = (data?.fileName ?: currentName).substringBefore('.').ifBlank { currentName },
                uploadTargetCid = null,
                uploadBaseName = (data?.fileName ?: currentName).substringBeforeLast('.'),
                onLoad = { cfg, bytes, ext ->
                    castSubSearchOpen = false
                    val castPickCode = currentPickCode
                    scope.launch {
                        val data = withContext(Dispatchers.IO) {
                            // 与本地挂载同一套 GBK→UTF-8 归一：电视端按 UTF-8 解
                            val normalized = normalizeSubtitleEncoding(bytes)
                            // 投屏搜到的字幕也进同一份缓存：以后在本机看同一视频可直接恢复
                            if (castPickCode.isNotBlank()) {
                                runCatching {
                                    container.subtitleCache.put(castPickCode, cfg, normalized, ext)
                                }
                            }
                            normalized
                        }
                        val ok = CastSession.pushSubtitle(cfg.title, cfg.mime, data)
                        toast(if (ok) "已推送给电视加载" else "推送失败（电视端失联？）")
                    }
                },
                onDismiss = { castSubSearchOpen = false },
            )
        }
    }

    if (loading) {
        // ★ 投屏态不画转圈：整条本地加载都是给"本地播放"用的，此刻平板只是遥控器。
        //   先组合遥控层再 return，点进来立刻见遥控器，不再空等几秒。
        if (castCasting || castConnecting) {
            castRemoteLayer()
        } else if (heroPosterActive) {
            // 文件页飞行进来的：加载期就摆着刚飞到位的那张海报（同一图源、同一 16:9 落点、同一圆角），
            // 不再切成黑底居中大转圈；小徽标延迟出现，起播快时整段无圈
            PlayerHeroPlaceholder(
                model = heroModel,
                fileName = currentName,
                showBadge = heroBadge,
                modifier = Modifier.fillMaxSize(),
                bitmap = heroHandoffBitmap,
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(color = Color.White) }
        }
        return
    }
    if (error != null) {
        Box(
            Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error!!, color = Color.White)
                Row {
                    TextButton(onClick = {
                        // 重试：清掉错误态、回到全屏加载，让主加载链路整条重跑
                        error = null
                        loading = true
                        reloadToken++
                    }) { Text("重试", color = Color.White) }
                    TextButton(onClick = onBack) { Text("返回", color = Color.White) }
                }
            }
        }
        return
    }

    val topBar: @Composable (Modifier) -> Unit = { modifier ->
        Row(
            modifier
                .statusBarsPadding()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
            }
            Text(
                data?.fileName ?: currentName,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 模块 C：右上角多功能状态指示栏（仅渲染设置里开启的项目）
            PlayerStatusRow(
                netSpeedText = netSpeedText,
                clockText = clockText,
                batteryPct = batteryPct,
                specText = specBadge,
                // 本机已缓存多少（含播放器自己下下来的）：用户最关心的就是"缓存到底有没有在长"
                cacheText = if (prefetchState.cachedBytes >= 1024L * 1024) {
                    "缓存 ${prefetchState.cachedBytes / 1024 / 1024}MB"
                } else "",
                showNetSpeed = prefs.showNetSpeed,
                showClock = prefs.showClock,
                showBattery = prefs.showBattery,
                showSpec = prefs.showSpecBadge,
            )
            // 模块 B：播放列表入口（同一行最右侧）
            IconButton(onClick = { playlistOpen = true }) {
                Icon(
                    Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = "播放列表",
                    tint = Color.White,
                )
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
    if (landscape) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            VideoSurface(Modifier.fillMaxSize(), onSubSearch = { showSubSearch = true })
            // 顶栏（返回/标题/状态栏/播放列表）整体随控制排显隐：4 秒无操作淡出，单击唤出
            AnimatedVisibility(
                visible = controlRowVisible && !screenLocked,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                topBar(Modifier.fillMaxWidth())
            }
        }
    } else {
        // ---- 竖屏布局 ----
        // 控制层（VideoSurface）**铺满整屏**，画面由它内部按比例居中留黑（见下面 surfaceModifier）；
        // boxW/boxH 现在只给 VR 用：① 横屏片满宽、高度按比例居中；② 竖屏片占满可用高度、
        // 宽度按比例收窄；③ VR 按档位收窄长边（视窗）。
        // ④ 标题/时长/集数 chips 贴屏幕底的悬浮层（渐变遮罩）：与控制排同区域 → 互斥且 4 秒自淡出。
        // 系统栏已全沉浸（上方 DisposableEffect），无需再让出状态栏/导航栏空间
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            val density = LocalDensity.current
            val maxW = constraints.maxWidth
            val maxH = constraints.maxHeight
            val vw = vsVideoSize.width.takeIf { it > 0 } ?: 16
            val vh = vsVideoSize.height.takeIf { it > 0 } ?: 9
            val boxW: Int
            val boxH: Int
            if (vrMode != null) {
                // VR：反投影视窗。横屏满屏；竖屏按档位收窄**长边**（垂直方向）。
                // 视窗越方、黑边越多，能看到的水平范围越宽 —— 满屏 67°×121° /
                // 3:4 的 74°×106° / 1:1 的 90°×79°（fovDeg=90、D=1），三档最差边缘
                // 拉伸都在 1.66~1.75×，所以这里选的是**取景范围**而不是画质。
                // 竖屏长边之所以不再畸变，是因为 Pannini 的轴向自动跟随了它
                // （见 VrViewportView 的 vertAxis）。
                val wa = vrWindow.portraitAspect
                when {
                    wa == null -> {
                        boxW = maxW
                        boxH = maxH
                    }
                    // 视窗形状比屏幕更"宽"（常见：9:16 屏选 3:4 / 1:1）⇒ 占满宽度、收窄高度
                    maxW.toFloat() / maxH <= wa -> {
                        boxW = maxW
                        boxH = (maxW / wa).roundToInt().coerceIn(1, maxH)
                    }
                    // 屏幕本身比档位还方（折叠屏内屏之类）⇒ 占满高度、收窄宽度
                    else -> {
                        boxH = maxH
                        boxW = (maxH * wa).roundToInt().coerceIn(1, maxW)
                    }
                }
            } else {
                val hAtFullW = (maxW.toFloat() * vh / vw).roundToInt()
                if (hAtFullW <= maxH) {
                    // 横屏片 / 方片：满宽，高度按比例，垂直居中
                    boxW = maxW
                    boxH = hAtFullW
                } else {
                    // 竖屏片：占满可用高度，宽度按比例收窄（不裁切，等效全屏）
                    boxH = maxH
                    boxW = (maxH.toFloat() * vw / vh).roundToInt().coerceIn(1, maxW)
                }
            }
            // ★ 普通播放：整个 VideoSurface 铺满**屏幕**，不再缩进 boxW×boxH 那条画面框。
            //   控制排/左右圆钮/字幕/手势都以框为界的话，横屏片竖屏看时框只有几百 px 高，
            //   图标被压扁、几行控件叠在一起（"挤成一团"）——旧版就是这样。画面本身仍按比例
            //   居中：VideoSurface 内部自己按它的约束算 letterbox（见里面的 surfaceW/surfaceH）。
            //   VR 例外：视窗收窄正是靠这个框实现的，必须保持原尺寸。
            val surfaceModifier = if (vrMode == null) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .align(Alignment.Center)
                    .size(with(density) { boxW.toDp() }, with(density) { boxH.toDp() })
            }
            VideoSurface(surfaceModifier, onSubSearch = { showSubSearch = true })
            // 底部悬浮信息层：标题 + 时长画质 + 集数 chips（有队列才显示）。
            // 控制排现在也压在**屏幕底**（不再缩进画面框），两者同区域 → **一律互斥**：
            // 控制排显示时信息层让位，控制排收掉后信息层自显 4 秒（与竖片原有行为一致）。
            // 「横片竖看时两者同进同出」那条老前提，是建立在"控制排贴在画面框底沿、位于屏幕中部"
            // 之上的，而上面那条改动已经取消了那个前提。
            // 不丢功能：标题也显示在顶栏，集数列表另有顶栏右侧的「播放列表」按钮。
            val infoMustYield = true
            var yieldInfoShown by remember { mutableStateOf(false) }
            // 投屏时底部是常驻的投屏控制条，信息层让位（否则叠在它上面）
            val infoSuppressed = castCasting || castConnecting
            LaunchedEffect(controlRowVisible, screenLocked, infoMustYield, infoSuppressed) {
                if (infoMustYield && !controlRowVisible && !screenLocked && !infoSuppressed) {
                    yieldInfoShown = true
                    delay(4000L)
                    yieldInfoShown = false
                } else {
                    yieldInfoShown = false
                }
            }
            AnimatedVisibility(
                visible = !infoSuppressed &&
                    if (infoMustYield) yieldInfoShown else (controlRowVisible && !screenLocked),
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.72f),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        data?.fileName ?: currentName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        buildString {
                            val playLong = data?.playLong ?: 0L
                            if (playLong > 0) append("时长 ${Format.duration(playLong)} · ")
                            append(labelOf(currentDef))
                        },
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (playQueue.size > 1) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "播放列表 (${playQueue.size})",
                            color = Color.White.copy(alpha = 0.55f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(playQueue, key = { i, _ -> queueKeys[i] }) { i, entry ->
                                val isCurrent = i == currentIndex
                                Surface(
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(
                                        entry.fn.substringBeforeLast('.'),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else Color.White.copy(alpha = 0.85f),
                                        fontWeight = if (isCurrent) FontWeight.Medium else null,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .widthIn(max = 180.dp)
                                            .clickable {
                                                if (i != currentIndex) {
                                                    loadEpisodeAt(i)
                                                    toast("已切换：" + entry.fn)
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 顶栏：竖屏此前完全没有返回键，与横屏同源、同样随控制排显隐
            AnimatedVisibility(
                visible = controlRowVisible && !screenLocked,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
            ) {
                topBar(Modifier.fillMaxWidth())
            }
        }
    }

        // 首帧还没出来：继续盖着飞行幕落下的那张海报（与加载页同一张、同一落点），
        // 首帧到了淡出 —— 加载页 → 播放器（视频面）之间不出黑帧，也不把居中转圈硬切出来
        AnimatedVisibility(
            visible = heroPosterActive,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(280)),
            modifier = Modifier.matchParentSize(),
        ) {
            PlayerHeroPlaceholder(
                model = heroModel,
                fileName = currentName,
                showBadge = heroBadge,
                modifier = Modifier.fillMaxSize(),
                bitmap = heroHandoffBitmap,
            )
        }

        // ---- 续播提示：打开播过的片时浮出「从头开始」，几秒后自动淡出 ----
        // 不点就保持从上次位置继续；放在播放列表抽屉之前，抽屉打开时盖在它上面
        FadePresence(
            resumePromptMs.takeIf { !screenLocked },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 118.dp),
            enterMillis = 220,
            exitMillis = 400,
        ) { resumeAt ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.72f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    Column(Modifier.widthIn(max = 260.dp)) {
                        Text(
                            "已从上次位置继续",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "上次看到 ${Format.playTime(resumeAt)}",
                            color = Color.White.copy(alpha = 0.65f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            seekToWithCacheHint(0L)
                            player.play()
                            positionMs = 0L
                            resumePromptMs = null
                        },
                    ) { Text("从头开始") }
                }
            }
        }

        // ---- 模块 B：播放列表抽屉（右侧滑出，约 35% 宽，暗色半透明）----
        // 遮罩：点列表外区域收起
        AnimatedVisibility(
            visible = playlistOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.matchParentSize(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { playlistOpen = false },
            )
        }
        // 面板：从右侧滑入
        AnimatedVisibility(
            visible = playlistOpen,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(220),
            ),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(200),
            ),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            val drawerWidth = (LocalConfiguration.current.screenWidthDp * 0.35f).dp
            Surface(
                color = Color(0xE6101014),
                modifier = Modifier.fillMaxHeight().width(drawerWidth),
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "播放列表 (" + playQueue.size + ")",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { playlistOpen = false }) {
                            Icon(Icons.Outlined.Close, "收起", tint = Color.White)
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                    LazyColumn(Modifier.fillMaxSize(), state = playlistListState) {
                        itemsIndexed(playQueue, key = { i, _ -> queueKeys[i] }) { i, entry ->
                            SwipeToDeleteRow(
                                modifier = Modifier.fillMaxWidth(),
                                onDelete = { deletePlaylistItem(i) },
                            ) {
                                val isCurrent = i == currentIndex
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        // 先铺不透明底色再叠加高亮：当前行高亮是半透明的，
                                        // 直接铺会透出底层红色删除层（垃圾桶与播放指示重叠）
                                        .background(Color(0xFF17171B))
                                        .background(
                                            if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                            else Color.Transparent,
                                        )
                                        .clickable {
                                            if (i != currentIndex) {
                                                loadEpisodeAt(i)
                                                toast("已切换：" + entry.fn)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (isCurrent) {
                                        PlayingBarsIndicator()
                                        Spacer(Modifier.width(8.dp))
                                    } else {
                                        Text(
                                            (i + 1).toString(),
                                            color = Color.White.copy(alpha = 0.45f),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.width(20.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        entry.fn,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.88f),
                                        fontWeight = if (isCurrent) FontWeight.Medium else null,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (isCurrent) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "播放中",
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 投屏遥控层见 castRemoteLayer()：这里保留一次调用，让它在主 Box 最后发射盖住画面
        castRemoteLayer()
    }

    // 返回拦截与遥控字幕搜索已并入 castRemoteLayer()，投屏态在 loading 闸门之前也能用

    if (showSubSearch) {
        SubtitleSearchDialog(
            client = container.okHttpClient,
            api = container.openApi,
            videoDurationMs = durationMs,
            initialKeyword = (data?.fileName ?: currentName).substringBefore('.').ifBlank { currentName },
            uploadTargetCid = data?.parentId?.takeIf { it.isNotBlank() },
            uploadBaseName = (data?.fileName ?: currentName).substringBeforeLast('.'),
            onLoad = { cfg, bytes, ext ->
                showSubSearch = false
                loadExternalSub(cfg, bytes, ext, SubOrigin.ONLINE)
            },
            onDismiss = { showSubSearch = false },
        )
    }

    // 手动匹配弹幕：关键词可编辑（自动清洗只是初值），选定剧集后写缓存并立即上屏
    if (showDanmuMatch) {
        DanmuMatchDialog(
            initialKeyword = DanmuClient.cleanTitle(currentName).ifBlank { currentName.substringBeforeLast('.') },
            onSearch = { kw -> container.danmuClient.search(danmuApi, kw) },
            onPick = { anime, ep ->
                scope.launch {
                    val list = container.danmuClient.bindManual(
                        currentPickCode, container.mediaDatabase.mediaDao(),
                        danmuApi, anime.title, ep.title, ep.episodeId,
                    )
                    danmuRaw = list // 过滤是派生的（密度/屏蔽词），这里存本体
                    danmuOn = true
                    danmuStatus = DanmuStatus.Matched(anime.title, ep.title)
                    setIndicator(if (list.isEmpty()) "这部片没拉到弹幕" else "已绑定：${ep.title.take(24)}")
                }
            },
            onDismiss = { showDanmuMatch = false },
        )
    }

    // 屏蔽词 / 弹幕源地址：面板里只有「…」入口，真正的输入框还是弹层（要用软键盘）
    if (showDanmuBlockEdit) {
        PlayerTextEditDialog(
            title = "弹幕屏蔽词",
            label = "关键词（逗号/顿号/换行分隔）",
            hint = "含任一关键词的弹幕不显示（子串匹配、忽略大小写）。保存后立刻生效，本机记住。",
            initial = danmuTuning.blocklist,
            singleLine = false,
            onSave = { text ->
                showDanmuBlockEdit = false
                danmuTuning = danmuTuning.copy(blocklist = text)
                persistDanmuTuning()
                setIndicator("屏蔽词已更新")
            },
            onDismiss = { showDanmuBlockEdit = false },
        )
    }
    if (showDanmuApiEdit) {
        PlayerTextEditDialog(
            title = "弹幕源地址",
            label = "服务地址",
            hint = "任何兼容弹弹play 协议的 HTTP 服务（自托管 danmu_api / 官方 / 局域网实例）。" +
                "保存后本条的弹幕缓存作废、立刻按新源重新匹配。",
            initial = danmuApi,
            singleLine = true,
            onSave = { text ->
                showDanmuApiEdit = false
                val next = text.trim().trimEnd('/')
                scope.launch {
                    container.playerPrefs.setLabDanmuApi(next)
                    // 缓存按 pick_code 存、跟源地址无关：不作废的话换了源还是吐旧源那份
                    if (currentPickCode.isNotBlank()) {
                        container.mediaDatabase.mediaDao().deleteDanmu(currentPickCode)
                    }
                    // 放在作废之后：这一改会触发重拉（danmuApi 是拉取效应的 key），得先删掉旧缓存
                    danmuApi = next
                    setIndicator("弹幕源已更新，正在重新匹配…")
                }
            },
            onDismiss = { showDanmuApiEdit = false },
        )
    }
    // 保存滤镜模板的命名弹层：把当前参数存成模板。同名 = 覆盖（改完滑块想微调某个
    // 模板时不用先删旧的），满员/空白名在 onSave 里拦截。
    if (showFilterSaveDialog) {
        PlayerTextEditDialog(
            title = "保存滤镜模板",
            label = "模板名称",
            hint = "把当前的滑块参数（含风格）存成一个模板，会出现在滤镜面板的预设行里。" +
                "同名保存 = 覆盖；长按面板里的模板胶囊可删除。",
            initial = "",
            singleLine = true,
            onSave = { name ->
                showFilterSaveDialog = false
                val trimmed = name.trim()
                if (trimmed.isEmpty()) return@PlayerTextEditDialog
                val entry = CustomFilterPreset(trimmed, filterParams.toPrefString())
                val existing = customFilterPresets.indexOfFirst { it.name == trimmed }
                when {
                    existing >= 0 -> {
                        customFilterPresets =
                            customFilterPresets.toMutableList().also { it[existing] = entry }
                        persistCustomFilterPresets()
                        toast("已覆盖模板「$trimmed」")
                    }
                    customFilterPresets.size >= CustomFilterPresetsCodec.MAX ->
                        toast("模板最多 ${CustomFilterPresetsCodec.MAX} 个，长按模板可删除")
                    else -> {
                        customFilterPresets = customFilterPresets + entry
                        persistCustomFilterPresets()
                        toast("已保存模板「$trimmed」")
                    }
                }
                pulseControlRow()
            },
            onDismiss = { showFilterSaveDialog = false },
        )
    }
}

/**
 * 画面上的圆形半透明功能键（与锁屏键、复位键同规格：44dp 圆形 + 20dp 图标）。
 * 无 Ripple、无点击态：播放页要的是"按下去不闪"，视觉上不能干扰画面。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CircleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    /** 非空时长按也响应（目前只有「截图」用：长按 = 设为预览图） */
    onLongClick: (() -> Unit)? = null,
    color: Color = Color.Black.copy(alpha = 0.55f),
) {
    Surface(color = color, shape = CircleShape) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, description, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * 上一集 / 下一集按钮。
 * 不可用时透明度降到 35% 且点击无响应（IconButton(enabled=false) 本身也会关掉 Ripple）；
 * 可用时保留标准 Ripple 点击态。
 */
@Composable
private fun EpisodeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.alpha(if (enabled) 1f else 0.35f),
    ) {
        Icon(icon, description, tint = Color.White)
    }
}

@Composable
private fun OffsetChip(text: String, onClick: () -> Unit) {
    Surface(
        color = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Text(
            text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/**
 * 播放器右上角状态指示栏（模块 C）：实时网速 / 当前时间 / 电量 / 视频规格胶囊。
 * 只渲染设置页「界面显示」里开启的项目；四项全关时整体不占位。
 */
@Composable
internal fun PlayerStatusRow(
    netSpeedText: String,
    clockText: String,
    batteryPct: Int?,
    specText: String?,
    /** 本机已缓存字节的可读文案（空串 = 不显示）。它跟"播放缓存"开关走，不受四项开关影响 */
    cacheText: String,
    showNetSpeed: Boolean,
    showClock: Boolean,
    showBattery: Boolean,
    showSpec: Boolean,
) {
    val hasSpeed = showNetSpeed && netSpeedText.isNotBlank()
    val hasClock = showClock && clockText.isNotBlank()
    val hasBattery = showBattery && batteryPct != null
    val hasSpec = showSpec && !specText.isNullOrBlank()
    val hasCache = cacheText.isNotBlank()
    if (!hasSpeed && !hasClock && !hasBattery && !hasSpec && !hasCache) return

    Surface(
        color = Color.Black.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasSpeed) {
                Text(
                    netSpeedText,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (hasClock) {
                Text(
                    clockText,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (hasCache) {
                Text(
                    cacheText,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (hasBattery && batteryPct != null) {
                val pct = batteryPct!!
                // 微型电池：外框 + 按百分比填充 + 正极凸点（自绘，避免依赖扩展图标集）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(width = 15.dp, height = 7.dp)
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.85f),
                                RoundedCornerShape(2.dp),
                            ),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((pct / 100f).coerceIn(0f, 1f))
                                .background(
                                    when {
                                        pct <= 20 -> MaterialTheme.colorScheme.error
                                        pct <= 50 -> Color(0xFFFFB300)
                                        else -> Color.White
                                    },
                                ),
                        )
                    }
                    Spacer(Modifier.width(1.dp))
                    Box(
                        Modifier
                            .size(width = 2.dp, height = 3.dp)
                            .background(Color.White.copy(alpha = 0.85f)),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        pct.toString() + "%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (hasSpec) {
                Surface(
                    color = Color.White.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        specText ?: "",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

/**
 * 缓冲中动效：半透明胶囊 + 一段旋转的弧 + 文案。
 *
 * 手绘单段弧（而不是 CircularProgressIndicator）是为了轻：播放页每帧都在解码，
 * 指示器只画一条 100° 的弧 + 呼吸透明度，视觉上也更贴合深色画面。
 */
@Composable
private fun BufferingPill() {
    val transition = rememberInfiniteTransition(label = "buffering")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "bufferingAngle",
    )
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(680, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bufferingAlpha",
    )
    Surface(
        color = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
                drawArc(
                    color = Color.White.copy(alpha = alpha),
                    startAngle = angle,
                    sweepAngle = 100f,
                    useCenter = false,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2.4.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    ),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "缓冲中…",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** 播放中的动态均衡器图标（三根跳动的音量柱） */
@Composable
private fun PlayingBarsIndicator(
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "playing")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
        label = "phase",
    )
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        listOf(0.55f, 1f, 0.72f).forEachIndexed { i, base ->
            val wave = 0.45f + 0.55f * (((phase + i * 0.33f) % 1f))
            Box(
                Modifier
                    .padding(horizontal = 1.dp)
                    .size(width = 3.dp, height = (10 * base * wave).dp)
                    .background(color),
            )
        }
    }
}

/** VR 生效时开关按钮的高亮色（暗金，黑底画面上醒目但不刺眼） */
private val VrActiveColor = Color(0xFF8A6A16)

/**
 * 滤镜面板（实验室）：一排预设胶囊 + 六个参数滑块（两列三行）。
 *
 * 为什么预设与滑块并存：预设负责"风格"（阴影色/高光色/gamma/褪色这些滑块给不出来的东西），
 * 滑块负责在选好的风格上微调。拖过滑块后参数不再等于任何预设，胶囊就不高亮、
 * 左上角的字样变成「自定义」—— 用户一眼能看出"已经不在预设上了"。
 *
 * 与 [VrModeMenu] 同一套外观与行为（贴底、跟控制排同生共死），不另起弹层：
 * 播放器里弹层与控制排的淡出节奏对不齐时，用户会以为点空了。
 *
 * 打开面板时左右两侧的截图/锁屏/VR 按钮列会让位淡出（横屏下面板正好盖住它们），
 * 所以面板自带收起键 —— 收起键放在预设行的滚动区**外**，胶囊再多也滚不走它。
 */
@Composable
internal fun FilterMenu(
    params: FilterParams,
    /** 命中的内置预设下标；-1 = 参数被改过或来自自定义模板 */
    presetIndex: Int,
    /** 自定义模板列表（用户存过的参数组合），排在内置预设后面 */
    customPresets: List<CustomFilterPreset>,
    /** 命中的自定义模板下标；-1 = 没命中（内置命中 / 拖过滑块） */
    selectedCustomIndex: Int,
    /** 当前参数能不能存成模板：原图（中性参数）没有存的价值，置灰 */
    canSaveTemplate: Boolean,
    onSaveTemplate: () -> Unit,
    /** 对比模式是否开着（只对滤镜渲染路径有意义，见 [FilterViewportView.updateSplit]） */
    compareOn: Boolean,
    /** 对比键可不可用：参数是原图（没走 GL）时对比无从谈起，置灰 */
    compareAvailable: Boolean,
    onToggleCompare: () -> Unit,
    /** 收起面板（两侧按钮列随之回来） */
    onDismiss: () -> Unit,
    onPickPreset: (Int) -> Unit,
    /** 点自定义模板：整组参数回到存档那一刻的样子 */
    onPickCustom: (Int) -> Unit,
    /** 长按自定义模板：删除（无确认，可再存回来） */
    onDeleteCustom: (Int) -> Unit,
    /** 拖动中：换一组参数（调用方负责实时上屏） */
    onParam: (FilterParams) -> Unit,
    /** 抬手：落盘 */
    onParamCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerSheet(
        title = "滤镜",
        subtitle = when {
            presetIndex >= 0 && presetIndex < FilterPresets.all.size ->
                "预设 · ${FilterPresets.all[presetIndex].name}"
            selectedCustomIndex >= 0 && selectedCustomIndex < customPresets.size ->
                "模板 · ${customPresets[selectedCustomIndex].name}"
            else -> "自定义"
        },
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        // 低分辨率横屏下胶囊可能超宽，允许横向滚动兜底（同 VR 菜单）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            FilterPresets.all.forEachIndexed { i, preset ->
                VrChip(
                    preset.name,
                    selected = i == presetIndex,
                    onClick = { onPickPreset(i) },
                )
            }
            // 自定义模板：点一下整组参数回到存档那一刻；长按删除（toast 兜底说明）
            customPresets.forEachIndexed { i, custom ->
                VrChip(
                    custom.name,
                    selected = presetIndex < 0 && i == selectedCustomIndex,
                    onClick = { onPickCustom(i) },
                    onLongClick = { onDeleteCustom(i) },
                )
            }
            // 存模板 = 把当前参数起个名字收进上面那排；原图没存的价值，置灰
            VrChip(
                "存模板",
                selected = false,
                enabled = canSaveTemplate,
                onClick = onSaveTemplate,
            )
            // 重置 = 回到原图（中性参数），渲染路径也随之退回 TextureView
            VrChip("重置", selected = false, onClick = { onPickPreset(0) })
            // 对比：左半原图、右半滤镜。参数是原图时没走 GL，置灰不可点
            VrChip(
                "对比",
                selected = compareOn,
                enabled = compareAvailable,
                onClick = onToggleCompare,
            )
        }
        Spacer(Modifier.height(4.dp))
        // 两列三行：平板横屏下不至于挡掉大半画面，竖屏窄屏也还能用
        FILTER_SLIDERS.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { slider ->
                    FilterSliderCell(
                        slider = slider,
                        params = params,
                        onParam = onParam,
                        onParamCommit = onParamCommit,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    )
                }
                // 奇数个时补空位（当前固定 6 个；留着防以后加参数时右列被拉宽）
                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FilterSliderCell(
    slider: FilterSlider,
    params: FilterParams,
    onParam: (FilterParams) -> Unit,
    onParamCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerSliderCell(
        label = slider.label,
        valueText = slider.format(slider.get(params)),
        value = slider.get(params),
        range = slider.range,
        // 双击回默认 = 回到该参数的中性值（原图）
        defaultValue = slider.get(FilterParams()),
        onChange = { v ->
            // ⚠️ 必须 copy 出新实例：参数是普通 data class，原地改字段 Compose 不会重组，
            //    表现是"滑块能拖、数值与画面都不动"
            val next = params.copy()
            slider.set(next, v)
            onParam(next)
        },
        onCommit = onParamCommit,
        modifier = modifier,
    )
}

/**
 * VR 模式选择条（横排胶囊）。
 *
 * 为什么不用下拉菜单 / Dialog：播放器是横屏，控制排 4 秒无操作就整体淡出，
 * 弹层挂着的时候控制排一淡出，弹层就会孤零零留在画面上（或者被一起隐藏后
 * 用户以为点空了）。做成同一排里的内联胶囊，跟控制排同生共死，行为最可预期。
 *
 * 「关闭」与四个模式是互斥单选；取眼 / 陀螺仪是两个独立开关；复位是动作。
 */
@Composable
internal fun VrModeMenu(
    current: VrMode?,
    autoMode: Boolean,
    rightEye: Boolean,
    gyroOn: Boolean,
    gyroAvailable: Boolean,
    panniniD: Float,
    windowMode: VrWindow,
    /** 视窗档位只在竖屏有意义（横屏长宽比不是瓶颈，见 [VrWindow]），横屏不显示这一行 */
    showWindowOptions: Boolean,
    onPick: (VrMode?) -> Unit,
    onAuto: () -> Unit,
    onToggleEye: () -> Unit,
    onToggleGyro: () -> Unit,
    onRecenter: () -> Unit,
    onPannini: (Float) -> Unit,
    onPanniniCommit: (Float) -> Unit,
    onWindow: (VrWindow) -> Unit,
    /** 收起菜单（标题行关闭键）：与滤镜/弹幕面板同一交互 */
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerSheet(
        title = "VR",
        onDismiss = onDismiss,
        modifier = modifier,
        // 框按内容收窄（chips 行多宽框多宽），靠调用处的 align 居中 ——
        // 全宽长框包几行小胶囊太空
        fillWidth = false,
    ) {
        // 低分辨率横屏下 8 个胶囊可能超宽，允许横向滚动兜底
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            // 「自动」必须单独给一个入口：否则用户一旦选过「关闭」，
            // 自动识别就被永久关掉、没有任何回头的路。
            VrChip("自动", autoMode) { onAuto() }
            VrChip("关闭", !autoMode && current == null) { onPick(null) }
            // 顺序即日常使用频率：VR180 远多于 360
            VrMode.entries.forEach { m ->
                VrChip(m.label, current == m) { onPick(m) }
            }
            VrChip(if (rightEye) "右眼" else "左眼", false) { onToggleEye() }
            VrChip(
                label = when {
                    !gyroAvailable -> "无陀螺仪"
                    gyroOn -> "陀螺仪开"
                    else -> "陀螺仪关"
                },
                selected = gyroOn && gyroAvailable,
                enabled = gyroAvailable,
                onClick = onToggleGyro,
            )
            VrChip("复位", false) { onRecenter() }
        }
        Spacer(Modifier.height(2.dp))
        // 边缘畸变抑制：0 = 直线透视，1 = 标准 Pannini，越大越接近柱面。
        // 纵向不随它变，所以拖的时候画面中心大小不动，只改边缘 —— 好判断。
        // 排版照原版 VR 面板：标签+滑条+数值整组**居中**（不拉满整行），轻而紧凑；
        // 滑条本体用新样式（细轨圆点，见 PlayerSliderCore），与另外两块面板同一套皮肤。
        PlayerSliderRow(
            label = "边缘畸变抑制",
            valueText = if (panniniD < 0.05f) "关" else String.format(java.util.Locale.US, "%.1f", panniniD),
            value = panniniD,
            range = 0f..VrViewState.MAX_PANNINI,
            defaultValue = 1.0f,
            onChange = onPannini,
            onCommit = { onPanniniCommit(panniniD) },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        // 视窗档位（仅竖屏）：收窄长边把 Pannini 压不到的垂直畸变压下来。
        // 横屏不显示 —— 横屏的长宽比不是瓶颈（实测 4:3~21:9 最差拉伸都锁在
        // 1.65~1.70×），收窄只会白丢画面宽度，放一个在当前方向下不起作用的
        // 开关比不放更糟。放在单独一行而不是并进上面那排：竖屏屏窄，
        // 11 个胶囊必然横向溢出，得滚动才够得着。
        if (showWindowOptions) {
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    "视窗",
                    color = Color.White.copy(alpha = 0.68f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
                Spacer(Modifier.width(6.dp))
                VrWindow.entries.forEach { w ->
                    VrChip(w.label, windowMode == w) { onWindow(w) }
                }
            }
        }
    }
}

/** 面板/菜单共用的小胶囊（VR 模式、滤镜预设、弹幕档位都是它）。
 *  统一视觉：未选中 = 透明底 + 白描边；选中 = 主色浅底 + 主色描边 + 主色字；
 *  禁用 = 极淡底 + 弱字。不再用白/灰实心块 —— 暗色视频背景上实心块太抢。 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun VrChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    /** 长按动作（可空）；目前只有自定义模板用它做删除 */
    onLongClick: (() -> Unit)? = null,
    // ⚠️ 必须是最后一个参数：全工程十几处 VrChip(...) { ... } 的尾随 lambda 绑的都是它
    onClick: () -> Unit,
) {    Surface(
        color = when {
            !enabled -> Color.White.copy(alpha = 0.06f)
            selected -> PlayerAccent.copy(alpha = 0.18f)
            else -> Color.Transparent
        },
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            when {
                !enabled -> Color.Transparent
                selected -> PlayerAccent.copy(alpha = 0.75f)
                else -> Color.White.copy(alpha = 0.26f)
            },
        ),
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = { onClick() },
                onLongClick = onLongClick,
            ),
    ) {
        Text(
            label,
            color = when {
                !enabled -> Color.White.copy(alpha = 0.35f)
                selected -> PlayerAccent
                else -> Color.White.copy(alpha = 0.92f)
            },
            // labelMedium 默认 16sp 行高装不下 12sp 的汉字下延（字形超出行盒被裁掉
            // 下缘，透明底+描边后格外显眼），行高放到 18sp 才完整
            style = MaterialTheme.typography.labelMedium.copy(lineHeight = 18.sp),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
        )
    }
}
