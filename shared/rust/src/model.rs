//! Domain model ported from macos/Shared/Station.swift.
//!
//! The on-disk JSON keeps the same shape as the macOS app (snake_case room
//! fields, camelCase settings, Swift reference-date timestamps) so an existing
//! station file can be read by the Rust build as well.

use std::cmp::Ordering;
use std::collections::{BTreeMap, BTreeSet, HashMap, HashSet};
use std::fmt;

use chrono::{DateTime, Local, TimeZone, Utc};
use serde::de::{self, Visitor};
use serde::{Deserialize, Deserializer, Serialize, Serializer};

use crate::{Result, WatchError};

/// Seconds between the Unix epoch and Apple's reference date (2001-01-01Z).
pub const SWIFT_REFERENCE_UNIX: f64 = 978_307_200.0;

/// A point in time stored the way Foundation's default Date coding stores it:
/// seconds since 2001-01-01T00:00:00Z.
#[derive(Copy, Clone, Debug, PartialEq, PartialOrd)]
pub struct Timestamp(pub f64);

impl Default for Timestamp {
    fn default() -> Self {
        Self(0.0)
    }
}

impl Timestamp {
    pub fn now() -> Self {
        Self(Utc::now().timestamp_micros() as f64 / 1_000_000.0 - SWIFT_REFERENCE_UNIX)
    }

    pub fn from_unix(seconds: f64) -> Self {
        Self(seconds - SWIFT_REFERENCE_UNIX)
    }

    pub fn unix(self) -> f64 {
        self.0 + SWIFT_REFERENCE_UNIX
    }

    pub fn is_zero(self) -> bool {
        self.0 == 0.0
    }

    pub fn to_utc(self) -> DateTime<Utc> {
        let micros = (self.unix() * 1_000_000.0).round() as i64;
        Utc.timestamp_micros(micros)
            .single()
            .unwrap_or_else(Utc::now)
    }

    pub fn to_local(self) -> DateTime<Local> {
        self.to_utc().with_timezone(&Local)
    }

    /// Seconds elapsed since this timestamp (negative for future values).
    pub fn elapsed(self) -> f64 {
        Utc::now().timestamp_micros() as f64 / 1_000_000.0 - self.unix()
    }
}

impl From<DateTime<Utc>> for Timestamp {
    fn from(value: DateTime<Utc>) -> Self {
        Self(value.timestamp_micros() as f64 / 1_000_000.0 - SWIFT_REFERENCE_UNIX)
    }
}

impl fmt::Display for Timestamp {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}", self.to_local().format("%Y-%m-%d %H:%M:%S"))
    }
}

impl Serialize for Timestamp {
    fn serialize<S: Serializer>(&self, serializer: S) -> std::result::Result<S::Ok, S::Error> {
        serializer.serialize_f64(self.0)
    }
}

impl<'de> Deserialize<'de> for Timestamp {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> std::result::Result<Self, D::Error> {
        struct SecondsVisitor;
        impl Visitor<'_> for SecondsVisitor {
            type Value = Timestamp;

            fn expecting(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
                f.write_str("seconds since the Apple reference date")
            }

            fn visit_f64<E: de::Error>(self, value: f64) -> std::result::Result<Self::Value, E> {
                Ok(Timestamp(value))
            }

            fn visit_i64<E: de::Error>(self, value: i64) -> std::result::Result<Self::Value, E> {
                Ok(Timestamp(value as f64))
            }

            fn visit_u64<E: de::Error>(self, value: u64) -> std::result::Result<Self::Value, E> {
                Ok(Timestamp(value as f64))
            }
        }
        deserializer.deserialize_any(SecondsVisitor)
    }
}

fn default_true() -> bool {
    true
}

fn default_font_size() -> f64 {
    14.0
}

fn nonblank_owned(text: &str) -> Option<String> {
    let trimmed = text.trim();
    (!trimmed.is_empty()).then(|| trimmed.to_owned())
}

