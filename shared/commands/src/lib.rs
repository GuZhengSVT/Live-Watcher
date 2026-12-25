use chrono::{Datelike, Days, Duration, Utc};
use livewatcher_core::backup::{ConfigurationBackup, Scope};
use livewatcher_core::schedule::make_record;
use livewatcher_core::store::{load_station_at, save_station_at};
use livewatcher_core::{
    Appearance, Bilibili, CategoryRules, Channel, FollowTarget, LiveArea, Occurrence, Preferences,
    Result, Room, ScheduleDocument, ScheduleStore, ScheduleSubscription, Station, TimelineEntry,
    Timestamp, WatchError, Week,
};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::{HashMap, HashSet};
use std::path::Path;
use std::sync::OnceLock;
use uuid::Uuid;

#[derive(Deserialize)]
#[serde(tag = "action", rename_all = "camelCase")]
enum Command {
    #[cfg(feature = "webdav")]
    WebDav {
        operation: livewatcher_core::webdav::Action,
        account: livewatcher_core::webdav::Account,
        password: String,
    },
    Rules {
        uid: Option<i64>,
    },
    Load,
    Follow {
        input: String,
    },
    Remove {
        uid: i64,
    },
    Refresh,
    Areas,
    Alerts {
        enabled: bool,
    },
    Sound {
        enabled: bool,
    },
    Interval {
        seconds: i32,
    },
    Appearance {
        value: Appearance,
    },
    ChannelAlerts {
        uid: i64,
        enabled: bool,
    },
    InheritRules {
        uid: i64,
    },
    ResetRules {
        #[serde(default)]
        uid: Option<i64>,
    },
    Rule {
        uid: Option<i64>,
        group: Option<i32>,
        subgroup: Option<i32>,
        allowed: bool,
    },
    Timeline {
        offset: i32,
        zone: String,
        #[serde(default)]
        uid: Option<i64>,
    },
    ChannelUpcoming {
        uid: i64,
        zone: String,
    },
    SaveFeed {
        id: Option<Uuid>,
        url: String,
        uid: Option<i64>,
    },
    RemoveFeed {
        id: Uuid,
    },
    ShowFeed {
        id: Uuid,
        visible: bool,
    },
    RefreshFeeds {
        force: bool,
    },
    Export {
        #[serde(default)]
        scopes: Option<Vec<String>>,
    },
    InspectBackup {
        backup: String,
    },
    SyncConfiguration {
        backup: String,
    },
    Import {
        backup: String,
        #[serde(default)]
        scopes: Option<Vec<String>>,
    },
}

#[derive(Default, Serialize)]
struct Response {
    station: Option<Station>,
    data: Value,
    events: Vec<Room>,
    issue: Option<String>,
    error: Option<String>,
}

static RUNTIME: OnceLock<std::result::Result<tokio::runtime::Runtime, std::io::Error>> =
    OnceLock::new();

fn dispatch(directory: &Path, payload: &str) -> Result<Response> {
    let runtime = RUNTIME
        .get_or_init(|| {
            tokio::runtime::Builder::new_multi_thread()
                .worker_threads(2)
                .enable_all()
                .build()
        })
        .as_ref()
        .map_err(|error| WatchError::message(error.to_string()))?;
    runtime.block_on(execute(directory, serde_json::from_str(payload)?))
}

