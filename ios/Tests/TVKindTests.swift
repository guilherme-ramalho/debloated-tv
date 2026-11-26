import XCTest
import Network
@testable import TVRemoteCore

/// Telling the TV type on Connect (CON-17..20): the port rules, which announcements are worth a knock, merging one
/// TV's several announcements into one row, and the knock itself against local ports.
final class TVKindTests: XCTestCase {
    func testPortsTellTheKindAndTheRemoteServicesWinOverCast() {
        XCTAssertEqual(TVPorts.kind(open: [6466, 6467, 8009]), .androidTV)
        XCTAssertEqual(TVPorts.kind(open: [8060, 8009]), .roku)
        XCTAssertEqual(TVPorts.kind(open: [3001]), .lg)
        XCTAssertEqual(TVPorts.kind(open: [3000, 8009]), .lg)
        XCTAssertEqual(TVPorts.kind(open: [8002]), .samsung)
        XCTAssertEqual(TVPorts.kind(open: [8009]), .chromecast)
        XCTAssertNil(TVPorts.kind(open: []))
        XCTAssertNil(TVPorts.kind(open: [7000]))
        XCTAssertFalse(TVPorts.all.contains(5555), "ADB is never knocked")
    }

    func testWhatPurioCanDoOnEachKind() {
        XCTAssertEqual(TVPorts.support(.androidTV, open: [6466, 8009]), .full(showOnTV: true))
        XCTAssertEqual(TVPorts.support(.androidTV, open: [6466]), .full(showOnTV: false))
        for kind in [TVKind.roku, .lg, .samsung] { XCTAssertEqual(TVPorts.support(kind, open: []), .remote) }
        XCTAssertEqual(TVPorts.support(.chromecast, open: [8009]), .notYet)
        XCTAssertTrue(TVSupport.full(showOnTV: false).canPair)
        XCTAssertTrue(TVSupport.remote.canPair)
        XCTAssertFalse(TVSupport.notYet.canPair)
    }

    func testOnlyVideoCastDevicesAndOtherMakersAirPlayAreChecked() {
        XCTAssertTrue(TVSighting(service: .androidTV, name: "TV").worthChecking)
        XCTAssertTrue(TVSighting(service: .cast, name: "Chromecast-1", txt: ["ca": "4101", "fn": "Bedroom"]).worthChecking)
        XCTAssertFalse(TVSighting(service: .cast, name: "Google-Home-1", txt: ["ca": "2052"]).worthChecking, "speaker")
        XCTAssertFalse(TVSighting(service: .cast, name: "Group", txt: ["ca": "4133"]).worthChecking, "group")
        XCTAssertFalse(TVSighting(service: .cast, name: "x").worthChecking)
        XCTAssertTrue(TVSighting(service: .airPlay, name: "[LG] webOS TV", txt: ["Manufacturer": "LG Electronics"]).worthChecking)
        XCTAssertFalse(TVSighting(service: .airPlay, name: "Living Room", txt: ["model": "AppleTV14,1"]).worthChecking)
        XCTAssertFalse(TVSighting(service: .airPlay, name: "MacBook", txt: ["manufacturer": "Apple Inc."]).worthChecking)
        XCTAssertEqual(TVSighting(service: .cast, name: "Chromecast-1", txt: ["fn": "Bedroom"]).displayName, "Bedroom")
    }

