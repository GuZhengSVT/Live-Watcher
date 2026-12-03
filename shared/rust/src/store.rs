//! Configuration and persistence for the Linux build.
//!
//! Paths follow the XDG base directory specification:
//!   $XDG_CONFIG_HOME/live-watcher/station.json
//!   $XDG_CONFIG_HOME/live-watcher/schedules.json
//!   $XDG_CACHE_HOME/live-watcher/avatars/
//!
//! Writes are atomic (temporary file + rename) so a crash cannot leave a
//! half-written station file behind.

use std::fs;
use std::io::ErrorKind;
use std::path::{Path, PathBuf};

use crate::{Result, Station, WatchError};

pub const APP_DIR: &str = "live-watcher";

fn home_dir() -> Result<PathBuf> {
    std::env::var_os("HOME")
        .map(PathBuf::from)
        .filter(|path| !path.as_os_str().is_empty())
        .ok_or_else(|| WatchError::message("无法确定用户主目录（HOME 未设置）。"))
}

fn xdg_dir(variable: &str, fallback: &str) -> Result<PathBuf> {
    if let Some(value) = std::env::var_os(variable) {
        let path = PathBuf::from(value);
        if path.is_absolute() {
            return Ok(path);
        }
    }
    Ok(home_dir()?.join(fallback))
}

/// Directory that holds station.json and schedules.json.
pub fn config_dir() -> Result<PathBuf> {
    Ok(xdg_dir("XDG_CONFIG_HOME", ".config")?.join(APP_DIR))
}

/// Directory used for downloaded avatars.
pub fn cache_dir() -> Result<PathBuf> {
    Ok(xdg_dir("XDG_CACHE_HOME", ".cache")?.join(APP_DIR))
}

pub fn station_path() -> Result<PathBuf> {
    Ok(config_dir()?.join("station.json"))
}

pub fn schedules_path() -> Result<PathBuf> {
    Ok(config_dir()?.join("schedules.json"))
}

pub fn hidden_sources_path() -> Result<PathBuf> {
    Ok(config_dir()?.join("timeline-hidden.json"))
}

pub fn avatar_cache_dir() -> Result<PathBuf> {
    Ok(cache_dir()?.join("avatars"))
}

pub fn load_station() -> Result<Station> {
    load_station_at(&station_path()?)
}

pub fn load_station_at(path: &Path) -> Result<Station> {
    match fs::read(path) {
        Ok(bytes) => Ok(serde_json::from_slice(&bytes)?),
        Err(error) if error.kind() == ErrorKind::NotFound => Ok(Station::default()),
        Err(error) => Err(error.into()),
    }
}

pub fn save_station(station: &Station) -> Result<()> {
    save_station_at(&station_path()?, station)
}

pub fn save_station_at(path: &Path, station: &Station) -> Result<()> {
    let bytes = serde_json::to_vec(station)?;
    atomic_write(path, &bytes)
}

/// Write bytes to path through a sibling temporary file and rename.
pub fn atomic_write(path: &Path, bytes: &[u8]) -> Result<()> {
    let parent = path
        .parent()
        .ok_or_else(|| WatchError::message("无法确定配置目录。"))?;
    fs::create_dir_all(parent)?;
    let temp = parent.join(format!(
        ".{}.{}.tmp",
        path.file_name()
            .and_then(|name| name.to_str())
            .unwrap_or("live-watcher"),
        uuid::Uuid::new_v4()
    ));
    fs::write(&temp, bytes)?;
    if let Err(error) = fs::rename(&temp, path) {
        let _ = fs::remove_file(&temp);
        return Err(error.into());
    }
    Ok(())
}

pub fn read_text(path: &Path) -> Result<Option<String>> {
    match fs::read_to_string(path) {
        Ok(text) => Ok(Some(text)),
        Err(error) if error.kind() == ErrorKind::NotFound => Ok(None),
        Err(error) => Err(error.into()),
    }
}
