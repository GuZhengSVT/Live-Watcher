//! Main window: toolbar, responsive channel cards, and status bar.

use egui::{Align, Color32, FontId, Frame, Layout, RichText, Sense, Ui};
use livewatcher_core::{Channel, Room};

use crate::app::{App, Page};
use crate::theme;
use crate::ui::common::{
    accent_button, empty_state, fitted_text, flat_button, ghost_button, hairline, limited_label,
    muted_label, section_title,
};

const OUTER_MARGIN: i8 = 26;
const CARD_GAP: f32 = 16.0;
const CARD_RADIUS: u8 = 13;
const CARD_PADDING: i8 = 14;

enum CardAction {
    Open(String),
    Schedule(i64),
    Rules(i64),
    Toggle(i64),
    Remove(i64),
}

impl App {
    pub fn main_ui(&mut self, ui: &mut Ui) {
        ui.spacing_mut().item_spacing = egui::vec2(8.0, 0.0);
        self.header(ui);
        self.tab_bar(ui);
        hairline(ui, &self.theme);
        if self.page == Page::Timeline {
            self.timeline_ui(ui, None);
            return;
        }
        let font = self.station.preferences.appearance.font_size as f32;
        let content_height = (ui.available_height() - (font + 30.0).max(48.0)).max(0.0);
        egui::ScrollArea::vertical()
            .id_salt("channel-scroll")
            .auto_shrink([false, false])
            .max_height(content_height)
            .show(ui, |ui| {
                Frame::NONE
                    .inner_margin(egui::Margin::symmetric(OUTER_MARGIN, 18))
                    .show(ui, |ui| self.channel_list(ui));
            });
        self.footer(ui);
    }

