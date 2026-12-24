package com.open115.pad.ui.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.open115.pad.data.FileItem
import com.open115.pad.data.OpenApi
import com.open115.pad.data.VideoPlayData
import com.open115.pad.data.parseVideoPlayResponse
import com.open115.pad.data.media.MediaDao
import com.open115.pad.data.media.MovieEntity
import com.open115.pad.data.media.NfoMeta
import com.open115.pad.data.media.ReplaceCandPart
import com.open115.pad.data.media.ReplaceMatchCard
import com.open115.pad.data.media.fileBasePrefix
import com.open115.pad.data.media.isVideoFileName
import com.open115.pad.data.media.scrape.ScrapeMatch
import com.open115.pad.ui.components.FadeAlertDialog
import com.open115.pad.ui.media.PosterImage
import com.open115.pad.util.Format
import com.open115.pad.ui.components.TagChipEditor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * 「视频替换」执行计划：对话框选完目标影片与原片后回传给 [FilesViewModel.replaceVideo]。
 *
 * @param originalFid 要进回收站的原片 file_id；**null = 目标影片没有登记视频文件**
 *   （分 CD 合成行 / 从没扫到视频），此时只移入新源、不删除不改名 —— 目录里 nfo 簇与
 *   视频簇的"孤儿合并"会在重扫时把它们接上（见 DirectorySniffer.loneMetadataPair）。
 */
data class VideoReplacePlan(
    val newFile: FileItem,
    val targetMediaKey: String,
    val targetTitle: String,
    val dirCid: String,
    val dirPath: String?,
    val originalFid: String?,
    val originalName: String?,
    val originalPickCode: String?,
    /** nfo 关联：目标影片有 nfo 时把 [tags] 写进去（null = 无 nfo，跳过标签） */
    val nfoPickCode: String?,
    val nfoFid: String?,
    /** 要写进 nfo 的 &lt;tag&gt;；空 = 不写 */
    val tags: List<String>,
)

/**
 * 视频替换（实验室开关）：文件页选中一个视频 → 「替换」→ 与媒体库影片粗筛匹配 →
 * 用户挑中目标影片（多文件条目再挑原片）→ 回传 [VideoReplacePlan] 交给
 * [FilesViewModel.replaceVideo] 执行。
 *
 * 两段式：先匹配列表（搜索词预填文件名清洗结果，可手改重搜），点候选进确认段。
 */
