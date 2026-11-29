//! Small shared egui helpers.

use egui::{Color32, Response, RichText, Sense, Ui};

use crate::theme::Theme;

/// Stable id for a modal window. egui 0.37 deprecates Id::new in favour of
/// salt-based ids, but modals need a stable, string-derived id.
#[allow(deprecated)]
pub fn modal_id(name: &'static str) -> egui::Id {
    egui::Id::new(name)
}

pub fn accent_button(ui: &mut Ui, text: &str, theme: &Theme) -> Response {
    let size = ui.style().text_styles[&egui::TextStyle::Button].size;
    ui.add(
        egui::Button::new(RichText::new(text).size(size).color(theme.on_accent))
            .fill(theme.accent)
            .stroke(egui::Stroke::NONE)
            .corner_radius(egui::CornerRadius::same(7))
            .min_size(egui::vec2(0.0, 30.0)),
    )
}

pub fn ghost_button(ui: &mut Ui, text: &str, theme: &Theme) -> Response {
    let size = ui.style().text_styles[&egui::TextStyle::Button].size;
    ui.add(
        egui::Button::new(RichText::new(text).size(size).color(theme.text))
            .fill(theme.card)
            .stroke(theme.stroke())
            .corner_radius(egui::CornerRadius::same(7))
            .min_size(egui::vec2(0.0, 30.0)),
    )
}

pub fn flat_button(ui: &mut Ui, text: &str, color: Color32, size: f32) -> Response {
    ui.add(
        egui::Button::new(RichText::new(text).size(size).color(color))
            .frame(false)
            .min_size(egui::vec2(0.0, 28.0)),
    )
}

pub fn muted_label(ui: &mut Ui, text: &str, theme: &Theme, size: f32) {
    ui.add(egui::Label::new(RichText::new(text).size(size).color(theme.secondary)).wrap());
}

pub fn section_title(ui: &mut Ui, text: &str, theme: &Theme, size: f32) {
    ui.label(RichText::new(text).size(size).strong().color(theme.text));
}

pub fn fitted_text(
    ui: &Ui,
    text: RichText,
    width: f32,
    rows: usize,
) -> std::sync::Arc<egui::Galley> {
    let mut job = std::sync::Arc::unwrap_or_clone(egui::WidgetText::from(text).into_layout_job(
        ui.style(),
        egui::FontSelection::Default,
        egui::Align::Min,
    ));
    job.wrap.max_width = width.max(1.0);
    job.wrap.max_rows = rows;
    ui.fonts_mut(|fonts| fonts.layout_job(job))
}

/// Wrap within this vertical region and elide text beyond the allotted rows.
pub fn limited_label(ui: &mut Ui, text: RichText, rows: usize, reserve: bool) -> Response {
    let galley = fitted_text(ui, text, ui.available_width(), rows);
    if reserve {
        let font = galley
            .job
            .sections
            .first()
            .map(|section| section.format.font_id.clone())
            .unwrap_or_else(|| egui::TextStyle::Body.resolve(ui.style()));
        let height = ui.fonts_mut(|fonts| fonts.row_height(&font)) * rows as f32;
        ui.allocate_ui_with_layout(
            egui::vec2(ui.available_width(), height),
            egui::Layout::top_down(egui::Align::Min),
            |ui| {
                ui.set_min_height(height);
                ui.add(egui::Label::new(galley).selectable(false))
            },
        )
        .inner
    } else {
        ui.add(egui::Label::new(galley).selectable(false))
    }
}

pub fn hairline(ui: &mut Ui, theme: &Theme) {
    let (rect, _) = ui.allocate_exact_size(egui::vec2(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, 0.0, theme.line);
}

pub fn empty_state(ui: &mut Ui, theme: &Theme, title: &str, detail: &str, size: f32) {
    ui.vertical_centered(|ui| {
        ui.add_space(36.0);
        let (rect, _) = ui.allocate_exact_size(egui::vec2(54.0, 54.0), Sense::hover());
        ui.painter().circle_filled(rect.center(), 27.0, theme.card);
        ui.painter()
            .circle_stroke(rect.center(), 11.0, theme.accent_stroke());
        ui.painter().circle_filled(rect.center(), 4.0, theme.accent);
        ui.add_space(10.0);
        ui.label(
            RichText::new(title)
                .size(size + 2.0)
                .strong()
                .color(theme.text),
        );
        ui.add_space(4.0);
        muted_label(ui, detail, theme, size);
        ui.add_space(10.0);
    });
}
