package com.open115.pad.ui.files

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.open115.pad.ui.theme.AppColors
import com.open115.pad.ui.theme.liquidGlass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 文件数严格多于这个值才启用回顶/到底按钮；小目录没必要多一层浮层 */
internal const val SCROLL_EDGE_MIN_FILES = 100

/** 连续向同一端滑动几次后弹出对应按钮 */
internal const val SCROLL_EDGE_REQUIRED_SWIPES = 3

/** 计数窗口：只把这段时间内的多次同向滑动算作同一轮 */
internal const val SCROLL_EDGE_SWIPE_WINDOW_MS = 5_000L

/** 视口首项没变时，至少滚过这么多距离才算一次有效滑动（避免手指轻碰误计数） */
internal const val SCROLL_EDGE_MIN_DRAG_DP = 24f

/**
 * 点「到底」时单次最多自动补拉几页。类型筛选下 115 一页可能只回 200 条，2500 条的目录就要 13 页；
 * 5000 条以内给到 32 页，一次点按就能到真底部；更大的目录按 [BOTTOM_AUTO_LOAD_LARGE_PAGES] 分段拉，
 * 拉完一段后按钮保持可见，再点继续，既不把用户卡太久，也不给服务端无限续拉。
 */
private const val BOTTOM_AUTO_LOAD_MAX_PAGES = 32

/** 超大目录（超过 [BOTTOM_AUTO_LOAD_LARGE_FOLDER] 条）单次循环里主动补拉的页数预算（滚到末尾时列表自身还可能触发补拉） */
private const val BOTTOM_AUTO_LOAD_LARGE_PAGES = 8

/** 超过这个条数按分段补拉，避免 2 万条的目录一次点按要等几十秒 */
private const val BOTTOM_AUTO_LOAD_LARGE_FOLDER = 5_000L

/** 等下一页最多等多久；超时就停在已加载的末尾，不把用户卡在等待里 */
private const val BOTTOM_LOAD_WAIT_MS = 12_000L

/** 只有长列表才需要快速回顶/到底（用户口径：多于 100 个） */
internal fun shouldOfferScrollEdgeButtons(itemCount: Int): Boolean =
    itemCount > SCROLL_EDGE_MIN_FILES

/** 列表/网格当前视口锚点：首项下标 + 首项内部偏移。两种视图共用同一套判定 */
internal data class ScrollAnchor(
    val itemIndex: Int,
    val offsetPx: Int,
) {
    val isAtTop: Boolean get() = itemIndex == 0 && offsetPx <= 0

    /**
     * 从 [start] 到当前锚点，是否确实向顶部滚了一段。
     * 首项下标变小（跨过条目）直接算；仍停在同一项时看偏移回落是否达到 [minOffsetPx]。
     */
    fun movedTowardTopFrom(start: ScrollAnchor, minOffsetPx: Int): Boolean {
        if (itemIndex != start.itemIndex) return itemIndex < start.itemIndex
        val delta = start.offsetPx - offsetPx
        return delta >= minOffsetPx.coerceAtLeast(1)
    }

    /** 与 [movedTowardTopFrom] 对称：向列表末尾滚动的净位移判定 */
    fun movedTowardBottomFrom(start: ScrollAnchor, minOffsetPx: Int): Boolean {
        if (itemIndex != start.itemIndex) return itemIndex > start.itemIndex
        val delta = offsetPx - start.offsetPx
        return delta >= minOffsetPx.coerceAtLeast(1)
    }
}

/** 当前视口快照：锚点管方向与是否到顶；[atBottom] 指整个目录的真底部（全部页已加载且列表滚不动了） */
internal data class ScrollViewport(
    val anchor: ScrollAnchor,
    val atBottom: Boolean,
) {
    val isAtTop: Boolean get() = anchor.isAtTop
}

/**
 * 「多次向顶部 / 底部滑动 → 弹出回顶火箭 / 到底按钮」的纯逻辑状态机。
 *
 * 一次 [onTopSwipe] / [onBottomSwipe] 对应一次手指拖动（DragInteraction.Start → Stop/Cancel）：
 * 两个方向各自在 [windowMs] 内累计，互不干扰；到顶只清回顶状态，到底只清到底状态，
 * 换目录或切视图时 [reset] 两边一起清空。
 */
