//! Ported from the macOS suite: macos/Tests/ScheduleTests.swift.

use std::str::FromStr;

use chrono::{Datelike, Duration, NaiveDate, Timelike};
use chrono_tz::Tz;
use uuid::Uuid;

use livewatcher_core::schedule::timeline_entries;
use livewatcher_core::{
    ics, Result, ScheduleDocument, ScheduleStore, ScheduleSubscription, SubscriptionRecord,
    TimelineEntry, Timestamp, Week,
};

/// The LAPLACE feed from ScheduleTests.swift. The summary is folded over two
/// lines, so it unfolds to 游戏：影之刃2.
const FEED: &str = "BEGIN:VCALENDAR\nVERSION:2.0\nX-WR-CALNAME:LAPLACE\nBEGIN:VEVENT\nUID:stream\nSUMMARY:游戏：影之刃\n 2\nDTSTART:20261122T110000Z\nDURATION:PT4H\nEND:VEVENT\nEND:VCALENDAR";

fn shanghai() -> Tz {
    Tz::from_str("Asia/Shanghai").expect("Asia/Shanghai")
}

fn subscription(
    document: ScheduleDocument,
    url: &str,
    channel_id: Option<i64>,
) -> ScheduleSubscription {
    ScheduleSubscription {
        record: SubscriptionRecord {
            id: Uuid::new_v4(),
            url: url.to_owned(),
            channel_id,
            updated: Timestamp::now(),
            text: document.text.clone(),
        },
        document,
    }
}

fn titles(entries: &[TimelineEntry]) -> Vec<String> {
    entries
        .iter()
        .map(|entry| entry.occurrence.title.clone())
        .collect()
}

/// Mirrors ScheduleStore.save(input:channelID:editing:) from the macOS app.
fn save(
    store: &mut ScheduleStore,
    input: &str,
    channel_id: Option<i64>,
    editing: Option<Uuid>,
    text: &str,
) -> Result<()> {
    let url = store.validate(input, editing)?;
    if let Some(index) = store
        .subscriptions
        .iter()
        .position(|feed| Some(feed.id()) == editing && feed.record.url == url)
    {
        let id = store.subscriptions[index].id();
        return store.update_channel(id, channel_id);
    }
    let document = ScheduleDocument::parse(text)?;
    store.validate(input, editing)?;
    let record = SubscriptionRecord {
        id: editing.unwrap_or_else(Uuid::new_v4),
        url,
        channel_id,
        updated: Timestamp::now(),
        text: document.text.clone(),
    };
    store.upsert(record, document)
}

/// Mirrors ScheduleStore.refresh(channelID:) with a fixed fetch response.
fn refresh(store: &mut ScheduleStore, channel_id: Option<i64>, text: &str) {
    store.refresh_with(channel_id, |_| ScheduleDocument::parse(text));
}

#[test]
fn laplace_times_and_week_boundaries() {
    let tz = shanghai();
    let doc = ScheduleDocument::parse(&FEED.replace('\n', "\r\n")).expect("laplace feed");
    let event = doc.calendar.events.first().expect("one event");
    assert_eq!(event.title, "游戏：影之刃2");
    let start = event.start.resolve(tz).expect("start");
    let end = match event.end {
        Some(end) => end.resolve(tz).expect("end"),
        None => start + event.duration.unwrap_or_else(Duration::zero),
    };
    assert_eq!(start.with_timezone(&tz).hour(), 19);
    assert_eq!(end.with_timezone(&tz).hour(), 23);

    let week = Week::containing_utc(start, tz);
    assert_eq!(week.local_start().day(), 16);
    assert_eq!(week.end.with_timezone(&tz).day(), 23);

    let url = ScheduleDocument::url_from(" webcal://LAPLACE.live/schedule.ics\n").expect("webcal");
    assert_eq!(url, "https://laplace.live/schedule.ics");

    let title = event.title.clone();
    let sub = subscription(doc, &url, Some(42));
    assert_eq!(titles(&timeline_entries(&[sub], &week, &[])), vec![title]);

    assert!(ScheduleDocument::url_from("file:///private/test.ics").is_err());
    assert!(ScheduleDocument::parse("<html>not a calendar</html>").is_err());
    assert!(ScheduleDocument::parse(&FEED[..FEED.len() - 13]).is_err());
}

