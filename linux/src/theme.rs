//! Colors, fonts and system appearance for the Linux build.
//!
//! The five palettes and their exact colors are ported from macos/Shared/Palette.swift.

use std::process::Command;
use std::sync::Arc;

use egui::{Color32, FontFamily, FontId, Stroke, TextStyle, Visuals};
use livewatcher_core::{Appearance, AppearanceMode, AppearancePalette};

#[derive(Clone, Copy, Debug)]
pub struct Theme {
    pub page: Color32,
    pub text: Color32,
    pub secondary: Color32,
    pub card: Color32,
    pub line: Color32,
    pub accent: Color32,
    pub on_accent: Color32,
}

impl Theme {
    pub fn resolve(appearance: Appearance, system_dark: bool) -> Self {
        let dark = match appearance.mode {
            AppearanceMode::System => system_dark,
            AppearanceMode::Light => false,
            AppearanceMode::Dark => true,
        };
        let (page, text, secondary, card, line, accent, on_accent) =
            match (appearance.palette, dark) {
                (AppearancePalette::Mint, true) => (
                    0x1B211E, 0xCDD6CF, 0xA3ADA6, 0x252D29, 0x39453E, 0x91AD9C, 0x18231C,
                ),
                (AppearancePalette::Mint, false) => (
                    0xEFF4E8, 0x192E25, 0x506358, 0xFAFCF7, 0xD3DECD, 0x33664D, 0xFFFFFF,
                ),
                (AppearancePalette::White, true) => (
                    0x161719, 0xF7F7F7, 0xB2B3B7, 0x232426, 0x404146, 0xE8E8EA, 0x1D1E20,
                ),
                (AppearancePalette::White, false) => (
                    0xFFFFFF, 0x1B1C1F, 0x595D64, 0xF8F9FB, 0xE0E3E8, 0x3F4652, 0xFFFFFF,
                ),
                (AppearancePalette::Black, true) => (
                    0x000000, 0xFFFFFF, 0xB5B5B5, 0x131313, 0x383838, 0xFFFFFF, 0x000000,
                ),
                (AppearancePalette::Black, false) => (
                    0xF0F0F0, 0x0B0B0B, 0x565656, 0xFAFAFA, 0xD6D6D6, 0x151515, 0xFFFFFF,
                ),
                (AppearancePalette::Claude, true) => (
                    0x211E1B, 0xFAEEE0, 0xC4B5A5, 0x302823, 0x554438, 0xF0A682, 0x291B15,
                ),
                (AppearancePalette::Claude, false) => (
                    0xF5EFE6, 0x332920, 0x6D5E52, 0xFFF9F1, 0xE2D5C8, 0xA34B30, 0xFFFFFF,
                ),
                (AppearancePalette::Winter, true) => (
                    0x1B2129, 0xCDD5DF, 0xA1ADBC, 0x252D38, 0x3A4655, 0x90A8BF, 0x19242F,
                ),
                (AppearancePalette::Winter, false) => (
                    0xECF4FC, 0x162A45, 0x4C6180, 0xF9FCFF, 0xCFDFEE, 0x2A5C8B, 0xFFFFFF,
                ),
            };
        Self {
            page: Color32::from_rgb((page >> 16) as u8, (page >> 8) as u8, page as u8),
            text: Color32::from_rgb((text >> 16) as u8, (text >> 8) as u8, text as u8),
            secondary: Color32::from_rgb(
                (secondary >> 16) as u8,
                (secondary >> 8) as u8,
                secondary as u8,
            ),
            card: Color32::from_rgb((card >> 16) as u8, (card >> 8) as u8, card as u8),
            line: Color32::from_rgb((line >> 16) as u8, (line >> 8) as u8, line as u8),
            accent: Color32::from_rgb((accent >> 16) as u8, (accent >> 8) as u8, accent as u8),
            on_accent: Color32::from_rgb(
                (on_accent >> 16) as u8,
                (on_accent >> 8) as u8,
                on_accent as u8,
            ),
        }
    }

    pub fn stroke(self) -> Stroke {
        Stroke::new(1.0, self.line)
    }

    pub fn accent_stroke(self) -> Stroke {
        Stroke::new(1.0, self.accent.gamma_multiply(0.55))
    }
}

