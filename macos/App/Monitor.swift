import AppKit
import Combine
import ServiceManagement
import UserNotifications

@MainActor
final class Monitor: ObservableObject {
    @Published private(set) var station = Station()
    @Published private(set) var refreshing = false
    @Published private(set) var areas = LiveArea.defaults
    @Published private(set) var authorization = UNAuthorizationStatus.notDetermined
    @Published private(set) var backgroundStatus = SMAppService.Status.notRegistered
    @Published private(set) var backgroundError: String?
    @Published var issue: String?
    private let api = Bilibili()
    private let backgroundService = SMAppService.agent(plistName: "cn.guzhengsvt.LiveWatcher.Background.plist")
    private var timer: Timer?
    private var started = false
    private var readable = false

    func start() {
        guard !started else { return }
        started = true
        do { station = try StationStore.load(); readable = true }
        catch { issue = error.localizedDescription }
        applyAppearance()
        checkBackgroundStatus()
        schedule()
        Task { await refresh(); await checkAuthorization() }
    }

    private func applyAppearance() {
        NSApp.appearance = switch station.preferences.appearance.mode {
        case .system: nil
        case .light: NSAppearance(named: .aqua)
        case .dark: NSAppearance(named: .darkAqua)
        }
    }

    private func schedule() {
        timer?.invalidate()
        guard !station.channels.isEmpty else { return }
        let timer = Timer(timeInterval: TimeInterval(station.preferences.interval), repeats: true) { [weak self] _ in
            Task { @MainActor in await self?.refresh() }
        }
        timer.tolerance = min(2, timer.timeInterval / 10)
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    private func apply(_ next: Station) {
        guard station != next else { return }
        let reschedule = next.preferences.interval != station.preferences.interval || next.channels.isEmpty != station.channels.isEmpty
        let appearanceChanged = next.preferences.appearance.mode != station.preferences.appearance.mode
        station = next
        if appearanceChanged { applyAppearance() }
        if reschedule { schedule() }
    }

    private func commit<Value>(_ change: (inout Station) throws -> Value) throws
        -> (before: Station, after: Station, value: Value) {
        guard readable else { throw WatchError.message("无法读取现有关注列表，请重新打开应用。") }
        let result = try StationStore.update(change)
        apply(result.after)
        return result
    }

    private func edit(_ change: (inout Station) -> Void) {
        do { _ = try commit(change) }
        catch { issue = error.localizedDescription }
    }

    func follow(_ input: String) async throws {
        let room = try await api.resolve(FollowTarget(input))
        let (_, next, _) = try commit { state in
            guard !state.channels.contains(where: { $0.id == room.id }) else {
                throw WatchError.message("已关注「\(room.displayName)」。")
            }
            let now = Date()
            state.channels.append(Channel(room: room, checked: now))
            state.lastCheck = now
        }
        StationRefresh.reloadWidget()
        if next.preferences.alerts { Task { await requestAuthorizationIfNeeded() } }
    }

    func remove(_ uid: Int64) {
        do {
            let (before, after, _) = try commit { $0.channels.removeAll { $0.id == uid } }
            if before != after { StationRefresh.reloadWidget() }
        } catch { issue = error.localizedDescription }
    }

    func toggleAlerts(for uid: Int64) {
        edit { state in
            guard let index = state.channels.firstIndex(where: { $0.id == uid }) else { return }
            state.channels[index].alerts.toggle()
        }
    }

    func setCategoryRules(_ rules: CategoryRules?, for uid: Int64) {
        edit { state in
            guard let index = state.channels.firstIndex(where: { $0.id == uid }) else { return }
            state.channels[index].categoryRules = rules
        }
    }

    func configure(_ change: (inout Preferences) -> Void) {
        do {
            let (before, after, _) = try commit { change(&$0.preferences) }
            if !before.preferences.alerts && after.preferences.alerts {
                Task { await requestAuthorizationIfNeeded() }
            }
        } catch { issue = error.localizedDescription }
    }

    func configurationState() throws -> Station {
        start()
        guard readable else { throw WatchError.message(issue ?? "无法读取当前配置。") }
        return try StationStore.load()
    }

    func importConfiguration(_ backup: ConfigurationBackup, mirror: Bool = false) throws -> Int {
        start()
        let (before, after, skippedReminders) = try commit { state in
            let result = try backup.merging(into: state, mirror: mirror)
            state = result.station
            return result.skippedReminders
        }
        let previous = Set(before.channels.map(\.id))
        let addedChannels = after.channels.contains { !previous.contains($0.id) }
        let requestAuthorization = after.preferences.alerts && (addedChannels || !before.preferences.alerts)
        if requestAuthorization { Task { await requestAuthorizationIfNeeded() } }
        if before.channels != after.channels { StationRefresh.reloadWidget() }
        if addedChannels { Task { await refresh() } }
        return skippedReminders
    }

    func refresh() async {
        guard !refreshing, !station.channels.isEmpty else { return }
        refreshing = true
        defer { refreshing = false }
        do {
            let failure = try await StationRefresh.check(onUpdate: apply)
            issue = failure ?? (station.channels.contains(where: \.unavailable)
                ? "部分直播间暂未返回状态，将在下次检测时重试。" : nil)
        } catch {
            issue = error.localizedDescription
        }
    }

    func checkBackgroundStatus() {
        let status = backgroundService.status
        if status != backgroundStatus { backgroundError = nil }
        backgroundStatus = status
    }

    func setBackgroundDetection(_ enabled: Bool) {
        backgroundError = nil
        do {
            if enabled { try backgroundService.register() }
            else { try backgroundService.unregister() }
        } catch {
            checkBackgroundStatus()
            if !enabled || backgroundStatus != .requiresApproval {
                backgroundError = error.localizedDescription
            }
        }
        checkBackgroundStatus()
        if enabled && station.preferences.alerts { Task { await requestAuthorizationIfNeeded() } }
    }

    func openBackgroundSettings() {
        SMAppService.openSystemSettingsLoginItems()
    }

    func loadSettings() async {
        checkBackgroundStatus()
        await checkAuthorization()
        if let current = try? await api.areas(), !current.isEmpty { areas = current }
    }

    func checkAuthorization() async {
        authorization = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    func requestAuthorizationIfNeeded() async {
        await checkAuthorization()
        if authorization == .notDetermined {
            do { _ = try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) }
            catch { issue = error.localizedDescription }
            await checkAuthorization()
        }
    }
}

final class NotificationDelegate: NSObject, NSApplicationDelegate, UNUserNotificationCenterDelegate {
    func applicationWillFinishLaunching(_ notification: Notification) {
        UNUserNotificationCenter.current().delegate = self
    }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard response.actionIdentifier == UNNotificationDefaultActionIdentifier,
              let id = response.notification.request.content.userInfo["room"] as? NSNumber, id.int64Value > 0,
              let url = URL(string: "https://live.bilibili.com/\(id.int64Value)") else { return }
        _ = await MainActor.run { NSWorkspace.shared.open(url) }
    }
}
