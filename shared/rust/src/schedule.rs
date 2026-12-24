//! ICS subscriptions, their on-disk records, and the shared timeline.
//!
//! The JSON record layout matches the macOS app so migration is a plain file
//! copy. Hidden timeline sources live in a separate small JSON file because
//! Linux has no NSUserDefaults equivalent that is this portable.

use std::collections::{BTreeMap, BTreeSet};
use std::path::{Path, PathBuf};
use std::sync::OnceLock;
use std::time::Duration as StdDuration;

use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::backup::Schedule;
use crate::ics::{expand, ICalendar, Occurrence, Week};
use crate::model::{Channel, Timestamp};
use crate::store::{atomic_write, read_text};
use crate::{Result, WatchError};

/// A downloaded and validated calendar subscription.
#[derive(Clone, Debug)]
pub struct ScheduleDocument {
    pub text: String,
    pub calendar: ICalendar,
}

impl PartialEq for ScheduleDocument {
    fn eq(&self, other: &Self) -> bool {
        self.text == other.text
    }
}

impl ScheduleDocument {
    pub fn parse(text: &str) -> Result<Self> {
        let trimmed = text.trim_matches(|ch: char| ch.is_whitespace() || ch == '\u{feff}');
        let upper = trimmed.to_ascii_uppercase();
        if !upper.starts_with("BEGIN:VCALENDAR") || !upper.ends_with("END:VCALENDAR") {
            return Err(WatchError::message(
                "这个链接没有返回完整的 ICS 日历，请检查订阅地址。",
            ));
        }
        Ok(Self {
            text: trimmed.to_owned(),
            calendar: ICalendar::parse(trimmed),
        })
    }

    pub fn url_from(input: &str) -> Result<String> {
        let text = input.trim();
        let invalid = || WatchError::message("请输入 https:// 或 webcal:// 开头的 ICS 订阅链接。");
        let url = url::Url::parse(text).map_err(|_| invalid())?;
        let scheme = url.scheme().to_ascii_lowercase();
        let has_host = url.host_str().map(|host| !host.is_empty()).unwrap_or(false);
        if (scheme != "https" && scheme != "webcal") || !has_host {
            return Err(invalid());
        }
        // Url::set_scheme refuses to move from the non-special webcal scheme to
        // the special https one, so re-parse the remainder through https. That
        // also lowercases the host, matching URLComponents' normalisation.
        let mut normalized = url::Url::parse(&format!("https{}", &text[url.scheme().len()..]))
            .map_err(|_| WatchError::message("无法识别订阅链接。"))?;
        normalized.set_fragment(None);
        Ok(normalized.to_string())
    }

    pub async fn fetch(url: &str) -> Result<Self> {
        static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
        let client = CLIENT.get_or_init(reqwest::Client::new);
        let response = client
            .get(url)
            .timeout(StdDuration::from_secs(25))
            .header(reqwest::header::ACCEPT, "text/calendar, */*;q=0.5")
            .header(reqwest::header::USER_AGENT, "LiveWatcher/1.0")
            .send()
            .await?;
        if !response.status().is_success() {
            return Err(WatchError::message("日历服务器未能返回订阅内容。"));
        }
        let bytes = response.bytes().await?;
        let text = String::from_utf8(bytes.to_vec())
            .map_err(|_| WatchError::message("订阅内容无法按 UTF-8 读取。"))?;
        Self::parse(&text)
    }
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct SubscriptionRecord {
    pub id: Uuid,
    pub url: String,
    #[serde(rename = "channelID", default, skip_serializing_if = "Option::is_none")]
    pub channel_id: Option<i64>,
    pub updated: Timestamp,
    pub text: String,
}

#[derive(Clone, Debug)]
pub struct ScheduleSubscription {
    pub record: SubscriptionRecord,
    pub document: ScheduleDocument,
}

impl PartialEq for ScheduleSubscription {
    fn eq(&self, other: &Self) -> bool {
        self.record == other.record
    }
}

impl ScheduleSubscription {
    pub fn id(&self) -> Uuid {
        self.record.id
    }