async fn execute(directory: &Path, command: Command) -> Result<Response> {
    static API: OnceLock<Bilibili> = OnceLock::new();
    let api = || API.get_or_init(Bilibili::new);
    let station_file = directory.join("station.json");
    let mut station = load_station_at(&station_file)?;
    let schedule_store = || {
        ScheduleStore::open(
            directory.join("schedules.json"),
            directory.join("timeline-hidden.json"),
        )
    };
    let mut response = Response::default();
    let changed = match command {
        Command::Rules { uid } => {
            let global = station.preferences.effective_rules();
            let rules = match uid {
                Some(uid) => channel(&mut station, uid)?.category_rules.clone().unwrap_or(global),
                None => global,
            };
            response.data = json!(rules);
            false
        }
        #[cfg(feature = "webdav")]
        Command::WebDav { operation, account, password } => {
            use livewatcher_core::{store, webdav};
            let path = directory.join("webdav-state.json");
            let mut profile: webdav::Profile = match store::read_text(&path)? {
                Some(text) => serde_json::from_str(&text)?,
                None => Default::default(),
            };
            account.url()?;
            if account.username.contains(':') || account.username.is_empty() && !password.is_empty() {
                return Err(WatchError::message("请填写有效的用户名。"));
            }
            if profile.account.address != account.address || profile.account.username != account.username {
                profile = Default::default();
            }
            profile.account = account;
            if operation == webdav::Action::Save {
                return Ok(Response { station: Some(station), ..Default::default() });
            }
            let snapshot = |current: &Station| -> Result<_> {
                Ok(ConfigurationBackup::from_station(
                    current,
                    Some(schedule_store().configuration_schedules()?),
                    &Scope::ALL.into_iter().collect(),
                ))
            };
            let transfer = webdav::sync(&profile, password, operation, snapshot(&station)?).await?;
            profile.local_hash = transfer.local_hash;
            if let Some(remote) = transfer.download {
                let current = load_station_at(&station_file)?;
                if webdav::local_hash(&snapshot(&current)?)? != profile.local_hash {
                    return Err(WatchError::message("同步期间本机配置已更改，请重新同步。"));
                }
                station = remote.sync_station(&current, Timestamp::now())?;
                let mut schedules = schedule_store();
                let imported = schedules.prepare_configuration_sync(remote.schedules().unwrap_or_default())?;
                schedules.import_configuration(imported)?;
                save_station_at(&station_file, &station)?;
                profile.local_hash = webdav::local_hash(&snapshot(&station)?)?;
            }
            profile.remote_hash = transfer.remote_hash;
            profile.etag = transfer.etag;
            profile.last_sync = Some(Utc::now());
            store::atomic_write(&path, &serde_json::to_vec(&profile)?)?;
            response.data = json!(transfer.message);
            false
        }
        Command::Load => false,
        Command::Follow { input } => {
            let room = api().resolve(FollowTarget::parse(&input)?).await?;
            if station
                .channels
                .iter()
                .any(|channel| channel.id() == room.uid)
            {
                return Err(WatchError::message("已关注这个 UP 主。"));
            }
            station.channels.push(Channel::new(room, Timestamp::now()));
            true
        }
        Command::Remove { uid } => {
            station.channels.retain(|channel| channel.id() != uid);
            true
        }
        Command::Refresh => {
            let uids: Vec<_> = station.channels.iter().map(Channel::id).collect();
            for batch in uids.chunks(40) {
                let since = Timestamp::now();
                let rooms = match api().rooms(batch).await {
                    Ok(rooms) => {
                        let previous = station
                            .channels
                            .iter()
                            .filter(|channel| rooms.contains_key(&channel.id()))
                            .map(|channel| (channel.id(), channel.room.clone()))
                            .collect();
                        api().enrich(rooms, &previous).await
                    }
                    Err(error) => {
                        response.issue.get_or_insert_with(|| error.to_string());
                        Default::default()
                    }
                };
                response.events.extend(station.merge(
                    &rooms,
                    &batch.iter().copied().collect(),
                    since,
                    Timestamp::now(),
                ));
            }
            if response.issue.is_none()
                && station.channels.iter().any(|channel| channel.unavailable)
            {
                response.issue = Some("部分直播间暂未返回状态。".into());
            }
            !uids.is_empty()
        }
        Command::Areas => {
            let areas = api().areas().await.unwrap_or_else(|_| LiveArea::defaults());
            response.data = json!(areas.into_iter().map(|area| json!({
                "id": area.id, "name": area.name,
                "children": area.children.into_iter().map(|child| json!({"id": child.id, "name": child.name})).collect::<Vec<_>>(),
            })).collect::<Vec<_>>());
            false
        }
        Command::Alerts { enabled } => {
            station.preferences.alerts = enabled;
            true
        }
        Command::Sound { enabled } => {
            station.preferences.sound = enabled;
            true
        }
        Command::Interval { seconds } => {
            station.preferences.interval = seconds.clamp(
                *Preferences::INTERVAL_RANGE.start(),
                *Preferences::INTERVAL_RANGE.end(),
            );
            true
        }
        Command::Appearance { value } => {
            station.preferences.appearance = value;
            true
        }
        Command::ChannelAlerts { uid, enabled } => {
            channel(&mut station, uid)?.alerts = enabled;
            true
        }
        Command::InheritRules { uid } => {
            channel(&mut station, uid)?.category_rules = None;
            true
        }
        Command::ResetRules { uid } => {
            match uid {
                Some(uid) => {
                    channel(&mut station, uid)?.category_rules = Some(CategoryRules::default())
                }
                None => station
                    .preferences
                    .set_effective_rules(CategoryRules::default()),
            }
            true
        }
        Command::Rule {
            uid,
            group,
            subgroup,
            allowed,
        } => {
            let inherited = station.preferences.effective_rules();
            match uid {
                Some(uid) => {
                    let rules = channel(&mut station, uid)?
                        .category_rules
                        .get_or_insert(inherited);
                    change_rule(rules, group, subgroup, allowed);
                }
                None => {
                    let mut rules = inherited;
                    change_rule(&mut rules, group, subgroup, allowed);
                    station.preferences.set_effective_rules(rules);
                }
            }
            true
        }
        Command::Timeline { offset, zone, uid } => {
            let store = schedule_store();
            let tz = zone.parse::<chrono_tz::Tz>().unwrap_or(chrono_tz::UTC);
            let now = Utc::now();
            let anchor = now.with_timezone(&tz).date_naive();
            let days = offset.clamp(-520, 520) as i64 * 7;
            let date = if days < 0 {
                anchor - Days::new(days.unsigned_abs())
            } else {
                anchor + Days::new(days as u64)
            };
            let week = Week::containing(date, tz);
            let source_keys: HashMap<Uuid, String> = store
                .subscriptions
                .iter()
                .map(|feed| (feed.id(), feed.timeline_source_id()))
                .collect();
            let feeds_meta: Vec<&ScheduleSubscription> = match uid {
                Some(target) => store
                    .subscriptions
                    .iter()
                    .filter(|feed| feed.record.channel_id == Some(target))
                    .collect(),
                None => store.subscriptions.iter().collect(),
            };
            let visible_feeds: Vec<ScheduleSubscription> = match uid {
                Some(target) => store
                    .subscriptions
                    .iter()
                    .filter(|feed| feed.record.channel_id == Some(target))
                    .cloned()
                    .collect(),
                None => store.visible_feeds(),
            };
            let feeds = feeds_meta
                .iter()
                .map(|feed| {
                    json!({
                        "id": feed.id(),
                        "name": feed.display_name(&station.channels),
                        "url": feed.record.url,
                        "uid": feed.record.channel_id,
                        "visible": store.visible(feed),
                        "sourceId": feed.timeline_source_id(),
                        "updated": feed.record.updated.0,
                        "warnings": feed.document.calendar.warnings,
                    })
                })
                .collect::<Vec<_>>();
            let entries = store
                .entries(&visible_feeds, &week, &station.channels)
                .into_iter()
                .map(|entry| entry_json(&entry, &source_keys, tz, now))
                .collect::<Vec<_>>();
            let local_start = week.local_start();
            let local_end = week.local_end_inclusive();
            response.data = json!({
                "label": format_week_label(&week),
                "year": local_start.year(),
                "weekNumber": local_start.iso_week().week(),
                "isCurrent": offset == 0,
                "startIso": local_start.format("%Y-%m-%d").to_string(),
                "endIso": local_end.format("%Y-%m-%d").to_string(),
                "feeds": feeds,
                "entries": entries,
            });
            response.issue = store.storage_error;
            false
        }
        Command::ChannelUpcoming { uid, zone } => {
            let store = schedule_store();
            let tz = zone.parse::<chrono_tz::Tz>().unwrap_or(chrono_tz::UTC);
            let now = Utc::now();
            let today = now.with_timezone(&tz).date_naive();
            let w0 = Week::containing(today, tz);
            let w1 = w0.next();
            let w2 = w1.next();
            let cutoff = now + Duration::days(14);
            let channel_feeds: Vec<ScheduleSubscription> = store
                .subscriptions
                .iter()
                .filter(|feed| feed.record.channel_id == Some(uid))
                .cloned()
                .collect();
            let source_keys: HashMap<Uuid, String> = channel_feeds
                .iter()
                .map(|feed| (feed.id(), feed.timeline_source_id()))
                .collect();
            let mut collected = Vec::new();
            let mut seen = HashSet::new();
            for week in [&w0, &w1, &w2] {
                for entry in store.entries(&channel_feeds, week, &station.channels) {
                    if !entry.has_ended(now) && entry.occurrence.start < cutoff {
                        let key = (
                            entry.source_id,
                            entry.occurrence.start.timestamp_micros(),
                            entry.occurrence.title.clone(),
                        );
                        if seen.insert(key) {
                            collected.push(entry);
                        }
                    }
                }
            }
            collected.sort_by(|a, b| {
                a.occurrence
                    .start
                    .cmp(&b.occurrence.start)
                    .then_with(|| a.occurrence.title.cmp(&b.occurrence.title))
                    .then_with(|| a.source_id.cmp(&b.source_id))
            });
            let entries = collected
                .into_iter()
                .take(5)
                .map(|entry| entry_json(&entry, &source_keys, tz, now))
                .collect::<Vec<_>>();
            response.data = json!({
                "hasFeeds": !channel_feeds.is_empty(),
                "entries": entries,
            });
            response.issue = store.storage_error;
            false
        }
        Command::SaveFeed { id, url, uid } => {
            if let Some(uid) = uid {
                channel(&mut station, uid)?;
            }
            let mut store = schedule_store();
            let url = store.validate(&url, id)?;
            if let Some(id) = id
                && store
                    .subscriptions
                    .iter()
                    .any(|feed| feed.id() == id && feed.record.url == url)
            {
                store.update_channel(id, uid)?;
            } else {
                let document = ScheduleDocument::fetch(&url).await?;
                store.upsert(
                    make_record(
                        id.unwrap_or_else(Uuid::new_v4),
                        url,
                        uid,
                        &document,
                        Timestamp::now(),
                    ),
                    document,
                )?;
            }
            false
        }
        Command::RemoveFeed { id } => {
            schedule_store().remove(id)?;
            false
        }
        Command::ShowFeed { id, visible } => {
            let mut store = schedule_store();
            let feed = store
                .subscriptions
                .iter()
                .find(|feed| feed.id() == id)
                .ok_or_else(|| WatchError::message("这份订阅已被移除。"))?;
            store.set_source_visible(feed.timeline_source_id(), visible)?;
            false
        }
        Command::RefreshFeeds { force } => {
            let mut store = schedule_store();
            for feed in store.subscriptions.clone() {
                if !force && feed.record.updated.elapsed() < 1800.0 {
                    continue;
                }
                match ScheduleDocument::fetch(&feed.record.url).await {
                    Ok(document) => store.apply_document(feed.id(), document, Timestamp::now())?,
                    Err(error) => {
                        response
                            .issue
                            .get_or_insert(format!("周表刷新失败 · {error}"));
                    }
                }
            }
            false
        }
        Command::Export { scopes } => {
            let selected = parse_scopes(scopes);
            let schedules = if selected.contains(&Scope::Schedules) {
                Some(schedule_store().configuration_schedules()?)
            } else {
                None
            };
            let backup = ConfigurationBackup::from_station(&station, schedules, &selected);
            response.data = json!(serde_json::to_string_pretty(&backup)?);
            false
        }
        Command::InspectBackup { backup } => {
            let parsed = ConfigurationBackup::read(backup.as_bytes())?;
            let present = parsed.scopes();
            let ordered: Vec<&str> = Scope::ALL
                .into_iter()
                .filter(|s| present.contains(s))
                .map(scope_key)
                .collect();
            response.data = json!({ "scopes": ordered });
            false
        }
        Command::SyncConfiguration { backup } => {
            let parsed = ConfigurationBackup::read(backup.as_bytes())?;
            station = parsed.sync_station(&station, Timestamp::now())?;
            let mut store = schedule_store();
            let imported = store.prepare_configuration_sync(parsed.schedules().unwrap_or_default())?;
            store.import_configuration(imported)?;
            true
        }
        Command::Import { backup, scopes } => {
            let parsed = ConfigurationBackup::read(backup.as_bytes())?
                .selecting(&parse_scopes(scopes));
            let mut skipped = 0usize;
            let has_station = parsed.has_station_data();
            if has_station {
                let (next, count) = parsed.merge_station(&station, Timestamp::now())?;
                station = next;
                skipped = count;
            }
            if let Some(schedules) = parsed.schedules() {
                let mut store = schedule_store();
                let imported = store.prepare_configuration_import(schedules)?;
                store.import_configuration(imported)?;
            }
            response.data = json!({ "skippedReminders": skipped });
            has_station
        }
    };
    station.channels = station.ordered();
    if changed {
        save_station_at(&station_file, &station)?;
    }
    response.station = Some(station);
    Ok(response)
}

