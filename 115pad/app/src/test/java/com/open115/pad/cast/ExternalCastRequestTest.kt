package com.open115.pad.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器插件 → 本机投屏接口（`/cast`）的请求解析。
 *
 * 端点吃的是**浏览器侧拼出来的 JSON**，字段名一旦对不上（`referer` 写成 `referrer`）
 * 就是"点了没反应"或"403"，而 App 侧不会有任何报错 —— 用测试把字段名钉死。
 */
class ExternalCastRequestTest {

    @Test
    fun `POST 请求体：地址与三个鉴权头都要原样进来`() {
        val body = """
            {"url":"https://cdn.example.com/a.m3u8?sign=1&t=2","title":"第 1 集",
             "referer":"https://site.example/watch/1","cookie":"sid=abc; hd=1",
             "ua":"Mozilla/5.0 (Linux; Android 14)","mime":"application/x-mpegURL"}
        """.trimIndent()
        val req = ExternalCast.parseJson(body)!!
        assertEquals("https://cdn.example.com/a.m3u8?sign=1&t=2", req.url)
        assertEquals("第 1 集", req.title)
        assertEquals("https://site.example/watch/1", req.referer)
        assertEquals("sid=abc; hd=1", req.cookie)
        assertEquals("Mozilla/5.0 (Linux; Android 14)", req.ua)
        assertEquals("application/x-mpegURL", req.mime)
    }

    @Test
    fun `GET 兜底：query 里的同名参数照样解析`() {
        val req = ExternalCast.fromQuery(
            mapOf(
                "url" to "https://cdn.example.com/b.mp4",
                "title" to "第 2 集",
                "referer" to "https://site.example/watch/2",
                "cookie" to "sid=def",
                "ua" to "Mozilla/5.0",
                "mime" to "video/mp4",
            ),
        )!!
        assertEquals("https://cdn.example.com/b.mp4", req.url)
        assertEquals("https://site.example/watch/2", req.referer)
        assertEquals("sid=def", req.cookie)
        // 缺省值必须是"不中转"
        assertTrue(!req.relay)
        assertEquals("", req.device)
    }

    @Test
    fun `url 缺失或格式坏掉时解析失败（端点会回 400，而不是去播一个空地址）`() {
        assertNull(ExternalCast.parseJson("""{"title":"没有 url"}"""))
        assertNull(ExternalCast.parseJson("not json"))
        assertNull(ExternalCast.fromQuery(emptyMap()))
    }
}
