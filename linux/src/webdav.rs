//! The WebDAV file is a complete v1 configuration. Revisions and credentials
//! are local to the account and never part of an export.
use std::io::Write;
use std::process::{Command, Stdio};
use std::time::Duration;

use chrono::{DateTime, Utc};
use livewatcher_core::{backup::ConfigurationBackup, store, Result, WatchError};
use reqwest::{header, Client, RequestBuilder, StatusCode, Url};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

const LIMIT: usize = 16 * 1024 * 1024;

fn hash(bytes: &[u8]) -> String {
    format!("{:x}", Sha256::digest(bytes))
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Action {
    Save,
    Sync,
    Upload,
    Download,
    Clear,
}

#[derive(Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Account {
    pub address: String,
    pub username: String,
    pub automatic: bool,
}

impl Account {
    fn url(&self) -> Result<Url> {
        let invalid = || {
            WatchError::message(
                "请输入以 https:// 或 http:// 开头的目录或 JSON 文件地址，账号和密码请单独填写。",
            )
        };
        let mut url = Url::parse(self.address.trim()).map_err(|_| invalid())?;
        if !matches!(url.scheme(), "http" | "https")
            || !self
                .address
                .trim()
                .to_ascii_lowercase()
                .starts_with(&format!("{}://", url.scheme()))
            || url.host().is_none()
            || url.port() == Some(0)
            || !url.username().is_empty()
            || url.password().is_some()
            || url.query().is_some()
            || url.fragment().is_some()
        {
            return Err(invalid());
        }
        if !url.path().to_ascii_lowercase().ends_with(".json") {
            url.path_segments_mut()
                .map_err(|_| invalid())?
                .pop_if_empty()
                .push("LiveWatcher-config.json");
        }
        Ok(url)
    }

    // secret-tool reads the password on stdin. Neither credentials nor the URL
    // should be visible in the process list.
    fn secret(&self, operation: &str, password: Option<&str>) -> Result<String> {
        let key = hash(format!("{}\n{}", self.url()?, self.username).as_bytes());
        let mut command = Command::new("/usr/bin/secret-tool");
        command.arg(operation);
        if password.is_some() {
            command.arg("--label=Live Watcher WebDAV");
        }
        let mut child = command
            .args([
                "application",
                "cn.guzhengsvt.LiveWatcher",
                "destination",
                &key,
            ])
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()?;
        if let (Some(text), Some(mut input)) = (password, child.stdin.take()) {
            input.write_all(text.as_bytes())?;
        }
        let output = child.wait_with_output()?;
        if !output.status.success() {
            return Err(WatchError::message("无法访问桌面密钥环，请重新填写密码。"));
        }
        String::from_utf8(output.stdout)
            .map(|s| s.trim_end_matches('\n').to_owned())
            .map_err(|_| WatchError::message("密钥环中的密码无法读取。"))
    }
}

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct Profile {
    pub account: Account,
    pub has_password: bool,
    pub session_only: bool,
    #[serde(skip)]
    pub session_password: String,
    pub local_hash: String,
    pub remote_hash: String,
    pub etag: Option<String>,
    pub last_sync: Option<DateTime<Utc>>,
}

impl Profile {
    pub fn load() -> Result<Self> {
        let path = store::config_dir()?.join("webdav.json");
        match store::read_text(&path)? {
            Some(text) => Ok(serde_json::from_str(&text)?),
            None => Ok(Self::default()),
        }
    }

    pub fn persist(&self) -> Result<()> {
        store::atomic_write(
            &store::config_dir()?.join("webdav.json"),
            &serde_json::to_vec(self)?,
        )
    }

