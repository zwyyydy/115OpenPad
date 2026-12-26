package com.open115.pad.player

import com.open115.pad.data.PlaylistEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistQueueKeysTest {

    private fun entry(fid: String?, pc: String) =
        PlaylistEntry(pc = pc, fn = "$pc.mp4", fid = fid)

    @Test
    fun `无重复时直接使用 fid 或 pc`() {
        val out = playlistQueueKeys(
            listOf(
                entry(fid = "f1", pc = "pc1"),
                entry(fid = null, pc = "pc2"),
            ),
        )
        assertEquals(listOf("f1", "pc2"), out)
    }

    @Test
    fun `同一片跨库重复进入队列时补序号消歧`() {
        val out = playlistQueueKeys(
            listOf(
                entry(fid = "f1", pc = "pc1"),
                entry(fid = "f1", pc = "pc1"),
                entry(fid = null, pc = "pc2"),
                entry(fid = null, pc = "pc2"),
            ),
        )
        assertEquals(listOf("f1", "f1#2", "pc2", "pc2#2"), out)
        assertEquals(out.size, out.toSet().size)
    }

    @Test
    fun `fid 与 pc 撞名时同样消歧`() {
        val out = playlistQueueKeys(
            listOf(
                entry(fid = "x", pc = "a"),
                entry(fid = null, pc = "x"),
            ),
        )
        assertEquals(listOf("x", "x#2"), out)
    }

    @Test
    fun `空队列返回空列表`() {
        assertEquals(emptyList<String>(), playlistQueueKeys(emptyList()))
    }
}
