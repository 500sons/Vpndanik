package com.danik.vpn.core

import android.content.Context
import android.content.Intent
import android.net.Network
import androidx.core.content.ContextCompat
import com.danik.vpn.service.DanikVpnService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Phase { Off, NoNetwork, Connecting, On, Lost }

enum class Failure { NoAnswer, Revoked, System }

data class Status(
    val phase: Phase = Phase.Off,
    val server: String? = null,
    /** Время первого рукопожатия, System.currentTimeMillis(). */
    val since: Long = 0,
    val failure: Failure? = null,
    /** Сервер, который выбрал человек, если пришлось перейти на другой. */
    val switchedFrom: String? = null,
    /** Адрес, который видят сайты. Null, если через сервер ничего не открывается. */
    val exit: ExitPoint? = null,
    /** Серверы, которые не ответили или не пропустили интернет при последней попытке. */
    val silent: Set<String> = emptySet(),
    val downloaded: Long = 0,
    val uploaded: Long = 0,
    val downloadRate: Long = 0,
    val uploadRate: Long = 0,
) {
    val active get() = phase != Phase.Off
}

/** Единственная точка управления VPN для экрана, плитки, уведомления и автозапуска. */
object Vpn {
    internal val state = MutableStateFlow(Status())
    val status = state.asStateFlow()

    /** Сеть нашего VPN. Появляется, когда Android уже направил в туннель приложения, а не раньше. */
    internal val network = MutableStateFlow<Network?>(null)

    /** Пока экран открыт, счётчики обновляются раз в секунду, иначе реже, чтобы не тратить батарею. */
    val screenVisible = MutableStateFlow(false)

    /** Перед вызовом нужно получить согласие через VpnService.prepare(). */
    fun connect(context: Context, server: String? = null) {
        val intent = Intent(context, DanikVpnService::class.java)
            .setAction(DanikVpnService.CONNECT)
            .putExtra(DanikVpnService.SERVER, server)
        ContextCompat.startForegroundService(context, intent)
    }

    fun disconnect() {
        DanikVpnService.running?.disconnect()
    }
}
