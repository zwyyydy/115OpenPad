package com.open115.pad.data.media

import com.open115.pad.data.FileItem
import kotlinx.serialization.Serializable

/**
 * 目录嗅探：把一个目录里的文件按「公共前缀」聚成影视条目。
 * 覆盖两种实测结构：
 *  1. Emby 影片目录：`示例影片 (1979) {tmdbid-348}.nfo/.jpg/-fanart.jpg/-logo.png` + `folder.jpg` + 视频 .iso
 *  2. 演员目录（演员目录）：`ABC-301.mp4/-poster.jpg/-fanart.jpg/-thumb.jpg/.zh-CN.srt` + `ABC-301.nfo`
 *
 * 聚类规则：文件名去掉 {tmdbid-…}、去掉 -poster/-fanart/-thumb/-logo 等装饰后缀和
 * 语言后缀（.zh-CN）与扩展名，剩下的公共前缀即一组；视频扩展名是主文件。
 *
 * 前缀聚完之后还有一步**合并**：目录里只有一个"有元数据没视频"的簇、一个"有视频没元数据"的簇时，
 * 它们是同一部片（刮削器给文件夹改了名、视频还是下载时的原名），合成一条 —— 见 [clusterFiles] 里的判据。
 */

private val VIDEO_EXTS = setOf("mkv", "mp4", "avi", "iso", "ts", "mov", "wmv", "flv", "m2ts", "webm")
private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "bmp")

/** 装饰后缀：命名规范里跟在前缀后面的角色标记 */
private val DECOR_SUFFIXES = listOf("-fanart", "-poster", "-thumb", "-logo", "-banner", "-disc", "-backdrop", "-keyart", "-landscape", "-clearart")

/**
 * **无前缀**的"目录级"标准文件名（Kodi/Emby 约定）：它们属于整个目录，不参与前缀分组。
 *
 * ★ 必须在前缀分组之前认掉。`fanart.jpg` 早先会聚出一个前缀为 `fanart` 的组 ——
 * 装饰后缀表里是**带连字符**的 `-fanart`，而文件名就是裸的 `fanart`，`endsWith` 匹配不上。
 * `season01-poster.jpg` 同理聚出 `season01`。这两个多出来的组会把组数顶高，
 * 直接害死下面那个海报兜底（见 [clusterFiles] 里 anchor 的注释）。
 */
private val DIR_POSTER_NAMES = setOf("poster", "folder")
private val DIR_FANART_NAMES = setOf("fanart", "backdrop", "background")
private val DIR_THUMB_NAMES = setOf("thumb")
private val DIR_OTHER_NAMES = setOf("logo", "clearlogo", "banner", "disc", "landscape")

/**
 * 季描述文件的前缀：`season.nfo` / `season01.nfo` / `specials.nfo`。
 *
 * 它们**有 nfo 没视频**，能通过"有视频或有 nfo"那道过滤 → 凭空生成一条标题为「季 1」的
 * 垃圾卡片（实测 2026-09-23：示例剧集 那个库多出一行 mediaKey=`season`）。
 * 它描述的是"季"而不是影视条目，不该出现在海报墙上。
 *
 * `tvshow.nfo` **不在这里**：剧集根目录通常没有视频文件，系列条目正是靠它建起来的。
 */
private val SEASON_DESC_PREFIX = Regex("""(?i)^(season|specials)\d*$""")

/** 一组文件：同公共前缀的 .nfo/.jpg/视频 归一类 */
data class Cluster(
    val prefix: String,
    val video: FileRef? = null,
    val nfo: FileRef? = null,
    val poster: FileRef? = null,
    val fanart: FileRef? = null,
    val thumb: FileRef? = null,
)

/**
 * 一个云盘文件。
 *
 * [fid] 是 115 的 file_id —— **删云端文件时只能用它**（`ufile/delete` 收的是 file_ids，
 * pick_code 不认）。扫描时列表响应里就带着，顺手存下来，否则删的时候还得再列一次目录。
 */
@Serializable
data class FileRef(
    val name: String,
    val pickCode: String,
    val sizeBytes: Long,
    val upt: Long,
    val fid: String = "",
)

/** 从文件名前缀提取 {tmdbid-348} 里的 348（右括号必须转义，否则 ICU 正则编译崩） */
val TMDB_ID = Regex("""\{tmdbid-(\d+)\}""")

/**
 * 目录指纹：把目录里**所有条目**（含子目录项）的身份压成一个定长哈希。
 *
 * 增量扫描靠它判断"这个目录变没变"。原来的判据是"目录内 upt 的最大值"，只反映
 * "有没有出现比它更新的东西"，**删除、改名、把文件移进来都不会让它变** ——
 * 实测「示例影片（系列）」的 upt 从建库那天起就没动过，而里面先后加过片子、删过文件、还原过文件。
 * 115 里目录项自己的 upt 就是创建时间，内容变化根本不顶它。
 *
 * 取四项：
 *  - `name` / `sizeBytes` / `upt` —— 云盘上这个东西本身变了吗
 *  - `pickCode` —— **我们存下来的那个字段**变了吗（重传/替换后 pickCode 会换，索引得跟着更新）
 *
 * ★ 必须**排序后再哈希**：115 的列表顺序不稳定（按 upt 倒序返回），顺序进了指纹
 *   就会天天判成"变了"，把增量扫描退化成全量。
 * ★ 分隔符用 NUL：文件名里不可能出现它，拼接不会歧义（用 `|` 之类就可能）。
 * ★ 用 MD5 而不是 `hashCode()`：32 位哈希在几千个目录上有可观的碰撞概率，
 *   一次碰撞就是"某个目录永远被跳过"。
 */
