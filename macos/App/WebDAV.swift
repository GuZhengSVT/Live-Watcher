import CryptoKit
import Foundation
import Security
import SwiftUI

private func fingerprint(_ data: Data) -> Data {
    Data(SHA256.hash(data: data))
}

struct WebDAVAccount: Codable, Equatable {
    var address = ""
    var username = ""
    var automatic = false

    func fileURL() throws -> URL {
        guard let parts = URLComponents(string: address), let scheme = parts.scheme?.lowercased(),
              ["https", "http"].contains(scheme),
              parts.host?.isEmpty == false, parts.user == nil, parts.password == nil,
              parts.query == nil, parts.fragment == nil, (1...65535).contains(parts.port ?? 443),
              let url = parts.url else {
            throw WatchError.message("请输入以 https:// 或 http:// 开头的目录或 JSON 文件地址，账号和密码请单独填写。")
        }
        return url.pathExtension.lowercased() == "json" && !url.hasDirectoryPath
            ? url : url.appendingPathComponent("LiveWatcher-config.json")
    }
}

private struct WebDAVRecord: Codable {
    var account = WebDAVAccount()
    var hasPassword = false
    var localHash: Data?
    var remoteHash: Data?
    var etag: String?
    var lastSync: Date?

    private static let key = "webdav.connection.v1"

    static func load() -> Self {
        guard let data = UserDefaults.standard.data(forKey: key),
              let record = try? JSONDecoder().decode(Self.self, from: data) else { return Self() }
        return record
    }

    func persist() throws {
        UserDefaults.standard.set(try JSONEncoder().encode(self), forKey: Self.key)
    }
}

// Bind the saved password to the destination and account. Changing either
// requires a new credential, even if the settings file was edited externally.
private enum WebDAVPassword {
    static func query(_ account: WebDAVAccount) throws -> [String: Any] {
        let identity = try account.fileURL().absoluteString + "\n" + account.username
        return [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "cn.guzhengsvt.LiveWatcher.WebDAV",
            kSecAttrAccount as String: fingerprint(Data(identity.utf8)).base64EncodedString(),
        ]
    }

    static func read(_ account: WebDAVAccount) throws -> String {
        var lookup = try query(account)
        lookup[kSecReturnData as String] = true
        var result: CFTypeRef?
        guard SecItemCopyMatching(lookup as CFDictionary, &result) == errSecSuccess,
              let bytes = result as? Data, let value = String(data: bytes, encoding: .utf8) else {
            throw WatchError.message("无法读取钥匙串中的 WebDAV 密码，请重新填写。")
        }
        return value
    }

