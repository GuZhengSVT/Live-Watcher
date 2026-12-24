import Foundation

struct ConfigurationBackup: Codable {
    enum Scope: CaseIterable, Hashable {
        case followed, channelReminders, detection, appearance, schedules

        var title: String {
            switch self {
            case .followed: "关注的主播"
            case .channelReminders: "主播单独提醒"
            case .detection: "全局检测与提醒"
            case .appearance: "软件外观"
            case .schedules: "周表订阅与时间线显示"
            }
        }
    }

    struct Schedule: Codable {
        let url: URL
        let channelID: Int64?
        let updated: Date
        let text: String
        let showsOnTimeline: Bool
    }

    private struct Followed: Codable {
        let uid: Int64
        let roomID: Int64
        let name: String
        let face: String?
        let signature: String?

        init(_ room: Room) {
            uid = room.uid
            roomID = room.roomID
            name = room.name
            face = room.face
            signature = room.signature
        }

        var room: Room {
            Room(uid: uid, roomID: roomID, name: name, title: "", status: 0, started: 0,
                 categoryID: 0, category: "", subcategory: "", face: face, signature: signature)
        }
    }

    private struct ChannelReminder: Codable {
        let uid: Int64
        let alerts: Bool
        let categoryRules: CategoryRules?
    }

    private struct Detection: Codable {
        let interval: Int
        let alerts: Bool
        let sound: Bool
        let categoryRules: CategoryRules
    }

    private var format = "live-watcher-configuration"
    private var version = 1
    private var followed: [Followed]?
    private var channelReminders: [ChannelReminder]?
    private var detection: Detection?
    private var appearance: Appearance?
    private(set) var schedules: [Schedule]?

    var scopes: Set<Scope> {
        var result: Set<Scope> = []
        if followed != nil { result.insert(.followed) }
        if channelReminders != nil { result.insert(.channelReminders) }
        if detection != nil { result.insert(.detection) }
        if appearance != nil { result.insert(.appearance) }
        if schedules != nil { result.insert(.schedules) }
        return result
    }

    var hasStationData: Bool { !scopes.subtracting([.schedules]).isEmpty }

    // The reminder list already contains one entry per followed UID. Exclude
    // server-managed profile fields, live ordering and refreshed calendar data.
    func syncIdentity() throws -> Data {
        guard scopes == Set(Scope.allCases),
              Set(followed?.map(\.uid) ?? []) == Set(channelReminders?.map(\.uid) ?? []) else {
            throw WatchError.message("同步需要包含全部五项且关注与提醒匹配的完整配置。")
        }
        var copy = self
        copy.followed = nil
        copy.channelReminders = channelReminders?.sorted { $0.uid < $1.uid }
        copy.schedules = schedules?.sorted { $0.url.absoluteString < $1.url.absoluteString }.map {
            Schedule(url: $0.url, channelID: $0.channelID, updated: Date(timeIntervalSinceReferenceDate: 0),
                     text: "", showsOnTimeline: $0.showsOnTimeline)
        }
        return try copy.encoded()
    }

    init(scopes: Set<Scope>, station: Station, schedules: [Schedule]?) {
        let prefs = station.preferences
        if scopes.contains(.followed) { followed = station.channels.map { Followed($0.room) } }
        if scopes.contains(.channelReminders) {
            channelReminders = station.channels.map {
                ChannelReminder(uid: $0.id, alerts: $0.alerts, categoryRules: $0.categoryRules)
            }
        }
        if scopes.contains(.detection) {
            detection = Detection(interval: prefs.interval, alerts: prefs.alerts, sound: prefs.sound,
                                  categoryRules: prefs.effectiveRules)
        }
        if scopes.contains(.appearance) { appearance = prefs.appearance }
        if scopes.contains(.schedules) { self.schedules = schedules }
    }

    func selecting(_ scopes: Set<Scope>) -> Self {
        var selected = self
        if !scopes.contains(.followed) { selected.followed = nil }
        if !scopes.contains(.channelReminders) { selected.channelReminders = nil }
        if !scopes.contains(.detection) { selected.detection = nil }
        if !scopes.contains(.appearance) { selected.appearance = nil }
        if !scopes.contains(.schedules) { selected.schedules = nil }
        return selected
    }

    func encoded() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(self)
    }

    static func read(_ data: Data) throws -> Self {
        guard let backup = try? JSONDecoder().decode(Self.self, from: data),
              backup.format == "live-watcher-configuration" else {
            throw WatchError.message("无法读取 Live Watcher 配置文件，文件格式不正确或内容已损坏。")
        }
        guard backup.version == 1 else { throw WatchError.message("此版本的 Live Watcher 无法导入该配置文件。") }
        guard !backup.scopes.isEmpty else { throw WatchError.message("配置文件中没有可导入的项目。") }
        return backup
    }

    func merging(into station: Station, mirror: Bool = false) throws -> (station: Station, skippedReminders: Int) {
        var next = station
        if let followed {
            guard followed.allSatisfy({ $0.uid > 0 && $0.roomID > 0 }),
                  Set(followed.map(\.uid)).count == followed.count else {
                throw WatchError.message("关注列表包含无效或重复的主播。")
            }
            if mirror {
                let ids = Set(followed.map(\.uid))
                next.channels.removeAll { !ids.contains($0.id) }
            }
            let existing = Set(next.channels.map(\.id))
            let now = Date()
            next.channels += followed.filter { !existing.contains($0.uid) }.map {
                Channel(room: $0.room, checked: now, unavailable: true, awaitingFirstCheck: true)
            }
        }
        var skipped = 0
        if let channelReminders {
            guard channelReminders.allSatisfy({ $0.uid > 0 }),
                  Set(channelReminders.map(\.uid)).count == channelReminders.count else {
                throw WatchError.message("单独提醒包含无效或重复的主播。")
            }
            let reminders = Dictionary(uniqueKeysWithValues: channelReminders.map { ($0.uid, $0) })
            skipped = reminders.count
            for index in next.channels.indices {
                guard let reminder = reminders[next.channels[index].id] else { continue }
                next.channels[index].alerts = reminder.alerts
                next.channels[index].categoryRules = reminder.categoryRules
                skipped -= 1
            }
        }
        if let detection {
            guard Preferences.intervalRange.contains(detection.interval) else {
                throw WatchError.message("配置文件中的检测间隔必须在 15–3600 秒之间。")
            }
            next.preferences.interval = detection.interval
            next.preferences.alerts = detection.alerts
            next.preferences.sound = detection.sound
            next.preferences.effectiveRules = detection.categoryRules
        }
        if let appearance {
            guard (12...22).contains(appearance.fontSize) else {
                throw WatchError.message("配置文件中的字号必须在 12–22 pt 之间。")
            }
            next.preferences.appearance = appearance
        }
        return (next, skipped)
    }
}
