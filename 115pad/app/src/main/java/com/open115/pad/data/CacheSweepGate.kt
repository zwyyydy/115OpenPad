package com.open115.pad.data

/**
 * 落盘缓存淘汰的"什么时候该列目录算总账"闸门。
 *
 * 以前海报缓存和视频预览缓存每写一个文件就 `listFiles()` + 求和一遍；批量扫描/批量生成时
 * 文件数 N 和写入次数 K 同步增长，光目录枚举就是 O(K·N)。大多数写入其实不可能让总量突然
 * 超限，所以这里只累计新写入的字节数，到阈值（或进程内第一次写入）才触发一次真正的全量淘汰。
 *
 * 阈值取 `min(上限, max(16MB, 上限 / 20))`：相对上限最多晚淘汰约 5%，但能把"每张图扫一次目录"降成
 * "每 5% 容量扫一次"；上限很小时退化为按上限触发，保证"写入路径自己触发淘汰"仍然成立。
 * 显式调紧上限时的立即淘汰不经过这里（直接调用各缓存的 sweep/prune）。
 *
 * 非线程安全：调用方须在各自的淘汰锁内使用（ImageUrlResolver / VideoPreviewStore 都是这样做的）。
 */
internal class CacheSweepGate(
    private val minSweepBytes: Long = DEFAULT_MIN_SWEEP_BYTES,
    private val limitDivisor: Long = DEFAULT_LIMIT_DIVISOR,
) {
    private var addedBytes = 0L
    private var swept = false

    /**
     * 记一次写入并按需回答"现在要不要扫一遍目录"。
     *
     * 返回 true 后调用方应执行全量淘汰；本闸门已同时把计数清零并标记已扫（扫失败也不影响下一次
     * 按阈值再来）。外部主动做过全量淘汰时调用 [markSwept]；上限 ≤ 0（不限制）时只重置状态，永不触发扫描。
     */
    fun recordWrite(bytes: Long, limitBytes: Long): Boolean {
        if (limitBytes <= 0L) {
            reset()
            return false
        }
        if (bytes > 0L) {
            addedBytes = if (addedBytes > Long.MAX_VALUE - bytes) Long.MAX_VALUE else addedBytes + bytes
        }
        // 小上限（测试/用户把上限压得很低）不能让 16MB 的固定下限把"一直不超过上限"废掉：
        // 阈值最多不超过上限本身，仍然比"每写一次就扫"宽松得多。
        val threshold = minOf(limitBytes, maxOf(minSweepBytes, limitBytes / limitDivisor))
            .coerceAtLeast(1L)
        if (swept && addedBytes < threshold) return false
        addedBytes = 0L
        swept = true
        return true
    }

    /** 外部已经做过一次全量淘汰（如设置页调小上限后的立即清理）：重置累计量 */
    fun markSwept() {
        addedBytes = 0L
        swept = true
    }

    /** 缓存被清空/目录失效：下一次写入重新做一次初始化扫描（目录为空，代价很小） */
    fun reset() {
        addedBytes = 0L
        swept = false
    }

    companion object {
        const val DEFAULT_MIN_SWEEP_BYTES: Long = 16L * 1024 * 1024
        const val DEFAULT_LIMIT_DIVISOR: Long = 20L
    }
}
