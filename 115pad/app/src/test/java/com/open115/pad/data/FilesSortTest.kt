package com.open115.pad.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesSortTest {

    @Test
    fun `没有任何目录设置时用默认规则`() {
        val resolved = resolveDirSort(listOf("0", "100", "200"), emptyMap())
        assertEquals(SortRule(), resolved.rule)
        assertNull(resolved.ownerCid)
    }

    @Test
    fun `根目录的规则被所有后代继承`() {
        val root = SortRule(order = "file_size", asc = 0, folderFirst = false)
        val resolved = resolveDirSort(listOf("0", "100", "200"), mapOf("0" to root))
        assertEquals(root, resolved.rule)
        assertEquals("0", resolved.ownerCid)
    }

    @Test
    fun `目录自己的设置覆盖父目录`() {
        val root = SortRule("file_size", 0, true)
        val parent = SortRule("user_utime", 1, false)
        val child = SortRule("file_name", 0, true)
        val overrides = mapOf("0" to root, "100" to parent, "200" to child)
        val resolved = resolveDirSort(listOf("0", "100", "200"), overrides)
        assertEquals(child, resolved.rule)
        assertEquals("200", resolved.ownerCid)
    }

    @Test
    fun `没有单独设置的子目录继承最近的祖先`() {
        val root = SortRule("file_size", 0, true)
        val parent = SortRule("user_utime", 1, false)
        val overrides = mapOf("0" to root, "100" to parent)
        val resolved = resolveDirSort(listOf("0", "100", "200", "300"), overrides)
        assertEquals(parent, resolved.rule)
        assertEquals("100", resolved.ownerCid)
    }

    @Test
    fun `兄弟目录的设置互不影响`() {
        val overrides = mapOf("100" to SortRule("file_size", 1, true))
        val resolved = resolveDirSort(listOf("0", "101", "201"), overrides)
        assertEquals(SortRule(), resolved.rule)
        assertNull(resolved.ownerCid)
    }

    @Test
    fun `目录链之外的覆盖不会生效`() {
        val overrides = mapOf("999" to SortRule("file_size", 0, false))
        val resolved = resolveDirSort(listOf("0", "100"), overrides)
        assertEquals(SortRule(), resolved.rule)
        assertNull(resolved.ownerCid)
    }

    @Test
    fun `排序规则编码可往返且坏数据被忽略`() {
        val rule = SortRule(order = "user_utime", asc = 0, folderFirst = false)
        val encoded = encodeSortRule("100", rule)
        val decoded = decodeSortRule(encoded)
        assertEquals("100" to rule, decoded)
        assertTrue(decodeSortRule("bad") == null)
        assertTrue(decodeSortRule("|file_name|1|1") == null)
        assertTrue(decodeSortRule("100|file_name|x|1") == null)
        assertTrue(decodeSortRule("100|file_name|1|maybe") == null)
    }
}
