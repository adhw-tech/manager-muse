package com.adit.managermuse.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val MmColorScheme = darkColorScheme(
    primary = MmAccent,
    secondary = MmHighlight,
    background = MmBackground,
    surface = MmPanel,
    surfaceVariant = MmPanel,
    onPrimary = MmBackground,
    onSecondary = MmBackground,
    onBackground = MmText,
    onSurface = MmText,
    onSurfaceVariant = MmTextSecondary,
    outline = MmPanelBorder
)

private val MmTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelMedium = TextStyle(fontSize = 13.sp)
)

@Composable
fun ManagerMuseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MmColorScheme,
        typography = MmTypography,
        content = content
    )
}
