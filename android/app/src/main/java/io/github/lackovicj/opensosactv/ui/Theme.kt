package io.github.lackovicj.opensosactv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

val Bg = Color(0xFF050505)
val Accent = Color(0xFFFF5A36)
val Ink = Color(0xFFF5F5F7)
val Ink2 = Color(0xB3F5F5F7)
val Ink3 = Color(0x80F5F5F7)
val Panel = Color(0xFF16161A)
val PanelHigh = Color(0xFF24242A)

private val typography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Bg,
            onBackground = Ink,
            surface = Panel,
            onSurface = Ink,
            surfaceVariant = PanelHigh,
            onSurfaceVariant = Ink2,
            inverseSurface = Ink,
            inverseOnSurface = Color(0xFF0A0A0A),
            border = Color(0x33FFFFFF),
            scrim = Color(0xCC000000),
        ),
        typography = typography,
    ) {
        // Text mimo Surface jinak dostane černou barvu.
        CompositionLocalProvider(LocalContentColor provides Ink, content = content)
    }
}