internal class ScrollEdgeJumpDetector(
    private val requiredSwipes: Int = SCROLL_EDGE_REQUIRED_SWIPES,
    private val windowMs: Long = SCROLL_EDGE_SWIPE_WINDOW_MS,
) {
    private val topSwipes = ArrayDeque<Long>()
    private val bottomSwipes = ArrayDeque<Long>()

    var topVisible: Boolean = false
        private set

    var bottomVisible: Boolean = false
        private set

    fun onTopSwipe(nowMs: Long): Boolean = record(topSwipes, nowMs, top = true)

    fun onBottomSwipe(nowMs: Long): Boolean = record(bottomSwipes, nowMs, top = false)

    /** 已到顶部（或刚从顶部跳走）：回顶按钮与计数清零，到底按钮不受影响 */
    fun clearTop() {
        topSwipes.clear()
        topVisible = false
    }

    /** 已到底部（或刚向底部跳走）：到底按钮与计数清零，回顶按钮不受影响 */
    fun clearBottom() {
        bottomSwipes.clear()
        bottomVisible = false
    }

    fun reset() {
        clearTop()
        clearBottom()
    }

    private fun record(queue: ArrayDeque<Long>, nowMs: Long, top: Boolean): Boolean {
        while (queue.isNotEmpty() && nowMs - queue.first() > windowMs) {
            queue.removeFirst()
        }
        queue.addLast(nowMs)
        if (queue.size >= requiredSwipes) {
            if (top) topVisible = true else bottomVisible = true
        }
        return if (top) topVisible else bottomVisible
    }
}

private val edgeJumpEnter: EnterTransition =
    fadeIn(tween(180)) +
        scaleIn(
            initialScale = 0.55f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
        )

private val edgeJumpExit: ExitTransition =
    fadeOut(tween(120)) + scaleOut(targetScale = 0.72f, animationSpec = tween(120))

/**
 * 大目录里的悬浮快捷按钮：文件数 > [SCROLL_EDGE_MIN_FILES] 时，
 * 5 秒内连续 3 次向顶部滑动弹出「小火箭」（回顶），连续 3 次向底部滑动弹出「到底」按钮。
 * 两个按钮同列靠右下角，都在时回顶在上、到底在下；到顶/到底各自自动收起并清空计数，
 * 换目录或切换列表/网格视图两边一起复位。
 *
 * 判定挂在 LazyListState / LazyGridState 的 interactionSource 上，只认用户手指拖动：
 * 程序化滚动、返回上级恢复位置、画廊联动都不会误触发。
 *
 * 点到底时若目录还有未加载的分页，会先滚到当前已加载末尾、逐页补拉再滚到新末尾，
 * 保证按钮到的是这个目录真正的底部，而不是第一页的末尾。
 */
