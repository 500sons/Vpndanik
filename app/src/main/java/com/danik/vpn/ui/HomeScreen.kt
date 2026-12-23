package com.danik.vpn.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.danik.vpn.R
import com.danik.vpn.core.ExitPoint
import com.danik.vpn.core.Phase
import com.danik.vpn.core.Server
import com.danik.vpn.core.Status
import com.danik.vpn.core.countryName
import com.danik.vpn.core.findExitPoint
import com.danik.vpn.service.message
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    status: Status,
    servers: List<Server>,
    selected: Server?,
    denied: Boolean,
    onToggle: () -> Unit,
    onServer: (Server) -> Unit,
    onSettings: () -> Unit,
) {
    val exit by produceState<Exit>(Exit.Checking, status.phase == Phase.On, status.server, status.since) {
        value = Exit.Checking
        if (status.phase == Phase.On) value = findExitPoint()?.let { Exit.Found(it) } ?: Exit.None
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight && maxHeight < 560.dp
        val screenHeight = maxHeight
        if (wide) {
            val hero = (screenHeight * 0.68f).coerceIn(150.dp, 320.dp)
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                TopBar(onSettings)
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Hero(status.phase, hero, onToggle) }
                    Column(
                        Modifier.weight(1.2f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        StatusBlock(status, servers, exit, denied, Modifier)
                        Spacer(Modifier.height(12.dp))
                        Controls(status, servers, selected, onToggle, onServer, compact = true)
                    }
                }
            }
        } else {
            val hero = minOf(maxWidth * 0.74f, screenHeight * 0.38f).coerceIn(170.dp, 380.dp)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = screenHeight).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                TopBar(onSettings)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Hero(status.phase, hero, onToggle)
                    Spacer(Modifier.height(24.dp))
                    // Высота с запасом, чтобы кнопка не прыгала, когда текст меняется
                    StatusBlock(status, servers, exit, denied, Modifier.heightIn(min = 128.dp))
                }
                Column(
                    Modifier.widthIn(max = 520.dp).padding(top = 16.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Controls(status, servers, selected, onToggle, onServer, compact = false)
                }
            }
        }
    }
}

private sealed interface Exit {
    data object Checking : Exit
    data object None : Exit
    class Found(val point: ExitPoint) : Exit
}

@Composable
private fun TopBar(onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("danik vpn", style = Danik.wordmark, modifier = Modifier.weight(1f))
        IconButton(onClick = onSettings) {
            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings), tint = Danik.colors.text)
        }
    }
}

/** Талисман с кольцом. Без VPN он серый, при подключении кольцо бежит, после подключения всё загорается. */
@Composable
private fun Hero(phase: Phase, size: Dp, onClick: () -> Unit) {
    val searching = phase == Phase.Connecting || phase == Phase.Lost || phase == Phase.NoNetwork
    val lit by animateFloatAsState(
        targetValue = when {
            phase == Phase.On -> 1f
            searching -> 0.45f
            else -> 0f
        },
        animationSpec = tween(700),
        label = "lit",
    )
    val sweep by animateFloatAsState(
        targetValue = when {
            phase == Phase.On -> 360f
            searching -> 80f
            else -> 0f
        },
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "sweep",
    )
    val angle = if (searching) {
        rememberInfiniteTransition(label = "ring").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing)),
            label = "angle",
        )
    } else {
        null
    }
    val action = stringResource(if (phase == Phase.Off) R.string.connect else R.string.disconnect)
    val track = Danik.colors.raised
    val accent = Danik.colors.accent
    val colors = ColorMatrix().apply { setToSaturation(0.12f + 0.88f * lit) }
    val light = 0.82f + 0.18f * lit
    for (row in 0..2) for (column in 0..2) colors[row, column] = colors[row, column] * light

    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
            .clearAndSetSemantics { contentDescription = action }
            .drawBehind {
                val width = 7.dp.toPx()
                val topLeft = Offset(width / 2, width / 2)
                val arc = Size(this.size.width - width, this.size.height - width)
                drawArc(track, 0f, 360f, false, topLeft, arc, style = Stroke(width))
                if (sweep > 0f) {
                    drawArc(
                        accent, -90f + (angle?.value ?: 0f), sweep, false, topLeft, arc,
                        style = Stroke(width, cap = StrokeCap.Round),
                    )
                }
            }
            .padding(17.dp),
    ) {
        Image(
            painterResource(R.drawable.mascot),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().clip(CircleShape),
            colorFilter = ColorFilter.colorMatrix(colors),
        )
    }
}

@Composable
private fun StatusBlock(status: Status, servers: List<Server>, exit: Exit, denied: Boolean, modifier: Modifier) {
    val language = stringResource(R.string.lang)
    val server = servers.find { it.id == status.server }?.name(language).orEmpty()
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = status.phase,
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "phase",
        ) { phase ->
            Text(
                stringResource(
                    when (phase) {
                        Phase.Off -> R.string.phase_off
                        Phase.Connecting -> R.string.phase_connecting
                        Phase.On -> R.string.phase_on
                        Phase.Lost -> R.string.phase_lost
                        Phase.NoNetwork -> R.string.phase_no_network
                    },
                ),
                style = Danik.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Spacer(Modifier.height(6.dp))
        when (status.phase) {
            Phase.Off -> {
                val problem = if (denied) R.string.failure_denied else status.failure?.message
                Hint(stringResource(problem ?: R.string.phase_off_hint), warning = problem != null)
            }
            Phase.Connecting -> Hint(stringResource(R.string.server_line, server))
            Phase.Lost -> Hint(stringResource(R.string.phase_lost_hint))
            Phase.NoNetwork -> Hint(stringResource(R.string.phase_no_network_hint))
            Phase.On -> Connected(status, servers, server, exit, language)
        }
    }
}

