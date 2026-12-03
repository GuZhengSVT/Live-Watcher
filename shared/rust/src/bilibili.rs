//! Client for the public Bilibili live endpoints used by Live Watcher.
//!
//! Only unauthenticated, read-only endpoints are used: no cookies and no
//! account login. Every request identifies itself with the same User-Agent and
//! Referer as the macOS app.

use std::collections::HashMap;
use std::time::Duration;

use futures_util::stream::{self, StreamExt};
use serde::de::{self, Deserializer};
use serde::Deserialize;
use serde_json::Value;

use crate::model::{FollowTarget, Room};
use crate::{Result, WatchError};

const DEFAULT_HOST: &str = "api.live.bilibili.com";
const WEB_HOST: &str = "api.bilibili.com";
const DEFAULT_TIMEOUT: Duration = Duration::from_secs(15);
const SHORT_TIMEOUT: Duration = Duration::from_secs(4);

#[derive(Clone, Debug, Deserialize, PartialEq, Eq)]
pub struct LiveSubarea {
    #[serde(deserialize_with = "area_id")]
    pub id: i32,
    pub name: String,
}

#[derive(Clone, Debug, Deserialize, PartialEq, Eq)]
pub struct LiveArea {
    #[serde(deserialize_with = "area_id")]
    pub id: i32,
    pub name: String,
    #[serde(rename = "list", default)]
    pub children: Vec<LiveSubarea>,
}

impl LiveArea {
    pub fn defaults() -> Vec<Self> {
        vec![
            Self {
                id: 2,
                name: "网游".into(),
                children: vec![],
            },
            Self {
                id: 3,
                name: "手游".into(),
                children: vec![],
            },
            Self {
                id: 6,
                name: "单机游戏".into(),
                children: vec![],
            },
            Self {
                id: 1,
                name: "娱乐".into(),
                children: vec![],
            },
            Self {
                id: 5,
                name: "电台".into(),
                children: vec![],
            },
            Self {
                id: 9,
                name: "虚拟主播".into(),
                children: vec![],
            },
            Self {
                id: 14,
                name: "聊天室".into(),
                children: vec![],
            },
            Self {
                id: 10,
                name: "生活".into(),
                children: vec![],
            },
            Self {
                id: 11,
                name: "知识".into(),
                children: vec![],
            },
            Self {
                id: 13,
                name: "赛事".into(),
                children: vec![],
            },
            Self {
                id: 15,
                name: "互动玩法".into(),
                children: vec![],
            },
            Self {
                id: 16,
                name: "购物".into(),
                children: vec![],
            },
        ]
    }
}

#[derive(Deserialize)]
#[serde(untagged)]
enum AreaIdValue {
    Number(i64),
    Text(String),
}

fn area_id<'de, D: Deserializer<'de>>(deserializer: D) -> std::result::Result<i32, D::Error> {
    match AreaIdValue::deserialize(deserializer)? {
        AreaIdValue::Number(value) => {
            i32::try_from(value).map_err(|_| de::Error::custom("Invalid live area ID"))
        }
        AreaIdValue::Text(text) => text
            .parse::<i32>()
            .map_err(|_| de::Error::custom("Invalid live area ID")),
    }
}

/// Integers that the API sometimes returns as strings.
fn flexible_i64<'de, D: Deserializer<'de>>(deserializer: D) -> std::result::Result<i64, D::Error> {
    #[derive(Deserialize)]
    #[serde(untagged)]
    enum Number {
        Integer(i64),
        Float(f64),
        Text(String),
    }
    match Number::deserialize(deserializer)? {
        Number::Integer(value) => Ok(value),
        Number::Float(value) => Ok(value as i64),
        Number::Text(text) => text
            .trim()
            .parse::<i64>()
            .map_err(|_| de::Error::custom("expected an integer")),
    }
}

fn flexible_i32<'de, D: Deserializer<'de>>(deserializer: D) -> std::result::Result<i32, D::Error> {
    let value = flexible_i64(deserializer)?;
    i32::try_from(value).map_err(|_| de::Error::custom("integer out of range"))
}

fn nonblank(text: Option<&str>) -> Option<String> {
    text.map(str::trim)
        .filter(|value| !value.is_empty())
        .map(str::to_owned)
}

