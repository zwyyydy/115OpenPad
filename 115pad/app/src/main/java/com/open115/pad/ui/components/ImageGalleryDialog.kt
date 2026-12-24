package com.open115.pad.ui.components

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.imageLoader
import coil.request.ImageRequest
import com.open115.pad.appContainer
import com.open115.pad.data.ImageMediaItem
import com.open115.pad.data.ImageUrlResolver
import com.open115.pad.ui.theme.WallpaperCropFlow
import com.open115.pad.ui.theme.wallpaperBasePath
import com.open115.pad.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 图片大图画廊：左右翻页 + 渐进式加载 + 双向预加载 + 超大图分块解码。
 *
 * 加载策略（杜绝白屏/黑屏等待）：
 *   第一层：列表已缓存的 thumb 缩略图，进入即显示
 *   第二层：原图直链解析（uo → downurl → thumb 三级链）完成后淡入替换
 *
 * 预加载：浏览第 N 张时，后台解析并预热 N-1 / N+1 的直链与位图缓存。
 *
 * 缓存：两层都按 pick_code 挂 Coil 的磁盘缓存键（见 [diskKeyOf]）—— 关掉画廊再进来、
 * 甚至冷启动重进都能命中本地字节。跨会话省不掉的是直链解析那一步（签名 20 分钟 TTL，
 * 见 ImageUrlResolver），但省掉的是几 MB 的整张重下。
 *
 * 鸟瞰位置图：放大后右下角浮出半透明小图 + 当前视口框（见 [MiniMap]）。
 * 长图/巨图放大到 5x 时最容易"我在图的哪一块"迷失，这个框就是为它做的。
 *
 * 底部胶片条：横排缩略图速览/跳页（见 [GalleryStrip]）。单击屏幕随顶栏一起显隐，
 * 图片放大时让位、缩回 1:1 自动回来；只用列表自带的缩略图，绝不退原图。
 */
/**
 * 注意：不要用 Dialog 承载。平板（expanded）布局下 Dialog 窗口会被侧栏宽度内缩，
 * 盖不住左侧导航。这个组件设计成普通全屏 Composable，由调用方在应用根层级渲染。
 */
/** 打开画廊的一次请求：图片序列 + 起始张 + 目录路径 + 飞行进场的起点（被点瓦片的窗口矩形） */
data class GalleryRequest(
    val items: List<ImageMediaItem>,
    val index: Int,
    val sourcePath: String?,
    val originBounds: ComposeRect? = null,
)

