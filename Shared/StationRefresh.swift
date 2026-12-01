import Foundation
import UserNotifications
import WidgetKit

enum StationRefresh {
    @MainActor
    static func check(onUpdate: (Station) -> Void = { _ in }) async throws -> String? {
        let api = Bilibili()
        let since = Date()
        let station = try StationStore.load()
        onUpdate(station)
        let uids = station.channels.map(\.id)
        var failure: String?
        var changed = false
        defer { if changed { reloadWidget() } }
        for start in stride(from: 0, to: uids.count, by: 40) {
            let batch = Array(uids[start..<min(start + 40, uids.count)])
            let rooms: [Int64: Room]
            do {
                let latest = try await api.rooms(batch)
                let previous = Dictionary(station.channels.lazy
                    .filter { latest[$0.id] != nil }
                    .map { ($0.id, $0.room) }, uniquingKeysWith: { first, _ in first })
                rooms = await api.enrich(latest, previous: previous)
            } catch {
                rooms = [:]
                failure = failure ?? error.localizedDescription
            }
            let (before, after, events) = try StationStore.update { current in
                current.merge(rooms, requested: Set(batch), since: since, at: Date())
            }
            onUpdate(after)
            changed = changed || zip(before.channels, after.channels).contains {
                widgetContent($0.room) != widgetContent($1.room) || $0.unavailable != $1.unavailable
            }
            for room in events {
                do { try await post(room, sound: after.preferences.sound) }
                catch { failure = failure ?? ("通知发送失败 · " + error.localizedDescription) }
            }
        }
        return failure
    }

    static func reloadWidget() {
        WidgetCenter.shared.reloadTimelines(ofKind: "LiveWatcherStation")
    }

    // Ignore artwork and profiles, but keep the live count so count-only changes update the widget.
    private static func widgetContent(_ room: Room) -> Room {
        var visible = room
        visible.signature = nil
        visible.keyframe = nil
        visible.cover = nil
        visible.subcategoryID = nil
        return visible
    }

    private static func post(_ room: Room, sound: Bool) async throws {
        let content = UNMutableNotificationContent()
        content.title = room.displayName + " 开播了"
        content.body = room.displayTitle
        content.subtitle = [room.category, room.subcategory].filter { !$0.isEmpty }.joined(separator: " / ")
        content.sound = sound ? .default : nil
        content.userInfo = ["room": room.roomID]
        let session = room.started > 0 ? String(room.started) : UUID().uuidString
        let request = UNNotificationRequest(identifier: "live.\(room.uid).\(session)", content: content, trigger: nil)
        try await UNUserNotificationCenter.current().add(request)
    }
}
