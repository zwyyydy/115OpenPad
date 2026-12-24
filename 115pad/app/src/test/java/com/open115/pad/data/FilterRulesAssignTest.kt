package com.open115.pad.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 目录指派（文件页漏斗选的"本目录用哪条规则"）与方案自带绑定目录的优先级。
 *
 * 逐层比较：当前目录的指派 > 当前目录的方案绑定 > 父目录的指派 > 父目录的绑定 > 全局默认。
 */
class FilterRulesAssignTest {

    private val root = FilterRules.DirRef("0", "全部文件")
    private val a = FilterRules.DirRef("A", "A")
    private val b = FilterRules.DirRef("B", "B")

    private fun scheme(
        id: String,
        scope: FilterRules.Scope = FilterRules.Scope.GLOBAL,
        dirs: List<String> = emptyList(),
        enabled: Boolean = true,
    ) = FilterRules.FilterScheme(
        id = id,
        name = id,
        enabled = enabled,
        scope = scope,
        dirs = dirs.map { FilterRules.BoundDir(cid = it, name = it, fullPath = it) },
    )

    @Test
    fun currentDirAssignmentWinsOverBindingAndGlobal() {
        val g = scheme("g")
        val d = scheme("d", FilterRules.Scope.DIRS, listOf("B"))
        val got = FilterRules.resolveScheme(
            listOf(g, d),
            listOf(root, a, b),
            mapOf("B" to "g"),
        )
        assertEquals("g", got?.id)
    }

    @Test
    fun nearestAncestorAssignmentIsInherited() {
        val x = scheme("x")
        val got = FilterRules.resolveScheme(
            listOf(x, scheme("g")),
            listOf(root, a, b),
            mapOf("A" to "x"),
        )
        assertEquals("x", got?.id)
    }

    @Test
    fun offAssignmentStopsInheritance() {
        val g = scheme("g")
        assertNull(
            FilterRules.resolveScheme(
                listOf(g),
                listOf(root, a, b),
                mapOf("A" to FilterRules.ASSIGN_OFF),
            ),
        )
    }

    @Test
    fun currentDirBindingBeatsAncestorAssignment() {
        // 更具体的当前目录绑定优先于父目录的指派
        val x = scheme("x")
        val y = scheme("y", FilterRules.Scope.DIRS, listOf("B"))
        val got = FilterRules.resolveScheme(
            listOf(x, y),
            listOf(root, a, b),
            mapOf("A" to "x"),
        )
        assertEquals("y", got?.id)
    }

    @Test
    fun offAssignmentBeatsBindingAtSameDir() {
        val y = scheme("y", FilterRules.Scope.DIRS, listOf("B"))
        assertNull(
            FilterRules.resolveScheme(
                listOf(y),
                listOf(root, a, b),
                mapOf("B" to FilterRules.ASSIGN_OFF),
            ),
        )
    }

    @Test
    fun disabledAssignedSchemeFallsThrough() {
        val x = scheme("x", enabled = false)
        val g = scheme("g")
        val got = FilterRules.resolveScheme(
            listOf(x, g),
            listOf(root, a, b),
            mapOf("B" to "x"),
        )
        assertEquals("g", got?.id)
    }

    @Test
    fun withoutAssignmentsLegacyPrecedenceIsUnchanged() {
        val g = scheme("g")
        val near = scheme("near", FilterRules.Scope.DIRS, listOf("B"))
        val far = scheme("far", FilterRules.Scope.DIRS, listOf("A"))
        assertEquals(
            "near",
            FilterRules.resolveScheme(listOf(g, near, far), listOf(root, a, b), emptyMap())?.id,
        )
        assertEquals(
            "far",
            FilterRules.resolveScheme(listOf(g, near, far), listOf(root, a), emptyMap())?.id,
        )
        assertEquals(
            "g",
            FilterRules.resolveScheme(listOf(g, near, far), listOf(root), emptyMap())?.id,
        )
        assertNull(
            FilterRules.resolveScheme(
                listOf(near),
                listOf(root),
                emptyMap(),
            ),
        )
    }
}
