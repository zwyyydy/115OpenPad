package com.open115.pad.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文件方案求值与删除类方案的纯逻辑单测。
 *
 * 「删除规则误删正常文件」是这套功能最大的风险，所以判据必须钉死在纯逻辑层：
 * 删除 = 与显示**同一棵条件树**（evaluate()==false 的就是"该方案会隐藏的文件"），
 * 解析只认方案自带的目录绑定（含父层继承）、绝不吃文件页漏斗的指派。
 */
class FilterRulesEvaluateTest {

    // ---- evaluate：条件树求值 ----

    private fun file(fn: String, fs: Long = 0, ico: String? = null) =
        FileItem(fn = fn, fc = 1, fs = fs, ico = ico)

    @Test
    fun `六种叶子条件`() {
        val g = FilterRules.RuleGroup(
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = "广告"),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_EXCLUDE, text = "重要"),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_REGEX, text = """@\d+\.mp4$"""),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.SIZE_GT, bytes = 100),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.SIZE_LT, bytes = 200),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.TYPE_IS, bytes = 4),
            ),
            mode = FilterRules.Combinator.ALL,
        )
        // 文件名含"广告"、不含"重要"、正则 @1.mp4 结尾、大小 150、类型视频
        val hit = file(fn = "广告@1.mp4", fs = 150, ico = "mp4")
        assertTrue(FilterRules.evaluate(hit, g))
        val miss = file(fn = "重要@1.mp4", fs = 150, ico = "mp4")
        assertFalse(FilterRules.evaluate(miss, g))
    }

    @Test
    fun `嵌套组与 KEEP-EXCLUDE 语义`() {
        // KEEP_MATCHED：命中才保留
        val keep = FilterRules.RuleGroup(
            mode = FilterRules.Combinator.ANY,
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = "电影"),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = "剧"),
            ),
            action = FilterRules.FilterAction.KEEP_MATCHED,
        )
        assertTrue(FilterRules.evaluate(file("我的电影.mp4"), keep))
        assertFalse(FilterRules.evaluate(file("广告.mp4"), keep))

        // EXCLUDE_MATCHED：命中的被排除（隐藏/删除）
        val exclude = FilterRules.RuleGroup(
            mode = FilterRules.Combinator.ANY,
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, "广告"),
            ),
            action = FilterRules.FilterAction.EXCLUDE_MATCHED,
        )
        assertTrue(FilterRules.evaluate(file("电影.mp4"), exclude))
        assertFalse(FilterRules.evaluate(file("广告.mp4"), exclude))
    }

    @Test
    fun `非法正则按未命中兜底`() {
        // EXCLUDE 组：非法正则 = 未命中 → 不排除任何文件，列表不会被一条写错的规则清空
        val exclude = FilterRules.RuleGroup(
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_REGEX, text = "["),
            ),
            action = FilterRules.FilterAction.EXCLUDE_MATCHED,
        )
        assertTrue(FilterRules.evaluate(file("任意名字.mp4"), exclude))
        // KEEP 组（既有语义）：非法正则命中不了任何文件 → 全部不通过；这里只保证不抛异常
        val keep = FilterRules.RuleGroup(
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_REGEX, text = "["),
            ),
            action = FilterRules.FilterAction.KEEP_MATCHED,
        )
        assertFalse(FilterRules.evaluate(file("任意名字.mp4"), keep))
    }

    @Test
    fun `文件夹无条件保留`() {
        val g = FilterRules.RuleGroup(
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = "广告"),
            ),
        )
        assertTrue(FilterRules.evaluate(file("广告目录"), g))
        // ★ 删除管线的安全垫：目录绝不进删除 victims
        val d = FileItem(fn = "广告目录", fc = 0)
        assertTrue(FilterRules.evaluate(d, g))
    }

    @Test
    fun `空组视为不过滤`() {
        assertTrue(FilterRules.evaluate(file("x.mp4"), FilterRules.RuleGroup()))
    }

    @Test
    fun `SIZE_LT 含 0 字节`() {
        // 几 B / 0 B 的广告文件正是"小于 N"要抓的：旧实现 `1 until bytes` 把 0B 排除在外
        val g = FilterRules.RuleGroup(
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.SIZE_LT, bytes = 1024),
            ),
            action = FilterRules.FilterAction.KEEP_MATCHED,
        )
        assertTrue(FilterRules.evaluate(file("0B文件", fs = 0), g))
        assertTrue(FilterRules.evaluate(file("5B文件", fs = 5), g))
        assertFalse(FilterRules.evaluate(file("边界等于阈值", fs = 1024), g))
        assertFalse(FilterRules.evaluate(file("超过阈值", fs = 2048), g))
    }

    // ---- isGarbageHit：删除方案"命中即删"判据（2026-11-20 二轮定案） ----

    @Test
    fun `删除判据命中即删_顶层动作不参与`() {
        // 用户实测踩中的场景："清理小于 1M 的 .url/.htm"写成"保留命中的"组——
        // 首版删补集把 mp4 也删了；修正后顶层"保留/排除"不参与判定，条件命中即删
        val g = FilterRules.RuleGroup(
            mode = FilterRules.Combinator.ALL,
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.SIZE_LT, bytes = 1024 * 1024),
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = ".url"),
            ),
            action = FilterRules.FilterAction.KEEP_MATCHED, // 顶层动作被忽略
        )
        assertTrue(FilterRules.isGarbageHit(file("xxx.url", fs = 5), g))
        assertFalse(FilterRules.isGarbageHit(file("大.url", fs = 10 * 1024 * 1024), g))
        assertFalse(FilterRules.isGarbageHit(file("电影.mp4", fs = 10 * 1024 * 1024), g))
        assertFalse(FilterRules.isGarbageHit(file("small.mp4", fs = 5), g))
    }

    @Test
    fun `删除判据_目录与空组永不命中`() {
        val d = FileItem(fn = "小目录", fc = 0)
        val g = FilterRules.RuleGroup(
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = "小"),
            ),
        )
        assertFalse(FilterRules.isGarbageHit(d, g))
        assertFalse(FilterRules.isGarbageHit(file("x.mp4"), FilterRules.RuleGroup()))
    }

    @Test
    fun `删除判据_子组动作照常生效`() {
        // 顶层 ANY([.url], 子组ALL([SIZE_LT, .htm], action=KEEP))：.url 命中删；
        // 子组 KEEP 表示"要留的小 .htm"——不满足子组的 .htm 不算命中
        val g = FilterRules.RuleGroup(
            mode = FilterRules.Combinator.ANY,
            conditions = listOf(
                FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = ".url"),
            ),
            groups = listOf(
                FilterRules.RuleGroup(
                    mode = FilterRules.Combinator.ALL,
                    conditions = listOf(
                        FilterRules.RuleCondition(kind = FilterRules.ConditionKind.SIZE_LT, bytes = 1024 * 1024),
                        FilterRules.RuleCondition(kind = FilterRules.ConditionKind.NAME_CONTAINS, text = ".htm"),
                    ),
                    action = FilterRules.FilterAction.KEEP_MATCHED,
                ),
            ),
        )
        assertTrue(FilterRules.isGarbageHit(file("a.url", fs = 5), g))
        assertTrue(FilterRules.isGarbageHit(file("b.htm", fs = 5), g))
        assertFalse(FilterRules.isGarbageHit(file("大.htm", fs = 10 * 1024 * 1024), g))
    }

    // ---- resolveDeleteSchemes：删除类方案解析 ----

    private fun scheme(
        name: String,
        mode: FilterRules.SchemeMode = FilterRules.SchemeMode.DELETE,
        scope: FilterRules.Scope = FilterRules.Scope.DIRS,
        dirs: List<String> = emptyList(),
        enabled: Boolean = true,
    ) = FilterRules.FilterScheme(
        id = "s-$name",
        name = name,
        enabled = enabled,
        mode = mode,
        scope = scope,
        dirs = dirs.map { FilterRules.BoundDir(it, "n", "p") },
    )

    private val stack = listOf(
        FilterRules.DirRef("root", "根"),
        FilterRules.DirRef("mid", "中层"),
        FilterRules.DirRef("leaf", "叶子"),
    )

    @Test
    fun `绑定目录含父层继承`() {
        val s = scheme("清广告", dirs = listOf("root"))
        assertEquals(listOf(s), FilterRules.resolveDeleteSchemes(listOf(s), stack))
        // 绑定中层 → 叶子目录也生效；根目录不生效
        val m = scheme("清广告", dirs = listOf("mid"))
        assertEquals(listOf(m), FilterRules.resolveDeleteSchemes(listOf(m), listOf(stack[1], stack[2])))
        assertTrue(FilterRules.resolveDeleteSchemes(listOf(m), listOf(stack[0])).isEmpty())
    }

    @Test
    fun `停用与隐藏类方案不参与`() {
        val disabled = scheme("停用", dirs = listOf("leaf"), enabled = false)
        val hide = scheme("隐藏", mode = FilterRules.SchemeMode.HIDE, dirs = listOf("leaf"))
        assertTrue(FilterRules.resolveDeleteSchemes(listOf(disabled, hide), stack).isEmpty())
    }

    @Test
    fun `多方案同时生效且保持列表顺序`() {
        val a = scheme("甲", dirs = listOf("leaf"))
        val b = scheme("乙", dirs = listOf("mid"))
        assertEquals(
            listOf(a, b),
            FilterRules.resolveDeleteSchemes(listOf(a, b), stack),
        )
    }

    @Test
    fun `删除解析绝不吃指派`() {
        // assignments 是显示概念的指派；删除面必须显式落规则页的目录绑定
        val s = scheme("清广告", dirs = listOf("其他目录"))
        assertTrue(
            FilterRules.resolveDeleteSchemes(listOf(s), stack).isEmpty(),
        )
    }

    // ---- deletionIssues：保存闸门 ----

    @Test
    fun `删除方案禁止全局且必须绑目录`() {
        val global = FilterRules.FilterScheme(
            id = "g", name = "g", mode = FilterRules.SchemeMode.DELETE, scope = FilterRules.Scope.GLOBAL,
        )
        assertTrue(FilterRules.deletionIssues(global).isNotEmpty())
        val noDirs = FilterRules.FilterScheme(
            id = "d", name = "d",
            mode = FilterRules.SchemeMode.DELETE,
            scope = FilterRules.Scope.DIRS,
        )
        assertTrue(FilterRules.deletionIssues(noDirs).isNotEmpty())
        val ok = FilterRules.FilterScheme(
            id = "ok", name = "ok",
            mode = FilterRules.SchemeMode.DELETE,
            scope = FilterRules.Scope.DIRS,
            dirs = listOf(FilterRules.BoundDir("c1", "n", "p")),
        )
        assertTrue(FilterRules.deletionIssues(ok).isEmpty())
        // 隐藏类方案不受闸门约束
        val hide = FilterRules.FilterScheme(id = "h", name = "h")
        assertTrue(FilterRules.deletionIssues(hide).isEmpty())
    }
}
