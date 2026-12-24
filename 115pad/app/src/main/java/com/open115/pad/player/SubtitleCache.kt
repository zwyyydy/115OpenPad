package com.open115.pad.player

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * 在线搜索字幕的本机缓存（每个视频保留最近加载的一路，全局上限 [MAX_BYTES]）。
 *
 * 为什么要有它：迅雷搜到的字幕点击加载后只存在播放器的内存状态里，没上传云盘的话，
 * 退出重播就得重新搜索、重新下载；原先写的 `cache/online_subs/sub_<时间戳>.ext`
 * 既没有索引也没有清理，退出后没人认得它。这里按视频 pick_code 建索引：
 * - 再次播放同一视频时播放器直接取缓存文件挂载，零搜索、零下载；
 * - 同一视频重新选择别的字幕时覆盖旧条目；
 * - 全局按最近使用时间 LRU 淘汰，总文件大小不超过 5MB。
 *
 * 放在 `filesDir` 而不是 `cacheDir`：系统清理应用缓存时不会把用户刚选好的字幕一起清掉
 * （与 [PlayerCache] 的落盘位置同一考虑）；体积由 [maxBytes] 兜底。
 */
internal class SubtitleCache(
    private val root: File,
    private val maxBytes: Long = MAX_BYTES,
) {

    @Serializable
    private data class Entry(
        val pickCode: String,
        val fileName: String,
        val mime: String,
        val language: String? = null,
        val title: String? = null,
        val ext: String = "srt",
        val sizeBytes: Long = 0L,
        val usedAt: Long = 0L,
    )

    /** 一次缓存命中：文件、原始（已归一 UTF-8）字节与重建 [SubtitleCfg] 需要的元数据 */
    data class Hit(
        val file: File,
        val bytes: ByteArray,
        val mime: String,
        val language: String?,
        val title: String?,
        val ext: String,
    )

    private val indexFile = File(root, INDEX_FILE)

    /** 内存索引；null = 尚未从磁盘加载。所有读写都在 [lock] 内（缓存方法都在 IO 线程调用） */
    private var entries: MutableList<Entry>? = null

    private val lock = Any()

    /** 取这个视频最近使用的字幕；文件缺失/为空时顺手摘掉该条目并返回 null */
    fun get(pickCode: String): Hit? = synchronized(lock) {
        if (pickCode.isBlank()) return null
        val list = loadLocked()
        val idx = list.indexOfFirst { it.pickCode == pickCode }
        if (idx < 0) return null
        val e = list[idx]
        val file = File(root, e.fileName)
        val bytes = runCatching {
            if (file.isFile && file.length() > 0L) file.readBytes() else null
        }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            list.removeAt(idx)
            runCatching { file.delete() }
            saveLocked(list)
            return null
        }
        val usedAt = nextTickLocked(list)
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        list[idx] = e.copy(sizeBytes = bytes.size.toLong(), usedAt = usedAt)
        saveLocked(list)
        Hit(
            file = file,
            bytes = bytes,
            mime = e.mime,
            language = e.language,
            title = e.title,
            ext = e.ext,
        )
    }

    /**
     * 缓存一路字幕（调用方已做编码归一）。返回落盘文件；字幕过大/写盘失败返回 null，
     * 调用方应退回原来的临时文件方案——缓存失败不能让"加载字幕"本身失败。
     */
    fun put(pickCode: String, cfg: SubtitleCfg, bytes: ByteArray, ext: String): File? = synchronized(lock) {
        if (pickCode.isBlank() || bytes.isEmpty()) return null
        // 单个字幕超过总预算就不进缓存：不能为了它把已缓存的其他字幕全部挤掉
        if (bytes.size.toLong() > maxBytes) return null
        if (!root.exists() && !root.mkdirs()) return null
        // 先加载索引（首次会清理孤立文件）再写新文件，否则新文件会被当成孤立文件删掉
        val list = loadLocked()
        val safeExt = normalizeExt(ext)
        val fileName = "sub_${sha1(pickCode)}.$safeExt"
        val target = File(root, fileName)
        val tmp = File(root, "$fileName.${System.nanoTime()}.tmp")
        val ok = runCatching {
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.setLastModified(System.currentTimeMillis())
        }.isSuccess
        if (!ok) {
            runCatching { tmp.delete() }
            return null
        }

        val old = list.filter { it.pickCode == pickCode }
        old.forEach { e -> if (e.fileName != fileName) runCatching { File(root, e.fileName).delete() } }
        list.removeAll { it.pickCode == pickCode }
        list.add(
            Entry(
                pickCode = pickCode,
                fileName = fileName,
                mime = cfg.mime,
                language = cfg.language,
                title = cfg.title,
                ext = safeExt,
                sizeBytes = bytes.size.toLong(),
                usedAt = nextTickLocked(list),
            ),
        )
        evictLocked(list, keepPickCode = pickCode)
        saveLocked(list)
        target
    }

    /** 删掉这个视频的缓存字幕（播放器确认字幕解析失败时调用，避免下次再挂坏字幕） */
    fun remove(pickCode: String) = synchronized(lock) {
        if (pickCode.isBlank()) return
        val list = loadLocked()
        val old = list.filter { it.pickCode == pickCode }
        if (old.isEmpty()) return
        old.forEach { e -> runCatching { File(root, e.fileName).delete() } }
        list.removeAll { it.pickCode == pickCode }
        saveLocked(list)
    }

    /** 当前缓存命中实际占用（测试/诊断用） */
    fun sizeBytes(): Long = synchronized(lock) {
        loadLocked().sumOf { it.sizeBytes.coerceAtLeast(0L) }
    }

    /** 调用方必须持有 [lock] */
    private fun loadLocked(): MutableList<Entry> {
        entries?.let { return it }
        root.mkdirs()
        val decoded = runCatching {
            if (indexFile.isFile) json.decodeFromString<List<Entry>>(indexFile.readText()) else emptyList()
        }.getOrDefault(emptyList())

        // 索引只是提示：文件不在了/被清成 0 字节的条目要摘掉；同名 pick_code 只留最近一条
        val byPick = LinkedHashMap<String, Entry>()
        for (e in decoded) {
            if (e.pickCode.isBlank() || !isSafeFileName(e.fileName)) continue
            val file = File(root, e.fileName)
            if (!file.isFile || file.length() <= 0L) continue
            val fixed = e.copy(sizeBytes = file.length())
            val prev = byPick[e.pickCode]
            if (prev == null || fixed.usedAt > prev.usedAt) byPick[e.pickCode] = fixed
        }
        val list = byPick.values.toMutableList()
        entries = list

        // 释放孤立文件（临时文件、索引损坏时留下的旧文件）；不影响正常条目
        val referenced = list.mapTo(HashSet()) { it.fileName }
        runCatching {
            root.listFiles()?.forEach { f ->
                if (f.isFile && f.name != INDEX_FILE && f.name !in referenced) f.delete()
            }
        }
        return list
    }

    /** 淘汰最久没用到的整条字幕；正在写入的那条永远保留（它已是最新且单条不超过总预算） */
    private fun evictLocked(list: MutableList<Entry>, keepPickCode: String) {
        var total = list.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        if (total <= maxBytes) return
        while (total > maxBytes) {
            val victim = list.filter { it.pickCode != keepPickCode }.minByOrNull { it.usedAt } ?: break
            val file = File(root, victim.fileName)
            val len = if (file.isFile) file.length() else victim.sizeBytes
            runCatching { file.delete() }
            list.remove(victim)
            total -= len.coerceAtLeast(0L)
        }
    }

    /** 单调递增的使用时间：同一毫秒里连续写入/读取也能排出稳定的 LRU 顺序 */
    private fun nextTickLocked(list: List<Entry>): Long =
        maxOf(System.currentTimeMillis(), (list.maxOfOrNull { it.usedAt } ?: 0L) + 1L)

    /** 调用方必须持有 [lock] */
    private fun saveLocked(list: List<Entry>) {
        runCatching {
            root.mkdirs()
            val tmp = File(root, "$INDEX_FILE.${System.nanoTime()}.tmp")
            tmp.writeText(json.encodeToString(list))
            if (indexFile.exists()) indexFile.delete()
            if (!tmp.renameTo(indexFile)) {
                tmp.copyTo(indexFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun isSafeFileName(name: String): Boolean =
        name.isNotBlank() &&
            name != "." && name != ".." &&
            !name.contains('/') && !name.contains('\\') &&
            name != INDEX_FILE

    private fun normalizeExt(ext: String): String {
        val e = ext.trim().removePrefix(".").lowercase()
        return if (e in SUBTITLE_EXTS) e else "srt"
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        /** 用户要求的本地 5MB 缓存额度 */
        const val MAX_BYTES: Long = 5L * 1024 * 1024

        private const val INDEX_FILE = "index.json"
        private val SUBTITLE_EXTS = setOf("srt", "vtt", "ass", "ssa")
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
