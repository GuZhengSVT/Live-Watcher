//! Ported from the macOS suite: macos/Tests/StationTests.swift.
//!
//! The Swift suite builds rooms with a tiny factory; the Rust port keeps the
//! same shape so the assertions below line up one by one with the macOS tests.

use std::collections::{BTreeMap, BTreeSet, HashMap, HashSet};

use livewatcher_core::{
    Appearance, AppearanceMode, AppearancePalette, CategoryRules, Channel, FollowTarget,
    Preferences, Room, RoomRoute, Station, Timestamp, WidgetLivePage,
};

/// Swift: Date(timeIntervalSinceReferenceDate: 1000).
const TIME: Timestamp = Timestamp(1000.0);

fn room(status: i32) -> Room {
    room_started(status, 0)
}

fn room_started(status: i32, started: i64) -> Room {
    room_with(status, started, 9, None)
}

fn room_with(status: i32, started: i64, category: i32, subgroup: Option<i32>) -> Room {
    Room {
        uid: 7,
        room_id: 42,
        name: "测试".to_owned(),
        title: "直播标题".to_owned(),
        status,
        started,
        category_id: category,
        category: "虚拟主播".to_owned(),
        subcategory: "虚拟日常".to_owned(),
        face: None,
        signature: None,
        keyframe: None,
        cover: None,
        subcategory_id: subgroup,
        online_rank_count: None,
    }
}

fn rooms(entries: &[(i64, Room)]) -> HashMap<i64, Room> {
    entries.iter().cloned().collect()
}

fn requested(ids: &[i64]) -> HashSet<i64> {
    ids.iter().copied().collect()
}

fn station(channels: Vec<Channel>) -> Station {
    Station {
        channels,
        ..Station::default()
    }
}

#[test]
fn follow_input_and_room_routing() {
    assert_eq!(FollowTarget::parse(" 007\n").unwrap(), FollowTarget::Uid(7));
    assert_eq!(
        FollowTarget::parse("https://space.bilibili.com/7/dynamic?x=2").unwrap(),
        FollowTarget::Uid(7)
    );
    assert_eq!(
        FollowTarget::parse("live.bilibili.com/6?from=abc#here").unwrap(),
        FollowTarget::Room(6)
    );
    for input in [
        "0",
        "-1",
        "",
        "a",
        "https://www.example.com/7",
        "https://live.bilibili.com/0",
    ] {
        assert!(
            FollowTarget::parse(input).is_err(),
            "expected {input:?} to be rejected"
        );
    }
    assert_eq!(
        RoomRoute::destination(&room(1).widget_url()),
        Some(room(1).web_url())
    );
    assert_eq!(RoomRoute::destination("livewatcher://room/0"), None);
}

#[test]
fn dynamic_url_uses_creator_uid() {
    assert_eq!(
        room(0).dynamic_url(),
        "https://space.bilibili.com/7/dynamic"
    );
}

#[test]
fn baseline_and_distinct_broadcasts() {
    let preferences = Preferences::default();
    let mut channel = Channel::new(room_started(1, 100), TIME);
    assert!(!channel.update(room_started(1, 100), TIME, &preferences));
    assert!(channel.update(room_started(1, 110), TIME, &preferences));
    assert!(!channel.update(room(2), TIME, &preferences));
    assert!(channel.update(room_started(1, 120), TIME, &preferences));
    assert!(!channel.update(room_started(1, 0), TIME, &preferences));
}

#[test]
fn category_global_and_channel_filters_keep_live_status() {
    let cases: [(bool, bool, Option<BTreeSet<i32>>, bool); 6] = [
        (true, true, None, true),
        (true, true, Some([9].into_iter().collect()), true),
        (true, true, Some([5].into_iter().collect()), false),
        (true, true, Some(BTreeSet::new()), false),
        (false, true, None, false),
        (true, false, None, false),
    ];
    for (global, local, categories, expected) in cases {
        let mut channel = Channel::new(room(0), TIME);
        channel.alerts = local;
        let mut prefs = Preferences::default();
        prefs.alerts = global;
        prefs.categories = categories;
        assert_eq!(
            channel.update(room_started(1, 100), TIME, &prefs),
            expected,
            "global={global} local={local}"
        );
        assert!(channel.room.is_live());
    }
}

