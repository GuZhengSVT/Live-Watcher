//! Desktop notifications through the freedesktop notification service.

use livewatcher_core::Room;

/// The running notification daemon, if any. Used by --doctor and the settings
/// panel instead of a permission API, which freedesktop does not expose.
pub fn server_info() -> Option<String> {
    notify_rust::get_server_information()
        .ok()
        .map(|info| format!("{} {}", info.name, info.version))
}

pub async fn post(room: &Room, sound: bool) -> Result<(), String> {
    let mut notification = notify_rust::Notification::new();
    notification
        .appname("Live Watcher")
        .summary(&format!("{} 开播了", room.display_name()))
        .body(&room.display_title())
        .icon("live-watcher")
        .timeout(notify_rust::Timeout::Milliseconds(8000));
    let category = [room.category.as_str(), room.subcategory.as_str()]
        .into_iter()
        .filter(|part| !part.is_empty())
        .collect::<Vec<_>>()
        .join(" / ");
    if !category.is_empty() {
        notification.hint(notify_rust::Hint::Category(category));
    }
    if sound {
        notification.sound_name("message-new-instant");
    } else {
        notification.hint(notify_rust::Hint::SuppressSound(true));
    }
    notification.action("default", "打开直播间");
    let handle = notification
        .show_async()
        .await
        .map_err(|error| error.to_string())?;
    let url = room.web_url();
    handle
        .wait_for_action_async(|response| {
            if response.is_default_action() {
                tokio::task::spawn_blocking(move || {
                    let _ = open::that(&url);
                });
            }
        })
        .await;
    Ok(())
}
