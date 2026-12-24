package com.open115.pad.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class SubtitleCacheTest {

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "subtitle-cache-test-" + UUID.randomUUID()).apply {
            mkdirs()
            deleteOnExit()
        }

    private fun sample(text: String) = text.toByteArray(Charsets.UTF_8)

    private fun cfg(title: String = "简体中文") =
        SubtitleCfg(url = "", mime = "application/x-subrip", language = "zh", title = title)

    @Test
    fun `同一视频命中缓存并跨实例保留`() {
        val dir = tempDir()
        val bytes = sample("1\n00:00:00,000 --> 00:00:01,000\n你好\n")
        val cache = SubtitleCache(dir, maxBytes = 1024)
        val file = cache.put("pc-1", cfg(), bytes, "SRT")
        assertNotNull(file)
        assertTrue(file!!.isFile)

        val hit = cache.get("pc-1")
        assertNotNull(hit)
        assertArrayEquals(bytes, hit!!.bytes)
        assertEquals("application/x-subrip", hit.mime)
        assertEquals("zh", hit.language)
        assertEquals("简体中文", hit.title)
        assertEquals("srt", hit.ext)
        assertEquals(hit.file.absolutePath, file.absolutePath)

        // 新实例模拟下次启动：从 index.json 恢复，不依赖内存
        val reopened = SubtitleCache(dir, maxBytes = 1024)
        assertArrayEquals(bytes, reopened.get("pc-1")?.bytes)
    }

    @Test
    fun `同一视频重新选字幕覆盖旧条目并删旧文件`() {
        val dir = tempDir()
        val cache = SubtitleCache(dir, maxBytes = 1024)
        val oldFile = cache.put("pc-1", cfg("旧字幕"), sample("old"), "srt")!!
        val newBytes = sample("new")
        val newFile = cache.put("pc-1", cfg("新字幕"), newBytes, "ass")!!
        assertFalse(oldFile.exists())
        assertEquals("ass", newFile.extension)

        val hit = cache.get("pc-1")!!
        assertEquals("新字幕", hit.title)
        assertEquals("ass", hit.ext)
        assertArrayEquals(newBytes, hit.bytes)
        assertFalse(File(dir, oldFile.name).exists())
    }

    @Test
    fun `超过上限时淘汰最久未用的字幕并遵守 5MB 预算`() {
        val dir = tempDir()
        val cache = SubtitleCache(dir, maxBytes = 10)
        cache.put("pc-a", cfg("A"), ByteArray(4) { 1 }, "srt")
        cache.put("pc-b", cfg("B"), ByteArray(3) { 2 }, "srt")
        assertNotNull(cache.get("pc-a")) // 访问 A → A 变成最近使用

        cache.put("pc-c", cfg("C"), ByteArray(4) { 3 }, "srt") // 4+3+4=11 > 10，应淘汰 B
        assertNull(cache.get("pc-b"))
        assertNotNull(cache.get("pc-a"))
        assertNotNull(cache.get("pc-c"))
        assertEquals(8L, cache.sizeBytes())
    }

    @Test
    fun `单条超过总预算不缓存且不影响已有内容`() {
        val dir = tempDir()
        val cache = SubtitleCache(dir, maxBytes = 8)
        assertNotNull(cache.put("pc-a", cfg(), ByteArray(4) { 1 }, "srt"))
        assertNull(cache.put("pc-big", cfg(), ByteArray(9) { 2 }, "srt"))
        assertNull(cache.get("pc-big"))
        assertNotNull(cache.get("pc-a"))
        assertEquals(4L, cache.sizeBytes())
    }

    @Test
    fun `文件丢失时摘掉条目并返回空`() {
        val dir = tempDir()
        val cache = SubtitleCache(dir, maxBytes = 1024)
        val file = cache.put("pc-damaged", cfg(), sample("subtitle"), "srt")!!
        assertTrue(file.delete())
        assertNull(cache.get("pc-damaged"))
        assertEquals(0L, cache.sizeBytes())

        // 删除也走同一套条目/文件清理
        val file2 = cache.put("pc-remove", cfg(), sample("subtitle-2"), "srt")!!
        cache.remove("pc-remove")
        assertFalse(file2.exists())
        assertNull(cache.get("pc-remove"))
    }
}