    func testOneRowPerTVAndOthersOnlyOnceChecked() {
        let tcl = TVSighting(service: .androidTV, name: "Living Room TV", host: "192.168.0.13")
        let tclCast = TVSighting(service: .cast, name: "TCL-abc", host: "192.168.0.13", txt: ["ca": "4101", "fn": "Living Room TV"])
        let lgAir = TVSighting(service: .airPlay, name: "[LG] webOS TV OLED55", host: "192.168.0.20", txt: ["manufacturer": "LG Electronics"])
        let lgCast = TVSighting(service: .cast, name: "LG-123", host: "192.168.0.20", txt: ["ca": "4101", "fn": "LG cast"])
        let speaker = TVSighting(service: .airPlay, name: "Kitchen", host: "192.168.0.30", txt: ["manufacturer": "Sonos"])
        let resolving = TVSighting(service: .androidTV, name: "Bedroom TV")
        let all = [tcl, tclCast, lgAir, lgCast, speaker, resolving]

        let before = TVSightings.merge(all, probes: [:])
        XCTAssertEqual(before.map(\.name), ["Bedroom TV", "Living Room TV"], "Android TVs show at once; others wait for the knock")
        XCTAssertNil(before[1].support)

        let after = TVSightings.merge(all, probes: ["192.168.0.13": [6466, 8009], "192.168.0.20": [3001, 8009], "192.168.0.30": []])
        XCTAssertEqual(after.map(\.name), ["[LG] webOS TV OLED55", "Bedroom TV", "Living Room TV"])
        XCTAssertEqual(after[0].kind, .lg); XCTAssertEqual(after[0].support, .remote); XCTAssertEqual(after[0].host, "192.168.0.20")
        XCTAssertEqual(after[2].support, .full(showOnTV: true))
        XCTAssertNil(after[1].host)
    }

    func testKnockFindsOpenAndClosedPorts() async throws {
        let listener = try NWListener(using: .tcp, on: .any)
        listener.newConnectionHandler = { $0.cancel() }
        let ready = expectation(description: "listening")
        listener.stateUpdateHandler = { if case .ready = $0 { ready.fulfill() } }
        listener.start(queue: .global())
        await fulfillment(of: [ready], timeout: 5)
        defer { listener.cancel() }
        let port = try XCTUnwrap(listener.port?.rawValue)
        let open = await PortKnock.openPorts(host: "127.0.0.1", ports: [port, 1], timeout: 1)
        XCTAssertEqual(open, [port])
        let answer = await PortKnock.answer(host: "127.0.0.1", port: port)
        XCTAssertEqual(answer, .open)
    }

    /// CST-27: only a refusal means "no Chromecast built in"; a TV that doesn't answer (standby, away) isn't judged.
    func testARefusedPortIsToldApartFromASilentOne() async {
        let refused = await PortKnock.answer(host: "127.0.0.1", port: 1, timeout: 1)
        XCTAssertEqual(refused, .refused)
        let silent = await PortKnock.answer(host: "192.0.2.10", port: 8009, timeout: 1)   // documentation range: nobody there
        XCTAssertEqual(silent, .silent)
    }
}

/// The assistant's vocabulary (AST-01..04): key words, presses capped at 10, apps by the name someone says.
final class AssistantCommandsTests: XCTestCase {
    func testEveryOfferedKeyNameMeansAKey() {
        for name in AssistantCommands.keyNames { XCTAssertNotNil(AssistantCommands.key(named: name), name) }
        XCTAssertEqual(AssistantCommands.key(named: "Select"), .select)
        XCTAssertEqual(AssistantCommands.key(named: "fast forward"), .fastForward)
        XCTAssertEqual(AssistantCommands.key(named: "volume_down"), .volumeDown)
        XCTAssertEqual(AssistantCommands.key(named: "HDMI"), .inputs)
        XCTAssertNil(AssistantCommands.key(named: "power"), "power has its own tool")
        XCTAssertNil(AssistantCommands.key(named: "launch rockets"))
    }
    func testPressesAreCapped() {
        XCTAssertEqual(AssistantCommands.times(0), 1)
        XCTAssertEqual(AssistantCommands.times(3), 3)
        XCTAssertEqual(AssistantCommands.times(50), 10)
    }
    func testAppsAreFoundByWhatPeopleSay() {
        let apps = RemoteApp.known
        XCTAssertEqual(AssistantCommands.app(named: "netflix", in: apps)?.id, "com.netflix.ninja")
        XCTAssertEqual(AssistantCommands.app(named: "Amazon Prime Video", in: apps)?.name, "Prime Video")
        XCTAssertEqual(AssistantCommands.app(named: "Max", in: apps)?.name, "HBO Max")
        XCTAssertNil(AssistantCommands.app(named: "Minesweeper", in: apps))
    }
}

