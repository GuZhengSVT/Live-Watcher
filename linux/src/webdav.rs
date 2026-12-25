use std::io::Write;
use std::process::{Command, Stdio};
use livewatcher_core::{backup::ConfigurationBackup, store, Result, WatchError};
pub use livewatcher_core::webdav::{Account, Action, Profile, Transfer, local_hash, sync};
use sha2::{Digest, Sha256};

trait Keyring {
    fn secret(&self, operation: &str, password: Option<&str>) -> Result<String>;
}

impl Keyring for Account {
    // secret-tool reads the password on stdin. Neither credentials nor the URL
    // should be visible in the process list.
    fn secret(&self, operation: &str, password: Option<&str>) -> Result<String> {
        let key = format!("{:x}", Sha256::digest(format!("{}\n{}", self.url()?, self.username)));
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

pub trait LocalProfile: Sized {
    fn load() -> Result<Self>;
    fn persist(&self) -> Result<()>;
    fn configure(&self, action: Action, account: Account, password: String) -> Result<Self>;
    fn password(&self) -> Result<String>;
}

impl LocalProfile for Profile {
    fn load() -> Result<Self> {
        let path = store::config_dir()?.join("webdav.json");
        match store::read_text(&path)? {
            Some(text) => Ok(serde_json::from_str(&text)?),
            None => Ok(Self::default()),
        }
    }

    fn persist(&self) -> Result<()> {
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
