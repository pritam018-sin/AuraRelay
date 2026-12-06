package com.aura.relay

import android.app.Application
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.DeviceRole
import com.aura.relay.fcm.AuraRelayNotificationHelper
import com.aura.relay.service.RelayForegroundService

class AuraRelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AuraRelayNotificationHelper.ensureChannels(this)
        val vault = KeystoreVault(this)
        vault.deviceRole = if (BuildConfig.IS_SPARE_VARIANT) {
            DeviceRole.SPARE_TRANSMITTER
        } else {
            DeviceRole.MAIN_RECEIVER
        }
        RelayForegroundService.syncServiceState(this)
    }
}
