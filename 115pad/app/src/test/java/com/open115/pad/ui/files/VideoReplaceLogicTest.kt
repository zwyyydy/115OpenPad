package com.open115.pad.ui.files

import com.open115.pad.data.VideoPlayData
import com.open115.pad.data.VideoUrlEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 视频替换的改名/画质提取纯逻辑：身份对齐、画质尾巴兜底、115 档位 → 分辨率档标签。
 *
 * "新源文件名没带画质尾巴"是常态（很多站下载名就是裸番号），改名不带出画质的话，
 * 详情页画质徽标（从文件名推导）就会跟着原片名错下去 —— 兜底逻辑放 JVM 单测钉死。
 */
class VideoReplaceLogicTest {

    // ---- replaceRenameTarget：画质尾巴兜底（2026-11-20 加） ----

    @Test
    fun `身份不同时对齐原片身份并保留新源尾巴`() {
        assertEquals(
            "abc-123.2160p.WEB-DL.mkv",
            replaceRenameTarget("abc-123-720P.mp4", "别的名字.2160p.WEB-DL.mkv"),
        )
    }

    @Test
    fun `身份一致且名字带画质时不改名`() {
        assertNull(replaceRenameTarget("abc-123-720P.mp4", "abc-123.1080p.HDR.mp4"))
    }

    @Test
    fun `身份一致但新源没画质尾巴时用提取档补齐`() {
        assertEquals(
            "abc-123-4K.mp4",
            replaceRenameTarget("abc-123-720P.mp4", "abc-123.mp4", fallbackTail = "4K"),
        )
    }

    @Test
    fun `没提取到画质时不发明尾巴`() {
        assertNull(replaceRenameTarget("abc-123-720P.mp4", "abc-123.mp4"))
    }

    @Test
    fun `身份不同且新源没尾巴时补提取档`() {
        assertEquals(
            "abc-123-1080P.mp4",
            replaceRenameTarget("abc-123-720P.mp4", "abcd.com@1.mp4", fallbackTail = "1080P"),
        )
    }

    @Test
    fun `新源名字带尾巴时忽略提取档`() {
        // 尾巴非空就信文件名（哪怕没分辨率档）——不把提取档和文件名尾巴混着拼
        assertEquals(
            "abc-123.1080p.WEB-DL.mp4",
            replaceRenameTarget("abc-123-720P.mp4", "abcd.1080p.WEB-DL.mp4", fallbackTail = "4K"),
        )
    }

    @Test
    fun `广告前缀的新源名不污染改名结果`() {
        assertEquals(
            "abc-123-4K.mp4",
            replaceRenameTarget("abc-123-720P.mp4", "abcd.com@1.mp4", fallbackTail = "4K"),
        )
    }

    // ---- formatLabelFromVideoPlay：115 档位表 → 片源分辨率档 ----

    @Test
    fun `最高转码档的标签就是片源分辨率档`() {
        val d = VideoPlayData(
            videoUrls = listOf(
                VideoUrlEntry("u3", 3, 720, 1280),
                VideoUrlEntry("u4", 4, 1080, 1920),
                VideoUrlEntry("u5", 5, 2160, 3840),
            ),
            definitionLabels = mapOf(3 to "720P", 4 to "1080P", 5 to "4K"),
        )
        assertEquals("4K", formatLabelFromVideoPlay(d))
    }

    @Test
    fun `转码档封顶在片源分辨率`() {
        // 720p 源最高只生成 720P 档
        val d = VideoPlayData(
            videoUrls = listOf(VideoUrlEntry("u3", 3, 720, 1280)),
            definitionLabels = mapOf(3 to "720P"),
        )
        assertEquals("720P", formatLabelFromVideoPlay(d))
    }

    @Test
    fun `标签缺失时按最高档宽高推`() {
        val d = VideoPlayData(
            videoUrls = listOf(VideoUrlEntry("u4", 4, 1080, 1920)),
        )
        assertEquals("1080P", formatLabelFromVideoPlay(d))
    }

    @Test
    fun `竖拍视频按短边归档`() {
        val d = VideoPlayData(videoUrls = listOf(VideoUrlEntry("u4", 4, 1920, 1080)))
        assertEquals("1080P", formatLabelFromVideoPlay(d))
    }

    @Test
    fun `只有原画档时按原画宽高推`() {
        val d = VideoPlayData(videoUrls = listOf(VideoUrlEntry("u100", 100, 2160, 3840)))
        assertEquals("4K", formatLabelFromVideoPlay(d))
    }

    @Test
    fun `一个档都没有时返回空`() {
        assertNull(formatLabelFromVideoPlay(VideoPlayData()))
    }

    @Test
    fun `宽高全是零时返回空`() {
        val d = VideoPlayData(
            videoUrls = listOf(VideoUrlEntry("u4", 4, 0, 0)),
            definitionLabels = emptyMap(),
        )
        assertNull(formatLabelFromVideoPlay(d))
    }
}
