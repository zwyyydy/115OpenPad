package com.open115.pad.data.media

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// ---------------- 媒体库（类 Yamby）Room 实体 ----------------
// 数据源是 115 网盘上的 Emby 范式目录（两种实测结构：{tmdbid-…} 前缀聚类 / 演员目录番号聚类）。
// DB 是索引缓存，权威仍是云盘上的 .nfo；scan_state 记录每个目录的扫描状态支撑手动扫描可续跑。

@Entity(
    tableName = "movies",
    indices = [
        Index("seriesKey"),
        // 拼音/首字母搜索：客户端算好存列，查询侧只做 LIKE。
        // 索引对 `%kw%` 不生效（子串匹配没法走 B 树），但"哪些行还没回填"的扫描有索引可走。
        Index("titlePinyin"),
        Index("titleInitials"),
        // 扫描/删除按目录键/路径定位、详情回查按视频 pick_code：没有索引就是整张 movies 全表扫。
        Index("sourceDirKey"),
        Index("dirPath"),
        Index("videoPickCode"),
    ],
)
data class MovieEntity(
    // 唯一键：tmdbid（示例影片式）或番号如 ABC-301（演员式）
    @PrimaryKey val mediaKey: String,
    val title: String = "",
    val year: Int? = null,
    val rating: Double? = null,
    val plot: String? = null,
    val genre: String? = null,
    /** 番号式资源=剧标记（无 tmdbid、按演员组织）；Emby 式资源=false */
    val isEpisodeLike: Boolean = false,
    /**
     * 所属系列的 mediaKey；**null = 自己就是顶层条目**（影片 / 系列本身）。
     *
     * 剧集包扫出来是"系列根一条 + 每季 N 条分集"，而 DB 里原来没有任何字段把两边连起来
     * （只有目录层级），于是海报墙只能把分集也当卡片铺出来 —— 一部剧显示成 10 张一样的卡。
     * 现在扫描时把"往上第一个有元数据的祖先目录那条 row 的 key"写进分集行，
     * 海报墙只显示 seriesKey IS NULL 的顶层条目，点进系列再列它的分集。
     *
     * 分集自己也有一条 key（它是 `movies` 里的一行），seriesKey 只是额外的"我属于谁"。
     */
    val seriesKey: String? = null,
    /** 云盘里的影片目录 id（cid），直达播放/重新扫描用 */
    val dirCid: String? = null,
    val dirPath: String? = null,
    /** 主视频文件的 pick_code（多视频时取第一个） */
    val videoPickCode: String? = null,
    val videoName: String? = null,
    /** 海报（竖版）/背景（横版）文件的 pick_code，加载时解析直链 */
    val posterPickCode: String? = null,
    val fanartPickCode: String? = null,
    /**
     * 剧照（`extrafanart/fanart1.jpg … fanart15.jpg`）的 pick_code，**按文件名自然序**存成一列，
     * 用 \n 连接（pick_code 里不会出现换行，与 libraries.rootCid 同一套约定）。
     *
     * 为什么挤在一列而不是单开一张表：它是一条影片的**有序附属列表**，除了"详情页按顺序铺出来"
     * 没有别的查询需求（不参与搜索/排序/关联），开表要多一套增删改与联级清理。
     *
     * **扫描期只存 pick_code，不下载字节** —— 剧照一次十几张，建库时全下会把扫描拖长好几倍、
     * 也白占缓存；详情页打开时才按需缓存（见 MediaDetailScreen）。
     */
    val extraFanartPickCodes: String? = null,
    /**
     * 剧照目录（`extrafanart/`）与演员头像目录（`.actors/`）的 cid。
     *
     * 只在「彻底删除」时用得上：这两个目录里的文件**列父目录列不出来**，
     * 要删就得再列一次子目录把 file_id 换回来（同 nfoFid 那套"缺就补"的思路）。
     */
    val extraFanartDirCid: String? = null,
    val actorsDirCid: String? = null,
    /** 自己目录里的缩略图（番号式的 `-thumb.jpg`、分集的剧照）。继承来的不算自己的 */
    val thumbPickCode: String? = null,
    /** nfo 文件的 pick_code 与云盘 upt，增量重扫时跳过未变化的条目 */
    val nfoPickCode: String? = null,
    val nfoUpt: Long = 0,
    /**
     * **nfo 的完整解析结果**（[NfoMeta] 的 JSON）。
     *
     * 为什么整份存 JSON 而不是每个字段一列：nfo 里能刮出来的字段有四十多个（原名/标语/时长/
     * 国家/语言/编剧/合集/技术参数/音轨字幕…），逐列建的话每加一个字段就要一次建表迁移；
     * 而这里面**只有标题/年份/评分/简介/分类/演员**这几样要参与查询与排序（它们已经是独立的列、
     * 也是海报墙与检索在用的），其余都是"详情页展示用"的长尾 —— 一列 JSON 就够。
     *
     * 取用见 MediaDetailScreen（`Json.decodeFromString<NfoMeta>`），写入见 MediaScanner。
     * 老库升级后这一列是空的：详情页那时只显示原有的字段，重扫一次就补上。
     */
    val nfoJson: String? = null,
    /**
     * 首映日期（nfo 的 `<premiered>`，原样 `yyyy-MM-dd`）。
     *
     * 提成独立列只为**排序**（作品列表可按首映时间排）—— 字符串序就是时间序，
     * 不用转时间戳。详情页显示的那份仍在 [nfoJson] 里。
     */
    val premiered: String? = null,
    /**
     * 入库时间（nfo 的 `<dateadded>`，**epoch 毫秒**）。
     *
     * 存毫秒而不是原字符串：排序时要跟本机索引时间 [scannedAt]（毫秒）兜底混用，
     * 字符串和数字没法比大小。解析见 [parseNfoDateMillis]。
     */
    val dateAdded: Long? = null,
    /**
     * 主视频 / nfo / 海报 / 背景 / 缩略图的 **file_id**（115 的 `ufile/delete` 只认 file_ids，
     * pick_code 不认）。
     *
     * 只在「彻底删除」时用得上，所以扫描时顺手存下来 —— 不存的话删一个条目还得再列一次
     * 它所在目录去换 id，而那个目录可能已经被用户改过了。
     *
     * 图片也要删：只删视频和 nfo 的话，那个目录里还剩 poster/fanart，
     * 用户看到的"彻底删除"跟没删干净一样。
     */
    val videoFid: String? = null,
    val nfoFid: String? = null,
    val posterFid: String? = null,
    val fanartFid: String? = null,
    val thumbFid: String? = null,
    val sourceDirKey: String = "",
    /**
     * **首次**索引时间（epoch 毫秒）：入库时间没有 `<dateadded>` 时的兜底（与 [dateAdded]
     * COALESCE 混排），更新重扫（改 nfo/换海报/替换片源）会保留原值 —— 否则每次编辑元数据
     * 入库排序都会把这条片顶到最前（用户报的"更新 nfo 入库时间也变了"）。
     */
    val scannedAt: Long = 0,
    /**
     * 片名的拼音串（无声调、小写、去分隔）与首字母。入库时算一次；老库由启动回填补齐。
     * 查询见 MediaDao.searchAll；计算见 [PinyinText]。
     *
     * defaultValue 必须和迁移里的 `DEFAULT ''` 一致：Room 会校验列默认值，
     * 一边有默认值一边没有会在打开数据库时直接报 schema 不一致。
     */
    @ColumnInfo(defaultValue = "''") val titlePinyin: String = "",
    @ColumnInfo(defaultValue = "''") val titleInitials: String = "",
    // ---- AI 翻译缓存（只用于显示，**绝不覆盖 title/plot**）----
    /** 翻译后的标题；原文没变（[zhSourceHash] 命中）才有效 */
    val titleZh: String? = null,
    /** 翻译后的简介 */
    val plotZh: String? = null,
    /** 翻译时的原文哈希：重新刮削改了原文后，这份翻译自动失效 */
    val zhSourceHash: String? = null,
    val zhAt: Long = 0,
) {
    /** 剧照 pick_code 列表（存的是 \n 连接的串，见 [encodePickCodes]） */
    val extraFanartList: List<String> get() = decodePickCodes(extraFanartPickCodes)
}