#[derive(Clone)]
pub struct Bilibili {
    client: reqwest::Client,
}

impl Default for Bilibili {
    fn default() -> Self {
        Self::new()
    }
}

impl Bilibili {
    pub fn new() -> Self {
        let mut headers = reqwest::header::HeaderMap::new();
        headers.insert(
            reqwest::header::USER_AGENT,
            reqwest::header::HeaderValue::from_static("LiveWatcher/1.0"),
        );
        headers.insert(
            reqwest::header::REFERER,
            reqwest::header::HeaderValue::from_static("https://live.bilibili.com/"),
        );
        headers.insert(
            reqwest::header::ACCEPT,
            reqwest::header::HeaderValue::from_static("application/json"),
        );
        let client = reqwest::Client::builder()
            .default_headers(headers)
            .build()
            .unwrap_or_default();
        Self { client }
    }

    async fn get_value(
        &self,
        path: &str,
        query: &[(&str, String)],
        host: &str,
        timeout: Duration,
    ) -> Result<Value> {
        let url = format!("https://{host}{path}");
        let response = self
            .client
            .get(url)
            .query(query)
            .timeout(timeout)
            .send()
            .await?;
        let status = response.status();
        if status != reqwest::StatusCode::OK {
            return Err(WatchError::message(format!(
                "B 站请求失败（HTTP {}）。",
                status.as_u16()
            )));
        }
        let bytes = response.bytes().await?;
        let root: Value = serde_json::from_slice(&bytes)
            .map_err(|_| WatchError::message("B 站返回了无法解析的数据。"))?;
        let code = root.get("code").and_then(Value::as_i64).unwrap_or(-1);
        if code != 0 {
            let reason = root
                .get("message")
                .and_then(Value::as_str)
                .or_else(|| root.get("msg").and_then(Value::as_str))
                .filter(|text| !text.is_empty())
                .unwrap_or("稍后再试");
            return Err(WatchError::message(format!("B 站返回 {code} · {reason}")));
        }
        Ok(root.get("data").cloned().unwrap_or(Value::Null))
    }

    async fn get<T: for<'de> Deserialize<'de>>(
        &self,
        path: &str,
        query: &[(&str, String)],
        host: &str,
        timeout: Duration,
    ) -> Result<T> {
        let value = self.get_value(path, query, host, timeout).await?;
        serde_json::from_value(value)
            .map_err(|error| WatchError::message(format!("B 站返回的数据格式异常：{error}")))
    }

    /// Batch lookup of live status for up to about 40 UIDs per request.
    pub async fn rooms(&self, uids: &[i64]) -> Result<HashMap<i64, Room>> {
        if uids.is_empty() {
            return Ok(HashMap::new());
        }
        let query: Vec<(&str, String)> =
            uids.iter().map(|uid| ("uids[]", uid.to_string())).collect();
        let value = self
            .get_value(
                "/room/v1/Room/get_status_info_by_uids",
                &query,
                DEFAULT_HOST,
                DEFAULT_TIMEOUT,
            )
            .await?;
        Self::parse_rooms(value)
    }

    fn parse_rooms(value: Value) -> Result<HashMap<i64, Room>> {
        match value {
            Value::Array(items) if items.is_empty() => Ok(HashMap::new()),
            Value::Object(entries) => {
                let mut rooms = HashMap::new();
                for (key, item) in entries {
                    let batch: BatchRoom = serde_json::from_value(item).map_err(|error| {
                        WatchError::message(format!("B 站返回的直播间数据格式异常：{error}"))
                    })?;
                    if key.parse::<i64>().ok() == Some(batch.uid) && batch.room_id > 0 {
                        rooms.insert(batch.uid, batch.into_room());
                    }
                }
                Ok(rooms)
            }
            _ => Err(WatchError::message("B 站返回的直播间数据格式异常。")),
        }
    }

