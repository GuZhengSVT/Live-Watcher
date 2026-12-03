import SwiftUI

enum SidebarItem: Hashable {
    case live, all, timeline
    case channel(Int64)
}

/// Channel actions shared by cards, the sidebar, menus and the detail page.
struct ChannelActions {
    var showDetail: (Channel) -> Void
    var schedule: (Channel) -> Void
    var configure: (Channel) -> Void
    var toggleAlerts: (Channel) -> Void
    var remove: (Channel) -> Void
}

struct Dashboard: View {
    @ObservedObject var monitor: Monitor
    @Environment(\.watcherAppearance) private var appearance
    @Environment(\.colorScheme) private var colorScheme
    @State private var selection: SidebarItem? = .all
    @State private var query = ""
    @State private var adding = false
    @State private var scheduleChannel: Channel?
    @State private var notificationChannel: Channel?
    @State private var removing: Channel?

    private var theme: AppTheme { AppTheme(palette: appearance.palette, scheme: colorScheme) }

    private var actions: ChannelActions {
        ChannelActions(showDetail: { selection = .channel($0.id) },
                       schedule: { scheduleChannel = $0 },
                       configure: { notificationChannel = $0 },
                       toggleAlerts: { monitor.toggleAlerts(for: $0.id) },
                       remove: { removing = $0 })
    }

    var body: some View {
        let ordered = monitor.station.ordered
        NavigationSplitView {
            DashboardSidebar(monitor: monitor, channels: filter(ordered), selection: $selection, actions: actions)
                .navigationSplitViewColumnWidth(min: 200, ideal: 236, max: 320)
        } detail: {
            detail(ordered: ordered)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(theme.canvas)
        }
        .searchable(text: $query, placement: .toolbar, prompt: selection == .timeline ? "搜索日程" : "搜索 UP 主")
        .scaledFont(.body)
        .tint(theme.accent)
        .frame(minWidth: 780, minHeight: 520)
        .sheet(isPresented: $adding) { FollowSheet(monitor: monitor) }
        .sheet(item: $scheduleChannel) { channel in SchedulePage(channels: ordered, channel: channel) }
        .sheet(item: $notificationChannel) { channel in ChannelNotificationSheet(monitor: monitor, uid: channel.id) }
        .alert("移除「\(removing?.room.displayName ?? "")」？", isPresented: Binding(get: { removing != nil }, set: { if !$0 { removing = nil } }),
               presenting: removing) { channel in
            Button("移除", role: .destructive) { monitor.remove(channel.id) }
            Button("取消", role: .cancel) {}
        } message: { _ in Text("移除后将停止检测该直播间，也不会再收到开播提醒。") }
        .onChange(of: monitor.station.channels.map(\.id)) { _, ids in
            if case let .channel(id) = selection, !ids.contains(id) { selection = .all }
        }
    }

    @ViewBuilder
    private func detail(ordered: [Channel]) -> some View {
        switch selection ?? .all {
        case .live:
            gallery(.live, ordered: ordered)
        case .all:
            gallery(.all, ordered: ordered)
        case .timeline:
            SchedulePage(channels: ordered, channel: nil, query: query)
        case let .channel(id):
            if let channel = ordered.first(where: { $0.id == id }) {
                ChannelDetail(channel: channel, monitor: monitor, actions: actions)
                    .id(id)
                    .toolbar { stationToolbar }
            } else {
                gallery(.all, ordered: ordered)
            }
        }
    }

    private func gallery(_ kind: ChannelGallery.Kind, ordered: [Channel]) -> some View {
        ChannelGallery(kind: kind, channels: filter(ordered), total: ordered.count, query: query,
                       monitor: monitor, actions: actions, add: { adding = true })
            .toolbar { stationToolbar }
    }