#[test]
fn category_rules_apply_child_before_parent_and_reset_on_parent_change() {
    let mut rules = CategoryRules::default();
    assert!(rules.allows(9, Some(100)));
    rules.set_group(9, false);
    rules.set_subgroup(100, 9, true);
    rules.set_subgroup(100, 5, false);
    assert!(!rules.allows(9, None));
    assert!(rules.allows(9, Some(100)));
    assert!(!rules.allows(9, Some(101)));
    assert!(!rules.allows(5, Some(100)));
    assert!(rules.allows(5, Some(101)));
    rules.set_group(9, false);
    assert!(!rules.allows(9, Some(100)));
    assert!(!rules.allows(5, Some(100)));
    rules.set_subgroup(100, 5, true);
    assert!(rules.allows(5, Some(100)));
    assert!(!rules.subgroups.contains_key(&5));
}

#[test]
fn category_override_replaces_global_rules_but_not_alert_switches() {
    let mut global_rules = CategoryRules::default();
    global_rules.set_subgroup(100, 9, false);
    let local_rules = CategoryRules {
        default_allowed: false,
        groups: BTreeMap::new(),
        subgroups: BTreeMap::from([(9, BTreeMap::from([(100, true)]))]),
    };
    type Case = (bool, bool, Option<CategoryRules>, Option<i32>, bool);
    let cases: [Case; 7] = [
        (true, true, None, Some(100), false),
        (true, true, None, Some(101), true),
        (true, true, Some(local_rules.clone()), Some(100), true),
        (true, true, Some(local_rules.clone()), Some(101), false),
        (true, true, Some(local_rules.clone()), None, false),
        (false, true, Some(local_rules.clone()), Some(100), false),
        (true, false, Some(local_rules), Some(100), false),
    ];
    for (global, local, override_rules, subgroup, expected) in cases {
        let mut prefs = Preferences::default();
        prefs.alerts = global;
        prefs.set_effective_rules(global_rules.clone());
        let mut channel = Channel::new(room(0), TIME);
        channel.alerts = local;
        channel.category_rules = override_rules;
        assert_eq!(
            channel.update(room_with(1, 100, 9, subgroup), TIME, &prefs),
            expected,
            "global={global} local={local} subgroup={subgroup:?}"
        );
        assert!(channel.room.is_live());
    }
}

const LEGACY_STATION: &str = r#"{
  "channels": [{"room": {"uid": 7, "room_id": 42, "uname": "测试", "title": "", "live_status": 0,
    "live_time": 0, "area_v2_parent_id": 9, "area_v2_parent_name": "虚拟主播", "area_v2_name": "虚拟日常"},
    "alerts": true, "checked": 1000, "unavailable": false}],
  "preferences": {"interval": 120, "alerts": true, "sound": false, "categories": [9]},
  "lastCheck": 1000
}"#;

