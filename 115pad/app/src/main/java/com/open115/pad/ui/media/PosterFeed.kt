package com.open115.pad.ui.media

import android.os.SystemClock
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.open115.pad.data.ImageUrlResolver
import com.open115.pad.data.media.MovieCard
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.abs

/**
 * 网格海报"按视口喂图"：**由页面统一发起网络，卡片只管等结果**。
 *
 * 三个老问题都出在"每张卡片自己取图"这件事上：
 *  ① 一屏二十张卡 = 二十次 `open/ufile/downurl`，而 115 接口有全局 300ms 间隔（见 AppPrefs）
 *     —— 一进页面就是六秒起步的排队；
 *  ② 滑走、用户再也没回头看的卡片也在排队，把**还看得见**的那几张挤到队尾；
 *  ③ 快速滑动时每一帧都在组合新卡片、每张都发请求，越滑越慢，正好和用户的动作对着干。
 *
 * 所以这里改成：视口（含前后各一行余量）里的图**批量解析一次直链**、限量并发落盘；
 * 卡片只等 [awaitTurn]。快速滑动期间一张都不发 —— 那时用户根本看不清，等滑停再补，
 * 体感是"停下来就齐了"，而不是"一直转圈、越滑越空"。
 *
 * 缓存命中不经过这里（卡片第一帧就同步拿到路径，见 ImageUrlResolver.posterPathNow），
 * 所以滚回看过的区域是**零等待、零请求**的。
 */
