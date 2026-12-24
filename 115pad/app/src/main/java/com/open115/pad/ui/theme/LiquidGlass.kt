package com.open115.pad.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全屏覆盖编辑层（规则编辑器 / 自动清理规则页）的状态：
 * active 时由应用根布局把不透明液体背景铺满整屏（包括左侧导航栏下方），
 * 避免出现「内容区一块浅蓝背景 + 导航栏下还是壁纸」的割裂感。
 */
object OverlayBackdropState {
    private var depth by mutableStateOf(0)
    private var backdropColor by mutableStateOf<Color?>(null)
    val active: Boolean get() = depth > 0

    /** 覆盖层指定的整屏底色；null 时沿用当前主题页面底色 */
    val color: Color? get() = backdropColor

    fun enter(color: Color? = null) {
        if (depth == 0) backdropColor = color
        depth += 1
    }

    fun exit() {
        depth = (depth - 1).coerceAtLeast(0)
        if (depth == 0) backdropColor = null
    }
}

/**
 * Liquid Glass 基础款：半透明渐变玻璃 + 镜面高光 + 上下亮度不同的描边 + 柔和落影。
 *
 * 不依赖 API 31 的 RenderEffect，也不做实时背景模糊 —— 所有页面、所有 Android 版本都能用。
 * 颜色从当前调色板派生：明亮主题是白色玻璃，黑暗主题是深色玻璃。
 * 壁纸开启时沿用「卡片不透明度」设置，让透明度滑杆仍然有效。
 */
private data class LiquidGlassTone(
    val fillTop: Color,
    val fillBottom: Color,
    val sheen: Color,
    val borderHighlight: Color,
    val borderMid: Color,
    val borderEdge: Color,
    val shadowAmbient: Color,
    val shadowSpot: Color,
    val barTop: Color,
    val barBottom: Color,
    val barHighlight: Color,
)

@Composable
private fun liquidGlassTone(dense: Boolean): LiquidGlassTone {
    val palette = LocalAppPalette.current
    val dark = palette === DarkAppPalette
    val glass = LocalWallpaperGlass.current

    val fillTop: Color
    val fillBottom: Color
    if (dense) {
        // 对话框/底部抽屉必须近乎实底：壁纸和页面行都在它们下面，
        // 不能跟随卡片不透明度设置，否则底下的文字会透出来叠在一起
        if (dark) {
            fillTop = palette.card.copy(alpha = 0.985f)
            fillBottom = Color(0xFF25252C).copy(alpha = 0.97f)
        } else {
            fillTop = Color.White.copy(alpha = 0.985f)
            fillBottom = Color(0xFFF7F7FA).copy(alpha = 0.96f)
        }
    } else if (dark) {
        // 深色：靠低透明度白色把底下的极光晕染上来，过亮会破坏暗色沉浸感
        fillTop = Color.White.copy(alpha = 0.15f)
        fillBottom = Color.White.copy(alpha = 0.065f)
    } else if (glass.active) {
        // 壁纸模式：卡片不透明度由用户在设置里调
        val a = glass.cardAlpha.coerceIn(0f, 1f)
        fillTop = Color.White.copy(alpha = (a + 0.05f).coerceIn(0f, 0.98f))
        fillBottom = Color.White.copy(alpha = (a - 0.10f).coerceIn(0f, 0.98f))
    } else {
        fillTop = Color.White.copy(alpha = 0.88f)
        fillBottom = Color.White.copy(alpha = 0.70f)
    }

    return if (dark) {
        LiquidGlassTone(
            fillTop = fillTop,
            fillBottom = fillBottom,
            sheen = Color.White.copy(alpha = if (dense) 0.16f else 0.11f),
            borderHighlight = Color.White.copy(alpha = 0.34f),
            borderMid = Color.White.copy(alpha = 0.14f),
            borderEdge = Color.White.copy(alpha = 0.07f),
            shadowAmbient = palette.accent.copy(alpha = 0.22f),
            shadowSpot = palette.accent.copy(alpha = 0.34f),
            barTop = Color.White.copy(alpha = 0.08f),
            barBottom = Color.White.copy(alpha = 0.025f),
            barHighlight = Color.White.copy(alpha = 0.18f),
        )
    } else {
        LiquidGlassTone(
            fillTop = fillTop,
            fillBottom = fillBottom,
            sheen = Color.White.copy(alpha = 0.70f),
            borderHighlight = Color.White.copy(alpha = 0.96f),
            borderMid = Color.White.copy(alpha = 0.50f),
            borderEdge = Color(0x26000000),
            shadowAmbient = Color(0x10000000),
            shadowSpot = Color(0x22000000),
            barTop = Color.White.copy(alpha = 0.72f),
            barBottom = Color.White.copy(alpha = 0.48f),
            barHighlight = Color.White.copy(alpha = 0.95f),
        )
    }
}