#[test]
fn legacy_station_json_and_settings_round_trip() {
    let mut state: Station = serde_json::from_str(LEGACY_STATION).expect("legacy station decodes");
    assert_eq!(state.preferences.appearance, Appearance::default());
    assert_eq!(state.preferences.interval, 120);
    assert!(!state.preferences.sound);
    assert_eq!(state.last_check, Some(TIME));
    assert_eq!(state.channels[0].room.display_title(), "测试的直播间");
    assert!(state.channels[0].category_rules.is_none());
    assert!(state.channels[0].room.signature.is_none());
    assert!(state.channels[0].room.keyframe.is_none());
    assert!(state.channels[0].room.cover.is_none());
    assert!(state.channels[0].room.subcategory_id.is_none());
    assert!(state.channels[0].room.online_rank_count.is_none());
    assert!(state.preferences.effective_rules().allows(9, Some(100)));
    assert!(!state.preferences.effective_rules().allows(5, None));

    let empty: Station = serde_json::from_str(&LEGACY_STATION.replace("[9]", "[]"))
        .expect("empty whitelist decodes");
    assert!(!empty.preferences.effective_rules().allows(9, None));

    let unrestricted = LEGACY_STATION.replace(", \"categories\": [9]", "");
    let unrestricted: Station = serde_json::from_str(&unrestricted).expect("without whitelist");
    assert!(unrestricted.preferences.effective_rules().allows(5, None));

    let mut rules = state.preferences.effective_rules();
    rules.set_subgroup(100, 9, false);
    state.preferences.set_effective_rules(rules);
    assert!(state.preferences.categories.is_none());
    state.preferences.appearance = Appearance {
        font_size: 18.0,
        mode: AppearanceMode::Dark,
        palette: AppearancePalette::Winter,
    };
    state.channels[0].category_rules = Some(CategoryRules {
        default_allowed: false,
        groups: BTreeMap::new(),
        subgroups: BTreeMap::from([(9, BTreeMap::from([(100, true)]))]),
    });
    state.channels[0].room.signature = Some("简介".to_owned());
    state.channels[0].room.cover = Some("https://example.com/cover.jpg".to_owned());
    state.channels[0].room.subcategory_id = Some(100);

    let encoded = serde_json::to_string(&state).expect("station encodes");
    let restored: Station = serde_json::from_str(&encoded).expect("station decodes");
    assert_eq!(restored, state);
    assert!(!restored.preferences.effective_rules().allows(9, Some(100)));
    assert!(restored.preferences.effective_rules().allows(9, Some(101)));
}

#[test]
fn refresh_keeps_profile_but_never_carries_an_old_frame_forward() {
    let mut previous = room_started(1, 100);
    previous.name = "  昵称  ".to_owned();
    previous.face = Some("https://example.com/avatar.jpg".to_owned());
    previous.signature = Some("简介".to_owned());
    previous.keyframe = Some("https://example.com/frame.jpg".to_owned());
    let mut state = station(vec![Channel::new(previous.clone(), TIME)]);

    let mut same_session = room_started(1, 100);
    same_session.name = " \n".to_owned();
    same_session.face = Some("\n".to_owned());
    same_session.signature = Some(" ".to_owned());
    assert_eq!(same_session.display_name(), "UID 7");
    assert!(state
        .merge(
            &rooms(&[(7, same_session.clone())]),
            &requested(&[7]),
            TIME,
            TIME
        )
        .is_empty());
    let mut expected = previous.clone();
    expected.keyframe = None;
    assert_eq!(state.channels[0].room, expected);

    same_session.keyframe = Some("https://example.com/new-frame.jpg".to_owned());
    assert!(state
        .merge(
            &rooms(&[(7, same_session.clone())]),
            &requested(&[7]),
            TIME,
            TIME
        )
        .is_empty());
    assert_eq!(state.channels[0].room.keyframe, same_session.keyframe);

    let mut new_session = room_started(1, 110);
    new_session.name = String::new();
    let events = state.merge(
        &rooms(&[(7, new_session.clone())]),
        &requested(&[7]),
        TIME,
        TIME,
    );
    assert_eq!(events, vec![state.channels[0].room.clone()]);
    let first = events.first().expect("one event");
    assert_eq!(first.display_name(), "昵称");
    assert_eq!(first.face, previous.face);
    assert_eq!(first.signature, previous.signature);
    assert!(first.keyframe.is_none());
    assert!(state
        .merge(&rooms(&[(7, new_session)]), &requested(&[7]), TIME, TIME)
        .is_empty());
}

#[test]
fn refresh_distinguishes_known_empty_signature_from_unknown() {
    let mut channel = Channel::new(room(0), TIME);
    let mut no_signature = room(0);
    no_signature.signature = Some(String::new());
    assert!(!channel.update(no_signature, TIME, &Preferences::default()));
    assert_eq!(channel.room.signature, Some(String::new()));
    assert!(!channel.update(room(0), TIME, &Preferences::default()));
    assert_eq!(channel.room.signature, Some(String::new()));
}