#[test]
fn recurring_all_day_and_cancelled_entries() {
    let doc = ScheduleDocument::parse(
        "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:weekly\nDTSTART;VALUE=DATE:20261102\nRRULE:FREQ=WEEKLY;COUNT=5\nEXDATE;VALUE=DATE:20261123\nSUMMARY:每周安排\nEND:VEVENT\nBEGIN:VEVENT\nUID:cancelled\nSTATUS:CANCELLED\nDTSTART:20261117T120000Z\nEND:VEVENT\nEND:VCALENDAR",
    )
    .expect("recurring feed");
    let tz = ics::system_timezone();
    let week = Week::containing(
        NaiveDate::from_ymd_opt(2026, 11, 17).expect("valid date"),
        tz,
    );
    let sub = subscription(doc, "https://example.com", None);
    let repeating = timeline_entries(std::slice::from_ref(&sub), &week, &[]);
    assert_eq!(repeating.len(), 1);
    assert!(repeating.first().expect("one entry").occurrence.all_day);
    let next = Week::containing_utc(week.end, tz);
    assert!(timeline_entries(&[sub], &next, &[]).is_empty());
}

#[test]
fn shared_timeline_keeps_each_recurring_streams_time_zone() {
    let ny = ScheduleDocument::parse(
        "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:same\nDTSTART;TZID=\"America/New_York\":20261025T200000\nRRULE:FREQ=WEEKLY;COUNT=3\nSUMMARY:纽约直播\nEND:VEVENT\nEND:VCALENDAR",
    )
    .expect("new york feed");
    let china_text = ny
        .text
        .replace("America/New_York", "Asia/Shanghai")
        .replace("纽约直播", "上海直播");
    let china = ScheduleDocument::parse(&china_text).expect("shanghai feed");
    let tz = shanghai();
    let week = Week::containing(
        NaiveDate::from_ymd_opt(2026, 11, 1).expect("valid date"),
        tz,
    );
    let feeds = vec![
        subscription(ny, "https://example.com", None),
        subscription(china, "https://example.com", None),
    ];
    let entries = timeline_entries(&feeds, &week, &[]);
    assert_eq!(titles(&entries), vec!["纽约直播", "上海直播"]);
    assert_eq!(entries[0].occurrence.start.with_timezone(&tz).hour(), 8);
    let next = Week::containing_utc(week.end, tz);
    let following = timeline_entries(&feeds, &next, &[])
        .into_iter()
        .next()
        .expect("following week");
    assert_eq!(following.occurrence.title, "纽约直播");
    assert_eq!(following.occurrence.start.with_timezone(&tz).hour(), 9);
}

#[test]
fn agenda_classifies_timed_and_instant_events_at_their_boundaries() {
    let doc = ScheduleDocument::parse(FEED).expect("laplace feed");
    let tz = ics::system_timezone();
    let start = doc.calendar.events[0].start.resolve(tz).expect("start");
    let week = Week::containing_utc(start, tz);
    let record = SubscriptionRecord {
        id: Uuid::new_v4(),
        url: "https://example.com".to_owned(),
        channel_id: Some(7),
        updated: Timestamp::now(),
        text: FEED.to_owned(),
    };
    let sub = ScheduleSubscription {
        record: record.clone(),
        document: doc,
    };
    let entry = timeline_entries(std::slice::from_ref(&sub), &week, &[])
        .into_iter()
        .next()
        .expect("entry");
    let end = entry.occurrence.end;
    assert!(!entry.has_ended(start));
    assert!(entry.is_ongoing(start));
    assert!(!entry.is_ongoing(end));
    assert!(entry.has_ended(end));

    let instant = ScheduleDocument::parse(&FEED.replace("DURATION:PT4H\n", "")).expect("instant");
    let point = timeline_entries(
        &[ScheduleSubscription {
            record,
            document: instant,
        }],
        &week,
        &[],
    )
    .into_iter()
    .next()
    .expect("point");
    assert!(!point.is_ongoing(start));
    assert!(!point.has_ended(start));
    assert!(point.has_ended(start + Duration::seconds(1)));
}

#[test]
fn timeline_selection_persists_by_channel_and_by_independent_feed() {
    let folder = std::env::temp_dir().join(format!("livewatcher-timeline-{}", Uuid::new_v4()));
    let file = folder.join("schedules.json");
    let hidden = folder.join("timeline-hidden.json");
    {
        let mut store = ScheduleStore::open(&file, &hidden);
        for (index, channel) in [Some(7_i64), Some(7), Some(8), None, None]
            .iter()
            .enumerate()
        {
            save(
                &mut store,
                &format!("https://example.com/{index}.ics"),
                *channel,
                None,
                FEED,
            )
            .expect("subscription saved");
        }
        assert!(store.subscriptions.iter().all(|feed| store.visible(feed)));
        let first = store.subscriptions[0].clone();
        store.set_visible(&first, false).expect("hidden");
        let fourth = store.subscriptions[3].clone();
        store.set_visible(&fourth, false).expect("hidden");
        save(
            &mut store,
            "https://example.com/new.ics",
            Some(7),
            None,
            FEED,
        )
        .expect("saved");
        assert_eq!(store.subscriptions.len(), 6);
    }

    let mut reopened = ScheduleStore::open(&file, &hidden);
    let states: Vec<bool> = reopened
        .subscriptions
        .iter()
        .map(|feed| reopened.visible(feed))
        .collect();
    assert_eq!(states, vec![false, false, true, false, true, false]);
    let second = reopened.subscriptions[1].clone();
    reopened.set_visible(&second, true).expect("visible");
    let states: Vec<bool> = reopened
        .subscriptions
        .iter()
        .map(|feed| reopened.visible(feed))
        .collect();
    assert_eq!(states, vec![true, true, true, false, true, true]);
    let _ = std::fs::remove_dir_all(&folder);
}

