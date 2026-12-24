package com.open115.pad.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.open115.pad.util.AppLog as Log
import java.util.Locale

private const val MB = 1024 * 1024

/** 排障日志：adb logcat -s PlayerMem */
private const val TAG = "PlayerMem"

/**
 * 播放器内存预算与诊断。
 *
 * 为什么需要它：ExoPlayer 的样本缓冲是**货真价实的 Java 堆字节数组**
 * （[DefaultAllocator] 里 `new byte[64KB]`，上限由 LoadControl 的 targetBufferBytes 决定）。
 * 早先这里写死 192MB —— 对 1080p 转码流（几 Mbps）没问题，但 4K 原盘动辄 40~100Mbps，
 * 十几秒就能把那 192MB 吃满；再叠加图片内存缓存（见 App115，占堆 40%）与 4K 解码器的
 * native 缓冲，堆就到底了。ART 在播放线程上抛出的是**预分配的 OutOfMemoryError**
 * （没有堆栈、也没有 message），落盘后就是一份"只有 thread 没有栈"的崩溃日志 ——
 * 用户看到的就是"播 4K 高码率有概率闪退"。
 *
 * 所以缓冲上限不再拍脑袋：**按堆大小 + 片源码率一起算**
 *  - 堆越小上限越低（`maxMemory / 6`，48~96MB）；
 *  - 码率越高，同样的字节只够更短的时长（4K 原盘约 7~15 秒，1080p 仍能到 75 秒）；
 *  - 后退缓冲按"预算的 30%"折算秒数，高码率下自动缩到几秒 ——
 *    否则 30 秒后退缓冲会把整个预算占满，前向缓冲一个字节都拿不到。
 */
internal object PlayerMemory {

    /** 缓冲预算的绝对下限/上限（堆再小也要给够起播，堆再大也不让它独吞） */
    private const val MIN_BUDGET_BYTES = 48 * MB
    private const val MAX_BUDGET_BYTES = 96 * MB

    /** 目标缓冲时长：码率够低时按 75 秒备料（原来的 90 秒在低码率下并没多出多少余量） */
    private const val TARGET_SECONDS = 75L

    /** 再小的片源也别把预算压到 24MB 以下（音频轨、容器索引也要占同一块分配器） */
    private const val MIN_TARGET_BYTES = 24 * MB

    /** 后退缓冲的秒数范围：高码率下缩到 3 秒，低码率仍保留 30 秒的"回退零等待" */
    private const val MIN_BACK_BUFFER_US = 3_000_000L
    private const val MAX_BACK_BUFFER_US = 30_000_000L

    /**
     * 本进程能拿来装样本缓冲的字节数。
     *
     * 取 `maxMemory / 6`：播放页同时还有 Compose、封面/剧照、字幕、截图（4K 截图一张 33MB）
     * 等开销，给样本缓冲的份额不能超过堆的 1/6，否则 4K 一开播就贴着上限跑。
     * 开了 `largeHeap`（见 AndroidManifest）后这个值会跟着涨，但仍被 96MB 封顶 ——
     * 多出来的堆要留给解码器和 UI，不是给缓冲的。
     */
    fun budgetBytes(): Int {
        val maxHeap = Runtime.getRuntime().maxMemory()
        return (maxHeap / 6).coerceIn(MIN_BUDGET_BYTES.toLong(), MAX_BUDGET_BYTES.toLong()).toInt()
    }

    /**
     * 目标缓冲字节数：`码率 × 75 秒`，夹在 [MIN_TARGET_BYTES] 与 [budgetBytes] 之间。
     *
     * 码率未知（原盘直链的容器常常不写 bitrate）时由 [estimateBitrate] 按分辨率估一个
     * 偏高的值 —— 估高了只是少备几秒，估低了才会把堆吃穿。
     */
    internal fun targetBufferBytes(bitrateBps: Int, budgetBytes: Int): Int {
        if (bitrateBps <= 0) return budgetBytes
        val bytes = bitrateBps.toLong() * TARGET_SECONDS / 8
        return bytes.coerceIn(MIN_TARGET_BYTES.toLong(), budgetBytes.toLong()).toInt()
    }

    /**
     * 后退缓冲时长：预算的 30% 能装多少秒就留多少秒（3~30 秒）。
     *
     * 为什么按字节折算而不是固定 30 秒：后退缓冲占的是**同一个**分配器，
     * 4K 100Mbps 的 30 秒是 375MB，比整个预算还大 —— 固定 30 秒会让前向缓冲饿死，
     * 表现成"播几秒就卡住不动"。
     */
    internal fun backBufferUs(bitrateBps: Int, budgetBytes: Int): Long {
        // 认不出码率时不敢留满 30 秒：万一它其实是 100Mbps 的原盘，30 秒就把预算吃光了。
        // 10 秒是个折中 —— 低码率下只少一点回退手感，高码率下不至于卡死。
        if (bitrateBps <= 0) return 10_000_000L
        val share = budgetBytes.toLong() * 3 / 10
        val us = share * 8 * 1_000_000 / bitrateBps
        return us.coerceIn(MIN_BACK_BUFFER_US, MAX_BACK_BUFFER_US)
    }

