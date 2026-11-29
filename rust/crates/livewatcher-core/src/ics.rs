//! A focused implementation of the iCalendar subset used by live stream
//! schedules: VEVENT, DTSTART/DTEND/DURATION, RRULE, EXDATE and STATUS.
//!
//! Expanding a recurrence keeps the series' wall-clock time in its own time
//! zone, so a weekly 20:00 New York stream still starts at 20:00 after a DST
//! change. CalendarCore on macOS behaves the same way.

use std::collections::HashMap;
use std::str::FromStr;

pub use chrono::Weekday;
use chrono::{
    DateTime, Datelike, Days, Duration, LocalResult, Months, NaiveDate, NaiveTime, TimeZone, Utc,
};
use chrono_tz::Tz;

pub const CHINESE_WEEK_START: Weekday = Weekday::Mon;

/// How a wall-clock timestamp should be turned into an instant.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ZoneSpec {
    Utc,
    Named(Tz),
    Floating,
}

/// A date and (optional) wall-clock time in a specific zone.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct WallTime {
    pub date: NaiveDate,
    pub time: NaiveTime,
    pub zone: ZoneSpec,
    pub date_only: bool,
}

impl WallTime {
    pub fn resolve(self, fallback: Tz) -> Option<DateTime<Utc>> {
        let naive = self.date.and_time(self.time);
        match self.zone {
            ZoneSpec::Utc => Some(Utc.from_utc_datetime(&naive)),
            ZoneSpec::Named(tz) => localize(tz, naive),
            ZoneSpec::Floating => localize(fallback, naive),
        }
    }
}

