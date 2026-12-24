package com.mangaflow.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val IndigoAccent = Color(0xFF7C6CFF)
val RoseAccent = Color(0xFFFF6B8B)
val MintSuccess = Color(0xFF34D399)
val AmberWarn = Color(0xFFFBBF24)

private val DarkColors = darkColorScheme(
    primary = IndigoAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF282356),
    onPrimaryContainer = Color(0xFFE4E1FF),
    secondary = RoseAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF4B1E2E),
    onSecondaryContainer = Color(0xFFFFD9E2),
    tertiary = MintSuccess,
    background = Color(0xFF0E1015),
    onBackground = Color(0xFFF1F3F9),
    surface = Color(0xFF151821),
    onSurface = Color(0xFFF1F3F9),
    surfaceVariant = Color(0xFF1F2330),
    onSurfaceVariant = Color(0xFFA6AEBF),
    outline = Color(0xFF2F3547),
    error = Color(0xFFFF5C72)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5A48F5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E3FF),
    onPrimaryContainer = Color(0xFF1C1068),
    secondary = Color(0xFFE1446C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E2),
    onSecondaryContainer = Color(0xFF420618),
    tertiary = Color(0xFF059669),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF131620),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF131620),
    surfaceVariant = Color(0xFFEAEDF5),
    onSurfaceVariant = Color(0xFF565E73),
    outline = Color(0xFFD2D8E6)
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun MangaFlowTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content
    )
}
