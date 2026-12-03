//! Floating live list, sized independently of the main window (1.0.5),
//! matching macOS LiveWidget.swift and Android LiveWidget.kt.

use egui::{vec2, Align, Color32, CornerRadius, Frame, Layout, Margin, Rect, RichText, Sense, Ui};
use livewatcher_core::{Appearance, AppearanceMode, AppearancePalette, Channel, Room, WidgetLivePage};

use crate::app::{App, WidgetSize};
use crate::theme::{self, Theme};
use crate::ui::common::{channel_avatar, fitted_text};
use crate::ui::icons::{paint_icon, Icon};

#[derive(Clone, Copy)]
struct WidgetColors {
    background: Color32,
    ink: Color32,
    muted: Color32,
    tertiary: Color32,
    divider: Color32,
    live: Color32,
    theme: Theme,
}

impl WidgetColors {
    fn resolve(dark: bool) -> Self {
        let theme = Theme::resolve(
            Appearance {
                font_size: 13.0,
                mode: if dark {
                    AppearanceMode::Dark
                } else {
                    AppearanceMode::Light
                },
                palette: AppearancePalette::White,
            },
            dark,
        );
        if dark {
            Self {
                background: theme::rgb(0x1C1C1E),
                ink: theme::rgb(0xF5F5F7),
                muted: theme::rgb(0x98989D),
                tertiary: theme::rgb(0x636366),
                divider: Color32::from_white_alpha(30),
                live: theme::rgb(0xFF453A),
                theme,
            }
        } else {
            Self {
                background: Color32::WHITE,
                ink: theme::rgb(0x1C1C1E),
                muted: theme::rgb(0x6C6C70),
                tertiary: theme::rgb(0x8E8E93),
                divider: Color32::from_black_alpha(20),
                live: theme::rgb(0xFF3B30),
                theme,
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
        let small = size == WidgetSize::Small;
        let large = size == WidgetSize::Large;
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
                Frame::NONE
                    .inner_margin(Margin::same(if small { 14 } else { 16 }))
                    .show(ui, |ui| {
                        ui.set_width(ui.available_width());
                        ui.spacing_mut().item_spacing.y = if small { 8.0 } else { 9.0 };

                        // Header
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = 6.0;
                            let icon_s = if small { 12.0 } else { 13.0 };
                            let (icon_rect, _) =
                                ui.allocate_exact_size(vec2(icon_s, icon_s), Sense::hover());
                            let icon_color = if page.channels.is_empty() {
                                colors.muted
                            } else {
                                colors.live
                            };
                            paint_icon(ui.painter(), icon_rect, Icon::RadioWaves, icon_color);
                            let heading = if page.channels.is_empty() {
                                "Live Watcher"
                            } else if small {
                                "直播"
                            } else {
                                "正在直播"
                            };
                            ui.label(
                                RichText::new(heading)
                                    .size(if small { 12.0 } else { 13.0 })
                                    .strong()
                                    .color(colors.ink),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.spacing_mut().item_spacing.x = 4.0;
                                if page.page_count > 1 {
                                    next_page = pager(ui, &page, colors);
                                }
                                if !small && !page.channels.is_empty() {
                                    ui.label(
                                        RichText::new(format!("{} 场", page.live_count))
                                            .size(12.0)
                                            .monospace()
                                            .color(colors.muted),
                                    );
                                }
                            });
                        });

                        if page.channels.is_empty() {
                            let empty_area = ui.vertical(|ui| {
                                ui.add_space(if small { 18.0 } else { 22.0 });
                                let (icon_rect, _) =
                                    ui.allocate_exact_size(vec2(24.0, 24.0), Sense::hover());
                                paint_icon(
                                    ui.painter(),
                                    icon_rect,
                                    Icon::RadioWaves,
                                    colors.tertiary,
                                );
                                ui.add_space(4.0);
                                ui.label(
                                    RichText::new(if small { "暂无直播" } else { "当前没有直播" })
                                        .size(if small { 14.0 } else { 15.0 })
                                        .strong()
                                        .color(colors.ink),
                                );
                                ui.label(
                                    RichText::new("点按打开 Live Watcher")
                                        .size(if small { 11.0 } else { 12.0 })
                                        .color(colors.muted),
                                );
                            });
                            if ui
                                .interact(
                                    empty_area.response.rect,
                                    ui.scope_id().with("widget-empty-open"),
                                    Sense::click(),
                                )
                                .on_hover_cursor(egui::CursorIcon::PointingHand)
                                .clicked()
                            {
                                open_main = true;
                            }
                        } else if small {
                            if let Some(first) = page.channels.first() {
                                if compact_channel(ui, first, &self.images, colors) {
                                    open_url = Some(first.room.web_url());
                                }
                            }
                        } else if !large && page.channels.len() == 1 {
                            if let Some(single) = page.channels.first() {
                                widget_divider(ui, colors);
                                if featured_medium_channel(ui, single, &self.images, colors) {
                                    open_url = Some(single.room.web_url());
                                }
                            }
                        } else {
                            for (index, channel) in page.channels.iter().enumerate() {
                                if index > 0 {
                                    widget_divider(ui, colors);
                                }
                                if list_channel_row(
                                    ui,
                                    channel,
                                    &self.images,
                                    colors,
                                    large,
                                ) {
                                    open_url = Some(channel.room.web_url());
                                }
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

fn widget_divider(ui: &mut Ui, colors: WidgetColors) {
    let (rect, _) = ui.allocate_exact_size(vec2(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, 0.0, colors.divider);
}

fn pager(ui: &mut Ui, page: &WidgetLivePage, colors: WidgetColors) -> Option<i64> {
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 2.0;
        let next_enabled = page.index + 1 < page.page_count;
        let next_resp = pager_arrow(ui, false, next_enabled, colors);

        ui.label(
            RichText::new(format!("{}/{}", page.index + 1, page.page_count))
                .size(11.0)
                .monospace()
                .color(colors.muted),
        );

        let prev_enabled = page.index > 0;
        let prev_resp = pager_arrow(ui, true, prev_enabled, colors);

        if prev_enabled && prev_resp.clicked() {
            Some(page.index as i64 - 1)
        } else if next_enabled && next_resp.clicked() {
            Some(page.index as i64 + 1)
        } else {
            None
        }
    })
    .inner
}

fn pager_arrow(
    ui: &mut Ui,
    previous: bool,
    enabled: bool,
    colors: WidgetColors,
) -> egui::Response {
    let sense = if enabled {
        Sense::click()
    } else {
        Sense::hover()
    };
    let (rect, resp) = ui.allocate_exact_size(vec2(18.0, 18.0), sense);
    let color = if enabled {
        colors.ink
    } else {
        colors.ink.gamma_multiply(0.25)
    };
    paint_icon(
        ui.painter(),
        Rect::from_center_size(rect.center(), vec2(10.0, 10.0)),
        if previous {
            Icon::ChevronLeft
        } else {
            Icon::ChevronRight
        },
        color,
    );
    let resp = resp.on_hover_text(if previous { "上一页" } else { "下一页" });
    if enabled {
        resp.on_hover_cursor(egui::CursorIcon::PointingHand)
    } else {
        resp
    }
}

fn count_label(ui: &mut Ui, room: &Room, size: f32, color: Color32) {
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 3.0;
        let (rect, _) = ui.allocate_exact_size(vec2(10.0, 10.0), Sense::hover());
        paint_icon(ui.painter(), rect, Icon::Person, color);
        ui.label(
            RichText::new(Room::online_rank_label(room.online_rank_count))
                .size(size)
                .monospace()
                .color(color),
        );
    });
}

fn compact_channel(
    ui: &mut Ui,
    channel: &Channel,
    images: &crate::images::ImageCache,
    colors: WidgetColors,
) -> bool {
    let room = &channel.room;
    let body = ui.vertical(|ui| {
        ui.spacing_mut().item_spacing.y = 8.0;
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            channel_avatar(ui, images, room, 36.0, true, None, &colors.theme);
            ui.vertical(|ui| {
                ui.spacing_mut().item_spacing.y = 2.0;
                let w = ui.available_width().max(1.0);
                let name = fitted_text(
                    ui,
                    RichText::new(room.display_name())
                        .size(13.0)
                        .strong()
                        .color(colors.ink),
                    w,
                    1,
                );
                ui.add(egui::Label::new(name).selectable(false));
                count_label(ui, room, 11.0, colors.muted);
            });
        });

        let w = ui.available_width().max(1.0);
        let title = fitted_text(
            ui,
            RichText::new(room.display_title())
                .size(14.0)
                .strong()
                .color(colors.ink),
            w,
            2,
        );
        ui.add(egui::Label::new(title).selectable(false));
    });

