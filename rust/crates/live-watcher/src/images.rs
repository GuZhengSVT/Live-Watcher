//! Asynchronous artwork loading with an on-disk avatar cache.
//!
//! Live previews are always refetched (like the macOS app's ephemeral URL
//! session); avatars are content-addressed by URL and cached under
//! $XDG_CACHE_HOME/live-watcher/avatars.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::OnceLock;
use std::time::{Duration, Instant};

use egui::{ColorImage, TextureHandle, TextureOptions};
use livewatcher_core::Station;
use sha2::{Digest, Sha256};

use crate::app::{send, RepaintSender};

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
enum Slot {
    Avatar(i64),
    Preview(i64),
}

#[derive(PartialEq, Eq)]
struct Source {
    primary: Option<String>,
    fallback: Option<String>,
    session: i64,
}

enum State {
    Queued,
    Loading(u64),
    Loaded(Instant),
}

struct Entry {
    source: Source,
    state: State,
    artwork: Option<(TextureHandle, bool)>,
}

pub struct ImageEvent {
    slot: Slot,
    request: u64,
    image: Option<(ColorImage, bool)>,
}

#[derive(Default)]
pub struct ImageCache {
    entries: HashMap<Slot, Entry>,
    in_flight: usize,
    next_request: u64,
}

impl ImageCache {
    pub fn avatar(&self, uid: i64) -> Option<&TextureHandle> {
        self.artwork(Slot::Avatar(uid)).map(|(texture, _)| texture)
    }

    pub fn preview(&self, uid: i64) -> Option<(&TextureHandle, bool)> {
        self.artwork(Slot::Preview(uid))
    }

    fn artwork(&self, slot: Slot) -> Option<(&TextureHandle, bool)> {
        self.entries
            .get(&slot)?
            .artwork
            .as_ref()
            .map(|(texture, is_fallback)| (texture, *is_fallback))
    }

    pub fn sync(&mut self, station: &Station) {
        let mut current = HashMap::new();
        for channel in &station.channels {
            let room = &channel.room;
            if let Some(face) = &room.face {
                current.insert(
                    Slot::Avatar(room.uid),
                    Source {
                        primary: Some(face.clone()),
                        fallback: None,
                        session: 0,
                    },
                );
            }
            if !channel.unavailable
                && room.is_live()
                && (room.keyframe.is_some() || room.cover.is_some())
            {
                current.insert(
                    Slot::Preview(room.uid),
                    Source {
                        primary: room.keyframe.clone(),
                        fallback: room.cover.clone(),
                        session: room.started,
                    },
                );
            }
        }

        let mut previous = std::mem::take(&mut self.entries);
        self.entries = current.into_iter().map(|(slot, source)| {
            let mut entry = previous.remove(&slot).filter(|old| old.source == source)
                .unwrap_or(Entry { source, state: State::Queued, artwork: None });
            if matches!(entry.state, State::Loaded(at) if at.elapsed() >= Duration::from_secs(15))
                && entry.artwork.as_ref().is_none_or(|(_, cover)| *cover && entry.source.primary.is_some())
            {
                entry.state = State::Queued;
            }
            (slot, entry)
        }).collect();
    }

    pub fn apply(&mut self, ctx: &egui::Context, event: ImageEvent) {
        self.in_flight -= 1;
        let Some(entry) = self.entries.get_mut(&event.slot) else {
            return;
        };
        if !matches!(entry.state, State::Loading(request) if request == event.request) {
            return;
        }
        if let Some((image, is_fallback)) = event.image {
            let texture =
                ctx.load_texture(format!("{:?}", event.slot), image, TextureOptions::LINEAR);
            entry.artwork = Some((texture, is_fallback));
        }
        entry.state = State::Loaded(Instant::now());
    }

    pub fn start_pending(
        &mut self,
        runtime: &tokio::runtime::Handle,
        tx: &RepaintSender<ImageEvent>,
    ) {
        for (&slot, entry) in self
            .entries
            .iter_mut()
            .filter(|(_, entry)| matches!(entry.state, State::Queued))
            .take(8 - self.in_flight)
        {
            self.next_request += 1;
            let request = self.next_request;
            self.in_flight += 1;
            entry.state = State::Loading(request);

            let primary = entry.source.primary.clone();
            let fallback = entry.source.fallback.clone();
            let tx = tx.clone();
            runtime.spawn(async move {
                let avatar = matches!(slot, Slot::Avatar(_));
                let mut artwork = None;
                if let Some(url) = &primary {
                    artwork = load(url, avatar).await.map(|image| (image, false));
                }
                if artwork.is_none() {
                    if let Some(url) = fallback.filter(|url| Some(url) != primary.as_ref()) {
                        artwork = load(&url, false).await.map(|image| (image, true));
                    }
                }
                send(
                    &tx,
                    ImageEvent {
                        slot,
                        request,
                        image: artwork,
                    },
                );
            });
        }
    }
}

async fn load(url: &str, cache_on_disk: bool) -> Option<ColorImage> {
    let url = normalize_url(url)?;
    let cache_path = cache_on_disk.then(|| avatar_cache_path(&url)).flatten();
    if let Some(path) = cache_path.clone() {
        if let Some(image) = tokio::task::spawn_blocking(move || {
            std::fs::read(path).ok().and_then(|bytes| decode(&bytes))
        })
        .await
        .ok()
        .flatten()
        {
            return Some(image);
        }
    }
    let bytes = fetch(&url).await?;
    tokio::task::spawn_blocking(move || {
        let image = decode(&bytes)?;
        if let Some(path) = cache_path {
            let _ = livewatcher_core::store::atomic_write(&path, &bytes);
        }
        Some(image)
    })
    .await
    .ok()
    .flatten()
}

