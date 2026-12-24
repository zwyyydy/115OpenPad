package com.open115.pad.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "云端转码未就绪"的判据。
 *
 * 判错的代价两边都不小：判成 true —— 网络/鉴权类故障（签名校验失败、token 过期）会被
 * 当成"没转码档"悄悄退原盘，把一个本该报出来的问题藏掉；判成 false —— 明明原文件能播
 * （投屏就是这么播的）却整页只留一行报错。
 *
 * 实测样本：abc-123.mp4 的 `open/video/play` 回 `state=false`、
 * message = `本视频正在云端转码中，请耐心等待`，入库一周后仍然如此。
 */
class TranscodePendingMessageTest {

    @Test
    fun `115 的转码中文案 → 转码档不可用`() {
        assertTrue(isTranscodePendingMessage("本视频正在云端转码中，请耐心等待"))
    }

    @Test
    fun `英文文案里出现 transcod → 同样按转码处理`() {
        assertTrue(isTranscodePendingMessage("Video is being transcoded, please wait"))
    }

    @Test
    fun `签名校验失败不是转码问题`() {
        assertFalse(isTranscodePendingMessage("签名校验失败"))
    }

    @Test
    fun `空与 null 都不算转码问题`() {
        assertFalse(isTranscodePendingMessage(null))
        assertFalse(isTranscodePendingMessage(""))
    }
}
