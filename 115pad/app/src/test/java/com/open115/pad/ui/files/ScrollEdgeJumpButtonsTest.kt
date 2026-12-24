package com.open115.pad.ui.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长目录回顶/到底按钮的判定逻辑：条目数门槛、两个方向的视口位移、
 * 独立滑动计数，以及到顶/到底/复位时各自的状态清理。
 */
class ScrollEdgeJumpButtonsTest {

    @Test
    fun `只有严格多于100个条目才启用`() {
        assertFalse(shouldOfferScrollEdgeButtons(0))
        assertFalse(shouldOfferScrollEdgeButtons(100))
        assertTrue(shouldOfferScrollEdgeButtons(101))
        assertTrue(shouldOfferScrollEdgeButtons(1150))
    }

    @Test
    fun `首项下标变化按方向分别判定`() {
        val start = ScrollAnchor(itemIndex = 40, offsetPx = 600)
        val towardTop = ScrollAnchor(39, 900)
        val towardBottom = ScrollAnchor(41, 200)

        assertTrue(towardTop.movedTowardTopFrom(start, minOffsetPx = 72))
        assertFalse(towardTop.movedTowardBottomFrom(start, minOffsetPx = 72))
        assertTrue(towardBottom.movedTowardBottomFrom(start, minOffsetPx = 72))
        assertFalse(towardBottom.movedTowardTopFrom(start, minOffsetPx = 72))
    }

    @Test
    fun `同一条目内偏移变化按方向分别判定`() {
        val start = ScrollAnchor(itemIndex = 40, offsetPx = 600)

        assertTrue(ScrollAnchor(40, 520).movedTowardTopFrom(start, minOffsetPx = 72))
        assertFalse(ScrollAnchor(40, 520).movedTowardBottomFrom(start, minOffsetPx = 72))
        assertTrue(ScrollAnchor(40, 700).movedTowardBottomFrom(start, minOffsetPx = 72))
        assertFalse(ScrollAnchor(40, 700).movedTowardTopFrom(start, minOffsetPx = 72))
    }

    @Test
    fun `同一条目内偏移不足阈值时不计数`() {
        val start = ScrollAnchor(itemIndex = 40, offsetPx = 600)

        assertFalse(ScrollAnchor(40, 580).movedTowardTopFrom(start, minOffsetPx = 72))
        assertFalse(ScrollAnchor(40, 620).movedTowardBottomFrom(start, minOffsetPx = 72))
    }

    @Test
    fun `没有位移时两个方向都不算有效滑动`() {
        val start = ScrollAnchor(itemIndex = 40, offsetPx = 600)
        assertFalse(ScrollAnchor(40, 600).movedTowardTopFrom(start, minOffsetPx = 0))
        assertFalse(ScrollAnchor(40, 600).movedTowardBottomFrom(start, minOffsetPx = 0))
    }

    @Test
    fun `仅首项为0且无偏移时算在顶部`() {
        assertTrue(ScrollAnchor(0, 0).isAtTop)
        assertFalse(ScrollAnchor(0, 24).isAtTop)
        assertFalse(ScrollAnchor(1, 0).isAtTop)
    }

    @Test
    fun `视口快照同时携带到底标记`() {
        val viewport = ScrollViewport(anchor = ScrollAnchor(18, 0), atBottom = true)
        assertTrue(viewport.atBottom)
        assertFalse(viewport.isAtTop)

        val top = ScrollViewport(anchor = ScrollAnchor(0, 0), atBottom = false)
        assertTrue(top.isAtTop)
        assertFalse(top.atBottom)
    }

    @Test
    fun `连续三次向顶部滑动弹出回顶`() {
        val d = ScrollEdgeJumpDetector()
        assertFalse(d.onTopSwipe(nowMs = 1_000))
        assertFalse(d.onTopSwipe(nowMs = 2_000))
        assertTrue(d.onTopSwipe(nowMs = 3_000))
        assertTrue(d.topVisible)
        assertFalse(d.bottomVisible)
    }

    @Test
    fun `连续三次向底部滑动弹出到底`() {
        val d = ScrollEdgeJumpDetector()
        assertFalse(d.onBottomSwipe(nowMs = 1_000))
        assertFalse(d.onBottomSwipe(nowMs = 2_000))
        assertTrue(d.onBottomSwipe(nowMs = 3_000))
        assertTrue(d.bottomVisible)
        assertFalse(d.topVisible)
    }