    ui.interact(
        body.response.rect,
        ui.scope_id().with(("widget-compact", channel.id())),
        Sense::click(),
    )
    .on_hover_cursor(egui::CursorIcon::PointingHand)
    .on_hover_text(room.display_title())
    .clicked()
}

fn featured_medium_channel(
    ui: &mut Ui,
    channel: &Channel,
    images: &crate::images::ImageCache,
    colors: WidgetColors,
) -> bool {
    let room = &channel.room;
    let body = ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 12.0;
        channel_avatar(ui, images, room, 48.0, true, None, &colors.theme);
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            let (chev_rect, _) = ui.allocate_exact_size(vec2(12.0, 12.0), Sense::hover());
            paint_icon(ui.painter(), chev_rect, Icon::ChevronRight, colors.tertiary);

            let width = ui.available_width().max(1.0);
            ui.allocate_ui_with_layout(
                vec2(width, 0.0),
                Layout::top_down(Align::Min),
                |ui| {
                    ui.set_width(width);
                    ui.spacing_mut().item_spacing.y = 4.0;
                    let title = fitted_text(
                        ui,
                        RichText::new(room.display_title())
                            .size(15.0)
                            .strong()
                            .color(colors.ink),
                        width,
                        2,
                    );
                    ui.add(egui::Label::new(title).selectable(false));

                    ui.horizontal(|ui| {
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            count_label(ui, room, 12.0, colors.muted);
                            let name_w = ui.available_width().max(1.0);
                            let mut sub = room.display_name();
                            if !room.subcategory.is_empty() {
                                sub.push_str(" · ");
                                sub.push_str(&room.subcategory);
                            }
                            let label = fitted_text(
                                ui,
                                RichText::new(sub).size(12.0).color(colors.muted),
                                name_w,
                                1,
                            );
                            ui.allocate_ui_with_layout(
                                vec2(name_w, label.size().y),
                                Layout::top_down(Align::Min),
                                |ui| {
                                    ui.add(egui::Label::new(label).selectable(false));
                                },
                            );
                        });
                    });
                },
            );
        });
    });

    let rect = body.response.rect;
    let resp = ui
        .interact(
            rect,
            ui.scope_id().with(("widget-featured", channel.id())),
            Sense::click(),
        )
        .on_hover_cursor(egui::CursorIcon::PointingHand)
        .on_hover_text(room.display_title());
    if resp.hovered() {
        let tint = if colors.theme.dark {
            Color32::from_white_alpha(12)
        } else {
            Color32::from_black_alpha(10)
        };
        ui.painter()
            .rect_filled(rect.expand(4.0), CornerRadius::same(8), tint);
    }
    resp.clicked()
}

