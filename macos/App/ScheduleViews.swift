import SwiftUI

struct SchedulePage: View {
    let channels: [Channel]
    let channel: Channel?
    var query: String = ""
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.watcherAppearance) private var appearance
    @Environment(\.colorScheme) private var scheme
    @State private var selectedWeek: Date?
    @State private var showingPast = false
    @State private var choosingSources = false
    @State private var adding = false
    @State private var editing: ScheduleSubscription?

    private var theme: AppTheme { AppTheme(palette: appearance.palette, scheme: scheme) }
    private var feeds: [ScheduleSubscription] {
        store.subscriptions.filter { channel == nil || $0.record.channelID == channel?.id }
    }
    private var syncing: Bool { feeds.contains { store.refreshing.contains($0.id) } }
    private var timeZoneLabel: String {
        TimeZone.current.localizedName(for: .shortGeneric, locale: .chineseSimplified) ?? TimeZone.current.identifier
    }

    var body: some View {
        let content = TimelineView(.everyMinute) { clock in page(at: clock.date) }
            .scaledFont(.body)
            .tint(theme.accent)
            .sheet(isPresented: $adding) { SubscriptionEditor(channels: channels, channel: channel, feed: nil) }
            .sheet(item: $editing) { feed in SubscriptionEditor(channels: channels, channel: channel, feed: feed) }
        if channel == nil {
            content
                .navigationTitle("时间线")
                .navigationSubtitle(syncing ? "正在同步…" : "按\(timeZoneLabel)显示")
                .toolbar { timelineToolbar }
        } else {
            content
                .frame(width: 640, height: 580)
                .onExitCommand { dismiss() }
        }
    }

    // MARK: Layout

    private func page(at now: Date) -> some View {
        let week = ScheduleWeek.interval(containing: selectedWeek ?? now)
        let visible = channel == nil ? feeds.filter(store.showsOnTimeline) : feeds
        return VStack(spacing: 0) {
            if channel != nil {
                sheetHeader
                Divider()
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    if !feeds.isEmpty { weekHeader(week, now: now) }
                    notices(visible)
                    if feeds.isEmpty {
                        ContentUnavailableView {
                            Label(channel == nil ? "还没有订阅日程" : "这位 UP 主还没有周表", systemImage: "calendar")
                        } description: {
                            Text("导入 ICS 订阅链接后，日程会显示在这里。")
                        } actions: {
                            Button("导入订阅…") { adding = true }
                                .buttonStyle(.borderedProminent)
                                .disabled(store.storageError != nil)
                        }
                        .padding(.top, 40)
                    } else if visible.isEmpty {
                        ContentUnavailableView("时间线未选择周表", systemImage: "line.3.horizontal.decrease.circle",
                                               description: Text("在「显示主播」中勾选要查看的周表。"))
                            .padding(.top, 40)
                    } else {
                        agenda(entries: filtered(ScheduleWeek.entries(visible, in: week)), week: week, now: now)
                    }
                }
                .padding(.horizontal, channel == nil ? 30 : 24)
                .padding(.vertical, 22)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .id(week.start)
            if channel != nil {
                Divider()
                sheetFooter
            }
        }
    }

    private var sheetHeader: some View {
        HStack(spacing: 12) {
            if let channel { ChannelAvatar(room: channel.room, size: 36) }
            VStack(alignment: .leading, spacing: 1) {
                Text("周表").scaledFont(.title3, weight: .bold)
                if let channel {
                    Text(channel.room.displayName).scaledFont(.subheadline).foregroundStyle(.secondary)
                }
            }
            Spacer()
            if !feeds.isEmpty {
                Menu("管理订阅") { manageItems }.fixedSize()
            }
            Button { adding = true } label: { Label("导入订阅", systemImage: "plus") }
                .disabled(store.storageError != nil)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
    }

    private var sheetFooter: some View {
        HStack(spacing: 10) {
            if !feeds.isEmpty {
                Button { Task { await store.refresh(channelID: channel?.id) } } label: {
                    Label(syncing ? "同步中…" : "刷新日程", systemImage: "arrow.clockwise")
                }
                .disabled(syncing)
                Text("按\(timeZoneLabel)显示")
                    .scaledFont(.subheadline)
                    .foregroundStyle(.secondary)
                    .help(TimeZone.current.identifier)
            }
            Spacer()
            Button("完成") { dismiss() }.keyboardShortcut(.defaultAction)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 12)
    }

    @ToolbarContentBuilder
    private var timelineToolbar: some ToolbarContent {
        ToolbarItemGroup(placement: .primaryAction) {
            Button { Task { await store.refresh(channelID: nil) } } label: {
                if syncing {
                    ProgressView().controlSize(.small)
                } else {
                    Label("刷新日程", systemImage: "arrow.clockwise")
                }
            }
            .help("刷新日程（⌘R）")
            .keyboardShortcut("r", modifiers: .command)
            .disabled(feeds.isEmpty || syncing)
            Button { choosingSources.toggle() } label: {
                let filtering = feeds.contains { !store.showsOnTimeline($0) }
                Label("显示主播", systemImage: filtering ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle")
            }
            .help("选择在时间线中显示的周表")
            .disabled(feeds.isEmpty)
            .popover(isPresented: $choosingSources, arrowEdge: .bottom) { timelineSettings }
            Menu { manageItems } label: { Label("管理订阅", systemImage: "list.bullet") }
                .help("管理订阅")
                .disabled(feeds.isEmpty)
            Button { adding = true } label: { Label("导入订阅", systemImage: "plus") }
                .help("导入 ICS 订阅")
                .disabled(store.storageError != nil)
        }
    }

    @ViewBuilder
    private var manageItems: some View {
        ForEach(feeds) { feed in
            let owner = feed.displayName(channels: channels)
            Button(owner == feed.name ? feed.name : owner + " · " + feed.name) { editing = feed }
        }
    }

    private func weekHeader(_ week: DateInterval, now: Date) -> some View {
        let calendar = ScheduleWeek.calendar
        let last = week.end.addingTimeInterval(-1)
        let sameMonth = calendar.isDate(week.start, equalTo: last, toGranularity: .month)
        let range = week.start.formatted(.dateTime.month().day().locale(.chineseSimplified)) + " – " +
            last.formatted((sameMonth ? Date.FormatStyle().day() : Date.FormatStyle().month().day()).locale(.chineseSimplified))
        let isCurrent = week.contains(now) && week.end != now
        let caption = week.start.formatted(.dateTime.year().locale(.chineseSimplified)) +
            " · 第 \(calendar.component(.weekOfYear, from: week.start)) 周" + (isCurrent ? " · 本周" : "")
        return HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 2) {
                Text(range).scaledFont(channel == nil ? .title : .title2).monospacedDigit()
                Text(caption).foregroundStyle(.secondary)
            }
            Spacer()
            ControlGroup {
                Button { moveWeek(-1, from: week.start, now: now) } label: {
                    Label("上一周", systemImage: "chevron.left").labelStyle(.iconOnly)
                }
                .help("上一周")
                Button("本周") {
                    selectedWeek = nil
                    showingPast = false
                }
                .disabled(isCurrent)
                Button { moveWeek(1, from: week.start, now: now) } label: {
                    Label("下一周", systemImage: "chevron.right").labelStyle(.iconOnly)
                }
                .help("下一周")
            }
            .fixedSize()
        }
    }

    @ViewBuilder
    private func notices(_ visible: [ScheduleSubscription]) -> some View {
        if let error = store.storageError {
            notice(error)
        }
        ForEach(visible) { feed in
            if let error = store.errors[feed.id] {
                notice("\(feed.displayName(channels: channels)) 更新失败 · \(error)")
            }
        }
    }

    private func notice(_ text: String) -> some View {
        Label {
            Text(text).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
        } icon: {
            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Color(nsColor: .systemOrange))
        }
        .scaledFont(.callout)
        .foregroundStyle(.secondary)
    }

    private var timelineSettings: some View {
        let choices = Dictionary(grouping: feeds, by: \.timelineSourceID).compactMap(\.value.first).sorted {
            $0.displayName(channels: channels).localizedStandardCompare($1.displayName(channels: channels)) == .orderedAscending
        }
        return VStack(alignment: .leading, spacing: 10) {
            Text("在时间线中显示").scaledFont(.headline)
            ViewThatFits(in: .vertical) {
                sourceToggles(choices)
                ScrollView { sourceToggles(choices) }
            }
            Divider()
            Button("全部显示") {
                for feed in choices { store.setTimelineVisible(true, for: feed) }
            }
            .disabled(choices.allSatisfy(store.showsOnTimeline))
        }
        .padding(16)
        .frame(width: 270, alignment: .leading)
        .frame(maxHeight: 380)
    }

    private func sourceToggles(_ choices: [ScheduleSubscription]) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(choices, id: \.timelineSourceID) { feed in
                Toggle(isOn: Binding(get: { store.showsOnTimeline(feed) },
                                     set: { store.setTimelineVisible($0, for: feed) })) {
                    HStack(spacing: 7) {
                        Circle().fill(color(for: feed)).frame(width: 8, height: 8)
                        Text(feed.displayName(channels: channels))
                    }
                    .padding(.vertical, 3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .toggleStyle(.checkbox)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    // MARK: Agenda

    private func filtered(_ entries: [ScheduleWeek.Entry]) -> [ScheduleWeek.Entry] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard channel == nil, !text.isEmpty else { return entries }
        return entries.filter {
            $0.occurrence.event.title.localizedCaseInsensitiveContains(text) ||
                $0.source.displayName(channels: channels).localizedCaseInsensitiveContains(text)
        }
    }

    private func moveWeek(_ direction: Int, from start: Date, now: Date) {
        let target = ScheduleWeek.calendar.date(byAdding: .weekOfYear, value: direction, to: start)
        selectedWeek = target == ScheduleWeek.interval(containing: now).start ? nil : target
        showingPast = false
    }

    @ViewBuilder
    private func agenda(entries: [ScheduleWeek.Entry], week: DateInterval, now: Date) -> some View {
        let current = week.start <= now && now < week.end
        if entries.isEmpty {
            if !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && channel == nil {
                ContentUnavailableView.search(text: query).padding(.top, 40)
            } else {
                ContentUnavailableView("这一周暂无日程", systemImage: "calendar",
                                       description: Text("可以切换到其他周，或刷新订阅。"))
                    .padding(.top, 40)
            }
        } else if current {
            let remaining = entries.filter { !$0.hasEnded(at: now) }
            let past = entries.filter { $0.hasEnded(at: now) }
            nowIndicator(now)
            if remaining.isEmpty {
                Text("本周后续暂无日程").foregroundStyle(.secondary).padding(.leading, 70)
            } else {
                days(remaining, starting: ScheduleWeek.calendar.startOfDay(for: now), until: week.end,
                     showEmpty: channel != nil, now: now)
            }
            if !past.isEmpty {
                DisclosureGroup(isExpanded: $showingPast) {
                    days(past, starting: week.start, until: week.end, showEmpty: false, now: nil)
                        .padding(.top, 12)
                } label: {
                    Text("已结束（\(past.count)）").foregroundStyle(.secondary)
                }
                .padding(.top, 4)
            }
        } else {
            days(entries, starting: week.start, until: week.end, showEmpty: channel != nil, now: nil)
        }
    }

    private func nowIndicator(_ now: Date) -> some View {
        HStack(spacing: 8) {
            Text("现在 " + ScheduleFormat.clock.string(from: now))
                .scaledFont(.subheadline, weight: .semibold)
                .monospacedDigit()
                .foregroundStyle(.white)
                .padding(.horizontal, 7)
                .padding(.vertical, 2)
                .background(AppTheme.live, in: Capsule())
            Rectangle().fill(AppTheme.live).frame(height: 1)
        }
        .accessibilityElement(children: .combine)
    }

    private func days(_ entries: [ScheduleWeek.Entry], starting firstDay: Date, until end: Date,
                      showEmpty: Bool, now: Date?) -> some View {
        let calendar = ScheduleWeek.calendar
        let count = calendar.dateComponents([.day], from: firstDay, to: end).day ?? 0
        return VStack(alignment: .leading, spacing: 20) {
            ForEach(0..<count, id: \.self) { offset in
                let day = calendar.date(byAdding: .day, value: offset, to: firstDay)!
                let nextDay = calendar.date(byAdding: .day, value: 1, to: day)!
                let rows = entries.filter {
                    let start = $0.occurrence.start
                    if channel == nil { return max(start, firstDay) >= day && start < nextDay }
                    return start < nextDay && (start >= day || $0.occurrence.end > day)
                }
                if showEmpty || !rows.isEmpty {
                    HStack(alignment: .top, spacing: 16) {
                        DayBadge(day: day, isToday: calendar.isDateInToday(day), accent: theme.accent)
                        VStack(alignment: .leading, spacing: 8) {
                            if rows.isEmpty {
                                Text("暂无日程").foregroundStyle(.tertiary).padding(.top, 6)
                            }
                            ForEach(rows) { entry in
                                EventRow(title: entry.occurrence.event.title,
                                         time: timeLabel(entry, day: day),
                                         source: channel == nil ? entry.source.displayName(channels: channels) : nil,
                                         color: color(for: entry.source),
                                         ongoing: now.map { entry.isOngoing(at: $0) && calendar.isDate($0, inSameDayAs: day) } ?? false,
                                         ended: now == nil)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
            }
        }
    }

    private func timeLabel(_ entry: ScheduleWeek.Entry, day: Date) -> String {
        let event = entry.occurrence
        let calendar = ScheduleWeek.calendar
        func shortDate(_ date: Date) -> String { date.formatted(.dateTime.month().day().locale(.chineseSimplified)) }
        if event.isAllDay {
            let last = max(event.start, event.end.addingTimeInterval(-1))
            return calendar.isDate(event.start, inSameDayAs: last) ? "全天" : "全天 · \(shortDate(event.start)) – \(shortDate(last))"
        }
        func time(_ date: Date) -> String {
            let clock = ScheduleFormat.clock.string(from: date)
            return calendar.isDate(date, inSameDayAs: day) ? clock : shortDate(date) + " " + clock
        }
        return event.end > event.start ? time(event.start) + " – " + time(event.end) : time(event.start)
    }

    /// Calendar-style colour per timeline source; a single UP 主's sheet uses the accent.
    private func color(for feed: ScheduleSubscription) -> Color {
        guard channel == nil else { return theme.accent }
        let colors: [Color] = [.blue, .purple, .pink, .orange, .teal, .green, .indigo, .cyan, .brown, .mint]
        var hash: UInt32 = 5381
        for byte in feed.timelineSourceID.utf8 { hash = hash &* 33 &+ UInt32(byte) }
        return colors[Int(hash % UInt32(colors.count))]
    }
}

private struct DayBadge: View {
    let day: Date
    let isToday: Bool
    let accent: Color

    var body: some View {
        VStack(spacing: 3) {
            Text(day.formatted(.dateTime.weekday(.abbreviated).locale(.chineseSimplified)))
                .scaledFont(.subheadline, weight: .medium)
                .foregroundStyle(isToday ? accent : .secondary)
            Text(day.formatted(.dateTime.day(.defaultDigits)))
                .scaledFont(.title2, weight: .semibold)
                .monospacedDigit()
                .foregroundStyle(isToday ? Color.white : Color.primary)
                .frame(minWidth: 36, minHeight: 36)
                .background { if isToday { Circle().fill(accent) } }
        }
        .frame(width: 54)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(day.formatted(.dateTime.month().day().weekday(.wide).locale(.chineseSimplified)) + (isToday ? "，今天" : ""))
        .accessibilityAddTraits(.isHeader)
    }
}

private struct EventRow: View {
    let title: String
    let time: String
    let source: String?
    let color: Color
    let ongoing: Bool
    let ended: Bool

    var body: some View {
        HStack(spacing: 0) {
            Capsule().fill(color).frame(width: 4).padding(.vertical, 7).padding(.leading, 6)
            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(title).scaledFont(.headline).lineLimit(2).fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 8)
                    if ongoing {
                        HStack(spacing: 4) {
                            Circle().fill(AppTheme.live).frame(width: 6, height: 6)
                            Text("进行中")
                        }
                        .scaledFont(.subheadline, weight: .semibold)
                        .foregroundStyle(AppTheme.live)
                    }
                }
                HStack(spacing: 6) {
                    Text(time).monospacedDigit()
                    if let source {
                        Text("·")
                        Text(source).lineLimit(1)
                    }
                }
                .scaledFont(.subheadline)
                .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(color.opacity(ongoing ? 0.2 : 0.11), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .opacity(ended ? 0.7 : 1)
        .accessibilityElement(children: .combine)
    }
}

private struct SubscriptionEditor: View {
    let channels: [Channel]
    let channel: Channel?
    let feed: ScheduleSubscription?
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.watcherAppearance) private var appearance
    @Environment(\.colorScheme) private var scheme
    @State private var input: String
    @State private var selected: Int64?
    @State private var working = false
    @State private var removing = false
    @State private var error: String?
    @FocusState private var focused: Bool

    init(channels: [Channel], channel: Channel?, feed: ScheduleSubscription?) {
        self.channels = channels
        self.channel = channel
        self.feed = feed
        _input = State(initialValue: feed?.record.url.absoluteString ?? "")
        _selected = State(initialValue: channel?.id ?? feed?.record.channelID)
    }

    var body: some View {
        let theme = AppTheme(palette: appearance.palette, scheme: scheme)
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .top, spacing: 14) {
                Image(systemName: "calendar.badge.plus")
                    .font(.system(size: 30))
                    .foregroundStyle(theme.accent)
                    .frame(width: 40)
                VStack(alignment: .leading, spacing: 4) {
                    Text(feed == nil ? "导入 ICS 订阅" : "编辑订阅").scaledFont(.title2)
                    Text("支持 https:// 与 webcal:// 开头的日历链接，日程按本机时区显示。")
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            VStack(alignment: .leading, spacing: 10) {
                TextField("订阅链接", text: $input, prompt: Text("https://…/schedule.ics"))
                    .textFieldStyle(.roundedBorder)
                    .controlSize(.large)
                    .focused($focused)
                    .onSubmit { save() }
                if let channel {
                    LabeledContent("关联 UP 主", value: channel.room.displayName)
                } else {
                    Picker("关联 UP 主", selection: $selected) {
                        Text("独立订阅").tag(nil as Int64?)
                        ForEach(channels) { channel in Text(channel.room.displayName).tag(Optional(channel.id)) }
                        if let id = feed?.record.channelID, !channels.contains(where: { $0.id == id }) {
                            Text("UID \(id)").tag(Optional(id))
                        }
                    }
                }
                if feed == nil && (channel == nil || channel?.room.roomID == 25034104) {
                    Button("使用明前奶绿的示例周表") {
                        input = "https://laplace.live/schedule.ics"
                        if selected == nil { selected = channels.first { $0.room.roomID == 25034104 }?.id }
                    }
                    .buttonStyle(.link)
                }
            }
            .padding(.leading, 54)
            if let feed {
                VStack(alignment: .leading, spacing: 6) {
                    Text("最近同步 · " + feed.record.updated.formatted(date: .abbreviated, time: .shortened))
                        .scaledFont(.callout)
                        .foregroundStyle(.secondary)
                    if !feed.document.calendar.warnings.isEmpty {
                        DisclosureGroup("日历解析提示（\(feed.document.calendar.warnings.count)）") {
                            ScrollView {
                                Text(feed.document.calendar.warnings.joined(separator: "\n"))
                                    .scaledFont(.callout)
                                    .textSelection(.enabled)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            .frame(maxHeight: 90)
                        }
                    }
                }
                .padding(.leading, 54)
            }
            if let error {
                Label(error, systemImage: "exclamationmark.circle.fill")
                    .foregroundStyle(.red)
                    .scaledFont(.callout)
                    .textSelection(.enabled)
                    .padding(.leading, 54)
            }
            HStack {
                if feed != nil {
                    Button("取消订阅…", role: .destructive) { removing = true }
                }
                if working { ProgressView().controlSize(.small).padding(.leading, 4) }
                Spacer()
                Button("取消") { dismiss() }.keyboardShortcut(.cancelAction)
                Button(feed == nil ? "订阅" : "保存") { save() }
                    .keyboardShortcut(.defaultAction)
                    .disabled(input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(.top, 4)
        }
        .disabled(working)
        .interactiveDismissDisabled(working)
        .padding(22)
        .frame(width: 500)
        .scaledFont(.body)
        .tint(theme.accent)
        .onAppear { focused = feed == nil }
        .alert("取消这份日程订阅？", isPresented: $removing) {
            Button("取消订阅", role: .destructive) {
                guard let feed else { return }
                do { try store.remove(feed.id); dismiss() } catch { self.error = error.localizedDescription }
            }
            Button("保留订阅", role: .cancel) {}
        } message: {
            Text("已同步的日程会一并移除。")
        }
    }

    private func save() {
        guard !working, !input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        working = true
        error = nil
        Task {
            defer { working = false }
            do {
                try await store.save(input: input, channelID: selected, editing: feed?.id)
                dismiss()
            } catch { self.error = error.localizedDescription }
        }
    }
}