    fn configure(&self, action: Action, mut account: Account, password: String) -> Result<Self> {
        if action == Action::Clear {
            if self.has_password {
                self.account.secret("clear", None)?;
            }
            let empty = Self::default();
            empty.persist()?;
            return Ok(empty);
        }
        account.address = account.address.trim().to_owned();
        account.username = account.username.trim().to_owned();
        if account.username.contains(':') || account.username.is_empty() && !password.is_empty() {
            return Err(WatchError::message("请填写有效的用户名。"));
        }
        let same = self.account.url().ok() == Some(account.url()?)
            && account.username == self.account.username;
        let mut next = if same { self.clone() } else { Self::default() };
        if !password.is_empty() {
            next.has_password = account.secret("store", Some(&password)).is_ok();
            next.session_only = !next.has_password;
            next.session_password = if next.session_only {
                password
            } else {
                String::new()
            };
        }
        if !same && self.has_password {
            self.account.secret("clear", None)?;
        }
        next.account = account;
        next.persist()?;
        Ok(next)
    }

    fn password(&self) -> Result<String> {
        if self.has_password {
            return self
                .account
                .secret("lookup", None)
                .map_err(|_| WatchError::message("无法读取密钥环中的 WebDAV 密码，请重新填写。"));
        }
        if self.session_only && self.session_password.is_empty() {
            return Err(WatchError::message("密码仅在上次运行有效，请重新填写。"));
        }
        Ok(self.session_password.clone())
    }
}

pub struct Transfer {
    pub local_hash: String,
    pub remote_hash: String,
    pub etag: Option<String>,
    pub download: Option<ConfigurationBackup>,
    pub message: &'static str,
}

pub struct Completion {
    pub profile: Profile,
    pub manual: bool,
    pub result: Result<Option<Transfer>>,
}

// Credentials may require a desktop prompt. Keep that work off the GUI thread.
pub async fn execute(
    mut profile: Profile,
    form: Option<(Account, String)>,
    action: Action,
    local: Option<ConfigurationBackup>,
) -> Completion {
    let manual = form.is_some();
    let result = async {
        if let Some((account, password)) = form {
            let previous = profile.clone();
            profile =
                tokio::task::spawn_blocking(move || previous.configure(action, account, password))
                    .await
                    .map_err(|_| WatchError::message("保存连接失败。"))??;
        }
        let Some(local) = local else { return Ok(None) };
        let account = profile.clone();
        let password = tokio::task::spawn_blocking(move || account.password())
            .await
            .map_err(|_| WatchError::message("读取凭据失败。"))??;
        sync(&profile, password, action, local).await.map(Some)
    }
    .await;
    Completion {
        profile,
        manual,
        result,
    }
}

fn http_error(code: StatusCode) -> WatchError {
    let message = match code.as_u16() {
        300..=399 => "请直接填写重定向后的 WebDAV 地址。",
        401 | 403 => "请检查账号、应用密码和目录读写权限。",
        404 | 405 | 409 => "请确认 WebDAV 目录已存在并允许写入。",
        412 => "同步期间远端配置已更改，请重新同步。",
        423 => "远端文件已锁定，请稍后重试。",
        _ => return WatchError::message(format!("WebDAV 请求失败（HTTP {code}）。")),
    };
    WatchError::message(message)
}

fn network_error(_: reqwest::Error) -> WatchError {
    WatchError::message("连接 WebDAV 失败，请检查网络、地址和证书。")
}

fn strong_tag(response: &reqwest::Response) -> Option<String> {
    response
        .headers()
        .get(header::ETAG)?
        .to_str()
        .ok()
        .filter(|tag| tag.starts_with('"') && tag.ends_with('"') && tag.len() <= 1024)
        .map(str::to_owned)
}

