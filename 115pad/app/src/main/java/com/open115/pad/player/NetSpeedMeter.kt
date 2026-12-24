package com.open115.pad.player

import android.os.SystemClock
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * 真实网速计：挂在播放器的**上游 DataSource 工厂**上，按实际经过网络的字节统计瞬时速率。
 *
 * 为什么不用 `DefaultBandwidthMeter.bitrateEstimate` 当显示源（旧实现的坑）：
 *  - media3 1.4.1 里 `ExoPlayer.Builder.setBandwidthMeter()` 只把计用于选轨/缓冲决策，
 *    **不会**把它接到自定义 DataSource 上采采样 —— 计一辈子收不到传输事件，估算值永远停在
 *    按国家/网络类型给的种子值（中国 ≈ 2,346,777 bps ÷ 8 ≈ 293KB/s，
 *    用户报的"网速一直卡在 293KB/s"就是它）；
 *  - 且它是滑动加权平均，空闲/读缓存时也不衰减，读数会长时间"卡"在旧值。
 *
 * 这里的口径：每秒采样的瞬时速率 = 一个 ~1s 窗口内实际到达的字节 ÷ 实际耗时；
 * 只挂在上游工厂 → 缓存命中不经网络，速率自然归零（语义：当前**网络加载**速率）。
 */
class NetSpeedMeter : TransferListener {

    private val lock = Any()
    private var windowStartMs = 0L
    private var windowBytes = 0L
    private var lastRateBps = 0L

    /** 当前瞬时速率（字节/秒）。UI 每秒调一次；窗口按实际耗时折算，轮询抖动不会丢字节 */
    fun bytesPerSec(): Long = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        if (windowStartMs > 0L) {
            val elapsed = now - windowStartMs
            if (elapsed >= WINDOW_MS) {
                lastRateBps = windowBytes * 1000L / elapsed
                windowStartMs = now
                windowBytes = 0L
            }
        }
        lastRateBps
    }

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        synchronized(lock) { if (windowStartMs == 0L) windowStartMs = SystemClock.elapsedRealtime() }
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        // 与 onTransferStart 同窗：初始化阶段还没有字节，不需要动作
    }

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int,
    ) {
        synchronized(lock) { windowBytes += bytesTransferred }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        // 窗口不在此翻页：由 bytesPerSec() 按实际耗时统一折算，避免短传输被拆成多个碎窗
    }

    private companion object {
        /** 速率窗口：UI 每秒采样一次，窗口略短于 1s 保证每次采样都翻页 */
        private const val WINDOW_MS = 900L
    }
}
