//! Settings: detection interval, notifications, category rules, appearance, and backup (1.0.5).

use egui::{
    pos2, vec2, Align, CornerRadius, Frame, Layout, Margin, Rect, RichText, Sense, Stroke, Ui,
};
use livewatcher_core::{AppearanceMode, AppearancePalette, CategoryRules, LiveArea, Preferences};

use crate::app::{App, SettingsTab};
use crate::theme::{self, ScaledStyle, Theme};
use crate::ui::common::{
    divider, grouped_box, hairline, modal_id, muted_label, secondary_button, segmented_control,
    toggle_switch,
};
use crate::ui::icons::{paint_icon, Icon};

pub fn modal_frame(theme: &Theme) -> Frame {
    Frame::NONE
        .fill(theme.canvas)
        .stroke(Stroke::new(1.0, theme.hairline))
        .corner_radius(CornerRadius::same(12))
        .inner_margin(Margin::ZERO)
}

pub fn padded_modal_frame(theme: &Theme) -> Frame {
    Frame::NONE
        .fill(theme.canvas)
        .stroke(Stroke::new(1.0, theme.hairline))
        .corner_radius(CornerRadius::same(12))
        .inner_margin(Margin::same(22))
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
                let width = (viewport.width() - 72.0).clamp(1.0, 560.0);
                ui.set_width(width);
                ui.spacing_mut().item_spacing.y = 0.0;

                // Centered icon+label tab header matching macOS 1.0.5 SettingsPanel
                let title = match self.settings_tab {
                    SettingsTab::Notifications => "检测与提醒",
                    SettingsTab::Appearance => "外观",
                    SettingsTab::Backup => "导入导出",
                    SettingsTab::WebDav => "WebDAV 同步",
                };
                Frame::NONE
                    .fill(theme.sidebar)
                    .inner_margin(Margin::symmetric(16, 10))
                    .show(ui, |ui| {
                        ui.set_width((width - 32.0).max(1.0));
                        ui.vertical_centered(|ui| {
                            ui.label(
                                RichText::new(title)
                                    .size(ScaledStyle::Callout.size(font))
                                    .strong()
                                    .color(theme.secondary),
                            );
                            ui.add_space(6.0);
                            ui.horizontal(|ui| {
                                let total_tabs_w = 4.0 * 76.0 + 3.0 * ui.spacing().item_spacing.x;
                                let side = ((ui.available_width() - total_tabs_w) * 0.5).max(0.0);
                                ui.add_space(side);
                                for (tab, icon, label) in [
                                    (SettingsTab::Notifications, Icon::Bell, "检测与提醒"),
                                    (SettingsTab::Appearance, Icon::Paintbrush, "外观"),
                                    (SettingsTab::Backup, Icon::UpDown, "导入导出"),
                                    (SettingsTab::WebDav, Icon::Refresh, "WebDAV 同步"),
                                ] {
                                    let selected = self.settings_tab == tab;
                                    let (rect, resp) = ui.allocate_exact_size(
                                        vec2(76.0, 48.0),
                                        Sense::click(),
                                    );
                                    if selected {
                                        ui.painter().rect_filled(
                                            rect,
                                            CornerRadius::same(8),
                                            theme.control,
                                        );
                                    } else if resp.hovered() {
                                        ui.painter().rect_filled(
                                            rect,
                                            CornerRadius::same(8),
                                            theme.control.gamma_multiply(0.5),
                                        );
                                    }
                                    let color = if selected {
                                        theme.text
                                    } else {
                                        theme.secondary
                                    };
                                    let icon_rect = Rect::from_center_size(
                                        pos2(rect.center().x, rect.top() + 17.0),
                                        vec2(17.0, 17.0),
                                    );
                                    paint_icon(ui.painter(), icon_rect, icon, color);
                                    ui.painter().text(
                                        pos2(rect.center().x, rect.bottom() - 12.0),
                                        egui::Align2::CENTER_CENTER,
                                        label,
                                        egui::FontId::proportional(
                                            ScaledStyle::Footnote.size(font),
                                        ),
                                        color,
                                    );
                                    if resp
                                        .on_hover_cursor(egui::CursorIcon::PointingHand)
                                        .clicked()
                                    {
                                        self.settings_tab = tab;
                                    }
                                }
                            });
                        });
                    });

                hairline(ui, &theme);

                let max_body_h = match self.settings_tab {
                    SettingsTab::Appearance => (viewport.height() - 180.0).clamp(220.0, 340.0),
                    SettingsTab::Backup => (viewport.height() - 180.0).clamp(240.0, 420.0),
                    SettingsTab::Notifications | SettingsTab::WebDav => (viewport.height() - 180.0).clamp(260.0, 520.0),
                };
                egui::ScrollArea::vertical()
                    .id_salt(("settings", self.settings_tab))
                    .auto_shrink([false, false])
                    .max_height(max_body_h)
                    .show(ui, |ui| {
                        Frame::NONE
                            .inner_margin(Margin::symmetric(20, 18))
                            .show(ui, |ui| {
                                ui.set_width((width - 40.0).max(1.0));
                                ui.spacing_mut().item_spacing.y = 14.0;
                                match self.settings_tab {
                                    SettingsTab::Notifications => self.notifications_settings(ui),
                                    SettingsTab::Appearance => self.appearance_settings(ui),
                                    SettingsTab::Backup => self.backup_settings_ui(ui),
                                    SettingsTab::WebDav => self.webdav_settings_ui(ui),
                                }
                            });
                    });

                hairline(ui, &theme);
                Frame::NONE
                    .inner_margin(Margin::symmetric(20, 12))
                    .show(ui, |ui| {
                        ui.set_width((width - 40.0).max(1.0));
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            close = secondary_button(ui, "完成", &theme).clicked();
                        });
                    });
            });
        if close || response.should_close() {
            self.settings_open = false;
        }
    }

    fn notifications_settings(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;

        // Section: 检测
        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 8.0;
            ui.label(
                RichText::new("检测")
                    .size(ScaledStyle::Headline.size(font))
                    .strong()
                    .color(theme.text),
            );
            grouped_box(ui, &theme, |ui| {
                ui.horizontal(|ui| {
                    ui.label(RichText::new("检测间隔").size(font).color(theme.text));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let changed =
                            self.interval_text != self.station.preferences.interval.to_string();
                        let apply_clicked = ui
                            .add_enabled(changed, egui::Button::new("应用"))
                            .clicked();
                        ui.label(RichText::new("秒").size(font).color(theme.secondary));
                        let edit = ui.add(
                            egui::TextEdit::singleline(&mut self.interval_text)
                                .desired_width(68.0),
                        );
                        let enter = edit.lost_focus()
                            && ui.input(|input| input.key_pressed(egui::Key::Enter));
                        if apply_clicked || enter {
                            self.apply_interval();
                        }
                    });
                });
            });
            if let Some(error) = &self.interval_error {
                ui.label(
                    RichText::new(error)
                        .size(ScaledStyle::Subheadline.size(font))
                        .color(theme.destructive),
                );
            } else {
                muted_label(
                    ui,
                    "检测间隔可设为 15–3600 秒。",
                    &theme,
                    ScaledStyle::Subheadline.size(font),
                );
            }
        });

        // Section: 开播提醒
        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 8.0;
            ui.label(
                RichText::new("开播提醒")
                    .size(ScaledStyle::Headline.size(font))
                    .strong()
                    .color(theme.text),
            );
            grouped_box(ui, &theme, |ui| {
                ui.horizontal(|ui| {
                    ui.label(RichText::new("开播通知").size(font).color(theme.text));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        toggle_switch(ui, &mut self.station.preferences.alerts, &theme, true);
                    });
                });
                divider(ui, &theme);
                ui.horizontal(|ui| {
                    let alerts_enabled = self.station.preferences.alerts;
                    ui.label(
                        RichText::new("播放提醒声音").size(font).color(if alerts_enabled {
                            theme.text
                        } else {
                            theme.tertiary
                        }),
                    );
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        toggle_switch(
                            ui,
                            &mut self.station.preferences.sound,
                            &theme,
                            alerts_enabled,
                        );
                    });
                });
                divider(ui, &theme);
                ui.horizontal(|ui| {
                    ui.vertical(|ui| {
                        ui.spacing_mut().item_spacing.y = 2.0;
                        ui.label(RichText::new("桌面通知服务").size(font).color(theme.text));
                        let sub = self
                            .notification_server
                            .as_deref()
                            .unwrap_or("未检测到通知守护进程");
                        ui.label(
                            RichText::new(sub)
                                .size(ScaledStyle::Subheadline.size(font))
                                .color(theme.secondary),
                        );
                    });
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let has_server = self.notification_server.is_some();
                        ui.add_enabled_ui(has_server, |ui| {
                            if secondary_button(ui, "发送测试通知", &theme).clicked() {
                                self.send_test_notification();
                            }
                        });
                    });
                });
            });
        });

        // Section: 提醒分区
        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 8.0;
            ui.label(
                RichText::new("提醒分区")
                    .size(ScaledStyle::Headline.size(font))
                    .strong()
                    .color(theme.text),
            );
            grouped_box(ui, &theme, |ui| {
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
                    ui.label(RichText::new("应用范围").size(font).color(theme.text));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        egui::ComboBox::from_id_salt("rules-scope")
                            .width(180.0)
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
                });

                divider(ui, &theme);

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
                    muted_label(
                        ui,
                        "全局分区适用于未单独自定义的 UP 主。分区筛选只影响通知，不隐藏直播卡片。",
                        &theme,
                        ScaledStyle::Subheadline.size(font),
                    );
                    let areas = self.available_areas();
                    let mut rules = self.station.preferences.effective_rules();
                    if Self::rules_editor(ui, &areas, &mut rules, &theme, font) {
                        self.station.preferences.set_effective_rules(rules);
                        self.persist_now();
                    }
                }
            });
        });
    }

    fn apply_interval(&mut self) {
        match self.interval_text.trim().parse::<i32>() {
            Ok(value) if Preferences::INTERVAL_RANGE.contains(&value) => {
                self.station.preferences.interval = value;
                self.interval_text = value.to_string();
                self.interval_error = None;
                self.persist_now();
            }
            _ => {
                self.interval_error = Some("请输入 15 到 3600 之间的整数。".into());
            }
        }
    }

    fn appearance_settings(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;

        ui.label(
            RichText::new("外观")
                .size(ScaledStyle::Headline.size(font))
                .strong()
                .color(theme.text),
        );

        grouped_box(ui, &theme, |ui| {
            // Row 1: 显示模式
            ui.horizontal(|ui| {
                ui.label(RichText::new("显示模式").size(font).color(theme.text));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let mut mode = self.station.preferences.appearance.mode;
                    if segmented_control(
                        ui,
                        &[
                            (AppearanceMode::System, "跟随系统"),
                            (AppearanceMode::Light, "日间"),
                            (AppearanceMode::Dark, "黑暗"),
                        ],
                        &mut mode,
                        &theme,
                        font,
                    ) {
                        self.station.preferences.appearance.mode = mode;
                        self.persist_now();
                    }
                });
            });

            divider(ui, &theme);

            // Row 2: 配色 (5 circular swatches matching macOS 外观设置-1.0.5.png)
            ui.horizontal(|ui| {
                ui.label(RichText::new("配色").size(font).color(theme.text));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.horizontal(|ui| {
                        ui.spacing_mut().item_spacing.x = 12.0;
                        let current = self.station.preferences.appearance.palette;
                        for palette in AppearancePalette::ALL {
                            let selected = current == palette;
                            let (rect, resp) =
                                ui.allocate_exact_size(vec2(46.0, 52.0), Sense::click());
                            let circle_center = pos2(rect.center().x, rect.top() + 17.0);
                            if selected {
                                ui.painter().circle_stroke(
                                    circle_center,
                                    15.5,
                                    Stroke::new(2.0, theme.accent),
                                );
                            }
                            let swatch = theme::palette_swatch(palette);
                            ui.painter().circle_filled(circle_center, 12.0, swatch);
                            ui.painter().circle_stroke(
                                circle_center,
                                12.0,
                                Stroke::new(0.75, theme.hairline),
                            );
                            let label_color = if selected {
                                theme.text
                            } else {
                                theme.secondary
                            };
                            ui.painter().text(
                                pos2(rect.center().x, rect.bottom() - 8.0),
                                egui::Align2::CENTER_CENTER,
                                palette.label(),
                                egui::FontId::proportional(ScaledStyle::Footnote.size(font)),
                                label_color,
                            );
                            if resp
                                .on_hover_cursor(egui::CursorIcon::PointingHand)
                                .clicked()
                            {
                                self.station.preferences.appearance.palette = palette;
                                match palette {
                                    AppearancePalette::White => {
                                        self.station.preferences.appearance.mode =
                                            AppearanceMode::Light;
                                    }
                                    AppearancePalette::Black => {
                                        self.station.preferences.appearance.mode =
                                            AppearanceMode::Dark;
                                    }
                                    _ => {}
                                }
                                self.persist_now();
                            }
                        }
                    });
                });
            });

            divider(ui, &theme);

            // Row 3: 字号
            ui.horizontal(|ui| {
                ui.label(RichText::new("字号").size(font).color(theme.text));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let mut size = self.station.preferences.appearance.font_size;
                    ui.label(
                        RichText::new(format!("{} pt", size.round() as i32))
                            .size(font)
                            .monospace()
                            .color(theme.secondary),
                    );
                    ui.label(
                        RichText::new("大")
                            .size(ScaledStyle::Subheadline.size(font))
                            .color(theme.secondary),
                    );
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
                        RichText::new("小")
                            .size(ScaledStyle::Subheadline.size(font))
                            .color(theme.secondary),
                    );
                });
            });
        });

        muted_label(
            ui,
            "选择纯白或纯黑会同时切到日间或黑暗模式；桌面小组件继续跟随系统外观。",
            &theme,
            ScaledStyle::Subheadline.size(font),
        );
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
        ui.horizontal(|ui| {
            ui.label(
                RichText::new("此 UP 主的开播提醒")
                    .size(font)
                    .color(theme.text),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if toggle_switch(ui, &mut alerts, &theme, true).changed() {
                    self.toggle_alerts(uid);
                }
            });
        });

        divider(ui, &theme);

        let mut custom = channel.category_rules.is_some();
        ui.horizontal(|ui| {
            ui.label(RichText::new("分区规则").size(font).color(theme.text));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if segmented_control(
                    ui,
                    &[(false, "跟随全局"), (true, "自定义分区")],
                    &mut custom,
                    &theme,
                    font,
                ) {
                    if custom {
                        let rules = self.station.preferences.effective_rules();
                        self.set_channel_rules(uid, Some(rules));
                    } else {
                        self.set_channel_rules(uid, None);
                    }
                }
            });
        });

        if !self.station.preferences.alerts {
            muted_label(
                ui,
                "全局开播通知已关闭，此处设置会保留。",
                &theme,
                ScaledStyle::Subheadline.size(font),
            );
        }
        if custom {
            muted_label(
                ui,
                "自定义分区只覆盖全局分区选择；仍受全局通知和此 UP 主开播提醒开关控制。",
                &theme,
                ScaledStyle::Subheadline.size(font),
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
            muted_label(
                ui,
                "此 UP 主使用全局分区规则。",
                &theme,
                ScaledStyle::Subheadline.size(font),
            );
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
        ui.horizontal(|ui| {
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                let can_reset = *rules != CategoryRules::default();
                ui.add_enabled_ui(can_reset, |ui| {
                    if secondary_button(ui, "全部开启", theme).clicked() {
                        *rules = CategoryRules::default();
                        changed = true;
                    }
                });
                ui.allocate_ui_with_layout(
                    vec2(ui.available_width().max(1.0), 0.0),
                    Layout::top_down(Align::Min),
                    |ui| {
                        muted_label(
                            ui,
                            "展开一级分区可单独设置二级分区；切换一级分区会同时设置其下全部二级分区。",
                            theme,
                            ScaledStyle::Subheadline.size(font),
                        );
                    },
                );
            });
        });

        for area in areas {
            divider(ui, theme);
            let enabled = rules.allows(area.id, None);
            let has_exceptions = area
                .children
                .iter()
                .any(|child| rules.allows(area.id, Some(child.id)) != enabled);

            if area.children.is_empty() {
                ui.horizontal(|ui| {
                    ui.label(RichText::new(&area.name).size(font).color(theme.text));
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let mut allowed = enabled;
                        if toggle_switch(ui, &mut allowed, theme, true).changed() {
                            rules.set_group(area.id, allowed);
                            changed = true;
                        }
                    });
                });
                continue;
            }

            let id = ui.make_persistent_id(("notification-area", area.id));
            let state =
                egui::collapsing_header::CollapsingState::load_with_default_open(ui.ctx(), id, false);
            let openness = state.openness(ui.ctx());
            let mut next_open = state.is_open();

            ui.horizontal(|ui| {
                let (chev_rect, chev_resp) =
                    ui.allocate_exact_size(vec2(18.0, 22.0), Sense::click());
                paint_icon(
                    ui.painter(),
                    Rect::from_center_size(chev_rect.center(), vec2(12.0, 12.0)),
                    if openness > 0.5 {
                        Icon::ChevronDown
                    } else {
                        Icon::ChevronRight
                    },
                    theme.secondary,
                );
                let title_resp = ui.add(
                    egui::Label::new(RichText::new(&area.name).size(font).color(theme.text))
                        .sense(Sense::click()),
                );
                if has_exceptions {
                    ui.label(
                        RichText::new("含单独设置")
                            .size(ScaledStyle::Footnote.size(font))
                            .color(theme.secondary),
                    );
                }
                if chev_resp.clicked() || title_resp.clicked() {
                    next_open = !next_open;
                }
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let mut allowed = enabled;
                    if toggle_switch(ui, &mut allowed, theme, true).changed() {
                        rules.set_group(area.id, allowed);
                        changed = true;
                    }
                });
            });

            let mut state = state;
            state.set_open(next_open);
            state.show_body_unindented(ui, |ui| {
                Frame::NONE
                    .inner_margin(Margin {
                        left: 24,
                        right: 4,
                        top: 4,
                        bottom: 4,
                    })
                    .show(ui, |ui| {
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing = vec2(12.0, 6.0);
                            for child in &area.children {
                                let mut allowed = rules.allows(area.id, Some(child.id));
                                if ui
                                    .checkbox(
                                        &mut allowed,
                                        RichText::new(&child.name)
                                            .size(ScaledStyle::Callout.size(font))
                                            .color(theme.text),
                                    )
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
