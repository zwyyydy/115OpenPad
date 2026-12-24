package com.open115.pad.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.open115.pad.ui.theme.AppColors
import com.open115.pad.ui.theme.AppRadius
import com.open115.pad.ui.theme.liquidGlass

/**
 * 空态：柔和的圆形图标底 + 标题 + 一句说明（+ 可选操作）。
 * 比一行居中的灰字更像"这一页本来就长这样"，而不是渲染失败。
 *
 * 颜色走 [AppColors]，所以媒体库的深色路由里会自动变成深色版本。
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(AppColors.GraySoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = AppColors.TextTertiary, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = AppColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        hint?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
        action?.let {
            Spacer(Modifier.height(18.dp))
            it()
        }
    }
}

/**
 * 骨架屏的扫光进度（0..1 **无限循环**）。
 *
 * 由骨架容器建一条、把同一个 [State] 传给下面每一块砖。
 * 早先是每块 [SkeletonBox] 各自 `rememberInfiniteTransition`：一屏骨架 = 24~36 条独立动画，
 * 每帧 36 次 lambda 求值 + 36 次梯度重建，动画相位还各不相同（看着像一堆碎块在乱闪）。
 * 现在全屏共用一条：一帧只推一次值，所有砖块同步扫光，观感也更像"一整屏在加载"。
 */
@Composable
fun rememberSkeletonShimmer(): State<Float> {
    val transition = rememberInfiniteTransition(label = "skeleton")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "skeletonX",
    )
}

/**
 * 一块会呼吸的骨架砖：底色 + 一道横扫的高光，明暗两套调色板都能用。
 *
 * [shimmer] **必填**：由骨架容器建一条（见 [rememberSkeletonShimmer]）再传给每一块砖。
 * 不给默认值是有意的 —— 一屏几十块各建一条无限动画正是要避免的写法（旧实现的坑），
 * 让编译器替我们把住这道门比注释可靠。
 *
 * 高光走 [Modifier.drawWithCache] + 绘制期读值：位移变化只触发**重绘**、不触发重组，
 * 渐变带也只在尺寸变化时重建一次。
 */
@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(AppRadius.sm),
    shimmer: State<Float>,
) {
    // 三级文字色压到 16%：浅色底上是稍深的一道，深色底上是稍亮的一道
    val highlight = AppColors.TextTertiary.copy(alpha = 0.16f)
    Box(
        modifier
            .clip(shape)
            .background(AppColors.GraySoft)
            .drawWithCache {
                // 高光带固定（与改造前同一组坐标，视觉不变），位移交给 canvas 变换 ——
                // 这样每帧只做一次平移，不再重建 Brush、也不再重组
                val band = Brush.linearGradient(
                    colors = listOf(Color.Transparent, highlight, Color.Transparent),
                    start = Offset.Zero,
                    end = Offset(420f, 420f),
                )
                onDrawBehind {
                    // 0..1 映射回原来的 -500..1500 px 位移
                    translate(left = shimmer.value * 2000f - 500f) {
                        drawRect(band)
                    }
                }
            },
    )
}

/**
 * 文件列表的加载骨架：和真实行同高同圆角，数据一到就"原地长出文字"，
 * 不会先从一张居中的转圈图跳到一屏卡片。
 */
@Composable
fun FileListSkeleton(rows: Int = 8, modifier: Modifier = Modifier) {
    // 一整屏骨架共用一条扫光（见 rememberSkeletonShimmer）
    val shimmer = rememberSkeletonShimmer()
    Column(
        modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(rows) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(16.dp), elevation = 4.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBox(Modifier.size(44.dp), RoundedCornerShape(AppRadius.sm), shimmer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.42f).height(14.dp), shimmer = shimmer)
                    Spacer(Modifier.height(9.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.24f).height(11.dp), shimmer = shimmer)
                }
            }
        }
    }
}

/** 海报网格的加载骨架：2:3 的砖 + 两行标题，和真实卡片同尺寸 */
@Composable
fun PosterGridSkeleton(
    compact: Boolean,
    modifier: Modifier = Modifier,
    count: Int = 12,
) {
    // 与 FileListSkeleton 同理：整屏（含懒加载出来的新卡）共用一条扫光
    val shimmer = rememberSkeletonShimmer()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (compact) 110.dp else 130.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = false,
    ) {
        items(count) {
            Column {
                SkeletonBox(
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                    RoundedCornerShape(AppRadius.md),
                    shimmer,
                )
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.85f).height(12.dp), RoundedCornerShape(4.dp), shimmer)
                Spacer(Modifier.height(5.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.45f).height(10.dp), RoundedCornerShape(4.dp), shimmer)
            }
        }
    }
}