@Composable
internal fun ScrollEdgeJumpButtons(
    itemCount: Int,
    loadedCount: Int,
    totalCount: Long,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
    viewMode: Int,
    displayKey: String?,
    listState: LazyListState?,
    gridState: LazyGridState?,
    modifier: Modifier = Modifier,
) {
    val enabled = shouldOfferScrollEdgeButtons(itemCount)
    var topVisible by remember(displayKey, viewMode) { mutableStateOf(false) }
    var bottomVisible by remember(displayKey, viewMode) { mutableStateOf(false) }
    val detector = remember(displayKey, viewMode) { ScrollEdgeJumpDetector() }
    val scope = rememberCoroutineScope()
    val minOffsetPx = with(LocalDensity.current) { SCROLL_EDGE_MIN_DRAG_DP.dp.toPx().toInt() }

    // 点「到底」的协程要跨多次重组等待分页：这些值必须是当前最新值，不能吃点按瞬间的快照
    val latestItemCount by rememberUpdatedState(itemCount)
    val latestLoadedCount by rememberUpdatedState(loadedCount)
    val latestTotalCount by rememberUpdatedState(totalCount)
    val latestLoadingMore by rememberUpdatedState(loadingMore)
    val latestOnLoadMore by rememberUpdatedState(onLoadMore)
    val latestDisplayKey by rememberUpdatedState(displayKey)

    // 计数只跟当前显示的那一个视图走：另一个视图的 interactionSource 没挂在界面上，不参与。
    LaunchedEffect(listState, gridState, viewMode, displayKey, enabled, minOffsetPx) {
        detector.reset()
        topVisible = false
        bottomVisible = false
        if (!enabled) return@LaunchedEffect

        val useGrid = viewMode != 0
        val readViewport: () -> ScrollViewport = if (useGrid) {
            val state = gridState ?: return@LaunchedEffect
            ({
                ScrollViewport(
                    anchor = ScrollAnchor(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset),
                    // 已加载部分滚到底 ≠ 整个目录到底：还有分页时不算到底，按钮不能提前收起
                    atBottom = !state.canScrollForward &&
                        latestTotalCount > 0 &&
                        latestLoadedCount.toLong() >= latestTotalCount,
                )
            })
        } else {
            val state = listState ?: return@LaunchedEffect
            ({
                ScrollViewport(
                    anchor = ScrollAnchor(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset),
                    atBottom = !state.canScrollForward &&
                        latestTotalCount > 0 &&
                        latestLoadedCount.toLong() >= latestTotalCount,
                )
            })
        }
        val interactions = if (useGrid) gridState?.interactionSource else listState?.interactionSource
        if (interactions == null) return@LaunchedEffect

        coroutineScope {
            // ① 用户拖动：Start 记起点，Stop/Cancel 看净位移，方向对就记一次。
            launch {
                var dragStart: ScrollAnchor? = null
                interactions.interactions.collect { interaction ->
                    when (interaction) {
                        is DragInteraction.Start -> dragStart = readViewport().anchor
                        is DragInteraction.Stop, is DragInteraction.Cancel -> {
                            val start = dragStart ?: return@collect
                            dragStart = null
                            val end = readViewport()
                            when {
                                end.isAtTop -> {
                                    detector.clearTop()
                                    topVisible = false
                                }
                                end.atBottom -> {
                                    detector.clearBottom()
                                    bottomVisible = false
                                }
                                end.anchor.movedTowardTopFrom(start, minOffsetPx) &&
                                    detector.onTopSwipe(SystemClock.uptimeMillis()) -> {
                                    topVisible = true
                                }
                                end.anchor.movedTowardBottomFrom(start, minOffsetPx) &&
                                    detector.onBottomSwipe(SystemClock.uptimeMillis()) -> {
                                    bottomVisible = true
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
            // ② 视口到顶/到底（包括惯性滑到头）：各自收起并清空该方向计数。
            launch {
                snapshotFlow { readViewport() }.collect { viewport ->
                    if (viewport.isAtTop) {
                        detector.clearTop()
                        topVisible = false
                    }
                    if (viewport.atBottom) {
                        detector.clearBottom()
                        bottomVisible = false
                    }
                }
            }
        }
    }

    Column(
        // 两个按钮都在时高度从 48dp 变到 106dp：内容尺寸做动画，靠下的按钮不动、上面的火箭平滑让位
        modifier = modifier.animateContentSize(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedVisibility(
            visible = topVisible && enabled,
            enter = edgeJumpEnter,
            exit = edgeJumpExit,
        ) {
            EdgeJumpButton(
                icon = Icons.Outlined.RocketLaunch,
                contentDescription = "回到顶部",
            ) {
                topVisible = false
                detector.clearTop()
                val g = gridState
                val l = listState
                val gridMode = viewMode != 0
                scope.launch {
                    try {
                        if (gridMode && g != null) g.animateScrollToItem(0)
                        else l?.animateScrollToItem(0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // 列表已离开组合（切目录/空态）时动画会被取消或找不到状态，无需处理
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = bottomVisible && enabled,
            enter = edgeJumpEnter,
            exit = edgeJumpExit,
        ) {
            EdgeJumpButton(
                icon = Icons.Outlined.VerticalAlignBottom,
                contentDescription = "跳到底部",
            ) {
                bottomVisible = false
                detector.clearBottom()
                val g = gridState
                val l = listState
                val gridMode = viewMode != 0
                val jumpKey = displayKey
                scope.launch {
                    try {
                        suspend fun scrollToLoadedEnd() {
                            val last = latestItemCount - 1
                            if (last <= 0) return
                            if (gridMode && g != null) g.animateScrollToItem(last)
                            else l?.animateScrollToItem(last)
                        }

                        var pages = 0
                        while (true) {
                            if (latestDisplayKey != jumpKey) break
                            // 先滚到当前已加载的末尾：单页目录到此就是真底部，分页目录也能立刻看到响应
                            scrollToLoadedEnd()
                            val pageBudget =
                                if (latestTotalCount > BOTTOM_AUTO_LOAD_LARGE_FOLDER) BOTTOM_AUTO_LOAD_LARGE_PAGES
                                else BOTTOM_AUTO_LOAD_MAX_PAGES
                            if (pages >= pageBudget ||
                                latestLoadedCount.toLong() >= latestTotalCount ||
                                latestDisplayKey != jumpKey
                            ) {
                                break
                            }

                            val before = latestLoadedCount
                            if (!latestLoadingMore) latestOnLoadMore()
                            var sawLoading = latestLoadingMore
                            val waited = withTimeoutOrNull(BOTTOM_LOAD_WAIT_MS) {
                                snapshotFlow { latestLoadingMore to latestLoadedCount }
                                    .first { (loading, loaded) ->
                                        if (loading) sawLoading = true
                                        loaded > before || (sawLoading && !loading)
                                    }
                                true
                            } ?: false
                            if (!waited || latestDisplayKey != jumpKey) break
                            if (latestLoadedCount <= before) break
                            pages++
                        }

                        // 动画期间恰好补完最后一页时，上面还停在旧末尾；这里补一次到最新末尾。
                        // 若是超大目录按分段上限停下（或某页超时/失败）仍没到真底部，把按钮亮回来：
                        // 此时还留在一页的末尾，再点一下继续补拉，而不是让按钮消失、用户只能继续手滑。
                        if (latestDisplayKey == jumpKey) {
                            scrollToLoadedEnd()
                            if (latestLoadedCount.toLong() < latestTotalCount) {
                                bottomVisible = true
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // 动画被用户手势打断 / 列表离开组合：尊重用户接管后的位置，不再强拉
                    }
                }
            }
        }
    }
}

@Composable
private fun EdgeJumpButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(48.dp)
            .liquidGlass(
                shape = CircleShape,
                elevation = 12.dp,
                tint = AppColors.Accent.copy(alpha = 0.14f),
            )
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = AppColors.AccentDeep,
            modifier = Modifier.size(26.dp),
        )
    }
}
