package com.open115.pad.data

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 预览条选帧 v2 的纯逻辑（不依赖 Android，可在 JVM 单测里直接跑）。
 *
 * v1 只按片长等分取点：每 5 分钟一张、包含片头片尾、完全不看画面内容。
 * v2 在**避开片头片尾的窗口**里探约两倍候选，再按两件事挑帧：
 * - **信息量**：太暗/过曝/太平的帧（黑场、淡入淡出、黑底演职员表、纯色背景、白闪）降级；
 * - **多样性**：用与「同片多版本」同一套 9×8 灰度 dHash 比，已选帧的近似重复画面（距离
 *   ≤ [DHASH_SAME_THRESHOLD]）重罚，尽量让相邻几格是不同的镜头。
 *
 * 时间槽仍保证覆盖：目标 n 帧就把窗口均分成 n 个槽，每槽从附近候选中选一帧，
 * 所以挑出来的帧既按时间铺开，又不会几格都是同一画面。
 */

/** 选帧窗口的起点：跳过片头（台标/标题/黑场） */
const val STRIP_WINDOW_START = 0.06

/**
 * 选帧窗口的终点：跳过片尾（演职员表/黑场）
 */
const val STRIP_WINDOW_END = 0.92

/**
 * 时间分布的幂指数（>1 = **前密后疏**）。
 *
 * 把 0~1 的等分分位 u 先映射成 `u^1.2`：前段（片头过后、人物/场景刚交代）取样点更密，
 * 后段（进入正片后段）间距逐渐拉大。1.2 的幅度较温和：100 分钟的片首尾间隔约
 * 5.6 分钟 → 8.7 分钟（等距是 7.4 分钟）；片尾最后一张落在 86.9% 而不是 92% 边缘。
 * 1.0 等于回到等距；调大只会把更多帧压向前段。
 */
const val STRIP_DISTRIBUTION_POWER = 1.2

/** 候选数上限（每部片最多拉这么多条分片头） */
const val PROBE_MAX = 20

/**
 * 一帧候选的画像（抓帧侧解码小图后算出来）。
 *
 * @param fraction 取样比例（0~1），用于排进时间槽与算到槽位的距离
 * @param hash 9×8 灰度 dHash（同 [FrameCompare]）
 * @param lumaMean 亮度均值（0~255）
 * @param lumaStd 亮度标准差：越低画面越平（纯色/黑场/白闪）
 * @param detail 32×18 灰度上的平均相邻像素差：越低细节越少
 */
data class FrameProbe(
    val fraction: Double,
    val hash: Long,
    val lumaMean: Int,
    val lumaStd: Int,
    val detail: Int,
)

/** 小灰度图的亮度统计 */
data class LumaStats(val mean: Int, val std: Int, val detail: Int)

/** 统计灰度小图：均值 / 标准差 / 平均梯度（细节量） */
fun lumaStats(gray: IntArray, w: Int, h: Int): LumaStats {
    if (w <= 0 || h <= 0 || gray.size < w * h) return LumaStats(0, 0, 0)
    val n = w * h
    var sum = 0L
    for (i in 0 until n) sum += gray[i].coerceIn(0, 255)
    val mean = (sum / n).toInt()
    var sq = 0.0
    for (i in 0 until n) {
        val d = gray[i].coerceIn(0, 255) - mean
        sq += d * d
    }
    val std = sqrt(sq / n).roundToInt()
    var gradSum = 0L
    var gradN = 0
    for (y in 0 until h) {
        for (x in 0 until w) {
            val v = gray[y * w + x].coerceIn(0, 255)
            if (x + 1 < w) {
                gradSum += abs(v - gray[y * w + x + 1].coerceIn(0, 255))
                gradN++
            }
            if (y + 1 < h) {
                gradSum += abs(v - gray[(y + 1) * w + x].coerceIn(0, 255))
                gradN++
            }
        }
    }
    return LumaStats(mean, std, if (gradN > 0) (gradSum / gradN).toInt() else 0)
}

/**
 * 分位点 u（0~1）→ 实际取样比例：先按 [STRIP_DISTRIBUTION_POWER] 做幂曲线（前密后疏），
 * 再整体映射进去除首尾的 [STRIP_WINDOW_START, STRIP_WINDOW_END] 窗口。
 */
private fun windowAt(u: Double): Double {
    val t = u.coerceIn(0.0, 1.0).pow(STRIP_DISTRIBUTION_POWER)
    return STRIP_WINDOW_START + (STRIP_WINDOW_END - STRIP_WINDOW_START) * t
}

/**
 * 预览条 v2 的**目标时间槽**：n 个分位中点经幂曲线映射进窗口（前密后疏 + 避开片头片尾）。
 *
 * 例：n=2 → 0.223 / 0.669；n=10 → 0.084 / 0.148 / 0.223 / … / 0.869（间隔从约 0.065 递增到 0.101，
 * 等距时是 0.086）。不再采到 0.05 的片头与 0.95 的片尾。
 */
fun stripTargetFractions(n: Int): List<Double> {
    val count = n.coerceIn(1, STRIP_MAX_FRAMES)
    return (0 until count).map { windowAt((it + 0.5) / count) }
}

