package com.open115.pad.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import com.open115.pad.appContainer
import com.open115.pad.data.FileItem
import com.open115.pad.data.stripFrameStartMs
import com.open115.pad.ui.theme.AppColors
import com.open115.pad.ui.theme.AppRadius
import com.open115.pad.ui.theme.KindBadge
import com.open115.pad.ui.theme.liquidGlass
import com.open115.pad.util.Format
import androidx.compose.ui.text.font.FontWeight

/** 浮层顶栏文字的字形阴影：不铺半透明黑带，亮色帧上的可读性全靠它（画廊顶栏同款参数） */
private val STRIP_ZOOM_TEXT_SHADOW = Shadow(
    color = Color.Black.copy(alpha = 0.75f),
    offset = Offset(1f, 1f),
    blurRadius = 3f,
)

/** 帧浮层进出场节奏：**由慢到快再慢**（对称 ease-in-out、曲线偏陡），飞行有"提起来—
 * 冲过去—落下去"的质感；进场稍长让慢段读得出来，退场略短保持利落 */
internal val STRIP_ZOOM_ENTER = tween<Float>(400, easing = CubicBezierEasing(0.6f, 0f, 0.4f, 1f))
internal val STRIP_ZOOM_EXIT = tween<Float>(300, easing = CubicBezierEasing(0.6f, 0f, 0.4f, 1f))

/**
 * 图片瓦片在窗口里的位置登记表：**大图画廊的飞行进出场**（视频预览浮层同款）要
 * "从被点的那格瓦片飞出来"，点击发生在文件页内容区、浮层渲染在应用根层级，
 * 两边只共享 pick_code。瓦片在布局时登记（仅图片条目），滚出屏幕即注销。
 */
object GalleryOriginBounds {
    private val map = mutableMapOf<String, androidx.compose.ui.geometry.Rect>()

    /** put/remove 时自增：让"等瓦片登记"的一方能反应式地观察到登记表变化（画廊退场用） */
    var version by mutableStateOf(0)
        private set

    fun put(key: String, rect: androidx.compose.ui.geometry.Rect) {
        map[key] = rect
        version++
    }

    fun remove(key: String) {
        map.remove(key)
        version++
    }

    fun get(key: String): androidx.compose.ui.geometry.Rect? = map[key]
}

/**
 * 视频条目的窗口矩形登记表（key = pick_code）：文件页点播放时，播放器进出场的「瓦片飞行」
 * （[VideoPlayFlightOverlay]）要从此处起飞/落回。瓦片在布局/滚动时持续登记，滚出列表
 * 被组合注销时移除；查不到就退回播放器自己的窗口动画。
 */
object VideoTileOrigins {
    private val map = mutableMapOf<String, Rect>()

    fun put(key: String, rect: Rect) { map[key] = rect }
    fun remove(key: String) { map.remove(key) }
    fun get(key: String): Rect? = map[key]
}

/**
 * 画廊退场时请文件列表**滚动到当前这张图**：翻出去太多、瓦片已被 LazyList 注销时
 * （登记表里没有矩形），退场飞行没有落点 —— 让列表跟着退场一起滚过来，瓦片重新
 * 进入组合（bounds 登记）后飞行才有目标，退出后列表也正好停在用户浏览到的那张上。
 * FilesBrowser 观察 [pending]，按 pick_code 在展示列表里找下标后 animateScrollToItem。
 */
object GalleryScrollRequest {
    var pending by mutableStateOf<Pair<String, Long>?>(null)
        private set
    fun request(pc: String) { pending = pc to System.currentTimeMillis() }
    fun consume() { pending = null }
}

/**
 * 视频条带帧瓦片的窗口矩形登记表（key = "vstrip-tile|pick_code|帧序"）：放大浮层的
 * 退场飞行要飞回**关闭时正在看的那一帧**的瓦片 —— 条带是 Row+horizontalScroll，所有帧
 * 永远在组合中，矩形永远登记着（滚出条带可视区的帧，矩形就在裁剪边缘外）。
 */
object StripTileBounds {
    private val map = mutableMapOf<String, androidx.compose.ui.geometry.Rect>()
    fun put(key: String, rect: androidx.compose.ui.geometry.Rect) { map[key] = rect }
    fun remove(key: String) { map.remove(key) }
    fun get(key: String): androidx.compose.ui.geometry.Rect? = map[key]
}

/**
 * 条带跟随浮层翻页的通道：放大浮层翻到第几帧，列表里那条预览条就横向滚动到第几帧 ——
 * 浏览时"进度一致"，退出时当前帧的瓦片必然在屏上（飞行落点永远有效）。
 * key = pick_code（只有匹配的条带响应），value = 帧序。
 */
object StripFollowRequest {
    var pending by mutableStateOf<Pair<String, Int>?>(null)
        private set
    fun request(pc: String, index: Int) { pending = pc to index }
}

val imageExts = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "avif", "tiff")

/** 高亮提醒闪几下：每下 300ms 亮 + 300ms 灭（共 3 下 ≈ 1.8s，之后底色消失） */
private const val HIGHLIGHT_FLASH_TIMES = 3
private const val HIGHLIGHT_FLASH_HALF_MS = 300

/**
 * "就是这一条"的闪烁进度：0 = 不显示，1 = 最亮。
 *
 * [key] 非空 = 这次跳转要指认的就是这一条（值是请求序号，拿来当动画 key：
 * 同一条被重复指认、或序号变了，都会重新闪一遍）。**只闪固定几下就落回 0**——
 * 用户要的是"提醒一下在哪"，不是常驻选中态，所以不靠状态常驻，闪完自己就淡掉了。
 * 状态那边（[com.open115.pad.ui.files.FilesViewModel]）过一会儿也会把高亮清掉，
 * 免得这条被滚出屏幕再滚回来时又闪一遍。
 */