/// Locale-independent approximation of localizedStandardCompare: case
/// insensitive, with digit runs compared by numeric value.
pub fn natural_cmp(left: &str, right: &str) -> Ordering {
    let a: Vec<char> = left.to_lowercase().chars().collect();
    let b: Vec<char> = right.to_lowercase().chars().collect();
    let (mut i, mut j) = (0usize, 0usize);
    while i < a.len() && j < b.len() {
        if a[i].is_ascii_digit() && b[j].is_ascii_digit() {
            let a_start = i;
            let b_start = j;
            while i < a.len() && a[i].is_ascii_digit() {
                i += 1;
            }
            while j < b.len() && b[j].is_ascii_digit() {
                j += 1;
            }
            let a_digits: String = a[a_start..i].iter().collect();
            let b_digits: String = b[b_start..j].iter().collect();
            let a_trim = a_digits.trim_start_matches('0');
            let b_trim = b_digits.trim_start_matches('0');
            let a_key = if a_trim.is_empty() { "0" } else { a_trim };
            let b_key = if b_trim.is_empty() { "0" } else { b_trim };
            let ordering = a_key.len().cmp(&b_key.len()).then_with(|| a_key.cmp(b_key));
            if ordering != Ordering::Equal {
                return ordering;
            }
            continue;
        }
        let ordering = a[i].cmp(&b[j]);
        if ordering != Ordering::Equal {
            return ordering;
        }
        i += 1;
        j += 1;
    }
    a.len().cmp(&b.len())
}

/// A Bilibili live room, as stored in the station file.
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct Room {
    pub uid: i64,
    #[serde(rename = "room_id")]
    pub room_id: i64,
    #[serde(rename = "uname", default)]
    pub name: String,
    #[serde(default)]
    pub title: String,
    #[serde(rename = "live_status", default)]
    pub status: i32,
    #[serde(rename = "live_time", default)]
    pub started: i64,
    #[serde(rename = "area_v2_parent_id", default)]
    pub category_id: i32,
    #[serde(rename = "area_v2_parent_name", default)]
    pub category: String,
    #[serde(rename = "area_v2_name", default)]
    pub subcategory: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub face: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub signature: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub keyframe: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub cover: Option<String>,
    #[serde(
        rename = "area_v2_id",
        default,
        skip_serializing_if = "Option::is_none"
    )]
    pub subcategory_id: Option<i32>,
    #[serde(
        rename = "onlineRankCount",
        alias = "online_rank_count",
        skip_serializing_if = "Option::is_none"
    )]
    pub online_rank_count: Option<i32>,
}

impl Room {
    pub fn id(&self) -> i64 {
        self.uid
    }

    pub fn is_live(&self) -> bool {
        self.status == 1
    }

    pub fn status_label(&self) -> &'static str {
        match self.status {
            0 => "未开播",
            1 => "直播中",
            2 => "轮播中",
            _ => "状态未知",
        }
    }

    pub fn display_name(&self) -> String {
        let trimmed = self.name.trim();
        if trimmed.is_empty() {
            format!("UID {}", self.uid)
        } else {
            trimmed.to_owned()
        }
    }

    pub fn display_title(&self) -> String {
        if self.title.is_empty() {
            format!("{}的直播间", self.display_name())
        } else {
            self.title.clone()
        }
    }

    pub fn online_rank_label(count: Option<i32>) -> String {
        match count {
            Some(value) => format!("同接 {}", format_count(value)),
            None => "同接 —".to_owned(),
        }
    }

    pub fn web_url(&self) -> String {
        format!("https://live.bilibili.com/{}", self.room_id)
    }

    pub fn dynamic_url(&self) -> String {
        format!("https://space.bilibili.com/{}/dynamic", self.uid)
    }

    pub fn widget_url(&self) -> String {
        format!("livewatcher://room/{}", self.room_id)
    }

    pub fn live_duration(&self, now_unix: i64) -> Option<String> {
        let seconds = now_unix - self.started;
        if !self.is_live() || self.started <= 0 || !(0..7 * 86_400).contains(&seconds) {
            return None;
        }
        let minutes = seconds / 60;
        if minutes < 1 {
            return Some("刚刚开播".to_owned());
        }
        if minutes < 60 {
            return Some(format!("已播 {minutes} 分钟"));
        }
        let hours = minutes / 60;
        let rest = minutes % 60;
        if rest == 0 {
            Some(format!("已播 {hours} 小时"))
        } else {
            Some(format!("已播 {hours} 小时 {rest} 分"))
        }
    }

    pub fn live_meta(&self, including_viewers: bool, now_unix: i64) -> Option<String> {
        let mut parts = Vec::new();
        if !self.subcategory.is_empty() {
            parts.push(self.subcategory.clone());
        } else if !self.category.is_empty() {
            parts.push(self.category.clone());
        }
        if including_viewers {
            parts.push(Self::online_rank_label(self.online_rank_count));
        }
        if let Some(duration) = self.live_duration(now_unix) {
            parts.push(duration);
        }
        (!parts.is_empty()).then(|| parts.join(" · "))
    }
}

