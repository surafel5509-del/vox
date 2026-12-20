package com.voxmotion.core.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * VoxMotion Studio Design Tokens — Premium Canva-inspired editorial Light Mode.
 * Single source of truth for colors, surfaces, spacing, typography, and radii.
 */
object VoxColors {
    val BackgroundPrimary = Color(0xFFFFFFFF)
    val BackgroundSecondary = Color(0xFFF7F8FA)
    val SurfaceElevated = Color(0xFFFFFFFF)
    val TimelineBackground = Color(0xFFF2F3F6)
    val CanvasDark = Color(0xFF13151B)
    val CanvasLight = Color(0xFFECEEF3)

    val TextPrimary = Color(0xFF202124)
    val TextSecondary = Color(0xFF747B87)
    val TextMuted = Color(0xFF9AA0AA)

    val AccentPrimary = Color(0xFF6957E8)
    val AccentPrimarySoft = Color(0xFFEFEDFD)
    val AccentPrimaryPressed = Color(0xFF5342CF)

    val AccentSecondary = Color(0xFF29A89B)
    val AccentSecondarySoft = Color(0xFFE5F6F4)

    val Border = Color(0xFFE8EAF0)
    val Divider = Color(0xFFEDEFF4)

    val Warning = Color(0xFFE08B1F)
    val WarningSoft = Color(0xFFFEF4E6)
    val Danger = Color(0xFFD93025)
    val DangerSoft = Color(0xFFFCECEC)
    val Success = Color(0xFF1F9D6B)
    val SuccessSoft = Color(0xFFE6F6EF)

    // Track lane semantic hues
    val TrackVideo = Color(0xFF6957E8)
    val TrackSecondaryVideo = Color(0xFF8373EE)
    val TrackImage = Color(0xFF29A89B)
    val TrackMap = Color(0xFF00897B)
    val TrackShape = Color(0xFFE08B1F)
    val TrackText = Color(0xFFD9534F)
    val TrackSubtitle = Color(0xFF5C6BC0)
    val TrackVoice = Color(0xFF26A69A)
    val TrackMusic = Color(0xFF7E57C2)
    val TrackSfx = Color(0xFFEC407A)
}

object VoxSpacing {
    val Xxs = 4.dp
    val Xs = 8.dp
    val Sm = 12.dp
    val Md = 16.dp
    val Lg = 20.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

object VoxRadii {
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 20.dp
    val Pill = 999.dp
}

private val LightColorScheme = lightColorScheme(
    primary = VoxColors.AccentPrimary,
    onPrimary = Color.White,
    primaryContainer = VoxColors.AccentPrimarySoft,
    onPrimaryContainer = VoxColors.AccentPrimaryPressed,
    secondary = VoxColors.AccentSecondary,
    onSecondary = Color.White,
    secondaryContainer = VoxColors.AccentSecondarySoft,
    onSecondaryContainer = Color(0xFF135D56),
    tertiary = VoxColors.Warning,
    background = VoxColors.BackgroundPrimary,
    onBackground = VoxColors.TextPrimary,
    surface = VoxColors.BackgroundPrimary,
    onSurface = VoxColors.TextPrimary,
    surfaceVariant = VoxColors.BackgroundSecondary,
    onSurfaceVariant = VoxColors.TextSecondary,
    outline = VoxColors.Border,
    outlineVariant = VoxColors.Divider,
    error = VoxColors.Danger,
    onError = Color.White,
    errorContainer = VoxColors.DangerSoft,
    onErrorContainer = VoxColors.Danger
)

val VoxTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
        color = VoxColors.TextPrimary
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
        color = VoxColors.TextPrimary
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = VoxColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = VoxColors.TextPrimary
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = VoxColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = VoxColors.TextSecondary
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        color = VoxColors.TextPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = VoxColors.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        color = VoxColors.TextMuted
    )
)

val VoxShapes = Shapes(
    small = RoundedCornerShape(VoxRadii.Sm),
    medium = RoundedCornerShape(VoxRadii.Md),
    large = RoundedCornerShape(VoxRadii.Lg),
    extraLarge = RoundedCornerShape(VoxRadii.Xl)
)

@Composable
fun VoxMotionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = VoxTypography,
        shapes = VoxShapes,
        content = content
    )
}
