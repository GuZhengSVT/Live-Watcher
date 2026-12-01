import AppKit
import OSLog

@main
@MainActor
final class BackgroundMonitor {
    private let logger = Logger(subsystem: "cn.guzhengsvt.LiveWatcher", category: "background")
    private var timer: Timer?
    private var checking = false

    static func main() {
        let monitor = BackgroundMonitor()
        let workspace = NSWorkspace.shared.notificationCenter
        workspace.addObserver(forName: NSWorkspace.didTerminateApplicationNotification, object: nil, queue: .main) { [weak monitor] notification in
            let app = notification.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication
            guard app?.bundleIdentifier == Bundle.main.bundleIdentifier else { return }
            Task { @MainActor in await monitor?.checkWhenDue() }
        }
        workspace.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [weak monitor] _ in
            Task { @MainActor in await monitor?.checkWhenDue() }
        }
        monitor.schedule(after: 0.1)
        withExtendedLifetime(monitor) { RunLoop.main.run() }
    }

    private func schedule(after delay: TimeInterval) {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: delay, repeats: false) { [weak self] _ in
            Task { @MainActor in await self?.checkWhenDue() }
        }
        timer?.tolerance = min(2, delay / 10)
    }

    private func checkWhenDue() async {
        guard !checking else { return }
        checking = true
        defer { checking = false }

        // Let the window/menu bar process handle detection whenever it is available.
        if let bundleID = Bundle.main.bundleIdentifier,
           NSRunningApplication.runningApplications(withBundleIdentifier: bundleID)
            .contains(where: { $0.processIdentifier != getpid() && !$0.isTerminated }) {
            schedule(after: TimeInterval(Preferences.intervalRange.lowerBound))
            return
        }

        do {
            let station = try StationStore.load()
            let interval = TimeInterval(station.preferences.interval)
            guard !station.channels.isEmpty else {
                schedule(after: TimeInterval(Preferences.intervalRange.lowerBound))
                return
            }
            if let lastCheck = station.lastCheck {
                let elapsed = Date().timeIntervalSince(lastCheck)
                if elapsed >= 0 && elapsed < interval {
                    schedule(after: interval - elapsed)
                    return
                }
            }
            if let failure = try await StationRefresh.check() { logger.error("\(failure)") }
            // Re-read the shared interval on the next check, including after the main app quits.
            schedule(after: interval)
        } catch {
            logger.error("\(error.localizedDescription)")
            schedule(after: TimeInterval(Preferences().interval))
        }
    }
}
