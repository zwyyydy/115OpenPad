package com.open115.pad.cast

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream

/**
 * 本地投屏的字节来源。
 *
 * 抽成接口是为了**能测**：生产实现走 ContentResolver（content:// 与 file:// 都认），
 * 单测里换成普通文件就能验证 Range / 206 / seek 那一整套 HTTP 语义 —— 那才是"电视能不能
 * 拖进度、会不会黑屏"的关键，而它跟 Android 框架本身没有关系。
 */
internal interface LocalSource {
    /** 总字节数；拿不到（pipe 型 provider）返回 -1 */
    fun length(): Long

    /** 从 [offset] 开始读；打不开返回 null */
    fun openAt(offset: Long): InputStream?
}

/**
 * 平板上的文件：已下载到本机的视频、外部应用分享/文件管理器打开的视频。
 *
 * 这类源没有 115 接口可用（没有直链、没有 pick_code），电视更拿不到 content:// ——
 * 所以本地投屏必须由本机中转把字节读出来喂给电视。
 */
internal class UriLocalSource(
    private val context: Context,
    private val uri: String,
) : LocalSource {

    /**
     * 总字节数。**多路兜底**：这个值拿不到就等于"电视不能拖进度"
     * （中转只能整段 200 推流、没法回 206）。
     *
     * ① `fd.statSize`：普通文件 / DownloadManager / MediaStore 都走这条；
     * ② `OpenableColumns.SIZE`：有些 provider 的 fd 不给 statSize，但游标里有；
     * ③ `file://` 的裸路径兜底。
     */
    override fun length(): Long {
        val parsed = Uri.parse(uri)
        runCatching {
            context.contentResolver.openFileDescriptor(parsed, "r")?.use { it.statSize }
        }.getOrNull()?.takeIf { it > 0L }?.let { return it }
        runCatching {
            context.contentResolver.query(parsed, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        }.getOrNull()?.takeIf { it > 0L }?.let { return it }
        if (parsed.scheme == ContentResolver.SCHEME_FILE) {
            parsed.path?.let { p -> runCatching { File(p).length() }.getOrNull() }
                ?.takeIf { it > 0L }?.let { return it }
        }
        return -1L
    }

    override fun openAt(offset: Long): InputStream? {
        val parsed = Uri.parse(uri)
        // 优先 fd + position：真 seek，几十 GB 的片子拖到中间也秒开
        val pfd = runCatching { context.contentResolver.openFileDescriptor(parsed, "r") }.getOrNull()
        if (pfd != null) {
            val s = ParcelFileDescriptor.AutoCloseInputStream(pfd)
            if (runCatching { s.channel.position(offset) }.isSuccess) return s
            runCatching { s.close() }
        }
        // 兜底：openInputStream + skip（pipe 型 provider，云盘类 app 的 content:// 常见，
        // 它们的 fd 不可 seek、statSize 也常是 -1 → 上游会退化成"能放但不能拖"）
        val raw = runCatching { context.contentResolver.openInputStream(parsed) }.getOrNull()
            ?: return null
        var left = offset
        while (left > 0L) {
            val n = runCatching { raw.skip(left) }.getOrDefault(0L)
            if (n <= 0L) {
                runCatching { raw.close() }
                return null
            }
            left -= n
        }
        return raw
    }
}
