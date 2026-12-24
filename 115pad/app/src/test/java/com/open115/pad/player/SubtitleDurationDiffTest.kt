package com.open115.pad.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleDurationDiffTest {

    @Test
    fun `差值用紧凑秒数显示`() {
        assertEquals("+15s", subtitleDurationDiffLabel(6_015_000L, 6_000_000L))
        assertEquals("-90s", subtitleDurationDiffLabel(5_910_000L, 6_000_000L))
        assertEquals("-1s", subtitleDurationDiffLabel(599_000L, 600_000L))
        assertEquals("+0", subtitleDurationDiffLabel(6_000_000L, 6_000_000L))
        assertEquals("+0", subtitleDurationDiffLabel(6_000_400L, 6_000_000L))
    }

    @Test
    fun `时长未知时不显示差值`() {
        assertNull(subtitleDurationDiffLabel(0L, 6_000_000L))
        assertNull(subtitleDurationDiffLabel(6_000_000L, 0L))
    }
}
