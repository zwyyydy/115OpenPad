package com.open115.pad.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.open115.pad.appContainer
import com.open115.pad.data.FileItem
import com.open115.pad.ui.theme.kindVisualOf
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/**
 * 文件页点视频播放时的一次「瓦片飞行」请求。
 *
 * [origin] 是被点那一行缩略图在窗口里的矩形（[VideoTileOrigins] 登记）。进场按它起飞；
 * 退场优先取登记表的当前值（播放器开着时转过屏，列表已重排），它只当兜底。
 * [hero] 是起飞瓦片的图源（本机预览图 / 云端 thumb，见 [videoHeroSource]），飞行幕与播放页
 * 加载海报共用；[item] 用于无图时画类型角标。
 * [onReveal] 飞行到中后段才调用 —— 由它启动播放器；调用方不要在此之前 startActivity。
 */
internal data class VideoPlayFlight(
    val key: Long,
    val item: FileItem,
    val origin: Rect,
    val onReveal: () -> Unit,
    /** 起飞瓦片的图源（见 [videoHeroSource]）：同一份原样进播放页 Intent，那边首帧接着画 */
    val hero: VideoHeroSource = VideoHeroSource(),
)

/** 进场飞行到该进度（STRIP_ZOOM_ENTER 曲线下约 240ms）时才启动播放器 */
private const val REVEAL_AT = 0.72f

/**
 * 视频播放启动 / 退场的根层级飞行幕 —— 观感对齐图片画廊（[ImageGalleryDialog] / [StripZoomOverlay]）：
 *
 * - **进场**：背景匀速压暗，被点的视频缩略图从它在列表里的那一格飞到屏幕中 16:9 的落点，
 *   走画廊同一条 400ms 对称缓动（[STRIP_ZOOM_ENTER]）。落点上不改淡出：播放器窗口的首帧
 *   画的是同一张图、同一个矩形（Intent 里带着同一份 [VideoHeroSource]，播放器加载页
 *   与首帧海报按同一套参数摆位），窗口盖上来时两面对得上，不再先黑一下再弹转圈；
 * - **退场**：反向飞回瓦片格，背景放亮露出文件列表，走画廊同一条 300ms 对称缓动
 *   （[STRIP_ZOOM_EXIT]）。退场开头全黑、飞行图在半程淡入，是为了遮住「播放器画面 → 列表」
 *   的切换，不把一帧预览图硬怼到屏幕上。
 *
 * 播放器是独立 Activity（[com.open115.pad.player.PlayerActivity]），窗口动画只能绕中心缩放，
 * 锚不到具体瓦片。所以播放器这一路由本组件接管：启动时播放器不配窗口动画（Intent 带
 * `tile_transition` 标记），主界面在它下面保持这层黑幕；播放器 `finish()` 后主界面回到
 * RESUMED，这里再把黑幕反向飞回瓦片。查不到瓦片矩形（滚出列表 / 非列表入口）时调用方
 * 不建这层幕，播放器继续走主题里的窗口动画。
 *
 * 生命周期：
 * - 进场动画在主界面可见时（播放器还没画出来）播放；一旦主界面 ON_PAUSE（播放器盖上来），
 *   把进度定格到 1（全黑）—— 主界面窗口这时不可见，不会有观感变化，但回来第一帧就是黑幕；
 * - 主界面再次 ON_RESUME（播放器关闭）时切到退场，动画走完回调 [onFinished] 清状态。
 */