/// Install the style for the whole UI.
pub fn apply(ctx: &egui::Context, theme: Theme, font_size: f64) {
    let base = font_size as f32;
    let dark = theme.page.r() < 128;
    let mut visuals = if dark {
        Visuals::dark()
    } else {
        Visuals::light()
    };
    visuals.panel_fill = theme.page;
    visuals.window_fill = theme.card;
    visuals.extreme_bg_color = theme.page;
    visuals.faint_bg_color = theme.card;
    visuals.hyperlink_color = theme.accent;
    visuals.selection.bg_fill = theme.accent;
    visuals.selection.stroke = Stroke::new(1.0, theme.on_accent);
    visuals.widgets.noninteractive.bg_stroke = theme.stroke();
    visuals.widgets.noninteractive.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.inactive.bg_fill = theme.card;
    visuals.widgets.inactive.weak_bg_fill = theme.card;
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.inactive.bg_stroke = theme.stroke();
    visuals.widgets.hovered.bg_fill = theme.line;
    visuals.widgets.hovered.weak_bg_fill = theme.line;
    visuals.widgets.hovered.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.5, theme.accent);
    visuals.widgets.active.bg_fill = theme.line;
    visuals.widgets.active.weak_bg_fill = theme.line;
    visuals.widgets.active.fg_stroke = Stroke::new(1.0, theme.text);
    visuals.widgets.active.bg_stroke = Stroke::new(1.0, theme.accent);

    ctx.set_visuals(visuals);
    ctx.all_styles_mut(|style| {
        style.text_styles = [
            (
                TextStyle::Small,
                FontId::proportional((base - 2.0).max(9.0)),
            ),
            (TextStyle::Body, FontId::proportional(base)),
            (TextStyle::Button, FontId::proportional(base)),
            (TextStyle::Heading, FontId::proportional(base + 5.0)),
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

const WORDMARK: &str = "live-watcher-wordmark";

pub fn wordmark(size: f32, color: Color32) -> egui::RichText {
    egui::RichText::new("Live Watcher")
        .font(FontId::new(size, FontFamily::Name(WORDMARK.into())))
        .color(color)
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

    let mut wordmark = fonts.families[&FontFamily::Proportional].clone();
    if let Some((path, index, _)) = matching_font("Georgia,serif:weight=bold:slant=italic") {
        if let Ok(bytes) = std::fs::read(path) {
            fonts.font_data.insert(
                WORDMARK.to_owned(),
                Arc::new(egui::FontData::from_blob(Arc::new(bytes), index)),
            );
            wordmark.insert(0, WORDMARK.to_owned());
        }
    }
    fonts
        .families
        .insert(FontFamily::Name(WORDMARK.into()), wordmark);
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
    use chrono::Datelike;
    format!("{}月{}日", date.month(), date.day())
}

pub fn weekday_label(weekday: chrono::Weekday) -> &'static str {
    use chrono::Weekday;
    match weekday {
        Weekday::Mon => "星期一",
        Weekday::Tue => "星期二",
        Weekday::Wed => "星期三",
        Weekday::Thu => "星期四",
        Weekday::Fri => "星期五",
        Weekday::Sat => "星期六",
        Weekday::Sun => "星期日",
    }
}

/// Paint the eight-petal aster mark from the macOS app.
pub fn paint_aster(painter: &egui::Painter, rect: egui::Rect, color: Color32) {
    let size = rect.width().min(rect.height());
    let center = rect.center();
    for index in 0..8 {
        let angle = std::f32::consts::PI * index as f32 / 4.0;
        let (sin, cos) = angle.sin_cos();
        let points = [
            (-0.086, -0.49),
            (0.086, -0.49),
            (0.086, -0.07),
            (-0.086, -0.07),
        ]
        .map(|(x, y)| {
            let x = x * size;
            let y = y * size;
            egui::pos2(center.x + x * cos + y * sin, center.y - x * sin + y * cos)
        });
        painter.add(egui::Shape::convex_polygon(
            points.to_vec(),
            color,
            egui::Stroke::NONE,
        ));
    }
    painter.circle_filled(center, size * 0.085, color);
}
