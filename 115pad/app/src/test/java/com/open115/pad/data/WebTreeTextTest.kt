package com.open115.pad.data

import com.open115.pad.data.media.namesTreeHashOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「目录树扫描」的解析与哈希。样本来自 115 真实导出（UTF-16LE、树形符号）：
 * 首行 `|——根名`，之后每行 `| ` × (深度-1) + `|-` + 名字。
 */
class WebTreeTextTest {

    private val sample = """
        |——test
        | |-刮削测试
        | | |-宙斯之子-MiniHD
        | | | |-Hercules.mkv
        | | | |-Hercules.nfo
        | | |-忠犬-MiniHD
        | | | |-Dog.mkv
        | |-extrafanart
        | | |-a.jpg
    """.trimIndent()

    @Test
    fun `解析_路径与名字集合`() {
        val tree = parseExportTreeText(sample.toByteArray(Charsets.UTF_16LE))!!
        assertEquals("test", tree.rootName)
        // 根的直接子项：extrafanart 是屏蔽目录，整个不收（与扫描器递归范围同一口径）
        assertEquals(setOf("刮削测试"), tree.childNames[""])
        assertEquals(setOf("宙斯之子-MiniHD", "忠犬-MiniHD"), tree.childNames["刮削测试"])
        assertEquals(setOf("Hercules.mkv", "Hercules.nfo"), tree.childNames["刮削测试/宙斯之子-MiniHD"])
        assertEquals(setOf("Dog.mkv"), tree.childNames["刮削测试/忠犬-MiniHD"])
        // allPaths 含文件叶；屏蔽目录及其子树不出现
        assertTrue("刮削测试/宙斯之子-MiniHD/Hercules.mkv" in tree.allPaths)
        assertTrue("extrafanart" !in tree.allPaths)
        assertTrue(tree.allPaths.none { it.contains("a.jpg") })
    }

    @Test
    fun `解析_utf16带BOM与不带BOM与utf8都能解`() {
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        assertEquals("test", parseExportTreeText(bom)!!.rootName)
        // 无 BOM：ASCII 内容的 UTF-16LE 高位全是 0x00，靠它认出来
        assertEquals("test", parseExportTreeText(sample.toByteArray(Charsets.UTF_16LE))!!.rootName)
        // UTF-8 也能解（万一哪天服务端换编码）
        assertEquals("test", parseExportTreeText(sample.toByteArray(Charsets.UTF_8))!!.rootName)
    }

    @Test
    fun `解析_格式坏了返回null`() {
        assertNull(parseExportTreeText("<html>not a tree</html>".toByteArray()))
        assertNull(parseExportTreeText("随便什么没有树形符号的文本".toByteArray()))
        // 只有根行、没有任何子项 = 空树，也当不可用
        assertNull(parseExportTreeText("|——test".toByteArray(Charsets.UTF_16LE)))
    }

    @Test
    fun `哈希_与顺序无关且区分内容`() {
        assertEquals(namesTreeHashOf(listOf("a", "b")), namesTreeHashOf(listOf("b", "a")))
        assertNotEquals(namesTreeHashOf(listOf("a")), namesTreeHashOf(listOf("a", "b")))
        assertNotEquals(namesTreeHashOf(listOf("a.mkv")), namesTreeHashOf(listOf("a.nfo")))
        assertEquals("", namesTreeHashOf(emptyList()))
    }

    @Test
    fun `摘子树_库根在树里深度不定也能摘出来`() {
        // 实测：export_dir 的树根深度不稳定——一次是父目录，一次连父级都不是。
        // 候选搜索 + 摘子树必须对任意深度都成立。
        val raw = """
            |——示例盘
            | |-分类A
            | | |-分类A3
            | | | |-ABC-381 示例演员
            | | | | |-ABC.mkv
            | |-别的目录
        """.trimIndent()
        val tree = parseExportTreeText(raw.toByteArray(Charsets.UTF_16LE))!!
        val candidates = tree.candidatesNamed("分类A3")
        assertEquals(listOf("分类A/分类A3"), candidates)
        val sub = tree.extract("分类A/分类A3")!!
        assertEquals("分类A3", sub.rootName)
        assertEquals(setOf("ABC-381 示例演员"), sub.childNames[""])
        assertEquals(setOf("ABC.mkv"), sub.childNames["ABC-381 示例演员"])
        assertTrue("ABC-381 示例演员/ABC.mkv" in sub.allPaths)
        assertTrue(sub.allPaths.none { it.contains("别的目录") })
        // 库根本身不是条目
        assertFalse("分类A3" in sub.allPaths)
        // 树根已是库根 → 摘空路径原样返回；没有这个节点 → null
        assertTrue(tree.extract("") === tree)
        assertNull(tree.extract("不存在的目录"))
    }

    @Test
    fun `候选_同名节点浅的在前`() {
        val raw = """
            |——根
            | |-分类A3
            | | |-a.mkv
            | |-中间
            | | |-分类A3
            | | | |-b.mkv
        """.trimIndent()
        val tree = parseExportTreeText(raw.toByteArray(Charsets.UTF_16LE))!!
        assertEquals(listOf("分类A3", "中间/分类A3"), tree.candidatesNamed("分类A3"))
    }
}
