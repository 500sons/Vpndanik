package com.danik.vpn.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { Dark, Light, System }

enum class AppsMode { All, Except, Only }

enum class Dns(val v4: List<String>, val v6: List<String>) {
    Server(emptyList(), emptyList()),
    Cloudflare(listOf("1.1.1.1", "1.0.0.1"), listOf("2606:4700:4700::1111", "2606:4700:4700::1001")),
    Google(listOf("8.8.8.8", "8.8.4.4"), listOf("2001:4860:4860::8888", "2001:4860:4860::8844")),
    Quad9(listOf("9.9.9.9", "149.112.112.112"), listOf("2620:fe::fe", "2620:fe::9")),
    AdGuard(listOf("94.140.14.14", "94.140.15.15"), listOf("2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff")),
}

/** Всё, что меняет сам туннель. При изменении приложение переподключается. */
data class TunnelOptions(
    val dns: Dns = Dns.Server,
    val localNetwork: Boolean = false,
    val appsMode: AppsMode = AppsMode.All,
    val apps: Set<String> = emptySet(),
)

data class Prefs(
    val server: String? = null,
    val connectOnLaunch: Boolean = false,
    val connectOnBoot: Boolean = false,
    val failover: Boolean = true,
    val theme: ThemeMode = ThemeMode.Dark,
    val askedNotifications: Boolean = false,
    val tunnel: TunnelOptions = TunnelOptions(),
)

class PrefsStore(context: Context) {
    private val storage = context.getSharedPreferences("danik", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(read())
    val state = current.asStateFlow()

    fun update(change: (Prefs) -> Prefs) {
        val next = change(current.value)
        current.value = next
        storage.edit {
            putString("server", next.server)
            putBoolean("connectOnLaunch", next.connectOnLaunch)
            putBoolean("connectOnBoot", next.connectOnBoot)
            putBoolean("failover", next.failover)
            putString("theme", next.theme.name)
            putBoolean("askedNotifications", next.askedNotifications)
            putString("dns", next.tunnel.dns.name)
            putBoolean("localNetwork", next.tunnel.localNetwork)
            putString("appsMode", next.tunnel.appsMode.name)
            putStringSet("apps", next.tunnel.apps)
        }
    }

    private fun read(): Prefs {
        val default = Prefs()
        return Prefs(
            server = storage.getString("server", null),
            connectOnLaunch = storage.getBoolean("connectOnLaunch", default.connectOnLaunch),
            connectOnBoot = storage.getBoolean("connectOnBoot", default.connectOnBoot),
            failover = storage.getBoolean("failover", default.failover),
            theme = enum("theme", default.theme),
            askedNotifications = storage.getBoolean("askedNotifications", false),
            tunnel = TunnelOptions(
                dns = enum("dns", default.tunnel.dns),
                localNetwork = storage.getBoolean("localNetwork", default.tunnel.localNetwork),
                appsMode = enum("appsMode", default.tunnel.appsMode),
                apps = storage.getStringSet("apps", null)?.toSet().orEmpty(),
            ),
        )
    }

    private inline fun <reified T : Enum<T>> enum(name: String, default: T): T =
        enumValues<T>().find { it.name == storage.getString(name, null) } ?: default
}