    pub fn timeline_source_id(&self) -> String {
        match self.record.channel_id {
            Some(id) => format!("channel:{id}"),
            None => format!("subscription:{}", self.record.id),
        }
    }

    pub fn name(&self) -> String {
        if let Some(name) = self
            .document
            .calendar
            .name
            .as_deref()
            .map(str::trim)
            .filter(|name| !name.is_empty())
        {
            return name.to_owned();
        }
        url::Url::parse(&self.record.url)
            .ok()
            .and_then(|url| url.host_str().map(str::to_owned))
            .unwrap_or_else(|| "直播日程".to_owned())
    }

    pub fn display_name(&self, channels: &[Channel]) -> String {
        self.record
            .channel_id
            .and_then(|id| channels.iter().find(|channel| channel.id() == id))
            .map(|channel| channel.room.display_name())
            .unwrap_or_else(|| self.name())
    }
}

/// One occurence placed on the shared timeline.
#[derive(Clone, Debug)]
pub struct TimelineEntry {
    pub source_id: Uuid,
    pub source_name: String,
    pub occurrence: Occurrence,
}

impl TimelineEntry {
    pub fn has_ended(&self, now: chrono::DateTime<chrono::Utc>) -> bool {
        self.occurrence.has_ended(now)
    }

    pub fn is_ongoing(&self, now: chrono::DateTime<chrono::Utc>) -> bool {
        self.occurrence.is_ongoing(now)
    }
}

/// Expand every feed for one week, sorted like the macOS timeline.
pub fn timeline_entries<'a>(
    feeds: impl IntoIterator<Item = &'a ScheduleSubscription>,
    week: &Week,
    channels: &[Channel],
) -> Vec<TimelineEntry> {
    let mut entries = Vec::new();
    for feed in feeds {
        let name = feed.display_name(channels);
        for occurrence in expand(&feed.document.calendar.events, week) {
            entries.push(TimelineEntry {
                source_id: feed.id(),
                source_name: name.clone(),
                occurrence,
            });
        }
    }
    entries.sort_by(|a, b| {
        a.occurrence
            .start
            .cmp(&b.occurrence.start)
            .then_with(|| a.occurrence.title.cmp(&b.occurrence.title))
            .then_with(|| a.source_id.cmp(&b.source_id))
    });
    entries
}

/// Subscription persistence with the same duplicate rules as the macOS app.
pub struct ScheduleStore {
    pub subscriptions: Vec<ScheduleSubscription>,
    pub errors: BTreeMap<Uuid, String>,
    pub storage_error: Option<String>,
    hidden_sources: BTreeSet<String>,
    file: PathBuf,
    hidden_file: PathBuf,
    revision: u64,
}

pub struct ConfigurationImport {
    subscriptions: Vec<ScheduleSubscription>,
    hidden_sources: BTreeSet<String>,
}

impl ScheduleStore {
    pub fn open(file: impl Into<PathBuf>, hidden_file: impl Into<PathBuf>) -> Self {
        let file = file.into();
        let hidden_file = hidden_file.into();
        let mut store = Self {
            subscriptions: Vec::new(),
            errors: BTreeMap::new(),
            storage_error: None,
            hidden_sources: BTreeSet::new(),
            file,
            hidden_file,
            revision: 0,
        };
        match read_text(&store.hidden_file) {
            Ok(Some(text)) => {
                if let Ok(hidden) = serde_json::from_str::<Vec<String>>(&text) {
                    store.hidden_sources.extend(hidden);
                }
            }
            Ok(None) => {}
            Err(_) => {}
        }
        match read_text(&store.file) {
            Ok(None) => {}
            Ok(Some(text)) => match serde_json::from_str::<Vec<SubscriptionRecord>>(&text) {
                Ok(records) => {
                    let mut subscriptions = Vec::with_capacity(records.len());
                    for record in records {
                        match ScheduleDocument::parse(&record.text) {
                            Ok(document) => {
                                subscriptions.push(ScheduleSubscription { record, document })
                            }
                            Err(error) => {
                                store.storage_error = Some(format!("读取订阅失败 · {error}"));
                                store.subscriptions = Vec::new();
                                return store;
                            }
                        }
                    }
                    store.subscriptions = subscriptions;
                }
                Err(error) => {
                    store.storage_error = Some(format!("读取订阅失败 · {error}"));
                }
            },
            Err(error) => {
                store.storage_error = Some(format!("读取订阅失败 · {error}"));
            }
        }
        store
    }