    @Test
    fun `窗口内不足三次不弹出`() {
        val d = ScrollEdgeJumpDetector()
        d.onTopSwipe(nowMs = 1_000)
        d.onTopSwipe(nowMs = 2_000)
        d.onBottomSwipe(nowMs = 1_000)
        d.onBottomSwipe(nowMs = 2_000)
        assertFalse(d.topVisible)
        assertFalse(d.bottomVisible)
    }

    @Test
    fun `两个方向的计数互不干扰`() {
        val d = ScrollEdgeJumpDetector()
        d.onTopSwipe(nowMs = 0)
        d.onBottomSwipe(nowMs = 500)
        d.onTopSwipe(nowMs = 1_000)
        d.onBottomSwipe(nowMs = 1_500)
        assertFalse(d.topVisible)
        assertFalse(d.bottomVisible)

        assertTrue(d.onTopSwipe(nowMs = 2_000))
        assertTrue(d.topVisible)
        assertFalse(d.bottomVisible)

        assertTrue(d.onBottomSwipe(nowMs = 2_500))
        assertTrue(d.topVisible)
        assertTrue(d.bottomVisible)
    }

    @Test
    fun `超出窗口的旧滑动被丢弃`() {
        val d = ScrollEdgeJumpDetector()
        assertFalse(d.onBottomSwipe(nowMs = 0))
        assertFalse(d.onBottomSwipe(nowMs = 3_000))
        assertFalse(d.onBottomSwipe(nowMs = 6_000))
        // 0 与 3000 都已滑出 9000-5000 的窗口，只剩 6000、9000 两次
        assertFalse(d.onBottomSwipe(nowMs = 9_000))
        assertFalse(d.bottomVisible)
        // 6000 与 9000 仍在窗口内，再加 11000 正好凑满三次
        assertTrue(d.onBottomSwipe(nowMs = 11_000))
    }

    @Test
    fun `窗口边界上的第一次滑动仍计入`() {
        val d = ScrollEdgeJumpDetector()
        d.onTopSwipe(nowMs = 0)
        d.onTopSwipe(nowMs = 2_500)
        assertTrue(d.onTopSwipe(nowMs = 5_000))
    }

    @Test
    fun `到顶只收起回顶并清空其计数`() {
        val d = ScrollEdgeJumpDetector()
        repeat(3) { d.onTopSwipe(nowMs = it * 500L) }
        repeat(3) { d.onBottomSwipe(nowMs = it * 500L) }
        assertTrue(d.topVisible)
        assertTrue(d.bottomVisible)

        d.clearTop()
        assertFalse(d.topVisible)
        assertTrue(d.bottomVisible)

        assertFalse(d.onTopSwipe(nowMs = 2_500))
        assertFalse(d.onTopSwipe(nowMs = 3_000))
        assertTrue(d.onTopSwipe(nowMs = 3_500))
    }

    @Test
    fun `到底只收起到尾并清空其计数`() {
        val d = ScrollEdgeJumpDetector()
        repeat(3) { d.onTopSwipe(nowMs = it * 500L) }
        repeat(3) { d.onBottomSwipe(nowMs = it * 500L) }
        assertTrue(d.topVisible)
        assertTrue(d.bottomVisible)

        d.clearBottom()
        assertFalse(d.bottomVisible)
        assertTrue(d.topVisible)

        assertFalse(d.onBottomSwipe(nowMs = 2_500))
        assertFalse(d.onBottomSwipe(nowMs = 3_000))
        assertTrue(d.onBottomSwipe(nowMs = 3_500))
    }

    @Test
    fun `reset 同时清除两个方向的可见态和滑动计数`() {
        val d = ScrollEdgeJumpDetector()
        repeat(3) { d.onTopSwipe(nowMs = it * 500L) }
        repeat(3) { d.onBottomSwipe(nowMs = it * 500L) }
        d.reset()

        assertFalse(d.topVisible)
        assertFalse(d.bottomVisible)
        assertFalse(d.onTopSwipe(nowMs = 2_100))
        assertFalse(d.onTopSwipe(nowMs = 2_200))
        assertFalse(d.onBottomSwipe(nowMs = 2_300))
        assertFalse(d.onBottomSwipe(nowMs = 2_400))
    }
}
