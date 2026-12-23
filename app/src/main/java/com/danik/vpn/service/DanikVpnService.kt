package com.danik.vpn.service

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import com.danik.vpn.app
import com.danik.vpn.core.AppsMode
import com.danik.vpn.core.ExitPoint
import com.danik.vpn.core.Failure
import com.danik.vpn.core.Phase
import com.danik.vpn.core.Server
import com.danik.vpn.core.Status
import com.danik.vpn.core.TunnelOptions
import com.danik.vpn.core.Vpn
import com.danik.vpn.core.checkInternet
import com.danik.vpn.core.planTunnel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.amnezia.awg.GoBackend

/** Держит туннель AmneziaWG: подключает, следит за связью и при необходимости меняет сервер. */
class DanikVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Все обращения к движку идут по очереди в одном потоке, поэтому handle не нуждается в блокировках. */
    private val engine = Dispatchers.IO.limitedParallelism(1)
    private var handle = -1

    /** Сервер, на который поднят туннель в этом сеансе. */
    private var raised: String? = null

    private var session: Job? = null
    private var guard: Job? = null
    private var exitCheck: Job? = null
    private var lastStart = 0

    private val online = MutableStateFlow(true)

    /** Все сети телефона с интернетом, кроме VPN. Последняя появившаяся в конце. */
    private val networks = linkedMapOf<Network, NetworkCapabilities?>()

    /** Сеть, через которую сейчас идёт туннель. */
    private val carrier = MutableStateFlow<Network?>(null)

    /** Не даёт уснуть посреди переподключения. Всегда с пределом по времени, чтобы беречь батарею. */
    private val awake by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DanikVPN:reconnect")
            .apply { setReferenceCounted(false) }
    }

    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = track { this[network] = connectivity.getNetworkCapabilities(network) }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            track { if (network in this) this[network] = capabilities }
        override fun onLost(network: Network) = track { remove(network) }

        private fun track(change: MutableMap<Network, NetworkCapabilities?>.() -> Unit) = synchronized(networks) {
            networks.change()
            val best = bestNetwork()
            if (carrier.value != best) awake.acquire(AWAKE_LIMIT)
            carrier.value = best
            online.value = best != null
        }
    }

    /** Android сам выбирает основную сеть так же: сначала проверенную, потом Wi-Fi, и новую вместо старой. */
    private fun bestNetwork(): Network? = networks.entries.toList().asReversed().maxWithOrNull(
        compareBy(
            { it.value?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true },
            { it.value?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == false },
        ),
    )?.key

    private val vpnCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            Vpn.network.value = network
        }

        override fun onLost(network: Network) {
            Vpn.network.compareAndSet(network, null)
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = this
        GoBackend.awgSetProtector { socket -> protect(socket) }
        @Suppress("DEPRECATION")
        online.value = connectivity.allNetworks.any { network ->
            val capabilities = connectivity.getNetworkCapabilities(network)
            capabilities != null &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity.registerNetworkCallback(request, networkCallback)
        val vpn = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity.registerNetworkCallback(vpn, vpnCallback)
    }

    /**
     * Сюда приходят кнопка, плитка и автозапуск. Без действия нас поднимает сама система:
     * в режиме «Постоянная VPN» или после того, как ей пришлось закрыть процесс.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == DISCONNECT) {
            disconnect()
            return START_NOT_STICKY
        }
        val asked = intent?.getStringExtra(SERVER)
        val server = app.servers.find { it.id == asked } ?: app.selectedServer
        try {
            ServiceCompat.startForeground(
                this,
                Notifications.STATUS_ID,
                Notifications.status(this, Status(Phase.Connecting, server?.id)),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0,
            )
        } catch (e: RuntimeException) {
            // Система подняла нас сама, а согласие на VPN уже отдано другому приложению
            Log.e(TAG, "Нельзя работать в фоне", e)
            restart { finish(Failure.System) }
            return START_NOT_STICKY
        }
        guard?.cancel()
        guard = scope.launch {
            while (true) {
                Watchdog.postpone(this@DanikVpnService)
                delay(Watchdog.PERIOD / 2)
            }
        }
        restart {
            if (server == null) finish(Failure.System) else keepConnected(server)
        }
        return START_STICKY
    }

    fun disconnect() = restart { finish(null) }

    override fun onRevoke() = restart { finish(Failure.Revoked) }

    override fun onDestroy() {
        if (running === this) running = null
        scope.cancel()
        connectivity.unregisterNetworkCallback(networkCallback)
        connectivity.unregisterNetworkCallback(vpnCallback)
        Vpn.network.value = null
        awake.release()
        // Обычно туннель к этому моменту уже закрыт. Это страховка на случай, если нас убирает система
        CoroutineScope(engine).launch { lower() }
        Vpn.state.update { if (it.active) Status(failure = Failure.System) else it }
        super.onDestroy()
    }

    /** Новая задача начинается только после полной остановки предыдущей. */
    private fun restart(block: suspend () -> Unit) {
        val previous = session
        session = scope.launch {
            previous?.cancelAndJoin()
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Подключение прервано", e)
                finish(Failure.System)
            }
        }
    }

    private suspend fun keepConnected(wanted: Server) {
        raised = null
        var current = dial(wanted, wanted, Phase.Connecting) ?: return finish(Failure.NoAnswer)
        while (true) {
            awake.release()
            watch(current)
            awake.acquire(AWAKE_LIMIT)
            // VPN уже работал, поэтому сам он больше не выключается: туннель остаётся на месте и держит
            // трафик внутри, пока связь не вернётся или человек не нажмёт «Отключить»
            var next = dial(wanted, current, Phase.Lost)
            while (next == null) {
                delay(REDIAL_PAUSE)
                next = dial(wanted, current, Phase.Lost)
            }
            current = next
        }
    }

    /** Пробует сервер [first], затем остальные, если это разрешено в настройках. */
    private suspend fun dial(wanted: Server, first: Server, phase: Phase): Server? {
        val queue = if (app.prefs.state.value.failover) {
            listOf(first) + app.servers.filter { it.id != first.id }
        } else {
            listOf(first)
        }
        val silent = mutableSetOf<String>()
        val before = Vpn.state.value.takeIf { phase == Phase.Lost && it.server == first.id }
        for (server in queue) {
            show(Status(phase, server.id, silent = silent.toSet()))
            val answered = raiseUntilAnswered(server)
            val exit = if (answered) passTraffic() else null
            // Если перейти некуда, остаёмся на выбранном сервере: связь с ним есть, а о проблеме скажет экран
            if (exit != null || answered && queue.size == 1) {
                show(
                    Status(
                        phase = Phase.On,
                        server = server.id,
                        // После короткого обрыва на том же сервере это всё ещё тот же сеанс
                        since = before?.since?.takeIf { it > 0 && server == first } ?: System.currentTimeMillis(),
                        exit = exit,
                        switchedFrom = wanted.id.takeIf { it != server.id },
                        silent = silent.toSet(),
                    ),
                )
                return server
            }
            silent += server.id
            Vpn.state.update { it.copy(silent = silent.toSet()) }
        }
        return null
    }

    /**
     * У WARP примерно каждое пятое соединение не попадает на живой узел, и сколько ни повторяй
     * рукопожатие, с того же порта ответа не будет. Поэтому не ждём долго, а меняем порт:
     * следующая попытка обычно проходит за доли секунды.
     */
    private suspend fun raiseUntilAnswered(server: Server): Boolean = HANDSHAKE_TIMEOUTS.any { timeout ->
        waitForNetwork()
        greet(server, timeout)
    }

    /** Начинает новое рукопожатие и ждёт ответа. Уже поднятый туннель остаётся на месте и меняет только порт. */
    private suspend fun greet(server: Server, timeout: Long): Boolean {
        val before = if (raised == server.id) counters().handshake else 0
        val reused = raised == server.id && withContext(engine) { GoBackend.awgReconnect(handle) } == 0
        if (!reused) {
            raise(server)
            raised = server.id
        }
        return waitForHandshake(if (reused) before else 0, timeout)
    }

    private suspend fun waitForNetwork() {
        if (online.value) return
        val before = Vpn.state.value
        show(before.copy(phase = Phase.NoNetwork))
        online.first { it }
        show(before)
    }

    private suspend fun waitForHandshake(before: Long, timeout: Long): Boolean {
        while (true) {
            val answered = withTimeoutOrNull(timeout) {
                while (counters().handshake == before) delay(150)
                true
            }
            if (answered == true) return true
            // Если за это время пропал интернет, сервер не виноват: ждём сеть и пробуем ещё раз
            if (online.value) return false
            waitForNetwork()
        }
    }

    /**
     * Android переводит приложения в туннель не сразу: рукопожатие уже прошло, а трафик ещё секунду
     * идёт напрямую. Пока это не закончилось, говорить «защищено» нельзя.
     */
    private suspend fun waitForRoute(): Network? = withTimeoutOrNull(ROUTE_TIMEOUT) { Vpn.network.first { it != null } }

    /** Проверяет, что через сервер открываются сайты. Пропавший интернет телефона серверу не засчитывается. */
    private suspend fun passTraffic(): ExitPoint? {
        while (true) {
            val exit = waitForRoute()?.let { checkInternet(it) }
            if (exit != null || online.value) return exit
            waitForNetwork()
        }
    }

    /** Следит за живым туннелем. Возвращается, когда связь потеряна и сама не восстанавливается. */
    private suspend fun watch(server: Server) {
        var last = counters()
        var lastAt = SystemClock.elapsedRealtime()
        var lostSince = 0L
        var heard = last
        var unansweredSince = 0L
        var network = carrier.value
        while (true) {
            val visible = Vpn.screenVisible.value
            withTimeoutOrNull(if (visible) 1_000 else 20_000) {
                combine(Vpn.screenVisible, carrier) { screen, now -> screen != visible || now != network }.first { it }
            }
            if (carrier.value != network) {
                delay(NETWORK_SETTLES)
                network = carrier.value
                // Из новой сети дорога до сервера другая. Здороваемся сразу, а не ждём, пока связь пропадёт
                if (online.value) {
                    if (!greet(server, HANDSHAKE_TIMEOUTS.first())) return
                    awake.release()
                    if (Vpn.state.value.phase == Phase.On) refreshExit()
                }
            }
            val now = counters()
            val at = SystemClock.elapsedRealtime()
            val seconds = (at - lastAt).coerceAtLeast(250) / 1000.0

            // Рабочий туннель обновляет ключи каждые 2 минуты, с keepalive не позже 145 секунд.
            // uptimeMillis не считает сон телефона, поэтому после пробуждения у движка есть время
            // восстановиться самому, не обрывая соединения
            val age = System.currentTimeMillis() - now.handshake
            if (age < 165_000) lostSince = 0L else if (lostSince == 0L) lostSince = SystemClock.uptimeMillis()
            val lostFor = if (lostSince == 0L) 0 else SystemClock.uptimeMillis() - lostSince

            // Соединение может попасть на мёртвый узел: мы шлём, а в ответ тишина.
            // Keepalive не в счёт, на него сервер не отвечает, и за две минуты набегает меньше 200 байт
            if (now.received != heard.received || !online.value) {
                heard = now
                unansweredSince = 0L
            } else if (unansweredSince == 0L && now.tried - heard.tried > 300) {
                unansweredSince = SystemClock.uptimeMillis()
            }
            if (unansweredSince != 0L && SystemClock.uptimeMillis() - unansweredSince > SILENCE_LIMIT) return

            val before = Vpn.state.value
            val after = before.copy(
                phase = when {
                    !online.value -> Phase.NoNetwork
                    lostFor > 5_000 -> Phase.Lost
                    else -> Phase.On
                },
                downloaded = now.received,
                uploaded = now.sent,
                downloadRate = ((now.received - last.received) / seconds).toLong().coerceAtLeast(0),
                uploadRate = ((now.sent - last.sent) / seconds).toLong().coerceAtLeast(0),
            )
            if (after.phase != before.phase) {
                show(after)
                if (after.phase == Phase.On) refreshExit()
            } else {
                Vpn.state.value = after
            }
            last = now
            lastAt = at
            if (lostFor > 45_000 && online.value) return
        }
    }

    /** После смены сети сервер может выпускать нас в интернет с другого адреса. */
    private fun refreshExit() {
        val session = Vpn.state.value.since
        exitCheck?.cancel()
        exitCheck = scope.launch {
            val exit = waitForRoute()?.let { checkInternet(it) } ?: return@launch
            Vpn.state.update { if (it.since == session) it.copy(exit = exit) else it }
        }
    }

    private fun show(status: Status) {
        Vpn.state.value = status
        Notifications.update(this, status)
    }

    private suspend fun finish(failure: Failure?) {
        guard?.cancel()
        Watchdog.cancel(this)
        awake.release()
        raised = null
        withContext(engine) { lower() }
        val before = Vpn.state.value
        Vpn.state.value = Status(server = before.server, failure = failure, silent = before.silent)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (failure != null && !Vpn.screenVisible.value) Notifications.showFailure(this, failure)
        // Если за это время пришёл новый запрос на подключение, номер уже другой и сервис останется
        stopSelf(lastStart)
    }

    /**
     * Поднимает туннель. Новый интерфейс создаётся до закрытия старого, но Android 7 всё равно остаётся без VPN
     * на несколько десятков миллисекунд. Поэтому после обрыва связи интерфейс не пересоздаётся, см. [greet].
     */
    private suspend fun raise(server: Server) = withContext(engine) {
        val options = app.prefs.state.value.tunnel
        val plan = planTunnel(server.config(), options)
        val builder = Builder()
            .setSession("Danik VPN")
            .setMtu(plan.mtu)
            .setBlocking(true)
            .setConfigureIntent(Notifications.openApp(this@DanikVpnService))
        plan.addresses.forEach { builder.addAddress(it.address, it.mask) }
        plan.dns.forEach { builder.addDnsServer(it) }
        plan.routes.forEach { builder.addRoute(it.address, it.mask) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        chooseApps(builder, options)

        val tun = builder.establish() ?: error("Нет разрешения на VPN")
        lower()
        handle = GoBackend.awgTurnOn("danik", tun.detachFd(), plan.engine)
        check(handle >= 0) { "Движок не запустился: $handle" }
    }

    private fun lower() {
        if (handle >= 0) GoBackend.awgTurnOff(handle)
        handle = -1
    }

    private fun chooseApps(builder: Builder, options: TunnelOptions) {
        val installed = options.apps.filter { name ->
            try {
                packageManager.getPackageInfo(name, 0)
                name != packageName
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
        if (installed.isEmpty()) return
        when (options.appsMode) {
            AppsMode.All -> Unit
            AppsMode.Except -> installed.forEach { builder.addDisallowedApplication(it) }
            AppsMode.Only -> (installed + packageName).forEach { builder.addAllowedApplication(it) }
        }
    }

    /** [handshake] в миллисекундах, как System.currentTimeMillis(). Ноль, если рукопожатия ещё не было. */
    private class Counters(val handshake: Long, val received: Long, val sent: Long, val tried: Long)

    private suspend fun counters() = withContext(engine) {
        var handshake = 0L
        var received = 0L
        var sent = 0L
        var tried = 0L
        GoBackend.awgGetConfig(handle)?.lineSequence()?.forEach { line ->
            val value = line.substringAfter('=', "")
            when (line.substringBefore('=')) {
                "last_handshake_time_sec" -> handshake += (value.toLongOrNull() ?: 0) * 1000
                "last_handshake_time_nsec" -> handshake += (value.toLongOrNull() ?: 0) / 1_000_000
                "rx_bytes" -> received += value.toLongOrNull() ?: 0
                "tx_bytes" -> sent += value.toLongOrNull() ?: 0
                "tried_bytes" -> tried = value.toLongOrNull() ?: 0
            }
        }
        Counters(handshake, received, sent, tried)
    }

    companion object {
        const val CONNECT = "com.danik.vpn.CONNECT"
        const val DISCONNECT = "com.danik.vpn.DISCONNECT"
        const val SERVER = "server"

        private const val TAG = "DanikVPN"
        private val HANDSHAKE_TIMEOUTS = listOf(4_000L, 5_000L, 8_000L)
        private const val SILENCE_LIMIT = 12_000L
        private const val REDIAL_PAUSE = 10_000L
        private const val NETWORK_SETTLES = 800L
        private const val AWAKE_LIMIT = 40_000L
        private const val ROUTE_TIMEOUT = 10_000L

        var running: DanikVpnService? = null
            private set
    }
}
