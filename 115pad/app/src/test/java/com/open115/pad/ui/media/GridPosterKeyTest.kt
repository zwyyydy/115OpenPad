package com.open115.pad.ui.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 海报网格卡与详情页共用的那把内存键。
 *
 * 这把键是"首帧直接复用卡片那张已解码位图"的全部约定：两边算法必须给出**同一个字符串**，
 * 而它必须随"这张图是哪张"变化 —— 否则详情页首帧会命中另一部片的海报。
 */
class GridPosterKeyTest {

    private fun key(pick: String?, model: Any) = gridPosterMemKey(pick, model)

    @Test
    fun `同一张落盘图在网格与详情两侧得到同一把键`() {
        val path = "img_123456.bin"
        // 两侧传的 pick_code 可能一个是海报的、一个是背景裁的（兜底海报），路径决定身份
        assertEquals(key("abc", path), key("xyz", path))
        // 模型可以是 String 也可以是 File：都按 toString（路径本身）入键
        assertEquals(key(null, path), key(null, java.io.File(path)))
    }

    @Test
    fun `不同海报或同一海报换图后键不同`() {
        assertNotEquals(
            key("abc", "/cache/img_1.bin"),
            key("abc", "/cache/img_2.bin"),
        )
    }

    @Test
    fun `直链模型退回用 pick_code 当键`() {
        // 缓存关掉时模型是带签名的直链、每次解析都变 → 用 pick_code 才能两侧对上
        val url = "https://example.com/poster.jpg?sign=aaa"
        assertEquals("mposter|abc", key("abc", url))
        assertEquals("mposter|abc", key("abc", "https://example.com/poster.jpg?sign=bbb"))
        assertNotEquals(key("abc", url), key("other", url))
        // 没有 pick_code 时空键也不能让两部片撞在 "mposter|null" 上
        assertEquals("mposter|$url", key(null, url))
    }

    @Test
    fun `本地路径与直链不共用命名空间`() {
        assertNotEquals(key("abc", "/cache/img_1.bin"), key("abc", "https://x/img_1.bin"))
    }
}