#[test]
fn subscription_refresh_persistence_and_removal() {
    let folder = std::env::temp_dir().join(format!("livewatcher-refresh-{}", Uuid::new_v4()));
    let file = folder.join("schedules.json");
    let hidden = folder.join("timeline-hidden.json");
    let input = "https://laplace.live/schedule.ics";
    let mut store = ScheduleStore::open(&file, &hidden);
    save(&mut store, input, Some(7), None, FEED).expect("saved");
    let original = store.subscriptions[0].clone();
    assert!(
        save(&mut store, input, Some(8), None, FEED).is_err(),
        "duplicate URL accepted"
    );

    let mut response = FEED.replace("游戏：影之刃", "新安排");
    refresh(&mut store, Some(8), &response);
    assert_eq!(store.subscriptions[0].record.text, FEED);
    refresh(&mut store, Some(7), &response);
    assert_eq!(store.subscriptions[0].record.text, response);
    let cached = store.subscriptions[0].record.updated;

    response = "offline".to_owned();
    refresh(&mut store, None, &response);
    assert!(store.error(original.id()).is_some());
    assert_eq!(store.subscriptions[0].record.updated, cached);

    save(&mut store, input, Some(8), Some(original.id()), &response).expect("edited");
    assert_eq!(store.subscriptions[0].record.updated, cached);

    let mut reopened = ScheduleStore::open(&file, &hidden);
    assert_eq!(reopened.subscriptions[0].record.channel_id, Some(8));
    assert_eq!(
        reopened.subscriptions[0].document.calendar.events[0].title,
        "新安排2"
    );
    reopened.remove(original.id()).expect("removed");
    assert!(reopened.subscriptions.is_empty());
    let _ = std::fs::remove_dir_all(&folder);
}

#[test]
fn recurrence_skips_empty_periods_and_keeps_future_matches() {
    let cases = [
        (
            "20261123",
            "DAILY;BYDAY=MO,WE;COUNT=2",
            2026,
            11,
            23,
            vec![23, 25],
        ),
        (
            "20260131",
            "MONTHLY;BYMONTHDAY=31;COUNT=3",
            2026,
            3,
            31,
            vec![31],
        ),
        ("20260131", "MONTHLY;COUNT=3", 2026, 3, 31, vec![31]),
        ("20240229", "YEARLY;COUNT=2", 2028, 2, 29, vec![29]),
    ];
    for (start, rule, year, month, day, expected) in cases {
        let text = format!(
            "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:test\nDTSTART:{start}T120000Z\nRRULE:FREQ={rule}\nEND:VEVENT\nEND:VCALENDAR"
        );
        let document = ScheduleDocument::parse(&text).unwrap();
        let week = Week::containing(NaiveDate::from_ymd_opt(year, month, day).unwrap(), Tz::UTC);
        let days: Vec<_> = ics::expand(&document.calendar.events, &week)
            .into_iter()
            .map(|item| item.start.day())
            .collect();
        assert_eq!(days, expected, "{rule}");
    }
}

#[test]
fn malformed_calendar_rules_do_not_panic() {
    let document = ScheduleDocument::parse(
        "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:test\nDTSTART:20261123T120000Z\nDURATION:P9223372036854775807W\nRRULE:FREQ=DAILY;BYDAY=日\nEND:VEVENT\nEND:VCALENDAR",
    ).unwrap();
    assert!(!document.calendar.warnings.is_empty());
    assert!(document.calendar.events[0].duration.is_none());
}

#[test]
fn old_unbounded_recurrence_keeps_events_that_overlap_the_week_start() {
    let text = "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:test\nDTSTART:20200105T120000Z\nDURATION:P2D\nRRULE:FREQ=WEEKLY\nEND:VEVENT\nEND:VCALENDAR";
    let document = ScheduleDocument::parse(text).unwrap();
    let week = Week::containing(NaiveDate::from_ymd_opt(2026, 11, 23).unwrap(), Tz::UTC);
    let occurrences = ics::expand(&document.calendar.events, &week);
    assert_eq!(occurrences.len(), 2);
    assert_eq!(occurrences[0].start.day(), 22);
    assert_eq!(occurrences[1].start.day(), 29);
}
