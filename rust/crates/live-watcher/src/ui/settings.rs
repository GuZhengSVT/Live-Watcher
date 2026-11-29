//! Settings: detection interval, notifications, category rules and appearance.

use egui::{Align, Color32, Frame, Layout, RichText, Ui};
use livewatcher_core::{AppearanceMode, AppearancePalette, CategoryRules, LiveArea, Preferences};

use crate::app::{App, SettingsTab};
use crate::theme::Theme;
use crate::ui::common::{ghost_button, hairline, modal_id, muted_label, section_title};

pub fn modal_frame(theme: &Theme) -> egui::Frame {
    egui::Frame::NONE
        .fill(theme.card)
        .stroke(theme.stroke())
        .corner_radius(egui::CornerRadius::same(12))
        .inner_margin(egui::Margin::same(20))
}

impl App {
    pub fn settings_ui(&mut self, ctx: &egui::Context) {
        if !self.settings_open {
            return;
        }
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let viewport = ctx.content_rect();
        let mut close = false;
        let response = egui::Modal::new(modal_id("settings-modal"))
            .frame(modal_frame(&theme))
            .show(ctx, |ui| {
                ui.set_width((viewport.width() - 72.0).clamp(1.0, 590.0));
                ui.spacing_mut().item_spacing.y = 10.0;
                section_title(ui, "Live Watcher 设置", &theme, font + 5.0);
                ui.horizontal_wrapped(|ui| {
                    for (tab, label) in [
                        (SettingsTab::Notifications, "检测与提醒"),
                        (SettingsTab::Appearance, "外观"),
                        (SettingsTab::Backup, "导入与导出"),
                    ] {
                        let selected = self.settings_tab == tab;
                        if ui
                            .add(
                                egui::Button::new(RichText::new(label).size(font).color(
                                    if selected {
                                        theme.on_accent
                                    } else {
                                        theme.text
                                    },
                                ))
                                .fill(if selected { theme.accent } else { theme.page })
                                .stroke(if selected {
                                    egui::Stroke::NONE
                                } else {
                                    theme.stroke()
                                })
                                .corner_radius(7),
                            )
                            .clicked()
                        {
                            self.settings_tab = tab;
                        }
                    }
                });
                hairline(ui, &theme);
                egui::ScrollArea::vertical()
                    .id_salt(("settings", self.settings_tab))
                    .auto_shrink([false, false])
                    .max_height((viewport.height() - 190.0 - font).clamp(180.0, 535.0))
                    .show(ui, |ui| match self.settings_tab {
                        SettingsTab::Notifications => self.notifications_settings(ui),
                        SettingsTab::Appearance => self.appearance_settings(ui),
                        SettingsTab::Backup => self.backup_settings_ui(ui),
                    });
                hairline(ui, &theme);
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    close = ghost_button(ui, "完成", &theme).clicked();
                });
            });
        if close || response.should_close() {
            self.settings_open = false;
        }
    }

    fn notifications_settings(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        settings_group(ui, &theme, |ui| {
            ui.horizontal(|ui| {
                section_title(ui, "检测间隔", &theme, font);
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let changed =
                        self.interval_text != self.station.preferences.interval.to_string();
                    if ui.add_enabled(changed, egui::Button::new("应用")).clicked() {
                        match self.interval_text.trim().parse::<i32>() {
                            Ok(value) if Preferences::INTERVAL_RANGE.contains(&value) => {
                                self.station.preferences.interval = value;
                                self.interval_text = value.to_string();
                                self.interval_error = None;
                                self.persist_now();
                            }
                            _ => {
                                self.interval_error = Some("请输入 15 到 3600 之间的整数。".into())
                            }
                        }
                    }
                    ui.label(RichText::new("秒").color(theme.secondary));
                    ui.add(egui::TextEdit::singleline(&mut self.interval_text).desired_width(80.0));
                });
            });
            if let Some(error) = &self.interval_error {
                ui.colored_label(Color32::from_rgb(200, 70, 60), error);
            } else {
                muted_label(ui, "可设为 15–3600 秒。", &theme, font - 1.0);
            }
        });

        settings_group(ui, &theme, |ui| {
            ui.checkbox(
                &mut self.station.preferences.alerts,
                RichText::new("开播通知").size(font).strong(),
            );
            ui.add_enabled_ui(self.station.preferences.alerts, |ui| {
                ui.checkbox(&mut self.station.preferences.sound, "播放提醒声音");
            });
            if let Some(server) = &self.notification_server {
                muted_label(ui, &format!("桌面通知服务 · {server}"), &theme, font - 1.0);
                if ghost_button(ui, "发送测试通知", &theme).clicked() {
                    self.send_test_notification();
                }
            } else {
                muted_label(ui, "未找到桌面通知服务。", &theme, font - 1.0);
            }
        });

        let selected = self
            .scoped_uid
            .and_then(|id| {
                self.station
                    .channels
                    .iter()
                    .find(|channel| channel.id() == id)
                    .map(|channel| channel.room.display_name())
            })
            .unwrap_or_else(|| "全局默认".to_owned());
        ui.horizontal(|ui| {
            section_title(ui, "提醒分区", &theme, font + 1.0);
            egui::ComboBox::from_id_salt("rules-scope")
                .width(155.0)
                .truncate()
                .selected_text(selected)
                .show_ui(ui, |ui| {
                    ui.selectable_value(&mut self.scoped_uid, None, "全局默认");
                    for channel in self.station.ordered() {
                        ui.selectable_value(
                            &mut self.scoped_uid,
                            Some(channel.id()),
                            channel.room.display_name(),
                        );
                    }
                });
        });

        if let Some(uid) = self.scoped_uid {
            if self
                .station
                .channels
                .iter()
                .any(|channel| channel.id() == uid)
            {
                self.channel_rules_editor(ui, uid);
            } else {
                self.scoped_uid = None;
            }
        } else {
            muted_label(ui, "分区规则只影响开播提醒。", &theme, font - 1.0);
            let areas = self.available_areas();
            let mut rules = self.station.preferences.effective_rules();
            if Self::rules_editor(ui, &areas, &mut rules, &theme, font) {
                self.station.preferences.set_effective_rules(rules);
                self.persist_now();
            }
        }
    }

    fn appearance_settings(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;

        settings_group(ui, &theme, |ui| {
            section_title(ui, "显示模式", &theme, font);
            let mut mode = self.station.preferences.appearance.mode;
            ui.horizontal(|ui| {
                for option in AppearanceMode::ALL {
                    let selected = mode == option;
                    if ui
                        .selectable_label(
                            selected,
                            RichText::new(option.label()).size(font).color(if selected {
                                theme.on_accent
                            } else {
                                theme.text
                            }),
                        )
                        .clicked()
                    {
                        mode = option;
                    }
                }
            });
            if mode != self.station.preferences.appearance.mode {
                self.station.preferences.appearance.mode = mode;
                self.persist_now();
            }
        });
        settings_group(ui, &theme, |ui| {
            ui.horizontal(|ui| {
                section_title(ui, "配色", &theme, font);
                let mut palette = self.station.preferences.appearance.palette;
                egui::ComboBox::from_id_salt("palette")
                    .selected_text(palette.label())
                    .show_ui(ui, |ui| {
                        for option in AppearancePalette::ALL {
                            ui.selectable_value(&mut palette, option, option.label());
                        }
                    });
                if palette != self.station.preferences.appearance.palette {
                    self.station.preferences.appearance.palette = palette;
                    match palette {
                        AppearancePalette::White => {
                            self.station.preferences.appearance.mode = AppearanceMode::Light;
                        }
                        AppearancePalette::Black => {
                            self.station.preferences.appearance.mode = AppearanceMode::Dark;
                        }
                        _ => {}
                    }
                    self.persist_now();
                }
            });
        });
        settings_group(ui, &theme, |ui| {
            ui.horizontal(|ui| {
                section_title(ui, "字号", &theme, font);
                let mut size = self.station.preferences.appearance.font_size;
                if ui
                    .add(
                        egui::Slider::new(&mut size, 12.0..=22.0)
                            .step_by(1.0)
                            .show_value(false),
                    )
                    .changed()
                {
                    self.station.preferences.appearance.font_size = size;
                    self.persist_now();
                }
                ui.label(
                    RichText::new(format!("{} pt", size.round() as i32))
                        .monospace()
                        .color(theme.secondary),
                );
            });
            muted_label(ui, "桌面小组件跟随系统外观。", &theme, font - 1.0);
        });
    }

    pub fn channel_rules_editor(&mut self, ui: &mut Ui, uid: i64) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let Some(channel) = self
            .station
            .channels
            .iter()
            .find(|channel| channel.id() == uid)
            .cloned()
        else {
            return;
        };

        let mut alerts = channel.alerts;
        if ui
            .checkbox(&mut alerts, RichText::new("此 UP 主的开播提醒").size(font))
            .changed()
        {
            self.toggle_alerts(uid);
        }
        let mut custom = channel.category_rules.is_some();
        ui.horizontal(|ui| {
            ui.label(RichText::new("分区规则").size(font).strong());
            let mut choice = if custom { 1 } else { 0 };
            ui.radio_value(&mut choice, 0, "跟随全局");
            ui.radio_value(&mut choice, 1, "自定义分区");
            let next_custom = choice == 1;
            if next_custom != custom {
                custom = next_custom;
                if custom {
                    let rules = self.station.preferences.effective_rules();
                    self.set_channel_rules(uid, Some(rules));
                } else {
                    self.set_channel_rules(uid, None);
                }
            }
        });
        if !self.station.preferences.alerts {
            muted_label(
                ui,
                "全局开播通知已关闭，此处设置会保留。",
                &theme,
                font - 1.0,
            );
        }
        if custom {
            muted_label(
                ui,
                "自定义分区只覆盖全局分区选择；仍受全局通知和此 UP 主开播提醒开关控制。",
                &theme,
                font - 1.0,
            );
            let areas = self.available_areas();
            let mut rules = channel
                .category_rules
                .clone()
                .unwrap_or_else(|| self.station.preferences.effective_rules());
            if Self::rules_editor(ui, &areas, &mut rules, &theme, font) {
                self.set_channel_rules(uid, Some(rules));
            }
        } else {
            muted_label(ui, "此 UP 主使用全局分区规则。", &theme, font - 1.0);
        }
    }

    fn rules_editor(
        ui: &mut Ui,
        areas: &[LiveArea],
        rules: &mut CategoryRules,
        theme: &Theme,
        font: f32,
    ) -> bool {
        let mut changed = false;
        if ui
            .add_enabled(
                *rules != CategoryRules::default(),
                egui::Button::new("全部开启"),
            )
            .clicked()
        {
            *rules = CategoryRules::default();
            changed = true;
        }
        for area in areas {
            settings_group(ui, theme, |ui| {
                let mut group = |ui: &mut Ui| {
                    let mut enabled = rules.allows(area.id, None);
                    if ui
                        .checkbox(&mut enabled, RichText::new(&area.name).size(font).strong())
                        .changed()
                    {
                        rules.set_group(area.id, enabled);
                        changed = true;
                    }
                    if area
                        .children
                        .iter()
                        .any(|child| rules.allows(area.id, Some(child.id)) != enabled)
                    {
                        muted_label(ui, "含单独设置", theme, font - 2.0);
                    }
                };

                if area.children.is_empty() {
                    ui.horizontal_wrapped(group);
                    return;
                }
                let id = ui.make_persistent_id(("notification-area", area.id));
                egui::collapsing_header::CollapsingState::load_with_default_open(
                    ui.ctx(),
                    id,
                    false,
                )
                .show_header(ui, &mut group)
                .body(|ui| {
                    ui.add_space(4.0);
                    ui.horizontal_wrapped(|ui| {
                        for child in &area.children {
                            let mut allowed = rules.allows(area.id, Some(child.id));
                            if ui
                                .checkbox(&mut allowed, RichText::new(&child.name).size(font - 1.0))
                                .changed()
                            {
                                rules.set_subgroup(child.id, area.id, allowed);
                                changed = true;
                            }
                        }
                    });
                });
            });
        }
        changed
    }
}

fn settings_group(ui: &mut Ui, theme: &Theme, content: impl FnOnce(&mut Ui)) {
    Frame::NONE
        .fill(theme.page)
        .stroke(theme.stroke())
        .corner_radius(9)
        .inner_margin(egui::Margin::symmetric(13, 10))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.spacing_mut().item_spacing.y = 7.0;
            content(ui);
        });
}