fun dirFingerprintOf(files: List<FileRef>): String {
    if (files.isEmpty()) return ""
    val joined = files
        .map { "${it.name}\u0000${it.sizeBytes}\u0000${it.upt}\u0000${it.pickCode}" }
        .sorted()
        .joinToString("\u0001")
    val digest = java.security.MessageDigest.getInstance("MD5").digest(joined.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/**
 * 目录**名字集合**的哈希（只看名字，不看大小/时间/pickCode）——「目录树扫描」的比对基准。
 *
 * 为什么单独一套：树扫描拿 115 服务端导出的目录树（只有名字，无大小/时间/pick_code）
 * 与本地比，[dirFingerprintOf] 在树那边算不出来。两侧必须用同一个函数：
 * 扫描侧从列目录页算（存进 `scan_state.treeFingerprint`），树侧从解析出的名字集合算 ——
 * 两边相等 = 这个目录的结构（成员名单）自上次扫描以来没变过。
 *
 * ★ 与 [dirFingerprintOf] 同两条铁律：排序后再哈希（115 列表顺序不稳）、MD5（防碰撞）。
 */
fun namesTreeHashOf(names: Collection<String>): String {
    if (names.isEmpty()) return ""
    val joined = names.sorted().joinToString("\u0001")
    val digest = java.security.MessageDigest.getInstance("MD5").digest(joined.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/**
 * 一个文件的**聚类前缀**：去扩展名、去语言后缀（`.zh-CN`）与装饰后缀（`-poster` 等），
 * 剩下的就是它在 [clusterFiles] 里的组名。
 *
 * 从 `clusterFiles` 里的局部函数提出来（刮削写回也要用它生成 `<前缀>.nfo` /
 * `<前缀>-poster.jpg`）—— 两边必须**同一份规则**：前缀对不上，写出去的文件就聚不进这条片。
 * 只对视频/图片/nfo/srt 有前缀概念，别的扩展名返回 null。
 */
fun fileBasePrefix(name: String): String? {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return null
    val ext = name.substring(dot + 1).lowercase()
    if (ext !in VIDEO_EXTS && ext !in IMAGE_EXTS && ext != "nfo" && ext != "srt") return null
    var stem = name.substring(0, dot)
    // 去掉语言后缀（.zh-CN 在去扩展名后残留）
    stem = stem.replace(Regex("""\.[a-zA-Z]{2}(-[a-zA-Z]{2})?$"""), "")
    // 去掉装饰后缀
    for (s in DECOR_SUFFIXES) {
        if (stem.lowercase().endsWith(s)) {
            stem = stem.substring(0, stem.length - s.length)
            break
        }
    }
    return stem.trim()
}

/**
 * 下载站水印前缀：`www.example.com@abc-123.mp4`、`example.net@abc-123.mp4`、`[example.com]abc-123.mp4`。
 *
 * 搬运来的资源常带这种站点标，它跟片名无关 —— 归一化比较「两个前缀是不是同一部片」时必须先剥掉。
 * 站点名要求**至少一个点**（或整段用方括号包着），否则 `ABC@123` 这种正常片名会被误剥。
 */
private val SITE_WATERMARK = Regex(
    """^(?:\[[^\]]{2,40}\]|(?:www\.)?[a-z0-9][a-z0-9-]*(?:\.[a-z0-9-]+){1,4}@)""",
    RegexOption.IGNORE_CASE,
)

/**
 * 跟在同一部片上的**清晰度 / 版本 / 音轨 / 字幕**尾标（一律带分隔符，避免啃掉番号本身）。
 *
 * 用途见 [sameFeatureBaseKey]：`abc-123-4K-C` 与 `abc-123` 是同一部片的两次命名，
 * 归一化之后要能对上。`-cd1`/`-cd2`（分盘）、`-01`/`-02`（集号）**不在**这里 ——
 * 那些是"不同的条目"，剥掉就等于把一季并成一集。
 */
private val NOISE_SUFFIXES = listOf(
    "-4k", "-8k", "-2160p", "-1440p", "-1080p", "-720p", "-uhd", "-fhd", "-hd",
    "-60fps", "-hdr", "-hevc", "-h264", "-avc1", "-aac",
    "-c", "-u", "-uc", "-chs", "-cht", "-sub", "-subs", "_pj",
)

/**
 * 「同一部片」的归一化基名 —— **只**用于在同一个目录里判断两个前缀是不是同一部片的两次命名。
 *
 * 剥三层：站点水印（[SITE_WATERMARK]）、清晰度/版本尾标（[NOISE_SUFFIXES]，可叠加：
 * `abc-123-4K-C` 先掉 `-c` 再掉 `-4k` 得到 `abc-123`）、空白与下划线，最后统一小写。
 *
 * ★ 它**只**参与比较，绝不参与聚类：`mediaKey`、写回 nfo/海报的文件名前缀仍然走
 *   [fileBasePrefix] 的原始前缀。归一化太激进，拿去当写盘前缀会把 `X-4K-C.nfo` 写成 `X.nfo`。
 */
internal fun sameFeatureBaseKey(prefix: String): String {
    var s = prefix.trim()
    SITE_WATERMARK.find(s)?.let { s = s.removeRange(it.range).trim() }
    var changed = true
    while (changed) {
        changed = false
        val lower = s.lowercase()
        for (n in NOISE_SUFFIXES) {
            // 长度要大于尾标本身：整串就是 `-C` 之类的畸形名不该被剥成空串
            if (lower.length > n.length && lower.endsWith(n)) {
                s = s.substring(0, s.length - n.length).trimEnd('-', '_', ' ')
                changed = true
                break
            }
        }
    }
    return s.lowercase().replace(Regex("""[\s_]+"""), "")
}

/** 这个文件名是不是视频（扩展名判据与聚类同一份 [VIDEO_EXTS]） */
fun isVideoFileName(name: String): Boolean {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return false
    return name.substring(dot + 1).lowercase() in VIDEO_EXTS
}

/**
 * 纯逻辑聚类（对文件名列表）。folder.jpg 是无前缀海报的兜底，归到唯一视频组。
 *
 * [minVideoBytes] > 0 时做**体积过滤**：小于它的视频当它不存在（预告/花絮/样本不该占卡片位）。
 * 过滤必须在这里、而不是入库那一步 —— 否则"1 个正片 + 1 个预告"的目录会因为看到 2 个视频
 * 被判成多集目录（`isMultiVideo`），一部电影被拆成两条。
 */
fun clusterFiles(files: List<FileRef>, minVideoBytes: Long = 0L): List<Cluster> {
    data class MutableCluster(
        val prefix: String,
        var video: FileRef? = null,
        var nfo: FileRef? = null,
        var poster: FileRef? = null,
        var fanart: FileRef? = null,
        var thumb: FileRef? = null,
        /** 这个组的视频存在、但因为太小被滤掉了 */
        var videoTooSmall: Boolean = false,
    )

    val byPrefix = LinkedHashMap<String, MutableCluster>()
    // 目录级素材：不属于任何前缀组，最后挂给"锚点簇"
    var dirPoster: FileRef? = null
    var dirFanart: FileRef? = null
    var dirThumb: FileRef? = null


    for (f in files) {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        val stem = f.name.substringBeforeLast('.')
        // 目录级标准文件名先认掉（必须在分组之前，否则会各自成组）
        if (ext in IMAGE_EXTS) {
            when (stem.lowercase()) {
                in DIR_POSTER_NAMES -> { if (dirPoster == null) dirPoster = f; continue }
                in DIR_FANART_NAMES -> { if (dirFanart == null) dirFanart = f; continue }
                in DIR_THUMB_NAMES -> { if (dirThumb == null) dirThumb = f; continue }
                in DIR_OTHER_NAMES -> continue
            }
        }
        val prefix = fileBasePrefix(f.name) ?: continue
        val decor = DECOR_SUFFIXES.firstOrNull { stem.lowercase().endsWith(it) }
        val c = byPrefix.getOrPut(prefix) { MutableCluster(prefix) }
        when {
            ext in VIDEO_EXTS -> when {
                c.video != null -> Unit // 一组只要一个主视频
                minVideoBytes > 0 && f.sizeBytes < minVideoBytes -> c.videoTooSmall = true
                else -> c.video = f
            }
            ext == "nfo" -> if (c.nfo == null) c.nfo = f
            ext in IMAGE_EXTS -> when (decor) {
                "-poster" -> if (c.poster == null) c.poster = f
                "-fanart", "-backdrop" -> if (c.fanart == null) c.fanart = f
                "-thumb", "-landscape" -> if (c.thumb == null) c.thumb = f
                else -> if (c.poster == null) c.poster = f // 无角色标记的图当海报
            }
        }
    }

    // 条目 = 有视频或有 nfo 的组；季描述文件（season.nfo）除外
    val entries = byPrefix.values
        .filter { it.video != null || it.nfo != null }
        .filterNot { it.video == null && SEASON_DESC_PREFIX.matches(it.prefix) }
        // 视频被体积滤掉的组**整条丢掉**：留着会变成"有海报有简介、点播放却说没有可播放文件"的卡片。
        // 只丢"曾经有视频且被滤掉"的组 —— 纯 nfo 组（tvshow.nfo）照旧保留，剧集条目靠它建起来。
        .filterNot { it.video == null && it.videoTooSmall }

    // ---- 元数据与视频前缀对不上 / 同一部片被重复下载：合成一条 ----
    // 实测两个来源（都是用户报的"点播放说没提取码/没可播放文件"）：
    //  ① 「示例演员」库 `ABC-101-4K-C 示例演员/`：nfo 与三张图叫 `ABC-101-4K-C.*`，
    //     唯一那个约 34GB 的视频却叫 `ABC-101-U.mp4` —— 刮削器给**文件夹**改了名，视频还是下载时的原名。
    //  ② `示例演员/abc-123-4K-C 示例演员/`：nfo/海报/字幕全是 `abc-123-4K-C.*`，
    //     目录里却躺着**两份同一个正片**（`abc-123.mp4` 与 `www.example.com@abc-123.mp4`，约 12GB）。
    // 不合并的后果一样：有元数据的那条 videoPickCode 是 null，点播放弹「这一集没有提取码」；
    // 视频各自另出没海报没标题的卡，还因为没评分排在墙尾。
    //
    // 判据分四档，从"名字本身就说明是同一部片"往"只能靠结构唯一性猜"递减 ——
    // 前三档都要求**同基名**（[sameFeatureBaseKey] 归一化后相等），第四档才退回唯一性：
    //  ① 恰好一个「有 nfo 没视频」的簇 M：把同基名的纯视频簇（可以多份，重复下载）
    //     并进来，主视频取其中体积最大的 —— 上面 ② 那种。
    //  ② 恰好一个「有 nfo 也有视频」的簇：同基名的纯视频簇是它的重复副本，吞掉不出卡。
    //  ③ 整个目录一个 nfo 都没有、且**只有一组**同基名的视频：只留体积最大那份，其余当重复拷贝。
    //  ④ 前缀对不上但结构唯一（上面 ① 那种）：全目录唯一视频簇 + 恰好一个 nfo 簇。
    //
    // 为什么「恰好一个 / 同基名」这两道闸不能松：一季的集（`剧名 - S01E01`）、分 CD
    // （`-cd1`/`-cd2`）、同演员不同番号，基名各不相同，四档全都不命中；两个以上 nfo 簇
    // 也说不清该信谁（宁可不合并，也别把别人的 nfo 挂到这部片上）。
    //
    // 合成的那条**用元数据簇的身份**（前缀 → mediaKey、标题、nfo、海报都是它的），
    // 视频从被吞的簇里借；图只补它自己没有的。这样一张卡、点播放直接落在这个视频上，
    // 不必再走"合成行 + 分集"那套（那是分 CD 多个视频时才需要的）。
    fun loneMetadataPair(): Pair<MutableCluster, MutableCluster>? {
        // ④ 唯一带视频的簇且它没有 nfo
        val v = entries.filter { it.video != null }.singleOrNull()?.takeIf { it.nfo == null } ?: return null
        // 除它之外恰好一个有 nfo 的簇
        val m = entries.filter { it !== v && it.nfo != null }.singleOrNull() ?: return null
        return m to v
    }

    /** 返回 (身份簇, 被吞的簇们)；被吞的簇不再单独建卡。判据见上面四档 */
    fun metadataGroup(): Pair<MutableCluster, List<MutableCluster>>? {
        val vids = entries.filter { it.video != null }
        if (vids.isEmpty()) return null

        // ① 唯一「有 nfo 没视频」的身份簇：吸收同基名的纯视频（重复下载可以有好几份）
        entries.filter { it.video == null && it.nfo != null }.singleOrNull()?.let { meta ->
            val key = sameFeatureBaseKey(meta.prefix)
            val same = vids.filter { it.nfo == null && sameFeatureBaseKey(it.prefix) == key }
            if (same.isNotEmpty()) return meta to same
        }
        // ② 唯一「有 nfo 也有视频」的簇：同基名的纯视频簇是它的重复副本
        entries.filter { it.video != null && it.nfo != null }.singleOrNull()?.let { master ->
            val key = sameFeatureBaseKey(master.prefix)
            val dup = vids.filter { it !== master && it.nfo == null && sameFeatureBaseKey(it.prefix) == key }
            if (dup.isNotEmpty()) return master to dup
        }
        // ③ 没有任何 nfo、且只有一组同基重复：留最大的那份
        if (entries.none { it.nfo != null }) {
            val dupGroups = vids.groupBy { sameFeatureBaseKey(it.prefix) }.values.filter { it.size > 1 }
            if (dupGroups.size == 1) {
                val g = dupGroups.single()
                val master = g.maxByOrNull { it.video!!.sizeBytes }!!
                return master to g.filter { it !== master }
            }
        }
        // ④ 兜底：结构唯一、只是前缀对不上
        val lone = loneMetadataPair() ?: return null
        return lone.first to listOf(lone.second)
    }

    // ★ 必须在挑锚点**之前**合并：合成后的簇既带元数据又带视频，目录级的 poster.jpg/fanart.jpg
    //   正是给"这一条"的（早先是"唯一带视频的簇"拿到，也就是那个没元数据的半边）。
    val merged = metadataGroup()?.let { (master, absorbed) ->
        // 身份簇自己没有视频时才借；它本来就有（档②③）就别替换，那是它自己的正片
        if (master.video == null) {
            absorbed.mapNotNull { it.video }
                // 优先"名字干净"的那份（不是站点水印版），再比体积 —— 同一部片的重复下载里挑最完整的
                .maxWithOrNull(
                    compareBy<FileRef> { if (SITE_WATERMARK.containsMatchIn(it.name)) 0 else 1 }
                        .thenBy { it.sizeBytes }
                )
                ?.let { master.video = it }
        }
        for (c in absorbed) {
            master.poster = master.poster ?: c.poster
            master.fanart = master.fanart ?: c.fanart
            master.thumb = master.thumb ?: c.thumb
        }
        // 用引用比较：MutableCluster 是 data class，字段全等时 == 会误删另一条
        entries.filterNot { e -> absorbed.any { it === e } }
    } ?: entries

    // 目录级海报/背景挂给哪个簇（锚点）：
    //   ① 本目录**唯一**带视频的簇 —— 单影片目录（示例影片那种）
    //   ② 带 nfo 但没有视频的簇 —— 剧集根目录的 tvshow.nfo 就是"系列本身"，海报就该挂它
    //   ③ 都没有就不挂（例如季目录里 9 集 + 一张季海报：挂给哪一集都是张冠李戴）
    //
    // ☠ 早先的条件是 `byPrefix.size == 1`，那对剧集根目录**永远不成立**：目录里
    //    fanart.jpg / season01-poster.jpg 各自成组就够把组数顶到 3，于是整个兜底失效 ——
    //    实测 2026-09-23「示例剧集」那个库：目录里明明有 poster.jpg(651KB) + fanart.jpg(390KB)，
    //    索引里两个字段却都是 null，海报墙上系列卡是空白。
    //
    // ① 在 ② 之前：电影目录里混进一个无关的 xxx.nfo 时，海报不该挂到那个 nfo 组上。
    // （合并过的那种目录里，①指的就是合成的那条 —— 它才是这部片。）
    val anchor = merged.singleOrNull { it.video != null }
        ?: merged.firstOrNull { it.nfo != null && it.video == null }

    return merged.map { c ->
        val onAnchor = c === anchor
        Cluster(
            prefix = c.prefix,
            video = c.video,
            nfo = c.nfo,
            poster = c.poster ?: dirPoster.takeIf { onAnchor },
            fanart = c.fanart ?: dirFanart.takeIf { onAnchor },
            thumb = c.thumb ?: dirThumb.takeIf { onAnchor },
        )
    }
}

/**
 * 剧集判定：一个目录里有多个视频组（季集目录），每组是一条集。
 * 影片判定：一个目录只聚出一组。
 *
 * [minVideoBytes] 见 [clusterFiles] —— 它在聚类阶段就滤掉了小视频，所以这里的计数
 * 天然只算"留下的那些"，不会把预告片算进集数。
 */
data class DirScan(
    val clusters: List<Cluster>,
    val isMultiVideo: Boolean,
)

fun sniffDirectory(files: List<FileRef>, minVideoBytes: Long = 0L): DirScan {
    val clusters = clusterFiles(files, minVideoBytes)
    return DirScan(clusters = clusters, isMultiVideo = clusters.count { it.video != null } > 1)
}

/** 剧集键：从文件名前缀提取 S01E02 / 第X集；没有则用前缀本身 */
fun episodeKeyOf(prefix: String): String =
    Regex("""[Ss](\d{1,2})[Ee](\d{1,3})""").find(prefix)?.value
        ?: Regex("""[Ee][Pp]?(\d{1,3})""").find(prefix)?.value
        ?: prefix

/**
 * 入库主键（`movies.mediaKey` 是主键，撞了就是互相覆盖）。
 *
 * - **影片**：优先用 nfo 里的 tmdb id —— 同一部片换个目录、换个文件名还是同一条，不会重复入库；
 *   没有 id 才退回前缀（番号式的 `ABC-301` 就是这样）。
 * - **分集**：一律用**文件前缀**，**绝不用 nfo 的 id**。
 *
 * ★ 分集这条是踩出来的：实测「示例剧集三 (2021)」36 集的 nfo 里 `uniqueid` 全是同一个值
 *   （刮削器把整部剧的 id 写进了每一集），拿它当主键 → 36 集全写进同一行，
 *   最后写的那一集把其余 35 集覆盖掉，海报墙上就只剩一张卡、点进去只有一集。
 *   前缀是每个文件自己的（`示例剧集三 - S01E07 - 第7集`），天然一集一个。
 *
 * 前缀也不带 tmdb id：有些包会把 `{tmdbid-118759}` 写进**每个**文件名里，那同样会撞。
 *
 * 影片那条统一成 `tmdb-<id>`（id 来自 nfo 或文件名都算）：早先两条路会产出 `tmdb-8078`
 * 和 `8078` 两个不同形状的键，同一部片于是可能入库两次。
 */
fun mediaKeyOf(prefix: String, nfoTmdbId: String?, isEpisodeLike: Boolean): String {
    if (isEpisodeLike) return prefix
    val id = nfoTmdbId ?: TMDB_ID.find(prefix)?.groupValues?.get(1)
    return if (id != null) "tmdb-$id" else prefix
}

/**
 * 跨库同名影片的键后缀：`<基键>#lib<库 id>`。
 *
 * `movies.mediaKey` 是**全局**主键，而库归属是按 `dirPath` 前缀推的 —— 两个不相交的库里
 * 各有一部同样的片（同一个 tmdb id / 番号）时，后扫的那个会把先扫的整行 upsert 走
 * （dirPath 一改，前者海报墙上就少一张卡，用户说的"后者夺取前者"）。
 *
 * 只给**第二份及以后**的副本加后缀，基键留给先到的那份：已有库的行键一个都不变，
 * 搜索/观看历史/详情浮层里那些按 mediaKey 的引用也就不会断。
 */
internal fun libraryScopedKey(baseKey: String, libraryId: Long): String = "$baseKey#lib$libraryId"

/** [dirPath] 是不是 [roots] 里某个根（含根本身、任意层级之下）。路径比较只看整段，别用裸 startsWith */
internal fun isDirUnderRoots(dirPath: String?, roots: List<String>): Boolean {
    val p = dirPath?.trimEnd('/').orEmpty()
    if (p.isEmpty()) return false
    return roots.any { root ->
        val r = root.trimEnd('/')
        r.isNotEmpty() && (p == r || p.startsWith("$r/"))
    }
}

/**
 * 这个基键要不要让给 `#lib<id>` 后缀（判据纯逻辑，单测钉在 [com.open115.pad.data.media.LibraryScopedKeyTest]）。
 *
 * - 本库已经建过 scoped 行 → **继续用它**（基键那行后来被删了也不回到基键：键一变，
 *   扫描记录里的新增键、详情浮层的旧卡就都指不到了）；
 * - 基键没人占 / 就是本目录 / 在本库的另一个根下（同一库里的重复目录仍旧只出一张卡）→ 用基键；
 * - 只剩"被**别的**库那份占着"这一种 → 本库另起一行。
 *
 * 物理身份（同一份文件被搬了目录）不在这里判 —— 那需要查库，见 `MediaScanner.KeyScope.resolve`。
 */
internal fun needsLibraryScopedKey(
    baseOwnerPath: String?,
    ownScopedPath: String?,
    currentDirPath: String,
    libraryRoots: List<String>,
): Boolean {
    if (ownScopedPath != null) return true
    if (baseOwnerPath == null) return false
    if (baseOwnerPath.trimEnd('/') == currentDirPath.trimEnd('/')) return false
    return !isDirUnderRoots(baseOwnerPath, libraryRoots)
}

/**
 * 集号排序键：`...S01E02...` → `1*10000 + 2 = 10002`；解析不出返回 Int.MAX_VALUE（沉底）。
 *
 * 返回单个 Int 而不是 Pair：`kotlin.Pair` **不实现 Comparable**，`compareBy` 用不了它。
 *
 * **不能按标题字符串排**：`S01E10` > `S01E09` 按字典序碰巧对，但 `S01E2` > `S01E10`
 * 也成立 —— 集数一上两位数顺序就乱。集号一定得按数值比。
 */
fun episodeSortKey(title: String): Int {
    val m = Regex("""[Ss](\d{1,2})[Ee](\d{1,3})""").find(title) ?: return Int.MAX_VALUE
    return m.groupValues[1].toInt() * 10_000 + m.groupValues[2].toInt()
}

/**
 * 演员名从哪来（按优先级）——**nfo 是权威**，目录名只是最后手段。
 *
 *  ① nfo 的 `<actor><name>`：刮削器写的演员表，顺序也是演职员表顺序
 *  ② `.actors/` 目录里的文件名：同样出自刮削器，而且**正是头像的键** ——
 *     名字从这里取，头像就一定配得上（实测 `ABC-101-U` 那种没 nfo 的分集，
 *     目录名启发式会猜出 `-4K-C 示例演员` 这种脏名字，而 `.actors/示例演员.jpg`
 *     给的是干净的真名）
 *  ③ [actorsFromDirName]：番号式目录名里带演员（`ABC-301 示例演员二,示例演员三`）。
 *     两个来源都没有时才用，属于"猜"，所以排在最后。
 */
fun actorsOf(
    nfoActors: List<String>,
    actorAvatarNames: List<String>,
    dirPath: String,
): List<String> = nfoActors.ifEmpty {
    actorAvatarNames.distinct().takeIf { it.isNotEmpty() } ?: actorsFromDirName(dirPath)
}

/**
 * 番号式目录名提演员：`ABC-301 示例演员二,示例演员三` → ["示例演员二", "示例演员三"]。
 *
 * 只在影片自己的目录名以「字母+数字的番号段」开头时才认（ABC-301 / ABC-303）：
 * Emby 影片目录（`示例影片 (1979)` / `Sample Movie (1979)`）不以番号开头，天然不匹配，不会误提。
 * 目录名只是番号时（`/演员目录/示例演员二,示例演员三/ABC-301/`）往上一层目录名找。
 */
fun actorsFromDirName(dirPath: String): List<String> {
    val segments = dirPath.trimEnd('/').split('/').filter { it.isNotBlank() }
    if (segments.isEmpty()) return emptyList()
    val own = segments.last()
    val code = CODE_PREFIX.find(own) ?: return emptyList()
    val body = own.substring(code.value.length).trim()
    if (body.isNotEmpty()) return splitActors(body)
    // 上一层是演员目录：要求带分隔符或含 CJK，避免把 "演员目录" 这类普通目录名当演员
    val parent = segments.getOrNull(segments.size - 2) ?: return emptyList()
    val looksLikeActors = parent.any { it in ",，、;；" } || parent.any { it.code in 0x4E00..0x9FFF }
    if (!looksLikeActors) return emptyList()
    return splitActors(parent)
}

private fun splitActors(body: String): List<String> =
    body.split(Regex("""[,，、;；]+"""))
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.length <= 30 }
        .distinct()

/** 番号段：字母开头、可带数字，以 -/_ 接 2-6 位数字（ABC-301 / ABC-303） */
private val CODE_PREFIX = Regex("""^[A-Za-z][A-Za-z0-9]{0,14}[-_]\d{2,6}\s*""")

// ---------------- 分集继承（海报/背景图） ----------------

/** 季级海报/背景：`season01-poster.jpg` / `Season 01 - Poster.jpg` / `season-specials-fanart.jpg` */
val SEASON_ART_POSTER = Regex("""(?i)^season[-_ ]?(\d+|specials)[-_ ]*poster\.(jpg|jpeg|png|webp)$""")
val SEASON_ART_FANART = Regex("""(?i)^season[-_ ]?(\d+|specials)[-_ ]*(fanart|backdrop|background)\.(jpg|jpeg|png|webp)$""")

/** 往上找祖先目录时最多爬几层（`Series/Season 1/Disc 1/` 这种更深的结构也够用） */
const val MAX_INHERIT_HOPS = 3

/**
 * 这个文件是不是媒体库的素材图（海报 / 背景 / 缩略图 / logo…）。
 *
 * **只按扩展名认，不按文件名。** 真实库里最常见的海报就叫
 * `示例影片4 (1997) {tmdbid-8078}.jpg`（跟视频同名、没有任何角色后缀），按名字认会漏掉它，
 * 用户看到的就还是"删完目录里还剩一张图"。名字那套词汇表
 * （[DIR_POSTER_NAMES] / [DECOR_SUFFIXES] / 季图正则）回答的是另一个问题 ——
 * **这张图属于哪个条目**；这里只需要回答"这个文件是不是图"。
 *
 * 用在「彻底删除」的收尾上（见 MovieDeleter.sweepOrphanArt）：
 * **目录里已经没有任何本库条目**时才清，所以不怕删到别人的图 —— 那里已经没有"别人的"了。
 * 扩展名清单跟扫描器认图的那一份是同一个常量，不会走岔。
 */
fun isArtImageFile(name: String): Boolean {
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return false
    return name.substring(dot + 1).lowercase() in IMAGE_EXTS
}

// ---------------- 侧挂素材：剧照（extrafanart）与演员头像（.actors） ----------------
//
// 刮削好的影片目录里常见两个子目录（实测结构，见用户库 ABC-103-C）：
//   `extrafanart/fanart1.jpg … fanart15.jpg`  剧照，十几张
//   `.actors/<演员名>.jpg`                     演员头像（TinyMediaManager 那套）
// 它们**不是**独立条目：文件本身没有视频也没有 nfo，聚类天然聚不出东西来，
// 所以是"挂在影片目录上的附属素材"。这两个目录的清单在扫描期**本来就会列到**
// （扫描时递归列全部子目录），取它们零额外请求。

/** 剧照目录名（不区分大小写匹配目录项） */
val EXTRAFANART_DIR_NAMES = listOf("extrafanart")

/** 每片专属剧照目录的尾巴：`<片名前缀>-extrafanart/` */
const val PER_MOVIE_FANART_SUFFIX = "-extrafanart"

/**
 * 是不是"每片专属"的剧照目录？是就返回片名前缀（保留原大小写，只去尾巴）。
 *
 * 存在的理由：`extrafanart/` 是**整个目录共享**的（扫描器把同一份剧照挂到目录里每一条行上），
 * 一个目录放多部片时剧照会串到别的片上。App 的刮削器因此改传 `<片名前缀>-extrafanart/`，
 * 按前缀归属、各挂各的；共享目录继续认（MDCx/Emby 一部一片目录的布局，一字不变）。
 */
fun perMovieFanartPrefix(name: String): String? {
    val n = name.lowercase()
    if (!n.endsWith(PER_MOVIE_FANART_SUFFIX)) return null
    return name.substring(0, name.length - PER_MOVIE_FANART_SUFFIX.length).trim().takeIf { it.isNotEmpty() }
}

/**
 * 一个文件/目录条目属于**哪一部片**（分 CD 的算同一部）—— 认不出返回 null。
 *
 * 「一部一目录」归位与「多片目录让你选」都靠它分组：
 *  - 视频/装饰图/nfo 用 [fileBasePrefix] 取基名，再剥 CD 尾巴（`X-cd1` 与 `X-cd2` 归成 `X`）；
 *  - 专属剧照目录 `<基名>-extrafanart` 归到它前缀那部片。
 * 这样"搬一部片"会把它的正片（含各张盘）+ 同名 nfo/海报/背景 + 专属剧照目录一起带走，
 * 不会把分 CD 的一部片拆成两半、也不会漏搬它的图。
 */
fun movieGroupOf(item: FileItem): String? {
    val base = if (item.isDir) perMovieFanartPrefix(item.fn) else fileBasePrefix(item.fn) ?: return null
    if (base == null) return null
    return base.replace(CD_SUFFIX, "").trim().ifEmpty { base }
}

/** 演员头像目录名：TMM 写 `.actors`，也有刮削器写不带点的 `actors` */
val ACTORS_DIR_NAMES = listOf(".actors", "actors")

/**
 * 剧照目录里的图，按**自然序**排。
 *
 * 自然序不是锦上添花：`fanart10.jpg` 按字符串排会跑到 `fanart2.jpg` 前面，
 * 详情页里剧照顺序看着就是乱的。
 * 非图片（`Thumbs.db`、`desktop.ini`、字幕）一律不算剧照。
 */
fun extraFanartFilesOf(files: List<FileRef>): List<FileRef> =
    files.filter { isArtImageFile(it.name) }.sortedWith { a, b -> compareNatural(a.name, b.name) }

/**
 * 演员头像目录：**归一化后的演员名 → 头像文件**。
 *
 * 文件名就是演员名（`示例演员.jpg`）。用归一化的名字做键，是因为同一部片的演员名
 * 可能来自 nfo、也可能来自目录名，两处的大小写/空格不会完全一致（见 [normalizeActorName]）。
 *
 * 同名多份（`张三.jpg` 与 `张三.png`）只留先到的那份：头像只需要一张。
 */
fun actorAvatarFilesOf(files: List<FileRef>): Map<String, FileRef> {
    val out = LinkedHashMap<String, FileRef>()
    for (f in files) {
        if (!isArtImageFile(f.name)) continue
        val name = f.name.substringBeforeLast('.')
        val key = normalizeActorName(name)
        if (key.isNotEmpty()) out.putIfAbsent(key, f)
    }
    return out
}

/**
 * 演员名归一化：只用于**配对**（`.actors` 里的文件名 ↔ nfo/目录名里的演员名）。
 *
 * 去掉全部空白（含全角空格）并转小写：`"John Doe"` / `"john doe"` / `"John  Doe"` 归一成同一个键。
 * 日文汉字与假名不做转换 —— 那种差异（`示例演员假名` vs `示例演员`）本质是两个不同的名字写法，
 * 猜错了会给演员配错头像，不如不配。
 */
fun normalizeActorName(name: String): String =
    name.filterNot { it.isWhitespace() }.lowercase()

/**
 * 自然序比较：数字段按**数值**比，其余按字符比（不区分大小写）。
 * 让 `fanart2.jpg` 排在 `fanart10.jpg` 前面，也让 `S01E2` 排在 `S01E10` 前面。
 */
fun compareNatural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var i2 = i
            while (i2 < a.length && a[i2].isDigit()) i2++
            var j2 = j
            while (j2 < b.length && b[j2].isDigit()) j2++
            // 去前导零后再比：先比长度（长的数值大），同长再比字典序
            val na = a.substring(i, i2).trimStart('0').ifEmpty { "0" }
            val nb = b.substring(j, j2).trimStart('0').ifEmpty { "0" }
            val c = if (na.length != nb.length) na.length - nb.length else na.compareTo(nb)
            if (c != 0) return c
            i = i2
            j = j2
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    // 一个是另一个的前缀：短的排前面（fanart1.jpg 在 fanart1a.jpg 前）
    return (a.length - i) - (b.length - j)
}

/**
 * 这个目录项是不是"侧挂素材目录"（剧照 / 演员头像）。
 *
 * 扫描循环靠它把这两个目录**从条目的文件来源里排除**：它们的内容已经按附属素材
 * 处理过了，再当普通文件参与聚类只会白跑一遍（虽然聚不出东西）。
 */
fun isSideArtDirName(name: String): Boolean {
    val n = name.lowercase()
    return n in EXTRAFANART_DIR_NAMES || n in ACTORS_DIR_NAMES || n.endsWith(PER_MOVIE_FANART_SUFFIX)
}

// ---------------- 剧集目录识别（刮削入口用） ----------------

/** `S01E02` 式分集名（大小写不限） */
private val EPISODE_SE = Regex("""s\d{1,2}e\d{1,3}""")

/** `1x05` 式分集名：前后都不能是数字，否则 `1080x720` 会被误判 */
private val EPISODE_NXN = Regex("""(^|[^0-9])\d{1,2}x\d{1,3}([^0-9]|$)""")

/** 这个文件名像不像一集（SxxExx 或 季x集） */
fun isEpisodeFileName(name: String): Boolean {
    val n = name.lowercase()
    return EPISODE_SE.containsMatchIn(n) || EPISODE_NXN.containsMatchIn(n)
}

/** `S01E02` → (1,2) */
private val EPISODE_SE_NUM = Regex("""(?i)s(\d{1,2})e(\d{1,3})""")

/** `1x05` → (1,5)：前后都不能是数字（避开 1080x720） */
private val EPISODE_NXN_NUM = Regex("""(?:(?:^|[^0-9])(\d{1,2})x(\d{1,3})(?:[^0-9]|$))""")

/**
 * 从文件名抽 (季, 集)。认 `SxxExx`（优先）与 `季x集` 两种，认不出返回 null。
 *
 * 分集写 nfo 靠它把本地文件对到 TMDB 的某一集。`SxxExx` 先试：一部片同时有 `S01E02` 和
 * 分辨率 `1080x720` 时，后者被数字边界挡掉、且前者已先命中，不会串。
 */
fun parseEpisodeNumber(name: String): Pair<Int, Int>? {
    EPISODE_SE_NUM.find(name)?.let { m ->
        val s = m.groupValues[1].toIntOrNull()
        val e = m.groupValues[2].toIntOrNull()
        if (s != null && e != null) return s to e
    }
    EPISODE_NXN_NUM.find(name)?.let { m ->
        val s = m.groupValues[1].toIntOrNull()
        val e = m.groupValues[2].toIntOrNull()
        if (s != null && e != null) return s to e
    }
    return null
}

/** `Season 1` / `第2季` 式季目录名 */
private val SEASON_DIR = Regex("""(?i)^(season[ _-]?\d+|第\s*\d+\s*季)""")

fun isSeasonDirName(name: String): Boolean = SEASON_DIR.matches(name.trim())

/**
 * 这个目录像不像"一部剧集"（该走剧级刮削、而不是"多片让你选"）：
 *  - 直接放着一堆分集文件（≥2 且多数是 `SxxExx`/`季x集`）；或
 *  - 本级没视频、但有 `Season N` 季目录（系列根）。
 *
 * 判据刻意保守：一部片的 `X.1080p.x264` 不会被认成分集（没有 SxxExx，分辨率的 `x` 也被前后数字边界挡掉）。
 */
fun looksLikeTvDirectory(items: List<FileItem>): Boolean {
    val videos = items.filter { !it.isDir && isVideoFileName(it.fn) }
    if (videos.size >= 2 && videos.count { isEpisodeFileName(it.fn) }.let { it >= 2 && it.toLong() * 5 >= videos.size.toLong() * 3 }) {
        return true
    }
    return videos.isEmpty() && items.any { it.isDir && isSeasonDirName(it.fn) }
}

// ---------------- 屏蔽的子目录：花絮 / 预告 / 访谈 ----------------
//
// Kodi / Emby 约定的"附加内容"目录名。它们**既不当条目、也不当素材**：整棵子树都不扫。
// 不屏蔽的话，里面的视频会各自聚成条目——实测 `ABC-201 示例演员/behind the scenes/`
// 里每一段花絮都变成海报墙上的一张卡，还带自己的 nfo/海报，混在正片里根本分不出来。
//
// ★ 不含 `Specials`：剧集包里那是"特别篇"季（S00），是真的分集。
// ★ 也不含 `Sample`：小样该由**每库的体积过滤**（minVideoSizeMb）挡，按目录名一刀切
//   容易误伤（有的库把正片放在叫 sample 的目录里？不至于，但体积过滤已经够用）。
private val EXTRA_DIR_NAMES = setOf(
    "behind the scenes", "behindthescenes", "behind_the_scenes", "behind scenes",
    "extras", "extra", "featurettes", "featurette",
    "trailers", "trailer", "interviews", "interview",
    "deleted scenes", "deletedscenes", "deleted_scenes",
    "shorts", "clips", "bonus",
)

/** 是不是"附加内容"目录（花絮/预告/访谈…）——整棵子树不扫 */
fun isExtraDirName(name: String): Boolean = name.trim().lowercase() in EXTRA_DIR_NAMES

/**
 * 扫描时要**整棵跳过**的目录名：侧挂素材（内容归父目录）+ 附加内容（丢弃）。
 *
 * 两者处理方式不同（见 [sideArtOf]），但"不进递归、不当条目"是一样的 ——
 * 放在一起是为了不漏：新增一类要屏蔽的目录时只改这一个判断。
 */
fun isIgnoredDirName(name: String): Boolean {
    val n = name.trim()
    if (isSideArtDirName(n) || isExtraDirName(n)) return true
    // 115 的同名重复会在目录名后补 "(1)" / "（1）"：`behind the scenes(1)`、`extrafanart（1）`
    // 也得算屏蔽 —— 否则重复出来的花絮/素材目录会被当成影片索引出来（web-cookie 支线真机实测）。
    // ★ 只剥一层后缀再判一次：正片目录带 (1)（`abc-123 xxx(1)`）不受影响，照常入库。
    val stripped = n.replace(Regex("[（(]\\d+[)）]$"), "").trim()
    return stripped.length != n.length && (isSideArtDirName(stripped) || isExtraDirName(stripped))
}

// ---------------- 分 CD / 分片的资源：合成一条 ----------------

/**
 * CD/分片后缀：`-cd1` `_CD2` `.part3` `-disc1` `-dvd1` `-vol2` `X - disc 1`。
 *
 * 两边的分隔符用 `*` 而不是 `?`：`X - disc 1` 里关键字前面是「空格 减号 空格」三个字符，
 * 只吃一个的话基名会剩下 `X -`（实测踩到，标题尾巴上挂个减号很难看）。
 *
 * 只认这几个关键词：`xxx-1`/`xxx-2` 这种纯数字编号太容易误伤（`1080p`/`720p` 也是数字结尾）。
 */
private val CD_SUFFIX = Regex("""(?i)[-_. ]*(cd|disc|disk|dvd|part|pt|vol)[-_. ]*\d{1,2}$""")

/**
 * 这一组簇是不是**同一部片的多个 CD/分片**（`ABC-201-cd1` + `ABC-201-cd2`）。
 *
 * 是就返回**合并后那条的基名**（`ABC-201`），不是返回 null。
 *
 * 为什么要合并：分 CD 存的资源每张盘都是一套完整的视频 + nfo + 海报，
 * 扫描时会被当成 N 部独立的片，海报墙上就是 N 张几乎一样的卡（实测 `ABC-201 示例演员`
 * 那个目录出 2 张）。它们本来就是一部片，应该是一张卡 + 里面列 CD1/CD2 两集。
 *
 * 判据（三条都要满足，宁可不合并也别乱合并）：
 *  ① 至少两个簇；
 *  ② **至少有一个**前缀真的带 CD 后缀（全都不带就是普通的多视频目录：一季的集、不同清晰度）；
 *  ③ 去掉后缀后是同一个基名 —— 注意 `X` 与 `X-cd2` 算同一个基名，
 *     实测库里一半的分盘就是这种"第一张盘不带后缀"的命名（`ABC-202` + `ABC-202-cd2`）。
 *
 * 所以 `S01E01/S01E02`（剧集）、`xxx-1080p/xxx-720p`（同一部片的不同清晰度）都不会被合并 ——
 * 前者一条都不带 CD 后缀，后者的基名各不相同。
 */
fun cdGroupBaseOf(clusters: List<Cluster>): String? {
    if (clusters.size < 2) return null
    if (clusters.none { CD_SUFFIX.containsMatchIn(it.prefix) }) return null
    val bases = clusters.map { it.prefix.replace(CD_SUFFIX, "").trim() }
    val base = bases.first()
    if (base.isEmpty() || bases.any { it != base }) return null
    return base
}

/**
 * CD 组的**代表**：合并后那条的元数据与图取它 —— 按自然序最小的那个前缀，
 * 也就是第一张盘（`ABC-202` 或 `ABC-201-cd1`）。
 *
 * 为什么不能直接取 `first()`：115 的列表顺序是 upt 倒序、不稳定，
 * 取到 cd2 的话合并卡的标题/海报就成了第二张盘的（标题去掉 CD 标记后一样，海报不一定）。
 */
fun cdGroupLead(clusters: List<Cluster>): Cluster? =
    clusters.minWithOrNull { a, b -> compareNatural(a.prefix, b.prefix) }

/**
 * 各 CD 的入库键（`mediaKey`）。
 *
 * ★ **第一张盘不能直接用基名当键**：实测库里一半的分盘第一张就叫基名
 *   （`ABC-202.mp4` + `ABC-202-cd2.mp4`），而合成行用的正是基名 —— 撞了的话
 *   合成行会被第一张盘那条覆盖，变成 `seriesKey = 自己` 的自引用行，
 *   海报墙上直接消失（顶层只出 seriesKey IS NULL 的）。所以第一张盘改名成 `基名-cd1`。
 *
 * 顺带把"真有一个叫 `X-cd1` 的文件"这种撞车也躲开（往后顺延成 -cd2/-cd3…，
 * 名字只是内部键，界面上的标签来自各自的标题）。
 */
fun cdChildKeys(base: String, prefixes: List<String>): List<String> {
    val used = mutableSetOf(base)
    val out = mutableListOf<String>()
    for (p in prefixes) {
        var n = 1
        var key = if (p == base) "$base-cd1" else p
        while (!used.add(key)) {
            n++
            key = "$base-cd$n"
        }
        out += key
    }
    return out
}

/** 去掉标题尾巴上的 CD 标记：`… 8 小时 BEST CD1` → `… 8 小时 BEST`（合并后的卡片标题用） */
fun stripCdMarker(title: String): String = title.replace(CD_SUFFIX, "").trim()

/**
 * 从 [dirPath] 往上列出**要依次查询**的祖先路径（不含自己），到 [rootPath] 为止。
 *
 * 分集继承用：剧集包通常只在**系列根目录**放 `poster.jpg`/`fanart.jpg`（`Season 1/` 里什么都没有），
 * 于是整季的卡片全是空白。往上找第一个"有图"的祖先目录，就是系列根。
 *
 * 两条边界：
 * - **不能越过库根**（`cur.length >= stop.length`）：越过就可能借到隔壁库的图
 * - 层数封顶 [MAX_INHERIT_HOPS]：正常结构一层就命中，多留几层是给 Disc 子目录那种用的
 */
fun ancestorPaths(dirPath: String, rootPath: String, maxHops: Int = MAX_INHERIT_HOPS): List<String> {
    val stop = rootPath.trimEnd('/')
    val out = mutableListOf<String>()
    var cur = dirPath.trimEnd('/').substringBeforeLast('/', "")
    while (out.size < maxHops && cur.isNotEmpty() && cur.length >= stop.length) {
        out += cur
        if (cur == stop) break
        cur = cur.substringBeforeLast('/', "")
    }
    return out
}