async fn sync(
    profile: &Profile,
    password: String,
    action: Action,
    local: ConfigurationBackup,
) -> Result<Transfer> {
    let local_hash = local_hash(&local)?;
    let url = profile.account.url()?;
    let client = Client::builder()
        .redirect(reqwest::redirect::Policy::none())
        .timeout(Duration::from_secs(45))
        .build()
        .map_err(network_error)?;
    let authorize = |request: RequestBuilder| {
        if profile.account.username.is_empty() {
            request
        } else {
            request.basic_auth(&profile.account.username, Some(&password))
        }
    };
    let too_large = || WatchError::message("同步文件不能超过 16 MiB。");
    let local_changed = profile.local_hash != local_hash;
    let validator = profile
        .etag
        .as_deref()
        .filter(|_| action == Action::Sync && !local_changed);
    let mut get = authorize(client.get(url.clone())).header(header::CACHE_CONTROL, "no-cache");
    if let Some(tag) = validator {
        get = get.header(header::IF_NONE_MATCH, tag);
    }
    let mut response = get.send().await.map_err(network_error)?;
    let mut put =
        authorize(client.put(url)).header(header::CONTENT_TYPE, "application/json; charset=utf-8");
    match response.status() {
        StatusCode::NOT_MODIFIED if validator.is_some() => {
            return Ok(Transfer {
                local_hash,
                remote_hash: profile.remote_hash.clone(),
                etag: profile.etag.clone(),
                download: None,
                message: "两端配置已同步。",
            });
        }
        StatusCode::NOT_FOUND => {
            if action == Action::Download {
                return Err(WatchError::message("远端还没有配置文件。"));
            }
            if action == Action::Sync && profile.last_sync.is_some() {
                return Err(WatchError::message(
                    "远端配置已被移除。如需重新创建，请选择「上传本机」。",
                ));
            }
            put = put.header(header::IF_NONE_MATCH, "*");
        }
        StatusCode::OK => {
            if response.content_length().is_some_and(|n| n > LIMIT as u64) {
                return Err(too_large());
            }
            let mut bytes = Vec::new();
            while let Some(chunk) = response.chunk().await.map_err(network_error)? {
                if bytes.len() + chunk.len() > LIMIT {
                    return Err(too_large());
                }
                bytes.extend_from_slice(&chunk);
            }
            let remote_hash = hash(&bytes);
            let remote_changed = profile.remote_hash != remote_hash;
            let etag = strong_tag(&response);
            let remote = ConfigurationBackup::read(&bytes)?;
            remote.sync_identity()?;
            if action == Action::Sync {
                if (!local_changed && !remote_changed)
                    || bytes == serde_json::to_vec_pretty(&local)?
                {
                    return Ok(Transfer {
                        local_hash,
                        remote_hash,
                        etag,
                        download: None,
                        message: "两端配置已同步。",
                    });
                }
                if profile.last_sync.is_none() {
                    return Err(WatchError::message(
                        "远端已有配置。首次请选「下载远端」或「上传本机」。",
                    ));
                }
                if local_changed && remote_changed {
                    return Err(WatchError::message(
                        "两端都修改了配置。请选择「下载远端」或「上传本机」。",
                    ));
                }
            }
            if action == Action::Download || action == Action::Sync && remote_changed {
                return Ok(Transfer {
                    local_hash,
                    remote_hash,
                    etag,
                    download: Some(remote),
                    message: "已应用远端配置。",
                });
            }
            let headers = response.headers();
            if let Some(tag) = etag {
                put = put.header(header::IF_MATCH, tag);
            } else if let Some(date) = headers.get(header::LAST_MODIFIED) {
                put = put.header(header::IF_UNMODIFIED_SINCE, date);
            } else if action != Action::Upload {
                return Err(WatchError::message(
                    "服务器未提供版本信息，请确认后使用「上传本机」。",
                ));
            }
        }
        code => return Err(http_error(code)),
    }
    let body = serde_json::to_vec_pretty(&local)?;
    if body.len() > LIMIT {
        return Err(too_large());
    }
    let remote_hash = hash(&body);
    let result = put.body(body).send().await.map_err(network_error)?;
    let code = result.status();
    if !matches!(code.as_u16(), 200 | 201 | 204) {
        return Err(http_error(code));
    }
    Ok(Transfer {
        local_hash,
        remote_hash,
        etag: strong_tag(&result),
        download: None,
        message: "已上传本机配置。",
    })
}

pub fn local_hash(backup: &ConfigurationBackup) -> Result<String> {
    Ok(hash(&backup.sync_identity()?))
}