/// Keep watching (KWT-01..03): what Home sends decodes, is checked, and reads as progress and time left.
final class KeepWatchingTests: XCTestCase {
    /// KWT-08: Home 17 says it has the row and whether it's on.
    func testHomeSaysWhetherTheRowIsOn() throws {
        let json = #"{"features":["weather","keepWatching","keepWatchingRow"],"keepWatchingRow":true,"version":17}"#
        let home = try JSONDecoder().decode(LauncherHome.self, from: Data(json.utf8))
        XCTAssertTrue(home.supports("keepWatchingRow"))
        XCTAssertEqual(home.keepWatchingRow, true)
        let older = try JSONDecoder().decode(LauncherHome.self, from: Data(#"{"features":["keepWatching"],"version":16}"#.utf8))
        XCTAssertFalse(older.supports("keepWatchingRow"))
        XCTAssertNil(older.keepWatchingRow)
    }

    /// KWT-12: Home 19 offers frosted glass for the row's cards and says whether it's on; older Homes don't.
    func testHomeSaysWhetherFrostedGlassIsOn() throws {
        let json = #"{"features":["keepWatchingRow","keepWatchingFrost"],"keepWatchingRow":true,"keepWatchingFrost":true,"version":19}"#
        let home = try JSONDecoder().decode(LauncherHome.self, from: Data(json.utf8))
        XCTAssertTrue(home.supports("keepWatchingFrost"))
        XCTAssertEqual(home.keepWatchingFrost, true)
        let older = try JSONDecoder().decode(LauncherHome.self, from: Data(#"{"features":["keepWatchingRow"],"keepWatchingRow":true,"version":18}"#.utf8))
        XCTAssertFalse(older.supports("keepWatchingFrost"))
        XCTAssertNil(older.keepWatchingFrost)
    }

    /// HOM-L5: Home 19 lists its looks (with the whole-screen ones) and the motion switch; older Homes offer four.
    func testHomeListsItsLooksAndMotion() throws {
        let json = #"{"features":["looks","motion"],"look":"orbit","looks":["cinema","calm","glass","gallery","orbit","bigtype","corkboard","noir","neon"],"motion":false,"version":19}"#
        let home = try JSONDecoder().decode(LauncherHome.self, from: Data(json.utf8))
        XCTAssertEqual(home.lookChoices, ["cinema", "calm", "glass", "gallery", "orbit", "bigtype", "corkboard", "noir"], "a look the app can't name is left out")
        XCTAssertEqual(home.motion, false)
        XCTAssertTrue(home.supports("motion"))
        let older = try JSONDecoder().decode(LauncherHome.self, from: Data(#"{"features":["looks"],"look":"glass","version":18}"#.utf8))
        XCTAssertEqual(older.lookChoices, ["cinema", "calm", "glass", "gallery"])
    }

    func testHomesListDecodesAndIsChecked() throws {
        let json = #"{"allowed":true,"items":[{"id":"12","package":"com.netflix.ninja","title":"A show","episode":"S2 · E5","positionMs":1900000,"durationMs":3280000,"lastWatched":1794900000,"posterJPEG":"/9j/4AAQ"},{"id":"13","package":"com.amazon.amazonvideo.livingroom","title":"A film","episode":"","positionMs":0,"durationMs":0,"lastWatched":1794800000}]}"#
        let list = try JSONDecoder().decode(KeepWatchingList.self, from: Data(json.utf8))
        try list.validate()
        XCTAssertEqual(list.items.count, 2)
        XCTAssertEqual(list.items[0].posterJPEG?.prefix(2), Data([0xff, 0xd8]))
        XCTAssertEqual(list.items[0].minutesLeft, 23)
        XCTAssertEqual(list.items[0].progress!, 0.579, accuracy: 0.001)
        XCTAssertNil(list.items[1].progress); XCTAssertNil(list.items[1].minutesLeft)
        let bad = KeepWatchingList(allowed: true, items: [WatchingShow(id: "1", package: "not a package!", title: "x", episode: "", positionMs: 0, durationMs: 0, lastWatched: 0, posterJPEG: nil)])
        XCTAssertThrowsError(try bad.validate())
    }
}


/// REM-25: channel and number keys reach every kind of TV under its own name; Roku has no number keys.
final class RemoteKeysTests: XCTestCase {
    /// REM-28: Home 17's input list decodes, and a malformed one is refused.
    func testInputListDecodesAndIsChecked() throws {
        let json = #"{"inputs":[{"id":"com.tcl.tvinput/.HdmiInputService/HW5","name":"PlayStation · HDMI 1","kind":"hdmi","connected":true},{"id":"com.tcl.tvinput/.AvInput/HW2","name":"AV","kind":"av"},{"id":"live-tv","name":"Live TV","kind":"live"}]}"#
        let list = try JSONDecoder().decode(TVInputList.self, from: Data(json.utf8))
        XCTAssertNoThrow(try list.validate())
        XCTAssertEqual(list.inputs.map(\.kind), ["hdmi", "av", "live"])
        XCTAssertEqual(list.inputs[0].connected, true)
        XCTAssertNil(list.inputs[1].connected)
        let bad = TVInputList(inputs: [TVInputRow(id: "x", name: "X", kind: "usb", connected: nil)])
        XCTAssertThrowsError(try bad.validate())
    }

    func testChannelAndNumberKeysPerTV() {
        XCTAssertEqual(TVKey.channelUp.rawValue, 166)
        XCTAssertEqual(TVKey.digits.map(\.rawValue), Array(7...16))
        XCTAssertEqual(TVKey.digit7.digit, 7)
        XCTAssertNil(TVKey.home.digit)
        XCTAssertEqual(RokuRemote.keyName(.channelDown), "ChannelDown")
        XCTAssertNil(RokuRemote.keyName(.digit1))
        XCTAssertFalse(TVKind.roku.supports(.digit1))
        XCTAssertEqual(LGRemote.button(.digit5), "5")
        XCTAssertEqual(LGRemote.button(.channelUp), "CHANNELUP")
        XCTAssertEqual(SamsungRemote.code(.digit0), "KEY_0")
        XCTAssertEqual(SamsungRemote.code(.channelDown), "KEY_CHDOWN")
        XCTAssertTrue(TVKind.samsung.supports(.digit9))
        XCTAssertEqual(AssistantCommands.key(named: "channel up"), .channelUp)
    }
}

/// Bundled wallpapers (WAL-01): each is a valid photo ID, unique, and names a picture in the app's resources.
final class BundledWallpaperTests: XCTestCase {
    func testBundledWallpapersAreValidPhotosWithFiles() throws {
        XCTAssertEqual(BundledWallpaper.all.count, 6)
        XCTAssertEqual(Set(BundledWallpaper.all.map(\.id)).count, 6)
        let folder = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Resources/Wallpapers")
        var total = 0
        for wallpaper in BundledWallpaper.all {
            XCTAssertTrue(HomeLayout.validPhoto(wallpaper.id), wallpaper.name)
            var layout = HomeLayout(); layout.wallpaper = wallpaper.id
            XCTAssertNoThrow(try layout.validate())
            XCTAssertEqual(BundledWallpaper.with(id: wallpaper.id), wallpaper)
            let file = folder.appendingPathComponent(wallpaper.file + ".heic")
            let size = try XCTUnwrap(try FileManager.default.attributesOfItem(atPath: file.path)[.size] as? Int, wallpaper.file)
            total += size
        }
        XCTAssertLessThan(total, 1_300_000, "the bundled pictures should stay about 1.1 MB in all")
        XCTAssertNil(BundledWallpaper.with(id: "photo-" + UUID().uuidString))
    }
}
