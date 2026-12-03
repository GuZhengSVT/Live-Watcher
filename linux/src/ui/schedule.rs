//! Shared timeline and per-creator schedule pages (1.0.5).

use std::collections::{HashMap, HashSet};

use chrono::{DateTime, Datelike, Days, NaiveDate, TimeZone, Utc};
use chrono_tz::Tz;
use egui::{
    pos2, vec2, Align, Color32, CornerRadius, FontId, Frame, Layout, Margin, PopupCloseBehavior,
    Rect, RichText, Sense, Stroke, Ui,
};
use livewatcher_core::{ics::system_timezone, schedule::timeline_entries, TimelineEntry, Week};
use uuid::Uuid;

use crate::app::{App, SubscriptionEditor};
use crate::theme::{self, ScaledStyle, Theme};
use crate::ui::common::{
    accent_button, channel_avatar, divider, empty_state, fitted_text, hairline, secondary_button,
};
use crate::ui::icons::{icon_button, paint_icon, Icon};

pub struct CachedAgenda {
    week: Week,
    revision: u64,
    sources: Vec<(Uuid, String)>,
    source_keys: HashMap<Uuid, String>,
    entries: Vec<TimelineEntry>,
}

impl App {
    /// Toolbar action buttons for the shared timeline view (rendered inside dashboard toolbar).
    pub fn timeline_toolbar_ui(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let feeds = self.schedules.subscriptions.clone();
        let syncing = feeds
            .iter()
            .any(|feed| self.schedule_refreshes.contains(&feed.id()));
        let filtering = feeds.iter().any(|feed| !self.schedules.visible(feed));
        let can_add = self.schedules.storage_error.is_none();

        let mut visibility_changes: Vec<(String, bool)> = Vec::new();
        let mut refresh = false;
        let mut open_add = false;
        let mut open_edit: Option<Uuid> = None;

        // Inside the toolbar's right-to-left layout, `ui.horizontal` stays right-to-left
        // and shrink-wraps tightly; emit controls right-to-left so the visual order is
        // [ Refresh | Filter | Manage | Plus ].
        let pill = Frame::NONE
            .fill(theme.control)
            .stroke(Stroke::new(0.5, theme.hairline))
            .corner_radius(CornerRadius::same(15))
            .inner_margin(Margin::symmetric(6, 2))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = 4.0;

                    ui.add_enabled_ui(can_add, |ui| {
                        let color = if can_add { theme.text } else { theme.tertiary };
                        if icon_button(ui, Icon::Plus, 15.0, color, "导入 ICS 订阅").clicked() {
                            open_add = true;
                        }
                    });

                    let manage_enabled = !feeds.is_empty();
                    ui.add_enabled_ui(manage_enabled, |ui| {
                        let color = if manage_enabled {
                            theme.text
                        } else {
                            theme.tertiary
                        };
                        let manage_btn = icon_button(ui, Icon::List, 15.0, color, "管理订阅");
                        egui::Popup::menu(&manage_btn).show(|ui| {
                            for feed in &feeds {
                                let owner = feed.display_name(&self.station.channels);
                                let label = if owner == feed.name() {
                                    feed.name()
                                } else {
                                    format!("{owner} · {}", feed.name())
                                };
                                if ui.button(label).clicked() {
                                    open_edit = Some(feed.id());
                                    ui.close();
                                }
                            }
                        });
                    });

                    let filter_enabled = !feeds.is_empty();
                    ui.add_enabled_ui(filter_enabled, |ui| {
                        let icon = if filtering {
                            Icon::FilterFilled
                        } else {
                            Icon::Filter
                        };
                        let color = if !filter_enabled {
                            theme.tertiary
                        } else if filtering {
                            theme.accent
                        } else {
                            theme.text
                        };
                        let filter_btn =
                            icon_button(ui, icon, 15.0, color, "选择在时间线中显示的周表");
                        egui::Popup::from_toggle_button_response(&filter_btn)
                            .close_behavior(PopupCloseBehavior::CloseOnClickOutside)
                            .width(240.0)
                            .show(|ui| {
                                ui.spacing_mut().item_spacing.y = 8.0;
                                ui.label(
                                    RichText::new("在时间线中显示")
                                        .size(ScaledStyle::Headline.size(font))
                                        .strong()
                                        .color(theme.text),
                                );

                                let mut unique = Vec::new();
                                let mut seen = HashSet::new();
                                for feed in &feeds {
                                    let source_id = feed.timeline_source_id();
                                    if seen.insert(source_id.clone()) {
                                        let name = feed.display_name(&self.station.channels);
                                        unique.push((
                                            source_id,
                                            name,
                                            self.schedules.visible(feed),
                                        ));
                                    }
                                }
                                unique.sort_by(|a, b| a.1.cmp(&b.1));

                                let all_shown = unique.iter().all(|(_, _, vis)| *vis);
                                egui::ScrollArea::vertical()
                                    .max_height(260.0)
                                    .show(ui, |ui| {
                                        ui.spacing_mut().item_spacing.y = 4.0;
                                        for (source_id, name, vis) in &unique {
                                            let mut shown = *vis;
                                            let dot_color =
                                                theme::schedule_source_color(source_id, theme.dark);
                                            ui.horizontal(|ui| {
                                                let (dot_rect, _) = ui.allocate_exact_size(
                                                    vec2(10.0, 10.0),
                                                    Sense::hover(),
                                                );
                                                ui.painter().circle_filled(
                                                    dot_rect.center(),
                                                    4.0,
                                                    dot_color,
                                                );
                                                if ui
                                                    .checkbox(
                                                        &mut shown,
                                                        RichText::new(name)
                                                            .size(font)
                                                            .color(theme.text),
                                                    )
                                                    .changed()
                                                {
                                                    visibility_changes
                                                        .push((source_id.clone(), shown));
                                                }
                                            });
                                        }
                                    });
                                divider(ui, &theme);
                                if ui
                                    .add_enabled(!all_shown, egui::Button::new("全部显示"))
                                    .clicked()
                                {
                                    for (source_id, _, vis) in unique {
                                        if !vis {
                                            visibility_changes.push((source_id, true));
                                        }
                                    }
                                }
                            });
                    });

                    if syncing {
                        ui.allocate_ui_with_layout(
                            vec2(26.0, 26.0),
                            Layout::centered_and_justified(egui::Direction::LeftToRight),
                            |ui| ui.add(egui::Spinner::new().size(14.0)),
                        );
                    } else {
                        let enabled = !feeds.is_empty();
                        ui.add_enabled_ui(enabled, |ui| {
                            let color = if enabled { theme.text } else { theme.tertiary };
                            if icon_button(
                                ui,
                                Icon::Refresh,
                                15.0,
                                color,
                                "刷新日程（Ctrl+R）",
                            )
                            .clicked()
                            {
                                refresh = true;
                            }
                        });
                    }
                });
            });
        #[cfg(test)]
        ui.ctx().data_mut(|d| {
            d.insert_temp(
                crate::ui::common::modal_id("test-timeline-pill-rect"),
                pill.response.rect,
            );
        });
        #[cfg(not(test))]
        let _ = pill;

        for (source, shown) in visibility_changes {
            if let Err(error) = self.schedules.set_source_visible(source, shown) {
                self.issue = Some(error.to_string());
            }
        }
        if refresh {
            self.refresh_schedules(false, None);
        }
        if open_add {
            self.editor = Some(SubscriptionEditor::new(None, None));
        }
        if let Some(feed_id) = open_edit {
            if let Some(feed) = self
                .schedules
                .subscriptions
                .iter()
                .find(|f| f.id() == feed_id)
                .cloned()
            {
                self.editor = Some(SubscriptionEditor::new(Some(&feed), None));
            }
        }
    }

    pub fn timeline_ui(&mut self, ui: &mut Ui, channel: Option<i64>) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let tz = system_timezone();
        let now = self.now;
        let today = now.with_timezone(&tz).date_naive();
        let anchor = self.schedule_anchor.unwrap_or(today);
        let week = Week::containing(anchor, tz);
        let current_week = Week::containing(today, tz);

        let all_feeds: Vec<_> = self
            .schedules
            .subscriptions
            .iter()
            .filter(|feed| channel.is_none_or(|id| feed.record.channel_id == Some(id)))
            .cloned()
            .collect();
        let visible: Vec<_> = all_feeds
            .iter()
            .filter(|feed| channel.is_some() || self.schedules.visible(feed))
            .collect();
        let sources: Vec<_> = visible
            .iter()
            .map(|feed| (feed.id(), feed.display_name(&self.station.channels)))
            .collect();
        let revision = self.schedules.revision();
        let cache = &mut self.timeline_cache[usize::from(channel.is_some())];
        if cache.as_ref().is_none_or(|agenda| {
            agenda.week != week || agenda.revision != revision || agenda.sources != sources
        }) {
            let source_keys: HashMap<Uuid, String> = visible
                .iter()
                .map(|feed| (feed.id(), feed.timeline_source_id()))
                .collect();
            let entries = timeline_entries(visible.iter().copied(), &week, &self.station.channels);
            *cache = Some(CachedAgenda {
                week,
                revision,
                sources,
                source_keys,
                entries,
            });
        }
        let agenda = cache.as_ref().expect("the current week was cached");
        let storage_error = self.schedules.storage_error.clone();
        let feed_errors: Vec<String> = visible
            .iter()
            .filter_map(|feed| {
                self.schedules.error(feed.id()).map(|error| {
                    format!(
                        "{} 更新失败 · {error}",
                        feed.display_name(&self.station.channels)
                    )
                })
            })
            .collect();
        let query_trimmed = self.query.trim().to_owned();
        let mut show_past = if channel.is_some() {
            self.showing_past_modal
        } else {
            self.showing_past_timeline
        };
        let syncing = all_feeds
            .iter()
            .any(|feed| self.schedule_refreshes.contains(&feed.id()));
        let mut refresh = false;
        let mut open_add = false;
        let mut open_edit = None;
        let mut nav_anchor: Option<Option<NaiveDate>> = None;

        if let Some(uid) = channel {
            // Modal header matching macOS SchedulePage.sheetHeader
            let ch = self.station.channels.iter().find(|c| c.id() == uid).cloned();
            Frame::NONE
                .inner_margin(Margin::symmetric(20, 14))
                .show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = 12.0;
                        if let Some(ch) = &ch {
                            channel_avatar(ui, &self.images, &ch.room, 36.0, false, None, &theme);
                        }
                        ui.vertical(|ui| {
                            ui.spacing_mut().item_spacing.y = 1.0;
                            ui.label(
                                RichText::new("周表")
                                    .size(ScaledStyle::Title3.size(font))
                                    .strong()
                                    .color(theme.text),
                            );
                            if let Some(ch) = &ch {
                                ui.label(
                                    RichText::new(ch.room.display_name())
                                        .size(ScaledStyle::Subheadline.size(font))
                                        .color(theme.secondary),
                                );
                            }
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            let can_add = storage_error.is_none();
                            if ui
                                .add_enabled(
                                    can_add,
                                    egui::Button::new(
                                        RichText::new("＋ 导入订阅").size(font).color(theme.on_accent),
                                    )
                                    .fill(theme.accent)
                                    .stroke(Stroke::NONE)
                                    .corner_radius(CornerRadius::same(8))
                                    .min_size(vec2(0.0, 28.0)),
                                )
                                .clicked()
                            {
                                open_add = true;
                            }
                            if !all_feeds.is_empty() {
                                let manage = ui.menu_button("管理订阅", |ui| {
                                    for feed in &all_feeds {
                                        let owner = feed.display_name(&self.station.channels);
                                        let label = if owner == feed.name() {
                                            feed.name()
                                        } else {
                                            format!("{owner} · {}", feed.name())
                                        };
                                        if ui.button(label).clicked() {
                                            open_edit = Some(feed.clone());
                                            ui.close();
                                        }
                                    }
                                });
                                let _ = manage;
                            }
                        });
                    });
                });
            hairline(ui, &theme);
        }

        let footer_h = if channel.is_some() { 54.0 } else { 0.0 };
        let scroll_h = if channel.is_some() {
            (ui.ctx().content_rect().height() - 210.0).clamp(200.0, 440.0)
        } else {
            (ui.available_height() - footer_h).max(0.0)
        };

        let margin_x = if channel.is_some() { 24 } else { 30 };
        let is_current_week = week.start <= now && now < week.end;

        egui::ScrollArea::vertical()
            .id_salt(("agenda", channel))
            .auto_shrink([false, false])
            .max_height(scroll_h)
            .show(ui, |ui| {
                Frame::NONE
                    .inner_margin(Margin::symmetric(margin_x, 22))
                    .show(ui, |ui| {
                        ui.set_width(ui.available_width());
                        ui.spacing_mut().item_spacing.y = 20.0;

                        if !all_feeds.is_empty() {
                            if let Some(next_anchor) = week_header_ui(
                                ui,
                                &week,
                                &current_week,
                                is_current_week,
                                channel.is_some(),
                                &theme,
                                font,
                            ) {
                                nav_anchor = Some(next_anchor);
                                show_past = false;
                            }
                        }

                        // Notices
                        if let Some(error) = &storage_error {
                            schedule_notice(ui, &theme, error, font);
                        }
                        for error in &feed_errors {
                            schedule_notice(ui, &theme, error, font);
                        }

                        if all_feeds.is_empty() {
                            let title = if channel.is_some() {
                                "这位 UP 主还没有周表"
                            } else {
                                "还没有订阅日程"
                            };
                            let can_add = storage_error.is_none();
                            if empty_state(
                                ui,
                                &theme,
                                Icon::Calendar,
                                title,
                                "导入 ICS 订阅链接后，日程会显示在这里。",
                                font,
                                can_add.then_some("导入订阅…"),
                            ) {
                                open_add = true;
                            }
                        } else if agenda.sources.is_empty() {
                            empty_state(
                                ui,
                                &theme,
                                Icon::Filter,
                                "时间线未选择周表",
                                "在「显示主播」中勾选要查看的周表。",
                                font,
                                None,
                            );
                        } else {
                            let query_lower = query_trimmed.to_lowercase();
                            let filtered: Vec<&TimelineEntry> = if channel.is_some()
                                || query_trimmed.is_empty()
                            {
                                agenda.entries.iter().collect()
                            } else {
                                agenda
                                    .entries
                                    .iter()
                                    .filter(|entry| {
                                        entry.occurrence.title.to_lowercase().contains(&query_lower)
                                            || entry.source_name.to_lowercase().contains(&query_lower)
                                    })
                                    .collect()
                            };

                            if filtered.is_empty() {
                                if channel.is_none() && !query_trimmed.is_empty() {
                                    empty_state(
                                        ui,
                                        &theme,
                                        Icon::Search,
                                        "没有匹配的日程",
                                        &format!("没有与「{query_trimmed}」相关的结果。"),
                                        font,
                                        None,
                                    );
                                } else {
                                    empty_state(
                                        ui,
                                        &theme,
                                        Icon::Calendar,
                                        "这一周暂无日程",
                                        "可以切换到其他周，或刷新订阅。",
                                        font,
                                        None,
                                    );
                                }
                            } else {
                                agenda_body(
                                    &theme,
                                    ui,
                                    &filtered,
                                    &agenda.source_keys,
                                    &week,
                                    channel.is_some(),
                                    now,
                                    tz,
                                    font,
                                    &mut show_past,
                                );
                            }
                        }
                    });
            });

        if channel.is_some() {
            self.showing_past_modal = show_past;
        } else {
            self.showing_past_timeline = show_past;
        }
        if let Some(next_anchor) = nav_anchor {
            self.schedule_anchor = next_anchor;
        }

        if channel.is_some() {
            hairline(ui, &theme);
            Frame::NONE
                .inner_margin(Margin::symmetric(20, 12))
                .show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.horizontal(|ui| {
                        if !all_feeds.is_empty() {
                            let label = if syncing { "同步中…" } else { "↻ 刷新日程" };
                            ui.add_enabled_ui(!syncing, |ui| {
                                if secondary_button(ui, label, &theme).clicked() {
                                    refresh = true;
                                }
                            });
                            ui.label(
                                RichText::new(format!("按{}显示", tz.name()))
                                    .size(ScaledStyle::Subheadline.size(font))
                                    .color(theme.secondary),
                            );
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if accent_button(ui, "完成", &theme).clicked() {
                                self.schedule_modal = None;
                            }
                        });
                    });
                });
        }

        if refresh {
            self.refresh_schedules(false, channel);
        }
        if open_add {
            self.editor = Some(SubscriptionEditor::new(None, channel));
        }
        if let Some(feed) = open_edit {
            self.editor = Some(SubscriptionEditor::new(Some(&feed), channel));
        }
    }
}

