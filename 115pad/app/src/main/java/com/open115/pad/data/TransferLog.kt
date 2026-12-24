package com.open115.pad.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.transferDataStore by preferencesDataStore(name = "transfer")

/** 一次本机下载的开始记录（DownloadManager 不暴露任务创建时间，只能自己记） */
@Serializable
data class DownloadRecord(
    val id: Long,
    val name: String,
    val startedAt: Long,
)

/**
 * 一次上传的记录。小文件是"一次性 PUT"没有进度；大文件走分片上传，
 * 每传完一片回写一次 uploaded（整数百分比变化才落库），传输中心能显示进度。
 * 开始/结束时间、目标目录、成败与是否秒传都值得留痕——云盘里文件名相同、
 * 时间久了根本想不起来传哪去了。
 */
@Serializable
data class UploadRecord(
    val id: Long,
    val name: String,
    val size: Long,
    /** 目标目录 cid（根目录为 "0"） */
    val targetCid: String,
    /** 目标目录展示名；调用方拿不到（如"与视频同目录"）时为 null */
    val targetName: String? = null,
    val startedAt: Long,
    /** 已上传字节（分片上传才有意义；小文件保持 0 = 不显示进度） */
    val uploaded: Long = 0,
    /** null = 上传中 */
    val finishedAt: Long? = null,
    val ok: Boolean? = null,
    val reused: Boolean = false,
    val error: String? = null,
    /** 用户主动暂停（会话保留，传输中心点「继续」可从断点续传）；重启后保持暂停不被自动恢复 */
    val paused: Boolean = false,
    // ---- 断点续传会话（init/resume 拿到后立刻落库，进程被杀也能恢复）----
    /** SAF 文件 uri（takePersistableUriPermission 后跨进程仍可读） */
    val uri: String? = null,
    /** 115 上传任务 ID（init/resume 返回） */
    val pickCode: String? = null,
    /** OSS 分片会话 ID（POST ?uploads 返回；会话服务端默认保留，ListParts 探测续传） */
    val ossUploadId: String? = null,
    /** 全量 SHA1（小写）；恢复时重算比对，文件变了就不续传 */
    val fileSha1: String? = null,
)

/**
 * 传输中心的历史记录：本机下载（DownloadManager 任务）+ 上传（文件页 / 播放器字幕上传）。
 *
 * 两份记录都只有"时间 + 名称 + 目标"，不参与业务判断，纯展示，所以用 DataStore 存
 * JSON 就够了，也不怕丢——真删了只是历史少一条。
 */
class TransferLog(private val context: Context) {

    val downloads: Flow<List<DownloadRecord>> = context.transferDataStore.data
        .map { decode(it[KEY_DOWNLOADS]) }

    val uploads: Flow<List<UploadRecord>> = context.transferDataStore.data
        .map { decode(it[KEY_UPLOADS]) }

