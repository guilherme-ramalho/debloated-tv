import SwiftUI
import ImageIO
import UniformTypeIdentifiers

/// TV Home editing through the launcher. The key travels through the remote's existing pairing, so there is no second
/// pairing. Opening a session briefly shows an invisible screen on the TV, which can pause what's playing, so it opens
/// by itself only when Home is in front; with an app or input on screen the user confirms first.
@MainActor final class HomeEditor: ObservableObject {
    @Published var ready = false
    @Published var busy = false
    @Published var message = String(localized: "Turn on the TV to load its Home screen. Drafts are saved on this iPhone.")
    @Published private(set) var snapshot: LauncherSnapshot?
    /// Set when an app or input is in front: the name to show in the "Connect now?" prompt.
    @Published private(set) var waitingFor: String?
    static let homePackage = "com.gathin.tvhome"
    private let client = LauncherClient()
    private var operation: Task<Void, Never>?
    private var generation = 0
    /// True while the TV tab wants a session: a dropped one reconnects by itself (within `reconnects`).
    private var wanted = false
    private weak var model: RemoteModel?
    private var reconnects: [Date] = []
    /// The current draft isn't on the TV yet.
    @Published private(set) var unapplied = false
    @Published private(set) var applying = false
    /// Unapplied edits that go to the TV by themselves once TV Home connects (a profile switch waits for Apply).
    private var pendingAuto = false
    private var editStamp = 0
    private var applyAgain = false
    private var backedUp = false
    /// Edits in quick succession (a stepper, a drag) become one apply: one Home rebuild on the TV, not one per tap.
    static let applyDelay: Duration = .milliseconds(800)

    func close() {
        #if DEBUG
        if UITestHooks.storeDemo { return }
        #endif
        generation += 1; wanted = false; snapshot = nil; keepWatching = nil; keepWatchingReadAt = nil; operation?.cancel(); operation = nil; client.close()
        ready = false; busy = false; waitingFor = nil; backedUp = false
        message = String(localized: "TV Home connects when you open the TV tab with the TV on.")
    }

    /// Called whenever the TV's state changes while the TV tab is visible.
    func autoConnect(model: RemoteModel) {
        #if DEBUG
        if UITestHooks.storeDemo { return }
        #endif
        self.model = model
        guard !ready, !busy else { return }
        guard model.ready else { waitingFor = nil; message = String(localized: "Waiting for the TV. Drafts are saved on this iPhone."); return }
        if model.powerOn == false { waitingFor = nil; message = String(localized: "The TV is in standby. Turn it on to load its Home screen."); return }
        if model.foregroundPackage == Self.homePackage { connect(model: model); return }
        // The remote reports the app in front, not whether it is playing, so any app or input asks first.
        let name = TVSession.appName(for: model.foregroundPackage) ?? (model.foregroundPackage.isEmpty ? String(localized: "The TV") : String(localized: "An app or input"))
        waitingFor = name
        message = String(localized: "\(name) is on screen. Connecting opens TV Home's editor in the background, which can pause what's playing.")
    }

    /// Opens a session unless one is open or opening. `force` starts over (Try again, Connect now).
    func connect(model: RemoteModel, force: Bool = false) {
        guard force || (!ready && !busy) else { return }
        close()
        self.model = model
        let token = generation
        wanted = true
        guard model.ready else { message = String(localized: "Waiting for the TV. Drafts are saved on this iPhone."); return }
        waitingFor = nil; busy = true; message = String(localized: "Connecting to TV Home…")
        client.event = { [weak self] event in
            guard let self, self.generation == token else { return }
            switch event {
            case .disconnected(let reason):
                self.ready = false; self.busy = false; self.snapshot = nil; self.message = reason
                self.reconnectIfWanted()
            }
        }
        let host = model.host
        operation = Task { [weak self, weak model] in
            guard let self, let model else { return }
            var lastError: Error = RemoteFailure.message(String(localized: "TV Home did not answer"))
            // Up to three tries, each with a fresh key: the remote may need a moment after the phone wakes.
            for attempt in 1...3 {
                do {
                    guard await model.freshen() else { throw RemoteFailure.message(String(localized: "The TV remote connection isn't responding yet.")) }
                    let key = try EditorLink.newKey()
                    try await model.sendLink(EditorLink.url(key: key))
                    try await self.client.open(host: host, key: key)
                    try await self.refresh()
                    if self.generation == token { self.busy = false }
                    return
                } catch is CancellationError {
                    if self.generation == token { self.busy = false }
                    return
                } catch {
                    guard self.generation == token else { return }
                    lastError = error
                    if attempt < 3 { try? await Task.sleep(nanoseconds: 1_500_000_000) }
                }
            }
            guard self.generation == token else { return }
            self.client.close(); self.ready = false; self.busy = false
            self.message = String(localized: "Couldn’t reach TV Home. \(lastError.localizedDescription)")
        }
    }

