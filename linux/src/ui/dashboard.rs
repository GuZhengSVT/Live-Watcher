//! Split-view main window: sidebar, unified toolbar, and responsive gallery cards (1.0.5).

use egui::{
    pos2, vec2, Align, Color32, CornerRadius, FontId, Frame, Layout, Margin, Rect, RichText,
    Sense, Stroke, Ui,
};
use livewatcher_core::{ics::system_timezone, Channel};

use crate::app::{App, SidebarItem, WidgetSize};
use crate::theme::{ScaledStyle, Theme};
use crate::ui::common::{
    channel_avatar, channel_menu_items, empty_state, fitted_text, hairline, issue_banner,
    limited_label, live_preview, ChannelAction,
};
use crate::ui::icons::{icon_button, paint_icon, Icon};

const LIVE_CARD_GAP: f32 = 18.0;
const LIVE_CARD_MIN_WIDTH: f32 = 210.0;
const LIVE_ROW_GAP: f32 = 28.0;
const TILE_GAP: f32 = 18.0;
const TILE_ROW_GAP: f32 = 26.0;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum GalleryKind {
    Live,
    All,
}

impl App {
    pub fn main_ui(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let ordered = self.station.ordered();
        let filtered = self.filtered_channels(&ordered);
        let live_total = ordered.iter().filter(|channel| channel.is_live_now()).count();
        let mut actions = Vec::new();

        if self.sidebar_open {
            let panel = egui::Panel::left("sidebar")
                .resizable(true)
                .default_size(236.0)
                .size_range(200.0..=320.0)
                .show_separator_line(false)
                .frame(Frame::NONE.fill(theme.sidebar).inner_margin(Margin::ZERO))
                .show(ui, |ui| {
                    self.sidebar_ui(ui, &filtered, live_total, ordered.len(), &mut actions);
                });
            let rect = panel.response.rect;
            ui.painter().vline(
                rect.right(),
                rect.y_range(),
                Stroke::new(1.0, theme.hairline),
            );
        }

        egui::CentralPanel::default()
            .frame(Frame::NONE.fill(theme.canvas).inner_margin(Margin::ZERO))
            .show(ui, |ui| {
                ui.spacing_mut().item_spacing = vec2(8.0, 0.0);
                self.toolbar_ui(ui, &ordered, live_total);
                hairline(ui, &theme);
                match self.selection {
                    SidebarItem::Live => {
                        self.channel_gallery(
                            ui,
                            GalleryKind::Live,
                            &filtered,
                            ordered.len(),
                            live_total,
                            &mut actions,
                        );
                    }
                    SidebarItem::All => {
                        self.channel_gallery(
                            ui,
                            GalleryKind::All,
                            &filtered,
                            ordered.len(),
                            live_total,
                            &mut actions,
                        );
                    }
                    SidebarItem::Timeline => {
                        self.timeline_ui(ui, None);
                    }
                    SidebarItem::Channel(id) => {
                        self.channel_detail_ui(ui, id, &mut actions);
                    }
                }
            });

        for action in actions {
            self.handle_channel_action(action);
        }
    }