    /**
     * 码率未知时按分辨率估：每像素每帧约 0.12 bit
     * （4K30 ≈ 30Mbps、4K60 ≈ 60Mbps、1080p30 ≈ 7.5Mbps）。
     * 115 的转码档直接带真实码率，用不到这个估计；它只服务原盘/原画这种直链文件。
     */
    internal fun estimateBitrate(width: Int, height: Int, frameRate: Float): Int {
        if (width <= 0 || height <= 0) return 20_000_000
        val fps = if (frameRate.isFinite() && frameRate in 1f..240f) frameRate else 30f
        val bps = width.toLong() * height.toLong() * fps * 0.12f
        return bps.toLong().coerceIn(1_000_000L, 150_000_000L).toInt()
    }

    /** 格式给人看的一行（分辨率 / 编码 / 码率），崩溃与首帧日志都用它 */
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

    /**
     * 把图片内存缓存整个让出来。
     *
     * 播放页不展示海报墙，这份缓存（App115 里配成堆的 40%）在播放期间只有坏处；
     * 清掉的代价仅仅是回到列表时重新解码几张图。
     */
    fun trimImageCache(context: Context, reason: String) {
        val cache = runCatching { coil.Coil.imageLoader(context).memoryCache }.getOrNull() ?: return
        val before = runCatching { cache.size }.getOrDefault(0)
        if (before <= 0) return
        runCatching { cache.clear() }
        Log.i(TAG, "让出图片内存缓存（$reason）：${before / MB}MB → 0")
    }

    /**
     * 打一行内存快照：Java 堆、native 堆、进程 PSS。
     *
     * 只在首帧 / 播放出错这类低频时机调用（[android.os.Debug.getMemoryInfo] 是跨进程读取，
     * 每帧调会把主线程拖慢）。下次再闪退时，日志里这行能直接区分"Java 堆满了"
     * 还是"native/解码器吃穿了"。
     */
    fun log(label: String, extra: String = "") {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / MB
        val maxMb = rt.maxMemory() / MB
        val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / MB
        val info = android.os.Debug.MemoryInfo()
        val pssMb = if (runCatching { android.os.Debug.getMemoryInfo(info) }.isSuccess) {
            info.totalPss / 1024
        } else {
            -1
        }
        Log.i(
            TAG,
            "$label | 堆 ${usedMb}/${maxMb}MB native ${nativeMb}MB pss ${pssMb}MB" +
                " | 缓冲预算 ${budgetBytes() / MB}MB $extra",
        )
    }
}

/**
 * 自适应 LoadControl：把"缓冲多少字节"从死数字改成按片源码率算。
 *
 * 需要覆写 [calculateTargetBufferBytes] 而不是在 Builder 上 `setTargetBufferBytes`：
 * 后者是**构造期写死**的，而且一旦写了就不再走按轨计算（见 media3 源码里的
 * `targetBufferBytesOverwrite`）。覆写这个方法能在**每次选轨时**拿到真实的
 * [Format]（分辨率、码率），正好是我们要的信息。
 *
 * @param byteBudget 本播放器最多能占的字节数（见 [PlayerMemory.budgetBytes]）
 * @param backBufferMs 低码率下的后退缓冲时长；高码率会被 [getBackBufferDurationUs] 自动缩短
 */
internal class AdaptiveLoadControl(
    private val byteBudget: Int = PlayerMemory.budgetBytes(),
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
    // ⚠️ 这里必须传 LENGTH_UNSET（= 不覆写），不能传 byteBudget：
    // media3 的 onTracksSelected 只有在 overwrite == LENGTH_UNSET 时才会调用
    // calculateTargetBufferBytes；传了具体数字就等于把我们的按轨计算整个旁路掉，
    // 又回到"写死一个上限"的老路上（选轨前先用 media3 自己的 12.5MB 兜底）。
    C.LENGTH_UNSET,
    /* prioritizeTimeOverSizeThresholds = */ false,
    backBufferMs,
    /* retainBackBufferFromKeyframe = */ true,
) {

    /** 当前选中的视频码率（bps，0 = 还没选轨）；[getBackBufferDurationUs] 要读它 */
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
            // 用 getSelectedFormat() 而不是 getFormat(0)：自适应轨里 index 0 未必是当前选中的
            // （清晰度自动切换时选中的是组内另一个），拿错就会按低档码率备料。
            val f = runCatching { trackSelections.getOrNull(i)?.selectedFormat }.getOrNull() ?: continue
            width = f.width
            height = f.height
            bitrate = f.bitrate.takeIf { it > 0 }
                ?: PlayerMemory.estimateBitrate(f.width, f.height, f.frameRate)
            break
        }
        videoBitrate = bitrate
        val target = PlayerMemory.targetBufferBytes(bitrate, byteBudget)
        Log.i(
            TAG,
            "缓冲预算 ${target / (1024 * 1024)}MB/${byteBudget / (1024 * 1024)}MB" +
                "（${width}x$height ${if (bitrate > 0) "${bitrate / 1_000_000}Mbps" else "码率未知"}）" +
                " 后退缓冲 ${PlayerMemory.backBufferUs(bitrate, byteBudget) / 1000}ms",
        )
        return target
    }

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        PlayerMemory.backBufferUs(videoBitrate, byteBudget)
}
