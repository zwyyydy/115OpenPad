package com.open115.tv.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator
import java.util.Locale

private const val MB = 1024 * 1024

/** 排障日志：adb logcat -s TvPlayerMem */
private const val TAG = "TvPlayerMem"

/**
 * 电视端缓冲预算与自适应 LoadControl。
 *
 * 从 115pad 的 `PlayerMemory.kt` 移植（去掉播放页才需要的图片缓存清理）。
 * 电视端此前是写死 192MB + 固定 30 秒后退缓冲 + 字节满即停：高码率原盘下
 * 30 秒后退缓冲单独就能吃掉几百 MB，前向缓冲被饿死，表现成"播放追上缓冲边缘
 * 才补一小段"的锯齿式卡顿。而且 TV 的 Manifest 没开 largeHeap，192MB 本身
 * 就逼近默认堆上限，有 OOM 风险。
 *
 * 现在按堆大小 + 片源真实码率一起算：
 *  - 预算 = maxMemory / 6，夹在 48~96MB；
 *  - 目标字节 = 码率 × 75 秒，夹在 24MB ~ 预算；
 *  - 后退缓冲按"预算的 30%"折算秒数（3~30 秒），高码率自动缩到几秒。
 */
internal object TvPlayerMemory {

    private const val MIN_BUDGET_BYTES = 48 * MB
    private const val MAX_BUDGET_BYTES = 96 * MB

    /** 码率够低时按 75 秒备料 */
    private const val TARGET_SECONDS = 75L

    /** 再小的片源也别把预算压到 24MB 以下（音频轨、容器索引占同一块分配器） */
    private const val MIN_TARGET_BYTES = 24 * MB

    /** 后退缓冲秒数范围：高码率缩到 3 秒，低码率保留 30 秒 */
    private const val MIN_BACK_BUFFER_US = 3_000_000L
    private const val MAX_BACK_BUFFER_US = 30_000_000L

    /** TV 没有 largeHeap，堆通常 128~256MB：/6 后会落到 48MB 下限 */
    fun budgetBytes(): Int {
        val maxHeap = Runtime.getRuntime().maxMemory()
        return (maxHeap / 6).coerceIn(MIN_BUDGET_BYTES.toLong(), MAX_BUDGET_BYTES.toLong()).toInt()
    }

    /** 目标缓冲字节：`码率 × 75 秒`，夹在 [MIN_TARGET_BYTES] 与预算之间 */
    internal fun targetBufferBytes(bitrateBps: Int, budgetBytes: Int): Int {
        if (bitrateBps <= 0) return budgetBytes
        val bytes = bitrateBps.toLong() * TARGET_SECONDS / 8
        return bytes.coerceIn(MIN_TARGET_BYTES.toLong(), budgetBytes.toLong()).toInt()
    }

    /**
     * 后退缓冲时长：预算的 30% 能装多少秒就留多少秒。
     * 4K 100Mbps 的 30 秒是 375MB，比整个预算还大 —— 固定 30 秒会把前向缓冲饿死。
     */
    internal fun backBufferUs(bitrateBps: Int, budgetBytes: Int): Long {
        // 码率未知时不敢留满 30 秒：10 秒是折中，低码率少一点回退手感，高码率不至于卡死
        if (bitrateBps <= 0) return 10_000_000L
        val share = budgetBytes.toLong() * 3 / 10
        val us = share * 8 * 1_000_000 / bitrateBps
        return us.coerceIn(MIN_BACK_BUFFER_US, MAX_BACK_BUFFER_US)
    }

    /** 码率未知时按分辨率估（4K30≈30Mbps、1080p30≈7.5Mbps），估高只是少备几秒 */
    internal fun estimateBitrate(width: Int, height: Int, frameRate: Float): Int {
        if (width <= 0 || height <= 0) return 20_000_000
        val fps = if (frameRate.isFinite() && frameRate in 1f..240f) frameRate else 30f
        val bps = width.toLong() * height.toLong() * fps * 0.12f
        return bps.toLong().coerceIn(1_000_000L, 150_000_000L).toInt()
    }

