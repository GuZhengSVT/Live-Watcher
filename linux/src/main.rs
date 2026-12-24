//! Live Watcher for Linux — a Rust port of the macOS menu bar app.

mod app;
mod images;
mod notify;
mod theme;
mod tray;
mod ui;
mod webdav;

use std::cell::Cell;
use std::collections::{HashMap, HashSet};
use std::fs::{self, File, OpenOptions, TryLockError};
use std::process::Command;
use std::rc::Rc;

use livewatcher_core::{store, Bilibili, Room, Timestamp, WatchError};

fn main() {
    let argument = std::env::args().nth(1);
    let _config_lock = if matches!(argument.as_deref(), None | Some("--check")) {
        match lock_config() {
            Ok(lock) => Some(lock),
            Err(error) => {
                eprintln!("无法打开配置 · {error}");
                std::process::exit(1);
            }
        }
    } else {
        None
    };
    match argument.as_deref() {
        Some("--version") | Some("-V") => {
            println!("live-watcher {}", env!("CARGO_PKG_VERSION"));
        }
        Some("--help") | Some("-h") => print_help(),
        Some("--doctor") => std::process::exit(doctor()),
        Some("--check") => std::process::exit(check()),
        Some("--smoke") => {
            if let Err(error) = run_gui(true) {
                eprintln!("界面自检失败：{error}");
                std::process::exit(1);
            }
        }
        Some(other) => {
            eprintln!("未知参数：{other}\n");
            print_help();
            std::process::exit(2);
        }
        None => {
            if let Err(error) = run_gui(false) {
                eprintln!("无法启动界面：{error}");
                std::process::exit(1);
            }
        }
    }
}

fn lock_config() -> livewatcher_core::Result<File> {
    let dir = store::config_dir()?;
    fs::create_dir_all(&dir)?;
    let lock = OpenOptions::new()
        .create(true)
        .truncate(false)
        .write(true)
        .open(dir.join("instance.lock"))?;
    match lock.try_lock() {
        Ok(()) => Ok(lock),
        Err(TryLockError::WouldBlock) => {
            Err(WatchError::message("Live Watcher 正在使用这份配置。"))
        }
        Err(TryLockError::Error(error)) => Err(error.into()),
    }
}

fn print_help() {
    println!(
        "Live Watcher {}（Arch Linux / Rust 版）

用法:
  live-watcher            启动图形界面（同时创建托盘图标）
  live-watcher --check    在终端检测一次关注的直播间并保存结果
  live-watcher --doctor   检查中文字体、通知服务、托盘和 B 站接口
  live-watcher --smoke    渲染界面两秒后退出，用于安装后自检
  live-watcher --version  显示版本
  live-watcher --help     显示本帮助

配置文件:
  $XDG_CONFIG_HOME/live-watcher/station.json
  $XDG_CONFIG_HOME/live-watcher/schedules.json
  $XDG_CONFIG_HOME/live-watcher/timeline-hidden.json
缓存:
  $XDG_CACHE_HOME/live-watcher/avatars/",
        env!("CARGO_PKG_VERSION")
    );
}

fn run_gui(smoke: bool) -> Result<(), String> {
    let runtime = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .map_err(|error| error.to_string())?;
    let frames = Rc::new(Cell::new(0));
    let smoke_frames = smoke.then(|| frames.clone());
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_title("Live Watcher")
            .with_inner_size([1040.0, 700.0])
            .with_min_inner_size([780.0, 520.0])
            .with_active(!smoke)
            .with_app_id("live-watcher")
            .with_icon(tray::window_icon(64)),
        ..Default::default()
    };
    eframe::run_native(
        "Live Watcher",
        options,
        Box::new(move |cc| Ok(Box::new(app::App::new(cc, runtime, smoke_frames)))),
    )
    .map_err(|error| error.to_string())?;
    if smoke {
        if frames.get() == 0 {
            return Err("窗口没有渲染任何一帧。".into());
        }
        println!("界面自检完成：{} 帧", frames.get());
    }
    Ok(())
}