fn format_time_range(occurrence: &Occurrence, tz: chrono_tz::Tz) -> String {
    let start = occurrence.start.with_timezone(&tz);
    if occurrence.all_day {
        let last = (occurrence.end - Duration::seconds(1))
            .max(occurrence.start)
            .with_timezone(&tz);
        if start.date_naive() == last.date_naive() {
            "全天".into()
        } else {
            format!(
                "全天 · {} – {}",
                start.format("%m月%d日"),
                last.format("%m月%d日")
            )
        }
    } else {
        let end = occurrence.end.with_timezone(&tz);
        if occurrence.end > occurrence.start {
            if start.date_naive() == end.date_naive() {
                format!("{} – {}", start.format("%H:%M"), end.format("%H:%M"))
            } else {
                format!(
                    "{} – {}",
                    start.format("%H:%M"),
                    end.format("%m月%d日 %H:%M")
                )
            }
        } else {
            start.format("%H:%M").to_string()
        }
    }
}

fn format_week_label(week: &Week) -> String {
    let start = week.local_start();
    let end = week.local_end_inclusive();
    if start.month() == end.month() {
        format!("{}月{}日 – {}日", start.month(), start.day(), end.day())
    } else {
        format!(
            "{}月{}日 – {}月{}日",
            start.month(),
            start.day(),
            end.month(),
            end.day()
        )
    }
}