    /**
     * 「仅删除下载记录」隐藏掉的 DownloadManager 任务 id。
     *
     * 这些任务不调用 `DownloadManager.remove()`——旧系统上它可能连带删除已落盘的文件；
     * 改为在传输中心的下载列表里按 id 过滤掉，文件原样保留在公共下载目录。
     */
    val hiddenDownloads: Flow<Set<Long>> = context.transferDataStore.data
        .map { p -> p[KEY_HIDDEN_DOWNLOADS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet() }

    suspend fun addDownload(rec: DownloadRecord) = context.transferDataStore.edit { p ->
        p[KEY_DOWNLOADS] = Json.encodeToString(
            (decode<DownloadRecord>(p[KEY_DOWNLOADS]).filterNot { it.id == rec.id } + rec)
                .takeLast(MAX_RECORDS),
        )
    }

    suspend fun removeDownload(id: Long) = context.transferDataStore.edit { p ->
        val cur = decode<DownloadRecord>(p[KEY_DOWNLOADS])
        val next = cur.filterNot { it.id == id }
        if (next.size != cur.size) p[KEY_DOWNLOADS] = Json.encodeToString(next)
    }

    /** 批量摘掉下载历史记录（多选彻底删除后调用） */
    suspend fun removeDownloads(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        context.transferDataStore.edit { p ->
            val cur = decode<DownloadRecord>(p[KEY_DOWNLOADS])
            val next = cur.filterNot { it.id in ids }
            if (next.size != cur.size) p[KEY_DOWNLOADS] = Json.encodeToString(next)
        }
    }

    /**
     * 仅删除下载记录（可多条）：摘掉历史记录并把任务 id 记入隐藏集合（列表不再显示），
     * **不调用 DownloadManager.remove、不删已下载文件**。一次 edit 完成，避免列表短暂闪回。
     */
    suspend fun detachDownloads(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        context.transferDataStore.edit { p ->
            val cur = decode<DownloadRecord>(p[KEY_DOWNLOADS])
            val next = cur.filterNot { it.id in ids }
            if (next.size != cur.size) p[KEY_DOWNLOADS] = Json.encodeToString(next)
            p[KEY_HIDDEN_DOWNLOADS] = p[KEY_HIDDEN_DOWNLOADS].orEmpty() + ids.map { it.toString() }
        }
    }

    /** 记一条"上传中"，返回记录 id 供结束后回填 */
    suspend fun beginUpload(
        name: String,
        size: Long,
        targetCid: String,
        targetName: String?,
        uri: String? = null,
    ): Long {
        var id = 0L
        context.transferDataStore.edit { p ->
            val cur = decode<UploadRecord>(p[KEY_UPLOADS])
            id = (cur.maxOfOrNull { it.id } ?: 0L) + 1L
            val rec = UploadRecord(
                id = id,
                name = name,
                size = size,
                targetCid = targetCid,
                targetName = targetName,
                startedAt = System.currentTimeMillis(),
                uri = uri,
            )
            p[KEY_UPLOADS] = Json.encodeToString((cur + rec).takeLast(MAX_RECORDS))
        }
        activeUploads.add(id)
        return id
    }

    /** init/resume 拿到上传会话后立刻落库——之后进程被杀也能按会话恢复 */
    suspend fun updateUploadSession(id: Long, sha1: String, pickCode: String, ossUploadId: String?) =
        context.transferDataStore.edit { p ->
            val cur = decode<UploadRecord>(p[KEY_UPLOADS])
            p[KEY_UPLOADS] = Json.encodeToString(
                cur.map {
                    if (it.id != id) it
                    else it.copy(fileSha1 = sha1, pickCode = pickCode, ossUploadId = ossUploadId)
                },
            )
        }

    /** 回填上传结果；ok=false 时带上错误信息 */
    suspend fun finishUpload(id: Long, ok: Boolean, reused: Boolean = false, error: String? = null) {
        activeUploads.remove(id)
        resuming.remove(id)
        uploadJobs.remove(id)
        pauseRequests.remove(id)
        cancelRequests.remove(id)
        unmarkQueued(id)
        context.transferDataStore.edit { p ->
            val cur = decode<UploadRecord>(p[KEY_UPLOADS])
            val next = cur.map { r ->
                if (r.id != id) r
                else r.copy(
                    finishedAt = System.currentTimeMillis(),
                    ok = ok,
                    reused = reused,
                    error = error,
                    paused = false,
                )
            }
            p[KEY_UPLOADS] = Json.encodeToString(next)
        }
    }

    /**
     * 取走"中断待续传"的上传记录（进程被杀时 finishUpload 没跑，记录停留在上传中）。
     * 只认领带文件来源（uri）且当前不在进行中的记录——分片记录按会话跳片续传，
     * 小文件记录重读文件从头传；没有 uri 的内存上传（刮削/字幕/备份）无法恢复，略过。
     * 认领结果在进程内记账，重复调用（反复进出文件页）不会二次接管同一条。
     */
    suspend fun claimPendingUploads(): List<UploadRecord> {
        val p = context.transferDataStore.data.first()
        val fresh = decode<UploadRecord>(p[KEY_UPLOADS])
            .filter {
                it.finishedAt == null &&
                    !it.paused && // 用户主动暂停的记录重启后保持暂停，不自动恢复
                    it.uri != null &&
                    it.id !in activeUploads &&
                    resuming.add(it.id)
            }
        return fresh
    }

    /**
     * 分片上传的进度回写。调用方（uploadLargeLogged）已按整数百分比变化节流，
     * 这里不重复节流——DataStore 每次edit都是一次事务，避免大文件高频小步写。
     */
    suspend fun updateUploadProgress(id: Long, uploaded: Long) =
        context.transferDataStore.edit { p ->
            val cur = decode<UploadRecord>(p[KEY_UPLOADS])
            p[KEY_UPLOADS] = Json.encodeToString(
                cur.map { if (it.id == id) it.copy(uploaded = uploaded) else it },
            )
        }

    /** 单条上传记录（自动续传重试前查会话信息用） */
    suspend fun uploadRecord(id: Long): UploadRecord? =
        context.transferDataStore.data.first()
            .let { decode<UploadRecord>(it[KEY_UPLOADS]).find { r -> r.id == id } }

    // ==================== 暂停 / 继续 / 取消 ====================

    /** 暂停：标记 paused=true（会话信息已在库上），下次「继续」走断点续传 */
    suspend fun pauseUpload(id: Long) {
        activeUploads.remove(id)
        resuming.remove(id)
        uploadJobs.remove(id)
        pauseRequests.remove(id)
        unmarkQueued(id)
        context.transferDataStore.edit { p ->
            val cur = decode<UploadRecord>(p[KEY_UPLOADS])
            p[KEY_UPLOADS] = Json.encodeToString(
                cur.map { if (it.id == id) it.copy(paused = true) else it },
            )
        }
    }

    /** 继续/重试前置：登记为进行中并把 paused 清掉；重复点按（已在传）返回 false */
    suspend fun beginResume(id: Long): Boolean {
        if (id in activeUploads || id in resuming) return false
        activeUploads.add(id)
        context.transferDataStore.edit { p ->
            val cur = decode<UploadRecord>(p[KEY_UPLOADS])
            p[KEY_UPLOADS] = Json.encodeToString(
                cur.map { if (it.id == id) it.copy(paused = false, finishedAt = null) else it },
            )
        }
        return true
    }

    /** 上传协程的 Job 登记表：传输中心暂停/取消靠它 cancel 对应协程（各上传入口自动注册） */
    fun registerJob(id: Long, job: Job) { uploadJobs[id] = job }
    fun job(id: Long): Job? = uploadJobs[id]

    /** 协程取消前先登记意图，取消落地的 catch 分支按意图分类（暂停保留会话/取消清记录） */
    fun requestPause(id: Long) { pauseRequests.add(id) }
    fun requestCancel(id: Long) { cancelRequests.add(id) }
    fun consumePauseRequest(id: Long): Boolean = pauseRequests.remove(id)
    fun consumeCancelRequest(id: Long): Boolean = cancelRequests.remove(id)

    suspend fun removeUpload(id: Long) = context.transferDataStore.edit { p ->
        activeUploads.remove(id)
        resuming.remove(id)
        uploadJobs.remove(id)
        pauseRequests.remove(id)
        cancelRequests.remove(id)
        unmarkQueued(id)
        val cur = decode<UploadRecord>(p[KEY_UPLOADS])
        val next = cur.filterNot { it.id == id }
        if (next.size != cur.size) p[KEY_UPLOADS] = Json.encodeToString(next)
    }

    suspend fun clearUploads() = context.transferDataStore.edit { it[KEY_UPLOADS] = "[]" }

    /** 传输中心的记录总数（用于导航角标之类的轻量展示） */
    suspend fun counts(): Pair<Int, Int> {
        val p = context.transferDataStore.data.first()
        return decode<DownloadRecord>(p[KEY_DOWNLOADS]).size to decode<UploadRecord>(p[KEY_UPLOADS]).size
    }

    private inline fun <reified T> decode(raw: String?): List<T> =
        raw?.let { runCatching { Json.decodeFromString<List<T>>(it) }.getOrNull() } ?: emptyList()

    private companion object {
        const val MAX_RECORDS = 200
        /** 上传并发上限：115 上传接口对并发不友好，2 个够用且稳 */
        const val MAX_CONCURRENT_UPLOADS = 2
        val KEY_DOWNLOADS = stringPreferencesKey("download_records")
        val KEY_UPLOADS = stringPreferencesKey("upload_records")
        val KEY_HIDDEN_DOWNLOADS = stringSetPreferencesKey("hidden_download_ids")
    }

    /** 进程内正在上传/已认领续传的记录 id（内存态，防恢复扫描与进行中的上传双开） */
    // 全部并发容器：写入方有 IO 池（上传协程）与主线程（传输中心 UI）两侧，
    // HashSet/HashMap 并发写有结构损坏风险，意图集合被并发踩踏的代价是丢暂停/取消意图。
    private val activeUploads = ConcurrentHashMap.newKeySet<Long>()
    private val resuming = ConcurrentHashMap.newKeySet<Long>()

    /** 上传协程 Job（recordId → Job），TransferScreen 暂停/取消用 */
    private val uploadJobs = ConcurrentHashMap<Long, Job>()

    /** 暂停/取消意图登记：请求方先登记再 cancel 协程，catch 分支消费意图分类落地 */
    private val pauseRequests = ConcurrentHashMap.newKeySet<Long>()
    private val cancelRequests = ConcurrentHashMap.newKeySet<Long>()

    // ==================== 上传并发闸 ====================

    /**
     * 同时最多 N 个上传真正在跑（含 SHA1 计算 / init 协商），超出的在 [uploadGate]
     * 排队等许可——115 对上传接口有频控，多任务并跑只会互相拖慢并加重失败率。
     * 排队状态是纯内存态（重启后由启动扫描重新入队），不落库。
     */
    private val uploadGate = Semaphore(MAX_CONCURRENT_UPLOADS)

    /** 正在排队等许可的记录 id（按入队序），传输中心展示「排队中 · 第 N 位」用 */
    private val _queuedUploads = MutableStateFlow<List<Long>>(emptyList())
    val queuedUploads: StateFlow<List<Long>> = _queuedUploads

    fun queuedPosition(id: Long): Int? =
        _queuedUploads.value.indexOf(id).takeIf { it >= 0 }?.plus(1)

    private fun markQueued(id: Long) =
        _queuedUploads.update { it.filterNot { x -> x == id } + id }

    private fun unmarkQueued(id: Long) =
        _queuedUploads.update { it - id }

    /**
     * 排队等一个上传许可（挂起，可取消）。拿到许可后调用方必须在 finally 里
     * [releaseUploadSlot]。排队期间被取消时抛 CancellationException，由调用方
     * 现有的 catch 分类逻辑落地（取消→清记录；暂停/意外取消→保留记录）。
     */
    suspend fun acquireUploadSlot(id: Long) {
        markQueued(id)
        try {
            uploadGate.acquire()
        } catch (e: CancellationException) {
            unmarkQueued(id)
            throw e
        }
        unmarkQueued(id)
    }

    fun releaseUploadSlot() = uploadGate.release()
}
