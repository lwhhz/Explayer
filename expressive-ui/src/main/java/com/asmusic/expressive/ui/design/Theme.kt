package com.asmusic.expressive.ui.design

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asmusic.expressive.ui.port.MotionModeUi
import com.asmusic.expressive.ui.port.ThemeModeUi
import com.asmusic.expressive.ui.port.UiPreferences

val LocalReduceMotion = staticCompositionLocalOf { false }

private val BrandLight =
    lightColorScheme(
        primary = Color(0xFF2846B8),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDDE1FF),
        onPrimaryContainer = Color(0xFF001257),
        secondary = Color(0xFF595D72),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDEE1F9),
        onSecondaryContainer = Color(0xFF161B2C),
        tertiary = Color(0xFF74546E),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFD7F2),
        onTertiaryContainer = Color(0xFF2B1228),
        background = Color(0xFFFBF8FF),
        onBackground = Color(0xFF1B1B21),
        surface = Color(0xFFFBF8FF),
        onSurface = Color(0xFF1B1B21),
        surfaceVariant = Color(0xFFE2E1EC),
        onSurfaceVariant = Color(0xFF45464F),
        outline = Color(0xFF767680),
        outlineVariant = Color(0xFFC6C5D0),
        surfaceDim = Color(0xFFDAD9E0),
        surfaceBright = Color(0xFFFBF8FF),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F2FA),
        surfaceContainer = Color(0xFFEFEDF4),
        surfaceContainerHigh = Color(0xFFE9E7EF),
        surfaceContainerHighest = Color(0xFFE3E1E9),
        inverseSurface = Color(0xFF303036),
        inverseOnSurface = Color(0xFFF3F0F7),
        inversePrimary = Color(0xFFB7C3FF),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        scrim = Color(0xFF000000),
    )

private val BrandDark =
    darkColorScheme(
        primary = Color(0xFFB7C3FF),
        onPrimary = Color(0xFF002584),
        primaryContainer = Color(0xFF213DAF),
        onPrimaryContainer = Color(0xFFDDE1FF),
        secondary = Color(0xFFC2C5DD),
        onSecondary = Color(0xFF2B2F42),
        secondaryContainer = Color(0xFF424659),
        onSecondaryContainer = Color(0xFFDEE1F9),
        tertiary = Color(0xFFE3BAD8),
        onTertiary = Color(0xFF42263D),
        tertiaryContainer = Color(0xFF5A3C55),
        onTertiaryContainer = Color(0xFFFFD7F2),
        background = Color(0xFF121318),
        onBackground = Color(0xFFE4E1E9),
        surface = Color(0xFF121318),
        onSurface = Color(0xFFE4E1E9),
        surfaceVariant = Color(0xFF45464F),
        onSurfaceVariant = Color(0xFFC6C5D0),
        outline = Color(0xFF90909A),
        outlineVariant = Color(0xFF45464F),
        surfaceDim = Color(0xFF121318),
        surfaceBright = Color(0xFF38393F),
        surfaceContainerLowest = Color(0xFF0C0E13),
        surfaceContainerLow = Color(0xFF1B1B21),
        surfaceContainer = Color(0xFF1F1F25),
        surfaceContainerHigh = Color(0xFF292A2F),
        surfaceContainerHighest = Color(0xFF34343A),
        inverseSurface = Color(0xFFE4E1E9),
        inverseOnSurface = Color(0xFF303036),
        inversePrimary = Color(0xFF2846B8),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        scrim = Color(0xFF000000),
    )

@Composable
fun rememberExpressiveScheme(
    themeMode: ThemeModeUi,
    dynamicColor: Boolean,
): Pair<ColorScheme, Boolean> {
    val dark =
        when (themeMode) {
            ThemeModeUi.System -> isSystemInDarkTheme()
            ThemeModeUi.Light -> false
            ThemeModeUi.Dark -> true
        }
    val context = LocalContext.current
    val scheme =
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (dark) BrandDark else BrandLight
        }
    return scheme to dark
}

private data class Hsl(
    val h: Float,
    val s: Float,
    val l: Float,
)

