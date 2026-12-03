//! Per-channel detail view (1.0.5), matching macOS ChannelDetail and Android ChannelDetailPage.

use std::collections::HashSet;

use chrono::{DateTime, Datelike, Duration, Utc};
use chrono_tz::Tz;
use egui::{vec2, Align, CornerRadius, FontId, Layout, Margin, RichText, Sense, Stroke, Ui};
use livewatcher_core::{
    ics::system_timezone, schedule::timeline_entries, Channel, ScheduleSubscription, TimelineEntry,
    Week,
};

use crate::app::{App, SidebarItem};
use crate::theme::{self, ScaledStyle, Theme};
use crate::ui::common::{
    action_pill_button, channel_avatar, channel_menu_items, divider, grouped_box, live_preview,
    muted_label, paint_live_badge, secondary_button, toggle_switch, ChannelAction,
};
use crate::ui::icons::{paint_icon, Icon};

pub struct UpcomingCache {
    channel_id: i64,
    revision: u64,
    minute: i64,
    has_feeds: bool,
    entries: Vec<TimelineEntry>,
}

impl App {
    pub fn channel_detail_ui(
        &mut self,
        ui: &mut Ui,
        uid: i64,
        actions: &mut Vec<ChannelAction>,
    ) {
        let Some(channel) = self
            .station
            .channels
            .iter()
            .find(|channel| channel.id() == uid)
            .cloned()
        else {
            self.selection = SidebarItem::All;
            return;
        };

        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let global_alerts = self.station.preferences.alerts;
        let tz = system_timezone();
        let now = self.now;
        let minute = now.timestamp().div_euclid(60);
        let revision = self.schedules.revision();

        let refresh_upcoming = self.upcoming_cache.as_ref().is_none_or(|cache| {
            cache.channel_id != uid || cache.revision != revision || cache.minute != minute
        });
        if refresh_upcoming {
            let (has_feeds, entries) = compute_upcoming(
                uid,
                &self.schedules.subscriptions,
                &self.station.channels,
                now,
                tz,
            );
            self.upcoming_cache = Some(UpcomingCache {
                channel_id: uid,
                revision,
                minute,
                has_feeds,
                entries,
            });
        }
        let upcoming = self
            .upcoming_cache
            .as_ref()
            .expect("upcoming cache just updated");

        egui::ScrollArea::vertical()
            .id_salt(("channel-detail", uid))
            .auto_shrink([false, false])
            .show(ui, |ui| {
                egui::Frame::NONE
                    .inner_margin(Margin::symmetric(34, 28))
                    .show(ui, |ui| {
                        let max_w = ui.available_width().min(820.0);
                        ui.allocate_ui_with_layout(
                            vec2(max_w, 0.0),
                            Layout::top_down(Align::Min),
                            |ui| {
                                ui.set_width(max_w);
                                ui.spacing_mut().item_spacing.y = 26.0;

                                detail_header(ui, self, &channel, &theme, font, actions);

                                if channel.is_live_now() {
                                    detail_live_panel(ui, self, &channel, &theme, font, actions);
                                }

                                detail_reminders(
                                    ui,
                                    &channel,
                                    global_alerts,
                                    &theme,
                                    font,
                                    actions,
                                );

                                detail_upcoming(
                                    ui,
                                    uid,
                                    upcoming.has_feeds,
                                    &upcoming.entries,
                                    now,
                                    tz,
                                    &theme,
                                    font,
                                    actions,
                                );

                                detail_footnote(ui, &channel, &theme, font);
                            },
                        );
                    });
            });
    }
}

