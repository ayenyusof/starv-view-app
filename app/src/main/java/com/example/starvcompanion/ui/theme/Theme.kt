package com.example.starvcompanion.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.starvcompanion.settings.ThemeMode

// ── Фолбэк-палитра (Android < 12, где нет Monet): мята + лаванда
// в духе MYVU AR на глубоком тёмном фоне
private val Mint = Color(0xFF7EF0D4)
private val MintDim = Color(0xFF1E5B4E)
private val Lavender = Color(0xFFC5B8FF)
private val LavenderDim = Color(0xFF453D6B)
private val Amber = Color(0xFFFFB86F)
private val Ink = Color(0xFF0E1116)
private val Surface = Color(0xFF151A21)
private val SurfaceContainer = Color(0xFF1D242E)
private val SurfaceHigh = Color(0xFF27303C)
private val Outline = Color(0xFF3A4450)

private val FallbackDark = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF00382C),
    primaryContainer = MintDim,
    onPrimaryContainer = Color(0xFFB8F5E3),
    secondary = Lavender,
    onSecondary = Color(0xFF2A2050),
    secondaryContainer = LavenderDim,
    onSecondaryContainer = Color(0xFFE6DFFF),
    tertiary = Amber,
    onTertiary = Color(0xFF4A2800),
    background = Ink,
    onBackground = Color(0xFFE2E6EC),
    surface = Surface,
    onSurface = Color(0xFFE2E6EC),
    surfaceVariant = SurfaceContainer,
    onSurfaceVariant = Color(0xFFB4BDC9),
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceHigh,
    surfaceContainerHighest = SurfaceHigh,
    outline = Outline,
    outlineVariant = Color(0xFF2A323C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

/** AMOLED: все поверхности — чистый чёрный, экономит матрицу. */
private val FallbackAmoled = FallbackDark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainer = Color(0xFF0A0D11),
    surfaceContainerHigh = Color(0xFF12161B),
    surfaceContainerHighest = Color(0xFF12161B),
    surfaceVariant = Color(0xFF0A0D11),
    outlineVariant = Color(0xFF1A2027),
)

private val FallbackLight = lightColorScheme(
    primary = Color(0xFF006B57),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF9CF2DA),
    onPrimaryContainer = Color(0xFF002018),
    secondary = Color(0xFF5A4E8F),
    secondaryContainer = Color(0xFFE5DEFF),
    tertiary = Color(0xFF8A5000),
    background = Color(0xFFF7FAF8),
    surface = Color.White,
)

/** Expressive-формы: крупный радиус, «пилюли» у кнопок задаются на месте. */
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/**
 * Monet-схема от системы (Android 12+): приложение подхватывает акцент
 * обоев/системы. На Android < 12 — фирменная мятно-лавандовая палитра.
 */
@Composable
private fun monetScheme(dark: Boolean): ColorScheme {
    val context = LocalContext.current
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) FallbackDark else FallbackLight
    }
}

/** AMOLED-схема: Monet-акцент, но поверхности — чистый чёрный. */
@Composable
private fun amoledScheme(): ColorScheme {
    val monet = monetScheme(dark = true)
    return monet.copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainer = Color(0xFF0A0D11),
        surfaceContainerHigh = Color(0xFF12161B),
        surfaceContainerHighest = Color(0xFF12161B),
        surfaceVariant = Color(0xFF0A0D11),
        outlineVariant = Color(0xFF1A2027),
    )
}

/**
 * Expressive-тема: крупный радиус форм + акцентные цвета + spring-анимации
 * в компонентах (см. ui/components). Тема выбирается в настройках:
 * системная / светлая / тёмная / AMOLED — все в стиле Monet (под акцент
 * системы), на Android < 12 фолбэк на палитру MYVU AR.
 */
@Composable
fun StarVPilotTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val scheme = when (themeMode) {
        ThemeMode.SYSTEM -> monetScheme(systemDark)
        ThemeMode.LIGHT -> monetScheme(dark = false)
        ThemeMode.DARK -> monetScheme(dark = true)
        ThemeMode.AMOLED -> amoledScheme()
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = ExpressiveShapes,
        content = content,
    )
}
