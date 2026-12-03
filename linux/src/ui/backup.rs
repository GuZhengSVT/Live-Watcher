//! Import and export the same configuration file as Live Watcher for macOS and Android (1.0.5).

use std::collections::HashSet;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::os::unix::fs::OpenOptionsExt;
use std::path::{Path, PathBuf};

use egui::{vec2, Align, Layout, RichText, Sense, Ui};
use livewatcher_core::backup::{ConfigurationBackup, Scope};
use livewatcher_core::{Result, Timestamp, WatchError};

use crate::app::App;
use crate::theme::{ScaledStyle, Theme};
use crate::ui::common::{
    accent_button, divider, grouped_box, muted_label, secondary_button, toggle_switch,
};
use crate::ui::icons::{paint_icon, Icon};

pub struct BackupSettings {
    path: String,
    export: HashSet<Scope>,
    importing: Option<(ConfigurationBackup, HashSet<Scope>)>,
    feedback: Option<Result<String>>,
}

impl Default for BackupSettings {
    fn default() -> Self {
        Self {
            path: "~/live-watcher-configuration.json".into(),
            export: Scope::ALL.into_iter().collect(),
            importing: None,
            feedback: None,
        }
    }
}

impl App {
    pub fn backup_settings_ui(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let settings = &mut self.backup_settings;
        let mut import_action: Option<ConfigurationBackup> = None;
        let mut cancel_import = false;
        let mut read_requested = false;
        let mut export_requested = false;

        if let Some((backup, selected)) = &mut settings.importing {
            let import_title = backup_path(&settings.path)
                .ok()
                .and_then(|p| p.file_name().map(|n| n.to_string_lossy().into_owned()))
                .map(|name| format!("从「{name}」导入"))
                .unwrap_or_else(|| "选择要导入的项目".into());

            ui.label(
                RichText::new(import_title)
                    .size(ScaledStyle::Headline.size(font))
                    .strong()
                    .color(theme.text),
            );
            grouped_box(ui, &theme, |ui| {
                scope_choices(ui, &backup.scopes(), selected, &theme, font);
            });
            muted_label(
                ui,
                "关注和周表会合并到现有列表。匹配主播的提醒、匹配链接的周表设置，以及所选的全局设置和外观会以文件为准。",
                &theme,
                ScaledStyle::Subheadline.size(font),
            );
            grouped_box(ui, &theme, |ui| {
                let (cancel, import) = ui
                    .horizontal(|ui| {
                        let cancel = secondary_button(ui, "取消", &theme).clicked();
                        let import = ui
                            .with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.add_enabled_ui(!selected.is_empty(), |ui| {
                                    accent_button(ui, "导入所选项目", &theme).clicked()
                                })
                                .inner
                            })
                            .inner;
                        (cancel, import)
                    })
                    .inner;
                if cancel {
                    cancel_import = true;
                } else if import {
                    import_action = Some(backup.clone().selecting(selected));
                }
            });
        } else {
            ui.label(
                RichText::new("选择要导出的项目")
                    .size(ScaledStyle::Headline.size(font))
                    .strong()
                    .color(theme.text),
            );
            grouped_box(ui, &theme, |ui| {
                scope_choices(
                    ui,
                    &Scope::ALL.into_iter().collect(),
                    &mut settings.export,
                    &theme,
                    font,
                );
            });

            grouped_box(ui, &theme, |ui| {
                ui.label(RichText::new("配置文件路径").size(font).color(theme.text));
                ui.add(egui::TextEdit::singleline(&mut settings.path).desired_width(f32::INFINITY));
                divider(ui, &theme);
                let has_path = !settings.path.trim().is_empty();
                let can_export = has_path && !settings.export.is_empty();
                let (read_clicked, export_clicked) = ui
                    .horizontal(|ui| {
                        let read_clicked = ui
                            .add_enabled_ui(has_path, |ui| {
                                secondary_button(ui, "读取配置文件…", &theme).clicked()
                            })
                            .inner;
                        let export_clicked = ui
                            .with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.add_enabled_ui(can_export, |ui| {
                                    accent_button(ui, "导出所选项目…", &theme).clicked()
                                })
                                .inner
                            })
                            .inner;
                        (read_clicked, export_clicked)
                    })
                    .inner;
                read_requested = read_clicked;
                export_requested = export_clicked;
            });
        }

        if cancel_import {
            self.backup_settings.importing = None;
            self.backup_settings.feedback = None;
        } else if let Some(backup) = import_action {
            let result = self.restore_backup(&backup);
            if result.is_ok() {
                self.backup_settings.importing = None;
            }
            self.backup_settings.feedback = Some(result);
        } else if read_requested {
            self.backup_settings.feedback = None;
            match backup_path(&self.backup_settings.path)
                .and_then(|path| ConfigurationBackup::read(&fs::read(path)?))
            {
                Ok(backup) => {
                    let scopes = backup.scopes();
                    self.backup_settings.importing = Some((backup, scopes));
                }
                Err(error) => self.backup_settings.feedback = Some(Err(error)),
            }
        } else if export_requested {
            self.backup_settings.feedback = Some(self.export_backup());
        }

        match &self.backup_settings.feedback {
            Some(Ok(message)) => {
                grouped_box(ui, &theme, |ui| {
                    ui.horizontal(|ui| {
                        let (rect, _) = ui.allocate_exact_size(vec2(16.0, 16.0), Sense::hover());
                        paint_icon(ui.painter(), rect, Icon::CheckCircle, theme.accent);
                        ui.add(
                            egui::Label::new(
                                RichText::new(message)
                                    .size(ScaledStyle::Callout.size(font))
                                    .color(theme.secondary),
                            )
                            .wrap(),
                        );
                    });
                });
            }
            Some(Err(error)) => {
                grouped_box(ui, &theme, |ui| {
                    ui.horizontal(|ui| {
                        let (rect, _) = ui.allocate_exact_size(vec2(16.0, 16.0), Sense::hover());
                        paint_icon(ui.painter(), rect, Icon::Warning, theme.destructive);
                        ui.add(
                            egui::Label::new(
                                RichText::new(error.to_string())
                                    .size(ScaledStyle::Callout.size(font))
                                    .color(theme.destructive),
                            )
                            .wrap()
                            .selectable(true),
                        );
                    });
                });
            }
            None => {}
        }
    }

    fn export_backup(&self) -> Result<String> {
        let settings = &self.backup_settings;
        if !self.readable
            && settings
                .export
                .iter()
                .any(|scope| *scope != Scope::Schedules)
        {
            return Err(WatchError::message("无法读取当前关注列表和设置。"));
        }
        let schedules = settings
            .export
            .contains(&Scope::Schedules)
            .then(|| self.schedules.configuration_schedules())
            .transpose()?;
        let backup = ConfigurationBackup::from_station(&self.station, schedules, &settings.export);
        let path = backup_path(&settings.path)?;
        write_new_file(&path, &serde_json::to_vec_pretty(&backup)?)?;
        Ok(format!("已导出到 {}", path.display()))
    }

    fn restore_backup(&mut self, backup: &ConfigurationBackup) -> Result<String> {
        let station = if backup.has_station_data() {
            if !self.readable {
                return Err(WatchError::message("无法读取当前关注列表和设置。"));
            }
            Some(backup.merge_station(&self.station, Timestamp::now())?)
        } else {
            None
        };
        let schedules = backup
            .schedules()
            .map(|entries| self.schedules.prepare_configuration_import(entries))
            .transpose()?;
        let mut station_saved = false;
        let mut skipped = 0;
        if let Some((next, count)) = station {
            station_saved = next != self.station;
            self.import_station(next)?;
            skipped = count;
        }
        if let Some(schedules) = schedules {
            if let Err(error) = self.schedules.import_configuration(schedules) {
                return Err(if station_saved {
                    WatchError::message(format!(
                        "已导入其他所选项目。周表导入未完成，可重试。\n{error}"
                    ))
                } else {
                    error
                });
            }
        }
        if skipped == 0 {
            Ok("已导入所选项目。".into())
        } else {
            Ok(format!(
                "导入完成。已跳过 {skipped} 条未关注主播的单独提醒。"
            ))
        }
    }
}

