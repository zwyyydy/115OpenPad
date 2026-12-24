package com.open115.pad.cast

import android.content.Context
import com.open115.pad.util.AppLog as Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI

private const val TAG = "CastHistory"

/**
 * 最近一次成功投过的设备（落盘）。
 *
 * 两个用途：
 * 1. **加速下一次扫描**：把它的 IP 直接单播探一下，几十毫秒就能确认"还在不在"，
 *    不用干等广播那一两秒（详见 [discoverPadTvHosts] / [discoverCastDevices] 的 preferred 参数）；
 * 2. 已经在投屏时再点投屏，直接投给当前会话的电视、不再走设备选择（见 CastPickerOverlay）。
 *
 * 只记住**成功投过**的设备（[CastSession.start] 成功时写），搜索失败/手动填错的地址不进历史。
 */
internal object CastHistory {
    private const val PREFS = "cast_history"
    private const val KEY_LAST = "last_target"

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Saved(
        val name: String,
        val model: String? = null,
        val location: String,
        val udn: String,
        val avTransportUrl: String,
        val avTransportType: String,
        val renderingControlUrl: String? = null,
        val renderingControlType: String? = null,
        /** true = 115 openpad 电视端（免中转），false = DLNA */
        val padTv: Boolean = false,
    )

    fun remember(context: Context, device: CastDevice) {
        runCatching {
            val saved = Saved(
                name = device.name,
                model = device.model,
                location = device.location,
                udn = device.udn,
                avTransportUrl = device.avTransportUrl,
                avTransportType = device.avTransportType,
                renderingControlUrl = device.renderingControlUrl,
                renderingControlType = device.renderingControlType,
                padTv = device.target == CastTarget.PadTv,
            )
            prefs(context).edit()
                .putString(KEY_LAST, json.encodeToString(Saved.serializer(), saved))
                .apply()
        }.onFailure { Log.w(TAG, "记住投屏设备失败: ${it.message}") }
    }

    fun last(context: Context): CastDevice? = runCatching {
        val raw = prefs(context).getString(KEY_LAST, null) ?: return@runCatching null
        val s = json.decodeFromString(Saved.serializer(), raw)
        CastDevice(
            name = s.name,
            model = s.model,
            location = s.location,
            udn = s.udn,
            avTransportUrl = s.avTransportUrl,
            avTransportType = s.avTransportType,
            renderingControlUrl = s.renderingControlUrl,
            renderingControlType = s.renderingControlType,
            target = if (s.padTv) CastTarget.PadTv else CastTarget.Dlna,
        )
    }.getOrNull()

    /** 设备 IP（从它的 HTTP 地址里取）：UDP 单播探测用 */
    fun hostOf(device: CastDevice?): String? = device?.let {
        runCatching { URI(it.avTransportUrl).host }.getOrNull()?.takeIf(String::isNotBlank)
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
