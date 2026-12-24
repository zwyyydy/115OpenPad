package com.open115.pad.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.UUID

/**
 * 宽幅预览条的两件事：**抽几帧 / 抽在哪**，以及**本地缓存怎么存**。
 *
 * 这一段没有真机能替：帧数算错、取样点扎堆在同一个分片、旧张不删，都只会在界面上表现为
 * "这条预览条看着怪"，很难一眼归因，所以判据钉成用例。
 */
class VideoPreviewStripTest {

    // ---- 帧数：与片长正相关，夹在 [2, 10] ----

    @Test
    fun `帧数随片长增加并被夹在 2 到 10`() {
        assertEquals(2, stripFrameCount(0)) // 时长未知按最少
        assertEquals(2, stripFrameCount(96)) // 实测样本：VR 测试片 96 秒
        assertEquals(2, stripFrameCount(300)) // 正好 5 分钟 → 1 帧，夹到 2
        assertEquals(2, stripFrameCount(600))
        assertEquals(3, stripFrameCount(900))
        assertEquals(5, stripFrameCount(1500))
        assertEquals(10, stripFrameCount(3000))
        assertEquals(10, stripFrameCount(6060)) // 实测样本：杜比视界测试片 101 分钟 → 到顶
        assertEquals(2, stripFrameCount(-1))
    }

    // ---- 取样点：均分取中点 ----

    @Test
    fun `取样点均分且不贴首尾`() {
        assertEquals(listOf(0.25, 0.75), stripFractions(2))
        assertEquals(listOf(0.125, 0.375, 0.625, 0.875), stripFractions(4))
        val ten = stripFractions(10)
        assertEquals(10, ten.size)
        assertEquals(0.05, ten.first(), 1e-9)
        assertEquals(0.95, ten.last(), 1e-9)
        assertTrue(ten.all { it > 0.0 && it < 1.0 })
        // 越界入参不能抛：0 张没有意义，按 1 张处理；超过上限按上限
        assertEquals(listOf(0.5), stripFractions(0))
        assertEquals(10, stripFractions(99).size)
    }

    // ---- 帧 ↔ 时间戳：双击跳进度与放大浮层都吃这一份换算（显示侧与生成侧同源）----

    @Test
    fun `帧对应的时间戳按生成时的比例换算`() {
        // 10 分钟的片 → 2 帧（比例 0.25/0.75）→ 150s / 450s
        assertEquals(150_000L, stripFrameStartMs(0, 2, 600))
        assertEquals(450_000L, stripFrameStartMs(1, 2, 600))
        // 50 分钟 → 10 帧：index 2 = 0.25 → 750s
        assertEquals(750_000L, stripFrameStartMs(2, 10, 3000))
        // 本机张数比"片长该有的"少（尾部几帧抓挂了）：已落盘的帧仍按生成时的比例对位，
        // 不是按本机张数重新均分（那样时间戳就错位了）
        // 25 分钟的片该有 5 帧，只落了 2 张 → index 1 = 0.3 → 450s（不是 0.75）
        assertEquals(450_000L, stripFrameStartMs(1, 2, 1500))
        // 片长未知：跳不了（返回 null）；比例退回按实际张数均分
        assertNull(stripFrameStartMs(0, 2, 0))
        assertEquals(0.25, stripFrameFraction(0, 2, 0), 1e-9)
        // 越界兜底不越时长：比例夹在 0~1
        assertTrue(stripFrameFraction(9, 3, 600) in 0.0..1.0)
    }

    // ---- 按分片去重：短视频取 10 帧只该落在少数几个分片上 ----

    @Test
    fun `短视频取多帧会反复落在同几个分片上`() {
        // 25 秒的片子（10 + 10 + 5），要 10 帧 → 取样点必然重压在同三个分片上        // 25 秒的片子（10 + 10 + 5），要 10 帧 → 取样点必然重压在同三个分片上
        val p = parseHlsPlaylist(MEDIA_25S, "https://c/x/video-1080p.m3u8")
        val idx = stripFractions(10).map { segmentIndexOf(p.segments, it) }
        assertTrue(idx.all { it != null && it in 0..2 })
        // 去重的意义就在这里：10 次取样只对应 3 个分片 → 只拉 3 次字节、解 3 次码
        assertEquals(3, idx.filterNotNull().distinct().size)
    }

