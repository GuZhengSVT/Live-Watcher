//! Shared UI primitives, badges, avatars, previews, and context menus (1.0.5).

use egui::{
    pos2, vec2, Color32, CornerRadius, FontId, Frame, Margin, Pos2, Rect, Response, RichText,
    Sense, Stroke, Ui,
};
use livewatcher_core::{Channel, Room};

use crate::images::{self, ImageCache};
use crate::theme::{self, ScaledStyle, Theme};
use crate::ui::icons::{paint_icon, Icon};

/// Actions emitted by channel cards, sidebar rows, context menus, and the detail view.
#[derive(Clone, Debug)]
pub enum ChannelAction {
    OpenUrl(String),
    ShowDetail(i64),
    Schedule(i64),
    ImportSchedule(i64),
    Rules(i64),
    ToggleAlerts(i64),
    Remove(i64),
}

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
            .stroke(Stroke::NONE)
            .corner_radius(CornerRadius::same(8))
            .min_size(vec2(0.0, 30.0)),
    )
}

pub fn secondary_button(ui: &mut Ui, text: &str, theme: &Theme) -> Response {
    let size = ui.style().text_styles[&egui::TextStyle::Button].size;
    ui.add(
        egui::Button::new(RichText::new(text).size(size).color(theme.text))
            .fill(theme.control)
            .stroke(Stroke::new(0.5, theme.hairline))
            .corner_radius(CornerRadius::same(8))
            .min_size(vec2(0.0, 30.0)),
    )
}

pub fn destructive_button(ui: &mut Ui, text: &str, theme: &Theme) -> Response {
    let size = ui.style().text_styles[&egui::TextStyle::Button].size;
    ui.add(
        egui::Button::new(RichText::new(text).size(size).color(Color32::WHITE))
            .fill(theme.destructive)
            .stroke(Stroke::NONE)
            .corner_radius(CornerRadius::same(8))
            .min_size(vec2(0.0, 30.0)),
    )
}

pub fn action_pill_button(
    ui: &mut Ui,
    icon: Icon,
    text: &str,
    primary: bool,
    theme: &Theme,
) -> Response {
    let size = ui.style().text_styles[&egui::TextStyle::Button].size;
    let fg = if primary { theme.on_accent } else { theme.text };
    let fill = if primary { theme.accent } else { theme.control };
    let stroke = if primary {
        Stroke::NONE
    } else {
        Stroke::new(0.5, theme.hairline)
    };
    let galley = ui.painter().layout_no_wrap(
        text.to_owned(),
        FontId::proportional(size),
        fg,
    );
    let pad = vec2(12.0, 6.0);
    let icon_s = 13.0;
    let gap = 6.0;
    let w = pad.x * 2.0 + icon_s + gap + galley.size().x;
    let h = (pad.y * 2.0 + galley.size().y.max(icon_s)).max(30.0);
    let (rect, response) = ui.allocate_exact_size(vec2(w, h), Sense::click());
    let bg = if response.hovered() {
        if primary {
            theme::lerp_color(fill, Color32::WHITE, 0.08)
        } else {
            ui.visuals().widgets.hovered.bg_fill
        }
    } else {
        fill
    };
    ui.painter().rect_filled(rect, CornerRadius::same(8), bg);
    if stroke != Stroke::NONE {
        ui.painter()
            .rect_stroke(rect, CornerRadius::same(8), stroke, egui::StrokeKind::Inside);
    }
    let icon_rect = Rect::from_center_size(
        pos2(rect.left() + pad.x + icon_s * 0.5, rect.center().y),
        vec2(icon_s, icon_s),
    );
    paint_icon(ui.painter(), icon_rect, icon, fg);
    ui.painter().galley(
        pos2(
            rect.left() + pad.x + icon_s + gap,
            rect.center().y - galley.size().y * 0.5,
        ),
        galley,
        fg,
    );
    response.on_hover_cursor(egui::CursorIcon::PointingHand)
}

pub fn grouped_box(ui: &mut Ui, theme: &Theme, content: impl FnOnce(&mut Ui)) {
    Frame::NONE
        .fill(theme.raised)
        .stroke(Stroke::new(0.5, theme.hairline))
        .corner_radius(CornerRadius::same(10))
        .inner_margin(Margin::symmetric(14, 12))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.spacing_mut().item_spacing.y = 9.0;
            content(ui);
        });
}