fn week_header_ui(
    ui: &mut Ui,
    week: &Week,
    current_week: &Week,
    is_current_week: bool,
    in_modal: bool,
    theme: &Theme,
    font: f32,
) -> Option<Option<NaiveDate>> {
    let mut nav = None;
    let range = theme::format_week_range(week);
    let caption = theme::format_week_caption(week, is_current_week);
    let title_size = if in_modal {
        ScaledStyle::Title2.size(font)
    } else {
        ScaledStyle::Title.size(font)
    };

    ui.horizontal(|ui| {
        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 2.0;
            ui.label(
                RichText::new(range)
                    .size(title_size)
                    .strong()
                    .monospace()
                    .color(theme.text),
            );
            ui.label(
                RichText::new(caption)
                    .size(font)
                    .color(theme.secondary),
            );
        });

        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            Frame::NONE
                .fill(theme.control)
                .stroke(Stroke::new(0.5, theme.hairline))
                .corner_radius(CornerRadius::same(8))
                .inner_margin(Margin::same(3))
                .show(ui, |ui| {
                    // Inside right-to-left layout, emit Next -> This -> Prev so visual order is [ < | 本周 | > ].
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = 2.0;
                        let next_btn = icon_button(
                            ui,
                            Icon::ChevronRight,
                            13.0,
                            theme.text,
                            "下一周",
                        );
                        if next_btn.clicked() {
                            let target = week.local_start().date_naive() + Days::new(7);
                            nav = Some(
                                (target != current_week.local_start().date_naive())
                                    .then_some(target),
                            );
                        }

                        let this_btn = ui.add_enabled(
                            !is_current_week,
                            egui::Button::new(
                                RichText::new("本周")
                                    .size(ScaledStyle::Callout.size(font))
                                    .color(if is_current_week {
                                        theme.tertiary
                                    } else {
                                        theme.text
                                    }),
                            )
                            .fill(if is_current_week {
                                Color32::TRANSPARENT
                            } else {
                                theme.raised
                            })
                            .stroke(Stroke::NONE)
                            .corner_radius(CornerRadius::same(6))
                            .min_size(vec2(0.0, 24.0)),
                        );
                        if this_btn.clicked() {
                            nav = Some(None);
                        }

                        let prev_btn = icon_button(
                            ui,
                            Icon::ChevronLeft,
                            13.0,
                            theme.text,
                            "上一周",
                        );
                        if prev_btn.clicked() {
                            let target = week.local_start().date_naive() - Days::new(7);
                            nav = Some(
                                (target != current_week.local_start().date_naive())
                                    .then_some(target),
                            );
                        }
                    });
                });
        });
    });
    nav
}

