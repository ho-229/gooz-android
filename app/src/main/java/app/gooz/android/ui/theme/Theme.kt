package app.gooz.android.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val GoozColors = lightColorScheme(
    primary = Color(0xFF171717),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8E8E8),
    onPrimaryContainer = Color(0xFF171717),
    secondary = Color(0xFF666666),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEEEEE),
    onSecondaryContainer = Color(0xFF171717),
    tertiary = Color(0xFF666666),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEEEEEE),
    onTertiaryContainer = Color(0xFF171717),
    background = Color(0xFFF7F7F7),
    onBackground = Color(0xFF171717),
    surface = Color.White,
    onSurface = Color(0xFF171717),
    surfaceTint = Color(0xFF171717),
    inverseSurface = Color(0xFF333333),
    inverseOnSurface = Color(0xFFF7F7F7),
    inversePrimary = Color(0xFFDDDDDD),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDDDDDD),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEEEEEE),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF666666),
    outline = Color(0xFF8A8A8A),
    outlineVariant = Color(0xFFDDDDDD),
    error = Color(0xFF333333),
    onError = Color.White,
    errorContainer = Color(0xFFEEEEEE),
    onErrorContainer = Color(0xFF171717),
)

@Composable
fun GoozTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GoozColors,
        typography = Typography(),
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(20.dp)),
        content = content,
    )
}