#[test]
fn failed_observation_and_recovery() {
    let mut state = station(vec![Channel::new(room_started(1, 100), TIME)]);
    let empty: HashMap<i64, Room> = HashMap::new();
    assert!(state.merge(&empty, &requested(&[7]), TIME, TIME).is_empty());
    assert!(state.live().is_empty());
    assert!(state.channels[0].unavailable);
    assert!(state
        .merge(
            &rooms(&[(7, room_started(1, 100))]),
            &requested(&[7]),
            TIME,
            TIME
        )
        .is_empty());
    assert!(!state.channels[0].unavailable);
    assert_eq!(state.live().len(), 1);
}

#[test]
fn missed_start_during_outage_and_stale_batch() {
    let mut state = station(vec![Channel::new(room(0), TIME)]);
    let empty: HashMap<i64, Room> = HashMap::new();
    state.merge(&empty, &requested(&[7]), TIME, TIME);
    let later = Timestamp(TIME.0 + 10.0);
    assert_eq!(
        state
            .merge(
                &rooms(&[(7, room_started(1, 5))]),
                &requested(&[7]),
                TIME,
                later
            )
            .len(),
        1
    );
    assert!(state
        .merge(&rooms(&[(7, room(0))]), &requested(&[7]), TIME, later)
        .is_empty());
    assert!(state.channels[0].room.is_live());
    let restored: Station = serde_json::from_str(&serde_json::to_string(&state).unwrap()).unwrap();
    assert_eq!(restored, state);
}

#[test]
fn online_rank_count_is_optional_and_never_carries_forward() {
    let mut initial = room_started(1, 100);
    initial.online_rank_count = Some(12_345);
    let mut channel = Channel::new(initial, TIME);
    let restored: Channel =
        serde_json::from_str(&serde_json::to_string(&channel).unwrap()).unwrap();
    assert_eq!(restored.room.online_rank_count, Some(12_345));
    assert!(!channel.update(room_started(1, 100), TIME, &Preferences::default()));
    assert!(channel.room.online_rank_count.is_none());
    assert_eq!(
        Room::online_rank_label(channel.room.online_rank_count),
        "同接 —"
    );

    let mut zero = room_started(1, 100);
    zero.online_rank_count = Some(0);
    assert!(!channel.update(zero, TIME, &Preferences::default()));
    assert_eq!(channel.room.online_rank_count, Some(0));
    assert_eq!(
        Room::online_rank_label(channel.room.online_rank_count),
        "同接 0"
    );

    let mut replay = room(2);
    replay.online_rank_count = Some(99);
    assert!(!channel.update(replay, TIME, &Preferences::default()));
    assert!(channel.room.online_rank_count.is_none());
}

fn widget_channel(id: i64) -> Channel {
    widget_channel_with(id, 1, false)
}

fn widget_channel_with(id: i64, status: i32, unavailable: bool) -> Channel {
    let room = Room {
        uid: id,
        room_id: id,
        name: format!("UP {id}"),
        title: "直播标题".to_owned(),
        status,
        started: id,
        category_id: 9,
        category: "虚拟主播".to_owned(),
        subcategory: "虚拟日常".to_owned(),
        face: None,
        signature: None,
        keyframe: None,
        cover: None,
        subcategory_id: None,
        online_rank_count: None,
    };
    let mut channel = Channel::new(room, TIME);
    channel.unavailable = unavailable;
    channel
}

fn ids(channels: &[Channel]) -> Vec<i64> {
    channels.iter().map(|channel| channel.id()).collect()
}

#[test]
fn widget_page_uses_live_channels_in_station_order() {
    let station = station(vec![
        widget_channel(1),
        widget_channel_with(4, 2, false),
        widget_channel(6),
        widget_channel_with(9, 1, true),
        widget_channel_with(8, 0, false),
    ]);
    let page = WidgetLivePage::new(station.live(), 2, 0);
    assert_eq!(ids(&page.channels), vec![6, 1]);
    assert_eq!(page.live_count, 2);
    assert_eq!(page.page_count, 1);
}