    fn header(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        Frame::NONE
            .inner_margin(egui::Margin::symmetric(OUTER_MARGIN, 16))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    let (mark, _) = ui.allocate_exact_size(egui::vec2(27.0, 27.0), Sense::hover());
                    theme::paint_aster(ui.painter(), mark, theme.accent);
                    ui.add_space(3.0);
                    ui.label(theme::wordmark(font + 10.0, theme.text));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if accent_button(ui, "＋ 添加 UP 主", &theme).clicked() {
                            self.add.open = true;
                            self.add.focus = true;
                            self.add.error = None;
                        }
                        if ghost_button(ui, "设置", &theme).clicked() {
                            self.open_settings();
                        }
                    });
                });
            });
    }

    fn tab_bar(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        Frame::NONE
            .inner_margin(egui::Margin::symmetric(OUTER_MARGIN, 0))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    let count = self.station.channels.len();
                    for (page, label) in [
                        (Page::All, format!("全部关注  {count}")),
                        (Page::Timeline, "时间线".to_owned()),
                    ] {
                        let selected = self.page == page;
                        let ink = if selected {
                            theme.text
                        } else {
                            theme.secondary
                        };
                        let response = ui.add(
                            egui::Button::new(RichText::new(label).size(font + 1.0).color(ink))
                                .frame(false)
                                .selected(selected)
                                .min_size(egui::vec2(0.0, font + 20.0)),
                        );
                        if selected {
                            ui.painter().hline(
                                response.rect.x_range(),
                                response.rect.bottom() - 1.0,
                                egui::Stroke::new(2.0, theme.accent),
                            );
                        }
                        if response.clicked() {
                            self.page = page;
                        }
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if self.page == Page::All {
                            let label = if self.refreshing {
                                "检测中…"
                            } else {
                                "↻ 立即检测"
                            };
                            if ui
                                .add_enabled(
                                    !self.refreshing && self.readable && count > 0,
                                    egui::Button::new(
                                        RichText::new(label).size(font).color(theme.secondary),
                                    )
                                    .frame(false),
                                )
                                .clicked()
                            {
                                self.begin_refresh();
                            }
                        }
                    });
                });
            });
    }

    fn channel_list(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;

        if let Some(issue) = &self.issue {
            let mut dismiss = false;
            Frame::NONE
                .fill(theme.card)
                .stroke(theme.stroke())
                .corner_radius(8)
                .inner_margin(12)
                .show(ui, |ui| {
                    ui.horizontal(|ui| {
                        // Allocate the dismiss control before giving the message its wrapping width.
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            dismiss = flat_button(ui, "×", theme.secondary, font + 2.0)
                                .on_hover_text("关闭提示")
                                .clicked();
                            ui.allocate_ui_with_layout(
                                egui::vec2(ui.available_width().max(0.0), 0.0),
                                Layout::top_down(Align::Min),
                                |ui| muted_label(ui, issue, &theme, font),
                            );
                        });
                    });
                });
            if dismiss {
                self.issue = None;
            }
            ui.add_space(14.0);
        }

        let channels = self.station.ordered();
        if channels.is_empty() {
            empty_state(
                ui,
                &theme,
                "还没有关注的 UP 主",
                "添加 B 站 UID 或直播间链接，开始接收开播提醒。",
                font,
            );
            ui.vertical_centered(|ui| {
                ui.add_space(12.0);
                if accent_button(ui, "添加第一位 UP 主", &theme).clicked() {
                    self.add.open = true;
                    self.add.focus = true;
                }
            });
            return;
        }

        // Both sections share the same columns, including a row with only one live channel.
        let (columns, width) = card_dimensions(ui.available_width(), font);
        let live_count = channels
            .iter()
            .take_while(|channel| !channel.unavailable && channel.room.is_live())
            .count();
        let (live, others) = channels.split_at(live_count);
        let mut actions = Vec::new();
        if !live.is_empty() {
            self.cards(ui, live, columns, width, &mut actions);
        }
        if !others.is_empty() {
            if !live.is_empty() {
                ui.add_space(18.0);
                section_title(ui, "其他关注", &theme, font);
                ui.add_space(10.0);
            }
            self.cards(ui, others, columns, width, &mut actions);
        }
        for action in actions {
            match action {
                CardAction::Open(url) => self.open_url(url),
                CardAction::Schedule(uid) => self.schedule_modal = Some(uid),
                CardAction::Rules(uid) => self.rules_dialog = Some(uid),
                CardAction::Toggle(uid) => self.toggle_alerts(uid),
                CardAction::Remove(uid) => self.removing_channel = Some(uid),
            }
        }
    }

    fn cards(
        &self,
        ui: &mut Ui,
        channels: &[Channel],
        columns: usize,
        width: f32,
        actions: &mut Vec<CardAction>,
    ) {
        for (index, row) in channels.chunks(columns).enumerate() {
            if index > 0 {
                ui.add_space(CARD_GAP);
            }
            let show_checked = row.iter().any(|channel| channel.unavailable);
            ui.horizontal_top(|ui| {
                ui.spacing_mut().item_spacing.x = CARD_GAP;
                for channel in row {
                    ui.push_id(channel.id(), |ui| {
                        ui.allocate_ui_with_layout(
                            egui::vec2(width, 0.0),
                            Layout::top_down(Align::Min),
                            |ui| {
                                ui.set_width(width);
                                self.card(ui, channel, show_checked, actions);
                            },
                        );
                    });
                }
            });
        }
    }

    fn card(
        &self,
        ui: &mut Ui,
        channel: &Channel,
        show_checked: bool,
        actions: &mut Vec<CardAction>,
    ) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let room = &channel.room;
        let live = !channel.unavailable && room.is_live();
        Frame::NONE
            .fill(theme.card)
            .stroke(if live {
                theme.accent_stroke()
            } else {
                theme.stroke()
            })
            .corner_radius(CARD_RADIUS)
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.spacing_mut().item_spacing.y = 0.0;
                let body = ui.vertical(|ui| {
                    if live {
                        self.live_preview(ui, room, font);
                    }
                    Frame::NONE.inner_margin(CARD_PADDING).show(ui, |ui| {
                        ui.spacing_mut().item_spacing = egui::vec2(8.0, 7.0);
                        self.identity(ui, channel, live, font);
                        if live {
                            limited_label(
                                ui,
                                RichText::new(room.display_title())
                                    .size(font + 3.0)
                                    .strong()
                                    .color(theme.text),
                                2,
                                true,
                            );
                            self.live_metadata(ui, room, font);
                        } else {
                            let signature = room
                                .signature
                                .as_deref()
                                .map(str::trim)
                                .filter(|value| !value.is_empty())
                                .unwrap_or("暂无个性签名");
                            limited_label(
                                ui,
                                RichText::new(signature).size(font).color(theme.secondary),
                                3,
                                true,
                            );
                            if show_checked {
                                let checked = if channel.unavailable {
                                    format!("最近成功检测 · {}", channel.checked)
                                } else {
                                    String::new()
                                };
                                limited_label(
                                    ui,
                                    RichText::new(checked)
                                        .size(font - 2.0)
                                        .color(theme.secondary),
                                    1,
                                    true,
                                );
                            }
                        }
                    });
                });
                let link = ui
                    .interact(
                        body.response.rect,
                        ui.scope_id().with("live-room"),
                        Sense::click(),
                    )
                    .on_hover_cursor(egui::CursorIcon::PointingHand)
                    .on_hover_text(format!("打开 {} 的直播间", room.display_name()));
                link.widget_info(|| {
                    egui::WidgetInfo::labeled(egui::Role::Link, true, room.display_name())
                });
                if link.clicked() {
                    actions.push(CardAction::Open(room.web_url()));
                }
                hairline(ui, &theme);
                Frame::NONE
                    .inner_margin(egui::Margin::symmetric(8, 4))
                    .show(ui, |ui| {
                        ui.horizontal(|ui| {
                            if flat_button(ui, "动态", theme.secondary, font - 1.0).clicked() {
                                actions.push(CardAction::Open(room.dynamic_url()));
                            }
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.menu_button(RichText::new("…").size(font + 2.0), |ui| {
                                    if ui.button("提醒设置").clicked() {
                                        actions.push(CardAction::Rules(channel.id()));
                                        ui.close();
                                    }
                                    let label = if channel.alerts {
                                        "关闭该 UP 主提醒"
                                    } else {
                                        "开启该 UP 主提醒"
                                    };
                                    if ui.button(label).clicked() {
                                        actions.push(CardAction::Toggle(channel.id()));
                                        ui.close();
                                    }
                                    if ui.button("移除关注").clicked() {
                                        actions.push(CardAction::Remove(channel.id()));
                                        ui.close();
                                    }
                                })
                                .response
                                .on_hover_text("更多操作");
                                if flat_button(ui, "周表", theme.secondary, font - 1.0).clicked()
                                {
                                    actions.push(CardAction::Schedule(channel.id()));
                                }
                            });
                        });
                    });
            });
    }

    fn identity(&self, ui: &mut Ui, channel: &Channel, live: bool, font: f32) {
        const AVATAR: f32 = 34.0;
        const GAP: f32 = 8.0;
        let theme = self.theme;
        let room = &channel.room;
        let caption = if channel.unavailable {
            "待确认"
        } else {
            room.status_label()
        };
        let (fill, ink) = if live {
            (theme.accent, theme.on_accent)
        } else {
            (theme.page, theme.secondary)
        };
        let badge_text =
            ui.painter()
                .layout_no_wrap(caption.to_owned(), FontId::proportional(font - 2.0), ink);
        let badge_size = badge_text.size() + egui::vec2(16.0, 6.0);
        let arrow = ui.painter().layout_no_wrap(
            "↗".to_owned(),
            FontId::proportional(font - 3.0),
            theme.secondary,
        );
        let width = ui.available_width();
        let name = fitted_text(
            ui,
            RichText::new(room.display_name())
                .size(font)
                .strong()
                .color(theme.text),
            width - AVATAR - badge_size.x - arrow.size().x - 3.0 * GAP,
            2,
        );
        let name_height = 2.0 * ui.fonts_mut(|fonts| fonts.row_height(&FontId::proportional(font)));
        let height = AVATAR.max(name_height).max(badge_size.y);
        let (row, _) = ui.allocate_exact_size(egui::vec2(width, height), Sense::hover());

        let avatar = egui::Rect::from_center_size(
            egui::pos2(row.left() + AVATAR / 2.0, row.center().y),
            egui::Vec2::splat(AVATAR),
        );
        if let Some(texture) = self.images.avatar(room.uid) {
            let sized = egui::load::SizedTexture::new(texture.id(), texture.size_vec2());
            egui::Image::new(sized)
                .corner_radius(17)
                .paint_at(ui, avatar);
        } else {
            crate::images::paint_initial(ui, avatar, &room.display_name(), theme);
        }
        paint_centered_text(ui, row, avatar.right() + GAP, name, theme.text);
        let badge_end = row.right() - arrow.size().x - GAP;
        let badge = egui::Rect::from_center_size(
            egui::pos2(badge_end - badge_size.x / 2.0, row.center().y),
            badge_size,
        );
        ui.painter().rect_filled(badge, 12, fill);
        paint_centered_text(ui, row, badge.left() + 8.0, badge_text, ink);
        paint_centered_text(ui, row, badge_end + GAP, arrow, theme.secondary);
    }

    fn live_metadata(&self, ui: &mut Ui, room: &Room, font: f32) {
        let ink = self.theme.secondary;
        let size = font - 2.0;
        let count = ui.painter().layout_no_wrap(
            Room::online_rank_label(room.online_rank_count),
            FontId::monospace(size),
            ink,
        );
        let width = ui.available_width();
        let category = fitted_text(
            ui,
            RichText::new(&room.subcategory).size(size).color(ink),
            width - count.size().x - 8.0,
            1,
        );
        let height = count.size().y.max(category.size().y);
        let (row, response) = ui.allocate_exact_size(egui::vec2(width, height), Sense::hover());
        response.on_hover_text("B 站公开在线榜人数");
        paint_centered_text(ui, row, row.left(), category, ink);
        paint_centered_text(ui, row, row.right() - count.size().x, count, ink);
    }

    fn live_preview(&self, ui: &mut Ui, room: &Room, font: f32) {
        let width = ui.available_width().max(1.0);
        let (rect, _) =
            ui.allocate_exact_size(egui::vec2(width, width * 9.0 / 16.0), Sense::hover());
        let corners = egui::CornerRadius {
            nw: CARD_RADIUS - 1,
            ne: CARD_RADIUS - 1,
            sw: 0,
            se: 0,
        };
        ui.painter().rect_filled(rect, corners, self.theme.page);
        if let Some((texture, is_cover)) = self.images.preview(room.uid) {
            crate::images::paint_cover(ui, rect, texture, corners);
            let caption = if is_cover {
                "直播间封面 · 非实时"
            } else {
                "最近直播画面"
            };
            let text = ui.painter().layout_no_wrap(
                caption.to_owned(),
                FontId::proportional(font - 2.0),
                Color32::WHITE,
            );
            let padding = egui::vec2(7.0, 4.0);
            let caption = egui::Rect::from_min_size(
                rect.left_bottom() + egui::vec2(9.0, -9.0 - text.size().y - 2.0 * padding.y),
                text.size() + 2.0 * padding,
            );
            ui.painter()
                .rect_filled(caption, 8.0, Color32::from_black_alpha(205));
            ui.painter()
                .galley(caption.min + padding, text, Color32::WHITE);
        } else {
            ui.painter().text(
                rect.center(),
                egui::Align2::CENTER_CENTER,
                "直播画面暂不可用",
                FontId::proportional(font - 1.0),
                self.theme.secondary,
            );
        }
    }

    fn footer(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        hairline(ui, &theme);
        egui::Frame::NONE
            .inner_margin(egui::Margin::symmetric(32, 10))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    let color = if self.station.channels.is_empty() {
                        theme.secondary
                    } else {
                        theme.accent
                    };
                    let (rect, _) = ui.allocate_exact_size(egui::vec2(6.0, 6.0), Sense::hover());
                    ui.painter().circle_filled(rect.center(), 3.0, color);
                    let label = match self.station.last_check {
                        Some(last) => format!("上次检测 {}", last.to_local().format("%H:%M:%S")),
                        None => "等待添加关注".to_owned(),
                    };
                    ui.label(RichText::new(label).size(font - 2.0).color(theme.secondary));
                    ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                        if self.tray.is_none()
                            && flat_button(ui, "退出", theme.secondary, (font - 2.0).max(9.0))
                                .clicked()
                        {
                            self.quit = true;
                        }
                        let mut choose: Option<crate::app::WidgetSize> = None;
                        let mut toggle = false;
                        ui.menu_button(
                            RichText::new("桌面小组件")
                                .size((font - 2.0).max(9.0))
                                .color(theme.secondary),
                            |ui| {
                                if ui
                                    .button(if self.widget.visible {
                                        "隐藏悬浮小组件"
                                    } else {
                                        "显示悬浮小组件"
                                    })
                                    .clicked()
                                {
                                    toggle = true;
                                    ui.close();
                                }
                                ui.separator();
                                for size in crate::app::WidgetSize::ALL {
                                    if ui
                                        .selectable_label(self.widget.size == size, size.label())
                                        .clicked()
                                    {
                                        choose = Some(size);
                                        ui.close();
                                    }
                                }
                                ui.separator();
                                ui.label("在桌面上显示正在直播的 UP 主。");
                            },
                        );
                        if toggle {
                            self.widget.visible = !self.widget.visible;
                        }
                        if let Some(size) = choose {
                            self.widget.size = size;
                            self.widget.page = 0;
                            self.widget.visible = true;
                        }
                    });
                });
            });
    }
}

