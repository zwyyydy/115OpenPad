package com.open115.pad.data

import android.content.ClipboardManager
import android.content.Context
import com.open115.pad.util.LinkParser
import com.open115.pad.util.LinkType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 链接来源：决定是弹窗二次确认还是直接自动提交 */
enum class LinkSource {
    /** 剪贴板识别 → 是否静默由设置项 autoSubmitClipboardDownload 决定 */
    CLIPBOARD,

    /** 外部 App 唤起（Deep Link / 磁力 / 系统分享）→ 默认自动提交 */
    EXTERNAL,
}

/** 一条待处理的下载请求（剪贴板可能一次识别出多条，打包在同一个请求里） */
data class DownloadRequest(
    /** 主链接：单条时的提交值 / 操作日志摘要 / 二次确认抽屉的主预览 */
    val url: String,
    val type: LinkType,
    val preview: String,
    val source: LinkSource,
    /** 本次要提交的全部链接；提交器接受换行分隔，多条一次提交 */
    val urls: List<String> = listOf(url),
    /** 与 [urls] 一一对应的展示文本（磁力取 dn=，其余为截断链接） */
    val previews: List<String> = listOf(preview),
)

/**
 * 剪贴板与外部唤起的链接汇聚点。
 *
 * 两条来源都汇到这里，UI 只盯一个 StateFlow —— "去重""静默 / 二次确认"这类策略只写一份。
 * 用 StateFlow 承载待处理请求：即使请求到达时界面还没建好（冷启动），也不会丢。
 */
class DownloadLinkBus(
    private val context: Context,
    private val prefs: DownloadPrefs,
) {

    private val _pending = MutableStateFlow<DownloadRequest?>(null)
    val pending: StateFlow<DownloadRequest?> = _pending.asStateFlow()

    /**
     * 读取剪贴板并识别链接。
     *
     * 必须在窗口拿到焦点后调用：Android 10+ 只在应用处于前台且持有焦点时允许读剪贴板，
     * 否则只会拿到 null，并在系统日志里留下 "Denying clipboard access" 警告。
     *
     * 命中后按**整段文本的 MD5** 记入偏好：同一内容只解析一次，切来切去不再重复弹窗。
     *
     * 一次识别出文本里的**全部**链接（与手动添加框共用 extractForSubmit 全文扫描），
     * 不再像 parse() 那样只取第一条。
     */
    suspend fun checkClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return

        // 外部唤起优先：应用被唤起时窗口刚获焦，剪贴板检查（延迟 250ms 后跑）可能晚于
        // offerExternal 落地，若此时写入剪贴板请求就会把外部请求顶掉——表现就是"应用已
        // 在运行时被联动，既没提交也没弹返回询问"。这里直接让位，剪贴板内容留到下次焦点
        // 变化再处理（落盘指纹也一并推迟，避免这次内容被永久跳过）。
        if (_pending.value?.source == LinkSource.EXTERNAL) return

        val key = LinkParser.contentKey(text)
        if (key == prefs.currentLastClipboardKey()) return
        // 先落盘再解析：即使这段文本里没有链接（或提交失败），也不会反复读同一段剪贴板
        prefs.setLastClipboardKey(key)

        // parse() 只返回一条，而复制来的常是一整段磁力/电驴列表 —— 用手动添加框同款
        // 全文提取，把全部链接打包进一个请求（提交器支持换行分隔，一次提交）。
        val urls = LinkParser.extractForSubmit(text)
        if (urls.isEmpty()) return
        val parsed = urls.map { LinkParser.parse(it) }
        // 主预览用原文解析（磁力能拿到 dn= 文件名），比规范化后的裸 hash 友好
        val primary = LinkParser.parse(text)
        _pending.value = DownloadRequest(
            url = primary?.url ?: urls.first(),
            type = primary?.type ?: parsed.firstOrNull()?.type ?: LinkType.HTTP,
            preview = primary?.preview ?: urls.first(),
            source = LinkSource.CLIPBOARD,
            urls = urls,
            previews = parsed.mapIndexed { i, link -> link?.preview ?: urls[i] },
        )
    }

    /**
     * 外部 App 唤起：解析出链接就入队（是否自动提交由调用方按来源决定）。
     * @return 是否成功识别出链接
     */
    fun offerExternal(rawText: String?): Boolean {
        val link = LinkParser.parse(rawText) ?: return false
        _pending.value = DownloadRequest(link.url, link.type, link.preview, LinkSource.EXTERNAL)
        return true
    }

    /**
     * 取出并清空当前请求。
     * 处理完或用户取消后**必须**调用，否则重组/重建时会被反复消费。
     */
    fun consume() {
        _pending.value = null
    }
}