#[test]
fn widget_page_slices_each_size() {
    let live = station((1..=11).map(widget_channel).collect()).live();
    let cases: [(usize, usize, Vec<i64>); 3] = [
        (1, 11, vec![10]),
        (2, 6, vec![9, 8]),
        (5, 3, vec![6, 5, 4, 3, 2]),
    ];
    for (size, count, expected) in cases {
        let page = WidgetLivePage::new(live.clone(), size, 1);
        assert_eq!(page.index, 1);
        assert_eq!(page.page_count, count);
        assert_eq!(page.live_count, 11);
        assert_eq!(ids(&page.channels), expected, "page size {size}");
    }
}

#[test]
fn widget_page_clamps_when_live_count_shrinks() {
    let live = vec![widget_channel(3), widget_channel(2), widget_channel(1)];
    let last_page = WidgetLivePage::new(live.clone(), 2, i64::MAX);
    assert_eq!(last_page.index, 1);
    assert_eq!(ids(&last_page.channels), vec![1]);
    let first_page = WidgetLivePage::new(live, 2, i64::MIN);
    assert_eq!(first_page.index, 0);
    assert_eq!(ids(&first_page.channels), vec![3, 2]);
    let empty = WidgetLivePage::new(Vec::new(), 2, 1);
    assert_eq!(empty.index, 0);
    assert_eq!(empty.page_count, 0);
    assert_eq!(empty.live_count, 0);
    assert!(empty.channels.is_empty());
}

#[test]
fn channel_and_room_presentation_helpers() {
    let mut r = room_started(1, 1000);
    r.signature = Some("   个性签名  \n ".to_owned());
    r.online_rank_count = Some(1234);

    let mut ch = Channel::new(r.clone(), TIME);
    assert!(ch.is_live_now());
    assert_eq!(ch.status_text(), "直播中");
    assert_eq!(ch.clean_signature(), Some("个性签名"));
    assert_eq!(ch.tile_caption(), "个性签名");

    ch.unavailable = true;
    assert!(!ch.is_live_now());
    assert_eq!(ch.status_text(), "暂未获取状态");
    assert_eq!(ch.tile_caption(), "暂未获取状态");

    let mut rotating = Channel::new(room(2), TIME);
    assert_eq!(rotating.tile_caption(), "轮播中");
    rotating.room.signature = Some("   ".to_owned());
    assert_eq!(rotating.clean_signature(), None);

    let mut offline = Channel::new(room(0), TIME);
    offline.room.signature = Some("".to_owned());
    assert_eq!(offline.tile_caption(), "未开播");

    assert_eq!(r.live_duration(1000), Some("刚刚开播".to_owned()));
    assert_eq!(r.live_duration(1045), Some("刚刚开播".to_owned()));
    assert_eq!(r.live_duration(1060), Some("已播 1 分钟".to_owned()));
    assert_eq!(r.live_duration(1000 + 45 * 60), Some("已播 45 分钟".to_owned()));
    assert_eq!(r.live_duration(1000 + 3600), Some("已播 1 小时".to_owned()));
    assert_eq!(r.live_duration(1000 + 3600 + 17 * 60), Some("已播 1 小时 17 分".to_owned()));
    assert_eq!(r.live_duration(999), None);
    assert_eq!(r.live_duration(1000 + 7 * 86_400), None);
    assert_eq!(room_started(1, 0).live_duration(2000), None);
    assert_eq!(room_started(0, 1000).live_duration(2000), None);

    assert_eq!(
        r.live_meta(false, 1000 + 14 * 60),
        Some("虚拟日常 · 已播 14 分钟".to_owned())
    );
    assert_eq!(
        r.live_meta(true, 1000 + 14 * 60),
        Some("虚拟日常 · 同接 1,234 · 已播 14 分钟".to_owned())
    );

    let mut fallback = r.clone();
    fallback.subcategory.clear();
    assert_eq!(
        fallback.live_meta(false, 500),
        Some("虚拟主播".to_owned())
    );
    fallback.category.clear();
    assert_eq!(fallback.live_meta(false, 500), None);
}