    /// The public "房间观众" count, not popularity or lifetime views.
    pub async fn online_rank_count(&self, room: &Room) -> Option<i32> {
        if !room.is_live() {
            return None;
        }
        #[derive(Deserialize)]
        struct OnlineRank {
            #[serde(default)]
            count: Option<i32>,
        }
        let query = [
            ("room_id", room.room_id.to_string()),
            ("ruid", room.uid.to_string()),
            ("page", "1".to_string()),
            ("page_size", "1".to_string()),
            ("type", "online_rank".to_string()),
            ("switch", "contribution_rank".to_string()),
            ("platform", "web".to_string()),
            ("web_location", "444.8".to_string()),
        ];
        let value = self
            .get_value(
                "/xlive/general-interface/v1/rank/queryContributionRank",
                &query,
                DEFAULT_HOST,
                SHORT_TIMEOUT,
            )
            .await
            .ok()?;
        let rank: OnlineRank = serde_json::from_value(value).ok()?;
        rank.count.filter(|count| *count >= 0)
    }

    /// Fills in profiles, live artwork and audience counts, four rooms at a
    /// time, mirroring the macOS app's task group.
    pub async fn enrich(
        &self,
        rooms: HashMap<i64, Room>,
        previous: &HashMap<i64, Room>,
    ) -> HashMap<i64, Room> {
        let mut result: HashMap<i64, Room> = rooms
            .into_iter()
            .map(|(uid, mut room)| {
                let old = previous.get(&uid);
                if nonblank(Some(room.name.as_str())).is_none() {
                    room.name = old
                        .and_then(|old| nonblank(Some(old.name.as_str())))
                        .unwrap_or_default();
                }
                if nonblank(room.face.as_deref()).is_none() {
                    room.face = old.and_then(|old| old.face.clone());
                }
                if nonblank(room.signature.as_deref()).is_none() {
                    room.signature = old.and_then(|old| old.signature.clone()).or(room.signature);
                }
                // Never carry a cached frame into this refresh: the batch owns
                // the detection state.
                room.keyframe = if room.is_live() {
                    nonblank(room.keyframe.as_deref())
                } else {
                    None
                };
                (uid, room)
            })
            .collect();

        let pending: Vec<Room> = result
            .values()
            .filter(|room| room.is_live() || Self::needs_profile(room))
            .cloned()
            .collect();
        let api = self.clone();
        let enriched: Vec<Room> = stream::iter(pending)
            .map(|room| {
                let api = api.clone();
                async move { api.enrich_room(room).await }
            })
            .buffer_unordered(4)
            .collect()
            .await;
        for room in enriched {
            result.insert(room.uid, room);
        }
        result
    }

    fn needs_profile(room: &Room) -> bool {
        room.name.trim().is_empty() || room.face.is_none() || room.signature.is_none()
    }

    async fn live_detail(&self, room: &Room) -> Option<RoomDetail> {
        if !room.is_live() {
            return None;
        }
        self.get(
            "/room/v1/Room/get_info",
            &[("room_id", room.room_id.to_string())],
            DEFAULT_HOST,
            SHORT_TIMEOUT,
        )
        .await
        .ok()
    }

    async fn enrich_room(&self, base: Room) -> Room {
        let mut room = base.clone();
        let (detail, audience) =
            tokio::join!(self.live_detail(&base), self.online_rank_count(&base));
        if Self::needs_profile(&room) {
            let card: Option<UserCard> = self
                .get(
                    "/x/web-interface/card",
                    &[("mid", room.uid.to_string())],
                    WEB_HOST,
                    SHORT_TIMEOUT,
                )
                .await
                .ok();
            if let Some(profile) = card.map(|card| card.card) {
                if profile.mid == room.uid.to_string() {
                    if let Some(name) = nonblank(profile.name.as_deref()) {
                        room.name = name;
                    }
                    room.face = nonblank(profile.face.as_deref()).or(room.face);
                    // A present but empty sign is a known absence, not a
                    // lookup failure.
                    if let Some(sign) = profile.sign {
                        if room.signature.is_none() {
                            room.signature = Some(sign.trim().to_owned());
                        }
                    }
                }
            }
            if room.name.trim().is_empty() || room.face.is_none() {
                let anchor: Option<RoomAnchor> = self
                    .get(
                        "/live_user/v1/UserInfo/get_anchor_in_room",
                        &[("roomid", room.room_id.to_string())],
                        DEFAULT_HOST,
                        SHORT_TIMEOUT,
                    )
                    .await
                    .ok();
                if let Some(profile) = anchor.map(|anchor| anchor.info) {
                    if profile.uid == room.uid {
                        if room.name.trim().is_empty() {
                            room.name = nonblank(profile.uname.as_deref()).unwrap_or_default();
                        }
                        room.face = room.face.or_else(|| nonblank(profile.face.as_deref()));
                    }
                }
            }
        }
        if let Some(detail) = detail {
            if detail.uid == room.uid && detail.room_id == room.room_id && detail.live_status == 1 {
                room.keyframe = nonblank(detail.keyframe.as_deref()).or(room.keyframe);
                room.cover = nonblank(detail.user_cover.as_deref()).or(room.cover);
                if room.subcategory_id.is_none() {
                    if let Some(area) = detail.area_id.filter(|id| *id > 0) {
                        room.subcategory_id = Some(area);
                    }
                }
            }
        }
        room.online_rank_count = audience;
        room
    }

