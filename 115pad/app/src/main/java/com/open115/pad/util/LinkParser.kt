package com.open115.pad.util

import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale

/** 识别到的链接类型 */
enum class LinkType(val label: String) {
    MAGNET("磁力链接"),
    ED2K("电驴链接"),
    HTTP("HTTP 直链"),
    FTP("FTP 直链"),
    PAN_SHARE("网盘分享链接"),
}

/**
 * 从任意文本中识别出的下载链接。
 * @param url  规范化后的完整链接（磁力链接保留全部参数）
 * @param preview 给用户看的缩略文本：磁力优先取 dn= 里的文件名，否则截断链接
 */
data class DetectedLink(
    val type: LinkType,
    val url: String,
    val preview: String,
)

/**
 * 剪贴板 / 外部唤起的链接解析。
 *
 * 设计取舍：
 * - **磁力只取到 btih hash 为止**：`&dn=` / `&tr=` 只是显示名与 tracker，
 *   115 离线真正需要的就是 hash。文件名里带空格（`&dn=Some Movie 2024.mp4`）
 *   用 `\s` 当边界会被从中间截断，索性整段参数都不要 —— 既不会截断，也不必纠结尾巴。
 * - **兼容省头的写法**：有些站点只给 `urn:btih:<hash>` 甚至一串裸 hash，
 *   自动补成 `magnet:?xt=urn:btih:<hash>`。裸 hash 只在**整段文本就是它**时才认，
 *   免得把正文里随机的 32/40 位串误判成下载链接。
 * - 电驴链接走**结构化正则**：它用 `|` 分段，文件名里空格、中文都可以有，
 *   按段匹配就不怕任何分隔符误伤。
 * - 判定 HTTP 直链只看 URL 的 **path** 部分是否以已知后缀结尾，忽略 query，
 *   否则 `.../a.mkv?sign=xxx` 这类带签名的直链会被判成"无后缀"而漏掉。
 */
object LinkParser {

    /** 中文标点：说明文字的自然边界（全角括号也被它挡住，不会再被吞进 URL） */
    private const val CN_PUNCT = "，。！？；：、（）【】《》「」『』〈〉"

    /** btih：40 位 hex 或 32 位 base32，旧数据两种都认 */
    private const val BTIH = "[a-zA-Z0-9]{32,40}"

    /** 完整磁力链：只捕获 hash，`&dn=` 等参数一律丢掉 */
    private val MAGNET = Regex("""magnet:\?xt=urn:btih:($BTIH)""", RegexOption.IGNORE_CASE)

    /** 省掉 `magnet:?xt=` 头、但还留着 `urn:btih:` 的写法 */
    private val BTIH_URN = Regex("""urn:btih:($BTIH)""", RegexOption.IGNORE_CASE)

    /**
     * 下面两条**只用于多行提取**：捕获 hash，但匹配范围延伸到整条 URI（含 `&tr=` 参数）。
     * 这样参数里 `tr=http://…` 的 tracker 地址就被这条的区间盖住，不会被当成另一条链接提出来。
     */
    private val MAGNET_FULL = Regex("""magnet:\?xt=urn:btih:($BTIH)[^\s"'<>$CN_PUNCT]*""", RegexOption.IGNORE_CASE)
    private val BTIH_URN_FULL = Regex("""urn:btih:($BTIH)[^\s"'<>$CN_PUNCT]*""", RegexOption.IGNORE_CASE)