@Composable
fun ImageGalleryDialog(
    items: List<ImageMediaItem>,
    initialIndex: Int,
    resolver: ImageUrlResolver,
    onDismiss: () -> Unit,
    /** 当前图片所在目录（文件页面包屑写法）——详情面板的"所在目录"直接用，不为翻祖先再发请求 */
    sourcePath: String? = null,
    /**
     * 被点的那格瓦片在窗口里的矩形：给了就做**图片飞行**进出场（视频预览浮层同款）——
     * 进场背景压暗 + 瓦片图飞向页面落点（chrome 快到位才淡入），退场反向飞回。
     * null（瓦片没登记到 bounds / 非点击唤起）= 退化成整层交叉溶解。
     */
    originBounds: ComposeRect? = null,
) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    val startIndex = initialIndex.coerceIn(0, items.lastIndex)
    val pagerState = rememberPagerState(initialPage = startIndex) { items.size }
    var chromeVisible by remember { mutableStateOf(true) }
    var dismissProgress by remember { mutableStateOf(0f) }
    /** 当前页处于放大状态（双击/双指）：底部胶片条让位，缩回 1:1 再回来 */
    var pageZoomed by remember { mutableStateOf(false) }
    /** 详情面板开关（顶栏 ⓘ 键）；[wallpaperCropUri] 非空 = 壁纸裁切浮层开着 */
    var showDetails by remember { mutableStateOf(false) }
    var wallpaperCropUri by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // —— 飞行进出场（视频预览浮层同款）：进场 0→1、closing 置位接管为 1→0，走完才真关 ——
    // 所有内部关闭路径（返回键 / 关闭键 / 拖拽到底）都先走 requestClose 播退场飞行，
    // onDismiss 只在动画走完后由 LaunchedEffect 调 —— 它在 AppRoot 那边是"清状态"。
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    /**
     * 退场快照：关闭那一刻正在看的那张（页索引）+ 它的瓦片在窗口里的矩形。
     * 退场飞行要"飞回当前这张的瓦片"——翻页之后起始张的瓦片已经不对应了；
     * 列表在浮层后面没有滚动，登记表里的矩形就是屏幕上的真实位置。
     * 瓦片已滚出屏幕（LazyList 注销了组合）时矩形为 null，退场退化成淡出。
     */
    var exitSnapshot by remember { mutableStateOf<Pair<Int, ComposeRect?>?>(null) }
    val requestClose: () -> Unit = {
        if (!closing) {
            val pc = items.getOrNull(pagerState.currentPage)?.pickCode
            val bounds = pc?.let { GalleryOriginBounds.get(it) }
            exitSnapshot = pagerState.currentPage to bounds
            // 瓦片不在屏上（翻出去太多被 LazyList 注销，登记表里没有矩形）：
            // 请文件列表滚动到这张 —— 列表跟着退场一起动，瓦片重新进入组合登记
            // bounds 后，退场飞行才有落点；退出后列表也正好停在浏览到的那张上
            if (bounds == null && pc != null) GalleryScrollRequest.request(pc)
            closing = true
        }
    }
    LaunchedEffect(closing) {
        if (closing) {
            // ★ 远页退场：落点没登记（瓦片在屏外）时把退场拉长到 900ms，给列表的滚动与
            //   瓦片的登记留足时间——**单条连续曲线一次跑完，中途不停**。早期版本跑到 0.7
            //   停住等登记，等到了再继续：那个停-走-停就是用户看到的"顿一下"。
            //   飞行在落点登记的那一帧自动压缩进剩余窗口（arriveT 机制），与列表滚动同步。
            //   900ms 内滚动还没到位（极远 + 列表找不到条目）就照常收尾，hero 随整体淡出。
            val far = exitSnapshot?.second == null
            progress.animateTo(
                0f,
                if (far) {
                    tween(900, easing = CubicBezierEasing(0.6f, 0f, 0.4f, 1f))
                } else {
                    STRIP_ZOOM_EXIT
                },
            )
            onDismiss()
        } else {
            // 等首帧真正画完再起跑。浮层的首次组合偏重（Pager + 缩放层 + Coil 首次执行），
            // 不等的话动画先跑、上屏时进度已跳到中途——开局就是"半暗 + 图已飞出半程"，
            // 用户看到的就是进场闪一下。首帧按兵不动（背景 alpha 0、hero 停在瓦片矩形上
            // 与列表像素一致），第二帧动画从 0 起跑就顺滑了。
            awaitFrame()
            progress.animateTo(1f, STRIP_ZOOM_ENTER)
        }
    }

    // 浏览图片时，系统返回键 = 退出浏览（优先级高于文件页的目录返回）
    androidx.activity.compose.BackHandler { requestClose() }

    // 画廊期间确保系统栏收起。**退出时同样 hide 而不是 show**：
    // App 的全局策略是沉浸式（MainActivity 在 onCreate 与每次拿到焦点都 hideSystemBars，
    // 状态栏只在用户下滑时以半透明浮层临时唤出）。早先这里退出时无条件 show ——
    // 那是主界面还显示状态栏的年代写的；后来全局改成沉浸式这段没跟着改，
    // 结果退出画廊就把状态栏顶了出来，而且 onWindowFocusChanged 不会因此触发
    // （焦点本来就在本 Activity），那条状态栏要一直挂到下一次窗口焦点变化才被压回去。
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            // 跟随全局策略再收一遍：万一进画廊时状态栏正被临时唤出，离开时也保证是收起态
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // 飞行目标：当前活跃页图片 Fit 后的实际矩形（页面量了上报）。退场时人可能已翻到别的张——
    // 飞行只在"还在起始那张"时玩得转，翻走了就纯淡出。
    // heroState/rootSize：页面没量到时的兜底落点（飞行图自己解码的宽高比 + 全屏尺寸）
    var targetRect by remember { mutableStateOf<ComposeRect?>(null) }
    var heroState by remember { mutableStateOf<AsyncImagePainter.State?>(null) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val t = progress.value
    // hero 在场条件：
    // - 进场：飞行中（t<1）必然在场；**落地后若页面图还没真正渲染出来**（targetRect 为空
    //   = 页面 imgState 尚未 Success），hero 继续以满 alpha 顶在同一位置——等页面图就位
    //   （targetRect 到位，同一张位图同一个矩形）才像素级替换。
    // - 退场：快照里拿得到当前张的瓦片矩形就全程在场（图由 hero 扛着飞回去），
    //   翻到瓦片已注销的远页才退化成纯淡出。
    val heroActive = when {
        // 退场：有当前张就在场——落点矩形可能要等列表滚动登记（见下），先按住全屏等
        closing -> exitSnapshot?.first != null
        else -> originBounds != null && (progress.value < 1f || targetRect == null)
    }
    // 飞行的图源页：进场 = 被点的那格；退场 = 关闭时正在看的那张（快照定格）。
    // 起点矩形在 hero 渲染处现算（退场时它可能要等列表滚动登记）
    val heroPageIndex = if (closing) exitSnapshot?.first ?: startIndex else startIndex

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { rootSize = it },
    ) {
        // ① 背景压暗：进出都走满全程匀速；拖拽退出的渐隐叠乘在这里
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = progress.value * (1f - dismissProgress * 0.75f)
                }
                .background(Color.Black),
        )

        // ② 内容层（分页 + chrome + 详情面板 + 胶片条）：进场先让图飞（前 55% 不显），快到位再淡入；
        //    没有锚点格（拿不到瓦片 bounds）就退化成整层交叉溶解
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (originBounds == null) {
                        progress.value
                    } else {
                        ((progress.value - 0.55f) / 0.45f).coerceIn(0f, 1f)
                    }
                },
        ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { items[it].fileId ?: "img_$it" },
        ) { page ->
            GalleryPage(
                item = items[page],
                resolver = resolver,
                active = page == pagerState.targetPage,
                onTap = { chromeVisible = !chromeVisible },
                onZoomChange = { pageZoomed = it },
                onDismissRequest = requestClose,
                onDismissProgress = { dismissProgress = it },
                // 飞行期间当前页自己的图要藏起来（与飞行图叠成双影）。
                // ★ 进场收尾（p≥0.9）就现身：与 hero 的落地淡出**交叠**——两者是同一张位图，
                //   交叉溶解读不出来；若等到 t=1 才解 dim，hero 已淡到 0.0x 而页面还藏着，
                //   中间必有一段"hero≈0 且页面≈0"的黑谷（录屏逐帧实测，亮度掉到 4）。
                //   退场（closing）期间当前页整段保持 dim：图由 hero 扛着飞回去。
                dimImage = heroActive && page == pagerState.currentPage &&
                    (closing || progress.value < 0.9f),
                onImageBounds = { rect -> if (page == pagerState.targetPage) targetRect = rect },
            )
        }

        // 顶部栏：关闭 + 文件名 + 页码（单击屏幕显隐）。
        // 不再铺整条半透明黑带——那条带子会压在画面上，观感很脏。
        // 可读性改由文字/图标的描边阴影保证：文字用 TextStyle.shadow（跟字形走），
        // 图标画两层（底层黑、上层白）模拟描边。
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
                            modifier = Modifier.offset(0.5.dp, 0.5.dp),
                        )
                        Icon(Icons.Outlined.Close, "关闭", tint = Color.White)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        items.getOrNull(pagerState.currentPage)?.fileName ?: "",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            shadow = CHROME_TEXT_SHADOW,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${pagerState.currentPage + 1} / ${items.size}",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            shadow = CHROME_TEXT_SHADOW,
                        ),
                    )
                }
                // 详情键：这张图的完整信息 + 设为应用壁纸（见 [ImageDetailPanel]）
                IconButton(onClick = { showDetails = !showDetails }) {
                    Box {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier.offset(0.5.dp, 0.5.dp),
                        )
                        Icon(Icons.Outlined.Info, "图片详情", tint = Color.White)
                    }
                }
            }
        }

        // 详情面板：贴底卡片。单击屏幕只切顶栏显隐，面板由 ⓘ / 「关闭」按钮开关
        AnimatedVisibility(
            visible = showDetails,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            items.getOrNull(pagerState.currentPage)?.let { current ->
                ImageDetailPanel(
                    item = current,
                    index = pagerState.currentPage,
                    total = items.size,
                    sourcePath = sourcePath,
                    resolver = resolver,
                    onSetWallpaper = { url ->
                        showDetails = false
                        wallpaperCropUri = url
                    },
                    onClose = { showDetails = false },
                )
            }
        }

        // 底部胶片条：缩略图速览 + 跳页（与媒体库剧照浏览的 FanartStrip 同款交互）。
        // 单击屏幕随顶栏一起显隐；当前页处于放大状态（双击/双击捏合）时让位，缩回 1:1 自动回来；
        // 详情面板开着时也让位（两者都贴底，叠一起会互相盖）
        AnimatedVisibility(
            visible = chromeVisible && !showDetails && !pageZoomed,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            GalleryStrip(
                thumbs = items.map { it.thumbnailUrl },
                current = pagerState.currentPage,
                onSelect = { i -> scope.launch { pagerState.scrollToPage(i) } },
                labelFor = { formatLabel(items[it]) },
            )
        }
        }

        // ③ 飞行图：进场 = 起始那格的图，退场 = 关闭时正在看的那张（同一 model 同一显式
        //    内存键，Coil 内存命中、进页立即可见）。缩略图是原图的方形裁剪，落点却是整张
        //    原图的 Fit 矩形——内容对不齐的部分交给落地前的短交叉溶解（页面整层此时正
        //    淡入），读起来是"裁剪展开成整张"，媒体库海报同款观感。
        if (heroActive) {
            // 目标落点：页面量了上报；页面还没量到（首帧）就用飞行图自己解码出的宽高比
            // 对全屏算——同一张图同一个 Fit 容器，算出来是同一个矩形
            val target = targetRect ?: run {
                val intrinsic = (heroState as? AsyncImagePainter.State.Success)?.painter?.intrinsicSize
                intrinsic?.takeIf { it.width > 0f && it.height > 0f }
                    ?.let { fittedRect(it.width / it.height, rootSize) }
            }
            // 飞行起点：进场 = 被点的那格；退场 = 快照的瓦片矩形，**没登记到时活读登记表**
            // ——远页退场会等列表滚动把瓦片滚进视野，bounds 是滚动中途才出现的（快照定格
            // 永远是 null，飞行就没了——第一版栽在这）。首次出现的时刻记为到达点，飞行
            // 压缩进剩余的退场窗口（t/t_arrive），与列表的滚动保持同步；还没登记到就
            // **按住全屏等**（背景 0.7 下列表正在滚过来找它）。
            val tile = when {
                !closing -> originBounds
                exitSnapshot?.second != null -> exitSnapshot?.second
                else -> items.getOrNull(exitSnapshot?.first ?: startIndex)?.pickCode
                    ?.let { GalleryOriginBounds.get(it) }
            }
            val arriveT = remember(exitSnapshot?.second != null, tile != null) {
                if (closing && progress.value < 1f) progress.value else 1f
            }
            val rect: ComposeRect? = when {
                target == null -> null
                tile != null -> lerpRect(tile, target, (t / arriveT).coerceIn(0f, 1f))
                closing -> target
                else -> null
            }
            if (rect != null) {
                AsyncImage(
                    model = previewRequest(context, items[heroPageIndex]),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onState = { heroState = it },
                    modifier = Modifier
                        .graphicsLayer {
                            // 淡出相位按方向反装：进场是"落地前 10% 才淡"（与页面交叉溶解），
                            // 退场必须反过来——起飞时立即可见（页面图已藏、hero 再不显就是
                            // 闪黑），归位那一刻才淡出到瓦片上。
                            // 落地后按住（heroActive 的 hold 分支）恒为 1，直到页面图就位。
                            alpha = if (progress.value < 1f) {
                                if (closing) (t / 0.1f).coerceIn(0f, 1f)
                                else ((1f - t) / 0.1f).coerceIn(0f, 1f)
                            } else 1f
                        }
                        .offset {
                            IntOffset(rect.left.roundToInt(), rect.top.roundToInt())
                        }
                        .size(
                            width = with(LocalDensity.current) { rect.width.toDp() },
                            height = with(LocalDensity.current) { rect.height.toDp() },
                        ),
                )
            }
        }
    }

    // 壁纸裁切浮层：复用设置页那套（横竖各裁一次，全部完成才落偏好；
    // 直链交给 Coil 解码，画廊刚显示过这张图，缓存直接命中）
    wallpaperCropUri?.let { url ->
        WallpaperCropFlow(
            uri = url,
            onFinished = {
                wallpaperCropUri = null
                scope.launch {
                    context.appContainer.appPrefs.setWallpaper(wallpaperBasePath(context))
                    Toast.makeText(
                        context,
                        "已设为应用壁纸（遮罩与模糊在设置 → 界面显示里调）",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
            onCancelled = { wallpaperCropUri = null },
        )
    }

    // 双向预加载：翻到第 N 张时解析并预热 N-1 / N+1 的直链与位图缓存
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collectLatest { page ->
            val neighbours = listOfNotNull(items.getOrNull(page - 1), items.getOrNull(page + 1))
            // 列表里没带原图直链(uo)的项才需要 downurl 解析；
            // pick_code 支持逗号分隔多个（文档 §25），一次请求解析完相邻两张
            resolver.prefetch(
                neighbours.filter { it.originUrl.isNullOrBlank() }.mapNotNull { it.pickCode },
            )
            for (n in neighbours) {
                // 超大图不在这里预热：它根本不走 Coil（HugeImage 自己拉字节落盘做分块解码），
                // 给它 enqueue 等于把几十 MB 原图白下一遍到 Coil 缓存里，随后还会被重下一份
                if (n.isHugeBySize) continue
                val url = resolver.resolveOrigin(n) ?: continue
                // 键要和正式加载时一致，否则预热下来的字节正式加载时命中不到
                context.imageLoader.enqueue(originRequest(context, n, url))
            }
        }
    }
}

/**
 * 磁盘缓存的**稳定键**：与直链签名无关，用 pick_code（没有就退 fid）。
 *
 * 为什么必须换键：Coil 默认拿 URL 当磁盘缓存键，而 115 的直链每次解析都会换签名
 * （`uo` 每次列目录变、downurl 每次请求变）—— 于是关掉画廊再进来、或者杀掉进程重进，
 * 键就变了，Coil 必然 miss，几 MB 的原图整张重新下一遍。换成 pick_code 之后签名怎么变
 * 都命中同一份缓存，与超大图的 huge_img、媒体库的 media_img 是同一套"稳定 key"思路。
 *
 * [kind] 必须区分缩略图与原图：两者是**不同的字节**（缩略图是方形裁剪的小图），
 * 共用一个键会让原图位置渲染出缩略图，而且永远刷不掉（缓存一直命中）。
 */
private fun diskKeyOf(item: ImageMediaItem, kind: String): String? =
    (item.pickCode ?: item.fileId)?.let { "$it|$kind" }

/**
 * 原图请求。**只覆盖 diskCacheKey，不碰 memoryCacheKey**：
 *
 * 内存缓存故意沿用 Coil 默认键（里面含请求尺寸）—— 全屏原图与右下角鸟瞰图是两个尺寸，
 * 共用一个内存键会让先解码的那张小图污染另一处（鸟瞰图会把全屏画面顶成糊的）。
 * 而内存缓存只在进程内有效、且进程内 URL 本来就不变，不覆盖也照样命中；
 * 需要跨会话复用的只有磁盘那一层。
 */
private fun originRequest(context: Context, item: ImageMediaItem, url: String): ImageRequest {
    val builder = ImageRequest.Builder(context).data(url)
    diskKeyOf(item, "origin")?.let { builder.diskCacheKey(it) }
    return builder.build()
}

/**
 * 大图首帧的缩略图请求。
 * `preview` 可能是 thumb、也可能（该文件没有 thumb 时）退回原图，键要跟着走 ——
 * 否则会把整张原图当成缩略图存进 "|thumb" 键下，正式加载原图时又下一份。
 */
private fun previewRequest(context: Context, item: ImageMediaItem): ImageRequest? {
    val url = item.preview ?: return null
    val kind = if (!item.thumbnailUrl.isNullOrBlank()) "thumb" else "origin"
    val builder = ImageRequest.Builder(context).data(url)
    diskKeyOf(item, kind)?.let { builder.diskCacheKey(it) }
    // 显式内存键与列表瓦片共用（Items.kt 的 Thumb 给图片条目挂 "gallery|pick_code"）：
    // Coil 默认内存键含请求尺寸，瓦片解码过的位图这里复用不了，飞行起飞那几帧 hero
    // 无图可显 = 闪黑（用户报过）。同键之后瓦片 → 飞行图 → 页面首帧三处同一张位图，
    // 起飞零等待、落地无缝衔接。代价：页面首帧用的是瓦片尺寸的小图（略糊），
    // 原图层就位后即被顶掉，与"缩略图打底"的原设计一致。
    (item.pickCode ?: item.fileId)?.let { builder.memoryCacheKey("gallery|$it") }
    return builder.build()
}

/**
 * 图片详情面板：把列表响应里能翻的都翻出来 —— 文件名 / 大小 / 像素尺寸与比例 / 格式 /
 * 所在目录 / 位置 / 文件 ID / 三个时间戳 / pick_code / SHA-1 / 缩略图有无 / 星标，
 * 外加「设为应用壁纸」。
 *
 * 除像素尺寸（Coil 解码，命中画廊缓存）外**全部来自列表响应**，零额外请求；
 * 所在目录由调用方从文件页面包屑带进来，不为"翻祖先"去反查接口。内容可能超屏，面板内滚动。
 */
@Composable
private fun ImageDetailPanel(
    item: ImageMediaItem,
    index: Int,
    total: Int,
    sourcePath: String?,
    resolver: ImageUrlResolver,
    onSetWallpaper: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var url by remember(item) { mutableStateOf<String?>(null) }
    var dims by remember(item) { mutableStateOf<IntSize?>(null) }
    var loading by remember(item) { mutableStateOf(true) }

    LaunchedEffect(item) {
        loading = true
        url = runCatching { resolver.resolveOrigin(item) }.getOrNull()
        dims = withContext(Dispatchers.IO) {
            runCatching {
                val u = url ?: return@runCatching null
                val r = context.imageLoader.execute(
                    ImageRequest.Builder(context).data(u).allowHardware(false).size(2048).build(),
                )
                (r.drawable as? BitmapDrawable)?.bitmap?.let { IntSize(it.width, it.height) }
            }.getOrNull()
        }
        loading = false
    }

    Surface(
        color = Color.Black.copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                item.fileName,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            DetailSection("基本信息")
            DetailRow("大小", Format.size(item.fileSize) + "（${item.fileSize} 字节）")
            DetailRow(
                "像素尺寸",
                dims?.let { "${it.width} × ${it.height}${ratioLabel(it.width, it.height)}" }
                    ?: if (loading) "读取中…" else "未知",
            )
            DetailRow("格式", formatLabel(item))
            if (item.starred) DetailRow("星标", "已标星")

            DetailSection("位置")
            DetailRow("所在目录", sourcePath?.takeIf { it.isNotBlank() } ?: "—")
            DetailRow("第几张", "第 ${index + 1} / $total 张")
            DetailRow("文件 ID", item.fileId ?: "—")

            DetailSection("时间")
            DetailRow("修改时间", timeLabel(item.upt))
            if (item.uppt > 0 && item.uppt != item.upt) DetailRow("上传时间", timeLabel(item.uppt))
            if (item.uet > 0 && item.uet != item.upt && item.uet != item.uppt) {
                DetailRow("uet", timeLabel(item.uet))
            }

            DetailSection("技术信息")
            DetailRow("pick_code", item.pickCode ?: "—")
            DetailRow("SHA-1", item.sha1 ?: "—")
            DetailRow("缩略图", if (item.thumbnailUrl != null) "有" else "无")

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onClose) {
                    Text("关闭", color = Color.White.copy(alpha = 0.85f))
                }
                Button(onClick = { url?.let(onSetWallpaper) }, enabled = url != null) {
                    Text("设为应用壁纸")
                }
            }
        }
    }
}