@Composable
internal fun rememberHighlightFlash(key: Long?): Float {
    val flash = remember { Animatable(0f) }
    LaunchedEffect(key) {
        flash.snapTo(0f)
        if (key == null) return@LaunchedEffect
        repeat(HIGHLIGHT_FLASH_TIMES) {
            flash.animateTo(1f, tween(HIGHLIGHT_FLASH_HALF_MS))
            flash.animateTo(0f, tween(HIGHLIGHT_FLASH_HALF_MS))
        }
    }
    return flash.value
}
/** 视频扩展名清单：唯一一份定义在 data 层（批量预览图任务也要用），这里只是别名 */
val videoExts = com.open115.pad.data.VIDEO_EXTS
val audioExts = setOf("mp3", "flac", "aac", "ogg", "wav", "m4a", "ape", "wma")

/**
 * 本地文件能不能交给应用内播放器播（视频/音频）。
 *
 * MIME 与扩展名**取或**，不能只看一边：DownloadManager 上报的 media_type 常是
 * application/octet-stream 这类泛型，而部分机型的 MimeTypeMap 又不认 mkv/m2ts
 * （返回 null），任何单边判据都会漏掉一批能播的片子。
 */
fun isLocalPlayable(name: String, mime: String?): Boolean {
    val m = mime?.lowercase()
    if (m != null && (m.startsWith("video/") || m.startsWith("audio/"))) return true
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext in videoExts || ext in audioExts
}

fun iconForItem(item: FileItem): ImageVector {
    if (item.isDir) return Icons.Outlined.Folder
    val ext = item.ico?.lowercase()
    return when {
        item.isv == 1 || ext in videoExts -> Icons.Outlined.OndemandVideo
        ext in imageExts -> Icons.Outlined.Image
        ext in audioExts -> Icons.Outlined.MusicNote
        ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf", "txt", "epub", "mobi") -> Icons.Outlined.Description
        ext in setOf("zip", "rar", "7z", "tar", "gz") -> Icons.Outlined.FolderZip
        ext == "apk" -> Icons.Outlined.Android
        else -> Icons.Outlined.InsertDriveFile
    }
}

fun isImageItem(item: FileItem): Boolean =
    !item.isDir && (item.ico?.lowercase() in imageExts)

/** 是不是视频（与 [iconForItem]/[FileItem.isv] 同一判据） */
fun isVideoItem(item: FileItem): Boolean =
    !item.isDir && (item.isv == 1 || item.ico?.lowercase() in videoExts)

/** 是不是音频（文件页点它进简易音乐播放器）。isv 只标"是不是视频"，音频只能靠后缀 */
fun isAudioItem(item: FileItem): Boolean =
    !item.isDir && !isVideoItem(item) && item.ico?.lowercase() in audioExts

fun thumbUrlFor(item: FileItem): String? = when {
    // 115 对没有封面的文件夹返回的是空串而不是 null：空串交给 Coil 是一次注定失败的请求，
    // 失败占位又会把类型角标盖住（列表里图标"消失"）。空串一律当没有。
    item.isDir -> item.fco?.takeIf { it.isNotBlank() }
    !item.thumb.isNullOrBlank() -> item.thumb
    isImageItem(item) -> item.uo?.takeIf { it.isNotBlank() }
    else -> null
}

/**
 * 文件缩略卡：类型彩色底 + 缩略图（图/视频封面/文件夹封面）兜底。拖动幻影也用它。
 * [iconSize] 是无缩略图时兜底图标的直径；有缩略图时铺满容器、图标被盖住不可见。
 *
 * 视频的缩略图来源按优先级：**本机预览图缓存**（点播放自动生成/批量生成，零请求，见
 * com.open115.pad.data.VideoPreviewStore）→ 云端 `<视频名>预览图.jpg` 借来的 thumb
 * （[applyVideoPreviews] 已把它塞进 item.thumb）→ 类型角标兜底。
 */
