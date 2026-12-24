package com.open115.pad.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.renderscript.Allocation
import android.renderscript.Element
import android.renderscript.RenderScript
import android.renderscript.ScriptIntrinsicBlur
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.transform.Transformation
import java.io.File
import kotlin.math.roundToInt

/**
 * 壁纸层：铺满应用最底层，明亮模式且有壁纸时由 MainActivity 挂载。
 *
 * - [blur] 0..1 → 模糊半径 = `blur * 24dp`，**离屏糊好再画**（Coil 变换 + RenderScript）：
 *   RenderScript 一次糊完存成位图，之后每帧只是**一次贴图**。
 *
 * ★ 为什么不用 API 31+ 的 `Modifier.blur`（RenderEffect）：那是**每帧重算**的整屏高斯模糊。
 *   实测这块平板（2560×1600）上，它让**每一页**的每帧都多花 8~9ms —— 海报墙/作品页/设置页
 *   全都一样，因为壁纸在窗口最底层，哪怕上面盖了一层不透明底色，HWUI 照样得把这一层画完。
 *   换成位图模糊后：GPU 帧时间 11~13ms → 3~4ms，滑动掉帧 70.8% → 12.3%（同一负载实测）。
 *   代价是换模糊档位要重新解一次图（只有设置页在动这个滑杆，可接受）。
 *
 * - [mask] 0..1 的白色蒙版压住壁纸，越高文字越可读；明亮模式专用。
 * - [stamp] "这一版壁纸"的标记（见 AppPrefs.wallpaperStamp）。**必须进 Coil 的缓存键**：
 *   裁切结果固定写同两个文件名，换图时路径不变，而 Coil 默认只按路径做键 ——
 *   不加它，换完壁纸画面上还是旧图（真机实测：要旋转屏幕才刷新）。
 */
@Composable
fun WallpaperLayer(uri: String, mask: Float, blur: Float, stamp: Long) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    // 壁纸按**半屏分辨率**糊：糊过的图放大两倍看不出差别，位图内存只要 1/4，
    // 而且 RenderScript 的 setRadius 硬上限是 25px —— 半分辨率下 25px 等效全屏 50px，
    // 正好够原来的 24dp（本机 54px）那个档位。
    val targetW = ((config.screenWidthDp * density.density) / 2f).toInt().coerceAtLeast(1)
    val targetH = ((config.screenHeightDp * density.density) / 2f).toInt().coerceAtLeast(1)
    val radius = (2.5f * blur * 12f * density.density - 1.5f).coerceIn(0f, 25f)
    // ★ 模糊档位必须进缓存键：Coil 的内存缓存键默认只认 [memoryCacheKey]，
    //   而"糊过的位图"和"没糊的原图"在它眼里是同一个键 —— 不区分的话换档（或从
    //   RenderEffect 那版升级上来）会直接命中旧的那张，壁纸看上去完全没糊。
    val blurKey = radius.roundToInt()
    // 壁纸形态三选一：横/竖两份裁切结果按当前屏幕方向取用（裁切流程产物）；
    // 旧版单文件路径兜底；外部 content URI 兜底
    val portrait = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_PORTRAIT
    val model: Any = when {
        !uri.startsWith("/") -> uri
        else -> {
            val land = File("${uri}_land.jpg")
            val port = File("${uri}_port.jpg")
            when {
                land.exists() && port.exists() -> if (portrait) port else land
                File(uri).exists() -> File(uri)
                land.exists() -> land
                port.exists() -> port
                else -> File(uri)
            }
        }
    }
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(model)
            .size(targetW, targetH)
            // 缓存键带上 [stamp]：同一路径换了内容也要重新解码（理由见函数注释）
            // 再带上 [blurKey]：糊/不糊、糊多重是三种不同的结果
            .memoryCacheKey("$model|$stamp|b$blurKey")
            .diskCacheKey("$model|$stamp")
            .transformations(
                if (radius >= 1f) listOf(WallpaperBlurTransformation(context, radius)) else emptyList(),
            )
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
        loading = { Box(Modifier.fillMaxSize().background(AppColors.Bg)) },
        error = { Box(Modifier.fillMaxSize().background(AppColors.Bg)) },
    )
    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = mask)))
}

/** RenderScript 高斯模糊（API 17+，31 起标记弃用但仍可用；半径上限 25f 是内核硬限制）。仅 API<31 的模糊路径 */
@Suppress("DEPRECATION")
private class WallpaperBlurTransformation(private val context: Context, private val radius: Float) : Transformation {

    /** 半径参与缓存键：不同模糊强度各自只算一次 */
    override val cacheKey: String = "wallpaper_blur_$radius"

    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val output = input.copy(Bitmap.Config.ARGB_8888, true)
        val rs = RenderScript.create(context)
        try {
            val inputAlloc = Allocation.createFromBitmap(rs, input)
            val outputAlloc = Allocation.createFromBitmap(rs, output)
            val script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs))
            script.setRadius(radius.coerceIn(0.1f, 25f))
            script.setInput(inputAlloc)
            script.forEach(outputAlloc)
            outputAlloc.copyTo(output)
        } finally {
            rs.destroy()
        }
        return output
    }
}