    /** 裸 hash：要求前后都不是字母数字（避免从 ed2k 的 hash 段或 URL 参数里抠出半截） */
    private val BARE_HASH = Regex(
        """(?<![A-Za-z0-9])([0-9a-fA-F]{40}|[A-Za-z2-7]{32})(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 连 `urn:btih:` 都没有的裸 hash：整段文本必须**只有**它（允许首尾空白与引号/书名号/括号）。
     * 40 位 hex 和 32 位 base32 都认；不这样卡死的话，正文里一段 GUID/MD5 就会误弹下载抽屉。
     */
    private val BARE_BTIH = Regex(
        """^\s*["'《》「」『』\[\]()（）]*\s*([0-9a-fA-F]{40}|[A-Za-z2-7]{32})\s*["'《》「」『』\[\]()（）]*\s*$""",
    )
    /** 标准 ed2k：`ed2k://|file|名字|大小|hash|/`，按 `|` 分段，名字里任意字符都合法 */
    private val ED2K = Regex(
        """ed2k://\|file\|[^|\r\n]*\|[^|\r\n]*\|[^|\r\n]*\|/?""",
        RegexOption.IGNORE_CASE,
    )
    /** 结构化匹配失败时的兜底：很多站点的 ed2k 没有尾部 `|/` 或段数不全 */
    private val ED2K_LOOSE = Regex(
        """ed2k://\|file\|[^\r\n"'<>$CN_PUNCT]*""",
        RegexOption.IGNORE_CASE,
    )
    private val HTTP = Regex("""https?://[^\s"'<>$CN_PUNCT]+""", RegexOption.IGNORE_CASE)
    private val FTP = Regex("""ftp://[^\s"'<>$CN_PUNCT]+""", RegexOption.IGNORE_CASE)

    /** 常见归档 / 媒体 / 种子后缀（及少数常见可执行包） */
    private val KNOWN_SUFFIXES = setOf(
        // 视频
        "mkv", "mp4", "avi", "mov", "wmv", "flv", "m4v", "ts", "m2ts", "rmvb", "rm", "webm",
        "mpg", "mpeg", "vob", "3gp", "iso",
        // 音频
        "mp3", "flac", "ape", "wav", "aac", "m4a", "dts",
        // 归档与种子
        "zip", "rar", "7z", "tar", "gz", "xz", "bz2", "torrent",
        // 常见安装包
        "apk", "exe", "dmg", "pkg",
    )

    /** 常见网盘分享链接（host + 路径前缀） */
    private val PAN_SHARE_PATTERNS = listOf(
        Regex("""^115\.com/(s|lb)/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.)?(anxia|115cdn)\.com/(s|lb)/""", RegexOption.IGNORE_CASE),
        Regex("""^pan\.baidu\.com/(s|share)/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.)?aliyundrive\.com/s/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.)?alipan\.com/s/""", RegexOption.IGNORE_CASE),
        Regex("""^cloud\.189\.cn/""", RegexOption.IGNORE_CASE),
        Regex("""^(pan\.)?quark\.cn/s/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.)?123pan\.com/s/""", RegexOption.IGNORE_CASE),
        Regex("""^drive\.uc\.cn/s/""", RegexOption.IGNORE_CASE),
    )

    /**
     * 115 自家域名。
     * 这些域名下的直链即使后缀不常见（例如多段上传产生的 `xxx.apk.1`）也照收：
     * 对 115 客户端来说，"从别处复制到 115 直链" 才是最典型的粘贴场景。
     */
    private val TRUSTED_FILE_HOSTS = listOf("115.com", "115cdn.com", "115cdn.net", "anxia.com")

    /**
     * 手动「添加任务」粘进来的文本净化：**全文扫描，把所有链接都提出来**（一行可能不止一条）。
     *
     * 用户粘的常是「看这个 magnet:... 挺好」这类夹说明的文字，115 服务端按行拆了也认不出来；
     * 这里在客户端逐条抠出，磁力统一只留 hash（丢 dn/tr），再按在原文里的位置排序、去重。
     *
     * 难点是"一条链接里的参数"别被当成新链接：用区间覆盖解决 —— 先记下每条已识别链接的
     * `[start, end)`，后面扫到的候选如果起点落在已覆盖区间里就跳过。
     * 所以带 `&tr=http://tracker/…` 的磁力，整条区间会把 tracker 地址吃掉；
     * 而紧跟其后的另一条真实链接（哪怕在同一行）起点在外面，照常提取。
     */
    fun extractForSubmit(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        // 按出现位置收集：区间 + 规范化后的链接
        val found = mutableListOf<Pair<IntRange, String>>()
        // 起点落在已识别链接内部 → 它只是那条链接的参数/组成部分，不是新链接
        fun covered(start: Int) = found.any { start in it.first }

        // ① 完整磁力：匹配延伸到参数末尾（用于占位），提交值只留 hash
        MAGNET_FULL.findAll(text).forEach { m ->
            found += m.range to magnetUrl(m.groupValues[1])
        }
        // ② 省头的 urn:btih：起点若已在磁力区间内就跳过（那是磁力的参数）
        BTIH_URN_FULL.findAll(text).forEach { m ->
            if (!covered(m.range.first)) found += m.range to magnetUrl(m.groupValues[1])
        }
        // ③ 电驴：结构化写法能整条匹配就够；只有一条都没匹配到时才放宽（残缺写法可能和正常写法重叠，
        //    两种一起扫会把同一条提出两遍）
        val ed2kMatches = ED2K.findAll(text).toList()
        val ed2kSource = ed2kMatches.ifEmpty { ED2K_LOOSE.findAll(text).toList() }
        ed2kSource.forEach { m ->
            if (!covered(m.range.first)) found += m.range to trimSentenceTail(m.value)
        }
        // ④ 裸 hash 放最后：它的 32/40 位串可能是上面 ed2k 的 hash 段，得让 ed2k 区间先占位
        BARE_HASH.findAll(text).forEach { m ->
            if (!covered(m.range.first)) found += m.range to magnetUrl(m.groupValues[1])
        }
        // ⑤ FTP / HTTP：跳过被磁力/电驴参数覆盖的，且只收"像文件"或网盘分享/115 域名的
        FTP.findAll(text).forEach { m ->
            if (covered(m.range.first)) return@forEach
            val url = m.value.trimEnd('.', ',', '，', '。', ')', '）')
            if (looksLikeFile(url)) found += m.range to url
        }
        HTTP.findAll(text).forEach { m ->
            if (covered(m.range.first)) return@forEach
            val url = m.value.trimEnd('.', ',', '，', '。', ')', '）')
            val hostPath = hostAndPath(url)
            if (hostPath != null && (isPanShare(hostPath) || looksLikeFile(url) ||
                    isTrustedFileHost(hostPath.substringBefore('/')))) {
                found += m.range to url
            }
        }

        return found
            .sortedBy { it.first.first }
            .map { it.second }
            .distinct()
    }

    private fun magnetUrl(hash: String): String = "magnet:?xt=urn:btih:$hash"

    /**
     * 从文本里挑出一个可提交的下载链接；识别不到返回 null。
     * 优先级：磁力 > 电驴 > FTP > HTTP（磁力/电驴的信息量最大，直链次之）。
     */
    fun parse(text: String?): DetectedLink? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null

        // 磁力：统一只保留 hash，显示名从原文（含 dn=）里取，提交用的 url 不带参数
        val magnetHash = MAGNET.find(raw)?.groupValues?.get(1)
            ?: BTIH_URN.find(raw)?.groupValues?.get(1)
            ?: BARE_BTIH.matchEntire(raw)?.groupValues?.get(1)
        if (magnetHash != null) {
            val url = magnetUrl(magnetHash)
            val name = magnetDisplayName(raw) ?: url
            return DetectedLink(LinkType.MAGNET, url, name)
        }

        (ED2K.find(raw) ?: ED2K_LOOSE.find(raw))?.let { m ->
            val url = trimSentenceTail(m.value)
            return DetectedLink(LinkType.ED2K, url, ed2kDisplayName(url) ?: truncate(url))
        }

        // 直链：FTP 优先，其次 HTTP(S)
        FTP.find(raw)?.let { m ->
            val url = m.value.trimEnd('.', ',', '，', '。', ')', '）')
            if (looksLikeFile(url)) return DetectedLink(LinkType.FTP, url, truncate(url))
        }
        HTTP.find(raw)?.let { m ->
            val url = m.value.trimEnd('.', ',', '，', '。', ')', '）')
            val hostPath = hostAndPath(url) ?: return@let
            if (isPanShare(hostPath)) {
                return DetectedLink(LinkType.PAN_SHARE, url, truncate(url))
            }
            val host = hostPath.substringBefore('/')
            if (looksLikeFile(url) || isTrustedFileHost(host)) {
                return DetectedLink(LinkType.HTTP, url, truncate(url))
            }
        }
        return null
    }

