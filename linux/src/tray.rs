//! StatusNotifierItem (system tray) integration for the Linux build.
//!
//! The macOS menu bar is replaced by the desktop's native tray. The menu
//! mirrors the macOS one: open the station, jump to a live room, refresh,
//! open settings, quit.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::Duration;

use ksni::menu::StandardItem;
use ksni::{Icon, MenuItem, Tray, TrayMethods};

use crate::app::{repaint_channel, send, RepaintSender};

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum TrayCommand {
    Open,
    HostLost,
    Refresh,
    Settings,
    Quit,
    OpenRoom(i64),
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct LiveEntry {
    pub uid: i64,
    pub room_id: i64,
    pub name: String,
    pub title: String,
}

pub struct LiveTray {
    tx: RepaintSender<TrayCommand>,
    live: Arc<Mutex<Vec<LiveEntry>>>,
    online: Arc<AtomicBool>,
}

impl Tray for LiveTray {
    const MENU_ON_ACTIVATE: bool = false;

    fn id(&self) -> String {
        "live-watcher".to_owned()
    }

    fn title(&self) -> String {
        "Live Watcher".to_owned()
    }

    fn icon_pixmap(&self) -> Vec<Icon> {
        [22, 32, 48].into_iter().filter_map(icon_pixmap).collect()
    }

    fn activate(&mut self, _x: i32, _y: i32) {
        send(&self.tx, TrayCommand::Open);
    }

    fn watcher_online(&self) {
        self.online.store(true, Ordering::Relaxed);
    }

    fn watcher_offline(&self, _reason: ksni::OfflineReason) -> bool {
        self.online.store(false, Ordering::Relaxed);
        send(&self.tx, TrayCommand::HostLost);
        true
    }

    fn menu(&self) -> Vec<MenuItem<Self>> {
        let mut items = vec![MenuItem::Standard(StandardItem {
            label: "打开 Live Watcher".to_owned(),
            activate: Box::new(|tray: &mut LiveTray| {
                send(&tray.tx, TrayCommand::Open);
            }),
            ..Default::default()
        })];

        let live = self
            .live
            .lock()
            .map(|live| live.clone())
            .unwrap_or_default();
        if !live.is_empty() {
            items.push(MenuItem::Separator);
            for entry in live {
                let room_id = entry.room_id;
                items.push(MenuItem::Standard(StandardItem {
                    label: format!("{} · {}", entry.name, entry.title),
                    activate: Box::new(move |tray: &mut LiveTray| {
                        send(&tray.tx, TrayCommand::OpenRoom(room_id));
                    }),
                    ..Default::default()
                }));
            }
        }

        items.push(MenuItem::Separator);
        items.push(MenuItem::Standard(StandardItem {
            label: "立即检测".to_owned(),
            activate: Box::new(|tray: &mut LiveTray| {
                send(&tray.tx, TrayCommand::Refresh);
            }),
            ..Default::default()
        }));
        items.push(MenuItem::Standard(StandardItem {
            label: "设置…".to_owned(),
            activate: Box::new(|tray: &mut LiveTray| {
                send(&tray.tx, TrayCommand::Settings);
            }),
            ..Default::default()
        }));
        items.push(MenuItem::Separator);
        items.push(MenuItem::Standard(StandardItem {
            label: "退出 Live Watcher".to_owned(),
            activate: Box::new(|tray: &mut LiveTray| {
                send(&tray.tx, TrayCommand::Quit);
            }),
            ..Default::default()
        }));
        items
    }
}

pub struct TrayHandle {
    handle: Arc<ksni::Handle<LiveTray>>,
    live: Arc<Mutex<Vec<LiveEntry>>>,
    online: Arc<AtomicBool>,
}

impl TrayHandle {
    /// Spawn the tray service. Returns None when the desktop has no
    /// StatusNotifierItem host (in that case closing the window quits).
    pub fn start(
        runtime: &tokio::runtime::Handle,
        ctx: &egui::Context,
    ) -> Option<(Self, mpsc::Receiver<TrayCommand>)> {
        let (tx, rx) = repaint_channel(ctx);
        let live = Arc::new(Mutex::new(Vec::new()));
        let online = Arc::new(AtomicBool::new(true));
        let tray = LiveTray {
            tx,
            live: live.clone(),
            online: online.clone(),
        };
        let handle = runtime.block_on(async move {
            match tokio::time::timeout(Duration::from_secs(2), tray.spawn()).await {
                Ok(Ok(handle)) => Some(handle),
                _ => None,
            }
        })?;
        Some((
            Self {
                handle: Arc::new(handle),
                live,
                online,
            },
            rx,
        ))
    }

    pub fn set_live(&self, runtime: &tokio::runtime::Handle, live: Vec<LiveEntry>) {
        let Ok(mut guard) = self.live.lock() else {
            return;
        };
        if *guard == live {
            return;
        }
        *guard = live;
        drop(guard);
        let handle = self.handle.clone();
        runtime.spawn(async move {
            let _ = handle.update(|_| {}).await;
        });
    }

    pub fn available(&self) -> bool {
        self.online.load(Ordering::Relaxed) && !self.handle.is_closed()
    }

    pub fn shutdown(&self) {
        drop(self.handle.shutdown());
    }
}

fn icon_pixmap(size: u32) -> Option<Icon> {
    let mut data = Vec::with_capacity((size * size * 4) as usize);
    const SAMPLES: u32 = 3;
    for y in 0..size {
        for x in 0..size {
            let mut covered = 0u32;
            for sy in 0..SAMPLES {
                for sx in 0..SAMPLES {
                    let fx = (x as f64 + (sx as f64 + 0.5) / SAMPLES as f64) / size as f64 - 0.5;
                    let fy = (y as f64 + (sy as f64 + 0.5) / SAMPLES as f64) / size as f64 - 0.5;
                    if inside_aster(fx, fy) {
                        covered += 1;
                    }
                }
            }
            // ARGB32, network byte order.
            data.push(((covered * 255) / (SAMPLES * SAMPLES)) as u8);
            data.push(0x33);
            data.push(0x66);
            data.push(0x4D);
        }
    }
    Some(Icon {
        width: size as i32,
        height: size as i32,
        data,
    })
}

fn inside_aster(x: f64, y: f64) -> bool {
    if x * x + y * y <= 0.085 * 0.085 {
        return true;
    }
    for index in 0..8 {
        let angle = std::f64::consts::PI * index as f64 / 4.0;
        let (sin, cos) = angle.sin_cos();
        let rx = x * cos + y * sin;
        let ry = -x * sin + y * cos;
        if rx.abs() <= 0.086 && (-0.49..=-0.07).contains(&ry) {
            return true;
        }
    }
    false
}

/// RGBA icon used for the window/task switcher.
pub fn window_icon(size: u32) -> egui::IconData {
    let mut rgba = Vec::with_capacity((size * size * 4) as usize);
    const SAMPLES: u32 = 2;
    for y in 0..size {
        for x in 0..size {
            let mut covered = 0u32;
            for sy in 0..SAMPLES {
                for sx in 0..SAMPLES {
                    let fx = (x as f64 + (sx as f64 + 0.5) / SAMPLES as f64) / size as f64 - 0.5;
                    let fy = (y as f64 + (sy as f64 + 0.5) / SAMPLES as f64) / size as f64 - 0.5;
                    if inside_aster(fx, fy) {
                        covered += 1;
                    }
                }
            }
            let alpha = ((covered * 255) / (SAMPLES * SAMPLES)) as u8;
            rgba.extend_from_slice(&[0x33, 0x66, 0x4D, alpha]);
        }
    }
    egui::IconData {
        rgba,
        width: size,
        height: size,
    }
}
