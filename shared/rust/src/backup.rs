//! Version 1 of the configuration bundle shared with the macOS app.

use std::collections::HashSet;

use serde::{Deserialize, Serialize};

use crate::{
    Appearance, CategoryRules, Channel, Preferences, Result, Room, Station, Timestamp, WatchError,
};

const FORMAT: &str = "live-watcher-configuration";
const VERSION: u32 = 1;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Scope {
    Followed,
    ChannelReminders,
    Detection,
    Appearance,
    Schedules,
}

impl Scope {
    pub const ALL: [Self; 5] = [
        Self::Followed,
        Self::ChannelReminders,
        Self::Detection,
        Self::Appearance,
        Self::Schedules,
    ];

    pub fn label(self) -> &'static str {
        match self {
            Self::Followed => "关注的主播",
            Self::ChannelReminders => "主播单独提醒",
            Self::Detection => "全局检测与提醒",
            Self::Appearance => "软件外观",
            Self::Schedules => "周表订阅与时间线显示",
        }
    }
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Schedule {
    pub url: String,
    #[serde(rename = "channelID", skip_serializing_if = "Option::is_none")]
    pub channel_id: Option<i64>,
    pub updated: Timestamp,
    pub text: String,
    pub shows_on_timeline: bool,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
struct Followed {
    uid: i64,
    #[serde(rename = "roomID")]
    room_id: i64,
    name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    face: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    signature: Option<String>,
}

impl Followed {
    fn new(room: &Room) -> Self {
        Self {
            uid: room.uid,
            room_id: room.room_id,
            name: room.name.clone(),
            face: room.face.clone(),
            signature: room.signature.clone(),
        }
    }

    fn channel(&self, now: Timestamp) -> Channel {
        let room = Room {
            uid: self.uid,
            room_id: self.room_id,
            name: self.name.clone(),
            face: self.face.clone(),
            signature: self.signature.clone(),
            title: String::new(),
            status: 0,
            started: 0,
            category_id: 0,
            category: String::new(),
            subcategory: String::new(),
            keyframe: None,
            cover: None,
            subcategory_id: None,
            online_rank_count: None,
        };
        let mut channel = Channel::new(room, now);
        channel.unavailable = true;
        channel.awaiting_first_check = Some(true);
        channel
    }
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct ChannelReminder {
    uid: i64,
    alerts: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    category_rules: Option<CategoryRules>,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct Detection {
    interval: i32,
    alerts: bool,
    sound: bool,
    category_rules: CategoryRules,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ConfigurationBackup {
    format: String,
    version: u32,
    #[serde(skip_serializing_if = "Option::is_none")]
    followed: Option<Vec<Followed>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    channel_reminders: Option<Vec<ChannelReminder>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    detection: Option<Detection>,
    #[serde(skip_serializing_if = "Option::is_none")]
    appearance: Option<Appearance>,
    #[serde(skip_serializing_if = "Option::is_none")]
    schedules: Option<Vec<Schedule>>,
}

impl ConfigurationBackup {
    pub fn from_station(
        station: &Station,
        schedules: Option<Vec<Schedule>>,
        scopes: &HashSet<Scope>,
    ) -> Self {
        let preferences = &station.preferences;
        Self {
            format: FORMAT.into(),
            version: VERSION,
            followed: scopes.contains(&Scope::Followed).then(|| {
                station
                    .channels
                    .iter()
                    .map(|channel| Followed::new(&channel.room))
                    .collect()
            }),
            channel_reminders: scopes.contains(&Scope::ChannelReminders).then(|| {
                station
                    .channels
                    .iter()
                    .map(|channel| ChannelReminder {
                        uid: channel.id(),
                        alerts: channel.alerts,
                        category_rules: channel.category_rules.clone(),
                    })
                    .collect()
            }),
            detection: scopes.contains(&Scope::Detection).then(|| Detection {
                interval: preferences.interval,
                alerts: preferences.alerts,
                sound: preferences.sound,
                category_rules: preferences.effective_rules(),
            }),
            appearance: scopes
                .contains(&Scope::Appearance)
                .then_some(preferences.appearance),
            schedules,
        }
    }

    pub fn read(data: &[u8]) -> Result<Self> {
        let invalid =
            || WatchError::message("无法读取 Live Watcher 配置文件，文件格式不正确或内容已损坏。");
        let backup: Self = serde_json::from_slice(data).map_err(|_| invalid())?;
        if backup.format != FORMAT {
            return Err(invalid());
        }
        if backup.version != VERSION {
            return Err(WatchError::message(
                "此版本的 Live Watcher 无法导入该配置文件。",
            ));
        }
        if backup.scopes().is_empty() {
            return Err(WatchError::message("配置文件中没有可导入的项目。"));
        }
        Ok(backup)
    }

    pub fn scopes(&self) -> HashSet<Scope> {
        [
            (Scope::Followed, self.followed.is_some()),
            (Scope::ChannelReminders, self.channel_reminders.is_some()),
            (Scope::Detection, self.detection.is_some()),
            (Scope::Appearance, self.appearance.is_some()),
            (Scope::Schedules, self.schedules.is_some()),
        ]
        .into_iter()
        .filter_map(|(scope, present)| present.then_some(scope))
        .collect()
    }

    pub fn selecting(mut self, scopes: &HashSet<Scope>) -> Self {
        if !scopes.contains(&Scope::Followed) {
            self.followed = None;
        }
        if !scopes.contains(&Scope::ChannelReminders) {
            self.channel_reminders = None;
        }
        if !scopes.contains(&Scope::Detection) {
            self.detection = None;
        }
        if !scopes.contains(&Scope::Appearance) {
            self.appearance = None;
        }
        if !scopes.contains(&Scope::Schedules) {
            self.schedules = None;
        }
        self
    }

    pub fn has_station_data(&self) -> bool {
        self.followed.is_some()
            || self.channel_reminders.is_some()
            || self.detection.is_some()
            || self.appearance.is_some()
    }

    pub fn schedules(&self) -> Option<&[Schedule]> {
        self.schedules.as_deref()
    }

    fn sync_uids(&self) -> Result<HashSet<i64>> {
        if self.scopes().len() != Scope::ALL.len() {
            return Err(WatchError::message("同步需要包含全部五项的完整配置。"));
        }
        let ids: HashSet<_> = self.followed.iter().flatten().map(|f| f.uid).collect();
        let reminders: HashSet<_> = self
            .channel_reminders
            .iter()
            .flatten()
            .map(|r| r.uid)
            .collect();
        if ids != reminders {
            return Err(WatchError::message("关注列表和单独提醒不匹配。"));
        }
        Ok(ids)
    }

    /// Profile data, live ordering and refreshed calendar text are not user edits.
    pub fn sync_identity(&self) -> Result<Vec<u8>> {
        self.sync_uids()?;
        let mut reminders: Vec<_> = self.channel_reminders.iter().flatten().collect();
        reminders.sort_by_key(|r| r.uid);
        let mut feeds: Vec<_> = self
            .schedules
            .iter()
            .flatten()
            .map(|s| (&s.url, s.channel_id, s.shows_on_timeline))
            .collect();
        feeds.sort_unstable();
        Ok(serde_json::to_vec(&(
            &self.detection,
            &self.appearance,
            reminders,
            feeds,
        ))?)
    }

    /// Mirror removals while retaining observations and first-check protection.
    pub fn sync_station(&self, station: &Station, now: Timestamp) -> Result<Station> {
        let ids = self.sync_uids()?;
        let (mut next, _) = self.merge_station(station, now)?;
        next.channels.retain(|channel| ids.contains(&channel.id()));
        Ok(next)
    }

    pub fn merge_station(&self, station: &Station, now: Timestamp) -> Result<(Station, usize)> {
        let mut next = station.clone();
        if let Some(followed) = &self.followed {
            let mut seen = HashSet::new();
            if followed
                .iter()
                .any(|item| item.uid <= 0 || item.room_id <= 0 || !seen.insert(item.uid))
            {
                return Err(WatchError::message("关注列表包含无效或重复的主播。"));
            }
            let existing: HashSet<_> = next.channels.iter().map(Channel::id).collect();
            next.channels.extend(
                followed
                    .iter()
                    .filter(|item| !existing.contains(&item.uid))
                    .map(|item| item.channel(now)),
            );
        }
        let mut skipped = 0;
        if let Some(reminders) = &self.channel_reminders {
            let mut by_uid = std::collections::HashMap::new();
            for reminder in reminders {
                if reminder.uid <= 0 || by_uid.insert(reminder.uid, reminder).is_some() {
                    return Err(WatchError::message("单独提醒包含无效或重复的主播。"));
                }
            }
            for channel in &mut next.channels {
                if let Some(reminder) = by_uid.remove(&channel.id()) {
                    channel.alerts = reminder.alerts;
                    channel.category_rules = reminder.category_rules.clone();
                }
            }
            skipped = by_uid.len();
        }
        if let Some(detection) = &self.detection {
            if !Preferences::INTERVAL_RANGE.contains(&detection.interval) {
                return Err(WatchError::message(
                    "配置文件中的检测间隔必须在 15–3600 秒之间。",
                ));
            }
            next.preferences.interval = detection.interval;
            next.preferences.alerts = detection.alerts;
            next.preferences.sound = detection.sound;
            next.preferences
                .set_effective_rules(detection.category_rules.clone());
        }
        if let Some(appearance) = self.appearance {
            if !(12.0..=22.0).contains(&appearance.font_size) {
                return Err(WatchError::message(
                    "配置文件中的字号必须在 12–22 pt 之间。",
                ));
            }
            next.preferences.appearance = appearance;
        }
        Ok((next, skipped))
    }
}
