package com.open115.pad.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 选帧 v2 的纯逻辑判据：去首尾窗口、候选数量、亮度统计、低信息判定、
 * 槽位覆盖与 dHash 去重、封面挑选。
 */
class PreviewSelectionTest {

    private fun probe(
        fraction: Double,
        hash: Long = 0x0F0F0F0F0F0F0F0FL,
        mean: Int = 128,
        std: Int = 48,
        detail: Int = 24,
    ) = FrameProbe(fraction, hash, mean, std, detail)

    @Test
    fun `目标槽位去掉首尾、前密后疏并落在窗口内`() {
        val two = stripTargetFractions(2)
        assertEquals(2, two.size)
        assertEquals(0.2229395309, two[0], 1e-9)
        assertEquals(0.6689364448, two[1], 1e-9)
        val ten = stripTargetFractions(10)
        assertEquals(10, ten.size)
        assertEquals(0.083619, ten.first(), 1e-6)
        assertEquals(0.868662, ten.last(), 1e-6)
        assertTrue(ten.all { it >= STRIP_WINDOW_START && it <= STRIP_WINDOW_END })
        // 前密后疏：相邻间隔严格递增（等距时各间隔相等）
        val gaps = ten.zipWithNext { a, b -> b - a }
        assertTrue(gaps.zipWithNext().all { (a, b) -> b > a })
        assertTrue(gaps.first() < 0.07 && gaps.last() > 0.095)
        // 越界参数不抛：0 当 1 张、超上限按 10 张
        assertEquals(1, stripTargetFractions(0).size)
        assertEquals(0.434337, stripTargetFractions(1).single(), 1e-6)
        assertEquals(10, stripTargetFractions(99).size)
    }

    @Test
    fun `候选数约两倍目标，原画兜底收窄并封顶`() {
        assertEquals(4, probeCountFor(2))
        assertEquals(10, probeCountFor(5))
        assertEquals(20, probeCountFor(10))
        assertEquals(20, probeCountFor(99)) // 封顶 20
        assertEquals(4, probeCountFor(2, originalTier = true))
        assertEquals(12, probeCountFor(10, originalTier = true))
        assertEquals(4, probeCountFor(1, originalTier = true)) // 下限 4

        val c = stripCandidateFractions(5)
        assertEquals(10, c.size)
        assertTrue(c.all { it >= STRIP_WINDOW_START && it <= STRIP_WINDOW_END })
        // 候选与目标槽共用同一条幂曲线：间隔同样前密后疏
        val gaps = c.zipWithNext { a, b -> b - a }
        assertTrue(gaps.zipWithNext().all { (a, b) -> b > a })
        // 目标 5 张：目标槽正好落在每对候选（2k, 2k+1）之间
        val targets = stripTargetFractions(5)
        assertEquals(5, targets.size)
        for (k in 0 until 5) {
            assertTrue(c[2 * k] < targets[k] && targets[k] < c[2 * k + 1])
        }
    }

    @Test
    fun `亮度统计：均值 标准差 与细节量`() {
        // 4x2：左半 10、右半 110 → 均值 60、标准差 50；水平差只在中缝两侧各 100
        val gray = intArrayOf(10, 10, 110, 110, 10, 10, 110, 110)
        val s = lumaStats(gray, 4, 2)
        assertEquals(60, s.mean)
        assertEquals(50, s.std)
        // 6 条水平边（2 行 × 3）= 200；4 条垂直边差 0 → 200 / 10 = 20
        assertEquals(20, s.detail)
        assertEquals(LumaStats(128, 0, 0), lumaStats(IntArray(16) { 128 }, 4, 4))
        assertEquals(LumaStats(0, 0, 0), lumaStats(IntArray(0), 4, 4)) // 越界/空数组不抛
    }

