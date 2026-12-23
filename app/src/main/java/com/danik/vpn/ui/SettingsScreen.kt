package com.danik.vpn.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.danik.vpn.BuildConfig
import com.danik.vpn.R
import com.danik.vpn.core.AppsMode
import com.danik.vpn.core.Dns
import com.danik.vpn.core.Prefs
import com.danik.vpn.core.ThemeMode
import org.amnezia.awg.GoBackend

@Composable
fun SettingsScreen(prefs: Prefs, onChange: ((Prefs) -> Prefs) -> Unit, onApps: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var choosingDns by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenHeader(stringResource(R.string.settings), onBack)
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Group(stringResource(R.string.group_connection)) {
                SwitchRow(
                    R.drawable.ic_rocket, stringResource(R.string.on_launch), stringResource(R.string.on_launch_hint),
                    prefs.connectOnLaunch,
                ) { on -> onChange { it.copy(connectOnLaunch = on) } }
                SwitchRow(
                    R.drawable.ic_phone, stringResource(R.string.on_boot), stringResource(R.string.on_boot_hint),
                    prefs.connectOnBoot,
                ) { on -> onChange { it.copy(connectOnBoot = on) } }
                SwitchRow(
                    R.drawable.ic_shuffle, stringResource(R.string.failover), stringResource(R.string.failover_hint),
                    prefs.failover,
                ) { on -> onChange { it.copy(failover = on) } }
                LinkRow(R.drawable.ic_lock, stringResource(R.string.kill_switch), stringResource(R.string.kill_switch_hint)) {
                    try {
                        context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
            }
            Group(stringResource(R.string.group_traffic)) {
                val count = prefs.tunnel.apps.size
                LinkRow(
                    R.drawable.ic_apps,
                    stringResource(R.string.apps),
                    when {
                        count == 0 || prefs.tunnel.appsMode == AppsMode.All -> stringResource(R.string.apps_all)
                        prefs.tunnel.appsMode == AppsMode.Except -> stringResource(R.string.apps_except, count)
                        else -> stringResource(R.string.apps_only, count)
                    },
                    onApps,
                )
                LinkRow(R.drawable.ic_dns, stringResource(R.string.dns), dnsName(prefs.tunnel.dns)) { choosingDns = true }
                SwitchRow(
                    R.drawable.ic_wifi, stringResource(R.string.local_network), stringResource(R.string.local_network_hint),
                    prefs.tunnel.localNetwork,
                ) { on -> onChange { it.copy(tunnel = it.tunnel.copy(localNetwork = on)) } }
            }
            Column(Modifier.padding(top = 20.dp)) {
                Text(
                    stringResource(R.string.group_look),
                    color = Danik.colors.muted,
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                )
                Segments(
                    options = listOf(
                        ThemeMode.Dark to stringResource(R.string.theme_dark),
                        ThemeMode.Light to stringResource(R.string.theme_light),
                        ThemeMode.System to stringResource(R.string.theme_system),
                    ),
                    selected = prefs.theme,
                    onSelect = { mode -> onChange { it.copy(theme = mode) } },
                )
            }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 24.dp)) {
                val engine = remember { runCatching { GoBackend.awgVersion() }.getOrNull().orEmpty() }
                Text(stringResource(R.string.about, BuildConfig.VERSION_NAME), style = Danik.title)
                Text(stringResource(R.string.about_engine, engine), color = Danik.colors.muted)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.about_license), color = Danik.colors.muted)
            }
        }
    }

    if (choosingDns) {
        DnsDialog(
            selected = prefs.tunnel.dns,
            onSelect = { dns ->
                onChange { it.copy(tunnel = it.tunnel.copy(dns = dns)) }
                choosingDns = false
            },
            onClose = { choosingDns = false },
        )
    }
}

@Composable
private fun dnsName(dns: Dns) = when (dns) {
    Dns.Server -> stringResource(R.string.dns_server)
    Dns.AdGuard -> stringResource(R.string.dns_adguard)
    Dns.Cloudflare -> "Cloudflare, 1.1.1.1"
    Dns.Google -> "Google, 8.8.8.8"
    Dns.Quad9 -> "Quad9, 9.9.9.9"
}

@Composable
private fun DnsDialog(selected: Dns, onSelect: (Dns) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Danik.colors.surface,
        title = { Text(stringResource(R.string.dns), style = Danik.headline) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                Dns.entries.forEach { dns ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .selectable(dns == selected, role = Role.RadioButton) { onSelect(dns) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = dns == selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = if (Danik.colors.dark) Danik.colors.accent else Danik.colors.text,
                                unselectedColor = Danik.colors.muted,
                            ),
                        )
                        Text(dnsName(dns), style = Danik.title, color = Danik.colors.text, modifier = Modifier.padding(start = 14.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.cancel), style = Danik.title, color = Danik.colors.text)
            }
        },
    )
}