/**
 * 多值 pick_code 列的编解码：`\n` 连接。
 *
 * pick_code 是 115 自己生成的短标识（字母数字），**不可能含换行**，
 * 所以用它当分隔符不会歧义 —— 与 [MediaLibraryEntity.rootCid] 是同一套约定。
 * 空列表编码成 null 而不是空串：DB 里"没有剧照"只有一种表示。
 */
fun encodePickCodes(codes: List<String>): String? =
    codes.filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null }

fun decodePickCodes(raw: String?): List<String> =
    raw?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

/**
 * 详情页那张**背景图**用哪个 pick_code —— 也是"没有海报时裁兜底海报"的源。
 *
 * 优先 `fanart.jpg`；没有就用**第一张剧照**（刮了 extrafanart 的目录往往没有单张背景图，
 * 详情页本来就是这么兜的）。扫描器与海报墙必须用同一份判断：两边取到不同的图，
 * 就会出现"详情页背景是 A、裁出来的海报是 B"。
 */
fun backgroundSourceOf(fanartPickCode: String?, extraFanartPickCodes: String?): String? =
    fanartPickCode?.takeIf { it.isNotBlank() } ?: decodePickCodes(extraFanartPickCodes).firstOrNull()

@Entity(tableName = "episodes", primaryKeys = ["mediaKey", "episodeKey"])
data class EpisodeEntity(
    val mediaKey: String,
    /** 剧内集标识：文件名公共前缀（S01E02 / 02 等） */
    val episodeKey: String,
    val season: Int? = null,
    val episode: Int? = null,
    val videoPickCode: String? = null,
    val videoName: String? = null,
    val thumbPickCode: String? = null,
    val nfoPickCode: String? = null,
)

