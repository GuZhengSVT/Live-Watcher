use livewatcher_core::backup::{ConfigurationBackup, Scope};
use livewatcher_core::{AppearancePalette, ScheduleStore, Station, Timestamp};
use serde_json::{json, Value};
use uuid::Uuid;

const BACKUP: &str = r#"{
  "format": "live-watcher-configuration",
  "version": 1,
  "followed": [{"uid": 7, "roomID": 24, "name": "主播"}],
  "channelReminders": [{"uid": 7, "alerts": true}, {"uid": 9, "alerts": false}],
  "detection": {"interval": 90, "alerts": true, "sound": false, "categoryRules": {
    "defaultAllowed": true, "groups": {"5": false}, "subgroups": {"5": {"10": true}}
  }},
  "appearance": {"fontSize": 18, "mode": "dark", "palette": "winter"},
  "schedules": [{
    "url": "https://example.com/week.ics", "channelID": 7, "updated": 800000000,
    "text": "BEGIN:VCALENDAR\nX-WR-CALNAME:我的周表\nEND:VCALENDAR", "showsOnTimeline": false
  }]
}"#;

#[test]
fn macos_backup_round_trips_and_initial_observation_stays_silent() {
    let backup = ConfigurationBackup::read(BACKUP.as_bytes()).unwrap();
    assert_eq!(backup.scopes(), Scope::ALL.into_iter().collect());
    let (mut station, skipped) = backup
        .merge_station(&Station::default(), Timestamp(42.0))
        .unwrap();
    assert_eq!(skipped, 1);
    assert_eq!(station.preferences.interval, 90);
    assert!(station.preferences.allows(5, Some(10), None));
    assert!(!station.preferences.allows(5, None, None));
    assert_eq!(
        station.preferences.appearance.palette,
        AppearancePalette::Winter
    );
    assert!(station.channels[0].unavailable);

    let exported = ConfigurationBackup::from_station(
        &station,
        backup.schedules().map(<[_]>::to_vec),
        &backup.scopes(),
    );
    let exported = serde_json::to_value(exported).unwrap();
    let mut original: Value = serde_json::from_str(BACKUP).unwrap();
    // Swift can encode whole-valued Doubles as JSON integers.
    original["appearance"]["fontSize"] = json!(18.0);
    original["schedules"][0]["updated"] = json!(800000000.0);
    for scope in ["followed", "detection", "appearance", "schedules"] {
        assert_eq!(exported[scope], original[scope]);
    }
    assert_eq!(
        exported["channelReminders"][0],
        original["channelReminders"][0]
    );

    let bytes = serde_json::to_vec(&station).unwrap();
    station = serde_json::from_slice(&bytes).unwrap();
    let channel = &mut station.channels[0];
    let mut live = channel.room.clone();
    live.status = 1;
    live.started = 1;
    assert!(!channel.update(live.clone(), Timestamp(43.0), &station.preferences));
    assert!(!channel.unavailable);
    live.started = 2;
    assert!(channel.update(live, Timestamp(44.0), &station.preferences));

    let (merged_again, _) = backup.merge_station(&station, Timestamp(50.0)).unwrap();
    assert_eq!(merged_again, station);
}

#[test]
fn validates_selected_sections_before_persistence() {
    let mut data: Value = serde_json::from_str(BACKUP).unwrap();
    data["detection"]["interval"] = json!(1);
    let backup = ConfigurationBackup::read(&serde_json::to_vec(&data).unwrap()).unwrap();
    assert!(backup
        .merge_station(&Station::default(), Timestamp(1.0))
        .is_err());
    let only_appearance = backup.selecting(&[Scope::Appearance].into_iter().collect());
    let (station, _) = only_appearance
        .merge_station(&Station::default(), Timestamp(1.0))
        .unwrap();
    assert_eq!(station.preferences.interval, 60);
    assert_eq!(station.preferences.appearance.font_size, 18.0);
    assert!(station.channels.is_empty());
    data["version"] = json!(2);
    assert!(ConfigurationBackup::read(&serde_json::to_vec(&data).unwrap()).is_err());
}

#[test]
fn schedule_import_keeps_newer_cache_and_persists_visibility() {
    let dir = std::env::temp_dir().join(format!("live-watcher-backup-{}", Uuid::new_v4()));
    let file = dir.join("schedules.json");
    let hidden = dir.join("timeline-hidden.json");
    let mut store = ScheduleStore::open(&file, &hidden);
    let backup = ConfigurationBackup::read(BACKUP.as_bytes()).unwrap();
    let entries = backup.schedules().unwrap();
    assert!(store
        .prepare_configuration_import(&[entries[0].clone(), entries[0].clone()])
        .is_err());
    assert!(!file.exists());

    let prepared = store.prepare_configuration_import(entries).unwrap();
    store.import_configuration(prepared).unwrap();
    let id = store.subscriptions[0].id();
    assert!(!store.visible(&store.subscriptions[0]));
    let newer = entries[0].text.replace("我的周表", "已更新的周表");
    store
        .apply_refresh(id, newer.clone(), Timestamp(800000100.0))
        .unwrap();
    let prepared = store.prepare_configuration_import(entries).unwrap();
    store.import_configuration(prepared).unwrap();
    let reopened = ScheduleStore::open(file, hidden);
    assert_eq!(reopened.subscriptions.len(), 1);
    assert_eq!(reopened.subscriptions[0].id(), id);
    let exported = reopened.configuration_schedules().unwrap();
    assert_eq!(exported[0].text, newer);
    assert_eq!(exported[0].channel_id, Some(7));
    assert!(!exported[0].shows_on_timeline);
    std::fs::remove_dir_all(dir).unwrap();
}
