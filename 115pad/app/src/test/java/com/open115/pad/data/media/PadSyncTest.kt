package com.open115.pad.data.media

import com.open115.pad.data.PathNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流水线同步（[PadSync]）里那几段**纯逻辑**：信号解析、游标过滤、路径归属、逐级上溯。
 *
 * 抽出来测的理由：这几段各自都有一个"错了很难当场发现"的失效方式 ——
 *  - 信号读错：这一批变动的目录全丢，App 那边表现为"服务器明明刮完了，媒体库没动"；
 *  - 游标比错：要么重复处理（每次轮询都把同一批目录排一遍），要么**永远跳过**新信号；
 *  - 路径归属算错：变动的目录被丢给错误的库（甚至丢掉），条目进不了海报墙。
 *
 * 需要真网络/真库的那一半（列目录、换 cid、清缓存、入队）不在这里测 —— 真机手测更实在。
 */
class PadSyncTest {

    // ---- 信号解析 ----

    @Test
    fun `解析服务器写的信号`() {
        val s = parseSignal(
            """
            {
              "v": 1, "ts": "2026-09-28T10:31:38", "source": "pipeline", "run": "20260928-103138",
              "codes": ["abc-123"], "actors": ["演员名"],
              "dirs": ["/媒体库根/子目录/演员名/abc-123 演员名", "/媒体库根/failed"],
              "gone": ["/媒体库根/abc-123"]
            }
            """.trimIndent(),
        )!!
        assertEquals("20260928-103138", s.run)
        assertEquals(listOf("/媒体库根/子目录/演员名/abc-123 演员名", "/媒体库根/failed"), s.dirs)
        assertEquals(listOf("/媒体库根/abc-123"), s.gone)
        assertEquals(listOf("abc-123"), s.codes)
    }

    @Test
    fun `信号里多出不认识的字段也能读`() {
        // 服务器以后加字段（补上来的版本比 App 新）不该让整批信号读不出来
        val s = parseSignal("""{"run":"x","dirs":["/a"],"futureField":{"deep":1}}""")!!
        assertEquals(listOf("/a"), s.dirs)
        assertTrue(s.gone.isEmpty())
    }

    @Test
    fun `只有一个 run 的骨架信号_读出来是空目录而不是 null`() {
        // 服务器加了"只报进度、没有目录变更"的信号时，App 不该把它当坏文件退化成整库扫描
        val s = parseSignal("""{"v":1,"run":"20260928-103138"}""")!!
        assertTrue(s.dirs.isEmpty())
        assertTrue(s.gone.isEmpty())
    }

    @Test
    fun `格式坏的信号解析成 null_由上层退化成整库扫描`() {
        assertNull(parseSignal("""{"run": """))
        assertNull(parseSignal("不是 JSON"))
        assertNull(parseSignal(""))
    }

    // ---- 游标 ----

    @Test
    fun `游标只放行更新的信号_并按时间序处理`() {
        val names = listOf("20260928-104000.json", "20260928-103000.json", "20260928-102000.json")
        assertEquals(
            listOf("20260928-103000.json", "20260928-104000.json"),
            newSignalNames(cursor = "20260928-102000.json", names = names),
        )
    }

    @Test
    fun `游标为空时全部算新`() {
        assertEquals(listOf("a.json"), newSignalNames(cursor = "", names = listOf("a.json")))
    }

    @Test
    fun `已经处理过的游标不放行任何东西`() {
        assertTrue(newSignalNames("20260928-104000.json", listOf("20260928-104000.json")).isEmpty())
    }

    @Test
    fun `非 json 的文件不算信号`() {
        assertTrue(newSignalNames("", listOf("readme.txt", ".DS_Store", "tmp.json.tmp")).isEmpty())
    }

    // ---- 路径归属（取最长匹配的库根）----

    private fun library(id: Long, path: String) =
        MediaLibraryEntity(id = id, name = "库$id", rootCid = "c$id", rootPath = path)

    @Test
    fun `库根嵌套时认最长的那个`() {
        val libs = listOf(library(1, "/媒体库根"), library(2, "/媒体库根/子目录"))
        assertEquals(2L, libraryForPath("/媒体库根/子目录/演员/番号 演员", libs)?.library?.id)
        assertEquals(1L, libraryForPath("/媒体库根/failed", libs)?.library?.id)
    }

    @Test
    fun `不在任何库根下的路径丢掉`() {
        val libs = listOf(library(1, "/媒体库根/子目录"))
        assertNull(libraryForPath("/别的目录/x", libs))
        // 前缀相同但不是一个目录：`/媒体库根/子目录2` 不属于 `/媒体库根/子目录`
        assertNull(libraryForPath("/媒体库根/子目录2/x", libs))
        // 库根自己也算（多根库里它就是一根）
        assertEquals(1L, libraryForPath("/媒体库根/子目录", libs)?.library?.id)
    }