    @ToolbarContentBuilder
    private var stationToolbar: some ToolbarContent {
        ToolbarItemGroup(placement: .primaryAction) {
            Button { Task { await monitor.refresh() } } label: {
                if monitor.refreshing {
                    ProgressView().controlSize(.small)
                } else {
                    Label("立即检测", systemImage: "arrow.clockwise")
                }
            }
            .help("立即检测（⌘R）")
            .keyboardShortcut("r", modifiers: .command)
            .disabled(monitor.refreshing || monitor.station.channels.isEmpty)
            Button { adding = true } label: { Label("添加 UP 主", systemImage: "plus") }
                .help("添加 UP 主（⌘N）")
                .keyboardShortcut("n", modifiers: .command)
        }
    }

    private func filter(_ channels: [Channel]) -> [Channel] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, selection != .timeline else { return channels }
        return channels.filter {
            $0.room.displayName.localizedCaseInsensitiveContains(text) ||
                ($0.room.isLive && $0.room.title.localizedCaseInsensitiveContains(text)) ||
                String($0.room.uid) == text || String($0.room.roomID) == text
        }
    }
}

// MARK: - Sidebar

private struct DashboardSidebar: View {
    @ObservedObject var monitor: Monitor
    let channels: [Channel]
    @Binding var selection: SidebarItem?
    let actions: ChannelActions
    @State private var widgetHelp = false

    var body: some View {
        List(selection: $selection) {
            Section {
                Label("正在直播", systemImage: "dot.radiowaves.left.and.right")
                    .badge(monitor.station.live.count)
                    .tag(SidebarItem.live)
                Label("全部关注", systemImage: "person.2")
                    .badge(monitor.station.channels.count)
                    .tag(SidebarItem.all)
                Label("时间线", systemImage: "calendar")
                    .tag(SidebarItem.timeline)
            }
            if !channels.isEmpty {
                Section("UP 主") {
                    ForEach(channels) { channel in
                        SidebarChannelRow(channel: channel)
                            .tag(SidebarItem.channel(channel.id))
                            .contextMenu { ChannelMenuItems(channel: channel, actions: actions, showsDetail: false) }
                    }
                }
            }
        }
        .listStyle(.sidebar)
        .safeAreaInset(edge: .bottom, spacing: 0) { statusBar }
    }

    private var statusBar: some View {
        HStack(spacing: 6) {
            if monitor.refreshing {
                ProgressView().controlSize(.mini)
                Text("正在检测…")
            } else if let date = monitor.station.lastCheck {
                Text("上次检测 " + date.formatted(date: .omitted, time: .standard)).monospacedDigit()
            } else {
                Text("尚未检测")
            }
            Spacer(minLength: 4)
            Button { widgetHelp = true } label: {
                Image(systemName: "rectangle.3.group")
                    .frame(width: 22, height: 22)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            .help("桌面小组件")
            .accessibilityLabel("桌面小组件")
            .popover(isPresented: $widgetHelp, arrowEdge: .top) { WidgetHelp() }
        }
        .scaledFont(.footnote)
        .foregroundStyle(.secondary)
        .lineLimit(1)
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }
}

private struct SidebarChannelRow: View {
    let channel: Channel

    var body: some View {
        let room = channel.room
        HStack(spacing: 8) {
            ChannelAvatar(room: room, size: 22)
            Text(room.displayName).lineLimit(1)
            Spacer(minLength: 4)
            if !channel.alerts {
                Image(systemName: "bell.slash")
                    .imageScale(.small)
                    .foregroundStyle(.tertiary)
                    .help("已关闭开播提醒")
            }
            if channel.isLiveNow {
                Circle().fill(AppTheme.live).frame(width: 7, height: 7)
                    .help("直播中")
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue(channel.isLiveNow ? "直播中" : channel.statusText)
    }
}

private struct WidgetHelp: View {
    private let steps = [
        "右键点按桌面，选择「编辑小组件」。",
        "搜索「Live Watcher」，选取小、中或大尺寸。",
        "点按直播条目即可打开直播间。"
    ]

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("添加桌面小组件", systemImage: "rectangle.3.group").scaledFont(.headline)
            ForEach(Array(steps.enumerated()), id: \.offset) { index, step in
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    Text("\(index + 1)")
                        .scaledFont(.footnote, weight: .bold)
                        .frame(width: 18, height: 18)
                        .background(Circle().fill(.quaternary))
                    Text(step).fixedSize(horizontal: false, vertical: true)
                }
            }
            Text("小组件只显示正在直播的 UP 主，直播较多时可用箭头翻页。")
                .scaledFont(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(18)
        .frame(width: 300, alignment: .leading)
    }
}

// MARK: - Gallery

private struct ChannelGallery: View {
    enum Kind { case live, all }