/** 详情面板的分组标题 */
@Composable
private fun DetailSection(title: String) {
    Spacer(Modifier.height(12.dp))
    Text(
        title,
        color = Color.White.copy(alpha = 0.45f),
        style = MaterialTheme.typography.labelSmall,
    )
    Spacer(Modifier.height(2.dp))
}

/** 详情面板的一行：左标签 + 右值 */
@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(76.dp),
        )
        Text(
            value,
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 时间戳 → 显示文本（0/无效给占位） */
private fun timeLabel(ms: Long): String = if (ms > 0) Format.dateTime(ms) else "—"

/** 扩展名 → 可读格式名 */
private fun formatLabel(item: ImageMediaItem): String = when (item.ext) {
    "jpg", "jpeg" -> "JPEG"
    "png" -> "PNG"
    "gif" -> "GIF"
    "bmp" -> "BMP"
    "webp" -> "WebP"
    "heic" -> "HEIF"
    "avif" -> "AVIF"
    "tiff" -> "TIFF"
    null, "" -> "未知"
    else -> item.ext.uppercase()
}

/** 宽高比：能约成小整数就写 "a:b"，否则写 "x.xx:1" */
private fun ratioLabel(w: Int, h: Int): String {
    if (w <= 0 || h <= 0) return ""
    val g = gcd(w, h)
    val a = w / g
    val b = h / g
    return if (a <= 40 && b <= 40) " · $a:$b"
    else " · " + String.format(java.util.Locale.US, "%.2f:1", w.toFloat() / h)
}

/** 最大公约数（比例约分用；0 兜底成 1 免得除零） */
private fun gcd(a: Int, b: Int): Int {
    var x = a
    var y = b
    while (y != 0) {
        val t = x % y
        x = y
        y = t
    }
    return if (x == 0) 1 else x
}

@Composable
private fun GalleryPage(
    item: ImageMediaItem,
    resolver: ImageUrlResolver,
    active: Boolean,
    onTap: () -> Unit,
    /** 放大状态（双击/双指）变化时上报宿主：底部胶片条要让位。只有当前页会上报 */
    onZoomChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    onDismissProgress: (Float) -> Unit,
    /** 飞行期间藏起本页的图（飞行图与页面图同键同帧，叠一起会成双影）。只有起始张会为 true */
    dimImage: Boolean,
    /** 上报本页图片 Fit 后的实际矩形：飞行进出场的目标落点，只在活跃页有效 */
    onImageBounds: (ComposeRect?) -> Unit,
) {
    val context = LocalContext.current
    val zoomState = remember(item) { ZoomState() }
    var originUrl by remember(item) { mutableStateOf<String?>(null) }
    var originReady by remember(item) { mutableStateOf(false) }
    /** 超大图落盘后的本地文件：鸟瞰图直接复用它，不再走一次网络 */
    var cachedFile by remember(item) { mutableStateOf<File?>(null) }
    // 飞行落点要用的页面尺寸与本页图的宽高比
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    var imgState by remember(item) { mutableStateOf<AsyncImagePainter.State?>(null) }

    // 只有成为当前页才解析，避免 Pager 预组合相邻页时抢跑打满频控
    LaunchedEffect(item, active) {
        if (active && originUrl == null) originUrl = resolver.resolveOrigin(item)
    }

    // 放大状态上报。相邻页也会被 Pager 预组合，它们的 zoomState 与"用户正在看的那张"无关，
    // 所以只有当前页上报；换页后新页的组合会立刻上报一次初值，状态不会跨页残留
    LaunchedEffect(item, active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { zoomState.isZoomed }.collect { onZoomChange(it) }
    }

    // 两个请求都挂上稳定磁盘键（见 [diskKeyOf]）：关掉画廊再进来 / 冷启动重进，
    // 直链签名变了也命中同一份磁盘缓存。鸟瞰图与原图共用同一个 model，
    // 顺带省掉鸟瞰图那次独立的网络请求。
    val previewModel = remember(item) { previewRequest(context, item) }
    val originModel = remember(item, originUrl) {
        originUrl?.takeIf { !item.isHugeBySize }?.let { originRequest(context, item, it) }
    }

    // 飞行落点上报：本页图的 Fit 矩形 = 图的宽高比（解码后取）+ 页面容器尺寸。只在活跃页上报，
    // 翻走时清掉——退场飞行只在"还在起始那张"时玩得转
    LaunchedEffect(imgState, pageSize, active) {
        if (!active) {
            onImageBounds(null)
            return@LaunchedEffect
        }
        val intrinsic = (imgState as? AsyncImagePainter.State.Success)?.painter?.intrinsicSize
        val aspect = intrinsic?.takeIf { it.width > 0f && it.height > 0f }?.let { it.width / it.height }
        onImageBounds(aspect?.let { fittedRect(it, pageSize) })
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { pageSize = it },
    ) {
        ZoomableBox(
            state = zoomState,
            modifier = Modifier.fillMaxSize(),
            onTap = onTap,
            onDismissRequest = onDismissRequest,
            onDismissProgress = onDismissProgress,
        ) {
            // 飞行期间整块藏起（起始张）：飞行图与页面图同键同帧，叠一起会成双影
            Box(Modifier.matchParentSize().graphicsLayer { alpha = if (dimImage) 0f else 1f }) {
                // ★ 缩略图 → 原图的交接：**原图从上面淡入盖住缩略图，缩略图永不淡出**。
                //   早期两版都栽在这：硬切（originReady 一翻 thumb 直接 alpha 0）和互补交叉
                //   溶解（thumb alpha = 1-originAlpha）都会出现"thumb 没了、origin 还没画出来"
                //   的黑谷——原图从 onSuccess 到实际首帧绘制有 ~180ms 的滞后（录屏逐帧实测）。
                //   thumb 恒为 alpha 1 垫底后，无论 origin 何时首绘，画面上永远有图；
                //   origin 不透明度到 1 时 thumb 被完全盖住，无需移除。
                val originAlpha by animateFloatAsState(
                    targetValue = if (originReady) 1f else 0f,
                    animationSpec = tween(180),
                    label = "galleryOriginSwap",
                )
                // 第一层：缩略图。列表页已经加载过它，大图首帧必然有内容（恒垫底）
                AsyncImage(
                    model = previewModel,
                    contentDescription = item.fileName,
                    contentScale = ContentScale.Fit,
                    // onState 与 onSuccess 分属两个重载不能并存：状态整份存给 imgState
                    // （飞行落点上报用），成功态顺手喂 zoomState 的 fit 计算
                    onState = { s ->
                        imgState = s
                        (s as? AsyncImagePainter.State.Success)?.let {
                            if (!item.isHugeBySize) {
                                val i = it.painter.intrinsicSize
                                zoomState.onIntrinsic(i.width.toInt(), i.height.toInt())
                            }
                        }
                    },
                    modifier = Modifier.matchParentSize(),
                )

                val origin = originUrl
                if (origin != null) {
                    // 超大图（>10MB）→ 分块解码，整张原图不进内存
                    if (item.isHugeBySize) {
                        HugeImage(
                            url = origin,
                            // 落盘用稳定标识命名，避免签名 URL 一变就重下一份
                            cacheKey = item.pickCode ?: item.fileId ?: origin,
                            resolver = resolver,
                            zoomState = zoomState,
                            onReady = { originReady = true },
                            onCached = { cachedFile = it },
                            modifier = Modifier
                                .matchParentSize()
                                .graphicsLayer { alpha = originAlpha },
                        )
                    } else {
                        AsyncImage(
                            model = originModel,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            onSuccess = { s ->
                                val i = s.painter.intrinsicSize
                                zoomState.onIntrinsic(i.width.toInt(), i.height.toInt())
                                originReady = true
                            },
                            modifier = Modifier
                                .matchParentSize()
                                .graphicsLayer { alpha = originAlpha },
                        )
                    }
                }
            }
        }

        // 鸟瞰位置图：只有放大后才出现（scale==1 时视口就是整张图，画出来是废话）。
        // 刻意放在 ZoomableBox **之外**——它必须待在未被变换的图层里，
        // 跟着图片一起缩放平移就没法当"位置参照"了。
        AnimatedVisibility(
            visible = zoomState.isZoomed && originUrl != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                // 下拉关闭时整屏都在渐隐，鸟瞰图也得跟着淡出，否则会孤零零悬在暗下去的图上
                .graphicsLayer { alpha = 1f - zoomState.dismissProgress },
        ) {
                    MiniMap(
                        zoomState = zoomState,
                        model = if (item.isHugeBySize) cachedFile else originModel,
                    )
        }

        // 原图解析中（缩略图已经显示，所以只给一个轻量指示）
        if (active && originUrl == null) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp),
                strokeWidth = 2.dp,
                color = Color.White,
            )
        }
    }
}