    @Test
    fun `取样点对应的分片包含该时刻`() {
        val p = parseHlsPlaylist(MEDIA_25S, "https://c/x/video-1080p.m3u8")
        // 总长 25s：30% = 7.5s → 第一片；60% = 15s → 第二片；100% 不越界 → 最后一片
        assertEquals(0, segmentIndexOf(p.segments, 0.3))
        assertEquals(1, segmentIndexOf(p.segments, 0.6))
        assertEquals(2, segmentIndexOf(p.segments, 1.0))
        assertNull(segmentIndexOf(emptyList(), 0.5))
    }

    // ---- 本地缓存：封面一个目录、预览条一个目录，写少要把尾巴删掉 ----

    @Test
    fun `写预览条能查到帧数，写少时旧张被删掉`() {
        val store = VideoPreviewStore(newTempDir())
        val pc = "pick-code-A"
        assertEquals(0, store.stripCount(pc))

        assertEquals(4, store.putStrip(pc, List(4) { bytes(100 + it) }))
        assertEquals(4, store.stripCount(pc))
        assertTrue(store.stripFileFor(pc, 3).isFile)
        assertFalse(store.stripFileFor(pc, 4).exists())

        // 重新抓：帧数变少（换了更短的源），第 4 张不能留成尾巴
        assertNotified(store, pc) {
            assertEquals(2, store.putStrip(pc, List(2) { bytes(50) }))
        }
        assertEquals(2, store.stripCount(pc))
        assertFalse(store.stripFileFor(pc, 2).exists())
        assertFalse(store.stripFileFor(pc, 3).exists())
    }

    @Test
    fun `没抓到的位跳过，封面与预览条分别计数`() {
        val store = VideoPreviewStore(newTempDir())
        val pc = "pick-code-B"
        store.put(pc, bytes(5000))
        assertTrue(store.has(pc))
        assertEquals(0, store.stripCount("别的片"))

        // 中间两位没抓到：写进去的只有第 0、2 张，索引按"最大序号 + 1"算（预览条允许中间缺）
        val written = store.putStrip(pc, listOf(bytes(10), null, bytes(10)))
        assertEquals(2, written)
        assertEquals(3, store.stripCount(pc))
        assertFalse(store.stripFileFor(pc, 1).exists())

        val v = store.version.value
        assertEquals(5000L + 20L, store.sizeBytes())
        store.clear()
        assertEquals(0, store.stripCount(pc))
        assertEquals(0L, store.sizeBytes())
        assertTrue(store.version.value > v)
    }

    // ---- 上限：超了从最旧的开始清，清到上限的 90% 就停 ----

    @Test
    fun `超上限时从最旧的整组删，删到上限的 90% 就停`() {
        // 上限先放到很大，把 6 部片各一张封面（250B）摆好、mtime 明确排好，再调小上限手动剪一次
        var limit = Long.MAX_VALUE
        val store = VideoPreviewStore(newTempDir(), maxBytes = { limit })
        val codes = (0 until 6).map { "pc-$it" }
        codes.forEachIndexed { i, pc ->
            store.put(pc, ByteArray(250) { 7 })
            store.fileFor(pc).setLastModified(1_000_000L + i * 1000L)
        }
        assertEquals(1500L, store.sizeBytes())

        limit = 1000L
        store.prune()
        // 1500B → 删最旧的三张到 750B（≤ 900 = 上限的 90%），不是只删到 1000B
        assertEquals(listOf("pc-3", "pc-4", "pc-5"), codes.filter { store.has(it) })
        assertEquals(750L, store.sizeBytes())
    }

    @Test
    fun `写入路径自己触发淘汰，之后一直不超过上限`() {
        val store = VideoPreviewStore(newTempDir(), maxBytes = { 1000L })
        val codes = (0 until 6).map { "pc-$it" }
        codes.forEachIndexed { i, pc ->
            store.put(pc, ByteArray(250) { 7 })
            store.fileFor(pc).setLastModified(1_000_000L + i * 1000L)
        }
        assertTrue(store.sizeBytes() <= 1000L)
        assertFalse(store.has("pc-0"))   // 最早的先走
        assertTrue(store.has("pc-5"))    // 最新的留着
    }

    @Test
    fun `上限 0 视为不限制，不外删`() {
        val store = VideoPreviewStore(newTempDir(), maxBytes = { 0L })
        store.put("pc-a", ByteArray(5000) { 7 })
        assertTrue(store.has("pc-a"))
    }