@Composable
private fun Hint(text: String, warning: Boolean = false) = Text(
    text,
    color = if (warning) Danik.colors.warning else Danik.colors.muted,
    textAlign = TextAlign.Center,
    modifier = Modifier.widthIn(max = 340.dp),
)

@Composable
private fun Connected(status: Status, servers: List<Server>, server: String, exit: Exit, language: String) {
    val switchedFrom = servers.find { it.id == status.switchedFrom }?.name(language)
    when {
        exit == Exit.None -> Hint(stringResource(R.string.no_traffic), warning = true)
        switchedFrom != null -> Hint(stringResource(R.string.switched, switchedFrom, server), warning = true)
        exit is Exit.Found -> {
            val country = countryName(exit.point.country, language)
            val ip = exit.point.ip
            Hint(
                stringResource(
                    R.string.exit_line,
                    if (country.isEmpty()) ip else stringResource(R.string.exit_line_country, ip, country),
                ),
            )
        }
        else -> Hint(stringResource(R.string.server_line, server))
    }
    Spacer(Modifier.height(14.dp))
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Rate(R.drawable.ic_down, R.string.download, status.downloadRate, Modifier.weight(1f))
        Clock(status.since, Modifier.weight(1f))
        Rate(R.drawable.ic_up, R.string.upload, status.uploadRate, Modifier.weight(1f))
    }
}

@Composable
private fun Clock(since: Long, modifier: Modifier) {
    val seconds by produceState((System.currentTimeMillis() - since) / 1000, since) {
        while (true) {
            value = ((System.currentTimeMillis() - since) / 1000).coerceAtLeast(0)
            delay(1_000)
        }
    }
    val text = "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    Text(text, style = Danik.numbers, textAlign = TextAlign.Center, maxLines = 1, modifier = modifier)
}

@Composable
private fun Rate(icon: Int, label: Int, bytes: Long, modifier: Modifier) {
    val name = stringResource(label)
    val kilobytes = bytes / 1024.0
    val text = if (kilobytes < 1000) {
        "%.0f %s".format(kilobytes, stringResource(R.string.rate_kb))
    } else {
        "%.1f %s".format(kilobytes / 1024, stringResource(R.string.rate_mb))
    }
    Row(
        modifier.clearAndSetSemantics { contentDescription = "$name $text" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            style = Danik.body.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Controls(
    status: Status,
    servers: List<Server>,
    selected: Server?,
    onToggle: () -> Unit,
    onServer: (Server) -> Unit,
    compact: Boolean,
) {
    val language = stringResource(R.string.lang)
    val title = stringResource(R.string.servers)
    Column(
        Modifier.selectableGroup().semantics { contentDescription = title },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        servers.chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { server ->
                    ServerCard(
                        server = server,
                        language = language,
                        selected = server.id == selected?.id,
                        silent = server.id in status.silent,
                        compact = compact,
                        onClick = { onServer(server) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
    val off = status.phase == Phase.Off
    Button(
        onClick = onToggle,
        enabled = servers.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 52.dp else 60.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (off) Danik.colors.accent else Danik.colors.raised,
            contentColor = if (off) Danik.colors.onAccent else Danik.colors.text,
        ),
    ) {
        Text(
            stringResource(
                when (status.phase) {
                    Phase.Off -> R.string.connect
                    Phase.Connecting, Phase.NoNetwork -> R.string.cancel
                    else -> R.string.disconnect
                },
            ),
            style = Danik.button,
        )
    }
}

@Composable
private fun ServerCard(
    server: Server,
    language: String,
    selected: Boolean,
    silent: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    val card = modifier
        .clip(shape)
        .background(Danik.colors.surface)
        .border(BorderStroke(2.dp, if (selected) Danik.colors.accent else Color.Transparent), shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
    if (compact) {
        Row(card.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ServerIcon(server)
            Spacer(Modifier.width(12.dp))
            Column { ServerText(server, language, silent) }
        }
    } else {
        Column(card.padding(16.dp)) {
            ServerIcon(server)
            Spacer(Modifier.height(12.dp))
            ServerText(server, language, silent)
        }
    }
}

@Composable
private fun ServerIcon(server: Server) {
    Box(Modifier.height(26.dp), contentAlignment = Alignment.CenterStart) {
        when (server.icon) {
            "us" -> Image(
                painterResource(R.drawable.flag_us),
                contentDescription = null,
                modifier = Modifier.size(34.dp, 25.dp).clip(RoundedCornerShape(6.dp)),
            )
            else -> Glyph(R.drawable.ic_globe, Modifier.size(26.dp), tint = Danik.colors.text)
        }
    }
}

@Composable
private fun ServerText(server: Server, language: String, silent: Boolean) {
    Text(server.name(language), style = Danik.title)
    Text(
        if (silent) stringResource(R.string.server_silent) else server.place(language),
        style = Danik.body,
        color = if (silent) Danik.colors.warning else Danik.colors.muted,
    )
}