fn schedule_notice(ui: &mut Ui, theme: &Theme, text: &str, font: f32) {
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 8.0;
        let (rect, _) = ui.allocate_exact_size(vec2(15.0, 15.0), Sense::hover());
        paint_icon(ui.painter(), rect, Icon::Warning, theme.warning);
        ui.add(
            egui::Label::new(
                RichText::new(text)
                    .size(ScaledStyle::Callout.size(font))
                    .color(theme.secondary),
            )
            .wrap()
            .selectable(true),
        );
    });
}

#[allow(clippy::too_many_arguments)]
fn agenda_body(
    theme: &Theme,
    ui: &mut Ui,
    entries: &[&TimelineEntry],
    source_keys: &HashMap<Uuid, String>,
    week: &Week,
    channel_specific: bool,
    now: DateTime<Utc>,
    tz: Tz,
    font: f32,
    show_past: &mut bool,
) {
    let is_current = week.start <= now && now < week.end;
    let today = now.with_timezone(&tz).date_naive();
    let week_start = week.local_start().date_naive();
    let week_end_exclusive = week.local_end_inclusive().date_naive() + Days::new(1);

    if is_current {
        now_indicator(ui, theme, now, tz, font);
        let remaining: Vec<&TimelineEntry> = entries
            .iter()
            .copied()
            .filter(|entry| !entry.has_ended(now))
            .collect();
        if remaining.is_empty() {
            Frame::NONE
                .inner_margin(Margin {
                    left: 70,
                    right: 0,
                    top: 0,
                    bottom: 0,
                })
                .show(ui, |ui| {
                    ui.label(
                        RichText::new("本周后续暂无日程")
                            .size(font)
                            .color(theme.secondary),
                    );
                });
        } else {
            days_view(
                theme,
                ui,
                &remaining,
                source_keys,
                today,
                week_end_exclusive,
                channel_specific,
                channel_specific,
                Some(now),
                tz,
                font,
            );
        }

        let past: Vec<&TimelineEntry> = entries
            .iter()
            .copied()
            .filter(|entry| entry.has_ended(now))
            .collect();
        if !past.is_empty() {
            let toggle_resp = ui
                .horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    let (chev_rect, _) = ui.allocate_exact_size(vec2(14.0, 14.0), Sense::hover());
                    paint_icon(
                        ui.painter(),
                        chev_rect,
                        if *show_past {
                            Icon::ChevronDown
                        } else {
                            Icon::ChevronRight
                        },
                        theme.secondary,
                    );
                    ui.label(
                        RichText::new(format!("已结束（{}）", past.len()))
                            .size(font)
                            .color(theme.secondary),
                    );
                })
                .response;
            if ui
                .interact(
                    toggle_resp.rect,
                    ui.scope_id().with("past-toggle"),
                    Sense::click(),
                )
                .on_hover_cursor(egui::CursorIcon::PointingHand)
                .clicked()
            {
                *show_past = !*show_past;
            }
            if *show_past {
                days_view(
                    theme,
                    ui,
                    &past,
                    source_keys,
                    week_start,
                    week_end_exclusive,
                    false,
                    channel_specific,
                    None,
                    tz,
                    font,
                );
            }
        }
    } else {
        days_view(
            theme,
            ui,
            entries,
            source_keys,
            week_start,
            week_end_exclusive,
            channel_specific,
            channel_specific,
            None,
            tz,
            font,
        );
    }
}

