//! Shared timeline and per-creator schedule pages.

use chrono::{DateTime, Datelike, Days, NaiveDate, TimeZone, Utc};
use chrono_tz::Tz;
use egui::{Color32, RichText, Sense, Ui};
use livewatcher_core::{ics::system_timezone, schedule::timeline_entries, TimelineEntry, Week};
use uuid::Uuid;

use crate::app::{App, SubscriptionEditor};
use crate::theme::{self, Theme};
use crate::ui::common::{
    accent_button, empty_state, flat_button, hairline, limited_label, muted_label,
};

pub struct CachedAgenda {
    week: Week,
    revision: u64,
    sources: Vec<(Uuid, String)>,
    entries: Vec<TimelineEntry>,
}

impl App {
    pub fn timeline_ui(&mut self, ui: &mut Ui, channel: Option<i64>) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let tz = system_timezone();
        let now = self.now;
        let today = now.with_timezone(&tz).date_naive();
        let anchor = self.schedule_anchor.unwrap_or(today);
        let week = Week::containing(anchor, tz);

        let all_feeds: Vec<_> = self
            .schedules
            .subscriptions
            .iter()
            .filter(|feed| channel.is_none_or(|id| feed.record.channel_id == Some(id)))
            .collect();
        let visible: Vec<_> = all_feeds
            .iter()
            .copied()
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
            let entries = timeline_entries(visible, &week, &self.station.channels);
            *cache = Some(CachedAgenda {
                week,
                revision,
                sources,
                entries,
            });
        }
        let agenda = cache.as_ref().expect("the current week was cached");
        let mut visibility_change = None;
        let mut refresh = false;
        let title = channel
            .and_then(|id| {
                self.station
                    .channels
                    .iter()
                    .find(|channel| channel.id() == id)
            })
            .map(|channel| format!("{}的周表", channel.room.display_name()))
            .unwrap_or_else(|| "订阅日程".to_owned());

        let margin_x = if channel.is_some() { 24 } else { 32 };
        egui::Frame::NONE
            .inner_margin(egui::Margin::symmetric(margin_x, 16))
            .show(ui, |ui| {
                ui.spacing_mut().item_spacing.y = 8.0;
                limited_label(
                    ui,
                    RichText::new(title)
                        .size(font + 5.0)
                        .strong()
                        .color(theme.text),
                    2,
                    false,
                );
                ui.horizontal_wrapped(|ui| {
                    if accent_button(ui, "导入订阅", &theme).clicked() {
                        self.editor = Some(SubscriptionEditor::new(None, channel));
                    }
                    if !all_feeds.is_empty() {
                        ui.menu_button("管理订阅", |ui| {
                            for feed in &all_feeds {
                                let owner = feed.display_name(&self.station.channels);
                                let label = if owner == feed.name() {
                                    feed.name()
                                } else {
                                    format!("{owner} · {}", feed.name())
                                };
                                if ui.button(label).clicked() {
                                    self.editor =
                                        Some(SubscriptionEditor::new(Some(feed), channel));
                                    ui.close();
                                }
                            }
                        });
                        if channel.is_none() {
                            ui.menu_button("显示主播", |ui| {
                                let mut seen = std::collections::HashSet::new();
                                for feed in &all_feeds {
                                    let source = feed.timeline_source_id();
                                    if !seen.insert(source.clone()) {
                                        continue;
                                    }
                                    let mut shown = self.schedules.visible(feed);
                                    if ui
                                        .checkbox(
                                            &mut shown,
                                            feed.display_name(&self.station.channels),
                                        )
                                        .changed()
                                    {
                                        visibility_change = Some((source, shown));
                                    }
                                }
                            });
                        }
                    }
                });

                if !all_feeds.is_empty() {
                    ui.add_space(2.0);
                    ui.horizontal(|ui| {
                        let label = format!(
                            "{} – {}",
                            theme::month_day_label(week.local_start().date_naive()),
                            theme::month_day_label(week.local_end_inclusive().date_naive())
                        );
                        ui.label(
                            RichText::new(label)
                                .monospace()
                                .strong()
                                .size(font)
                                .color(theme.text),
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if ui.button("›").clicked() {
                                self.schedule_anchor =
                                    Some(week.local_start().date_naive() + Days::new(7));
                            }
                            if ui.button("本周").clicked() {
                                self.schedule_anchor = None;
                            }
                            if ui.button("‹").clicked() {
                                self.schedule_anchor =
                                    Some(week.local_start().date_naive() - Days::new(7));
                            }
                        });
                    });
                }
                ui.add_space(6.0);
                hairline(ui, &theme);

                let footer_height = (font + 34.0).max(50.0);
                let limit = if channel.is_some() {
                    (ui.ctx().content_rect().height() - 225.0).clamp(165.0, 460.0)
                } else {
                    f32::INFINITY
                };
                let content_height = (ui.available_height() - footer_height).min(limit).max(0.0);
                egui::ScrollArea::vertical()
                    .id_salt(("agenda", channel))
                    .auto_shrink([false, false])
                    .max_height(content_height)
                    .show(ui, |ui| {
                        ui.add_space(10.0);
                        if let Some(error) = &self.schedules.storage_error {
                            ui.colored_label(
                                Color32::from_rgb(200, 70, 60),
                                format!("读取订阅失败 · {error}"),
                            );
                        }
                        for feed in &all_feeds {
                            if let Some(error) = self.schedules.error(feed.id()) {
                                ui.label(
                                    RichText::new(format!(
                                        "{} 更新失败 · {error}",
                                        feed.display_name(&self.station.channels)
                                    ))
                                    .size((font - 1.0).max(9.0))
                                    .color(theme.secondary),
                                );
                            }
                        }
                        if all_feeds.is_empty() {
                            empty_state(
                                ui,
                                &theme,
                                if channel.is_some() {
                                    "这位 UP 主还没有周表"
                                } else {
                                    "还没有订阅日程"
                                },
                                "导入 ICS 订阅链接后，日程会显示在这里。",
                                font,
                            );
                        } else if agenda.sources.is_empty() {
                            empty_state(
                                ui,
                                &theme,
                                "时间线未选择周表",
                                "在「显示主播」中勾选要查看的周表。",
                                font,
                            );
                        } else {
                            Self::agenda(
                                theme,
                                ui,
                                &agenda.entries,
                                &week,
                                channel.is_some(),
                                now,
                                tz,
                                font,
                            );
                        }
                        ui.add_space(10.0);
                    });

                hairline(ui, &theme);
                ui.horizontal(|ui| {
                    if !all_feeds.is_empty() {
                        if flat_button(ui, "刷新日程", theme.secondary, (font - 1.0).max(9.0))
                            .clicked()
                        {
                            refresh = true;
                        }
                        ui.label(
                            RichText::new(tz.name())
                                .size(font - 2.0)
                                .color(theme.secondary),
                        );
                    }
                    ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                        if channel.is_some() && ui.button("完成").clicked() {
                            self.schedule_modal = None;
                        }
                    });
                });
            });
        if let Some((source, shown)) = visibility_change {
            if let Err(error) = self.schedules.set_source_visible(source, shown) {
                self.issue = Some(error.to_string());
            }
            ui.ctx().request_repaint();
        }
        if refresh {
            self.refresh_schedules(false, channel);
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn agenda(
        theme: Theme,
        ui: &mut Ui,
        entries: &[TimelineEntry],
        week: &Week,
        channel_specific: bool,
        now: DateTime<Utc>,
        tz: Tz,
        font: f32,
    ) {
        let current = week.start <= now && now < week.end;
        let today = now.with_timezone(&tz).date_naive();

        if entries.is_empty() {
            empty_state(
                ui,
                &theme,
                "这一周暂无日程",
                "可以切换到其他周，或刷新订阅。",
                font,
            );
            return;
        }

        let week_start = week.local_start().date_naive();
        let week_end_exclusive = week.local_end_inclusive().date_naive() + Days::new(1);

        if current {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new(format!("现在 {}", now.with_timezone(&tz).format("%H:%M")))
                        .strong()
                        .monospace()
                        .color(theme.accent),
                );
                ui.label(
                    RichText::new(format!(
                        "{} {}",
                        theme::month_day_label(today),
                        theme::weekday_label(today.weekday())
                    ))
                    .color(theme.accent),
                );
                hairline(ui, &theme);
            });
            let remaining: Vec<_> = entries
                .iter()
                .filter(|entry| !entry.has_ended(now))
                .collect();
            if remaining.is_empty() {
                muted_label(ui, "本周后续暂无日程", &theme, font);
            } else {
                Self::days(
                    theme,
                    ui,
                    &remaining,
                    today,
                    week_end_exclusive,
                    channel_specific,
                    Some(now),
                    tz,
                    font,
                );
            }
            let past: Vec<_> = entries
                .iter()
                .filter(|entry| entry.has_ended(now))
                .collect();
            if !past.is_empty() {
                egui::CollapsingHeader::new(
                    RichText::new(format!("已结束的日程（{}）", past.len()))
                        .size(font)
                        .color(theme.secondary),
                )
                .id_salt(("past", channel_specific))
                .show(ui, |ui| {
                    Self::days(
                        theme,
                        ui,
                        &past,
                        week_start,
                        week_end_exclusive,
                        false,
                        None,
                        tz,
                        font,
                    );
                });
            }
        } else {
            Self::days(
                theme,
                ui,
                &entries.iter().collect::<Vec<_>>(),
                week_start,
                week_end_exclusive,
                channel_specific,
                None,
                tz,
                font,
            );
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn days(
        theme: Theme,
        ui: &mut Ui,
        entries: &[&TimelineEntry],
        first_day: NaiveDate,
        end_exclusive: NaiveDate,
        show_empty: bool,
        now: Option<DateTime<Utc>>,
        tz: Tz,
        font: f32,
    ) {
        let today = now.map(|moment| moment.with_timezone(&tz).date_naive());
        let mut day = first_day;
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
                        start < next_start
                            && (start >= day_start || entry.occurrence.end > day_start)
                    } else {
                        let local = start.with_timezone(&tz).date_naive();
                        local >= day && local < next
                    }
                })
                .collect();
            if show_empty || !rows.is_empty() {
                let is_today = today == Some(day);
                ui.label(
                    RichText::new(format!(
                        "{} {}",
                        theme::month_day_label(day),
                        theme::weekday_label(day.weekday())
                    ))
                    .strong()
                    .color(if is_today { theme.accent } else { theme.text }),
                );
                if rows.is_empty() {
                    muted_label(ui, "暂无日程", &theme, font);
                }
                for entry in rows {
                    Self::entry_row(theme, ui, entry, day, tz, now, !show_empty, font);
                }
                ui.add_space(8.0);
            }
            day = next;
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn entry_row(
        theme: Theme,
        ui: &mut Ui,
        entry: &TimelineEntry,
        day: NaiveDate,
        tz: Tz,
        now: Option<DateTime<Utc>>,
        show_source: bool,
        font: f32,
    ) {
        egui::Frame::NONE
            .fill(theme.card)
            .stroke(theme.stroke())
            .corner_radius(egui::CornerRadius::same(8))
            .inner_margin(egui::Margin::same(12))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.horizontal_top(|ui| {
                    let (rect, _) = ui.allocate_exact_size(egui::vec2(7.0, 7.0), Sense::hover());
                    ui.painter().circle_filled(rect.center(), 3.5, theme.accent);
                    ui.vertical(|ui| {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new(time_label(entry, day, tz))
                                    .monospace()
                                    .size(font - 1.0)
                                    .color(theme.accent),
                            );
                            if let Some(moment) = now {
                                let ongoing = entry.is_ongoing(moment)
                                    && entry.occurrence.start.with_timezone(&tz).date_naive()
                                        == day;
                                if ongoing {
                                    ui.label(RichText::new("进行中").strong().color(theme.accent));
                                }
                            }
                        });
                        limited_label(
                            ui,
                            RichText::new(&entry.occurrence.title)
                                .size(font)
                                .strong()
                                .color(theme.text),
                            3,
                            false,
                        );
                        if show_source {
                            ui.label(
                                RichText::new(&entry.source_name)
                                    .size((font - 1.0).max(9.0))
                                    .color(theme.secondary),
                            );
                        }
                    });
                });
            });
        ui.add_space(4.0);
    }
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
