//! Colors, typography, fonts and system appearance for the Linux build.
//!
//! The five palettes, type ramp, and calendar colors are ported from
//! macos/Shared/Palette.swift and android/.../StationTheme.kt.

use std::process::Command;
use std::sync::Arc;

use chrono::{Datelike, Weekday};
use egui::{Color32, CornerRadius, FontFamily, FontId, Stroke, TextStyle, Visuals};
use livewatcher_core::{Appearance, AppearanceMode, AppearancePalette, Week};

/// Text styles following the user's base font size (offsets match macOS ScaledStyle).
#[derive(Clone, Copy, Debug)]
pub enum ScaledStyle {
    LargeTitle,
    Title,
    Title2,
    Title3,
    Headline,
    Body,
    Callout,
    Subheadline,
    Footnote,
}

impl ScaledStyle {
    pub fn size(self, base: f32) -> f32 {
        let offset = match self {
            Self::LargeTitle => 13.0,
            Self::Title => 8.0,
            Self::Title2 => 4.0,
            Self::Title3 => 2.0,
            Self::Headline | Self::Body => 0.0,
            Self::Callout => -1.0,
            Self::Subheadline => -2.0,
            Self::Footnote => -3.0,
        };
        (base + offset).max(9.0)
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Theme {
    pub dark: bool,
    pub accent: Color32,
    pub on_accent: Color32,
    pub canvas: Color32,
    pub sidebar: Color32,
    pub sidebar_selected: Color32,
    pub raised: Color32,
    pub control: Color32,
    pub hairline: Color32,
    pub divider: Color32,
    pub text: Color32,
    pub secondary: Color32,
    pub tertiary: Color32,
    pub live: Color32,
    pub warning: Color32,
    pub destructive: Color32,
}

pub const fn rgb(hex: u32) -> Color32 {
    Color32::from_rgb(
        ((hex >> 16) & 0xFF) as u8,
        ((hex >> 8) & 0xFF) as u8,
        (hex & 0xFF) as u8,
    )
}

pub fn lerp_color(a: Color32, b: Color32, t: f32) -> Color32 {
    let t = t.clamp(0.0, 1.0);
    let inv = 1.0 - t;
    let mix = |ca: u8, cb: u8| -> u8 { (ca as f32 * inv + cb as f32 * t).round() as u8 };
    Color32::from_rgba_unmultiplied(
        mix(a.r(), b.r()),
        mix(a.g(), b.g()),
        mix(a.b(), b.b()),
        mix(a.a(), b.a()),
    )
}

pub fn palette_swatch(palette: AppearancePalette) -> Color32 {
    match palette {
        AppearancePalette::Mint => rgb(0x4FA176),
        AppearancePalette::White => Color32::WHITE,
        AppearancePalette::Black => rgb(0x1D1D1F),
        AppearancePalette::Claude => rgb(0xD97757),
        AppearancePalette::Winter => rgb(0x4A86C5),
    }
}

pub fn schedule_source_color(source_id: &str, dark: bool) -> Color32 {
    const LIGHT: [u32; 10] = [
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
    ];
    const DARK: [u32; 10] = [
        0x0A84FF, 0xBF5AF2, 0xFF375F, 0xFF9F0A, 0x40CBE0, 0x30D158, 0x5E5CE6, 0x64D2FF, 0xAC8E68,
        0x63E6E2,
    ];
    let mut hash: u32 = 5381;
    for &byte in source_id.as_bytes() {
        hash = hash.wrapping_mul(33).wrapping_add(byte as u32);
    }
    let index = (hash as usize) % LIGHT.len();
    rgb(if dark { DARK[index] } else { LIGHT[index] })
}

impl Theme {
    pub fn resolve(appearance: Appearance, system_dark: bool) -> Self {
        let dark = match appearance.mode {
            AppearanceMode::System => system_dark,
            AppearanceMode::Light => false,
            AppearanceMode::Dark => true,
        };
        let accent = match (appearance.palette, dark) {
            (AppearancePalette::Mint, true) => rgb(0x6CC495),
            (AppearancePalette::Mint, false) => rgb(0x2E7D57),
            (AppearancePalette::White, true) => rgb(0x0A84FF),
            (AppearancePalette::White, false) => rgb(0x007AFF),
            (AppearancePalette::Black, true) => rgb(0x8E8E93),
            (AppearancePalette::Black, false) => rgb(0x1D1D1F),
            (AppearancePalette::Claude, true) => rgb(0xE38B68),
            (AppearancePalette::Claude, false) => rgb(0xBF5A36),
            (AppearancePalette::Winter, true) => rgb(0x7DB0E6),
            (AppearancePalette::Winter, false) => rgb(0x2E6CAD),
        };
        let on_accent = match (appearance.palette, dark) {
            (AppearancePalette::Mint, true) => rgb(0x0D2016),
            (AppearancePalette::Claude, true) => rgb(0x261108),
            (AppearancePalette::Winter, true) => rgb(0x0D1B2A),
            _ => Color32::WHITE,
        };
        let canvas = match (appearance.palette, dark) {
            (AppearancePalette::Mint, true) => rgb(0x1C211E),
            (AppearancePalette::Mint, false) => rgb(0xF3F7F1),
            (AppearancePalette::White, true) => rgb(0x141416),
            (AppearancePalette::White, false) => Color32::WHITE,
            (AppearancePalette::Black, true) => rgb(0x000000),
            (AppearancePalette::Black, false) => rgb(0xF5F5F7),
            (AppearancePalette::Claude, true) => rgb(0x23201D),
            (AppearancePalette::Claude, false) => rgb(0xF8F5EF),
            (AppearancePalette::Winter, true) => rgb(0x1B1F26),
            (AppearancePalette::Winter, false) => rgb(0xF2F6FB),
        };
        let raised = if dark {
            match appearance.palette {
                AppearancePalette::White => rgb(0x202024),
                AppearancePalette::Black => rgb(0x161618),
                _ => lerp_color(canvas, Color32::WHITE, 0.075),
            }
        } else if appearance.palette == AppearancePalette::White {
            rgb(0xF5F5F7)
        } else {
            Color32::WHITE
        };
        let sidebar = if dark {
            match appearance.palette {
                AppearancePalette::Black => rgb(0x0D0D0F),
                _ => lerp_color(canvas, Color32::WHITE, 0.04),
            }
        } else if appearance.palette == AppearancePalette::White {
            rgb(0xF5F5F7)
        } else {
            lerp_color(canvas, rgb(0xE8E8EC), 0.35)
        };
        let sidebar_selected = if dark {
            lerp_color(sidebar, Color32::WHITE, 0.11)
        } else {
            lerp_color(sidebar, Color32::BLACK, 0.07)
        };
        let control = if dark {
            lerp_color(canvas, Color32::WHITE, 0.09)
        } else {
            lerp_color(canvas, Color32::BLACK, 0.055)
        };
        let hairline = if dark {
            Color32::from_white_alpha(31)
        } else {
            Color32::from_black_alpha(20)
        };
        let divider = if dark {
            Color32::from_white_alpha(26)
        } else {
            Color32::from_black_alpha(18)
        };
        let text = rgb(if dark { 0xF5F5F7 } else { 0x1C1C1E });
        let secondary = rgb(if dark { 0x98989D } else { 0x6C6C70 });
        let tertiary = rgb(if dark { 0x636366 } else { 0x8E8E93 });
        let live = rgb(if dark { 0xFF453A } else { 0xFF3B30 });
        let warning = rgb(if dark { 0xFF9F0A } else { 0xFF9500 });

        Self {
            dark,
            accent,
            on_accent,
            canvas,
            sidebar,
            sidebar_selected,
            raised,
            control,
            hairline,
            divider,
            text,
            secondary,
            tertiary,
            live,
            warning,
            destructive: live,
        }
    }
}

/// Install the style for the whole UI.
pub fn apply(ctx: &egui::Context, theme: Theme, font_size: f64) {
    let base = font_size as f32;
    let mut visuals = if theme.dark {
        Visuals::dark()
    } else {
        Visuals::light()
    };
    let hover_bg = if theme.dark {
        lerp_color(theme.raised, Color32::WHITE, 0.12)
    } else {
        lerp_color(theme.raised, Color32::BLACK, 0.06)
    };
    let active_bg = if theme.dark {
        lerp_color(theme.raised, Color32::WHITE, 0.18)
    } else {
        lerp_color(theme.raised, Color32::BLACK, 0.10)
    };
    visuals.panel_fill = theme.canvas;
    visuals.window_fill = theme.raised;
    visuals.extreme_bg_color = theme.raised;
    visuals.faint_bg_color = theme.control;
    visuals.hyperlink_color = theme.accent;
    visuals.selection.bg_fill = theme.accent;
    visuals.selection.stroke = Stroke::new(1.0, theme.on_accent);
    visuals.window_stroke = Stroke::new(1.0, theme.hairline);
    visuals.window_corner_radius = CornerRadius::same(12);
    visuals.menu_corner_radius = CornerRadius::same(9);

    visuals.widgets.noninteractive.bg_fill = theme.raised;
    visuals.widgets.noninteractive.weak_bg_fill = theme.control;
    visuals.widgets.noninteractive.bg_stroke = Stroke::new(0.75, theme.hairline);
    visuals.widgets.noninteractive.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.noninteractive.corner_radius = CornerRadius::same(8);

    visuals.widgets.inactive.bg_fill = theme.control;
    visuals.widgets.inactive.weak_bg_fill = theme.control;
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.inactive.bg_stroke = Stroke::new(0.75, theme.hairline);
    visuals.widgets.inactive.corner_radius = CornerRadius::same(8);

    visuals.widgets.hovered.bg_fill = hover_bg;
    visuals.widgets.hovered.weak_bg_fill = hover_bg;
    visuals.widgets.hovered.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0, theme.accent.gamma_multiply(0.7));
    visuals.widgets.hovered.corner_radius = CornerRadius::same(8);

    visuals.widgets.active.bg_fill = active_bg;
    visuals.widgets.active.weak_bg_fill = active_bg;
    visuals.widgets.active.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.active.bg_stroke = Stroke::new(1.0, theme.accent);
    visuals.widgets.active.corner_radius = CornerRadius::same(8);

    ctx.set_visuals(visuals);
    ctx.all_styles_mut(|style| {
        style.text_styles = [
            (
                TextStyle::Small,
                FontId::proportional(ScaledStyle::Subheadline.size(base)),
            ),
            (
                TextStyle::Body,
                FontId::proportional(ScaledStyle::Body.size(base)),
            ),
            (
                TextStyle::Button,
                FontId::proportional(ScaledStyle::Body.size(base)),
            ),
            (
                TextStyle::Heading,
                FontId::proportional(ScaledStyle::Title2.size(base)),
            ),
            (TextStyle::Monospace, FontId::monospace(base)),
        ]
        .into();
        style.spacing.item_spacing = egui::vec2(8.0, 8.0);
        style.spacing.button_padding = egui::vec2(10.0, 6.0);
        style.spacing.interact_size.y = 26.0;
    });
}

fn matching_font(pattern: &str) -> Option<(String, u32, String)> {
    let output = Command::new("fc-match")
        .args(["-f", "%{file}\n%{index}\n%{lang}", pattern])
        .output()
        .ok()?;
    if !output.status.success() {
        return None;
    }
    let result = String::from_utf8(output.stdout).ok()?;
    let mut lines = result.lines();
    let path = lines.next()?.to_owned();
    // Fontconfig may encode a named instance in the high bits of the index.
    let index = lines.next()?.parse::<u32>().ok()? & 0xffff;
    Some((path, index, lines.next().unwrap_or_default().to_owned()))
}

fn cjk_font() -> Option<(String, u32)> {
    let (path, index, languages) = matching_font("sans-serif:lang=zh-cn:charset=4e2d")?;
    let has_cjk = languages.split('|').any(|lang| lang.starts_with("zh-"));
    (has_cjk && std::path::Path::new(&path).is_file()).then_some((path, index))
}

/// The selected readable CJK font on this machine.
pub fn detect_cjk_font() -> Option<String> {
    let (path, _) = cjk_font()?;
    std::fs::File::open(&path).ok()?;
    Some(path)
}

pub fn install_fonts(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    if let Some((path, index)) = cjk_font() {
        if let Ok(bytes) = std::fs::read(path) {
            let name = "live-watcher-cjk".to_owned();
            fonts.font_data.insert(
                name.clone(),
                Arc::new(egui::FontData::from_blob(Arc::new(bytes), index)),
            );
            for family in [FontFamily::Proportional, FontFamily::Monospace] {
                fonts.families.entry(family).or_default().push(name.clone());
            }
        }
    }
    ctx.set_fonts(fonts);
}

fn command_contains(program: &str, args: &[&str], needle: &str) -> bool {
    Command::new(program)
        .args(args)
        .output()
        .ok()
        .filter(|output| output.status.success())
        .map(|output| {
            String::from_utf8_lossy(&output.stdout)
                .to_lowercase()
                .contains(needle)
        })
        .unwrap_or(false)
}

/// Best-effort detection of the desktop's dark preference.
pub fn system_prefers_dark() -> bool {
    if std::env::var("LIVE_WATCHER_FORCE_DARK").is_ok() {
        return true;
    }
    if let Ok(theme) = std::env::var("GTK_THEME") {
        if theme.to_lowercase().contains("dark") {
            return true;
        }
    }
    if command_contains(
        "gsettings",
        ["get", "org.gnome.desktop.interface", "color-scheme"].as_slice(),
        "dark",
    ) {
        return true;
    }
    if command_contains(
        "gsettings",
        ["get", "org.gnome.desktop.interface", "gtk-theme"].as_slice(),
        "dark",
    ) {
        return true;
    }
    for program in ["kreadconfig6", "kreadconfig5"] {
        if command_contains(
            program,
            &["--group", "General", "--key", "ColorScheme"],
            "dark",
        ) {
            return true;
        }
    }
    false
}

/// Chinese month/day label used by the timeline ("11月16日").
pub fn month_day_label(date: chrono::NaiveDate) -> String {
    format!("{}月{}日", date.month(), date.day())
}

pub fn short_weekday_label(weekday: Weekday) -> &'static str {
    match weekday {
        Weekday::Mon => "周一",
        Weekday::Tue => "周二",
        Weekday::Wed => "周三",
        Weekday::Thu => "周四",
        Weekday::Fri => "周五",
        Weekday::Sat => "周六",
        Weekday::Sun => "周日",
    }
}