@Stable
class PosterFeed internal constructor(
    private val resolver: ImageUrlResolver,
    private val cacheDir: File,
    private val gridState: LazyGridState,
    /** 现在的网格数据（索引 → 海报 pickCode）。用 lambda 而不是 List：网格换数据时不必重建控制器 */
    private val cards: () -> List<MovieCard>,
) {

    /** 正在快速滑动：此时不发任何新请求 */
    private val flinging = MutableStateFlow(false)

    /** 预热触发（视口变化 / 滑停 / 开始滑动都算） */
    private val trigger = MutableStateFlow(0L)

    private fun kick() {
        trigger.value = trigger.value + 1
    }

    /**
     * 卡片取图前等一次。
     *
     * 1) 快速滑动期间一直等 —— 合成本为零，且滑走就随卡片一起被取消；
     * 2) 再等页面把这批的直链批量解析完（[ImageUrlResolver.awaitReady]），等超时就自己来：
     *    宁可多一次请求，也别让卡片一直空着。
     */
    suspend fun awaitTurn(pickCode: String?) {
        flinging.first { !it }
        // 缓存关掉时不走"落盘 + 预取"这条路（图交给 Coil 自己管），直接放行
        if (pickCode.isNullOrBlank() || !resolver.isPosterCacheEnabled()) return
        withTimeoutOrNull(READY_TIMEOUT_MS) { resolver.awaitReady(pickCode, cacheDir) }
    }

    internal suspend fun run() = coroutineScope {
        // ① 视口变了 → 记一次待办。
        //    按 100ms 采样，而不是盯着 layoutInfo 的每一次变化：滑动时 layoutInfo 每帧都变，
        //    snapshotFlow 会因此在 UI 线程上每帧重算一遍窗口（debug 包解释执行，这笔开销被放大
        //    好几倍）。视口预热本来也不需要帧级精度。
        launch {
            var last: List<String>? = null
            while (true) {
                delay(WINDOW_SAMPLE_MS)
                val now = windowCodes()
                if (now != last) {
                    last = now
                    kick()
                }
            }
        }
        // ② 采样滚动速度：快 = 现在发请求纯属浪费，还要和后面的可见图抢带宽
        launch {
            var lastPos = Float.NaN
            var lastAt = 0L
            while (true) {
                delay(SAMPLE_MS)
                val info = gridState.layoutInfo.visibleItemsInfo
                val first = info.firstOrNull() ?: continue
                val h = first.size.height.takeIf { it > 0 } ?: continue
                // 网格里索引按列跳（一行 N 个），所以换成"行坐标"再比：
                // 行 = index / 列数，行内再补上这一行滚出去多少（offset 为负）
                val cols = info.count { it.offset.y == first.offset.y }.coerceAtLeast(1)
                val pos = first.index.toFloat() / cols - first.offset.y.toFloat() / h
                val now = SystemClock.uptimeMillis()
                if (!lastPos.isNaN() && now > lastAt) {
                    val speed = abs(pos - lastPos) * 1000f / (now - lastAt)
                    val was = flinging.value
                    val nowFlinging = speed > FLING_ROWS_PER_SEC
                    flinging.value = nowFlinging
                    // 开始滑动：取消正在跑的预热；滑停：补一轮当前视口
                    if (was != nowFlinging) kick()
                }
                lastPos = pos
                lastAt = now
            }
        }
        // ③ 执行预热：新的触发会取消上一轮（collectLatest），滑走了的下载也就真的停了
        launch {
            trigger.collectLatest {
                if (flinging.value) return@collectLatest
                delay(SETTLE_MS)
                if (flinging.value) return@collectLatest
                resolver.warmPosters(windowCodes(), cacheDir) { flinging.value }
            }
        }
    }

    /** 视口（前后各留一段余量）里这些卡片的海报 */
    private fun windowCodes(): List<String> {
        val list = cards()
        if (list.isEmpty()) return emptyList()
        val info = gridState.layoutInfo.visibleItemsInfo
        if (info.isEmpty()) return emptyList()
        val from = (info.first().index - WINDOW_BEHIND).coerceAtLeast(0)
        val to = (info.last().index + WINDOW_AHEAD).coerceAtMost(list.lastIndex)
        if (from > to) return emptyList()
        return (from..to).mapNotNull { i -> list.getOrNull(i)?.posterPickCode?.takeIf { it.isNotBlank() } }
    }

    private companion object {
        /** 一次预热往后多看几张（不到一屏：滑过去自然会再触发） */
        const val WINDOW_AHEAD = 12

        /** 往前留几张：上下抖动时不至于反复重下 */
        const val WINDOW_BEHIND = 8

        /** 速度采样间隔 */
        const val SAMPLE_MS = 80L

        /** 视口采样间隔（预冷不追帧，只要"滑到哪儿了"） */
        const val WINDOW_SAMPLE_MS = 100L

        /**
         * 超过这个速度（行/秒）算"快速滑动"：正常翻看大约一行/秒以内，
         * 快速甩动一下就是好几行 —— 这个阈值既不会误判慢滑，也能拦住甩动。
         */
        const val FLING_ROWS_PER_SEC = 3.5f

        /** 视口稳定这么久之后才发请求：甩动的尾巴上不要开新的 */
        const val SETTLE_MS = 90L

        /** 等页面预取的上限；超时卡片自己取，免得空着等 */
        const val READY_TIMEOUT_MS = 1500L
    }
}

/**
 * 当前页面负责喂图时非 null（作品页/海报墙提供）。
 *
 * 用 CompositionLocal 而不是一路传参：卡片组件 [PosterCard] 在很多页面复用，
 * 只有网格类页面需要这套调度，其他页面（详情页/记录页）保持原来的即时取图行为。
 */
val LocalPosterFeed = compositionLocalOf<PosterFeed?> { null }

/**
 * 给网格页面铺上视口喂图（[gridState] 必须是这个网格自己的状态）。
 */
@Composable
fun PosterFeedProvider(
    gridState: LazyGridState,
    cards: List<MovieCard>,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as com.open115.pad.App115).container
    // 数据换了要能被视口采样看见，但重建控制器会把滚动速度采样一起清零
    val latestCards by rememberUpdatedState(cards)
    val feed = remember(gridState) {
        PosterFeed(
            resolver = container.imageUrlResolver,
            cacheDir = container.cacheDir,
            gridState = gridState,
            cards = { latestCards },
        )
    }
    LaunchedEffect(feed) { feed.run() }
    CompositionLocalProvider(LocalPosterFeed provides feed, content = content)
}
