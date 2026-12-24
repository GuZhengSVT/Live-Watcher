//! Application state and background work.
//!
//! The UI thread owns the station; network work runs on a tokio runtime and
//! reports back through a channel. This is the Rust equivalent of Monitor in
//! the macOS app, with the schedule store kept alongside it.

use std::cell::Cell;
use std::collections::{HashMap, HashSet};
use std::rc::Rc;
use std::sync::mpsc::Receiver;
use std::sync::{mpsc, Arc};
use std::time::{Duration, Instant};

use chrono::{DateTime, Utc};
use livewatcher_core::{
    store, Bilibili, CategoryRules, Channel, FollowTarget, LiveArea, LiveSubarea, Room,
    ScheduleDocument, ScheduleStore, ScheduleSubscription, Station, Timestamp, WidgetLivePage,
};
use raw_window_handle::{HasWindowHandle, RawWindowHandle};
use uuid::Uuid;

use crate::images::{ImageCache, ImageEvent};
use crate::notify;
use crate::theme::{self, Theme};
use crate::tray::{LiveEntry, TrayCommand, TrayHandle};

pub type RepaintSender<T> = Arc<(mpsc::Sender<T>, egui::Context)>;

pub fn repaint_channel<T>(ctx: &egui::Context) -> (RepaintSender<T>, Receiver<T>) {
    let (tx, rx) = mpsc::channel();
    (Arc::new((tx, ctx.clone())), rx)
}