/** 鸟瞰图的最大尺寸：长图 / 全景图都按比例收进这个框，不会顶到屏幕上沿或压成一条线 */
private val MINIMAP_MAX_W = 88.dp
private val MINIMAP_MAX_H = 118.dp

/** 胶片条单张的宽度（16:9 框）。与高度一起恒定，选中态只改描边与透明度，滑动时行不会抖 */
private val STRIP_ITEM_W = 62.dp

/**
 * 底部胶片条（与媒体库剧照浏览的 FanartStrip 同款交互）：横排缩略图，当前张高亮，
 * 点一下跳过去；当前张自动滚进视野（`animateScrollToItem(index - 2)` 让它大致落在中间）。
 *
 * 图源**只用列表自带的方形缩略图**（[ImageMediaItem.thumbnailUrl]）：
 * 胶片条一屏可能排几十张，任何一张退回原图都是几 MB 白下，还都是 downurl 之外的白载荷；
 * 没有 thumb 的文件显示占位底 + 格式名，**绝不解析直链**。磁盘键与大图首帧那份缩略图相同
 * （`pick_code|thumb`，见 [diskKeyOf]），文件页网格/大图首帧已经拉过的直接命中。
 *
 * 半透明：未选中张 0.6 透明度压在一道自下而上的压暗渐变上，选中张全不透明 + 主色描边。
 */
