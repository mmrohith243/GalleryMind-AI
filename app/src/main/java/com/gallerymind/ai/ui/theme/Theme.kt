package com.gallerymind.ai.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System"), FOREST("Forest"), DUSK("Dusk"), OCEAN("Ocean")
}

private val LightColorScheme = lightColorScheme(
    primary = BluePrimaryLight,
    onPrimary = Color.White,
    primaryContainer = TintBlueLight,
    onPrimaryContainer = InkLight,
    secondary = PurpleAILight,
    onSecondary = Color.White,
    secondaryContainer = LavenderLight,
    onSecondaryContainer = InkLight,
    tertiary = CyanAccent,
    background = CanvasLight,
    onBackground = InkLight,
    surface = SurfaceLight,
    onSurface = InkLight,
    surfaceVariant = TintBlueLight,
    onSurfaceVariant = CaptionLight,
    outline = DividerLight,
    error = DangerLight,
    onError = Color.White,
    errorContainer = AlertRedBgLight,
    onErrorContainer = DangerLight
)

private val DarkColorScheme = darkColorScheme(
    primary = BluePrimaryDark,
    onPrimary = Color(0xFF0F172A),
    primaryContainer = TintBlueDark,
    onPrimaryContainer = InkDark,
    secondary = PurpleAIDark,
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = LavenderDark,
    onSecondaryContainer = InkDark,
    tertiary = CyanAccent,
    background = CanvasDark,
    onBackground = InkDark,
    surface = SurfaceDark,
    onSurface = InkDark,
    surfaceVariant = TintBlueDark,
    onSurfaceVariant = CaptionDark,
    outline = DividerDark,
    error = DangerDark,
    onError = Color(0xFF0F172A),
    errorContainer = AlertRedBgDark,
    onErrorContainer = DangerDark
)

val GalleryMindShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun GalleryMindTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    forceDarkStatusBarIconsLight: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.LIGHT, ThemeMode.FOREST, ThemeMode.OCEAN -> false
        ThemeMode.DARK, ThemeMode.DUSK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val gmColors = when (themeMode) {
        ThemeMode.FOREST -> LightGalleryMindColors.copy(primaryBlue = Color(0xFF09664C),
            aiPurple = Color(0xFF427120), canvas = Color(0xFFF1F8F3),
            tintBlue = Color(0xFFD9F1E5), lavender = Color(0xFFE5F2D8))
        ThemeMode.OCEAN -> LightGalleryMindColors.copy(primaryBlue = Color(0xFF006685),
            aiPurple = Color(0xFF116D73), canvas = Color(0xFFEFF9FC),
            tintBlue = Color(0xFFD3F0FA), lavender = Color(0xFFD6F5F1))
        ThemeMode.DUSK -> DarkGalleryMindColors.copy(primaryBlue = Color(0xFFC6ACFF),
            aiPurple = Color(0xFFFFACCC), canvas = Color(0xFF17121F), surface = Color(0xFF271E34),
            tintBlue = Color(0xFF342748), lavender = Color(0xFF442437))
        else -> if (isDark) DarkGalleryMindColors else LightGalleryMindColors
    }
    val m3Scheme = (if (isDark) DarkColorScheme else LightColorScheme).copy(
        primary = gmColors.primaryBlue, secondary = gmColors.aiPurple, surface = gmColors.surface,
        background = gmColors.canvas, primaryContainer = gmColors.tintBlue, secondaryContainer = gmColors.lavender
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            val useLightStatusIcons = isDark || forceDarkStatusBarIconsLight
            insetsController.isAppearanceLightStatusBars = !useLightStatusIcons
            insetsController.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(LocalGalleryMindColors provides gmColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = GalleryMindTypography,
            shapes = GalleryMindShapes,
            content = content
        )
    }
}

object GalleryMindTokens {
    val colors: GalleryMindColors
        @Composable get() = LocalGalleryMindColors.current

    val ScreenHorizontalPadding = 20.dp
    val CardRadius = 18.dp
    val AICardRadius = 24.dp
    val ImageRadius = 16.dp
    val GridImageRadius = 14.dp
    val ThumbRadius = 12.dp
    val PrimaryButtonHeight = 54.dp
    val SearchBarHeight = 52.dp
    val SearchBarRadius = 24.dp
    val FabSize = 56.dp
    val BottomNavHeight = 88.dp
    val Spacing = 12.dp
    val GridSpacing = 6.dp
    val MinTouchTarget = 48.dp
}