    /**
     * 去掉电驴链接尾巴上粘连的说明文字（磁力只取到 hash，用不到这个）。
     *
     * 电驴文件名带空格，所以宽松正则允许空格；像 `ed2k://|file|LTX 001.mp4|…|/ 挺好`
     * 这种整句就会把"挺好"也吞进来。判据：**只砍"空格 + 纯中日韩文字"的尾段**——
     * 文件名里的空格段通常带数字/点/字母（`LTX`、`001.mp4`），说明句尾巴往往是纯汉字。
     */
    private fun trimSentenceTail(url: String): String {
        var out = url.trimEnd()
        val tail = Regex("""\s+[\u3400-\u9fff]+$""")
        while (true) {
            val next = tail.replace(out, "")
            if (next == out) return out
            out = next.trimEnd()
        }
    }

    /** 去掉 http(s):// 前缀后的 host+path（用于网盘分享匹配） */
    private fun hostAndPath(url: String): String? {
        val noScheme = url.substringAfter("://", "")
        if (noScheme.isEmpty()) return null
        return noScheme.substringBefore('?').substringBefore('#')
    }

    /** 只检查 URL 的 path 是否以已知后缀结尾，忽略 query / fragment */
    private fun looksLikeFile(url: String): Boolean {
        val path = hostAndPath(url) ?: return false
        val last = path.substringAfterLast('/', "")
        val ext = last.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext.isNotEmpty() && ext in KNOWN_SUFFIXES
    }