@Entity(tableName = "actors", indices = [Index("name", unique = true)])
data class ActorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /**
     * 演员头像的 pick_code —— 来自影片目录里的 `.actors/<演员名>.jpg`（TMM 那套）。
     *
     * ★ 头像挂在**演员**这一行、而不是挂在影片上，是"同名复用"这条需求的落点：
     *   actors 表按名字唯一，所以 A 片扫到了头像，B 片（同一个演员、目录里没有 `.actors`）
     *   进详情页时直接读到同一份 —— 既不重复下载、也不重复落盘（缓存按 pick_code 命名）。
     *   写入规则见 MediaDao.linkActorWithAvatar：**已有头像就不覆盖**。
     *
     * 没头像的演员保持 null，详情页退回首字母圆底。
     */
    val avatarPickCode: String? = null,
    /** 头像文件所在的 `.actors` 目录 cid：彻底删除时判断"这个头像是不是跟着这条片一起删掉了" */
    val avatarDirCid: String? = null,
)

@Entity(
    tableName = "movie_actors",
    primaryKeys = ["mediaKey", "actorId"],
    indices = [Index("actorId")],
)
data class MovieActorEntity(
    val mediaKey: String,
    val actorId: Long,
)

@Entity(tableName = "tags", indices = [Index("name", unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Entity(
    tableName = "movie_tags",
    primaryKeys = ["mediaKey", "tagId"],
    indices = [Index("tagId")],
)
data class MovieTagEntity(
    val mediaKey: String,
    val tagId: Long,
)

/** 每个目录的扫描状态：手动触发、可续跑、upt 增量重扫 */
@Entity(
    tableName = "scan_state",
    primaryKeys = ["dirKey"],
    indices = [Index("dirPath")],
)
data class ScanStateEntity(
    val dirKey: String,
    val dirPath: String = "",
    /** 0 未扫 / 1 进行中 / 2 完成 */
    val status: Int = 0,
    /** 目录的最近修改时间（列表 upt），未变则跳过 */
    val cloudUpt: Long = 0,
    /**
     * 目录指纹（见 [dirFingerprintOf]）：目录里所有条目的名字+大小+upt+pickCode 的哈希。
     *
     * 比 `cloudUpt` 准：删除、改名、移动进来都会让它变，而 upt 的最大值不会。
     * 空串 = 还没算过（v9 之前的老数据），下一次扫描会重扫一遍这个目录并补上。
     */
    val dirFingerprint: String = "",
    val scannedAt: Long = 0,
    /**
     * 上次扫描时，**父目录列表里**这个目录项自己的 `upt`。
     *
     * 这是快速扫描最要紧的一列：`upt` 对"成员集合变化"敏感（文件/子目录的新增、删除、移入移出
     * —— 实测），所以"现在父目录给我的 upt 跟我记的一样"就等于"我这层的成员没动过"。
     * 注意它跟 [cloudUpt] **不是一回事**：那个是"目录内各条目 upt 的最大值"，是我们自己算的。
     */
    val parentUpt: Long = 0,
    /**
     * 同上，父目录列表里这个目录项自己的 `uet`（见 [FileItem.uet]）。
     *
     * `upt` 对改名不敏感，所以再拿 `uet` 兜一道 —— 它要是也对改名无感，这条判据就是个恒等比较，无害。
     */
    val parentUet: Long = 0,
    /**
     * 上次列这个目录时，它的列表里**有没有会递归进去的**子目录（屏蔽目录 `extrafanart` / `.actors` /
     * 花絮那些**不算**）。
     *
     * 有子目录 = 不是叶子 → 快速扫描**不剪**它：变化不向上传播，想确认它的子目录没变，
     * 只能把它列出来看子项的 `upt`。
     *
     * ★ 屏蔽目录故意不算：它们的内容变化本来就不顶本目录的任何时间字段，把它们算"有下级"
     * 会让每个带侧挂素材的影片目录永远剪不动（真机实测：列目录数与增量完全一样）。
     * 代价是"往 extrafanart 里加图"要等抽查/全量才补上 —— 只影响详情页剧照，不影响片名与索引。
     */
    val hasSubDirs: Boolean = false,
    /**
     * 扫描逻辑版本（见 [MediaScanner.SCAN_LOGIC_VERSION]）。
     *
     * 快速扫描只剪"用当前这套判据扫过的目录"：老版本写的行是 0 → 一律先列一次把判据补上，
     * 之后再剪。以后加判据（比如哪天验出 `uet` 对改名有反应）就 +1，全库自动重列一轮。
     */
    val logicVersion: Int = 0,
    /**
     * 目录**名字集合**的哈希（[namesTreeHashOf]，屏蔽目录除外）——「目录树扫描」专用。
     *
     * 目录树（网页 cookie 的 export_dir，只有名字）拿它当"这个目录变没变"的判据：
     * 树里算出的名字集合哈希与这一列相等 = 结构没变 → 整棵子树连列都不列。
     * 空串 = 还没按这套存过（v22 之前的老数据 / 没跑过树扫描），下一轮树扫描会列一次补上。
     */
    val treeFingerprint: String = "",
)

/** 用户建的媒体库：一个或多个云盘根路径 = 一个库（如「示例系列」「演员目录」） */
@Entity(tableName = "libraries")
data class MediaLibraryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** 云盘根目录 cid，多根时以 \n 分隔 */
    val rootCid: String,
    /** 云盘根目录完整路径，多根时以 \n 分隔（路径里不会出现换行） */
    val rootPath: String,
    val createdAt: Long = 0,
    /**
     * 手动拖动排的序号（升序在前）。**默认 0 = 没排过**：老库升级上来全是 0，
     * 排序就退化成 [MediaDao.libraries] 的第二判据（`createdAt DESC`，即"新建的在最前"），
     * 与这个功能加进来之前完全一致 —— 升级不会让谁的库顺序突变。
     *
     * 只在用户真拖过一次时整体重写（见 [MediaDao.reorderLibraries]），所以之后新建的库
     * （0）会插在最前，而不是被扔到末尾：与"新建的在最前"这条老规矩一致。
     */
    val sortOrder: Int = 0,
    /** 扫描限速：相邻两次 115 API 请求的最小间隔（毫秒），0 = 不限。**阶梯限速打开时忽略它** */
    val rateLimitMs: Long = 0,
    /**
     * **阶梯限速**（防 ban）：请求间隔按"这一轮扫到第几个目录"分档自动加长，见 [tierRateLimitMs] ——
     * 前 10 个 500ms、11~20 个 1000ms、21~50 个 1500ms、51~100 个 2000ms、100 以上 2500ms。
     *
     * 为什么要有它：定死一个值只有两种选择 —— 按小库设（大库后半程太猛、容易被 ban）
     * 或按大库设（小库白等）。实测被 ban 的风险是**累计请求量**堆出来的，所以越往后越慢才是对的。
     *
     * 打开时 [rateLimitMs] 不再参与（两套规则同时生效只会互相打架）。
     */
    val rateTiered: Boolean = false,
    /**
     * 每列 [TIER_REST_EVERY] 次目录**休息几分钟**（0 = 不休息）。可选设置。
     *
     * 与阶梯限速是两件事（可以只开休息）：阶梯限速是"每个请求慢一点"，休息是"连着问了几百次之后
     * 停一会儿" —— 大库一轮扫描几千次请求时，后者才是真正让 115 那边"看不出这是脚本"的那道闸。
     * 界面给 3/4/5 分钟三档（用户要求的就是 3~5 分钟）。
     */
    val tierRestMinutes: Int = 0,
    /** 程序启动时对这个库自动扫描（**开关**；关掉 = 定时扫描"不选"） */
    val autoScanOnStart: Boolean = false,
    /**
     * 自动扫描的**方式**：存 `ScanMode` 的枚举名（`Fast` / `Incremental`），空串 = 老库。
     *
     * 老库（这一列是空的）按 [autoScanModeOrDefault] 落到**增量** —— 与这个功能加进来之前
     * 完全一致的行为，升级不会让谁的库突然改走快速扫描（那条路的判据更多、更省请求，
     * 但有"目录内改名漏一轮"的已知盲区，得让用户自己选）。
     *
     * 存名字不存序号：枚举顺序以后可能调整（见 [WorksSort] 同一套理由）。
     */
    val autoScanMode: String = "",
    /**
     * 自动扫描的**最小间隔（小时）**：距上次扫描不到这么久就跳过，0 = 不限（每次启动都扫）。
     *
     * 只在程序启动时判断一次（见 App115 的启动块）：115 有频控，一轮增量扫描的代价是
     * "每个目录一次列表请求"，一个几千文件的库跑起来是分钟级 —— 每次开 App 都扫并不合适，
     * 而这个开关的用户预期就是"别太频繁"。判断本身是纯本地的（比较 [lastScanAt]），零请求。
     */
    val autoScanIntervalHours: Int = 0,
    /**
     * 上次扫描**跑完**的时间（毫秒，0 = 从未扫过）。由 [MediaScanner.runScan] 在收尾时写。
     *
     * 记的是"结束"而不是"开始"：开始就记的话，一轮卡在列目录阶段失败的扫描也算数，
     * 库里就会在这之后 N 小时内不再自动扫。反过来，一轮连一个目录都没跑完（列目录就抛了）
     * 也不记 —— 那种情况就是网络问题，下次启动应该再试。
     */
    val lastScanAt: Long = 0,
    /**
     * 体积过滤：**视频小于这么多 MB 就不入库**，0 = 不过滤。
     *
     * 为什么按库配而不是全局：同一个账号下的库差异很大 —— 正片库里 100MB 以下的多半是
     * 预告/花絮/样本（不该占海报墙的位置），而番号式短片的正常体积可能就几百 MB，
     * 全局设一个数必然有一边不合适。
     *
     * 过滤发生在**聚类阶段**（见 clusterFiles），不是入库阶段：被滤掉的视频当它不存在，
     * 所以"1 个正片 + 1 个预告"的目录仍然算**单视频**（影片），不会被误判成多集目录。
     */
    val minVideoSizeMb: Int = 0,
) {
    val rootCids: List<String> get() = rootCid.split('\n').filter { it.isNotBlank() }
    val rootPaths: List<String> get() = rootPath.split('\n').filter { it.isNotBlank() }

    companion object {
        fun joinRoots(cids: List<String>, paths: List<String>): Pair<String, String> =
            cids.filter { it.isNotBlank() }.joinToString("\n") to
                paths.filter { it.isNotBlank() }.joinToString("\n")

        /**
         * 拖动排序：把 [from] 那张挪到 [hover] 那一格（两侧下标都是**拖动前**的下标）。
         *
         * 语义是"插到落点那张的位置上"：落点后面的整体往后让一格、落点那张自己往前挪一格。
         * 于是"扔到第一张"= 排最前、"扔到最后一张"= 排最后，两个方向同一套规则，不用分情况。
         *
         * ★ 两处边界都在这里挡掉，别让调用方各自判：下标越界直接原样返回（拖动中断、列表在拖动
         *   期间被扫描任务改了都可能给出野下标），同下标（拖回原位）也原样返回 —— 否则会白写一次库。
         */
        fun reorderIds(ids: List<Long>, from: Int, hover: Int): List<Long> {
            if (ids.size < 2) return ids
            if (from !in ids.indices || hover !in ids.indices || from == hover) return ids
            val moved = ids.toMutableList()
            val item = moved.removeAt(from)
            moved.add(hover, item)
            return moved
        }
    }
}

/**
 * 这个库的定时扫描方式。**老库（[MediaLibraryEntity.autoScanMode] 是空串）落到增量** ——
 * 行为与"定时扫描只能选增量"那会儿一模一样，升级不改变任何人的库。
 *
 * 只有 [ScanMode.Fast] 与 [ScanMode.Tree] 会被认出来，别的值（含未来版本写的全量）一律当增量：
 * 定时扫描**不提供全量** —— 每次启动都重新索引整个库既慢又费频控额度，
 * 真需要全量时用户在库菜单里手动点一次就行。
 */
val MediaLibraryEntity.autoScanModeOrDefault: ScanMode
    get() = when (autoScanMode) {
        ScanMode.Fast.name -> ScanMode.Fast
        ScanMode.Tree.name -> ScanMode.Tree
        else -> ScanMode.Incremental
    }

/**
 * 这次启动该不该自动扫这个库。判据纯本地（只比时间戳），零请求。
 *
 * - 间隔 0 = 不限 → 每次启动都扫（这个开关本来的行为）
 * - 从未扫过（[MediaLibraryEntity.lastScanAt] = 0）→ 要扫
 * - 正好等于间隔 → 要扫（`>=` 而不是 `>`：设 1 小时就是"满 1 小时可以扫"）
 *
 * 抽成函数而不是写在启动块里，是为了能被单测钉住 —— 时间相关的判断最容易差一个边界。
 */
fun MediaLibraryEntity.autoScanDue(now: Long): Boolean {
    // 从未扫过：**必须显式判**，不能靠"now - 0 很大"—— 那依赖机器时钟是真实时间
    // （单测里的小时钟就会翻车，设备时钟被改小也一样）
    if (lastScanAt <= 0L) return true
    val intervalMs = autoScanIntervalHours.coerceAtLeast(0) * 3_600_000L
    return intervalMs <= 0L || now - lastScanAt >= intervalMs
}

/**
 * 观影历史：一条 = 在**媒体库里**播过一次的视频（key 就是它的 pick_code）。 *
 * 为什么自己记：115 那边只有「按 pick_code 查某一条的进度」（`GET open/video/history`），
 * **没有"列出看过的片"的接口** —— 媒体库页里那份「观影历史」只能靠本机记。
 *
 * **只收媒体库的播放**（见 PlayerActivity.intent 的 recordHistory）：文件页的播放记录在
 * 「操作记录」里已经有一份，两处都记是重复；本机文件（传输中心/外部分享进来的）也不在媒体库里。
 *
 * 主键就是播放链路自己用的那个 key，所以"再看一次"天然是更新同一条、不会重复堆。
 * 海报/标题**不存这里**（存了会跟库不同步）：列表查询时 join movies 现取，
 * 见 [MediaDao.watchHistoryRows]。
 */
@Entity(tableName = "watch_history", indices = [Index("updatedAt")])
data class WatchHistoryEntity(
    @PrimaryKey val itemKey: String,
    /** 播放时看到的名字。列表里优先显示库里的标题（见 watchHistoryRows） */
    val name: String,
    val positionMs: Long,
    val durationMs: Long,
    /** 最后一次有进度的时间：列表按它倒序，"刚才看的"在最上面 */
    val updatedAt: Long,
    /**
     * 本机/外部源（uri 形式）—— 播放时不能再当 pick_code 去解析直链。
     *
     * 现在**恒为 false**：写入链路只记媒体库（云端）播放。留着这一列有两个原因：
     * ① 表结构已经随 v13 落盘，为了它再迁移一次不值当；
     * ② 列表页仍然认它（历史行万一是本机源，点下去要走 localIntent 而不是解析直链）。
     */
    val local: Boolean = false,
)

/**
 * 弹幕缓存（实验室：弹幕）：一条 = 一部视频（key 就是它的 pick_code）。
 *
 * 两级内容：匹配结果（episodeId）与弹幕本体（commentsJson）。
 *  - episodeId 空串 = **匹配失败的负缓存**：弹幕源里没这部片，短期内别再去搜它
 *    （搜索要走外网，反复空查纯浪费）；
 *  - commentsJson 为 null = 匹配成功但弹幕没拉到（拉取接口有频控，失败留给下次重试，
 *    不动 episodeId）。
 *
 * 弹幕本体存紧凑 JSON（[timeMs, mode, color, text] 数组），同一片覆盖写不堆行；
 * 整表按 [DANMU_CACHE_KEEP] 条 LRU 裁剪。
 *
 * ⚠️ 本体一列可能到几 MB（`withRelated=true` 会把关联源的弹幕一起拉来，一部 3 小时的片
 * 实测四万多条 ≈ 1.5M 字符 ≈ 4MB UTF-8）。**读它绝不能走 SELECT ***：Android 的
 * CursorWindow 放不下单行（默认约 2MB）时 SQLite 抛 SQLiteBlobTooBigException，
 * 连元数据都读不回来 —— 读元数据用 [DanmuCacheMeta]，读本体用分块（见 MediaDao.danmuJson）。
 */
@Entity(tableName = "danmu_cache")
data class DanmuCacheEntity(
    @PrimaryKey val pickCode: String,
    /** 弹弹play 语义的 episodeId；空串 = 没匹配上 */
    val episodeId: String,
    val animeTitle: String,
    val episodeTitle: String,
    /** 匹配时间：负缓存的保鲜判据，也是整表 LRU 的排序键 */
    val matchedAt: Long,
    /** 拉到的弹幕（紧凑 JSON）；null = 还没拉到 */
    val commentsJson: String?,
    /** 弹幕拉取时间：本体按它保鲜（弹幕会持续新增，隔太久的重拉一遍） */
    val commentsAt: Long,
    val commentCount: Int,
)

/**
 * [DanmuCacheEntity] 的元数据视图（**不含弹幕本体**）：匹配结果 + 时间戳 + 本体字符数。
 * `jsonLength` 非空 = 拉到过弹幕本体（本体本身分块读，见 MediaDao.danmuJson）。
 */
data class DanmuCacheMeta(
    val pickCode: String,
    /** 空串 = 匹配失败的负缓存 */
    val episodeId: String,
    val animeTitle: String,
    val episodeTitle: String,
    /** 匹配时间：负缓存的保鲜判据，也是整表 LRU 的排序键 */
    val matchedAt: Long,
    /** 弹幕拉取时间：本体按它保鲜 */
    val commentsAt: Long,
    val commentCount: Int,
    /** 本体的字符数；null = 还没拉到 */
    val jsonLength: Int?,
)

/** danmu_cache 的保留条数：一部电影一条，400 条远超任何人的观看速度 */
const val DANMU_CACHE_KEEP = 400

/**
 * 弹幕本体单次读的字符数（MediaDao.danmuJson 分块）。
 *
 * CursorWindow 默认约 2MB（部分 OEM 4MB），而一列 TEXT 在窗口里按 UTF-8 计：最坏情况
 * 全 4 字节字符 → 256K 字符 ≈ 1MB，离下限还有一倍余量；4MB 的本体 = 16 次查询，
 * 每次都是同一行的页缓存读，代价可以忽略。
 */
const val DANMU_JSON_CHUNK_CHARS = 256_000

/**
 * 观影历史 + **媒体库里的元数据**（海报 / 更像片名的标题），列表页直接用。
 *
 * join 规则：历史行的 key 就是视频的 pick_code，而 `movies.videoPickCode` 正是它 ——
 * 命中说明这部片在某个库里，于是海报、标题都能现取（库里改了名、换了海报，历史页立刻跟着变）。
 *  - 分集（剧集包里的某一集、分 CD 的某张盘）自己那条也带海报（扫描时从系列继承的），
 *    所以影片这层只 join 一次
 *  - 标题取 `COALESCE(s.title, m.title)`：分集显示**系列名**（列表里"示例剧集三"比"第 7 集"好认），
 *    集名当副标题（[ownTitle]，跟主标题不一样时才显示）
 */
data class WatchHistoryRow(
    val itemKey: String,
    val name: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val local: Boolean,
    val posterPickCode: String?,
    /** 库里的标题（分集时是所属系列/影片的名字）；不在任何库里为 null */
    val libraryTitle: String?,
    /** 这条视频自己那行的标题（分集就是集名）；不在库里为 null */
    val ownTitle: String?,
    /**
     * 这条视频**现在**还在某个媒体库里吗（join 上 movies 才 true）。
     * 观影历史页故意连孤儿行也显示（退回用文件名认），「继续观看」横排只要在库的 ——
     * 片删了（详情页删、扫描陈旧清理）它就得从横排里消失。
     */
    val inLibrary: Boolean,
)

/**
 * 一条扫描记录：**什么时候、扫的哪个库、结果如何、新增了哪些片**。
 *
 * 为什么单独一张表而不是塞进「操作记录」（OpLog）：那是**文件操作**的流水（复制/移动/上传…），
 * 混在一起既冲淡它、又受它 1000 条上限的牵连；而扫描记录要能带**海报图**展示新增影片，
 * 它需要 join `movies` —— 那是媒体库自己的事，就该待在媒体库这一侧。
 *
 * [libraryName] 冗余存一份：库被删了记录也还看得懂"这条是哪个库的"。
 * [newKeys] 存的是**影片键**不是标题 —— 标题与海报在界面里 join `movies` 现取，
 * 库里改了名、换了海报，旧记录里也跟着变（存快照的话记录一多就会跟库不一致）。
 */
@Entity(tableName = "scan_log", indices = [Index("at")])
data class ScanLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 库 id（0 = 没有对应库，例如手工指定根目录扫的） */
    val libraryId: Long = 0,
    val libraryName: String,
    /** 完成时间（毫秒）—— 记录列表按它倒序 */
    val at: Long,
    val elapsedMs: Long = 0,
    val totalDirs: Int = 0,
    val doneDirs: Int = 0,
    val skippedDirs: Int = 0,
    val indexed: Int = 0,
    val postersFetched: Int = 0,
    val stopped: Boolean = false,
    /** 扫描方式（"全量"/"增量"/"快速"）。老记录是空串 = 当"增量"看 */
    val mode: String = "",
    /**
     * 这一轮**列目录请求次数**（[MediaScanner] 里的计数器）。
     *
     * 存在的意义就是量化快速扫描省了多少：增量模式它约等于处理过的目录数，
     * 快速模式应该显著更小 —— 数字不对就说明剪枝没生效。
     */
    val listRequests: Int = 0,
    /** 新增影片的 mediaKey，`\n` 分隔（路径里不会出现换行，键同理） */
    val newKeys: String = "",
) {
    val newKeyList: List<String> get() = newKeys.split('\n').filter { it.isNotBlank() }

    /** 交给界面拼摘要（文案统一在 [ScanReport] 里，见它的注释） */
    fun toReport(): ScanReport = ScanReport(
        libraryName = libraryName,
        startedAt = at - elapsedMs,
        finishedAt = at,
        totalDirs = totalDirs,
        doneDirs = doneDirs,
        skippedDirs = skippedDirs,
        indexed = indexed,
        postersFetched = postersFetched,
        newCount = newKeyList.size,
        stopped = stopped,
        mode = mode,
        listRequests = listRequests,
    )
}