pub fn toggle_switch(ui: &mut Ui, value: &mut bool, theme: &Theme, enabled: bool) -> Response {
    let size = vec2(38.0, 22.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, mut response) = ui.allocate_exact_size(size, sense);
    if enabled && response.clicked() {
        *value = !*value;
        response.mark_changed();
    }
    let anim = ui.ctx().animate_bool_responsive(response.id, *value);
    let off_fill = if theme.dark {
        Color32::from_white_alpha(46)
    } else {
        Color32::from_black_alpha(36)
    };
    let mut track = theme::lerp_color(off_fill, theme.accent, anim);
    if !enabled {
        track = track.gamma_multiply(0.5);
    }
    let radius = size.y * 0.5;
    ui.painter().rect_filled(rect, radius, track);

    let knob_r = radius - 2.5;
    let x_left = rect.left() + radius;
    let x_right = rect.right() - radius;
    let knob_center = pos2(x_left + (x_right - x_left) * anim, rect.center().y);
    let knob_color = if enabled {
        Color32::WHITE
    } else {
        Color32::from_white_alpha(200)
    };
    ui.painter().circle_filled(knob_center, knob_r, knob_color);
    if enabled {
        response = response.on_hover_cursor(egui::CursorIcon::PointingHand);
    }
    response
}

pub fn segmented_control<T: Copy + PartialEq>(
    ui: &mut Ui,
    items: &[(T, &str)],
    current: &mut T,
    theme: &Theme,
    font: f32,
) -> bool {
    let mut changed = false;
    Frame::NONE
        .fill(theme.control)
        .corner_radius(CornerRadius::same(8))
        .inner_margin(Margin::same(3))
        .show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 2.0;
                for &(value, label) in items {
                    let selected = *current == value;
                    let fill = if selected {
                        if theme.dark {
                            theme::lerp_color(theme.raised, Color32::WHITE, 0.14)
                        } else {
                            Color32::WHITE
                        }
                    } else {
                        Color32::TRANSPARENT
                    };
                    let text_color = if selected { theme.text } else { theme.secondary };
                    let text = RichText::new(label)
                        .size(font)
                        .color(text_color);
                    let text = if selected { text.strong() } else { text };
                    let btn = egui::Button::new(text)
                        .fill(fill)
                        .stroke(Stroke::NONE)
                        .corner_radius(CornerRadius::same(6))
                        .min_size(vec2(0.0, 24.0));
                    if ui.add(btn).clicked() && !selected {
                        *current = value;
                        changed = true;
                    }
                }
            });
        });
    changed
}

pub fn muted_label(ui: &mut Ui, text: &str, theme: &Theme, size: f32) {
    ui.add(egui::Label::new(RichText::new(text).size(size).color(theme.secondary)).wrap());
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
            vec2(ui.available_width(), height),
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
    let (rect, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, 0.0, theme.hairline);
}

pub fn divider(ui: &mut Ui, theme: &Theme) {
    let (rect, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, 0.0, theme.divider);
}

pub fn issue_banner(ui: &mut Ui, theme: &Theme, text: &str, font: f32) -> bool {
    let mut dismiss = false;
    let bg = theme::lerp_color(theme.canvas, theme.warning, 0.12);
    let border = theme::lerp_color(theme.canvas, theme.warning, 0.30);
    Frame::NONE
        .fill(bg)
        .stroke(Stroke::new(0.75, border))
        .corner_radius(CornerRadius::same(10))
        .inner_margin(Margin::symmetric(14, 10))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.horizontal(|ui| {
                let (icon_rect, _) = ui.allocate_exact_size(vec2(16.0, 16.0), Sense::hover());
                paint_icon(ui.painter(), icon_rect, Icon::Warning, theme.warning);
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    let (btn_rect, btn_resp) =
                        ui.allocate_exact_size(vec2(20.0, 20.0), Sense::click());
                    paint_icon(
                        ui.painter(),
                        Rect::from_center_size(btn_rect.center(), vec2(15.0, 15.0)),
                        Icon::CloseCircle,
                        theme.secondary,
                    );
                    if btn_resp
                        .on_hover_cursor(egui::CursorIcon::PointingHand)
                        .on_hover_text("关闭")
                        .clicked()
                    {
                        dismiss = true;
                    }
                    ui.allocate_ui_with_layout(
                        vec2(ui.available_width().max(1.0), 0.0),
                        egui::Layout::top_down(egui::Align::Min),
                        |ui| {
                            ui.add(
                                egui::Label::new(
                                    RichText::new(text).size(font).color(theme.text),
                                )
                                .wrap()
                                .selectable(true),
                            );
                        },
                    );
                });
            });
        });
    dismiss
}