    fn sidebar_ui(
        &mut self,
        ui: &mut Ui,
        channels: &[Channel],
        live_total: usize,
        total: usize,
        actions: &mut Vec<ChannelAction>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        ui.spacing_mut().item_spacing.y = 0.0;

        let status_row_h = (ScaledStyle::Footnote.size(font) * 1.3).max(27.0).ceil();
        let status_panel_h = 1.0 + 14.0 + status_row_h;
        egui::Panel::bottom("sidebar-status")
            .resizable(false)
            .exact_size(status_panel_h)
            .show_separator_line(false)
            .frame(Frame::NONE.fill(theme.sidebar).inner_margin(Margin::ZERO))
            .show(ui, |ui| {
                ui.spacing_mut().item_spacing.y = 0.0;
                hairline(ui, &theme);
                let status_rect = self.sidebar_status_bar(ui);
                #[cfg(test)]
                ui.ctx().data_mut(|d| {
                    d.insert_temp(
                        crate::ui::common::modal_id("test-sidebar-status-rect"),
                        status_rect,
                    );
                });
                #[cfg(not(test))]
                let _ = status_rect;
            });

        let scroll_panel = egui::CentralPanel::default()
            .frame(Frame::NONE.fill(theme.sidebar).inner_margin(Margin::ZERO))
            .show(ui, |ui| {
                egui::ScrollArea::vertical()
                    .id_salt("sidebar-scroll")
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
                        Frame::NONE
                            .inner_margin(Margin {
                                left: 10,
                                right: 10,
                                top: 12,
                                bottom: 12,
                            })
                            .show(ui, |ui| {
                                ui.set_width(ui.available_width());
                                ui.spacing_mut().item_spacing.y = 3.0;

                                self.sidebar_nav_row(
                                    ui,
                                    SidebarItem::Live,
                                    Icon::RadioWaves,
                                    "正在直播",
                                    Some(live_total),
                                );
                                self.sidebar_nav_row(
                                    ui,
                                    SidebarItem::All,
                                    Icon::People,
                                    "全部关注",
                                    Some(total),
                                );
                                self.sidebar_nav_row(
                                    ui,
                                    SidebarItem::Timeline,
                                    Icon::Calendar,
                                    "时间线",
                                    None,
                                );

                                if !channels.is_empty() {
                                    ui.add_space(14.0);
                                    Frame::NONE
                                        .inner_margin(Margin::symmetric(8, 2))
                                        .show(ui, |ui| {
                                            ui.label(
                                                RichText::new("UP 主")
                                                    .size(ScaledStyle::Footnote.size(font))
                                                    .strong()
                                                    .color(theme.tertiary),
                                            );
                                        });
                                    ui.add_space(2.0);
                                    for channel in channels {
                                        self.sidebar_channel_row(ui, channel, actions);
                                    }
                                }
                            });
                    });
            });
        #[cfg(test)]
        ui.ctx().data_mut(|d| {
            d.insert_temp(
                crate::ui::common::modal_id("test-sidebar-scroll-rect"),
                scroll_panel.response.rect,
            );
        });
        #[cfg(not(test))]
        let _ = scroll_panel;
    }

    fn sidebar_nav_row(
        &mut self,
        ui: &mut Ui,
        item: SidebarItem,
        icon: Icon,
        label: &str,
        badge: Option<usize>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let selected = self.selection == item;
        let row_h = (font + 16.0).max(30.0);
        let width = ui.available_width().max(1.0);
        let (rect, response) = ui.allocate_exact_size(vec2(width, row_h), Sense::click());

        if selected {
            ui.painter()
                .rect_filled(rect, CornerRadius::same(8), theme.sidebar_selected);
        } else if response.hovered() {
            ui.painter().rect_filled(
                rect,
                CornerRadius::same(8),
                theme.sidebar_selected.gamma_multiply(0.5),
            );
        }

        let icon_color = if selected {
            theme.accent
        } else {
            theme.secondary
        };
        let icon_rect = Rect::from_center_size(
            pos2(rect.left() + 18.0, rect.center().y),
            vec2(15.0, 15.0),
        );
        paint_icon(ui.painter(), icon_rect, icon, icon_color);

        let badge_galley = badge.map(|count| {
            ui.painter().layout_no_wrap(
                count.to_string(),
                FontId::monospace(ScaledStyle::Subheadline.size(font)),
                theme.secondary,
            )
        });
        let badge_w = badge_galley
            .as_ref()
            .map_or(0.0, |g| g.size().x + 8.0);
        let text_left = rect.left() + 34.0;
        let text_max_w = (rect.right() - 10.0 - badge_w - text_left).max(1.0);
        let mut rich = RichText::new(label).size(font).color(theme.text);
        if selected {
            rich = rich.strong();
        }
        let text_galley = fitted_text(ui, rich, text_max_w, 1);
        ui.painter().galley(
            pos2(text_left, rect.center().y - text_galley.size().y * 0.5),
            text_galley,
            theme.text,
        );
        if let Some(badge_galley) = badge_galley {
            ui.painter().galley(
                pos2(
                    rect.right() - 10.0 - badge_galley.size().x,
                    rect.center().y - badge_galley.size().y * 0.5,
                ),
                badge_galley,
                theme.secondary,
            );
        }

        if response
            .on_hover_cursor(egui::CursorIcon::PointingHand)
            .clicked()
        {
            self.selection = item;
        }
    }

    fn sidebar_channel_row(
        &mut self,
        ui: &mut Ui,
        channel: &Channel,
        actions: &mut Vec<ChannelAction>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let room = &channel.room;
        let selected = self.selection == SidebarItem::Channel(channel.id());
        let row_h = (font + 18.0).max(32.0);
        let width = ui.available_width().max(1.0);

        let (rect, response) = ui.allocate_exact_size(vec2(width, row_h), Sense::click());

        if selected {
            ui.painter()
                .rect_filled(rect, CornerRadius::same(8), theme.sidebar_selected);
        } else if response.hovered() {
            ui.painter().rect_filled(
                rect,
                CornerRadius::same(8),
                theme.sidebar_selected.gamma_multiply(0.5),
            );
        }

        let avatar_rect = Rect::from_center_size(
            pos2(rect.left() + 19.0, rect.center().y),
            vec2(22.0, 22.0),
        );
        if let Some(texture) = self.images.avatar(room.uid) {
            crate::images::paint_cover(ui, avatar_rect, texture, CornerRadius::same(11));
        } else {
            ui.painter().circle_filled(
                avatar_rect.center(),
                11.0,
                Color32::from_rgb(0x9E, 0x9E, 0xA4),
            );
            if let Some(ch) = room.display_name().chars().next() {
                ui.painter().text(
                    avatar_rect.center(),
                    egui::Align2::CENTER_CENTER,
                    ch,
                    FontId::proportional(10.0),
                    Color32::WHITE,
                );
            }
        }
        ui.painter().circle_stroke(
            avatar_rect.center(),
            11.0,
            Stroke::new(0.5, theme.hairline),
        );

        let mut right_x = rect.right() - 10.0;
        if channel.is_live_now() {
            ui.painter()
                .circle_filled(pos2(right_x - 3.5, rect.center().y), 3.5, theme.live);
            right_x -= 13.0;
        }
        if !channel.alerts {
            let bell_rect = Rect::from_center_size(
                pos2(right_x - 6.0, rect.center().y),
                vec2(12.0, 12.0),
            );
            paint_icon(ui.painter(), bell_rect, Icon::BellSlash, theme.tertiary);
            right_x -= 16.0;
        }

        let text_left = avatar_rect.right() + 8.0;
        let text_w = (right_x - text_left).max(1.0);
        let mut rich = RichText::new(room.display_name()).size(font).color(theme.text);
        if selected {
            rich = rich.strong();
        }
        let galley = fitted_text(ui, rich, text_w, 1);
        ui.painter().galley(
            pos2(text_left, rect.center().y - galley.size().y * 0.5),
            galley,
            theme.text,
        );

        let response = response.on_hover_cursor(egui::CursorIcon::PointingHand);
        if response.clicked() {
            actions.push(ChannelAction::ShowDetail(channel.id()));
        }
        egui::Popup::context_menu(&response).show(|ui| {
            channel_menu_items(ui, channel, false, &theme, actions);
        });
    }

    fn sidebar_status_bar(&mut self, ui: &mut Ui) -> Rect {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        Frame::NONE
            .inner_margin(Margin::symmetric(14, 7))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.horizontal(|ui| {
                    ui.set_min_height(26.0);
                    if self.refreshing {
                        ui.add(egui::Spinner::new().size(12.0));
                        ui.label(
                            RichText::new("正在检测…")
                                .size(ScaledStyle::Footnote.size(font))
                                .color(theme.secondary),
                        );
                    } else if let Some(last) = self.station.last_check {
                        ui.label(
                            RichText::new(format!(
                                "上次检测 {}",
                                last.to_local().format("%H:%M:%S")
                            ))
                            .size(ScaledStyle::Footnote.size(font))
                            .monospace()
                            .color(theme.secondary),
                        );
                    } else {
                        ui.label(
                            RichText::new("尚未检测")
                                .size(ScaledStyle::Footnote.size(font))
                                .color(theme.secondary),
                        );
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let widget_btn = icon_button(
                            ui,
                            Icon::WidgetGrid,
                            15.0,
                            theme.secondary,
                            "桌面小组件",
                        );
                        egui::Popup::menu(&widget_btn).show(|ui| {
                            if ui
                                .button(if self.widget.visible {
                                    "隐藏悬浮小组件"
                                } else {
                                    "显示悬浮小组件"
                                })
                                .clicked()
                            {
                                self.widget.visible = !self.widget.visible;
                                ui.close();
                            }
                            ui.separator();
                            for size in WidgetSize::ALL {
                                if ui
                                    .selectable_label(self.widget.size == size, size.label())
                                    .clicked()
                                {
                                    self.widget.size = size;
                                    self.widget.page = 0;
                                    self.widget.visible = true;
                                    ui.close();
                                }
                            }
                            ui.separator();
                            ui.label(
                                RichText::new("小组件只显示正在直播的 UP 主。")
                                    .size(ScaledStyle::Footnote.size(font))
                                    .color(theme.secondary),
                            );
                            if self.tray.is_none() {
                                ui.separator();
                                if ui.button("退出 Live Watcher").clicked() {
                                    self.quit = true;
                                    ui.close();
                                }
                            }
                        });
                    });
                });
            })
            .response
            .rect
    }

    fn toolbar_ui(&mut self, ui: &mut Ui, ordered: &[Channel], live_total: usize) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let total = ordered.len();
        let (title, subtitle) = match self.selection {
            SidebarItem::Live => (
                "正在直播".to_owned(),
                if total == 0 {
                    String::new()
                } else if live_total == 0 {
                    "暂无直播".to_owned()
                } else {
                    format!("{live_total} 场直播")
                },
            ),
            SidebarItem::All => (
                "全部关注".to_owned(),
                if total == 0 {
                    String::new()
                } else if live_total == 0 {
                    format!("{total} 位 UP 主")
                } else {
                    format!("{total} 位 UP 主 · {live_total} 位直播中")
                },
            ),
            SidebarItem::Timeline => {
                let syncing = self
                    .schedules
                    .subscriptions
                    .iter()
                    .any(|feed| self.schedule_refreshes.contains(&feed.id()));
                let tz = system_timezone();
                let sub = if syncing {
                    "正在同步…".to_owned()
                } else {
                    format!("按{}显示", tz.name())
                };
                ("时间线".to_owned(), sub)
            }
            SidebarItem::Channel(id) => {
                if let Some(ch) = ordered.iter().find(|c| c.id() == id) {
                    let sub = if ch.is_live_now() {
                        "直播中".to_owned()
                    } else {
                        ch.status_text().to_owned()
                    };
                    (ch.room.display_name(), sub)
                } else {
                    ("全部关注".to_owned(), String::new())
                }
            }
        };

        Frame::NONE
            .fill(theme.canvas)
            .inner_margin(Margin::symmetric(18, 10))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = 10.0;
                    if icon_button(
                        ui,
                        Icon::Sidebar,
                        16.0,
                        theme.secondary,
                        if self.sidebar_open {
                            "隐藏侧栏（Ctrl+\\）"
                        } else {
                            "显示侧栏（Ctrl+\\）"
                        },
                    )
                    .clicked()
                    {
                        self.sidebar_open = !self.sidebar_open;
                    }

                    ui.vertical(|ui| {
                        ui.spacing_mut().item_spacing.y = 1.0;
                        ui.label(
                            RichText::new(title)
                                .size(ScaledStyle::Headline.size(font))
                                .strong()
                                .color(theme.text),
                        );
                        if !subtitle.is_empty() {
                            ui.label(
                                RichText::new(subtitle)
                                    .size(ScaledStyle::Subheadline.size(font))
                                    .color(theme.secondary),
                            );
                        }
                    });

                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 8.0;

                        if icon_button(
                            ui,
                            Icon::Settings,
                            16.0,
                            theme.secondary,
                            "设置（Ctrl+,）",
                        )
                        .clicked()
                        {
                            self.open_settings();
                        }

                        // Rounded search input
                        let search_w = (ui.available_width() * 0.28).clamp(150.0, 210.0);
                        let prompt = if self.selection == SidebarItem::Timeline {
                            "搜索日程"
                        } else {
                            "搜索 UP 主"
                        };
                        Frame::NONE
                            .fill(theme.control)
                            .stroke(Stroke::new(0.5, theme.hairline))
                            .corner_radius(CornerRadius::same(15))
                            .inner_margin(Margin::symmetric(10, 2))
                            .show(ui, |ui| {
                                ui.allocate_ui_with_layout(
                                    vec2(search_w, 26.0),
                                    Layout::left_to_right(Align::Center),
                                    |ui| {
                                        ui.spacing_mut().item_spacing.x = 6.0;
                                        let (s_rect, _) = ui.allocate_exact_size(
                                            vec2(13.0, 13.0),
                                            Sense::hover(),
                                        );
                                        paint_icon(
                                            ui.painter(),
                                            s_rect,
                                            Icon::Search,
                                            theme.secondary,
                                        );
                                        let clear_space =
                                            if self.query.is_empty() { 0.0 } else { 18.0 };
                                        let edit_w = (ui.available_width() - clear_space).max(40.0);
                                        let search_size = ScaledStyle::Callout.size(font);
                                        let edit = ui.add(
                                            egui::TextEdit::singleline(&mut self.query)
                                                .frame(Frame::NONE)
                                                .margin(Margin::ZERO)
                                                .align(egui::Align2::LEFT_CENTER)
                                                .font(FontId::proportional(search_size))
                                                .min_size(vec2(edit_w, 26.0))
                                                .desired_width(edit_w)
                                                .hint_text(
                                                    RichText::new(prompt)
                                                        .size(search_size)
                                                        .color(theme.tertiary),
                                                ),
                                        );
                                        if self.search_focus {
                                            edit.request_focus();
                                            self.search_focus = false;
                                        }
                                        if !self.query.is_empty() {
                                            let (c_rect, c_resp) = ui.allocate_exact_size(
                                                vec2(14.0, 14.0),
                                                Sense::click(),
                                            );
                                            paint_icon(
                                                ui.painter(),
                                                c_rect,
                                                Icon::CloseCircle,
                                                theme.tertiary,
                                            );
                                            if c_resp
                                                .on_hover_cursor(egui::CursorIcon::PointingHand)
                                                .on_hover_text("清除搜索")
                                                .clicked()
                                            {
                                                self.query.clear();
                                            }
                                        }
                                    },
                                );
                            });

                        if self.selection == SidebarItem::Timeline {
                            self.timeline_toolbar_ui(ui);
                        } else {
                            // Inside right-to-left layout, `ui.horizontal` stays right-to-left
                            // and shrink-wraps to the buttons; emit Plus first so the visual
                            // order left-to-right is [ Refresh | Plus ].
                            let pill = Frame::NONE
                                .fill(theme.control)
                                .stroke(Stroke::new(0.5, theme.hairline))
                                .corner_radius(CornerRadius::same(15))
                                .inner_margin(Margin::symmetric(6, 2))
                                .show(ui, |ui| {
                                    ui.horizontal(|ui| {
                                        ui.spacing_mut().item_spacing.x = 4.0;
                                        if icon_button(
                                            ui,
                                            Icon::Plus,
                                            15.0,
                                            theme.text,
                                            "添加 UP 主（Ctrl+N）",
                                        )
                                        .clicked()
                                        {
                                            self.add.open = true;
                                            self.add.focus = true;
                                            self.add.error = None;
                                        }
                                        let can_refresh =
                                            !self.refreshing && self.readable && total > 0;
                                        if self.refreshing {
                                            ui.allocate_ui_with_layout(
                                                vec2(26.0, 26.0),
                                                Layout::centered_and_justified(
                                                    egui::Direction::LeftToRight,
                                                ),
                                                |ui| ui.add(egui::Spinner::new().size(14.0)),
                                            );
                                        } else {
                                            ui.add_enabled_ui(can_refresh, |ui| {
                                                let color = if can_refresh {
                                                    theme.text
                                                } else {
                                                    theme.tertiary
                                                };
                                                if icon_button(
                                                    ui,
                                                    Icon::Refresh,
                                                    15.0,
                                                    color,
                                                    "立即检测（Ctrl+R）",
                                                )
                                                .clicked()
                                                {
                                                    self.begin_refresh();
                                                }
                                            });
                                        }
                                    });
                                });
                            #[cfg(test)]
                            ui.ctx().data_mut(|d| {
                                d.insert_temp(
                                    crate::ui::common::modal_id("test-toolbar-pill-rect"),
                                    pill.response.rect,
                                );
                            });
                            #[cfg(not(test))]
                            let _ = pill;
                        }
                    });
                });
            });
    }

    fn channel_gallery(
        &mut self,
        ui: &mut Ui,
        kind: GalleryKind,
        channels: &[Channel],
        total: usize,
        _live_total: usize,
        actions: &mut Vec<ChannelAction>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let live: Vec<&Channel> = channels
            .iter()
            .filter(|channel| channel.is_live_now())
            .collect();
        let others: Vec<&Channel> = channels
            .iter()
            .filter(|channel| !channel.is_live_now())
            .collect();

        if let Some(issue) = self.issue.clone() {
            Frame::NONE
                .inner_margin(Margin {
                    left: 30,
                    right: 30,
                    top: 14,
                    bottom: 0,
                })
                .show(ui, |ui| {
                    if issue_banner(ui, &theme, &issue, font) {
                        self.issue = None;
                    }
                });
        }

        if total == 0 {
            if empty_state(
                ui,
                &theme,
                Icon::PersonAdd,
                "还没有关注的 UP 主",
                "添加 B 站 UID 或直播间链接，开始接收开播提醒。",
                font,
                Some("添加 UP 主…"),
            ) {
                self.add.open = true;
                self.add.focus = true;
                self.add.error = None;
            }
            return;
        }
        if channels.is_empty() {
            let trimmed = self.query.trim();
            empty_state(
                ui,
                &theme,
                Icon::Search,
                "没有匹配的 UP 主",
                &format!("没有与「{trimmed}」相关的结果。"),
                font,
                None,
            );
            return;
        }
        if kind == GalleryKind::Live && live.is_empty() {
            empty_state(
                ui,
                &theme,
                Icon::RadioWaves,
                "当前没有直播",
                "关注的 UP 主开播后会出现在这里。",
                font,
                None,
            );
            return;
        }

        egui::ScrollArea::vertical()
            .id_salt(("gallery-scroll", kind == GalleryKind::Live))
            .auto_shrink([false, false])
            .show(ui, |ui| {
                Frame::NONE
                    .inner_margin(Margin {
                        left: 30,
                        right: 30,
                        top: 22,
                        bottom: 32,
                    })
                    .show(ui, |ui| {
                        ui.set_width(ui.available_width());
                        let avail = ui.available_width();
                        if !live.is_empty() {
                            gallery_section_header(ui, "正在直播", live.len(), &theme, font);
                            ui.add_space(14.0);
                            let (cols, card_w) = live_card_dimensions(avail, font);
                            #[cfg(test)]
                            ui.ctx().data_mut(|d| {
                                d.insert_temp(
                                    crate::ui::common::modal_id("test-live-card-layout"),
                                    (cols, card_w),
                                );
                            });
                            self.live_cards_grid(ui, &live, cols, card_w, actions);
                        }
                        if kind == GalleryKind::All && !others.is_empty() {
                            if !live.is_empty() {
                                ui.add_space(36.0);
                            }
                            let heading = if live.is_empty() {
                                "全部关注"
                            } else {
                                "其他关注"
                            };
                            gallery_section_header(ui, heading, others.len(), &theme, font);
                            ui.add_space(14.0);
                            let (cols, tile_w) = following_tile_dimensions(avail);
                            self.following_tiles_grid(ui, &others, cols, tile_w, actions);
                        }
                    });
            });
    }

    fn live_cards_grid(
        &self,
        ui: &mut Ui,
        channels: &[&Channel],
        columns: usize,
        width: f32,
        actions: &mut Vec<ChannelAction>,
    ) {
        for (index, row) in channels.chunks(columns).enumerate() {
            if index > 0 {
                ui.add_space(LIVE_ROW_GAP);
            }
            ui.horizontal_top(|ui| {
                ui.spacing_mut().item_spacing.x = LIVE_CARD_GAP;
                for channel in row {
                    ui.push_id(("live-card", channel.id()), |ui| {
                        ui.allocate_ui_with_layout(
                            vec2(width, 0.0),
                            Layout::top_down(Align::Min),
                            |ui| {
                                ui.set_width(width);
                                self.live_card(ui, channel, width, actions);
                            },
                        );
                    });
                }
            });
        }
    }

    fn live_card(
        &self,
        ui: &mut Ui,
        channel: &Channel,
        width: f32,
        actions: &mut Vec<ChannelAction>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let room = &channel.room;

        let hover_mem_id = ui.scope_id().with("card-rect");
        let prev_rect = ui.ctx().data(|d| d.get_temp::<Rect>(hover_mem_id));
        let card_hovered = prev_rect.is_some_and(|r| ui.rect_contains_pointer(r));

        let card_inner = ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            let preview_resp =
                live_preview(ui, &self.images, room, width, 12, &theme, font);
            if preview_resp.clicked() {
                actions.push(ChannelAction::OpenUrl(room.web_url()));
            }
            egui::Popup::context_menu(&preview_resp).show(|ui| {
                channel_menu_items(ui, channel, true, &theme, actions);
            });

            ui.horizontal_top(|ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                channel_avatar(ui, &self.images, room, 34.0, false, None, &theme);

                let text_w = (width - 34.0 - 10.0 - 26.0 - 10.0).max(1.0);
                let text_resp = ui
                    .allocate_ui_with_layout(
                        vec2(text_w, 0.0),
                        Layout::top_down(Align::Min),
                        |ui| {
                            ui.set_width(text_w);
                            ui.spacing_mut().item_spacing.y = 3.0;
                            limited_label(
                                ui,
                                RichText::new(room.display_title())
                                    .size(ScaledStyle::Headline.size(font))
                                    .strong()
                                    .color(theme.text),
                                2,
                                false,
                            );
                            limited_label(
                                ui,
                                RichText::new(room.display_name())
                                    .size(font)
                                    .color(theme.secondary),
                                1,
                                false,
                            );
                            if let Some(meta) = room.live_meta(false, self.now.timestamp()) {
                                limited_label(
                                    ui,
                                    RichText::new(meta)
                                        .size(ScaledStyle::Subheadline.size(font))
                                        .color(theme.tertiary),
                                    1,
                                    false,
                                );
                            }
                        },
                    )
                    .response;
                let text_click = ui
                    .interact(
                        text_resp.rect,
                        ui.scope_id().with("open-room-text"),
                        Sense::click(),
                    )
                    .on_hover_cursor(egui::CursorIcon::PointingHand)
                    .on_hover_text(format!("打开 {} 的直播间", room.display_name()));
                if text_click.clicked() {
                    actions.push(ChannelAction::OpenUrl(room.web_url()));
                }
                egui::Popup::context_menu(&text_click).show(|ui| {
                    channel_menu_items(ui, channel, true, &theme, actions);
                });

                let (btn_rect, btn_resp) =
                    ui.allocate_exact_size(vec2(26.0, 26.0), Sense::click());
                let popup_id = egui::Popup::default_response_id(&btn_resp);
                let menu_open = egui::Popup::is_id_open(ui.ctx(), popup_id);
                if card_hovered || btn_resp.hovered() || menu_open {
                    ui.painter()
                        .circle_filled(btn_rect.center(), 13.0, theme.control);
                    paint_icon(
                        ui.painter(),
                        Rect::from_center_size(btn_rect.center(), vec2(14.0, 14.0)),
                        Icon::Ellipsis,
                        theme.secondary,
                    );
                }
                let btn_resp = btn_resp
                    .on_hover_cursor(egui::CursorIcon::PointingHand)
                    .on_hover_text("更多操作");
                egui::Popup::menu(&btn_resp).show(|ui| {
                    channel_menu_items(ui, channel, true, &theme, actions);
                });
            });
        });

        ui.ctx()
            .data_mut(|d| d.insert_temp(hover_mem_id, card_inner.response.rect));
    }

    fn following_tiles_grid(
        &self,
        ui: &mut Ui,
        channels: &[&Channel],
        columns: usize,
        width: f32,
        actions: &mut Vec<ChannelAction>,
    ) {
        for (index, row) in channels.chunks(columns).enumerate() {
            if index > 0 {
                ui.add_space(TILE_ROW_GAP);
            }
            ui.horizontal_top(|ui| {
                ui.spacing_mut().item_spacing.x = TILE_GAP;
                for channel in row {
                    ui.push_id(("tile", channel.id()), |ui| {
                        ui.allocate_ui_with_layout(
                            vec2(width, 0.0),
                            Layout::top_down(Align::Center),
                            |ui| {
                                ui.set_width(width);
                                self.following_tile(ui, channel, width, actions);
                            },
                        );
                    });
                }
            });
        }
    }

    fn following_tile(
        &self,
        ui: &mut Ui,
        channel: &Channel,
        width: f32,
        actions: &mut Vec<ChannelAction>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let room = &channel.room;

        let hover_mem_id = ui.scope_id().with("tile-rect");
        let prev_rect = ui.ctx().data(|d| d.get_temp::<Rect>(hover_mem_id));
        let hovered = prev_rect.is_some_and(|r| ui.rect_contains_pointer(r));

        let inner = Frame::NONE
            .fill(if hovered {
                theme.control
            } else {
                Color32::TRANSPARENT
            })
            .corner_radius(CornerRadius::same(12))
            .inner_margin(Margin::symmetric(6, 8))
            .show(ui, |ui| {
                ui.set_width((width - 12.0).max(1.0));
                ui.vertical_centered(|ui| {
                    ui.spacing_mut().item_spacing.y = 8.0;
                    channel_avatar(ui, &self.images, room, 88.0, false, None, &theme);

                    ui.vertical_centered(|ui| {
                        ui.spacing_mut().item_spacing.y = 3.0;
                        let name_w = ui.available_width();
                        let bell_w = if channel.alerts { 0.0 } else { 15.0 };
                        let name_galley = fitted_text(
                            ui,
                            RichText::new(room.display_name())
                                .size(ScaledStyle::Headline.size(font))
                                .strong()
                                .color(theme.text),
                            (name_w - bell_w).max(1.0),
                            1,
                        );
                        let row_w = name_galley.size().x + bell_w;
                        let row_h = name_galley.size().y.max(14.0);
                        let (row_rect, _) =
                            ui.allocate_exact_size(vec2(row_w, row_h), Sense::hover());
                        ui.painter().galley(
                            pos2(
                                row_rect.left(),
                                row_rect.center().y - name_galley.size().y * 0.5,
                            ),
                            name_galley,
                            theme.text,
                        );
                        if !channel.alerts {
                            let bell_rect = Rect::from_center_size(
                                pos2(row_rect.right() - 6.0, row_rect.center().y),
                                vec2(12.0, 12.0),
                            );
                            paint_icon(ui.painter(), bell_rect, Icon::BellSlash, theme.tertiary);
                        }

                        let cap = fitted_text(
                            ui,
                            RichText::new(channel.tile_caption())
                                .size(ScaledStyle::Subheadline.size(font))
                                .color(theme.secondary),
                            name_w,
                            2,
                        );
                        let cap_h = cap.size().y;
                        let (cap_rect, _) =
                            ui.allocate_exact_size(vec2(name_w, cap_h), Sense::hover());
                        let x = cap_rect.center().x - cap.size().x * 0.5;
                        ui.painter()
                            .galley(pos2(x.max(cap_rect.left()), cap_rect.top()), cap, theme.secondary);
                    });
                });
            });

        ui.ctx()
            .data_mut(|d| d.insert_temp(hover_mem_id, inner.response.rect));

        let tooltip = channel
            .clean_signature()
            .map(str::to_owned)
            .unwrap_or_else(|| room.display_name());
        let tile_resp = ui
            .interact(
                inner.response.rect,
                ui.scope_id().with("tile-click"),
                Sense::click(),
            )
            .on_hover_cursor(egui::CursorIcon::PointingHand)
            .on_hover_text(tooltip);
        if tile_resp.clicked() {
            actions.push(ChannelAction::ShowDetail(channel.id()));
        }
        egui::Popup::context_menu(&tile_resp).show(|ui| {
            channel_menu_items(ui, channel, true, &theme, actions);
        });
    }
}