fn doctor() -> i32 {
    println!("Live Watcher {} · 系统诊断", env!("CARGO_PKG_VERSION"));
    println!(
        "系统: {} / {}",
        std::env::consts::OS,
        std::env::consts::ARCH
    );

    match store::config_dir() {
        Ok(directory) => {
            let writable = std::fs::create_dir_all(&directory).is_ok();
            println!("配置目录: {}（可写: {writable}）", directory.display());
        }
        Err(error) => println!("配置目录: 不可用 · {error}"),
    }
    match theme::detect_cjk_font() {
        Some(path) => println!("中文字体: {path}"),
        None => println!("中文字体: 未找到，界面中的中文可能显示为方框（安装 noto-fonts-cjk）"),
    }
    println!("系统深色偏好: {}", theme::system_prefers_dark());
    match notify::server_info() {
        Some(info) => println!("通知服务: {info}"),
        None => println!("通知服务: 未检测到，请安装并运行 dunst、mako 或桌面自带的守护进程"),
    }
    let has_bus = std::env::var("DBUS_SESSION_BUS_ADDRESS").is_ok();
    println!("会话 D-Bus: {}", if has_bus { "可用" } else { "不可用" });
    let tray = Command::new("gdbus")
        .args([
            "call",
            "--session",
            "--dest",
            "org.kde.StatusNotifierWatcher",
            "--object-path",
            "/StatusNotifierWatcher",
            "--method",
            "org.freedesktop.DBus.Properties.Get",
            "org.kde.StatusNotifierWatcher",
            "IsStatusNotifierHostRegistered",
        ])
        .output();
    match tray {
        Ok(output) if output.status.success() && output.stdout == b"(<true>,)\n" => {
            println!("系统托盘: 可用（StatusNotifierWatcher 已注册）")
        }
        _ => println!("系统托盘: 未检测到 StatusNotifier 宿主（GNOME 需要扩展）"),
    }

    let runtime = match tokio::runtime::Runtime::new() {
        Ok(runtime) => runtime,
        Err(error) => {
            println!("tokio 运行时: 创建失败 · {error}");
            return 1;
        }
    };
    match runtime.block_on(Bilibili::new().areas()) {
        Ok(areas) => println!("B 站接口: 正常（{} 个一级分区）", areas.len()),
        Err(error) => println!("B 站接口: 失败 · {error}"),
    }
    match store::load_station() {
        Ok(station) => println!("关注列表: {} 个 UP 主", station.channels.len()),
        Err(error) => println!("关注列表: 读取失败 · {error}"),
    }
    0
}

fn check() -> i32 {
    let mut station = match store::load_station() {
        Ok(station) => station,
        Err(error) => {
            eprintln!("读取关注列表失败 · {error}");
            return 1;
        }
    };
    if station.channels.is_empty() {
        println!(
            "还没有关注任何 UP 主。请先运行图形界面添加关注，或从 macOS 版复制 station.json。"
        );
        return 0;
    }

    let runtime = match tokio::runtime::Runtime::new() {
        Ok(runtime) => runtime,
        Err(error) => {
            eprintln!("创建 tokio 运行时失败 · {error}");
            return 1;
        }
    };
    let api = Bilibili::new();
    let since = Timestamp::now();
    let previous: HashMap<i64, Room> = station
        .channels
        .iter()
        .filter(|channel| channel.checked <= since)
        .map(|channel| (channel.id(), channel.room.clone()))
        .collect();
    let uids: Vec<i64> = station
        .channels
        .iter()
        .map(|channel| channel.id())
        .collect();
    let mut new_sessions = 0usize;
    let mut had_error = false;

    runtime.block_on(async {
        for batch in uids.chunks(40) {
            match api.rooms(batch).await {
                Ok(latest) => {
                    let rooms = api.enrich(latest, &previous).await;
                    let requested: HashSet<i64> = batch.iter().copied().collect();
                    new_sessions += station
                        .merge(&rooms, &requested, since, Timestamp::now())
                        .len();
                }
                Err(error) => {
                    eprintln!("检测失败 · {error}");
                    had_error = true;
                }
            }
        }
    });

    if let Err(error) = store::save_station(&station) {
        eprintln!("保存检测结果失败 · {error}");
        return 1;
    }

    for channel in station.ordered() {
        let room = &channel.room;
        println!(
            "{} · {} · {} / {} · {} · {}",
            room.display_name(),
            if channel.unavailable {
                "暂未获取状态"
            } else {
                room.status_label()
            },
            if room.category.is_empty() {
                "未分区"
            } else {
                &room.category
            },
            if room.subcategory.is_empty() {
                "—"
            } else {
                &room.subcategory
            },
            Room::online_rank_label(room.online_rank_count),
            room.web_url()
        );
    }
    println!(
        "共 {} 个关注，{} 场新开播（结果已保存）。",
        station.channels.len(),
        new_sessions
    );
    i32::from(had_error)
}