    @Test
    fun `多根库的每一根都能命中`() {
        val lib = MediaLibraryEntity(
            id = 1, name = "库1",
            rootCid = "c1\nc2",
            rootPath = "/媒体库根/子目录\n/另一棵树",
        )
        assertEquals(1L, libraryForPath("/另一棵树/演员/番号", listOf(lib))?.library?.id)
        assertEquals(1L, libraryForPath("/媒体库根/子目录/演员/番号", listOf(lib))?.library?.id)
    }

    @Test
    fun `库根不带前导斜杠也能匹配_并换算成该库的写法`() {
        // 实测同一个账号下两种写法都有：`媒体库/子目录/...` 与 `/另一个库`。
        // 服务器写的永远是 `/媒体库/子目录/子目录/...` 这种带斜杠的绝对路径 ——
        // 只比字符串的话，不带斜杠的那个库整库匹配不上。
        val lib = library(3, "媒体库/子目录/示例演员/子目录/示例演员")
        val m = libraryForPath(
            "/媒体库/子目录/示例演员/子目录/示例演员/abc-123-4K-C 示例演员", listOf(lib),
        )!!
        assertEquals(3L, m.library.id)
        // 换写成库自己的写法：写进 dirPath 的形式必须跟历史行一致，否则同一目录会出现两份索引
        assertEquals("媒体库/子目录/示例演员/子目录/示例演员/abc-123-4K-C 示例演员", m.path)
    }

    @Test
    fun `库根带前导斜杠时路径保持原样`() {
        val lib = library(1, "/另一个库")
        val m = libraryForPath("/另一个库/示例剧集 (2021)", listOf(lib))!!
        assertEquals("/另一个库/示例剧集 (2021)", m.path)
    }

    // ---- 逐级上溯 ----

    @Test
    fun `上溯候选从最深的父目录开始_到库根为止`() {
        assertEquals(
            listOf("/媒体库根/子目录/演员", "/媒体库根/子目录", "/媒体库根"),
            ancestorPaths("/媒体库根/子目录/演员/番号 演员", floor = "/媒体库根"),
        )
    }

    @Test
    fun `上溯不会越过库根`() {
        // 越过库根就等于去问别的树，白花请求还可能撞上同名的目录
        assertEquals(listOf("/媒体库根/子目录"), ancestorPaths("/媒体库根/子目录/x", floor = "/媒体库根/子目录"))
        assertTrue(ancestorPaths("/媒体库根/x", floor = "/媒体库根/x").isEmpty())
    }

    // ---- 手动同步：文件名文案 ----

    @Test
    fun `信号文件名解析成可读时间`() {
        assertEquals("2026-09-28 10:31:38", signalFileLabel("20260928-103138.json"))
    }

    @Test
    fun `认不出来的文件名原样返回_不编一个时间出来`() {
        assertEquals("weird.json", signalFileLabel("weird.json"))
        assertEquals("20260928.json", signalFileLabel("20260928.json"))
        assertEquals("20260928-1031.json", signalFileLabel("20260928-1031.json"))
    }

    // ---- 手动同步：路径归一化（挑目录时的比较键）----

    @Test
    fun `路径归一化把两种写法归到一起`() {
        // 库里 `/媒体库根/x` 与 `媒体库根/x` 都可能出现，挑目录时两边必须对上
        assertEquals(normSignalPath("/媒体库根/x"), normSignalPath("媒体库根/x"))
        assertEquals(normSignalPath("/媒体库根/x/"), normSignalPath("媒体库根/x"))
        // 不同目录不能被归一化混起来
        assertTrue(normSignalPath("/媒体库根/x") != normSignalPath("/媒体库根/x/y"))
    }

    // ---- 手动同步：比对模型 ----

    @Test
    fun `比对结果区分已同步_未同步_库外`() {
        val insp = SignalInspection(
            name = "20260928-103138.json",
            dirs = listOf(
                SignalDirStatus(raw = "/媒体库根/a", path = "/媒体库根/a", libraryName = "库1", existing = 3),
                SignalDirStatus(raw = "/媒体库根/b", path = "/媒体库根/b", libraryName = "库1", existing = 0),
                SignalDirStatus(raw = "/别的树/c", path = "/别的树/c", libraryName = "", existing = 0),
            ),
        )
        assertEquals(1, insp.syncedCount)
        // 只需要同步"在库内、但库里还没条目"的那个；库外的点不了（同步会被忽略）
        assertEquals(listOf("/媒体库根/b"), insp.pending.map { it.raw })
        assertEquals(1, insp.outsideCount)
        assertTrue(!insp.allSynced)
    }

