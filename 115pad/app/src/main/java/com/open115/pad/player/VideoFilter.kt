package com.open115.pad.player

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * 视频滤镜参数（实验室功能）。
 *
 * 字段语义与默认值都照搬 [dkfilter](https://github.com/Doikki/DKVideoPlayer) 那套实验管线：
 * 默认构造 = 原图（无滤镜），每个字段都是"相对中性值的偏移"，这样"要不要真的过 GL"
 * 只要跟默认值比一次就知道（见 [isNeutral]）。
 *
 * 分两组：
 *  - 滑块组（亮度/对比度/饱和度/色温/磨皮/暗角）在播放器面板里可实时调；
 *  - 风格组（阴影色、高光色、色调、gamma、褪色、单色）只由预设给值，不单独暴露滑块 ——
 *    预设之所以有"风格"，靠的就是这几个，开放出去反而会把预设调糊。
 */
internal data class FilterParams(
    var brightness: Float = 0f,
    var contrast: Float = 1f,
    var saturation: Float = 1f,
    var temperature: Float = 0f,
    var smooth: Float = 0f,
    var vignette: Float = 0f,
    // ---- 风格组 ----
    var tint: Float = 0f,
    var shadowTintR: Float = 0f,
    var shadowTintG: Float = 0f,
    var shadowTintB: Float = 0f,
    var highlightTintR: Float = 0f,
    var highlightTintG: Float = 0f,
    var highlightTintB: Float = 0f,
    var gamma: Float = 1f,
    var fade: Float = 0f,
    var mono: Float = 0f,
    // ---- 美颜 ----
    /** 美白强度 0..1：在磨皮后做一层柔和的中间调提亮（不碰纯黑/纯白） */
    var whiten: Float = 0f,
    // ---- LUT ----
    /** assets/luts/ 下的 LUT 名（不含扩展名）；null = 不采样 LUT，走原来的参数链路 */
    var lutName: String? = null,
) {
    /**
     * 是否等于"原图"。
     *
     * 这是**渲染路径的开关**：中性参数时播放器仍走原来的 TextureView 路径，
     * 一帧 GL 都不跑 —— 实验室开关打开但选了"原图"的用户不该为此付任何代价。
     */
    fun isNeutral(): Boolean = this == FilterParams()

    /**
     * 存进 DataStore 的紧凑写法。
     *
     * v2 = 17 个 float + 末尾 LUT 名（18 段）。前缀不是洁癖：v1 的 17 段正好是
     * "16 float + LUT 名"，再往后追加 whiten 会与旧格式撞车，加版本号才能无歧义地升级。
     */
    fun toPrefString(): String = buildString {
        append("v2,")
        append(
            listOf(
                brightness, contrast, saturation, temperature, smooth, vignette,
                tint, shadowTintR, shadowTintG, shadowTintB,
                highlightTintR, highlightTintG, highlightTintB,
                gamma, fade, mono, whiten,
            ).joinToString(",")
        )
        append(',')
        append(lutName.orEmpty())
    }

    companion object {
        /** v1 的 16 个基础 float（没有 whiten / LUT） */
        private const val V1_FIELD_COUNT = 16
        private const val V1_WITH_LUT_COUNT = 17
        private const val V2_FLOAT_COUNT = 17

        /**
         * LUT 名的合法性：`assets/luts/` 下的名字都是字母（`cinema`/`fuji`…），**不会是纯数字**。
         *
         * 纯数字出现在这一格，只可能是旧格式把某个数字当字段写多了、串整个错位一格
         * （实测 `0,1,1,…,9` 这种 17 段串就被解析成 lutName="9"）。这种值当"没有 LUT"，
         * 否则 [isNeutral] 判成非中性 → 播放器白跑一遍 GL，还采样一张不存在的 LUT。
         */
        private fun lutNameOrNull(raw: String?): String? =
            raw?.trim()?.takeIf { it.isNotEmpty() && it.any { c -> !c.isDigit() } }

        /**
         * 解析持久化串；空串、字段数不符、坏数字一律退回默认值（= 原图）。
         *
         * 宁可退回原图也不要抛：这是播放路径上的数据，参数串坏掉时用户看到的应该是
         * "滤镜没生效"，而不是播放器打不开。
         */
        fun fromPrefString(s: String?): FilterParams {
            val raw = s?.trim()?.takeIf { it.isNotEmpty() } ?: return FilterParams()
            if (raw.startsWith("v2,")) {
                val parts = raw.removePrefix("v2,").split(',')
                if (parts.size != V2_FLOAT_COUNT + 1) return FilterParams()
                val v = parts.take(V2_FLOAT_COUNT)
                    .map { it.trim().toFloatOrNull() ?: return FilterParams() }
                return FilterParams(
                    brightness = v[0], contrast = v[1], saturation = v[2], temperature = v[3],
                    smooth = v[4], vignette = v[5],
                    tint = v[6],
                    shadowTintR = v[7], shadowTintG = v[8], shadowTintB = v[9],
                    highlightTintR = v[10], highlightTintG = v[11], highlightTintB = v[12],
                    gamma = v[13], fade = v[14], mono = v[15], whiten = v[16],
                    lutName = lutNameOrNull(parts[V2_FLOAT_COUNT]),
                )
            }
            // v1：16 个 float，或 16 float + LUT 名（LUT 功能刚加时的格式）
            val parts = raw.split(',')
            if (parts.size != V1_FIELD_COUNT && parts.size != V1_WITH_LUT_COUNT) return FilterParams()
            val v = parts.take(V1_FIELD_COUNT)
                .map { it.trim().toFloatOrNull() ?: return FilterParams() }
            return FilterParams(
                brightness = v[0], contrast = v[1], saturation = v[2], temperature = v[3],
                smooth = v[4], vignette = v[5],
                tint = v[6],
                shadowTintR = v[7], shadowTintG = v[8], shadowTintB = v[9],
                highlightTintR = v[10], highlightTintG = v[11], highlightTintB = v[12],
                gamma = v[13], fade = v[14], mono = v[15],
                whiten = 0f,
                lutName = lutNameOrNull(parts.getOrNull(V1_FIELD_COUNT)),
            )
        }
    }
}

/** 预设风格：一个名字 + 一组参数 */
internal data class FilterPreset(val name: String, val params: FilterParams)

/**
 * 内置风格预设：原图 + 4 种参数风格 + 1 种自然美颜 + 3 种 CC0 LUT 风格。
 *
 * 精简原则：一个风格只留一个代表，参数预设与 LUT 预设不重复。
 * 例如「清新」与「清透 LUT」只留后者；「复古胶片」与「胶片 LUT」只留后者；
 * 「黑白」保留参数版，删掉重复的黑白 LUT；美颜只留一个综合的「自然美颜」。
 *
 * 第 0 个必须是原图（中性参数），播放器面板默认选它 —— 与 [FilterParams.isNeutral]
 * 一起保证"没选风格 = 不走 GL"。
 */
internal object FilterPresets {

    val all: List<FilterPreset> = listOf(
        FilterPreset("原图", FilterParams()),
        FilterPreset(
            "鲜艳",
            FilterParams(brightness = 0.02f, contrast = 1.12f, saturation = 1.38f, gamma = 0.98f),
        ),
        FilterPreset(
            "暖阳",
            FilterParams(
                brightness = 0.03f, contrast = 1.08f, saturation = 1.14f,
                temperature = 0.08f, tint = 0.01f,
                highlightTintR = 0.03f,
                gamma = 1.02f,
            ),
        ),
        FilterPreset(
            "电影感",
            FilterParams(
                contrast = 1.2f, saturation = 0.9f,
                shadowTintG = 0.02f, shadowTintB = 0.08f,
                highlightTintR = 0.07f, highlightTintB = -0.04f,
                gamma = 1.01f, vignette = 0.34f,
            ),
        ),
        FilterPreset(
            "黑白",
            FilterParams(
                contrast = 1.18f, saturation = 0f, mono = 1f,
                gamma = 0.97f, vignette = 0.2f,
            ),
        ),
        // 保边磨皮 + 高频回加 + 美白后的自然系人像预设（不是瘦脸大眼）
        FilterPreset(
            "自然美颜",
            FilterParams(
                brightness = 0.02f, contrast = 1.02f, saturation = 1.03f,
                smooth = 0.55f, whiten = 0.18f,
            ),
        ),
        // ---- LUT 预设（原创生成，CC0）：每个色调只保留一个代表 ----
        FilterPreset("胶片 LUT", FilterParams(lutName = "lut_film", vignette = 0.08f)),
        FilterPreset("清透 LUT", FilterParams(lutName = "lut_cool")),
        FilterPreset("粉嫩 LUT", FilterParams(lutName = "lut_rose", smooth = 0.25f)),
    )

    /**
     * 参数命中的预设下标；一个都不等（用户拖过滑块）返回 -1。
     *
     * 用整组参数比而不是记"上次点了哪个预设"：拖过滑块之后就该显示成"自定义"，
     * 否则滑块值已经和预设不符、胶囊却还高亮着，用户会以为没生效。
     */
    fun indexOf(params: FilterParams): Int = all.indexOfFirst { it.params == params }
}

/**
 * 面板滑块定义：参数取值与显示格式都由这里给，免得面板里散落一堆魔数。
 *
 * @param get 读当前值
 * @param set 写入新值（原地改）
 * @param format 显示文本（各参数的量纲不同：倍数、偏移、强度）
 */
internal class FilterSlider(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val get: (FilterParams) -> Float,
    val set: (FilterParams, Float) -> Unit,
    val format: (Float) -> String,
)

/** 面板暴露的 7 个滑块（顺序即显示顺序，两列一行两个） */
internal val FILTER_SLIDERS: List<FilterSlider> = listOf(
    FilterSlider(
        "亮度", -0.3f..0.3f, { it.brightness }, { p, v -> p.brightness = v },
        { String.format(Locale.US, "%+.2f", it) },
    ),
    FilterSlider(
        "对比度", 0.6f..1.6f, { it.contrast }, { p, v -> p.contrast = v },
        { String.format(Locale.US, "%.2f", it) },
    ),
    FilterSlider(
        "饱和度", 0f..2f, { it.saturation }, { p, v -> p.saturation = v },
        { String.format(Locale.US, "%.2f", it) },
    ),
    FilterSlider(
        "色温", -0.3f..0.3f, { it.temperature }, { p, v -> p.temperature = v },
        { String.format(Locale.US, "%+.2f", it) },
    ),
    FilterSlider(
        "磨皮", 0f..1f, { it.smooth }, { p, v -> p.smooth = v },
        { String.format(Locale.US, "%.2f", it) },
    ),
    FilterSlider(
        "美白", 0f..1f, { it.whiten }, { p, v -> p.whiten = v },
        { String.format(Locale.US, "%.2f", it) },
    ),
    FilterSlider(
        "暗角", 0f..0.6f, { it.vignette }, { p, v -> p.vignette = v },
        { String.format(Locale.US, "%.2f", it) },
    ),
)

// ---- 自定义模板 ----

/**
 * 用户自定义滤镜模板：名字 + 整组参数（v2 参数串，见 [FilterParams.toPrefString]）。
 *
 * 保存的是面板**当前的全部参数**（含不开放滑块的风格组）——回放走 [FilterParams.fromPrefString]，
 * 与内置预设完全同一条路。PlayerPrefs 只存 [CustomFilterPresetsCodec.encode] 出来的不透明串，
 * 跟当前参数（`lab_filter_params`）同一套"存储层不认识滤镜"的分工。
 */
@kotlinx.serialization.Serializable
internal data class CustomFilterPreset(val name: String, val params: String)

internal object CustomFilterPresetsCodec {
    private val json = Json { ignoreUnknownKeys = true }

    /** 模板数量上限：多了预设行也滚不到头；满了提示先删再存 */
    const val MAX = 20

    fun encode(list: List<CustomFilterPreset>): String = json.encodeToString(list)

    /** 坏数据（空串 / 脏 JSON）一律退回空表：模板解析失败不该影响播放 */
    fun decode(raw: String?): List<CustomFilterPreset> =
        runCatching { json.decodeFromString<List<CustomFilterPreset>>(raw ?: "") }
            .getOrDefault(emptyList())
}
