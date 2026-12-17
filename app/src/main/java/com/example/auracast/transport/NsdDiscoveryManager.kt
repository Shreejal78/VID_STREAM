package com.example.auracast.transport

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.example.auracast.diagnostics.DiagnosticLogStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveredDesktop(
    val serviceName: String,
    val host: String,
    val port: Int,
    val deviceId: String? = null
)

class NsdDiscoveryManager(
    context: Context,
    private val logs: DiagnosticLogStore
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val serviceType = "_auracast._tcp."

    private val _discovered = MutableStateFlow<List<DiscoveredDesktop>>(emptyList())
    val discovered: StateFlow<List<DiscoveredDesktop>> = _discovered.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var activeListener: NsdManager.DiscoveryListener? = null

    fun startDiscovery() {
        val mgr = nsdManager ?: run {
            logs.warn("NsdDiscovery", "NsdManager unavailable on this device")
            return
        }
        stopDiscovery()
        _discovered.value = emptyList()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isScanning.value = true
                logs.info("NsdDiscovery", "mDNS discovery started for $regType")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("auracast", ignoreCase = true)) {
                    resolveService(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                _discovered.value = _discovered.value.filterNot { it.serviceName == service.serviceName }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isScanning.value = false
                logs.info("NsdDiscovery", "mDNS discovery stopped")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
                logs.warn("NsdDiscovery", "Start discovery failed (code=$errorCode); use QR or manual IP fallback.")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
            }
        }

        activeListener = listener
        runCatching {
            mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isScanning.value = false
            logs.warn("NsdDiscovery", "mDNS discovery could not start: ${it.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(serviceInfo: NsdServiceInfo) {
        nsdManager?.resolveService(serviceInfo, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                logs.warn("NsdDiscovery", "Resolve failed for ${serviceInfo.serviceName} (code=$errorCode)")
            }

            override fun onServiceResolved(resolved: NsdServiceInfo) {
                val host = resolved.host?.hostAddress ?: return
                val port = resolved.port.takeIf { it > 0 } ?: 48290
                val deviceId = resolved.attributes["id"]?.let { String(it) }
                val item = DiscoveredDesktop(
                    serviceName = resolved.serviceName,
                    host = host,
                    port = port,
                    deviceId = deviceId
                )
                val updated = _discovered.value.filterNot {
                    it.host == item.host && it.port == item.port
                } + item
                _discovered.value = updated
                logs.info("NsdDiscovery", "Discovered AuraCast desktop '${item.serviceName}' at ${item.host}:${item.port}")
            }
        })
    }

    fun stopDiscovery() {
        val listener = activeListener ?: return
        activeListener = null
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
        _isScanning.value = false
    }
}