pub fn empty_state(
    ui: &mut Ui,
    theme: &Theme,
    icon: Icon,
    title: &str,
    detail: &str,
    font: f32,
    action_label: Option<&str>,
) -> bool {
    let mut acted = false;
    ui.vertical_centered(|ui| {
        ui.add_space(44.0);
        let (rect, _) = ui.allocate_exact_size(vec2(56.0, 56.0), Sense::hover());
        ui.painter().circle_filled(rect.center(), 28.0, theme.control);
        paint_icon(
            ui.painter(),
            Rect::from_center_size(rect.center(), vec2(26.0, 26.0)),
            icon,
            theme.secondary,
        );
        ui.add_space(12.0);
        ui.label(
            RichText::new(title)
                .size(ScaledStyle::Title2.size(font))
                .strong()
                .color(theme.text),
        );
        ui.add_space(6.0);
        ui.label(
            RichText::new(detail)
                .size(font)
                .color(theme.secondary),
        );
        if let Some(label) = action_label {
            ui.add_space(14.0);
            if accent_button(ui, label, theme).clicked() {
                acted = true;
            }
        }
    });
    acted
}

pub fn channel_avatar(
    ui: &mut Ui,
    images: &ImageCache,
    room: &Room,
    size: f32,
    ring: bool,
    live_dot_bg: Option<Color32>,
    theme: &Theme,
) -> Rect {
    let ring_width = (size * 0.03).max(1.75);
    let pad = if ring {
        (size * 0.045).max(2.0) + ring_width
    } else {
        0.0
    };
    let total = size + pad * 2.0;
    let (outer_rect, _) = ui.allocate_exact_size(vec2(total, total), Sense::hover());
    let avatar_rect = Rect::from_center_size(outer_rect.center(), vec2(size, size));
    let corner = CornerRadius::same((size * 0.5).ceil().min(255.0) as u8);

    if let Some(texture) = images.avatar(room.uid) {
        images::paint_cover(ui, avatar_rect, texture, corner);
    } else {
        ui.painter().circle_filled(
            avatar_rect.center(),
            size * 0.5,
            Color32::from_rgb(0x9E, 0x9E, 0xA4),
        );
        if let Some(ch) = room.display_name().chars().next() {
            ui.painter().text(
                avatar_rect.center(),
                egui::Align2::CENTER_CENTER,
                ch,
                FontId::proportional((size * 0.42).max(10.0)),
                Color32::WHITE,
            );
        }
    }
    ui.painter().circle_stroke(
        avatar_rect.center(),
        size * 0.5,
        Stroke::new(0.5, theme.hairline),
    );
    if ring {
        ui.painter().circle_stroke(
            outer_rect.center(),
            (total - ring_width) * 0.5,
            Stroke::new(ring_width, theme.live),
        );
    } else if let Some(cutout_bg) = live_dot_bg {
        let dot_r = 4.0;
        let center = pos2(avatar_rect.right() - dot_r, avatar_rect.bottom() - dot_r);
        ui.painter().circle_filled(center, dot_r + 1.5, cutout_bg);
        ui.painter().circle_filled(center, dot_r, theme.live);
    }
    outer_rect
}

pub fn paint_live_badge(painter: &egui::Painter, top_left: Pos2, font: f32, live_color: Color32) {
    let text = painter.layout_no_wrap(
        "直播".to_owned(),
        FontId::proportional(ScaledStyle::Footnote.size(font)),
        Color32::WHITE,
    );
    let pad = vec2(6.0, 2.0);
    let rect = Rect::from_min_size(top_left, text.size() + pad * 2.0);
    painter.rect_filled(rect, CornerRadius::same(4), live_color);
    painter.galley(rect.min + pad, text, Color32::WHITE);
}

