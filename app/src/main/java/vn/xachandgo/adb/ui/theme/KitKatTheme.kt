package vn.xachandgo.adb.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class KitKatExtendedColors(
    val isDark: Boolean,
    val headerContainer: Color,
    val headerOnContainer: Color,
    val headerControlBg: Color,
    val holoCyan: Color,
    val holoBlueDark: Color,
    val cardBorder: Color,
    val cardBevelBottom: Color,
    val sectionDivider: Color,
    val successContainer: Color,
    val successContent: Color,
    val warningContainer: Color,
    val warningContent: Color,
    val errorContainer: Color,
    val errorContent: Color,
    val neutralBadgeBg: Color,
    val neutralBadgeText: Color,
    val terminalContainer: Color,
    val terminalText: Color
)

private val LightKitKatExtended = KitKatExtendedColors(
    isDark = false,
    headerContainer = Color(0xFFF6F8F7),
    headerOnContainer = Color(0xFF1F2933),
    headerControlBg = Color(0xFFEFF3F0),
    holoCyan = Color(0xFF1E8E3E),
    holoBlueDark = Color(0xFF137333),
    cardBorder = Color(0xFFE1E6E2),
    cardBevelBottom = Color(0xFFE1E6E2),
    sectionDivider = Color(0xFFE1E6E2),
    successContainer = Color(0xFFE6F4EA),
    successContent = Color(0xFF137333),
    warningContainer = Color(0xFFFEF7E0),
    warningContent = Color(0xFFB06000),
    errorContainer = Color(0xFFFCE8E6),
    errorContent = Color(0xFFC5221F),
    neutralBadgeBg = Color(0xFFEFF3F0),
    neutralBadgeText = Color(0xFF5F6368),
    terminalContainer = Color(0xFF171D19),
    terminalText = Color(0xFFE6ECE8)
)

private val DarkKitKatExtended = KitKatExtendedColors(
    isDark = true,
    headerContainer = Color(0xFF101412),
    headerOnContainer = Color(0xFFE8EFEA),
    headerControlBg = Color(0xFF202723),
    holoCyan = Color(0xFF81C995),
    holoBlueDark = Color(0xFF34A853),
    cardBorder = Color(0xFF2A332D),
    cardBevelBottom = Color(0xFF222924),
    sectionDivider = Color(0xFF2A332D),
    successContainer = Color(0xFF1B3B24),
    successContent = Color(0xFF81C995),
    warningContainer = Color(0xFF3C2D12),
    warningContent = Color(0xFFFDD663),
    errorContainer = Color(0xFF421C1A),
    errorContent = Color(0xFFF28B82),
    neutralBadgeBg = Color(0xFF222A25),
    neutralBadgeText = Color(0xFFBDC5BF),
    terminalContainer = Color(0xFF0D110E),
    terminalText = Color(0xFFE2E9E4)
)

val LocalKitKatColors = staticCompositionLocalOf { LightKitKatExtended }

private val GreenLightScheme = lightColorScheme(
    primary = Color(0xFF1E8E3E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6F4EA),
    onPrimaryContainer = Color(0xFF137333),
    secondary = Color(0xFF445448),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEBF1EC),
    onSecondaryContainer = Color(0xFF223026),
    tertiary = Color(0xFF137333),
    onTertiary = Color.White,
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF1F2933),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F2933),
    surfaceVariant = Color(0xFFEFF3F0),
    onSurfaceVariant = Color(0xFF5F6368),
    outline = Color(0xFFBFC8C1),
    outlineVariant = Color(0xFFE1E6E2),
    error = Color(0xFFC5221F),
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E6),
    onErrorContainer = Color(0xFF8C1D18)
)

private val GreenDarkScheme = darkColorScheme(
    primary = Color(0xFF81C995),
    onPrimary = Color(0xFF0A3818),
    primaryContainer = Color(0xFF1B3B24),
    onPrimaryContainer = Color(0xFFC4EED0),
    secondary = Color(0xFFAAB8AE),
    onSecondary = Color(0xFF19241C),
    secondaryContainer = Color(0xFF242D27),
    onSecondaryContainer = Color(0xFFDDE6DF),
    tertiary = Color(0xFF34A853),
    onTertiary = Color(0xFF052E16),
    background = Color(0xFF101412),
    onBackground = Color(0xFFE8EFEA),
    surface = Color(0xFF181E1A),
    onSurface = Color(0xFFE8EFEA),
    surfaceVariant = Color(0xFF222A25),
    onSurfaceVariant = Color(0xFFAAB4AD),
    outline = Color(0xFF47524B),
    outlineVariant = Color(0xFF2A332D),
    error = Color(0xFFF28B82),
    onError = Color(0xFF5F1412),
    errorContainer = Color(0xFF421C1A),
    onErrorContainer = Color(0xFFFAD2CF)
)

// Friendly Google Material 3 rounded shapes
private val FriendlyMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private val FriendlyTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun XachAndGoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) GreenDarkScheme else GreenLightScheme
    val extended = if (darkTheme) DarkKitKatExtended else LightKitKatExtended

    CompositionLocalProvider(LocalKitKatColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = FriendlyMaterialShapes,
            typography = FriendlyTypography,
            content = content
        )
    }
}