fn format_count(value: i32) -> String {
    let negative = value < 0;
    let digits = value.unsigned_abs().to_string();
    let mut out = String::new();
    for (index, ch) in digits.chars().enumerate() {
        if index > 0 && (digits.len() - index).is_multiple_of(3) {
            out.push(',');
        }
        out.push(ch);
    }
    if negative {
        out.insert(0, '-');
    }
    out
}

/// A followed channel, including the per-channel alert overrides.
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct Channel {
    pub room: Room,
    #[serde(default = "default_true")]
    pub alerts: bool,
    #[serde(default)]
    pub checked: Timestamp,
    #[serde(default)]
    pub unavailable: bool,
    #[serde(
        rename = "categoryRules",
        default,
        skip_serializing_if = "Option::is_none"
    )]
    pub category_rules: Option<CategoryRules>,
    #[serde(rename = "awaitingFirstCheck", skip_serializing_if = "Option::is_none")]
    pub awaiting_first_check: Option<bool>,
}

impl Channel {
    pub fn new(room: Room, checked: Timestamp) -> Self {
        Self {
            room,
            alerts: true,
            checked,
            unavailable: false,
            category_rules: None,
            awaiting_first_check: None,
        }
    }

    pub fn id(&self) -> i64 {
        self.room.uid
    }

    pub fn is_live_now(&self) -> bool {
        !self.unavailable && self.room.is_live()
    }

    pub fn status_text(&self) -> &'static str {
        if self.unavailable {
            "暂未获取状态"
        } else {
            self.room.status_label()
        }
    }

    pub fn clean_signature(&self) -> Option<&str> {
        self.room
            .signature
            .as_deref()
            .map(str::trim)
            .filter(|value| !value.is_empty())
    }

    pub fn tile_caption(&self) -> &str {
        if self.unavailable {
            "暂未获取状态"
        } else if self.room.status == 2 {
            "轮播中"
        } else {
            self.clean_signature()
                .unwrap_or_else(|| self.room.status_label())
        }
    }

    /// Applies one observation. Returns true when a new broadcast started and
    /// the user wants a notification for it.
    pub fn update(&mut self, latest: Room, at: Timestamp, preferences: &Preferences) -> bool {
        let new_session = self.awaiting_first_check != Some(true)
            && latest.is_live()
            && (!self.room.is_live()
                || (latest.started > 0
                    && self.room.started > 0
                    && latest.started != self.room.started));
        let mut merged = latest.clone();
        if nonblank_owned(&latest.name).is_none() {
            merged.name = self.room.name.clone();
        }
        if nonblank_owned(latest.face.as_deref().unwrap_or("")).is_none() {
            merged.face = self.room.face.clone();
        }
        if nonblank_owned(latest.signature.as_deref().unwrap_or("")).is_none() {
            // An empty signature can mean "known to have none", not "unqueried".
            merged.signature = self.room.signature.clone().or(latest.signature.clone());
        }
        if !latest.is_live() || nonblank_owned(latest.keyframe.as_deref().unwrap_or("")).is_none() {
            merged.keyframe = None;
        }
        if !latest.is_live() {
            merged.online_rank_count = None;
        }
        self.room = merged;
        self.checked = at;
        self.unavailable = false;
        self.awaiting_first_check = None;
        new_session
            && self.alerts
            && preferences.allows(
                latest.category_id,
                latest.subcategory_id,
                self.category_rules.as_ref(),
            )
    }
}

/// Category filters. A subgroup entry overrides its parent group, and an
/// unspecified entry falls back to default_allowed.
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct CategoryRules {
    #[serde(rename = "defaultAllowed", default = "default_true")]
    pub default_allowed: bool,
    #[serde(default)]
    pub groups: BTreeMap<i32, bool>,
    #[serde(default)]
    pub subgroups: BTreeMap<i32, BTreeMap<i32, bool>>,
}

impl Default for CategoryRules {
    fn default() -> Self {
        Self {
            default_allowed: true,
            groups: BTreeMap::new(),
            subgroups: BTreeMap::new(),
        }
    }
}

impl CategoryRules {
    pub fn allows(&self, group: i32, subgroup: Option<i32>) -> bool {
        if let Some(subgroup) = subgroup {
            if let Some(allowed) = self
                .subgroups
                .get(&group)
                .and_then(|map| map.get(&subgroup))
            {
                return *allowed;
            }
        }
        *self.groups.get(&group).unwrap_or(&self.default_allowed)
    }

