import Foundation

public struct RemoteApp: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: String
    public var name: String
    public var launchURL: String
    public var logo: String?
    public var installed: Bool?
    public var system: Bool
    public init(id: String, name: String, launchURL: String, logo: String? = nil, installed: Bool? = nil, system: Bool = false) {
        self.id = id; self.name = name; self.launchURL = launchURL; self.logo = logo; self.installed = installed; self.system = system
    }
    public static let known: [RemoteApp] = [
        .init(id: "com.netflix.ninja", name: "Netflix", launchURL: "https://www.netflix.com/title", logo: "NetflixLogo"),
        .init(id: "com.google.android.youtube.tv", name: "YouTube", launchURL: "https://www.youtube.com", logo: "YouTubeLogo"),
        .init(id: "com.amazon.amazonvideo.livingroom", name: "Prime Video", launchURL: "https://app.primevideo.com", logo: "PrimeVideoLogo"),
        .init(id: "com.disney.disneyplus", name: "Disney+", launchURL: "https://www.disneyplus.com", logo: "DisneyPlusLogo"),
        .init(id: "com.wbd.stream", name: "HBO Max", launchURL: "https://play.max.com", logo: "HBOMaxLogo"),
        .init(id: "com.crunchyroll.crunchyroid", name: "Crunchyroll", launchURL: "crunchyroll://", logo: "CrunchyrollLogo"),
        .init(id: "com.spotify.tv.android", name: "Spotify", launchURL: "spotify:"),
        .init(id: "com.surfshark.vpnclient.android", name: "Surfshark", launchURL: "intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LEANBACK_LAUNCHER;package=com.surfshark.vpnclient.android;end"),
        .init(id: "live.abplayer.brsilveira", name: "AB Player", launchURL: "intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LEANBACK_LAUNCHER;package=live.abplayer.brsilveira;end")
    ]
    public static func validPackage(_ value: String) -> Bool {
        !value.isEmpty && value.utf8.count <= 180 && value.range(of: "^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$", options: .regularExpression) != nil
    }
}

public struct HomeLayout: Codable, Equatable {
    public var dockCount = 5
    public var order = RemoteApp.known.map(\.id)
    public var hidden: [String] = []
    public var wallpaper = "quiet-night"
    public init() {}
    public var dock: [String] { Array(order.filter { !hidden.contains($0) }.prefix(dockCount)) }
    public func validate() throws {
        guard (1...7).contains(dockCount), order.count <= 200, hidden.count <= 200,
              Set(order).count == order.count, Set(hidden).count == hidden.count,
              (order + hidden).allSatisfy(RemoteApp.validPackage),
              ["quiet-night", "aurora", "dusk"].contains(wallpaper) || Self.validPhoto(wallpaper) else {
            throw RemoteFailure.message(String(localized: "Invalid TV Home layout"))
        }
    }
    public static func validPhoto(_ value: String) -> Bool {
        value.hasPrefix("photo-") && UUID(uuidString: String(value.dropFirst(6))) != nil
    }
}
/// The pictures that ship with the app (Resources/Wallpapers, HEIC at 1280×720, about 1.1 MB in all). Picking one
/// makes it an ordinary photo wallpaper with a fixed ID, so it reaches the TV, backups and profiles like any photo
/// and the TV needs nothing new. Licences: Unsplash License; the star cluster is NASA/ESA Hubble imagery.
public struct BundledWallpaper: Identifiable, Equatable, Sendable {
    /// "photo-<fixed UUID>": the same on every iPhone, so the TV's wallpaper is recognised by name.
    public let id: String
    public let name: String
    public let file: String
    public let credit: String

    public static let all: [BundledWallpaper] = [
        .init(id: "photo-609DE575-9974-4F47-AEB7-80DC83BD0560", name: "Lake at dusk", file: "lake-at-dusk", credit: "jony Y"),
        .init(id: "photo-76766286-7FC7-49A6-9211-43F8CD2CE6BB", name: "Aurora over Reine", file: "aurora-over-reine", credit: "Johny Goerend"),
        .init(id: "photo-2B1323CB-1EAB-4D02-AE87-E19452AE62A1", name: "Ripples", file: "ripples", credit: "Biel Morro"),
        .init(id: "photo-506D38D3-6E7F-4D7A-B556-D6F2A2D409CB", name: "Star cluster", file: "star-cluster", credit: "NASA, ESA (Hubble)"),
        .init(id: "photo-F3BA72FC-5F43-4008-BA3E-774708CD057F", name: "Sakura at night", file: "sakura-at-night", credit: "Takashi Miyazaki"),
        .init(id: "photo-83F30016-5E4C-4337-AA18-D2FA5C5FAA09", name: "Lanterns in snow", file: "lanterns-in-snow", credit: "Julien"),
    ]