    pub fn open_default() -> Self {
        let fallback_config = Path::new(".");
        let file = crate::store::schedules_path()
            .unwrap_or_else(|_| fallback_config.join("schedules.json"));
        let hidden = crate::store::hidden_sources_path()
            .unwrap_or_else(|_| fallback_config.join("timeline-hidden.json"));
        Self::open(file, hidden)
    }

    pub fn file(&self) -> &Path {
        &self.file
    }

    pub fn visible(&self, feed: &ScheduleSubscription) -> bool {
        !self.hidden_sources.contains(&feed.timeline_source_id())
    }

    pub fn revision(&self) -> u64 {
        self.revision
    }

    pub fn configuration_schedules(&self) -> Result<Vec<Schedule>> {
        if let Some(error) = &self.storage_error {
            return Err(WatchError::message(error.clone()));
        }
        Ok(self
            .subscriptions
            .iter()
            .map(|feed| Schedule {
                url: feed.record.url.clone(),
                channel_id: feed.record.channel_id,
                updated: feed.record.updated,
                text: feed.record.text.clone(),
                shows_on_timeline: self.visible(feed),
            })
            .collect())
    }

    pub fn prepare_configuration_import(
        &self,
        schedules: &[Schedule],
    ) -> Result<ConfigurationImport> {
        self.prepare_configuration(schedules, false)
    }

    pub fn prepare_configuration_sync(
        &self,
        schedules: &[Schedule],
    ) -> Result<ConfigurationImport> {
        self.prepare_configuration(schedules, true)
    }

    fn prepare_configuration(
        &self,
        schedules: &[Schedule],
        mirror: bool,
    ) -> Result<ConfigurationImport> {
        if let Some(error) = &self.storage_error {
            return Err(WatchError::message(error.clone()));
        }
        let mut next = ConfigurationImport {
            subscriptions: self.subscriptions.clone(),
            hidden_sources: if mirror {
                BTreeSet::new()
            } else {
                self.hidden_sources.clone()
            },
        };
        let mut urls = BTreeSet::new();
        for schedule in schedules {
            let url = ScheduleDocument::url_from(&schedule.url)?;
            if !urls.insert(url.clone()) || schedule.channel_id.is_some_and(|id| id <= 0) {
                return Err(WatchError::message(
                    "配置文件包含重复的周表链接或无效的主播关联。",
                ));
            }
            let document = ScheduleDocument::parse(&schedule.text)?;
            let index = next.subscriptions.iter().position(|feed| {
                ScheduleDocument::url_from(&feed.record.url).is_ok_and(|existing| existing == url)
            });
            let existing = index.map(|index| &next.subscriptions[index]);
            let cached = existing.filter(|feed| feed.record.updated >= schedule.updated);
            let (updated, document) = cached
                .map(|feed| (feed.record.updated, feed.document.clone()))
                .unwrap_or((schedule.updated, document));
            let id = existing
                .map(ScheduleSubscription::id)
                .unwrap_or_else(Uuid::new_v4);
            let record = make_record(id, url, schedule.channel_id, &document, updated);
            let feed = ScheduleSubscription { record, document };
            let source = feed.timeline_source_id();
            if let Some(index) = index {
                next.subscriptions[index] = feed;
            } else {
                next.subscriptions.push(feed);
            }
            if schedule.shows_on_timeline {
                next.hidden_sources.remove(&source);
            } else {
                next.hidden_sources.insert(source);
            }
        }
        if mirror {
            next.subscriptions
                .retain(|feed| urls.contains(&feed.record.url));
        }
        Ok(next)
    }

