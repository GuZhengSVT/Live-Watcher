import AppIntents
import ImageIO
import SwiftUI
import WidgetKit

struct StationEntry: TimelineEntry {
    let date: Date
    let page: WidgetLivePage
    var error: String?
    var avatars: [Int64: CGImage] = [:]
    var onlineRankCounts: [Int64: Int] = [:]
    static let example: StationEntry = {
        let room = Room(uid: 1, roomID: 1, name: "Live Watcher 示例", title: "和大家一起听深夜电台",
                        status: 1, started: 1, categoryID: 5, category: "电台", subcategory: "音乐电台", face: nil, onlineRankCount: 128)
        return .init(date: Date(), page: WidgetLivePage(live: [Channel(room: room, checked: Date())],
                                                       pageSize: 1, requestedIndex: 0))
    }()
}

enum WidgetPageSize: String, AppEnum {
    case small, medium, large

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "小组件尺寸"
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .small: "小型", .medium: "中型", .large: "大型"
    ]

    var channelLimit: Int {
        switch self {
        case .small: return 1
        case .medium: return 2
        case .large: return 5
        }
    }

    var savedPage: Int {
        guard let url = try? pageLocation(), let text = try? String(contentsOf: url, encoding: .utf8) else { return 0 }
        return Int(text) ?? 0
    }

    func savePage(_ index: Int) throws {
        try Data(String(index).utf8).write(to: pageLocation(), options: .atomic)
    }

    private func pageLocation() throws -> URL {
        try StationStore.location().deletingLastPathComponent().appendingPathComponent("widget-page-\(rawValue).txt")
    }
}

private extension WidgetFamily {
    var pageSize: WidgetPageSize {
        switch self {
        case .systemSmall: return .small
        case .systemLarge: return .large
        default: return .medium
        }
    }
}

// App Intents looks this type up by name at runtime.
struct ChangeLiveWidgetPage: AppIntent {
    static let title: LocalizedStringResource = "切换直播小组件页码"
    static let openAppWhenRun = false
    static let isDiscoverable = false

    @Parameter(title: "小组件尺寸") var size: WidgetPageSize
    @Parameter(title: "页码") var page: Int

    init() {}
    init(size: WidgetPageSize, page: Int) {
        self.size = size
        self.page = page
    }

    func perform() async throws -> some IntentResult {
        // Save before returning: WidgetKit reloads the timeline after the intent completes.
        try size.savePage(page)
        return .result()
    }
}

struct StationProvider: TimelineProvider {
    func placeholder(in context: Context) -> StationEntry { .example }
    func getSnapshot(in context: Context, completion: @escaping (StationEntry) -> Void) {
        if context.isPreview { completion(.example); return }
        Task { completion(await entry(for: context.family, refresh: false)) }
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<StationEntry>) -> Void) {
        Task {
            let entry = await entry(for: context.family, refresh: true)
            completion(Timeline(entries: [entry], policy: .after(Date().addingTimeInterval(15 * 60))))
        }
    }

    private func entry(for family: WidgetFamily, refresh: Bool) async -> StationEntry {
        let size = family.pageSize
        do {
            var station = try StationStore.load()
            if refresh { await Self.refresh(&station) }
            let page = WidgetLivePage(live: station.live, pageSize: size.channelLimit, requestedIndex: size.savedPage)
            let assets = refresh ? await Self.assets(for: page.channels) : (avatars: [:], counts: [:])
            return .init(date: Date(), page: page, avatars: assets.avatars, onlineRankCounts: assets.counts)
        } catch {
            let page = WidgetLivePage(live: [], pageSize: size.channelLimit, requestedIndex: 0)
            return .init(date: Date(), page: page, error: "暂时无法读取关注列表")
        }
    }

    private static func refresh(_ station: inout Station) async {
        let now = Date()
        let stale = station.channels.filter {
            $0.unavailable || now.timeIntervalSince($0.checked) > Double(station.preferences.interval) + 5
        }.map(\.id)
        // WidgetKit can wake the extension independently of the menu bar process.
        // Keep these observations local so the monitoring process can still detect and notify on transitions.
        for start in stride(from: 0, to: stale.count, by: 40) {
            let batch = Array(stale[start..<min(start + 40, stale.count)])
            let rooms = (try? await Bilibili().rooms(batch)) ?? [:]
            _ = station.merge(rooms, requested: Set(batch), since: now, at: Date())
        }
    }

    private static func assets(for channels: [Channel]) async -> (avatars: [Int64: CGImage], counts: [Int64: Int]) {
        let api = Bilibili()
        // Reuse the shared observation, requesting a missing count only for the current page.
        return await withTaskGroup(of: (Int64, CGImage?, Int?).self) { group in
            for channel in channels {
                let room = channel.room
                group.addTask {
                    async let image = Self.avatar(from: room.face)
                    async let count = room.onlineRankCount == nil ? api.onlineRankCount(for: room) : nil
                    return await (room.id, image, count)
                }
            }
            var avatars: [Int64: CGImage] = [:]
            var counts: [Int64: Int] = [:]
            for await (uid, image, count) in group {
                avatars[uid] = image
                counts[uid] = count
            }
            return (avatars, counts)
        }
    }

    private static func avatar(from face: String?) async -> CGImage? {
        guard let face, var parts = URLComponents(string: face), parts.host != nil,
              parts.scheme == "http" || parts.scheme == "https" else { return nil }
        parts.scheme = "https"
        guard let url = parts.url,
              let (data, response) = try? await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 5)),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: 120
        ] as CFDictionary)
    }
}

