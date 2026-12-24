package com.open115.pad.ui.transfer

import android.app.DownloadManager
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 删除本机下载：**任务记录 + 已下载到公共目录的文件**，支持一次传多个任务（多选批量删除）。
 *
 * 为什么不能只靠旧的 `getUriForDownloadedFile() + dm.remove()`：
 * - 文件落在公共 `Download/115OpenPad/` 下，Android 10+ 归 MediaStore 管，DownloadManager
 *   又只给 `local_uri=placeholder`；`getUriForDownloadedFile()` 的 `content://downloads/my_downloads/id`
 *   删不掉 MediaStore 里的文件，`dm.remove()` 往往只摘掉任务记录 —— 表现就是「删了记录，文件还在」。
 * - Android 10（API 29）：可直删 MediaStore URI，被 `RecoverableSecurityException` 拦下时拉起系统授权，
 *   确认后重试；Android 11+（API 30+）：非本应用创建的公共文件必须走 `MediaStore.createDeleteRequest`
 *   让用户在系统弹窗里确认一次——批量删除时把选中的所有 MediaStore URI 一次交给它，只弹一次确认。
 *
 * 返回分两步（见 [beginRemoveDownloads] / [finishRemoveDownloads]）：需要系统确认时先返回
 * [RemoveOutcome.Confirm]，调用方用 ActivityResult 拉起确认弹窗；用户取消时保留下载任务与记录，
 * 用户同意后再收尾。所有判定以「文件/MediaStore 条目是否真的没了」为准，删不掉就如实返回
 * [RemoveOutcome.Failed]，并把已经删成功的任务 id 放在 `removedIds` 里。
 */
internal sealed interface RemoveOutcome {
    /** 已处理完；[removedIds] 是可以摘掉历史记录的任务；[message] 非空时给用户额外说明 */
    data class Done(
        val removedIds: Set<Long>,
        val message: String? = null,
    ) : RemoveOutcome

    /**
     * 需要拉起系统确认弹窗；用户同意后把 [token] 交给 [finishRemoveDownloads] 收尾。
     * [removedIds] 非空时表示这轮已经有一部分任务先删成功了（如 Android 10 逐条授权），
     * 调用方可以先摘掉这些任务的记录，再继续弹系统确认。
     */
    data class Confirm(
        val sender: IntentSender,
        val token: ConfirmToken,
        val removedIds: Set<Long> = emptySet(),
    ) : RemoveOutcome

    /** 没删成（任务与记录保留，用户可以重试或在系统「文件」里手动删除）；[removedIds] 为已成功部分 */
    data class Failed(
        val message: String,
        val removedIds: Set<Long> = emptySet(),
    ) : RemoveOutcome
}

internal sealed interface ConfirmToken {
    /** Android 11+：一次 createDeleteRequest 里的全部 URI；用户确认后系统已删，只需核对并摘任务 */
    data class MediaStoreRequest(val mediaUris: List<Uri>) : ConfirmToken

    /** Android 10：还有 MediaStore 条目需要用户授权，确认后重试；可能还有下一条要再确认 */
    data object RetryMediaDelete : ConfirmToken
}

/**
 * 第一步：判断该怎么删并尽量删掉文件。
 *
 * Android 11+ 且选中的已完成文件还在：把它们的 MediaStore URI 一次性交给系统删除确认；
 * 用户取消/只删记录的任务直接摘任务；旧系统或拿不到 URI 时走落地文件直删兜底。
 */