    pub async fn resolve(&self, target: FollowTarget) -> Result<Room> {
        let uid = match target {
            FollowTarget::Uid(id) => id,
            FollowTarget::Room(id) => {
                #[derive(Deserialize)]
                struct Owner {
                    #[serde(deserialize_with = "flexible_i64")]
                    uid: i64,
                }
                let owner: Owner = self
                    .get(
                        "/room/v1/Room/room_init",
                        &[("id", id.to_string())],
                        DEFAULT_HOST,
                        DEFAULT_TIMEOUT,
                    )
                    .await?;
                owner.uid
            }
        };
        let mut rooms = self.rooms(&[uid]).await?;
        let room = rooms.remove(&uid).ok_or_else(|| {
            WatchError::message("找不到此 UP 主的直播间。请检查 UID，或粘贴直播间链接。")
        })?;
        let previous = HashMap::from([(uid, room.clone())]);
        let mut enriched = self
            .enrich(HashMap::from([(uid, room.clone())]), &previous)
            .await;
        Ok(enriched.remove(&uid).unwrap_or(room))
    }

    pub async fn areas(&self) -> Result<Vec<LiveArea>> {
        let data: Vec<Value> = self
            .get("/room/v1/Area/getList", &[], DEFAULT_HOST, DEFAULT_TIMEOUT)
            .await?;
        let mut areas = Vec::with_capacity(data.len());
        for item in data {
            let area: LiveArea = serde_json::from_value(item).map_err(|error| {
                WatchError::message(format!("B 站返回的分区数据格式异常：{error}"))
            })?;
            areas.push(area);
        }
        Ok(areas)
    }
}

#[derive(Debug, Deserialize)]
struct BatchRoom {
    #[serde(deserialize_with = "flexible_i64")]
    uid: i64,
    #[serde(deserialize_with = "flexible_i64")]
    room_id: i64,
    #[serde(default)]
    uname: Option<String>,
    #[serde(default)]
    face: Option<String>,
    #[serde(default)]
    title: String,
    #[serde(deserialize_with = "flexible_i32", default)]
    live_status: i32,
    #[serde(deserialize_with = "flexible_i64", default)]
    live_time: i64,
    #[serde(deserialize_with = "flexible_i32", default)]
    area_v2_parent_id: i32,
    #[serde(default)]
    area_v2_parent_name: String,
    #[serde(default)]
    area_v2_name: String,
    #[serde(default)]
    #[serde(deserialize_with = "optional_flexible_i32")]
    area_v2_id: Option<i32>,
    #[serde(default)]
    keyframe: Option<String>,
    #[serde(default)]
    cover_from_user: Option<String>,
}

fn optional_flexible_i32<'de, D: Deserializer<'de>>(
    deserializer: D,
) -> std::result::Result<Option<i32>, D::Error> {
    let value = Option::<Value>::deserialize(deserializer)?;
    match value {
        None | Some(Value::Null) => Ok(None),
        Some(Value::Number(number)) => Ok(number.as_i64().map(|value| value as i32)),
        Some(Value::String(text)) => Ok(text.trim().parse::<i32>().ok()),
        Some(_) => Ok(None),
    }
}