@Composable
fun VideoReplaceDialog(
    file: FileItem,
    dao: MediaDao,
    /** 播放接口（115）：新源文件名没带画质尾巴时，从视频本体提取分辨率档补齐改名尾巴与标签 */
    api: OpenApi,
    /** 设置里配的自定义标签（与文件名自动派生的画质标签叠加，弹窗里可临时增删） */
    customTags: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (VideoReplacePlan) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 检索词预填：文件名 → 基础名 → 摘年份 → 洗发布标记（与刮削入口同一套清洗）
    val initialKw = remember(file.fn) {
        val base = fileBasePrefix(file.fn) ?: file.fn
        val (t, _) = ScrapeMatch.splitYearFromTitle(base)
        ScrapeMatch.cleanQueryTitle(t).ifBlank { file.fn.substringBeforeLast('.') }
    }
    var query by remember { mutableStateOf(initialKw) }
    /** null = 搜索中；空表 = 无匹配 */
    var results by remember { mutableStateOf<List<ReplaceMatchCard>?>(null) }
    /** 确认段目标；null = 还在候选列表段 */
    var picked by remember { mutableStateOf<PickedTarget?>(null) }
    /** 多文件条目（系列/分 CD）里选中的"原片"下标 */
    var partIndex by remember { mutableStateOf(0) }
    /** 要写进 nfo 的标签（预填 = 文件名派生的画质标签 + 自定义标签，确认段可增删） */
    var replaceTags by remember { mutableStateOf<List<String>>(emptyList()) }
    /**
     * 从视频本体提取到的分辨率档（"4K"/"1080P"…）。非空时当改名尾巴的兜底：
     * 新源文件名没带画质尾巴，改名才能带出画质（见 [replaceRenameTarget]）。
     */
    var extractedTail by remember { mutableStateOf("") }
    // 全库常用标签（按覆盖卡片数排序）：确认段标签区的点选建议。
    // 预制标签（customTags）预填时已进 replaceTags，被用户删掉后也从这里一键加回。
    var libraryTags by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(picked?.card?.mediaKey) {
        if (picked == null || libraryTags.isNotEmpty()) return@LaunchedEffect
        libraryTags = runCatching { dao.tagCloudCounts().map { it.name } }.getOrDefault(emptyList())
    }

    fun runSearch(kw: String) {
        results = null
        scope.launch { results = matchMoviesForReplace(dao, kw) }
    }
    LaunchedEffect(file.fid) { runSearch(initialKw) }

    fun pickMovie(card: ReplaceMatchCard) {
        scope.launch {
            val entity = dao.movie(card.mediaKey) ?: return@launch
            val parts = if (entity.videoFid.isNullOrBlank()) dao.replaceCandParts(card.mediaKey) else emptyList()
            // 旧 nfo 的标签与类型（genre）合并当"旧标签"：旧 nfo 常把画质写进 genre（`<genre>1080P</genre>`），
            // 只看 tag 槽位的预览会漏掉它，"将移除"预览就不准。
            val meta = entity.nfoJson?.let { j ->
                runCatching { Json.decodeFromString<NfoMeta>(j) }.getOrNull()
            }
            val oldTags = (meta?.tags.orEmpty() + meta?.genres.orEmpty()).distinctBy { it.lowercase() }
            partIndex = 0
            // 标签预填：文件名自动派生的画质标签 + 设置里的自定义标签（去重不区分大小写）
            val nameTags = deriveReplaceTags(file.fn)
            replaceTags = (nameTags + customTags)
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
            picked = PickedTarget(card, entity, parts, oldTags)
            // 文件名没带分辨率档时从视频本体提取（115 转码档封顶在片源分辨率，
            // 最高转码档 = 片源分辨率档）：结果回填改名尾巴与标签。失败静默（按"没提取到"处理）。
            if (nameTags.none { qualityTagCategory(it) == "res" } && !file.pc.isNullOrBlank()) {
                val label = runCatching {
                    formatLabelFromVideoPlay(parseVideoPlayResponse(api.videoPlay(file.pc)))
                }.getOrNull()
                if (label != null) {
                    extractedTail = label
                    replaceTags = (replaceTags + label).distinctBy { it.lowercase() }
                }
            }
        }
    }

    FadeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (picked == null) "替换到媒体库" else "确认替换") },
        text = {
            val target = picked
            if (target == null) {
                Column {
                    Text(
                        "新源：${file.fn}（${Format.size(file.fs)}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("按片名或目录名搜索媒体库") },
                        trailingIcon = {
                            IconButton(onClick = { runSearch(query) }) {
                                Icon(Icons.Outlined.Search, contentDescription = "搜索")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    val r = results
                    when {
                        r == null -> Row(
                            Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) { CircularProgressIndicator(Modifier.size(24.dp)) }
                        r.isEmpty() -> Text(
                            "没有匹配到影片。搜索词来自文件名，可直接修改后重新搜索。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(r, key = { it.mediaKey }) { card ->
                                ReplaceCandidateRow(card) { pickMovie(card) }
                            }
                        }
                    }
                }
            } else {
                ReplaceConfirmContent(
                    file = file,
                    target = target,
                    partIndex = partIndex,
                    onPickPart = { partIndex = it },
                    tags = replaceTags,
                    extractedTail = extractedTail,
                    oldNfoTags = target.oldNfoTags,
                    suggestions = customTags + libraryTags,
                    onRemoveTag = { t -> replaceTags = replaceTags - t },
                    onAddTag = { t -> replaceTags = (replaceTags + t).distinctBy { it.lowercase() } },
                )
            }
        },
        confirmButton = {
            val target = picked
            if (target != null) {
                val dirCid = target.resolveDirCid(partIndex)
                Button(
                    onClick = {
                        val dirCid = target.resolveDirCid(partIndex) ?: return@Button
                        val part = target.selectedPart(partIndex)
                        val origFid = target.resolveOriginalFid(partIndex)
                        onConfirm(
                            VideoReplacePlan(
                                newFile = file,
                                targetMediaKey = target.entity.mediaKey,
                                targetTitle = target.entity.title,
                                dirCid = dirCid,
                                dirPath = part?.dirPath ?: target.entity.dirPath,
                                // 档案里有 videoName 但缺 videoFid（老数据）时按"没有原片"处理：
                                // 删不了也改不了名，只移入，重扫的孤儿合并负责接上
                                originalFid = origFid,
                                originalName = origFid?.let { target.resolveOriginalName(partIndex) },
                                originalPickCode = origFid?.let { target.resolveOriginalPickCode(partIndex) },
                                nfoPickCode = target.entity.nfoPickCode?.takeIf(String::isNotBlank),
                                nfoFid = target.entity.nfoFid,
                                tags = replaceTags,
                            ),
                        )
                    },
                    enabled = !dirCid.isNullOrBlank(),
                ) {
                    Text(if (target.hasOriginal(partIndex)) "确认替换" else "确认移入")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (picked != null) picked = null else onDismiss()
            }) { Text(if (picked == null) "取消" else "返回") }
        },
    )
}

