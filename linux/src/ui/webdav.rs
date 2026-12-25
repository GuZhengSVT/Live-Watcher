use std::time::{Duration, Instant};

use chrono::{Local, Utc};
use egui::{RichText, TextEdit, Ui};
use livewatcher_core::backup::{ConfigurationBackup, Scope};
use livewatcher_core::{Result, Timestamp, WatchError};

use crate::app::{send, App, Msg};
use crate::theme::ScaledStyle;
use crate::ui::common::{
    accent_button, destructive_button, grouped_box, muted_label, secondary_button, toggle_switch,
};
use crate::webdav::{self, Account, Action, Completion, LocalProfile, Profile, Transfer};

pub struct WebDavSettings {
    saved: Profile,
    form: Account,
    password: String,
    confirm: Option<Action>,
    busy: bool,
    next: Instant,
    feedback: Option<Result<String>>,
}

impl Default for WebDavSettings {
    fn default() -> Self {
        let (saved, feedback) = match Profile::load() {
            Ok(saved) => (saved, None),
            Err(error) => (Profile::default(), Some(Err(error))),
        };
        Self {
            form: saved.account.clone(),
            saved,
            feedback,
            password: String::new(),
            confirm: None,
            busy: false,
            next: Instant::now(),
        }
    }
}

impl App {
    fn dav_snapshot(&self) -> Result<ConfigurationBackup> {
        if !self.readable {
            return Err(WatchError::message("无法读取本机配置。"));
        }
        Ok(ConfigurationBackup::from_station(
            &self.station,
            Some(self.schedules.configuration_schedules()?),
            &Scope::ALL.into_iter().collect(),
        ))
    }

    pub fn tick_webdav(&mut self) {
        let state = &self.webdav;
        if !state.busy
            && state.confirm.is_none()
            && state.saved.account.automatic
            && state.saved.last_sync.is_some()
            && Instant::now() >= state.next
        {
            self.start_webdav(Action::Sync, false);
        }
    }

    fn start_webdav(&mut self, action: Action, manual: bool) {
        self.webdav.next = Instant::now() + Duration::from_secs(300);
        let local = match action {
            Action::Save | Action::Clear => None,
            _ => match self.dav_snapshot() {
                Ok(snapshot) => Some(snapshot),
                Err(error) => {
                    self.webdav.feedback = Some(Err(error));
                    return;
                }
            },
        };
        let state = &mut self.webdav;
        state.busy = true;
        state.feedback = None;
        let previous = state.saved.clone();
        let form = manual.then(|| (state.form.clone(), std::mem::take(&mut state.password)));
        let tx = self.tx.clone();
        self.runtime.spawn(async move {
            let done = webdav::execute(previous, form, action, local).await;
            send(&tx, Msg::WebDav(Box::new(done)));
        });
    }

    pub fn finish_webdav(&mut self, done: Completion) {
        self.webdav.busy = false;
        if done.manual && (done.profile.account != self.webdav.saved.account || done.result.is_ok())
        {
            self.webdav.form = done.profile.account.clone();
        }
        self.webdav.saved = done.profile;
        self.webdav.feedback = Some(match done.result {
            Ok(Some(transfer)) => self.apply_transfer(transfer),
            Ok(None) => {
                let profile = &self.webdav.saved;
                let message = if profile.account.address.is_empty() {
                    "已清除本机连接。"
                } else if profile.account.automatic && profile.last_sync.is_none() {
                    "已保存。首次请点「立即同步」。"
                } else {
                    "已保存连接设置。"
                };
                Ok(message.into())
            }
            Err(error) => Err(error),
        });
    }

    fn apply_transfer(&mut self, transfer: Transfer) -> Result<String> {
        let mut local_hash = transfer.local_hash;
        if let Some(config) = transfer.download {
            if webdav::local_hash(&self.dav_snapshot()?)? != local_hash {
                return Err(WatchError::message("同步期间本机配置已更改，请重新同步。"));
            }
            let station = config.sync_station(&self.station, Timestamp::now())?;
            let schedules = self
                .schedules
                .prepare_configuration_sync(config.schedules().unwrap_or_default())?;
            self.import_station(station)?;
            self.schedules
                .import_configuration(schedules)
                .map_err(|_| {
                    WatchError::message("其他配置已应用，周表保存失败。请重试下载远端。")
                })?;
            local_hash = webdav::local_hash(&self.dav_snapshot()?)?;
        }
        let mut saved = self.webdav.saved.clone();
        saved.local_hash = local_hash;
        saved.remote_hash = transfer.remote_hash;
        saved.etag = transfer.etag;
        saved.last_sync = Some(Utc::now());
        saved.persist()?;
        self.webdav.saved = saved;
        Ok(transfer.message.into())
    }