    pub fn set_group(&mut self, id: i32, allowed: bool) {
        self.groups.insert(id, allowed);
        self.subgroups.remove(&id);
    }

    pub fn set_subgroup(&mut self, id: i32, group: i32, allowed: bool) {
        if allowed == self.allows(group, None) {
            if let Some(map) = self.subgroups.get_mut(&group) {
                map.remove(&id);
            }
            if self
                .subgroups
                .get(&group)
                .map(|map| map.is_empty())
                .unwrap_or(false)
            {
                self.subgroups.remove(&group);
            }
        } else {
            self.subgroups.entry(group).or_default().insert(id, allowed);
        }
    }
}

#[derive(Clone, Copy, Debug, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum AppearanceMode {
    #[default]
    System,
    Light,
    Dark,
}

#[derive(Clone, Copy, Debug, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum AppearancePalette {
    #[default]
    Mint,
    White,
    Black,
    Claude,
    Winter,
}

impl AppearancePalette {
    pub const ALL: [Self; 5] = [
        Self::Mint,
        Self::White,
        Self::Black,
        Self::Claude,
        Self::Winter,
    ];

    pub fn label(self) -> &'static str {
        match self {
            Self::Mint => "奶绿",
            Self::White => "纯白",
            Self::Black => "纯黑",
            Self::Claude => "Claude",
            Self::Winter => "冬季",
        }
    }
}

impl AppearanceMode {
    pub const ALL: [Self; 3] = [Self::System, Self::Light, Self::Dark];

    pub fn label(self) -> &'static str {
        match self {
            Self::System => "跟随系统",
            Self::Light => "日间",
            Self::Dark => "黑暗",
        }
    }
}

#[derive(Clone, Copy, Debug, Serialize, Deserialize, PartialEq)]
pub struct Appearance {
    #[serde(rename = "fontSize", default = "default_font_size")]
    pub font_size: f64,
    #[serde(default)]
    pub mode: AppearanceMode,
    #[serde(default)]
    pub palette: AppearancePalette,
}

impl Default for Appearance {
    fn default() -> Self {
        Self {
            font_size: default_font_size(),
            mode: AppearanceMode::System,
            palette: AppearancePalette::Mint,
        }
    }
}

/// Detection and alert settings.
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct Preferences {
    #[serde(default = "default_interval")]
    pub interval: i32,
    #[serde(default = "default_true")]
    pub alerts: bool,
    #[serde(default = "default_true")]
    pub sound: bool,
    /// Legacy whitelist kept for compatibility with 0.1.x station files.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub categories: Option<BTreeSet<i32>>,
    #[serde(
        rename = "categoryRules",
        default,
        skip_serializing_if = "Option::is_none"
    )]
    category_rules: Option<CategoryRules>,
    #[serde(default)]
    pub appearance: Appearance,
}

fn default_interval() -> i32 {
    60
}

impl Default for Preferences {
    fn default() -> Self {
        Self {
            interval: 60,
            alerts: true,
            sound: true,
            categories: None,
            category_rules: None,
            appearance: Appearance::default(),
        }
    }
}

impl Preferences {
    pub const INTERVAL_RANGE: std::ops::RangeInclusive<i32> = 15..=3600;

    pub fn effective_rules(&self) -> CategoryRules {
        if let Some(rules) = &self.category_rules {
            return rules.clone();
        }
        match &self.categories {
            None => CategoryRules::default(),
            Some(categories) => CategoryRules {
                default_allowed: false,
                groups: categories.iter().map(|id| (*id, true)).collect(),
                subgroups: BTreeMap::new(),
            },
        }
    }

    pub fn set_effective_rules(&mut self, rules: CategoryRules) {
        self.category_rules = Some(rules);
        self.categories = None;
    }

    pub fn custom_rules(&self) -> Option<&CategoryRules> {
        self.category_rules.as_ref()
    }

    pub fn allows(
        &self,
        group: i32,
        subgroup: Option<i32>,
        overriding: Option<&CategoryRules>,
    ) -> bool {
        self.alerts
            && overriding
                .cloned()
                .unwrap_or_else(|| self.effective_rules())
                .allows(group, subgroup)
    }
}

/// Everything persisted between launches.
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Default)]
pub struct Station {
    #[serde(default)]
    pub channels: Vec<Channel>,
    #[serde(default)]
    pub preferences: Preferences,
    #[serde(rename = "lastCheck", default, skip_serializing_if = "Option::is_none")]
    pub last_check: Option<Timestamp>,
}

