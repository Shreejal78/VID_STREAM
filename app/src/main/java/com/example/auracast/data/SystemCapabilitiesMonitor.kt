package com.example.auracast.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.view.WindowManager
import com.example.auracast.protocol.VideoCodec
import java.net.Inet4Address
import java.net.NetworkInterface

data class SystemCapabilities(
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val supportsAudioPlaybackCapture: Boolean,
    val supportedHardwareCodecs: List<VideoCodec>,
    val localIpv4Address: String?,
    val isWifiConnected: Boolean,
    val isUsbConnected: Boolean,
    val batteryPercent: Int,
    val isCharging: Boolean
)

class SystemCapabilitiesMonitor(private val context: Context) {

    fun inspect(): SystemCapabilities {
        val (w, h) = queryDisplaySize()
        val (batteryPct, charging) = queryBattery()
        val isWifi = isWifiActive()
        val isUsb = isUsbPlugged()
        return SystemCapabilities(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            displayWidth = w,
            displayHeight = h,
            supportsAudioPlaybackCapture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
            supportedHardwareCodecs = queryHardwareVideoEncoders(),
            localIpv4Address = findLocalIpv4(),
            isWifiConnected = isWifi,
            isUsbConnected = isUsb,
            batteryPercent = batteryPct,
            isCharging = charging
        )
    }

    fun queryDisplaySize(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    fun queryBattery(): Pair<Int, Boolean> {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    fun isWifiActive(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun isUsbPlugged(): Boolean {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0
    }

    fun queryHardwareVideoEncoders(): List<VideoCodec> {
        val codecs = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        }.getOrDefault(emptyArray())

        return VideoCodec.entries.filter { target ->
            codecs.any { info ->
                info.isEncoder &&
                    info.supportedTypes.any { it.equals(target.mimeType, ignoreCase = true) } &&
                    isLikelyHardware(info)
            }
        }.ifEmpty { listOf(VideoCodec.VP8) }
    }

    private fun isLikelyHardware(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated
        }
        val name = info.name.lowercase()
        return !name.startsWith("omx.google.") && !name.startsWith("c2.android.")
    }

    fun findLocalIpv4(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { addr ->
                    addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress
                }
                ?.hostAddress
        }.getOrNull()
    }
}