    pub fn import_configuration(&mut self, next: ConfigurationImport) -> Result<()> {
        if next.subscriptions != self.subscriptions {
            self.commit(next.subscriptions)?;
        }
        if next.hidden_sources != self.hidden_sources {
            let bytes = serde_json::to_vec(&next.hidden_sources)?;
            atomic_write(&self.hidden_file, &bytes).map_err(|error| {
                WatchError::message(format!(
                    "周表已保存。时间线显示设置保存失败，可重试。\n{error}"
                ))
            })?;
            self.hidden_sources = next.hidden_sources;
        }
        Ok(())
    }

    pub fn set_visible(&mut self, feed: &ScheduleSubscription, visible: bool) -> Result<()> {
        self.set_source_visible(feed.timeline_source_id(), visible)
    }

    pub fn set_source_visible(&mut self, source: String, visible: bool) -> Result<()> {
        let mut hidden = self.hidden_sources.clone();
        if visible {
            hidden.remove(&source);
        } else {
            hidden.insert(source);
        }
        atomic_write(&self.hidden_file, &serde_json::to_vec(&hidden)?)?;
        self.hidden_sources = hidden;
        Ok(())
    }

    pub fn validate(&self, input: &str, editing: Option<Uuid>) -> Result<String> {
        let url = ScheduleDocument::url_from(input)?;
        if let Some(id) = editing {
            if !self.subscriptions.iter().any(|feed| feed.id() == id) {
                return Err(WatchError::message("这份订阅已被移除。"));
            }
        }
        if self
            .subscriptions
            .iter()
            .any(|feed| feed.record.url == url && Some(feed.id()) != editing)
        {
            return Err(WatchError::message(
                "此链接已经订阅，可在「管理订阅」中更改关联的 UP 主。",
            ));
        }
        Ok(url)
    }

    fn commit(&mut self, next: Vec<ScheduleSubscription>) -> Result<()> {
        if let Some(error) = &self.storage_error {
            return Err(WatchError::message(error.clone()));
        }
        let records: Vec<SubscriptionRecord> =
            next.iter().map(|feed| feed.record.clone()).collect();
        let bytes = serde_json::to_vec(&records)?;
        atomic_write(&self.file, &bytes)?;
        self.subscriptions = next;
        self.revision += 1;
        Ok(())
    }

    /// Fetch already happened; insert or replace one subscription.
    pub fn upsert(&mut self, record: SubscriptionRecord, document: ScheduleDocument) -> Result<()> {
        if self
            .subscriptions
            .iter()
            .any(|feed| feed.record.url == record.url && feed.id() != record.id)
        {
            return Err(WatchError::message(
                "此链接已经订阅，可在「管理订阅」中更改关联的 UP 主。",
            ));
        }
        let id = record.id;
        let mut next = self.subscriptions.clone();
        match next.iter().position(|feed| feed.id() == id) {
            Some(index) => next[index] = ScheduleSubscription { record, document },
            None => next.push(ScheduleSubscription { record, document }),
        }
        self.commit(next)?;
        self.errors.remove(&id);
        Ok(())
    }

    /// Change only the associated channel without refetching the calendar.
    pub fn update_channel(&mut self, id: Uuid, channel_id: Option<i64>) -> Result<()> {
        let mut next = self.subscriptions.clone();
        let index = next
            .iter()
            .position(|feed| feed.id() == id)
            .ok_or_else(|| WatchError::message("这份订阅已被移除。"))?;
        next[index].record.channel_id = channel_id;
        self.commit(next)
    }

