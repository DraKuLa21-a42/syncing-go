package io.github.drakula21a42.syncthing.ui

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Settings
import io.github.drakula21a42.syncthing.ThemeMode
import io.github.drakula21a42.syncthing.Tone

private val Light = lightColorScheme(
    primary = Color(0xFF2446D8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF),
    onPrimaryContainer = Color(0xFF0B1B66),
    secondary = Color(0xFF4F5B85),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1E6F7),
    onSecondaryContainer = Color(0xFF26315A),
    tertiary = Color(0xFF8A5A00),
    background = Color(0xFFF1F3FA),
    onBackground = Color(0xFF161A26),
    surface = Color(0xFFF1F3FA),
    onSurface = Color(0xFF161A26),
    surfaceVariant = Color(0xFFDFE3EF),
    onSurfaceVariant = Color(0xFF555C70),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFE8EBF5),
    surfaceContainerHigh = Color(0xFFFAFBFF),
    surfaceContainerHighest = Color(0xFFDFE3EF),
    outline = Color(0xFF7B8297),
    outlineVariant = Color(0xFFCBD0DF),
    error = Color(0xFFBA2C22),
    onError = Color.White,
    errorContainer = Color(0xFFFFDED9),
    onErrorContainer = Color(0xFF5B0E08),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB4C1FF),
    onPrimary = Color(0xFF10247F),
    primaryContainer = Color(0xFF2A3FA6),
    onPrimaryContainer = Color(0xFFE4E8FF),
    secondary = Color(0xFFBEC7E8),
    onSecondary = Color(0xFF28314F),
    secondaryContainer = Color(0xFF313A58),
    onSecondaryContainer = Color(0xFFDDE3FA),
    tertiary = Color(0xFFF3BE62),
    background = Color(0xFF12151E),
    onBackground = Color(0xFFE5E8F2),
    surface = Color(0xFF12151E),
    onSurface = Color(0xFFE5E8F2),
    surfaceVariant = Color(0xFF333847),
    onSurfaceVariant = Color(0xFFA9B0C5),
    surfaceContainerLowest = Color(0xFF0E1118),
    surfaceContainerLow = Color(0xFF1D212D),
    surfaceContainer = Color(0xFF191D28),
    surfaceContainerHigh = Color(0xFF262B39),
    surfaceContainerHighest = Color(0xFF333847),
    outline = Color(0xFF7F879D),
    outlineVariant = Color(0xFF3B4152),
    error = Color(0xFFFFB3A8),
    onError = Color(0xFF680A05),
    errorContainer = Color(0xFF7D2119),
    onErrorContainer = Color(0xFFFFDED9),
)

/** Кольори стану не залежать від палітри системи: зелене завжди означає «готово». */
data class StatusColors(val ok: Color, val wait: Color)

private val LocalStatus = staticCompositionLocalOf { StatusColors(Color(0xFF157A4B), Color(0xFF8A5A00)) }

private val Onest = FontFamily(
    Font(R.font.onest_regular, FontWeight.Normal),
    Font(R.font.onest_medium, FontWeight.Medium),
    Font(R.font.onest_semibold, FontWeight.SemiBold),
)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) = TextStyle(
    fontFamily = Onest, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
)

private val Type = Typography(
    headlineLarge = style(30, 36, FontWeight.SemiBold, -0.4),
    headlineMedium = style(26, 32, FontWeight.SemiBold, -0.3),
    headlineSmall = style(22, 28, FontWeight.SemiBold, -0.2),
    titleLarge = style(20, 26, FontWeight.SemiBold, -0.1),
    titleMedium = style(16, 22, FontWeight.Medium),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 23),
    bodyMedium = style(14, 20),
    bodySmall = style(13, 18),
    labelLarge = style(15, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 16, FontWeight.Medium),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = Settings.of(context)
    val mode by settings.theme.collectAsStateWithLifecycle()
    val systemColors by settings.systemColors.flow.collectAsStateWithLifecycle()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = when {
        systemColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as Activity).window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val status = if (dark) StatusColors(Color(0xFF7ED9A6), Color(0xFFF3BE62)) else StatusColors(Color(0xFF157A4B), Color(0xFF8A5A00))
    CompositionLocalProvider(LocalStatus provides status) {
        MaterialTheme(colorScheme = colors, typography = Type, content = content)
    }
}

@Composable
fun Tone.color(): Color = when (this) {
    Tone.OK -> LocalStatus.current.ok
    Tone.ACTIVE -> MaterialTheme.colorScheme.primary
    Tone.WAIT -> LocalStatus.current.wait
    Tone.ERROR -> MaterialTheme.colorScheme.error
}

fun Tone.icon(): Int = when (this) {
    Tone.OK -> R.drawable.ic_check_circle
    Tone.ACTIVE -> R.drawable.ic_sync
    Tone.WAIT -> R.drawable.ic_schedule
    Tone.ERROR -> R.drawable.ic_error
}
