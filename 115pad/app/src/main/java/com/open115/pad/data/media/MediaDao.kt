package com.open115.pad.data.media

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** 列表项：海报墙卡片只需要标题/年份/评分/键 */
data class MovieCard(
    val mediaKey: String,
    val title: String,
    val year: Int?,
    val rating: Double?,
    val posterPickCode: String?,
    /**
     * 背景图 pick_code。海报墙只在**没有海报**时用它：拿它裁一张兜底海报
     * （见 [com.open115.pad.data.ImageUrlResolver.croppedPosterIfCached]）。
     *
     * 为什么加进这个投影（它本来有七八个查询在用）：海报墙的每张卡都得知道"兜底图在哪"，
     * 一条条查库比多带一列贵得多；而且 Room 是**编译期**校验列的，漏改一个查询直接编译失败，
     * 不会静默少一列。
     */
    val fanartPickCode: String? = null,
    /**
     * 剧照的 pick_code（\n 连接）。墙只在**没有 fanart.jpg** 时用它取第一张当兜底源 ——
     * 详情页本来就是这么兜的（见 [backgroundSourceOf]），两边取到不同的图就会出现
     * "详情页背景是 A、裁出来的海报是 B"。
     */
    val extraFanartPickCodes: String? = null,
    val isEpisodeLike: Boolean,
    /** 主视频 pick_code：海报墙点进去直接播，也用来拼"播完自动下一部"的播放列表 */
    val videoPickCode: String? = null,
    /** 副标题用：nfo 里的分类 */
    val genre: String? = null,
    /** 主视频文件名：画质微标（4K/1080P/HDR）从这里启发式推导 */
    val videoName: String? = null,
)

/**
 * 详情页「分集」列表的一行：比普通 [MovieCard] 多带每集自己的**简介 / 首播 / 季号 / 集号**
 * （这些是刮削写进 `episodedetails` nfo、扫描时落到该集行 + episodes 表的）。
 *
 * 番号式/多视频那批分集没有逐集简介，plot/aired 为空、season 常为空，界面按缺省显示。
 */
data class EpisodeRow(
    val mediaKey: String,
    val title: String,
    val plot: String?,
    val premiered: String?,
    val season: Int?,
    val episode: Int?,
    val videoPickCode: String?,
    val videoName: String?,
)

/**
 * 「视频替换」：系列 / 分 CD 条目的分片行（只取**有视频**的那些）——
 * 顶层行没有 videoFid 时，替换的"原片"从这里挑（一部剧挑一集、分 CD 挑一张盘）。
 */
data class ReplaceCandPart(
    val mediaKey: String,
    val title: String?,
    val videoName: String?,
    val videoFid: String?,
    val videoPickCode: String?,
    val dirCid: String?,
    val dirPath: String?,
)

/**
 * 「视频替换」的候选行：海报卡片要展示的列 + **dirPath** ——
 * 相似度打分时目录名也算一份（刮削标题常是英文/译名，而目录名才是用户起的中文名）。
 */
data class ReplaceMatchCard(
    val mediaKey: String,
    val title: String,
    val year: Int?,
    val rating: Double?,
    val posterPickCode: String?,
    val fanartPickCode: String?,
    val isEpisodeLike: Boolean,
    val videoPickCode: String?,
    val videoName: String?,
    val dirPath: String?,
)

/**
 * 给 `LIMIT :limit` 传这个值 = **不限制**（SQLite 把负的 LIMIT 当"全都要"）。
 *
 * 海报墙要列**整个库**，不能再落在默认的 200 上 —— 那正是"库里有 2000 部、
 * 界面上只显示 200 部"的老 bug。显式传 [MEDIA_NO_LIMIT] 比改默认值更清楚：
 * 读代码的人一眼知道这里是有意要全量，而不是忘了传。
 */
const val MEDIA_NO_LIMIT = -1

/** 搜索结果每页条数：界面滚到底再要下一页，不再一次拉全库（见 searchAll 的 offset） */
const val SEARCH_PAGE_SIZE = 60

/**
 * 批量刮削的候选行：只要"够用来搜索 + 够用来写回"的字段。
 *
 * 不复用 [MovieCard]：它没有 dirCid/dirPath，而写回（上传到该片目录、排定向重扫）
 * 两者都要；反过来说 rating/poster/genre 这些刮削候选也用不上。
 */
data class ScrapeTarget(
    val mediaKey: String,
    val title: String,
    val year: Int? = null,
    val videoPickCode: String? = null,
    val videoName: String? = null,
    val dirCid: String? = null,
    val dirPath: String? = null,
    val isEpisodeLike: Boolean = false,
)

/** 删库前收集的 pick_code：清该库对应的海报与 nfo 落盘缓存用 */
data class MediaPickCodes(
    val nfoPickCode: String?,
    val posterPickCode: String?,
    val fanartPickCode: String?,
    /** 自己目录里的缩略图（番号式的 `-thumb.jpg`）——刮削器会覆盖写它，清缓存时要一起清 */
    val thumbPickCode: String?,
    /** 视频文件本身的 pick_code：预览图缓存（封面 + 预览条）按它键，删库要跟着清 */
    val videoPickCode: String? = null,
    /**
     * 剧照（`extrafanart/`）的 pick_code，\n 连接的列。详情页看过的剧照字节按它键 ——
     * 只落在这一段里的话，删库时它就成了查不到的孤儿（movies 行已经没了）。
     */
    val extraFanartPickCodes: String? = null,
)

/**
 * 分集 / 分 CD 的 pick_code：合成行（系列父行、分 CD 合成行）的 `movies.videoPickCode`
 * 是 null，真正可播放的文件都落在 episodes 里。删库时只清 movies 会漏掉它们的缓存与历史。
 */
data class EpisodePickCodes(
    val videoPickCode: String?,
    val thumbPickCode: String?,
    val nfoPickCode: String?,
)

/** 一条"作品 → 名字"（标签名 / 演员名，给列表筛选批量取用，见 [MediaDao.tagNamesOf] / [MediaDao.actorNamesOf]） */
data class MovieNameRow(val mediaKey: String, val name: String)

/**
 * 「这部作品挂在哪些目录里」的轻量行：**影片迁移**的前置判据要用它（见 [migrateMovie]）。
 *
 * 只取判据要看的四列 —— 迁移本身不改这些行（改的是扫描器，它在新位置把同一行 upsert 回来），
 * 所以这里不需要整行的字段。
 */
data class MigrationRow(
    val mediaKey: String,
    val seriesKey: String? = null,
    /** 条目所在目录 cid。目录的 file_id 与 cid 是同一个 id（`ufile/move` 直接吃它） */
    val dirCid: String? = null,
    val dirPath: String? = null,
    /** 只为了把"撞车的是谁"说成人话（片名），判据本身不看它 */
    val title: String = "",
)

/**
 * 一条名字（标签 / 演员）盖住多少张卡片。
 *
 * 两处用：① 推荐里标签覆盖率的分子（见 [MediaDao.tagCardCounts]）；
 * ② 标签球的词条大小（见 [MediaDao.tagCloudCounts] / [MediaDao.actorCloudCounts]）。
 * 口径都按**卡片**算（分集折进它所属的系列卡），所以"球上多大"就是"点进去能看几部"。
 */
data class NameCountRow(val name: String, val tagCount: Int)

/**
 * 推荐候选：卡片字段 + **两路演员命中数**。
 *
 * ★ **标签命中不在这里**：标签要按覆盖率降权（见 [MovieRecommender.tagFactor]），那就得先知道
 * "命中的是哪条标签"，所以走 [MediaDao.matchedTagsForCards] 取回名字后在 Kotlin 里算
 * （候选上百张、每张几条，一次查询就够）。SQL 里那两个标签计数**只用于粗排**（决定谁进候选池），
 * 不参与最终打分。
 */
data class MovieRecommendation(
    val mediaKey: String,
    val title: String,
    val year: Int?,
    val rating: Double?,
    val posterPickCode: String?,
    val fanartPickCode: String?,
    val extraFanartPickCodes: String?,
    val isEpisodeLike: Boolean,
    val videoPickCode: String?,
    val genre: String?,
    val videoName: String?,
    /** 同库加成用（与自身 dirPath 前缀比对） */
    val dirPath: String? = null,
    /** `COALESCE(dateAdded, scannedAt)`：近期入库加成用 */
    val addedAt: Long? = null,
    val selfActorHits: Int = 0,
    val tasteActorHits: Int = 0,
) {
    /** 转成界面/播放列表用的卡片（与 [MovieCard] 同口径，推荐理由不进卡片） */
    fun toCard(): MovieCard = MovieCard(
        mediaKey = mediaKey,
        title = title,
        year = year,
        rating = rating,
        posterPickCode = posterPickCode,
        fanartPickCode = fanartPickCode,
        extraFanartPickCodes = extraFanartPickCodes,
        isEpisodeLike = isEpisodeLike,
        videoPickCode = videoPickCode,
        genre = genre,
        videoName = videoName,
    )
}

/**
 * 观影画像的一行：看过的那张**卡**（分集归到系列）+ 进度，用来判"看完没有"。
 *
 * `cardKey` 用 COALESCE(seriesKey, mediaKey)：历史记的是分集的 pick_code，
 * 而口味画像要的是作品本身。
 */
