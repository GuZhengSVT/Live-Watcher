//! Import and export the same configuration file as Live Watcher for macOS.

use std::collections::HashSet;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::os::unix::fs::OpenOptionsExt;
use std::path::{Path, PathBuf};

use egui::{Color32, Ui};
use livewatcher_core::backup::{ConfigurationBackup, Scope};
use livewatcher_core::{Result, Timestamp, WatchError};

use crate::app::App;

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
        let settings = &mut self.backup_settings;
        if let Some((backup, selected)) = &mut settings.importing {
            ui.label("选择要导入的项目。关注和周表将与现有配置合并。");
            scope_choices(ui, &backup.scopes(), selected);
            let (cancel, import) = ui
                .horizontal(|ui| {
                    let cancel = ui.button("取消").clicked();
                    let import = ui
                        .add_enabled(!selected.is_empty(), egui::Button::new("导入所选项目"))
                        .clicked();
                    (cancel, import)
                })
                .inner;
            if cancel {
                settings.importing = None;
                settings.feedback = None;
            } else if import {
                let backup = backup.clone().selecting(selected);
                let result = self.restore_backup(&backup);
                if result.is_ok() {
                    self.backup_settings.importing = None;
                }
                self.backup_settings.feedback = Some(result);
            }
        } else {
            ui.label("配置文件路径");
            ui.add(egui::TextEdit::singleline(&mut settings.path).desired_width(f32::INFINITY));
            if ui
                .add_enabled(
                    !settings.path.trim().is_empty(),
                    egui::Button::new("读取要导入的文件"),
                )
                .clicked()
            {
                settings.feedback = None;
                match backup_path(&settings.path)
                    .and_then(|path| ConfigurationBackup::read(&fs::read(path)?))
                {
                    Ok(backup) => {
                        let scopes = backup.scopes();
                        settings.importing = Some((backup, scopes));
                    }
                    Err(error) => settings.feedback = Some(Err(error)),
                }
            }
            ui.separator();
            ui.label("选择要导出的项目");
            scope_choices(ui, &Scope::ALL.into_iter().collect(), &mut settings.export);
            if ui
                .add_enabled(
                    !settings.path.trim().is_empty() && !settings.export.is_empty(),
                    egui::Button::new("导出到该路径"),
                )
                .clicked()
            {
                self.backup_settings.feedback = Some(self.export_backup());
            }
        }
        match &self.backup_settings.feedback {
            Some(Ok(message)) => {
                ui.label(message);
            }
            Some(Err(error)) => {
                ui.colored_label(Color32::from_rgb(200, 70, 60), error.to_string());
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

fn scope_choices(ui: &mut Ui, available: &HashSet<Scope>, selected: &mut HashSet<Scope>) {
    for scope in Scope::ALL
        .into_iter()
        .filter(|scope| available.contains(scope))
    {
        let mut checked = selected.contains(&scope);
        if ui.checkbox(&mut checked, scope.label()).changed() {
            if checked {
                selected.insert(scope);
            } else {
                selected.remove(&scope);
            }
        }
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