@Composable
/**
 * 底部胶片条：横排缩略图速览 + 跳页（与媒体库剧照浏览的 FanartStrip 同款交互）。
 *
 * **泛化签名**：缩略图模型由调用方给（Coil 能吃的都行 —— URL / File / 配好键的
 * [ImageRequest]），画廊喂图片的 thumb、预览条帧放大浮层喂本机帧文件；哪格模型是 null
 * 就用 [labelFor] 的文字占位。自带的压暗渐变、选中描边、未选中半透明、自动滚到当前
 * —— 都是画廊原样，不因复用而走样。
 */
internal fun GalleryStrip(
    thumbs: List<Any?>,
    current: Int,
    onSelect: (Int) -> Unit,
    labelFor: (Int) -> String = { "" },
) {
    val listState = rememberLazyListState()
    /** 胶片条视口宽度：判断"装得下→居中"用 */
    var viewportPx by remember { mutableStateOf(-1) }
    LaunchedEffect(current) {
        listState.animateScrollToItem((current - 2).coerceAtLeast(0))
    }
    // 单张缩略格：居中分支与滚动分支共用（两个分支渲染同一套内容）
    val stripItem: @Composable (Int) -> Unit = { i ->
        val thumb = thumbs.getOrNull(i)
        val selected = i == current
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier
                .width(STRIP_ITEM_W)
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.10f))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White.copy(alpha = 0.28f)
                    },
                    shape = shape,
                )
                .graphicsLayer { alpha = if (selected) 1f else 0.6f }
                .clickable { onSelect(i) },
        ) {
            if (thumb != null) {
                AsyncImage(
                    model = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    labelFor(i),
                    color = Color.White.copy(alpha = 0.5f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { viewportPx = it.width }
            // 很轻的一道自下而上的压暗：未选中张是半透明的，底下画面若很亮，
            // 相邻两张之间的缝会看不清边界
            .background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))),
            ),
    ) {
        // 数量少装不满时整组**居中**（普通 Row + Center，必然居中）；数量多溢出才用
        // LazyRow 滚动。★ 不用 LazyRow 的 spacedBy(alignment)：Lazy 布局只取它的间距、
        // 对齐部分不生效（居中需求实测没效果后才改的双分支）。
        val contentPx = with(LocalDensity.current) {
            (STRIP_ITEM_W * thumbs.size + 6.dp * ((thumbs.size - 1).coerceAtLeast(0)) + 24.dp).toPx()
        }
        if (contentPx <= viewportPx) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(thumbs.size) { i -> stripItem(i) }
            }
        } else {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(thumbs) { i, _ -> stripItem(i) }
            }
        }
    }
}

