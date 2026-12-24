package com.open115.pad.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheSweepGateTest {

    @Test
    fun `first write sweeps once then waits for threshold`() {
        val gate = CacheSweepGate(minSweepBytes = 1_000L, limitDivisor = 10L)
        // 进程内第一次写入先扫一次（可能承接了上次进程留下的超限目录）
        assertTrue(gate.recordWrite(100L, limitBytes = 10_000L))
        // 10_000 / 10 = 1_000 阈值；900 不够
        assertFalse(gate.recordWrite(900L, limitBytes = 10_000L))
        // 累计到 1_000 触发
        assertTrue(gate.recordWrite(100L, limitBytes = 10_000L))
        // 触发后重新累计
        assertFalse(gate.recordWrite(999L, limitBytes = 10_000L))
        assertTrue(gate.recordWrite(1L, limitBytes = 10_000L))
    }

    @Test
    fun `threshold never exceeds a small limit`() {
        val gate = CacheSweepGate(minSweepBytes = 16L * 1024 * 1024, limitDivisor = 20L)
        assertTrue(gate.recordWrite(250L, limitBytes = 1_000L))
        assertFalse(gate.recordWrite(750L, limitBytes = 1_000L))
        assertTrue(gate.recordWrite(250L, limitBytes = 1_000L))
    }

    @Test
    fun `unlimited resets and never triggers`() {
        val gate = CacheSweepGate(minSweepBytes = 100L, limitDivisor = 10L)
        assertFalse(gate.recordWrite(500L, limitBytes = 0L))
        assertFalse(gate.recordWrite(500L, limitBytes = -1L))
        // 从"不限制"切回具体上限：重新走一次初始扫描，避免旧目录一直超限没人管
        assertTrue(gate.recordWrite(0L, limitBytes = 1_000L))
    }

    @Test
    fun `external sweep resets the budget`() {
        val gate = CacheSweepGate(minSweepBytes = 1_000L, limitDivisor = 10L)
        assertTrue(gate.recordWrite(0L, limitBytes = 10_000L))
        assertFalse(gate.recordWrite(900L, limitBytes = 10_000L))
        gate.markSwept()
        assertFalse(gate.recordWrite(900L, limitBytes = 10_000L))
        gate.reset()
        assertTrue(gate.recordWrite(0L, limitBytes = 10_000L))
    }
}