@Composable
internal fun VideoPlayFlightOverlay(
    flight: VideoPlayFlight,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val progress = remember(flight.key) { Animatable(0f) }
    /** true = 播放器已经/正在关闭，退场分支接管进度 */
    var closing by remember(flight.key) { mutableStateOf(false) }
    /** 播放器盖上来过（主界面 ON_PAUSE）—— 下次 ON_RESUME 就是播放器回来了 */
    var leftForPlayer by remember(flight.key) { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    // 进场飞行途中（播放器还没起）按返回：不拉播放器，直接按退场收回，别让用户"按了返回还进播放"
    androidx.activity.compose.BackHandler(enabled = !closing) { closing = true }

    // 每次新的飞行清掉上一次交接的位图（同一片重复点播时不让旧图顶上）；幕撤掉时也一并清
    DisposableEffect(flight.key) {
        VideoHeroHandoff.clear()
        onDispose { VideoHeroHandoff.clear() }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (!closing) {
                    leftForPlayer = true
                    // 窗口已经不可见，这一帧的定格不会被人看到；作用是让主界面回来时的第一帧
                    // 就是全黑（而不是进场播到一半的进度），退场再从 1 起跑
                    scope.launch { progress.snapTo(1f) }
                }
                Lifecycle.Event.ON_RESUME -> if (leftForPlayer && !closing) {
                    leftForPlayer = false
                    closing = true
                }
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(closing) {
        if (closing) {
            progress.snapTo(1f)
            progress.animateTo(0f, STRIP_ZOOM_EXIT)
            onFinished()
        } else {
            // 等首帧画完再起跑（同画廊/帧浮层：首组合偏重，不等会从上屏即中程，读成闪一下）
            awaitFrame()
            var revealed = false
            progress.animateTo(1f, STRIP_ZOOM_ENTER) {
                // 飞行到约七成（缓动曲线下 ~240ms）才把播放器请出来：再早点播放器窗口
                // （首帧几乎是立刻的黑色）会把整段进场飞行盖掉，读成硬切；再晚点就变成
                // 为了等动画白白拖慢起播。此刻瓦片已快飞到视频落点，底也已经压暗。
                // 不在 RESUMED（用户刚点了别处/切后台）就不硬拉播放器，回来时按退场收回。
                if (!revealed && value >= REVEAL_AT) {
                    revealed = true
                    if (!closing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        flight.onReveal()
                    }
                }
            }
            // 兜底：播放器没起来（主界面一直停在 RESUMED），别让黑幕永远盖着
            if (!leftForPlayer && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                delay(900)
                if (!leftForPlayer && !closing &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) {
                    closing = true
                }
            }
        }
    }

    val t = progress.value
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            // 动画期间吃掉全部指针事件，别让第二次点击落到后面的列表上
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            },
    ) {
        // ① 背景压暗：独立成层、走完整段进度（同画廊：底子先压下来，飞行图在上面长）
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = t }
                .background(Color.Black),
        )

        // ② 飞行图：从被点那格缩略图 → 屏幕中 16:9 的视频落点（播放器里画面就住在这块区域）
        if (size.width > 0 && size.height > 0) {
            val target = fittedRect(16f / 9f, size)
            // 退场优先读登记表的当前值：播放器开着时转过屏的话，列表已经按新方向重新布局，
            // 落点要跟着新瓦片走（旧快照只是瓦片没登记时的兜底）
            val originNow = if (closing) {
                flight.item.pc?.let { VideoTileOrigins.get(it) } ?: flight.origin
            } else {
                flight.origin
            }
            val rect = lerpRect(originNow, target, t)
            // 进场：不淡出 —— 播放器窗口的首帧在同一个落点画同一张图（见 [heroImageModel]），
            // 由窗口盖住这层；退场：开头全黑、半程淡入，落地前 10% 再淡出到瓦片上（与画廊落地同一套收尾）
            val heroAlpha = if (closing) {
                minOf((1f - t) / 0.4f, t / 0.1f).coerceIn(0f, 1f)
            } else {
                1f
            }
            val heroModel = remember(flight.key) {
                heroImageModel(
                    context,
                    flight.item.pc,
                    flight.hero.previewPath,
                    flight.hero.previewMtime,
                    flight.hero.thumbUrl,
                )
            }
            val density = LocalDensity.current
            val heroWidth = with(density) { rect.width.toDp() }
            val heroHeight = with(density) { rect.height.toDp() }
            Box(
                Modifier
                    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(width = heroWidth, height = heroHeight)
                    .graphicsLayer { alpha = heroAlpha }
                    // 落在瓦片上时圆角回到缩略图的 8dp，飞到落点后收成直角
                    .clip(RoundedCornerShape((8f * t).dp)),
            ) {
                if (heroModel != null) {
                    AsyncImage(
                        model = heroModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        // 解好的位图交给播放页首帧（见 [VideoHeroHandoff]）：窗口盖上来那一帧直接同步画
                        onSuccess = { state ->
                            VideoHeroHandoff.put(flight.item.pc, state.result.drawable)
                        },
                    )
                } else {
                    // 没有缩略图：用列表里那个类型彩色角标的同款配色顶上，别在半空留一块透明
                    val visual = kindVisualOf(flight.item.fn, flight.item.isDir)
                    Box(
                        Modifier.fillMaxSize().background(visual.bg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            visual.icon,
                            contentDescription = null,
                            tint = visual.tint,
                            modifier = Modifier.fillMaxSize(0.55f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 飞行幕 → 播放页第一帧的位图交接。
 *
 * 两个 Activity 在同一进程里，直接把飞行幕已加载好的位图递过去：播放页的 Compose 首帧
 * 若走 Coil 异步加载（全局开了 crossfade），必然先黑一两帧再淡入 —— 飞行幕刚落到落点的
 * 海报就在窗口盖上来时断掉（录屏实测 2 帧纯黑 + 3 帧淡入）。播放页拿到位图后用
 * `Image(bitmap = …)` 同步画在同一个 16:9 矩形上，两边逐帧对齐。
 *
 * 用 Compose 快照状态而不是普通字段：飞行幕的图解码晚于播放页首帧时，播放页能重组补上。
 */
internal object VideoHeroHandoff {
    /** 当前交接的 pick_code（只认这一条，别的片子不拿） */
    var pickCode by mutableStateOf<String?>(null)
    /** 飞行幕图源已解码出的位图（Coil 内存缓存持有，这里只借引用，不回收） */
    var bitmap by mutableStateOf<android.graphics.Bitmap?>(null)

    fun put(pc: String?, drawable: android.graphics.drawable.Drawable?) {
        val bmp = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return
        pickCode = pc
        bitmap = bmp
    }

    fun clear() {
        pickCode = null
        bitmap = null
    }
}

/**
 * 起飞瓦片的图源（飞行幕与播放页加载海报共用一份）。
 *
 * 只放能原样进 Intent 的原始值：播放页那边用 [heroImageModel] 按同一套内存缓存键重建请求，
 * 这样飞行幕飞到落点的最后一帧与播放器窗口的第一帧画的是同一张图、同一个矩形。
 */
internal data class VideoHeroSource(
    /** 本机预览图绝对路径（[com.open115.pad.data.VideoPreviewStore] 命中时） */
    val previewPath: String? = null,
    /** 预览图修改时间：内存键的一部分，预览图重新生成后自动失效 */
    val previewMtime: Long = 0L,
    /** 没有本机预览图时的云端缩略图 URL */
    val thumbUrl: String? = null,
)

/** 取列表瓦片的图源：本机预览图优先，其次云端缩略图；都没有返回空源（飞行幕与播放页画类型角标） */
internal fun videoHeroSource(context: android.content.Context, item: FileItem): VideoHeroSource {
    val pc = item.pc ?: return VideoHeroSource()
    val store = context.appContainer.videoPreviews
    if (store.has(pc)) {
        val file = store.fileFor(pc)
        return VideoHeroSource(previewPath = file.absolutePath, previewMtime = file.lastModified())
    }
    return VideoHeroSource(thumbUrl = thumbUrlFor(item))
}

/**
 * 飞行幕与播放页加载海报共用的图源模型，null = 没有图（画类型角标）。
 *
 * - 本机预览图：`placeholderMemoryCacheKey` 顶上列表瓦片那份小图（与 [Thumb] 的
 *   `vpreview|pick_code|mtime` 同一个键，起飞第一帧就有图）；`memoryCacheKey` 用
 *   `videohero|pick_code|mtime` —— 飞行落点与播放页海报尺寸一致时，后者直接命中前者的位图；
 * - 云端缩略图：直接给 Coil，列表里刚加载过，内存/磁盘缓存大概率命中。
 */
internal fun heroImageModel(
    context: android.content.Context,
    pickCode: String?,
    previewPath: String?,
    previewMtime: Long,
    thumbUrl: String?,
): Any? {
    if (!previewPath.isNullOrBlank()) {
        return ImageRequest.Builder(context)
            .data(File(previewPath))
            .placeholderMemoryCacheKey("vpreview|$pickCode|$previewMtime")
            .memoryCacheKey("videohero|$pickCode|$previewMtime")
            .build()
    }
    val url = thumbUrl?.takeIf { it.isNotBlank() } ?: return null
    return ImageRequest.Builder(context).data(url).build()
}