    @Test
    fun `低信息帧判定：黑场 过曝 纯色被标出，正常帧不标`() {
        assertTrue(isLowInformation(probe(0.2, mean = 5, std = 30)))     // 黑场
        assertTrue(isLowInformation(probe(0.2, mean = 245, std = 30)))   // 过曝
        assertTrue(isLowInformation(probe(0.2, mean = 128, std = 3)))    // 纯色/虚焦
        assertFalse(isLowInformation(probe(0.2, mean = 128, std = 48, detail = 24)))
        assertFalse(isLowInformation(probe(0.2, mean = 35, std = 30)))   // 暗场但仍有层次
    }

    @Test
    fun `选帧排除黑场并覆盖各时间槽`() {
        // 4 个候选（2 槽 × 每槽 2 个）：第 0 槽一个黑场一个正常；第 1 槽两个正常
        val probes = listOf(
            probe(0.1675, hash = 1L, mean = 3, std = 40),          // 低信息
            probe(0.3825, hash = 0x1111111111111111L),
            probe(0.5975, hash = 0x2222222222222222L),
            probe(0.8125, hash = 0x4444444444444444L),
        )
        val picked = selectPreviewFrames(probes, 2)
        assertEquals(2, picked.size)
        assertTrue(0 !in picked) // 黑场（下标 0）被排除
        assertEquals(picked.sorted(), picked) // 时间升序
        assertTrue(picked.any { probes[it].fraction < 0.5 })
        assertTrue(picked.any { probes[it].fraction > 0.5 })
    }

    @Test
    fun `同槽优先选与已选帧不同的画面，避免近似重复`() {
        val h0 = 0x00FF00FF00FF00FFL
        val hc = h0.inv() // 与 h0 汉明距离 64
        val probes = listOf(
            probe(0.10, hash = h0, std = 80, detail = 40),     // A：质量高
            probe(0.20, hash = 0x1234567890ABCDEFL, std = 40), // 槽 0 陪跑
            probe(0.60, hash = h0, std = 82, detail = 42),     // A2：与 A 同画面，质量还更高
            probe(0.80, hash = hc, std = 70, detail = 35),     // C：不同画面，质量略低
        )
        // 槽 1 若只看质量会选 A2；近似重复罚分 + 多样性加分应把 C 顶上来
        assertEquals(listOf(0, 3), selectPreviewFrames(probes, 2))
    }

    @Test
    fun `好帧不够时放回低信息帧兜底，全黑片也能出条`() {
        val allDark = (0 until 4).map { probe(0.1 + 0.2 * it, hash = it.toLong(), mean = 2, std = 3) }
        val picked = selectPreviewFrames(allDark, 2)
        assertEquals(2, picked.size)
        assertEquals(picked.sorted(), picked)

        val oneGood = listOf(
            probe(0.12, mean = 2, std = 3, hash = 1L),
            probe(0.40, mean = 128, std = 48, hash = 2L),
            probe(0.65, mean = 3, std = 2, hash = 3L),
            probe(0.85, mean = 2, std = 4, hash = 4L),
        )
        val p2 = selectPreviewFrames(oneGood, 2)
        assertEquals(2, p2.size)
        assertTrue(1 in p2) // 唯一的好帧必选
    }

    @Test
    fun `候选少于目标张数或目标为 0 的边界`() {
        val probes = listOf(probe(0.3, hash = 1L), probe(0.7, hash = 2L))
        assertEquals(listOf(0, 1), selectPreviewFrames(probes, 10))
        assertTrue(selectPreviewFrames(probes, 0).isEmpty())
        assertTrue(selectPreviewFrames(emptyList(), 2).isEmpty())
    }

    @Test
    fun `封面选质量最高，全低信息时兜底不空`() {
        val probes = listOf(
            probe(0.1, hash = 1L, mean = 2, std = 2),                    // 黑场
            probe(0.35, hash = 2L, mean = 128, std = 60, detail = 30),   // 好
            probe(0.6, hash = 3L, mean = 128, std = 40, detail = 20),    // 一般
        )
        assertEquals(1, bestCoverIndex(probes))
        val allDark = listOf(probe(0.2, mean = 1, std = 1), probe(0.8, mean = 1, std = 1))
        assertNotNull(bestCoverIndex(allDark))
        assertNull(bestCoverIndex(emptyList()))
    }
}