struct StationWidgetView: View {
    let entry: StationEntry
    @Environment(\.widgetFamily) private var family

    private var small: Bool { family == .systemSmall }
    private var large: Bool { family == .systemLarge }
    private var page: WidgetLivePage { entry.page }

    var body: some View {
        VStack(alignment: .leading, spacing: small ? 8 : 10) {
            header
            if page.channels.isEmpty {
                emptyState
            } else if small, let first = page.channels.first {
                compactChannel(first)
            } else if !large, page.channels.count == 1, let single = page.channels.first {
                Link(destination: single.room.widgetURL) {
                    featuredMediumChannel(single)
                }
                .buttonStyle(.plain)
                Spacer(minLength: 0)
            } else {
                channelList
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .containerBackground(.background, for: .widget)
        .widgetURL(small ? page.channels.first?.room.widgetURL : nil)
    }

    private var header: some View {
        HStack(spacing: 6) {
            Image(systemName: "dot.radiowaves.left.and.right")
                .font(.system(size: small ? 11 : 12, weight: .bold))
                .foregroundStyle(page.channels.isEmpty ? AnyShapeStyle(.secondary) : AnyShapeStyle(AppTheme.live))
                .widgetAccentable()
            Text(page.channels.isEmpty ? "Live Watcher" : (small ? "直播" : "正在直播"))
                .font(.system(size: small ? 12 : 13, weight: .semibold))
                .lineLimit(1)
            Spacer(minLength: 4)
            if !small && !page.channels.isEmpty {
                Text("\(page.liveCount) 场")
                    .font(.system(size: 12, weight: .medium))
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
            }
            if page.pageCount > 1 {
                pager
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private var emptyState: some View {
        VStack(alignment: .leading, spacing: 4) {
            Spacer(minLength: 0)
            Image(systemName: "dot.radiowaves.left.and.right")
                .font(.system(size: small ? 20 : 24, weight: .light))
                .foregroundStyle(.tertiary)
                .padding(.bottom, 2)
            Text(entry.error ?? (small ? "暂无直播" : "当前没有直播"))
                .font(.system(size: small ? 14 : 15, weight: .semibold))
            Text("点按打开 Live Watcher")
                .font(.system(size: small ? 11 : 12))
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var channelList: some View {
        VStack(alignment: .leading, spacing: large ? 8 : 7) {
            ForEach(Array(page.channels.enumerated()), id: \.element.id) { index, channel in
                if index > 0 {
                    Divider().opacity(0.45)
                }
                Link(destination: channel.room.widgetURL) {
                    channelRow(channel)
                }
                .buttonStyle(.plain)
            }
            Spacer(minLength: 0)
        }
    }

    private var pager: some View {
        HStack(spacing: 1) {
            pageButton(previous: true)
            Text("\(page.index + 1)/\(page.pageCount)")
                .font(.system(size: 11, weight: .medium))
                .monospacedDigit()
                .foregroundStyle(.secondary)
                .accessibilityLabel("第 \(page.index + 1) 页，共 \(page.pageCount) 页")
            pageButton(previous: false)
        }
        .fixedSize()
    }

    private func pageButton(previous: Bool) -> some View {
        let target = page.index + (previous ? -1 : 1)
        let enabled = (0..<page.pageCount).contains(target)
        return Button(intent: ChangeLiveWidgetPage(size: family.pageSize, page: target)) {
            Image(systemName: previous ? "chevron.backward" : "chevron.forward")
                .font(.system(size: 10, weight: .semibold))
                .frame(width: 18, height: 18)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .foregroundStyle(enabled ? Color.primary : Color.primary.opacity(0.25))
        .disabled(!enabled)
        .accessibilityLabel(previous ? Text("上一页") : Text("下一页"))
    }

    @ViewBuilder
    private func compactChannel(_ channel: Channel) -> some View {
        HStack(spacing: 8) {
            avatar(channel, size: 36, ring: true)
            VStack(alignment: .leading, spacing: 2) {
                Text(channel.room.displayName)
                    .font(.system(size: 13, weight: .semibold))
                    .lineLimit(1)
                countLabel(channel)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(.secondary)
                    .minimumScaleFactor(0.8)
            }
            Spacer(minLength: 0)
        }
        Spacer(minLength: 2)
        Text(channel.room.displayTitle)
            .font(.system(size: 14, weight: .semibold))
            .lineLimit(page.pageCount > 1 ? 2 : 3)
            .multilineTextAlignment(.leading)
    }

    private func featuredMediumChannel(_ channel: Channel) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Divider().opacity(0.45)
            Spacer(minLength: 0)
            HStack(spacing: 12) {
                avatar(channel, size: 48, ring: true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(channel.room.displayTitle)
                        .font(.system(size: 15, weight: .semibold))
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    HStack(spacing: 6) {
                        Text(channel.room.displayName).lineLimit(1)
                        if !channel.room.subcategory.isEmpty {
                            Text("· \(channel.room.subcategory)").lineLimit(1)
                        }
                        Spacer(minLength: 4)
                        countLabel(channel).fixedSize(horizontal: true, vertical: false)
                    }
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
                }
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(.tertiary)
            }
            Spacer(minLength: 0)
        }
        .contentShape(Rectangle())
    }

    private func channelRow(_ channel: Channel) -> some View {
        HStack(spacing: 10) {
            avatar(channel, size: large ? 38 : 34, ring: false)
            VStack(alignment: .leading, spacing: 2) {
                Text(channel.room.displayTitle)
                    .font(.system(size: large ? 14 : 13, weight: .semibold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.9)
                HStack(spacing: 6) {
                    Text(channel.room.displayName).lineLimit(1)
                    Spacer(minLength: 4)
                    countLabel(channel).fixedSize(horizontal: true, vertical: false)
                }
                .font(.system(size: large ? 12 : 11))
                .foregroundStyle(.secondary)
            }
            Image(systemName: "chevron.right")
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(.tertiary)
        }
        .contentShape(Rectangle())
    }

    private func countLabel(_ channel: Channel) -> some View {
        HStack(spacing: 3) {
            Image(systemName: "person.fill").imageScale(.small)
            Text(Room.onlineRankLabel(channel.room.onlineRankCount ?? entry.onlineRankCounts[channel.id]))
                .monospacedDigit()
        }
        .lineLimit(1)
        .accessibilityHint("B 站公开在线榜人数")
    }

    private func avatar(_ channel: Channel, size: CGFloat, ring: Bool) -> some View {
        Group {
            if let photo = entry.avatars[channel.id] {
                Image(decorative: photo, scale: 2).resizable().scaledToFill()
            } else {
                ZStack {
                    LinearGradient(colors: [Color(white: 0.72), Color(white: 0.55)], startPoint: .top, endPoint: .bottom)
                    Text(String(channel.room.displayName.prefix(1)))
                        .font(.system(size: size * 0.42, weight: .semibold, design: .rounded))
                        .foregroundStyle(.white)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .overlay(Circle().strokeBorder(Color.primary.opacity(0.1), lineWidth: 0.5))
        .padding(ring ? 2.5 : 0)
        .overlay {
            if ring {
                Circle().strokeBorder(AppTheme.live, lineWidth: 1.75)
                    .widgetAccentable()
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if !ring {
                Circle()
                    .fill(AppTheme.live)
                    .frame(width: 8, height: 8)
                    .overlay(Circle().strokeBorder(Color(nsColor: .windowBackgroundColor), lineWidth: 1.5))
                    .widgetAccentable()
            }
        }
        .accessibilityHidden(true)
    }
}

@main
struct LiveWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "LiveWatcherStation", provider: StationProvider()) { entry in StationWidgetView(entry: entry) }
            .configurationDisplayName("Live Watcher")
            .description("查看关注的 UP 主正在进行的直播，可翻页浏览。")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
