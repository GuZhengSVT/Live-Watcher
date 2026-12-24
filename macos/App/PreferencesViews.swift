import SwiftUI
import UniformTypeIdentifiers
import UserNotifications

struct FollowSheet: View {
    @ObservedObject var monitor: Monitor
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @Environment(\.watcherAppearance) private var appearance
    @State private var input = ""
    @State private var error: String?
    @State private var working = false
    @FocusState private var focused: Bool

    var body: some View {
        let theme = AppTheme(palette: appearance.palette, scheme: scheme)
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .top, spacing: 14) {
                Image(systemName: "person.crop.circle.badge.plus")
                    .font(.system(size: 30))
                    .foregroundStyle(theme.accent)
                    .frame(width: 40)
                VStack(alignment: .leading, spacing: 4) {
                    Text("添加 UP 主").scaledFont(.title2)
                    Text("输入 UID，或粘贴 B 站个人空间、直播间链接。")
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            VStack(alignment: .leading, spacing: 10) {
                TextField("UID 或链接", text: $input, prompt: Text("UID、个人空间或直播间链接"))
                    .textFieldStyle(.roundedBorder)
                    .controlSize(.large)
                    .focused($focused)
                    .onSubmit { follow() }
                if let error {
                    Label(error, systemImage: "exclamationmark.circle.fill")
                        .foregroundStyle(.red)
                        .scaledFont(.callout)
                        .textSelection(.enabled)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.leading, 54)
            HStack {
                if working {
                    ProgressView().controlSize(.small)
                    Text("正在查找直播间…").scaledFont(.callout).foregroundStyle(.secondary)
                }
                Spacer()
                Button("取消") { dismiss() }
                    .keyboardShortcut(.cancelAction)
                    .disabled(working)
                Button("添加关注") { follow() }
                    .keyboardShortcut(.defaultAction)
                    .disabled(working || input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(.top, 4)
        }
        .disabled(working)
        .interactiveDismissDisabled(working)
        .padding(22)
        .frame(width: 460)
        .scaledFont(.body)
        .tint(theme.accent)
        .onAppear { focused = true }
    }

    private func follow() {
        guard !working, !input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        working = true
        error = nil
        Task {
            defer { working = false }
            do { try await monitor.follow(input); dismiss() }
            catch { self.error = error.localizedDescription }
        }
    }
}

struct SettingsPanel: View {
    private enum Tab: Hashable { case notifications, appearance, configuration, webDAV }

    @ObservedObject var monitor: Monitor
    @Environment(\.colorScheme) private var scheme
    @Environment(\.watcherAppearance) private var appearance
    @State private var seconds = ""
    @State private var validation: String?
    @State private var scopedUID: Int64?
    @State private var tab: Tab = .notifications

    private var prefs: Preferences { monitor.station.preferences }
    private var theme: AppTheme { AppTheme(palette: appearance.palette, scheme: scheme) }

    var body: some View {
        TabView(selection: $tab) {
            notifications
                .scaledFont(.body)
                .tint(theme.accent)
                .frame(width: 560, height: 560)
                .tabItem { Label("检测与提醒", systemImage: "bell.badge") }
                .tag(Tab.notifications)

            appearanceControls
                .scaledFont(.body)
                .tint(theme.accent)
                .frame(width: 560, height: 320)
                .tabItem { Label("外观", systemImage: "paintbrush") }
                .tag(Tab.appearance)

            ConfigurationControls(monitor: monitor)
                .scaledFont(.body)
                .tint(theme.accent)
                .frame(width: 560, height: 420)
                .tabItem { Label("导入导出", systemImage: "arrow.up.arrow.down.circle") }
                .tag(Tab.configuration)

            WebDAVControls(monitor: monitor)
                .scaledFont(.body)
                .tint(theme.accent)
                .frame(width: 560, height: 490)
                .tabItem { Label("WebDAV 同步", systemImage: "icloud") }
                .tag(Tab.webDAV)
        }
        .scaledFont(.body)
        .tint(theme.accent)
        .onAppear { seconds = String(prefs.interval) }
        .onChange(of: prefs.interval) { _, interval in
            seconds = String(interval)
            validation = nil
        }
        .task { await monitor.loadSettings() }
        .onReceive(NotificationCenter.default.publisher(for: NSApplication.didBecomeActiveNotification)) { _ in
            monitor.checkBackgroundStatus()
            Task { await monitor.checkAuthorization() }
        }
    }

    private var notifications: some View {
        Form {
            Section {
                LabeledContent("检测间隔") {
                    HStack(spacing: 8) {
                        TextField("秒", text: $seconds)
                            .labelsHidden()
                            .textFieldStyle(.roundedBorder)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 72)
                            .onSubmit { applyInterval() }
                        Text("秒").foregroundStyle(.secondary).fixedSize()
                        Button("应用") { applyInterval() }
                            .disabled(seconds == String(prefs.interval))
                    }
                }
                Toggle(isOn: Binding(
                    get: { monitor.backgroundStatus == .enabled || monitor.backgroundStatus == .requiresApproval },
                    set: { monitor.setBackgroundDetection($0) }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("退出后继续检测")
                        Text("退出 Live Watcher 后继续检测直播、发送已启用的开播提醒，并请求刷新小组件。")
                            .scaledFont(.subheadline)
                            .foregroundStyle(.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                if monitor.backgroundStatus == .requiresApproval {
                    Button("在系统设置中允许后台运行 ↗", action: monitor.openBackgroundSettings)
                }
                if let error = monitor.backgroundError {
                    Text(error).scaledFont(.subheadline).foregroundStyle(.red)
                }
            } header: {
                Text("检测")
            } footer: {
                Text(validation ?? "检测间隔可设为 15–3600 秒。")
                    .foregroundStyle(validation == nil ? AnyShapeStyle(.secondary) : AnyShapeStyle(.red))
            }

            Section("开播提醒") {
                Toggle("开播通知", isOn: bind(\.alerts))
                Toggle("播放提醒声音", isOn: bind(\.sound))
                    .disabled(!prefs.alerts)
                if prefs.alerts && monitor.authorization == .denied {
                    Button("在系统设置中允许通知 ↗") {
                        if let url = URL(string: "x-apple.systempreferences:com.apple.Notifications-Settings.extension?id=cn.guzhengsvt.LiveWatcher") {
                            NSWorkspace.shared.open(url)
                        }
                    }
                } else if prefs.alerts && monitor.authorization == .notDetermined {
                    Button("向 macOS 请求通知权限") {
                        Task { await monitor.requestAuthorizationIfNeeded() }
                    }
                }
            }

            Section("提醒分区") {
                Picker("应用范围", selection: $scopedUID) {
                    Text("全局默认").tag(nil as Int64?)
                    ForEach(monitor.station.ordered) { channel in
                        Text(channel.room.displayName).tag(Optional(channel.id))
                    }
                }
                if let channel = monitor.station.channels.first(where: { $0.id == scopedUID }) {
                    ChannelRulesControls(monitor: monitor, channel: channel)
                } else {
                    Text("全局分区适用于未单独自定义的 UP 主。分区筛选只影响通知，不隐藏直播卡片。")
                        .scaledFont(.subheadline)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                    CategoryRulesEditor(areas: availableAreas(for: monitor), rules: bind(\.effectiveRules))
                }
            }
        }
        .formStyle(.grouped)
    }

    private var appearanceControls: some View {
        Form {
            Section {
                Picker("显示模式", selection: bind(\.appearance.mode)) {
                    Text("跟随系统").tag(AppearanceMode.system)
                    Text("日间").tag(AppearanceMode.light)
                    Text("黑暗").tag(AppearanceMode.dark)
                }
                .pickerStyle(.segmented)

                LabeledContent("配色") {
                    HStack(spacing: 14) {
                        ForEach(AppearancePalette.allCases, id: \.self) { palette in
                            paletteSwatch(palette)
                        }
                    }
                    .padding(.vertical, 2)
                }

                LabeledContent("字号") {
                    HStack(spacing: 10) {
                        Image(systemName: "textformat.size.smaller")
                            .foregroundStyle(.secondary)
                        Slider(value: Binding(
                            get: { prefs.appearance.fontSize },
                            set: { value in monitor.configure { $0.appearance.fontSize = value } }
                        ), in: 12...22, step: 1)
                            .labelsHidden()
                        Image(systemName: "textformat.size.larger")
                            .foregroundStyle(.secondary)
                        Text("\(Int(prefs.appearance.fontSize)) pt")
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                            .frame(minWidth: 40, alignment: .trailing)
                    }
                }
            } header: {
                Text("外观")
            } footer: {
                Text("选择纯白或纯黑会同时切到日间或黑暗模式；桌面小组件继续跟随系统外观。")
            }
        }
        .formStyle(.grouped)
    }

    private func paletteSwatch(_ palette: AppearancePalette) -> some View {
        let selected = prefs.appearance.palette == palette
        let preview = AppTheme(palette: palette, scheme: scheme)
        return Button {
            monitor.configure { p in
                p.appearance.palette = palette
                if palette == .white { p.appearance.mode = .light }
                if palette == .black { p.appearance.mode = .dark }
            }
        } label: {
            VStack(spacing: 5) {
                ZStack {
                    Circle()
                        .fill(preview.swatch)
                        .frame(width: 24, height: 24)
                        .overlay(Circle().strokeBorder(Color.primary.opacity(0.16), lineWidth: 0.75))
                    if selected {
                        Circle()
                            .strokeBorder(theme.accent, lineWidth: 2)
                            .frame(width: 31, height: 31)
                    }
                }
                .frame(width: 32, height: 32)
                Text(palette.title)
                    .scaledFont(.footnote, weight: selected ? .semibold : .regular)
                    .foregroundStyle(selected ? .primary : .secondary)
                    .lineLimit(1)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(palette.title)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func bind<Value>(_ key: WritableKeyPath<Preferences, Value>) -> Binding<Value> {
        Binding(get: { prefs[keyPath: key] }, set: { value in monitor.configure { $0[keyPath: key] = value } })
    }

    private func applyInterval() {
        guard let value = Int(seconds), Preferences.intervalRange.contains(value) else {
            validation = "请输入 15 到 3600 之间的整数。"
            return
        }
        monitor.configure { $0.interval = value }
        seconds = String(prefs.interval)
        validation = nil
    }
}

private struct ConfigurationControls: View {
    private typealias Scope = ConfigurationBackup.Scope

    let monitor: Monitor
    @EnvironmentObject private var schedules: ScheduleStore
    @State private var exportScopes = Set(Scope.allCases)
    @State private var importScopes: Set<Scope> = []
    @State private var importBackup: ConfigurationBackup?
    @State private var importFilename = ""
    @State private var choosingFile = false
    @State private var savingFile = false
    @State private var exportDocument: ConfigurationFile?
    @State private var status: String?
    @State private var error: String?

    var body: some View {
        Form {
            if let importBackup {
                Section {
                    scopeChoices(Scope.allCases.filter(importBackup.scopes.contains), selection: $importScopes)
                } header: {
                    Text("从「\(importFilename)」导入")
                } footer: {
                    Text("关注和周表会合并到现有列表。匹配主播的提醒、匹配链接的周表设置，以及所选的全局设置和外观会以文件为准。")
                }
                Section {
                    HStack {
                        Button("取消") { self.importBackup = nil; error = nil }
                        Spacer()
                        Button("导入所选项目") { restore(importBackup) }
                            .buttonStyle(.borderedProminent)
                            .disabled(importScopes.isEmpty)
                    }
                }
            } else {
                Section("选择要导出的项目") {
                    scopeChoices(Scope.allCases, selection: $exportScopes)
                }
                Section {
                    HStack {
                        Button("选取配置文件…") { status = nil; error = nil; choosingFile = true }
                        Spacer()
                        Button("导出所选项目…") { export() }
                            .buttonStyle(.borderedProminent)
                            .disabled(exportScopes.isEmpty)
                    }
                }
            }
            if error != nil || status != nil {
                Section {
                    if let error {
                        Label(error, systemImage: "exclamationmark.circle.fill")
                            .foregroundStyle(.red)
                            .scaledFont(.callout)
                            .textSelection(.enabled)
                    }
                    if let status {
                        Label(status, systemImage: "checkmark.circle.fill")
                            .foregroundStyle(.secondary)
                            .scaledFont(.callout)
                    }
                }
            }
        }
        .formStyle(.grouped)
        .fileImporter(isPresented: $choosingFile, allowedContentTypes: [.json], onCompletion: read)
        .fileExporter(isPresented: $savingFile, document: exportDocument, contentType: .json,
                      defaultFilename: "Live-Watcher-配置") { result in
            switch result {
            case .success: status = "已导出配置。"
            case let .failure(failure): error = failure.localizedDescription
            }
        }
    }

    private func scopeChoices(_ scopes: [Scope], selection: Binding<Set<Scope>>) -> some View {
        ForEach(scopes, id: \.self) { scope in
            Toggle(scope.title, isOn: Binding(
                get: { selection.wrappedValue.contains(scope) },
                set: { enabled in
                    if enabled { selection.wrappedValue.insert(scope) }
                    else { selection.wrappedValue.remove(scope) }
                }
            ))
        }
    }

    private func export() {
        status = nil
        error = nil
        do {
            let station = exportScopes == [.schedules] ? Station() : try monitor.configurationState()
            let entries = exportScopes.contains(.schedules) ? try schedules.configurationSchedules() : nil
            let backup = ConfigurationBackup(scopes: exportScopes, station: station, schedules: entries)
            exportDocument = ConfigurationFile(data: try backup.encoded())
            savingFile = true
        } catch { self.error = error.localizedDescription }
    }

    private func read(_ result: Result<URL, Error>) {
        do {
            let url = try result.get()
            let access = url.startAccessingSecurityScopedResource()
            defer { if access { url.stopAccessingSecurityScopedResource() } }
            let backup = try ConfigurationBackup.read(Data(contentsOf: url))
            importFilename = url.lastPathComponent
            importScopes = backup.scopes
            importBackup = backup
        } catch { self.error = error.localizedDescription }
    }

    private func restore(_ backup: ConfigurationBackup) {
        error = nil
        var stationSaved = false
        do {
            let selected = backup.selecting(importScopes)
            let scheduleUpdate = try selected.schedules.map(schedules.prepareConfigurationImport)
            var skippedReminders = 0
            if selected.hasStationData {
                skippedReminders = try monitor.importConfiguration(selected)
                stationSaved = true
            }
            if let scheduleUpdate { try schedules.importConfiguration(scheduleUpdate) }
            importBackup = nil
            if skippedReminders > 0 {
                status = "导入完成。已跳过 \(skippedReminders) 条未关注主播的单独提醒。"
            } else {
                status = "已导入所选项目。"
            }
        } catch {
            self.error = stationSaved ? "已导入其他所选项目。周表保存失败，可重试。\n\(error.localizedDescription)" : error.localizedDescription
        }
    }
}

private struct ConfigurationFile: FileDocument {
    static let readableContentTypes: [UTType] = [.json]
    let data: Data

    init(data: Data) { self.data = data }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        self.data = data
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

struct ChannelNotificationSheet: View {
    @ObservedObject var monitor: Monitor
    let uid: Int64
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @Environment(\.watcherAppearance) private var appearance

    var body: some View {
        let theme = AppTheme(palette: appearance.palette, scheme: scheme)
        let channel = monitor.station.channels.first(where: { $0.id == uid })
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                if let channel { ChannelAvatar(room: channel.room, size: 36) }
                VStack(alignment: .leading, spacing: 1) {
                    Text("开播提醒").scaledFont(.title3, weight: .bold)
                    if let channel {
                        Text(channel.room.displayName).scaledFont(.subheadline).foregroundStyle(.secondary)
                    }
                }
                Spacer()
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)
            Divider()
            if let channel {
                Form {
                    ChannelRulesControls(monitor: monitor, channel: channel)
                }
                .formStyle(.grouped)
            } else {
                Spacer()
            }
            Divider()
            HStack {
                Spacer()
                Button("完成") { dismiss() }
                    .keyboardShortcut(.defaultAction)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
        }
        .frame(width: 520, height: 540)
        .scaledFont(.body)
        .tint(theme.accent)
        .onExitCommand { dismiss() }
        .task { await monitor.loadSettings() }
    }
}

private struct ChannelRulesControls: View {
    @ObservedObject var monitor: Monitor
    let channel: Channel

    var body: some View {
        let global = monitor.station.preferences
        Toggle("此 UP 主的开播提醒", isOn: Binding(get: { channel.alerts }, set: { newValue in
            if newValue != channel.alerts { monitor.toggleAlerts(for: channel.id) }
        }))
        Picker("分区规则", selection: Binding(get: { channel.categoryRules != nil }, set: { custom in
            monitor.setCategoryRules(custom ? global.effectiveRules : nil, for: channel.id)
        })) {
            Text("跟随全局").tag(false)
            Text("自定义分区").tag(true)
        }
        .pickerStyle(.segmented)
        if !global.alerts {
            Text("全局开播通知已关闭，此处设置会保留。")
                .scaledFont(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        if channel.categoryRules != nil {
            Text("自定义分区只覆盖全局分区选择；仍受全局通知和此 UP 主开播提醒开关控制。")
                .scaledFont(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            CategoryRulesEditor(areas: availableAreas(for: monitor), rules: Binding(
                get: { monitor.station.channels.first(where: { $0.id == channel.id })?.categoryRules ?? monitor.station.preferences.effectiveRules },
                set: { monitor.setCategoryRules($0, for: channel.id) }
            ))
        } else {
            Text("此 UP 主使用全局分区规则。")
                .scaledFont(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct CategoryRulesEditor: View {
    let areas: [LiveArea]
    @Binding var rules: CategoryRules

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            Text("展开一级分区可单独设置二级分区；切换一级分区会同时设置其下全部二级分区。")
                .scaledFont(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("全部开启") { rules = CategoryRules() }
                .fixedSize(horizontal: true, vertical: false)
                .disabled(rules == CategoryRules())
        }
        ForEach(areas) { area in
            areaRow(area)
        }
    }

    @ViewBuilder
    private func areaRow(_ area: LiveArea) -> some View {
        let enabled = rules.allows(area.id)
        let hasExceptions = area.children.contains { rules.allows(area.id, $0.id) != enabled }
        let groupToggle = Toggle(area.name + "提醒", isOn: Binding(get: { rules.allows(area.id) }, set: { enabled in
            rules.setGroup(area.id, allowed: enabled)
        }))
            .labelsHidden()
            .toggleStyle(.switch)
            .controlSize(.small)
            .accessibilityLabel("\(area.name)提醒")

        if area.children.isEmpty {
            HStack {
                Text(area.name).fixedSize(horizontal: false, vertical: true)
                Spacer()
                groupToggle
            }
        } else {
            HStack(alignment: .top, spacing: 12) {
                DisclosureGroup {
                    VStack(alignment: .leading, spacing: 6) {
                        ForEach(area.children, id: \.id) { child in
                            Toggle(child.name, isOn: Binding(get: { rules.allows(area.id, child.id) }, set: { enabled in
                                rules.setSubgroup(child.id, in: area.id, allowed: enabled)
                            }))
                            .toggleStyle(.checkbox)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.top, 6)
                } label: {
                    HStack(spacing: 6) {
                        Text(area.name).fixedSize(horizontal: false, vertical: true)
                        if hasExceptions {
                            Text("含单独设置")
                                .scaledFont(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                groupToggle
            }
        }
    }
}

@MainActor
private func availableAreas(for monitor: Monitor) -> [LiveArea] {
    var areas = monitor.areas
    for channel in monitor.station.channels {
        let room = channel.room
        guard room.categoryID > 0, !room.category.isEmpty else { continue }
        let children: [LiveSubarea] = if let id = room.subcategoryID, id > 0, !room.subcategory.isEmpty {
            [.init(id: id, name: room.subcategory)]
        } else { [] }
        if let index = areas.firstIndex(where: { $0.id == room.categoryID }) {
            let area = areas[index]
            if let child = children.first, !area.children.contains(where: { $0.id == child.id }) {
                areas[index] = .init(id: area.id, name: area.name, children: area.children + [child])
            }
        } else {
            areas.append(.init(id: room.categoryID, name: room.category, children: children))
        }
    }
    return areas
}