fn compute_upcoming(
    uid: i64,
    subscriptions: &[ScheduleSubscription],
    channels: &[Channel],
    now: DateTime<Utc>,
    tz: Tz,
) -> (bool, Vec<TimelineEntry>) {
    let channel_feeds: Vec<&ScheduleSubscription> = subscriptions
        .iter()
        .filter(|feed| feed.record.channel_id == Some(uid))
        .collect();
    if channel_feeds.is_empty() {
        return (false, Vec::new());
    }
    let today = now.with_timezone(&tz).date_naive();
    let w0 = Week::containing(today, tz);
    let w1 = w0.next();
    let w2 = w1.next();
    let cutoff = now + Duration::days(14);
    let mut collected = Vec::new();
    let mut seen = HashSet::new();
    for week in [&w0, &w1, &w2] {
        for entry in timeline_entries(channel_feeds.iter().copied(), week, channels) {
            if !entry.has_ended(now) && entry.occurrence.start < cutoff {
                let key = (
                    entry.source_id,
                    entry.occurrence.start.timestamp_micros(),
                    entry.occurrence.title.clone(),
                );
                if seen.insert(key) {
                    collected.push(entry);
                }
            }
        }
    }
    collected.sort_by(|a, b| {
        a.occurrence
            .start
            .cmp(&b.occurrence.start)
            .then_with(|| a.occurrence.title.cmp(&b.occurrence.title))
            .then_with(|| a.source_id.cmp(&b.source_id))
    });
    collected.truncate(5);
    (true, collected)
}

fn detail_header(
    ui: &mut Ui,
    app: &App,
    channel: &Channel,
    theme: &Theme,
    font: f32,
    actions: &mut Vec<ChannelAction>,
) {
    let room = &channel.room;
    let live = channel.is_live_now();
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 24.0;
        channel_avatar(ui, &app.images, room, 116.0, live, None, theme);

        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 8.0;

            if live {
                let (rect, _) = ui.allocate_exact_size(vec2(44.0, 20.0), Sense::hover());
                paint_live_badge(ui.painter(), rect.min, font, theme.live);
            } else {
                let label = ui.painter().layout_no_wrap(
                    channel.status_text().to_owned(),
                    FontId::proportional(ScaledStyle::Footnote.size(font)),
                    theme.secondary,
                );
                let pad = vec2(8.0, 3.0);
                let (rect, _) = ui.allocate_exact_size(label.size() + pad * 2.0, Sense::hover());
                ui.painter().rect_filled(
                    rect,
                    CornerRadius::same((rect.height() * 0.5).ceil() as u8),
                    theme.control,
                );
                ui.painter().galley(rect.min + pad, label, theme.secondary);
            }

            ui.add(
                egui::Label::new(
                    RichText::new(room.display_name())
                        .size(ScaledStyle::LargeTitle.size(font))
                        .strong()
                        .color(theme.text),
                )
                .wrap()
                .selectable(true),
            );

            if let Some(signature) = channel.clean_signature() {
                ui.add(
                    egui::Label::new(RichText::new(signature).size(font).color(theme.secondary))
                        .wrap()
                        .selectable(true),
                );
            }

            ui.add_space(4.0);
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                let (watch_icon, watch_label) = if live {
                    (Icon::Play, "观看直播")
                } else {
                    (Icon::PlayRect, "打开直播间")
                };
                if action_pill_button(ui, watch_icon, watch_label, true, theme).clicked() {
                    actions.push(ChannelAction::OpenUrl(room.web_url()));
                }
                if action_pill_button(ui, Icon::Bubble, "动态", false, theme).clicked() {
                    actions.push(ChannelAction::OpenUrl(room.dynamic_url()));
                }
                if action_pill_button(ui, Icon::Calendar, "周表", false, theme).clicked() {
                    actions.push(ChannelAction::Schedule(channel.id()));
                }
                let more_btn = ui.add(
                    egui::Button::new(RichText::new("…").size(font + 1.0).color(theme.text))
                        .fill(theme.control)
                        .stroke(Stroke::new(0.5, theme.hairline))
                        .corner_radius(CornerRadius::same(8))
                        .min_size(vec2(32.0, 30.0)),
                );
                let more_btn = more_btn.on_hover_text("更多操作");
                egui::Popup::menu(&more_btn).show(|ui| {
                    channel_menu_items(ui, channel, false, theme, actions);
                });
            });
        });
    });
}

