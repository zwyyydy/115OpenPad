package com.open115.pad.data

import com.open115.pad.data.media.isIgnoredDirName

/**
 * 115「导出目录树」txt 的解析结果（网页 cookie 能力，开放平台没有对应接口）。
 *
 * 只被「目录树扫描」当**变更探测器**用：拿树里的路径与名字集合去和本地索引比，
 * 真正的入库仍走列目录 + 现有管线 —— 树里只有名字，没有大小/时间/pick_code，
 * 不可能靠它本身完成索引。
 */
data class ExportTree(
    /** 导出根目录的名字（首行 `|——test` 里的 test） */
    val rootName: String,
    /**
     * 相对路径（`演员A/某片`，根为空串）→ 该目录**直接子项的名字集合**。
     * 屏蔽目录（extrafanart / .actors / behind the scenes…）整个子树不收 ——
     * 与扫描器的递归范围同一口径，两侧的哈希才有可比性。
     */
    val childNames: Map<String, Set<String>>,
    /** 全部节点的相对路径（含文件叶；不含根、不含屏蔽目录的子树）。判"目录被删/挪走"用全集 */
    val allPaths: Set<String>,
)

/**
 * 解析 115 导出的目录树 txt。实测格式（UTF-16LE 带 BOM）：
 * ```
 * |——test
 * | |-刮削测试
 * | | |-某影片目录-MiniHD
 * | | | |-xxx.mkv
 * ```
 * 首行 = `|——` + 根名；之后每行 = `| ` × (深度-1) + `|-` + 名字。
 * "目录 vs 文件"**不靠行内标记**区分：有子行的就是目录，叶行可能是文件也可能是空目录
 * （空目录本来就不入库，无所谓）。
 *
 * 解不出任何行（格式变了 / 下载到的是网页错误页）返回 null，调用方据此判定"本轮没拿到树"，
 * 直接失败并报错（不退回普通扫描，见 MediaScanner 的 ScanMode.Tree）。
 */
fun parseExportTreeText(bytes: ByteArray): ExportTree? {
    val text = decodeTreeText(bytes) ?: return null
    val rootName = Regex("""^\|——(.*)$""").find(text.lineSequence().firstOrNull().orEmpty())
        ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return null

    val childNames = HashMap<String, MutableSet<String>>()
    val allPaths = mutableSetOf<String>()
    val ignoredSubtrees = mutableSetOf<String>()
    // (深度, 相对路径)；根的深度 0、路径空串。实际行的深度从 1 起（可能有跳级，不依赖连续）
    val stack = ArrayDeque<Pair<Int, String>>()
    stack.addLast(0 to "")
    val lineRegex = Regex("""^((?:\| )*)\|-(.*)$""")

    for (raw in text.lineSequence()) {
        val line = raw.trimEnd('\r')
        if (line.isBlank()) continue
        val m = lineRegex.find(line) ?: continue
        val depth = m.groupValues[1].length / 2 + 1
        val name = m.groupValues[2].trim()
        if (name.isEmpty()) continue
        while (stack.size > 1 && stack.last().first >= depth) stack.removeLast()
        val parent = stack.last().second
        val path = if (parent.isEmpty()) name else "$parent/$name"
        val underIgnored = stack.drop(1).any { it.second in ignoredSubtrees }
        if (isIgnoredDirName(name)) {
            // 结构照记（子行的父还是它），内容整体不收：与扫描器的递归范围同一口径
            ignoredSubtrees += path
        } else if (!underIgnored) {
            childNames.getOrPut(parent) { LinkedHashSet() } += name
            allPaths += path
        }
        stack.addLast(depth to path)
    }
    if (allPaths.isEmpty()) return null
    return ExportTree(rootName, childNames, allPaths)
}

/** 树文件编码探测：BOM 优先；没有 BOM 就看有没有 0x00（UTF-16 的特征），否则按 UTF-8 */
internal fun decodeTreeText(bytes: ByteArray): String? {
    if (bytes.size < 2) return null
    return runCatching {
        when {
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            bytes.take(64).any { it == 0.toByte() } ->
                String(bytes, Charsets.UTF_16LE)
            else -> String(bytes, Charsets.UTF_8)
        }
    }.getOrNull()
}

/**
 * 把树**摘出**以 [relPath] 为根的子树（相对路径整体去掉该层前缀；库根本身不算条目）。
 *
 * 为什么需要：实测 `export_dir` 导出的树根**深度不稳定**——扫「分类A1」，
 * 一次下来的是 `|——分类A` + `| |-分类A1` + …（父目录为根），另一次连父级都不是
 * （真机实测：同一个库两次扫描拿到的树根差了两层）。所以不能假定树根是谁，
 * 由调用方在树里**搜出**库根所在的节点、摘出它的子树来用。
 *
 * 树里没有以 [relPath] 命名、且**有子项**的节点时返回 null（空目录/纯文件叶当不了库根）。
 */
fun ExportTree.extract(relPath: String): ExportTree? {
    if (relPath.isEmpty()) return this
    val prefix = "$relPath/"
    val childNames = childNames.entries.mapNotNull { (r, n) ->
        when {
            r == relPath -> "" to n
            r.startsWith(prefix) -> r.removePrefix(prefix) to n
            else -> null
        }
    }.toMap()
    if ("" !in childNames) return null
    val allPaths = allPaths.mapNotNull { p ->
        when {
            p == relPath -> null // 子树根本身不是"条目"
            p.startsWith(prefix) -> p.removePrefix(prefix)
            else -> null
        }
    }.toSet()
    return ExportTree(relPath.substringAfterLast('/'), childNames, allPaths)
}

/**
 * 树里所有"末段名字 == [name]"的节点路径，**浅的在前**。
 * 同名节点可能有多个（树根深度不稳定 + 云盘上本就可能重名），由调用方逐个
 * [extract] 并按覆盖度挑真正的那个。
 */
fun ExportTree.candidatesNamed(name: String): List<String> =
    (sequenceOf("") + allPaths.asSequence())
        .filter { it == name || it.endsWith("/$name") }
        .sortedBy { p -> p.count { c -> c == '/' } }
        .toList()
