package com.open115.pad.ui.media

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import com.open115.pad.AppContainer
import com.open115.pad.data.media.MediaLibraryEntity
import com.open115.pad.data.media.MovieCard
import com.open115.pad.data.media.ScanLogEntity
import com.open115.pad.data.media.WatchHistoryRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 首页背景图的计算结果（允许 value 为 null = 一张已落盘的 fanart 都没有，退回极光底）。
 *
 * 单用一个包装类是为了把"还没算"（null）和"算完了但没有图"（Backdrop(null)）分开 ——
 * 水波要等的是前者消失，不是等一张图。
 */
internal data class HomeBackdrop(val value: Any?)

/**
 * 媒体库首页「首屏」的进程级缓存：进水波的那 420ms 里先备好，页面组合时当首帧初值。
 *
 * ☠ 为什么非要有它 —— 录屏逐帧实测（960×600 @ ~9fps，进媒体库那一次）：
 *   - 路由切换后水波只淡出 320ms，可首页要查库列表 / 扫描记录 / 观看历史 / 背景图 / 封面，
 *     再等 Coil 解码，整串要 ~1 秒；
 *   - 于是淡出过程里先露出一帧「还没有媒体库」空状态（libraries 初始是空列表），
 *     再是「生成式封面 + 光秃秃的极光底」，然后「最近新增」那一排才出现、第一张还是占位方块，
 *     最后背景图落下来把整页从亮度 40 突然压到 3 —— 用户看到的就是"海报黑闪一下"。
 *
 * 这里只负责**首帧种子**：库列表 / 扫描记录 / 观看历史 / 最近新增 / 背景图 / 库封面与部数。
 * 页面自己的 Room Flow 和 produceState 照常刷新，数据没变就不会重组；扫描、删片之后
 * 封面/部数的 key 带着 refreshTick / scanFinishedAt 换代，不会拿旧结果。
 *
 * 预取只在内存里做几件本来就一定会做的事，不下载、不打接口（背景图和封面都只认已落盘缓存）。
 */
internal object MediaHomeCache {
    var libraries: List<MediaLibraryEntity>? = null
    var scanLogs: List<ScanLogEntity>? = null
    var historyRows: List<WatchHistoryRow>? = null

    /** 最近新增的键/时间对与对应卡片（必须成对命中才当种子用） */
    var recentPairs: List<Pair<String, Long>>? = null
    var recentCards: List<MovieCard>? = null

    /** 背景图对应的库集合与结果；libs 相等才算这份背景图还有效 */
    var backdropLibs: List<MediaLibraryEntity>? = null
    var backdrop: Any? = null

    /**
     * 库封面模型 / 部数：与页面同一套 [LibraryFaceKey]。
     * 页面也会读写它们（LibraryCover / LibraryCountState / 换代清理），所以是同一张表。
     */
    val covers = HashMap<LibraryFaceKey, List<String>>()
    val counts = HashMap<LibraryFaceKey, Int>()

    fun recentCardsFor(pairs: List<Pair<String, Long>>): List<MovieCard>? =
        recentCards.takeIf { recentPairs == pairs }

    fun backdropDecidedFor(libs: List<MediaLibraryEntity>): Boolean = backdropLibs == libs

    fun backdropFor(libs: List<MediaLibraryEntity>): Any? =
        backdrop.takeIf { backdropLibs == libs }

    /** 作废全部首帧种子（预取超时/失败时用：宁可不给种子，也不拿上一次的旧数据冒充首帧） */
    fun clear() {
        libraries = null
        scanLogs = null
        historyRows = null
        recentPairs = null
        recentCards = null
        backdropLibs = null
        backdrop = null
        covers.clear()
        counts.clear()
    }