    @Test
    fun `全部同步过时没有待同步项`() {
        val insp = SignalInspection(
            name = "x.json",
            dirs = listOf(
                SignalDirStatus(raw = "/a", path = "/a", libraryName = "库1", existing = 2),
                SignalDirStatus(raw = "/b", path = "/b", libraryName = "库1", existing = 40),
            ),
        )
        assertTrue(insp.pending.isEmpty())
        assertTrue(insp.allSynced)
    }

    @Test
    fun `空信号不算已同步_免得提示一个假结论`() {
        val insp = SignalInspection(name = "x.json", dirs = emptyList())
        assertTrue(insp.pending.isEmpty())
        // 没有目录可同步 ≠ 已同步：对话框据此提示"这份信号里没有目录"，而不是"都已同步"
        assertTrue(!insp.allSynced)
    }

    // ---- 信号路径回落：按目录名认片 ----
    //
    // 刮削工具改了结构之后，信号里的路径可能少一层（`/下载根/abc-123` vs 实际
    // `下载根/刮削输出/abc-123 示例演员`）。回落就靠这条判据把番号对到真实目录名上，
    // 判错一次就是"同步看着成功、片挂到别人目录上"，所以边界要钉住。

    @Test
    fun `番号对目录名_只认分隔符续接`() {
        assertTrue(padLeafMatches("abc-123 示例演员", "abc-123"))
        assertTrue(padLeafMatches("abc-123", "abc-123"))
        assertTrue(padLeafMatches("ABC-301-C", "ABC-301"))   // 4K / 分集后缀
        assertTrue(padLeafMatches("ABC-301_某某", "ABC-301"))
        assertTrue(padLeafMatches("ABC-123 示例演员", "abc-123")) // 大小写不敏感
    }

    @Test
    fun `番号前缀相同但不是同一部_不能命中`() {
        // 这条是重点：裸 startsWith 会把 ABC-301 的片挂到 ABC-3010 上
        assertTrue(!padLeafMatches("ABC-3010", "ABC-301"))
        assertTrue(!padLeafMatches("ABC-3012 某某", "ABC-301"))
        // 更短的名字当然也不能命中
        assertTrue(!padLeafMatches("ABC-30", "ABC-301"))
    }

    @Test
    fun `完全无关的目录名不命中`() {
        assertTrue(!padLeafMatches("杂物目录", "abc-123"))
        assertTrue(!padLeafMatches("", "abc-123"))
        assertTrue(!padLeafMatches("2048", "abc-123"))
    }

    // ---- 相对段：信号路径 vs 库根父目录 ----

    @Test
    fun `信号路径带前导斜杠也能算出相对段`() {
        // 服务器写信号带 `/`，库里的库根不带 —— 真实数据就是这样，两边都要认
        assertEquals(listOf("abc-123"), relativeSegments("/下载根/abc-123", "下载根"))
        assertEquals(listOf("abc-123"), relativeSegments("下载根/abc-123", "下载根"))
        assertEquals(listOf("abc-123"), relativeSegments("/下载根/abc-123/", "/下载根/"))
        // 旧布局（演员层）算出两段，逐级下钻时每段各认一次
        assertEquals(
            listOf("示例演员二", "abc-123"),
            relativeSegments("/下载根/示例演员二/abc-123", "下载根"),
        )
        assertEquals(
            listOf("abc-123", "2048"),
            relativeSegments("/下载根/abc-123/2048", "下载根"),
        )
    }

    @Test
    fun `不在这棵子树下时不给相对段`() {
        assertNull(relativeSegments("/别的库/ABC-301", "下载根"))
        assertNull(relativeSegments("下载根", "下载根"))          // 就是父目录本身，没有段
        assertNull(relativeSegments("/下载根ABC-301", "下载根"))  // 前缀相同但不是一层
        assertNull(relativeSegments("/下载根/abc-123", ""))
    }

    // ---- 库根比目录深：给出"上提到哪一层" ----
    //
    // 现场：库根 `下载根/刮削输出`，MDCx 改了新建规则后输出变成 `下载根/<番号>`
    //（比库根高一层）。这批目录永远进不了库，界面上只剩"同步不了了" —— 提示必须直接写出改哪一层。