pub fn format_week_range(week: &Week) -> String {
    let start = week.local_start().date_naive();
    let end = week.local_end_inclusive().date_naive();
    if start.month() == end.month() {
        format!("{}月{}日 – {}日", start.month(), start.day(), end.day())
    } else {
        format!(
            "{}月{}日 – {}月{}日",
            start.month(),
            start.day(),
            end.month(),
            end.day()
        )
    }
}

pub fn format_week_caption(week: &Week, is_current: bool) -> String {
    let start = week.local_start().date_naive();
    let mut caption = format!("{}年 · 第 {} 周", start.year(), start.iso_week().week());
    if is_current {
        caption.push_str(" · 本周");
    }
    caption
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_all_palettes_in_light_and_dark() {
        for palette in AppearancePalette::ALL {
            for mode in [AppearanceMode::Light, AppearanceMode::Dark] {
                let theme = Theme::resolve(
                    Appearance {
                        font_size: 14.0,
                        mode,
                        palette,
                    },
                    false,
                );
                assert_eq!(theme.dark, mode == AppearanceMode::Dark);
                assert_ne!(theme.text, theme.canvas);
                assert_ne!(theme.accent, theme.on_accent);
            }
        }
        assert_eq!(
            Theme::resolve(
                Appearance {
                    font_size: 14.0,
                    mode: AppearanceMode::System,
                    palette: AppearancePalette::Mint,
                },
                true,
            )
            .dark,
            true
        );
    }

    #[test]
    fn schedule_source_color_is_deterministic() {
        let a = schedule_source_color("channel:12345", false);
        let b = schedule_source_color("channel:12345", false);
        assert_eq!(a, b);
        let dark = schedule_source_color("channel:12345", true);
        assert_ne!(a, dark);
    }
}