impl BatchRoom {
    fn into_room(self) -> Room {
        let live = self.live_status == 1;
        Room {
            uid: self.uid,
            room_id: self.room_id,
            name: nonblank(self.uname.as_deref()).unwrap_or_default(),
            title: self.title,
            status: self.live_status,
            started: self.live_time,
            category_id: self.area_v2_parent_id,
            category: self.area_v2_parent_name,
            subcategory: self.area_v2_name,
            face: nonblank(self.face.as_deref()),
            signature: None,
            keyframe: if live {
                nonblank(self.keyframe.as_deref())
            } else {
                None
            },
            cover: nonblank(self.cover_from_user.as_deref()),
            subcategory_id: self.area_v2_id.filter(|id| *id > 0),
            online_rank_count: None,
        }
    }
}

#[derive(Debug, Deserialize)]
struct RoomDetail {
    #[serde(deserialize_with = "flexible_i64")]
    uid: i64,
    #[serde(deserialize_with = "flexible_i64")]
    room_id: i64,
    #[serde(deserialize_with = "flexible_i32")]
    live_status: i32,
    #[serde(default)]
    area_id: Option<i32>,
    #[serde(default)]
    keyframe: Option<String>,
    #[serde(default)]
    user_cover: Option<String>,
}

#[derive(Debug, Deserialize)]
struct UserCard {
    card: UserProfile,
}

#[derive(Debug, Deserialize)]
struct UserProfile {
    mid: String,
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    face: Option<String>,
    #[serde(default)]
    sign: Option<String>,
}

#[derive(Debug, Deserialize)]
struct RoomAnchor {
    info: AnchorProfile,
}

#[derive(Debug, Deserialize)]
struct AnchorProfile {
    #[serde(deserialize_with = "flexible_i64")]
    uid: i64,
    #[serde(default)]
    uname: Option<String>,
    #[serde(default)]
    face: Option<String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decodes_batch_room_map() {
        let json = serde_json::json!({
            "7": {
                "uid": 7,
                "room_id": 42,
                "uname": "测试",
                "title": "直播标题",
                "live_status": 1,
                "live_time": 100,
                "area_v2_parent_id": 9,
                "area_v2_parent_name": "虚拟主播",
                "area_v2_name": "虚拟日常",
                "area_v2_id": 100,
                "keyframe": "https://example.com/frame.jpg",
                "cover_from_user": " ",
                "face": "https://example.com/face.jpg"
            },
            "8": {
                "uid": 8,
                "room_id": 0,
                "uname": null,
                "title": "",
                "live_status": 0,
                "live_time": 0,
                "area_v2_parent_id": 2,
                "area_v2_parent_name": "网游",
                "area_v2_name": "英雄联盟"
            }
        });
        let rooms = Bilibili::parse_rooms(json).expect("valid rooms");
        assert_eq!(rooms.len(), 1);
        let room = rooms.get(&7).expect("room 7");
        assert_eq!(room.name, "测试");
        assert_eq!(room.status, 1);
        assert_eq!(room.subcategory_id, Some(100));
        assert_eq!(
            room.keyframe.as_deref(),
            Some("https://example.com/frame.jpg")
        );
        assert_eq!(room.cover, None);
    }

    #[test]
    fn decodes_empty_batch_room_array() {
        let rooms = Bilibili::parse_rooms(serde_json::json!([])).expect("empty");
        assert!(rooms.is_empty());
    }

    #[test]
    fn decodes_area_ids_that_are_strings_or_numbers() {
        let json = serde_json::json!([
            {"id": 9, "name": "虚拟主播", "list": [{"id": "100", "name": "虚拟日常"}]},
            {"id": "2", "name": "网游", "list": []}
        ]);
        let areas: Vec<LiveArea> = serde_json::from_value(json).expect("areas");
        assert_eq!(areas[0].id, 9);
        assert_eq!(areas[0].children[0].id, 100);
        assert_eq!(areas[1].id, 2);
    }

    #[test]
    fn requires_matching_uid_key_and_valid_room_id() {
        let json = serde_json::json!({
            "7": {"uid": 8, "room_id": 42, "title": "", "live_status": 0, "live_time": 0,
                  "area_v2_parent_id": 9, "area_v2_parent_name": "", "area_v2_name": ""}
        });
        assert!(Bilibili::parse_rooms(json).expect("decodes").is_empty());
    }

    #[test]
    fn defaults_match_the_mac_app() {
        let areas = LiveArea::defaults();
        assert_eq!(areas.len(), 12);
        assert!(areas
            .iter()
            .any(|area| area.id == 9 && area.name == "虚拟主播"));
    }
}