    @Test
    fun `同一部片的封面与预览条一起被淘汰，不留半条预览条`() {
        var limit = Long.MAX_VALUE
        val store = VideoPreviewStore(newTempDir(), maxBytes = { limit })
        val old = "pc-old"
        store.put(old, ByteArray(300) { 7 })
        store.putStrip(old, List(4) { ByteArray(100) { 7 } })
        // 整组都算"很久没看"（封面、预览条都摆成旧时间）
        store.fileFor(old).setLastModified(1_000_000L)
        store.stripFiles(old).forEachIndexed { i, f -> f.setLastModified(1_000_001L + i) }
        store.put("pc-new", ByteArray(300) { 7 })          // 新的那部
        assertEquals(1000L, store.sizeBytes())               // 旧组 300+400，新组 300
        assertEquals(4, store.stripCount(old))

        limit = 500L                                          // 700 > 500 → 删最旧那组
        store.prune()
        // ★整组走：封面和 4 张预览条全没了，不是只删掉几张留下"半条有洞的预览条"
        assertFalse(store.has(old))
        assertEquals(0, store.stripCount(old))                // 索引跟着失效重算
        assertTrue(store.has("pc-new"))
        assertTrue(store.sizeBytes() <= 450L)
    }

    @Test
    fun `按 pick_code 删除：只动点名的那部片，别的片一个不碰`() {
        val store = VideoPreviewStore(newTempDir())            // 默认上限，别让淘汰掺进来
        store.put("pc-a", bytes(500))
        store.putStrip("pc-a", List(3) { bytes(100) })
        store.put("pc-b", bytes(400))
        store.putStrip("pc-b", List(2) { bytes(90) })
        assertEquals(3, store.stripCount("pc-a"))
        assertEquals(2, store.stripCount("pc-b"))

        // 封面 + 3 张条 = 4 个文件
        assertNotified(store, "pc-a") {
            assertEquals(4, store.deleteFor(listOf("pc-a")))
        }
        assertFalse(store.has("pc-a"))
        assertEquals(0, store.stripCount("pc-a"))             // 索引要重算（不是还报着 3）

        // 没点名的片原封不动
        assertTrue(store.has("pc-b"))
        assertEquals(2, store.stripCount("pc-b"))
        assertEquals(400L + 180L, store.sizeBytes())

        // 空集合/空白串不误删
        assertEquals(0, store.deleteFor(emptyList()))
        assertEquals(0, store.deleteFor(listOf("   ")))
        assertTrue(store.has("pc-b"))
    }

    @Test
    fun `按 pick_code 批量删除时认文件不认索引`() {
        val store = VideoPreviewStore(newTempDir())
        store.put("pc-1", bytes(300))
        store.putStrip("pc-1", List(2) { bytes(100) })
        store.put("pc-2", bytes(300))
        store.putStrip("pc-2", List(3) { bytes(100) })
        store.put("pc-3", bytes(300))

        // 故意一次都不问 stripCount（内存索引还没建起来）就删 —— 删除按文件名认哈希，
        // 不依赖那个索引：文件页/回收站一次删一批，索引没热起来也得删干净
        // 封面 2 + 预览条 5 = 7 个文件
        assertEquals(7, store.deleteFor(listOf("pc-1", "pc-2")))
        assertEquals(0, store.stripCount("pc-1"))
        assertEquals(0, store.stripCount("pc-2"))
        assertTrue(store.has("pc-3"))
        assertEquals(300L, store.sizeBytes())
    }

    // ---- 选帧 v2 的缓存格式：文件名带实际分片起始毫秒，旧命名仍可读 ----

    @Test
    fun `v2 预览条落盘起始毫秒，旧缓存不算 v2`() {
        val store = VideoPreviewStore(newTempDir())
        val pc = "pick-code-v2"
        // 旧命名（不传 startsMs）→ 能读出帧数，但没有起始毫秒、不算 v2
        assertEquals(2, store.putStrip(pc, List(2) { bytes(100) }))
        assertEquals(2, store.stripCount(pc))
        assertFalse(store.isStripV2(pc))
        assertNull(store.stripStartMs(pc, 0))

        // 同一部片重写为 v2：旧命名的两张必须被清掉，不能新旧混在一起
        assertEquals(3, store.putStrip(pc, List(3) { bytes(120) }, listOf(12_000L, 48_000L, 95_000L)))
        assertEquals(3, store.stripCount(pc))
        assertTrue(store.isStripV2(pc))
        assertEquals(listOf(12_000L, 48_000L, 95_000L), (0 until 3).map { store.stripStartMs(pc, it) })
        assertTrue(store.stripFileFor(pc, 1).name.contains("_48000.jpg"))
        assertTrue(store.stripFileFor(pc, 1).isFile)
        val hash = pc.hashCode()
        assertFalse(File(store.stripDir(), "vs_${hash}_0.jpg").exists())
        assertEquals(3, store.stripFiles(pc).size)
    }