    pub fn webdav_settings_ui(&mut self, ui: &mut Ui) {
        let theme = self.theme;
        let font = self.station.preferences.appearance.font_size as f32;
        let small = ScaledStyle::Subheadline.size(font);
        let state = &mut self.webdav;
        let mut action = None;
        let enabled = !state.busy && state.confirm.is_none();
        ui.add_enabled_ui(enabled, |ui| {
            grouped_box(ui, &theme, |ui| {
                ui.label(RichText::new("WebDAV 地址").color(theme.text));
                ui.add(TextEdit::singleline(&mut state.form.address)
                        .hint_text("https://example.com/dav/").desired_width(f32::INFINITY));
                if state.form.address.trim_start().to_ascii_lowercase().starts_with("http://") {
                    ui.colored_label(theme.destructive, "HTTP 会明文传输账号、密码和配置，建议改用 HTTPS。");
                }
                ui.label("用户名");
                ui.add(TextEdit::singleline(&mut state.form.username).desired_width(f32::INFINITY));
                ui.label("密码");
                let saved = state.form.username == state.saved.account.username
                    && state.form.address == state.saved.account.address
                    && (state.saved.has_password || !state.saved.session_password.is_empty());
                ui.add(TextEdit::singleline(&mut state.password).password(true).desired_width(f32::INFINITY)
                    .hint_text(if saved { "留空沿用当前密码" } else { "密码或应用密码" }));
                ui.horizontal(|ui| {
                    toggle_switch(ui, &mut state.form.automatic, &theme, enabled);
                    ui.label("自动同步");
                });
            });
            muted_label(ui, "支持 HTTPS 和 HTTP。填写已有目录或完整 JSON 文件地址。默认使用 LiveWatcher-config.json。首次手动同步后，可在启动时和运行期间每 5 分钟自动同步。", &theme, small);
            ui.horizontal_wrapped(|ui| {
                if secondary_button(ui, "保存设置", &theme).clicked() { action = Some(Action::Save); }
                if accent_button(ui, "立即同步", &theme).clicked() { action = Some(Action::Sync); }
            });
        });
        if state.busy {
            ui.label("正在处理…");
        }
        if let Some(when) = state.saved.last_sync {
            muted_label(
                ui,
                &format!(
                    "上次同步  {}",
                    when.with_timezone(&Local).format("%Y-%m-%d %H:%M")
                ),
                &theme,
                small,
            );
        }
        if state.saved.session_only {
            muted_label(
                ui,
                "密钥环不可用，密码仅在本次运行有效。重启后请重新填写或配置 libsecret。",
                &theme,
                small,
            );
        }
        match &state.feedback {
            Some(Ok(message)) => muted_label(ui, message, &theme, small),
            Some(Err(error)) => {
                ui.colored_label(theme.destructive, error.to_string());
            }
            None => {}
        }
        muted_label(
            ui,
            "同步全部五项配置，取消关注和移除周表也会同步。",
            &theme,
            small,
        );
        if let Some(pending) = state.confirm {
            ui.label(match pending {
                Action::Upload => "用本机完整配置覆盖远端文件？",
                Action::Download => "用远端完整配置替换本机？仅本机有的关注和周表会被移除。",
                _ => "清除本机的连接信息和密码？远端文件会保留。",
            });
            ui.horizontal(|ui| {
                if secondary_button(ui, "取消", &theme).clicked() {
                    state.confirm = None;
                }
                if destructive_button(ui, "确认", &theme).clicked() {
                    state.confirm = None;
                    action = Some(pending);
                }
            });
        } else {
            ui.add_enabled_ui(enabled, |ui| {
                ui.horizontal_wrapped(|ui| {
                    for (op, label) in [
                        (Action::Upload, "上传本机…"),
                        (Action::Download, "下载远端…"),
                        (Action::Clear, "清除连接…"),
                    ] {
                        if secondary_button(ui, label, &theme).clicked() {
                            state.confirm = Some(op);
                        }
                    }
                });
            });
        }
        if let Some(action) = action {
            self.start_webdav(action, true);
        }
    }
}
