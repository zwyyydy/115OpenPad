package com.open115.pad.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.open115.pad.util.AppLog as Log
import com.open115.pad.data.media.MediaDatabase
import com.open115.pad.util.APP_USER_AGENT
import com.open115.pad.util.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 备份/恢复进行到哪儿了（kind = null 即空闲）。
 *
 * 设置页的行内进度条与前台保活的文案（App115.taskActivity）共用这一份 —— 手动备份跑在
 * transferScope 上、页面切走也不停，设置页回来时接上这里就能看到还剩多少。
 * 恢复与备份共用同一条流：[mode] 区分这次是哪种，UI 据此决定给哪一行显示进度。
 */
data class BackupProgress(
    val kind: BackupKind? = null,
    val phase: Phase = Phase.Idle,
    /** 当前阶段自己的 0..100（打包按字节算、上传按分片算、恢复按下载/解压字节算），换阶段归零 */
    val percent: Int = 0,
    val mode: Mode = Mode.Backup,
) {
    enum class Phase { Idle, Packing, Reading, Uploading, Downloading, Restoring }

    enum class Mode { Backup, Export, Restore }

    val running: Boolean get() = kind != null

    val phaseLabel: String
        get() = when (phase) {
            Phase.Packing -> "打包"
            Phase.Reading -> "读取"
            Phase.Uploading -> "上传"
            Phase.Downloading -> "下载"
            Phase.Restoring -> "恢复"
            Phase.Idle -> ""
        }
}

/**
 * 云端备份管理器：三类数据各自打包成 zip 上传到云端备份目录（每类保留最近 [KEEP] 份），
 * 并支持从云端恢复。
 *
 * | kind | 内容 | 载体 | 恢复方式 |
 * |------|------|------|----------|
 * | CONFIG | 应用配置 | 9 个 DataStore 的 preferences_pb | 覆盖文件 + **重启进程生效** |
 * | MEDIA | 媒体库（结构数据 + 记录 + 图片缓存） | media.db 十张表导出的 db + media_img 目录整包 | 表按列交集回插、图片合并放回，立即生效 |
 * | OPLOG | 文件操作记录 | op_log DataStore | 覆盖文件 + 重启生效 |
 *
 * MEDIA 合成一类是用户定的：图片/数据/记录只在换机时一起用，分开三个开关太繁琐。
 * 首次成功的 MEDIA 备份会顺带清掉旧版拆分三类（pad_library_/pad_medialog_/pad_img_）的遗留文件。
 *
 * 备份目录固定在 115 根目录下的 [BACKUP_DIR_NAME]（首次备份时自动找/建并记住 cid）。
 * 文件名 `pad_<kind>_<yyyyMMdd-HHmmss>.zip`：时间戳即文件名，字符串排序就是时间序。
 */
