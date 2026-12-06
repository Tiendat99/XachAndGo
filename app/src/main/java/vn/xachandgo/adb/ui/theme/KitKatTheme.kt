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
    headerContainer = Color(0xFFF7FAF8),
    headerOnContainer = Color(0xFF131D17),
    headerControlBg = Color(0xFFEDF3EF),
    holoCyan = Color(0xFF168A48),
    holoBlueDark = Color(0xFF106A37),
    cardBorder = Color(0xFFE4ECE7),
    cardBevelBottom = Color(0xFFE4ECE7),
    sectionDivider = Color(0xFFE7EEEA),
    successContainer = Color(0xFFE7F5EC),
    successContent = Color(0xFF106A37),
    warningContainer = Color(0xFFFEF7E0),
    warningContent = Color(0xFF9A5B00),
    errorContainer = Color(0xFFFDECEC),
    errorContent = Color(0xFFB82520),
    neutralBadgeBg = Color(0xFFF0F4F1),
    neutralBadgeText = Color(0xFF56635B),
    terminalContainer = Color(0xFF141A16),
    terminalText = Color(0xFFE6ECE8)
)

private val DarkKitKatExtended = KitKatExtendedColors(
    isDark = true,
    headerContainer = Color(0xFF0D110F),
    headerOnContainer = Color(0xFFE8F0EB),
    headerControlBg = Color(0xFF19211C),
    holoCyan = Color(0xFF6DD58C),
    holoBlueDark = Color(0xFF2EB866),
    cardBorder = Color(0xFF232C26),
    cardBevelBottom = Color(0xFF1D2520),
    sectionDivider = Color(0xFF232C26),
    successContainer = Color(0xFF163322),
    successContent = Color(0xFF7BE09B),
    warningContainer = Color(0xFF382A11),
    warningContent = Color(0xFFFDD663),
    errorContainer = Color(0xFF3E1918),
    errorContent = Color(0xFFF28B82),
    neutralBadgeBg = Color(0xFF1E2621),
    neutralBadgeText = Color(0xFFB5C1B9),
    terminalContainer = Color(0xFF0B0E0C),
    terminalText = Color(0xFFE2E9E4)
)

val LocalKitKatColors = staticCompositionLocalOf { LightKitKatExtended }

private val GreenLightScheme = lightColorScheme(
    primary = Color(0xFF168A48),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7F5EC),
    onPrimaryContainer = Color(0xFF106A37),
    secondary = Color(0xFF435349),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDF3EF),
    onSecondaryContainer = Color(0xFF1E2B22),
    tertiary = Color(0xFF106A37),
    onTertiary = Color.White,
    background = Color(0xFFF7FAF8),
    onBackground = Color(0xFF131D17),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF131D17),
    surfaceVariant = Color(0xFFEDF3EF),
    onSurfaceVariant = Color(0xFF56635B),
    outline = Color(0xFFB9C6BE),
    outlineVariant = Color(0xFFE4ECE7),
    error = Color(0xFFB82520),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFF8C1D18)
)

private val GreenDarkScheme = darkColorScheme(
    primary = Color(0xFF6DD58C),
    onPrimary = Color(0xFF073318),
    primaryContainer = Color(0xFF163322),
    onPrimaryContainer = Color(0xFFC4EED0),
    secondary = Color(0xFFA7B5AC),
    onSecondary = Color(0xFF18221B),
    secondaryContainer = Color(0xFF202A23),
    onSecondaryContainer = Color(0xFFDDE6DF),
    tertiary = Color(0xFF2EB866),
    onTertiary = Color(0xFF052E16),
    background = Color(0xFF0D110F),
    onBackground = Color(0xFFE8F0EB),
    surface = Color(0xFF151B17),
    onSurface = Color(0xFFE8F0EB),
    surfaceVariant = Color(0xFF1E2621),
    onSurfaceVariant = Color(0xFFA7B5AC),
    outline = Color(0xFF424E46),
    outlineVariant = Color(0xFF232C26),
    error = Color(0xFFF28B82),
    onError = Color(0xFF5F1412),
    errorContainer = Color(0xFF3E1918),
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