fn detail_live_panel(
    ui: &mut Ui,
    app: &App,
    channel: &Channel,
    theme: &Theme,
    font: f32,
    actions: &mut Vec<ChannelAction>,
) {
    let room = &channel.room;
    ui.vertical(|ui| {
        ui.spacing_mut().item_spacing.y = 10.0;
        ui.label(
            RichText::new("正在直播")
                .size(ScaledStyle::Title3.size(font))
                .strong()
                .color(theme.text),
        );
        let preview_width = ui.available_width().min(640.0);
        if live_preview(ui, &app.images, room, preview_width, 14, theme, font).clicked() {
            actions.push(ChannelAction::OpenUrl(room.web_url()));
        }
        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 4.0;
            ui.add(
                egui::Label::new(
                    RichText::new(room.display_title())
                        .size(ScaledStyle::Title3.size(font))
                        .strong()
                        .color(theme.text),
                )
                .wrap()
                .selectable(true),
            );
            if let Some(meta) = room.live_meta(true, app.now.timestamp()) {
                ui.add(
                    egui::Label::new(RichText::new(meta).size(font).color(theme.secondary)).wrap(),
                );
            }
        });
    });
}

fn detail_reminders(
    ui: &mut Ui,
    channel: &Channel,
    global_alerts: bool,
    theme: &Theme,
    font: f32,
    actions: &mut Vec<ChannelAction>,
) {
    ui.vertical(|ui| {
        ui.spacing_mut().item_spacing.y = 10.0;
        ui.label(
            RichText::new("开播提醒")
                .size(ScaledStyle::Title3.size(font))
                .strong()
                .color(theme.text),
        );
        grouped_box(ui, theme, |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.spacing_mut().item_spacing.y = 2.0;
                    ui.label(RichText::new("此 UP 主的开播提醒").size(font).color(theme.text));
                    let sub = if global_alerts {
                        "开播时发送桌面通知。"
                    } else {
                        "全局开播通知已关闭，此处设置会保留。"
                    };
                    ui.label(
                        RichText::new(sub)
                            .size(ScaledStyle::Subheadline.size(font))
                            .color(theme.secondary),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let mut alerts = channel.alerts;
                    if toggle_switch(ui, &mut alerts, theme, true).changed() {
                        actions.push(ChannelAction::ToggleAlerts(channel.id()));
                    }
                });
            });

            divider(ui, theme);

            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.spacing_mut().item_spacing.y = 2.0;
                    ui.label(RichText::new("分区规则").size(font).color(theme.text));
                    let sub = if channel.category_rules.is_none() {
                        "跟随全局设置"
                    } else {
                        "使用自定义分区"
                    };
                    ui.label(
                        RichText::new(sub)
                            .size(ScaledStyle::Subheadline.size(font))
                            .color(theme.secondary),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if secondary_button(ui, "提醒设置…", theme).clicked() {
                        actions.push(ChannelAction::Rules(channel.id()));
                    }
                });
            });
        });
    });
}

