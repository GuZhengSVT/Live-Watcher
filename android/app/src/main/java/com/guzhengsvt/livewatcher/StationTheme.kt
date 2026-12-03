package com.guzhengsvt.livewatcher

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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

// Keep the seven base colors in step with macos/Shared/Palette.swift.
private data class Palette(
    val page: Int, val text: Int, val secondary: Int, val card: Int, val line: Int, val accent: Int, val onAccent: Int,
)

private fun palette(name: String, dark: Boolean): Palette = when (name) {
    "white" -> if (dark) Palette(0x161719, 0xF7F7F7, 0xB2B3B7, 0x232426, 0x404146, 0xE8E8EA, 0x1D1E20)
        else Palette(0xFFFFFF, 0x1B1C1F, 0x595D64, 0xF8F9FB, 0xE0E3E8, 0x3F4652, 0xFFFFFF)
    "black" -> if (dark) Palette(0x000000, 0xFFFFFF, 0xB5B5B5, 0x131313, 0x383838, 0xFFFFFF, 0x000000)
        else Palette(0xF0F0F0, 0x0B0B0B, 0x565656, 0xFAFAFA, 0xD6D6D6, 0x151515, 0xFFFFFF)
    "claude" -> if (dark) Palette(0x211E1B, 0xFAEEE0, 0xC4B5A5, 0x302823, 0x554438, 0xF0A682, 0x291B15)
        else Palette(0xF5EFE6, 0x332920, 0x6D5E52, 0xFFF9F1, 0xE2D5C8, 0xA34B30, 0xFFFFFF)
    "winter" -> if (dark) Palette(0x1B2129, 0xCDD5DF, 0xA1ADBC, 0x252D38, 0x3A4655, 0x90A8BF, 0x19242F)
        else Palette(0xECF4FC, 0x162A45, 0x4C6180, 0xF9FCFF, 0xCFDFEE, 0x2A5C8B, 0xFFFFFF)
    else -> if (dark) Palette(0x1B211E, 0xCDD6CF, 0xA3ADA6, 0x252D29, 0x39453E, 0x91AD9C, 0x18231C)
        else Palette(0xEFF4E8, 0x192E25, 0x506358, 0xFAFCF7, 0xD3DECD, 0x33664D, 0xFFFFFF)
}

private fun rgb(hex: Int) = Color(hex or 0xFF000000.toInt())

@Composable
internal fun StationTheme(dark: Boolean, palette: String, content: @Composable () -> Unit) {
    val theme = palette(palette, dark)
    val page = rgb(theme.page)
    val text = rgb(theme.text)
    val muted = rgb(theme.secondary)
    val card = rgb(theme.card)
    val line = rgb(theme.line)
    val accent = rgb(theme.accent)
    val onAccent = rgb(theme.onAccent)
    val control = lerp(card, line, .57f)
    val disabledText = lerp(muted, card, .34f)
    val colors = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, primaryVariant = accent, onPrimary = onAccent, onPrimaryVariant = onAccent,
        primaryContainer = accent, onPrimaryContainer = onAccent,
        disabledPrimary = control, disabledOnPrimary = disabledText, disabledPrimaryButton = control,
        disabledOnPrimaryButton = disabledText, disabledPrimarySlider = line,
        secondary = line, onSecondary = card, secondaryVariant = control, onSecondaryVariant = text,
        disabledSecondary = control, disabledOnSecondary = line,
        disabledSecondaryVariant = control, disabledOnSecondaryVariant = disabledText,
        secondaryContainer = control, onSecondaryContainer = muted,
        secondaryContainerVariant = line, onSecondaryContainerVariant = muted,
        tertiaryContainer = lerp(card, accent, .13f), onTertiaryContainer = accent,
        tertiaryContainerVariant = lerp(card, accent, .09f),
        background = page, onBackground = text, onBackgroundVariant = muted,
        surface = card, onSurface = text, surfaceVariant = control, onSurfaceSecondary = muted,
        onSurfaceVariantSummary = muted, onSurfaceVariantActions = muted, disabledOnSurface = disabledText,
        surfaceContainer = card, onSurfaceContainer = text, onSurfaceContainerVariant = muted,
        surfaceContainerHigh = control, onSurfaceContainerHigh = muted,
        surfaceContainerHighest = line, onSurfaceContainerHighest = text,
        outline = line, dividerLine = line,
        sliderBackground = line, sliderKeyPoint = muted.copy(alpha = .35f), sliderKeyPointForeground = onAccent,
    )
    MiuixTheme(colors = colors) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}