/**
 * 候选数：普通转码档取 2n（4~20，每槽约 2 个候选）；原画兜底档收窄到 n+2（4~20）——
 * 原画一个 I 帧可能超过 376KB，解不出来时会扩到 3MB 重试，候选太多流量兜不住。
 */
fun probeCountFor(targetCount: Int, originalTier: Boolean = false): Int {
    val n = targetCount.coerceAtLeast(1)
    val desired = if (originalTier) n + 2 else n * 2
    return desired.coerceIn(4, PROBE_MAX)
}

/** 候选取样比例：与目标槽位同一窗口、同一条幂曲线均匀铺开（每槽 2 个候选），数量见 [probeCountFor] */
fun stripCandidateFractions(targetCount: Int, originalTier: Boolean = false): List<Double> {
    val m = probeCountFor(targetCount, originalTier)
    return (0 until m).map { windowAt((it + 0.5) / m) }
}

/** 低信息帧：太暗（黑场/淡入/黑底字幕）、过曝（白闪）、太平（纯色/虚焦） */
fun isLowInformation(p: FrameProbe): Boolean =
    p.lumaMean < 20 || p.lumaMean > 238 || p.lumaStd < 8

/** 单帧质量分（约 0~1）：对比度为主，细节与亮度适中为辅 */
fun probeQuality(p: FrameProbe): Double {
    val contrast = p.lumaStd.coerceIn(0, 96) / 96.0
    val detail = p.detail.coerceIn(0, 48) / 48.0
    val brightness = 1.0 - abs(p.lumaMean - 128) / 128.0
    return 0.55 * contrast + 0.25 * detail + 0.20 * brightness
}

/** 选帧综合分：质量 + 与已选帧的差异度 − 近似重复惩罚 */
private fun pickScore(p: FrameProbe, picked: List<FrameProbe>): Double {
    val q = probeQuality(p)
    if (picked.isEmpty()) return q
    val minDist = picked.minOf { hamming(p.hash, it.hash) }
    val diversity = (minDist / 24.0).coerceIn(0.0, 1.0)
    val duplicate = if (minDist <= DHASH_SAME_THRESHOLD) 0.6 else 0.0
    return q + 0.35 * diversity - duplicate
}

/**
 * 从候选里挑 [targetCount] 帧，返回候选下标（按取样位置升序 / 时间顺序）。
 *
 * 规则：
 * 1. 先排除低信息帧；**只有好帧不够 n 张时**才把低信息帧放回来兜底（全暗片/全黑片也要能出条）；
 * 2. 按 [stripTargetFractions] 从左到右逐槽选：每槽的候选区间是幂曲线下 `[i/n, (i+1)/n]`
 *    映射出来的那一段（前密后疏，每槽约 2 个候选）；槽内没有候选（短视频分片去重后常见）
 *    就退到离目标最近的候选；
 * 3. 槽内按"质量 + 与已选帧的差异度 − 近似重复罚分"取最高，所以同一槽里会避开
 *    已选过的那一帧画面；所选下标最终按时间升序返回。
 */
fun selectPreviewFrames(probes: List<FrameProbe>, targetCount: Int): List<Int> {
    if (probes.isEmpty() || targetCount <= 0) return emptyList()
    val n = targetCount.coerceAtMost(probes.size)
    val targets = stripTargetFractions(n)
    val good = probes.withIndex().filter { !isLowInformation(it.value) }
    val pool = (if (good.size >= n) good else probes.withIndex()).toMutableList()
    val picked = ArrayList<IndexedValue<FrameProbe>>(n)
    for ((slot, t) in targets.withIndex()) {
        if (pool.isEmpty()) break
        val lo = windowAt(slot.toDouble() / n)
        val hi = windowAt((slot + 1).toDouble() / n)
        var local = pool.filter { it.value.fraction >= lo - 1e-9 && it.value.fraction <= hi + 1e-9 }
        if (local.isEmpty()) {
            val nearest = pool.minOf { abs(it.value.fraction - t) }
            local = pool.filter { abs(it.value.fraction - t) <= nearest + 1e-9 }
        }
        val best = local.maxWithOrNull(
            compareBy<IndexedValue<FrameProbe>> { pickScore(it.value, picked.map { p -> p.value }) }
                .thenBy { -abs(it.value.fraction - t) } // 同分更靠近槽位中心者优先
                .thenByDescending { it.index },         // 再同分取靠前的候选，结果稳定
        ) ?: continue
        picked += best
        pool.remove(best)
    }
    return picked.sortedBy { it.value.fraction }.map { it.index }
}

/**
 * 封面取所有候选里质量最高的一帧；同质量优先靠近 [PREVIEW_AT]（30% 处）。
 * 没有非低信息帧时才回退到低信息帧里挑——封面不能因为整片偏暗就空着。
 */
fun bestCoverIndex(probes: List<FrameProbe>): Int? {
    if (probes.isEmpty()) return null
    val good = probes.indices.filter { !isLowInformation(probes[it]) }
    val pool = if (good.isNotEmpty()) good else probes.indices.toList()
    return pool.maxWithOrNull(
        compareBy<Int> { probeQuality(probes[it]) }
            .thenBy { -abs(probes[it].fraction - PREVIEW_AT) }
            .thenByDescending { it },
    )
}
