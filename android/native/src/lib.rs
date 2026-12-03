use chrono::{Days, Utc};
use jni::{
    EnvUnowned,
    errors::ThrowRuntimeExAndDefault,
    objects::{JObject, JString},
    sys::jstring,
};
use livewatcher_core::backup::{ConfigurationBackup, Scope};
use livewatcher_core::schedule::make_record;
use livewatcher_core::store::{load_station_at, save_station_at};
use livewatcher_core::{
    Appearance, Bilibili, CategoryRules, Channel, FollowTarget, LiveArea, Preferences, Result,
    Room, ScheduleDocument, ScheduleStore, Station, Timestamp, WatchError, Week,
};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::path::{Path, PathBuf};
use std::sync::OnceLock;
use uuid::Uuid;

#[derive(Deserialize)]
#[serde(tag = "action", rename_all = "camelCase")]
enum Command {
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
    Rule {
        uid: Option<i64>,
        group: Option<i32>,
        subgroup: Option<i32>,
        allowed: bool,
    },
    Timeline {
        offset: i32,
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
    Export,
    Import {
        backup: String,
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
        Command::Timeline { offset, zone } => {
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
            let feeds = store.subscriptions.iter().map(|feed| json!({
                "id": feed.id(), "name": feed.display_name(&station.channels), "url": feed.record.url,
                "uid": feed.record.channel_id, "visible": store.visible(feed),
            })).collect::<Vec<_>>();
            let entries = store.entries(&store.visible_feeds(), &week, &station.channels);
            let entries = entries.into_iter().map(|entry| json!({
                "title": entry.occurrence.title, "source": entry.source_name,
                "date": entry.occurrence.start.with_timezone(&tz).format("%m月%d日").to_string(),
                "time": if entry.occurrence.all_day { "全天".into() } else { entry.occurrence.start.with_timezone(&tz).format("%H:%M").to_string() },
                "ended": entry.has_ended(now), "ongoing": entry.is_ongoing(now),
            })).collect::<Vec<_>>();
            response.data = json!({
                "label": format!("{} – {}", week.local_start().format("%m月%d日"), week.local_end_inclusive().format("%m月%d日")),
                "feeds": feeds, "entries": entries,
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
        Command::Export => {
            let schedules = schedule_store().configuration_schedules()?;
            let backup = ConfigurationBackup::from_station(
                &station,
                Some(schedules),
                &Scope::ALL.into_iter().collect(),
            );
            response.data = json!(serde_json::to_string_pretty(&backup)?);
            false
        }
        Command::Import { backup } => {
            let backup = ConfigurationBackup::read(backup.as_bytes())?;
            let (next, _) = backup.merge_station(&station, Timestamp::now())?;
            if let Some(schedules) = backup.schedules() {
                let mut store = schedule_store();
                let imported = store.prepare_configuration_import(schedules)?;
                store.import_configuration(imported)?;
            }
            station = next;
            true
        }
    };
    station.channels = station.ordered();
    if changed {
        save_station_at(&station_file, &station)?;
    }
    response.station = Some(station);
    Ok(response)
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

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_guzhengsvt_livewatcher_NativeCore_call<'local>(
    mut unowned: EnvUnowned<'local>,
    _receiver: JObject<'local>,
    directory: JString<'local>,
    payload: JString<'local>,
) -> jstring {
    unowned
        .with_env(|env| -> jni::errors::Result<jstring> {
            let directory = PathBuf::from(directory.try_to_string(env)?);
            let payload = payload.try_to_string(env)?;
            let response = match dispatch(&directory, &payload) {
                Ok(response) => response,
                Err(error) => Response {
                    error: Some(error.to_string()),
                    ..Response::default()
                },
            };
            let encoded = serde_json::to_string(&response)
                .unwrap_or_else(|_| r#"{"error":"无法编码Live Watcher数据。"}"#.into());
            Ok(JString::new(env, encoded)?.into_raw())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}
