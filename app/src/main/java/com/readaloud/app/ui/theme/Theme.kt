package com.readaloud.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val ReadAloudColors = lightColorScheme(
    primary = Color(0xFF5B4636),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE7DCCB),
    onPrimaryContainer = Color(0xFF2A2018),
    secondary = Color(0xFF8A6E52),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0E2D2),
    onSecondaryContainer = Color(0xFF2A1F14),
    background = Color(0xFFFBF7F1),
    onBackground = Color(0xFF221B14),
    surface = Color(0xFFFBF7F1),
    onSurface = Color(0xFF221B14),
    surfaceVariant = Color(0xFFF0E7DA),
    onSurfaceVariant = Color(0xFF5C5246),
    outline = Color(0xFF8C8175),
    error = Color(0xFFB3261E),
)

private val ReadAloudTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
)

@Composable
fun ReadAloudTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ReadAloudColors,
        typography = ReadAloudTypography,
        content = content,
    )
}