@Composable
internal fun Thumb(item: FileItem, modifier: Modifier = Modifier, iconSize: Int = 40, newMark: Boolean = false) {
    val context = LocalContext.current
    val store = remember(context) { context.appContainer.videoPreviews }
    val video = isVideoItem(item)
    val pickCode = item.pc
    // 本地预览的探测（file.exists / lastModified）是磁盘 IO，放 IO 上算 —— 早先在 remember 块里
    // 组合期同步做，几百行的列表一滚就是几百次主线程 stat。
    //
    // ★ 刷新信号分两条走：
    //   - [VideoPreviewStore.version] = **全量失效**（清空缓存 / 超限淘汰），低频；
    //   - [VideoPreviewStore.touched] = **某部片刚写好**，按哈希只唤醒它自己那一行。
    //   早先只有一个全局版本号，批量生成 100 部片的预览就是整列表被唤醒 100 轮 ——
    //   文件夹和图片条目压根没有本地预览，却也各重启一次 IO 协程去查。见 store 里的注释。
    val bulkVersion by store.version.collectAsState(initial = 0)
    var localTick by remember(pickCode) { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(pickCode, video) {
        if (!video || pickCode == null) return@LaunchedEffect
        val mine = pickCode.hashCode()
        store.touched.collect { if (it == mine) localTick++ }
    }
    val model by produceState<Any?>(initialValue = thumbUrlFor(item), item, bulkVersion, localTick) {
        // 非视频没有本地预览：连 IO 调度都不用进（一屏里过半是文件夹和图片）
        if (!video) {
            value = thumbUrlFor(item)
            return@produceState
        }
        value = withContext(Dispatchers.IO) { localPreviewModel(context, item, store) }
            ?: thumbUrlFor(item)
    }
    // 图片条目在窗口里的位置登记（画廊飞行进出场要"从被点的那格飞出来"）：
    // 布局/滚动时持续更新，滚出屏幕组合销毁时注销
    val galleryKey = item.pc
    if (isImageItem(item) && galleryKey != null) {
        DisposableEffect(galleryKey) {
            onDispose { GalleryOriginBounds.remove(galleryKey) }
        }
    }
    // 视频条目同样登记：文件页点播放时的瓦片飞行进出场（播放器窗口动画锚不到具体瓦片）
    val videoKey = if (isVideoItem(item)) item.pc else null
    if (videoKey != null) {
        DisposableEffect(videoKey) {
            onDispose { VideoTileOrigins.remove(videoKey) }
        }
    }
    Box(
        modifier
            .then(
                if (isImageItem(item) && galleryKey != null) {
                    Modifier.onGloballyPositioned {
                        GalleryOriginBounds.put(galleryKey, it.boundsInWindow())
                    }
                } else Modifier,
            )
            .then(
                if (videoKey != null) {
                    Modifier.onGloballyPositioned {
                        VideoTileOrigins.put(videoKey, it.boundsInWindow())
                    }
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 彩色类型视觉做底层常驻：缩略图加载失败/无缩略图时兜底，避免出现空白图标
        KindBadge(item.fn, item.isDir, Modifier.size(iconSize.dp))
        // 新入库红点：新出现的文件/夹标记（设置里开）；打开/复制/移动后由 VM 消点
        if (newMark) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE53935))
                    .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
            )
        }
        val resolved = model
        if (resolved != null) {
            // 图片条目挂显式内存键（与画廊飞行图/页面首帧共用 "gallery|pick_code"）：
            // Coil 默认内存键含请求尺寸，瓦片与全屏飞行图尺寸不同必然 miss——
            // 飞行起飞那几帧 hero 无图可显、背景又在压暗，读成"闪黑"（用户报过）
            val imgModel = if (isImageItem(item) && galleryKey != null) {
                ImageRequest.Builder(context).data(resolved)
                    .memoryCacheKey("gallery|$galleryKey")
                    .build()
            } else resolved
            ToneAwareAsyncImage(
                model = imgModel,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                // 底下垫着类型角标：占位/错误色块一律不画，否则加载失败时会整块盖住图标
                showPlaceholder = false,
                // 列表缩略图密度不比海报墙低，而这里连占位都不画 —— 取到的色**没有任何用处**，
                // 只是白白多解一次 72px 图 + 逐像素统计。见 ToneAwareAsyncImage 的注释。
                computeTone = false,
            )
        }
    }
}

/**
 * 视频条目命中了本机预览图 → 返回加载请求，否则 null。
 *
 * ★ 显式给 `memoryCacheKey` 掺进文件 mtime：预览图重新生成时文件名（pick_code 哈希）不变，
 * 只按路径缓存会一直显示旧画面（壁纸那条线踩过同一个坑）。
 */