fn list_channel_row(
    ui: &mut Ui,
    channel: &Channel,
    images: &crate::images::ImageCache,
    colors: WidgetColors,
    large: bool,
) -> bool {
    let room = &channel.room;
    let avatar_size = if large { 38.0 } else { 34.0 };
    let title_size = if large { 14.0 } else { 13.0 };
    let meta_size = if large { 12.0 } else { 11.0 };

    ui.push_id(channel.id(), |ui| {
        let row = ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 10.0;
            channel_avatar(
                ui,
                images,
                room,
                avatar_size,
                false,
                Some(colors.background),
                &colors.theme,
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                let (chev_rect, _) = ui.allocate_exact_size(vec2(10.0, 10.0), Sense::hover());
                paint_icon(ui.painter(), chev_rect, Icon::ChevronRight, colors.tertiary);

                let width = ui.available_width().max(1.0);
                ui.allocate_ui_with_layout(
                    vec2(width, 0.0),
                    Layout::top_down(Align::Min),
                    |ui| {
                        ui.set_width(width);
                        ui.spacing_mut().item_spacing.y = 2.0;
                        let title = fitted_text(
                            ui,
                            RichText::new(room.display_title())
                                .size(title_size)
                                .strong()
                                .color(colors.ink),
                            width,
                            1,
                        );
                        ui.add(egui::Label::new(title).selectable(false));

                        ui.horizontal(|ui| {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                count_label(ui, room, meta_size, colors.muted);
                                let name_w = ui.available_width().max(1.0);
                                let name = fitted_text(
                                    ui,
                                    RichText::new(room.display_name())
                                        .size(meta_size)
                                        .color(colors.muted),
                                    name_w,
                                    1,
                                );
                                ui.allocate_ui_with_layout(
                                    vec2(name_w, name.size().y),
                                    Layout::top_down(Align::Min),
                                    |ui| {
                                        ui.add(egui::Label::new(name).selectable(false));
                                    },
                                );
                            });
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