    static func save(_ password: String, for account: WebDAVAccount) throws {
        var item = try query(account)
        let attributes = [kSecValueData as String: Data(password.utf8)]
        var status = SecItemUpdate(item as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            item[kSecValueData as String] = Data(password.utf8)
            status = SecItemAdd(item as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw WatchError.message("无法将密码保存到钥匙串。") }
    }

    static func remove(_ account: WebDAVAccount) throws {
        let status = SecItemDelete(try query(account) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw WatchError.message("无法删除钥匙串中的 WebDAV 密码。")
        }
    }
}

private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
                    completionHandler: @escaping @Sendable (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

private struct WebDAVClient {
    struct Remote {
        let data: Data
        let etag: String?
        let modified: String?
        var notModified = false
    }

    private static let limit = 16 * 1024 * 1024
    private static let tooLarge = WatchError.message("同步文件不能超过 16 MiB。")
    private static let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false
        config.urlCredentialStorage = nil
        config.timeoutIntervalForResource = 60
        return URLSession(configuration: config, delegate: NoRedirects(), delegateQueue: nil)
    }()

    private let request: URLRequest

    init(_ record: WebDAVRecord) throws {
        let account = record.account
        var request = URLRequest(url: try account.fileURL(), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
        request.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
        if !account.username.isEmpty {
            let password = record.hasPassword ? try WebDAVPassword.read(account) : ""
            let basic = Data("\(account.username):\(password)".utf8).base64EncodedString()
            request.setValue("Basic " + basic, forHTTPHeaderField: "Authorization")
        }
        self.request = request
    }

    private func failure(_ status: Int) -> WatchError {
        switch status {
        case 300...399: .message("请直接填写重定向后的 WebDAV 地址。")
        case 401, 403: .message("请检查账号、应用密码和目录读写权限。")
        case 404, 405, 409: .message("请确认 WebDAV 目录已存在并允许写入。")
        case 412: .message("同步期间远端配置已更改，请重新同步。")
        case 423: .message("远端文件已锁定，请稍后重试。")
        default: .message("WebDAV 请求失败（HTTP \(status)）。")
        }
    }

    private func strongTag(_ response: HTTPURLResponse) -> String? {
        guard let tag = response.value(forHTTPHeaderField: "ETag"),
              tag.hasPrefix("\""), tag.hasSuffix("\""), tag.count <= 1024 else { return nil }
        return tag
    }

    private func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if request.url?.scheme?.lowercased() == "http" {
            return try await withCheckedThrowingContinuation { continuation in
                DispatchQueue.global(qos: .utility).async {
                    do {
                        let body = NSMutableData()
                        let response = try WebDAVHTTP.send(request, body: body, limit: UInt(Self.limit))
                        continuation.resume(returning: (body as Data, response))
                    } catch {
                        continuation.resume(throwing: error)
                    }
                }
            }
        }
        let (bytes, response) = try await Self.session.bytes(for: request)
        defer { bytes.task.cancel() }
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        guard request.httpMethod == "GET", http.statusCode == 200 else { return (Data(), http) }
        guard http.expectedContentLength <= Self.limit else { throw Self.tooLarge }
        var data = Data()
        for try await byte in bytes {
            guard data.count < Self.limit else { throw Self.tooLarge }
            data.append(byte)
        }
        return (data, http)
    }

    func download(validator: String?) async throws -> Remote? {
        var get = request
        get.httpMethod = "GET"
        get.setValue(validator, forHTTPHeaderField: "If-None-Match")
        let (data, http) = try await send(get)
        if http.statusCode == 404 { return nil }
        if http.statusCode == 304, let validator {
            return Remote(data: Data(), etag: validator, modified: nil, notModified: true)
        }
        guard http.statusCode == 200 else { throw failure(http.statusCode) }
        return Remote(data: data, etag: strongTag(http),
                      modified: http.value(forHTTPHeaderField: "Last-Modified"))
    }

    func upload(_ data: Data, replacing remote: Remote?, explicit: Bool) async throws -> String? {
        guard data.count <= Self.limit else { throw Self.tooLarge }
        var put = request
        put.httpMethod = "PUT"
        put.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        if let remote {
            if let tag = remote.etag {
                put.setValue(tag, forHTTPHeaderField: "If-Match")
            } else if let modified = remote.modified, !modified.isEmpty {
                put.setValue(modified, forHTTPHeaderField: "If-Unmodified-Since")
            } else if !explicit {
                throw WatchError.message("服务器未提供版本信息，请确认后使用「上传本机」。")
            }
        } else {
            put.setValue("*", forHTTPHeaderField: "If-None-Match")
        }
        put.httpBody = data
        let (_, http) = try await send(put)
        guard [200, 201, 204].contains(http.statusCode) else { throw failure(http.statusCode) }
        return strongTag(http)
    }
}

enum WebDAVAction: String, Identifiable {
    case save = "保存设置", sync = "立即同步", upload = "上传本机", download = "下载远端", clear = "清除连接"
    var id: String { rawValue }
    var confirmation: String {
        switch self {
        case .upload: "用本机完整配置覆盖远端文件？"
        case .download: "用远端完整配置替换本机？仅本机有的关注和周表会被移除。"
        case .clear: "清除本机的连接信息和密码？远端文件会保留。"
        default: ""
        }
    }
}

@MainActor
final class WebDAVSync: ObservableObject {
    @Published private var record = WebDAVRecord.load()
    @Published private(set) var busy = false
    @Published private(set) var status: String?
    @Published private(set) var error: String?
    private var timer: Timer?
    var account: WebDAVAccount { record.account }
    var lastSync: Date? { record.lastSync }
    var hasPassword: Bool { record.hasPassword }

