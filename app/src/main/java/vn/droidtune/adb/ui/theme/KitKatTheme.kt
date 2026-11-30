package vn.droidtune.adb.ui.theme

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
    headerContainer = Color(0xFFF6F9FC),
    headerOnContainer = Color(0xFF0F172A),
    headerControlBg = Color(0xFFE2EBF4),
    holoCyan = Color(0xFF0099CC),
    holoBlueDark = Color(0xFF0077AA),
    cardBorder = Color(0xFFCBD7E4),
    cardBevelBottom = Color(0xFFB4C4D6),
    sectionDivider = Color(0xFF0099CC),
    successContainer = Color(0xFFDCFCE7),
    successContent = Color(0xFF15803D),
    warningContainer = Color(0xFFFEF3C7),
    warningContent = Color(0xFFB45309),
    errorContainer = Color(0xFFFEE2E2),
    errorContent = Color(0xFFB91C1C),
    neutralBadgeBg = Color(0xFFE2E8F0),
    neutralBadgeText = Color(0xFF475569),
    terminalContainer = Color(0xFF10161E),
    terminalText = Color(0xFFE2E8F0)
)

private val DarkKitKatExtended = KitKatExtendedColors(
    isDark = true,
    headerContainer = Color(0xFF11161D),
    headerOnContainer = Color(0xFFF8FAFC),
    headerControlBg = Color(0xFF1D2633),
    holoCyan = Color(0xFF33B5E5),
    holoBlueDark = Color(0xFF0099CC),
    cardBorder = Color(0xFF283546),
    cardBevelBottom = Color(0xFF090D12),
    sectionDivider = Color(0xFF33B5E5),
    successContainer = Color(0xFF113524),
    successContent = Color(0xFF4ADE80),
    warningContainer = Color(0xFF3A280D),
    warningContent = Color(0xFFFBBF24),
    errorContainer = Color(0xFF3B1519),
    errorContent = Color(0xFFF87171),
    neutralBadgeBg = Color(0xFF1E293B),
    neutralBadgeText = Color(0xFFCBD5E1),
    terminalContainer = Color(0xFF080C10),
    terminalText = Color(0xFFE2E8F0)
)

val LocalKitKatColors = staticCompositionLocalOf { LightKitKatExtended }

private val KitKatLightScheme = lightColorScheme(
    primary = Color(0xFF0088BB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F3FC),
    onPrimaryContainer = Color(0xFF003549),
    secondary = Color(0xFF334155),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF1E293B),
    tertiary = Color(0xFF16A34A),
    onTertiary = Color.White,
    background = Color(0xFFE9EFF5),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE3ECF5),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD7E4),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

private val KitKatDarkScheme = darkColorScheme(
    primary = Color(0xFF33B5E5),
    onPrimary = Color(0xFF002636),
    primaryContainer = Color(0xFF0C3A4E),
    onPrimaryContainer = Color(0xFFB8ECFF),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF052E16),
    background = Color(0xFF0A0E13),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF141B24),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1B2532),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF475569),
    outlineVariant = Color(0xFF283546),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF3B1519),
    onErrorContainer = Color(0xFFFECACA)
)

// Android 4.4 KitKat signature crisp corners (4-8dp rather than oversized rounded bubbles)
private val KitKatShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(5.dp),
    medium = RoundedCornerShape(7.dp),
    large = RoundedCornerShape(9.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

private val KitKatTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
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
        fontWeight = FontWeight.SemiBold,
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
    val colorScheme = if (darkTheme) KitKatDarkScheme else KitKatLightScheme
    val extended = if (darkTheme) DarkKitKatExtended else LightKitKatExtended

    CompositionLocalProvider(LocalKitKatColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = KitKatShapes,
            typography = KitKatTypography,
            content = content
        )
    }
}