    /**
     * 水波扩散期间调用：把首页首屏要用的东西备齐。
     *
     * 先 [clear]，全部算完再一次性发布 —— 页面拿到的要么是完整的一份，要么（超时被取消）
     * 什么都没有，由页面自己的查询兜底，不会出现"库是新的、最近新增是上一次的"这种拼接。
     */
    suspend fun prefetch(context: Context, container: AppContainer) {
        clear()
        val dao = container.mediaDatabase.mediaDao()
        val libs = runCatching { dao.libraries().first() }.getOrNull() ?: return

        // 扫描记录 → 最近新增：与 MediaLibraryScreen 的 recentPairs / recentCards 同一套口径
        val logs = runCatching { dao.scanLogs(40).first() }.getOrNull()
        val pairs = logs.orEmpty()
            .flatMap { log -> log.newKeyList.map { it to log.at } }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .map { (key, ats) -> key to (ats.maxOrNull() ?: 0L) }
            .sortedByDescending { it.second }
            .take(24)
        val cards = if (pairs.isEmpty()) {
            emptyList()
        } else {
            val byKey = runCatching { dao.movieCardsByKeys(pairs.map { it.first }) }
                .getOrDefault(emptyList())
                .associateBy { it.mediaKey }
            pairs.mapNotNull { byKey[it.first] }
        }

        // 观影历史（继续观看那排从它过滤出来）
        val history = runCatching { dao.watchHistoryRows(60).first() }.getOrNull()

        // 背景图：与页面同一个来源（已落盘的 fanart 里第一张）+ 同一套 128px 降采样
        val backdropModel = runCatching { loadHomeBackdrop(container, libs) }.getOrNull()

        // 库封面 / 部数：复用页面同一套排布算法算每张卡要几张封面，只备首屏最可能看到的几个库
        val coverAdds = HashMap<LibraryFaceKey, List<String>>()
        val countAdds = HashMap<LibraryFaceKey, Int>()
        runCatching {
            val widthDp = context.resources.configuration.screenWidthDp
            val compact = widthDp < 600
            val cardSizes = container.mediaPrefs.libraryCardSpans.first()
            val anyManual = libs.any { cardSizes[it.id] in 1..3 }
            val cols = when {
                compact -> 1
                anyManual && widthDp >= 860 -> 3
                else -> minOf(
                    when {
                        widthDp >= 1240 -> 3
                        widthDp >= 600 -> 2
                        else -> 1
                    },
                    libs.size.coerceAtLeast(1),
                )
            }
            val tiles = libraryTiles(libs.map { it.id }, cols, compact, cardSizes)
            val coversOf = tiles.associate { it.id to it.covers }
            // 页面每次重建时 wallTick 从 0 起，scanFinishedAt 是扫描器的持久时间戳 —— 与页面同 key
            val tick = 0
            val at = container.mediaScanner.progress.value.finishedAt
            val byId = libs.associateBy { it.id }
            for (lib in libs.take(PREFETCH_LIBS)) {
                val entity = byId[lib.id] ?: continue
                val countKey = LibraryFaceKey(lib.id, tick, at, 0)
                countAdds[countKey] = lib.rootPaths.sumOf { dao.movieCountIn(it) }
                val want = coversOf[lib.id] ?: 1
                val coverKey = LibraryFaceKey(lib.id, tick, at, want)
                val candidates = lib.rootPaths.flatMap { dao.posterSamplesInPath(it) }.distinct()
                val models = container.imageUrlResolver.cachedAmong(candidates, container.cacheDir, want)
                // 空结果不缓存（同 LibraryCover：下次海报落盘后要能补上）
                if (models.isNotEmpty()) coverAdds[coverKey] = models
            }
        }

        // 一次性发布（上面的 runCatching 会吞掉取消异常，这里补一刀：被取消时绝不回写，
        // 否则超时清掉的旧种子又会在页面已经起步之后被填回来）
        currentCoroutineContext().ensureActive()
        libraries = libs
        scanLogs = logs
        historyRows = history
        recentPairs = pairs
        recentCards = cards
        backdropLibs = libs
        backdrop = backdropModel
        covers.putAll(coverAdds)
        counts.putAll(countAdds)
    }

    private const val PREFETCH_LIBS = 6
}

/**
 * 首页背景图：从所有库的 fanart 候选里挑第一张**已落盘**的（零请求），再按 128px 降采样成小图
 * （GPU 双线性放大 = 等效磨砂，见 MediaLibraryScreen 里原来的注释）。
 *
 * 预取和页面本身共用这一份，两边的降采样规则不可能跑偏。
 */
internal suspend fun loadHomeBackdrop(container: AppContainer, libs: List<MediaLibraryEntity>): Any? {
    if (libs.isEmpty()) return null
    val dao = container.mediaDatabase.mediaDao()
    val codes = libs.flatMap { lib -> lib.rootPaths.flatMap { dao.backdropsInPath(it) } }
    val path = container.imageUrlResolver.cachedAmong(codes, container.cacheDir).firstOrNull() ?: return null
    // 降采样失败退回原路径，让 Coil 照常加载，页面不至于没了背景
    return withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 128) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
        }.getOrNull()
    } ?: path
}
