package com.example.studyflow.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = StudyBlue, onPrimary = Color.White,
    secondary = StudyTeal, onSecondary = Color.White,
    primaryContainer = StudyBlueContainer, onPrimaryContainer = Color(0xFF413653),
    secondaryContainer = StudyTealContainer, onSecondaryContainer = Color(0xFF304B64),
    tertiary = Color(0xFF527A73), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDAEAE6), onTertiaryContainer = Color(0xFF173D37),
    background = StudyLightBackground, onBackground = StudyLightText,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFCFBFE),
    surfaceContainer = Color(0xFFF1EDF6), surfaceContainerHigh = Color(0xFFECE7F2),
    surfaceContainerHighest = Color(0xFFE6E0EE), surfaceTint = StudyBlue,
    inverseSurface = Color(0xFF263443), inverseOnSurface = Color(0xFFF0F3F7), inversePrimary = StudyBlueDark,
    surface = StudyLightBackground, surfaceVariant = Color(0xFFECE7F2),
    onSurface = StudyLightText, onSurfaceVariant = Color(0xFF605F70),
    outline = Color(0xFF827B91), outlineVariant = Color(0xFFDCD6E6)
)
private val Dark = darkColorScheme(
    primary = StudyBlueDark, onPrimary = Color(0xFF35284C),
    secondary = StudyTealDark, onSecondary = Color(0xFF22384D),
    primaryContainer = StudyBlueContainerDark, onPrimaryContainer = Color(0xFFF4F4F5),
    secondaryContainer = StudyTealContainerDark, onSecondaryContainer = StudyTealContainer,
    tertiary = Color(0xFFB4D4CB), onTertiary = Color(0xFF173D37),
    tertiaryContainer = Color(0xFF294B45), onTertiaryContainer = Color(0xFFDAEAE6),
    background = StudyDarkBackground, onBackground = StudyDarkText,
    surfaceContainerLowest = Color(0xFF0D0D0E), surfaceContainerLow = Color(0xFF111113),
    surfaceContainer = Color(0xFF151517), surfaceContainerHigh = Color(0xFF1B1B1E),
    surfaceContainerHighest = Color(0xFF242426), surfaceTint = StudyBlueDark,
    inverseSurface = Color(0xFFE1E7ED), inverseOnSurface = Color(0xFF172330), inversePrimary = StudyBlue,
    surface = Color(0xFF0D0D0E), surfaceVariant = Color(0xFF1B1B1E),
    onSurface = StudyDarkText, onSurfaceVariant = Color(0xFFB0B0B3),
    outline = Color(0xFF77777B), outlineVariant = Color(0xFF303033)
)
@Composable
fun StudyFlowTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Dark else Light, typography = Typography,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(10.dp),
            large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(16.dp)), content = content)
}