fn localize(tz: Tz, naive: chrono::NaiveDateTime) -> Option<DateTime<Utc>> {
    match tz.from_local_datetime(&naive) {
        LocalResult::Single(value) => Some(value.with_timezone(&Utc)),
        // An ambiguous time happens when clocks move back; use the earlier
        // instant, matching the platform calendar behaviour.
        LocalResult::Ambiguous(first, second) => Some(first.min(second).with_timezone(&Utc)),
        LocalResult::None => None,
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Frequency {
    Daily,
    Weekly,
    Monthly,
    Yearly,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Recurrence {
    pub freq: Frequency,
    pub interval: u32,
    pub count: Option<u32>,
    pub until: Option<WallTime>,
    /// Each entry is (ordinal, weekday). Ordinal 0 means every matching day.
    pub byday: Vec<(i8, Weekday)>,
    pub bymonthday: Vec<i32>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CalendarEvent {
    pub id: String,
    pub title: String,
    pub start: WallTime,
    pub end: Option<WallTime>,
    pub duration: Option<Duration>,
    pub all_day: bool,
    pub cancelled: bool,
    pub recurrence: Option<Recurrence>,
    pub exdates: Vec<WallTime>,
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct ICalendar {
    pub name: Option<String>,
    pub events: Vec<CalendarEvent>,
    pub warnings: Vec<String>,
}

#[derive(Default)]
struct EventBuilder {
    uid: Option<String>,
    title: Option<String>,
    start: Option<WallTime>,
    end: Option<WallTime>,
    duration: Option<Duration>,
    cancelled: bool,
    recurrence: Option<Recurrence>,
    exdates: Vec<WallTime>,
}

impl ICalendar {
    pub fn parse(text: &str) -> Self {
        let unfolded = unfold(text);
        let mut calendar = ICalendar::default();
        let mut current: Option<EventBuilder> = None;
        let mut nested: usize = 0;

        for raw in unfolded.lines() {
            let line = raw.trim();
            if line.is_empty() {
                continue;
            }
            let Some((header, value)) = split_property(line) else {
                continue;
            };
            let (name, params) = parse_header(header);
            let trimmed_value = value.trim();

            match name.as_str() {
                "BEGIN" => {
                    if trimmed_value.eq_ignore_ascii_case("VEVENT") && current.is_none() {
                        current = Some(EventBuilder::default());
                        nested = 0;
                    } else if current.is_some() {
                        nested += 1;
                    }
                    continue;
                }
                "END" => {
                    if trimmed_value.eq_ignore_ascii_case("VEVENT")
                        && current.is_some()
                        && nested == 0
                    {
                        if let Some(builder) = current.take() {
                            if let Some(event) = builder.finish(&mut calendar) {
                                calendar.events.push(event);
                            }
                        }
                    } else if current.is_some() && nested > 0 {
                        nested -= 1;
                    }
                    continue;
                }
                _ => {}
            }

            if current.is_none() {
                if name == "X-WR-CALNAME" {
                    let name = unescape(trimmed_value);
                    if !name.trim().is_empty() {
                        calendar.name = Some(name.trim().to_owned());
                    }
                }
                continue;
            }
            if nested > 0 {
                continue;
            }
            let builder = current.as_mut().expect("event builder");
            match name.as_str() {
                "UID" => builder.uid = Some(trimmed_value.to_owned()),
                "SUMMARY" => builder.title = Some(unescape(trimmed_value)),
                "DTSTART" => match parse_wall(trimmed_value, &params, &mut calendar.warnings) {
                    Some(wall) => builder.start = Some(wall),
                    None => calendar
                        .warnings
                        .push(format!("无法解析开始时间：{trimmed_value}")),
                },
                "DTEND" => match parse_wall(trimmed_value, &params, &mut calendar.warnings) {
                    Some(wall) => builder.end = Some(wall),
                    None => calendar
                        .warnings
                        .push(format!("无法解析结束时间：{trimmed_value}")),
                },
                "DURATION" => builder.duration = parse_duration(trimmed_value),
                "RRULE" => match parse_rrule(trimmed_value, &mut calendar.warnings) {
                    Some(rule) => builder.recurrence = Some(rule),
                    None => calendar
                        .warnings
                        .push(format!("暂不支持此重复规则：{trimmed_value}")),
                },
                "EXDATE" => {
                    for part in trimmed_value.split(',') {
                        if let Some(wall) = parse_wall(part.trim(), &params, &mut calendar.warnings)
                        {
                            builder.exdates.push(wall);
                        }
                    }
                }
                "STATUS" if trimmed_value.eq_ignore_ascii_case("CANCELLED") => {
                    builder.cancelled = true;
                }
                _ => {}
            }
        }

        calendar
    }
}

impl EventBuilder {
    fn finish(self, calendar: &mut ICalendar) -> Option<CalendarEvent> {
        let start = self.start?;
        let all_day = start.date_only;
        let mut end = self.end;
        if let Some(end_wall) = end {
            if end_wall.date_only != all_day {
                calendar
                    .warnings
                    .push("开始与结束时间类型不一致，已忽略结束时间。".to_owned());
                end = None;
            }
        }
        let id = self
            .uid
            .as_deref()
            .map(str::trim)
            .filter(|uid| !uid.is_empty())
            .map(str::to_owned)
            .unwrap_or_else(|| format!("event-{}", calendar.events.len()));
        Some(CalendarEvent {
            id,
            title: self.title.unwrap_or_default(),
            start,
            end,
            duration: self.duration,
            all_day,
            cancelled: self.cancelled,
            recurrence: self.recurrence,
            exdates: self.exdates,
        })
    }
}

fn unfold(text: &str) -> String {
    let normalized = text.replace("\r\n", "\n").replace('\r', "\n");
    let mut output = String::with_capacity(normalized.len());
    for line in normalized.split('\n') {
        let is_continuation = line.starts_with(' ') || line.starts_with('\t');
        if is_continuation && !output.is_empty() {
            output.push_str(&line[1..]);
        } else {
            if !output.is_empty() {
                output.push('\n');
            }
            output.push_str(line);
        }
    }
    output
}

fn split_property(line: &str) -> Option<(&str, &str)> {
    let mut quoted = false;
    for (index, ch) in line.char_indices() {
        match ch {
            '"' => quoted = !quoted,
            ':' if !quoted => return Some((&line[..index], &line[index + 1..])),
            _ => {}
        }
    }
    None
}

fn parse_header(header: &str) -> (String, HashMap<String, String>) {
    let mut parts = Vec::new();
    let mut start = 0usize;
    let mut quoted = false;
    for (index, ch) in header.char_indices() {
        match ch {
            '"' => quoted = !quoted,
            ';' if !quoted => {
                parts.push(&header[start..index]);
                start = index + 1;
            }
            _ => {}
        }
    }
    parts.push(&header[start..]);
    let name = parts
        .first()
        .map(|part| part.to_ascii_uppercase())
        .unwrap_or_default();
    let mut params = HashMap::new();
    for part in parts.iter().skip(1) {
        if let Some((key, value)) = part.split_once('=') {
            params.insert(
                key.trim().to_ascii_uppercase(),
                value.trim().trim_matches('"').to_owned(),
            );
        }
    }
    (name, params)
}

fn parse_wall(
    value: &str,
    params: &HashMap<String, String>,
    warnings: &mut Vec<String>,
) -> Option<WallTime> {
    let text = value.trim();
    let date_only = params
        .get("VALUE")
        .map(|value| value.eq_ignore_ascii_case("DATE"))
        .unwrap_or(false)
        || (!text.contains('T') && text.len() == 8);

    if date_only {
        let date = NaiveDate::parse_from_str(text, "%Y%m%d").ok()?;
        return Some(WallTime {
            date,
            time: NaiveTime::from_hms_opt(0, 0, 0)?,
            zone: ZoneSpec::Floating,
            date_only: true,
        });
    }

    let (date_part, time_part) = text.split_once('T')?;
    let date = NaiveDate::parse_from_str(date_part, "%Y%m%d").ok()?;
    let utc = time_part.ends_with('Z') || time_part.ends_with('z');
    let time_digits = time_part
        .trim_end_matches(['Z', 'z'])
        .split('.')
        .next()
        .unwrap_or("");
    let time = parse_time_digits(time_digits)?;
    let zone = if utc {
        ZoneSpec::Utc
    } else if let Some(tzid) = params.get("TZID") {
        match Tz::from_str(tzid.trim().trim_matches('"')) {
            Ok(zone) => ZoneSpec::Named(zone),
            Err(_) => {
                warnings.push(format!("未知时区：{tzid}"));
                ZoneSpec::Floating
            }
        }
    } else {
        ZoneSpec::Floating
    };
    Some(WallTime {
        date,
        time,
        zone,
        date_only: false,
    })
}

fn parse_time_digits(digits: &str) -> Option<NaiveTime> {
    let digits = digits.trim();
    let (hour, minute, second) = match digits.len() {
        4 => (
            digits.get(0..2)?.parse().ok()?,
            digits.get(2..4)?.parse().ok()?,
            0,
        ),
        6 => (
            digits.get(0..2)?.parse().ok()?,
            digits.get(2..4)?.parse().ok()?,
            digits.get(4..6)?.parse().ok()?,
        ),
        _ => return None,
    };
    NaiveTime::from_hms_opt(hour, minute, second)
}

fn parse_duration(value: &str) -> Option<Duration> {
    let mut text = value.trim();
    let mut sign = 1i64;
    if let Some(stripped) = text.strip_prefix('-') {
        sign = -1;
        text = stripped;
    } else if let Some(stripped) = text.strip_prefix('+') {
        text = stripped;
    }
    let text = text.strip_prefix('P')?;
    let mut seconds: i64 = 0;
    let mut number = String::new();
    let mut in_time = false;
    for ch in text.chars() {
        if ch == 'T' {
            in_time = true;
            continue;
        }
        if ch.is_ascii_digit() {
            number.push(ch);
            continue;
        }
        let amount: i64 = number.parse().ok()?;
        number.clear();
        let unit = match ch {
            'W' => 7 * 86_400,
            'D' => 86_400,
            'H' if in_time => 3_600,
            'M' if in_time => 60,
            'S' if in_time => 1,
            _ => return None,
        };
        seconds = seconds.checked_add(amount.checked_mul(unit)?)?;
    }
    if !number.is_empty() {
        return None;
    }
    Duration::try_seconds(seconds * sign)
}

fn parse_rrule(value: &str, warnings: &mut Vec<String>) -> Option<Recurrence> {
    let mut freq = None;
    let mut interval = 1u32;
    let mut count = None;
    let mut until = None;
    let mut byday = Vec::new();
    let mut bymonthday = Vec::new();

    for part in value.split(';') {
        let Some((key, raw)) = part.split_once('=') else {
            continue;
        };
        let key = key.trim().to_ascii_uppercase();
        let raw = raw.trim();
        match key.as_str() {
            "FREQ" => {
                freq = match raw.to_ascii_uppercase().as_str() {
                    "DAILY" => Some(Frequency::Daily),
                    "WEEKLY" => Some(Frequency::Weekly),
                    "MONTHLY" => Some(Frequency::Monthly),
                    "YEARLY" => Some(Frequency::Yearly),
                    _ => None,
                };
            }
            "INTERVAL" => interval = raw.parse().unwrap_or(1).max(1),
            "COUNT" => count = raw.parse().ok(),
            "UNTIL" => until = parse_wall(raw, &HashMap::new(), warnings),
            "BYDAY" => {
                for token in raw.split(',') {
                    if let Some(parsed) = parse_byday(token.trim()) {
                        byday.push(parsed);
                    } else {
                        warnings.push(format!("无法解析重复星期：{token}"));
                    }
                }
            }
            "BYMONTHDAY" => {
                for token in raw.split(',') {
                    if let Ok(day) = token.trim().parse::<i32>() {
                        if (-31..=31).contains(&day) && day != 0 {
                            bymonthday.push(day);
                        }
                    }
                }
            }
            "WKST" | "BYMONTH" | "BYSETPOS" | "BYHOUR" | "BYMINUTE" | "BYSECOND" => {
                warnings.push(format!("重复规则的 {key} 暂未支持，已忽略。"));
            }
            _ => {}
        }
    }
    Some(Recurrence {
        freq: freq?,
        interval,
        count,
        until,
        byday,
        bymonthday,
    })
}

fn parse_byday(token: &str) -> Option<(i8, Weekday)> {
    let upper = token.to_ascii_uppercase();
    let (ordinal, weekday) = if upper.len() > 2 {
        let (prefix, suffix) = upper.split_at_checked(upper.len() - 2)?;
        (prefix.parse::<i8>().ok()?, suffix)
    } else {
        (0, upper.as_str())
    };
    let weekday = match weekday {
        "MO" => Weekday::Mon,
        "TU" => Weekday::Tue,
        "WE" => Weekday::Wed,
        "TH" => Weekday::Thu,
        "FR" => Weekday::Fri,
        "SA" => Weekday::Sat,
        "SU" => Weekday::Sun,
        _ => return None,
    };
    Some((ordinal, weekday))
}

fn unescape(value: &str) -> String {
    let mut output = String::with_capacity(value.len());
    let mut chars = value.chars();
    while let Some(ch) = chars.next() {
        if ch != '\\' {
            output.push(ch);
            continue;
        }
        match chars.next() {
            Some('n') | Some('N') => output.push('\n'),
            Some(',') => output.push(','),
            Some(';') => output.push(';'),
            Some('\\') => output.push('\\'),
            Some(other) => {
                output.push('\\');
                output.push(other);
            }
            None => output.push('\\'),
        }
    }
    output
}

/// A Monday-to-Monday week in the local time zone.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Week {
    pub start: DateTime<Utc>,
    pub end: DateTime<Utc>,
    pub tz: Tz,
}

impl Week {
    pub fn containing(anchor: NaiveDate, tz: Tz) -> Self {
        let monday = anchor
            .checked_sub_days(Days::new(anchor.weekday().num_days_from_monday() as u64))
            .unwrap_or(anchor);
        let start = localize(tz, monday.and_hms_opt(0, 0, 0).expect("valid midnight"))
            .expect("week start exists");
        let next_monday = monday.checked_add_days(Days::new(7)).unwrap_or(monday);
        let end = localize(
            tz,
            next_monday.and_hms_opt(0, 0, 0).expect("valid midnight"),
        )
        .expect("week end exists");
        Self { start, end, tz }
    }

    pub fn containing_utc(moment: DateTime<Utc>, tz: Tz) -> Self {
        Self::containing(moment.with_timezone(&tz).date_naive(), tz)
    }

    pub fn local_start(&self) -> DateTime<Tz> {
        self.start.with_timezone(&self.tz)
    }

    pub fn local_end_inclusive(&self) -> DateTime<Tz> {
        (self.end - Duration::seconds(1)).with_timezone(&self.tz)
    }

    pub fn next(&self) -> Self {
        let next_anchor = self.local_start().date_naive() + Days::new(7);
        Self::containing(next_anchor, self.tz)
    }

    pub fn previous(&self) -> Self {
        let anchor = self.local_start().date_naive();
        let previous = anchor.checked_sub_days(Days::new(7)).unwrap_or(anchor);
        Self::containing(previous, self.tz)
    }

    pub fn days(&self) -> Vec<NaiveDate> {
        let start = self.local_start().date_naive();
        (0..7)
            .filter_map(|offset| start.checked_add_days(Days::new(offset)))
            .collect()
    }
}

/// One expanded showing of a calendar event.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Occurrence {
    pub event_id: String,
    pub title: String,
    pub start: DateTime<Utc>,
    pub end: DateTime<Utc>,
    pub all_day: bool,
}

impl Occurrence {
    pub fn has_ended(&self, now: DateTime<Utc>) -> bool {
        if self.start == self.end {
            self.start < now
        } else {
            self.end <= now
        }
    }

    pub fn is_ongoing(&self, now: DateTime<Utc>) -> bool {
        self.start <= now && now < self.end
    }
}

/// Expand all events that intersect the given week.
pub fn expand(events: &[CalendarEvent], week: &Week) -> Vec<Occurrence> {
    let mut output = Vec::new();
    for event in events.iter().filter(|event| !event.cancelled) {
        expand_event(event, week, &mut output);
    }
    output.sort_by(|a, b| {
        a.start
            .cmp(&b.start)
            .then_with(|| a.title.cmp(&b.title))
            .then_with(|| a.event_id.cmp(&b.event_id))
    });
    output
}

const MAX_STEPS: u32 = 100_000;

fn expand_event(event: &CalendarEvent, week: &Week, output: &mut Vec<Occurrence>) {
    let fallback = week.tz;
    let start_wall = event.start;
    let all_day = event.all_day;

    // Nominal length for all-day entries, exact duration for timed entries.
    let all_day_days = if all_day {
        let days = event
            .end
            .map(|end| (end.date - start_wall.date).num_days())
            .or_else(|| event.duration.map(|duration| duration.num_days()))
            .unwrap_or(1);
        days.max(1)
    } else {
        1
    };
    let timed_duration = if all_day {
        None
    } else if let Some(end) = event.end {
        match (start_wall.resolve(fallback), end.resolve(fallback)) {
            (Some(start), Some(end)) if end > start => Some(end - start),
            _ => event.duration,
        }
    } else {
        event.duration
    };

    let Some(recurrence) = &event.recurrence else {
        push_occurrence(
            event,
            week,
            start_wall,
            all_day,
            all_day_days,
            timed_duration,
            output,
        );
        return;
    };

    let until = recurrence.until.and_then(|end| end.resolve(fallback));
    // Calendar periods use wall dates, which can be one day ahead of UTC.
    let last_date = until
        .map_or(week.end, |end| end.min(week.end))
        .date_naive()
        .succ_opt();
    let mut generated = 0;
    let first_step = if recurrence.count.is_none() {
        let duration = if all_day {
            Duration::days(all_day_days)
        } else {
            timed_duration.unwrap_or_default().max(Duration::zero())
        };
        let earliest = week
            .start
            .checked_sub_signed(duration)
            .and_then(|start| start.date_naive().pred_opt())
            .unwrap_or(start_wall.date);
        step_near(start_wall.date, earliest, recurrence)
    } else {
        0
    };

    for step in first_step..first_step.saturating_add(MAX_STEPS) {
        let Some(period) = recurrence_period(start_wall.date, recurrence, step) else {
            break;
        };
        if last_date.is_some_and(|end| period > end) {
            break;
        }
        for date in candidate_dates(start_wall.date, period, recurrence) {
            if date < start_wall.date {
                continue;
            }
            let wall = WallTime { date, ..start_wall };
            let Some(instant) = wall.resolve(fallback) else {
                continue;
            };
            if instant >= week.end
                || until.is_some_and(|end| instant > end)
                || recurrence.count.is_some_and(|count| generated >= count)
            {
                return;
            }
            generated += 1;
            if !is_excluded(event, wall, instant, all_day, fallback) {
                push_occurrence(
                    event,
                    week,
                    wall,
                    all_day,
                    all_day_days,
                    timed_duration,
                    output,
                );
            }
        }
    }
}

fn push_occurrence(
    event: &CalendarEvent,
    week: &Week,
    wall: WallTime,
    all_day: bool,
    all_day_days: i64,
    timed_duration: Option<Duration>,
    output: &mut Vec<Occurrence>,
) {
    let fallback = week.tz;
    let Some(start) = wall.resolve(fallback) else {
        return;
    };
    let end = if all_day {
        let end_date = wall
            .date
            .checked_add_days(Days::new(all_day_days as u64))
            .unwrap_or(wall.date);
        localize(fallback, end_date.and_hms_opt(0, 0, 0).expect("midnight")).unwrap_or(start)
    } else {
        start
            .checked_add_signed(timed_duration.unwrap_or_default())
            .unwrap_or(start)
    };
    if !overlaps(start, end, week) {
        return;
    }
    output.push(Occurrence {
        event_id: event.id.clone(),
        title: event.title.clone(),
        start,
        end,
        all_day,
    });
}

fn overlaps(start: DateTime<Utc>, end: DateTime<Utc>, week: &Week) -> bool {
    if start == end {
        start >= week.start && start < week.end
    } else {
        start < week.end && end > week.start
    }
}

fn is_excluded(
    event: &CalendarEvent,
    wall: WallTime,
    instant: DateTime<Utc>,
    all_day: bool,
    fallback: Tz,
) -> bool {
    event.exdates.iter().any(|excluded| {
        if all_day {
            excluded.date == wall.date
        } else {
            excluded.resolve(fallback) == Some(instant)
        }
    })
}

fn step_near(base: NaiveDate, target: NaiveDate, rule: &Recurrence) -> u32 {
    let days = (target - base).num_days();
    let months = i64::from(target.year() - base.year()) * 12 + i64::from(target.month())
        - i64::from(base.month());
    let periods = match rule.freq {
        Frequency::Daily => days,
        Frequency::Weekly => days / 7,
        Frequency::Monthly => months,
        Frequency::Yearly => months / 12,
    };
    // Allow a week or month that began before the first candidate in range.
    (periods / i64::from(rule.interval) - 1).max(0) as u32
}

fn recurrence_period(base: NaiveDate, rule: &Recurrence, step: u32) -> Option<NaiveDate> {
    let interval = u64::from(rule.interval) * u64::from(step);
    match rule.freq {
        Frequency::Daily => base.checked_add_days(Days::new(interval)),
        Frequency::Weekly if rule.byday.is_empty() => {
            base.checked_add_days(Days::new(interval * 7))
        }
        Frequency::Weekly => {
            let monday =
                base.checked_sub_days(Days::new(u64::from(base.weekday().num_days_from_monday())))?;
            monday.checked_add_days(Days::new(interval * 7))
        }
        Frequency::Monthly | Frequency::Yearly => {
            let months = if matches!(rule.freq, Frequency::Yearly) {
                interval * 12
            } else {
                interval
            };
            base.with_day(1)?
                .checked_add_months(Months::new(u32::try_from(months).ok()?))
        }
    }
}

fn candidate_dates(base: NaiveDate, period: NaiveDate, rule: &Recurrence) -> Vec<NaiveDate> {
    let mut dates = match rule.freq {
        Frequency::Daily if !rule.byday.is_empty() && !matches_byday(period, &rule.byday) => {
            Vec::new()
        }
        Frequency::Daily => vec![period],
        Frequency::Weekly if rule.byday.is_empty() => vec![period],
        Frequency::Weekly => rule
            .byday
            .iter()
            .filter_map(|(_, weekday)| {
                period.checked_add_days(Days::new(u64::from(weekday.num_days_from_monday())))
            })
            .collect(),
        Frequency::Monthly | Frequency::Yearly => monthly_dates(base, period, rule),
    };
    dates.sort_unstable();
    dates.dedup();
    dates
}

fn monthly_dates(base: NaiveDate, month: NaiveDate, rule: &Recurrence) -> Vec<NaiveDate> {
    if !rule.bymonthday.is_empty() {
        return dates_in_month(month.year(), month.month(), &rule.bymonthday)
            .into_iter()
            .filter(|date| rule.byday.is_empty() || matches_byday(*date, &rule.byday))
            .collect();
    }
    if !rule.byday.is_empty() {
        let mut dates = Vec::new();
        for (ordinal, weekday) in &rule.byday {
            if *ordinal == 0 {
                dates.extend(all_weekdays_in_month(month.year(), month.month(), *weekday));
            } else if let Some(date) =
                nth_weekday_in_month(month.year(), month.month(), *weekday, *ordinal)
            {
                dates.push(date);
            }
        }
        return dates;
    }
    month.with_day(base.day()).into_iter().collect()
}

fn matches_byday(date: NaiveDate, byday: &[(i8, Weekday)]) -> bool {
    byday.iter().any(|(_, weekday)| *weekday == date.weekday())
}

fn dates_in_month(year: i32, month: u32, days: &[i32]) -> Vec<NaiveDate> {
    let Some(first) = NaiveDate::from_ymd_opt(year, month, 1) else {
        return Vec::new();
    };
    let last = last_day_of_month(year, month);
    let mut dates = Vec::new();
    for day in days {
        let date = if *day > 0 {
            first
                .checked_add_days(Days::new((*day - 1) as u64))
                .filter(|date| date.month() == month)
        } else if *day < 0 {
            last.checked_sub_days(Days::new((-*day - 1) as u64))
                .filter(|date| date.month() == month)
        } else {
            None
        };
        if let Some(date) = date {
            dates.push(date);
        }
    }
    dates
}

fn last_day_of_month(year: i32, month: u32) -> NaiveDate {
    let (next_year, next_month) = if month == 12 {
        (year + 1, 1)
    } else {
        (year, month + 1)
    };
    NaiveDate::from_ymd_opt(next_year, next_month, 1)
        .and_then(|date| date.pred_opt())
        .unwrap_or_else(|| NaiveDate::from_ymd_opt(year, month, 1).expect("valid month"))
}

fn all_weekdays_in_month(year: i32, month: u32, weekday: Weekday) -> Vec<NaiveDate> {
    let mut dates = Vec::new();
    let mut date = NaiveDate::from_ymd_opt(year, month, 1);
    while let Some(current) = date {
        if current.month() != month {
            break;
        }
        if current.weekday() == weekday {
            dates.push(current);
        }
        date = current.checked_add_days(Days::new(1));
    }
    dates
}

fn nth_weekday_in_month(year: i32, month: u32, weekday: Weekday, ordinal: i8) -> Option<NaiveDate> {
    let all = all_weekdays_in_month(year, month, weekday);
    if ordinal > 0 {
        all.get((ordinal - 1) as usize).copied()
    } else if ordinal < 0 {
        let index = all.len() as i32 + ordinal as i32;
        usize::try_from(index)
            .ok()
            .and_then(|index| all.get(index).copied())
    } else {
        all.first().copied()
    }
}

/// The IANA zone of this machine, falling back to UTC.
pub fn system_timezone() -> Tz {
    iana_time_zone::get_timezone()
        .ok()
        .and_then(|name| Tz::from_str(&name).ok())
        .unwrap_or(Tz::UTC)
}
