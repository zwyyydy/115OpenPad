package com.open115.pad.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缓冲预算的算法：4K 高码率闪退就是这里算错导致的（原来写死 192MB）。
 *
 * 规则很简单但必须钉死：
 *  - 无论片源码率多高，目标缓冲不超过预算；
 *  - 无论预算多小，目标缓冲不低于 24MB（音频轨共用同一个分配器）；
 *  - 高码率下后退缓冲必须自动缩短（30 秒 × 100Mbps = 375MB，比整个预算还大）。
 */
class PlayerMemoryTest {

    private val mb = 1024 * 1024

    @Test
    fun `4K 高码率被预算封顶`() {
        val budget = 96 * mb
        // 4K 原盘 100Mbps：75 秒要 900MB+，只能给到预算上限
        assertEquals(budget, PlayerMemory.targetBufferBytes(100_000_000, budget))
        // 40Mbps 同样封顶
        assertEquals(budget, PlayerMemory.targetBufferBytes(40_000_000, budget))
    }

    @Test
    fun `低码率仍有足够长的缓冲时长`() {
        val budget = 96 * mb
        // 1080p 转码 5Mbps：75 秒 ≈ 47MB，没碰到预算上限
        val bytes = PlayerMemory.targetBufferBytes(5_000_000, budget)
        assertEquals((5_000_000L * 75 / 8).toInt(), bytes)
        // 折算成秒数应当在 70 秒以上
        assertTrue(bytes * 8L / 5_000_000 >= 70)
    }

    @Test
    fun `再低的码率也不低于下限`() {
        val floor = 24 * mb
        assertEquals(floor, PlayerMemory.targetBufferBytes(1_000_000, 96 * mb))
        // 码率完全未知 → 不猜，直接用满预算（预算本身已经是安全上限）
        assertEquals(96 * mb, PlayerMemory.targetBufferBytes(-1, 96 * mb))
    }

    @Test
    fun `高码率的后退缓冲自动缩短`() {
        val budget = 96 * mb
        val us = PlayerMemory.backBufferUs(100_000_000, budget)
        assertTrue("100Mbps 不该再留 30 秒（要 375MB）", us < 30_000_000L)
        assertTrue("但也不能短到没法回退", us >= 3_000_000L)
        // 低码率保留满 30 秒
        assertEquals(30_000_000L, PlayerMemory.backBufferUs(3_000_000, budget))
    }

    @Test
    fun `码率未知时按分辨率估`() {
        val uhd = PlayerMemory.estimateBitrate(3840, 2160, 30f)
        val hd = PlayerMemory.estimateBitrate(1920, 1080, 30f)
        assertTrue("4K30 应落在 25~35Mbps：$uhd", uhd in 25_000_000..35_000_000)
        assertTrue("1080p30 应落在 6~9Mbps：$hd", hd in 6_000_000..9_000_000)
        // 分辨率缺失 → 保守估 20Mbps
        assertEquals(20_000_000, PlayerMemory.estimateBitrate(0, 0, 0f))
        // 帧率异常也不该崩，按 30fps 处理
        assertEquals(
            PlayerMemory.estimateBitrate(1920, 1080, 30f),
            PlayerMemory.estimateBitrate(1920, 1080, Float.NaN),
        )
    }

    @Test
    fun `预算跟着堆大小走且有上下限`() {
        val budget = PlayerMemory.budgetBytes()
        assertTrue("预算 $budget 低于 48MB", budget >= 48 * mb)
        assertTrue("预算 $budget 高于 96MB", budget <= 96 * mb)
    }

    /**
     * 关键接线：构造 LoadControl 时必须让 targetBufferBytes 保持 LENGTH_UNSET。
     *
     * media3 的 onTracksSelected 只在 overwrite == LENGTH_UNSET 时才调用
     * calculateTargetBufferBytes() —— 传了具体数字（比如 try 着传 byteBudget），
     * 我们那套按码率算预算的逻辑会被**静默旁路**，又变回"写死一个上限"。
     * 这个字段是 private 的，只能反射读；它错了不会有任何编译/运行报错，只会难查。
     */
    @Test
    fun `构造时不覆写 targetBufferBytes`() {
        val control = AdaptiveLoadControl(byteBudget = 96 * mb)
        val field = androidx.media3.exoplayer.DefaultLoadControl::class.java
            .getDeclaredField("targetBufferBytesOverwrite")
            .apply { isAccessible = true }
        assertEquals(androidx.media3.common.C.LENGTH_UNSET, field.getInt(control))
    }

    /** 选轨回调真的能算对：4K 走预算上限、1080p 按码率给 75 秒 */
    @Test
    fun `按选中轨的格式算预算`() {
        val control = AdaptiveLoadControl(byteBudget = 96 * mb)
        val method = androidx.media3.exoplayer.DefaultLoadControl::class.java.getDeclaredMethod(
            "calculateTargetBufferBytes",
            Array<androidx.media3.exoplayer.Renderer>::class.java,
            Array<androidx.media3.exoplayer.trackselection.ExoTrackSelection>::class.java,
        ).apply { isAccessible = true }

        // 4K 60fps、码率未知（原盘直链常见）：按分辨率估 60Mbps → 封顶到预算
        val uhd = androidx.media3.common.Format.Builder()
            .setWidth(3840).setHeight(2160).setFrameRate(60f).build()
        assertEquals(96 * mb, invokeTarget(method, control, uhd))

        // 1080p 5Mbps（转码档）：75 秒 ≈ 47MB，不该被封顶
        val hd = androidx.media3.common.Format.Builder()
            .setWidth(1920).setHeight(1080).setFrameRate(30f).setAverageBitrate(5_000_000).build()
        assertEquals((5_000_000L * 75 / 8).toInt(), invokeTarget(method, control, hd))
    }

    private fun invokeTarget(
        method: java.lang.reflect.Method,
        control: AdaptiveLoadControl,
        format: androidx.media3.common.Format,
    ): Int {
        val renderer = java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.exoplayer.Renderer::class.java.classLoader,
            arrayOf(androidx.media3.exoplayer.Renderer::class.java),
        ) { _, m, _ ->
            when (m.name) {
                "getTrackType" -> androidx.media3.common.C.TRACK_TYPE_VIDEO
                else -> defaultValue(m.returnType)
            }
        } as androidx.media3.exoplayer.Renderer
        val selection = java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.exoplayer.trackselection.ExoTrackSelection::class.java.classLoader,
            arrayOf(androidx.media3.exoplayer.trackselection.ExoTrackSelection::class.java),
        ) { _, m, _ ->
            when (m.name) {
                "getSelectedFormat", "getFormat" -> format
                else -> defaultValue(m.returnType)
            }
        } as androidx.media3.exoplayer.trackselection.ExoTrackSelection
        return method.invoke(
            control,
            arrayOf<androidx.media3.exoplayer.Renderer>(renderer),
            arrayOf<androidx.media3.exoplayer.trackselection.ExoTrackSelection>(selection),
        ) as Int
    }

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
    }
}