class BackupManager(
    private val context: Context,
    private val api: OpenApi,
    private val prefs: BackupPrefs,
    private val resolver: ImageUrlResolver,
    private val mediaDb: MediaDatabase,
    private val okHttpClient: OkHttpClient,
    private val transferLog: TransferLog,
    /**
     * 媒体库图片缓存的**根目录**（App115.cacheDir = context.cacheDir/images），
     * media_img 挂在它下面。⚠️ 不是 context.cacheDir —— 那样会指到没有图片的上一层。
     */
    private val mediaCacheRoot: File,
) {

    sealed class BackupResult {
        data class Ok(val fileName: String, val bytes: Long) : BackupResult()
        data class Failed(val message: String) : BackupResult()

        override fun toString(): String = when (this) {
            is Ok -> "成功：$fileName（${Format.size(bytes)}）"
            is Failed -> "失败：$message"
        }
    }

    sealed class RestoreResult {
        data class Ok(val message: String, val needsRestart: Boolean) : RestoreResult()
        data class Failed(val message: String) : RestoreResult()
    }

    private val _progress = MutableStateFlow(BackupProgress())

    /** 当前备份进度（空闲时 kind = null）。设置页与前台保活共用，见 [BackupProgress] */
    val progress: StateFlow<BackupProgress> = _progress.asStateFlow()

    /**
     * 一次只跑一个备份：自动到点撞上手动备份、或快速双击两个 kind，都会走到这里。
     * 抢不到锁的直接返回失败（自动那条下个小时会再查；手动那条 UI 本来就不给点）。
     */
    private val oneAtATime = Mutex()

    /** 该 kind 是否到了自动备份的时间（开关 + 间隔 + 上次时间） */
    suspend fun isDue(kind: BackupKind): Boolean {
        if (!prefs.enabled(kind).first()) return false
        val interval = prefs.intervalHours(kind).first().toLong()
        if (interval <= 0L) return false
        val last = prefs.lastAt(kind).first()
        return last <= 0L || System.currentTimeMillis() - last >= interval * 3_600_000L
    }

    /**
     * 定时检查入口：对所有开了自动备份且到期的 kind 依次备份。
     * App115 登录后每小时调一次（启动时也先调一次）。
     */
    suspend fun autoBackupIfDue() {
        val due = mutableListOf<BackupKind>()
        for (k in BackupKind.entries) {
            if (isDue(k)) due += k
        }
        for (k in due) {
            backup(k)
        }
    }

    /**
     * 执行一次备份：打包 → 上传 → 清理旧份（保留最近 [KEEP] 个）→ 记时间。
     * 只在成功时推进 lastAt（失败下次重试）。
     *
     * 进度全程写在 [progress] 上（打包按字节、上传按分片），调用方跑在哪个 scope 都行 ——
     * 设置页的行内进度条与 taskActivity 的保活文案都只认这份流。
     */
    suspend fun backup(kind: BackupKind): BackupResult {
        if (!oneAtATime.tryLock()) return BackupResult.Failed("已有备份在进行，等它完成")
        try {
            return doBackup(kind)
        } finally {
            oneAtATime.unlock()
            _progress.value = BackupProgress()
        }
    }

    private suspend fun doBackup(kind: BackupKind): BackupResult {
        val dir = ensureBackupDir()
            ?: return BackupResult.Failed("无法定位云端备份目录（115 根目录下找/建 $BACKUP_DIR_NAME 失败）")
        val stamp = SimpleDateFormat(STAMP_PATTERN, Locale.US).format(Date())
        val fileName = "pad_${kind.key}_$stamp.zip"
        val tmp = File(context.cacheDir, "backup/$fileName")
        try {
            _progress.value = BackupProgress(kind, BackupProgress.Phase.Packing, 0)
            val packed = withContext(Dispatchers.IO) {
                runCatching {
                    FileOutputStream(tmp).buffered().use { sink ->
                        buildPayload(kind, sink) { pct ->
                            _progress.value = _progress.value.copy(percent = pct)
                        }
                    }
                    true
                }
                    .onFailure { Log.e(TAG, "备份打包异常（${kind.key}）", it) }
                    .getOrElse { false }
            }
            if (!packed || !tmp.exists() || tmp.length() == 0L) {
                Log.w(TAG, "备份未产出文件（${kind.key}）：packed=$packed 存在=${tmp.exists()} 大小=${tmp.length()}")
                return BackupResult.Failed("打包失败（见日志）")
            }
            val size = tmp.length()
            _progress.value = _progress.value.copy(phase = BackupProgress.Phase.Uploading, percent = 0)
            withContext(Dispatchers.IO) {
                if (size <= SMALL_FILE_BYTES) {
                    Uploader.uploadSmallLogged(
                        log = transferLog, api = api, fileName = fileName,
                        bytes = tmp.readBytes(), targetCid = dir, targetName = null,
                    )
                } else {
                    ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        Uploader.uploadLargeLogged(
                            log = transferLog, api = api, fileName = fileName,
                            pfd = pfd, size = size, targetCid = dir, targetName = null,
                            onProgress = { pct -> _progress.value = _progress.value.copy(percent = pct) },
                        )
                    }
                }
            }
            pruneOldBackups(dir, kind)
            prefs.setLastAt(kind, System.currentTimeMillis())
            Log.i(TAG, "备份 ${kind.key} 完成：$fileName（${Format.size(size)}）")
            return BackupResult.Ok(fileName, size)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "备份 ${kind.key} 失败: ${e.message}")
            return BackupResult.Failed(e.message ?: e.toString())
        } finally {
            tmp.delete()
        }
    }

    /**
     * 把 [kind] 的备份 zip 导出到本地 `Download/115OpenPad/`（文件名与云端份同一套命名约定，
     * 想让某份本地 zip 回云端时改个地方放着即可）。
     *
     * 与备份/恢复共用一把互斥锁；进度走同一条 StateFlow（[BackupProgress.Mode.Export]），
     * 但**不推进 lastAt、不清云端份数** —— 本地导出是副本，云端那份的保留/自动备份语义不变。
     *
     * 写入直奔 MediaStore 输出流（API 29+，MEDIA 多 GB 包不再"先落缓存再整包拷一遍"）；
     * 失败删半成品。API 26-28 退到 App 私有外存 `export/` 目录（免权限，结果里告知路径）。
     */
    suspend fun exportLocal(kind: BackupKind): BackupResult {
        if (!oneAtATime.tryLock()) return BackupResult.Failed("已有备份/导出在进行，等它完成")
        try {
            return doExportLocal(kind)
        } finally {
            oneAtATime.unlock()
            _progress.value = BackupProgress()
        }
    }

    private suspend fun doExportLocal(kind: BackupKind): BackupResult {
        val stamp = SimpleDateFormat(STAMP_PATTERN, Locale.US).format(Date())
        val fileName = "pad_${kind.key}_$stamp.zip"
        val estimate = payloadSources(kind).sumOf { it.length() }

        // 空间预检：打包只是转个容器，产物 ≈ 源字节和；差一个档位再写就是白忙一场
        val free = runCatching {
            StatFs(Environment.getExternalStorageDirectory().absolutePath).availableBytes
        }.getOrNull()
        if (free != null && estimate > 0L && free < estimate) {
            return BackupResult.Failed("本地空间不足：约需 ${Format.size(estimate)}，可用 ${Format.size(free)}")
        }

        return try {
            _progress.value = BackupProgress(kind, BackupProgress.Phase.Packing, 0, BackupProgress.Mode.Export)

            // 目的地：API 29+ 直写 Download/115OpenPad/（IS_PENDING 罩着，半成品在文件管理器里不可见）；
            // 26-28 退 App 私有外存 export/（免权限）
            val legacy = Build.VERSION.SDK_INT < 29
            val legacyFile = if (legacy) File(File(context.getExternalFilesDir(null), "export"), fileName) else null
            val pendingUri = if (!legacy) runCatching {
                context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$LOCAL_EXPORT_SUBDIR")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    },
                )
            }.getOrNull() else null
            if (!legacy && pendingUri == null) {
                return BackupResult.Failed("无法写入 Download/$LOCAL_EXPORT_SUBDIR/（MediaStore 拒绝创建文件）")
            }

            val packed = withContext(Dispatchers.IO) {
                runCatching {
                    if (pendingUri != null) {
                        context.contentResolver.openOutputStream(pendingUri)?.use { sink ->
                            buildPayload(kind, sink) { pct ->
                                _progress.value = _progress.value.copy(percent = pct)
                            }
                        } ?: error("无法打开 MediaStore 输出流")
                    } else {
                        legacyFile!!.parentFile?.mkdirs()
                        FileOutputStream(legacyFile).buffered().use { sink ->
                            buildPayload(kind, sink) { pct ->
                                _progress.value = _progress.value.copy(percent = pct)
                            }
                        }
                    }
                    true
                }
                    .onFailure { Log.e(TAG, "本地导出打包异常（${kind.key}）", it) }
                    .getOrElse { false }
            }

            if (!packed) {
                if (pendingUri != null) runCatching { context.contentResolver.delete(pendingUri, null, null) }
                return BackupResult.Failed("打包失败（见日志）")
            }

            if (pendingUri != null) {
                // 落定：清 IS_PENDING 后文件管理器才看得见；大小从 SIZE 列读回来给结果文案
                context.contentResolver.update(
                    pendingUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null,
                )
                val size = context.contentResolver.query(
                    pendingUri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null,
                )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
                BackupResult.Ok(fileName, size)
            } else {
                BackupResult.Ok(fileName, legacyFile!!.length())
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "本地导出 ${kind.key} 失败: ${e.message}")
            BackupResult.Failed(e.message ?: e.toString())
        }
    }

    /** 这次导出/备份大概多大（源字节和，MEDIA 的导出库 ≈ media.db 本体大小，量级一致） */
    suspend fun estimateSize(kind: BackupKind): Long = withContext(Dispatchers.IO) {
        payloadSources(kind).sumOf { it.length() }
    }

    /** 云端该 kind 的备份文件（新→旧） */
    suspend fun listBackups(kind: BackupKind): List<FileItem> {
        val dir = ensureBackupDir() ?: return emptyList()
        return runCatching { backupsIn(dir, kind) }.getOrDefault(emptyList())
    }

    /**
     * 从云端恢复 [kind] 的**最新一份**备份。
     *
     * - 配置 / 操作记录：覆盖 DataStore 文件，**需要重启进程生效**（DataStore 是进程级单例，
     *   不重启的话内存里的旧值随时会把刚恢复的文件覆盖回去）——调用方按 [RestoreResult.needsRestart] 提示。
     * - 媒体库：结构数据与记录按列名交集回插、图片缓存合并放回，立即生效（不需要重启）。
     */
    suspend fun restoreLatest(kind: BackupKind): RestoreResult {
        val latest = listBackups(kind).firstOrNull()
            ?: return RestoreResult.Failed("云端没有 ${kind.label} 的备份文件")
        return restore(kind, latest)
    }

    suspend fun restore(kind: BackupKind, file: FileItem): RestoreResult {
        // 恢复和备份共用一把锁：两边都写同一批 DataStore / 媒体库，撞上就是互相踩
        if (!oneAtATime.tryLock()) return RestoreResult.Failed("已有备份或恢复在进行，等它完成")
        try {
            return doRestore(kind, file)
        } finally {
            oneAtATime.unlock()
            _progress.value = BackupProgress()
        }
    }

    private suspend fun doRestore(kind: BackupKind, file: FileItem): RestoreResult {
        val pc = file.pc?.takeIf { it.isNotBlank() }
            ?: return RestoreResult.Failed("该备份文件缺少提取码")
        val restoreDir = File(context.cacheDir, "backup_restore").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            _progress.value = BackupProgress(kind, BackupProgress.Phase.Downloading, 0, BackupProgress.Mode.Restore)
            val zipFile = withContext(Dispatchers.IO) {
                val url = resolver.downloadUrl(pc)
                val req = Request.Builder().url(url).header("User-Agent", APP_USER_AGENT).build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("下载失败 HTTP ${resp.code}")
                    val body = resp.body ?: error("下载失败：响应为空")
                    // 分母优先用列表里的大小（响应头不一定有）；两边都拿不到就只报阶段不报百分比
                    val expected = file.fs.takeIf { it > 0L }
                        ?: body.contentLength().takeIf { it > 0L }
                    val out = File(restoreDir, "backup.zip")
                    var read = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(out).use { sink ->
                            val buf = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                            while (true) {
                                val r = input.read(buf)
                                if (r < 0) break
                                sink.write(buf, 0, r)
                                read += r
                                if (expected != null) {
                                    val pct = (read * 100 / expected).toInt().coerceIn(0, 99)
                                    if (pct != _progress.value.percent) {
                                        _progress.value = _progress.value.copy(percent = pct)
                                    }
                                }
                            }
                        }
                    }
                    out
                }
            }
            if (zipFile.length() == 0L) return RestoreResult.Failed("下载的备份文件为空")

            return restoreFromZip(kind, zipFile)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "恢复 ${kind.key} 失败: ${e.message}")
            return RestoreResult.Failed("恢复失败：${e.message ?: e.toString()}")
        } finally {
            restoreDir.deleteRecursively()
        }
    }

    /**
     * zip 已在手（云端下载或本地拷贝）后的共用解压/回插入口。
     *
     * 恢复进度按"从文件里读掉多少压缩字节"算：ZipInputStream 会整块读底层流，
     * 对大包（媒体库图片）足够平滑；小包一下就 99，最后直接归零即可。
     */
    private suspend fun restoreFromZip(kind: BackupKind, zipFile: File): RestoreResult {
        _progress.value = _progress.value.copy(phase = BackupProgress.Phase.Restoring, percent = 0)
        val totalZip = zipFile.length().coerceAtLeast(1L)
        val tick: (Long) -> Unit = { consumed ->
            val pct = (consumed * 100 / totalZip).toInt().coerceIn(0, 99)
            if (pct != _progress.value.percent) {
                _progress.value = _progress.value.copy(percent = pct)
            }
        }
        return withContext(Dispatchers.IO) {
            when (kind) {
                BackupKind.CONFIG, BackupKind.OPLOG ->
                    restoreDatastores(kind, zipFile, tick)
                BackupKind.MEDIA ->
                    restoreMedia(zipFile, tick)
            }
        }
    }

    /**
     * 从本地选的 zip 恢复 [kind]：把所选文件按字节拷到 cache/backup_restore/import.zip
     * （与云端恢复同一目录约定），之后走与云端完全相同的解压/回插（[restoreFromZip]）。
     *
     * 进度 mode 仍是 Restore —— 设置页「恢复」行与「从本地导入」行会同时亮进度条，
     * 有意为之（同一条 StateFlow 两行都认 mode），导入行文案写"正在导入"即可。
     */
    suspend fun restoreLocal(kind: BackupKind, uri: Uri): RestoreResult {
        // 恢复和备份共用一把锁（见 [restore]）：两边都写同一批 DataStore / 媒体库
        if (!oneAtATime.tryLock()) return RestoreResult.Failed("已有备份或恢复在进行，等它完成")
        try {
            return try {
                val restoreDir = File(context.cacheDir, "backup_restore").apply {
                    deleteRecursively()
                    mkdirs()
                }
                try {
                    _progress.value = BackupProgress(kind, BackupProgress.Phase.Reading, 0, BackupProgress.Mode.Restore)
                    val zipFile = withContext(Dispatchers.IO) {
                        val out = File(restoreDir, "import.zip")
                        // 分母优先用 SAF 文件自身的大小列，拿不到就只报阶段不报百分比
                        val expected = context.contentResolver.query(
                            uri, arrayOf(OpenableColumns.SIZE), null, null, null,
                        )?.use { c ->
                            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0L } else null
                        }
                        var read = 0L
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(out).use { sink ->
                                val buf = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                                while (true) {
                                    val r = input.read(buf)
                                    if (r < 0) break
                                    sink.write(buf, 0, r)
                                    read += r
                                    if (expected != null) {
                                        val pct = (read * 100 / expected).toInt().coerceIn(0, 99)
                                        if (pct != _progress.value.percent) {
                                            _progress.value = _progress.value.copy(percent = pct)
                                        }
                                    }
                                }
                            }
                        } ?: error("无法读取所选文件")
                        out
                    }
                    if (zipFile.length() == 0L) return RestoreResult.Failed("所选备份文件为空")
                    restoreFromZip(kind, zipFile)
                } finally {
                    restoreDir.deleteRecursively()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "本地导入 ${kind.key} 失败: ${e.message}")
                RestoreResult.Failed("导入失败：${e.message ?: e.toString()}")
            }
        } finally {
            oneAtATime.unlock()
            _progress.value = BackupProgress()
        }
    }

    // ---------------- 打包 ----------------

    /**
     * 打包并按字节报进度（[onProgress] 0..99，到达 100 的那一格由上传阶段接管）。
     *
     * 进度怎么算：先把这次要读的**数据源文件**列出来求和当分母，之后所有进 zip 的拷贝都走
     * [copyToCounting] 逐段累加 —— 打包的耗时几乎全在字节拷贝上，按字节报最诚实。
     * 例外是 MEDIA 的库表导出（SQLite CTAS，先建库后拷文件）：那段没法逐字节看，
     * 分母里用 media.db 本体的大小占位（导出产物 ≈ 原库减去索引，量级一致），
     * 真正的字节从"导出文件进 zip"那一步开始计。
     *
     * 写进 [out] 输出流：云端备份包一层缓存临时文件，本地导出直奔 MediaStore 输出流
     * （MEDIA 多 GB 包省掉"先落缓存再拷贝"的一整次复制）。失败以异常抛出，
     * 半成品的清理由调用方负责。
     */
    private fun buildPayload(kind: BackupKind, out: OutputStream, onProgress: (Int) -> Unit) {
        val total = payloadSources(kind).sumOf { it.length() }.coerceAtLeast(1L)
        var copied = 0L
        var lastPct = -1
        fun tick(bytes: Long) {
            if (bytes <= 0L) return
            copied += bytes
            val pct = (copied * 100 / total).toInt().coerceIn(0, 99)
            if (pct != lastPct) {
                lastPct = pct
                onProgress(pct)
            }
        }
        ZipOutputStream(out.buffered()).use { zip ->
            when (kind) {
                BackupKind.CONFIG -> packDatastores(
                    zip,
                    // 会话/队列/传输记录不算"配置"：登录态换设备无意义，队列与传输是过程数据
                    listOf("app", "filter", "files", "download", "pinned", "player", "media", "quick_dirs", "garbage"),
                    ::tick,
                )
                BackupKind.OPLOG -> packDatastores(zip, listOf("op_log"), ::tick)
                BackupKind.MEDIA -> {
                    // 换机一次恢复全量到位：结构数据 + 记录 + 图片缓存合在一个 zip。
                    // 图片为空不算失败（新装机/刚清缓存也可能没图，结构数据仍然有价值）
                    exportTables(
                        zip,
                        tables = listOf(
                            "libraries", "movies", "episodes", "actors",
                            "movie_actors", "tags", "movie_tags", "scan_state",
                            "scan_log", "watch_history",
                        ),
                        entryName = "library.db",
                        tick = ::tick,
                    )
                    if (!packImageCache(zip, ::tick)) {
                        Log.w(TAG, "图片缓存为空（media_img 不存在或没有文件），本次备份只含结构数据与记录")
                    }
                }
            }
        }
    }

    /**
     * 这次打包要读的数据源文件（[buildPayload] 的进度分母）。
     * 只列一遍、只读长度，不在意它和实际进 zip 的内容有一点出入 —— 进度条要的是"大概还要多久"。
     */
    private fun payloadSources(kind: BackupKind): List<File> = when (kind) {
        BackupKind.CONFIG, BackupKind.OPLOG -> {
            val names = if (kind == BackupKind.CONFIG) {
                listOf("app", "filter", "files", "download", "pinned", "player", "media", "quick_dirs", "garbage")
            } else {
                listOf("op_log")
            }
            names.map { File(File(context.filesDir, "datastore"), "$it.preferences_pb") }.filter { it.exists() }
        }
        BackupKind.MEDIA -> {
            val db = runCatching { mediaDb.openHelper.writableDatabase.path }
                .getOrNull()?.let(::File)?.takeIf { it.exists() }
            val imgDir = ImageUrlResolver.mediaCacheDir(mediaCacheRoot)
            listOfNotNull(db) + (imgDir.takeIf { it.isDirectory }
                ?.walkTopDown()?.filter { it.isFile }?.toList().orEmpty())
        }
    }

    /** 流式拷贝 + 逐段回调字节数（打包进度的全部来源，见 [buildPayload]） */
    private fun InputStream.copyToCounting(out: java.io.OutputStream, tick: (Long) -> Unit) {
        val buf = ByteArray(DEFAULT_BUFFER_SIZE * 4)
        while (true) {
            val r = read(buf)
            if (r < 0) break
            out.write(buf, 0, r)
            tick(r.toLong())
        }
    }

    /** 把指定 DataStore 的 preferences_pb 打进 zip（DataStore 名白名单，防路径穿越） */
    private fun packDatastores(zip: ZipOutputStream, names: List<String>, tick: (Long) -> Unit) {
        val dir = File(context.filesDir, "datastore")
        for (n in names) {
            val f = File(dir, "$n.preferences_pb")
            if (!f.exists()) continue
            zip.putNextEntry(ZipEntry("datastore/$n.preferences_pb"))
            FileInputStream(f).use { it.copyToCounting(zip, tick) }
            zip.closeEntry()
        }
    }

    /**
     * 打包媒体库图片缓存（media_img：海报/背景/剧照/头像/裁切兜底海报，全部按 pick_code 命名）。
     * 换机恢复后缓存键不变，海报墙/详情页直接命中，不用重新解析直链逐张重下。
     * 目录体积由 LRU 上限管着（设置里可调，默认几百 MB 级），这里流式写 zip，不整包进内存。
     * 目录不存在或没有文件返回 false（调用方按"打包失败"报给用户，日志里有原因）。
     */
    private fun packImageCache(zip: ZipOutputStream, tick: (Long) -> Unit): Boolean {
        val dir = ImageUrlResolver.mediaCacheDir(mediaCacheRoot)
        if (!dir.isDirectory) return false
        var count = 0
        dir.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(dir).invariantSeparatorsPath
            zip.putNextEntry(ZipEntry("media_img/$rel"))
            FileInputStream(f).use { it.copyToCounting(zip, tick) }
            zip.closeEntry()
            count++
        }
        if (count > 0) Log.i(TAG, "图片缓存打包完成：$count 个文件")
        return count > 0
    }

    // 把 media.db 的表子集导出成独立 db 文件：ATTACH 一个临时库，对每张表
    // CREATE TABLE bak.t AS SELECT * FROM main.t（CTAS，只做数据载体，不复制主键/索引；
    // 恢复时目标表由 Room 建好，按列名交集回插即可）。
    private fun exportTables(
        zip: ZipOutputStream,
        tables: List<String>,
        entryName: String,
        tick: (Long) -> Unit,
    ) {
        val db = mediaDb.openHelper.writableDatabase
        val tmp = File(context.cacheDir, "backup/$entryName")
        tmp.parentFile?.mkdirs()
        if (tmp.exists()) tmp.delete()
        var detached = false
        try {
            db.execSQL("ATTACH DATABASE '${tmp.absolutePath.replace("'", "''")}' AS bak")
            for (t in tables) {
                db.execSQL("CREATE TABLE bak.`$t` AS SELECT * FROM main.`$t`")
            }
            // 先 DETACH 再读文件：DETACH 会把附属库落盘，否则 zip 里可能少最后一批页
            db.execSQL("DETACH DATABASE bak")
            detached = true
            zip.putNextEntry(ZipEntry(entryName))
            FileInputStream(tmp).use { it.copyToCounting(zip, tick) }
            zip.closeEntry()
        } finally {
            // 正常路径上面已经 DETACH 过，再来一次会刷一条 "no such database: bak" 的
            // SQLiteLog 报错 —— 看着像失败其实无害，只在没成功 detach 时才兜底
            if (!detached) runCatching { db.execSQL("DETACH DATABASE bak") }
            tmp.delete()
        }
    }

    // ---------------- 恢复 ----------------

    /**
     * 统计从文件实际读掉的字节（恢复进度的来源）：zip 的读取都经过它，
     * ZipInputStream 按块读底层流，按"压缩字节消费量"报进度就足够平滑。
     */
    private class CountingInputStream(
        private val src: InputStream,
        private val tick: (Long) -> Unit,
    ) : InputStream() {
        private var count = 0L

        override fun read(): Int {
            val b = src.read()
            if (b >= 0) {
                count += 1
                tick(count)
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = src.read(b, off, len)
            if (r > 0) {
                count += r
                tick(count)
            }
            return r
        }

        override fun skip(n: Long): Long = src.skip(n).also {
            if (it > 0) {
                count += it
                tick(count)
            }
        }

        override fun available(): Int = src.available()

        override fun close() = src.close()
    }

    private fun zipInput(file: File, tick: (Long) -> Unit): ZipInputStream =
        ZipInputStream(CountingInputStream(FileInputStream(file), tick).buffered())

    /**
     * 恢复 DataStore 类（CONFIG/OPLOG）：解 zip，按白名单覆盖对应 DataStore 的
     * preferences_pb 文件。
     * 调用方要在拿到 needsRestart=true 后提示重启进程。
     *
     * ⚠️ 别在这类 KDoc 里写"目录 + 斜杠 + 星号 + 后缀"这种通配符 —— 斜杠紧跟星号会
     * 开启 Kotlin 的【嵌套块注释】，直接吞掉后面整个文件（本文件实测踩过）。
     */
    private fun restoreDatastores(kind: BackupKind, zipFile: File, tick: (Long) -> Unit): RestoreResult {
        val allowed = when (kind) {
            BackupKind.CONFIG -> setOf(
                "app", "filter", "files", "download", "pinned", "player", "media", "quick_dirs", "garbage",
            )
            else -> setOf("op_log")
        }
        val targetDir = File(context.filesDir, "datastore")
        var restored = 0
        zipInput(zipFile, tick).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val m = Regex("^datastore/([a-z_]+)\\.preferences_pb$").find(entry.name)
                if (m != null && m.groupValues[1] in allowed) {
                    File(targetDir, "${m.groupValues[1]}.preferences_pb").outputStream().use {
                        zip.copyTo(it)
                    }
                    restored++
                }
                zip.closeEntry()
            }
        }
        return if (restored > 0) {
            RestoreResult.Ok("已恢复 ${kind.label}（覆盖 $restored 个配置文件），重启 App 后生效", true)
        } else {
            RestoreResult.Failed("备份文件里没有可恢复的内容")
        }
    }

    /**
     * 恢复媒体库（MEDIA）：一个 zip 里同时有结构数据（library.db）与图片缓存（media_img 下的文件）。
     * 一趟解压 —— db 落到 backup_restore，图片**合并**放回 media_img（不清现有；mtime 按 zip 还原，
     * media_img 的 LRU 淘汰看 mtime，不还原淘汰顺序就乱了）；然后逐表按列名交集清空回插。
     * ⚠️ 两处防线：entry 名按 canonicalPath 必须落在目标目录内（zip 从云端下来，防穿越）；
     * db 没解出来就报错返回（旧实现忘了解压这一步，ATTACH 的目标永远不存在，恢复必失败 —— 已修）。
     */
    private fun restoreMedia(zipFile: File, tick: (Long) -> Unit): RestoreResult {
        val tables = listOf(
            "libraries", "movies", "episodes", "actors",
            "movie_actors", "tags", "movie_tags", "scan_state",
            "scan_log", "watch_history",
        )
        val dbFile = File(context.cacheDir, "backup_restore/library.db")
        val imgDir = ImageUrlResolver.mediaCacheDir(mediaCacheRoot)
        imgDir.mkdirs()
        val imgPrefix = imgDir.canonicalPath + File.separator
        var imgCount = 0
        var imgBytes = 0L
        zipInput(zipFile, tick).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when {
                    entry.name == "library.db" && !entry.isDirectory -> {
                        dbFile.outputStream().use { zip.copyTo(it) }
                    }
                    entry.name.startsWith("media_img/") && !entry.isDirectory -> {
                        val out = File(imgDir, entry.name.removePrefix("media_img/"))
                        if (out.canonicalPath.startsWith(imgPrefix)) {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { zip.copyTo(it) }
                            if (entry.time > 0) out.setLastModified(entry.time)
                            imgCount++
                            imgBytes += out.length()
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        if (!dbFile.exists() || dbFile.length() == 0L) {
            return RestoreResult.Failed("备份文件里没有媒体库结构数据")
        }

        val db = mediaDb.openHelper.writableDatabase
        var rows = 0L
        try {
            db.execSQL("ATTACH DATABASE '${dbFile.absolutePath.replace("'", "''")}' AS bak")
            db.beginTransaction()
            try {
                for (t in tables) {
                    val mainCols = pragmaColumns(db, "main", t)
                    val bakCols = pragmaColumns(db, "bak", t)
                    val cols = bakCols.filter { it in mainCols }
                    if (cols.isEmpty()) continue
                    val colList = cols.joinToString(",") { "`$it`" }
                    db.execSQL("DELETE FROM main.`$t`")
                    db.execSQL("INSERT INTO main.`$t` ($colList) SELECT $colList FROM bak.`$t`")
                    rows += db.query("SELECT changes()").use { c ->
                        c.moveToFirst(); c.getLong(0)
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                // ★ 成功路径也必须 endTransaction。只标记成功不提交的话，事务一直挂在写连接上：
                // 界面已经报"已恢复"，数据却要等连接关闭时**整批回滚**掉；而且事务没结束前
                // DETACH 会报 "database bak is locked"，紧接着 restoreDir 被删，等于把一个
                // 还挂着的库文件从底下删了。这个 bug 让恢复"看着成功、实则没生效"。
                db.endTransaction()
            }
        } finally {
            runCatching { db.execSQL("DETACH DATABASE bak") }
                .onFailure { Log.w(TAG, "DETACH DATABASE bak 失败：${it.message}") }
        }
        val imgPart = if (imgCount > 0) "，合并 $imgCount 张图片（${Format.size(imgBytes)}）" else "（备份里没有图片缓存）"
        return RestoreResult.Ok("已恢复媒体库（$rows 行$imgPart），立即生效", false)
    }

    /** 某库某表的列名列表 */
    private fun pragmaColumns(db: androidx.sqlite.db.SupportSQLiteDatabase, alias: String, table: String): List<String> {
        val cols = mutableListOf<String>()
        db.query("PRAGMA $alias.table_info(`$table`)").use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) cols += c.getString(nameIdx)
        }
        return cols
    }

    // ---------------- 云端目录与文件管理 ----------------

    /** 找/建云端备份目录，返回 cid（记住它，之后直接用） */
    private suspend fun ensureBackupDir(): String? {
        val saved = prefs.dirCid.first()
        if (saved.isNotBlank()) return saved
        val root = runCatching { parseFilesResponse(api.files(cid = "0", limit = 1000)).items }.getOrNull()
            ?: return null
        var found = root.firstOrNull { it.isDir && it.fn == BACKUP_DIR_NAME }?.fid
        if (found == null) {
            val resp = api.addFolder("0", BACKUP_DIR_NAME)
            found = resp.envData()?.optStr("file_id")?.takeIf { it.isNotBlank() }
            if (found == null) {
                // folder/add 失败（典型为目录已存在）：列根目录找回来
                found = parseFilesResponse(api.files(cid = "0", limit = 1000)).items
                    .firstOrNull { it.isDir && it.fn == BACKUP_DIR_NAME }?.fid
            }
        }
        if (found != null) prefs.setDir(found, BACKUP_DIR_NAME)
        return found
    }

    private suspend fun backupsIn(dir: String, kind: BackupKind): List<FileItem> =
        parseFilesResponse(api.files(cid = dir, limit = 1000)).items
            .filter { !it.isDir && it.fn.startsWith("pad_${kind.key}_") && it.fn.endsWith(".zip") }
            .sortedByDescending { it.fn }

    /**
     * 保留最近 [KEEP] 份，更旧的删掉。MEDIA 还会清掉旧版拆分三类
     * （pad_library_/pad_medialog_/pad_img_）的遗留文件 —— 合并份已完全取代它们；
     * prune 只在对应备份**上传成功之后**跑，删遗留不会落到"新备份没传上去旧的全没了"。
     */
    private suspend fun pruneOldBackups(dir: String, kind: BackupKind) {
        runCatching {
            val stale = backupsIn(dir, kind).drop(KEEP).toMutableList()
            if (kind == BackupKind.MEDIA) {
                val all = parseFilesResponse(api.files(cid = dir, limit = 1000)).items
                    .filter { !it.isDir && it.fn.endsWith(".zip") }
                stale += all.filter {
                    it.fn.startsWith("pad_library_") || it.fn.startsWith("pad_medialog_") || it.fn.startsWith("pad_img_")
                }
            }
            if (stale.isNotEmpty()) {
                api.deleteFiles(stale.mapNotNull { it.fid }.joinToString(","), dir)
                Log.i(TAG, "清理旧备份 ${stale.size} 个（${kind.key}）")
            }
        }
    }

    companion object {
        private const val TAG = "BackupManager"

        /** 云端备份目录名（115 根目录下，首次备份自动创建） */
        const val BACKUP_DIR_NAME = "115Pad备份"

        /** 每类保留的最近备份份数 */
        const val KEEP = 3

        /** 本地导出子目录（Download/ 下），与文件下载（util/Downloader）同一套约定 */
        private const val LOCAL_EXPORT_SUBDIR = "115OpenPad"

        /** 小文件直传阈值（与 FolderUploader 一致），超了走分片上传 */
        private const val SMALL_FILE_BYTES = 32L * 1024 * 1024

        private const val STAMP_PATTERN = "yyyyMMdd-HHmmss"
    }
}
