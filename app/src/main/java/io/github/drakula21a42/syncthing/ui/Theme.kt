package io.github.drakula21a42.syncthing.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.drakula21a42.syncthing.Tone

private val Dark = darkColorScheme(
    primary = Color(0xFF7FD1AE),
    onPrimary = Color(0xFF07251A),
    primaryContainer = Color(0xFF1D3A2F),
    onPrimaryContainer = Color(0xFFC4EFDC),
    secondaryContainer = Color(0xFF243029),
    onSecondaryContainer = Color(0xFFC4EFDC),
    background = Color(0xFF0E1113),
    onBackground = Color(0xFFE7ECEA),
    surface = Color(0xFF0E1113),
    onSurface = Color(0xFFE7ECEA),
    surfaceVariant = Color(0xFF1E2427),
    onSurfaceVariant = Color(0xFFA3AEAB),
    surfaceContainerLow = Color(0xFF14181A),
    surfaceContainer = Color(0xFF14181A),
    surfaceContainerHigh = Color(0xFF1B2023),
    surfaceContainerHighest = Color(0xFF23292C),
    outline = Color(0xFF55605D),
    outlineVariant = Color(0xFF2A3134),
    error = Color(0xFFF29A8B),
    onError = Color(0xFF3B0D06),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1C6B4F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBDD),
    onPrimaryContainer = Color(0xFF0A3324),
    secondaryContainer = Color(0xFFDCEBE4),
    onSecondaryContainer = Color(0xFF0A3324),
    background = Color(0xFFF5F7F6),
    onBackground = Color(0xFF171C1A),
    surface = Color(0xFFF5F7F6),
    onSurface = Color(0xFF171C1A),
    surfaceVariant = Color(0xFFE3E8E6),
    onSurfaceVariant = Color(0xFF55605C),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE9EDEB),
    outline = Color(0xFF7D8884),
    outlineVariant = Color(0xFFD5DBD8),
    error = Color(0xFFB3392A),
    onError = Color.White,
)

private val Type = Typography().run {
    copy(
        headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    )
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
}

@Composable
fun Tone.color(): Color = when (this) {
    Tone.OK, Tone.ACTIVE -> MaterialTheme.colorScheme.primary
    Tone.WAIT -> if (isSystemInDarkTheme()) Color(0xFFE6BC6A) else Color(0xFF8A5B00)
    Tone.ERROR -> MaterialTheme.colorScheme.error
}
