package com.open115.pad.ui.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视频替换写 nfo 的纯函数部分：标签规划 + 原文手术。
 *
 * 这些边界（同类别旧标签要不要删、根元素认不认、特殊字符要不要转义）没法靠人工点一遍覆盖，
 * 而写坏一次就是整个 nfo 解析失败 —— 放 JVM 单测里钉死。
 *
 * 运行时那半段（定位目录里的真实 nfo、等 115 的异步删除、改名后校验）依赖网络，不在这里。
 */
class NfoTagWriteTest {

    private val movie = """
        <?xml version="1.0" encoding="UTF-8"?>
        <movie>
          <title>示例影片</title>
          <tag>1080P</tag>
          <tag>自定义</tag>
        </movie>
    """.trimIndent()

    @Test
    fun `新画质标签插在根元素前，同类别旧标签被剔除`() {
        val out = insertNfoTags(movie, listOf("4K", "HDR"))!!
        assertTrue(out.contains("<tag>4K</tag>"))
        assertTrue(out.contains("<tag>HDR</tag>"))
        // 新源断言了 res 类别 → 旧的 1080P 必须走，否则详情页会同时挂 1080P 和 4K
        assertFalse(out.contains("<tag>1080P</tag>"))
        // 类别外的自定义标签不动
        assertTrue(out.contains("<tag>自定义</tag>"))
        assertTrue(out.indexOf("<tag>4K</tag>") < out.indexOf("</movie>"))
    }

    @Test
    fun `标签已是最新时原文一个字节都不动`() {
        assertEquals(movie, insertNfoTags(movie, listOf("1080P")))
    }

    @Test
    fun `认不出根元素时宁可不写`() {
        assertNull(insertNfoTags("<foo><title>x</title></foo>", listOf("4K")))
    }

    @Test
    fun `自定义标签里的 XML 特殊字符要转义`() {
        val out = insertNfoTags("<movie>\n</movie>", listOf("A&B"))!!
        assertTrue(out.contains("<tag>A&amp;B</tag>"))
    }

    @Test
    fun `剧集根元素也能写`() {
        val out = insertNfoTags("<tvshow><title>x</title></tvshow>", listOf("4K"))!!
        // 插在根开始标签之后（最靠前），不在 `</tvshow>` 前
        assertTrue(out.indexOf("<tag>4K</tag>") in 1 until out.indexOf("<title>"))
        assertTrue(out.endsWith("</tvshow>"))
    }

    @Test
    fun `画质类别规划只动被新源断言的类别`() {
        val (add, remove) = planNfoTagChanges(listOf("1080P", "高码率"), listOf("4K"))
        assertEquals(listOf("4K"), add)
        assertEquals(listOf("1080P"), remove)
    }

    /**
     * 刮削器写出的畸形 nfo：开始/结束标签不配对（实测 actor 开 9 闭 10），NfoParser 走到
     * 多余闭合标签就抛异常返回已收到的部分 —— 断点之后的东西读不到。
     * 所以新标签必须插在**根开始标签之后（最靠前）**，而不是 `</movie>` 之前。
     * （pad 实测 abc-123：旧实现插在 `</movie>` 前，文件变了、日志"写入成功"，库里 tags 就是没有。）
     */
    @Test
    fun `畸形 nfo：标签插在根开始标签之后，落在畸形点之前`() {
        val malformed = "<movie>\n  <title>x</title>\n  <actor>a</actor></actor>\n  <tag>1080P</tag>\n</movie>"
        val out = insertNfoTags(malformed, listOf("LTX"))!!
        val added = out.indexOf("<tag>LTX</tag>")
        assertTrue("新标签应紧跟在 <movie> 之后（实际位置 $added）", added in 1 until out.indexOf("<title>"))
        // 新源没断言画质类别 → 旧的 1080P 保守保留
        assertTrue(out.contains("<tag>1080P</tag>"))
    }

    /** 末尾那份"解析器读不到"的同名标签不能让 toAdd 变空，否则永远自愈不了 */
    @Test
    fun `畸形 nfo：末尾的旧标签不算已存在`() {
        val malformed = "<movie>\n<title>x</title>\n</movie>\n<tag>LTX</tag>"
        val out = insertNfoTags(malformed, listOf("LTX"))!!
        val firstClose = out.indexOf("</movie>")
        assertTrue(out.indexOf("<tag>LTX</tag>") < firstClose)
    }

    // ---- genre 槽位（2026-11-20：旧 nfo 常把画质写进 `<genre>1080P</genre>`，
    //      只管 tag 槽位的话换 4K 后 genre 残留 1080P，重扫标签还是 1080P —— "替换没效果"）----

    @Test
    fun `旧画质写在 genre 里时同样被剔除并镜像补写`() {
        val xml = """
            <movie>
              <title>x</title>
              <genre>1080P</genre>
              <genre>剧情</genre>
            </movie>
        """.trimIndent()
        val out = insertNfoTags(xml, listOf("4K"))!!
        assertFalse(out.contains("<genre>1080P</genre>"))
        assertTrue(out.contains("<tag>4K</tag>"))
        // 这套 nfo 用 genre 存画质 → 新画质镜像进 genre（只认 genre 的工具也能看到）
        assertTrue(out.contains("<genre>4K</genre>"))
        // 类别外的 genre 不动
        assertTrue(out.contains("<genre>剧情</genre>"))
    }

    @Test
    fun `genre 里没有画质时不发明 genre 约定`() {
        val xml = "<movie><genre>剧情</genre></movie>"
        val out = insertNfoTags(xml, listOf("4K"))!!
        assertTrue(out.contains("<tag>4K</tag>"))
        assertFalse(out.contains("<genre>4K</genre>"))
    }

    @Test
    fun `新源没断言画质类别时 genre 保守保留`() {
        val xml = "<movie><genre>1080P</genre></movie>"
        val out = insertNfoTags(xml, listOf("高码率"))!!
        assertTrue(out.contains("<genre>1080P</genre>"))
    }

    @Test
    fun `inline 写法的 genre 也能剔除`() {
        val out = insertNfoTags(
            "<movie><genre>1080P</genre><genre>剧情</genre></movie>",
            listOf("4K"),
        )!!
        assertFalse(out.contains("1080P"))
        assertTrue(out.contains("<genre>剧情</genre>"))
    }

    @Test
    fun `新画质与旧 genre 同值时不重复写`() {
        val out = insertNfoTags(
            "<movie><genre>4K</genre></movie>",
            listOf("4K"),
        )!!
        assertEquals(1, Regex("<genre>4K</genre>").findAll(out).count())
    }
}
