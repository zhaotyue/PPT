package com.example.slimapp

import android.content.Context
import android.os.Build

data class PeerDevice(
    val deviceId: String,
    val label: String,
    val hostAddress: String,
    val lastSeenMs: Long
)

class WalkieTalkiePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("walkie_talkie_prefs", Context.MODE_PRIVATE)

    val selfDeviceId: String
        get() {
            val existing = prefs.getString("self_device_id", null)
            if (!existing.isNullOrBlank()) return existing
            val generated = "dev_${Build.MANUFACTURER}_${Build.MODEL}_${System.currentTimeMillis().toString(36)}"
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .take(48)
            prefs.edit().putString("self_device_id", generated).apply()
            return generated
        }

    var deviceLabel: String
        get() {
            val saved = prefs.getString("device_label", null)?.trim()
            if (!saved.isNullOrEmpty()) return saved
            return "${Build.MODEL}".trim().ifEmpty { "手机/平板" }
        }
        set(value) {
            val cleaned = value.trim().take(24).ifEmpty { Build.MODEL.ifEmpty { "手机/平板" } }
            prefs.edit().putString("device_label", cleaned).apply()
        }

    /** 兜底媒体音量百分比（10..100） */
    var minVolumePercent: Int
        get() = prefs.getInt("min_volume_percent", 65).coerceIn(10, 100)
        set(value) {
            prefs.edit().putInt("min_volume_percent", value.coerceIn(10, 100)).apply()
        }

    var quietEnabled: Boolean
        get() = prefs.getBoolean("quiet_enabled", false)
        set(value) {
            prefs.edit().putBoolean("quiet_enabled", value).apply()
        }

    /** 安静时段开始分钟数（0..1439，默认 22:30 = 1350） */
    var quietStartMinutes: Int
        get() = prefs.getInt("quiet_start_min", 22 * 60 + 30).coerceIn(0, 1439)
        set(value) {
            prefs.edit().putInt("quiet_start_min", value.coerceIn(0, 1439)).apply()
        }

    /** 安静时段结束分钟数（0..1439，默认 07:00 = 420） */
    var quietEndMinutes: Int
        get() = prefs.getInt("quiet_end_min", 7 * 60).coerceIn(0, 1439)
        set(value) {
            prefs.edit().putInt("quiet_end_min", value.coerceIn(0, 1439)).apply()
        }

    /** 选中的目标 deviceId；空字符串表示“全部设备” */
    var selectedTargetId: String
        get() = prefs.getString("selected_target_id", "") ?: ""
        set(value) {
            prefs.edit().putString("selected_target_id", value).apply()
        }

    fun isInQuietHours(nowMinutes: Int): Boolean {
        if (!quietEnabled) return false
        val start = quietStartMinutes
        val end = quietEndMinutes
        if (start == end) return false
        return if (start < end) {
            nowMinutes in start until end
        } else {
            // 跨午夜时段，例如 22:30 -> 07:00
            nowMinutes >= start || nowMinutes < end
        }
    }
}
