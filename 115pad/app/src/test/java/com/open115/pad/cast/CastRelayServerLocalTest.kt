package com.open115.pad.cast

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URI

/**
 * 本地文件投屏的端到端测试：真起中转服务，字节源是一个真文件。
 *
 * 盯的是**电视侧那套语义**（与云端透传同一把尺子）：
 * - 整段 GET 带正确的 Content-Length；
 * - Range 返回 206 + Content-Range，首尾字节必须精确 —— 差一字节电视就黑屏/卡住；
 * - 越界 Range 收敛到文件边界（不 500、不空回）；
 * - HEAD 报总长度但不发 body（不少电视播前先问一次）；
 * - 长度未知的源（pipe 型 provider）降级成 200 + 不声明长度，仍要能整段放完。
 */
class CastRelayServerLocalTest {

    /**
     * 用普通文件实现 [LocalSource]：与生产的 [UriLocalSource] 同一套"按 offset 开流"契约，
     * 这样范围语义可以完全在 JVM 上验证，不需要 Android 框架。
     */
    private class FileLocalSource(
        private val file: File,
        private val knownLength: Boolean = true,
    ) : LocalSource {
        override fun length(): Long = if (knownLength) file.length() else -1L

        override fun openAt(offset: Long): InputStream {
            val raf = RandomAccessFile(file, "r")
            raf.seek(offset)
            return object : InputStream() {
                override fun read(): Int = raf.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = raf.read(b, off, len)
                override fun close() = raf.close()
            }
        }
    }

    private val data = ByteArray(1000) { (it % 251).toByte() }
    private val http = OkHttpClient()
    private lateinit var file: File
    private var relay: CastRelayServer? = null
    private lateinit var url: String

    @Before
    fun setUp() {
        // 没有局域网 IPv4（纯离线的 CI/容器）时中转本身就拒绝启动，跳过用例
        assumeNotNull(lanIpv4())
        file = File.createTempFile("cast-local", ".mp4").apply {
            writeBytes(data)
            deleteOnExit()
        }
        val r = CastRelayServer(http)
        val full = r.start(
            sourceUrl = "",
            fileName = "local.mp4",
            mime = "video/mp4",
            localSource = FileLocalSource(file),
        )
        relay = r
        url = loopbackUrl(full)
    }

    @After
    fun tearDown() {
        relay?.stop()
        runCatching { file.delete() }
    }

    // ---------------- 用例 ----------------

    @Test
    fun fullGetReturnsWholeFile() {
        val resp = get(null)
        resp.use {
            assertEquals(200, it.code)
            assertEquals("bytes", it.header("Accept-Ranges"))
            assertEquals("video/mp4", it.header("Content-Type"))
            assertEquals(data.size.toLong(), it.body!!.contentLength())
            assertArrayEquals(data, it.body!!.bytes())
        }
    }

    @Test
    fun rangeReturnsExactSlice() {
        val resp = get("bytes=100-199")
        resp.use {
            assertEquals(206, it.code)
            assertEquals("bytes 100-199/1000", it.header("Content-Range"))
            assertEquals(100L, it.body!!.contentLength())
            assertArrayEquals(data.copyOfRange(100, 200), it.body!!.bytes())
        }
    }

    @Test
    fun openEndedRangeGoesToEof() {
        val resp = get("bytes=900-")
        resp.use {
            assertEquals(206, it.code)
            assertEquals("bytes 900-999/1000", it.header("Content-Range"))
            assertEquals(100L, it.body!!.contentLength())
            assertArrayEquals(data.copyOfRange(900, 1000), it.body!!.bytes())
        }
    }

    @Test
    fun rangePastEofClampsToLastByte() {
        val resp = get("bytes=990-5000")
        resp.use {
            assertEquals(206, it.code)
            assertEquals("bytes 990-999/1000", it.header("Content-Range"))
            assertEquals(10L, it.body!!.contentLength())
            assertArrayEquals(data.copyOfRange(990, 1000), it.body!!.bytes())
        }
    }

    @Test
    fun rangeStartPastEofGivesLastByte() {
        // 起点越界：压到最后一个字节而不是 500 / 空 body（有些盒子会发超长片尾的 Range）
        val resp = get("bytes=5000-")
        resp.use {
            assertEquals(206, it.code)
            assertEquals("bytes 999-999/1000", it.header("Content-Range"))
            assertEquals(1L, it.body!!.contentLength())
            assertArrayEquals(data.copyOfRange(999, 1000), it.body!!.bytes())
        }
    }

    @Test
    fun headReportsTotalWithoutBody() {
        val resp = http.newCall(
            Request.Builder().url(url).head().build(),
        ).execute()
        resp.use {
            assertEquals(200, it.code)
            assertEquals("bytes", it.header("Accept-Ranges"))
            // OkHttp 对 HEAD 的 ResponseBody 恒为空（contentLength=0），长度只能看头
            assertEquals("1000", it.header("Content-Length"))
            assertEquals(0, it.body!!.bytes().size)
        }
    }

    @Test
    fun unknownLengthStillStreamsWholeFile() {
        // 长度未知（pipe 型 provider）：只能 200 整传，但字节必须完整、不能少
        relay?.stop()
        val r = CastRelayServer(http)
        relay = r
        val full = r.start(
            sourceUrl = "",
            fileName = "local.mp4",
            mime = "video/mp4",
            localSource = FileLocalSource(file, knownLength = false),
        )
        val resp = http.newCall(Request.Builder().url(loopbackUrl(full)).build()).execute()
        resp.use {
            assertEquals(200, it.code)
            assertEquals("none", it.header("Accept-Ranges"))
            assertArrayEquals(data, it.body!!.bytes())
        }
    }

    @Test
    fun wrongTokenIs404() {
        // 本地源也不能让同一 Wi-Fi 下的其它设备猜到地址就拉
        val bad = url.replace(Regex("/[0-9a-f]{16}/"), "/deadbeefdeadbeef/")
        assertTrue(bad != url)
        val resp = http.newCall(Request.Builder().url(bad).build()).execute()
        resp.use { assertEquals(404, it.code) }
    }

    // ---------------- 工具 ----------------

    private fun get(range: String?): Response {
        val b = Request.Builder().url(url)
        if (range != null) b.header("Range", range)
        val resp = http.newCall(b.build()).execute()
        // 让调用方 use{} 关掉 body，这里只做一次非空断言
        assertTrue(resp.body != null)
        return resp
    }

    /** 用回环访问：服务器绑的是 0.0.0.0，两种地址等价，回环不受本机防火墙影响 */
    private fun loopbackUrl(full: String): String {
        val uri = URI(full)
        return "http://127.0.0.1:${uri.port}${uri.rawPath}"
    }
}