internal suspend fun beginRemoveDownloads(context: Context, tasks: List<DlTask>): RemoveOutcome =
    withContext(Dispatchers.IO) {
        if (tasks.isEmpty()) return@withContext RemoveOutcome.Done(emptySet())
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            ?: return@withContext RemoveOutcome.Failed("系统下载器不可用")
        val resolver = context.contentResolver

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 已完成且 MediaStore 条目还在的文件：合并成一次系统删除请求（只弹一次确认）
            val uris = tasks.mapNotNull { t ->
                if (t.status != DownloadManager.STATUS_SUCCESSFUL) return@mapNotNull null
                val uri = mediaUriOf(t) ?: return@mapNotNull null
                uri.takeIf { mediaExists(resolver, it) }
            }.distinct()
            if (uris.isNotEmpty()) {
                val sender = createDeleteRequest(context, uris)
                if (sender != null) {
                    return@withContext RemoveOutcome.Confirm(sender, ConfirmToken.MediaStoreRequest(uris))
                }
            }
            finalizeDownloads(context, tasks, dm, confirmedMedia = emptySet(), allowRetryConfirm = false)
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            // Android 10 没有批量删除接口：逐条尝试，遇到 RecoverableSecurityException 就拉起授权
            finalizeDownloads(context, tasks, dm, confirmedMedia = emptySet(), allowRetryConfirm = true)
        } else {
            finalizeDownloads(context, tasks, dm, confirmedMedia = emptySet(), allowRetryConfirm = false)
        }
    }

/**
 * 第二步：系统确认回来后收尾。
 *
 * [granted] = false（用户取消系统弹窗）时**什么都不动**，任务与记录保留，返回提示；
 * 同意后核对文件确实没了，再摘掉 DownloadManager 任务。
 */
internal suspend fun finishRemoveDownloads(
    context: Context,
    tasks: List<DlTask>,
    token: ConfirmToken,
    granted: Boolean,
): RemoveOutcome = withContext(Dispatchers.IO) {
    if (!granted) return@withContext RemoveOutcome.Failed("已取消删除")
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        ?: return@withContext RemoveOutcome.Failed("系统下载器不可用")
    when (token) {
        is ConfirmToken.MediaStoreRequest -> finalizeDownloads(
            context = context,
            tasks = tasks,
            dm = dm,
            confirmedMedia = token.mediaUris.toSet(),
            allowRetryConfirm = false,
        )
        ConfirmToken.RetryMediaDelete -> finalizeDownloads(
            context = context,
            tasks = tasks,
            dm = dm,
            confirmedMedia = emptySet(),
            allowRetryConfirm = true,
        )
    }
}

/**
 * 逐个任务核对/删除文件并摘 DownloadManager 任务。
 *
 * - 已完成且 MediaStore 条目已不在：直接摘任务；
 * - [confirmedMedia] 里的条目：用户已同意系统删除，确认条目确实没了再摘任务，仍在则报失败；
 * - Android 10 且有 [allowRetryConfirm]：重试删 MediaStore URI，再被拦就返回下一次授权；
 * - 其余（旧系统 file:// 路径、无 MediaStore URI、进行中/失败任务）：走 [fallbackRemoveFile]。
 */
private fun finalizeDownloads(
    context: Context,
    tasks: List<DlTask>,
    dm: DownloadManager,
    confirmedMedia: Set<Uri>,
    allowRetryConfirm: Boolean,
): RemoveOutcome {
    val resolver = context.contentResolver
    val removed = LinkedHashSet<Long>()
    val errors = ArrayList<String>()

    for (task in tasks) {
        val mediaUri = mediaUriOf(task)
        val finished = task.status == DownloadManager.STATUS_SUCCESSFUL
        var error: String? = null

        if (finished && mediaUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val exists = mediaExists(resolver, mediaUri)
            when {
                !exists -> Unit // 文件已被用户删过/移走：直接摘任务
                mediaUri in confirmedMedia -> error = "系统未删除文件：${task.name}"
                allowRetryConfirm && Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> {
                    val attempt = tryDeleteMediaUri(resolver, mediaUri)
                    if (!attempt.gone) {
                        if (attempt.sender != null) {
                            // 还有下一条要用户授权；这轮已成功的先交回调用方摘记录
                            return RemoveOutcome.Confirm(
                                attempt.sender,
                                ConfirmToken.RetryMediaDelete,
                                removed.toSet(),
                            )
                        }
                        error = "没有删除文件的权限：${task.name}（可在系统「文件」里手动删除）"
                    }
                }
                else -> error = fallbackRemoveFile(context, task, dm, mediaUri)
            }
        } else {
            error = fallbackRemoveFile(context, task, dm, mediaUri)
        }

        if (error == null) {
            runCatching { dm.remove(task.id) }
            removed += task.id
        } else {
            errors += error
        }
    }

    return when {
        errors.isEmpty() -> RemoveOutcome.Done(removed.toSet())
        removed.isEmpty() -> RemoveOutcome.Failed(errors.joinToString("；"))
        else -> RemoveOutcome.Failed("部分删除失败：" + errors.joinToString("；"), removed.toSet())
    }
}