data class WatchedCardRow(
    val cardKey: String,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

/**
 * 删单个条目时要用的文件信息（**这条 + 它名下的分集**）。
 *
 * 那几个 `*Fid` 是云盘 file_id —— `ufile/delete` 只认它，pick_code 不认；
 * 那几个 `*PickCode` 是清本地海报/nfo 落盘缓存用的。
 *
 * `sourceDirKey` 是条目所在目录的 cid：本地删除后要拿它把该目录的扫描状态作废，
 * 否则下次增量扫描会因为"目录没变"整目录跳过，刚删掉的条目再也回不来。
 */
data class MovieFiles(
    val mediaKey: String,
    val videoFid: String?,
    val nfoFid: String?,
    val posterFid: String?,
    val fanartFid: String?,
    val thumbFid: String?,
    val videoPickCode: String?,
    val nfoPickCode: String?,
    val posterPickCode: String?,
    val fanartPickCode: String?,
    val thumbPickCode: String?,
    val sourceDirKey: String,
    /** 剧照 pick_code（\n 连接，见 [encodePickCodes]）：清本地缓存用 */
    val extraFanartPickCodes: String? = null,
    /**
     * 剧照目录 / 演员头像目录的 cid：彻底删除时按它列一次子目录换 file_id。
     * 这两个目录里的文件列**父目录**列不出来（见 deleteMovie 的注释）。
     */
    val extraFanartDirCid: String? = null,
    val actorsDirCid: String? = null,
)

/**
 * 详情页要的演员：名字 + 头像 pick_code（没有头像就是 null，UI 退回首字母圆底）。
 *
 * 头像存在 actors 表上（按名字唯一），所以这里读出来的就是"同名复用"后的结果 ——
 * 同一个演员在别的影片里扫到过头像，这部片也直接有。
 */
data class ActorCard(
    val name: String,
    val avatarPickCode: String? = null,
)

/**
 * 演员 + 它的头像落在哪儿（删影片时判断这个头像还能不能删）。
 *
 * [avatarDirCid] 是头像文件所在 `.actors` 目录的 cid：删掉这部片之后它可能已经不在
 * 本次要清理的目录里了（比如这个头像是**之前删掉的另一部片**提供的），
 * 那种情况下要单独去那个目录里删这一个文件。
 */
data class ActorAvatarRef(
    val id: Long,
    val name: String,
    val avatarPickCode: String,
    val avatarDirCid: String?,
)

/**
 * 删影片时**哪些头像可以跟着删**：只有这个演员在库里再没有别的作品了才删。
 *
 * ★ 还有别的作品在用就必须留着（连同云端文件一起留）：头像按名字全局唯一，
 *   而"同名复用"靠的就是这一份文件 —— 删了别的片就再也配不上头像，
 *   要等它们各自的目录被重扫才会好（`.actors` 里还有副本的话）。
 *
 * 判据是 movie_actors 里的**幸存链接**（本次要删的影片已经排除），
 * 纯逻辑所以单独提出来测。
 */
fun avatarsToDelete(
    avatars: List<ActorAvatarRef>,
    stillUsedNames: Set<String>,
): List<ActorAvatarRef> = avatars.filter { it.name !in stillUsedNames }

/**
 * 分集要用的"祖先行"：`seriesKey` 取它的 mediaKey，海报/背景取它的图。
 *
 * 只认 `isEpisodeLike = 0` 的行 —— 分集的上层必须是"系列/影片"，不能拿另一集当系列。
 * `ORDER BY (posterPickCode IS NULL)` 让它优先返回带海报的那条（表达式排序，false=0 排前面）。
 */
data class AncestorRow(
    val mediaKey: String,
    val posterPickCode: String?,
    val fanartPickCode: String?,
)

/**
 * 一个 mediaKey 现在归谁：落在哪个目录 + 它的**物理身份**（视频 / nfo 的 pick_code）。
 *
 * 只取三列、不读整行：跨库同名影片的判据每条都要查（见 `MediaScanner.KeyScope`），
 * 而 `nfoJson` 那种几 KB 的长列在这条路上一点用都没有。
 */
data class MovieKeyOwner(
    val dirPath: String?,
    val videoPickCode: String?,
    val nfoPickCode: String?,
)

@Dao
interface MediaDao {
    @Upsert
    suspend fun upsertMovie(movie: MovieEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEpisodes(episodes: List<EpisodeEntity>)

    @Query("DELETE FROM episodes WHERE mediaKey = :mediaKey")
    suspend fun clearEpisodes(mediaKey: String)

    @Transaction
    suspend fun replaceEpisodes(mediaKey: String, episodes: List<EpisodeEntity>) {
        clearEpisodes(mediaKey)
        insertEpisodes(episodes)
    }

    // ---- 演员/标签多对多：ensure-then-link，全在调用方的事务里 ----
    @Query("SELECT id FROM actors WHERE name = :name")
    suspend fun findActorId(name: String): Long?

    @Insert
    suspend fun insertActor(actor: ActorEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkActor(link: MovieActorEntity)

    @Query("SELECT id FROM tags WHERE name = :name")
    suspend fun findTagId(name: String): Long?

    @Insert
    suspend fun insertTag(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkTag(link: MovieTagEntity)

    @Transaction
    suspend fun linkActorByName(mediaKey: String, name: String) {
        val id = findActorId(name) ?: insertActor(ActorEntity(name = name))
        linkActor(MovieActorEntity(mediaKey, id))
    }

    /**
     * 关联演员并带上头像（来自影片目录里的 `.actors/<演员名>.jpg`）。
     *
     * ★ **已有头像就不覆盖** —— 这就是"同一个演员只需要一份头像"的实现：
     *   A 片扫到过就存下了，B 片（同演员、目录里没 `.actors`）读到的自然是同一份；
     *   即使 B 片自己也有一个副本，也不会去改写指向，于是那份副本永远不会被下载、
     *   更不会被缓存第二遍（缓存按 pick_code 命名，改了指向就会多一份字节）。
     *
     * 只在演员行**还没有头像**时补写：老库升级上来时全是 null，重扫一次就补上。
     */
    @Transaction
    suspend fun linkActorWithAvatar(
        mediaKey: String,
        name: String,
        avatarPickCode: String,
        avatarDirCid: String?,
    ) {
        val existing = findActorId(name)
        if (existing == null) {
            linkActor(MovieActorEntity(mediaKey, insertActor(
                ActorEntity(name = name, avatarPickCode = avatarPickCode, avatarDirCid = avatarDirCid),
            )))
            return
        }
        setActorAvatarIfAbsent(existing, avatarPickCode, avatarDirCid)
        linkActor(MovieActorEntity(mediaKey, existing))
    }

    /** 补头像：只在原本为空时写（空串也算空 —— 老数据/异常写入可能是空串而不是 NULL） */
    @Query(
        "UPDATE actors SET avatarPickCode = :pickCode, avatarDirCid = :dirCid " +
            "WHERE id = :id AND (avatarPickCode IS NULL OR avatarPickCode = '')",
    )
    suspend fun setActorAvatarIfAbsent(id: Long, pickCode: String, dirCid: String?)

    @Transaction
    suspend fun linkTagByName(mediaKey: String, name: String) {
        val id = findTagId(name) ?: insertTag(TagEntity(name = name))
        linkTag(MovieTagEntity(mediaKey, id))
    }

    // ---- 查询：搜索 / 评分排序 / 按演员 / 按标签 ----
    // 下面这些都只出**顶层条目**（seriesKey IS NULL）：分集归到系列卡里选集，
    // 不该在海报墙或搜索结果里各出一次。

    /**
     * **全局搜索**：片名 / 拼音 / 首字母 / 演员 / 标签，一网打尽，**不按媒体库过滤**（跨所有库）。
     *
     * 形态：四路 UNION 各带一个 pri（番号形标题=0、普通标题/拼音=1、演员=2、标签=3），
     * 按 key 取 MIN(pri) 去重后 JOIN 回 movies —— **番号形命中整块排最前**，画质尾巴撞车的
     * 普通标题命中次之，演员再次，标签垫底（搜"123"时，普通标题/标签里撞车的沉底，
     * abc-123 这类真番号浮在第一屏；块内仍按 WorksSort 排）。
     *
     * `:isCode` 只在关键词是"番号形状"（归一化后含数字、无 GLOB 元字符）时为 1，
     * 此时段内再拆出**番号段命中**：关键词前面紧邻字母或连字符（`abc-123` / `abc123456`
     * / 拼音串 `abc123`）。区别于数字串里撞到 123（前面是数字）——
     * 那类命中落回普通标题档。GLOB 大小写敏感，`[a-zA-Z]` 两头都盖住。
     * 中文等普通词 isCode=0，整段短路，行为不变。
     * **不要改成逐行 EXISTS**：`COALESCE(x.seriesKey, x.mediaKey) = m.mediaKey` 里带表达式，
     * SQLite 用不上 seriesKey 索引，大库会退化成 O(n²)（平板上实测 2000+ 部时首次搜索要多等几秒）。
     * 现在的写法只对 movies 做一次标题/拼音扫描，演员与标签从各自的小表 join 过来，
     * UNION 的集合很小，外层走主键。
     *
     * 分集标题（含拼音）也通过 `COALESCE(seriesKey, mediaKey)` 归到系列卡 —— 与演员/标签同一口径。
     *
     * `:pinyin` 是调用方归一化后的拼音串（小写字母数字）；为空时跳过拼音条件，
     * 否则 `LIKE '%%'` 会把整库都匹配上。
     *
     * 分页：`LIMIT :limit OFFSET :offset`，界面按 60 条一页往下要，不再一次拉全库。
     */
    @Query(
        "SELECT m.mediaKey, m.title, m.year, m.rating, m.posterPickCode, m.fanartPickCode, " +
            "m.extraFanartPickCodes, m.isEpisodeLike, m.videoPickCode, m.genre, m.videoName " +
            "FROM movies m JOIN (" +
            // 四路命中共 key 去重，pri 取最小值（0=番号形标题 > 1=普通标题/拼音 > 2=演员 > 3=标签）；
            // 别名不能用 rank/key（都是 SQLite 关键字，Room 的解析器直接拒绝）
            "SELECT h.hitKey, MIN(h.pri) AS pri FROM (" +
            // 番号形命中（仅 :isCode=1 时启用）：关键词前面紧邻字母/连字符 = 番号段，
            // 画质尾巴（1080P 里 080 前是数字）不命中这段
            "SELECT COALESCE(x.seriesKey, x.mediaKey) AS hitKey, 0 AS pri FROM movies x " +
            "WHERE :isCode = 1 AND (" +
            "    x.title LIKE :keyword || '%' " +
            "    OR x.title GLOB ('*[a-zA-Z]-' || :keyword || '*') " +
            "    OR x.title GLOB ('*[a-zA-Z]' || :keyword || '*') " +
            "    OR (:pinyin <> '' AND x.titlePinyin GLOB ('*[a-zA-Z]' || :pinyin || '*'))" +
            ") " +
            "UNION ALL " +
            // 普通片名 / 拼音 / 首字母子串（分集命中归到系列）
            "SELECT COALESCE(x.seriesKey, x.mediaKey), 1 FROM movies x " +
            "WHERE x.title LIKE '%' || :keyword || '%' " +
            "   OR (:pinyin <> '' AND (x.titlePinyin LIKE '%' || :pinyin || '%' " +
            "       OR x.titleInitials LIKE '%' || :pinyin || '%')) " +
            "UNION ALL " +
            // 演员（挂在分集行上，归到系列）
            "SELECT COALESCE(x.seriesKey, x.mediaKey), 2 FROM movies x " +
            "JOIN movie_actors ma ON x.mediaKey = ma.mediaKey " +
            "JOIN actors a ON ma.actorId = a.id " +
            "WHERE a.name LIKE '%' || :keyword || '%' " +
            "UNION ALL " +
            // 标签
            "SELECT COALESCE(x.seriesKey, x.mediaKey), 3 FROM movies x " +
            "JOIN movie_tags mt ON x.mediaKey = mt.mediaKey " +
            "JOIN tags t ON mt.tagId = t.id " +
            "WHERE t.name LIKE '%' || :keyword || '%'" +
            ") h GROUP BY h.hitKey" +
            ") hit ON hit.hitKey = m.mediaKey " +
            "WHERE m.seriesKey IS NULL " +
            "ORDER BY hit.pri, " +
                // 排序按序号分派（见 WorksSort）：一条查询管全部，不写六条几乎一样的 SQL。
                // DESC 的分支里 NULL 在 SQLite 自然沉底；ASC 的分支里 NULL 会顶到最前，
                // 所以每个 ASC 都配一个 `(x IS NULL)` 前置项（0/1）把没值的行压到最后 ——
                // 不用 NULLS LAST：老设备自带的 SQLite（3.30 之前）没有这个语法。
                "CASE WHEN :sort = 0 THEN m.rating END DESC, " +
                "CASE WHEN :sort = 5 THEN (m.rating IS NULL) END ASC, " +
                "CASE WHEN :sort = 5 THEN m.rating END ASC, " +
                "CASE WHEN :sort = 1 THEN m.premiered END DESC, " +
                "CASE WHEN :sort = 6 THEN (m.premiered IS NULL) END ASC, " +
                "CASE WHEN :sort = 6 THEN m.premiered END ASC, " +
                "CASE WHEN :sort = 2 THEN COALESCE(m.dateAdded, m.scannedAt) END DESC, " +
                "CASE WHEN :sort = 7 THEN (COALESCE(m.dateAdded, m.scannedAt) IS NULL) END ASC, " +
                "CASE WHEN :sort = 7 THEN COALESCE(m.dateAdded, m.scannedAt) END ASC, " +
                "CASE WHEN :sort = 3 THEN m.title END ASC, " +
                "CASE WHEN :sort = 8 THEN m.title END DESC, " +
                "CASE WHEN :sort = 4 THEN RANDOM() END, " +
                "m.title ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun searchAll(
        keyword: String,
        pinyin: String = "",
        isCode: Boolean = false,
        limit: Int = 200,
        offset: Int = 0,
        sort: Int = 0,
    ): List<MovieCard>

    // ---- 拼音回填：老库升级到 v21 时列是空的，启动后分批补齐 ----

    data class PinyinRow(val mediaKey: String, val title: String)

    /** 回填行：算好的拼音与首字母 */
    data class PinyinUpdate(val key: String, val pinyin: String, val initials: String)

    @Query("SELECT mediaKey, title FROM movies WHERE titlePinyin = '' AND title <> '' LIMIT :limit")
    suspend fun moviesWithoutPinyin(limit: Int = 500): List<PinyinRow>

    @Query("UPDATE movies SET titlePinyin = :pinyin, titleInitials = :initials WHERE mediaKey = :key")
    suspend fun setMoviePinyin(key: String, pinyin: String, initials: String)

    /**
     * 一批回填放在**同一个事务**里：逐条 update 各开一次事务时，2000 部片会在 WAL 上
     * 排 2000 次提交，升级后的第一次搜索能被它拖到好几秒；合批后只剩每 500 行一次。
     */
    @Transaction
    suspend fun setMoviePinyinBatch(updates: List<PinyinUpdate>) {
        updates.forEach { setMoviePinyin(it.key, it.pinyin, it.initials) }
    }

    /** 全库按评分排（当前无调用方，留着当通用入口）。同样只出顶层条目 */
    @Query(
        "SELECT mediaKey, title, year, rating, posterPickCode, fanartPickCode, extraFanartPickCodes, isEpisodeLike, videoPickCode, genre, videoName FROM movies " +
            "WHERE seriesKey IS NULL " +
            "ORDER BY rating IS NULL, rating DESC LIMIT :limit",
    )
    fun byRating(limit: Int = MEDIA_NO_LIMIT): Flow<List<MovieCard>>

    /**
     * **全部媒体库**的顶层条目：媒体库首页筛选的数据源（范围固定是"全部"，不按库收窄）。
     *
     * 口径与 [searchAll] / [byLibraryPaths] 一致：`seriesKey IS NULL`（分集归到系列卡），
     * 排序也走同一套 [WorksSort] 序号分派 —— 首页筛选结果与海报墙看到的顺序才对得上。
     * 不加 LIMIT：筛选选项（年份/演员/类型·标签）必须来自全量，漏掉后面的片子
     * 会出现"勾了却没结果 / 有结果却没这个选项"。
     */
    @Query(
        "SELECT mediaKey, title, year, rating, posterPickCode, fanartPickCode, extraFanartPickCodes, isEpisodeLike, videoPickCode, genre, videoName FROM movies " +
            "WHERE seriesKey IS NULL " +
            "ORDER BY " +
                "CASE WHEN :sort = 0 THEN rating END DESC, " +
                "CASE WHEN :sort = 5 THEN (rating IS NULL) END ASC, " +
                "CASE WHEN :sort = 5 THEN rating END ASC, " +
                "CASE WHEN :sort = 1 THEN premiered END DESC, " +
                "CASE WHEN :sort = 6 THEN (premiered IS NULL) END ASC, " +
                "CASE WHEN :sort = 6 THEN premiered END ASC, " +
                "CASE WHEN :sort = 2 THEN COALESCE(dateAdded, scannedAt) END DESC, " +
                "CASE WHEN :sort = 7 THEN (COALESCE(dateAdded, scannedAt) IS NULL) END ASC, " +
                "CASE WHEN :sort = 7 THEN COALESCE(dateAdded, scannedAt) END ASC, " +
                "CASE WHEN :sort = 3 THEN title END ASC, " +
                "CASE WHEN :sort = 8 THEN title END DESC, " +
                "CASE WHEN :sort = 4 THEN RANDOM() END, " +
                "title ASC",
    )
    suspend fun allCards(sort: Int = 0): List<MovieCard>

    @Query(
        "SELECT mediaKey, title, year, rating, posterPickCode, fanartPickCode, extraFanartPickCodes, isEpisodeLike, videoPickCode, genre, videoName FROM movies " +
            // 精确等于（影片直接在库根目录）或以 库路径/ 开头：别用 LIKE 'x%'，
            // 否则库 "test" 会把库 "test001" 的影片也收进来。
            // seriesKey IS NULL：海报墙只出顶层条目（影片 / 系列本身），分集归到系列卡里选集
            "WHERE (dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))) AND seriesKey IS NULL " +
            "ORDER BY " +
                // 排序按序号分派（见 WorksSort）：一条查询管全部，不写六条几乎一样的 SQL。
                // DESC 的分支里 NULL 在 SQLite 自然沉底；ASC 的分支里 NULL 会顶到最前，
                // 所以每个 ASC 都配一个 `(x IS NULL)` 前置项（0/1）把没值的行压到最后 ——
                // 不用 NULLS LAST：老设备自带的 SQLite（3.30 之前）没有这个语法。
                "CASE WHEN :sort = 0 THEN rating END DESC, " +
                "CASE WHEN :sort = 5 THEN (rating IS NULL) END ASC, " +
                "CASE WHEN :sort = 5 THEN rating END ASC, " +
                "CASE WHEN :sort = 1 THEN premiered END DESC, " +
                "CASE WHEN :sort = 6 THEN (premiered IS NULL) END ASC, " +
                "CASE WHEN :sort = 6 THEN premiered END ASC, " +
                "CASE WHEN :sort = 2 THEN COALESCE(dateAdded, scannedAt) END DESC, " +
                "CASE WHEN :sort = 7 THEN (COALESCE(dateAdded, scannedAt) IS NULL) END ASC, " +
                "CASE WHEN :sort = 7 THEN COALESCE(dateAdded, scannedAt) END ASC, " +
                "CASE WHEN :sort = 3 THEN title END ASC, " +
                "CASE WHEN :sort = 8 THEN title END DESC, " +
                "CASE WHEN :sort = 4 THEN RANDOM() END, " +
                "title ASC LIMIT :limit",
    )
    fun byLibraryPath(prefix: String, limit: Int = MEDIA_NO_LIMIT, sort: Int = 0): Flow<List<MovieCard>>

    /**
     * 多根媒体库：任一路径匹配（精确等于或以其为前缀）即纳入。
     *
     * ☠ 每个参数都要先判 `<> ''`：库里不足 5 根时调用方会把空位补成空串，
     *   而空前缀的范围条件会从 `'/'` 开始 —— **匹配所有以 `/` 开头的路径**，
     *   也就是别的库整片漏进来。
     *   实测：根为 `/示例目录`（选目录器在根层给的就是带前导斜杠的形态）的库，
     *   会把它的条目漏进根为 `test/刮削测试` 的库，18 部 = 7 + 11。
     */
    @Query(
        "SELECT mediaKey, title, year, rating, posterPickCode, fanartPickCode, extraFanartPickCodes, isEpisodeLike, videoPickCode, genre, videoName FROM movies " +
            "WHERE seriesKey IS NULL AND (" +
            "(:p0 <> '' AND (dirPath = :p0 OR (dirPath >= (:p0 || '/') AND dirPath < (:p0 || '0')))) " +
            "OR (:p1 <> '' AND (dirPath = :p1 OR (dirPath >= (:p1 || '/') AND dirPath < (:p1 || '0')))) " +
            "OR (:p2 <> '' AND (dirPath = :p2 OR (dirPath >= (:p2 || '/') AND dirPath < (:p2 || '0')))) " +
            "OR (:p3 <> '' AND (dirPath = :p3 OR (dirPath >= (:p3 || '/') AND dirPath < (:p3 || '0')))) " +
            "OR (:p4 <> '' AND (dirPath = :p4 OR (dirPath >= (:p4 || '/') AND dirPath < (:p4 || '0'))))) " +
            "ORDER BY " +
                // 排序按序号分派（见 WorksSort）：一条查询管全部，不写六条几乎一样的 SQL。
                // DESC 的分支里 NULL 在 SQLite 自然沉底；ASC 的分支里 NULL 会顶到最前，
                // 所以每个 ASC 都配一个 `(x IS NULL)` 前置项（0/1）把没值的行压到最后 ——
                // 不用 NULLS LAST：老设备自带的 SQLite（3.30 之前）没有这个语法。
                "CASE WHEN :sort = 0 THEN rating END DESC, " +
                "CASE WHEN :sort = 5 THEN (rating IS NULL) END ASC, " +
                "CASE WHEN :sort = 5 THEN rating END ASC, " +
                "CASE WHEN :sort = 1 THEN premiered END DESC, " +
                "CASE WHEN :sort = 6 THEN (premiered IS NULL) END ASC, " +
                "CASE WHEN :sort = 6 THEN premiered END ASC, " +
                "CASE WHEN :sort = 2 THEN COALESCE(dateAdded, scannedAt) END DESC, " +
                "CASE WHEN :sort = 7 THEN (COALESCE(dateAdded, scannedAt) IS NULL) END ASC, " +
                "CASE WHEN :sort = 7 THEN COALESCE(dateAdded, scannedAt) END ASC, " +
                "CASE WHEN :sort = 3 THEN title END ASC, " +
                "CASE WHEN :sort = 8 THEN title END DESC, " +
                "CASE WHEN :sort = 4 THEN RANDOM() END, " +
                "title ASC LIMIT :limit",
    )
    fun byLibraryPaths(
        p0: String, p1: String, p2: String, p3: String, p4: String,
        limit: Int = MEDIA_NO_LIMIT,
        sort: Int = 0,
    ): Flow<List<MovieCard>>

    /**
     * 本库可以拿来当**海报墙背景**的图：顶层条目的 fanart（= 详情页那张背景图）。
     *
     * 单独一条查询、只取一列，而不是往 [MovieCard] 上加字段 —— 那个投影有七八个查询在用，
     * 加一列要同时改一圈，而这一个用途只需要 pick_code 本身。
     *
     * 只取 `seriesKey IS NULL`：分集的图是从系列继承来的，同一张会重复出现几十次，
     * 轮播时看着就是"卡住不动"。
     *
     * ☠ 空串判断同上（见 [byLibraryPaths]）：漏了它，背景轮播会把别的库的 fanart 也轮进来。
     */
    @Query(
        "SELECT fanartPickCode FROM movies " +
            "WHERE seriesKey IS NULL AND fanartPickCode IS NOT NULL AND fanartPickCode != '' AND (" +
            "(:p0 <> '' AND (dirPath = :p0 OR (dirPath >= (:p0 || '/') AND dirPath < (:p0 || '0')))) " +
            "OR (:p1 <> '' AND (dirPath = :p1 OR (dirPath >= (:p1 || '/') AND dirPath < (:p1 || '0')))) " +
            "OR (:p2 <> '' AND (dirPath = :p2 OR (dirPath >= (:p2 || '/') AND dirPath < (:p2 || '0')))) " +
            "OR (:p3 <> '' AND (dirPath = :p3 OR (dirPath >= (:p3 || '/') AND dirPath < (:p3 || '0')))) " +
            "OR (:p4 <> '' AND (dirPath = :p4 OR (dirPath >= (:p4 || '/') AND dirPath < (:p4 || '0')))))",
    )
    suspend fun backdropsInPaths(p0: String, p1: String, p2: String, p3: String, p4: String): List<String>

    /** 单根版：多根库超过 5 根时逐根补（与 byLibraryPath 的分工一致） */
    @Query(
        "SELECT fanartPickCode FROM movies " +
            "WHERE seriesKey IS NULL AND fanartPickCode IS NOT NULL AND fanartPickCode != '' " +
            "AND (dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0')))",
    )
    suspend fun backdropsInPath(prefix: String): List<String>

    /**
     * 这个库（按路径前缀）里可以用作**拼贴卡**的海报 pick_code，取最近入库的若干条。
     *
     * 为什么是"最近入库"而不是随机：库卡片上的海报条相当于这个库的"封面"，
     * 实测随机排（ORDER BY RANDOM()）会让它**每次重进页面都换一批**，看着像在闪；
     * 按入库时间倒序则稳定，而且新条目大概率刚被扫描预取过海报（命中本地缓存的比例最高）。
     *
     * 只挑候选、不管在不在本地缓存 —— 在不在由调用方逐个查文件（见
     * ImageUrlResolver.cachedPosterIfPresent），所以这里给大一点 limit（比如 24 张），
     * 调用方滤出真的在本地的前几张。库列表页必须零请求，宁缺毋滥。
     */
    @Query(
        "SELECT DISTINCT posterPickCode FROM movies " +
            "WHERE seriesKey IS NULL AND posterPickCode IS NOT NULL AND posterPickCode != '' " +
            "AND (dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))) " +
            "ORDER BY COALESCE(dateAdded, scannedAt) DESC, mediaKey LIMIT :limit",
    )
    suspend fun posterSamplesInPath(prefix: String, limit: Int = 24): List<String>

    /**
     * 这个目录里各条目用到的海报 pick_code（去重）。
     *
     * 增量扫描**跳过**的目录靠它补海报：跳过 = 不重新索引，也就没有"顺手预取"那一步，
     * 于是清过缓存 / 新装机的机器跑增量扫描时，海报墙还得一张张现下。
     * 命中的不会产生请求（见 MediaScanner.prefetchPoster），所以代价只跟缺多少张成正比。
     */
    @Query(
        "SELECT DISTINCT posterPickCode FROM movies " +
            "WHERE sourceDirKey = :dirKey AND posterPickCode IS NOT NULL AND posterPickCode != ''",
    )
    suspend fun posterPickCodesInDir(dirKey: String): List<String>

    /** 多根媒体库的影片数（超过 5 根时前 5 根之外的用 byLibraryPath 逐个补）。同样只数顶层条目，和墙上看到的张数一致 */
    @Query(
        "SELECT COUNT(*) FROM movies " +
            "WHERE seriesKey IS NULL AND (" +
            "(:p0 <> '' AND (dirPath = :p0 OR (dirPath >= (:p0 || '/') AND dirPath < (:p0 || '0')))) " +
            "OR (:p1 <> '' AND (dirPath = :p1 OR (dirPath >= (:p1 || '/') AND dirPath < (:p1 || '0')))) " +
            "OR (:p2 <> '' AND (dirPath = :p2 OR (dirPath >= (:p2 || '/') AND dirPath < (:p2 || '0')))) " +
            "OR (:p3 <> '' AND (dirPath = :p3 OR (dirPath >= (:p3 || '/') AND dirPath < (:p3 || '0')))) " +
            "OR (:p4 <> '' AND (dirPath = :p4 OR (dirPath >= (:p4 || '/') AND dirPath < (:p4 || '0')))))",
    )
    suspend fun movieCountInPaths(p0: String, p1: String, p2: String, p3: String, p4: String): Int

    /**
     * 某个演员的全部作品。
     *
     * ★ **不按媒体库过滤**：演员不属于某一个库，A 库和 B 库里同一个演员的作品要一起列出来
     *   （需求原话："生效范围包括所有媒体库"）。
     *
     * ★ 剧集包要绕一道：演员挂在**分集**行上（整季 nfo 在系列根，演员在每一集的 nfo 里），
     *   而这里只出顶层条目（海报墙的口径）—— 所以除了直接命中的顶层条目，还要把
     *   "命中的分集所属的系列"一起列出来，否则点一部剧里的演员会得到 0 结果。
     */
    @Query(
        "SELECT m.mediaKey, m.title, m.year, m.rating, m.posterPickCode, m.fanartPickCode, " +
            "m.extraFanartPickCodes, m.isEpisodeLike, m.videoPickCode, m.genre, m.videoName FROM movies m " +
            "WHERE m.seriesKey IS NULL AND (" +
            "m.mediaKey IN (SELECT ma.mediaKey FROM movie_actors ma JOIN actors a ON ma.actorId = a.id WHERE a.name = :name) " +
            "OR m.mediaKey IN (SELECT s.seriesKey FROM movies s JOIN movie_actors ma2 ON s.mediaKey = ma2.mediaKey " +
            "JOIN actors a2 ON ma2.actorId = a2.id WHERE a2.name = :name AND s.seriesKey IS NOT NULL)) " +
            "ORDER BY " +
                // 排序按序号分派（见 WorksSort）：一条查询管全部，不写六条几乎一样的 SQL。
                // DESC 的分支里 NULL 在 SQLite 自然沉底；ASC 的分支里 NULL 会顶到最前，
                // 所以每个 ASC 都配一个 `(x IS NULL)` 前置项（0/1）把没值的行压到最后 ——
                // 不用 NULLS LAST：老设备自带的 SQLite（3.30 之前）没有这个语法。
                "CASE WHEN :sort = 0 THEN rating END DESC, " +
                "CASE WHEN :sort = 5 THEN (rating IS NULL) END ASC, " +
                "CASE WHEN :sort = 5 THEN rating END ASC, " +
                "CASE WHEN :sort = 1 THEN premiered END DESC, " +
                "CASE WHEN :sort = 6 THEN (premiered IS NULL) END ASC, " +
                "CASE WHEN :sort = 6 THEN premiered END ASC, " +
                "CASE WHEN :sort = 2 THEN COALESCE(dateAdded, scannedAt) END DESC, " +
                "CASE WHEN :sort = 7 THEN (COALESCE(dateAdded, scannedAt) IS NULL) END ASC, " +
                "CASE WHEN :sort = 7 THEN COALESCE(dateAdded, scannedAt) END ASC, " +
                "CASE WHEN :sort = 3 THEN title END ASC, " +
                "CASE WHEN :sort = 8 THEN title END DESC, " +
                "CASE WHEN :sort = 4 THEN RANDOM() END, " +
                "title ASC LIMIT 1000",
    )
    suspend fun byActor(name: String, sort: Int = 0): List<MovieCard>

    /** 某个标签的全部作品。口径与 [byActor] 一致：跨库、只出顶层条目、剧集归到系列卡 */
    @Query(
        "SELECT m.mediaKey, m.title, m.year, m.rating, m.posterPickCode, m.fanartPickCode, " +
            "m.extraFanartPickCodes, m.isEpisodeLike, m.videoPickCode, m.genre, m.videoName FROM movies m " +
            "WHERE m.seriesKey IS NULL AND (" +
            "m.mediaKey IN (SELECT mt.mediaKey FROM movie_tags mt JOIN tags t ON mt.tagId = t.id WHERE t.name = :name) " +
            "OR m.mediaKey IN (SELECT s.seriesKey FROM movies s JOIN movie_tags mt2 ON s.mediaKey = mt2.mediaKey " +
            "JOIN tags t2 ON mt2.tagId = t2.id WHERE t2.name = :name AND s.seriesKey IS NOT NULL)) " +
            "ORDER BY " +
                // 排序按序号分派（见 WorksSort）：一条查询管全部，不写六条几乎一样的 SQL。
                // DESC 的分支里 NULL 在 SQLite 自然沉底；ASC 的分支里 NULL 会顶到最前，
                // 所以每个 ASC 都配一个 `(x IS NULL)` 前置项（0/1）把没值的行压到最后 ——
                // 不用 NULLS LAST：老设备自带的 SQLite（3.30 之前）没有这个语法。
                "CASE WHEN :sort = 0 THEN rating END DESC, " +
                "CASE WHEN :sort = 5 THEN (rating IS NULL) END ASC, " +
                "CASE WHEN :sort = 5 THEN rating END ASC, " +
                "CASE WHEN :sort = 1 THEN premiered END DESC, " +
                "CASE WHEN :sort = 6 THEN (premiered IS NULL) END ASC, " +
                "CASE WHEN :sort = 6 THEN premiered END ASC, " +
                "CASE WHEN :sort = 2 THEN COALESCE(dateAdded, scannedAt) END DESC, " +
                "CASE WHEN :sort = 7 THEN (COALESCE(dateAdded, scannedAt) IS NULL) END ASC, " +
                "CASE WHEN :sort = 7 THEN COALESCE(dateAdded, scannedAt) END ASC, " +
                "CASE WHEN :sort = 3 THEN title END ASC, " +
                "CASE WHEN :sort = 8 THEN title END DESC, " +
                "CASE WHEN :sort = 4 THEN RANDOM() END, " +
                "title ASC LIMIT 1000",
    )
    suspend fun byTag(name: String, sort: Int = 0): List<MovieCard>

    /**
     * 推荐候选：与这部片（或近期的观影口味）**有共同演员/标签**的作品，带演员命中数（标签命中只用于粗排）。
     *
     * 几个刻意的口径，改动前先看这里：
     *
     * ① **按 `COALESCE(seriesKey, mediaKey)` 归并**，和 [byTag] / [byActor] 完全一致。
     *    剧集的演员、标签挂在**分集行**上，系列卡自己往往是空的 —— 只读系列卡会得到
     *    空画像，推荐直接瘫痪。所以分集也参与命中计算，最后归到系列卡那一组。
     * ② **五个 `IN (:…Names)` 的列表都不许为空**：Room 会把空集合拼成 `IN ()`，
     *    调用方必须用哨兵（见 [MovieRecommender]）。同理 `:selfActors` 与 `:tasteActors`
     *    要分别传，别合并 —— 两者权重不同（3.0 vs 1.5）。
     * ③ 标签名要**先滤掉两类**再传进来：画质/编码（[TagSignals.isNoise]，`1080P` 一进来大半个库都"命中"）
     *    和**覆盖率归零的宽标签**（[MovieRecommender.tagFactor]，盖住九成片的那类也是同理）。这里只按名字匹配，
     *    自己判不了这两种。`:seriesLike` 传 [TagSignals.SERIES_LIKE]，系列命中在粗排里单独吃更高权重。
     * ④ 匹配走**名字**而不是 id：`actors.name` / `tags.name` 都是 unique 索引，
     *    省掉"把名字换成 id"那一圈查询；而 `movie_actors(actorId)` / `movie_tags(tagId)`
     *    也有索引，所以整条是索引扫描，不是全表对全表。
     * ⑤ 只出**顶层条目**（`seriesKey IS NULL`）—— 候选天然排掉了"同一部剧的其它集"。
     * ⑥ 排序只做到"粗排"就截断（LIMIT）：**按命中个数**（不按覆盖率加权）先挑出前 120 名，
     *    再在 Kotlin 里精确打分与加权抽样。所以这里的权重只是那边常量的副本、且**刻意只做到近似**。
     */
    @Query(
        "WITH scored AS (" +
            "  SELECT COALESCE(m.seriesKey, m.mediaKey) AS cardKey, " +
            "    (SELECT COUNT(*) FROM movie_actors ma JOIN actors a ON a.id = ma.actorId " +
            "      WHERE ma.mediaKey = m.mediaKey AND a.name IN (:selfActors)) AS selfActor, " +
            "    (SELECT COUNT(*) FROM movie_tags mt JOIN tags t ON t.id = mt.tagId " +
            "      WHERE mt.mediaKey = m.mediaKey AND t.name IN (:selfTags)) AS selfTag, " +
            "    (SELECT COUNT(*) FROM movie_tags mt JOIN tags t ON t.id = mt.tagId " +
            "      WHERE mt.mediaKey = m.mediaKey AND t.name IN (:selfTags) AND t.name LIKE :seriesLike) AS selfSeriesTag, " +
            "    (SELECT COUNT(*) FROM movie_actors ma JOIN actors a ON a.id = ma.actorId " +
            "      WHERE ma.mediaKey = m.mediaKey AND a.name IN (:tasteActors)) AS tasteActor, " +
            "    (SELECT COUNT(*) FROM movie_tags mt JOIN tags t ON t.id = mt.tagId " +
            "      WHERE mt.mediaKey = m.mediaKey AND t.name IN (:tasteTags)) AS tasteTag, " +
            "    (SELECT COUNT(*) FROM movie_tags mt JOIN tags t ON t.id = mt.tagId " +
            "      WHERE mt.mediaKey = m.mediaKey AND t.name IN (:tasteTags) AND t.name LIKE :seriesLike) AS tasteSeriesTag " +
            "  FROM movies m " +
            "  WHERE EXISTS (SELECT 1 FROM movie_actors ma JOIN actors a ON a.id = ma.actorId " +
            "      WHERE ma.mediaKey = m.mediaKey AND (a.name IN (:selfActors) OR a.name IN (:tasteActors))) " +
            "    OR EXISTS (SELECT 1 FROM movie_tags mt JOIN tags t ON t.id = mt.tagId " +
            "      WHERE mt.mediaKey = m.mediaKey AND (t.name IN (:selfTags) OR t.name IN (:tasteTags)))" +
            ") " +
            "SELECT c.mediaKey, c.title, c.year, c.rating, c.posterPickCode, c.fanartPickCode, " +
            "  c.extraFanartPickCodes, c.isEpisodeLike, c.videoPickCode, c.genre, c.videoName, " +
            "  c.dirPath, COALESCE(c.dateAdded, c.scannedAt) AS addedAt, " +
            "  SUM(s.selfActor) AS selfActorHits, SUM(s.tasteActor) AS tasteActorHits " +
            "FROM scored s JOIN movies c ON c.mediaKey = s.cardKey " +
            "WHERE c.seriesKey IS NULL AND s.cardKey <> :self " +
            "GROUP BY s.cardKey " +
            "ORDER BY (SUM(s.selfActor) * 3.0 + " +
            "          (SUM(s.selfTag) - SUM(s.selfSeriesTag)) + SUM(s.selfSeriesTag) * 2.5 + " +
            "          SUM(s.tasteActor) * 1.5 + " +
            "          (SUM(s.tasteTag) - SUM(s.tasteSeriesTag)) * 0.4 + SUM(s.tasteSeriesTag) * 1.2) DESC, " +
            "  c.rating IS NULL, c.rating DESC " +
            "LIMIT :limit",
    )
    suspend fun recommendCandidates(
        self: String,
        selfActors: List<String>,
        selfTags: List<String>,
        tasteActors: List<String>,
        tasteTags: List<String>,
        seriesLike: String,
        limit: Int = 120,
    ): List<MovieRecommendation>

    /**
     * 近期看过的**作品卡**（分集归到系列）+ 进度：观影口味画像的原料。
     *
     * 历史里记的是分集的 pick_code，所以按 `movies.videoPickCode` 反查 —— 查不到的行
     * （库外文件、本机文件）被 JOIN 自然丢掉，参与画像的只有媒体库里的片。
     */
    @Query(
        "SELECT COALESCE(m.seriesKey, m.mediaKey) AS cardKey, " +
            "  h.positionMs AS positionMs, h.durationMs AS durationMs " +
            "FROM watch_history h JOIN movies m ON m.videoPickCode = h.itemKey " +
            "ORDER BY h.updatedAt DESC LIMIT :limit",
    )
    suspend fun recentWatchedCards(limit: Int = 30): List<WatchedCardRow>

    /**
     * 这几张卡（**含它们名下的分集**）用到的演员名，按 `COALESCE(seriesKey, mediaKey)` 归组。
     *
     * 返回的 `mediaKey` 其实是**卡键**（不是演员挂在哪一行上），因为推荐要的就是"这张卡有哪些演员"。
     * 必须带分集一起查：剧集的演员挂在分集行上，系列卡自己往往是空的。
     *
     * 给推荐的两处用：① 当前这部片自己的画像；② 近期看过的片的画像（口味）。
     * 与 [actorNamesOf] 的分工：那个按 key 原样查（筛选用，键就是卡键），这个会把分集卷上来。
     */
    @Query(
        "SELECT DISTINCT COALESCE(m.seriesKey, m.mediaKey) AS mediaKey, a.name AS name " +
            "FROM movies m JOIN movie_actors ma ON ma.mediaKey = m.mediaKey " +
            "JOIN actors a ON a.id = ma.actorId " +
            "WHERE m.mediaKey IN (:keys) OR m.seriesKey IN (:keys)",
    )
    suspend fun actorNamesForCards(keys: List<String>): List<MovieNameRow>

    /** 标签版 [actorNamesForCards]（含分集归并），口径完全一致 */
    @Query(
        "SELECT DISTINCT COALESCE(m.seriesKey, m.mediaKey) AS mediaKey, t.name AS name " +
            "FROM movies m JOIN movie_tags mt ON mt.mediaKey = m.mediaKey " +
            "JOIN tags t ON t.id = mt.tagId " +
            "WHERE m.mediaKey IN (:keys) OR m.seriesKey IN (:keys)",
    )
    suspend fun tagNamesForCards(keys: List<String>): List<MovieNameRow>

    /**
     * 全库**顶层卡片数**：覆盖率的分母（海报墙上有多少张卡，就是多少）。
     *
     * 和候选查询同一个宇宙 —— 分集不算独立卡片（只有 `seriesKey IS NULL` 才是卡片）。
     */
    @Query("SELECT COUNT(*) FROM movies WHERE seriesKey IS NULL")
    suspend fun topLevelCardCount(): Int

    /**
     * 这几条标签**各盖住多少张卡片**（覆盖率的分子）。
     *
     * 分集折进它所属的系列卡，与 [recommendCandidates] 同口径 —— 不然"标签挂在分集行上"的剧集
     * 会被严重低估。查不到的标签不会出现在结果里（调用方按 0 张处理）。
     */
    @Query(
        "SELECT t.name AS name, COUNT(DISTINCT COALESCE(m.seriesKey, m.mediaKey)) AS tagCount " +
            "FROM tags t JOIN movie_tags mt ON mt.tagId = t.id JOIN movies m ON m.mediaKey = mt.mediaKey " +
            "WHERE t.name IN (:names) GROUP BY t.name",
    )
    suspend fun tagCardCounts(names: List<String>): List<NameCountRow>

    /**
     * 全库标签各盖住多少张卡片（**按大小排序，不按名字过滤**）：标签球的原料。
     *
     * 与 [tagCardCounts] 同口径（分集折进系列卡、`COUNT(DISTINCT 卡键)`），两处差别：
     * ① 不给名字清单 —— 球要的是"整个库里最大的是哪些"，清单反过来由它算出来；
     * ② `HAVING >= 2` 滤掉只在一部片里出现过的 —— 那种标签动辄上万条，塞进球里只会糊成一片。
     *
     * **画质/编码的剔除故意不在这里做**：判据在 [TagSignals.isNoise]（Kotlin 正则），
     * SQL 里复刻一份迟早走岔（见 TagSignals 的头注释）。所以这里全量返回、调用方现滤。
     * 一个两千部的库也就两千多行，一次查询几毫秒。
     */
    @Query(
        "SELECT t.name AS name, COUNT(DISTINCT COALESCE(m.seriesKey, m.mediaKey)) AS tagCount " +
            "FROM tags t JOIN movie_tags mt ON mt.tagId = t.id JOIN movies m ON m.mediaKey = mt.mediaKey " +
            "GROUP BY t.name HAVING COUNT(DISTINCT COALESCE(m.seriesKey, m.mediaKey)) >= 2 " +
            "ORDER BY tagCount DESC",
    )
    suspend fun tagCloudCounts(): List<NameCountRow>

    /** 演员版 [tagCloudCounts]：口径完全一致（同一个演员的剧集也只算一张系列卡） */
    @Query(
        "SELECT a.name AS name, COUNT(DISTINCT COALESCE(m.seriesKey, m.mediaKey)) AS tagCount " +
            "FROM actors a JOIN movie_actors ma ON ma.actorId = a.id JOIN movies m ON m.mediaKey = ma.mediaKey " +
            "GROUP BY a.name HAVING COUNT(DISTINCT COALESCE(m.seriesKey, m.mediaKey)) >= 2 " +
            "ORDER BY tagCount DESC",
    )
    suspend fun actorCloudCounts(): List<NameCountRow>

    /**
     * 这批卡片（含各自的分集）命中了 [names] 里的**哪几条**标签 —— 推荐打分与理由都要"命中的是谁"。
     *
     * 只回关心的那几条：候选上百张、每张自己就带十几条标签，全取回来大半是白取。
     */
    @Query(
        "SELECT DISTINCT COALESCE(m.seriesKey, m.mediaKey) AS mediaKey, t.name AS name " +
            "FROM movies m JOIN movie_tags mt ON mt.mediaKey = m.mediaKey JOIN tags t ON t.id = mt.tagId " +
            "WHERE (m.mediaKey IN (:keys) OR m.seriesKey IN (:keys)) AND t.name IN (:names)",
    )
    suspend fun matchedTagsForCards(keys: List<String>, names: List<String>): List<MovieNameRow>

    /** 系列下的分集（海报墙上点进系列卡后用）。排序交给调用方按集号排（见 episodeSortKey） */
    @Query(
        "SELECT mediaKey, title, year, rating, posterPickCode, fanartPickCode, extraFanartPickCodes, isEpisodeLike, videoPickCode, genre, videoName FROM movies " +
            "WHERE seriesKey = :seriesKey",
    )
    suspend fun episodesOfSeries(seriesKey: String): List<MovieCard>

    // ---- 视频替换（实验室开关，见 VideoReplaceDialog）----

    /**
     * 「视频替换」的粗筛：按关键词（文件名清洗出的检索词或用户手输）在**所有库**里找顶层影片。
     *
     * title 或目录路径 LIKE 命中即算候选 —— 只负责捞出来，相似度打分与挑选交给对话框做
     *（LIKE 只能查子串，"最后的生还者"查不到"最后生还者"，相似层在 UI 侧补，见
     * VideoReplaceDialog.matchMoviesForReplace）。分集行（seriesKey 非空）不进候选：
     * 它们跟着系列/多文件条目走，替换时按"选原片"处理。
     */
    @Query(
        "SELECT m.mediaKey AS mediaKey, m.title AS title, m.year AS year, m.rating AS rating, " +
            "m.posterPickCode AS posterPickCode, m.fanartPickCode AS fanartPickCode, " +
            "m.isEpisodeLike AS isEpisodeLike, m.videoPickCode AS videoPickCode, m.videoName AS videoName, " +
            "m.dirPath AS dirPath " +
            "FROM movies m WHERE m.seriesKey IS NULL AND (" +
            "m.title LIKE '%' || :kw || '%' OR m.dirPath LIKE '%' || :kw || '%') " +
            "ORDER BY m.title ASC LIMIT :limit",
    )
    suspend fun matchMoviesForReplace(kw: String, limit: Int = 30): List<ReplaceMatchCard>

    /**
     * 系列 / 分 CD 条目的**有视频的分片行**：顶层行没有 videoFid 时，替换的"原片"从这里挑
     *（一部剧挑一集、分 CD 挑一张盘）。媒体行自己的 videoFid/videoName 已经把信息带齐了。
     */
    @Query(
        "SELECT mediaKey AS mediaKey, title AS title, videoName AS videoName, videoFid AS videoFid, " +
            "videoPickCode AS videoPickCode, dirCid AS dirCid, dirPath AS dirPath " +
            "FROM movies WHERE seriesKey = :seriesKey AND videoFid IS NOT NULL",
    )
    suspend fun replaceCandParts(seriesKey: String): List<ReplaceCandPart>

    /** 系列下分集的**富信息**（详情页选集用）：带每集简介/首播 + join episodes 拿季/集号 */
    @Query(
        "SELECT m.mediaKey AS mediaKey, m.title AS title, m.plot AS plot, m.premiered AS premiered, " +
            "e.season AS season, e.episode AS episode, m.videoPickCode AS videoPickCode, m.videoName AS videoName " +
            "FROM movies m LEFT JOIN episodes e ON e.mediaKey = m.mediaKey WHERE m.seriesKey = :seriesKey",
    )
    suspend fun episodeDetailsOfSeries(seriesKey: String): List<EpisodeRow>

    /**
     * 这条**以及它名下的分集**的文件信息（删单个条目用）。
     *
     * 一条查询同时服务两件事：那几个 `*Fid` 给云端删除，几个 pickCode 给本地缓存清理，
     * `sourceDirKey` 给扫描状态作废。
     * 系列卡会把整季的分集一起带出来 —— 删系列就该连分集一起删，否则留下的是没有系列的孤儿分集。
     */
    @Query(
        "SELECT mediaKey, videoFid, nfoFid, posterFid, fanartFid, thumbFid, " +
            "videoPickCode, nfoPickCode, posterPickCode, fanartPickCode, thumbPickCode, sourceDirKey, " +
            "extraFanartPickCodes, extraFanartDirCid, actorsDirCid " +
            "FROM movies WHERE mediaKey = :key OR seriesKey = :key",
    )
    suspend fun filesOf(key: String): List<MovieFiles>

    @Query("SELECT * FROM movies WHERE mediaKey = :mediaKey")
    suspend fun movie(mediaKey: String): MovieEntity?

    /** 这个键现在落在哪个目录（跨库同片：判"这行是不是本库的"） */
    @Query("SELECT dirPath, videoPickCode, nfoPickCode FROM movies WHERE mediaKey = :mediaKey")
    suspend fun movieKeyOwner(mediaKey: String): MovieKeyOwner?

    /**
     * 按**播的那个文件**反查键：跨库冲突时用来认"这是同一份文件被搬了地方"（迁移 / 目录改名）。
     *
     * `videoPickCode` 没有索引 —— 只允许在**冲突路径**上查（两个不相交的库都有同一部片时才走到），
     * 别放进逐条入库的常规路径。
     */
    @Query("SELECT mediaKey FROM movies WHERE videoPickCode = :pickCode LIMIT 1")
    suspend fun movieKeyByVideoPickCode(pickCode: String): String?

    /** 同上，给没有视频的合成行（分 CD 的基名行）用 */
    @Query("SELECT mediaKey FROM movies WHERE nfoPickCode = :pickCode AND nfoPickCode != '' LIMIT 1")
    suspend fun movieKeyByNfoPickCode(pickCode: String): String?

    /**
     * 这部**作品**的全部索引行：`mediaKey` 自己 + `seriesKey` 指向它的（分集、分 CD 的各张盘）。
     *
     * 迁移前用它回答两个问题：① 它有哪些行（系列卡连分集一起）；② 这些行是不是都在同一个目录里。
     * 口径与 [filesOf] 一致（那一条取的是文件 id / pick_code，这一条取的是位置）。
     */
    @Query(
        "SELECT mediaKey, seriesKey, dirCid, dirPath, title FROM movies " +
            "WHERE mediaKey = :key OR seriesKey = :key",
    )
    suspend fun migrationRowsOf(key: String): List<MigrationRow>

    /**
     * 这个路径（**含它下面所有层级**）里挂了哪些行：迁移的独占性判据。
     *
     * 前缀匹配与 [byLibraryPath] 同一写法 —— 在这个仓库里"路径属于某个目录"只有一个意思，
     * 别处另写一套（比如用 substr 绕开 LIKE 的 `_` 通配）迟早会跟库归属算得不一样。
     */
    @Query(
        "SELECT mediaKey, seriesKey, dirCid, dirPath, title FROM movies " +
            "WHERE dirPath = :path OR (dirPath >= (:path || '/') AND dirPath < (:path || '0'))",
    )
    suspend fun migrationRowsUnderPath(path: String): List<MigrationRow>

    /** 影片所在目录 cid —— 播放器「截图设为预览图」要上传到那里（见 PlayerActivity.EXTRA_SOURCE_CID） */
    @Query("SELECT dirCid FROM movies WHERE mediaKey = :key LIMIT 1")
    suspend fun dirCidOf(key: String): String?

    /**
     * 这部片（按**播的那个文件**的 pick_code 反查）库里有没有**剧照**（`extrafanart/`）。
     *
     * 播放器用它决定"要不要抓宽幅预览条"：媒体库那条播放链路里，库里已经有剧照的片再抓一条
     * 就是重复（详情页那排剧照就是"这部片长什么样"）；**没有剧照的才抓**，抓出来的帧反过来
     * 当它的剧照（见 MediaDetailScreen 的兜底剧照 + VideoPreviewStore.stripFiles）。
     *
     * 判据只认 `extraFanartPickCodes`：详情页那排「剧照（N）」读的就是它。**不算 fanartPickCode**
     * （单张背景图）——实测有片只有 fanart.jpg 没有 extrafanart，那种片详情页根本没有剧照行，
     * 按"有背景图就算有"会永远不抓、那部片也就永远没有剧照；也不算 poster（竖版封面不是剧照）。
     * 分集/多 CD 的每一行都挂着同一份目录素材（扫描时按目录挂），按任意一个视频 pick_code 都问得到。
     */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM movies WHERE videoPickCode = :pc " +
            "AND IFNULL(extraFanartPickCodes, '') <> '')",
    )
    suspend fun hasFanartForVideo(pc: String): Boolean

    /**
     * 某个目录里那条"系列/影片"行（分集归属 + 海报继承都靠它）。
     *
     * 按 dirPath 扫是必然的（这一列没索引），但只在扫描期、每个分集目录往上查几层。
     */
    @Query(
        "SELECT mediaKey, posterPickCode, fanartPickCode FROM movies " +
            "WHERE dirPath = :dirPath AND isEpisodeLike = 0 " +
            "ORDER BY (posterPickCode IS NULL) LIMIT 1",
    )
    suspend fun ancestorRowOf(dirPath: String): AncestorRow?

    // ---- 删除媒体库：清掉这个库的全部索引 ----
    // 一律用**子查询**而不是 `IN (:keys)` —— SQLite 的变量上限是 999，几千部片的库
    // 直接 "too many SQL variables" 报错。子查询没有这个限制。

    /** 删库 / 流水线同步前先收集要清缓存的 pick_code（投影，不取整个实体） */
    @Query(
        "SELECT nfoPickCode, posterPickCode, fanartPickCode, thumbPickCode, videoPickCode, extraFanartPickCodes FROM movies " +
            "WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))",
    )
    suspend fun pickCodesInPath(prefix: String): List<MediaPickCodes>

    /**
     * 删库前收集**分集 / 分 CD** 的 pick_code（同 [pickCodesInPath]，但读 episodes 表）。
     *
     * movies.videoPickCode 只对"一条行就是一个视频"的片有值；系列父行和分 CD 合成行是 null，
     * 播放/缩略图/nfo 都挂在 episodes 上 —— 不收集它们，删库后这些缓存与观看历史就成了孤儿。
     */
    @Query(
        "SELECT e.videoPickCode, e.thumbPickCode, e.nfoPickCode FROM episodes e " +
            "JOIN movies m ON m.mediaKey = e.mediaKey " +
            "WHERE m.dirPath = :prefix OR (m.dirPath >= (:prefix || '/') AND m.dirPath < (:prefix || '0'))",
    )
    suspend fun episodePickCodesInPath(prefix: String): List<EpisodePickCodes>

    @Query(
        "DELETE FROM movie_actors WHERE mediaKey IN " +
            "(SELECT mediaKey FROM movies WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0')))",
    )
    suspend fun unlinkActorsInPath(prefix: String)

    @Query(
        "DELETE FROM movie_tags WHERE mediaKey IN " +
            "(SELECT mediaKey FROM movies WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0')))",
    )
    suspend fun unlinkTagsInPath(prefix: String)

    @Query(
        "DELETE FROM episodes WHERE mediaKey IN " +
            "(SELECT mediaKey FROM movies WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0')))",
    )
    suspend fun deleteEpisodesInPath(prefix: String)

    @Query("DELETE FROM movies WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))")
    suspend fun deleteMoviesInPath(prefix: String)

    /** 扫描状态也要清：不清的话重新建一个同路径的库，增量扫描会把这些目录当成"已扫过"而全部跳过 */
    @Query("DELETE FROM scan_state WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))")
    suspend fun deleteScanStateInPath(prefix: String)

    /** 媒体库全删光后的残留清理：扫描状态按目录路径记，库表为空时已经没有任何引用 */
    @Query("DELETE FROM scan_state")
    suspend fun clearAllScanState()

    /** 删除一个库根下的全部索引（影片 + 演员/标签关联 + 分集 + 扫描状态）。多根库对每根各调一次 */
    @Transaction
    suspend fun deleteLibraryContent(prefix: String) {
        // ★ 顺序要紧：观影历史按视频 pick_code 反查 movies，得在删 movies 之前清
        deleteWatchHistoryInPath(prefix)
        unlinkActorsInPath(prefix)
        unlinkTagsInPath(prefix)
        deleteEpisodesInPath(prefix)
        deleteMoviesInPath(prefix)
        deleteScanStateInPath(prefix)
    }

    // ---- 重扫后的陈旧条目清理 ----
    // 必须清，两个理由：
    //  ① 云盘上删掉的片，不清就永远留在库里（重扫只 upsert，从不删）；
    //  ② mediaKey 的取值会变：nfo 解析成功后 uniqueTmdbid 有值，key 从"目录前缀"
    //     变成 "tmdb-348"，旧键的行会留下来 —— 海报墙上同一部片出现两次，
    //     其中一次没有简介和评分（2026-09-22 实测踩到）。

    /** 某个目录下已索引的影片键 */
    @Query("SELECT mediaKey FROM movies WHERE sourceDirKey = :dirCid")
    suspend fun mediaKeysInDir(dirCid: String): List<String>

    @Query("DELETE FROM movie_actors WHERE mediaKey IN (:keys)")
    suspend fun unlinkActors(keys: List<String>)

    @Query("DELETE FROM movie_tags WHERE mediaKey IN (:keys)")
    suspend fun unlinkTags(keys: List<String>)

    @Query("DELETE FROM episodes WHERE mediaKey IN (:keys)")
    suspend fun deleteEpisodesOf(keys: List<String>)

    @Query("DELETE FROM movies WHERE mediaKey IN (:keys)")
    suspend fun deleteMovieRows(keys: List<String>)

    /**
     * 删除影片及其关联。Room 这几张表**没有建外键**，所以演员/标签/分集的关联
     * 得自己一起清 —— 只删 movies 会留下一堆指向不存在影片的关联行。
     */
    @Transaction
    suspend fun deleteMovies(keys: List<String>) {
        if (keys.isEmpty()) return
        unlinkActors(keys)
        unlinkTags(keys)
        deleteEpisodesOf(keys)
        deleteMovieRows(keys)
    }

    /**
     * 清掉这些条目在**衍生记录**里的痕迹：观影历史（「继续观看」用它）与扫描记录的
     * 「新增影片」列表。**必须在 [deleteMovies] 之前调** —— 两条查询都靠 movies 表反查
     * 视频 pick_code，删完表就查不到了。
     *
     * 为什么非清不可：观影历史是按视频 pick_code 存的、扫描记录里存的是 mediaKey 字符串，
     * 两者都不带外键。片删了它们照样留着，于是「继续观看」里挂着一张点开必然失败的卡、
     * 「最近新增」的计数里也还数着已经被删掉的片（2026-10-06 用户报的就是这两处）。
     *
     * 分块：一部剧几百集时 keys 能到几百个，SQLite 的变量上限是 999 —— 两个 `IN` 一起拼
     * 会撞上，所以按 300 一批走。
     */
    @Transaction
    suspend fun purgeMovieTraces(keys: List<String>) {
        if (keys.isEmpty()) return
        val codes = keys.chunked(300).flatMap { videoPickCodesOfMovies(it) }.distinct()
        codes.chunked(300).forEach { deleteWatchHistoryByKeys(it) }
        removeScanLogKeys(keys.toSet())
    }

    @Query("SELECT * FROM episodes WHERE mediaKey = :mediaKey ORDER BY season, episode")
    suspend fun episodesOf(mediaKey: String): List<EpisodeEntity>

    /**
     * 详情页的演员（带头像）。按演员 id 排：同一个演员表在库里是稳定的，
     * 排序交给 SQL 比在 UI 层每次重排省事。
     *
     * 取代了原来的 `SELECT name` 版本 —— 详情页现在两样都要，没必要查两遍。
     */
    @Query(
        "SELECT actors.name AS name, actors.avatarPickCode AS avatarPickCode " +
            "FROM actors JOIN movie_actors ON actors.id = movie_actors.actorId " +
            "WHERE movie_actors.mediaKey = :mediaKey ORDER BY actors.id",
    )
    suspend fun actorCardsOf(mediaKey: String): List<ActorCard>

    /** 库里出现过的全部演员名（去重）。给"头像源覆盖率"统计用：拉一次索引就能知道能对上多少 */
    @Query("SELECT DISTINCT name FROM actors")
    suspend fun allActorNames(): List<String>

    /**
     * 这些影片用到的演员里**有头像的**那些（删影片时逐个判断头像还能不能删）。
     *
     * 必须在删本地索引**之前**查 —— 删完 movie_actors 就查不出"这部片用了谁"了。
     */
    @Query(
        "SELECT DISTINCT a.id AS id, a.name AS name, a.avatarPickCode AS avatarPickCode, " +
            "a.avatarDirCid AS avatarDirCid FROM actors a JOIN movie_actors ma ON ma.actorId = a.id " +
            "WHERE ma.mediaKey IN (:keys) AND a.avatarPickCode IS NOT NULL",
    )
    suspend fun actorAvatarsOfMovies(keys: List<String>): List<ActorAvatarRef>

    /**
     * [actorAvatarsOfMovies] 的**按库路径**版本（删整个库时用）。
     *
     * 用子查询而不是 `IN (:keys)`：一个库几千条记录，直接拼 key 会踩 SQLite 的变量上限。
     * 同样**必须在清索引之前查** —— 删完 movie_actors 就问不出"这个库用了谁"了。
     */
    @Query(
        "SELECT DISTINCT a.id AS id, a.name AS name, a.avatarPickCode AS avatarPickCode, " +
            "a.avatarDirCid AS avatarDirCid FROM actors a JOIN movie_actors ma ON ma.actorId = a.id " +
            "WHERE ma.mediaKey IN (SELECT mediaKey FROM movies WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))) " +
            "AND a.avatarPickCode IS NOT NULL",
    )
    suspend fun actorAvatarsInPath(prefix: String): List<ActorAvatarRef>

    /**
     * 这批演员里**在 movie_actors 里还有关联**的（删库清完之后调）。
     *
     * 那时剩下的关联都来自别的库 —— 有链接 = 还有库在用这个演员，头像得留着复用。
     * 入参分批调（[MediaDao] 别处的惯例是 300），避开 SQLite 的 999 变量上限。
     */
    @Query("SELECT DISTINCT actorId FROM movie_actors WHERE actorId IN (:ids)")
    suspend fun actorIdsStillLinked(ids: List<Long>): List<Long>

    /**
     * 这些演员里**还有别的作品留在库里**的（本次要删的影片不算）。
     *
     * 判据就是 movie_actors 里还剩链接：有链接 = 详情页还会显示这个演员，
     * 头像删了他就配不上了。
     */
    @Query(
        "SELECT DISTINCT a.name FROM actors a JOIN movie_actors ma ON ma.actorId = a.id " +
            "WHERE a.id IN (:actorIds) AND ma.mediaKey NOT IN (:doomedKeys)",
    )
    suspend fun actorNamesStillUsed(actorIds: List<Long>, doomedKeys: List<String>): List<String>

    /** 清掉这些演员的头像引用（只在云端文件真的删掉之后调） */
    @Query("UPDATE actors SET avatarPickCode = NULL, avatarDirCid = NULL WHERE id IN (:ids)")
    suspend fun clearActorAvatars(ids: List<Long>)

    @Query("SELECT name FROM tags JOIN movie_tags ON tags.id = tagId WHERE mediaKey = :mediaKey")
    suspend fun tagsOf(mediaKey: String): List<String>

    /**
     * 一批作品的**演员**（同 [tagNamesOf]：关联表里的东西，一次查完给筛选用）。
     */
    @Query(
        "SELECT movie_actors.mediaKey AS mediaKey, actors.name AS name " +
            "FROM movie_actors JOIN actors ON movie_actors.actorId = actors.id " +
            "WHERE movie_actors.mediaKey IN (:keys)",
    )
    suspend fun actorNamesOf(keys: List<String>): List<MovieNameRow>

    /**
     * 一批作品的标签（**一次查完**，给列表筛选用）。
     *
     * `MovieCard` 投影里没有标签（它在一张关联表里），而筛选要按标签判断 ——
     * 每部片现查一次就是 N 次查询，所以这里一次把整批的取回来，调用方建映射再用。
     */
    @Query(
        "SELECT movie_tags.mediaKey AS mediaKey, tags.name AS name " +
            "FROM movie_tags JOIN tags ON movie_tags.tagId = tags.id " +
            "WHERE movie_tags.mediaKey IN (:keys)",
    )
    suspend fun tagNamesOf(keys: List<String>): List<MovieNameRow>

    /**
     * 这个目录里有多少条说明"分 CD 的合并结果还没到位、得重扫一遍"的行。
     *
     * 分 CD 合并是后加的逻辑，增量扫描本来会跳过没变化的目录 —— 那样老数据永远合不起来。
     * 四种"没到位"的样子：
     *  - 挂到别人名下（老数据里分集归了别的系列）
     *  - 该挂到合成行名下却是顶层（老数据里各占一张卡）
     *  - **`seriesKey = mediaKey` 的自引用**：第一张盘和合成行撞过键时留下的坏数据
     *  - **合成行缺海报、而目录里明明有带海报的行**：合成卡的图是"第一张盘优先、
     *    没有就借任意一张盘的"，借图那条也是后加的（实测 `ABC-204` 那种海报只挂在 cd2 上）
     *
     * 重扫一遍之后四种都不成立 → 永远为 0，不会反复重扫。
     */
    @Query(
        "SELECT COUNT(*) FROM movies WHERE sourceDirKey = :dirKey AND (" +
            "(seriesKey IS NOT NULL AND seriesKey != :base) OR " +
            "(seriesKey IS NULL AND mediaKey != :base) OR " +
            "seriesKey = mediaKey OR " +
            "(mediaKey = :base AND posterPickCode IS NULL AND EXISTS (" +
            "SELECT 1 FROM movies o WHERE o.sourceDirKey = :dirKey AND o.posterPickCode IS NOT NULL)))",
    )
    suspend fun cdGroupNeedsRescan(dirKey: String, base: String): Int

    /**
     * 哪些目录还是"元数据与视频分成两条"的老样子（判据在 [DirectorySniffer.clusterFiles] 里）。
     *
     * 与 [cdGroupNeedsRescan] 同一个理由：合并逻辑是后加的，而增量扫描会跳过没变化的目录 ——
     * 老数据永远合不起来。区别是这里**一次把全库查完**，扫描开始时取一次、之后每个目录只做一次
     * 集合判断：一条条按目录查的话（三个子查询都按 sourceDirKey 过滤，而这一列没有索引）
     * 就变成每目录 3 次全表扫描。
     *
     * 形状正是合并前的样子：顶层恰好两条 —— 一条"有视频没 nfo"、一条"有 nfo 没视频"。
     * 合并之后这个目录只剩一条（既带视频又带 nfo）→ 不再出现在结果里，不会反复逼着重扫；
     * 剧集/季目录（每条都带视频）、分 CD 目录（顶层只有合成行那一条）也都不匹配。
     */
    @Query(
        "SELECT sourceDirKey FROM movies WHERE seriesKey IS NULL AND sourceDirKey != '' " +
            "GROUP BY sourceDirKey HAVING COUNT(*) = 2 " +
            "AND SUM(videoPickCode IS NOT NULL AND nfoPickCode IS NULL) = 1 " +
            "AND SUM(videoPickCode IS NULL AND nfoPickCode IS NOT NULL) = 1",
    )
    suspend fun dirsNeedingOrphanMerge(): List<String>

    /**
     * 这个目录里还有多少条**没记上侧挂素材**的行（只统计这个目录真正有的那几样）。
     *
     * 用于升级补数据：v9 及更早的库里这两列全是 NULL，而"没补过"和"这个目录根本没有
     * `.actors`/`extrafanart`"在库里的样子**完全一样** —— 所以调用方先看父目录列表里
     * 有没有这两个目录项（免费拿到），有哪样才统计哪样。两个条件都满足才去列一次，
     * 补完这些行都带上了 cid，之后这个判断永远为假。
     */
    @Query(
        "SELECT COUNT(*) FROM movies WHERE sourceDirKey = :dirKey AND (" +
            "(:wantFanart AND extraFanartDirCid IS NULL) OR (:wantActors AND actorsDirCid IS NULL))",
    )
    suspend fun rowsMissingSideArt(dirKey: String, wantFanart: Boolean, wantActors: Boolean): Int

    /** 写 AI 译文（只写新列，原 title/plot 一个字段都不动） */
    @Query(
        "UPDATE movies SET titleZh = :titleZh, plotZh = :plotZh, " +
            "zhSourceHash = :hash, zhAt = :at WHERE mediaKey = :key",
    )
    suspend fun updateTranslation(key: String, titleZh: String?, plotZh: String?, hash: String, at: Long)

    @Query(
        "UPDATE movies SET extraFanartPickCodes = :fanartCodes, extraFanartDirCid = :fanartDirCid, " +
            "actorsDirCid = :actorsDirCid WHERE sourceDirKey = :dirKey",
    )
    suspend fun updateSideArtInDir(
        dirKey: String,
        fanartCodes: String?,
        fanartDirCid: String?,
        actorsDirCid: String?,
    )

    /**
     * 升级补数据：把一个目录的剧照/头像补到它名下**每一条**上（剧照是整目录共用的素材，
     * 与扫描时的挂法一致），并按演员名把头像补进 actors 表（已有头像的不动）。
     *
     * 只在增量扫描的"跳过"分支里、且确实有行没补过时才调（见 MediaScanner）——
     * 补完这些行就都带上目录 cid 了，这个判断之后永远为假，不会再列第二次。
     */
    @Transaction
    suspend fun backfillSideArtInDir(
        dirKey: String,
        fanartCodes: String?,
        fanartDirCid: String?,
        actorsDirCid: String?,
        actorAvatars: Map<String, String>,
    ) {
        updateSideArtInDir(dirKey, fanartCodes, fanartDirCid, actorsDirCid)
        if (actorAvatars.isEmpty()) return
        for (key in mediaKeysInDir(dirKey)) {
            actorCardsOf(key).forEach { actor ->
                actorAvatars[normalizeActorName(actor.name)]?.let { pc ->
                    linkActorWithAvatar(key, actor.name, pc, actorsDirCid)
                }
            }
        }
    }

    // ---- 扫描状态 ----
    @Upsert
    suspend fun upsertScanState(state: ScanStateEntity)

    @Query("SELECT * FROM scan_state WHERE dirKey = :dirKey")
    suspend fun scanState(dirKey: String): ScanStateEntity?

    /**
     * 按目录路径反查 cid（[PadSync] 用：服务器信号里给的是**路径**，扫目录要的是 cid）。
     *
     * 只对"扫过的目录"有效 —— 新目录得拿它的上级路径先反查再用列目录换 cid，
     * 那条逐级上溯的逻辑在 PadSync 里。
     */
    @Query("SELECT dirKey FROM scan_state WHERE dirPath = :path LIMIT 1")
    suspend fun scanStateKeyByPath(path: String): String?

    @Query("SELECT * FROM scan_state ORDER BY scannedAt DESC")
    fun scanStates(): Flow<List<ScanStateEntity>>

    @Query("SELECT COUNT(*) FROM scan_state WHERE status = 1")
    suspend fun scanningCount(): Int

    /**
     * 把一个目录的扫描状态作废，让下次**增量/快速**扫描重新处理它。
     *
     * 增量跳过的条件是 `status == 2 && cloudUpt 未变`（见 MediaScanner）。而「仅从媒体库移除」
     * 不碰云端，目录的 upt 自然不变 —— 于是那个目录永远被跳过，刚删掉的条目再也回不来，
     * 只有全量扫描才能重新入库。这里把状态和 upt 一起抹掉，两条判据同时失效。
     *
     * ★ 快速扫描另用一组判据（`parentUet` / `hasSubDirs` / `logicVersion`），所以**也要一起抹**：
     * 只清 cloudUpt 的话，剪枝那边看到"父视角没变 + 老版本号"照样可能判成没变。
     * 抹 logicVersion 是最稳的一道：它不是当前版本就一定会被重新列一次。
     *
     * 不用删行：留着 dirPath / scannedAt，重扫一遍状态就回来了。
     */
    @Query(
        "UPDATE scan_state SET status = 0, cloudUpt = 0, parentUet = 0, logicVersion = 0 " +
            "WHERE dirKey = :dirKey",
    )
    suspend fun invalidateScanState(dirKey: String)

    /**
     * 这个目录在库里的完整路径（**只有扫过的目录才有**）。
     *
     * 文件页那条"只有 cid、要认出它在哪个库"的路上用它，省一次列目录
     * （见 [syncAfterCloudEdits] 的路径三级取值）。
     */
    @Query("SELECT dirPath FROM scan_state WHERE dirKey = :dirKey AND dirPath <> '' LIMIT 1")
    suspend fun scanStatePath(dirKey: String): String?

    /**
     * 这个路径下（含子目录）全部 mediaKey。
     *
     * 文件页**删掉一个目录**时先拿它清衍生记录（观影历史 / 扫描记录的新增列表），
     * 再删索引 —— 顺序与扫描器的陈旧清理、MovieDeleter 是同一条约定。
     */
    @Query("SELECT mediaKey FROM movies WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))")
    suspend fun mediaKeysInPath(prefix: String): List<String>

    /**
     * 这个路径下（含子目录）全部扫描状态行 —— 「目录树扫描」的删除检测用：
     * 索引里记过的目录路径拿去和树里的路径集合比，树里没有的就是云盘上已经没了的。
     */
    @Query("SELECT * FROM scan_state WHERE dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))")
    suspend fun scanStatesInPath(prefix: String): List<ScanStateEntity>

    /**
     * 这个目录里还剩多少条索引。
     *
     * 「彻底删除」的收尾判据：为 0 才说明用户把整个目录的内容都从库里删掉了，
     * 这时目录里剩下的素材图（`folder.jpg`、`xxx-logo.png` 这种没有归属的）才可以一并清掉。
     */
    @Query("SELECT COUNT(*) FROM movies WHERE sourceDirKey = :dirKey")
    suspend fun rowsInDir(dirKey: String): Int

    /**
     * 这个目录里各条目的**视频文件名**（可能为 null 的行不返回，调用方以空判断"没法核对"）。
     *
     * 「目录树扫描」首轮弱判据用：树里这个目录的子项名字集合是现成的，索引里能拿出来对的
     * 只有视频名（nfo/海报的名字没存，是按前缀推导的）—— 名单都在 = 没有视频被删/改名。
     */
    @Query("SELECT videoName FROM movies WHERE sourceDirKey = :dirKey AND videoName IS NOT NULL")
    suspend fun videoNamesInDir(dirKey: String): List<String>

    // ---- 媒体库（用户手动新建的库，一个库可含多个云盘根路径）----
    @Insert
    suspend fun insertLibrary(library: MediaLibraryEntity): Long

    @Query(
        "UPDATE libraries SET name = :name, rootCid = :rootCid, rootPath = :rootPath, " +
            "rateLimitMs = :rateLimitMs, autoScanOnStart = :autoScanOnStart, minVideoSizeMb = :minVideoSizeMb, " +
            "autoScanIntervalHours = :autoScanIntervalHours, autoScanMode = :autoScanMode, " +
            "rateTiered = :rateTiered, tierRestMinutes = :tierRestMinutes " +
            "WHERE id = :id",
    )
    suspend fun updateLibrary(
        id: Long,
        name: String,
        rootCid: String,
        rootPath: String,
        rateLimitMs: Long,
        autoScanOnStart: Boolean,
        minVideoSizeMb: Int,
        autoScanIntervalHours: Int,
        autoScanMode: String,
        rateTiered: Boolean,
        tierRestMinutes: Int,
    )

    /**
     * 记下"这个库刚扫完一轮"。
     *
     * 只在 [MediaScanner.runScan] 收尾时调用，而且**一个目录都没跑完就不记**
     * （那种情况是列目录就抛了，多半是网络问题，下次启动该再试）。
     */
    @Query("UPDATE libraries SET lastScanAt = :at WHERE id = :id")
    suspend fun markLibraryScanned(id: Long, at: Long)

    /**
     * 库列表，按用户拖动的顺序排。
     *
     * 第二判据 `createdAt DESC` 不是凑数：**没拖过的库全是 `sortOrder = 0`**（老库升级上来也是 0），
     * 这时整列退化成"新建的在最前"，与本功能之前一模一样。用户拖过一次之后序号被整体重写，
     * 之后新建的库（0）就插在最前 —— 与那条老规矩也一致。
     */
    @Query("SELECT * FROM libraries ORDER BY sortOrder ASC, createdAt DESC")
    fun libraries(): Flow<List<MediaLibraryEntity>>

    /**
     * 按给定顺序整体重写序号（拖动排序落盘）。
     *
     * 整表重写而不是"只改两张"：序号是一个连续序列，只动两张会留下空洞（比如两条都变成 1），
     * 下次按 `sortOrder` 取出来的相对顺序就不确定了。库的数量是几个到几十个，整写代价可以忽略。
     */
    @Transaction
    suspend fun reorderLibraries(idsInOrder: List<Long>) {
        idsInOrder.forEachIndexed { index, id -> setLibrarySortOrder(id, index.toLong()) }
    }

    @Query("UPDATE libraries SET sortOrder = :order WHERE id = :id")
    suspend fun setLibrarySortOrder(id: Long, order: Long)

    @Query("SELECT * FROM libraries WHERE id = :id")
    suspend fun library(id: Long): MediaLibraryEntity?

    /** 库表条数：删完最后一个库时用来判断"是不是该清残留缓存/历史了" */
    @Query("SELECT COUNT(*) FROM libraries")
    suspend fun libraryCount(): Int

    /** 库内影片数（与 byLibraryPath 同一套路径匹配规则）。**也要 seriesKey IS NULL**，否则会连分集一起数进去 */
    @Query(
        "SELECT COUNT(*) FROM movies " +
            "WHERE (dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))) AND seriesKey IS NULL",
    )
    suspend fun movieCountIn(prefix: String): Int
    @Query("DELETE FROM libraries WHERE id = :id")
    suspend fun deleteLibrary(id: Long)

    @Transaction
    suspend fun upsertMovieWithPeople(
        movie: MovieEntity,
        actors: List<String>,
        tags: List<String>,
        episodes: List<EpisodeEntity>,
        /** 归一化演员名 → 头像 pick_code（来自 `.actors/`，见 [actorAvatarFilesOf]） */
        actorAvatars: Map<String, String> = emptyMap(),
        /** 头像文件所在目录 cid，随头像一起存（彻底删除时判断该不该清掉这个引用） */
        actorsDirCid: String? = null,
    ) {
        upsertMovie(movie)
        replaceEpisodes(movie.mediaKey, episodes)
        // ★ 演员/标签**整表替换**：这次扫出来的就是权威结果，先清旧关联再挂新的。
        //
        // 不清的话旧名字会一直赖在影片上 —— 实测踩到：演员名的提取规则一改
        // （目录名猜的 `-4K-C 示例演员` → 从 `.actors` 取的真名 `示例演员`），
        // 重扫之后那条影片**同时挂着两个名字**，详情页两个演员卡并排显示。
        // nfo 改演员表、换刮削器同理。
        unlinkActors(listOf(movie.mediaKey))
        unlinkTags(listOf(movie.mediaKey))
        actors.forEach { name ->
            val avatar = actorAvatars[normalizeActorName(name)]
            if (avatar != null) {
                linkActorWithAvatar(movie.mediaKey, name, avatar, actorsDirCid)
            } else {
                linkActorByName(movie.mediaKey, name)
            }
        }
        tags.forEach { linkTagByName(movie.mediaKey, it) }
    }

    // ---------------- 观影历史 ----------------

    /**
     * 观影历史（最近看的在最前）+ **库内元数据**。
     *
     * join 用 `movies.videoPickCode = watch_history.itemKey`：命中说明这条在某个媒体库里，
     * 海报和标题现取（库里换了海报/改了名，历史页立刻跟着变，不会像存快照那样过期）。
     * 分集的 `seriesKey` 再 join 一次系列拿系列名，列表里显示"剧名 · 第 7 集"。
     *
     * join 不上时（片子后来被删了、库被删了）三个字段全是 null —— 界面退回用播放时记的
     * [WatchHistoryRow.name]（文件名），列表**不会因此空一行**。`inLibrary` 就是这个命中
     * 标记：「继续观看」横排只出 [WatchHistoryRow.inLibrary] 的行，孤儿行只在观影历史页
     * 留着（那边有"文件名"可认，横排上只有一张没头没名的死卡）。
     *
     * ★ 只观察 watch_history，不观察 movies：扫描/刮削每写入一条 movies 都会让普通 Room
     *   Flow 失效并重跑这个 join（一季几十集就是几十次，整库扫描时首页持续抖）。界面在
     *   删除/扫描完成等 movies 可能变化的节点重新订阅（wallTick / scanFinishedAt / logs），
     *   就能在历史或库元数据变化时刷新，又不被逐条入库拖着跑。
     */
    @RawQuery(observedEntities = [WatchHistoryEntity::class])
    fun watchHistoryRowsRaw(query: SupportSQLiteQuery): Flow<List<WatchHistoryRow>>

    /** 入口保持原来的调用方式；SQL 见 [WATCH_HISTORY_ROWS_SQL] */
    fun watchHistoryRows(limit: Int = 500): Flow<List<WatchHistoryRow>> =
        watchHistoryRowsRaw(SimpleSQLiteQuery(WATCH_HISTORY_ROWS_SQL, arrayOf<Any>(limit)))

    @Query("SELECT * FROM watch_history WHERE itemKey = :key")
    suspend fun watchHistoryOf(key: String): WatchHistoryEntity?

    /** 一条只需一个 pick_code/uri：再看一次就是覆盖同一条，不堆重复行 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchHistory(row: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE itemKey = :key")
    suspend fun deleteWatchHistory(key: String)

    /** 一批 itemKey（= 视频 pick_code）的观影历史。走 [[purgeMovieTraces]] 分块调用，别直接传太大的表 */
    @Query("DELETE FROM watch_history WHERE itemKey IN (:keys)")
    suspend fun deleteWatchHistoryByKeys(keys: List<String>)

    /**
     * 这些条目（影片或系列，系列会连它名下的分集一起）的**视频 pick_code**。
     *
     * 删片时用它把"继续观看"里的对应记录找出来 —— 观影历史的 key 是播放时的视频 pick_code，
     * 不是 mediaKey，所以只能绕这一道。
     */
    @Query(
        "SELECT videoPickCode FROM movies " +
            "WHERE (mediaKey IN (:keys) OR seriesKey IN (:keys)) AND videoPickCode IS NOT NULL " +
            "UNION " +
            "SELECT e.videoPickCode FROM episodes e JOIN movies m ON m.mediaKey = e.mediaKey " +
            "WHERE (m.mediaKey IN (:keys) OR m.seriesKey IN (:keys)) AND e.videoPickCode IS NOT NULL",
    )
    suspend fun videoPickCodesOfMovies(keys: List<String>): List<String>

    /**
     * 一个目录下的全部视频 pick_code（删库时清"继续观看"用）。
     *
     * **必须在删 movies 行之前调**：子查询读的就是那张表，删完就查不到了。
     */
    @Query(
        "SELECT videoPickCode FROM movies " +
            "WHERE (dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))) AND videoPickCode IS NOT NULL",
    )
    suspend fun videoPickCodesInPath(prefix: String): List<String>

    /** 同目录下分集 / 分 CD 的视频 pick_code（[videoPickCodesInPath] 只覆盖单视频行）。 */
    @Query(
        "SELECT e.videoPickCode FROM episodes e JOIN movies m ON m.mediaKey = e.mediaKey " +
            "WHERE (m.dirPath = :prefix OR (m.dirPath >= (:prefix || '/') AND m.dirPath < (:prefix || '0'))) " +
            "AND e.videoPickCode IS NOT NULL",
    )
    suspend fun episodeVideoPickCodesInPath(prefix: String): List<String>

    /** 删库/清目录时把"继续观看"里这些片的历史一并清掉（云端没了的片不该还留在继续观看里） */
    @Transaction
    suspend fun deleteWatchHistoryInPath(prefix: String) {
        // movies 只覆盖"单视频行"；系列 / 分 CD 的可播放文件在 episodes，漏了它们
        // 观看历史就会在删库后继续挂着（用户报过：库删完了历史还在）
        (videoPickCodesInPath(prefix) + episodeVideoPickCodesInPath(prefix))
            .distinct()
            .chunked(300)
            .forEach { deleteWatchHistoryByKeys(it) }
    }

    @Query("DELETE FROM watch_history")
    suspend fun clearWatchHistory()

    // ---------------- 弹幕缓存（实验室：弹幕） ----------------

    /**
     * 取一行缓存的**元数据**（匹配到了哪部哪集、时间戳、弹幕条数、本体有多少字符）。
     *
     * ⚠️ 绝不能写成 `SELECT *`：本体一列能到几 MB，而 Android 的 CursorWindow 装不下
     * 单行（默认约 2MB）时 SQLite 直接抛 SQLiteBlobTooBigException，**整行都读不回来**
     * —— 实测一部 4 万条弹幕的片，"再次打开"就静默变成没有弹幕（异常被 fetchFor 的
     * runCatching 咽掉）。本体一律走 [danmuJson] 分块捞。
     */
    @Query(
        "SELECT pickCode, episodeId, animeTitle, episodeTitle, matchedAt, commentsAt, commentCount, " +
            "length(commentsJson) AS jsonLength FROM danmu_cache WHERE pickCode = :pickCode",
    )
    suspend fun danmuMeta(pickCode: String): DanmuCacheMeta?

    /** 本体字符数（TEXT 列按字符数）；null = 行不存在或没拉到过（commentsJson 为 NULL） */
    @Query("SELECT length(commentsJson) FROM danmu_cache WHERE pickCode = :pickCode")
    suspend fun danmuJsonLength(pickCode: String): Int?

    /** 本体的一小块：[start] 为 1 基字符下标，[count] 为字符数（见 [DANMU_JSON_CHUNK_CHARS]） */
    @Query("SELECT substr(commentsJson, :start, :count) FROM danmu_cache WHERE pickCode = :pickCode")
    suspend fun danmuJsonChunk(pickCode: String, start: Int, count: Int): String?

    /**
     * 分块拼回完整本体 JSON；行不存在 / 没拉到过 / 全是空串都返回 null。
     *
     * 拼出来的字符串与原值一字不差：列是 TEXT，SQLite 的 substr/length 都按**字符**走，
     * 中文与 emoji（代理对）不会切坏 —— 按字节切才会。
     */
    @Transaction
    suspend fun danmuJson(pickCode: String): String? {
        val total = danmuJsonLength(pickCode) ?: return null
        if (total <= 0) return null
        val sb = StringBuilder(total)
        var start = 1
        while (start <= total) {
            sb.append(danmuJsonChunk(pickCode, start, DANMU_JSON_CHUNK_CHARS) ?: break)
            start += DANMU_JSON_CHUNK_CHARS
        }
        return sb.toString()
    }

    /** 一部视频一条（pickCode 主键）：重匹配/重拉弹幕都是覆盖同一条 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDanmu(row: DanmuCacheEntity)

    /** 只保留最新 [keep] 条（按匹配时间倒序数） */
    @Query(
        "DELETE FROM danmu_cache WHERE pickCode NOT IN " +
            "(SELECT pickCode FROM danmu_cache ORDER BY matchedAt DESC LIMIT :keep)",
    )
    suspend fun trimDanmu(keep: Int)

    @Transaction
    suspend fun addDanmu(row: DanmuCacheEntity) {
        upsertDanmu(row)
        trimDanmu(DANMU_CACHE_KEEP)
    }

    /**
     * 作废某一条目的弹幕缓存（换弹幕源时用）。
     *
     * 缓存是按 pickCode 存的、跟源地址无关：不删的话换源后还是吐旧源那份
     * （时效没过就一直命中），看着像"改了没反应"。
     */
    @Query("DELETE FROM danmu_cache WHERE pickCode = :pickCode")
    suspend fun deleteDanmu(pickCode: String)

    // ---------------- 扫描记录（媒体库自己的流水） ----------------

    /**
     * 记录一次扫描。**顺手裁掉多余的**：只留最近 [SCAN_LOG_KEEP] 条 ——
     * 每次启动都可能自动扫一轮，不裁的话这张表会一直长（而且它每行都带一串新增键）。
     */
    @Transaction
    suspend fun addScanLog(row: ScanLogEntity) {
        insertScanLog(row)
        trimScanLogs(SCAN_LOG_KEEP)
    }

    @Insert
    suspend fun insertScanLog(row: ScanLogEntity): Long

    /**
     * 写一条**流水线同步**记录：与上一条（同库、同模式、还在 [PIPELINE_LOG_MERGE_WINDOW_MS] 内）
     * 合并成一条，而不是又插一行。
     *
     * 为什么：一轮同步的形状是"一份信号一个任务"，同一批信号连着来几轮（手动同步一次，
     * 自动轮询随后又按顺序消费一次）就会在记录里堆出几条「目录 1/1 · 索引 1 项 · 无新增」——
     * 合并之后是一条"这一批同步动了什么"（判据见 [mergePipelineLog]）。
     * 合并走 UPDATE、id 不变，界面上不会出现插入/删除的闪动。
     */
    @Transaction
    suspend fun addOrMergePipelineLog(row: ScanLogEntity, windowMs: Long = PIPELINE_LOG_MERGE_WINDOW_MS) {
        val merged = latestScanLogOf(row.libraryId, row.mode)?.let { mergePipelineLog(it, row, windowMs) }
        if (merged != null) {
            updateScanLog(merged)
        } else {
            insertScanLog(row)
            trimScanLogs(SCAN_LOG_KEEP)
        }
    }

    /** 最近一条同库同模式的记录（"连续几轮并成一条"要找的上一条），没有就是 null */
    @Query("SELECT * FROM scan_log WHERE libraryId = :libraryId AND mode = :mode ORDER BY at DESC LIMIT 1")
    suspend fun latestScanLogOf(libraryId: Long, mode: String): ScanLogEntity?

    /** 整行覆盖（合并后的记录写回同一条；其余字段由调用方拼好） */
    @Update
    suspend fun updateScanLog(row: ScanLogEntity)

    /** 只保留最新 [keep] 条（扫一次插一条，按完成时间倒序数） */
    @Query(
        "DELETE FROM scan_log WHERE id NOT IN (" +
            "SELECT id FROM scan_log ORDER BY at DESC LIMIT :keep)",
    )
    suspend fun trimScanLogs(keep: Int)

    /**
     * 扫描记录列表（「媒体库 → 扫描记录」/ 首页「最近新增」都用它）。
     *
     * **只列还活着的库的记录**：删库时已把它的记录删掉（见 [deleteScanLogsForLibrary]），
     * 但历史上删过的库留下的孤儿记录得靠这条查询兜底自愈 —— 它们指向的库已经没了，
     * 界面上不该再出现（实测踩过：删库后「扫描记录」里还挂着它的行）。
     * `libraryId = 0` 是"不属于任何库"的记录（直接调 runScan 的场合），照常显示。
     */
    @Query(
        "SELECT * FROM scan_log WHERE libraryId = 0 OR libraryId IN (SELECT id FROM libraries) " +
            "ORDER BY at DESC LIMIT :limit",
    )
    fun scanLogs(limit: Int = 200): Flow<List<ScanLogEntity>>

    /** 删库时连它的扫描记录一起删：库都没了，记录里那份"新增了哪些片"也不再可点 */
    @Query("DELETE FROM scan_log WHERE libraryId = :libraryId")
    suspend fun deleteScanLogsForLibrary(libraryId: Long)

    @Query("SELECT * FROM scan_log")
    suspend fun allScanLogs(): List<ScanLogEntity>

    @Query("UPDATE scan_log SET newKeys = :keys WHERE id = :id")
    suspend fun updateScanLogKeys(id: Long, keys: String)

    /**
     * 从扫描记录的「新增影片」里摘掉这些键（片子被删之后）。
     *
     * `newKeys` 是一列 `\n` 连接的字符串、**没有外键**，所以 SQL 里摘不动，只能整表读回来
     * 在内存里过滤再写回。表最多 [SCAN_LOG_KEEP] 条（默认 200），这个代价可以忽略。
     * 一列都没变的记录不写回（避免无谓的 UPDATE 与 Flow 重发）。
     */
    @Transaction
    suspend fun removeScanLogKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        for (row in allScanLogs()) {
            val kept = row.newKeyList.filterNot { it in keys }
            if (kept.size != row.newKeyList.size) updateScanLogKeys(row.id, kept.joinToString("\n"))
        }
    }

    @Query("DELETE FROM scan_log")
    suspend fun clearScanLogs()

    /**
     * 一批 mediaKey → 海报墙同款卡片（[MovieCard]）。扫描记录里"新增的影片"就用它渲染成图。
     *
     * 分块查：一次扫描可能新增几百部，`IN (…)` 的变量数是 SQLite 有上限的（老版本 999），
     * 撞上就是一句难懂的 SQL 错误 —— 这里按 300 一批拼起来，调用方不用管。
     * 查不到的键（片子后来被删了）自然不在结果里。
     */
    @Transaction
    suspend fun movieCardsByKeys(keys: List<String>): List<MovieCard> {
        if (keys.isEmpty()) return emptyList()
        return keys.chunked(300).flatMap { movieCardsByKeysChunk(it) }
    }

    @Query(
        "SELECT mediaKey, title, year, rating, posterPickCode, fanartPickCode, extraFanartPickCodes, " +
            "isEpisodeLike, videoPickCode, genre, videoName FROM movies WHERE mediaKey IN (:keys)",
    )
    suspend fun movieCardsByKeysChunk(keys: List<String>): List<MovieCard>

    // ---------------- 元数据刮削（TMDB）：找"缺元数据的片"与写回后的重解析 ----------------

    /**
     * 这个路径前缀下**没有 nfo** 的顶层影片行 —— 批量「补全缺失元数据」的候选集。
     *
     * 三条过滤各有原因：
     *  - `seriesKey IS NULL`：分集（CD 子盘 / 整季各集）的元数据归属系列，不单独刮；
     *  - `isEpisodeLike = 0`：番号式资源按演员目录组织、TMDB 上没有，刮了也是空；
     *  - `videoPickCode IS NOT NULL`：没有视频的行（剧集根、CD 合成行）不入候选。
     * 已经有 nfo 的一律跳过（"只补空"）—— 流水线刮好的东西不能动。
     */
    @Query(
        "SELECT mediaKey, title, year, videoPickCode, videoName, dirCid, dirPath, isEpisodeLike FROM movies " +
            "WHERE seriesKey IS NULL AND isEpisodeLike = 0 AND videoPickCode IS NOT NULL AND videoPickCode != '' " +
            "AND (nfoPickCode IS NULL OR nfoPickCode = '') " +
            "AND (dirPath = :prefix OR (dirPath >= (:prefix || '/') AND dirPath < (:prefix || '0'))) " +
            "ORDER BY title ASC",
    )
    suspend fun scrapeTargetsInPath(prefix: String): List<ScrapeTarget>

    /**
     * 写回并重扫之后按**主视频 pick_code** 反查。
     *
     * 必须按 pick_code 而不是 mediaKey：写完带 `<uniqueid type="tmdb">` 的 nfo 之后，
     * 扫描器会把 mediaKey 从"文件前缀"改成 `tmdb-<id>` 并在陈旧清理里删掉旧键的行 ——
     * 详情页拿的还是旧键，只能靠不随 nfo 变的视频 pick_code 找回来。
     */
    @Query("SELECT * FROM movies WHERE videoPickCode = :pc LIMIT 1")
    suspend fun movieByVideoPickCode(pc: String): MovieEntity?

    private companion object {
        /** 扫描记录最多留这么多条（每次启动的自动扫描也算一次，不裁会一直涨） */
        const val SCAN_LOG_KEEP = 200

        /**
         * 观影历史 + 库内元数据（与旧 @Query 完全一致）。
         * 用 @RawQuery + observedEntities 只监听 watch_history，原因见 [watchHistoryRowsRaw]。
         */
        const val WATCH_HISTORY_ROWS_SQL =
            "SELECT h.itemKey AS itemKey, h.name AS name, h.positionMs AS positionMs, " +
                "h.durationMs AS durationMs, h.updatedAt AS updatedAt, h.local AS local, " +
                "COALESCE(m.posterPickCode, s.posterPickCode) AS posterPickCode, " +
                "COALESCE(s.title, m.title) AS libraryTitle, m.title AS ownTitle, " +
                "m.mediaKey IS NOT NULL AS inLibrary " +
                "FROM watch_history h " +
                "LEFT JOIN movies m ON m.videoPickCode = h.itemKey " +
                "LEFT JOIN movies s ON s.mediaKey = m.seriesKey " +
                "ORDER BY h.updatedAt DESC LIMIT ?"
    }
}
