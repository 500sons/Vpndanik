package com.danik.vpn.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.danik.vpn.R

@Composable
fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = Danik.colors.muted) =
    Icon(painterResource(icon), contentDescription = null, modifier = modifier.size(22.dp), tint = tint)

@Composable
fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = Danik.colors.text)
        }
        Spacer(Modifier.width(4.dp))
        Text(title, style = Danik.wordmark, modifier = Modifier.semantics { heading() })
    }
}

@Composable
fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text(
            title,
            style = Danik.body,
            color = Danik.colors.muted,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() },
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Danik.colors.surface),
            content = content,
        )
    }
}

@Composable
fun SwitchRow(@DrawableRes icon: Int, title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    RowFrame(
        icon = icon,
        title = title,
        hint = hint,
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
    ) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Danik.colors.onAccent,
                checkedTrackColor = Danik.colors.accent,
                checkedBorderColor = Danik.colors.accent,
                uncheckedThumbColor = Danik.colors.muted,
                uncheckedTrackColor = Danik.colors.surface,
                uncheckedBorderColor = Danik.colors.muted,
            ),
        )
    }
}

@Composable
fun LinkRow(@DrawableRes icon: Int, title: String, hint: String, onClick: () -> Unit) {
    RowFrame(icon, title, hint, Modifier.clickable(onClick = onClick)) { Glyph(R.drawable.ic_chevron) }
}

@Composable
private fun RowFrame(
    @DrawableRes icon: Int,
    title: String,
    hint: String,
    modifier: Modifier,
    end: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = Danik.title)
            Text(hint, style = Danik.body, color = Danik.colors.muted)
        }
        end()
    }
}

@Composable
fun <T> Segments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Danik.colors.surface)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) Danik.colors.accent else Color.Transparent)
                    .selectable(active, role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = Danik.title,
                    textAlign = TextAlign.Center,
                    color = if (active) Danik.colors.onAccent else Danik.colors.text,
                )
            }
        }
    }
}