    public static func with(id: String) -> BundledWallpaper? { all.first { $0.id == id } }
}

public struct HomeProfile: Codable, Identifiable, Equatable {
    public var id: UUID
    public var name: String
    public var layout: HomeLayout
    public init(name: String, layout: HomeLayout = .init()) { id = UUID(); self.name = name; self.layout = layout }
}
public struct FavoriteInput: Codable, Identifiable, Equatable {
    public var id = UUID()
    public var name: String
    public var inputID: String?
    public init(name: String, inputID: String? = nil) { self.name = name; self.inputID = inputID }
}
/// One of the TV's inputs as Home's own Inputs menu lists it (Home 18, editor request "inputs").
public struct TVInputRow: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let name: String
    /// hdmi, av or live (Live TV).
    public let kind: String
    /// Something plugged in and on, as the TV reports it; nil when the TV can't tell (AV jacks, some brands).
    public let connected: Bool?
    public init(id: String, name: String, kind: String, connected: Bool?) { self.id = id; self.name = name; self.kind = kind; self.connected = connected }
}
public struct TVInputList: Codable, Equatable, Sendable {
    public let inputs: [TVInputRow]
    public init(inputs: [TVInputRow]) { self.inputs = inputs }
    public func validate() throws {
        guard inputs.count <= 40, inputs.allSatisfy({ !$0.id.isEmpty && $0.id.utf8.count <= 512 && $0.name.count <= 120 && ["hdmi", "av", "live"].contains($0.kind) })
        else { throw RemoteFailure.message(String(localized: "Invalid TV editor response")) }
    }
}