pub fn send<T>(tx: &RepaintSender<T>, message: T) {
    if tx.0.send(message).is_ok() {
        tx.1.request_repaint_of(egui::ViewportId::ROOT);
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum SidebarItem {
    Live,
    All,
    Timeline,
    Channel(i64),
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum SettingsTab {
    Notifications,
    Appearance,
    Backup,
    WebDav,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum WidgetSize {
    Small,
    Medium,
    Large,
}

impl WidgetSize {
    pub const ALL: [Self; 3] = [Self::Small, Self::Medium, Self::Large];

    pub fn page_size(self) -> usize {
        match self {
            Self::Small => 1,
            Self::Medium => 2,
            Self::Large => 5,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Small => "小型",
            Self::Medium => "中型",
            Self::Large => "大型",
        }
    }

    pub fn window_size(self) -> egui::Vec2 {
        match self {
            Self::Small => egui::vec2(240.0, 180.0),
            Self::Medium => egui::vec2(400.0, 185.0),
            Self::Large => egui::vec2(400.0, 360.0),
        }
    }
}

#[derive(Default)]
pub struct AddDialog {
    pub open: bool,
    pub input: String,
    pub error: Option<String>,
    pub working: bool,
    pub focus: bool,
}

#[derive(Clone, Debug)]
pub struct SubscriptionEditor {
    pub feed_id: Option<Uuid>,
    pub input: String,
    pub channel_id: Option<i64>,
    pub fixed_channel_id: Option<i64>,
    pub working: bool,
    pub error: Option<String>,
    pub remove_confirm: bool,
    pub show_warnings: bool,
}

impl SubscriptionEditor {
    pub fn new(feed: Option<&ScheduleSubscription>, channel_id: Option<i64>) -> Self {
        Self {
            feed_id: feed.map(ScheduleSubscription::id),
            input: feed.map(|feed| feed.record.url.clone()).unwrap_or_default(),
            channel_id: channel_id.or_else(|| feed.and_then(|feed| feed.record.channel_id)),
            fixed_channel_id: channel_id,
            working: false,
            error: None,
            remove_confirm: false,
            show_warnings: false,
        }
    }
}

#[derive(Clone, Copy, Debug)]
pub struct WidgetState {
    pub visible: bool,
    pub size: WidgetSize,
    pub page: i64,
}

impl Default for WidgetState {
    fn default() -> Self {
        Self {
            visible: false,
            size: WidgetSize::Medium,
            page: 0,
        }
    }
}

pub enum Msg {
    WebDav(Box<crate::webdav::Completion>),
    Batch {
        rooms: HashMap<i64, Room>,
        requested: Vec<i64>,
        since: Timestamp,
        at: Timestamp,
        error: Option<String>,
    },
    RefreshDone,
    Follow(Result<Room, String>),
    Areas(Vec<LiveArea>),
    NotifyFailed(String),
    ScheduleFetched {
        id: Uuid,
        url: String,
        updated_before: Timestamp,
        result: Result<ScheduleDocument, String>,
    },
    ScheduleSaved {
        url: String,
        channel_id: Option<i64>,
        editing: Option<Uuid>,
        result: Result<ScheduleDocument, String>,
    },
}

pub struct App {
    pub runtime: tokio::runtime::Runtime,
    pub station: Station,
    saved_station: Station,
    pub readable: bool,
    pub issue: Option<String>,
    pub refreshing: bool,
    refresh_failure: Option<String>,
    pub areas: Vec<LiveArea>,
    pub schedules: ScheduleStore,
    pub selection: SidebarItem,
    pub sidebar_open: bool,
    pub query: String,
    pub search_focus: bool,
    pub settings_tab: SettingsTab,
    pub backup_settings: crate::ui::backup::BackupSettings,
    pub webdav: crate::ui::webdav::WebDavSettings,
    pub(crate) tx: RepaintSender<Msg>,
    rx: Receiver<Msg>,
    image_tx: RepaintSender<ImageEvent>,
    image_rx: Receiver<ImageEvent>,
    pub images: ImageCache,
    pub tray: Option<TrayHandle>,
    tray_rx: Option<Receiver<TrayCommand>>,
    pub system_dark: bool,
    system_dark_at: Instant,
    pub theme: Theme,
    applied_theme: Option<(livewatcher_core::Appearance, bool)>,
    next_refresh: Instant,
    refresh_after_import: bool,
    next_schedule_refresh: Instant,
    pub schedule_refreshes: HashSet<Uuid>,
    schedule_workers: Arc<tokio::sync::Semaphore>,
    pub timeline_cache: [Option<crate::ui::schedule::CachedAgenda>; 2],
    pub upcoming_cache: Option<crate::ui::detail::UpcomingCache>,
    pub showing_past_timeline: bool,
    pub showing_past_modal: bool,
    last_interval: i32,
    pub quit: bool,
    quit_sent: bool,
    pub window_visible: bool,
    can_hide_window: bool,
    api: Bilibili,
    pub add: AddDialog,
    pub settings_open: bool,
    pub interval_text: String,
    pub interval_error: Option<String>,
    pub scoped_uid: Option<i64>,
    pub rules_dialog: Option<i64>,
    pub removing_channel: Option<i64>,
    pub editor: Option<SubscriptionEditor>,
    pub widget: WidgetState,
    pub schedule_anchor: Option<chrono::NaiveDate>,
    pub schedule_modal: Option<i64>,
    pub notification_server: Option<String>,
    pub now: DateTime<Utc>,
    smoke_deadline: Option<Instant>,
    smoke_frames: Option<Rc<Cell<u32>>>,
}

impl App {
    pub fn new(
        cc: &eframe::CreationContext<'_>,
        runtime: tokio::runtime::Runtime,
        smoke_frames: Option<Rc<Cell<u32>>>,
    ) -> Self {
        let smoke = smoke_frames.is_some();
        theme::install_fonts(&cc.egui_ctx);
        let (tx, rx) = repaint_channel(&cc.egui_ctx);
        let (image_tx, image_rx) = repaint_channel(&cc.egui_ctx);
        let can_hide_window = cc.window_handle().is_ok_and(|handle| {
            matches!(
                handle.as_raw(),
                RawWindowHandle::Xlib(_) | RawWindowHandle::Xcb(_)
            )
        });
        let (station, readable, issue) = match store::load_station() {
            Ok(station) => (station, true, None),
            Err(error) => (Station::default(), false, Some(error.to_string())),
        };
        let schedules = ScheduleStore::open_default();
        let system_dark = theme::system_prefers_dark();
        let notification_server = notify::server_info();
        let (tray, tray_rx) = if smoke {
            (None, None)
        } else {
            match TrayHandle::start(runtime.handle(), &cc.egui_ctx) {
                Some((tray, rx)) => (Some(tray), Some(rx)),
                None => (None, None),
            }
        };
        let theme = Theme::resolve(station.preferences.appearance, system_dark);
        let interval_text = station.preferences.interval.to_string();
        let last_interval = station.preferences.interval;
        let mut app = Self {
            runtime,
            station,
            saved_station: Station::default(),
            readable,
            issue,
            refreshing: false,
            refresh_failure: None,
            areas: LiveArea::defaults(),
            schedules,
            selection: SidebarItem::All,
            sidebar_open: true,
            query: String::new(),
            search_focus: false,
            settings_tab: SettingsTab::Notifications,
            backup_settings: Default::default(),
            webdav: Default::default(),
            tx,
            rx,
            image_tx,
            image_rx,
            images: ImageCache::default(),
            tray,
            tray_rx,
            system_dark,
            system_dark_at: Instant::now(),
            theme,
            applied_theme: None,
            next_refresh: Instant::now(),
            refresh_after_import: false,
            next_schedule_refresh: Instant::now() + Duration::from_secs(30 * 60),
            schedule_refreshes: HashSet::new(),
            schedule_workers: Arc::new(tokio::sync::Semaphore::new(4)),
            timeline_cache: [None, None],
            upcoming_cache: None,
            showing_past_timeline: false,
            showing_past_modal: false,
            last_interval,
            quit: false,
            quit_sent: false,
            window_visible: true,
            can_hide_window,
            api: Bilibili::new(),
            add: AddDialog::default(),
            settings_open: false,
            interval_text,
            interval_error: None,
            scoped_uid: None,
            rules_dialog: None,
            removing_channel: None,
            editor: None,
            widget: WidgetState::default(),
            schedule_anchor: None,
            schedule_modal: None,
            notification_server,
            now: Utc::now(),
            smoke_deadline: smoke.then(|| Instant::now() + Duration::from_secs(2)),
            smoke_frames,
        };
        app.saved_station = app.station.clone();
        app.update_theme(&cc.egui_ctx);
        if !smoke {
            app.prefetch_images();
            app.begin_refresh();
            app.refresh_areas();
            app.refresh_schedules(true, None);
        }
        app
    }

    fn poll_messages(&mut self) {
        while let Ok(message) = self.rx.try_recv() {
            match message {
                Msg::WebDav(done) => self.finish_webdav(*done),
                Msg::Batch {
                    rooms,
                    requested,
                    since,
                    at,
                    error,
                } => {
                    if self.refresh_failure.is_none() {
                        self.refresh_failure = error;
                    }
                    let requested: HashSet<i64> = requested.into_iter().collect();
                    let mut next = self.station.clone();
                    let events = next.merge(&rooms, &requested, since, at);
                    if let Err(error) = self.commit_station(next) {
                        self.refresh_failure = Some(error.to_string());
                        continue;
                    }
                    for room in events {
                        self.post_notification(room);
                    }
                    self.update_tray_live();
                    self.prefetch_images();
                }
                Msg::RefreshDone => {
                    self.refreshing = false;
                    self.next_refresh = Instant::now()
                        + Duration::from_secs(self.station.preferences.interval.max(15) as u64);
                    if let Some(error) = self.refresh_failure.take() {
                        self.issue = Some(error);
                    } else if self.readable
                        && self
                            .station
                            .channels
                            .iter()
                            .any(|channel| channel.unavailable)
                    {
                        self.issue =
                            Some("部分直播间暂未返回状态，将在下次检测时重试。".to_owned());
                    } else if self.readable {
                        self.issue = None;
                    }
                    if std::mem::take(&mut self.refresh_after_import) {
                        self.begin_refresh();
                    }
                }
                Msg::Follow(result) => self.handle_follow(result),
                Msg::Areas(areas) => {
                    if !areas.is_empty() {
                        self.areas = areas;
                    }
                }
                Msg::NotifyFailed(error) => {
                    self.issue = Some(format!("通知发送失败 · {error}"));
                }
                Msg::ScheduleFetched {
                    id,
                    url,
                    updated_before,
                    result,
                } => self.handle_schedule_fetched(id, url, updated_before, result),
                Msg::ScheduleSaved {
                    url,
                    channel_id,
                    editing,
                    result,
                } => self.handle_schedule_saved(url, channel_id, editing, result),
            }
        }
    }

    fn poll_images(&mut self, ctx: &egui::Context) {
        let mut changed = false;
        while let Ok(event) = self.image_rx.try_recv() {
            self.images.apply(ctx, event);
            changed = true;
        }
        if changed {
            self.images
                .start_pending(self.runtime.handle(), &self.image_tx);
            ctx.request_repaint();
        }
    }

    fn poll_tray(&mut self, ctx: &egui::Context) {
        if !self.window_visible && !self.tray_can_hide_window() {
            self.show_main_window(ctx);
        }
        let commands: Vec<TrayCommand> = self
            .tray_rx
            .as_ref()
            .map(|rx| rx.try_iter().collect())
            .unwrap_or_default();
        for command in commands {
            match command {
                TrayCommand::Open => self.show_main_window(ctx),
                TrayCommand::HostLost if !self.window_visible => self.show_main_window(ctx),
                TrayCommand::HostLost => {}
                TrayCommand::Refresh => {
                    self.show_main_window(ctx);
                    self.begin_refresh();
                }
                TrayCommand::Settings => {
                    self.show_main_window(ctx);
                    self.open_settings();
                }
                TrayCommand::Quit => {
                    self.quit = true;
                    ctx.send_viewport_cmd(egui::ViewportCommand::Close);
                }
                TrayCommand::OpenRoom(room_id) => {
                    self.open_url(format!("https://live.bilibili.com/{room_id}"));
                }
            }
        }
    }

    fn tick(&mut self) {
        self.tick_webdav();
        if !self.station.channels.is_empty()
            && !self.refreshing
            && Instant::now() >= self.next_refresh
        {
            self.begin_refresh();
        }
        if Instant::now() >= self.next_schedule_refresh {
            self.refresh_schedules(true, None);
            self.next_schedule_refresh = Instant::now() + Duration::from_secs(30 * 60);
        }
    }

    fn handle_close_requests(&mut self, ctx: &egui::Context) {
        if !self.window_visible {
            return;
        }
        if !ctx.input(|input| input.viewport().close_requested()) {
            return;
        }
        if self.quit || !self.tray_can_hide_window() {
            self.quit = true;
            return;
        }
        ctx.send_viewport_cmd(egui::ViewportCommand::CancelClose);
        ctx.send_viewport_cmd(egui::ViewportCommand::Visible(false));
        self.window_visible = false;
    }

    pub fn tray_can_hide_window(&self) -> bool {
        self.can_hide_window && self.tray.as_ref().is_some_and(TrayHandle::available)
    }

    pub fn show_main_window(&mut self, ctx: &egui::Context) {
        self.window_visible = true;
        ctx.send_viewport_cmd(egui::ViewportCommand::Visible(true));
        ctx.send_viewport_cmd(egui::ViewportCommand::Focus);
        ctx.request_repaint();
    }

    pub fn open_settings(&mut self) {
        self.settings_open = true;
        self.interval_text = self.station.preferences.interval.to_string();
        self.interval_error = None;
        self.scoped_uid = None;
        self.settings_tab = SettingsTab::Notifications;
    }

    pub fn import_station(&mut self, next: Station) -> livewatcher_core::Result<()> {
        if next == self.station {
            return Ok(());
        }
        let previous: HashSet<_> = self.station.channels.iter().map(Channel::id).collect();
        let added_channels = next.channels.iter().any(|ch| !previous.contains(&ch.id()));
        self.commit_station(next)?;
        self.update_tray_live();
        self.interval_text = self.last_interval.to_string();
        self.interval_error = None;
        if added_channels {
            self.prefetch_images();
            if self.refreshing {
                self.refresh_after_import = true;
            } else {
                self.begin_refresh();
            }
        }
        Ok(())
    }

    pub fn begin_refresh(&mut self) {
        if self.refreshing || self.station.channels.is_empty() {
            return;
        }
        self.refreshing = true;
        self.refresh_failure = None;
        let uids: Vec<i64> = self.station.channels.iter().map(Channel::id).collect();
        let since = Timestamp::now();
        let previous: HashMap<i64, Room> = self
            .station
            .channels
            .iter()
            .filter(|channel| channel.checked <= since)
            .map(|channel| (channel.id(), channel.room.clone()))
            .collect();
        let tx = self.tx.clone();
        let api = self.api.clone();
        self.runtime.spawn(async move {
            for batch in uids.chunks(40) {
                let (latest, error) = match api.rooms(batch).await {
                    Ok(rooms) => (rooms, None),
                    Err(error) => (HashMap::new(), Some(error.to_string())),
                };
                let rooms = if latest.is_empty() {
                    latest
                } else {
                    api.enrich(latest, &previous).await
                };
                send(
                    &tx,
                    Msg::Batch {
                        rooms,
                        requested: batch.to_vec(),
                        since,
                        at: Timestamp::now(),
                        error,
                    },
                );
            }
            send(&tx, Msg::RefreshDone);
        });
    }

    pub fn refresh_areas(&mut self) {
        let tx = self.tx.clone();
        let api = self.api.clone();
        self.runtime.spawn(async move {
            if let Ok(areas) = api.areas().await {
                send(&tx, Msg::Areas(areas));
            }
        });
    }

    fn handle_follow(&mut self, result: Result<Room, String>) {
        self.add.working = false;
        match result {
            Ok(room) => {
                if self
                    .station
                    .channels
                    .iter()
                    .any(|channel| channel.id() == room.id())
                {
                    self.add.error = Some(format!("已关注「{}」。", room.display_name()));
                    return;
                }
                let mut next = self.station.clone();
                let now = Timestamp::now();
                next.channels.push(Channel::new(room, now));
                next.last_check = Some(now);
                if let Err(error) = self.commit_station(next) {
                    self.add.error = Some(error.to_string());
                    return;
                }
                self.add.open = false;
                self.add.input.clear();
                self.add.error = None;
                self.update_tray_live();
                self.prefetch_images();
            }
            Err(error) => {
                self.add.error = Some(error);
            }
        }
    }

    pub fn follow(&mut self) {
        let input = self.add.input.trim().to_owned();
        if input.is_empty() || self.add.working {
            return;
        }
        self.add.working = true;
        self.add.error = None;
        let tx = self.tx.clone();
        let api = self.api.clone();
        self.runtime.spawn(async move {
            let result = match FollowTarget::parse(&input) {
                Ok(target) => api.resolve(target).await.map_err(|error| error.to_string()),
                Err(error) => Err(error.to_string()),
            };
            send(&tx, Msg::Follow(result));
        });
    }

    pub fn remove_channel(&mut self, uid: i64) {
        self.station.channels.retain(|channel| channel.id() != uid);
        if self.selection == SidebarItem::Channel(uid) {
            self.selection = SidebarItem::All;
        }
        self.removing_channel = None;
        self.persist_now();
        self.update_tray_live();
        self.prefetch_images();
    }

    pub fn any_modal_open(&self) -> bool {
        self.settings_open
            || self.add.open
            || self.rules_dialog.is_some()
            || self.removing_channel.is_some()
            || self.editor.is_some()
            || self.schedule_modal.is_some()
    }

    pub fn filtered_channels(&self, ordered: &[Channel]) -> Vec<Channel> {
        let text = self.query.trim();
        if text.is_empty() || self.selection == SidebarItem::Timeline {
            return ordered.to_vec();
        }
        let needle = text.to_lowercase();
        ordered
            .iter()
            .filter(|channel| {
                channel.room.display_name().to_lowercase().contains(&needle)
                    || (channel.is_live_now()
                        && channel.room.title.to_lowercase().contains(&needle))
                    || channel.room.uid.to_string() == text
                    || channel.room.room_id.to_string() == text
            })
            .cloned()
            .collect()
    }

    pub fn handle_channel_action(&mut self, action: crate::ui::common::ChannelAction) {
        use crate::ui::common::ChannelAction;
        match action {
            ChannelAction::OpenUrl(url) => self.open_url(url),
            ChannelAction::ShowDetail(uid) => self.selection = SidebarItem::Channel(uid),
            ChannelAction::Schedule(uid) => {
                self.schedule_modal = Some(uid);
                self.showing_past_modal = false;
            }
            ChannelAction::ImportSchedule(uid) => {
                self.editor = Some(SubscriptionEditor::new(None, Some(uid)));
            }
            ChannelAction::Rules(uid) => self.rules_dialog = Some(uid),
            ChannelAction::ToggleAlerts(uid) => self.toggle_alerts(uid),
            ChannelAction::Remove(uid) => self.removing_channel = Some(uid),
        }
    }

    pub fn toggle_alerts(&mut self, uid: i64) {
        if let Some(channel) = self
            .station
            .channels
            .iter_mut()
            .find(|channel| channel.id() == uid)
        {
            channel.alerts = !channel.alerts;
            self.persist_now();
        }
    }

    pub fn set_channel_rules(&mut self, uid: i64, rules: Option<CategoryRules>) {
        if let Some(channel) = self
            .station
            .channels
            .iter_mut()
            .find(|channel| channel.id() == uid)
        {
            channel.category_rules = rules;
            self.persist_now();
        }
    }

    pub fn available_areas(&self) -> Vec<LiveArea> {
        let mut areas = if self.areas.is_empty() {
            LiveArea::defaults()
        } else {
            self.areas.clone()
        };
        for channel in &self.station.channels {
            let room = &channel.room;
            if room.category_id <= 0 || room.category.is_empty() {
                continue;
            }
            let children: Vec<LiveSubarea> = match room.subcategory_id {
                Some(id) if id > 0 && !room.subcategory.is_empty() => vec![LiveSubarea {
                    id,
                    name: room.subcategory.clone(),
                }],
                _ => Vec::new(),
            };
            if let Some(area) = areas.iter_mut().find(|area| area.id == room.category_id) {
                if let Some(child) = children.first() {
                    if !area.children.iter().any(|existing| existing.id == child.id) {
                        area.children.push(child.clone());
                    }
                }
            } else {
                areas.push(LiveArea {
                    id: room.category_id,
                    name: room.category.clone(),
                    children,
                });
            }
        }
        areas
    }

    fn commit_station(&mut self, next: Station) -> livewatcher_core::Result<()> {
        if !self.readable {
            return Err(livewatcher_core::WatchError::message(
                "无法读取现有关注列表，请重新打开应用。",
            ));
        }
        store::save_station(&next)?;
        if let SidebarItem::Channel(id) = self.selection {
            if !next.channels.iter().any(|channel| channel.id() == id) {
                self.selection = SidebarItem::All;
            }
        }
        let interval = next.preferences.interval;
        self.station = next;
        self.saved_station = self.station.clone();
        if interval != self.last_interval {
            self.last_interval = interval;
            self.next_refresh = Instant::now() + Duration::from_secs(interval.max(15) as u64);
        }
        Ok(())
    }

    pub fn persist_now(&mut self) {
        if self.station != self.saved_station {
            if let Err(error) = self.commit_station(self.station.clone()) {
                self.station = self.saved_station.clone();
                self.interval_text = self.station.preferences.interval.to_string();
                self.issue = Some(error.to_string());
            }
        }
    }

    fn update_theme(&mut self, ctx: &egui::Context) {
        let appearance = self.station.preferences.appearance;
        let dark = match appearance.mode {
            livewatcher_core::AppearanceMode::System => self.system_dark,
            livewatcher_core::AppearanceMode::Light => false,
            livewatcher_core::AppearanceMode::Dark => true,
        };
        let theme = Theme::resolve(appearance, self.system_dark);
        self.theme = theme;
        if self.applied_theme != Some((appearance, dark)) {
            theme::apply(ctx, theme, appearance.font_size);
            self.applied_theme = Some((appearance, dark));
        }
    }

    pub fn update_tray_live(&mut self) {
        let entries: Vec<LiveEntry> = self
            .station
            .live()
            .iter()
            .map(|channel| LiveEntry {
                uid: channel.id(),
                room_id: channel.room.room_id,
                name: channel.room.display_name(),
                title: channel.room.display_title(),
            })
            .collect();
        if let Some(tray) = &self.tray {
            tray.set_live(self.runtime.handle(), entries);
        }
    }

    pub fn prefetch_images(&mut self) {
        self.images.sync(&self.station);
        self.images
            .start_pending(self.runtime.handle(), &self.image_tx);
    }

    fn post_notification(&self, room: Room) {
        let sound = self.station.preferences.sound;
        let tx = self.tx.clone();
        self.runtime.spawn(async move {
            if let Err(error) = notify::post(&room, sound).await {
                send(&tx, Msg::NotifyFailed(error));
            }
        });
    }

    pub fn send_test_notification(&self) {
        let room = self
            .station
            .live()
            .into_iter()
            .next()
            .map(|channel| channel.room)
            .unwrap_or_else(sample_room);
        self.post_notification(room);
    }

    pub fn open_url(&mut self, url: String) {
        if let Err(error) = open::that(&url) {
            self.issue = Some(format!("无法打开链接：{error}"));
        }
    }

    pub fn refresh_schedules(&mut self, stale_only: bool, channel_id: Option<i64>) {
        for feed in &self.schedules.subscriptions {
            let record = &feed.record;
            if channel_id.is_some_and(|id| record.channel_id != Some(id))
                || (stale_only && record.updated.elapsed() < 30.0 * 60.0)
                || !self.schedule_refreshes.insert(record.id)
            {
                continue;
            }
            let id = record.id;
            let url = record.url.clone();
            let updated_before = record.updated;
            let tx = self.tx.clone();
            let workers = self.schedule_workers.clone();
            self.runtime.spawn(async move {
                let _permit = workers
                    .acquire()
                    .await
                    .expect("schedule semaphore is never closed");
                let result = ScheduleDocument::fetch(&url)
                    .await
                    .map_err(|error| error.to_string());
                send(
                    &tx,
                    Msg::ScheduleFetched {
                        id,
                        url,
                        updated_before,
                        result,
                    },
                );
            });
        }
    }

    fn handle_schedule_fetched(
        &mut self,
        id: Uuid,
        url: String,
        updated_before: Timestamp,
        result: Result<ScheduleDocument, String>,
    ) {
        self.schedule_refreshes.remove(&id);
        if !self.schedules.subscriptions.iter().any(|feed| {
            feed.id() == id && feed.record.updated == updated_before && feed.record.url == url
        }) {
            return;
        }
        let result = result.and_then(|document| {
            self.schedules
                .apply_document(id, document, Timestamp::now())
                .map_err(|error| error.to_string())
        });
        if let Err(error) = result {
            self.schedules.set_error(id, Some(error));
        }
    }

    fn handle_schedule_saved(
        &mut self,
        url: String,
        channel_id: Option<i64>,
        editing: Option<Uuid>,
        result: Result<ScheduleDocument, String>,
    ) {
        let result = result.and_then(|document| {
            self.schedules
                .validate(&url, editing)
                .map_err(|error| error.to_string())?;
            let id = editing.unwrap_or_else(Uuid::new_v4);
            let record = livewatcher_core::schedule::make_record(
                id,
                url,
                channel_id,
                &document,
                Timestamp::now(),
            );
            self.schedules
                .upsert(record, document)
                .map_err(|error| error.to_string())
        });
        match result {
            Ok(()) => self.editor = None,
            Err(error) => {
                if let Some(editor) = &mut self.editor {
                    editor.working = false;
                    editor.error = Some(error);
                }
            }
        }
    }

    pub fn save_subscription(&mut self) {
        let Some(editor) = self.editor.clone().filter(|editor| !editor.working) else {
            return;
        };
        let url = match self.schedules.validate(&editor.input, editor.feed_id) {
            Ok(url) => url,
            Err(error) => {
                if let Some(editor) = &mut self.editor {
                    editor.error = Some(error.to_string());
                }
                return;
            }
        };
        if let Some(id) = editor.feed_id {
            if self
                .schedules
                .subscriptions
                .iter()
                .any(|feed| feed.id() == id && feed.record.url == url)
            {
                match self.schedules.update_channel(id, editor.channel_id) {
                    Ok(()) => self.editor = None,
                    Err(error) => {
                        if let Some(editor) = &mut self.editor {
                            editor.working = false;
                            editor.error = Some(error.to_string());
                        }
                    }
                }
                return;
            }
        }
        if let Some(editor) = &mut self.editor {
            editor.working = true;
            editor.error = None;
        }
        let tx = self.tx.clone();
        let editing = editor.feed_id;
        let channel_id = editor.channel_id;
        self.runtime.spawn(async move {
            let result = ScheduleDocument::fetch(&url)
                .await
                .map_err(|error| error.to_string());
            send(
                &tx,
                Msg::ScheduleSaved {
                    url,
                    channel_id,
                    editing,
                    result,
                },
            );
        });
    }

    pub fn remove_subscription(&mut self, id: Uuid) {
        match self.schedules.remove(id) {
            Ok(()) => self.editor = None,
            Err(error) => {
                if let Some(editor) = &mut self.editor {
                    editor.error = Some(error.to_string());
                }
            }
        }
    }

    pub fn widget_page(&self) -> WidgetLivePage {
        WidgetLivePage::new(
            self.station.live(),
            self.widget.size.page_size(),
            self.widget.page,
        )
    }
}

fn sample_room() -> Room {
    Room {
        uid: 1,
        room_id: 1,
        name: "Live Watcher 示例".to_owned(),
        title: "和大家一起听深夜电台".to_owned(),
        status: 1,
        started: 1,
        category_id: 5,
        category: "电台".to_owned(),
        subcategory: "音乐电台".to_owned(),
        face: None,
        signature: None,
        keyframe: None,
        cover: None,
        subcategory_id: None,
        online_rank_count: Some(128),
    }
}

impl eframe::App for App {
    /// Background work. eframe calls this even when the main window is hidden,
    /// which keeps detection and the tray menu alive when the user closes the
    /// window to the tray.
    fn logic(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        if let Some(deadline) = self.smoke_deadline {
            if Instant::now() >= deadline && !self.quit {
                self.quit = true;
            }
        }
        self.now = Utc::now();
        if !self.any_modal_open() {
            if ctx.input(|input| input.modifiers.command && input.key_pressed(egui::Key::R)) {
                if self.selection == SidebarItem::Timeline {
                    self.refresh_schedules(false, None);
                } else {
                    self.begin_refresh();
                }
            }
            if ctx.input(|input| input.modifiers.command && input.key_pressed(egui::Key::N)) {
                self.add.open = true;
                self.add.focus = true;
                self.add.error = None;
            }
            if ctx.input(|input| input.modifiers.command && input.key_pressed(egui::Key::Comma)) {
                self.open_settings();
            }
            if ctx.input(|input| input.modifiers.command && input.key_pressed(egui::Key::F)) {
                self.search_focus = true;
            }
            if ctx.input(|input| input.modifiers.command && input.key_pressed(egui::Key::Backslash)) {
                self.sidebar_open = !self.sidebar_open;
            }
        }
        self.poll_messages();
        self.poll_images(ctx);
        self.poll_tray(ctx);
        if self.smoke_deadline.is_none() {
            self.tick();
        }
        if self.system_dark_at.elapsed() >= Duration::from_secs(30) {
            self.system_dark = theme::system_prefers_dark();
            self.system_dark_at = Instant::now();
        }
        self.update_theme(ctx);
        self.handle_close_requests(ctx);

        if self.quit && !self.quit_sent {
            self.quit_sent = true;
            if let Some(tray) = &self.tray {
                tray.shutdown();
            }
            ctx.send_viewport_cmd(egui::ViewportCommand::Close);
        }

        let next = if let Some(deadline) = self.smoke_deadline {
            deadline
        } else {
            let mut deadline = self
                .next_schedule_refresh
                .min(self.system_dark_at + Duration::from_secs(30));
            if !self.station.channels.is_empty() && !self.refreshing {
                deadline = deadline.min(self.next_refresh);
            }
            if self.window_visible
                && (self.selection == SidebarItem::Timeline
                    || self.schedule_modal.is_some()
                    || !self.station.live().is_empty())
            {
                let next_minute = 60 - self.now.timestamp().rem_euclid(60);
                deadline = deadline.min(Instant::now() + Duration::from_secs(next_minute as u64));
            }
            deadline
        };
        if !self.quit {
            ctx.request_repaint_after(next.saturating_duration_since(Instant::now()));
        }
    }

    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        if let Some(frames) = &self.smoke_frames {
            frames.set(frames.get() + 1);
        }
        let ctx = ui.ctx().clone();
        if self.window_visible {
            self.main_ui(ui);
            self.dialogs_ui(&ctx);
            self.persist_now();
        }
        self.floating_ui(&ctx);
    }
}