private fun localPreviewModel(
    context: Context,
    item: FileItem,
    store: com.open115.pad.data.VideoPreviewStore,
): Any? {
    if (!isVideoItem(item)) return null
    val pc = item.pc ?: return null
    if (!store.has(pc)) return null
    val file = store.fileFor(pc)
    return ImageRequest.Builder(context)
        .data(file)
        .memoryCacheKey("vpreview|$pc|${file.lastModified()}")
        .build()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileListRow(
    item: FileItem,
    selectMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    /** null = 不做长按检测（多选态长按让位给拖动，且它的事件消费会杀掉外层拖拽手势） */
    onLongClick: (() -> Unit)?,
    /** 已置顶的文件夹：淡蓝圆角卡（内收留缝，与玻璃卡同款）+ 图钉标记，让置顶区一眼可分 */
    pinned: Boolean = false,
    /** 最近一次浏览（播放/看图/读文本）的时间戳；0 = 没看过，不显示时间行 */
    lastViewed: Long = 0,
    /** 新入库红点：新出现且尚未打开/复制/移动的条目在缩略图右上角亮红点（设置里开才传 true） */
    newMark: Boolean = false,
    /**
     * 非空 = 这次跳转要指认的就是这一条（值是请求序号）：整行**闪几下淡蓝底**
     * （对齐 Windows 资源管理器里被选中的那一行，但只是一次性提醒，不常驻）。
     */
    highlightSeq: Long? = null,
    /**
     * 视频行下面是否显示**宽幅预览条**（按片长抓的 2~10 帧，可横向滑）。
     * 关闭只是不显示；已经抓过的帧仍在缓存里（设置 → 存储与缓存 里可清）。
     */
    showVideoStrip: Boolean = true,
    /**
     * 非空 = 预览条上**双击某帧 / 放大浮层里点「从此处播放」**时，从那一帧对应的时间点起播。
     * 与 [onClick] 走同一条播放链（FilesScreen 的 activateIn），只是多带一个起播位置。
     * null（或传进来但处于多选态）= 预览条不接双击跳转。
     */
    onPlayAtProgress: ((item: FileItem, startMs: Long) -> Unit)? = null,
    /**
     * 非空 = **单击某帧**打开放大浮层（根层级渲染，见 [StripZoomRequest]）；多选态整条
     * 预览不接手势，这里自然也不会被调到。
     */
    onZoomOpen: ((originBounds: androidx.compose.ui.geometry.Rect?, index: Int, count: Int, durationSec: Long) -> Unit)? = null,
) {
    // 全局基础液态玻璃：行始终是标准 16dp 圆角玻璃卡；间隙仍跟随设置，
    // 且在无壁纸/黑暗模式下同样生效（之前只在壁纸激活时读 gapDp，导致滑杆看着失效）。
    val glass = com.open115.pad.ui.theme.LocalWallpaperGlass.current
    val glassGapPad = (glass.gapDp.coerceIn(0, 16) / 2).dp
    val flash = rememberHighlightFlash(highlightSeq)
    val flashOn = flash > 0f
    // 壁纸关闭时两侧内收 12dp，行内容的内边距相应从 16 收到 4 —— 合起来仍是 16dp，
    // 所以图标、标题的左边缘位置不变
    val solidCard = !glass.active
    val cardShape = RoundedCornerShape(16.dp)
    // 按压缩放承担「按到了」（整行缩一点，graphicsLayer 不重排）
    val interaction = remember { MutableInteractionSource() }
    // 长按进多选前给一下长触感——操作即将改变界面形态，先于视觉确认
    val hapticLong = rememberHaptic(HapticFeedbackConstants.LONG_PRESS)
    val tint = when {
        flashOn -> AppColors.BlueBg.copy(alpha = 0.85f * flash)
        pinned -> AppColors.Accent.copy(alpha = 0.16f)
        else -> null
    }
    Column(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.985f)
            .padding(horizontal = 12.dp, vertical = glassGapPad)
            .liquidGlass(cardShape, elevation = 4.dp, tint = tint)
            .then(
                if (flashOn) {
                    Modifier.border(
                        1.dp,
                        AppColors.BlueFg.copy(alpha = (0.35f + 0.45f * flash).coerceAtMost(0.8f)),
                        cardShape,
                    )
                } else {
                    Modifier
                },
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick?.let { cb -> ({ hapticLong(); cb() }) },
            )
            .padding(horizontal = if (solidCard) 4.dp else 16.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumb(
                item,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp)),
                newMark = newMark,
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    item.fn,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = com.open115.pad.ui.theme.AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = buildString {
                    if (!item.isDir) append(Format.size(item.fs))
                    if (item.play_long > 0) {
                        if (isNotEmpty()) append(" · ")
                        append(Format.duration(item.play_long))
                    }
                    if (item.upt > 0) {
                        if (isNotEmpty()) append(" · ")
                        append(Format.dateTime(item.upt))
                    }
                }
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = com.open115.pad.ui.theme.AppColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 看过/播过/读过的条目：补一行最近浏览时间（数据来自操作记录的播放/看图/读文本三类）
                // ago 吃毫秒：刚刚 / N 分钟前 / N 天前，超一周落回日期
                if (lastViewed > 0) {
                    Text(
                        "最近浏览 " + Format.ago(lastViewed),
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.AccentDeep,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (pinned) {
                Icon(
                    Icons.Filled.PushPin,
                    contentDescription = "已置顶",
                    tint = AppColors.AccentDeep,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (item.ism == 1 && !selectMode) {
                Icon(
                    Icons.Outlined.Star,
                    contentDescription = "星标",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (selectMode) Checkbox(checked = selected, onCheckedChange = { onClick() })
        }

        // 视频行下面那条宽幅预览条（按片长抓的 2~10 帧，可横向滑；没生成过/开关关着就不显示）。
        // 多选态整条不接手势：单击/双击都被浮层手势吃掉的话，点帧就没法照旧勾选了
        if (showVideoStrip) {
            VideoStrip(
                item,
                interactive = !selectMode,
                onPlayAt = onPlayAtProgress?.let { cb -> ({ startMs -> cb(item, startMs) }) },
                onZoomOpen = onZoomOpen,
            )
        }
    }
}

/**
 * 预览条帧**放大浮层**的请求（AppRoot 根层级渲染，同大图画廊——Dialog 铺不进系统栏、
 * 盖不住左侧导航，挂进应用自己的沉浸窗口才是真全屏）。
 *
 * 「从此处播放」的回调由打开方给（文件页 = activateIn 同一条链，结果面板 = 单条试播），
 * null = 浮层里不给播放按钮。
 */
data class StripZoomRequest(
    val pc: String,
    /** 预览条帧数（>0；浮层里翻页边界 + 胶片条张数） */
    val count: Int,
    /** 被点的那一帧（0 起） */
    val index: Int,
    /** 片长（秒）：时间戳与播放按钮都靠它，未知（≤0）不显时间、不给播 */
    val durationSec: Long,
    val onPlay: ((startMs: Long) -> Unit)?,
    /** 顶栏标题（视频名，画廊顶栏同位）；null 不显 */
    val label: String? = null,
    /**
     * 被点的那格帧在窗口里的位置/尺寸：给了，浮层就**从这一格的中心、按它的尺寸放大进来**、
     * 退出缩回这一格（[PreviewZoomHost] 的进出场锚点）；null = 退化为屏幕中心的 0.84 缩放。
     */
    val originBounds: androidx.compose.ui.geometry.Rect? = null,
)

/**
 * 视频行下面的**宽幅预览条**：按片长抓的 2~10 帧横排，可横向滑动。
 *
 * 帧很小（长边 320、JPEG 70，实测 10~15KB/张）—— 它的用处是"扫一眼这片子大概是什么内容"，
 * 不追求清晰；每帧宽度固定、`Crop` 成统一的长方形，所以不同比例的片子排出来也齐。
 *
 * 数据来自 [com.open115.pad.data.VideoPreviewStore] 的预览条目录，**纯本地读、零请求**；
 * 没抓过的视频（或抓不到帧的，如云端未转码）这一行不占位置。
 *
 * **交互**：
 * - **单击某帧** → [onZoomOpen] 把"放大"上交（AppRoot 根层级弹 [StripZoomOverlay]，画廊同款）；
 * - **双击某帧** → 从那一帧对应的时间点起播（片长未知时当单击处理）。
 *
 * 单击/双击都只落在**帧图本身**上：帧之间的缝、底托的边还是落到底层整行的点击（播放），
 * 这是有意的 —— 缝隙太小、按准确度要求太高。
 */
@Composable
internal fun VideoStrip(
    item: FileItem,
    tileWidth: Dp = 104.dp,
    tileHeight: Dp = 58.dp,
    topPadding: Dp = 8.dp,
    /** false = 整条不接手势（多选态用：点帧必须照旧落到底层的勾选） */
    interactive: Boolean = true,
    /** 非空 = 双击某帧/放大浮层「从此处播放」→ 从那一帧的时间点起播 */
    onPlayAt: ((startMs: Long) -> Unit)? = null,
    /** 非空 = 单击某帧打开根层级的放大浮层（回调带帧格位置/帧序/帧数/片长） */
    onZoomOpen: ((originBounds: androidx.compose.ui.geometry.Rect?, index: Int, count: Int, durationSec: Long) -> Unit)? = null,
) {
    item.pc?.let { pc ->
        VideoStrip(pc, tileWidth, tileHeight, topPadding, item.play_long, interactive, onPlayAt, onZoomOpen)
    }
}

/** 同上，但直接按 pick_code 取（预览图结果面板里手上只有 FileItem，走上面那个重载） */
@Composable
internal fun VideoStrip(
    pc: String,
    tileWidth: Dp = 104.dp,
    tileHeight: Dp = 58.dp,
    topPadding: Dp = 8.dp,
    /** 片长（秒）：算每帧对应进度用，未知（≤0）时双击不响应、浮层不显时间戳 */
    durationSec: Long = 0L,
    interactive: Boolean = true,
    onPlayAt: ((startMs: Long) -> Unit)? = null,
    onZoomOpen: ((originBounds: androidx.compose.ui.geometry.Rect?, index: Int, count: Int, durationSec: Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val store = remember(context) { context.appContainer.videoPreviews }
    // 生成侧写完会通知：从播放器/批量任务回来后这一行要立刻长出预览条。
    // count 要读预览条目录的索引（首次/重新抓过之后要 listFiles 一次），放 IO 上算。
    // 刷新信号同 Thumb：全量失效走 version，单部片写入走 touched 过滤自己的哈希。
    val bulkVersion by store.version.collectAsState(initial = 0)
    var localTick by remember(pc) { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(pc) {
        val mine = pc.hashCode()
        store.touched.collect { if (it == mine) localTick++ }
    }
    val count by produceState(initialValue = 0, pc, bulkVersion, localTick) {
        value = withContext(Dispatchers.IO) { store.stripCount(pc) }
    }
    if (count <= 0) return
    // 双击起播的轻触感：先于界面响应给一下物理确认
    val hapticTap = rememberHaptic(HapticFeedbackConstants.CONTEXT_CLICK)
    // pointerInput 的闭包在 key 不变时不会随重组更新，回调要用最新的一份
    val playAtNow by rememberUpdatedState(onPlayAt)
    val zoomOpenNow by rememberUpdatedState(onZoomOpen)
    // 条带的横向滚动状态提上来：跟随浮层翻页（StripFollowRequest）要驱动它
    val stripScroll = rememberScrollState()
    val density = LocalDensity.current
    // 跟随请求：浮层翻到第几帧，这条条带就横向滚到第几帧（浏览进度一致，
    // 退出时当前帧的瓦片必然在屏上，退场飞行的落点永远有效）
    LaunchedEffect(pc) {
        snapshotFlow { StripFollowRequest.pending }.collect { req ->
            if (req?.first == pc) {
                // 帧格等宽等距：目标帧的横向位置直接算，滚到它左缘留一点余量
                val x = with(density) {
                    ((tileWidth + 6.dp) * req.second).toPx()
                }.roundToInt()
                runCatching { stripScroll.animateScrollTo(x.coerceAtLeast(0)) }
            }
        }
    }
    // 预览条自己垫一层"底托"：帧的明暗没法预料，暗场片子（比如 VR/夜戏）落在暗底上时
    // 光看画面根本找不到这条预览占了多大一块 —— 底托把它的范围固定下来
    Box(
        Modifier
            .padding(top = topPadding)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.TextPrimary.copy(alpha = 0.05f))
            .padding(6.dp),
    ) {
        // 有意**不加 fillMaxWidth**：底托要贴着帧数收紧（2 帧就一小块），
        // 只有帧多到一行装不下时才滑得动
        Row(
            Modifier.horizontalScroll(stripScroll),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0 until count) {
                // 文件对象本身是纯路径拼接（零 IO）；mtime 的 stat 每次重组都跑一次是纯浪费，
                // remember 住（这一行收到刷新信号才重算 —— 那时 mtime 也真的变了）
                val file = remember(pc, i, bulkVersion, localTick) { store.stripFileFor(pc, i) }
                val mtime = remember(file, bulkVersion, localTick) { file.lastModified() }
                // 帧瓦片的窗口矩形登记（放大浮层退场要飞回"当前帧"的瓦片）
                val tileKey = "vstrip-tile|$pc|$i"
                DisposableEffect(tileKey) {
                    onDispose { StripTileBounds.remove(tileKey) }
                }
                // 被点时的窗口位置/尺寸：放大浮层"从这一格长出来"的进出场锚点
                val tileBounds = remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        // 文件名固定，掺 mtime 才不会在重新抓过之后继续显示旧帧（同 Thumb 的坑）
                        .memoryCacheKey("vstrip|$pc|$i|$mtime")
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .onGloballyPositioned {
                            tileBounds.value = it.boundsInWindow()
                            StripTileBounds.put(tileKey, it.boundsInWindow())
                        }
                        .size(width = tileWidth, height = tileHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (!interactive) {
                                Modifier
                            } else {
                                Modifier.pointerInput(pc, count, i, durationSec) {
                                    detectTapGestures(
                                        onTap = { zoomOpenNow?.invoke(tileBounds.value, i, count, durationSec) },
                                        onDoubleTap = {
                                            val cb = playAtNow
                                            // v2 帧按落盘的实际分片起始毫秒跳；旧缓存退回比例公式
                                            val ms = store.stripStartMs(pc, i)
                                                ?: stripFrameStartMs(i, count, durationSec)
                                            if (cb != null && ms != null) {
                                                hapticTap()
                                                cb(ms)
                                            } else {
                                                // 跳不了（没接回调/片长未知）就当单击，别让双击"什么都没发生"
                                                zoomOpenNow?.invoke(tileBounds.value, i, count, durationSec)
                                            }
                                        },
                                    )
                                }
                            },
                        ),
                )
            }
        }
    }
}

/**
 * 预览条帧的**放大浮层**：单击某帧打开。**根层级全屏遮罩**（AppRoot 渲染，同大图画廊）——
 * Dialog 铺不进系统栏、盖不住左侧导航（画廊注释里记的同一个原因），挂进应用自己的沉浸
 * 窗口才是真全屏。
 *
 * 进出场 = **媒体库海报→详情页同款的"图片飞行"**（用户点名参考）：整屏不缩放——
 * - **进场**：背景匀速压暗的同时，被点那格的图**从瓦片格里飞到它在屏幕上的落点**
 *   （[StripZoomRequest.originBounds] → 页面 Fit 的实际矩形），顶栏/胶片条在图快到位时淡入；
 * - **退场**：反向——图从落点飞回瓦片格，chrome 先撤、背景最后放亮，列表在瓦片处显现。
 * （媒体库用的是 SharedTransitionLayout，但那张网只罩媒体库自己的 AnimatedContent，
 * 文件页的瓦片够不着——这里手搓同款观感，见 [lerpRect]。）
 *
 * 交互与画廊完全同款（用户点名直接复用）：
 * - **HorizontalPager 左右滑动翻帧**；**底部胶片条**（复用画廊的 [GalleryStrip]）速览+跳页；
 * - 单击屏幕显隐 chrome；顶栏：关闭 + 视频名 + 「时间戳 · 第 N/M 帧」+ **从此处播放**
 *   （字形阴影，不铺黑带）。
 *
 * 图像两级：先显列表里那格 320 宽的帧（Coil 内存缓存命中、进页立即可见），本页成为当前页
 * 才按**同一取样比例**补抓 [ZOOM_MAX_WIDTH] 宽的高清（[VideoFrameGrabber.grabZoomFrame]，
 * **不落盘**）——到了原位换上，抓不到（未转码/网络差）就停在低清不报错；就位后双向预取
 * 左右邻居（画廊同款"浏览到谁谁预热"），翻过去大概率零等待。
 */
@Composable
internal fun StripZoomOverlay(
    request: StripZoomRequest,
    store: com.open115.pad.data.VideoPreviewStore,
    grabber: com.open115.pad.data.VideoFrameGrabber,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val pc = request.pc
    val count = request.count
    val durationSec = request.durationSec
    val frames = remember(pc, count) { (0 until count).map { store.stripFileFor(pc, it) } }
    val pagerState = rememberPagerState(
        initialPage = request.index.coerceIn(0, (count - 1).coerceAtLeast(0)),
    ) { count }
    var chromeVisible by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    // 播放按钮的轻触感：动作先于界面变化给一下物理确认
    val hapticTap = rememberHaptic(HapticFeedbackConstants.CONTEXT_CLICK)

    // —— 进出进度：进场 0→1；closing 置位让 effect 重启接管为 1→0，走完才真关 ——
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    /**
     * 退场快照：关闭那一刻正在看的那一帧。退场飞行要飞回**当前帧**的瓦片
     * （条带是 Row+horizontalScroll，所有帧永远在组合中，矩形登记表必中）。
     */
    var exitIndex by remember { mutableStateOf<Int?>(null) }
    val requestClose = {
        if (!closing) {
            exitIndex = pagerState.currentPage
            closing = true
        }
    }
    LaunchedEffect(closing) {
        if (closing) {
            progress.animateTo(0f, STRIP_ZOOM_EXIT)
            onDismiss()
        } else {
            // 等首帧画完再起跑（浮层首组合偏重，不等则上屏即中程 = 进场闪一下）
            awaitFrame()
            progress.animateTo(1f, STRIP_ZOOM_ENTER)
        }
    }
    androidx.activity.compose.BackHandler { requestClose() }

    // 条带跟随浮层翻页：翻到第几帧，列表里那条预览条就横向滚到第几帧
    // （浏览进度一致；退出时当前帧的瓦片必然在屏上，退场飞行落点永远有效）
    LaunchedEffect(pc) {
        snapshotFlow { pagerState.currentPage }.collect {
            StripFollowRequest.request(pc, it)
        }
    }

    // 飞行的落点：当前活跃页图片 Fit 后的实际矩形（页面量了上报）。退场时人可能已翻到
    // 别的帧——飞回的是**当前帧**自己的瓦片（登记表必中），不再受"必须停在起始帧"限制
    var targetRect by remember { mutableStateOf<Rect?>(null) }
    val origin = request.originBounds
    val t = progress.value
    val heroActive = when {
        closing -> exitIndex != null
        else -> origin != null && (progress.value < 1f || targetRect == null)
    }

    Box(Modifier.fillMaxSize()) {
        // ① 背景压暗：进出都走满全程匀速（独立层，不跟内容一起被提前拉满）
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value }
                .background(Color.Black),
        )

        // ② 内容（翻页 + chrome）：进场先让图飞（前 55% 不显），快到位再淡入；
        // 没有锚点格（拿不到 bounds）就退化成整层交叉溶解
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (origin == null) {
                        progress.value
                    } else {
                        ((progress.value - 0.55f) / 0.45f).coerceIn(0f, 1f)
                    }
                },
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { it },
            ) { page ->
                StripZoomPage(
                    pc = pc,
                    index = page,
                    count = count,
                    durationSec = durationSec,
                    store = store,
                    grabber = grabber,
                active = page == pagerState.targetPage,
                // 飞行期间当前页自己的图要藏起来，不然和飞行图叠成双影
                dimImage = heroActive && page == pagerState.currentPage,
                    onImageBounds = { rect -> if (page == pagerState.targetPage) targetRect = rect },
                    onTap = { chromeVisible = !chromeVisible },
                )
            }

            // 顶栏：关闭 + 视频名 + 帧位（单击屏幕显隐）。不铺半透明黑带——可读性由
            // 字形阴影保证（画廊顶栏同一套做法）
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = requestClose) {
                        Box {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = null,
                                tint = Color.Black.copy(alpha = 0.55f),
                                modifier = Modifier.offset(x = 0.5.dp, y = 0.5.dp),
                            )
                            Icon(Icons.Outlined.Close, "关闭", tint = Color.White)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        request.label?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                it,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium.copy(shadow = STRIP_ZOOM_TEXT_SHADOW),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            buildString {
                                (store.stripStartMs(pc, pagerState.currentPage)
                                    ?: stripFrameStartMs(pagerState.currentPage, count, durationSec))
                                    ?.let { ms -> append(Format.playTime(ms) + " · ") }
                                append("第 ${pagerState.currentPage + 1}/$count 帧")
                            },
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelSmall.copy(shadow = STRIP_ZOOM_TEXT_SHADOW),
                        )
                    }
                    val play = request.onPlay
                    if (play != null && durationSec > 0) {
                        IconButton(onClick = {
                            (store.stripStartMs(pc, pagerState.currentPage)
                                ?: stripFrameStartMs(pagerState.currentPage, count, durationSec))?.let { ms ->
                                hapticTap()
                                play(ms)
                                requestClose()
                            }
                        }) {
                            Box {
                                Icon(
                                    Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.Black.copy(alpha = 0.55f),
                                    modifier = Modifier.offset(x = 0.5.dp, y = 0.5.dp),
                                )
                                Icon(Icons.Outlined.PlayArrow, "从此处播放", tint = Color.White)
                            }
                        }
                    }
                }
            }

            // 底部胶片条：帧速览 + 点击跳页（复用画廊的 GalleryStrip；单击随顶栏一起显隐）
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                GalleryStrip(
                    thumbs = remember(pc, count) {
                        frames.mapIndexed { i, file ->
                            ImageRequest.Builder(context)
                                .data(file)
                                .memoryCacheKey("vstrip|$pc|$i|${file.lastModified()}")
                                .build()
                        }
                    },
                    current = pagerState.currentPage,
                    onSelect = { i -> scope.launch { pagerState.scrollToPage(i) } },
                )
            }
        }

        // ③ 飞行图：进场 = 起始那格的图；退场 = 关闭时正在看的那帧（与页面底图同一文件
        //    同一内存键）。起点矩形：进场 = 被点的那格，退场 = 当前帧自己的瓦片（登记表）
        if (heroActive) {
            val target = targetRect
            val originRect = if (closing) {
                exitIndex?.let { StripTileBounds.get("vstrip-tile|$pc|$it") }
            } else {
                origin
            }
            if (target != null && originRect != null) {
                val heroIdx = (if (closing) exitIndex ?: request.index else request.index)
                    .coerceIn(0, frames.lastIndex)
                val file = frames[heroIdx]
                val rect = lerpRect(originRect, target, t)
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        .memoryCacheKey("vstrip|$pc|$heroIdx|${file.lastModified()}")
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                        .size(
                            width = with(LocalDensity.current) { rect.width.toDp() },
                            height = with(LocalDensity.current) { rect.height.toDp() },
                        ),
                )
            }
        }
    }
}