public struct TVInput: Codable, Identifiable, Equatable {
    public var id: String
    public var name: String
    public var launchURL: String
}
public struct ActionStep: Codable, Identifiable, Equatable {
    /// `key` (1.1) presses one remote key, its Android keycode in `argument`, from `keys` only (the widgets' D-pad).
    public enum Kind: String, Codable, CaseIterable { case wake, sleep, openApp, input, home, mute, playPause, pause, volumeUp, volumeDown, key }
    public var id = UUID()
    public var kind: Kind
    public var argument: String
    public init(_ kind: Kind, argument: String = "") { self.kind = kind; self.argument = argument }
    public init(key: TVKey) { self.init(.key, argument: String(key.rawValue)) }
    public static let keys: Set<TVKey> = [.up, .down, .left, .right, .select, .back, .power, .rewind, .fastForward, .captions, .settings]
    /// The key a `key` step presses, if it is one of `keys`.
    public var key: TVKey? {
        guard kind == .key, let raw = UInt64(argument), let key = TVKey(rawValue: raw), Self.keys.contains(key) else { return nil }
        return key
    }
}
public struct QuickAction: Codable, Identifiable, Equatable {
    public var id = UUID()
    public var name: String
    public var steps: [ActionStep]
    public init(name: String, steps: [ActionStep]) { self.name = name; self.steps = steps }
    public func validate() throws {
        guard !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, name.count <= 60, (1...12).contains(steps.count),
              steps.allSatisfy({ $0.argument.utf8.count <= 1024 && ($0.kind != .openApp || RemoteApp.validPackage($0.argument)) && ($0.kind != .input || !$0.argument.isEmpty) && ($0.kind != .key || $0.key != nil) }),
              !steps.dropLast().contains(where: { $0.kind == .sleep }) else {
            throw RemoteFailure.message(String(localized: "An action needs a name and between 1 and 12 valid steps."))
        }
    }
}
public struct HomeBackup: Codable, Identifiable, Equatable {
    public let version: Int
    public var id: UUID
    public var name: String
    public var date: Date
    public var layout: HomeLayout
    public var wallpaperJPEG: Data?
    public init(name: String, layout: HomeLayout, wallpaperJPEG: Data? = nil) {
        version = 1; id = UUID(); self.name = name; date = Date(); self.layout = layout; self.wallpaperJPEG = wallpaperJPEG
    }
    public static func decode(_ data: Data) throws -> HomeBackup {
        guard data.count <= 2_000_000 else { throw RemoteFailure.message(String(localized: "Backup exceeds 2 MB")) }
        let backup = try JSONDecoder().decode(Self.self, from: data)
        try backup.layout.validate()
        guard backup.version == 1, backup.name.count <= 80, (backup.wallpaperJPEG?.count ?? 0) <= 1_000_000,
              !HomeLayout.validPhoto(backup.layout.wallpaper) || backup.wallpaperJPEG != nil else {
            throw RemoteFailure.message(String(localized: "Unsupported or incomplete backup"))
        }
        return backup
    }
}
public struct RemotePreferences: Codable, Equatable {
    public var version = 1
    public var remoteOrder = Array(RemoteApp.known.prefix(6).map(\.id))
    public var remoteCount = 6
    public var haptics = true
    public var autoReconnect = true
    public var profiles = [HomeProfile(name: "Personal"), HomeProfile(name: "Family")]
    public var profileID: UUID?
    public var inputs = [FavoriteInput(name: "PlayStation 5"), FavoriteInput(name: "Nintendo Switch")]
    public var actions = [QuickAction(name: String(localized: "Movie time"), steps: [.init(.wake), .init(.openApp, argument: "com.netflix.ninja")])]
    public var apps = RemoteApp.known
    public var tvInputs: [TVInput] = []
    public var editorHost: String?
    /// Swipes on the pad move the other way (1.2). Optional so settings saved by older versions still load.
    public var reverseSwipe: Bool?
    public var reversesSwipes: Bool { get { reverseSwipe ?? false } set { reverseSwipe = newValue } }
    /// Keep watching on the Remote tab while the TV shows Purio Home (1.3). Optional for settings saved before it.
    public var keepWatchingOnRemote: Bool?
    public var showsKeepWatching: Bool { get { keepWatchingOnRemote ?? true } set { keepWatchingOnRemote = newValue } }
    public init() { profileID = profiles.first?.id }
    /// The remote's app buttons (1.3): the TV Home dock's apps first, in the dock's order, then the Remote
    /// shortcuts list (Netflix, YouTube, Prime Video, Disney+, HBO Max, Crunchyroll unless changed) for the rest,
    /// without repeats, `remoteCount` in all. `dock` is nil when no TV Home is connected (no real dock to follow).
    public func remoteShortcutIDs(dock: [String]?) -> [String] {
        var ids: [String] = []
        for id in (dock ?? []) + remoteOrder where !ids.contains(id) && apps.contains(where: { $0.id == id }) { ids.append(id) }
        return Array(ids.prefix(remoteCount))
    }
    public func validate() throws {
        guard version == 1, (1...12).contains(remoteCount), remoteOrder.count <= 200, Set(remoteOrder).count == remoteOrder.count,
              remoteOrder.allSatisfy(RemoteApp.validPackage), (1...20).contains(profiles.count), actions.count <= 30, inputs.count <= 20,
              apps.count <= 200, apps.allSatisfy({ RemoteApp.validPackage($0.id) && $0.name.count <= 120 && $0.launchURL.utf8.count <= 2048 }),
              inputs.allSatisfy({ !$0.name.isEmpty && $0.name.count <= 60 }),
              profiles.allSatisfy({ !$0.name.isEmpty && $0.name.count <= 60 }),
              tvInputs.count <= 40, tvInputs.allSatisfy({ $0.id.utf8.count <= 512 && $0.name.count <= 120 && $0.launchURL.utf8.count <= 2048 }),
              Set(profiles.map(\.id)).count == profiles.count else { throw RemoteFailure.message(String(localized: "Invalid remote preferences")) }
        for profile in profiles { try profile.layout.validate() }
        for action in actions { try action.validate() }
    }
}