    fun formatDesc(format: Format?): String {
        if (format == null) return "格式未知"
        val size = if (format.width > 0 && format.height > 0) {
            "${format.width}x${format.height}"
        } else {
            "分辨率未知"
        }
        val codec = format.codecs ?: format.sampleMimeType ?: "编码未知"
        val rate = format.bitrate.takeIf { it > 0 }
            ?.let { String.format(Locale.US, "%.1fMbps", it / 1_000_000f) }
            ?: "码率未知"
        return "$size $codec $rate"
    }

    fun log(label: String, extra: String = "") {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / MB
        val maxMb = rt.maxMemory() / MB
        val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / MB
        Log.i(
            TAG,
            "$label | 堆 ${usedMb}/${maxMb}MB native ${nativeMb}MB" +
                " | 缓冲预算 ${budgetBytes() / MB}MB $extra",
        )
    }
}

/**
 * 自适应 LoadControl：每次选轨时按真实 [Format] 算目标字节与后退缓冲。
 *
 * ⚠️ 构造必须传 [C.LENGTH_UNSET]（不是 byteBudget）：media3 的 onTracksSelected
 * 只在 overwrite == LENGTH_UNSET 时才调用 calculateTargetBufferBytes；传具体数字会
 * 把按轨计算整个旁路掉，又回到"写死上限"的老路。
 *
 * @param byteBudget 本播放器最多能占的样本字节数（见 [TvPlayerMemory.budgetBytes]）
 * @param backBufferMs 低码率下的后退缓冲时长；高码率会被 [getBackBufferDurationUs] 自动缩短
 */
internal class TvAdaptiveLoadControl(
    private val byteBudget: Int = TvPlayerMemory.budgetBytes(),
    minBufferMs: Int = DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
    maxBufferMs: Int = 90_000,
    playbackMs: Int = 1_200,
    rebufferMs: Int = 3_000,
    backBufferMs: Int = 30_000,
) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    minBufferMs,
    maxBufferMs,
    playbackMs,
    rebufferMs,
    C.LENGTH_UNSET,
    /* prioritizeTimeOverSizeThresholds = */ false,
    backBufferMs,
    /* retainBackBufferFromKeyframe = */ true,
) {

    /** 当前选中的视频码率（bps，0 = 还没选轨） */
    @Volatile
    private var videoBitrate = 0

    override fun calculateTargetBufferBytes(
        renderers: Array<Renderer>,
        trackSelections: Array<ExoTrackSelection>,
    ): Int {
        var bitrate = 0
        var width = 0
        var height = 0
        for (i in renderers.indices) {
            if (renderers[i].trackType != C.TRACK_TYPE_VIDEO) continue
            // 用 selectedFormat 而不是 getFormat(0)：自适应轨里 index 0 未必是当前选中的
            val f = runCatching { trackSelections.getOrNull(i)?.selectedFormat }.getOrNull() ?: continue
            width = f.width
            height = f.height
            bitrate = f.bitrate.takeIf { it > 0 }
                ?: TvPlayerMemory.estimateBitrate(f.width, f.height, f.frameRate)
            break
        }
        videoBitrate = bitrate
        val target = TvPlayerMemory.targetBufferBytes(bitrate, byteBudget)
        Log.i(
            TAG,
            "缓冲预算 ${target / MB}MB/${byteBudget / MB}MB" +
                "（${width}x$height ${
                    if (bitrate > 0) "${bitrate / 1_000_000}Mbps" else "码率未知"
                }）" +
                " 后退缓冲 ${TvPlayerMemory.backBufferUs(bitrate, byteBudget) / 1000}ms",
        )
        return target
    }

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        TvPlayerMemory.backBufferUs(videoBitrate, byteBudget)
}
