package com.escalaia.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.escalaia.core.ThemeMode

/** Tokens de espaçamento e forma. */
object Dimens {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val touch = 48.dp
}

private val Dark = darkColorScheme(
    primary = Color(0xFF3DDCFF), onPrimary = Color(0xFF00252D),
    primaryContainer = Color(0xFF004D5C), onPrimaryContainer = Color(0xFFB5EEFF),
    secondary = Color(0xFFB8F24A), onSecondary = Color(0xFF1C2E00),
    secondaryContainer = Color(0xFF2E4200), onSecondaryContainer = Color(0xFFD6FF8A),
    tertiary = Color(0xFFFFB454), onTertiary = Color(0xFF3F2300),
    error = Color(0xFFFF5C6C),
    background = Color(0xFF0B0E13), onBackground = Color(0xFFEEF2F7),
    surface = Color(0xFF0B0E13), onSurface = Color(0xFFEEF2F7),
    surfaceVariant = Color(0xFF1C2330), onSurfaceVariant = Color(0xFFB4BFCE),
    surfaceContainer = Color(0xFF131821), surfaceContainerHighest = Color(0xFF1C2330),
    outline = Color(0xFF5A6678),
)

private val Light = lightColorScheme(
    primary = Color(0xFF00687D), onPrimary = Color.White,
    secondary = Color(0xFF476500), onSecondary = Color.White,
    tertiary = Color(0xFF8A5100), error = Color(0xFFBA1A2E),
    background = Color(0xFFF5F7FA), onBackground = Color(0xFF10141A),
    surface = Color(0xFFF5F7FA), onSurface = Color(0xFF10141A),
    surfaceContainer = Color.White, outline = Color(0xFF6E7888),
)

/** Algarismos tabulares: o número muda sem "tremer" o layout. */
val MetricStyle = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

private val AppTypography = Typography().let {
    it.copy(
        bodyMedium = it.bodyMedium.copy(fontFeatureSettings = "tnum"),
        labelLarge = it.labelLarge.copy(fontFeatureSettings = "tnum"),
    )
}

@Composable
fun EscalaTheme(mode: ThemeMode, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
}