private fun mediaUriOf(task: DlTask): Uri? = task.mediaUri?.takeIf { it.isNotBlank() }
    ?.let { runCatching { Uri.parse(it) }.getOrNull() }

/** MediaStore 条目还在吗？查询失败按"还在"处理，宁可不让删也不误摘任务 */
private fun mediaExists(resolver: ContentResolver, uri: Uri): Boolean = runCatching {
    resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
        ?.use { it.moveToFirst() } == true
}.getOrDefault(true)

@RequiresApi(Build.VERSION_CODES.R)
private fun createDeleteRequest(context: Context, mediaUris: List<Uri>): IntentSender? = runCatching {
    MediaStore.createDeleteRequest(context.contentResolver, mediaUris).intentSender
}.getOrNull()

/** 删 MediaStore 条目的一次尝试：成功 / 需要用户授权 / 失败 */
private class MediaDeleteAttempt(val sender: IntentSender?, val gone: Boolean)

@RequiresApi(Build.VERSION_CODES.Q)
private fun tryDeleteMediaUri(resolver: ContentResolver, mediaUri: Uri): MediaDeleteAttempt = try {
    val rows = resolver.delete(mediaUri, null, null)
    MediaDeleteAttempt(null, rows > 0 || !mediaExists(resolver, mediaUri))
} catch (e: RecoverableSecurityException) {
    // Android 10：系统要求用户确认——把授权 IntentSender 交回 UI 拉起
    MediaDeleteAttempt(e.userAction.actionIntent.intentSender, false)
} catch (e: SecurityException) {
    MediaDeleteAttempt(null, !mediaExists(resolver, mediaUri))
} catch (e: Exception) {
    MediaDeleteAttempt(null, !mediaExists(resolver, mediaUri))
}

/**
 * 旧系统/兜底链路：直接删 file:// 落地路径（Android 9 及以下有写外部存储权限时生效），
 * 或删 MediaStore 条目（仅当系统允许且无授权弹窗时成功），或清理进行中/失败任务的半成品。
 * 返回 null = 文件已不存在（可以摘任务），非 null = 删不掉的原因。不在这里调用 `dm.remove`。
 */
private fun fallbackRemoveFile(
    context: Context,
    task: DlTask,
    dm: DownloadManager,
    mediaUri: Uri?,
): String? {
    val resolver = context.contentResolver
    val path = task.localUri?.takeIf { it.startsWith("file://") }
        ?.let { runCatching { Uri.parse(it).path }.getOrNull() }
    val file = path?.let { runCatching { File(it) }.getOrNull() }

    if (file != null) {
        // Android 9 及以下：有写外部存储权限时直接删文件
        if (file.exists()) runCatching { file.delete() }
        if (file.exists()) {
            // 没有直接写权限时，试试下载器 URI（provider 侧可能代为删除）
            runCatching {
                dm.getUriForDownloadedFile(task.id)?.let { resolver.delete(it, null, null) }
            }
        }
        if (file.exists()) {
            return "无法删除已下载的文件：${task.name}（可在系统「文件」里手动删除）"
        }
        return null
    }

    if (mediaUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        // 拿不到 file:// 路径（Q+ 的 placeholder）时按 MediaStore 条目判断
        if (!mediaExists(resolver, mediaUri)) return null
        runCatching { resolver.delete(mediaUri, null, null) }
        if (mediaExists(resolver, mediaUri)) {
            return "无法删除已下载的文件：${task.name}（可在系统「文件」里手动删除）"
        }
        return null
    }

    if (task.status == DownloadManager.STATUS_SUCCESSFUL) {
        // 没有路径也没有 MediaStore URI：确认不了文件是否还在——仍尝试下载器 URI 删除
        runCatching {
            dm.getUriForDownloadedFile(task.id)?.let { resolver.delete(it, null, null) }
        }
    }
    return null
}
