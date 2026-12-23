package com.danik.vpn.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.danik.vpn.R
import com.danik.vpn.app
import com.danik.vpn.core.Failure
import com.danik.vpn.core.Phase
import com.danik.vpn.core.Status
import com.danik.vpn.ui.MainActivity

object Notifications {
    const val STATUS_ID = 1
    private const val FAILURE_ID = 2
    private const val STATUS = "status"
    private const val FAILURES = "failures"

    fun createChannels(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(STATUS, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(context.getString(R.string.channel_status))
                    .setShowBadge(false)
                    .build(),
                NotificationChannelCompat.Builder(FAILURES, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.channel_failures))
                    .build(),
            ),
        )
    }

    fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun status(context: Context, status: Status): Notification {
        val language = context.getString(R.string.lang)
        val server = context.app.servers.find { it.id == status.server }?.name(language).orEmpty()
        val title = when (status.phase) {
            Phase.On -> context.getString(R.string.phase_on)
            Phase.NoNetwork -> context.getString(R.string.phase_no_network)
            Phase.Lost -> context.getString(R.string.phase_lost)
            else -> context.getString(R.string.phase_connecting)
        }
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, DanikVpnService::class.java).setAction(DanikVpnService.DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, STATUS)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.server_line, server))
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(status.phase == Phase.On)
            .setWhen(status.since)
            .setUsesChronometer(status.phase == Phase.On)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(R.string.disconnect), stop)
            .build()
    }

    // Без разрешения система просто не покажет уведомление, VPN от этого не зависит
    @SuppressLint("MissingPermission")
    fun update(context: Context, status: Status) =
        NotificationManagerCompat.from(context).notify(STATUS_ID, status(context, status))

    @SuppressLint("MissingPermission")
    fun showFailure(context: Context, failure: Failure) {
        val notification = NotificationCompat.Builder(context, FAILURES)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(context.getString(R.string.failure_title))
            .setContentText(context.getString(failure.message))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(FAILURE_ID, notification)
    }
}

val Failure.message
    get() = when (this) {
        Failure.NoAnswer -> R.string.failure_no_answer
        Failure.Revoked -> R.string.failure_revoked
        Failure.System -> R.string.failure_system
    }
