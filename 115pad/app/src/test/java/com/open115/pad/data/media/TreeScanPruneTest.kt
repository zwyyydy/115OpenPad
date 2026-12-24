package com.open115.pad.data.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「目录树扫描」首轮弱判据的脏标记：树里有、索引里没有的新目录，连同全部祖先
 * 都不可剪 —— 不标的话，含新目录的子树被剪掉之后，BFS 永远走不进去，
 * 而弱判据又没有"这次没列"的记忆，新目录就永远悬着了。
 */
class TreeScanPruneTest {

    @Test
    fun `脏标记_新目录与其全部祖先都标_兄弟与干净子树不标`() {
        val dirty = treeDirtyAncestors(
            setOf("/test/演员A/新片-MiniHD", "/test/演员B"),
            rootPath = "/test",
        )
        // 新目录自己 + 它的祖先链（根不标：它永远无条件被列）
        assertTrue("/test/演员A/新片-MiniHD" in dirty)
        assertTrue("/test/演员A" in dirty)
        assertFalse("/test" in dirty)
        // 另一个新目录
        assertTrue("/test/演员B" in dirty)
        // 干净的兄弟不标
        assertFalse("/test/演员C" in dirty)
        assertFalse("/test/演员A/旧片-MiniHD" in dirty)
    }

    @Test
    fun `脏标记_深层新目录只标到根为止`() {
        val dirty = treeDirtyAncestors(setOf("/test/A/B/C/新"), rootPath = "/test")
        assertTrue("/test/A/B/C" in dirty)
        assertTrue("/test/A/B" in dirty)
        assertTrue("/test/A" in dirty)
        // 根永远无条件被列，不需要标；根之外更不该有
        assertFalse("/test" in dirty)
        assertFalse("/other" in dirty)
    }

    @Test
    fun `脏标记_空集合与根自身不标`() {
        assertTrue(treeDirtyAncestors(emptyList(), "/test").isEmpty())
        // 根不是"树里有、索引里没有"的新目录（它永远被列），标了也没用
        assertTrue(treeDirtyAncestors(setOf("/test"), "/test").isEmpty())
        assertFalse(treeDirtyAncestors(setOf("/test"), "/test").contains("/test/演员A"))
    }
}
