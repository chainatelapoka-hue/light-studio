package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ThemePreference {
    SYSTEM, DARK, LIGHT
}

enum class UiStylePreset(val label: String, val subtitle: String) {
    ANDROID("Android", "Material Glass"),
    IPHONE("iPhone", "iOS Frosted"),
    LINUX("Linux", "Wayland Rice"),
    WINDOWS("Windows", "Fluent Acrylic")
}

enum class AccentColorOption(val label: String) {
    CYAN("Sky Cyan"),
    BLUE("iOS Blue"),
    EMERALD("Arch Mint"),
    VIOLET("Iris"),
    CORAL("Coral"),
    AMBER("Amber")
}

enum class GlassLevel(val label: String, val surfaceAlpha: Float, val barAlpha: Float, val borderAlpha: Float) {
    ULTRA("Clear Glass", 0.42f, 0.52f, 0.45f),
    FROSTED("Frosted", 0.68f, 0.76f, 0.38f),
    SOLID("Opaque", 0.96f, 0.98f, 0.30f)
}

private data class PresetMetrics(
    val cardRadius: Dp,
    val bubbleRadius: Dp,
    val pillRadius: Dp,
    val fieldRadius: Dp,
    val borderWidth: Dp,
    val useMono: Boolean
)

@Immutable
data class StudioStyleSpec(
    val preset: UiStylePreset,
    val accent: AccentColorOption,
    val glassLevel: GlassLevel,
    val isDark: Boolean,
    val cardRadius: Dp,
    val bubbleRadius: Dp,
    val pillRadius: Dp,
    val fieldRadius: Dp,
    val borderWidth: Dp,
    val useMonospaceAccents: Boolean,
    val cardColor: Color,
    val barColor: Color,
    val subtleFillColor: Color,
    val borderColor: Color,
    val backdropTop: Color,
    val backdropBottom: Color,
    val accentSwatch: Color
) {
    val cardShape: Shape get() = RoundedCornerShape(cardRadius)
    val pillShape: Shape get() = RoundedCornerShape(pillRadius)
    val fieldShape: Shape get() = RoundedCornerShape(fieldRadius)
    val cardBorder: BorderStroke get() = BorderStroke(borderWidth, borderColor)
    val labelFontFamily: FontFamily get() = if (useMonospaceAccents) FontFamily.Monospace else PlusJakartaSans
}

val LocalStudioStyle = staticCompositionLocalOf {
    StudioStyleSpec(
        preset = UiStylePreset.ANDROID,
        accent = AccentColorOption.CYAN,
        glassLevel = GlassLevel.FROSTED,
        isDark = true,
        cardRadius = 18.dp,
        bubbleRadius = 20.dp,
        pillRadius = 24.dp,
        fieldRadius = 20.dp,
        borderWidth = 1.dp,
        useMonospaceAccents = false,
        cardColor = DarkSurface.copy(alpha = 0.68f),
        barColor = DarkSurface.copy(alpha = 0.76f),
        subtleFillColor = DarkSurfaceVariant.copy(alpha = 0.55f),
        borderColor = DarkOutline.copy(alpha = 0.45f),
        backdropTop = AndroidBackdropDarkTop,
        backdropBottom = AndroidBackdropDarkBottom,
        accentSwatch = AccentCyanDark
    )
}

fun accentSwatchColor(accent: AccentColorOption, isDark: Boolean): Color {
    return when (accent) {
        AccentColorOption.CYAN -> if (isDark) AccentCyanDark else AccentCyanLight
        AccentColorOption.BLUE -> if (isDark) AccentBlueDark else AccentBlueLight
        AccentColorOption.EMERALD -> if (isDark) AccentEmeraldDark else AccentEmeraldLight
        AccentColorOption.VIOLET -> if (isDark) AccentVioletDark else AccentVioletLight
        AccentColorOption.CORAL -> if (isDark) AccentCoralDark else AccentCoralLight
        AccentColorOption.AMBER -> if (isDark) AccentAmberDark else AccentAmberLight
    }
}

@Composable
fun Modifier.studioBackdrop(): Modifier {
    val style = LocalStudioStyle.current
    val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = if (style.isDark) 0.16f else 0.14f)
    val brush = remember(style.backdropTop, style.backdropBottom, primaryGlow) {
        Brush.verticalGradient(
            colors = listOf(
                style.backdropTop,
                style.backdropBottom,
                style.backdropBottom
            )
        )
    }
    val cornerBrush = remember(primaryGlow) {
        Brush.radialGradient(
            colors = listOf(primaryGlow, Color.Transparent),
            radius = 900f
        )
    }
    return this
        .background(brush)
        .background(cornerBrush)
}