fn scope_choices(
    ui: &mut Ui,
    available: &HashSet<Scope>,
    selected: &mut HashSet<Scope>,
    theme: &Theme,
    font: f32,
) {
    let items: Vec<Scope> = Scope::ALL
        .into_iter()
        .filter(|scope| available.contains(scope))
        .collect();
    for (index, scope) in items.into_iter().enumerate() {
        if index > 0 {
            divider(ui, theme);
        }
        let mut checked = selected.contains(&scope);
        ui.horizontal(|ui| {
            ui.label(RichText::new(scope.label()).size(font).color(theme.text));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if toggle_switch(ui, &mut checked, theme, true).changed() {
                    if checked {
                        selected.insert(scope);
                    } else {
                        selected.remove(&scope);
                    }
                }
            });
        });
    }
}

fn backup_path(input: &str) -> Result<PathBuf> {
    let path = input.trim();
    if let Some(relative) = path.strip_prefix("~/") {
        let home =
            std::env::home_dir().ok_or_else(|| WatchError::message("无法确定用户主目录。"))?;
        return Ok(home.join(relative));
    }
    Ok(PathBuf::from(path))
}

fn write_new_file(path: &Path, bytes: &[u8]) -> Result<()> {
    let mut file = OpenOptions::new()
        .write(true)
        .create_new(true)
        .mode(0o600)
        .open(path)
        .map_err(|error| {
            if error.kind() == std::io::ErrorKind::AlreadyExists {
                WatchError::message("目标文件已存在，请指定一个新的文件名。")
            } else {
                error.into()
            }
        })?;
    if let Err(error) = file.write_all(bytes) {
        drop(file);
        let _ = fs::remove_file(path);
        return Err(error.into());
    }
    Ok(())
}