fn card_dimensions(available: f32, font: f32) -> (usize, f32) {
    let minimum = 266.0 + (font - 14.0).max(0.0) * 2.0;
    let columns = (((available + CARD_GAP) / (minimum + CARD_GAP)) as usize).max(1);
    let width = (available - CARD_GAP * (columns - 1) as f32) / columns as f32;
    (columns, width.clamp(1.0, 360.0))
}

fn paint_centered_text(
    ui: &Ui,
    row: egui::Rect,
    left: f32,
    text: std::sync::Arc<egui::Galley>,
    ink: Color32,
) {
    let y = row.center().y - text.size().y / 2.0;
    ui.painter().galley(egui::pos2(left, y), text, ink);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cards_fit_the_viewport_with_a_single_live_room_and_long_profiles() {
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
            })).unwrap()
            })
            .collect();
        for width in [608.0, 848.0, 1626.0] {
            let input = egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(width, 900.0),
                )),
                ..Default::default()
            };
            let mut frame = ctx.run_ui(input, |ui| {
                ui.set_width(width);
                let (columns, card_width) = card_dimensions(width, 22.0);
                assert!(columns >= 2 && card_width <= 360.0);
                let single = ui
                    .scope(|ui| {
                        app.cards(ui, &channels[..1], columns, card_width, &mut Vec::new());
                    })
                    .response
                    .rect;
                assert!(
                    single.width() <= card_width + 1.0,
                    "{single:?} vs {card_width}"
                );
                assert!(single.height() < 475.0, "{single:?}");
                let others = ui
                    .scope(|ui| {
                        app.cards(ui, &channels[1..], columns, card_width, &mut Vec::new());
                    })
                    .response
                    .rect;
                assert!(others.width() <= width + 1.0, "{others:?} vs {width}");
                assert!(
                    others.height() < 280.0 * 12_usize.div_ceil(columns) as f32,
                    "{others:?}"
                );
            });
            frame.textures_delta.clear();
        }
    }
}