/** 确认段的目标：完整影片行 + 多文件条目的分片行（顶层行自己有 videoFid 时 parts 为空）。 */
private data class PickedTarget(
    val card: ReplaceMatchCard,
    val entity: MovieEntity,
    val parts: List<ReplaceCandPart>,
    /** 旧 nfo 里已有的 &lt;tag&gt;（从 nfoJson 反解），给"将移除"预览用 */
    val oldNfoTags: List<String>,
)

private fun PickedTarget.hasOriginal(partIndex: Int): Boolean =
    resolveOriginalFid(partIndex) != null

/** 原片信息统一从三处取：顶层行自己的 video*；选中的分片行；或"没有原片"。 */
private fun PickedTarget.selectedPart(partIndex: Int): ReplaceCandPart? =
    if (entity.videoFid.isNullOrBlank() && parts.isNotEmpty()) parts.getOrNull(partIndex) else null

private fun PickedTarget.resolveOriginalFid(partIndex: Int): String? =
    entity.videoFid ?: selectedPart(partIndex)?.videoFid

private fun PickedTarget.resolveOriginalName(partIndex: Int): String? =
    entity.videoName ?: selectedPart(partIndex)?.videoName

private fun PickedTarget.resolveOriginalPickCode(partIndex: Int): String? =
    entity.videoPickCode ?: selectedPart(partIndex)?.videoPickCode

private fun PickedTarget.resolveDirCid(partIndex: Int): String? =
    selectedPart(partIndex)?.dirCid ?: entity.dirCid