    func start(monitor: Monitor, schedules: ScheduleStore) {
        guard timer == nil else { return }
        let timer = Timer(timeInterval: 300, repeats: true) { [weak self, weak monitor, weak schedules] _ in
            Task { @MainActor in
                guard let self, let monitor, let schedules, self.account.automatic, self.lastSync != nil else { return }
                await self.run(.sync, monitor: monitor, schedules: schedules)
            }
        }
        self.timer = timer
        RunLoop.main.add(timer, forMode: .common)
        timer.fire()
    }

    private func save(_ form: WebDAVAccount, password: String) throws {
        var form = form
        form.address = form.address.trimmingCharacters(in: .whitespacesAndNewlines)
        form.username = form.username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !form.username.contains(":"), !form.username.isEmpty || password.isEmpty else {
            throw WatchError.message("请填写有效的用户名。")
        }
        let url = try form.fileURL()
        let same = (try? account.fileURL()) == url && account.username == form.username
        var next = same ? record : WebDAVRecord()
        next.account = form
        if !password.isEmpty {
            try WebDAVPassword.save(password, for: form)
            next.hasPassword = true
        }
        if !same && record.hasPassword { try WebDAVPassword.remove(account) }
        try next.persist()
        record = next
    }

    func run(_ action: WebDAVAction, form: WebDAVAccount? = nil, password: String = "",
             monitor: Monitor, schedules: ScheduleStore) async {
        guard !busy else { return }
        busy = true
        status = nil
        error = nil
        defer { busy = false }
        do {
            if action == .clear {
                if record.hasPassword { try WebDAVPassword.remove(account) }
                record = WebDAVRecord()
                try record.persist()
                status = "已清除本机连接。"
                return
            }
            if let form { try save(form, password: password) }
            if action == .save {
                status = account.automatic && lastSync == nil ? "已保存。首次请点「立即同步」。" : "已保存连接设置。"
                return
            }
            try await sync(action, monitor: monitor, schedules: schedules)
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func sync(_ action: WebDAVAction, monitor: Monitor, schedules: ScheduleStore) async throws {
        func snapshot() throws -> ConfigurationBackup {
            try ConfigurationBackup(scopes: Set(ConfigurationBackup.Scope.allCases),
                                    station: monitor.configurationState(), schedules: schedules.configurationSchedules())
        }
        let client = try WebDAVClient(record)
        let local = try snapshot()
        let localHash = try fingerprint(local.syncIdentity())
        let changed = localHash != record.localHash
        let remote = try await client.download(validator: action == .sync && !changed ? record.etag : nil)
        let remoteHash = remote?.notModified == true ? record.remoteHash : remote.map { fingerprint($0.data) }
        var direction: WebDAVAction? = action
        if let remote {
            if remoteHash != record.remoteHash {
                let parsed = try ConfigurationBackup.read(remote.data)
                _ = try parsed.syncIdentity()
            }
            if action == .sync {
                let remoteChanged = remoteHash != record.remoteHash
                if try (!changed && !remoteChanged) || remoteHash == fingerprint(local.encoded()) {
                    direction = nil
                } else if lastSync == nil {
                    throw WatchError.message("远端已有配置。首次请选「下载远端」或「上传本机」。")
                } else if changed && remoteChanged {
                    throw WatchError.message("两端都修改了配置。请选择「下载远端」或「上传本机」。")
                } else {
                    direction = changed ? .upload : .download
                }
            }
        } else {
            if action == .download { throw WatchError.message("远端还没有配置文件。") }
            if action == .sync && lastSync != nil {
                throw WatchError.message("远端配置已被移除。如需重新创建，请选择「上传本机」。")
            }
            direction = .upload
        }

        var next = record
        next.localHash = localHash
        next.remoteHash = remoteHash
        next.etag = remote?.etag
        let message: String
        if direction == .upload {
            let data = try local.encoded()
            next.etag = try await client.upload(data, replacing: remote, explicit: action == .upload)
            next.remoteHash = fingerprint(data)
            message = "已上传本机配置。"
        } else if direction == .download, let remote {
            guard try fingerprint(snapshot().syncIdentity()) == localHash else {
                throw WatchError.message("同步期间本机配置已更改，请重新同步。")
            }
            let parsed = try ConfigurationBackup.read(remote.data)
            _ = try parsed.syncIdentity()
            let update = try schedules.prepareConfiguration(parsed.schedules ?? [], mirror: true)
            _ = try monitor.importConfiguration(parsed, mirror: true)
            do { try schedules.importConfiguration(update) }
            catch { throw WatchError.message("其他配置已应用，周表保存失败。请重试下载远端。") }
            next.localHash = try fingerprint(snapshot().syncIdentity())
            message = "已应用远端配置。"
        } else {
            message = "两端配置已同步。"
        }
        next.lastSync = Date()
        try next.persist()
        record = next
        status = message
    }
}

struct WebDAVControls: View {
    let monitor: Monitor
    @EnvironmentObject private var schedules: ScheduleStore
    @EnvironmentObject private var sync: WebDAVSync
    @State private var form = WebDAVAccount()
    @State private var password = ""
    @State private var confirmation: WebDAVAction?

    private var savedPassword: Bool {
        sync.hasPassword && form.address == sync.account.address && form.username == sync.account.username
    }

    var body: some View {
        Form {
            Section {
                TextField("WebDAV 地址", text: $form.address, prompt: Text("https://example.com/dav/"))
                TextField("用户名", text: $form.username)
                SecureField("密码", text: $password, prompt: Text(savedPassword ? "已保存，留空沿用" : "密码或应用密码"))
                Toggle("自动同步", isOn: $form.automatic)
            } header: {
                Text("连接设置")
            } footer: {
                VStack(alignment: .leading, spacing: 4) {
                    if form.address.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().hasPrefix("http://") {
                        Label("HTTP 会明文传输账号、密码和配置，建议改用 HTTPS。", systemImage: "exclamationmark.triangle")
                            .foregroundStyle(.orange)
                    }
                    Text("支持 HTTPS 和 HTTP。填写已有目录或完整 JSON 文件地址。默认文件名为 LiveWatcher-config.json，密码保存在本机钥匙串中。")
                }
            }
            Section {
                HStack {
                    Button("保存设置") { submit(.save) }
                    Spacer()
                    if sync.busy { ProgressView().controlSize(.small) }
                    Button("立即同步") { submit(.sync) }.buttonStyle(.borderedProminent)
                }
                if let date = sync.lastSync {
                    LabeledContent("上次同步", value: date.formatted(date: .abbreviated, time: .standard))
                }
                if let error = sync.error {
                    Label(error, systemImage: "exclamationmark.circle").foregroundStyle(.red).textSelection(.enabled)
                } else if let status = sync.status {
                    Label(status, systemImage: "checkmark.circle").foregroundStyle(.secondary)
                }
            } footer: {
                Text("同步全部五项配置，取消关注和移除周表也会同步。首次手动同步后，可在应用启动时和运行期间每 5 分钟自动同步。")
            }
            Section {
                HStack {
                    Button("清除连接", role: .destructive) { confirmation = .clear }
                    Spacer()
                    Button("上传本机…") { confirmation = .upload }
                    Button("下载远端…") { confirmation = .download }
                }
            }
        }
        .formStyle(.grouped)
        .disabled(sync.busy)
        .onAppear { form = sync.account }
        .onChange(of: sync.account) { _, value in form = value }
        .alert(item: $confirmation) { action in
            Alert(title: Text(action.rawValue), message: Text(action.confirmation),
                  primaryButton: .destructive(Text("确认" + action.rawValue)) { submit(action) },
                  secondaryButton: .cancel(Text("取消")))
        }
    }

    private func submit(_ action: WebDAVAction) {
        let secret = password
        password = ""
        Task { await sync.run(action, form: form, password: secret, monitor: monitor, schedules: schedules) }
    }
}