pub fn paint_overlay_chip(
    painter: &egui::Painter,
    anchor_bottom: Pos2,
    align_right: bool,
    text: &str,
    show_person: bool,
    font: f32,
) {
    let label = painter.layout_no_wrap(
        text.to_owned(),
        FontId::proportional(ScaledStyle::Footnote.size(font)),
        Color32::WHITE,
    );
    let pad = vec2(7.0, 3.0);
    let icon_w = if show_person { 11.0 } else { 0.0 };
    let gap = if show_person { 4.0 } else { 0.0 };
    let w = pad.x * 2.0 + icon_w + gap + label.size().x;
    let h = pad.y * 2.0 + label.size().y.max(11.0);
    let min_x = if align_right {
        anchor_bottom.x - w
    } else {
        anchor_bottom.x
    };
    let rect = Rect::from_min_size(pos2(min_x, anchor_bottom.y - h), vec2(w, h));
    painter.rect_filled(
        rect,
        CornerRadius::same((h * 0.5).ceil() as u8),
        Color32::from_black_alpha(180),
    );
    let mut x = rect.left() + pad.x;
    if show_person {
        let icon_rect = Rect::from_center_size(pos2(x + icon_w * 0.5, rect.center().y), vec2(10.0, 10.0));
        paint_icon(painter, icon_rect, Icon::Person, Color32::WHITE);
        x += icon_w + gap;
    }
    painter.galley(
        pos2(x, rect.center().y - label.size().y * 0.5),
        label,
        Color32::WHITE,
    );
}

pub fn live_preview(
    ui: &mut Ui,
    images: &ImageCache,
    room: &Room,
    width: f32,
    corner_radius: u8,
    theme: &Theme,
    font: f32,
) -> Response {
    let height = (width * 9.0 / 16.0).max(1.0);
    let (rect, response) = ui.allocate_exact_size(vec2(width, height), Sense::click());
    let corners = CornerRadius::same(corner_radius);
    let hovered = response.hovered();
    let mut is_cover = false;

    ui.painter().rect_filled(rect, corners, theme.control);
    if let Some((texture, cover)) = images.preview(room.uid) {
        is_cover = cover;
        images::paint_cover(ui, rect, texture, corners);
    } else {
        let icon_rect = Rect::from_center_size(rect.center(), vec2(30.0, 30.0));
        paint_icon(ui.painter(), icon_rect, Icon::PlayTv, theme.tertiary);
    }

    let stroke_color = if hovered {
        theme.accent.gamma_multiply(0.55)
    } else {
        theme.hairline
    };
    ui.painter().rect_stroke(
        rect,
        corners,
        Stroke::new(if hovered { 1.25 } else { 0.5 }, stroke_color),
        egui::StrokeKind::Inside,
    );

    paint_live_badge(
        ui.painter(),
        rect.left_top() + vec2(10.0, 10.0),
        font,
        theme.live,
    );
    if is_cover {
        paint_overlay_chip(
            ui.painter(),
            rect.left_bottom() + vec2(10.0, -10.0),
            false,
            "封面 · 非实时",
            false,
            font,
        );
    }
    paint_overlay_chip(
        ui.painter(),
        rect.right_bottom() + vec2(-10.0, -10.0),
        true,
        &Room::online_rank_label(room.online_rank_count),
        true,
        font,
    );

    response
        .on_hover_cursor(egui::CursorIcon::PointingHand)
        .on_hover_text("最近直播画面，非实时播放")
}

pub fn channel_menu_items(
    ui: &mut Ui,
    channel: &Channel,
    shows_detail: bool,
    theme: &Theme,
    actions: &mut Vec<ChannelAction>,
) {
    let room = &channel.room;
    if ui.button("打开直播间").clicked() {
        actions.push(ChannelAction::OpenUrl(room.web_url()));
        ui.close();
    }
    if ui.button("打开 B 站动态").clicked() {
        actions.push(ChannelAction::OpenUrl(room.dynamic_url()));
        ui.close();
    }
    if ui.button("周表…").clicked() {
        actions.push(ChannelAction::Schedule(channel.id()));
        ui.close();
    }
    if shows_detail && ui.button("显示详情").clicked() {
        actions.push(ChannelAction::ShowDetail(channel.id()));
        ui.close();
    }
    ui.separator();
    let mut alerts = channel.alerts;
    if ui.checkbox(&mut alerts, "开播提醒").changed() {
        actions.push(ChannelAction::ToggleAlerts(channel.id()));
        ui.close();
    }
    if ui.button("提醒设置…").clicked() {
        actions.push(ChannelAction::Rules(channel.id()));
        ui.close();
    }
    ui.separator();
    if ui
        .button(RichText::new("移除关注…").color(theme.destructive))
        .clicked()
    {
        actions.push(ChannelAction::Remove(channel.id()));
        ui.close();
    }
}