/** 候选行：海报缩略 + 标题（年份 · 视频名） */
@Composable
private fun ReplaceCandidateRow(card: ReplaceMatchCard, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PosterImage(
            posterPickCode = card.posterPickCode,
            backgroundPickCode = card.fanartPickCode,
            modifier = Modifier.size(width = 44.dp, height = 62.dp),
            tone = false,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                card.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = buildString {
                card.year?.let { append(it); append(" · ") }
                card.videoName?.let { append(it) }
            }
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 确认段：目标影片 + 原片（多文件条目时选）+ 将要发生的三步 + nfo 标签 */
@Composable
private fun ReplaceConfirmContent(
    file: FileItem,
    target: PickedTarget,
    partIndex: Int,
    onPickPart: (Int) -> Unit,
    tags: List<String>,
    /** 从视频本体提取到的分辨率档（空 = 没提取到）；新源名字没画质尾巴时当改名尾巴 */
    extractedTail: String,
    oldNfoTags: List<String>,
    /** 标签点选建议池：预制标签（customTags，删掉的从这里一键加回）+ 全库常用标签 */
    suggestions: List<String>,
    onRemoveTag: (String) -> Unit,
    onAddTag: (String) -> Unit,
) {
    val entity = target.entity
    val useParts = entity.videoFid.isNullOrBlank() && target.parts.isNotEmpty()
    val origName = target.resolveOriginalName(partIndex)
    val dirCid = target.resolveDirCid(partIndex)
    val dirPath = target.selectedPart(partIndex)?.dirPath ?: entity.dirPath
    /** null = 不改名（身份前缀一致/拿不到身份）；非空 = 改成这个 */
    val renameTarget = origName?.let { replaceRenameTarget(it, file.fn, extractedTail) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PosterImage(
                posterPickCode = entity.posterPickCode,
                backgroundPickCode = entity.fanartPickCode,
                modifier = Modifier.size(width = 56.dp, height = 80.dp),
                tone = false,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entity.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                dirPath?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (useParts) {
            Text(
                if (target.parts.size == 1) "该片是多文件条目，原片："
                else "该片是多文件条目（${target.parts.size} 个视频），选择要替换的原片：",
                style = MaterialTheme.typography.bodyMedium,
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                target.parts.forEachIndexed { i, p ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onPickPart(i) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = i == partIndex, onClick = { onPickPart(i) })
                        Text(
                            p.videoName ?: p.mediaKey,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else if (entity.videoFid.isNullOrBlank()) {
            Text(
                "该片当前没有登记视频文件：只把新源移入它的目录（不删除、不改名），重扫后自动接上元数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (target.hasOriginal(partIndex)) {
            Spacer(Modifier.height(8.dp))
            Text(
                "原片：${origName ?: "?"} → 移入回收站（可在回收站还原）",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (file.pid != dirCid) "新源移动到 ${dirPath ?: "目标目录"}" else "新源已在目标目录，不移动",
                style = MaterialTheme.typography.bodySmall,
            )
            when {
                origName == null -> {}
                renameTarget == null -> {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "新源不改名：与原片身份前缀一致，画质标记保留在文件名里（元数据重扫时自动接上）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                renameTarget == file.fn -> {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "新源名字已符合，不改名",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Spacer(Modifier.height(4.dp))
                    val newExt = file.fn.substringAfterLast('.', "")
                    val origExt = origName.substringAfterLast('.', "")
                    val extNote = if (newExt.isNotEmpty() && origExt.isNotEmpty() && !newExt.equals(origExt, true)) {
                        "（后缀保留新源的 .$newExt：115 不支持改后缀）"
                    } else ""
                    Text(
                        "新源改名为「$renameTarget」$extNote",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // nfo 标签：**始终显示**。目录里到底有没有 nfo 由执行时当场列目录判断 ——
        // 这里若按 DB 字段/探测结果隐藏整块，"看不到标签"会和"没有 nfo"混在一起，
        // 最难排查（用户只能得出"功能坏了"）。
        run {
            Spacer(Modifier.height(12.dp))
            Text("写入 nfo 的标签", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            // chip 编辑器（与手动编辑 nfo 同一套）：点 × 删、+ 添加展开输入行带点选建议
            TagChipEditor(
                tags = tags,
                onChange = { next ->
                    // 面板只给"整体变了"的回调，拆回弹窗既有的增/删两个动作（各自带去重/回写逻辑）
                    tags.filter { it !in next }.forEach(onRemoveTag)
                    next.filter { it !in tags }.forEach(onAddTag)
                },
                suggestions = suggestions,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            // 画质类别由替换独占：新源断言了某类别，旧标签里同类别但没被再次断言的会自动剔除
            val removals = planNfoTagChanges(oldNfoTags, tags).second
            if (removals.isNotEmpty()) {
                Text(
                    "将移除旧画质标签：${removals.joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                "旧 nfo 进回收站、新 nfo 上传归位，重扫后详情页与标签检索生效；目录里没有 nfo 时不写入",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 中文标题里的虚词：相似匹配时**两边都剔掉**再比 ——
 * 「最后的生还者」与「最后生还者」差的只是一个"的"，LIKE 子串匹配会全灭。
 */
private val CN_NOISE = Regex("[的了之这那是也都与和又]")

/** 匹配归一：剔中文虚词 → 只留字母数字小写（与刮削的 normTitle 同口径，多一步虚词） */
private fun cnNorm(s: String): String = ScrapeMatch.normTitle(CN_NOISE.replace(s, " "))

/** 字符二元组（bigram）：中文标题相似度的最小比对单元（"最后生还者"→{最后,后生,生还,还者}） */
private fun bigrams(s: String): Set<String> {
    if (s.length < 2) return if (s.isEmpty()) emptySet() else setOf(s)
    return (0 until s.length - 1).map { s.substring(it, it + 2) }.toSet()
}

/** Dice 系数：2×重合数 ÷ 两侧集合大小之和（1=完全一致，0=无重合） */
private fun dice(a: Set<String>, b: Set<String>): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    return 2.0 * a.count { it in b } / (a.size + b.size)
}

/**
 * 粗筛 + 相似度排序：
 *
 * ① 全词 LIKE 直搜；② 剔虚词再搜（多一个"的"字 LIKE 就全灭）；
 * ③ 命中太少按词拆分再捞；④ 还不够就把检索词拆成二字片段逐个捞 —— 把 LIKE 查不出的
 * 「最后的生还者 vs 最后生还者」这类"差一两个字"的候选捞回来。
 *
 * 候选统一按 Dice 相似度打分（标题与目录名各算一份取高者），重合太低又不是包含关系的丢掉，
 * 防止片段捞回来的杂鱼占满列表；同分年份新的靠前。
 */
private suspend fun matchMoviesForReplace(dao: MediaDao, kw: String): List<ReplaceMatchCard> {
    val q = kw.trim()
    if (q.isEmpty()) return emptyList()
    val seen = LinkedHashMap<String, ReplaceMatchCard>()
    fun absorb(list: List<ReplaceMatchCard>) {
        for (c in list) seen.putIfAbsent(c.mediaKey, c)
    }
    val relaxed = cnNorm(q)
    absorb(dao.matchMoviesForReplace(q))
    if (relaxed != q && relaxed.length >= 2) absorb(dao.matchMoviesForReplace(relaxed))
    if (seen.size < 8 && q.contains(' ')) {
        q.split(' ').map(::cnNorm).filter { it.length >= 2 }.distinct()
            .forEach { absorb(dao.matchMoviesForReplace(it)) }
    }
    if (seen.size < 8 && relaxed.length >= 2) {
        bigrams(relaxed).take(16).forEach { absorb(dao.matchMoviesForReplace(it, limit = 10)) }
    }

    val qg = bigrams(relaxed)
    return seen.values.map { card ->
        val leaf = card.dirPath?.substringAfterLast('/') ?: ""
        val score = maxOf(dice(qg, bigrams(cnNorm(card.title))), dice(qg, bigrams(cnNorm(leaf))))
        card to score
    }.filter { (card, score) ->
        score >= 0.34 || run {
            val t = cnNorm(card.title)
            val d = cnNorm(card.dirPath?.substringAfterLast('/') ?: "")
            t.contains(relaxed) || relaxed.contains(t) || d.contains(relaxed)
        }
    }.sortedWith(
        compareByDescending<Pair<ReplaceMatchCard, Double>> { it.second }
            .thenByDescending { it.first.year ?: 0 },
    ).map { it.first }
}

/** 画质/编码/音轨/片源标记段：按 `. _ -` 空格分段的边界匹配，找"身份"的截止点 */
private val QUALITY_SEG = Regex(
    "(?i)(?:^|[._\\- ])(480p|720p|1080p|2160p|4320p|4k|8k|uhd|hdr10\\+|hdr10|hdr|dv|10bit|8bit|" +
        "x26[45]|h\\.?26[45]|hevc|avc|ac3|eac3|dts|ddp|truehd|atmos|flac|mp3|" +
        "web-?dl|webrip|bluray|blu-ray|bdrip|brrip|remux|hdtv|hdrip|dvdrip|chs|cht|big5|60fps|hi10p)" +
        "(?=[._\\- ]|$)",
)

/** 主干切成「身份 | 尾巴」：身份 = 从头到第一个画质标记段之前；尾巴含它自己的前导分隔符 */
private fun splitIdentityTail(stem: String): Pair<String, String> {
    val m = QUALITY_SEG.find(stem) ?: return stem to ""
    val identity = stem.substring(0, m.range.first)
    if (identity.isBlank()) return stem to "" // 名字以画质标记开头：拿不到身份，整体当身份
    return identity to stem.substring(m.range.first)
}

/**
 * 替换的**智能改名**：身份对齐到原片、画质尾巴保留新源的（见 [splitIdentityTail]）。
 *
 * - 身份一致 → 返回 null（**不改名**）：`xxx-720P.mp4` 换 `xxx-4k.HDR.10bit-C.mp4` 时文件名
 *   原样落地 —— 画质徽标从文件名推导，改名丢标记徽标就错成 720P 了。元数据关联靠重扫的
 *   孤儿合并（nfo 簇与视频簇前缀不一致时合成一条；单部片目录、或目录里其余片都完好时成立）。
 * - 身份一致但新源**没带画质尾巴**、而视频本体提取到了分辨率档（[fallbackTail]）→
 *   改成「身份 + 提取到的档」：`xxx-720P.mp4` 换进 `xxx.mp4`（提取到 4K）→ `xxx-4K.mp4`。
 *   徽标靠文件名推导，不改名的话徽标就跟着原片名错下去。
 * - 身份不同 → 返回「原身份 + 新源尾巴 + 新源后缀」：`别的名字.2160p.WEB-DL.mkv` 换进
 *   `xxx-720P.mp4` 的位子 → `xxx.2160p.WEB-DL.mkv`（新源没尾巴时同样补提取档）。
 * - 新源不是视频扩展名 / 原片名拿不到身份 → 返回 null（不动名，孤儿合并兜底）。
 */
fun replaceRenameTarget(originalName: String, newFileName: String, fallbackTail: String = ""): String? {
    if (!isVideoFileName(newFileName)) return null
    val ext = newFileName.substringAfterLast('.')
    val newStem = newFileName.substringBeforeLast('.')
    val (newIdentity, newTail) = splitIdentityTail(newStem)
    // 新源文件名没带画质尾巴、而视频本体提取到了分辨率档 → 补上（带前导分隔符当尾巴）
    val tail = if (newTail.isBlank() && fallbackTail.isNotBlank()) "-$fallbackTail" else newTail
    val (oldIdentity, _) = splitIdentityTail(originalName.substringBeforeLast(".", originalName))
    if (oldIdentity.isBlank()) return null
    return when {
        newIdentity.equals(oldIdentity, ignoreCase = true) ->
            if (tail == newTail) null else oldIdentity + tail + "." + ext
        else -> oldIdentity + tail + "." + ext
    }
}

/** 从新源文件名派生画质标签（2160p/4K→「4K」、HDR 系→「HDR」、DV→「杜比视界」、REMUX…） */
fun deriveReplaceTags(newFileName: String): List<String> {
    val stem = newFileName.substringBeforeLast('.')
    val tail = splitIdentityTail(stem).second
    if (tail.isBlank()) return emptyList()
    val out = LinkedHashSet<String>()
    tail.split('.', '-', '_', ' ').forEach { raw ->
        when (raw.trim().lowercase()) {
            "2160p", "4320p", "4k" -> out.add("4K")
            "8k" -> out.add("8K")
            "1080p" -> out.add("1080P")
            "720p" -> out.add("720P")
            "480p" -> out.add("480P")
            "hdr", "hdr10", "hdr10+" -> out.add("HDR")
            "dv" -> out.add("杜比视界")
            "remux" -> out.add("REMUX")
        }
    }
    return out.toList()
}

/**
 * 从 videoPlay 的档位表推导"片源分辨率档"（4K/1080P/720P…），给"新源文件名没带画质尾巴"
 * 的场景兜底（2026-11-19 加）。
 *
 * 为什么看**最高转码档**：115 的转码档封顶在片源分辨率（4K 源才有 def=5"4K" 档，720p 源
 * 最高只生成 720P，转码器不会上变换）——所以"最高转码档"就是片源分辨率档。
 * 一个档都没有时（还在云端转码中）退到**原画（def=100）**的宽高；连它都没有返回 null。
 */
fun formatLabelFromVideoPlay(d: VideoPlayData): String? {
    val transcodeMax = d.videoUrls.map { it.definition }.filter { it in 1..5 }.maxOrNull()
    if (transcodeMax != null) {
        d.definitionLabels[transcodeMax]?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val e = d.videoUrls.firstOrNull { it.definition == transcodeMax }
        if (e != null) resolutionLabel(e.width, e.height)?.let { return it }
    }
    // 只有原画（def=100，原始画质的 HLS）：按它的宽高推
    val orig = d.videoUrls.firstOrNull { it.definition == 100 }
    return orig?.let { resolutionLabel(it.width, it.height) }
}

/** 宽高 → 分辨率档标签。按**短边**分桶：竖拍视频（1080×1920）与超宽（2560×1080）都归对档 */
internal fun resolutionLabel(w: Int, h: Int): String? = when (val v = minOf(w, h)) {
    0 -> null
    in 1800..Int.MAX_VALUE -> "4K"
    in 900 until 1800 -> "1080P"
    in 600 until 900 -> "720P"
    in 350 until 600 -> "480P"
    else -> "360P"
}

/**
 * 画质标签的**类别归属**：替换时新源"断言"了哪个类别，旧 nfo 里同类别且没被再次断言的
 * 标签就该剔除（老片 1080P 换 4K 新源 → 加「4K」剔「1080P」）。类别外的标签
 * （自定义的"高码率"之类、刮削来的系列/片商）一律不动。
 */
private fun qualityTagCategory(tag: String): String? {
    val t = tag.trim().lowercase()
    return when {
        t in setOf("480p", "576p", "720p", "1080p", "1080i", "2160p", "4320p", "4k", "8k") -> "res"
        t in setOf("hdr", "hdr10", "hdr10+", "dv", "dolby vision", "杜比视界", "sdr") -> "fmt"
        t in setOf(
            "remux", "bluray", "blu-ray", "blu ray", "bdrip", "brrip",
            "webdl", "web-dl", "webrip", "hdtv", "hdrip", "dvdrip",
        ) -> "src"
        else -> null
    }
}

/**
 * 规划 nfo 标签变更：返回 (要新增的, 要移除的)。
 * 移除 = 旧标签属于某个**被新源断言**的画质类别、且没被新集合再次断言（不分大小写）；
 * 新增 = 新集合里有、旧标签里没有的。新源没断言的类别保守不动（文件名没写 HDR 不代表
 * 新源真的不是 HDR，宁可不删）。
 */
fun planNfoTagChanges(oldTags: List<String>, newTags: List<String>): Pair<List<String>, List<String>> {
    val newNorm = newTags.map { it.trim() }.filter { it.isNotEmpty() }
    val newCats = newNorm.mapNotNull(::qualityTagCategory).toSet()
    val remove = oldTags.filter { old ->
        val cat = qualityTagCategory(old) ?: return@filter false
        cat in newCats && newNorm.none { it.equals(old, ignoreCase = true) }
    }
    val add = newNorm.filter { t -> oldTags.none { it.equals(t, ignoreCase = true) } }
    return add to remove
}

/**
 * 往 nfo 原文应用标签变更：剔除的 `<tag>` 连同缩进整行删掉，新增的插在**根开始标签之后**
 * （`<movie>`/`<tvshow>`/`<episodedetails>` 紧跟其后）。已存在（不分大小写）的不重复加；
 * 找不到根标签返回 null —— 不认识的形状宁可不写。
 *
 * 画质除了 `<tag>` 还有一个槽位是 `<genre>`（旧 nfo 常把 1080P 写这儿）：genre 里的旧画质
 * 按**同一套类别规则**剔除；这套 nfo 本来就用 genre 存画质时，新画质标签镜像写进 genre。
 * 做**字符串手术**而不是整份重序列化：nfo 是别的工具写的，全文重排有丢字段的风险。
 */
fun insertNfoTags(xml: String, tags: List<String>): String? {
    val rootClose = listOf("</movie>", "</tvshow>", "</episodedetails>")
        .firstOrNull { xml.contains(it, ignoreCase = true) } ?: return null
    // existing 只看根关闭标签之前：刮削器写出的畸形 nfo 会在文件中途就 `</movie>`，后面还跟着
    // 一堆字段；那些字段解析器读不到，若把它们算作"已存在"，toAdd 就会是空、永远写不进去。
    val rootEnd = xml.indexOf(rootClose, ignoreCase = true)
    if (rootEnd < 0) return null
    val head = xml.substring(0, rootEnd)
    val existing = Regex("<tag>(.*?)</tag>", RegexOption.IGNORE_CASE)
        .findAll(head).map { it.groupValues[1].trim() }.toList()
    // 旧 nfo 常把画质写进 `<genre>1080P</genre>`（tag 槽位之外的另一处画质槽）：同一套
    // "新源断言的类别"规则也要管它 —— 否则换 4K 新源后 genre 里残留 1080P，重扫入库
    // 标签还是 1080P，表现就是"换了片画质没变"。
    val existingGenres = Regex("<genre>(.*?)</genre>", RegexOption.IGNORE_CASE)
        .findAll(head).map { it.groupValues[1].trim() }.toList()
    val (toAdd, toRemove) = planNfoTagChanges(existing, tags)
    val (_, genreRemove) = planNfoTagChanges(existingGenres, tags)
    // 这套 nfo 本来就用 genre 存画质 → 新画质标签**镜像**写进 genre，保住它自己的约定
    // （只认 genre 的工具也能看到）；genre 里没有画质值时不写，别替别人发明约定。
    val mirrorGenre = existingGenres.any { qualityTagCategory(it) != null }
    val genreAdd = if (mirrorGenre) {
        toAdd.filter { t ->
            qualityTagCategory(t) != null && existingGenres.none { it.equals(t, ignoreCase = true) }
        }
    } else emptyList()
    if (toAdd.isEmpty() && toRemove.isEmpty() && genreRemove.isEmpty() && genreAdd.isEmpty()) return xml
    var out = xml
    for (t in toRemove) {
        // 连同行首缩进与行尾换行一起删，不留空行
        out = out.replace(
            Regex("(?im)^[ \\t]*<tag>\\s*${Regex.escape(t)}\\s*</tag>\\r?\\n?"),
            "",
        )
    }
    for (g in genreRemove) {
        // genre 不用行锚定：inline 写法（`<movie><genre>1080P</genre><genre>剧情</genre>…`）
        // 也要能删；缩进与行尾换行一起吃掉，行式写法不留空行。
        out = out.replace(
            Regex("(?i)[ \\t]*<genre>\\s*${Regex.escape(g)}\\s*</genre>\\r?\\n?"),
            "",
        )
    }
    if (toAdd.isNotEmpty() || genreAdd.isNotEmpty()) {
        val block = buildString {
            toAdd.forEach { t -> append("<tag>${nfoTagValue(t)}</tag>") }
            if (genreAdd.isNotEmpty()) {
                if (isNotEmpty()) append("\n  ")
                genreAdd.forEach { g -> append("<genre>${nfoTagValue(g)}</genre>") }
            }
        }
        // ★ 插在**根开始标签之后**，而不是 `</movie>` 之前。
        //
        // 畸形 nfo 里"中途就 </movie>"往往伴随开始/结束标签不配对（实测 abc-123：actor 开 9 闭 10），
        // NfoParser 走到那个多余闭合标签就抛异常、返回已收到的部分 —— 断点之后的东西（包括插在
        // `</movie>` 前的标签）全都读不到。改之前的表现就是：文件确实变了、日志也"写入成功"，
        // 但媒体库 tags 里始终没有新标签。
        // 放到最前面（`<movie>` 紧跟其后）就与畸形点无关了；Kodi 对子元素顺序没有要求。
        val rootOpen = listOf("<movie", "<tvshow", "<episodedetails")
            .firstOrNull { out.contains(it, ignoreCase = true) } ?: return null
        val openIdx = out.indexOf(rootOpen, ignoreCase = true)
        val openEnd = out.indexOf('>', openIdx)
        if (openEnd < 0) return null
        val at = openEnd + 1
        out = out.substring(0, at) + "\n  " + block + out.substring(at)
    }
    return out
}

/**
 * `<tag>` 的值转义：自定义标签里可能有 `& < >`（用户手输，不转义就是坏 XML，
 * 重扫时解析直接失败，表现成"标签写进去了但片没了"）。nfo 里存的是转义后的文本。
 */
private fun nfoTagValue(t: String): String = t
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
