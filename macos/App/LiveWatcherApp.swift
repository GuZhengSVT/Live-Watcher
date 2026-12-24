import AppKit
import SwiftUI

@main
struct LiveWatcherApp: App {
    @NSApplicationDelegateAdaptor(NotificationDelegate.self) private var delegate
    @StateObject private var monitor = Monitor()
    @StateObject private var schedules = ScheduleStore()
    @StateObject private var webDAV = WebDAVSync()
    @Environment(\.openWindow) private var openWindow

    private var appearance: Appearance { monitor.station.preferences.appearance }

    var body: some Scene {
        Window("Live Watcher", id: "station") {
            Dashboard(monitor: monitor)
                .environmentObject(schedules)
                .environment(\.watcherAppearance, appearance)
                .task {
                    monitor.start()
                    schedules.start()
                    webDAV.start(monitor: monitor, schedules: schedules)
                }
                .onReceive(NSWorkspace.shared.notificationCenter.publisher(for: NSWorkspace.didWakeNotification)) { _ in
                    Task { await monitor.refresh() }
                }
                .onOpenURL { url in
                    if let room = RoomRoute.destination(for: url) { NSWorkspace.shared.open(room) }
                }
        }
        .defaultSize(width: 1040, height: 700)
        .windowResizability(.contentMinSize)
        .windowToolbarStyle(.unified)
        Settings {
            SettingsPanel(monitor: monitor)
                .environmentObject(schedules)
                .environmentObject(webDAV)
                .environment(\.watcherAppearance, appearance)
        }
        MenuBarExtra {
            Button("打开 Live Watcher") { openWindow(id: "station"); NSApp.activate(ignoringOtherApps: true) }
            Divider()
            if !monitor.station.live.isEmpty {
                Text("正在直播（\(monitor.station.live.count)）")
                ForEach(monitor.station.live) { channel in
                    Button(channel.room.displayName + " · " + channel.room.displayTitle) {
                        NSWorkspace.shared.open(channel.room.webURL)
                    }
                }
                Divider()
            }
            Button("立即检测") { Task { await monitor.refresh() } }
                .disabled(monitor.station.channels.isEmpty || monitor.refreshing)
            SettingsLink { Text("设置…") }
            Divider()
            Button("退出 Live Watcher") { NSApp.terminate(nil) }
        } label: {
            Label("Live Watcher", systemImage: monitor.station.live.isEmpty ? "antenna.radiowaves.left.and.right" : "dot.radiowaves.left.and.right")
                .task {
                    monitor.start()
                    schedules.start()
                    webDAV.start(monitor: monitor, schedules: schedules)
                }
        }
    }
}
