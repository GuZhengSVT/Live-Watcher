//! Core logic for the Live Watcher Rust port.
//!
//! This module tree mirrors the macOS application's Shared sources: the station
//! model, the public Bilibili endpoints and the ICS schedule timeline. It
//! contains no platform specific UI code so it can be tested headlessly on any
//! Linux distribution.

pub mod backup;
pub mod bilibili;
pub mod ics;
pub mod model;
pub mod schedule;
pub mod store;
#[cfg(feature = "webdav")]
pub mod webdav;

pub use bilibili::{Bilibili, LiveArea, LiveSubarea};
pub use ics::{CalendarEvent, ICalendar, Occurrence, Week, Weekday};
pub use model::{
    Appearance, AppearanceMode, AppearancePalette, CategoryRules, Channel, FollowTarget,
    Preferences, Room, RoomRoute, Station, Timestamp, WidgetLivePage,
};
pub use schedule::{
    ScheduleDocument, ScheduleStore, ScheduleSubscription, SubscriptionRecord, TimelineEntry,
};

use thiserror::Error;

/// The error type shared by the whole application.
#[derive(Debug, Error)]
pub enum WatchError {
    /// A message that is shown to the user verbatim.
    #[error("{0}")]
    Message(String),
    #[error(transparent)]
    Io(#[from] std::io::Error),
    #[error(transparent)]
    Json(#[from] serde_json::Error),
    #[error(transparent)]
    Http(#[from] reqwest::Error),
    #[error(transparent)]
    Url(#[from] url::ParseError),
}

impl WatchError {
    pub fn message(text: impl Into<String>) -> Self {
        Self::Message(text.into())
    }
}

pub type Result<T> = std::result::Result<T, WatchError>;