/**
 * 放大浮层的**单帧页**（HorizontalPager 的一个 page）：
 * - 底图永远是列表里那格 320 宽的帧（与列表同一内存键，进页立即可见）；
 * - 本页成为当前页（[active]）才补抓 1280 宽高清，就位后原位换上（画廊"缩略图→原图"
 *   同一套路，抓不到就停在低清）；
 * - 就位后**双向预取左右邻居**（画廊同款：浏览到谁谁预热），走同一个 grabZoomFrame
 *   ——缓存命中零成本，翻页时本 effect 取消，最多多跑完当前一帧；
 * - [onImageBounds] 上报本页图片 Fit 后的实际矩形（进出场飞行的落点，只在活跃页有效）；
 *   [dimImage] = 飞行期间藏起自己的图，免得和飞行图叠成双影。
 */
@Composable
private fun StripZoomPage(
    pc: String,
    index: Int,
    count: Int,
    durationSec: Long,
    store: com.open115.pad.data.VideoPreviewStore,
    grabber: com.open115.pad.data.VideoFrameGrabber,
    active: Boolean,
    dimImage: Boolean,
    onImageBounds: (Rect?) -> Unit,
    onTap: () -> Unit,
) {
    val context = LocalContext.current
    val file = remember(pc, index) { store.stripFileFor(pc, index) }
    val mtime = remember(pc, index) { file.lastModified() }
    // 高清帧字节：null = 还在抓或抓不到（停在低清，画廊同款不报错）
    var hdBytes by remember(pc, index) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(active, index) {
        if (!active) return@LaunchedEffect
        // 与列表里那一格同一个取样位置：v2 按落盘的实际起始毫秒换算，旧缓存才走比例公式
        hdBytes = grabber.grabZoomFrame(pc, store.stripFractionFor(pc, index, count, durationSec))
        if (hdBytes != null) {
            for (n in listOfNotNull(
                (index + 1).takeIf { it < count },
                (index - 1).takeIf { it >= 0 },
            )) {
                ensureActive()
                grabber.grabZoomFrame(pc, store.stripFractionFor(pc, n, count, durationSec))
            }
        }
    }
    // 图片 Fit 的落点 = 由帧的宽高比（从解码结果取）+ 页面容器尺寸算出，量到就上报
    var imgState by remember(pc, index) { mutableStateOf<AsyncImagePainter.State?>(null) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(imgState, pageSize, active) {
        if (!active) {
            onImageBounds(null)
            return@LaunchedEffect
        }
        val aspect = (imgState as? AsyncImagePainter.State.Success)?.painter?.intrinsicSize
            ?.takeIf { it.width > 0f && it.height > 0f }
            ?.let { it.width / it.height }
        onImageBounds(aspect?.let { fittedRect(it, pageSize) })
    }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { pageSize = it }
            .pointerInput(Unit) { detectTapGestures { onTap() } },
        contentAlignment = Alignment.Center,
    ) {
        // 飞行期间整块藏起（[dimImage]），落地后归位——两组图同键同帧，无缝衔接
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (dimImage) 0f else 1f }) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(file)
                    .memoryCacheKey("vstrip|$pc|$index|$mtime")
                    .build(),
                contentDescription = "预览帧放大",
                contentScale = ContentScale.Fit,
                onState = { imgState = it },
                modifier = Modifier.fillMaxSize(),
            )
            hdBytes?.let { bytes ->
                AsyncImage(
                    model = bytes,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** 矩形逐边插值：飞行图从瓦片格飞向页面落点（进出场共用，退场即反向） */
internal fun lerpRect(a: Rect, b: Rect, t: Float): Rect = Rect(
    left = a.left + (b.left - a.left) * t,
    top = a.top + (b.top - a.top) * t,
    right = a.right + (b.right - a.right) * t,
    bottom = a.bottom + (b.bottom - a.bottom) * t,
)

/** 给定宽高比的图在容器里 ContentScale.Fit 后的实际显示矩形（居中） */
internal fun fittedRect(aspect: Float, size: IntSize): Rect {
    if (size.width <= 0 || size.height <= 0) return Rect.Zero
    val screenAspect = size.width.toFloat() / size.height
    return if (aspect > screenAspect) {
        val h = size.width / aspect
        Rect(0f, (size.height - h) / 2f, size.width.toFloat(), (size.height + h) / 2f)
    } else {
        val w = size.height * aspect
        Rect((size.width - w) / 2f, 0f, (size.width + w) / 2f, size.height.toFloat())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridCard(
    item: FileItem,
    selectMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    /** null = 不做长按检测（同 FileListRow） */
    onLongClick: (() -> Unit)?,
    /** 大图标模式：兜底图标放大一档，文字随格子自然变大 */
    large: Boolean = false,
    /** 已置顶的文件夹：卡片淡蓝底 + 左上角图钉角标 */
    pinned: Boolean = false,
    /** 非空 = 这次跳转要指认的就是这一张（值是请求序号）：卡片**闪几下淡蓝底 + 蓝描边** */
    highlightSeq: Long? = null,
    /** 新入库红点：缩略图右上角亮红点（设置里开才传 true） */
    newMark: Boolean = false,
) {
    val flash = rememberHighlightFlash(highlightSeq)
    val shape = RoundedCornerShape(16.dp)
    val tint = when {
        flash > 0f -> AppColors.BlueBg.copy(alpha = 0.85f * flash)
        selected -> AppColors.Accent.copy(alpha = 0.16f)
        pinned -> AppColors.Accent.copy(alpha = 0.10f)
        else -> null
    }
    val interaction = remember { MutableInteractionSource() }
    val hapticLong = rememberHaptic(HapticFeedbackConstants.LONG_PRESS)
    Surface(
        modifier = Modifier
            .pressScale(interaction)
            .liquidGlass(shape, elevation = if (flash > 0f) (4f + 4f * flash).dp else 3.dp, tint = tint),
        shape = shape,
        color = Color.Transparent,
        border = if (flash > 0f) {
            androidx.compose.foundation.BorderStroke(
                1.5.dp,
                AppColors.BlueFg.copy(alpha = (0.40f + 0.40f * flash).coerceAtMost(0.8f)),
            )
        } else {
            null
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick?.let { cb -> ({ hapticLong(); cb() }) },
                )
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Thumb(item, Modifier.fillMaxSize(), iconSize = if (large) 64 else 40, newMark = newMark)
                if (pinned) {
                    // 图钉角标放左上角，与右上角的勾选框分区，互不打架
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(2.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(AppColors.Card),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.PushPin,
                            contentDescription = "已置顶",
                            tint = AppColors.AccentDeep,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                if (selectMode) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Checkbox(checked = selected, onCheckedChange = { onClick() })
                    }
                }
            }
            Text(
                item.fn,
                style = MaterialTheme.typography.bodySmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                // 标题恒占两行：一行名的卡不再比两行名的矮，网格卡高度才能对齐
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            )
            // 尺寸行恒占位：文件夹没有尺寸，但占住同一行高，卡片高度才一致
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 18.dp),
            ) {
                if (!item.isDir) {
                    Text(
                        Format.size(item.fs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
