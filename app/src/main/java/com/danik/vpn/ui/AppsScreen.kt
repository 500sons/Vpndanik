package com.danik.vpn.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.danik.vpn.R
import com.danik.vpn.core.AppsMode
import com.danik.vpn.core.TunnelOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class InstalledApp(val id: String, val label: String)

@Composable
fun AppsScreen(options: TunnelOptions, onChange: ((TunnelOptions) -> TunnelOptions) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    // Отмеченные при входе показываем первыми, но не двигаем список под пальцем
    val initially = remember { options.apps }
    val apps by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.IO) { installedApps(context) }
            .sortedWith(compareBy({ it.id !in initially }, { it.label.lowercase() }))
    }
    val found = remember(apps, query) { apps?.filter { it.label.contains(query.trim(), ignoreCase = true) } }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenHeader(stringResource(R.string.apps), onBack)
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
            Segments(
                options = listOf(
                    AppsMode.All to stringResource(R.string.mode_all),
                    AppsMode.Except to stringResource(R.string.mode_except),
                    AppsMode.Only to stringResource(R.string.mode_only),
                ),
                selected = options.appsMode,
                onSelect = { mode -> onChange { it.copy(appsMode = mode) } },
            )
            Text(
                stringResource(
                    when {
                        options.appsMode == AppsMode.All -> R.string.mode_all_hint
                        options.appsMode == AppsMode.Except -> R.string.mode_except_hint
                        options.apps.isEmpty() -> R.string.mode_only_empty
                        else -> R.string.mode_only_hint
                    },
                ),
                color = Danik.colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        if (options.appsMode == AppsMode.All) return@Column

        SearchField(query, { query = it }, Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp))
        when {
            found == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Danik.colors.accent)
            }
            found.isEmpty() -> Text(
                stringResource(R.string.search_empty),
                color = Danik.colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp),
            )
            else -> LazyColumn(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f).padding(top = 8.dp)) {
                items(found, key = { it.id }) { app ->
                    AppRow(app, app.id in options.apps) { on ->
                        onChange { it.copy(apps = if (on) it.apps + app.id else it.apps - app.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = Danik.title.copy(color = Danik.colors.text),
        cursorBrush = SolidColor(if (Danik.colors.dark) Danik.colors.accent else Danik.colors.text),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Danik.colors.surface)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(R.drawable.ic_search)
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (query.isEmpty()) Text(stringResource(R.string.search_apps), style = Danik.title, color = Danik.colors.muted)
                    field()
                }
            }
        },
    )
}

@Composable
private fun AppRow(app: InstalledApp, checked: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, app.id) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(app.id).toBitmap(120, 120).asImageBitmap() }.getOrNull()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 60.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp)) {
            icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
        }
        Text(
            app.label,
            style = Danik.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = Danik.colors.accent,
                checkmarkColor = Danik.colors.onAccent,
                uncheckedColor = Danik.colors.muted,
            ),
        )
    }
}

private fun installedApps(context: Context): List<InstalledApp> {
    val packages = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return packages.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != context.packageName }
        .map { InstalledApp(it.packageName, it.loadLabel(packages).toString()) }
}