/**
 * 胶片条的缩略图请求。键与大图首帧那份缩略图相同 —— 同一个磁盘键指向同一份字节，
 * 已经拉过的缩略图在这里零下载命中（[previewRequest] 与它共用 `pick_code|thumb`）。
 */
private fun stripThumbRequest(context: Context, item: ImageMediaItem): ImageRequest {
    val builder = ImageRequest.Builder(context).data(item.thumbnailUrl)
    diskKeyOf(item, "thumb")?.let { builder.diskCacheKey(it) }
    return builder.build()
}

/**
 * 顶部信息（文件名 / 页码）的字形阴影：去掉半透明黑带之后，
 * 在亮色图片上的可读性全靠它。跟字形走的阴影比铺一层背景带干净得多。
 */
private val CHROME_TEXT_SHADOW = Shadow(
    color = Color.Black.copy(alpha = 0.75f),
    offset = Offset(1f, 1f),
    blurRadius = 3f,
)

/**
 * 鸟瞰位置图：整张图的半透明缩略 + 当前视口框。
 *
 * [model] 就是当前这张图本身，且**容器长宽比 == 图片长宽比**，
 * 配合 ContentScale.Fit 等于原样画整张图（不裁切、不留黑边），位置框才能和画面对得上：
 * - 超大图 → 本地缓存文件（resolver 已落盘，零额外请求）
 * - 普通图 → 原图 URL（命中 Coil 缓存；只在放大后才会组合出来，不是每张图都加载）
 *
 * 注意：这里**不能**用列表自带的 thumb——它是方形裁剪的，比例与原图不一致，
 * 拿它当鸟瞰底图会系统性地框错位置（跟 fitRatio 那个坑同源）。
 */
