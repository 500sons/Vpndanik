package com.danik.vpn.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import android.util.Log
import com.danik.vpn.core.Vpn

/**
 * Возвращает VPN, если телефон убил процесс. Android должен поднять сервис сам, но делает это не всегда:
 * на Android 7 вместе с процессом пропадает и запись о сервисе.
 *
 * Пока сервис жив, он всё время отодвигает будильник. Сработать тот может, только когда отодвигать уже некому.
 */
class Watchdog : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (DanikVpnService.running != null || VpnService.prepare(context) != null) return
        try {
            Vpn.connect(context)
        } catch (e: IllegalStateException) {
            Log.e("DanikVPN", "Система не дала вернуть VPN", e)
        }
    }

    companion object {
        const val PERIOD = 60_000L

        fun postpone(context: Context) = alarms(context)
            .set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + PERIOD, alarm(context))

        fun cancel(context: Context) = alarms(context).cancel(alarm(context))

        private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

        private fun alarm(context: Context) = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, Watchdog::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
