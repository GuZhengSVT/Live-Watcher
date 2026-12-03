//! Modal dialogs: add channel, channel alerts, remove, subscription editor and
//! the per-creator schedule window (1.0.5).

use egui::{vec2, Align, Frame, Layout, Margin, RichText, Sense, Ui};

use crate::app::App;
use crate::theme::{ScaledStyle, Theme};
use crate::ui::common::{
    accent_button, channel_avatar, destructive_button, grouped_box, hairline, modal_id,
    muted_label, secondary_button,
};
use crate::ui::icons::{paint_icon, Icon};
use crate::ui::settings::{modal_frame, padded_modal_frame};

impl App {
    pub fn dialogs_ui(&mut self, ctx: &egui::Context) {
        self.settings_ui(ctx);
        self.add_dialog_ui(ctx);
        self.rules_dialog_ui(ctx);
        self.remove_dialog_ui(ctx);
        self.editor_ui(ctx);
        self.schedule_dialog_ui(ctx);
    }

    fn add_dialog_ui(&mut self, ctx: &egui::Context) {
        if !self.add.open {
            return;
        }
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let mut submit = false;
        let mut cancel = false;
        let response = egui::Modal::new(modal_id("add-dialog"))
            .frame(padded_modal_frame(&theme))
            .show(ctx, |ui| {
                ui.set_width(440.0);
                ui.spacing_mut().item_spacing.y = 14.0;

                ui.horizontal_top(|ui| {
                    ui.spacing_mut().item_spacing.x = 14.0;
                    let (icon_rect, _) = ui.allocate_exact_size(vec2(36.0, 36.0), Sense::hover());
                    paint_icon(ui.painter(), icon_rect, Icon::PersonAdd, theme.accent);
                    ui.vertical(|ui| {
                        ui.spacing_mut().item_spacing.y = 4.0;
                        ui.label(
                            RichText::new("添加 UP 主")
                                .size(ScaledStyle::Title2.size(font))
                                .strong()
                                .color(theme.text),
                        );
                        muted_label(
                            ui,
                            "输入 UID，或粘贴 B 站个人空间、直播间链接。",
                            &theme,
                            font,
                        );
                    });
                });

                Frame::NONE
                    .inner_margin(Margin {
                        left: 50,
                        right: 0,
                        top: 0,
                        bottom: 0,
                    })
                    .show(ui, |ui| {
                        ui.spacing_mut().item_spacing.y = 8.0;
                        let edit = ui.add(
                            egui::TextEdit::singleline(&mut self.add.input)
                                .hint_text("UID、个人空间或直播间链接")
                                .desired_width(f32::INFINITY),
                        );
                        if self.add.focus {
                            edit.request_focus();
                            self.add.focus = false;
                        }
                        if edit.lost_focus()
                            && ui.input(|input| input.key_pressed(egui::Key::Enter))
                        {
                            submit = true;
                        }
                        if let Some(error) = &self.add.error {
                            modal_error_label(ui, error, &theme, font);
                        }
                    });

                ui.horizontal(|ui| {
                    if self.add.working {
                        ui.spinner();
                        muted_label(
                            ui,
                            "正在查找直播间…",
                            &theme,
                            ScaledStyle::Callout.size(font),
                        );
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let can_add = !self.add.working && !self.add.input.trim().is_empty();
                        if ui
                            .add_enabled_ui(can_add, |ui| accent_button(ui, "添加关注", &theme))
                            .inner
                            .clicked()
                        {
                            submit = true;
                        }
                        if ui
                            .add_enabled(!self.add.working, egui::Button::new("取消"))
                            .clicked()
                        {
                            cancel = true;
                        }
                    });
                });
            });
        if response.should_close() && !self.add.working {
            cancel = true;
        }
        if cancel {
            self.add.open = false;
            self.add.working = false;
        } else if submit {
            self.follow();
        }
    }

    fn rules_dialog_ui(&mut self, ctx: &egui::Context) {
        let Some(uid) = self.rules_dialog else {
            return;
        };
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let Some(channel) = self
            .station
            .channels
            .iter()
            .find(|channel| channel.id() == uid)
            .cloned()
        else {
            self.rules_dialog = None;
            return;
        };
        let mut close = false;
        let response = egui::Modal::new(modal_id("channel-rules"))
            .frame(modal_frame(&theme))
            .show(ctx, |ui| {
                let width = 520.0;
                ui.set_width(width);
                ui.spacing_mut().item_spacing.y = 0.0;

                Frame::NONE
                    .inner_margin(Margin::symmetric(20, 14))
                    .show(ui, |ui| {
                        ui.set_width((width - 40.0).max(1.0));
                        ui.horizontal(|ui| {
                            ui.spacing_mut().item_spacing.x = 12.0;
                            channel_avatar(
                                ui,
                                &self.images,
                                &channel.room,
                                36.0,
                                false,
                                None,
                                &theme,
                            );
                            ui.vertical(|ui| {
                                ui.spacing_mut().item_spacing.y = 1.0;
                                ui.label(
                                    RichText::new("开播提醒")
                                        .size(ScaledStyle::Title3.size(font))
                                        .strong()
                                        .color(theme.text),
                                );
                                ui.label(
                                    RichText::new(channel.room.display_name())
                                        .size(ScaledStyle::Subheadline.size(font))
                                        .color(theme.secondary),
                                );
                            });
                        });
                    });

                hairline(ui, &theme);

                egui::ScrollArea::vertical()
                    .auto_shrink([false, false])
                    .max_height(430.0)
                    .show(ui, |ui| {
                        Frame::NONE
                            .inner_margin(Margin::symmetric(20, 16))
                            .show(ui, |ui| {
                                ui.set_width((width - 40.0).max(1.0));
                                grouped_box(ui, &theme, |ui| {
                                    self.channel_rules_editor(ui, uid);
                                });
                            });
                    });

                hairline(ui, &theme);

                Frame::NONE
                    .inner_margin(Margin::symmetric(20, 12))
                    .show(ui, |ui| {
                        ui.set_width((width - 40.0).max(1.0));
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if accent_button(ui, "完成", &theme).clicked() {
                                close = true;
                            }
                        });
                    });
            });
        if close || response.should_close() {
            self.rules_dialog = None;
        }
    }

    fn remove_dialog_ui(&mut self, ctx: &egui::Context) {
        let Some(uid) = self.removing_channel else {
            return;
        };
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let name = self
            .station
            .channels
            .iter()
            .find(|channel| channel.id() == uid)
            .map(|channel| channel.room.display_name())
            .unwrap_or_else(|| format!("UID {uid}"));
        let mut remove = false;
        let mut cancel = false;
        let response = egui::Modal::new(modal_id("remove-channel"))
            .frame(padded_modal_frame(&theme))
            .show(ctx, |ui| {
                ui.set_width(380.0);
                ui.spacing_mut().item_spacing.y = 12.0;
                ui.label(
                    RichText::new(format!("移除「{name}」？"))
                        .size(ScaledStyle::Title3.size(font))
                        .strong()
                        .color(theme.text),
                );
                muted_label(
                    ui,
                    "移除后将停止检测该直播间，也不会再收到开播提醒。",
                    &theme,
                    font,
                );
                ui.horizontal(|ui| {
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if destructive_button(ui, "移除", &theme).clicked() {
                            remove = true;
                        }
                        if secondary_button(ui, "取消", &theme).clicked() {
                            cancel = true;
                        }
                    });
                });
            });
        if response.should_close() {
            cancel = true;
        }
        if remove {
            self.remove_channel(uid);
        } else if cancel {
            self.removing_channel = None;
        }
    }

    fn editor_ui(&mut self, ctx: &egui::Context) {
        let Some(snapshot) = self.editor.clone() else {
            return;
        };
        let feed = snapshot.feed_id.and_then(|id| {
            self.schedules
                .subscriptions
                .iter()
                .find(|feed| feed.id() == id)
        });
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let mut working = snapshot.working;
        let mut channel_id = snapshot.channel_id;
        let mut remove_confirm = snapshot.remove_confirm;
        let mut show_warnings = snapshot.show_warnings;
        let mut submit = false;
        let mut close = false;
        let mut remove = false;
        let linked_channel = snapshot.fixed_channel_id.and_then(|id| {
            self.station
                .channels
                .iter()
                .find(|channel| channel.id() == id)
        });
        let linked_room_id = linked_channel.map(|channel| channel.room.room_id);
        let show_sample = feed.is_none()
            && (snapshot.fixed_channel_id.is_none() || linked_room_id == Some(25_034_104));
        let known_channel_ids: Vec<i64> = self.station.channels.iter().map(|c| c.id()).collect();

        let response = egui::Modal::new(modal_id("subscription-editor"))
            .frame(padded_modal_frame(&theme))
            .show(ctx, |ui| {
                ui.set_width(480.0);
                ui.spacing_mut().item_spacing.y = 14.0;

                ui.horizontal_top(|ui| {
                    ui.spacing_mut().item_spacing.x = 14.0;
                    let (icon_rect, _) = ui.allocate_exact_size(vec2(36.0, 36.0), Sense::hover());
                    paint_icon(ui.painter(), icon_rect, Icon::CalendarAdd, theme.accent);
                    ui.vertical(|ui| {
                        ui.spacing_mut().item_spacing.y = 4.0;
                        ui.label(
                            RichText::new(if feed.is_some() {
                                "编辑订阅"
                            } else {
                                "导入 ICS 订阅"
                            })
                            .size(ScaledStyle::Title2.size(font))
                            .strong()
                            .color(theme.text),
                        );
                        muted_label(
                            ui,
                            "支持 https:// 与 webcal:// 开头的日历链接，日程按本机时区显示。",
                            &theme,
                            font,
                        );
                    });
                });

                Frame::NONE
                    .inner_margin(Margin {
                        left: 50,
                        right: 0,
                        top: 0,
                        bottom: 0,
                    })
                    .show(ui, |ui| {
                        ui.spacing_mut().item_spacing.y = 10.0;
                        if let Some(editor) = self.editor.as_mut() {
                            let edit = ui.add(
                                egui::TextEdit::singleline(&mut editor.input)
                                    .hint_text("https://…/schedule.ics")
                                    .desired_width(f32::INFINITY),
                            );
                            if edit.lost_focus()
                                && ui.input(|input| input.key_pressed(egui::Key::Enter))
                            {
                                submit = true;
                            }
                        }
                        if let Some(id) = snapshot.fixed_channel_id {
                            let name = linked_channel
                                .map(|channel| channel.room.display_name())
                                .unwrap_or_else(|| format!("UID {id}"));
                            muted_label(
                                ui,
                                &format!("关联 UP 主 · {name}"),
                                &theme,
                                ScaledStyle::Callout.size(font),
                            );
                        } else {
                            let selected = match channel_id {
                                None => "独立订阅".to_owned(),
                                Some(id) => self
                                    .station
                                    .channels
                                    .iter()
                                    .find(|channel| channel.id() == id)
                                    .map(|channel| channel.room.display_name())
                                    .unwrap_or_else(|| format!("UID {id}")),
                            };
                            ui.horizontal(|ui| {
                                ui.label(RichText::new("关联 UP 主").size(font).color(theme.text));
                                egui::ComboBox::from_id_salt("editor-channel")
                                    .selected_text(selected)
                                    .show_ui(ui, |ui| {
                                        ui.selectable_value(&mut channel_id, None, "独立订阅");
                                        let choices: Vec<(i64, String)> = self
                                            .station
                                            .channels
                                            .iter()
                                            .map(|channel| {
                                                (channel.id(), channel.room.display_name())
                                            })
                                            .collect();
                                        for (id, name) in choices {
                                            ui.selectable_value(&mut channel_id, Some(id), name);
                                        }
                                        if let Some(id) = channel_id {
                                            if !known_channel_ids.contains(&id) {
                                                ui.selectable_value(
                                                    &mut channel_id,
                                                    Some(id),
                                                    format!("UID {id}"),
                                                );
                                            }
                                        }
                                    });
                            });
                        }
                        if show_sample && ui.link("使用明前奶绿的示例周表").clicked() {
                            if let Some(editor) = self.editor.as_mut() {
                                editor.input = "https://laplace.live/schedule.ics".to_owned();
                            }
                            if channel_id.is_none() {
                                channel_id = self
                                    .station
                                    .channels
                                    .iter()
                                    .find(|channel| channel.room.room_id == 25_034_104)
                                    .map(|channel| channel.id());
                            }
                        }

                        if let Some(feed) = &feed {
                            muted_label(
                                ui,
                                &format!("最近同步 · {}", feed.record.updated),
                                &theme,
                                ScaledStyle::Callout.size(font),
                            );
                            if !feed.document.calendar.warnings.is_empty() {
                                egui::CollapsingHeader::new(format!(
                                    "日历解析提示（{}）",
                                    feed.document.calendar.warnings.len()
                                ))
                                .default_open(show_warnings)
                                .show(ui, |ui| {
                                    for warning in &feed.document.calendar.warnings {
                                        ui.label(
                                            RichText::new(warning)
                                                .size(ScaledStyle::Callout.size(font))
                                                .color(theme.secondary),
                                        );
                                    }
                                });
                                show_warnings = true;
                            }
                        }

                        if let Some(error) =
                            self.editor.as_ref().and_then(|editor| editor.error.clone())
                        {
                            modal_error_label(ui, &error, &theme, font);
                        }
                    });

                if remove_confirm {
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("取消这份日程订阅？")
                                .size(font)
                                .color(theme.destructive),
                        );
                        if destructive_button(ui, "取消订阅", &theme).clicked() {
                            remove = true;
                        }
                        if secondary_button(ui, "保留订阅", &theme).clicked() {
                            remove_confirm = false;
                        }
                    });
                }

                ui.horizontal(|ui| {
                    if feed.is_some()
                        && !working
                        && ui
                            .add(
                                egui::Button::new(
                                    RichText::new("取消订阅…")
                                        .size(font)
                                        .color(theme.destructive),
                                )
                                .frame(false),
                            )
                            .clicked()
                    {
                        remove_confirm = true;
                    }
                    if working {
                        ui.spinner();
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        let can_submit = !working
                            && self
                                .editor
                                .as_ref()
                                .map(|editor| !editor.input.trim().is_empty())
                                .unwrap_or(false);
                        let submit_label = if feed.is_some() { "保存" } else { "订阅" };
                        if ui
                            .add_enabled_ui(can_submit, |ui| {
                                accent_button(ui, submit_label, &theme)
                            })
                            .inner
                            .clicked()
                        {
                            submit = true;
                        }
                        if ui
                            .add_enabled(!working, egui::Button::new("取消"))
                            .clicked()
                        {
                            close = true;
                        }
                    });
                });
                working = self
                    .editor
                    .as_ref()
                    .map(|editor| editor.working)
                    .unwrap_or(false);
            });
        if let Some(editor) = &mut self.editor {
            editor.channel_id = channel_id;
            editor.remove_confirm = remove_confirm;
            editor.show_warnings = show_warnings;
        }
        if remove {
            if let Some(feed) = &feed {
                self.remove_subscription(feed.id());
            }
        } else if close || (response.should_close() && !working) {
            self.editor = None;
        } else if submit {
            self.save_subscription();
        }
    }

    fn schedule_dialog_ui(&mut self, ctx: &egui::Context) {
        let Some(uid) = self.schedule_modal else {
            return;
        };
        let theme = self.theme;
        let response = egui::Modal::new(modal_id("schedule-window"))
            .frame(modal_frame(&theme))
            .show(ctx, |ui| {
                ui.set_width((ctx.content_rect().width() - 72.0).clamp(1.0, 640.0));
                ui.spacing_mut().item_spacing.y = 0.0;
                self.timeline_ui(ui, Some(uid));
            });
        if response.should_close() {
            self.schedule_modal = None;
        }
    }
}

fn modal_error_label(ui: &mut Ui, error: &str, theme: &Theme, font: f32) {
    ui.horizontal(|ui| {
        let (rect, _) = ui.allocate_exact_size(vec2(14.0, 14.0), Sense::hover());
        paint_icon(ui.painter(), rect, Icon::Warning, theme.destructive);
        ui.add(
            egui::Label::new(
                RichText::new(error)
                    .size(ScaledStyle::Callout.size(font))
                    .color(theme.destructive),
            )
            .wrap()
            .selectable(true),
        );
    });
}