fn normalize_url(value: &str) -> Option<String> {
    let value = value.trim();
    if value.is_empty() {
        return None;
    }
    let candidate = if value.starts_with("//") {
        format!("https:{value}")
    } else if value.starts_with("http://") || value.starts_with("https://") {
        value.to_owned()
    } else {
        return None;
    };
    let mut url = url::Url::parse(&candidate).ok()?;
    url.set_scheme("https").ok()?;
    Some(url.to_string())
}

fn decode(bytes: &[u8]) -> Option<ColorImage> {
    let image = image::load_from_memory(bytes).ok()?.to_rgba8();
    let (width, height) = image.dimensions();
    Some(ColorImage::from_rgba_unmultiplied(
        [width as usize, height as usize],
        image.as_raw(),
    ))
}

async fn fetch(url: &str) -> Option<Vec<u8>> {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    let client = CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(8))
            .user_agent("LiveWatcher/1.0")
            .build()
            .unwrap_or_default()
    });
    let response = client.get(url).send().await.ok()?;
    if !response.status().is_success() {
        return None;
    }
    response.bytes().await.ok().map(|bytes| bytes.to_vec())
}

fn avatar_cache_path(url: &str) -> Option<PathBuf> {
    let directory = livewatcher_core::store::avatar_cache_dir().ok()?;
    let digest = Sha256::digest(url.as_bytes());
    let name = digest
        .iter()
        .map(|byte| format!("{byte:02x}"))
        .collect::<String>();
    Some(directory.join(name))
}

/// Paint a texture so it fills the rectangle (aspect fill, cropped).
pub fn paint_cover(
    ui: &egui::Ui,
    rect: egui::Rect,
    texture: &TextureHandle,
    corners: egui::CornerRadius,
) {
    let size = texture.size_vec2();
    if size.x <= 0.0 || size.y <= 0.0 {
        return;
    }
    let texture_aspect = size.x / size.y;
    let rect_aspect = rect.width() / rect.height();
    let mut uv = egui::Rect::from_min_max(egui::pos2(0.0, 0.0), egui::pos2(1.0, 1.0));
    if texture_aspect > rect_aspect {
        let visible = rect_aspect / texture_aspect;
        let pad = (1.0 - visible) * 0.5;
        uv.min.x = pad;
        uv.max.x = 1.0 - pad;
    } else {
        let visible = texture_aspect / rect_aspect;
        let pad = (1.0 - visible) * 0.5;
        uv.min.y = pad;
        uv.max.y = 1.0 - pad;
    }
    egui::Image::new(egui::load::SizedTexture::new(texture.id(), size))
        .corner_radius(corners)
        .uv(uv)
        .paint_at(ui, rect);
}

/// A round avatar placeholder with the first character of the name.
pub fn paint_initial(ui: &mut egui::Ui, rect: egui::Rect, text: &str, theme: crate::theme::Theme) {
    let painter = ui.painter();
    painter.circle_filled(rect.center(), rect.width() * 0.5, theme.page);
    if let Some(character) = text.chars().next() {
        painter.text(
            rect.center(),
            egui::Align2::CENTER_CENTER,
            character,
            egui::FontId::proportional(rect.height() * 0.42),
            theme.accent,
        );
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn preview_changes_source_and_discards_old_downloads() {
        let mut station: Station = serde_json::from_value(serde_json::json!({
            "channels": [{"room": {
                "uid": 7, "room_id": 24, "live_status": 1, "live_time": 1,
                "keyframe": "https://example.org/first.jpg",
                "cover": "https://example.org/cover.jpg"
            }}],
            "preferences": {}
        }))
        .unwrap();
        let slot = Slot::Preview(7);
        let pixel = || ColorImage::filled([1, 1], egui::Color32::WHITE);
        let ctx = egui::Context::default();
        let mut cache = ImageCache::default();

        cache.sync(&station);
        cache.entries.get_mut(&slot).unwrap().state = State::Loading(1);
        cache.in_flight = 1;
        cache.apply(
            &ctx,
            ImageEvent {
                slot,
                request: 1,
                image: Some((pixel(), true)),
            },
        );
        assert!(cache.preview(7).unwrap().1);
        cache.sync(&station);
        assert!(cache.preview(7).unwrap().1);

        cache.entries.get_mut(&slot).unwrap().state = State::Loading(2);
        cache.in_flight = 1;
        station.channels[0].room.keyframe = Some("https://example.org/second.jpg".into());
        cache.sync(&station);
        assert!(cache.preview(7).is_none());
        cache.apply(
            &ctx,
            ImageEvent {
                slot,
                request: 2,
                image: Some((pixel(), false)),
            },
        );
        assert!(cache.preview(7).is_none());
        assert!(matches!(cache.entries[&slot].state, State::Queued));

        cache.entries.get_mut(&slot).unwrap().state = State::Loading(3);
        cache.in_flight = 1;
        cache.apply(
            &ctx,
            ImageEvent {
                slot,
                request: 3,
                image: Some((pixel(), false)),
            },
        );
        assert!(!cache.preview(7).unwrap().1);
        station.channels[0].room.started = 2;
        cache.sync(&station);
        assert!(cache.preview(7).is_none());
    }
}