    pub fn remove(&mut self, id: Uuid) -> Result<()> {
        let next: Vec<ScheduleSubscription> = self
            .subscriptions
            .iter()
            .filter(|feed| feed.id() != id)
            .cloned()
            .collect();
        self.commit(next)?;
        self.errors.remove(&id);
        Ok(())
    }

    /// Replace the cached calendar text after a successful fetch.
    pub fn apply_refresh(&mut self, id: Uuid, text: String, updated: Timestamp) -> Result<()> {
        let document = ScheduleDocument::parse(&text)?;
        self.apply_document(id, document, updated)
    }

    pub fn apply_document(
        &mut self,
        id: Uuid,
        document: ScheduleDocument,
        updated: Timestamp,
    ) -> Result<()> {
        let mut next = self.subscriptions.clone();
        let index = next
            .iter()
            .position(|feed| feed.id() == id)
            .ok_or_else(|| WatchError::message("这份订阅已被移除。"))?;
        next[index].record.text = document.text.clone();
        next[index].record.updated = updated;
        next[index].document = document;
        self.commit(next)?;
        self.errors.remove(&id);
        Ok(())
    }

    /// Refresh every subscription that belongs to `channel_id` (or all of them
    /// when it is `None`), mirroring `ScheduleStore.refresh(channelID:)` on
    /// macOS. A successful fetch replaces the cached text and its timestamp; a
    /// failure keeps the cached calendar and records the error for that
    /// subscription.
    pub fn refresh_with<F>(&mut self, channel_id: Option<i64>, mut fetch: F)
    where
        F: FnMut(&str) -> Result<ScheduleDocument>,
    {
        let snapshot: Vec<(Uuid, String, Timestamp)> = self
            .subscriptions
            .iter()
            .filter(|feed| channel_id.is_none() || feed.record.channel_id == channel_id)
            .map(|feed| (feed.id(), feed.record.url.clone(), feed.record.updated))
            .collect();
        for (id, url, updated) in snapshot {
            let result = fetch(&url);
            // Ignore a subscription that was removed or refreshed while the
            // request was in flight.
            let still_current = self
                .subscriptions
                .iter()
                .any(|feed| feed.id() == id && feed.record.updated == updated);
            if !still_current {
                continue;
            }
            match result {
                Ok(document) => {
                    if let Err(error) = self.apply_refresh(id, document.text, Timestamp::now()) {
                        self.set_error(id, Some(error.to_string()));
                    }
                }
                Err(error) => self.set_error(id, Some(error.to_string())),
            }
        }
    }

    pub fn set_error(&mut self, id: Uuid, error: Option<String>) {
        match error {
            Some(message) => {
                self.errors.insert(id, message);
            }
            None => {
                self.errors.remove(&id);
            }
        }
    }

    pub fn error(&self, id: Uuid) -> Option<&str> {
        self.errors.get(&id).map(String::as_str)
    }

    pub fn visible_feeds(&self) -> Vec<ScheduleSubscription> {
        self.subscriptions
            .iter()
            .filter(|feed| self.visible(feed))
            .cloned()
            .collect()
    }

    pub fn entries(
        &self,
        feeds: &[ScheduleSubscription],
        week: &Week,
        channels: &[Channel],
    ) -> Vec<TimelineEntry> {
        timeline_entries(feeds, week, channels)
    }
}

/// A small helper used by the UI and tests to build a record after a fetch.
pub fn make_record(
    id: Uuid,
    url: String,
    channel_id: Option<i64>,
    document: &ScheduleDocument,
    updated: Timestamp,
) -> SubscriptionRecord {
    SubscriptionRecord {
        id,
        url,
        channel_id,
        updated,
        text: document.text.clone(),
    }
}

/// Events from one feed, useful for previews and tests.
pub fn feed_occurrences(feed: &ScheduleSubscription, week: &Week) -> Vec<Occurrence> {
    expand(&feed.document.calendar.events, week)
}