    private fun isPanShare(hostPath: String): Boolean =
        PAN_SHARE_PATTERNS.any { it.containsMatchIn(hostPath) }

    /** host 是否为受信任的 115 域名（含子域），用于放宽后缀要求 */
    private fun isTrustedFileHost(host: String): Boolean {
        val h = host.lowercase(Locale.ROOT).substringBefore(':')
        return TRUSTED_FILE_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    /** 磁力链接里的 dn= 通常是文件名，作为预览比一长串 hash 友好得多 */
    private fun magnetDisplayName(url: String): String? {
        val dn = Regex("""[?&]dn=([^&]+)""").find(url)?.groupValues?.get(1) ?: return null
        val decoded = urlDecode(dn) ?: dn
        return decoded.replace('+', ' ').ifBlank { null }
    }

    /** ed2k 的文件名在第 2 段：ed2k://|file|<name>|<size>|<hash>|/ */
    private fun ed2kDisplayName(url: String): String? {
        val parts = url.removePrefix("ed2k://").split('|')
        val name = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return urlDecode(name)?.replace('+', ' ') ?: name
    }

    fun truncate(url: String, max: Int = 72): String =
        if (url.length <= max) url else url.take(max - 1) + "…"

    /** URLDecoder 遇到非法转义会抛异常，这里统一兜底为 null */
    fun urlDecode(s: String): String? = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        null
    }

    /**
     * 剪贴板内容指纹（MD5）。用于"上次已解析过的文本不要再提示"。
     * 对整段文本取哈希而不是对链接取，这样同一链接出现在不同句子里也只按文本判重。
     */
    fun contentKey(text: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(text.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