@Composable
private fun MiniMap(zoomState: ZoomState, model: Any?, modifier: Modifier = Modifier) {
    val iw = zoomState.intrinsic.width
    val ih = zoomState.intrinsic.height
    if (iw <= 0f || ih <= 0f) return

    val density = LocalDensity.current
    val maxW = with(density) { MINIMAP_MAX_W.toPx() }
    val maxH = with(density) { MINIMAP_MAX_H.toPx() }
    val aspectFit = minOf(maxW / iw, maxH / ih)
    val w = with(density) { (iw * aspectFit).toDp() }
    val h = with(density) { (ih * aspectFit).toDp() }
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier
            .size(w, h)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Color.White.copy(alpha = 0.35f), shape),
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.8f },
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val f = visibleFraction(zoomState) ?: return@Canvas
            drawRect(
                color = Color.White.copy(alpha = 0.92f),
                topLeft = Offset(f.left * size.width, f.top * size.height),
                size = Size(f.width * size.width, f.height * size.height),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

/**
 * 当前视口在"整张图"上的归一化位置（0..1），给鸟瞰图的位置框用。
 *
 * 与 [decodeVisible] 是同一套坐标换算，改一处务必同步改另一处：
 * 内容按 ContentScale.Fit 居中放进视口（左上角 left/top），
 * 再绕视口中心缩放到 scale、最后平移 offset（graphicsLayer 默认变换原点就是中心）。
 *
 * 视口坐标 v 反算回内容坐标：
 *   content = (v - 视口中心 - offset) / scale + 视口中心 - 内容左上角
 *
 * 返回 null 表示尺寸还没就位（算不出来），调用方直接不画框。
 */
private fun visibleFraction(zs: ZoomState): ComposeRect? {
    val vw = zs.viewport.width
    val vh = zs.viewport.height
    val cw = zs.content.width
    val ch = zs.content.height
    if (vw <= 0f || vh <= 0f || cw <= 0f || ch <= 0f || zs.scale <= 0f) return null

    val cx = vw / 2f
    val cy = vh / 2f
    val left = (vw - cw) / 2f
    val top = (vh - ch) / 2f
    fun fx(v: Float) = ((v - cx - zs.offset.x) / zs.scale + cx - left).coerceIn(0f, cw)
    fun fy(v: Float) = ((v - cy - zs.offset.y) / zs.scale + cy - top).coerceIn(0f, ch)

    val x1 = fx(0f)
    val y1 = fy(0f)
    val x2 = fx(vw)
    val y2 = fy(vh)
    if (x2 - x1 <= 0.5f || y2 - y1 <= 0.5f) return null
    return ComposeRect(x1 / cw, y1 / ch, x2 / cw, y2 / ch)
}

/**
 * 超大图渲染：BitmapRegionDecoder 只解码可视区域，整张原图永远不进内存。
 *
 * 对齐思路（最容易画错位置的地方）：
 * 块图绘制在 **适配坐标系（fit space）**——即"图片按 ContentScale.Fit 铺满后"的坐标系——
 * 再由外层 ZoomableBox 的 graphicsLayer 统一做缩放/平移。只需要一套变换，
 * 块图与底层整图天然对齐，解码误差只表现为轻微模糊而不是错位。
 *
 * fit 坐标 ↔ 原图像素 的换算：
 *   fit.x = 视口中心.x - 内容宽/2 + 原图.x * fitRatio
 *   原图.x = (fit.x - 视口中心.x + 内容宽/2) / fitRatio
 */
@Composable
private fun HugeImage(
    url: String,
    /**
     * 落盘缓存的稳定 key（pick_code / fid）。**不能用 url**：
     * 115 的原图直链带签名、每次列表响应都会变，用 url 命名会让同一张图反复重下。
     */
    cacheKey: String,
    resolver: ImageUrlResolver,
    zoomState: ZoomState,
    onReady: () -> Unit,
    /** 原图落盘后把本地文件回抛给宿主：鸟瞰图要用同一份文件，避免再下一遍原图 */
    onCached: (File) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var decoder by remember(url) { mutableStateOf<BitmapRegionDecoder?>(null) }
    var base by remember(url) { mutableStateOf<Pair<Bitmap, Rect>?>(null) }
    var tile by remember(url) { mutableStateOf<Pair<Bitmap, Rect>?>(null) }
    var viewportPx by remember(url) { mutableStateOf(IntSize.Zero) }

    // ① 拉取原图字节到缓存文件（BitmapRegionDecoder 需要文件路径 / 文件描述符）
    LaunchedEffect(url) {
        val file = resolver.fetchToCache(cacheKey, url, context.cacheDir)
        onCached(file)
        val d = withContext(Dispatchers.IO) {
            BitmapRegionDecoder.newInstance(file.absolutePath, false)
        }
        if (d == null) return@LaunchedEffect
        decoder = d
        // 关键：fitRatio / 内容尺寸必须用 **原图** 的真实宽高。
        // 缩略图是方形裁剪，比例与原图不一致，用它算会把基础层画得过大（表现为严重放大裁切）。
        zoomState.onIntrinsic(d.width, d.height)

        // 基础层：整张图降采样解码，单张位图控制在 ~32MB 内，任何原图都不会 OOM
        val sample = pickSampleSize(d.width, d.height)
        base = withContext(Dispatchers.Default) {
            val full = Rect(0, 0, d.width, d.height)
            d.decodeRegion(full, BitmapFactory.Options().apply { inSampleSize = sample })
        }?.let { it to Rect(0, 0, d.width, d.height) }
        onReady()

        // 高清块：缩放 / 平移稳定后按可视区域重新解码（250ms 节流；放大到 2 倍以上才需要）
        snapshotFlow {
            Triple(zoomState.scale, zoomState.offset.x, zoomState.offset.y)
        }
            .sample(250)
            .collectLatest { (scale, ox, oy) ->
                if (scale < 2f || zoomState.fitRatio <= 0f) {
                    tile = null
                    return@collectLatest
                }
                tile = withContext(Dispatchers.Default) {
                    decodeVisible(d, zoomState, viewportPx, scale, ox, oy)
                }
            }
    }

    DisposableEffect(url) {
        onDispose { decoder?.recycle() }
    }

    // ③ 绘制：基础层铺满内容区，高清块叠加在上面，外层统一变换
    Box(modifier.onSizeChanged { viewportPx = it }) {
        if (zoomState.fitRatio > 0f) {
            Canvas(Modifier.fillMaxSize()) {
                // fit 坐标系里内容区的左上角（图片按 ContentScale.Fit 居中后的位置）
                val ox = (size.width - zoomState.content.width) / 2f
                val oy = (size.height - zoomState.content.height) / 2f
                base?.let { (bmp, src) ->
                    drawImage(
                        image = bmp.asImageBitmap(),
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bmp.width, bmp.height),
                        dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()),
                        dstSize = IntSize(
                            (src.width() * zoomState.fitRatio).roundToInt().coerceAtLeast(1),
                            (src.height() * zoomState.fitRatio).roundToInt().coerceAtLeast(1),
                        ),
                        filterQuality = FilterQuality.High,
                    )
                }
                tile?.let { (bmp, src) ->
                    if (bmp.width > 0 && bmp.height > 0 && src.width() > 0 && src.height() > 0) {
                        drawImage(
                            image = bmp.asImageBitmap(),
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bmp.width, bmp.height),
                            dstOffset = IntOffset(
                                (ox + src.left * zoomState.fitRatio).roundToInt(),
                                (oy + src.top * zoomState.fitRatio).roundToInt(),
                            ),
                            dstSize = IntSize(
                                (src.width() * zoomState.fitRatio).roundToInt().coerceAtLeast(1),
                                (src.height() * zoomState.fitRatio).roundToInt().coerceAtLeast(1),
                            ),
                            filterQuality = FilterQuality.None, // 1:1 像素，不做插值
                        )
                    }
                }
            }
        }
    }
}