impl Station {
    pub fn ordered(&self) -> Vec<Channel> {
        let mut channels = self.channels.clone();
        channels.sort_by(|a, b| {
            let rank = |channel: &Channel| {
                if channel.unavailable {
                    2
                } else if channel.room.is_live() {
                    0
                } else {
                    1
                }
            };
            let (a_rank, b_rank) = (rank(a), rank(b));
            if a_rank != b_rank {
                return a_rank.cmp(&b_rank);
            }
            if a.room.is_live() && b.room.is_live() && a.room.started != b.room.started {
                return b.room.started.cmp(&a.room.started);
            }
            natural_cmp(&a.room.display_name(), &b.room.display_name())
        });
        channels
    }

    pub fn live(&self) -> Vec<Channel> {
        self.ordered()
            .into_iter()
            .filter(|channel| !channel.unavailable && channel.room.is_live())
            .collect()
    }

    /// Applies only the requested batch. A removed and re-added channel may
    /// have a newer observation, which checked <= since protects against.
    pub fn merge(
        &mut self,
        rooms: &HashMap<i64, Room>,
        requested: &HashSet<i64>,
        since: Timestamp,
        at: Timestamp,
    ) -> Vec<Room> {
        let mut events = Vec::new();
        let preferences = self.preferences.clone();
        for channel in self.channels.iter_mut() {
            if !requested.contains(&channel.id()) || channel.checked > since {
                continue;
            }
            match rooms.get(&channel.id()) {
                None => channel.unavailable = true,
                Some(room) => {
                    if channel.update(room.clone(), at, &preferences) {
                        events.push(channel.room.clone());
                    }
                }
            }
        }
        self.last_check = Some(at);
        events
    }
}

/// The accepted follow inputs: a raw UID or a Bilibili profile/room URL.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum FollowTarget {
    Uid(i64),
    Room(i64),
}

impl FollowTarget {
    pub fn parse(input: &str) -> Result<Self> {
        let text = input.trim();
        fn number(text: &str) -> Option<i64> {
            if text.is_empty() || !text.bytes().all(|byte| byte.is_ascii_digit()) {
                return None;
            }
            text.parse::<i64>().ok().filter(|value| *value > 0)
        }
        if let Some(id) = number(text) {
            return Ok(Self::Uid(id));
        }
        let candidate = if text.contains("://") {
            text.to_owned()
        } else {
            format!("https://{text}")
        };
        if let Ok(url) = url::Url::parse(&candidate) {
            let scheme = url.scheme().to_ascii_lowercase();
            if scheme == "http" || scheme == "https" {
                let first = url
                    .path_segments()
                    .and_then(|mut segments| segments.next())
                    .map(str::to_owned);
                if let Some(id) = first.as_deref().and_then(number) {
                    match url.host_str().map(str::to_ascii_lowercase).as_deref() {
                        Some("space.bilibili.com") => return Ok(Self::Uid(id)),
                        Some("live.bilibili.com") => return Ok(Self::Room(id)),
                        _ => {}
                    }
                }
            }
        }
        Err(WatchError::message(
            "请输入有效的 UID、B 站个人空间链接或直播间链接。",
        ))
    }
}

/// Resolves the livewatcher://room/<id> links used by desktop widgets.
pub struct RoomRoute;

impl RoomRoute {
    pub fn destination(url: &str) -> Option<String> {
        let url = url::Url::parse(url).ok()?;
        if url.scheme() != "livewatcher" || url.host_str() != Some("room") {
            return None;
        }
        let id: i64 = url.path().strip_prefix('/')?.parse().ok()?;
        if id <= 0 || url.path() != format!("/{id}") {
            return None;
        }
        Some(format!("https://live.bilibili.com/{id}"))
    }
}

/// One page of the desktop widget's live list.
#[derive(Clone, Debug, PartialEq)]
pub struct WidgetLivePage {
    pub channels: Vec<Channel>,
    pub live_count: usize,
    pub page_count: usize,
    pub index: usize,
}

impl WidgetLivePage {
    pub fn new(live: Vec<Channel>, page_size: usize, requested_index: i64) -> Self {
        let page_size = page_size.max(1);
        let live_count = live.len();
        let page_count = if live.is_empty() {
            0
        } else {
            (live_count - 1) / page_size + 1
        };
        let max_index = page_count.saturating_sub(1) as i64;
        let index = requested_index.clamp(0, max_index) as usize;
        let start = (index * page_size).min(live.len());
        let end = (start + page_size).min(live.len());
        Self {
            channels: live[start..end].to_vec(),
            live_count,
            page_count,
            index,
        }
    }
}
