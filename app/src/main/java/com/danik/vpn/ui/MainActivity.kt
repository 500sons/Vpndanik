package com.danik.vpn.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.danik.vpn.app
import com.danik.vpn.core.Vpn

private enum class Screen { Home, Settings, Apps }

class MainActivity : ComponentActivity() {
    private var denied by mutableStateOf(false)

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Код ответа на разных прошивках врёт, поэтому спрашиваем систему ещё раз
        if (VpnService.prepare(this) == null) start() else denied = true
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askConsent() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by app.prefs.state.collectAsStateWithLifecycle()
            val status by Vpn.status.collectAsStateWithLifecycle()
            val dark = isDark(prefs.theme)
            var screen by rememberSaveable { mutableStateOf(Screen.Home) }

            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(bars, bars)
            }

            DanikTheme(dark) {
                BackHandler(screen != Screen.Home) {
                    screen = if (screen == Screen.Apps) Screen.Settings else Screen.Home
                }
                Box(Modifier.fillMaxSize().background(Danik.colors.window).safeDrawingPadding()) {
                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = {
                            val direction = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(tween(260)) { it / 6 * direction } + fadeIn(tween(260))) togetherWith
                                (slideOutHorizontally(tween(200)) { -it / 6 * direction } + fadeOut(tween(160)))
                        },
                        label = "screen",
                    ) { shown ->
                        when (shown) {
                            Screen.Home -> HomeScreen(
                                status = status,
                                servers = app.servers,
                                selected = app.servers.find { it.id == prefs.server } ?: app.servers.firstOrNull(),
                                denied = denied,
                                onToggle = { if (status.active) Vpn.disconnect() else connect() },
                                onServer = { server ->
                                    val changed = server.id != app.selectedServer?.id || server.id != status.server
                                    app.prefs.update { it.copy(server = server.id) }
                                    if (status.active && changed) Vpn.connect(this@MainActivity, server.id)
                                },
                                onSettings = { screen = Screen.Settings },
                            )
                            Screen.Settings -> SettingsScreen(
                                prefs = prefs,
                                onChange = app.prefs::update,
                                onApps = { screen = Screen.Apps },
                                onBack = { screen = Screen.Home },
                            )
                            Screen.Apps -> AppsScreen(
                                options = prefs.tunnel,
                                onChange = { change -> app.prefs.update { it.copy(tunnel = change(it.tunnel)) } },
                                onBack = { screen = Screen.Settings },
                            )
                        }
                    }
                }
            }
        }
        if (savedInstanceState == null && app.prefs.state.value.connectOnLaunch && !Vpn.status.value.active) connect()
    }

    override fun onStart() {
        super.onStart()
        Vpn.screenVisible.value = true
    }

    override fun onStop() {
        Vpn.screenVisible.value = false
        super.onStop()
    }

    /** Один раз спрашивает про уведомления, потом согласие на VPN, потом подключает. */
    private fun connect() {
        denied = false
        val granted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted && !app.prefs.state.value.askedNotifications) {
            app.prefs.update { it.copy(askedNotifications = true) }
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            askConsent()
        }
    }

    private fun askConsent() {
        val intent = VpnService.prepare(this)
        if (intent == null) start() else consent.launch(intent)
    }

    private fun start() = Vpn.connect(this)
}