#[allow(clippy::too_many_arguments)]
fn detail_upcoming(
    ui: &mut Ui,
    uid: i64,
    has_feeds: bool,
    entries: &[TimelineEntry],
    now: DateTime<Utc>,
    tz: Tz,
    theme: &Theme,
    font: f32,
    actions: &mut Vec<ChannelAction>,
) {
    ui.vertical(|ui| {
        ui.spacing_mut().item_spacing.y = 10.0;
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("近期日程")
                    .size(ScaledStyle::Title3.size(font))
                    .strong()
                    .color(theme.text),
            );
            if has_feeds {
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if ui
                        .add(
                            egui::Button::new(
                                RichText::new("查看周表")
                                    .size(font)
                                    .color(theme.accent),
                            )
                            .frame(false),
                        )
                        .on_hover_cursor(egui::CursorIcon::PointingHand)
                        .clicked()
                    {
                        actions.push(ChannelAction::Schedule(uid));
                    }
                });
            }
        });

        grouped_box(ui, theme, |ui| {
            if !has_feeds {
                ui.horizontal(|ui| {
                    let (icon_rect, _) = ui.allocate_exact_size(vec2(24.0, 24.0), Sense::hover());
                    paint_icon(ui.painter(), icon_rect, Icon::CalendarAdd, theme.accent);
                    ui.add_space(4.0);
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if secondary_button(ui, "导入订阅…", theme).clicked() {
                            actions.push(ChannelAction::ImportSchedule(uid));
                        }
                        ui.allocate_ui_with_layout(
                            vec2(ui.available_width().max(1.0), 0.0),
                            Layout::top_down(Align::Min),
                            |ui| {
                                ui.spacing_mut().item_spacing.y = 2.0;
                                ui.label(
                                    RichText::new("尚未关联周表")
                                        .size(font)
                                        .color(theme.text),
                                );
                                muted_label(
                                    ui,
                                    "导入 ICS 订阅后，近期日程会显示在这里。",
                                    theme,
                                    ScaledStyle::Subheadline.size(font),
                                );
                            },
                        );
                    });
                });
            } else if entries.is_empty() {
                ui.label(
                    RichText::new("未来两周暂无日程")
                        .size(font)
                        .color(theme.secondary),
                );
            } else {
                for (index, entry) in entries.iter().enumerate() {
                    if index > 0 {
                        divider(ui, theme);
                    }
                    let local_start = entry.occurrence.start.with_timezone(&tz);
                    let date_label = format!(
                        "{} {}",
                        theme::month_day_label(local_start.date_naive()),
                        theme::short_weekday_label(local_start.weekday())
                    );
                    let time_label = if entry.occurrence.all_day {
                        "全天".to_owned()
                    } else {
                        local_start.format("%H:%M").to_string()
                    };
                    let ongoing = entry.is_ongoing(now);
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = 14.0;
                        ui.allocate_ui_with_layout(
                            vec2(106.0, 0.0),
                            Layout::left_to_right(Align::Center),
                            |ui| {
                                ui.set_width(106.0);
                                ui.label(
                                    RichText::new(date_label)
                                        .size(font)
                                        .monospace()
                                        .color(theme.secondary),
                                );
                            },
                        );
                        ui.allocate_ui_with_layout(
                            vec2(48.0, 0.0),
                            Layout::left_to_right(Align::Center),
                            |ui| {
                                ui.set_width(48.0);
                                ui.label(
                                    RichText::new(time_label)
                                        .size(font)
                                        .monospace()
                                        .color(theme.secondary),
                                );
                            },
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if ongoing {
                                ui.label(
                                    RichText::new("进行中")
                                        .size(ScaledStyle::Subheadline.size(font))
                                        .strong()
                                        .color(theme.accent),
                                );
                            }
                            ui.allocate_ui_with_layout(
                                vec2(ui.available_width().max(1.0), 0.0),
                                Layout::top_down(Align::Min),
                                |ui| {
                                    ui.add(
                                        egui::Label::new(
                                            RichText::new(&entry.occurrence.title)
                                                .size(font)
                                                .color(theme.text),
                                        )
                                        .wrap(),
                                    );
                                },
                            );
                        });
                    });
                }
            }
        });
    });
}

fn detail_footnote(ui: &mut Ui, channel: &Channel, theme: &Theme, font: f32) {
    let mut parts = vec![
        format!("UID {}", channel.room.uid),
        format!("直播间 {}", channel.room.room_id),
    ];
    if !channel.checked.is_zero() {
        let prefix = if channel.unavailable {
            "最近成功检测"
        } else {
            "最近检测"
        };
        parts.push(format!(
            "{prefix} {}",
            channel.checked.to_local().format("%m月%d日 %H:%M")
        ));
    }
    ui.add(
        egui::Label::new(
            RichText::new(parts.join(" · "))
                .size(ScaledStyle::Footnote.size(font))
                .color(theme.tertiary),
        )
        .selectable(true),
    );
}
