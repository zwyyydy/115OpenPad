package com.open115.pad.ui.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.runtime.rememberCoroutineScope
import com.open115.pad.data.FileItem
import com.open115.pad.data.PreviewBuilder
import com.open115.pad.data.VideoPreviewStore
import com.open115.pad.ui.theme.AppChip
import com.open115.pad.ui.theme.AppColors
import com.open115.pad.ui.components.VideoStrip
import com.open115.pad.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 从文件页哪个目录发起批量生成预览图 */
data class PreviewRequest(val cid: String, val path: String)

/**
 * 「生成本目录视频预览图」面板。
 *
 * 三态与去重面板一致（起始 / 进行中 / 结果 + 顶栏返回与「再来一轮」）。
 * 与去重面板最大的区别：这一步**只读**——不改云端任何东西，所以没有勾选与删除，
 * 结果页就是把生成好的缩略图铺出来给用户看一眼。
 *
 * 成本要写在脸上：每张约 376KB 流量（115 最小转码档的一个分片头），已经有的会跳过，
 * 所以重跑一轮只补缺的。**没转码的片子抓不到** —— 那种只会在"失败"里计数。
 */
@Composable
fun PreviewPanel(
    request: PreviewRequest,
    builder: PreviewBuilder,
    store: VideoPreviewStore,
    onDismiss: () -> Unit,
    /**
     * 非空 = 结果卡预览条上的**双击某帧 / 放大浮层「从此处播放」**：从那一帧的进度起播。
     * 面板本身照旧只读（不改云端），起播只是"借它看片"，与去重面板的试播同一性质。
     */
    onPlay: ((item: FileItem, startMs: Long) -> Unit)? = null,
    /** 单击某帧：放大浮层在根层级渲染（同大图画廊），这里把请求上交 */
    onStripZoom: (com.open115.pad.ui.components.StripZoomRequest) -> Unit = { _ -> },
) {
    val progress by builder.progress.collectAsState()
    val scope = rememberCoroutineScope()
    /** 缓存占用（每轮跑完/清空后重算一次，不用实时订阅） */
    var cacheBytes by remember { mutableStateOf(0L) }
    var recursive by remember { mutableStateOf(true) }

    // 占用只在"进面板"和"跑完"这两个时刻算（列一次目录）；跑的过程中用引擎累加的字节数，
    // 别每生成一张就 listFiles 一遍。sizeBytes/clear 都是列目录的重 IO，放 IO 上走。
    LaunchedEffect(progress.finishedAt, progress.running) {
        if (!progress.running) cacheBytes = withContext(Dispatchers.IO) { store.sizeBytes() }
    }

    BackHandler { onDismiss() }

    // 实底：壁纸激活时半透明 surface 会透出底下的列表
    Surface(Modifier.fillMaxSize(), color = AppColors.Card) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text(
                    "视频预览图",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary,
                )
                Spacer(Modifier.weight(1f))
                if (!progress.running && progress.summary != null) {
                    TextButton(onClick = { builder.clearResult() }) { Text("再来一轮") }
                }
            }

            when {
                progress.running -> RunningBody(progress, onStop = { builder.stop() })

                progress.summary != null -> ResultBody(
                    progress = progress,
                    store = store,
                    onPlay = onPlay,
                    onStripZoom = onStripZoom,
                    cacheBytes = cacheBytes,
                    onClearCache = {
                        scope.launch {
                            cacheBytes = withContext(Dispatchers.IO) { store.clear(); store.sizeBytes() }
                        }
                    },
                )

                else -> StartBody(
                    request = request,
                    recursive = recursive,
                    onRecursive = { recursive = it },
                    cacheBytes = cacheBytes,
                    onStart = { builder.start(request.cid, request.path, recursive) },
                    onClearCache = {
                        scope.launch {
                            cacheBytes = withContext(Dispatchers.IO) { store.clear(); store.sizeBytes() }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun StartBody(
    request: PreviewRequest,
    recursive: Boolean,
    onRecursive: (Boolean) -> Unit,
    cacheBytes: Long,
    onStart: () -> Unit,
    onClearCache: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "给「${request.path}」里的视频抓帧：一张封面 + 一条宽幅预览条",
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.TextPrimary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "抓的是 115 最小转码档（HLS）里的关键帧，不下载整片。每部片避开片头片尾，先探约两倍候选" +
                "（最多 20 个分片头），去掉黑场/纯色/低对比的帧，再按感知哈希挑出彼此不同的 2~10 帧" +
                "（按片长定，可左右滑动）；封面也从候选里选质量最好的一帧。\n" +
                "代价：每个候选分片头约 376KB 流量 + 1~2 秒，同一分片上的候选只拉一次；候选多探一倍，" +
                "单部流量约为旧版选帧的 1.5~2 倍（原画兜底档会自动少探几个）。图存在本机，" +
                "文件列表的视频行下面就显示这条预览条，以后翻列表零请求。\n\n" +
                "已经生成过选帧 v2 的会跳过（旧版缓存会重抓一次），所以重复跑只补缺的。云端还没转码的片子抓不到" +
                "（只计入失败），在播放器里长按截图键可以手工给某一条设封面。",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextTertiary,
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // onClick 必须显式传：AppChip 的尾随 lambda 绑的是 leading
            AppChip(label = "仅当前目录", selected = !recursive, onClick = { onRecursive(false) })
            Spacer(Modifier.width(8.dp))
            AppChip(label = "含所有子目录", selected = recursive, onClick = { onRecursive(true) })
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (recursive) "子目录要一层层列，目录多时会慢（有防频控的限速），过程中可以停。"
            else "只处理这一层的视频。",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.TextTertiary,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onStart, enabled = request.cid.isNotBlank()) { Text("开始生成") }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "已缓存 ${Format.size(cacheBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.TextSecondary,
            )
            if (cacheBytes > 0) {
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = onClearCache) { Text("清空缓存") }
            }
        }
    }
}