    /// A session that dropped while the TV tab is open comes back by itself, at most three times a minute.
    private func reconnectIfWanted() {
        guard wanted, let model else { return }
        let now = Date()
        reconnects = reconnects.filter { now.timeIntervalSince($0) < 60 } + [now]
        guard reconnects.count <= 3 else { message += " Tap Try again to reconnect."; return }
        let token = generation
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard let self, self.generation == token, self.wanted, !self.ready, !self.busy else { return }
            self.autoConnect(model: model)
        }
    }

    func refresh() async throws {
        let token = generation
        let result = try await client.request("snapshot", as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result; ready = true; message = String(localized: "Connected to TV Home")
        Task { await loadKeepWatching() }
    }
    func apply(_ layout: HomeLayout, wallpaper: Data?) async throws {
        try layout.validate()
        guard ready, let snapshot else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect before applying")) }
        guard (wallpaper?.count ?? 0) <= 1_000_000 else { throw RemoteFailure.message(String(localized: "Wallpaper exceeds 1 MB")) }
        var payload: [String: Any] = ["expectedRevision":snapshot.revision, "layout":try JSONSerialization.jsonObject(with: JSONEncoder().encode(layout))]
        // The photo travels only when the TV doesn't have it yet, so reordering apps doesn't resend the wallpaper.
        let tvHasPhoto = snapshot.layout.wallpaper == layout.wallpaper && snapshot.wallpaperJPEG != nil
        if let wallpaper, HomeLayout.validPhoto(layout.wallpaper), !tvHasPhoto { payload["wallpaperJPEG"] = try Self.tvWallpaper(wallpaper).base64EncodedString() }
        let token = generation
        let result = try await client.request("applyLayout", payload: payload, as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); self.snapshot = result; message = String(localized: "TV Home updated")
    }
    /// A change to the draft (AppSettings.layoutChange). Edits reach the TV by themselves after a short pause.
    func layoutChanged(_ change: LayoutChange, settings: AppSettings) {
        switch change.apply {
        case .matchesTV: unapplied = false; pendingAuto = false
        case .manual: unapplied = true; pendingAuto = false
        case .auto:
            unapplied = true; pendingAuto = true
            editStamp += 1
            let stamp = editStamp
            Task { [weak self] in
                try? await Task.sleep(for: Self.applyDelay)
                guard let self, stamp == self.editStamp else { return }
                await self.applyNow(settings)
            }
        }
    }

    /// TV Home just connected: edits made while it was away reach it now.
    func connectedApplyPending(_ settings: AppSettings) {
        if pendingAuto { Task { await applyNow(settings) } }
    }

    /// The Apply button: for a profile switch, a restored backup, or after a failed automatic apply.
    func applyDraft(_ settings: AppSettings) async {
        unapplied = true
        await applyNow(settings)
    }

    /// Sends the draft if the TV doesn't have it. One apply at a time; edits made meanwhile follow in one more.
    /// The first apply of a session backs the draft up first, so a run of edits can be undone from Backups.
    private func applyNow(_ settings: AppSettings) async {
        guard unapplied, ready else { return }
        if applying { applyAgain = true; return }
        applying = true; unapplied = false; pendingAuto = false
        if !backedUp, (try? settings.backup(name: String(localized: "Before editing · \(settings.profile.name)"))) != nil { backedUp = true }
        do { try await apply(settings.layout, wallpaper: settings.wallpaperData(settings.layout)) }
        catch is CancellationError { unapplied = true }
        catch { unapplied = true; settings.notice = error.localizedDescription }
        applying = false
        if applyAgain { applyAgain = false; await applyNow(settings) }
    }
    struct Confirmation: Decodable { let status: String }
    func uninstall(_ app: RemoteApp) async throws {
        guard ready, app.installed == true, !app.system, RemoteApp.validPackage(app.id) else { throw RemoteFailure.message(String(localized: "Sync installed apps before uninstalling")) }
        let token = generation
        let result = try await client.request("uninstall", payload: ["package":app.id], as: Confirmation.self)
        guard generation == token else { throw CancellationError() }
        guard result.status == "confirmationRequired" else { throw RemoteFailure.message(String(localized: "Unexpected uninstall response. Refresh the app list.")) }
        message = String(localized: "Confirm uninstall on your TV. Refresh afterward to check the result.")
    }
    // MARK: Keep watching (Home 14+)

    /// The TV's Continue watching list, read through Home when it connects. nil until read or not supported.
    @Published private(set) var keepWatching: KeepWatchingList?
    private var keepWatchingReadAt: Date?
    /// The list is read again when Home comes back to the front, at most every 5 minutes (each read makes the TV
    /// fetch posters from the apps' servers).
    static let keepWatchingFreshFor: TimeInterval = 300

    func freshenKeepWatching() async {
        if let at = keepWatchingReadAt, Date().timeIntervalSince(at) < Self.keepWatchingFreshFor { return }
        await loadKeepWatching()
    }

    /// Reads it once (Home reads the TV's list only when asked; nothing polls).
    func loadKeepWatching() async {
        guard ready, snapshot?.home?.supports("keepWatching") == true else { return }
        let token = generation
        guard let list = try? await client.request("keepWatching", as: KeepWatchingList.self), generation == token,
              (try? list.validate()) != nil else { return }
        keepWatching = list; keepWatchingReadAt = Date()
    }
    /// Opens the show in its app on the TV, where it left off (the app's own link).
    func resume(_ show: WatchingShow) async throws {
        guard ready else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect")) }
        _ = try await client.request("resumeWatching", payload: ["id": show.id], as: Confirmation.self)
    }
    /// Leaves the show out until it's watched again.
    func hide(_ show: WatchingShow) async throws {
        guard ready else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect")) }
        let token = generation
        let list = try await client.request("hideWatching", payload: ["id": show.id], as: KeepWatchingList.self)
        guard generation == token else { throw CancellationError() }
        try list.validate(); keepWatching = list
    }
    #if DEBUG
    func showSampleKeepWatching(_ list: KeepWatchingList) { keepWatching = list }
    /// Store screenshots (`-storeDemo`): the shows and inputs a TV on Purio Home would send.
    func showStoreDemo(keepWatching list: KeepWatchingList, inputs: [TVInputRow]) {
        keepWatching = list; keepWatchingReadAt = Date(); inputRows = inputs
    }
    #endif

    // MARK: Inputs (Home 17)

    /// The TV's inputs as Home's own menu lists them; the last list is kept per TV so the sheet opens at once.
    @Published private(set) var inputRows: [TVInputRow] = []
    private static func inputsKey(_ host: String) -> String { "tvInputRows." + host }
    func cachedInputs(for host: String) {
        #if DEBUG
        if UITestHooks.storeDemo { return }
        #endif
        guard let data = UserDefaults.standard.data(forKey: Self.inputsKey(host)),
              let list = try? JSONDecoder().decode(TVInputList.self, from: data), (try? list.validate()) != nil else { inputRows = []; return }
        inputRows = list.inputs
    }
    func loadInputs() async {
        guard ready, snapshot?.home?.supports("inputs") == true, let host = model?.host else { return }
        let token = generation
        guard let list = try? await client.request("inputs", as: TVInputList.self), generation == token, (try? list.validate()) != nil else { return }
        inputRows = list.inputs
        if let data = try? JSONEncoder().encode(list) { UserDefaults.standard.set(data, forKey: Self.inputsKey(host)) }
    }
    /// Switches the TV to that input through Home (its own vendor routes apply). Connects first if needed.
    func openInput(_ input: TVInputRow, model: RemoteModel) async throws {
        if !ready {
            connect(model: model, force: true)
            for _ in 0..<40 where !ready { try await Task.sleep(for: .milliseconds(250)) }
        }
        guard ready else { throw RemoteFailure.message(String(localized: "TV Home did not answer")) }
        guard snapshot?.home?.supports("inputs") == true else { throw RemoteFailure.message(String(localized: "Update Home screen to switch inputs from the phone.")) }
        _ = try await client.request("openInput", payload: ["id": input.id], as: Confirmation.self)
    }

    func sleepTimer(minutes: Int) async throws {
        guard ready, (0...240).contains(minutes) else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect to schedule a sleep timer")) }
        let token = generation
        let result = try await client.request("sleepTimer", payload: ["minutes":minutes], as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result
    }

    /// A look is a preset of Home switches the launcher already has (cinema, calm, glass, gallery). Applies at once.
    func setLook(_ look: String) async throws {
        guard ready, snapshot?.home?.supports("looks") == true, snapshot?.home?.lookChoices.contains(look) == true else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect to change the look")) }
        let token = generation
        let result = try await client.request("homeSettings", payload: ["look": look], as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result
    }

    /// Keep watching above the dock on TV Home (Home 17). Applies at once; Home redraws on the TV.
    func setKeepWatchingRow(_ on: Bool) async throws {
        guard ready, snapshot?.home?.supports("keepWatchingRow") == true else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect")) }
        let token = generation
        let result = try await client.request("homeSettings", payload: ["keepWatchingRow": on], as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result
    }

    /// Keep watching's cards on TV Home as frosted glass (true) or tinted glass (false) (Home 19). Applies at once.
    func setKeepWatchingFrost(_ on: Bool) async throws {
        guard ready, snapshot?.home?.supports("keepWatchingFrost") == true else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect")) }
        let token = generation
        let result = try await client.request("homeSettings", payload: ["keepWatchingFrost": on], as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result
    }

    /// The stars and comet of the looks with a sky (Home 19). Applies at once.
    func setMotion(_ on: Bool) async throws {
        guard ready, snapshot?.home?.supports("motion") == true else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect")) }
        let token = generation
        let result = try await client.request("homeSettings", payload: ["motion": on], as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result
    }

    /// Weather by the clock on TV Home, placed by the TV itself. Applies at once; Home redraws on the TV.
    func setWeather(_ on: Bool) async throws {
        guard ready, snapshot?.home?.supports("weather") == true else { throw RemoteFailure.message(String(localized: "Wait for TV Home to connect to change the weather")) }
        let token = generation
        let result = try await client.request("homeSettings", payload: ["weather": on], as: LauncherSnapshot.self)
        guard generation == token else { throw CancellationError() }
        try result.validate(); snapshot = result
    }

    /// The photo as the TV shows it: centre-cropped to 16:9 at 1280×720. Home decodes it at that size, about 1.8 MB
    /// instead of about 4 MB at 1080p; behind the tiles it looks the same from the sofa.
    static func tvWallpaper(_ data: Data) throws -> Data {
        let width = 1280, height = 720
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let full = CGImageSourceCreateThumbnailAtIndex(source, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true,
                    kCGImageSourceThumbnailMaxPixelSize: 4096, kCGImageSourceCreateThumbnailWithTransform: true] as CFDictionary),
              let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else {
            throw RemoteFailure.message(String(localized: "This photo can't be used as a TV wallpaper"))
        }
        let scale = max(Double(width) / Double(full.width), Double(height) / Double(full.height))
        let drawn = CGSize(width: Double(full.width) * scale, height: Double(full.height) * scale)
        context.interpolationQuality = .high
        context.draw(full, in: CGRect(x: (Double(width) - drawn.width) / 2, y: (Double(height) - drawn.height) / 2, width: drawn.width, height: drawn.height))
        let encoded = NSMutableData()
        guard let image = context.makeImage(),
              let destination = CGImageDestinationCreateWithData(encoded, UTType.jpeg.identifier as CFString, 1, nil) else {
            throw RemoteFailure.message(String(localized: "This photo can't be used as a TV wallpaper"))
        }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: 0.85] as CFDictionary)
        guard CGImageDestinationFinalize(destination), encoded.length <= 1_000_000 else { throw RemoteFailure.message(String(localized: "This photo can't be used as a TV wallpaper")) }
        return encoded as Data
    }
}
