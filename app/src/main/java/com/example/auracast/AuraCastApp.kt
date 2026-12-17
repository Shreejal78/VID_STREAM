package com.example.auracast

import android.app.Application
import android.content.Context
import com.example.auracast.data.AuraCastDatabase
import com.example.auracast.data.DeviceRepository
import com.example.auracast.data.PreferencesRepository
import com.example.auracast.data.SystemCapabilitiesMonitor
import com.example.auracast.diagnostics.DiagnosticLogStore
import com.example.auracast.security.AndroidKeystoreSecretCipher
import com.example.auracast.service.MirrorSessionController
import com.example.auracast.transport.NsdDiscoveryManager

class AuraCastApp : Application() {

    lateinit var database: AuraCastDatabase
        private set
    lateinit var deviceRepository: DeviceRepository
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var capabilitiesMonitor: SystemCapabilitiesMonitor
        private set
    lateinit var diagnosticLogs: DiagnosticLogStore
        private set
    lateinit var nsdDiscovery: NsdDiscoveryManager
        private set
    lateinit var sessionController: MirrorSessionController
        private set

    override fun onCreate() {
        super.onCreate()
        database = AuraCastDatabase.getInstance(this)
        deviceRepository = DeviceRepository(
            pairedDeviceDao = database.pairedDeviceDao(),
            historyDao = database.connectionHistoryDao(),
            cipher = AndroidKeystoreSecretCipher()
        )
        preferencesRepository = PreferencesRepository(this)
        capabilitiesMonitor = SystemCapabilitiesMonitor(this)
        diagnosticLogs = DiagnosticLogStore()
        nsdDiscovery = NsdDiscoveryManager(this, diagnosticLogs)
        sessionController = MirrorSessionController(
            context = this,
            deviceRepository = deviceRepository,
            preferencesRepository = preferencesRepository,
            capabilitiesMonitor = capabilitiesMonitor,
            nsdDiscovery = nsdDiscovery,
            logs = diagnosticLogs
        )
    }

    companion object {
        fun from(context: Context): AuraCastApp =
            context.applicationContext as AuraCastApp
    }
}