/// The `home` part of a snapshot (docs/launcher-editor-contract.md, homeSettings).
public struct LauncherHome: Codable, Equatable {
    public var features: [String]?
    public var weather: Bool?
    public var weatherAuto: Bool?
    public var weatherPlace: String?
    public var locationAllowed: Bool?
    /// cinema, calm, glass or gallery (launcher HomeLooks); Home 19 adds orbit, bigtype, corkboard and noir.
    public var look: String?
    /// The looks this Home offers (Home 19+); older Homes send none and offer the first four.
    public var looks: [String]?
    /// The stars and comet of the looks with a sky (Home 19, feature "motion", config home_motion).
    public var motion: Bool?
    /// Keep watching above the dock on TV Home (Home 17, feature "keepWatchingRow").
    public var keepWatchingRow: Bool?
    /// Keep watching's cards as frosted glass instead of tinted (Home 19, feature "keepWatchingFrost").
    public var keepWatchingFrost: Bool?
    /// The launcher's versionCode (1.1+). Missing means a build older than the update check (LauncherVersion).
    public var version: Int?
    public static let looks = ["cinema", "calm", "glass", "gallery"]
    /// Every look this app can name, in the order the Look screen shows them.
    public static let knownLooks = looks + ["orbit", "bigtype", "corkboard", "noir"]
    /// The looks to offer: the ones this Home lists that the app knows, or the first four for older Homes.
    public var lookChoices: [String] { looks.map { list in Self.knownLooks.filter(list.contains) } ?? Self.looks }
    public func supports(_ feature: String) -> Bool { features?.contains(feature) ?? false }
}

/// A show in Keep watching (launcher KeepWatching: the TV's own Continue watching list, read when asked).
public struct WatchingShow: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let package: String
    public let title: String
    /// "S2 · E5", "S2 · E5 · Title" or "".
    public let episode: String
    public let positionMs: Double
    public let durationMs: Double
    /// Unix seconds.
    public let lastWatched: Double
    public let posterJPEG: Data?
    public init(id: String, package: String, title: String, episode: String, positionMs: Double, durationMs: Double, lastWatched: Double, posterJPEG: Data?) {
        self.id = id; self.package = package; self.title = title; self.episode = episode
        self.positionMs = positionMs; self.durationMs = durationMs; self.lastWatched = lastWatched; self.posterJPEG = posterJPEG
    }
    /// 0…1, nil when the app gives no duration.
    public var progress: Double? { durationMs > 0 ? min(1, max(0, positionMs / durationMs)) : nil }
    /// Whole minutes left (at least 1), nil when unknown.
    public var minutesLeft: Int? { durationMs > positionMs && durationMs > 0 ? max(1, Int(((durationMs - positionMs) / 60_000).rounded())) : nil }
}

public struct KeepWatchingList: Codable, Equatable, Sendable {
    /// Home may read the TV's list (READ_TV_LISTINGS granted).
    public let allowed: Bool
    public let items: [WatchingShow]
    public init(allowed: Bool, items: [WatchingShow]) { self.allowed = allowed; self.items = items }
    public func validate() throws {
        guard items.count <= 50, items.allSatisfy({ $0.id.count <= 30 && $0.title.count <= 300 && $0.episode.count <= 300
                && RemoteApp.validPackage($0.package) && ($0.posterJPEG?.count ?? 0) <= 300_000 }) else {
            throw RemoteFailure.message(String(localized: "Invalid TV editor response"))
        }
    }
}

public struct LauncherSnapshot: Codable {
    public let revision: String
    public let layout: HomeLayout
    public let apps: [RemoteApp]
    public let inputs: [TVInput]
    public let sleepDeadline: Double?
    public let wallpaperJPEG: Data?
    /// Home-wide settings and what this launcher build supports (1.1+); nil from older launchers.
    public let home: LauncherHome?
    public func validate() throws {
        try layout.validate()
        if let home { guard (home.weatherPlace?.count ?? 0) <= 60, (home.features?.count ?? 0) <= 32, home.look.map({ LauncherHome.knownLooks.contains($0) }) ?? true,
                            (home.looks?.count ?? 0) <= 32 else { throw RemoteFailure.message(String(localized: "Invalid TV editor response")) } }
        guard revision.count <= 120, apps.count <= 200, inputs.count <= 40, (wallpaperJPEG?.count ?? 0) <= 1_000_000,
              apps.allSatisfy({ RemoteApp.validPackage($0.id) && $0.name.count <= 120 && $0.launchURL.utf8.count <= 2048 }),
              inputs.allSatisfy({ $0.id.utf8.count <= 512 && $0.name.count <= 120 && $0.launchURL.utf8.count <= 2048 }) else { throw RemoteFailure.message(String(localized: "Invalid TV editor response")) }
    }
}