    let kind: Kind
    let channels: [Channel]
    let total: Int
    let query: String
    @ObservedObject var monitor: Monitor
    let actions: ChannelActions
    let add: () -> Void

    var body: some View {
        let live = channels.filter(\.isLiveNow)
        let others = channels.filter { !$0.isLiveNow }
        Group {
            if total == 0 {
                ContentUnavailableView {
                    Label("还没有关注的 UP 主", systemImage: "person.crop.circle.badge.plus")
                } description: {
                    Text("添加 B 站 UID 或直播间链接，开始接收开播提醒。")
                } actions: {
                    Button("添加 UP 主…", action: add)
                        .buttonStyle(.borderedProminent)
                        .controlSize(.large)
                }
            } else if channels.isEmpty {
                ContentUnavailableView.search(text: query)
            } else if kind == .live && live.isEmpty {
                ContentUnavailableView("当前没有直播", systemImage: "dot.radiowaves.left.and.right",
                                       description: Text("关注的 UP 主开播后会出现在这里。"))
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 36) {
                        if !live.isEmpty {
                            GallerySection(title: "正在直播", count: live.count) {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 260), spacing: 22, alignment: .top)],
                                          alignment: .leading, spacing: 30) {
                                    ForEach(live) { LiveCard(channel: $0, actions: actions) }
                                }
                            }
                        }
                        if kind == .all && !others.isEmpty {
                            GallerySection(title: live.isEmpty ? "全部关注" : "其他关注", count: others.count) {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 128, maximum: 176), spacing: 18, alignment: .top)],
                                          alignment: .leading, spacing: 26) {
                                    ForEach(others) { FollowingTile(channel: $0, actions: actions) }
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 30)
                    .padding(.top, 22)
                    .padding(.bottom, 32)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            if let issue = monitor.issue {
                IssueBanner(text: issue) { monitor.issue = nil }
                    .padding(.horizontal, 30)
                    .padding(.top, 14)
            }
        }
        .navigationTitle(kind == .live ? "正在直播" : "全部关注")
        .navigationSubtitle(subtitle(live: live.count))
    }

    private func subtitle(live: Int) -> String {
        let total = monitor.station.channels.count
        let liveTotal = monitor.station.live.count
        if total == 0 { return "" }
        if kind == .live { return liveTotal == 0 ? "暂无直播" : "\(liveTotal) 场直播" }
        return liveTotal == 0 ? "\(total) 位 UP 主" : "\(total) 位 UP 主 · \(liveTotal) 位直播中"
    }
}

private struct GallerySection<Content: View>: View {
    let title: String
    let count: Int
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(title).scaledFont(.title2)
                Text("\(count)").scaledFont(.title3).foregroundStyle(.tertiary).monospacedDigit()
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            content
        }
    }
}

struct IssueBanner: View {
    let text: String
    let dismiss: () -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 10, style: .continuous)
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Color(nsColor: .systemOrange))
            Text(text).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 8)
            Button(action: dismiss) {
                Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
            .help("关闭")
            .accessibilityLabel("关闭错误提示")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Color(nsColor: .systemOrange).opacity(0.1), in: shape)
        .overlay(shape.strokeBorder(Color(nsColor: .systemOrange).opacity(0.25)))
    }
}

// MARK: - Cards

private struct LiveCard: View {
    let channel: Channel
    let actions: ChannelActions
    @State private var hovering = false

    private var room: Room { channel.room }

