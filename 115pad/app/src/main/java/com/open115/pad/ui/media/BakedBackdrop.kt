package com.open115.pad.ui.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.open115.pad.App115
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * 整屏背景幕：把「剧照 + 下沿渐隐 + 压暗渐变」**烘焙成一张不透明位图**，每帧只画一次。
 * * ★ 为什么不用「图 + 渐变叠上去」的分层画法（原先的做法）：
 *   那在 GPU 上是 3~4 个整屏 pass —— 剧照（带 Offscreen 的 DstIn 渐隐，两趟）+ 压暗渐变一趟，
 *   每趟都要把 2560×1600（410 万像素）重新混合一遍。实测这块平板上一个整屏混合 pass 就要
 *   2~3ms，光背景就吃掉 8~10ms，而滚动一帧的预算只有 16.7ms（见 PAD_SIGNAL 的帧数据）。
 *   烘焙之后每帧只剩**一次不透明贴图**（不透明填充率是不混合的好几倍），背景成本降到 ~2ms，
 *   省下的预算全部留给滚动的卡片。
 *
 * ★ 烘焙在**半分辨率**上做：填充成本只跟**目标像素**有关（贴图放大照样填满整屏），
 *   所以半分辨率不增加任何绘制开销，内存却只要 1/4。背景本来就压了 55%~80% 的黑，
 *   放大带来的轻微柔化反而更耐看。
 *
 * ★ 渐隐（原 [com.open115.pad.ui.components.dissolve]）用软件 Canvas 的 DstIn 实现：
 *   先把底图下沿的 alpha 推到 0，再用 DstOver 垫回底色 —— 成品仍是**完全不透明**的，
 *   这是它能一笔画完的前提。
 */
@Composable
fun BakedBackdrop(
    /** 剧照的 pick_code；null / 加载失败时只烘焙底色 + 压暗渐变 */
    pickCode: String?,
    /** 底色（渐隐溶进去的那层） */
    baseColor: Color,
    /** 压暗渐变：位置比例 → 颜色，覆盖整屏 */
    overlay: List<Pair<Float, Color>>,
    modifier: Modifier = Modifier,
    /** 从整屏高度的这个比例开始把剧照自身 alpha 推到 0 */
    dissolveFrom: Float = 0.45f,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as App115).container
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    // 目标像素的一半（至少 1px，避免 0 尺寸的位图）
    val w = remember(config.screenWidthDp, config.screenHeightDp, density.density) {
        ((config.screenWidthDp * density.density) / 2f).toInt().coerceAtLeast(1)
    }
    val h = remember(config.screenWidthDp, config.screenHeightDp, density.density) {
        ((config.screenHeightDp * density.density) / 2f).toInt().coerceAtLeast(1)
    }

    val baked by produceState<ImageBitmap?>(initialValue = null, pickCode, baseColor, overlay, dissolveFrom, w, h) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                bakeBackdrop(
                    context = context,
                    model = container.imageUrlResolver.posterFor(pickCode, container.cacheDir),
                    baseColor = baseColor.toArgb(),
                    overlay = overlay,
                    dissolveFrom = dissolveFrom,
                    width = w,
                    height = h,
                ).asImageBitmap()
            }.getOrNull()
        }
    }

    val ready = baked
    if (ready != null) {
        Image(
            bitmap = ready,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = modifier,
        )
    } else {
        // 烘焙还没完成（首帧/换图那几十毫秒）：先铺底色，别让屏幕上出现空洞
        Box(modifier.background(baseColor))
    }
}

/**
 * 海报墙的压暗档位（与切成位图之前的分层画法逐档一致）。
 *
 * ★ 必须是顶层 val：`List` 的身份进 [BakedBackdrop] 的 `produceState` key，
 *   每次重组临时拼一个新 list 会让烘焙反复重跑（背景一直闪）。
 */
val WallBackdropDim: List<Pair<Float, Color>> = listOf(
    0.00f to Color.Black.copy(alpha = 0.62f),
    0.45f to Color.Black.copy(alpha = 0.55f),
    1.00f to Color.Black.copy(alpha = 0.80f),
)

/** 作品页的压暗档位（下沿比海报墙浅一点，原本就是这样） */
val WorksBackdropDim: List<Pair<Float, Color>> = listOf(
    0.00f to Color.Black.copy(alpha = 0.62f),
    0.45f to Color.Black.copy(alpha = 0.55f),
    1.00f to Color.Black.copy(alpha = 0.72f),
)

/** 在软件 Canvas 上把三层合成一张不透明位图。见 [BakedBackdrop] 的说明。 */
private suspend fun bakeBackdrop(
    context: Context,
    model: Any?,
    baseColor: Int,
    overlay: List<Pair<Float, Color>>,
    dissolveFrom: Float,
    width: Int,
    height: Int,
): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(baseColor)

    val source = if (model != null) loadBitmap(context, model, width, height) else null
    if (source != null) {
        val src = centerCropRect(source.width, source.height, width, height)
        canvas.drawBitmap(source, src, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        if (!source.isRecycled) source.recycle()
        // 下沿：把图自己的 alpha 推到 0（不是盖一层渐变 —— 那会留一块比周围略深的矩形）
        val fade = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, height * dissolveFrom.coerceIn(0f, 1f), 0f, height.toFloat(),
                0xFFFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fade)
        // 渐隐掉的那片再垫回底色 —— 成品因此是**不透明**的，GPU 走不透明填充的快路
        canvas.drawColor(baseColor, PorterDuff.Mode.DST_OVER)
    }

    // 压暗：深色卡片 + 浅色文字压在亮剧照上，不压暗卡片边界和标题会一起糊掉
    if (overlay.isNotEmpty()) {
        val stops = overlay.map { it.first }.toFloatArray()
        val colors = overlay.map { it.second.toArgb() }.toIntArray()
        val dim = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height.toFloat(), colors, stops, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
    }
    return out
}

/** 用应用里同一份 ImageLoader（带鉴权链）解一张软件位图。 */
private suspend fun loadBitmap(context: Context, model: Any, width: Int, height: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(context)
                .data(model)
                // ☠ 硬件位图读不到像素（getPixels/Canvas 直接抛），必须关掉
                .allowHardware(false)
                .size(width, height)
                .build()
            val drawable = (context.imageLoader.execute(request) as? SuccessResult)?.drawable
            (drawable as? BitmapDrawable)?.bitmap
        }.getOrNull()
    }

/** ContentScale.Crop 的源矩形：取中间那块与目标同比例的最大区域。 */
private fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
    if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return Rect(0, 0, srcW, srcH)
    val scale = max(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
    val w = (dstW / scale).toInt().coerceIn(1, srcW)
    val h = (dstH / scale).toInt().coerceIn(1, srcH)
    val left = ((srcW - w) / 2).coerceAtLeast(0)
    val top = ((srcH - h) / 2).coerceAtLeast(0)
    return Rect(left, top, left + w, top + h)
}