/**
 * 给任意容器套一层基础液态玻璃。
 * [dense] 用于对话框/弹层这类浮在内容之上的表面，提高不透明度保证可读性；
 * [tint] 用于置顶、选中、拖拽落点这类需要叠一层强调色的状态。
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    elevation: Dp = 8.dp,
    dense: Boolean = false,
    tint: Color? = null,
): Modifier {
    val tone = liquidGlassTone(dense)
    // 黑暗模式下不画 elevation 阴影：玻璃本身是半透明的，Android 的阴影会透过卡片
    // 在下面显出一块更暗的矩形/暗斑；层级改用描边 + 顶部高光表达，更干净。
    val dark = LocalAppPalette.current === DarkAppPalette
    val borderBrush = Brush.linearGradient(
        colors = listOf(tone.borderHighlight, tone.borderMid, tone.borderEdge),
    )
    return this
        .shadow(
            elevation = if (dark) 0.dp else elevation,
            shape = shape,
            clip = false,
            ambientColor = tone.shadowAmbient,
            spotColor = tone.shadowSpot,
        )
        .clip(shape)
        .drawWithCache {
            val fill = Brush.verticalGradient(
                colors = listOf(tone.fillTop, tone.fillBottom),
            )
            val sheen = Brush.radialGradient(
                colors = listOf(tone.sheen, Color.Transparent),
                center = Offset(size.width * 0.12f, 0f),
                radius = maxOf(size.width, size.height) * 0.86f,
            )
            onDrawBehind {
                drawRect(fill)
                tint?.let { drawRect(it) }
                drawRect(sheen)
            }
        }
        .border(1.dp, borderBrush, shape)
}

/** 顶栏玻璃：横向铺满的薄玻璃 + 底部发丝高光，不改变顶栏布局与高度 */
@Composable
fun Modifier.liquidGlassBar(): Modifier {
    val tone = liquidGlassTone(dense = false)
    return drawWithCache {
        val fill = Brush.verticalGradient(listOf(tone.barTop, tone.barBottom))
        onDrawBehind {
            drawRect(fill)
            drawLine(
                color = tone.barHighlight,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1f,
            )
        }
    }
}

/** 顶栏文字/图标颜色：容器透明后内容仍跟当前主题走 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun liquidTopBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    navigationIconContentColor = AppColors.TextPrimary,
    titleContentColor = AppColors.TextPrimary,
    actionIconContentColor = AppColors.TextPrimary,
)

/**
 * 全局统一顶栏：与左侧悬浮导航栏同款的圆角玻璃面板，四周留出 10dp 缝隙。
 * 不再使用通栏矩形 + 底线，避免和圆角侧栏割裂。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val shape = RoundedCornerShape(AppRadius.lg)
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
    ) {
        TopAppBar(
            title = title,
            navigationIcon = navigationIcon,
            actions = actions,
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(shape, elevation = 14.dp),
            colors = liquidTopBarColors(),
        )
    }
}

/**
 * 全局液体背景：页面底色 + 三团很淡的彩色光晕。
 * 玻璃需要「底下有东西」才显得通透；没有壁纸时由它提供柔和的色彩流动，
 * 纯静态绘制、每帧零额外计算。
 */
@Composable
fun Modifier.liquidBackdrop(): Modifier {
    val palette = LocalAppPalette.current
    val dark = palette === DarkAppPalette
    val base = palette.bg
    val accent = palette.accent
    val cyan = if (dark) Color(0xFF64D2FF) else Color(0xFF32ADE6)
    val violet = Color(0xFFBF5AF2)
    return drawWithCache {
        val a1 = if (dark) 0.20f else 0.15f
        val a2 = if (dark) 0.13f else 0.12f
        val a3 = if (dark) 0.10f else 0.07f
        val glow1 = Brush.radialGradient(
            colors = listOf(accent.copy(alpha = a1), Color.Transparent),
            center = Offset(size.width * 0.10f, size.height * 0.02f),
            radius = size.width * 0.62f,
        )
        val glow2 = Brush.radialGradient(
            colors = listOf(cyan.copy(alpha = a2), Color.Transparent),
            center = Offset(size.width * 0.96f, size.height * 0.30f),
            radius = size.width * 0.56f,
        )
        val glow3 = Brush.radialGradient(
            colors = listOf(violet.copy(alpha = a3), Color.Transparent),
            center = Offset(size.width * 0.38f, size.height * 1.04f),
            radius = size.width * 0.65f,
        )
        onDrawBehind {
            drawRect(base)
            drawRect(glow1)
            drawRect(glow2)
            drawRect(glow3)
        }
    }
}
