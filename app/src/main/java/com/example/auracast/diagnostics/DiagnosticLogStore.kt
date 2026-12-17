package com.example.auracast.diagnostics

import android.os.Build
import com.example.auracast.data.SystemCapabilities
import com.example.auracast.protocol.StreamConfig
import com.example.auracast.protocol.TelemetryStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel {
    INFO, WARN, ERROR
}

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
)

class DiagnosticLogStore(private val maxEntries: Int = 250) {
    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    private val lock = Any()

    fun info(tag: String, message: String) = append(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = append(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = append(LogLevel.ERROR, tag, message)

    private fun append(level: LogLevel, tag: String, message: String) {
        synchronized(lock) {
            val entry = DiagnosticLogEntry(
                timestampMs = System.currentTimeMillis(),
                level = level,
                tag = tag,
                message = message
            )
            _logs.value = (_logs.value + entry).takeLast(maxEntries)
        }
    }

    fun clear() {
        synchronized(lock) {
            _logs.value = emptyList()
        }
    }

    fun buildExportReport(
        capabilities: SystemCapabilities,
        activeConfig: StreamConfig,
        telemetry: TelemetryStats
    ): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return buildString {
            appendLine("=== AURACAST DIAGNOSTIC REPORT ===")
            appendLine("Generated: ${formatter.format(Date())}")
            appendLine("Device: ${capabilities.deviceModel} (Android ${capabilities.androidVersion}, API ${capabilities.apiLevel})")
            appendLine("Display: ${capabilities.displayWidth}x${capabilities.displayHeight}")
            appendLine("Hardware Codecs: ${capabilities.supportedHardwareCodecs.joinToString { it.sdpName }}")
            appendLine("AudioPlaybackCapture Supported: ${capabilities.supportsAudioPlaybackCapture}")
            appendLine("Local IPv4: ${capabilities.localIpv4Address ?: "Unavailable"}")
            appendLine("Wi-Fi Active: ${capabilities.isWifiConnected}, USB Plugged: ${capabilities.isUsbConnected}")
            appendLine("Battery: ${capabilities.batteryPercent}% (Charging=${capabilities.isCharging})")
            appendLine()
            appendLine("--- Stream Configuration ---")
            appendLine("Preset: ${activeConfig.preset.displayName} (${activeConfig.maxWidth}x${activeConfig.maxHeight} @ ${activeConfig.fps}fps, ${activeConfig.maxBitrateKbps} kbps)")
            appendLine("Codec: ${activeConfig.preferredCodec.sdpName}, AdaptiveBitrate=${activeConfig.adaptiveBitrate}")
            appendLine("Audio: Enabled=${activeConfig.audioEnabled}, Bitrate=${activeConfig.audioBitrateKbps} kbps, Stereo=${activeConfig.audioStereo}")
            appendLine("Local-Only ICE: ${activeConfig.localNetworkOnly}")
            appendLine()
            appendLine("--- Last Telemetry ---")
            appendLine("Measured: ${telemetry.width}x${telemetry.height} @ ${telemetry.measuredFps}fps, ${telemetry.bitrateKbps} kbps")
            appendLine("RTT: ${telemetry.rttMs} ms, Loss: ${telemetry.packetLossPercent}%, A/V Offset: ${telemetry.avSyncOffsetMs} ms")
            appendLine()
            appendLine("--- Event Log (${_logs.value.size} entries) ---")
            _logs.value.forEach { entry ->
                appendLine("[${formatter.format(Date(entry.timestampMs))}] [${entry.level}] [${entry.tag}] ${entry.message}")
            }
        }
    }
}