    var body: some View {
        VStack(alignment: .leading, spacing: 11) {
            Link(destination: room.webURL) {
                LivePreview(room: room, raised: hovering)
            }
            .buttonStyle(.plain)
            .accessibilityHidden(true)
            HStack(alignment: .top, spacing: 10) {
                Link(destination: room.webURL) {
                    HStack(alignment: .top, spacing: 10) {
                        ChannelAvatar(room: room, size: 34)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(room.displayTitle)
                                .scaledFont(.headline)
                                .lineLimit(2)
                                .multilineTextAlignment(.leading)
                                .fixedSize(horizontal: false, vertical: true)
                            Text(room.displayName).foregroundStyle(.secondary).lineLimit(1)
                            if let meta = room.liveMeta(includingViewers: false) {
                                Text(meta).scaledFont(.subheadline).foregroundStyle(.tertiary).lineLimit(1)
                            }
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .help("打开\(room.displayName)的直播间")
                ChannelMenuButton(channel: channel, actions: actions)
                    .opacity(hovering ? 1 : 0)
            }
        }
        .onHover { hovering = $0 }
        .animation(.easeOut(duration: 0.18), value: hovering)
        .contextMenu { ChannelMenuItems(channel: channel, actions: actions) }
    }
}

private struct FollowingTile: View {
    let channel: Channel
    let actions: ChannelActions
    @State private var hovering = false

    var body: some View {
        let room = channel.room
        Button { actions.showDetail(channel) } label: {
            VStack(spacing: 10) {
                ChannelAvatar(room: room, size: 88)
                    .shadow(color: .black.opacity(hovering ? 0.2 : 0.08), radius: hovering ? 10 : 4, y: hovering ? 5 : 2)
                    .scaleEffect(hovering ? 1.04 : 1)
                VStack(spacing: 3) {
                    HStack(spacing: 4) {
                        Text(room.displayName).scaledFont(.headline).lineLimit(1)
                        if !channel.alerts {
                            Image(systemName: "bell.slash").imageScale(.small).foregroundStyle(.tertiary)
                                .accessibilityLabel("已关闭提醒")
                        }
                    }
                    Text(channel.tileCaption)
                        .scaledFont(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                }
                .padding(.horizontal, 4)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { hovering = $0 }
        .animation(.easeOut(duration: 0.18), value: hovering)
        .contextMenu { ChannelMenuItems(channel: channel, actions: actions) }
        .help(channel.signature ?? room.displayName)
    }
}

struct LivePreview: View {
    let room: Room
    var cornerRadius: CGFloat = 12
    var raised = false

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        Color.clear
            .aspectRatio(16.0 / 9, contentMode: .fit)
            .overlay {
                ArtworkImage(url: room.keyframe, kind: .preview, fallbackURL: room.cover) { image, isCover in
                    image.resizable().scaledToFill()
                        .overlay(alignment: .bottomLeading) {
                            if isCover { OverlayChip(text: "封面 · 非实时").padding(10) }
                        }
                } placeholder: {
                    ZStack {
                        Rectangle().fill(.quaternary)
                        Image(systemName: "play.tv")
                            .font(.system(size: 30, weight: .light))
                            .foregroundStyle(.tertiary)
                    }
                }
            }
            .clipShape(shape)
            .overlay(shape.strokeBorder(Color.primary.opacity(0.08), lineWidth: 0.5))
            .overlay(alignment: .topLeading) { LiveBadge().padding(10) }
            .overlay(alignment: .bottomTrailing) {
                OverlayChip(text: Room.onlineRankLabel(room.onlineRankCount), systemImage: "person.fill")
                    .padding(10)
                    .help("B 站公开在线榜人数，不是累计观看或全量在线人数。")
            }
            .contentShape(shape)
            .scaleEffect(raised ? 1.015 : 1)
            .shadow(color: .black.opacity(raised ? 0.22 : 0.1), radius: raised ? 14 : 5, y: raised ? 7 : 2)
            .help("最近直播画面，非实时播放")
    }
}

struct LiveBadge: View {
    var body: some View {
        Text("直播")
            .scaledFont(.footnote, weight: .bold)
            .foregroundStyle(.white)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(AppTheme.live, in: RoundedRectangle(cornerRadius: 4, style: .continuous))
            .accessibilityLabel("直播中")
    }
}

private struct OverlayChip: View {
    let text: String
    var systemImage: String?

    var body: some View {
        HStack(spacing: 4) {
            if let systemImage { Image(systemName: systemImage).imageScale(.small) }
            Text(text).monospacedDigit()
        }
        .scaledFont(.footnote, weight: .semibold)
        .foregroundStyle(.white)
        .padding(.horizontal, 7)
        .padding(.vertical, 3)
        .background(.ultraThinMaterial, in: Capsule())
        .environment(\.colorScheme, .dark)
    }
}

struct ChannelAvatar: View {
    let room: Room
    let size: CGFloat
    var ring = false

    var body: some View {
        ArtworkImage(url: room.face, kind: .avatar) {
            ZStack {
                LinearGradient(colors: [Color(white: 0.72), Color(white: 0.55)], startPoint: .top, endPoint: .bottom)
                Text(String(room.displayName.prefix(1)))
                    .font(.system(size: size * 0.42, weight: .semibold, design: .rounded))
                    .foregroundStyle(.white)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .overlay(Circle().strokeBorder(Color.primary.opacity(0.08), lineWidth: 0.5))
        .padding(ring ? max(2, size * 0.045) : 0)
        .overlay {
            if ring { Circle().strokeBorder(AppTheme.live, lineWidth: max(1.5, size * 0.03)) }
        }
        .accessibilityHidden(true)
    }
}

private struct ChannelMenuButton: View {
    let channel: Channel
    let actions: ChannelActions

    var body: some View {
        Menu {
            ChannelMenuItems(channel: channel, actions: actions)
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(.secondary)
                .frame(width: 26, height: 26)
                .background(Circle().fill(.quaternary))
                .contentShape(Circle())
        }
        .menuStyle(.button)
        .buttonStyle(.plain)
        .menuIndicator(.hidden)
        .fixedSize()
        .help("更多操作")
        .accessibilityLabel("\(channel.room.displayName)的更多操作")
    }
}

struct ChannelMenuItems: View {
    let channel: Channel
    let actions: ChannelActions
    var showsDetail = true
    @Environment(\.openURL) private var openURL

    var body: some View {
        Button { openURL(channel.room.webURL) } label: { Label("打开直播间", systemImage: "play.rectangle") }
        Button { openURL(channel.room.dynamicURL) } label: { Label("打开 B 站动态", systemImage: "text.bubble") }
        Button { actions.schedule(channel) } label: { Label("周表…", systemImage: "calendar") }
        if showsDetail {
            Button { actions.showDetail(channel) } label: { Label("显示详情", systemImage: "info.circle") }
        }
        Divider()
        Toggle(isOn: Binding(get: { channel.alerts }, set: { _ in actions.toggleAlerts(channel) })) {
            Label("开播提醒", systemImage: "bell")
        }
        Button { actions.configure(channel) } label: { Label("提醒设置…", systemImage: "slider.horizontal.3") }
        Divider()
        Button(role: .destructive) { actions.remove(channel) } label: { Label("移除关注…", systemImage: "trash") }
    }
}

// MARK: - Detail

private struct ChannelDetail: View {
    let channel: Channel
    @ObservedObject var monitor: Monitor
    let actions: ChannelActions
    @EnvironmentObject private var schedules: ScheduleStore
    @Environment(\.openURL) private var openURL
    @Environment(\.watcherAppearance) private var appearance
    @Environment(\.colorScheme) private var colorScheme
    @State private var previewHover = false

    private var room: Room { channel.room }
    private var theme: AppTheme { AppTheme(palette: appearance.palette, scheme: colorScheme) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 30) {
                header
                if channel.isLiveNow { livePanel }
                reminders
                upcoming
                Text(footnote)
                    .scaledFont(.footnote)
                    .foregroundStyle(.tertiary)
                    .textSelection(.enabled)
            }
            .padding(.horizontal, 34)
            .padding(.vertical, 28)
            .frame(maxWidth: 820, alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .navigationTitle(room.displayName)
        .navigationSubtitle(channel.isLiveNow ? "直播中" : channel.statusText)
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 24) {
            ChannelAvatar(room: room, size: 116, ring: channel.isLiveNow)
            VStack(alignment: .leading, spacing: 8) {
                if channel.isLiveNow {
                    LiveBadge()
                } else {
                    Text(channel.statusText)
                        .scaledFont(.footnote, weight: .semibold)
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(Capsule().fill(.quaternary))
                }
                Text(room.displayName)
                    .scaledFont(.largeTitle)
                    .lineLimit(2)
                    .textSelection(.enabled)
                if let signature = channel.signature {
                    Text(signature)
                        .foregroundStyle(.secondary)
                        .lineLimit(4)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                }
                HStack(spacing: 10) {
                    Button { openURL(room.webURL) } label: {
                        Label(channel.isLiveNow ? "观看直播" : "打开直播间",
                              systemImage: channel.isLiveNow ? "play.fill" : "play.rectangle")
                    }
                    .buttonStyle(.borderedProminent)
                    Button { openURL(room.dynamicURL) } label: { Label("动态", systemImage: "text.bubble") }
                        .buttonStyle(.bordered)
                    Button { actions.schedule(channel) } label: { Label("周表", systemImage: "calendar") }
                        .buttonStyle(.bordered)
                    Menu {
                        ChannelMenuItems(channel: channel, actions: actions, showsDetail: false)
                    } label: {
                        Image(systemName: "ellipsis")
                    }
                    .menuIndicator(.hidden)
                    .fixedSize()
                    .help("更多操作")
                }
                .controlSize(.large)
                .padding(.top, 6)
            }
        }
    }

    private var livePanel: some View {
        VStack(alignment: .leading, spacing: 12) {
            DetailHeading("正在直播")
            Button { openURL(room.webURL) } label: {
                LivePreview(room: room, cornerRadius: 14, raised: previewHover)
            }
            .buttonStyle(.plain)
            .frame(maxWidth: 640)
            .onHover { previewHover = $0 }
            .animation(.easeOut(duration: 0.18), value: previewHover)
            .accessibilityLabel("打开直播间")
            VStack(alignment: .leading, spacing: 4) {
                Text(room.displayTitle).scaledFont(.title3, weight: .semibold).textSelection(.enabled)
                if let meta = room.liveMeta(includingViewers: true) {
                    Text(meta).foregroundStyle(.secondary)
                }
            }
        }
    }

    private var reminders: some View {
        let global = monitor.station.preferences
        return VStack(alignment: .leading, spacing: 10) {
            DetailHeading("开播提醒")
            GroupedBox(theme: theme) {
                Toggle(isOn: Binding(get: { channel.alerts }, set: { if $0 != channel.alerts { actions.toggleAlerts(channel) } })) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("此 UP 主的开播提醒")
                        Text(global.alerts ? "开播时发送 macOS 通知。" : "全局开播通知已关闭，此处设置会保留。")
                            .scaledFont(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .toggleStyle(.switch)
                Divider()
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("分区规则")
                        Text(channel.categoryRules == nil ? "跟随全局设置" : "使用自定义分区")
                            .scaledFont(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    Button("提醒设置…") { actions.configure(channel) }
                }
            }
        }
    }

    private var upcoming: some View {
        let feeds = schedules.subscriptions.filter { $0.record.channelID == channel.id }
        let now = Date()
        let start = ScheduleWeek.calendar.startOfDay(for: now)
        let window = DateInterval(start: start, duration: 14 * 86400)
        let entries = feeds.isEmpty ? [] : Array(ScheduleWeek.entries(feeds, in: window).filter { !$0.hasEnded(at: now) }.prefix(5))
        return VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                DetailHeading("近期日程")
                Spacer()
                if !feeds.isEmpty {
                    Button("查看周表") { actions.schedule(channel) }.buttonStyle(.link)
                }
            }
            GroupedBox(theme: theme) {
                if feeds.isEmpty {
                    HStack(spacing: 12) {
                        Image(systemName: "calendar.badge.plus")
                            .font(.system(size: 22))
                            .foregroundStyle(theme.accent)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("尚未关联周表")
                            Text("导入 ICS 订阅后，近期日程会显示在这里。")
                                .scaledFont(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Button("导入订阅…") { actions.schedule(channel) }
                    }
                } else if entries.isEmpty {
                    Text("未来两周暂无日程").foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                } else {
                    ForEach(Array(entries.enumerated()), id: \.element.id) { index, entry in
                        if index > 0 { Divider() }
                        UpcomingRow(entry: entry, now: now, accent: theme.accent)
                    }
                }
            }
        }
    }

    private var footnote: String {
        var parts = ["UID \(room.uid)", "直播间 \(room.roomID)"]
        parts.append((channel.unavailable ? "最近成功检测 " : "最近检测 ") + channel.checked.formatted(date: .abbreviated, time: .shortened))
        return parts.joined(separator: " · ")
    }
}

private struct UpcomingRow: View {
    let entry: ScheduleWeek.Entry
    let now: Date
    let accent: Color

    var body: some View {
        let event = entry.occurrence
        HStack(alignment: .firstTextBaseline, spacing: 14) {
            Text(event.start.formatted(.dateTime.month().day().weekday(.abbreviated).locale(.chineseSimplified)))
                .monospacedDigit()
                .foregroundStyle(.secondary)
                .frame(width: 112, alignment: .leading)
            Text(event.isAllDay ? "全天" : ScheduleFormat.clock.string(from: event.start))
                .monospacedDigit()
                .foregroundStyle(.secondary)
                .frame(width: 48, alignment: .leading)
            Text(event.event.title).lineLimit(2)
            Spacer(minLength: 8)
            if entry.isOngoing(at: now) {
                Text("进行中").scaledFont(.subheadline, weight: .semibold).foregroundStyle(accent)
            }
        }
    }
}

private struct DetailHeading: View {
    let title: String
    init(_ title: String) { self.title = title }

    var body: some View {
        Text(title).scaledFont(.title3, weight: .bold).accessibilityAddTraits(.isHeader)
    }
}

struct GroupedBox<Content: View>: View {
    let theme: AppTheme
    @ViewBuilder let content: Content

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 10, style: .continuous)
        VStack(alignment: .leading, spacing: 10) { content }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(theme.raised, in: shape)
            .overlay(shape.strokeBorder(theme.hairline, lineWidth: 0.5))
    }
}

// MARK: - Model presentation

extension Channel {
    var isLiveNow: Bool { !unavailable && room.isLive }

    var statusText: String { unavailable ? "暂未获取状态" : room.statusLabel }

    var signature: String? {
        let value = room.signature?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return value.isEmpty ? nil : value
    }

    var tileCaption: String {
        if unavailable { return "暂未获取状态" }
        if room.status == 2 { return "轮播中" }
        return signature ?? room.statusLabel
    }
}

extension Room {
    func liveDuration(at now: Date = Date()) -> String? {
        let seconds = Int64(now.timeIntervalSince1970) - started
        guard isLive, started > 0, seconds >= 0, seconds < 7 * 86400 else { return nil }
        let minutes = Int(seconds / 60)
        if minutes < 1 { return "刚刚开播" }
        if minutes < 60 { return "已播 \(minutes) 分钟" }
        let hours = minutes / 60, rest = minutes % 60
        return rest == 0 ? "已播 \(hours) 小时" : "已播 \(hours) 小时 \(rest) 分"
    }

    func liveMeta(includingViewers: Bool) -> String? {
        var parts: [String] = []
        if !subcategory.isEmpty { parts.append(subcategory) }
        if includingViewers { parts.append(Room.onlineRankLabel(onlineRankCount)) }
        if let duration = liveDuration() { parts.append(duration) }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}

extension Locale {
    static let chineseSimplified = Locale(identifier: "zh_CN")
}

enum ScheduleFormat {
    static let clock: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = .autoupdatingCurrent
        formatter.dateFormat = "HH:mm"
        return formatter
    }()
}
