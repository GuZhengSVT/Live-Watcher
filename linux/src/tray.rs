//! StatusNotifierItem (system tray) integration for the Linux build.
//!
//! The macOS menu bar is replaced by the desktop's native tray. The menu
//! mirrors the macOS one: open the station, jump to a live room, refresh,
//! open settings, quit.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex, OnceLock};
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
            items.push(MenuItem::Standard(StandardItem {
                label: format!("正在直播（{}）", live.len()),
                enabled: false,
                ..Default::default()
            }));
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

const APP_ICON_PNG: &[u8] = include_bytes!("../packaging/live-watcher.png");

fn app_icon_image() -> Option<&'static image::DynamicImage> {
    static CACHE: OnceLock<Option<image::DynamicImage>> = OnceLock::new();
    CACHE
        .get_or_init(|| {
            image::load_from_memory_with_format(APP_ICON_PNG, image::ImageFormat::Png).ok()
        })
        .as_ref()
}

fn resized_rgba(size: u32) -> Option<image::RgbaImage> {
    let base = app_icon_image()?;
    if base.width() == size && base.height() == size {
        Some(base.to_rgba8())
    } else {
        Some(
            base.resize_exact(size, size, image::imageops::FilterType::Lanczos3)
                .to_rgba8(),
        )
    }
}

fn icon_pixmap(size: u32) -> Option<Icon> {
    let rgba = resized_rgba(size)?;
    let mut data = Vec::with_capacity((size * size * 4) as usize);
    for pixel in rgba.pixels() {
        let [r, g, b, a] = pixel.0;
        // ARGB32, network byte order.
        data.extend_from_slice(&[a, r, g, b]);
    }
    Some(Icon {
        width: size as i32,
        height: size as i32,
        data,
    })
}

/// RGBA icon used for the window/task switcher.
pub fn window_icon(size: u32) -> egui::IconData {
    let rgba = resized_rgba(size)
        .map(image::RgbaImage::into_raw)
        .unwrap_or_else(|| vec![0; (size * size * 4) as usize]);
    egui::IconData {
        rgba,
        width: size,
        height: size,
    }
}
