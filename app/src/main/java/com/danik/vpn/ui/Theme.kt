package com.danik.vpn.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.danik.vpn.R
import com.danik.vpn.core.ThemeMode

@Immutable
data class Palette(
    val dark: Boolean,
    val window: Color,
    val surface: Color,
    val raised: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val warning: Color,
)

// Цвета сняты с иконки: тёмно-синий фон и банановый жёлтый
private val Night = Palette(
    dark = true,
    window = Color(0xFF0E162A),
    surface = Color(0xFF172441),
    raised = Color(0xFF22335A),
    line = Color(0xFF2A3D66),
    text = Color(0xFFF2F5FB),
    muted = Color(0xFFA3B4D1),
    accent = Color(0xFFFFD54A),
    onAccent = Color(0xFF14203B),
    warning = Color(0xFFFFA48F),
)

private val Day = Palette(
    dark = false,
    window = Color(0xFFE9EFF8),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFDCE5F3),
    line = Color(0xFFD3DDEC),
    text = Color(0xFF14203B),
    muted = Color(0xFF4F6080),
    accent = Color(0xFFFFD54A),
    onAccent = Color(0xFF14203B),
    warning = Color(0xFFB23A21),
)

private val LocalPalette = staticCompositionLocalOf { Night }

val Unbounded = FontFamily(Font(R.font.unbounded_semibold, FontWeight.SemiBold))
val Onest = FontFamily(
    Font(R.font.onest_regular, FontWeight.Normal),
    Font(R.font.onest_medium, FontWeight.Medium),
    Font(R.font.onest_bold, FontWeight.Bold),
)

object Danik {
    val colors: Palette @Composable get() = LocalPalette.current

    val wordmark = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
    val headline = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 32.sp)
    val title = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp)
    val body = TextStyle(fontFamily = Onest, fontSize = 14.sp, lineHeight = 19.sp)
    val button = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    val numbers = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Medium, fontSize = 20.sp, fontFeatureSettings = "tnum")
}

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.Dark -> true
    ThemeMode.Light -> false
    ThemeMode.System -> isSystemInDarkTheme()
}

@Composable
fun DanikTheme(dark: Boolean, content: @Composable () -> Unit) {
    val palette = if (dark) Night else Day
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.window,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            onSurfaceVariant = palette.muted,
            outline = palette.muted,
            surfaceContainerHigh = palette.surface,
        ),
    ) {
        CompositionLocalProvider(
            LocalPalette provides palette,
            LocalContentColor provides palette.text,
            LocalTextStyle provides Danik.body,
            content = content,
        )
    }
}