fn parse_scopes(scopes: Option<Vec<String>>) -> HashSet<Scope> {
    match scopes {
        Some(items) => items
            .into_iter()
            .filter_map(|item| match item.as_str() {
                "followed" => Some(Scope::Followed),
                "channelReminders" => Some(Scope::ChannelReminders),
                "detection" => Some(Scope::Detection),
                "appearance" => Some(Scope::Appearance),
                "schedules" => Some(Scope::Schedules),
                _ => None,
            })
            .collect(),
        None => Scope::ALL.into_iter().collect(),
    }
}

fn scope_key(scope: Scope) -> &'static str {
    match scope {
        Scope::Followed => "followed",
        Scope::ChannelReminders => "channelReminders",
        Scope::Detection => "detection",
        Scope::Appearance => "appearance",
        Scope::Schedules => "schedules",
    }
}

fn entry_json(
    entry: &TimelineEntry,
    source_keys: &HashMap<Uuid, String>,
    tz: chrono_tz::Tz,
    now: chrono::DateTime<Utc>,
) -> Value {
    let local_start = entry.occurrence.start.with_timezone(&tz);
    let source_id = source_keys
        .get(&entry.source_id)
        .map(String::as_str)
        .unwrap_or("");
    json!({
        "title": entry.occurrence.title,
        "source": entry.source_name,
        "sourceId": source_id,
        "date": local_start.format("%m月%d日").to_string(),
        "isoDate": local_start.format("%Y-%m-%d").to_string(),
        "time": if entry.occurrence.all_day { "全天".into() } else { local_start.format("%H:%M").to_string() },
        "timeRange": format_time_range(&entry.occurrence, tz),
        "ended": entry.has_ended(now),
        "ongoing": entry.is_ongoing(now),
    })
}

fn channel(station: &mut Station, uid: i64) -> Result<&mut Channel> {
    station
        .channels
        .iter_mut()
        .find(|channel| channel.id() == uid)
        .ok_or_else(|| WatchError::message("已取消关注这个 UP 主。"))
}

fn change_rule(
    rules: &mut CategoryRules,
    group: Option<i32>,
    subgroup: Option<i32>,
    allowed: bool,
) {
    match (group, subgroup) {
        (Some(group), Some(subgroup)) => rules.set_subgroup(subgroup, group, allowed),
        (Some(group), None) => rules.set_group(group, allowed),
        (None, _) => rules.default_allowed = allowed,
    }
}


pub fn call(directory: &Path, payload: &str) -> String {
    let response = dispatch(directory, payload).unwrap_or_else(|error| Response {
        error: Some(error.to_string()),
        ..Response::default()
    });
    serde_json::to_string(&response)
        .unwrap_or_else(|_| r#"{"error":"无法编码 Live Watcher 数据。"}"#.into())
}