@Composable
fun LiteStudioTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    uiStylePreset: UiStylePreset = UiStylePreset.ANDROID,
    accentColor: AccentColorOption = AccentColorOption.CYAN,
    glassLevel: GlassLevel = GlassLevel.FROSTED,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
    }

    val (primary, primaryContainer, onPrimaryContainer) = when (accentColor) {
        AccentColorOption.CYAN -> if (darkTheme) {
            Triple(AccentCyanDark, AccentCyanContainerDark, Color(0xFFE0F2FE))
        } else {
            Triple(AccentCyanLight, AccentCyanContainerLight, Color(0xFF0C4A6E))
        }
        AccentColorOption.BLUE -> if (darkTheme) {
            Triple(AccentBlueDark, AccentBlueContainerDark, Color(0xFFDBEAFE))
        } else {
            Triple(AccentBlueLight, AccentBlueContainerLight, Color(0xFF1E3A8A))
        }
        AccentColorOption.EMERALD -> if (darkTheme) {
            Triple(AccentEmeraldDark, AccentEmeraldContainerDark, Color(0xFFD1FAE5))
        } else {
            Triple(AccentEmeraldLight, AccentEmeraldContainerLight, Color(0xFF064E3B))
        }
        AccentColorOption.VIOLET -> if (darkTheme) {
            Triple(AccentVioletDark, AccentVioletContainerDark, Color(0xFFEDE9FE))
        } else {
            Triple(AccentVioletLight, AccentVioletContainerLight, Color(0xFF4C1D95))
        }
        AccentColorOption.CORAL -> if (darkTheme) {
            Triple(AccentCoralDark, AccentCoralContainerDark, Color(0xFFFFE4E6))
        } else {
            Triple(AccentCoralLight, AccentCoralContainerLight, Color(0xFF881337))
        }
        AccentColorOption.AMBER -> if (darkTheme) {
            Triple(AccentAmberDark, AccentAmberContainerDark, Color(0xFFFEF3C7))
        } else {
            Triple(AccentAmberLight, AccentAmberContainerLight, Color(0xFF78350F))
        }
    }

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = primary,
            onPrimary = Color(0xFF07111F),
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = primary.copy(alpha = 0.85f),
            onSecondary = Color(0xFF07111F),
            secondaryContainer = DarkSurfaceVariant,
            onSecondaryContainer = DarkOnSurface,
            background = DarkBackground,
            onBackground = DarkOnBackground,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant,
            outline = DarkOutline,
            error = DarkError,
            errorContainer = DarkErrorContainer,
            onErrorContainer = DarkOnErrorContainer
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = primary.copy(alpha = 0.85f),
            onSecondary = Color.White,
            secondaryContainer = LightSurfaceVariant,
            onSecondaryContainer = LightOnSurface,
            background = LightBackground,
            onBackground = LightOnBackground,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline,
            error = LightError,
            errorContainer = LightErrorContainer,
            onErrorContainer = LightOnErrorContainer
        )
    }

    val metrics = when (uiStylePreset) {
        UiStylePreset.ANDROID -> PresetMetrics(18.dp, 20.dp, 24.dp, 22.dp, 1.dp, false)
        UiStylePreset.IPHONE -> PresetMetrics(22.dp, 22.dp, 26.dp, 22.dp, 0.75.dp, false)
        UiStylePreset.LINUX -> PresetMetrics(8.dp, 8.dp, 8.dp, 8.dp, 1.25.dp, true)
        UiStylePreset.WINDOWS -> PresetMetrics(8.dp, 6.dp, 8.dp, 6.dp, 1.dp, false)
    }

    val (backdropTop, backdropBottom) = when (uiStylePreset) {
        UiStylePreset.ANDROID -> if (darkTheme) AndroidBackdropDarkTop to AndroidBackdropDarkBottom else AndroidBackdropLightTop to AndroidBackdropLightBottom
        UiStylePreset.IPHONE -> if (darkTheme) IphoneBackdropDarkTop to IphoneBackdropDarkBottom else IphoneBackdropLightTop to IphoneBackdropLightBottom
        UiStylePreset.LINUX -> if (darkTheme) LinuxBackdropDarkTop to LinuxBackdropDarkBottom else LinuxBackdropLightTop to LinuxBackdropLightBottom
        UiStylePreset.WINDOWS -> if (darkTheme) WindowsBackdropDarkTop to WindowsBackdropDarkBottom else WindowsBackdropLightTop to WindowsBackdropLightBottom
    }

    val baseSurface = if (darkTheme) DarkSurface else LightSurface
    val baseVariant = if (darkTheme) DarkSurfaceVariant else LightSurfaceVariant
    val borderBase = when (uiStylePreset) {
        UiStylePreset.LINUX -> primary
        UiStylePreset.IPHONE -> if (darkTheme) Color.White else Color(0xFF94A3B8)
        UiStylePreset.WINDOWS -> if (darkTheme) Color(0xFF64748B) else Color(0xFF94A3B8)
        UiStylePreset.ANDROID -> if (darkTheme) DarkOutline else LightOutline
    }

    val styleSpec = StudioStyleSpec(
        preset = uiStylePreset,
        accent = accentColor,
        glassLevel = glassLevel,
        isDark = darkTheme,
        cardRadius = metrics.cardRadius,
        bubbleRadius = metrics.bubbleRadius,
        pillRadius = metrics.pillRadius,
        fieldRadius = metrics.fieldRadius,
        borderWidth = metrics.borderWidth,
        useMonospaceAccents = metrics.useMono,
        cardColor = baseSurface.copy(alpha = glassLevel.surfaceAlpha),
        barColor = baseSurface.copy(alpha = glassLevel.barAlpha),
        subtleFillColor = baseVariant.copy(alpha = (glassLevel.surfaceAlpha * 0.85f).coerceIn(0.3f, 0.9f)),
        borderColor = borderBase.copy(
            alpha = if (uiStylePreset == UiStylePreset.IPHONE && darkTheme) 0.22f else glassLevel.borderAlpha
        ),
        backdropTop = backdropTop,
        backdropBottom = backdropBottom,
        accentSwatch = primary
    )

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(styleSpec.fieldRadius),
        small = RoundedCornerShape(styleSpec.fieldRadius),
        medium = RoundedCornerShape(styleSpec.cardRadius),
        large = RoundedCornerShape(styleSpec.pillRadius)
    )

    CompositionLocalProvider(LocalStudioStyle provides styleSpec) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StudioTypography,
            shapes = shapes,
            content = content
        )
    }
}