@Composable
private fun RunningBody(progress: PreviewBuilder.Progress, onStop: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(Modifier.size(36.dp))
        Spacer(Modifier.height(18.dp))
        Text(
            "正在处理「${progress.rootPath}」",
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            "已列 ${progress.scannedDirs} 个目录 · 视频 ${progress.seenVideos} 个\n" +
                "新生成 ${progress.generated}（${Format.size(progress.bytesWritten)}）· " +
                "跳过已有 ${progress.skipped} · 抓不到 ${progress.failed}",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
        )
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onStop) { Text("停止") }
    }
}

@Composable
private fun ResultBody(
    progress: PreviewBuilder.Progress,
    store: VideoPreviewStore,
    onPlay: ((item: FileItem, startMs: Long) -> Unit)?,
    onStripZoom: (com.open115.pad.ui.components.StripZoomRequest) -> Unit,
    cacheBytes: Long,
    onClearCache: () -> Unit,
) {
    val withPreview = remember(progress.finishedAt) { progress.videos.filter { it.pc?.let(store::has) == true } }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(
                progress.summary ?: "",
                style = MaterialTheme.typography.bodyLarge,
                color = AppColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "本机预览图缓存 ${Format.size(cacheBytes)} · 这套缓存可随时清空（下次再看会重新抓）",
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.TextTertiary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onClearCache) { Text("清空") }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (withPreview.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "这一层没有可用的预览图",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextTertiary,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(180.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(withPreview, key = { it.fid ?: it.fn }) { item -> PreviewCard(item, store, onPlay, onStripZoom) }
            }
        }
    }
}

/** 结果卡片：直接把缓存文件喂给 Coil（零请求），下边压一行文件名 */
@Composable
private fun PreviewCard(
    item: FileItem,
    store: VideoPreviewStore,
    onPlay: ((item: FileItem, startMs: Long) -> Unit)?,
    onStripZoom: (com.open115.pad.ui.components.StripZoomRequest) -> Unit,
) {
    val pc = item.pc ?: return
    val file = remember(pc) { store.fileFor(pc) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Column {
        AsyncImage(
            model = coil.request.ImageRequest.Builder(context)
                .data(file)
                .memoryCacheKey("vpreview|$pc|${file.lastModified()}")
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(12.dp)),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            item.fn,
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 底下把预览条也铺出来：结果页一眼能看出"帧数对不对"（没有就是这条只有封面）。
        // 单击放大/双击试播与文件页列表同款（onPlay 非空才有跳转）
        VideoStrip(
            item,
            tileWidth = 96.dp,
            tileHeight = 54.dp,
            topPadding = 4.dp,
            onPlayAt = onPlay?.let { cb -> ({ startMs -> cb(item, startMs) }) },
            onZoomOpen = { bounds, index, count, durationSec ->
                item.pc?.let { pc ->
                    onStripZoom(
                        com.open115.pad.ui.components.StripZoomRequest(
                            pc = pc,
                            count = count,
                            index = index,
                            durationSec = durationSec,
                            // 「从此处播放」还是这条试播链
                            onPlay = { startMs -> onPlay?.invoke(item, startMs) },
                            label = item.fn,
                            // 浮层"从这一格长出来"的进出场锚点
                            originBounds = bounds,
                        )
                    )
                }
            },
        )
    }
}