    @Test
    fun `库根比目录深一层时_提示把根上提到共同父目录`() {
        val lib = library(15, "下载根/刮削输出")
        val hint = rootLiftHint(
            listOf("/下载根/abc-123", "/下载根/abc-123 示例演员", "/下载根/failed"),
            listOf(lib),
        )!!
        assertTrue(hint.contains("下载根/刮削输出"))
        assertTrue(hint.contains("下载根"))   // 建议的新根
    }

    @Test
    fun `只有一条库外路径时_也能算出该上提到哪一层`() {
        // 一条路径的"公共祖先"就是它自己，不能因此放弃提示 —— 要一路往上找库根的祖先
        val lib = library(15, "下载根/刮削输出")
        val hint = rootLiftHint(listOf("/下载根/abc-123"), listOf(lib))!!
        assertTrue(hint.contains("下载根/刮削输出"))
    }

    @Test
    fun `库根本来就浅时不提示上提`() {
        assertNull(rootLiftHint(listOf("/下载根/abc-123"), listOf(library(1, "下载根"))))
    }

    @Test
    fun `差不止一层时不建议上提`() {
        // 只建议"提一层"：往上提两层会把一大片无关目录卷进库里（库根换成 示例盘 就全进来了）
        val lib = library(17, "示例盘/示例分类/示例库/刮削输出")
        assertNull(rootLiftHint(listOf("/示例盘/示例演员/ABC-001"), listOf(lib)))
    }

    @Test
    fun `真的在别的树里时_不猜库根`() {
        assertNull(rootLiftHint(listOf("/示例盘/别的片"), listOf(library(15, "下载根/刮削输出"))))
    }

    @Test
    fun `库外只有杂物目录时_不拿它推库根`() {
        // 实测：信号里只剩 `/下载根/failed`（+ 下载目录的 2048 子目录）时，
        // 旧逻辑会建议"把根改成 下载根" —— 那是杂物，不该参与判断
        assertNull(
            rootLiftHint(
                listOf("/下载根/failed", "/下载根/abc-123/2048"),
                listOf(library(15, "下载根/刮削输出")),
            ),
        )
    }

    // ---- 比对结论：库外 ≠ 已同步 ----

    @Test
    fun `全部在库外时不算已同步_也不算无可同步`() {
        val outside = listOf("/下载根/abc-123", "/下载根/failed")
        val insp = SignalInspection(
            name = "20260101-000000.json",
            dirs = outside.map { SignalDirStatus(raw = it, path = it, libraryName = "", existing = 0) },
        )
        assertTrue(insp.outsideOnly)
        // 早先只有 pending 判据：库外不计入 pending → 结论变成"都已同步"，用户直接放弃排查
        assertTrue(!insp.allSynced)
        assertTrue(insp.pending.isEmpty())
        assertEquals(2, insp.outsideCount)
    }

    @Test
    fun `部分在库外时也不算已同步`() {
        val insp = SignalInspection(
            name = "x.json",
            dirs = listOf(
                SignalDirStatus(raw = "/媒体库根/a", path = "/媒体库根/a", libraryName = "库1", existing = 3),
                SignalDirStatus(raw = "/别的/c", path = "/别的/c", libraryName = "", existing = 0),
            ),
        )
        assertTrue(!insp.allSynced)
        assertTrue(!insp.outsideOnly)
    }

    // ---- 祖先链取父目录（库根上一级的信号目录就靠它）----

    private fun node(name: String, cid: String) = PathNode(name = name, cid = cid, pid = null)

    @Test
    fun `链里含自己时_父目录取倒数第二项`() {
        val chain = listOf(node("全部文件", "0"), node("下载根", "c1"), node("刮削输出", "c2"))
        assertEquals("c1", parentOfChain(chain, "c2")?.cid)
    }

    @Test
    fun `链里不含自己时_末尾就是父目录`() {
        // 云端不保证链里带被请求的目录自身：这时末尾 `下载根` 才是父目录，
        // 早先取 size-2 会拿到账号根，于是永远找不到库根上一级的 .pad_signal
        val chain = listOf(node("全部文件", "0"), node("下载根", "c1"))
        assertEquals("c1", parentOfChain(chain, "c2")?.cid)
    }

    @Test
    fun `链里只有根时_父目录就是账号根`() {
        // 库根直接挂在账号根下：链里不含自己 → 父目录就是「全部文件」，去那里找 .pad_signal 也对
        assertEquals("0", parentOfChain(listOf(node("全部文件", "0")), "c1")?.cid)
        assertNull(parentOfChain(emptyList(), "c1"))
    }

    @Test
    fun `链里的空 cid 脏节点不影响取父目录`() {
        val chain = listOf(node("全部文件", "0"), node("下载根", ""), node("junk", "c1"))
        assertEquals("c1", parentOfChain(chain, "c2")?.cid)
    }
}