fn gallery_section_header(ui: &mut Ui, title: &str, count: usize, theme: &Theme, font: f32) {
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 8.0;
        ui.label(
            RichText::new(title)
                .size(ScaledStyle::Title2.size(font))
                .strong()
                .color(theme.text),
        );
        ui.label(
            RichText::new(count.to_string())
                .size(ScaledStyle::Title3.size(font))
                .monospace()
                .color(theme.tertiary),
        );
    });
}

pub fn live_card_dimensions(available: f32, font: f32) -> (usize, f32) {
    let minimum = LIVE_CARD_MIN_WIDTH + (font - 14.0).max(0.0) * 2.0;
    let columns = (((available + LIVE_CARD_GAP) / (minimum + LIVE_CARD_GAP)) as usize).max(1);
    let width = ((available - LIVE_CARD_GAP * (columns - 1) as f32) / columns as f32).max(1.0);
    (columns, width)
}

pub fn following_tile_dimensions(available: f32) -> (usize, f32) {
    let minimum = 128.0;
    let columns = (((available + TILE_GAP) / (minimum + TILE_GAP)) as usize).max(1);
    let width = ((available - TILE_GAP * (columns - 1) as f32) / columns as f32).clamp(1.0, 176.0);
    (columns, width)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn split_view_and_gallery_fit_viewports_with_long_profiles() {
        let ctx = egui::Context::default();
        let creation = eframe::CreationContext::_new_kittest(ctx.clone());
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .unwrap();
        let mut app = App::new(&creation, runtime, Some(Default::default()));
        app.station.preferences.appearance.font_size = 22.0;

        let channels: Vec<Channel> = (1..=13)
            .map(|uid| {
                serde_json::from_value(serde_json::json!({
                    "room": {
                        "uid": uid, "room_id": uid + 100,
                        "uname": "非常长的主播名称 Long creator name".repeat(12),
                        "title": "带有长标题的直播节目 Test stream ".repeat(12),
                        "signature": "需要在有限的行数里显示的简介 Long creator profile. ".repeat(60),
                        "live_status": i32::from(uid == 1),
                        "onlineRankCount": 123456,
                        "area_v2_name": "一个很长很长的二级分区名称".repeat(5),
                    },
                    "checked": 800000000,
                    "unavailable": uid == 3,
                }))
                .unwrap()
            })
            .collect();
        app.station.channels = channels.clone();

        for width in [780.0, 833.0, 1040.0, 1626.0] {
            let height = 700.0;
            let input = egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(width, height),
                )),
                ..Default::default()
            };
            let mut sidebar_status_rect = None;
            let mut sidebar_scroll_rect = None;
            let mut toolbar_pill_rect = None;
            let mut live_card_layout = None;
            let mut frame = ctx.run_ui(input, |ui| {
                app.main_ui(ui);
                sidebar_status_rect = ui.ctx().data(|d| {
                    d.get_temp::<Rect>(crate::ui::common::modal_id("test-sidebar-status-rect"))
                });
                sidebar_scroll_rect = ui.ctx().data(|d| {
                    d.get_temp::<Rect>(crate::ui::common::modal_id("test-sidebar-scroll-rect"))
                });
                toolbar_pill_rect = ui.ctx().data(|d| {
                    d.get_temp::<Rect>(crate::ui::common::modal_id("test-toolbar-pill-rect"))
                });
                live_card_layout = ui.ctx().data(|d| {
                    d.get_temp::<(usize, f32)>(crate::ui::common::modal_id("test-live-card-layout"))
                });
            });
            frame.textures_delta.clear();
            let (actual_cols, actual_card_w) =
                live_card_layout.expect("live card layout recorded");
            assert!(
                actual_cols >= 2 && actual_card_w >= LIVE_CARD_MIN_WIDTH,
                "half-screen and wider viewports must show at least 2 live card columns at width {width}: cols={actual_cols}, card_w={actual_card_w}"
            );
            let rect = sidebar_status_rect.expect("sidebar status bar rect recorded");
            assert!(
                (30.0..=52.0).contains(&rect.height())
                    && rect.bottom() <= height + 0.5
                    && rect.bottom() >= height - 2.0,
                "sidebar status bar must stay compact and anchored to bottom: {rect:?} vs height {height}"
            );
            let scroll = sidebar_scroll_rect.expect("sidebar scroll rect recorded");
            assert!(
                scroll.height() >= height - 60.0,
                "sidebar scroll area must not be obscured: {scroll:?} vs height {height}"
            );
            let pill = toolbar_pill_rect.expect("toolbar pill rect recorded");
            assert!(
                pill.width() <= 90.0,
                "toolbar action pill must stay compact instead of spanning the row: {pill:?}"
            );

            let (live_cols, card_width) = live_card_dimensions(width, 22.0);
            assert!(live_cols >= 2 && card_width >= LIVE_CARD_MIN_WIDTH);
            let (tile_cols, tile_width) = following_tile_dimensions(width);
            assert!(tile_cols >= 4 && tile_width <= 176.0);
        }

        app.selection = SidebarItem::Channel(1);
        let input = egui::RawInput {
            screen_rect: Some(egui::Rect::from_min_size(
                egui::Pos2::ZERO,
                egui::vec2(1040.0, 700.0),
            )),
            ..Default::default()
        };
        let mut frame = ctx.run_ui(input, |ui| {
            app.main_ui(ui);
        });
        frame.textures_delta.clear();

        app.selection = SidebarItem::Live;
        let input = egui::RawInput {
            screen_rect: Some(egui::Rect::from_min_size(
                egui::Pos2::ZERO,
                egui::vec2(1040.0, 700.0),
            )),
            ..Default::default()
        };
        let mut frame = ctx.run_ui(input, |ui| {
            app.main_ui(ui);
        });
        frame.textures_delta.clear();

        app.selection = SidebarItem::Timeline;
        let input = egui::RawInput {
            screen_rect: Some(egui::Rect::from_min_size(
                egui::Pos2::ZERO,
                egui::vec2(1040.0, 700.0),
            )),
            ..Default::default()
        };
        let mut timeline_pill_rect = None;
        let mut frame = ctx.run_ui(input, |ui| {
            app.main_ui(ui);
            timeline_pill_rect = ui.ctx().data(|d| {
                d.get_temp::<Rect>(crate::ui::common::modal_id("test-timeline-pill-rect"))
            });
        });
        frame.textures_delta.clear();
        let t_pill = timeline_pill_rect.expect("timeline toolbar pill rect recorded");
        assert!(
            t_pill.width() <= 160.0,
            "timeline action pill must stay compact instead of spanning the row: {t_pill:?}"
        );

        app.open_settings();
        for tab in [
            crate::app::SettingsTab::Notifications,
            crate::app::SettingsTab::Appearance,
            crate::app::SettingsTab::Backup,
        ] {
            app.settings_tab = tab;
            let input = egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(1040.0, 700.0),
                )),
                ..Default::default()
            };
            let mut frame = ctx.run_ui(input, |ui| {
                app.main_ui(ui);
                app.dialogs_ui(ui.ctx());
            });
            frame.textures_delta.clear();
        }
    }

    #[test]
    fn live_cards_show_at_least_two_columns_in_half_screen() {
        for font in [14.0, 22.0] {
            let (cols, card_w) = live_card_dimensions(539.0, font);
            assert_eq!(cols, 2);
            assert!(card_w > 255.0);

            let (min_cols, min_w) = live_card_dimensions(484.0, font);
            assert!(min_cols >= 2 && min_w >= LIVE_CARD_MIN_WIDTH);
        }

        let (wide_sb_cols, wide_sb_w) = live_card_dimensions(453.0, 14.0);
        assert!(wide_sb_cols >= 2 && wide_sb_w >= LIVE_CARD_MIN_WIDTH);

        let (narrow_cols, narrow_w) = live_card_dimensions(300.0, 14.0);
        assert_eq!(narrow_cols, 1);
        assert_eq!(narrow_w, 300.0);
    }
}
