//! Floating live list, sized independently of the main window.

use egui::{Align, Color32, Frame, Layout, RichText, Sense, Ui};
use livewatcher_core::{Channel, Room, WidgetLivePage};

use crate::app::{App, WidgetSize};
use crate::images::ImageCache;
use crate::theme;
use crate::ui::common::limited_label;

#[derive(Clone, Copy)]
struct WidgetColors {
    background: Color32,
    ink: Color32,
    muted: Color32,
    accent: Color32,
}

impl WidgetColors {
    fn resolve(dark: bool) -> Self {
        if dark {
            Self {
                background: Color32::from_rgb(29, 31, 29),
                ink: Color32::from_rgb(217, 242, 207),
                muted: Color32::from_rgb(157, 177, 150),
                accent: Color32::from_rgb(157, 202, 146),
            }
        } else {
            Self {
                background: Color32::from_rgb(251, 253, 248),
                ink: Color32::from_rgb(24, 46, 37),
                muted: Color32::from_rgb(80, 99, 88),
                accent: Color32::from_rgb(51, 102, 77),
            }
        }
    }
}

impl App {
    pub fn floating_ui(&mut self, ctx: &egui::Context) {
        if !self.widget.visible {
            return;
        }

        let size = self.widget.size;
        let builder = egui::ViewportBuilder::default()
            .with_title("Live Watcher · 桌面小组件")
            .with_inner_size(size.window_size())
            .with_min_inner_size(size.window_size())
            .with_always_on_top()
            .with_app_id("live-watcher-widget");
        let page = self.widget_page();
        let colors = WidgetColors::resolve(self.system_dark);
        let mut close = false;
        let mut open_main = false;
        let mut open_url = None;
        let mut next_page = None;

        ctx.show_viewport_immediate(
            egui::ViewportId::from_hash_of("live-watcher-widget"),
            builder,
            |ui, _| {
                close |= ui.ctx().input(|input| input.viewport().close_requested());
                ui.painter()
                    .rect_filled(ui.max_rect(), 0.0, colors.background);
                Frame::NONE.inner_margin(14).show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.spacing_mut().item_spacing.y = 7.0;
                    ui.horizontal(|ui| {
                        let (mark, _) =
                            ui.allocate_exact_size(egui::Vec2::splat(18.0), Sense::hover());
                        theme::paint_aster(ui.painter(), mark, colors.accent);
                        ui.label(theme::wordmark(21.0, colors.ink));
                        if size != WidgetSize::Small {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.label(
                                    RichText::new(format!("{} 场直播", page.live_count))
                                        .size(13.0)
                                        .color(colors.muted),
                                );
                            });
                        }
                    });
                    let (line, _) = ui
                        .allocate_exact_size(egui::vec2(ui.available_width(), 1.0), Sense::hover());
                    ui.painter()
                        .rect_filled(line, 0.0, colors.muted.gamma_multiply(0.35));

                    if page.channels.is_empty() {
                        ui.label(
                            RichText::new("暂无正在直播的 UP 主")
                                .size(15.0)
                                .color(colors.ink),
                        );
                        open_main |= ui.link("打开 Live Watcher").clicked();
                    } else {
                        for channel in &page.channels {
                            if live_row(
                                ui,
                                channel,
                                &self.images,
                                colors,
                                size == WidgetSize::Small,
                            ) {
                                open_url = Some(channel.room.web_url());
                            }
                        }
                        if page.page_count > 1 {
                            next_page = pager(ui, &page, colors);
                        }
                    }
                });
            },
        );

        self.widget.page = next_page.unwrap_or(page.index as i64);
        self.widget.visible &= !close;
        if open_main {
            self.show_main_window(ctx);
        }
        if let Some(url) = open_url {
            self.open_url(url);
        }
    }
}

fn pager(ui: &mut Ui, page: &WidgetLivePage, colors: WidgetColors) -> Option<i64> {
    ui.horizontal(|ui| {
        let previous = ui
            .add_enabled(page.index > 0, egui::Button::new("‹").frame(false))
            .on_hover_text("上一页");
        ui.label(
            RichText::new(format!("{}/{}", page.index + 1, page.page_count))
                .size(12.0)
                .monospace()
                .color(colors.muted),
        );
        let next = ui
            .add_enabled(
                page.index + 1 < page.page_count,
                egui::Button::new("›").frame(false),
            )
            .on_hover_text("下一页");
        if previous.clicked() {
            Some(page.index as i64 - 1)
        } else if next.clicked() {
            Some(page.index as i64 + 1)
        } else {
            None
        }
    })
    .inner
}

fn live_row(
    ui: &mut Ui,
    channel: &Channel,
    images: &ImageCache,
    colors: WidgetColors,
    compact: bool,
) -> bool {
    let room = &channel.room;
    ui.push_id(channel.id(), |ui| {
        let row = ui.horizontal(|ui| {
            widget_avatar(ui, channel, images, colors);
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.label(RichText::new("↗").size(12.0).color(colors.muted));
                let width = ui.available_width().max(1.0);
                ui.allocate_ui_with_layout(
                    egui::vec2(width, 0.0),
                    Layout::top_down(Align::Min),
                    |ui| {
                        ui.set_width(width);
                        ui.spacing_mut().item_spacing.y = 2.0;
                        limited_label(
                            ui,
                            RichText::new(room.display_title())
                                .size(15.0)
                                .strong()
                                .color(colors.ink),
                            if compact { 2 } else { 1 },
                            false,
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.label(
                                RichText::new(Room::online_rank_label(room.online_rank_count))
                                    .size(12.0)
                                    .monospace()
                                    .color(colors.accent),
                            );
                            let width = ui.available_width().max(1.0);
                            ui.allocate_ui_with_layout(
                                egui::vec2(width, 0.0),
                                Layout::top_down(Align::Min),
                                |ui| {
                                    ui.set_width(width);
                                    limited_label(
                                        ui,
                                        RichText::new(room.display_name())
                                            .size(12.0)
                                            .color(colors.muted),
                                        1,
                                        false,
                                    );
                                },
                            );
                        });
                    },
                );
            });
        });
        ui.interact(
            row.response.rect,
            ui.scope_id().with("open-room"),
            Sense::click(),
        )
        .on_hover_cursor(egui::CursorIcon::PointingHand)
        .on_hover_text(room.display_title())
        .clicked()
    })
    .inner
}

fn widget_avatar(ui: &mut Ui, channel: &Channel, images: &ImageCache, colors: WidgetColors) {
    const SIZE: f32 = 33.0;
    if let Some(texture) = images.avatar(channel.id()) {
        let sized = egui::load::SizedTexture::new(texture.id(), texture.size_vec2());
        ui.add(
            egui::Image::new(sized)
                .fit_to_exact_size(egui::Vec2::splat(SIZE))
                .corner_radius(16),
        );
    } else {
        let (rect, _) = ui.allocate_exact_size(egui::Vec2::splat(SIZE), Sense::hover());
        ui.painter()
            .circle_filled(rect.center(), SIZE * 0.5, colors.muted.gamma_multiply(0.24));
        if let Some(initial) = channel.room.display_name().chars().next() {
            ui.painter().text(
                rect.center(),
                egui::Align2::CENTER_CENTER,
                initial,
                egui::FontId::proportional(14.0),
                colors.ink,
            );
        }
    }
}
