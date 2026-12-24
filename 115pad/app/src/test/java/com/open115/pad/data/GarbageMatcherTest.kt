package com.open115.pad.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 垃圾文件规则的匹配语义：同名（不区分大小写）或同哈希，目录永不算。
 * 这几条一旦松动就是"正常文件被误删"，所以在纯逻辑层先钉死。
 */
class GarbageMatcherTest {

    private fun file(name: String, sha1: String? = null) =
        FileItem(fid = "f-$name", fc = 1, fn = name, sha1 = sha1)

    @Test
    fun nameMatchesIgnoringCase() {
        val m = GarbageMatcher(listOf(GarbageRule("READ ME.TXT", at = 1)))
        assertTrue(m.matches(file("read me.txt")))
        assertTrue(m.matches(file("Read Me.Txt")))
        assertFalse(m.matches(file("readme.txt")))
    }

    @Test
    fun hashMatchesUnderDifferentName() {
        val m = GarbageMatcher(listOf(GarbageRule("a.txt", sha1 = "ABC123", at = 1)))
        assertTrue(m.matches(file("b.mp4", sha1 = "abc123")))
        assertFalse(m.matches(file("b.mp4", sha1 = "fff")))
        assertFalse(m.matches(file("b.mp4")))
    }

    @Test
    fun directoriesNeverMatch() {
        val m = GarbageMatcher(listOf(GarbageRule("广告", at = 1)))
        assertFalse(m.matches(FileItem(fid = "d1", fc = 0, fn = "广告")))
    }

    @Test
    fun blankRulesMatchNothing() {
        val m = GarbageMatcher(listOf(GarbageRule("  ", sha1 = " ", at = 1)))
        assertTrue(m.isEmpty)
        assertFalse(m.matches(file("anything.txt", sha1 = "abc")))
    }
}