fn now_indicator(ui: &mut Ui, theme: &Theme, now: DateTime<Utc>, tz: Tz, font: f32) {
    ui.horizontal(|ui| {
        ui.spacing_mut().item_spacing.x = 8.0;
        let text = ui.painter().layout_no_wrap(
            format!("现在 {}", now.with_timezone(&tz).format("%H:%M")),
            FontId::monospace(ScaledStyle::Subheadline.size(font)),
            Color32::WHITE,
        );
        let pad = vec2(8.0, 3.0);
        let (pill_rect, _) = ui.allocate_exact_size(text.size() + pad * 2.0, Sense::hover());
        ui.painter().rect_filled(
            pill_rect,
            CornerRadius::same((pill_rect.height() * 0.5).ceil() as u8),
            theme.live,
        );
        ui.painter()
            .galley(pill_rect.min + pad, text, Color32::WHITE);

        let w = ui.available_width().max(1.0);
        let (line_rect, _) = ui.allocate_exact_size(vec2(w, 2.0), Sense::hover());
        ui.painter()
            .rect_filled(line_rect, 0.0, theme.live.gamma_multiply(0.85));
    });
}

#[allow(clippy::too_many_arguments)]
fn days_view(
    theme: &Theme,
    ui: &mut Ui,
    entries: &[&TimelineEntry],
    source_keys: &HashMap<Uuid, String>,
    first_day: NaiveDate,
    end_exclusive: NaiveDate,
    show_empty: bool,
    channel_specific: bool,
    now: Option<DateTime<Utc>>,
    tz: Tz,
    font: f32,
) {
    let today = now.map(|moment| moment.with_timezone(&tz).date_naive());
    let mut day = first_day;
    let mut first_row = true;
    while day < end_exclusive {
        let next = day + Days::new(1);
        let day_start = local_midnight(day, tz);
        let next_start = local_midnight(next, tz);
        let rows: Vec<&TimelineEntry> = entries
            .iter()
            .copied()
            .filter(|entry| {
                let start = entry.occurrence.start;
                if show_empty {
                    start < next_start && (start >= day_start || entry.occurrence.end > day_start)
                } else {
                    let local = start.with_timezone(&tz).date_naive();
                    local >= day && local < next
                }
            })
            .collect();
        if show_empty || !rows.is_empty() {
            if !first_row {
                ui.add_space(4.0);
            }
            first_row = false;
            let is_today = today == Some(day);
            ui.horizontal_top(|ui| {
                ui.spacing_mut().item_spacing.x = 16.0;
                day_badge(ui, day, is_today, theme, font);

                let col_w = ui.available_width().max(1.0);
                ui.allocate_ui_with_layout(
                    vec2(col_w, 0.0),
                    Layout::top_down(Align::Min),
                    |ui| {
                        ui.set_width(col_w);
                        ui.spacing_mut().item_spacing.y = 8.0;
                        if rows.is_empty() {
                            ui.add_space(6.0);
                            ui.label(
                                RichText::new("暂无日程")
                                    .size(font)
                                    .color(theme.tertiary),
                            );
                        }
                        for entry in rows {
                            let color = if channel_specific {
                                theme.accent
                            } else {
                                let key = source_keys
                                    .get(&entry.source_id)
                                    .map(String::as_str)
                                    .unwrap_or("");
                                theme::schedule_source_color(key, theme.dark)
                            };
                            event_row(
                                theme,
                                ui,
                                entry,
                                day,
                                tz,
                                now,
                                !channel_specific,
                                color,
                                font,
                            );
                        }
                    },
                );
            });
        }
        day = next;
    }
}