    @Test
    fun `旧缓存被 v2 重写时删掉旧文件，空位也不留残影`() {
        val store = VideoPreviewStore(newTempDir())
        val pc = "pick-code-rewrite"
        store.putStrip(pc, List(4) { bytes(100) }, listOf(10_000L, 30_000L, 64_000L, 85_000L))
        assertEquals(4, store.stripCount(pc))
        // 换成两帧（新的起始毫秒）：旧的 4 个文件全清掉，索引只剩 2
        assertEquals(2, store.putStrip(pc, List(2) { bytes(90) }, listOf(15_000L, 70_000L)))
        assertEquals(2, store.stripCount(pc))
        assertEquals(listOf(15_000L, 70_000L), (0 until 2).map { store.stripStartMs(pc, it) })
        assertFalse(store.stripFileFor(pc, 2).exists())
        assertEquals(2, store.stripFiles(pc).size)

        // 中间空位：listOf(bytes, null, bytes) 在 v2 下也允许，空位不残留旧图
        assertEquals(2, store.putStrip(pc, listOf(bytes(20), null, bytes(30)), listOf(5_000L, 55_000L, 90_000L)))
        assertEquals(3, store.stripCount(pc))
        assertEquals(2, store.stripFiles(pc).size)
        assertNull(store.stripStartMs(pc, 1))
    }

    @Test
    fun `放大浮层取样比例按落盘起始毫秒算，没有起始毫秒退回旧比例`() {
        val store = VideoPreviewStore(newTempDir())
        val pc = "pick-code-frac"
        store.putStrip(pc, List(2) { bytes(100) }, listOf(30_000L, 150_000L))
        // 600 秒的片：30s → (30000+1)/600000，加 1ms 避开分片边界浮点误差
        assertEquals(30_001.0 / 600_000.0, store.stripFractionFor(pc, 0, 2, 600), 1e-12)
        assertEquals(150_001.0 / 600_000.0, store.stripFractionFor(pc, 1, 2, 600), 1e-12)
        // 片长未知：退回 v1 比例（2 帧 → index 0 = 0.25）
        assertEquals(0.25, store.stripFractionFor(pc, 0, 2, 0), 1e-9)
        // 旧缓存（没有起始毫秒）：同样退回 v1 比例
        val legacy = "pick-code-legacy-frac"
        store.putStrip(legacy, List(2) { bytes(100) })
        assertEquals(0.25, store.stripFractionFor(legacy, 0, 2, 600), 1e-9)
    }

    private fun bytes(n: Int) = ByteArray(n) { 7 }

    /**
     * 断言这次写入通知到了"关心它的那一行"。
     *
     * 写入侧现在走 [VideoPreviewStore.touched]（pick_code 哈希的 SharedFlow），
     * `version` 只表达"清空/淘汰这种说不清是哪一张"的整体失效 —— 列表页据此只重算自己那一行，
     * 批量生成时不再把整列表唤醒 N 轮。所以这里要验的是 touched，不是 version。
     */
    private fun assertNotified(store: VideoPreviewStore, pickCode: String, block: () -> Unit) {
        runBlocking {
            val got = Collections.synchronizedList(mutableListOf<Int>())
            // UNDISPATCHED：launch 立刻跑到 collect 的挂起点，订阅先建立再触发写入，
            // 否则 SharedFlow（replay=0）会把这次发射丢掉
            val job = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                store.touched.collect { got += it }
            }
            try {
                block()
                withTimeout(2_000) {
                    while (!got.contains(pickCode.hashCode())) delay(5)
                }
            } finally {
                job.cancel()
            }
            assertTrue("没收到 $pickCode 的变更通知", got.contains(pickCode.hashCode()))
        }
    }

    private fun newTempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "vstrip-test-" + UUID.randomUUID()).apply {
            mkdirs()
            deleteOnExit()
        }

    private companion object {
        val MEDIA_25S = """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.000000,
            /abcdef1234567890/video-1080p/video-00001.ts
            #EXTINF:10.000000,
            /abcdef1234567890/video-1080p/video-00002.ts
            #EXTINF:5.000000,
            /abcdef1234567890/video-1080p/video-00003.ts
        """.trimIndent()
    }
}