private fun hslOf(color: Color): Hsl {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val l = (max + min) / 2f
    val s = if (delta == 0f) 0f else delta / (1f - kotlin.math.abs(2f * l - 1f)).coerceAtLeast(0.0001f)
    val h =
        when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
    return Hsl(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun tone(
    seed: Hsl,
    hueShift: Float = 0f,
    saturation: Float = 1f,
    lightness: Float,
): Color =
    Color.hsl(
        hue = ((seed.h + hueShift) % 360f + 360f) % 360f,
        saturation = (seed.s * saturation).coerceIn(0f, 1f),
        lightness = lightness.coerceIn(0f, 1f),
    )

private fun pickCoverSeed(palette: List<Int>): Hsl? {
    val colors = palette.take(6).map { Color(it) }
    val best =
        colors.maxByOrNull { color ->
            val hsl = hslOf(color)
            // Prefer a colorful, mid-bright swatch; plain black/white covers fall back to the first.
            hsl.s * 0.75f + (1f - kotlin.math.abs(hsl.l - 0.5f) * 2f) * 0.25f
        } ?: return null
    val hsl = hslOf(best)
    return if (hsl.s < 0.08f) hsl.copy(s = 0.35f) else hsl
}

/**
 * Derives a full Material 3 color scheme from the current track cover palette.
 * Surfaces keep the active light/dark base while primary/secondary/container roles follow the cover.
 */
fun coverDerivedColorScheme(
    base: ColorScheme,
    palette: List<Int>,
): ColorScheme? {
    val seed = pickCoverSeed(palette) ?: return null
    val dark = base.surface.luminance() < 0.5f
    return if (dark) {
        base.copy(
            primary = tone(seed, saturation = 1.0f, lightness = 0.78f),
            onPrimary = tone(seed, saturation = 0.55f, lightness = 0.16f),
            primaryContainer = tone(seed, saturation = 0.95f, lightness = 0.32f),
            onPrimaryContainer = tone(seed, saturation = 0.65f, lightness = 0.92f),
            inversePrimary = tone(seed, saturation = 0.9f, lightness = 0.42f),
            secondary = tone(seed, saturation = 0.62f, lightness = 0.76f),
            onSecondary = tone(seed, saturation = 0.45f, lightness = 0.17f),
            secondaryContainer = tone(seed, saturation = 0.58f, lightness = 0.30f),
            onSecondaryContainer = tone(seed, saturation = 0.55f, lightness = 0.91f),
            tertiary = tone(seed, 60f, 0.62f, 0.78f),
            onTertiary = tone(seed, 60f, 0.45f, 0.17f),
            tertiaryContainer = tone(seed, 60f, 0.58f, 0.31f),
            onTertiaryContainer = tone(seed, 60f, 0.55f, 0.92f),
            background = lerp(base.background, seedColor(seed), 0.12f),
            surface = lerp(base.surface, seedColor(seed), 0.10f),
            surfaceDim = lerp(base.surfaceDim, seedColor(seed), 0.12f),
            surfaceBright = lerp(base.surfaceBright, seedColor(seed), 0.08f),
            surfaceContainerLowest = lerp(base.surfaceContainerLowest, seedColor(seed), 0.08f),
            surfaceContainerLow = lerp(base.surfaceContainerLow, seedColor(seed), 0.09f),
            surfaceContainer = lerp(base.surfaceContainer, seedColor(seed), 0.10f),
            surfaceContainerHigh = lerp(base.surfaceContainerHigh, seedColor(seed), 0.11f),
            surfaceContainerHighest = lerp(base.surfaceContainerHighest, seedColor(seed), 0.12f),
            surfaceVariant = lerp(base.surfaceVariant, seedColor(seed), 0.20f),
            outline = lerp(base.outline, seedColor(seed), 0.24f),
            outlineVariant = lerp(base.outlineVariant, seedColor(seed), 0.20f),
        )
    } else {
        base.copy(
            primary = tone(seed, saturation = 1.0f, lightness = 0.40f),
            onPrimary = Color.hsl(seed.h, 0.55f, 0.98f),
            primaryContainer = tone(seed, saturation = 0.78f, lightness = 0.90f),
            onPrimaryContainer = tone(seed, saturation = 0.85f, lightness = 0.17f),
            inversePrimary = tone(seed, saturation = 0.85f, lightness = 0.80f),
            secondary = tone(seed, saturation = 0.58f, lightness = 0.39f),
            onSecondary = Color.hsl(seed.h, 0.45f, 0.98f),
            secondaryContainer = tone(seed, saturation = 0.55f, lightness = 0.90f),
            onSecondaryContainer = tone(seed, saturation = 0.58f, lightness = 0.18f),
            tertiary = tone(seed, 60f, 0.58f, 0.40f),
            onTertiary = tone(seed, 60f, 0.45f, 0.98f),
            tertiaryContainer = tone(seed, 60f, 0.55f, 0.90f),
            onTertiaryContainer = tone(seed, 60f, 0.58f, 0.18f),
            background = lerp(base.background, seedColor(seed), 0.07f),
            surface = lerp(base.surface, seedColor(seed), 0.06f),
            surfaceDim = lerp(base.surfaceDim, seedColor(seed), 0.14f),
            surfaceBright = lerp(base.surfaceBright, seedColor(seed), 0.04f),
            surfaceContainerLowest = lerp(base.surfaceContainerLowest, seedColor(seed), 0.03f),
            surfaceContainerLow = lerp(base.surfaceContainerLow, seedColor(seed), 0.05f),
            surfaceContainer = lerp(base.surfaceContainer, seedColor(seed), 0.07f),
            surfaceContainerHigh = lerp(base.surfaceContainerHigh, seedColor(seed), 0.10f),
            surfaceContainerHighest = lerp(base.surfaceContainerHighest, seedColor(seed), 0.13f),
            surfaceVariant = lerp(base.surfaceVariant, seedColor(seed), 0.22f),
            outline = lerp(base.outline, seedColor(seed), 0.24f),
            outlineVariant = lerp(base.outlineVariant, seedColor(seed), 0.20f),
        )
    }
}

private fun seedColor(seed: Hsl): Color = Color.hsl(seed.h, seed.s, if (seed.l < 0.08f) 0.55f else 0.5f)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveTheme(
    preferences: UiPreferences,
    systemMotionReduced: Boolean,
    colorSchemeOverride: ColorScheme? = null,
    content: @Composable () -> Unit,
) {
    val (baseScheme, _) = rememberExpressiveScheme(preferences.themeMode, preferences.dynamicColor)
    val scheme = colorSchemeOverride ?: baseScheme
    val reduceMotion =
        systemMotionReduced ||
            preferences.motionMode == MotionModeUi.Reduced
    val motionScheme =
        if (reduceMotion) MotionScheme.standard() else MotionScheme.expressive()
    // Phones keep the stock type scale; tablets step headings and titles up so the hierarchy
    // still reads on a 12-inch canvas instead of looking like a phone screenshot.
    val baseTypography = MaterialTheme.typography
    val isTablet = LocalConfiguration.current.smallestScreenWidthDp >= TABLET_SMALLEST_WIDTH_DP
    val typography =
        remember(isTablet, baseTypography) {
            if (isTablet) tabletScaledTypography(baseTypography) else baseTypography
        }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = motionScheme,
        typography = typography,
    ) {
        CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun tabletScaledTypography(base: Typography): Typography =
    base.copy(
        displaySmall = base.displaySmall.scaledForTablet(1.18f, 1.12f),
        displaySmallEmphasized = base.displaySmallEmphasized.scaledForTablet(1.18f, 1.12f),
        headlineLarge = base.headlineLarge.scaledForTablet(1.16f, 1.12f),
        headlineMedium = base.headlineMedium.scaledForTablet(1.16f, 1.12f),
        headlineMediumEmphasized = base.headlineMediumEmphasized.scaledForTablet(1.16f, 1.12f),
        headlineSmall = base.headlineSmall.scaledForTablet(1.14f, 1.10f),
        headlineSmallEmphasized = base.headlineSmallEmphasized.scaledForTablet(1.14f, 1.10f),
        titleLarge = base.titleLarge.scaledForTablet(1.12f, 1.08f),
        titleLargeEmphasized = base.titleLargeEmphasized.scaledForTablet(1.12f, 1.08f),
        titleMedium = base.titleMedium.scaledForTablet(1.10f, 1.08f),
        titleMediumEmphasized = base.titleMediumEmphasized.scaledForTablet(1.10f, 1.08f),
        titleSmall = base.titleSmall.scaledForTablet(1.08f, 1.06f),
        titleSmallEmphasized = base.titleSmallEmphasized.scaledForTablet(1.08f, 1.06f),
        bodyLarge = base.bodyLarge.scaledForTablet(1.08f, 1.08f),
        bodyMedium = base.bodyMedium.scaledForTablet(1.08f, 1.06f),
        bodySmall = base.bodySmall.scaledForTablet(1.06f, 1.04f),
        labelLarge = base.labelLarge.scaledForTablet(1.08f, 1.04f),
        labelLargeEmphasized = base.labelLargeEmphasized.scaledForTablet(1.08f, 1.04f),
        labelMedium = base.labelMedium.scaledForTablet(1.08f, 1.04f),
        labelMediumEmphasized = base.labelMediumEmphasized.scaledForTablet(1.08f, 1.04f),
    )

private fun TextStyle.scaledForTablet(
    sizeScale: Float,
    lineHeightScale: Float,
): TextStyle =
    copy(
        fontSize = if (fontSize.isSp) (fontSize.value * sizeScale).sp else fontSize,
        lineHeight = if (lineHeight.isSp) (lineHeight.value * lineHeightScale).sp else lineHeight,
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StandardMotionTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = androidx.compose.material3.MaterialTheme.colorScheme,
        motionScheme = MotionScheme.standard(),
        shapes = androidx.compose.material3.MaterialTheme.shapes,
        typography = androidx.compose.material3.MaterialTheme.typography,
    ) {
        content()
    }
}

object AppSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 48.dp
}

/** Keeps poster cards around 220-280dp on tablets instead of stretching two columns edge to edge. */
fun responsiveGridColumns(windowWidth: Dp): Int =
    when {
        windowWidth < 600.dp -> 2
        windowWidth < 900.dp -> 3
        windowWidth < 1100.dp -> 4
        else -> 5
    }