fn day_badge(ui: &mut Ui, day: NaiveDate, is_today: bool, theme: &Theme, font: f32) {
    ui.allocate_ui_with_layout(
        vec2(54.0, 0.0),
        Layout::top_down(Align::Center),
        |ui| {
            ui.set_width(54.0);
            ui.spacing_mut().item_spacing.y = 3.0;
            ui.label(
                RichText::new(theme::short_weekday_label(day.weekday()))
                    .size(ScaledStyle::Subheadline.size(font))
                    .color(if is_today {
                        theme.accent
                    } else {
                        theme.secondary
                    }),
            );
            let (circle_rect, _) = ui.allocate_exact_size(vec2(36.0, 36.0), Sense::hover());
            if is_today {
                ui.painter()
                    .circle_filled(circle_rect.center(), 18.0, theme.accent);
            }
            ui.painter().text(
                circle_rect.center(),
                egui::Align2::CENTER_CENTER,
                day.day(),
                FontId::proportional(ScaledStyle::Title2.size(font)),
                if is_today { Color32::WHITE } else { theme.text },
            );
        },
    );
}

#[allow(clippy::too_many_arguments)]
fn event_row(
    theme: &Theme,
    ui: &mut Ui,
    entry: &TimelineEntry,
    day: NaiveDate,
    tz: Tz,
    now: Option<DateTime<Utc>>,
    show_source: bool,
    color: Color32,
    font: f32,
) {
    let ongoing = now.is_some_and(|moment| {
        entry.is_ongoing(moment) && entry.occurrence.start.with_timezone(&tz).date_naive() == day
    });
    let ended = now.is_none();

    let bg_tint = if ongoing { 0.20 } else { 0.11 };
    let mut fill = theme::lerp_color(theme.canvas, color, bg_tint);
    if ended {
        fill = theme::lerp_color(fill, theme.canvas, 0.30);
    }
    let bar_color = if ended {
        color.gamma_multiply(0.70)
    } else {
        color
    };
    let ink = if ended {
        theme::lerp_color(theme.text, theme.canvas, 0.30)
    } else {
        theme.text
    };
    let sub_ink = if ended {
        theme::lerp_color(theme.secondary, theme.canvas, 0.25)
    } else {
        theme.secondary
    };

    let width = ui.available_width().max(1.0);
    let inner = Frame::NONE
        .fill(fill)
        .corner_radius(CornerRadius::same(8))
        .inner_margin(Margin {
            left: 16,
            right: 12,
            top: 8,
            bottom: 8,
        })
        .show(ui, |ui| {
            ui.set_width((width - 28.0).max(1.0));
            ui.spacing_mut().item_spacing.y = 3.0;

            ui.horizontal(|ui| {
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if ongoing {
                        ui.label(
                            RichText::new("进行中")
                                .size(ScaledStyle::Subheadline.size(font))
                                .strong()
                                .color(theme.live),
                        );
                        let (dot_rect, _) = ui.allocate_exact_size(vec2(8.0, 8.0), Sense::hover());
                        ui.painter()
                            .circle_filled(dot_rect.center(), 3.0, theme.live);
                    }
                    let title_w = ui.available_width().max(1.0);
                    let galley = fitted_text(
                        ui,
                        RichText::new(&entry.occurrence.title)
                            .size(ScaledStyle::Headline.size(font))
                            .strong()
                            .color(ink),
                        title_w,
                        2,
                    );
                    ui.allocate_ui_with_layout(
                        vec2(title_w, galley.size().y),
                        Layout::top_down(Align::Min),
                        |ui| {
                            ui.add(egui::Label::new(galley).selectable(false));
                        },
                    );
                });
            });

            let mut meta = time_label(entry, day, tz);
            if show_source {
                meta.push_str(" · ");
                meta.push_str(&entry.source_name);
            }
            ui.label(
                RichText::new(meta)
                    .size(ScaledStyle::Subheadline.size(font))
                    .monospace()
                    .color(sub_ink),
            );
        });

    let rect = inner.response.rect;
    let bar_rect = Rect::from_min_max(
        pos2(rect.left() + 6.0, rect.top() + 7.0),
        pos2(rect.left() + 10.0, rect.bottom() - 7.0),
    );
    ui.painter()
        .rect_filled(bar_rect, CornerRadius::same(2), bar_color);
}

