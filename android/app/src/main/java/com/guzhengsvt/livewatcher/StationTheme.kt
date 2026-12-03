package com.guzhengsvt.livewatcher

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

@Composable
internal fun useDark(appearance: Appearance): Boolean = when (appearance.mode) {
    "dark" -> true
    "light" -> false
    else -> isSystemInDarkTheme()
}

internal enum class StationPalette(val key: String, val label: String) {
    Mint("mint", "奶绿"),
    White("white", "纯白"),
    Black("black", "纯黑"),
    Claude("claude", "Claude"),
    Winter("winter", "冬季");

    val swatch: Color
        get() = when (this) {
            Mint -> rgb(0x4FA176)
            White -> Color.White
            Black -> rgb(0x1D1D1F)
            Claude -> rgb(0xD97757)
            Winter -> rgb(0x4A86C5)
        }

    companion object {
        fun fromKey(key: String): StationPalette = entries.firstOrNull { it.key == key } ?: Mint
    }
}

@Immutable
internal data class StationColors(
    val accent: Color,
    val onAccent: Color,
    val canvas: Color,
    val raised: Color,
    val control: Color,
    val hairline: Color,
    val divider: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color,
    val live: Color,
    val warning: Color,
    val destructive: Color,
    val isDark: Boolean,
)

internal val LocalStationColors = staticCompositionLocalOf { stationColors(StationPalette.Mint, dark = false) }

private fun rgb(hex: Int) = Color(hex or 0xFF000000.toInt())

internal fun stationColors(palette: StationPalette, dark: Boolean): StationColors {
    val accent = when (palette) {
        StationPalette.Mint -> rgb(if (dark) 0x6CC495 else 0x2E7D57)
        StationPalette.White -> rgb(if (dark) 0x0A84FF else 0x007AFF)
        StationPalette.Black -> rgb(if (dark) 0x8E8E93 else 0x1D1D1F)
        StationPalette.Claude -> rgb(if (dark) 0xE38B68 else 0xBF5A36)
        StationPalette.Winter -> rgb(if (dark) 0x7DB0E6 else 0x2E6CAD)
    }
    val onAccent = when {
        dark && palette == StationPalette.Mint -> rgb(0x0D2016)
        dark && palette == StationPalette.Claude -> rgb(0x261108)
        dark && palette == StationPalette.Winter -> rgb(0x0D1B2A)
        else -> Color.White
    }
    val canvas = when (palette) {
        StationPalette.Mint -> rgb(if (dark) 0x1C211E else 0xF3F7F1)
        StationPalette.White -> rgb(if (dark) 0x141416 else 0xFFFFFF)
        StationPalette.Black -> rgb(if (dark) 0x000000 else 0xF5F5F7)
        StationPalette.Claude -> rgb(if (dark) 0x23201D else 0xF8F5EF)
        StationPalette.Winter -> rgb(if (dark) 0x1B1F26 else 0xF2F6FB)
    }
    val raised = if (dark) {
        when (palette) {
            StationPalette.White -> rgb(0x202024)
            StationPalette.Black -> rgb(0x161618)
            else -> lerp(canvas, Color.White, 0.075f)
        }
    } else {
        if (palette == StationPalette.White) rgb(0xF5F5F7) else Color.White
    }
    val primaryText = rgb(if (dark) 0xF5F5F7 else 0x1C1C1E)
    val secondaryText = rgb(if (dark) 0x98989D else 0x6C6C70)
    val tertiaryText = rgb(if (dark) 0x636366 else 0x8E8E93)
    val hairline = if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val divider = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
    val control = if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.055f)
    val live = rgb(if (dark) 0xFF453A else 0xFF3B30)
    val warning = rgb(if (dark) 0xFF9F0A else 0xFF9500)
    return StationColors(
        accent = accent,
        onAccent = onAccent,
        canvas = canvas,
        raised = raised,
        control = control,
        hairline = hairline,
        divider = divider,
        primaryText = primaryText,
        secondaryText = secondaryText,
        tertiaryText = tertiaryText,
        live = live,
        warning = warning,
        destructive = live,
        isDark = dark,
    )
}

