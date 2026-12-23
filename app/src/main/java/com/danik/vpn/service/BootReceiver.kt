package com.danik.vpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.danik.vpn.app
import com.danik.vpn.core.Vpn

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (context.app.prefs.state.value.connectOnBoot && VpnService.prepare(context) == null) {
            Vpn.connect(context)
        }
    }
}