/**
 * 选 inSampleSize：解码后的位图内存控制在 ~32MB 以内（单反原图 / 长图保护）。
 * inSampleSize 只能取 2 的幂，所以逐级放大直到达标。
 */
private fun pickSampleSize(width: Int, height: Int): Int {
    var sample = 1
    while (sample < 32) {
        val w = (width / sample.toFloat()).roundToInt().coerceAtLeast(1)
        val h = (height / sample.toFloat()).roundToInt().coerceAtLeast(1)
        if (w.toLong() * h * 4L <= 32L * 1024 * 1024) break
        sample *= 2
    }
    return sample
}

/** 计算当前可视区域对应的原图矩形并只解码这一块 */
private fun decodeVisible(
    decoder: BitmapRegionDecoder,
    zoomState: ZoomState,
    viewport: IntSize,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
): Pair<Bitmap, Rect>? {
    if (viewport.width <= 0 || viewport.height <= 0 || zoomState.fitRatio <= 0f) return null
    val iw = decoder.width
    val ih = decoder.height
    val cx = viewport.width / 2f
    val cy = viewport.height / 2f
    val halfW = zoomState.content.width / 2f
    val halfH = zoomState.content.height / 2f
    val fit = zoomState.fitRatio

    // 视口某点 v -> fit 坐标：f = (v - 视口中心 - offset) / scale + 视口中心
    fun toFit(vx: Float, vy: Float): Pair<Float, Float> = Pair(
        (vx - cx - offsetX) / scale + cx,
        (vy - cy - offsetY) / scale + cy,
    )

    val (fx1, fy1) = toFit(0f, 0f)
    val (fx2, fy2) = toFit(viewport.width.toFloat(), viewport.height.toFloat())
    val src = Rect(
        ((fx1 - cx + halfW) / fit).roundToInt().coerceIn(0, iw),
        ((fy1 - cy + halfH) / fit).roundToInt().coerceIn(0, ih),
        ((fx2 - cx + halfW) / fit).roundToInt().coerceIn(0, iw),
        ((fy2 - cy + halfH) / fit).roundToInt().coerceIn(0, ih),
    )
    if (src.isEmpty) return null

    // 解码尺寸对齐视口：既保证放大后清晰，也不会解码出巨大的 Bitmap
    val sample = max(1, (src.width().toFloat() / viewport.width).roundToInt())
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = decoder.decodeRegion(src, opts) ?: return null
    return bmp to src
}