internal fun scheduleSourceColor(sourceId: String, dark: Boolean): Color {
    val lightColors = intArrayOf(
        0x007AFF, // Blue
        0xAF52DE, // Purple
        0xFF2D55, // Pink
        0xFF9500, // Orange
        0x30B0C7, // Teal
        0x34C759, // Green
        0x5856D6, // Indigo
        0x32ADE6, // Cyan
        0xA2845E, // Brown
        0x00C7BE, // Mint
    )
    val darkColors = intArrayOf(
        0x0A84FF,
        0xBF5AF2,
        0xFF375F,
        0xFF9F0A,
        0x40CBE0,
        0x30D158,
        0x5E5CE6,
        0x64D2FF,
        0xAC8E68,
        0x63E6E2,
    )
    var hash = 5381u
    for (byte in sourceId.encodeToByteArray()) {
        hash = hash * 33u + (byte.toUInt() and 0xFFu)
    }
    val index = (hash % lightColors.size.toUInt()).toInt()
    return rgb(if (dark) darkColors[index] else lightColors[index])
}

@Composable
internal fun StationTheme(dark: Boolean, palette: String, content: @Composable () -> Unit) {
    val paletteEnum = StationPalette.fromKey(palette)
    val sc = stationColors(paletteEnum, dark)
    val solidControl = lerp(sc.raised, sc.primaryText, if (dark) 0.12f else 0.07f)
    val solidHighest = lerp(sc.raised, sc.primaryText, if (dark) 0.18f else 0.12f)
    val solidLine = lerp(sc.raised, sc.primaryText, if (dark) 0.14f else 0.09f)
    val disabledBg = lerp(sc.raised, sc.primaryText, if (dark) 0.08f else 0.05f)
    val disabledFg = sc.tertiaryText
    val colors = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = sc.accent,
        primaryVariant = sc.accent,
        onPrimary = sc.onAccent,
        onPrimaryVariant = sc.onAccent,
        primaryContainer = sc.accent,
        onPrimaryContainer = sc.onAccent,
        disabledPrimary = disabledBg,
        disabledOnPrimary = disabledFg,
        disabledPrimaryButton = disabledBg,
        disabledOnPrimaryButton = disabledFg,
        disabledPrimarySlider = solidHighest,
        secondary = solidHighest,
        onSecondary = sc.primaryText,
        secondaryVariant = solidControl,
        onSecondaryVariant = sc.primaryText,
        disabledSecondary = disabledBg,
        disabledOnSecondary = disabledFg,
        disabledSecondaryVariant = disabledBg,
        disabledOnSecondaryVariant = disabledFg,
        secondaryContainer = solidControl,
        onSecondaryContainer = sc.secondaryText,
        secondaryContainerVariant = solidHighest,
        onSecondaryContainerVariant = sc.secondaryText,
        tertiaryContainer = lerp(sc.raised, sc.accent, 0.12f),
        onTertiaryContainer = sc.accent,
        tertiaryContainerVariant = lerp(sc.raised, sc.accent, 0.08f),
        background = sc.canvas,
        onBackground = sc.primaryText,
        onBackgroundVariant = sc.secondaryText,
        surface = sc.raised,
        onSurface = sc.primaryText,
        surfaceVariant = solidControl,
        onSurfaceSecondary = sc.secondaryText,
        onSurfaceVariantSummary = sc.secondaryText,
        onSurfaceVariantActions = sc.secondaryText,
        disabledOnSurface = disabledFg,
        surfaceContainer = sc.raised,
        onSurfaceContainer = sc.primaryText,
        onSurfaceContainerVariant = sc.secondaryText,
        surfaceContainerHigh = solidControl,
        onSurfaceContainerHigh = sc.secondaryText,
        surfaceContainerHighest = solidHighest,
        onSurfaceContainerHighest = sc.primaryText,
        outline = solidLine,
        dividerLine = sc.divider,
        sliderBackground = solidHighest,
        sliderKeyPoint = sc.secondaryText.copy(alpha = 0.35f),
        sliderKeyPointForeground = sc.onAccent,
        error = sc.destructive,
        onError = Color.White,
        errorContainer = lerp(sc.raised, sc.destructive, 0.14f),
        onErrorContainer = sc.destructive,
    )
    MiuixTheme(colors = colors) {
        CompositionLocalProvider(
            LocalStationColors provides sc,
            LocalContentColor provides sc.primaryText,
            content = content,
        )
    }
}