fn local_midnight(date: NaiveDate, tz: Tz) -> DateTime<Utc> {
    tz.with_ymd_and_hms(date.year(), date.month(), date.day(), 0, 0, 0)
        .earliest()
        .map(|moment| moment.with_timezone(&Utc))
        .unwrap_or_else(Utc::now)
}

fn time_label(entry: &TimelineEntry, day: NaiveDate, tz: Tz) -> String {
    let occurrence = &entry.occurrence;
    let start = occurrence.start.with_timezone(&tz);
    if occurrence.all_day {
        let last = (occurrence.end - chrono::Duration::seconds(1))
            .with_timezone(&tz)
            .date_naive();
        return if start.date_naive() == last {
            "全天".to_owned()
        } else {
            format!(
                "全天 · {} – {}",
                theme::month_day_label(start.date_naive()),
                theme::month_day_label(last)
            )
        };
    }
    let end = occurrence.end.with_timezone(&tz);
    if occurrence.end > occurrence.start {
        format!("{} – {}", moment_label(start, day), moment_label(end, day))
    } else {
        moment_label(start, day)
    }
}

fn moment_label(moment: DateTime<Tz>, day: NaiveDate) -> String {
    let clock = moment.format("%H:%M").to_string();
    if moment.date_naive() == day {
        clock
    } else {
        format!("{} {}", theme::month_day_label(moment.date_naive()), clock)
    }
}
