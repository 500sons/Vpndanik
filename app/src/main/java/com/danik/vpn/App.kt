package com.danik.vpn

import android.app.Application
import android.content.Context
import android.util.Log
import com.danik.vpn.core.PrefsStore
import com.danik.vpn.core.Server
import com.danik.vpn.core.Vault
import com.danik.vpn.core.Vpn
import com.danik.vpn.service.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class App : Application() {
    val prefs by lazy { PrefsStore(this) }

    val servers: List<Server> by lazy {
        try {
            Vault.open(
                assets.open("servers.bin").use { it.readBytes() },
                Vault.key(BuildConfig.VAULT_A, BuildConfig.VAULT_B),
            )
        } catch (e: Exception) {
            Log.e("DanikVPN", "Не удалось открыть список серверов", e)
            emptyList()
        }
    }

    val selectedServer: Server?
        get() = servers.find { it.id == prefs.state.value.server } ?: servers.firstOrNull()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        applyTunnelChanges()
    }

    /** Настройки трафика поменяли на ходу: переподключаемся сами, без кнопки «Применить». */
    @OptIn(FlowPreview::class)
    private fun applyTunnelChanges() {
        scope.launch {
            prefs.state.map { it.tunnel }.distinctUntilChanged().drop(1).debounce(1_200).collect {
                if (Vpn.status.value.active) Vpn.connect(this@App)
            }
        }
    }
}

val Context.app: App get() = applicationContext as App
